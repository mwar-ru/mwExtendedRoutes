package ru.mwar.extendedroutes.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class ZapretVersionInfo(
    val installedVersion: String,
    val recommendedVersion: String = ZapretManager.RECOMMENDED_VERSION,
    val latestVersion: String = "",
    val hasUpdate: Boolean = false,
    val folderExists: Boolean = false,
    val message: String = ""
)

data class ZapretStrategyItem(
    val fileName: String,
    val displayName: String,
    val winwsArgs: List<String>
)

data class ZapretTestResult(
    val strategy: ZapretStrategyItem,
    val passedSites: Int,
    val totalSites: Int,
    val avgLatencyMs: Int,
    val siteDetails: List<DesktopByeDpiSiteCheck> = emptyList(),
    val speedMbps: Double? = null,
    val speedTested: Boolean = false
)

data class DesktopSingleSpeedAndPingResult(
    val speedMbps: Double,
    val passedSites: Int,
    val totalSites: Int,
    val avgLatencyMs: Int,
    val siteDetails: List<DesktopByeDpiSiteCheck>
)

class ZapretManager {
    companion object {
        const val PROXY_NAME = "Zapret"
        const val RECOMMENDED_VERSION = "2.0.0"
        const val VERSION_FILE_NAME = "zapret.version"

        fun formatVersionTag(version: String): String {
            val clean = version.trim().removePrefix("v").removePrefix("V").trim()
            return when {
                clean.isNotEmpty() && clean[0].isDigit() -> "v$clean"
                clean.equals("не установлен", ignoreCase = true) || clean.isEmpty() -> "не установлен"
                else -> "версия не определена"
            }
        }
        const val REPO_OWNER = "Flowseal"
        const val REPO_NAME = "zapret-discord-youtube"

        val DEFAULT_TEST_SITES = listOf(
            "https://www.youtube.com/generate_204",
            "https://i.ytimg.com/generate_204",
            "https://redirector.googlevideo.com/generate_204",
            "https://discord.com/api/v10/gateway",
            "https://cdn.discordapp.com/",
            "https://www.instagram.com/",
            "https://x.com/",
            "https://www.facebook.com/",
            "https://www.threads.net/",
            "https://telegram.org/",
            "https://www.twitch.tv/",
            "https://soundcloud.com/",
            "https://rutracker.org/",
            "https://ntc.party/",
            "https://cloudflare-ech.com/"
        )

        const val TEST_SITES_SUMMARY = "YouTube, Discord, Instagram, X, Facebook, Threads, Telegram, Twitch, SoundCloud, RuTracker, NTC, ECH"

        fun normalizeTestUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                return trimmed
            }
            return "https://$trimmed/"
        }

        fun displaySiteName(raw: String): String =
            raw.trim().removePrefix("https://").removePrefix("http://").substringBefore("/").removePrefix("www.")

        private const val SPEED_TEST_URL = "https://speed.cloudflare.com/__down?bytes=2500000"
        private const val CHROME_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"

        private fun extractYoutubePlayerAsset(html: String): String? {
            val normalized = html.replace("\\/", "/")
            Regex("(/s/player/[A-Za-z0-9_-]+/[^\"'\\s<>]*base\\.js)").find(normalized)?.groupValues?.getOrNull(1)?.let { return it }
            Regex("(/s/player/[A-Za-z0-9_-]+/[^\"'\\s<>]+\\.js)").find(normalized)?.groupValues?.getOrNull(1)?.let { return it }
            return Regex("(/s/desktop/[A-Za-z0-9_-]+/[^\"'\\s<>]+\\.js)").find(normalized)?.groupValues?.getOrNull(1)
        }

        fun downloadSingleUrlMbps(
            urlStr: String,
            proxy: java.net.Proxy,
            maxBytes: Long = 2_400_000L,
            connectTimeoutMs: Int = 3200,
            readTimeoutMs: Int = 3200,
            maxDurationMs: Long = 3600L,
            cancelFlag: java.util.concurrent.atomic.AtomicBoolean? = null,
            captureHtmlBuilder: StringBuilder? = null
        ): Double {
            var currentUrl = urlStr
            var redirects = 0
            while (redirects <= 3) {
                if (cancelFlag?.get() == true) return 0.0
                var conn: HttpURLConnection? = null
                var totalBytes = 0L
                var transferStartNs = System.nanoTime()
                var connectedOk = false
                try {
                    conn = (URL(currentUrl).openConnection(proxy) as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        connectTimeout = connectTimeoutMs
                        readTimeout = readTimeoutMs
                        useCaches = false
                        setRequestProperty("User-Agent", CHROME_UA)
                        setRequestProperty("Accept", "*/*")
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("Connection", "close")
                        if (currentUrl.contains("cloudflare.com", ignoreCase = true)) {
                            setRequestProperty("Referer", "https://speed.cloudflare.com/")
                            setRequestProperty("Origin", "https://speed.cloudflare.com")
                        }
                    }
                    val code = conn.responseCode
                    if (code in listOf(301, 302, 303, 307, 308)) {
                        val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                        runCatching { conn.disconnect() }
                        if (loc.isEmpty()) return 0.0
                        currentUrl = URL(URL(currentUrl), loc).toString()
                        redirects++
                        continue
                    }
                    if (code !in 200..299) {
                        return 0.0
                    }
                    connectedOk = true
                    transferStartNs = System.nanoTime()
                    val deadlineNs = transferStartNs + maxDurationMs * 1_000_000L
                    val buf = ByteArray(16 * 1024)
                    runCatching {
                        conn.inputStream.use { inp ->
                            while (totalBytes < maxBytes && System.nanoTime() < deadlineNs && cancelFlag?.get() != true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                totalBytes += n
                                if (captureHtmlBuilder != null && captureHtmlBuilder.length < 180_000) {
                                    captureHtmlBuilder.append(String(buf, 0, n, Charsets.UTF_8))
                                }
                            }
                        }
                    }
                    if (totalBytes >= 4_096L) {
                        val sec = ((System.nanoTime() - transferStartNs) / 1_000_000_000.0).coerceAtLeast(0.04)
                        return ((totalBytes * 8.0) / 1_000_000.0) / sec
                    }
                    return 0.0
                } catch (_: Throwable) {
                    if (connectedOk && totalBytes >= 4_096L) {
                        val sec = ((System.nanoTime() - transferStartNs) / 1_000_000_000.0).coerceAtLeast(0.04)
                        return ((totalBytes * 8.0) / 1_000_000.0) / sec
                    }
                    return 0.0
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }
            return 0.0
        }

        fun measureResilientSpeedMbps(
            proxy: java.net.Proxy = java.net.Proxy.NO_PROXY,
            cancelFlag: java.util.concurrent.atomic.AtomicBoolean? = null
        ): Double {
            if (cancelFlag?.get() == true) return 0.0
            var bestMbps = 0.0

            // 1. YouTube / Google поток (гарантированно входит в list-general.txt Zapret и профили ByeDPI)
            val ytHtml = StringBuilder()
            val ytPageMbps = downloadSingleUrlMbps(
                urlStr = "https://www.youtube.com/?hl=ru",
                proxy = proxy,
                maxBytes = 750_000L,
                connectTimeoutMs = 2800,
                readTimeoutMs = 2600,
                maxDurationMs = 2600L,
                cancelFlag = cancelFlag,
                captureHtmlBuilder = ytHtml
            )
            if (ytPageMbps > bestMbps) bestMbps = ytPageMbps

            val assetPath = extractYoutubePlayerAsset(ytHtml.toString())
            if (!assetPath.isNullOrBlank() && cancelFlag?.get() != true) {
                val ytAssetMbps = downloadSingleUrlMbps(
                    urlStr = "https://www.youtube.com$assetPath",
                    proxy = proxy,
                    maxBytes = 2_400_000L,
                    connectTimeoutMs = 2800,
                    readTimeoutMs = 2800,
                    maxDurationMs = 3200L,
                    cancelFlag = cancelFlag
                )
                if (ytAssetMbps > bestMbps) bestMbps = ytAssetMbps
            }

            if (bestMbps < 0.5 && cancelFlag?.get() != true) {
                val googleLibsMbps = downloadSingleUrlMbps(
                    urlStr = "https://ajax.googleapis.com/ajax/libs/threejs/r128/three.min.js",
                    proxy = proxy,
                    maxBytes = 1_200_000L,
                    connectTimeoutMs = 2600,
                    readTimeoutMs = 2600,
                    maxDurationMs = 2800L,
                    cancelFlag = cancelFlag
                )
                if (googleLibsMbps > bestMbps) bestMbps = googleLibsMbps
            }

            if (bestMbps < 0.2 && cancelFlag?.get() != true) {
                val ytImgMbps = downloadSingleUrlMbps(
                    urlStr = "https://i.ytimg.com/vi/aqz-KE-bpKQ/maxresdefault.jpg",
                    proxy = proxy,
                    maxBytes = 500_000L,
                    connectTimeoutMs = 2500,
                    readTimeoutMs = 2500,
                    maxDurationMs = 2400L,
                    cancelFlag = cancelFlag
                )
                if (ytImgMbps > bestMbps) bestMbps = ytImgMbps
            }

            // 2. Контрольный CDN-поток (jsDelivr + Cloudflare с корректным Referer)
            if (cancelFlag?.get() != true) {
                val jsDelivrMbps = downloadSingleUrlMbps(
                    urlStr = "https://cdn.jsdelivr.net/npm/monaco-editor@0.45.0/min/vs/editor/editor.main.js",
                    proxy = proxy,
                    maxBytes = 2_200_000L,
                    connectTimeoutMs = 2600,
                    readTimeoutMs = 2800,
                    maxDurationMs = 3000L,
                    cancelFlag = cancelFlag
                )
                if (jsDelivrMbps > bestMbps) bestMbps = jsDelivrMbps
            }

            if (bestMbps < 0.5 && cancelFlag?.get() != true) {
                val cfMbps = downloadSingleUrlMbps(
                    urlStr = SPEED_TEST_URL,
                    proxy = proxy,
                    maxBytes = 2_200_000L,
                    connectTimeoutMs = 2600,
                    readTimeoutMs = 2800,
                    maxDurationMs = 3000L,
                    cancelFlag = cancelFlag
                )
                if (cfMbps > bestMbps) bestMbps = cfMbps
            }

            return bestMbps
        }
    }

    private var activeProcess: Process? = null
    private var elevatedPid: Long? = null
    private var activeSignature: String = ""
    @Volatile
    var isRunning: Boolean = false
        private set
    @Volatile
    var statusText: String = "Отключён (рек. v$RECOMMENDED_VERSION)"
        private set

    fun isProcessAlive(): Boolean {
        val directAlive = activeProcess?.isAlive == true
        val elevAlive = elevatedPid?.let { pid ->
            runCatching { ProcessHandle.of(pid).map { it.isAlive }.orElse(false) }.getOrDefault(false)
        } == true
        val alive = directAlive || elevAlive
        if (!alive && isRunning) {
            activeProcess = null
            elevatedPid = null
            isRunning = false
            statusText = "Остановлен"
        }
        return alive
    }

    /**
     * Если пользователь указал родительскую папку (или архив v0.6.1 распаковался в zapret/zapret-discord-youtube-2.0.0),
     * автоматически находит реальную корневую папку zapret с general*.bat и bin/winws*.exe.
     */
    fun resolveEffectiveDir(dir: File): File {
        if (!dir.exists() || !dir.isDirectory) return dir
        val hasBatHere = dir.listFiles { f ->
            f.isFile && f.name.lowercase().endsWith(".bat") && f.name.lowercase().startsWith("general")
        }?.isNotEmpty() == true
        if (hasBatHere || File(dir, "bin/winws2.exe").exists() || File(dir, "bin/winws.exe").exists() ||
            File(dir, "bin/nfqws").exists() || File(dir, "bin/nfqws2").exists()
        ) {
            return dir
        }
        val child = dir.listFiles { f -> f.isDirectory }
            ?.sortedByDescending { it.name.lowercase().startsWith("zapret") }
            ?.firstOrNull { sub ->
                sub.listFiles { f ->
                    f.isFile && f.name.lowercase().endsWith(".bat") && f.name.lowercase().startsWith("general")
                }?.isNotEmpty() == true || File(sub, "bin/winws2.exe").exists() || File(sub, "bin/winws.exe").exists() ||
                    File(sub, "bin/nfqws").exists() || File(sub, "bin/nfqws2").exists()
            }
        return child ?: dir
    }

    private fun cleanupStrayBackupDirs(dir: File) {
        runCatching {
            if (!dir.exists() || !dir.isDirectory) return
            dir.listFiles { f -> f.isDirectory && f.name.startsWith("mw_zapret_bak_", ignoreCase = true) }
                ?.forEach { bak -> runCatching { bak.deleteRecursively() } }
        }
    }

    fun readInstalledVersion(dir: File): String {
        cleanupStrayBackupDirs(dir)
        val eff = resolveEffectiveDir(dir)
        if (eff != dir) cleanupStrayBackupDirs(eff)
        val candidates = listOf(File(eff, VERSION_FILE_NAME), File(dir, VERSION_FILE_NAME))
        for (vf in candidates) {
            if (vf.exists()) {
                val txt = runCatching { vf.readText(Charsets.UTF_8).trim() }.getOrDefault("")
                    .removePrefix("v").removePrefix("V").trim()
                if (txt.isNotEmpty() && txt[0].isDigit()) return txt
            }
        }
        val serviceBat = File(eff, "service.bat")
        if (serviceBat.exists()) {
            val batVer = runCatching {
                val content = serviceBat.readText(Charsets.UTF_8)
                Regex("LOCAL_VERSION[ \t]*=[ \t]*([0-9][0-9A-Za-z._-]*)", RegexOption.IGNORE_CASE)
                    .find(content)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            }.getOrDefault("")
            if (batVer.isNotEmpty()) return batVer
        }
        val m = Regex("zapret-discord-youtube-([0-9]+\\.[0-9]+(?:\\.[0-9A-Za-z-]+)?)", RegexOption.IGNORE_CASE).find(eff.name)
        if (m != null) return m.groupValues[1]
        return if (eff.exists() && listStrategies(eff).isNotEmpty()) "версия не определена" else "не установлен"
    }

    fun listStrategies(dir: File): List<ZapretStrategyItem> {
        val eff = resolveEffectiveDir(dir)
        if (!eff.exists() || !eff.isDirectory) return emptyList()
        val files = eff.listFiles { f ->
            f.isFile && f.name.lowercase().endsWith(".bat") && f.name.lowercase().startsWith("general")
        }?.sortedBy { it.name.lowercase() } ?: return emptyList()

        return files.mapNotNull { bat ->
            val args = parseBatWinwsArgs(bat, eff)
            if (args.isEmpty()) null
            else ZapretStrategyItem(
                fileName = bat.name,
                displayName = bat.name.removeSuffix(".bat"),
                winwsArgs = args
            )
        }
    }

    /**
     * Извлекает аргументы запуска winws.exe / winws2.exe из general*.bat,
     * раскрывая %LUA%, %BIN%, %LISTS%, %YoutubeWSOptions%, %YoutubeWSProfile%, %GameFilter*%
     * и любые переменные set "VAR=VAL" из батника с относительными путями от корня zapretDir.
     */
    fun parseBatWinwsArgs(batFile: File, zapretDir: File): List<String> {
        val raw = runCatching { batFile.readText(Charsets.UTF_8) }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        val joined = raw.replace("\r\n", "\n")
            .replace(Regex("\\^\\s*\n"), " ")
        val lines = joined.lines()
        val cmdLine = lines.firstOrNull { line ->
            val low = line.lowercase()
            (low.contains("winws.exe") || low.contains("winws2.exe")) && !line.trimStart().startsWith("rem ") && !line.trimStart().startsWith("::")
        } ?: return emptyList()

        val afterExe = cmdLine.substringAfter("winws2.exe", cmdLine.substringAfter("winws.exe", "")).trim()
            .removePrefix("\"").trim()
            .substringBefore("&&").trim()
        if (afterExe.isEmpty()) return emptyList()

        val sep = File.separator
        val binRel = "bin$sep"
        val listsRel = "lists$sep"
        val luaRel = when {
            File(zapretDir, "lua").isDirectory -> "lua$sep"
            File(zapretDir, "bin/lua").isDirectory -> "bin${sep}lua$sep"
            File(zapretDir, "bin/blobs.lua").exists() || File(zapretDir, "bin/blobs.lua.gz").exists() -> "bin$sep"
            else -> "lua$sep"
        }

        // GameFilter из utils/game_filter.enabled (по умолчанию в Flowseal service.bat = "12")
        val gameFlagFile = File(zapretDir, "utils/game_filter.enabled")
        var gameMode = "disabled"
        var gameTcpRange = "1024-65535"
        var gameUdpRange = "1024-65535"
        if (gameFlagFile.exists()) {
            val flagLines = runCatching { gameFlagFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            if (flagLines.isEmpty()) {
                gameMode = "all"
            } else {
                for (fl in flagLines) {
                    val trimmed = fl.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                    val k = trimmed.substringBefore("=").trim().lowercase()
                    val v = trimmed.substringAfter("=", "").trim()
                    when (k) {
                        "mode" -> if (v.isNotEmpty()) gameMode = v.lowercase()
                        "all" -> gameMode = "all"
                        "tcp" -> {
                            if (v.isEmpty()) gameMode = "tcp" else gameTcpRange = v
                        }
                        "udp" -> {
                            if (v.isEmpty()) gameMode = "udp" else gameUdpRange = v
                        }
                    }
                }
            }
        }
        val gameFilterTcp = if (gameMode == "all" || gameMode == "tcp") gameTcpRange else "12"
        val gameFilterUdp = if (gameMode == "all" || gameMode == "udp") gameUdpRange else "12"
        val gameFilterAll = if (gameMode != "disabled") "1024-65535" else "12"

        // YoutubeWS из utils/youtube_ws.enabled (по умолчанию в Flowseal v2.0.0 service.bat = "ws-disorder")
        val ytWsFile = File(zapretDir, "utils/youtube_ws.enabled")
        val ytWsMode = if (ytWsFile.exists()) {
            runCatching {
                ytWsFile.readLines(Charsets.UTF_8)
                    .firstOrNull { it.trim().startsWith("mode=", ignoreCase = true) }
                    ?.substringAfter("=")?.trim()?.ifBlank { "ws-disorder" }
            }.getOrNull() ?: "ws-disorder"
        } else {
            "ws-disorder"
        }
        val hasWsLua = File(zapretDir, "${luaRel}wssize-compensate.lua").exists() &&
            File(zapretDir, "${luaRel}wssize-retry.lua").exists()
        val (youtubeWsOptions, youtubeWsProfile) = if (hasWsLua && !ytWsMode.equals("disabled", ignoreCase = true)) {
            val actions = when (ytWsMode.lowercase()) {
                "ws-fake" -> "--lua-desync=fake:blob=gz:tcp_seq=-10000:tcp_ack=-66000:ip_id=zero:repeats=5 --lua-desync=multidisorder:pos=1,midsld:ip_id=zero"
                "ws-disorder2" -> "--lua-desync=multidisorder:pos=1,sld+2,midsld+2,endhost-3:ip_id=zero"
                else -> "--lua-desync=multidisorder:pos=1,midsld-1:ip_id=zero"
            }
            val extra = if (ytWsMode.equals("ws-fake", ignoreCase = true)) " --blob=gz:0x00000000" else ""
            val opts = "--wf-tcp-empty=1 --ipcache-hostname=1 --lua-init=@\"${luaRel}wssize-compensate.lua\" --lua-init=@\"${luaRel}wssize-retry.lua\"$extra"
            val prof = "--name=GooglevideoWS --filter-tcp=443 --hostlist-domains=googlevideo.com --payload=all --in-range=-s1 --lua-desync=wssize_first_retry --lua-desync=wssize_compensate --in-range=x --lua-desync=wssize:wsize=1:scale=1 --payload=tls_client_hello $actions --new"
            opts to prof
        } else {
            "" to ""
        }

        // Парсим дополнительные set "VAR=VAL" из самого .bat файла
        val customVars = linkedMapOf<String, String>()
        val setRegex = Regex("^\\s*set\\s+\"?([A-Za-z0-9_]+)=(.*?)\"?\\s*$", RegexOption.IGNORE_CASE)
        for (line in lines) {
            if (line === cmdLine) break
            val m = setRegex.matchEntire(line) ?: continue
            val k = m.groupValues[1]
            val v = m.groupValues[2].trim().removeSurrounding("\"")
            if (k.uppercase() !in setOf("BIN", "LISTS", "LUA", "GAMEFILTER", "GAMEFILTERTCP", "GAMEFILTERUDP", "YOUTUBEWSOPTIONS", "YOUTUBEWSPROFILE")) {
                customVars[k] = v
                    .replace("%~dp0", "", ignoreCase = true)
                    .replace("%BIN%", binRel, ignoreCase = true)
                    .replace("%LISTS%", listsRel, ignoreCase = true)
                    .replace("%LUA%", luaRel, ignoreCase = true)
            }
        }

        var resolved = afterExe
            .replace("%YoutubeWSOptions%", youtubeWsOptions, ignoreCase = true)
            .replace("%YoutubeWSProfile%", youtubeWsProfile, ignoreCase = true)
            .replace("%LUA%", luaRel, ignoreCase = true)
            .replace("%BIN%", binRel, ignoreCase = true)
            .replace("%LISTS%", listsRel, ignoreCase = true)
            .replace("%~dp0", "", ignoreCase = true)
            .replace("%GameFilterTCP%", gameFilterTcp, ignoreCase = true)
            .replace("%GameFilterUDP%", gameFilterUdp, ignoreCase = true)
            .replace("%GameFilter%", gameFilterAll, ignoreCase = true)
            .replace("..\\lua\\", luaRel, ignoreCase = true)
            .replace("../lua/", luaRel, ignoreCase = true)

        for ((k, v) in customVars) {
            resolved = resolved.replace("%$k%", v, ignoreCase = true)
        }
        // На случай неизвестных пустых batch-переменных вида %SomeVar% убираем остаточные плейсхолдеры
        resolved = Regex("%[A-Za-z0-9_~]+%").replace(resolved, "")

        return splitShellArgs(resolved)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("2>nul", true) && !it.equals(">nul", true) }
    }

    private fun ensureReferencedListFiles(effDir: File, args: List<String>) {
        val listsDir = File(effDir, "lists")
        if (!listsDir.exists()) runCatching { listsDir.mkdirs() }
        // В соответствии с service.bat (:load_user_lists) пользовательские списки не должны быть 0-байтными пустыми файлами
        val defaultUserFiles = mapOf(
            "ipset-exclude-user.txt" to "203.0.113.113/32\n",
            "list-general-user.txt" to "# Never leave this file empty\ndomain.example.abc\n",
            "list-exclude-user.txt" to "domain.example.abc\n"
        )
        for ((name, defaultContent) in defaultUserFiles) {
            val f = File(listsDir, name)
            if (!f.exists() || f.length() == 0L) {
                runCatching { f.writeText(defaultContent, Charsets.UTF_8) }
            }
        }
        val prefixes = listOf("--ipset-exclude=", "--ipset=", "--hostlist-exclude=", "--hostlist=")
        for (arg in args) {
            val matchedPrefix = prefixes.firstOrNull { arg.startsWith(it, ignoreCase = true) } ?: continue
            val rawPath = arg.substring(matchedPrefix.length).trim().trim('"')
            if (rawPath.isBlank()) continue
            val target = if (File(rawPath).isAbsolute) File(rawPath) else File(effDir, rawPath)
            if (!target.exists() || target.length() == 0L) {
                runCatching {
                    target.parentFile?.mkdirs()
                    val fallback = if (matchedPrefix.contains("ipset", ignoreCase = true)) "203.0.113.113/32\n" else "domain.example.abc\n"
                    target.writeText(fallback, Charsets.UTF_8)
                }
            }
        }
        // Автовосстановление недостающих lua-скриптов (--lua-init=@lua/blobs.lua и др.), если папка lua/ была повреждена
        val luaPrefix = "--lua-init=@"
        for (arg in args) {
            if (!arg.startsWith(luaPrefix, ignoreCase = true)) continue
            val rawLuaPath = arg.substring(luaPrefix.length).trim().trim('"').removePrefix("/").removePrefix("\\")
            if (rawLuaPath.isBlank()) continue
            val targetLua = if (File(rawLuaPath).isAbsolute) File(rawLuaPath) else File(effDir, rawLuaPath)
            if (!targetLua.exists() && !File("${targetLua.path}.gz").exists()) {
                val luaFileName = targetLua.name
                val verTag = readInstalledVersion(effDir).takeIf { it.firstOrNull()?.isDigit() == true } ?: RECOMMENDED_VERSION
                val rawUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$verTag/lua/$luaFileName"
                runCatching {
                    targetLua.parentFile?.mkdirs()
                    val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 8000
                        setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
                    }
                    if (conn.responseCode in 200..299) {
                        conn.inputStream.use { inp ->
                            FileOutputStream(targetLua).use { out -> inp.copyTo(out) }
                        }
                    }
                    conn.disconnect()
                }
            }
        }
    }

    private fun splitShellArgs(input: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in input) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch.isWhitespace() && !inQuotes -> {
                    if (cur.isNotEmpty()) {
                        out.add(cur.toString())
                        cur.setLength(0)
                    }
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    fun shouldRun(settings: DesktopSettings, rawYaml: String = ""): Boolean =
        settings.byeDpiEnabled && settings.isZapretActiveStrategy

    fun syncRuleHosts(dir: File, rawYaml: String) {
        val eff = resolveEffectiveDir(dir)
        val listsDir = File(eff, "lists")
        if (!listsDir.exists()) return
        val hosts = (DesktopYamlHelper.extractDomainsRoutedTo(rawYaml, "ByeDPI") +
            DesktopYamlHelper.extractDomainsRoutedTo(rawYaml, PROXY_NAME)).distinct()
        if (hosts.isEmpty()) return
        runCatching {
            File(listsDir, "mw-rules-hosts.txt").writeText(hosts.joinToString("\n") + "\n", Charsets.UTF_8)
        }
    }

    @Synchronized
    fun startIfActive(settings: DesktopSettings, rawYaml: String, onLog: (String, String) -> Unit): Boolean {
        val eff = resolveEffectiveDir(settings.resolvedZapretDir())
        if (!settings.byeDpiEnabled || !settings.isZapretActiveStrategy) {
            stop(silent = true)
            statusText = if (settings.byeDpiEnabled) {
                "Неактивен (выбрана стратегия ByeDPI)"
            } else {
                "Отключён (${formatVersionTag(readInstalledVersion(eff))})"
            }
            return false
        }
        val strategies = listStrategies(eff)
        val chosen = strategies.firstOrNull { it.fileName.equals(settings.zapretStrategy, ignoreCase = true) }
            ?: strategies.firstOrNull()
        if (chosen == null) {
            stop(silent = true)
            statusText = "Стратегии не найдены в ${eff.name}"
            onLog("WARN", "Zapret: не найдены файлы general*.bat в ${eff.absolutePath}")
            return false
        }
        syncRuleHosts(eff, rawYaml)
        val sig = "${eff.absolutePath}|${chosen.fileName}"
        if (isProcessAlive() && activeSignature == sig) {
            return true
        }
        return startStrategy(eff, chosen, onLog)
    }

    private fun quoteWindowsArg(arg: String): String {
        if (arg.none { it.isWhitespace() || it == '"' || it == '(' || it == ')' || it == ';' }) return arg
        return "\"" + arg.replace("\"", "\\\"") + "\""
    }

    private fun exeBaseName(ph: ProcessHandle): String {
        val raw = ph.info().command().orElse("").trim()
        if (raw.isEmpty()) return ""
        val fileName = raw.substringAfterLast('\\').substringAfterLast('/').lowercase()
        return fileName.removeSuffix(".exe")
    }

    private fun isWindowsServiceRunning(serviceName: String): Boolean {
        if (!DesktopPlatform.isWindows) return false
        return runCatching {
            val p = ProcessBuilder("sc.exe", "query", serviceName)
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
            out.contains("RUNNING", ignoreCase = true)
        }.getOrDefault(false)
    }

    /**
     * Обнаруживает и останавливает сторонние/зависшие процессы winws/winws2/nfqws и службы zapret.
     * Возвращает пару (оставшиеся повышенные PID, запущенные службы Windows), чтобы при запуске через UAC
     * остановить их в одном общем окне UAC вместе с запуском нового процесса.
     */
    fun stopConflictingZapretInstances(
        onLog: (String, String) -> Unit,
        allowElevation: Boolean = true
    ): Pair<List<Long>, List<String>> {
        val ownPids = setOfNotNull(activeProcess?.pid(), elevatedPid)
        val targets = mutableListOf<Pair<ProcessHandle, String>>()
        runCatching {
            ProcessHandle.allProcesses().forEach { ph ->
                val pid = ph.pid()
                if (pid in ownPids || !ph.isAlive) return@forEach
                val base = exeBaseName(ph)
                if (base == "winws" || base == "winws2" || base == "nfqws") {
                    targets.add(ph to base)
                }
            }
        }
        val runningServices = if (DesktopPlatform.isWindows) {
            listOf("zapret", "zapret2", "winws", "winws2").filter { isWindowsServiceRunning(it) }
        } else {
            emptyList()
        }
        if (targets.isEmpty() && runningServices.isEmpty()) {
            return emptyList<Long>() to emptyList()
        }

        val stubbornPids = mutableListOf<Long>()
        for ((ph, base) in targets) {
            onLog("WARN", "Zapret: найден уже запущенный $base (PID ${ph.pid()}) — принудительная остановка...")
            runCatching { ph.destroy() }
        }
        if (targets.isNotEmpty()) Thread.sleep(120)
        for ((ph, _) in targets) {
            if (ph.isAlive) runCatching { ph.destroyForcibly() }
        }
        if (targets.isNotEmpty()) Thread.sleep(120)
        for ((ph, base) in targets) {
            if (ph.isAlive) {
                stubbornPids.add(ph.pid())
            } else {
                onLog("INFO", "Zapret: остановлен сторонний $base (PID ${ph.pid()})")
            }
        }

        if (DesktopPlatform.isWindows && allowElevation && (stubbornPids.isNotEmpty() || runningServices.isNotEmpty())) {
            val scriptFile = File(DesktopDirs.dataDir, "zapret-stop-conflicts.ps1")
            val ps = buildString {
                for (svc in runningServices) {
                    val safeSvc = svc.replace("'", "''")
                    append("Stop-Service -Name '$safeSvc' -Force -ErrorAction SilentlyContinue\n")
                    append("sc.exe stop '$safeSvc' | Out-Null\n")
                }
                for (pid in stubbornPids) {
                    append("Stop-Process -Id $pid -Force -ErrorAction SilentlyContinue\n")
                    append("taskkill.exe /F /PID $pid 2>\$null | Out-Null\n")
                }
                append("Get-Process -Name winws,winws2 -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue\n")
            }
            runCatching { scriptFile.writeText(ps, Charsets.UTF_8) }
            if (runningServices.isNotEmpty()) {
                onLog("WARN", "Zapret: остановка конфликтующих служб Windows: ${runningServices.joinToString(", ")}")
            }
            val cmd = if (DesktopPlatform.isAdmin) {
                listOf(
                    "powershell.exe", "-ExecutionPolicy", "Bypass", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                    "-File", scriptFile.absolutePath
                )
            } else {
                val safeScript = scriptFile.absolutePath.replace("'", "''")
                listOf(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                    "-Command", "Start-Process powershell.exe -ArgumentList '-ExecutionPolicy','Bypass','-NoProfile','-WindowStyle','Hidden','-File','$safeScript' -Verb RunAs -WindowStyle Hidden -Wait"
                )
            }
            runCatching {
                val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
                p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
            }
            Thread.sleep(250)
            return emptyList<Long>() to emptyList()
        } else if (DesktopPlatform.isLinux && allowElevation && stubbornPids.isNotEmpty()) {
            runCatching {
                val p = ProcessBuilder(listOf("pkexec", "kill", "-9") + stubbornPids.map { it.toString() })
                    .redirectErrorStream(true).start()
                p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)
            }
            Thread.sleep(200)
            return emptyList<Long>() to emptyList()
        }

        if (targets.isNotEmpty() && stubbornPids.isEmpty()) {
            Thread.sleep(200)
        }
        return stubbornPids to runningServices
    }

    private fun startElevatedWindows(
        exe: File,
        effDir: File,
        strategy: ZapretStrategyItem,
        conflictingPids: List<Long>,
        conflictingServices: List<String>,
        onLog: (String, String) -> Unit
    ): Boolean {
        val argStr = strategy.winwsArgs.joinToString(" ") { quoteWindowsArg(it) }
        val scriptFile = File(DesktopDirs.dataDir, "zapret-elevate.ps1")
        val pidOutFile = File(DesktopDirs.dataDir, "zapret-elevate.pid")
        val hasConflicts = conflictingPids.isNotEmpty() || conflictingServices.isNotEmpty()

        val pid: Long?
        if (!hasConflicts) {
            val psScript = buildString {
                append("\$ErrorActionPreference = 'Stop'\n")
                append("\$exe = '").append(exe.absolutePath.replace("'", "''")).append("'\n")
                append("\$wd = '").append(effDir.absolutePath.replace("'", "''")).append("'\n")
                append("\$argLine = '").append(argStr.replace("'", "''")).append("'\n")
                append("\$p = Start-Process -FilePath \$exe -ArgumentList \$argLine -WorkingDirectory \$wd -Verb RunAs -WindowStyle Hidden -PassThru\n")
                append("Write-Output \$p.Id\n")
            }
            scriptFile.writeText(psScript, Charsets.UTF_8)
            onLog("INFO", "Zapret: запрос прав администратора (UAC) для ${strategy.displayName}...")
            val launcher = ProcessBuilder(
                "powershell.exe", "-ExecutionPolicy", "Bypass", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-File", scriptFile.absolutePath
            ).redirectErrorStream(true).start()
            val out = launcher.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
            launcher.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
            if (launcher.exitValue() != 0) {
                statusText = "Запрос UAC отклонён пользователем"
                onLog("WARN", "Zapret: не получены права администратора (UAC): ${out.take(180)}")
                return false
            }
            pid = out.lines().mapNotNull { it.trim().toLongOrNull() }.lastOrNull()
        } else {
            // Единый запрос UAC: сначала останавливаем сторонние службы/процессы zapret/winws, затем запускаем наш экземпляр
            runCatching { pidOutFile.delete() }
            val workerFile = File(DesktopDirs.dataDir, "zapret-elevate-worker.ps1")
            val workerPs = buildString {
                append("\$ErrorActionPreference = 'Continue'\n")
                for (svc in conflictingServices) {
                    val safeSvc = svc.replace("'", "''")
                    append("Stop-Service -Name '$safeSvc' -Force -ErrorAction SilentlyContinue\n")
                    append("sc.exe stop '$safeSvc' | Out-Null\n")
                }
                for (cpid in conflictingPids) {
                    append("Stop-Process -Id $cpid -Force -ErrorAction SilentlyContinue\n")
                    append("taskkill.exe /F /PID $cpid 2>\$null | Out-Null\n")
                }
                append("Get-Process -Name winws,winws2 -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue\n")
                append("Start-Sleep -Milliseconds 250\n")
                append("\$exe = '").append(exe.absolutePath.replace("'", "''")).append("'\n")
                append("\$wd = '").append(effDir.absolutePath.replace("'", "''")).append("'\n")
                append("\$argLine = '").append(argStr.replace("'", "''")).append("'\n")
                append("\$p = Start-Process -FilePath \$exe -ArgumentList \$argLine -WorkingDirectory \$wd -WindowStyle Hidden -PassThru\n")
                append("Set-Content -Path '").append(pidOutFile.absolutePath.replace("'", "''")).append("' -Value \$p.Id -NoNewline\n")
            }
            workerFile.writeText(workerPs, Charsets.UTF_8)
            val safeWorker = workerFile.absolutePath.replace("'", "''")
            val psScript = "Start-Process powershell.exe -ArgumentList '-ExecutionPolicy','Bypass','-NoProfile','-WindowStyle','Hidden','-File','$safeWorker' -Verb RunAs -WindowStyle Hidden -Wait\n"
            scriptFile.writeText(psScript, Charsets.UTF_8)
            onLog("WARN", "Zapret: остановка конфликтующих winws/служб и запуск ${strategy.displayName} через единый запрос UAC...")
            val launcher = ProcessBuilder(
                "powershell.exe", "-ExecutionPolicy", "Bypass", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-File", scriptFile.absolutePath
            ).redirectErrorStream(true).start()
            val out = launcher.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
            launcher.waitFor(25, java.util.concurrent.TimeUnit.SECONDS)
            if (launcher.exitValue() != 0) {
                statusText = "Запрос UAC отклонён пользователем"
                onLog("WARN", "Zapret: не получены права администратора (UAC): ${out.take(180)}")
                return false
            }
            pid = runCatching { pidOutFile.readText(Charsets.UTF_8).trim().toLongOrNull() }.getOrNull()
        }

        Thread.sleep(350)
        val alive = pid != null && ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
        if (!alive) {
            statusText = "Zapret завершился сразу после UAC"
            onLog("ERROR", "Zapret (${exe.name}) завершился после UAC-запуска — проверьте стратегию ${strategy.displayName}")
            return false
        }
        elevatedPid = pid
        activeSignature = "${effDir.absolutePath}|${strategy.fileName}"
        isRunning = true
        val ver = readInstalledVersion(effDir)
        statusText = "Активен (UAC) · ${strategy.displayName} (v$ver)"
        onLog("INFO", "Zapret запущен с правами администратора (PID $pid): ${strategy.displayName} (v$ver)")
        return true
    }

    @Synchronized
    fun startStrategy(
        dir: File,
        strategy: ZapretStrategyItem,
        onLog: (String, String) -> Unit,
        skipConflictScan: Boolean = false
    ): Boolean {
        stop(silent = true)
        val effDir = resolveEffectiveDir(dir)
        ensureReferencedListFiles(effDir, strategy.winwsArgs)
        return try {
            if (DesktopPlatform.isWindows) {
                val winws2 = File(effDir, "bin/winws2.exe")
                val winws = File(effDir, "bin/winws.exe")
                val exe = when {
                    winws2.exists() -> winws2
                    winws.exists() -> winws
                    else -> {
                        statusText = "winws.exe / winws2.exe не найден в ${effDir.absolutePath}"
                        onLog("ERROR", "Zapret: $statusText")
                        return false
                    }
                }
                if (!DesktopPlatform.isAdmin) {
                    val (stubbornPids, runningServices) = if (skipConflictScan) {
                        emptyList<Long>() to emptyList()
                    } else {
                        stopConflictingZapretInstances(onLog, allowElevation = false)
                    }
                    return startElevatedWindows(exe, effDir, strategy, stubbornPids, runningServices, onLog)
                }
                if (!skipConflictScan) {
                    stopConflictingZapretInstances(onLog, allowElevation = true)
                }
            } else if (DesktopPlatform.isLinux) {
                if (!skipConflictScan) {
                    stopConflictingZapretInstances(onLog, allowElevation = true)
                }
                return startLinuxNfqws(effDir, strategy, onLog)
            }
            val cmd = buildLaunchCommand(effDir, strategy)
            if (cmd.isEmpty()) {
                statusText = "winws.exe не найден в ${effDir.absolutePath}"
                onLog("ERROR", "Zapret: $statusText")
                return false
            }
            val pb = ProcessBuilder(cmd).directory(effDir)
            pb.environment()["EXEDIR"] = File(effDir, "bin").absolutePath
            pb.redirectErrorStream(true)
            val proc = pb.start()
            for (step in 0 until 4) {
                Thread.sleep(40)
                if (!proc.isAlive) break
            }
            if (!proc.isAlive) {
                val errOut = runCatching { proc.inputStream.bufferedReader().readText().take(420) }.getOrDefault("")
                statusText = "Ошибка запуска Zapret"
                onLog("ERROR", "Zapret завершился сразу: $errOut")
                return false
            }
            Thread {
                runCatching { proc.inputStream.use { inp -> val buf = ByteArray(4096); while (inp.read(buf) >= 0) {} } }
            }.apply { isDaemon = true; name = "zapret-stdout-drain" }.start()
            activeProcess = proc
            activeSignature = "${effDir.absolutePath}|${strategy.fileName}"
            isRunning = true
            val ver = readInstalledVersion(effDir)
            statusText = "Активен · ${strategy.displayName} (v$ver)"
            onLog("INFO", "Zapret запущен: ${strategy.displayName} (v$ver)")
            true
        } catch (t: Throwable) {
            statusText = "Ошибка: ${t.message ?: t.javaClass.simpleName}"
            onLog("ERROR", "Zapret сбой запуска: $statusText")
            false
        }
    }

    private fun resolveLinuxNfqwsBinary(dir: File): File? {
        val candidates = listOf(
            File(dir, "bin/nfqws2"),
            File(dir, "bin/nfqws"),
            File(DesktopDirs.appDir, "zapret/bin/nfqws2"),
            File(DesktopDirs.appDir, "zapret/bin/nfqws"),
            File(DesktopDirs.appDir, "bin/nfqws2"),
            File(DesktopDirs.appDir, "bin/nfqws"),
            File("/usr/bin/nfqws2"),
            File("/usr/bin/nfqws"),
            File("/usr/local/bin/nfqws2"),
            File("/usr/local/bin/nfqws"),
            File("/opt/zapret/nfq/nfqws")
        )
        val found = candidates.firstOrNull { it.isFile }
        if (found != null && !found.canExecute()) {
            runCatching { found.setExecutable(true) }
        }
        return found?.takeIf { it.isFile && it.canExecute() }
    }

    private fun parseLinuxQueuePorts(args: List<String>): Pair<List<String>, List<String>> {
        val tcpPorts = LinkedHashSet<String>()
        val udpPorts = LinkedHashSet<String>()
        for (a in args) {
            if (a.startsWith("--wf-tcp=", ignoreCase = true)) {
                a.substringAfter("=").split(",").map { it.trim() }
                    .filter { it.matches(Regex("^\\d+(-\\d+)?$")) }
                    .forEach { tcpPorts.add(it) }
            } else if (a.startsWith("--wf-udp=", ignoreCase = true)) {
                a.substringAfter("=").split(",").map { it.trim() }
                    .filter { it.matches(Regex("^\\d+(-\\d+)?$")) }
                    .forEach { udpPorts.add(it) }
            }
        }
        if (tcpPorts.isEmpty()) {
            tcpPorts.add("80"); tcpPorts.add("443")
        }
        if (udpPorts.isEmpty()) {
            udpPorts.add("443"); udpPorts.add("50000-50100")
        }
        return tcpPorts.toList() to udpPorts.toList()
    }

    private fun startLinuxNfqws(
        effDir: File,
        strategy: ZapretStrategyItem,
        onLog: (String, String) -> Unit
    ): Boolean {
        val exe = resolveLinuxNfqwsBinary(effDir)
        if (exe == null) {
            statusText = "nfqws не найден (установите пакет zapret или обновите модуль)"
            onLog("ERROR", "Zapret (Linux): $statusText")
            return false
        }
        val (tcpPorts, udpPorts) = parseLinuxQueuePorts(strategy.winwsArgs)
        val translatedArgs = strategy.winwsArgs
            .filterNot { it.startsWith("--wf-", ignoreCase = true) }
            .map { arg -> arg.replace('\\', '/') }
        fun shQ(s: String): String = "'" + s.replace("'", "'\\''") + "'"
        val argsJoined = translatedArgs.joinToString(" ") { shQ(it) }
        val nftTcpSet = tcpPorts.joinToString(", ")
        val nftUdpSet = udpPorts.joinToString(", ")
        val iptTcpSpec = tcpPorts.joinToString(",") { it.replace('-', ':') }
        val iptUdpSpec = udpPorts.joinToString(",") { it.replace('-', ':') }
        val runDir = File(DesktopDirs.dataDir, "zapret-linux").apply { mkdirs() }
        val pidFile = File(runDir, "nfqws.pid")
        val scriptFile = File(runDir, "run-nfqws.sh")
        runCatching { pidFile.delete() }

        val scriptBody = """
            |#!/usr/bin/env sh
            |set -u
            |QNUM=200
            |PID_FILE=${shQ(pidFile.absolutePath)}
            |cleanup() {
            |    if [ -n "${'$'}{NFQ_PID:-}" ]; then
            |        kill -TERM "${'$'}NFQ_PID" 2>/dev/null || true
            |        wait "${'$'}NFQ_PID" 2>/dev/null || true
            |    fi
            |    if command -v nft >/dev/null 2>&1; then
            |        nft delete table inet mw_zapret 2>/dev/null || true
            |    fi
            |    if command -v iptables >/dev/null 2>&1; then
            |        iptables -t mangle -D OUTPUT -j MW_ZAPRET 2>/dev/null || true
            |        iptables -t mangle -F MW_ZAPRET 2>/dev/null || true
            |        iptables -t mangle -X MW_ZAPRET 2>/dev/null || true
            |    fi
            |    rm -f "${'$'}PID_FILE" 2>/dev/null || true
            |}
            |trap cleanup EXIT INT TERM HUP
            |if command -v nft >/dev/null 2>&1; then
            |    nft delete table inet mw_zapret 2>/dev/null || true
            |    nft -f - << 'EOF_NFT'
            |table inet mw_zapret {
            |    chain output {
            |        type filter hook output priority mangle; policy accept;
            |        oifname "lo" return
            |        mark and 0x40000000 != 0 return
            |        tcp dport { $nftTcpSet } ct original packets 1-12 queue num 200 bypass
            |        udp dport { $nftUdpSet } ct original packets 1-12 queue num 200 bypass
            |    }
            |}
            |EOF_NFT
            |elif command -v iptables >/dev/null 2>&1; then
            |    iptables -t mangle -D OUTPUT -j MW_ZAPRET 2>/dev/null || true
            |    iptables -t mangle -F MW_ZAPRET 2>/dev/null || true
            |    iptables -t mangle -X MW_ZAPRET 2>/dev/null || true
            |    iptables -t mangle -N MW_ZAPRET
            |    iptables -t mangle -A MW_ZAPRET -o lo -j RETURN
            |    iptables -t mangle -A MW_ZAPRET -m mark --mark 0x40000000/0x40000000 -j RETURN
            |    iptables -t mangle -A MW_ZAPRET -p tcp -m multiport --dports $iptTcpSpec -m connbytes --connbytes-dir=original --connbytes-mode=packets --connbytes 1:12 -j NFQUEUE --queue-num 200 --queue-bypass
            |    iptables -t mangle -A MW_ZAPRET -p udp -m multiport --dports $iptUdpSpec -m connbytes --connbytes-dir=original --connbytes-mode=packets --connbytes 1:12 -j NFQUEUE --queue-num 200 --queue-bypass
            |    iptables -t mangle -I OUTPUT 1 -j MW_ZAPRET
            |else
            |    echo "ERROR: Не найден nft или iptables для перехвата NFQUEUE" >&2
            |    exit 3
            |fi
            |cd ${shQ(effDir.absolutePath)}
            |${shQ(exe.absolutePath)} --qnum=200 --dpi-desync-fwmark=0x40000000 $argsJoined &
            |NFQ_PID=${'$'}!
            |echo "${'$'}NFQ_PID" > "${'$'}PID_FILE"
            |wait "${'$'}NFQ_PID"
        """.trimMargin("|") + "\n"

        scriptFile.writeText(scriptBody, Charsets.UTF_8)
        scriptFile.setExecutable(true)

        val cmd = if (DesktopPlatform.isAdmin) {
            listOf("/bin/sh", scriptFile.absolutePath)
        } else {
            listOf("pkexec", "/bin/sh", scriptFile.absolutePath)
        }
        val pb = ProcessBuilder(cmd).directory(effDir)
        pb.redirectErrorStream(true)
        val proc = pb.start()
        val deadline = System.currentTimeMillis() + (if (DesktopPlatform.isAdmin) 2500L else 25_000L)
        while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive) break
            if (pidFile.exists() && pidFile.length() > 0L) break
            Thread.sleep(100L)
        }
        if (!proc.isAlive) {
            val errOut = runCatching { proc.inputStream.bufferedReader().readText().take(420) }.getOrDefault("")
            statusText = "Ошибка запуска Zapret (Linux nfqws)"
            onLog("ERROR", "Zapret (Linux) завершился сразу: $errOut")
            return false
        }
        elevatedPid = runCatching { pidFile.readText().trim().toLongOrNull() }.getOrNull()
        Thread {
            runCatching { proc.inputStream.use { inp -> val buf = ByteArray(4096); while (inp.read(buf) >= 0) {} } }
        }.apply { isDaemon = true; name = "zapret-linux-drain" }.start()
        activeProcess = proc
        activeSignature = "${effDir.absolutePath}|${strategy.fileName}"
        isRunning = true
        val ver = readInstalledVersion(effDir)
        statusText = "Активен (Linux nfqws) · ${strategy.displayName} (v$ver)"
        onLog("INFO", "Zapret (Linux nfqws + nftables/iptables) запущен: ${strategy.displayName} (v$ver)")
        return true
    }

    private fun buildLaunchCommand(dir: File, strategy: ZapretStrategyItem): List<String> {
        return if (DesktopPlatform.isWindows) {
            val winws2 = File(dir, "bin/winws2.exe")
            val winws = File(dir, "bin/winws.exe")
            val exe = when {
                winws2.exists() -> winws2
                winws.exists() -> winws
                else -> return emptyList()
            }
            listOf(exe.absolutePath) + strategy.winwsArgs
        } else {
            val exe = resolveLinuxNfqwsBinary(dir) ?: return emptyList()
            val translated = strategy.winwsArgs.filterNot { it.startsWith("--wf-") }
            listOf("pkexec", exe.absolutePath, "--qnum=200") + translated
        }
    }

    @Synchronized
    fun stop(silent: Boolean = false) {
        val p = activeProcess
        activeProcess = null
        val ep = elevatedPid
        elevatedPid = null
        activeSignature = ""
        isRunning = false
        if (p != null) {
            runCatching { p.destroy() }
            runCatching {
                if (!p.waitFor(800, java.util.concurrent.TimeUnit.MILLISECONDS) && p.isAlive) {
                    p.destroyForcibly()
                }
            }
        }
        if (ep != null) {
            runCatching {
                val ph = ProcessHandle.of(ep).orElse(null)
                if (ph != null && ph.isAlive) {
                    val killed = ph.destroy() || ph.destroyForcibly()
                    if (!killed && DesktopPlatform.isWindows) {
                        ProcessBuilder(
                            "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                            "-Command", "Start-Process taskkill -ArgumentList '/F','/PID','$ep' -Verb RunAs -WindowStyle Hidden -Wait"
                        ).start().waitFor(10, java.util.concurrent.TimeUnit.SECONDS)
                    } else if (!killed && DesktopPlatform.isLinux) {
                        val cleanupCmd = "kill -TERM $ep 2>/dev/null || true; nft delete table inet mw_zapret 2>/dev/null || true; iptables -t mangle -D OUTPUT -j MW_ZAPRET 2>/dev/null || true; iptables -t mangle -F MW_ZAPRET 2>/dev/null || true; iptables -t mangle -X MW_ZAPRET 2>/dev/null || true"
                        val runner = if (DesktopPlatform.isAdmin) listOf("/bin/sh", "-c", cleanupCmd)
                        else listOf("pkexec", "/bin/sh", "-c", cleanupCmd)
                        ProcessBuilder(runner).redirectErrorStream(true).start().waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
                    }
                }
            }
        }
        if (!silent) {
            statusText = "Остановлен"
        }
    }

    fun checkLatestVersion(dir: File): ZapretVersionInfo {
        val installed = readInstalledVersion(dir)
        val exists = dir.exists() && dir.isDirectory
        val res = DesktopUpdateManager.fetchLatestGitHubTagWithFailover("$REPO_OWNER/$REPO_NAME")
        return res.fold(
            onSuccess = { (tag, _, route) ->
                val cleanTag = tag.removePrefix("v").removePrefix("V")
                val newer = cleanTag.isNotBlank() && compareSemver(cleanTag, installed) > 0
                val viaNote = if (route.isNotBlank() && !route.equals("DIRECT", ignoreCase = true)) " (через $route)" else ""
                ZapretVersionInfo(
                    installedVersion = installed,
                    recommendedVersion = RECOMMENDED_VERSION,
                    latestVersion = cleanTag,
                    hasUpdate = newer,
                    folderExists = exists,
                    message = if (newer) "Доступна v$cleanTag (установлена $installed)$viaNote" else "Актуально: $installed (последняя v$cleanTag)$viaNote"
                )
            },
            onFailure = { t ->
                ZapretVersionInfo(installed, RECOMMENDED_VERSION, "", false, exists, t.message ?: "Ошибка проверки")
            }
        )
    }

    private fun resolveZipAssetUrl(version: String): String {
        val fallback = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$version/zapret-discord-youtube-$version.zip"
        return runCatching {
            val apiUrl = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/tags/$version"
            val conn = DesktopNetHelper.openConnectionWithFallback(
                startUrl = apiUrl,
                headers = mapOf(
                    "User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}",
                    "Accept" to "application/vnd.github+json"
                ),
                connectTimeoutMs = 10_000,
                readTimeoutMs = 12_000
            )
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val arr = JSONObject(body).optJSONArray("assets")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val a = arr.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        val dl = a.optString("browser_download_url", "")
                        if (name.endsWith(".zip", ignoreCase = true) && dl.isNotBlank()) {
                            return@runCatching dl
                        }
                    }
                }
            } else {
                conn.disconnect()
            }
            fallback
        }.getOrDefault(fallback)
    }

    private fun downloadZipReliably(url: String, destFile: File, onProgress: (String) -> Unit) {
        var lastError: Throwable? = null
        for (attempt in 1..3) {
            try {
                if (destFile.exists()) destFile.delete()
                val activeConn = DesktopNetHelper.openConnectionWithFallback(
                    startUrl = url,
                    headers = mapOf(
                        "User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}",
                        "Accept" to "application/octet-stream, */*"
                    ),
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 45_000,
                    preferLocalProxy = attempt > 1
                )
                try {
                    if (activeConn.responseCode !in 200..299) {
                        error("HTTP ${activeConn.responseCode}")
                    }
                    val expectedLen = activeConn.contentLengthLong
                    var downloaded = 0L
                    var lastReportMs = 0L
                    activeConn.inputStream.use { input ->
                        FileOutputStream(destFile).use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs > 300L) {
                                    lastReportMs = now
                                    val kb = downloaded / 1024L
                                    if (expectedLen > 0L) {
                                        val totalKb = expectedLen / 1024L
                                        onProgress("Загрузка Zapret: $kb / $totalKb КБ...")
                                    } else {
                                        onProgress("Загрузка Zapret: $kb КБ...")
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                    if (expectedLen > 0L && downloaded < expectedLen) {
                        error("Архив скачан не полностью ($downloaded / $expectedLen байт)")
                    }
                    if (downloaded < 64L * 1024L) {
                        error("Повреждённый архив Zapret ($downloaded байт)")
                    }
                    return
                } finally {
                    activeConn.disconnect()
                }
            } catch (t: Throwable) {
                lastError = t
                if (attempt < 3) {
                    onProgress("Повтор загрузки Zapret (попытка ${attempt + 1}/3)...")
                    runCatching { Thread.sleep(900L * attempt) }
                }
            }
        }
        throw lastError ?: IllegalStateException("Не удалось скачать архив Zapret")
    }

    // Скачивает и распаковывает выбранную версию (рекомендуемую 2.0.0 или latest) в целевую папку zapret,
    // сохраняя пользовательские списки (user / mw-rules-hosts.txt) и обновляя zapret.version.
    fun installOrUpdate(dir: File, targetVersion: String?, onProgress: (String) -> Unit): Result<String> = runCatching {
        stop(silent = true)
        if (DesktopPlatform.isWindows) {
            // Останавливаем возможные висящие winws/WinDivert, чтобы не блокировались bin/winws2.exe и WinDivert64.sys
            runCatching {
                ProcessBuilder("taskkill", "/F", "/IM", "winws.exe", "/IM", "winws2.exe")
                    .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
            }
            if (DesktopPlatform.isAdmin) {
                listOf("WinDivert", "WinDivert14").forEach { svc ->
                    runCatching {
                        ProcessBuilder("sc", "stop", svc)
                            .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
                    }
                }
            }
            runCatching { Thread.sleep(350) }
        }
        cleanupStrayBackupDirs(dir)

        val version = if (targetVersion.isNullOrBlank() || targetVersion == "latest") {
            onProgress("Поиск последней версии $REPO_OWNER/$REPO_NAME...")
            val info = checkLatestVersion(dir)
            info.latestVersion.ifBlank { RECOMMENDED_VERSION }
        } else {
            targetVersion.removePrefix("v").removePrefix("V").trim()
        }

        // Резервируем пользовательские списки (из корня и возможной вложенной папки)
        val effOld = resolveEffectiveDir(dir)
        val preserved = mutableMapOf<String, ByteArray>()
        listOf(File(dir, "lists"), File(effOld, "lists")).distinctBy { it.absolutePath }.forEach { listsDir ->
            if (listsDir.exists()) {
                listsDir.listFiles()?.filter { it.isFile && (it.name.contains("user") || it.name == "mw-rules-hosts.txt") }?.forEach {
                    if (!preserved.containsKey(it.name)) {
                        preserved[it.name] = it.readBytes()
                    }
                }
            }
        }

        val zipUrl = resolveZipAssetUrl(version)
        onProgress("Загрузка Zapret v$version...")
        val tmpZip = File.createTempFile("zapret-$version-", ".zip")
        val tmpStage = File(tmpZip.parentFile, "mw_zapret_stage_${System.currentTimeMillis()}")
        try {
            downloadZipReliably(zipUrl, tmpZip, onProgress)

            onProgress("Проверка и распаковка архива v$version...")
            tmpStage.mkdirs()
            val stageRoot = tmpStage.canonicalFile
            var stagedFilesCount = 0
            ZipFile(tmpZip).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val normalized = entry.name.replace('\\', '/').trimStart('/')
                    if (normalized.isEmpty()) continue
                    val parts = normalized.split('/').filter { it.isNotEmpty() }
                    val cleanParts = if (parts.size > 1 && parts[0].startsWith("zapret-discord-youtube", ignoreCase = true)) {
                        parts.drop(1)
                    } else if (parts.size == 1 && parts[0].startsWith("zapret-discord-youtube", ignoreCase = true) && entry.isDirectory) {
                        emptyList()
                    } else {
                        parts
                    }
                    if (cleanParts.isEmpty() || cleanParts.any { it == ".." }) continue
                    val relPath = cleanParts.joinToString(File.separator)
                    val stageDest = File(stageRoot, relPath).canonicalFile
                    if (!stageDest.path.startsWith(stageRoot.path)) continue
                    if (entry.isDirectory) {
                        stageDest.mkdirs()
                    } else {
                        stageDest.parentFile?.mkdirs()
                        zf.getInputStream(entry).use { zin ->
                            FileOutputStream(stageDest).use { out -> zin.copyTo(out) }
                        }
                        stagedFilesCount++
                    }
                }
            }
            if (stagedFilesCount < 10) {
                error("Архив Zapret v$version распакован не полностью (файлов: $stagedFilesCount)")
            }

            onProgress("Установка $stagedFilesCount файлов в ${dir.absolutePath}...")
            dir.mkdirs()
            val canonicalRoot = dir.canonicalFile
            var copiedCount = 0
            var skippedLocked = 0
            stageRoot.walkTopDown().forEach { srcFile ->
                if (srcFile == stageRoot) return@forEach
                val rel = srcFile.relativeTo(stageRoot).path
                val dest = File(canonicalRoot, rel).canonicalFile
                if (!dest.path.startsWith(canonicalRoot.path)) return@forEach
                if (srcFile.isDirectory) {
                    dest.mkdirs()
                } else {
                    dest.parentFile?.mkdirs()
                    var wrote = false
                    var lastCopyErr: Throwable? = null
                    for (retry in 1..3) {
                        try {
                            srcFile.inputStream().use { inp ->
                                FileOutputStream(dest).use { out -> inp.copyTo(out) }
                            }
                            wrote = true
                            break
                        } catch (e: Throwable) {
                            lastCopyErr = e
                            Thread.sleep(250L * retry)
                        }
                    }
                    if (wrote) {
                        copiedCount++
                    } else {
                        val isDriver = dest.name.endsWith(".sys", ignoreCase = true) || dest.name.endsWith(".dll", ignoreCase = true)
                        if (isDriver && dest.exists() && dest.length() == srcFile.length()) {
                            skippedLocked++
                        } else if (isDriver && dest.exists()) {
                            skippedLocked++
                        } else {
                            throw lastCopyErr ?: IllegalStateException("Не удалось записать ${dest.name}")
                        }
                    }
                }
            }

            // Восстанавливаем пользовательские списки
            if (preserved.isNotEmpty()) {
                val targetLists = File(dir, "lists").apply { mkdirs() }
                preserved.forEach { (name, bytes) -> File(targetLists, name).writeBytes(bytes) }
            }

            cleanupStrayBackupDirs(dir)
            File(dir, VERSION_FILE_NAME).writeText(version + "\n", Charsets.UTF_8)
            val lockNote = if (skippedLocked > 0) " (занятые драйверы сохранены: $skippedLocked)" else ""
            onProgress("Zapret v$version установлен ($copiedCount файлов)$lockNote")
            version
        } finally {
            tmpZip.delete()
            runCatching { tmpStage.deleteRecursively() }
        }
    }

    fun testSingleStrategySpeed(
        dir: File,
        strategy: ZapretStrategyItem,
        onLog: (String, String) -> Unit = { _, _ -> }
    ): Double {
        if (!startStrategy(dir, strategy, onLog, skipConflictScan = true)) return 0.0
        return try {
            Thread.sleep(320)
            measureDownloadMbps()
        } finally {
            stop(silent = true)
        }
    }

    fun testSingleStrategySpeedAndPing(
        dir: File,
        strategy: ZapretStrategyItem,
        testSites: List<String> = DEFAULT_TEST_SITES,
        onLog: (String, String) -> Unit = { _, _ -> }
    ): DesktopSingleSpeedAndPingResult {
        val activeSites = testSites.map { normalizeTestUrl(it) }.distinct().ifEmpty { DEFAULT_TEST_SITES }
        val failedChecks = activeSites.map { DesktopByeDpiSiteCheck(displaySiteName(it), false, 9999) }
        if (!startStrategy(dir, strategy, onLog, skipConflictScan = true)) {
            return DesktopSingleSpeedAndPingResult(0.0, 0, activeSites.size, 9999, failedChecks)
        }
        return try {
            Thread.sleep(240)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(8, activeSites.size.coerceAtLeast(1)))
            val siteChecks = try {
                val futures = activeSites.map { url ->
                    pool.submit<DesktopByeDpiSiteCheck> { probeSiteDetailed(url) }
                }
                futures.mapIndexed { idx, f ->
                    runCatching { f.get(6500L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        .getOrDefault(DesktopByeDpiSiteCheck(displaySiteName(activeSites[idx]), false, 9999))
                }
            } finally {
                pool.shutdownNow()
            }
            val passed = siteChecks.count { it.ok }
            val avgMs = siteChecks.filter { it.ok }.map { it.latencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
            val spd = measureDownloadMbps()
            DesktopSingleSpeedAndPingResult(spd, passed, activeSites.size, avgMs, siteChecks)
        } finally {
            stop(silent = true)
        }
    }

    /**
     * Полный прогон стратегий Zapret с подробной разбивкой по сайтам (siteDetails),
     * ускоренным запуском без повторного сканирования служб на каждом шаге и тестом скорости Топ-N.
     */
    suspend fun testAllStrategies(
        dir: File,
        speedTopCount: Int, // 3, 5, 10, 0 (= все), или -1 (= выкл)
        testSites: List<String> = DEFAULT_TEST_SITES,
        onlyStrategies: List<ZapretStrategyItem>? = null,
        cancelFlag: java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean(false),
        onProgress: (String) -> Unit,
        onPartialResults: (List<ZapretTestResult>) -> Unit = {},
        onLog: (String, String) -> Unit
    ): List<ZapretTestResult> = withContext(Dispatchers.IO) {
        val strategies = onlyStrategies ?: listStrategies(dir)
        if (strategies.isEmpty()) {
            onProgress("Стратегии Zapret не найдены в ${dir.absolutePath}")
            return@withContext emptyList()
        }
        val activeSites = testSites.map { normalizeTestUrl(it) }.distinct().ifEmpty { DEFAULT_TEST_SITES }

        // Очищаем конфликтующие процессы/службы один раз перед циклом, чтобы не вызывать sc.exe 4 раза на каждой стратегии
        stopConflictingZapretInstances(onLog, allowElevation = DesktopPlatform.isAdmin)

        val initialResults = mutableListOf<ZapretTestResult>()
        for ((idx, strat) in strategies.withIndex()) {
            if (cancelFlag.get()) break
            onProgress("Zapret · Тест ${idx + 1}/${strategies.size}: ${strat.displayName} (${activeSites.size} сайтов)...")
            val started = startStrategy(dir, strat, onLog, skipConflictScan = true)
            if (!started) {
                val failedChecks = activeSites.map { DesktopByeDpiSiteCheck(displaySiteName(it), false, 9999) }
                initialResults.add(ZapretTestResult(strat, 0, activeSites.size, 9999, siteDetails = failedChecks))
                onPartialResults(initialResults.sortedWith(compareByDescending<ZapretTestResult> { it.passedSites }.thenBy { it.avgLatencyMs }))
                continue
            }
            Thread.sleep(160)
            val siteChecks = coroutineScope {
                activeSites.map { url ->
                    async(Dispatchers.IO) { probeSiteDetailed(url) }
                }.awaitAll()
            }
            val passed = siteChecks.count { it.ok }
            val avgMs = siteChecks.filter { it.ok }.map { it.latencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
            initialResults.add(ZapretTestResult(strat, passed, activeSites.size, avgMs, siteDetails = siteChecks))
            stop(silent = true)
            onPartialResults(initialResults.sortedWith(compareByDescending<ZapretTestResult> { it.passedSites }.thenBy { it.avgLatencyMs }))
        }

        val ranked = initialResults.sortedWith(
            compareByDescending<ZapretTestResult> { it.passedSites }.thenBy { it.avgLatencyMs }
        )

        if (cancelFlag.get() || speedTopCount < 0) {
            return@withContext ranked
        }

        val candidatesForSpeed = ranked.filter { it.passedSites > 0 }.let { working ->
            if (speedTopCount == 0) working else working.take(speedTopCount)
        }

        val speedByFile = mutableMapOf<String, Double>()
        for ((idx, item) in candidatesForSpeed.withIndex()) {
            if (cancelFlag.get()) break
            onProgress("Zapret · Скорость ${idx + 1}/${candidatesForSpeed.size}: ${item.strategy.displayName}...")
            if (startStrategy(dir, item.strategy, onLog, skipConflictScan = true)) {
                Thread.sleep(320)
                val mbps = measureDownloadMbps(cancelFlag)
                speedByFile[item.strategy.fileName] = mbps
                stop(silent = true)
                val partialMerged = ranked.map { r ->
                    val sp = speedByFile[r.strategy.fileName]
                    if (sp != null) r.copy(speedMbps = sp, speedTested = true) else r
                }.sortedWith(
                    compareByDescending<ZapretTestResult> { it.passedSites }
                        .thenByDescending { it.speedMbps ?: -1.0 }
                        .thenBy { it.avgLatencyMs }
                )
                onPartialResults(partialMerged)
            }
        }

        ranked.map { r ->
            val sp = speedByFile[r.strategy.fileName]
            if (sp != null) r.copy(speedMbps = sp, speedTested = true) else r
        }.sortedWith(
            compareByDescending<ZapretTestResult> { it.passedSites }
                .thenByDescending { it.speedMbps ?: -1.0 }
                .thenBy { it.avgLatencyMs }
        )
    }

    fun probeSiteDetailed(urlStr: String, timeoutMs: Int = 1700): DesktopByeDpiSiteCheck {
        val domain = displaySiteName(urlStr)
        val t0 = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                setRequestProperty("Connection", "close")
            }
            val code = conn.responseCode
            val ms = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
            val ok = code in 200..499
            DesktopByeDpiSiteCheck(domain, ok, if (ok) ms else 9999)
        } catch (_: Throwable) {
            DesktopByeDpiSiteCheck(domain, false, 9999)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun measureDownloadMbps(cancelFlag: java.util.concurrent.atomic.AtomicBoolean? = null): Double {
        return measureResilientSpeedMbps(java.net.Proxy.NO_PROXY, cancelFlag)
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        if (pb.all { it == 0 }) return 1
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val da = pa.getOrElse(i) { 0 }
            val db = pb.getOrElse(i) { 0 }
            if (da != db) return da.compareTo(db)
        }
        return 0
    }
}
