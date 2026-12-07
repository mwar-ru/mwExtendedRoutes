package ru.mwar.extendedroutes.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

data class DesktopReleaseInfo(
    val tagName: String,
    val cleanVersion: String,
    val currentVersion: String,
    val isNewer: Boolean,
    val releaseTitle: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val assetName: String,
    val downloadUrl: String?,
    val downloadSizeMb: Double
)

object DesktopUpdateManager {
    fun checkLatestRelease(): Result<DesktopReleaseInfo> = runCatching {
        val owner = DesktopPlatform.githubOwner
        val repo = DesktopPlatform.githubRepo
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 9000
            readTimeout = 9000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("GitHub API вернул HTTP $code")
            }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "").trim()
            val cleanLatest = tagName.removePrefix("v").removePrefix("V").trim()
            val current = DesktopPlatform.appVersion.removePrefix("v").removePrefix("V").trim()
            val releaseTitle = json.optString("name", tagName).ifBlank { tagName }
            val releaseNotes = json.optString("body", "").trim()
            val htmlUrl = json.optString("html_url", "https://github.com/$owner/$repo/releases")

            val assets = json.optJSONArray("assets") ?: JSONArray()
            var assetName = ""
            var assetUrl: String? = null
            var assetBytes = 0L

            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                val lower = name.lowercase(Locale.US)
                val matchesOs = if (DesktopPlatform.isWindows) {
                    lower.contains("windows") && (lower.endsWith(".zip") || lower.endsWith(".msi"))
                } else {
                    lower.contains("linux") && (lower.endsWith(".tar.gz") || lower.endsWith(".deb"))
                }
                if (matchesOs) {
                    val preferPortable = (DesktopPlatform.isWindows && lower.endsWith(".zip")) ||
                        (!DesktopPlatform.isWindows && lower.endsWith(".tar.gz"))
                    if (assetUrl == null || preferPortable) {
                        assetName = name
                        assetUrl = a.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                        assetBytes = a.optLong("size", 0L)
                    }
                }
            }

            DesktopReleaseInfo(
                tagName = tagName,
                cleanVersion = cleanLatest,
                currentVersion = current,
                isNewer = isSemverNewer(cleanLatest, current),
                releaseTitle = releaseTitle,
                releaseNotes = releaseNotes,
                htmlUrl = htmlUrl,
                assetName = assetName,
                downloadUrl = assetUrl,
                downloadSizeMb = (assetBytes.toDouble() / (1024.0 * 1024.0))
            )
        } finally {
            conn.disconnect()
        }
    }

    fun openReleasePage(url: String) {
        runCatching {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().browse(URI(url))
            } else if (DesktopPlatform.isWindows) {
                ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start()
            } else {
                ProcessBuilder("xdg-open", url).start()
            }
        }
    }

    fun downloadAndApplyUpdate(
        info: DesktopReleaseInfo,
        onProgress: (Int, String) -> Unit
    ): Result<String> = runCatching {
        val url = info.downloadUrl ?: error("В релизе ${info.tagName} не найден архив для вашей ОС")
        val updatesDir = File(DesktopDirs.dataDir, "updates").apply { mkdirs() }
        val fileName = info.assetName.ifBlank {
            if (DesktopPlatform.isWindows) "mwExtendedRoutes-windows-x64-${info.tagName}.zip"
            else "mwExtendedRoutes-linux-x64-${info.tagName}.tar.gz"
        }
        val archiveFile = File(updatesDir, fileName)

        onProgress(2, "Скачивание ${fileName}...")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code при скачивании архива обновления")
            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { inp ->
                FileOutputStream(archiveFile).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val pct = ((downloaded * 80L) / total).toInt().coerceIn(2, 82)
                        onProgress(pct, "Скачано ${downloaded / (1024 * 1024)} МБ...")
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        val stageDir = File(updatesDir, "staged_${info.cleanVersion}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        onProgress(86, "Распаковка обновления...")
        if (archiveFile.name.endsWith(".zip", ignoreCase = true)) {
            unzipArchive(archiveFile, stageDir)
        } else if (archiveFile.name.endsWith(".tar.gz", ignoreCase = true)) {
            val code = ProcessBuilder("tar", "-xzf", archiveFile.absolutePath, "-C", stageDir.absolutePath)
                .redirectErrorStream(true).start().waitFor()
            if (code != 0) error("Ошибка распаковки tar.gz (код $code)")
        } else {
            // Если скачан инсталлятор .msi или .deb — открываем его
            openReleasePage(archiveFile.toURI().toString())
            return@runCatching "Инсталлятор сохранён: ${archiveFile.absolutePath}"
        }

        // Определяем корневую папку внутри распакованного архива
        val subDirs = stageDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        val unpackedRoot = if (subDirs.size == 1 && !File(stageDir, "bin").exists()) subDirs.first() else stageDir

        onProgress(95, "Подготовка автообновления и перезапуска...")
        val targetAppDir = DesktopDirs.appDir
        if (DesktopPlatform.isWindows) {
            val psScript = File(updatesDir, "apply-update.ps1")
            val exeCandidate = File(targetAppDir, "mwExtendedRoutes.exe")
            psScript.writeText(
                """
                Start-Sleep -Milliseconds 1600
                ${'$'}src = "${unpackedRoot.absolutePath.replace("\\", "\\\\")}"
                ${'$'}dst = "${targetAppDir.absolutePath.replace("\\", "\\\\")}"
                Copy-Item -Path "${'$'}src\\*" -Destination "${'$'}dst" -Recurse -Force
                ${'$'}exe = "${exeCandidate.absolutePath.replace("\\", "\\\\")}"
                if (Test-Path "${'$'}exe") {
                    Start-Process -FilePath "${'$'}exe"
                }
                """.trimIndent(),
                Charsets.UTF_8
            )
            ProcessBuilder(
                "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden",
                "-File", psScript.absolutePath
            ).directory(updatesDir).start()
        } else {
            val shScript = File(updatesDir, "apply-update.sh")
            val binCandidate = File(targetAppDir, "bin/mwExtendedRoutes")
            shScript.writeText(
                """
                #!/usr/bin/env sh
                sleep 2
                cp -rf "${unpackedRoot.absolutePath}/." "${targetAppDir.absolutePath}/"
                chmod +x "${binCandidate.absolutePath}" "${targetAppDir.absolutePath}/bin/"* 2>/dev/null || true
                if [ -x "${binCandidate.absolutePath}" ]; then
                    nohup "${binCandidate.absolutePath}" >/dev/null 2>&1 &
                fi
                """.trimIndent(),
                Charsets.UTF_8
            )
            shScript.setExecutable(true)
            ProcessBuilder("sh", shScript.absolutePath).directory(updatesDir).start()
        }

        onProgress(100, "Перезапуск в v${info.cleanVersion}...")
        Thread {
            Thread.sleep(500)
            kotlin.system.exitProcess(0)
        }.start()
        "Обновление v${info.cleanVersion} установлено, перезапуск приложения..."
    }

    private fun unzipArchive(zipFile: File, destDir: File) {
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            val destCanonical = destDir.canonicalPath
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(destCanonical)) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { zis.copyTo(it) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    fun isSemverNewer(candidate: String, current: String): Boolean {
        val cParts = candidate.split(".", "-").mapNotNull { it.toIntOrNull() }
        val curParts = current.split(".", "-").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(cParts.size, curParts.size)
        for (i in 0 until maxLen) {
            val a = cParts.getOrElse(i) { 0 }
            val b = curParts.getOrElse(i) { 0 }
            if (a > b) return true
            if (a < b) return false
        }
        return false
    }
}

data class DesktopByeDpiPreset(val title: String, val args: String)

data class DesktopByeDpiTestResult(
    val preset: DesktopByeDpiPreset,
    val passed: Int,
    val total: Int,
    val speedMbps: Double? = null
)

class DesktopByeDpiManager {
    companion object {
        val DEFAULT_SNIS = listOf(
            "www.google.com",
            "rr1---sn-ug5onuxaxjvh-n8vs.googlevideo.com",
            "eh.vk.com",
            "st.ozone.ru",
            "yandex.ru",
            "ya.ru",
            "sberbank.ru",
            "gosuslugi.ru",
            "rutube.ru",
            "vk.com",
            "mail.ru",
            "ok.ru",
            "wildberries.ru",
            "avito.ru",
            "kinopoisk.ru",
            "dzen.ru",
            "cloudflare.com",
            "one.one.one.one"
        )

        val BUILTIN_PRESETS = listOf(
            DesktopByeDpiPreset("Split + TLSRec (универсальный)", "-s1+s --tlsrec 1+s -At -f-1 --ttl 8 -n {sni}"),
            DesktopByeDpiPreset("Disorder + Fake TTL", "-d1 -s1+s -f-1 --ttl 8 -n {sni} --auto=torst"),
            DesktopByeDpiPreset("OOB + TLSRec", "-o1 -o25+s -T3 -At -n {sni} --tlsrec 1+s"),
            DesktopByeDpiPreset("Fake + Disorder + Mod-HTTP", "-d1 -f-1 --ttl 8 -r1+s -n {sni} -Mh,d,s --tlsrec 3+s"),
            DesktopByeDpiPreset("Split 2 + Auto Torst", "-s2 -d3+s -a1 -n {sni} --auto=torst"),
            DesktopByeDpiPreset("OOB + Split + Fake SNI", "-o1 -s1+s -f-1 --ttl 8 -n {sni} --tlsrec 2+s"),
            DesktopByeDpiPreset("Quic + Disorder TLSRec", "-d1 -r1+s -f-1 --ttl 8 -n {sni} --tlsrec 1+s --udp-fake 2")
        )
    }

    private var proc: Process? = null
    private val pidFile: File get() = File(DesktopDirs.dataDir, "ciadpi.pid")
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Остановлен"
        private set

    private fun killStaleCiadpi(onLog: (String, String) -> Unit = { _, _ -> }) {
        val ownPid = proc?.pid()
        runCatching {
            if (pidFile.exists()) {
                val oldPid = pidFile.readText(Charsets.UTF_8).trim().toLongOrNull()
                if (oldPid != null && oldPid != ownPid) {
                    ProcessHandle.of(oldPid).ifPresent { ph ->
                        if (ph.info().command().orElse("").lowercase().contains("ciadpi")) {
                            ph.destroy()
                            Thread.sleep(100)
                            if (ph.isAlive) ph.destroyForcibly()
                        }
                    }
                }
                pidFile.delete()
            }
            // Дополнительно останавливаем любые сторонние/зависшие процессы ciadpi
            ProcessHandle.allProcesses().forEach { ph ->
                if (ph.pid() == ownPid || !ph.isAlive) return@forEach
                val base = ph.info().command().orElse("")
                    .substringAfterLast('\\').substringAfterLast('/').lowercase().removeSuffix(".exe")
                if (base == "ciadpi") {
                    onLog("WARN", "ByeDPI: остановка конфликтующего процесса ciadpi (PID ${ph.pid()})")
                    ph.destroy()
                    Thread.sleep(80)
                    if (ph.isAlive) ph.destroyForcibly()
                }
            }
        }
    }

    @Synchronized
    fun start(settings: DesktopSettings, onLog: (String, String) -> Unit): Boolean {
        stop()
        killStaleCiadpi(onLog)
        if (!settings.byeDpiEnabled) {
            statusText = "Отключён"
            return false
        }
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) {
            statusText = "ciadpi не найден"
            onLog("WARN", "ByeDPI: бинарник не найден (${bin.absolutePath})")
            return false
        }
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        var rawArgs = if (settings.byeDpiArgs.contains("{sni}") || settings.byeDpiArgs.contains("-n ")) {
            settings.byeDpiArgs.replace("{sni}", settings.byeDpiSni)
        } else if (settings.byeDpiSni.isNotBlank()) {
            "${settings.byeDpiArgs} -n ${settings.byeDpiSni}"
        } else {
            settings.byeDpiArgs
        }
        // Защита от старого дефолта с -f-1 без --ttl/-t: без TTL фейковый пакет доходит до сервера и рвёт TLS
        if (Regex("(^|\\s)-f").containsMatchIn(rawArgs) && !Regex("(^|\\s)(--ttl|-t)(\\s|=)").containsMatchIn(rawArgs)) {
            rawArgs = "$rawArgs --ttl 8"
        }
        val tokens = rawArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return try {
            val cmd = listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", settings.byeDpiPort.toString()) + tokens
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            Thread.sleep(220)
            if (!p.isAlive) {
                val errOut = runCatching { p.inputStream.bufferedReader().readText().take(260) }.getOrDefault("")
                statusText = "Ошибка запуска ciadpi"
                onLog("ERROR", "ByeDPI завершился сразу: $errOut")
                return false
            }
            runCatching { pidFile.writeText(p.pid().toString(), Charsets.UTF_8) }
            Thread {
                runCatching { p.inputStream.use { inp -> val buf = ByteArray(4096); while (inp.read(buf) >= 0) {} } }
            }.apply { isDaemon = true; name = "ciadpi-stdout-drain" }.start()
            proc = p
            isRunning = true
            statusText = "Активен :${settings.byeDpiPort} (SNI: ${settings.byeDpiSni})"
            onLog("INFO", "ByeDPI запущен на 127.0.0.1:${settings.byeDpiPort} (SNI: ${settings.byeDpiSni})")
            true
        } catch (t: Throwable) {
            statusText = "Ошибка: ${t.message}"
            onLog("ERROR", "ByeDPI сбой запуска: $statusText")
            false
        }
    }

    @Synchronized
    fun stop() {
        val p = proc
        proc = null
        isRunning = false
        if (p != null) {
            runCatching { p.destroy() }
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
        runCatching { pidFile.delete() }
        statusText = "Остановлен"
    }

    fun testSnis(currentArgs: String, snis: List<String>, onProgress: (String) -> Unit): Map<String, Int> {
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) return emptyMap()
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val sites = ZapretManager.DEFAULT_TEST_SITES
        val testPort = 11808
        val scores = linkedMapOf<String, Int>()
        snis.forEachIndexed { idx, sni ->
            onProgress("Тест Fake SNI ${idx + 1}/${snis.size}: $sni...")
            var resolved = if (currentArgs.contains("{sni}")) currentArgs.replace("{sni}", sni) else "$currentArgs -n $sni"
            if (Regex("(^|\\s)-f").containsMatchIn(resolved) && !Regex("(^|\\s)(--ttl|-t)(\\s|=)").containsMatchIn(resolved)) {
                resolved = "$resolved --ttl 8"
            }
            val tokens = resolved.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val p = runCatching {
                ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", testPort.toString()) + tokens)
                    .redirectErrorStream(true).start()
            }.getOrNull()
            if (p != null) {
                Thread.sleep(180)
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort))
                val passed = sites.count { url ->
                    runCatching {
                        val c = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
                            requestMethod = "HEAD"
                            connectTimeout = 2800
                            readTimeout = 2800
                        }
                        val ok = c.responseCode in 200..499
                        c.disconnect()
                        ok
                    }.getOrDefault(false)
                }
                p.destroyForcibly()
                scores[sni] = passed
            }
        }
        return scores
    }

    fun testPresets(sni: String, speedTopCount: Int, onProgress: (String) -> Unit): List<DesktopByeDpiTestResult> {
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) return emptyList()
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val sites = ZapretManager.DEFAULT_TEST_SITES
        val testPort = 11809
        val results = mutableListOf<DesktopByeDpiTestResult>()

        BUILTIN_PRESETS.forEachIndexed { idx, preset ->
            onProgress("ByeDPI ${idx + 1}/${BUILTIN_PRESETS.size}: ${preset.title}...")
            val tokens = preset.args.replace("{sni}", sni).trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val p = runCatching {
                ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", testPort.toString()) + tokens)
                    .redirectErrorStream(true).start()
            }.getOrNull()
            if (p != null) {
                Thread.sleep(200)
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort))
                val passed = sites.count { url ->
                    runCatching {
                        val c = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
                            requestMethod = "HEAD"
                            connectTimeout = 3000
                            readTimeout = 3000
                        }
                        val ok = c.responseCode in 200..499
                        c.disconnect()
                        ok
                    }.getOrDefault(false)
                }
                p.destroyForcibly()
                results.add(DesktopByeDpiTestResult(preset, passed, sites.size))
            }
        }
        val ranked = results.sortedByDescending { it.passed }
        val toSpeed = ranked.filter { it.passed > 0 }.let { if (speedTopCount <= 0) it else it.take(speedTopCount) }
        val speeds = mutableMapOf<String, Double>()
        toSpeed.forEachIndexed { idx, item ->
            onProgress("Скорость ByeDPI ${idx + 1}/${toSpeed.size}: ${item.preset.title}...")
            val tokens = item.preset.args.replace("{sni}", sni).trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val p = runCatching {
                ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", testPort.toString()) + tokens)
                    .redirectErrorStream(true).start()
            }.getOrNull()
            if (p != null) {
                Thread.sleep(200)
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort))
                val mbps = runCatching {
                    val t0 = System.nanoTime()
                    val c = (URL("https://speed.cloudflare.com/__down?bytes=2000000").openConnection(proxy) as HttpURLConnection).apply {
                        connectTimeout = 4000; readTimeout = 5000
                    }
                    var bytes = 0L
                    val buf = ByteArray(16384)
                    c.inputStream.use { inp ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            bytes += n
                            if (System.nanoTime() - t0 > 3_500_000_000L) break
                        }
                    }
                    c.disconnect()
                    val sec = ((System.nanoTime() - t0) / 1e9).coerceAtLeast(0.05)
                    ((bytes * 8.0) / 1e6) / sec
                }.getOrDefault(0.0)
                p.destroyForcibly()
                speeds[item.preset.title] = mbps
            }
        }
        return ranked.map { it.copy(speedMbps = speeds[it.preset.title]) }
            .sortedWith(compareByDescending<DesktopByeDpiTestResult> { it.passed }.thenByDescending { it.speedMbps ?: -1.0 })
    }
}

class DesktopPwdttManager {
    companion object {
        const val PROXY_NAME = "PWDTT"
    }

    private var proc: Process? = null
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Отключён"
        private set

    @Synchronized
    fun startIfActive(settings: DesktopSettings, onLog: (String, String) -> Unit = { _, _ -> }): Boolean {
        stop()
        if (!settings.pwdttEnabled || settings.pwdttLink.isBlank()) {
            statusText = "Отключён"
            return false
        }
        val bin = DesktopDirs.resolveBin("pwdtt")
        if (!bin.exists()) {
            statusText = "pwdtt не найден"
            onLog("WARN", "PWDTT: бинарник не найден (${bin.absolutePath})")
            return false
        }
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        return try {
            val p = ProcessBuilder(
                bin.absolutePath,
                "-listen", "127.0.0.1:${settings.pwdttPort}",
                "-link", settings.pwdttLink.trim()
            ).redirectErrorStream(true).start()
            Thread.sleep(160)
            if (!p.isAlive) {
                statusText = "Ошибка запуска pwdtt"
                return false
            }
            Thread {
                runCatching { p.inputStream.use { inp -> val buf = ByteArray(4096); while (inp.read(buf) >= 0) {} } }
            }.apply { isDaemon = true; name = "pwdtt-stdout-drain" }.start()
            proc = p
            isRunning = true
            statusText = "Активен 127.0.0.1:${settings.pwdttPort}"
            onLog("INFO", "PWDTT запущен на 127.0.0.1:${settings.pwdttPort}")
            true
        } catch (t: Throwable) {
            statusText = "Ошибка: ${t.message}"
            false
        }
    }

    @Synchronized
    fun stop() {
        val p = proc
        proc = null
        isRunning = false
        if (p != null) {
            runCatching { p.destroy() }
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
        statusText = "Остановлен"
    }
}

data class DesktopTgWsVersionCheck(
    val currentVersion: String = "1.12.0",
    val latestVersion: String = "",
    val hasUpdate: Boolean = false,
    val message: String = ""
)

class DesktopTgWsManager(private val coreClient: DesktopCoreClient) {
    companion object {
        const val PROXY_NAME = "TG-WS-Proxy"
        const val RECOMMENDED_VERSION = "1.12.0"

        fun tgSocksLink(port: Int): String = "tg://socks?server=127.0.0.1&port=$port"
        fun webSocksLink(port: Int): String = "https://t.me/socks?server=127.0.0.1&port=$port"

        fun copyLinkToClipboard(link: String) {
            runCatching {
                val sel = java.awt.datatransfer.StringSelection(link)
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
            }
        }

        private fun findRunningTelegramDesktopWindows(): Pair<String, List<String>>? {
            val tgNames = setOf("telegram.exe", "ayugram.exe", "64gram.exe", "kotatogram.exe", "materialgram.exe")
            return runCatching {
                val handles = ProcessHandle.allProcesses().collect(java.util.stream.Collectors.toList())
                for (ph in handles) {
                    val cmd = ph.info().command().orElse("").trim()
                    if (cmd.isEmpty()) continue
                    val file = File(cmd)
                    if (file.name.lowercase(Locale.US) in tgNames && file.exists()) {
                        val extraArgs = mutableListOf<String>()
                        val argsOpt = ph.info().arguments()
                        if (argsOpt.isPresent) {
                            val args = argsOpt.get()
                            val wdIdx = args.indexOfFirst { it.equals("-workdir", ignoreCase = true) }
                            if (wdIdx >= 0 && wdIdx + 1 < args.size) {
                                extraArgs.add("-workdir")
                                extraArgs.add(args[wdIdx + 1])
                            }
                        }
                        return@runCatching file.absolutePath to extraArgs
                    }
                }
                null
            }.getOrNull()
        }

        private fun findRegisteredTelegramExeWindows(): String? {
            val browserNames = setOf("chrome.exe", "msedge.exe", "firefox.exe", "opera.exe", "browser.exe", "yandex.exe", "brave.exe", "vivaldi.exe", "iexplore.exe")
            val regKeys = listOf(
                "HKCU\\Software\\Classes\\tg\\shell\\open\\command",
                "HKCU\\Software\\Classes\\tdesktop.tg\\shell\\open\\command",
                "HKCR\\tg\\shell\\open\\command",
                "HKCR\\tdesktop.tg\\shell\\open\\command"
            )
            val exeRx = Regex("\"([^\"]+\\.exe)\"|([^\\s\"]+\\.exe)", RegexOption.IGNORE_CASE)
            for (key in regKeys) {
                val found = runCatching {
                    val p = ProcessBuilder("reg", "query", key, "/ve").redirectErrorStream(true).start()
                    val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                    val m = exeRx.find(out) ?: return@runCatching null
                    val path = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
                    val f = File(path)
                    if (f.exists() && f.name.lowercase(Locale.US) !in browserNames) f.absolutePath else null
                }.getOrNull()
                if (found != null) return found
            }
            val appData = System.getenv("APPDATA").orEmpty()
            val localAppData = System.getenv("LOCALAPPDATA").orEmpty()
            val candidates = listOf(
                File(appData, "Telegram Desktop\\Telegram.exe"),
                File(localAppData, "Telegram Desktop\\Telegram.exe"),
                File("C:\\Program Files\\Telegram Desktop\\Telegram.exe"),
                File("C:\\Program Files (x86)\\Telegram Desktop\\Telegram.exe")
            )
            return candidates.firstOrNull { it.exists() }?.absolutePath
        }

        fun openInTelegramApp(port: Int): Boolean {
            val tgUrl = tgSocksLink(port)
            val webUrl = webSocksLink(port)
            if (DesktopPlatform.isWindows) {
                // 1. Если Telegram Desktop / AyuGram / 64Gram уже запущен — передаём tg:// напрямую (работает даже для portable-версий)
                val running = findRunningTelegramDesktopWindows()
                if (running != null) {
                    val ok = runCatching {
                        ProcessBuilder(listOf(running.first) + running.second + listOf("--", tgUrl)).start()
                        true
                    }.getOrDefault(false)
                    if (ok) return true
                }
                // 2. Ищем установленный Telegram.exe в реестре (tg://) или стандартных папках
                val exePath = findRegisteredTelegramExeWindows()
                if (exePath != null) {
                    val ok = runCatching {
                        ProcessBuilder(exePath, "--", tgUrl).start()
                        true
                    }.getOrDefault(false)
                    if (ok) return true
                }
                // 3. Для Store/UWP-клиентов (например, Unigram) запускаем tg:// через PowerShell Start-Process (одинарные кавычки сохраняют '&')
                val psOk = runCatching {
                    val p = ProcessBuilder(
                        "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-Command", "Start-Process -FilePath '$tgUrl'"
                    ).redirectErrorStream(true).start()
                    p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                }.getOrDefault(false)
                if (psOk) return true

                // 4. Если Telegram не найден — копируем tg:// и открываем корректную https://t.me/socks?... (никакой пустой вкладки!)
                copyLinkToClipboard(tgUrl)
                runCatching {
                    if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                        java.awt.Desktop.getDesktop().browse(java.net.URI(webUrl))
                    }
                }
                return false
            }

            if (DesktopPlatform.isLinux) {
                val xdgOk = runCatching {
                    val p = ProcessBuilder("xdg-open", tgUrl).redirectErrorStream(true).start()
                    p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                }.getOrDefault(false)
                if (xdgOk) return true
                val tgBinOk = runCatching {
                    ProcessBuilder("telegram-desktop", "--", tgUrl).start()
                    true
                }.getOrDefault(false)
                if (tgBinOk) return true
                copyLinkToClipboard(tgUrl)
                return false
            }

            return runCatching {
                ProcessBuilder("open", tgUrl).start()
                true
            }.getOrElse {
                copyLinkToClipboard(tgUrl)
                false
            }
        }
    }

    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Отключён (v$RECOMMENDED_VERSION)"
        private set

    fun startIfActive(
        settings: DesktopSettings,
        rawYaml: String = "",
        onLog: (String, String) -> Unit = { _, _ -> }
    ): Boolean {
        if (!settings.tgWsEnabled) {
            stop()
            statusText = "Отключён (v$RECOMMENDED_VERSION)"
            return false
        }
        val res = coreClient.startEmbeddedTgWs(
            listenAddr = "127.0.0.1:${settings.tgWsPort}",
            dcIps = settings.tgWsDcIps,
            verbose = settings.tgWsVerbose
        )
        return res.fold(
            onSuccess = { st ->
                isRunning = true
                statusText = st
                true
            },
            onFailure = { err ->
                isRunning = false
                statusText = "Ошибка: ${err.message}"
                onLog("ERROR", "TG-WS-Proxy: ${err.message}")
                false
            }
        )
    }

    fun stop() {
        coreClient.stopEmbeddedTgWs()
        isRunning = false
        statusText = "Остановлен (v$RECOMMENDED_VERSION)"
    }

    fun checkLatestRelease(): DesktopTgWsVersionCheck {
        return try {
            val conn = (URL("https://api.github.com/repos/Flowseal/tg-ws-proxy/releases/latest").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                return DesktopTgWsVersionCheck(RECOMMENDED_VERSION, "", false, "GitHub HTTP $code")
            }
            val tag = JSONObject(body).optString("tag_name", "").trim().removePrefix("v")
            val newer = tag.isNotBlank() && compareSemver(tag, RECOMMENDED_VERSION) > 0
            DesktopTgWsVersionCheck(
                currentVersion = RECOMMENDED_VERSION,
                latestVersion = tag,
                hasUpdate = newer,
                message = if (newer) {
                    "Доступна новая версия Flowseal/tg-ws-proxy v$tag (встроена v$RECOMMENDED_VERSION)"
                } else {
                    "Актуальная встроенная версия v$RECOMMENDED_VERSION"
                }
            )
        } catch (t: Throwable) {
            DesktopTgWsVersionCheck(RECOMMENDED_VERSION, "", false, "Ошибка проверки: ${t.message}")
        }
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val da = pa.getOrElse(i) { 0 }
            val db = pb.getOrElse(i) { 0 }
            if (da != db) return da.compareTo(db)
        }
        return 0
    }
}

data class DesktopProfileEntry(
    val id: String,
    val name: String,
    val configYaml: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class DesktopSubscriptionEntry(
    val id: String,
    val name: String,
    val url: String,
    val lastUpdated: Long = 0L,
    val proxyCount: Int = 0
)

data class DesktopYamlSnapshot(
    val id: String,
    val label: String,
    val timestamp: String,
    val yaml: String
)

object DesktopStoreManager {
    private val profilesFile: File get() = File(DesktopDirs.dataDir, "profiles.json")
    private val subsFile: File get() = File(DesktopDirs.dataDir, "subscriptions.json")
    private val historyFile: File get() = File(DesktopDirs.dataDir, "yaml_history.json")

    fun loadProfiles(currentYaml: String): List<DesktopProfileEntry> {
        if (!profilesFile.exists()) {
            val def = listOf(DesktopProfileEntry("desktop-default", "Основной профиль", currentYaml))
            saveProfiles(def)
            return def
        }
        return runCatching {
            val arr = JSONArray(profilesFile.readText(Charsets.UTF_8))
            val list = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                DesktopProfileEntry(
                    id = o.optString("id", "profile-$i"),
                    name = o.optString("name", "Профиль #${i + 1}"),
                    configYaml = o.optString("configYaml", currentYaml),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                )
            }
            list.ifEmpty { listOf(DesktopProfileEntry("desktop-default", "Основной профиль", currentYaml)) }
        }.getOrElse { listOf(DesktopProfileEntry("desktop-default", "Основной профиль", currentYaml)) }
    }

    fun saveProfiles(profiles: List<DesktopProfileEntry>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("configYaml", p.configYaml)
                put("updatedAt", p.updatedAt)
            })
        }
        profilesFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun loadSubscriptions(): List<DesktopSubscriptionEntry> {
        if (!subsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(subsFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                DesktopSubscriptionEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "Подписка #${i + 1}"),
                    url = o.optString("url", ""),
                    lastUpdated = o.optLong("lastUpdated", 0L),
                    proxyCount = o.optInt("proxyCount", 0)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveSubscriptions(subs: List<DesktopSubscriptionEntry>) {
        val arr = JSONArray()
        subs.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
                put("lastUpdated", s.lastUpdated)
                put("proxyCount", s.proxyCount)
            })
        }
        subsFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun fetchAndMergeSubscription(sub: DesktopSubscriptionEntry, currentYaml: String): Result<Pair<String, Int>> = runCatching {
        val conn = (URL(sub.url.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 15000
            setRequestProperty("User-Agent", "ClashMetaForAndroid/2.11.2.Meta")
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        } finally {
            conn.disconnect()
        }

        val decoded = if (!body.contains("proxies:") && !body.contains("://")) {
            runCatching { String(Base64.getDecoder().decode(body.replace("\\s".toRegex(), "")), Charsets.UTF_8) }.getOrDefault(body)
        } else body

        var updated = currentYaml
        var count = 0
        if (decoded.contains("://")) {
            decoded.lines().map { it.trim() }.filter { it.contains("://") }.forEach { uri ->
                val res = DesktopYamlHelper.appendProxyFromUri(updated, uri)
                if (res != null) {
                    updated = res.first
                    count++
                }
            }
        } else if (decoded.contains("proxies:")) {
            val remoteProxies = DesktopYamlHelper.parseProxyEntries(decoded)
            remoteProxies.forEach { p ->
                if (!DesktopYamlHelper.parseProxyEntries(updated).any { it.name.equals(p.name, true) }) {
                    updated = DesktopYamlHelper.insertRawProxyBlock(updated, p.name, p.rawBlock)
                    count++
                }
            }
        }
        updated to count
    }

    fun updateGeoDatabases(onProgress: (String) -> Unit): Result<String> = runCatching {
        val files = listOf(
            "geoip.metadb" to "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/geoip.metadb",
            "geosite.dat" to "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/geosite.dat",
            "country.mmdb" to "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/country.mmdb"
        )
        for ((name, url) in files) {
            onProgress("Скачивание $name...")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12000
                readTimeout = 25000
                setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
            }
            try {
                if (conn.responseCode !in 200..299) error("Ошибка HTTP ${conn.responseCode} для $name")
                val target = File(DesktopDirs.dataDir, name)
                conn.inputStream.use { inp -> FileOutputStream(target).use { inp.copyTo(it) } }
            } finally {
                conn.disconnect()
            }
        }
        "Geo-базы (geoip.metadb, geosite.dat, country.mmdb) успешно обновлены"
    }

    fun geoStatusSummary(): String {
        val names = listOf("geoip.metadb", "geosite.dat", "country.mmdb")
        val present = names.mapNotNull { n ->
            val f = File(DesktopDirs.dataDir, n)
            if (f.exists() && f.length() > 0) "$n (${String.format(Locale.US, "%.1f", f.length() / (1024.0 * 1024.0))} МБ)" else null
        }
        return if (present.isEmpty()) "Geo-базы ещё не скачаны" else present.joinToString(" · ")
    }

    fun loadYamlHistory(): List<DesktopYamlSnapshot> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(historyFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                DesktopYamlSnapshot(
                    id = o.optString("id", "snap-$i"),
                    label = o.optString("label", "Сохранение"),
                    timestamp = o.optString("timestamp", ""),
                    yaml = o.optString("yaml", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun recordYamlSnapshot(yaml: String, label: String = "Изменение конфига") {
        val current = loadYamlHistory().toMutableList()
        if (current.firstOrNull()?.yaml == yaml) return
        val ts = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date())
        current.add(0, DesktopYamlSnapshot(UUID.randomUUID().toString(), label, ts, yaml))
        val trimmed = current.take(25)
        val arr = JSONArray()
        trimmed.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("label", s.label)
                put("timestamp", s.timestamp)
                put("yaml", s.yaml)
            })
        }
        runCatching { historyFile.writeText(arr.toString(2), Charsets.UTF_8) }
    }
}

data class RunningProcessItem(
    val processName: String,
    val fullPath: String,
    val count: Int
) {
    val name: String get() = processName
    val instances: Int get() = count
}

typealias DesktopProcessItem = RunningProcessItem

object DesktopProcessScanner {
    fun listRunningProcesses(): List<RunningProcessItem> {
        val grouped = linkedMapOf<String, Pair<String, Int>>()
        runCatching {
            ProcessHandle.allProcesses().forEach { ph ->
                val cmd = ph.info().command().orElse("").trim()
                if (cmd.isNotEmpty()) {
                    val name = File(cmd).name
                    if (name.isNotBlank()) {
                        val prev = grouped[name]
                        grouped[name] = (prev?.first ?: cmd) to ((prev?.second ?: 0) + 1)
                    }
                }
            }
        }
        return grouped.entries
            .map { (name, pair) -> RunningProcessItem(name, pair.first, pair.second) }
            .sortedBy { it.processName.lowercase() }
    }

    fun scanRunningProcesses(): List<RunningProcessItem> = listRunningProcesses()
}

data class DesktopProxyEntry(
    val name: String,
    val type: String,
    val server: String,
    val port: Int,
    val commented: Boolean,
    val rawBlock: String
)

data class DesktopTargetRuleItem(
    val type: String,
    val value: String,
    val target: String,
    val rawLine: String
)

object DesktopYamlHelper {
    fun extractAllTargetsForPicker(yaml: String): List<String> = extractAllTargetCandidates(yaml)

    fun extractAllTargetCandidates(yaml: String): List<String> {
        val out = LinkedHashSet<String>()
        val nameRegex = Regex("^\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
        var section = ""
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && line[0] != '-' && t.contains(":")) {
                section = t.substringBefore(":").trim()
                continue
            }
            if (section == "proxies" || section == "proxy-groups") {
                val m = nameRegex.matchEntire(line) ?: continue
                val n = m.groupValues[1].trim().trim('"', '\'').substringBefore(" #").substringBefore(",").substringBefore("}").trim()
                if (n.isNotEmpty()) out.add(n)
            }
        }
        // Встроенные маршруты всегда видны в списках, даже если их нет в YAML
        out.add("ByeDPI")
        out.add(ZapretManager.PROXY_NAME)
        out.add(DesktopTgWsManager.PROXY_NAME)
        out.add(DesktopPwdttManager.PROXY_NAME)
        out.add("DIRECT")
        out.add("REJECT")
        return out.toList()
    }

    fun extractProxyGroupNames(yaml: String): List<String> {
        val out = LinkedHashSet<String>()
        val nameRegex = Regex("^\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
        var section = ""
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && line[0] != '-' && t.contains(":")) {
                section = t.substringBefore(":").trim()
                continue
            }
            if (section == "proxy-groups") {
                val m = nameRegex.matchEntire(line) ?: continue
                val n = m.groupValues[1].trim().trim('"', '\'').substringBefore(" #").substringBefore(",").substringBefore("}").trim()
                if (n.isNotEmpty()) out.add(n)
            }
        }
        if (out.isEmpty()) out.add("PROXY")
        return out.toList()
    }

    fun splitYamlInto3Parts(yaml: String): Triple<String, String, String> {
        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.lines()
        val p1 = mutableListOf<String>()
        val p2 = mutableListOf<String>()
        val p3 = mutableListOf<String>()
        var section = 1
        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                val key = t.substringBefore(":").trim()
                section = when (key) {
                    "proxies", "proxy-providers" -> 2
                    "proxy-groups", "rules", "rule-providers" -> 3
                    else -> if (section == 1) 1 else section
                }
            } else if (t.startsWith("# Прокси (подключения)")) {
                section = 2
            } else if (t.startsWith("# Группы прокси")) {
                section = 3
            }
            when (section) {
                1 -> p1.add(line)
                2 -> p2.add(line)
                else -> p3.add(line)
            }
        }
        return Triple(
            p1.joinToString("\n").trimEnd(),
            p2.joinToString("\n").trimEnd(),
            p3.joinToString("\n").trimEnd()
        )
    }

    fun mergeYaml3Parts(part1: String, part2: String, part3: String): String {
        return listOf(part1.trim(), part2.trim(), part3.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n\n") + "\n"
    }

    fun parseProxyEntries(yaml: String): List<DesktopProxyEntry> {
        val lines = yaml.replace("\r\n", "\n").lines()
        val result = mutableListOf<DesktopProxyEntry>()
        var inProxies = false
        var currentLines = mutableListOf<String>()
        var currentCommented = false

        fun flush() {
            if (currentLines.isEmpty()) return
            val raw = currentLines.joinToString("\n")
            var name = ""
            var type = "socks5"
            var server = ""
            var port = 0
            for (l in currentLines) {
                val clean = l.trim().removePrefix("#").trim().removePrefix("-").trim()
                if (clean.startsWith("name:")) name = clean.substringAfter("name:").trim().trim('"', '\'').substringBefore(" #").trim()
                else if (clean.startsWith("type:")) type = clean.substringAfter("type:").trim().trim('"', '\'').substringBefore(" #").trim()
                else if (clean.startsWith("server:")) server = clean.substringAfter("server:").trim().trim('"', '\'').substringBefore(" #").trim()
                else if (clean.startsWith("port:")) port = clean.substringAfter("port:").trim().takeWhile(Char::isDigit).toIntOrNull() ?: 0
            }
            if (name.isNotBlank()) {
                result.add(DesktopProxyEntry(name, type, server, port, currentCommented, raw))
            }
            currentLines = mutableListOf()
        }

        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                flush()
                inProxies = t.startsWith("proxies:")
                continue
            }
            if (!inProxies) continue
            val isActiveStart = Regex("^\\s*-\\s+name\\s*:").containsMatchIn(line)
            val isCommentStart = Regex("^\\s*#\\s*-\\s+name\\s*:").containsMatchIn(line)
            if (isActiveStart || isCommentStart) {
                flush()
                currentCommented = isCommentStart
                currentLines.add(line)
            } else if (currentLines.isNotEmpty()) {
                if (t.isEmpty() || (t.startsWith("#") && !currentCommented)) {
                    flush()
                } else {
                    currentLines.add(line)
                }
            }
        }
        flush()
        return result
    }

    fun toggleProxyCommented(yaml: String, proxyName: String, enabled: Boolean): String {
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        var inProxies = false
        var insideTarget = false
        val startActiveRx = Regex("^(\\s*)-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val startCommentRx = Regex("^(\\s*)#\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)

        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inProxies = t.startsWith("proxies:")
                insideTarget = false
                continue
            }
            if (!inProxies) continue
            val isOtherStart = Regex("^\\s*#?\\s*-\\s+name\\s*:").containsMatchIn(line)
            if (startActiveRx.containsMatchIn(line) || startCommentRx.containsMatchIn(line)) {
                insideTarget = true
            } else if (isOtherStart || t.isEmpty()) {
                insideTarget = false
            }
            if (insideTarget) {
                if (enabled) {
                    lines[i] = line.replaceFirst(Regex("^(\\s*)#\\s?"), "$1")
                } else if (!t.startsWith("#")) {
                    val indent = line.takeWhile { it == ' ' || it == '\t' }
                    val rest = line.drop(indent.length)
                    lines[i] = "$indent# $rest"
                }
            }
        }
        return lines.joinToString("\n")
    }

    fun deleteProxyByName(yaml: String, proxyName: String): String {
        val lines = yaml.replace("\r\n", "\n").lines()
        val out = mutableListOf<String>()
        var inProxies = false
        var skipping = false
        val targetStartRx = Regex("^\\s*#?\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val anyStartRx = Regex("^\\s*#?\\s*-\\s+name\\s*:")
        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inProxies = t.startsWith("proxies:")
                skipping = false
            } else if (inProxies) {
                if (targetStartRx.containsMatchIn(line)) {
                    skipping = true
                    continue
                } else if (skipping && (anyStartRx.containsMatchIn(line) || t.isEmpty())) {
                    skipping = false
                }
            }
            if (!skipping) out.add(line)
        }
        return out.joinToString("\n")
    }

    fun insertRawProxyBlock(yaml: String, name: String, block: String): String {
        var updated = ensureProxyPresent(yaml, name, block)
        val lines = updated.split("\n").toMutableList()
        var inGroups = false
        var inProxyGroup = false
        for (i in lines.indices) {
            val l = lines[i]
            val t = l.trim()
            val isTop = l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inGroups = t.startsWith("proxy-groups:")
                inProxyGroup = false
                continue
            }
            if (inGroups && t.startsWith("- name:")) {
                inProxyGroup = t.contains("PROXY")
            } else if (inGroups && inProxyGroup && t.startsWith("proxies:")) {
                val already = lines.drop(i + 1).take(12).any { it.trim().removePrefix("-").trim().trim('"', '\'').equals(name, true) }
                if (!already) {
                    lines.add(i + 1, "      - \"$name\"")
                }
                break
            }
        }
        updated = lines.joinToString("\n")
        return updated
    }

    fun appendProxyFromUri(yaml: String, rawUri: String): Pair<String, String>? {
        val u = rawUri.trim()
        if (!u.contains("://")) return null
        val scheme = u.substringBefore("://").lowercase(Locale.US)
        return runCatching {
            val uri = URI(u)
            val fragment = uri.rawFragment?.let { URLDecoder.decode(it, "UTF-8") }?.trim().orEmpty()
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val port = if (uri.port > 0) uri.port else 443
            val userInfo = uri.rawUserInfo?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()
            val queryMap = linkedMapOf<String, String>()
            uri.rawQuery?.split("&")?.forEach { kv ->
                val k = kv.substringBefore("=").trim()
                val v = URLDecoder.decode(kv.substringAfter("=", ""), "UTF-8").trim()
                if (k.isNotEmpty()) queryMap[k] = v
            }
            val name = fragment.ifBlank { "${scheme.uppercase()}-$host:$port" }.replace("\"", "")
            val block = when (scheme) {
                "vless" -> {
                    val sni = queryMap["sni"] ?: queryMap["servername"] ?: host
                    val fp = queryMap["fp"] ?: "chrome"
                    val pbk = queryMap["pbk"].orEmpty()
                    val sid = queryMap["sid"].orEmpty()
                    val flow = queryMap["flow"].orEmpty()
                    val net = queryMap["type"] ?: "tcp"
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: vless\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    uuid: $userInfo\n")
                        append("    udp: true\n")
                        append("    tls: true\n")
                        if (flow.isNotEmpty()) append("    flow: $flow\n")
                        append("    network: $net\n")
                        append("    servername: $sni\n")
                        append("    client-fingerprint: $fp\n")
                        if (pbk.isNotEmpty()) {
                            append("    reality-opts:\n")
                            append("      public-key: $pbk\n")
                            if (sid.isNotEmpty()) append("      short-id: $sid\n")
                        }
                    }.trimEnd()
                }
                "hy2", "hysteria2" -> {
                    val sni = queryMap["sni"] ?: host
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: hysteria2\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    password: $userInfo\n")
                        append("    sni: $sni\n")
                        append("    udp: true")
                    }
                }
                "trojan" -> {
                    val sni = queryMap["sni"] ?: host
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: trojan\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    password: $userInfo\n")
                        append("    sni: $sni\n")
                        append("    udp: true")
                    }
                }
                "socks", "socks5" -> {
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: socks5\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        if (userInfo.contains(":")) {
                            append("    username: ${userInfo.substringBefore(":")}\n")
                            append("    password: ${userInfo.substringAfter(":")}\n")
                        }
                        append("    udp: true")
                    }
                }
                "http", "https" -> {
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: http\n")
                        append("    server: $host\n")
                        append("    port: $port")
                    }
                }
                "ss" -> {
                    val decodedUser = if (!userInfo.contains(":")) {
                        runCatching { String(Base64.getUrlDecoder().decode(userInfo), Charsets.UTF_8) }.getOrDefault(userInfo)
                    } else userInfo
                    val cipher = decodedUser.substringBefore(":").ifBlank { "aes-256-gcm" }
                    val pass = decodedUser.substringAfter(":", "")
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: ss\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    cipher: $cipher\n")
                        append("    password: \"$pass\"\n")
                        append("    udp: true")
                    }
                }
                else -> return@runCatching null
            }
            insertRawProxyBlock(yaml, name, block) to name
        }.getOrNull()
    }

    fun extractRulesForTarget(yaml: String, targetName: String): List<DesktopTargetRuleItem> {
        val out = mutableListOf<DesktopTargetRuleItem>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val rawRule = t.removePrefix("-").trim()
            val parts = rawRule.split(",").map { it.trim() }
            if (parts.size >= 3 && parts.drop(2).any { it.equals(targetName, true) }) {
                out.add(DesktopTargetRuleItem(parts[0], parts[1], parts.drop(2).joinToString(","), rawRule))
            }
        }
        return out
    }

    fun addRuleForTarget(yaml: String, ruleType: String, ruleValue: String, targetChain: String): String {
        val cleanVal = ruleValue.trim()
        if (cleanVal.isEmpty()) return yaml
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        var rulesIdx = -1
        var matchIdx = -1
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    rulesIdx = i
                } else {
                    inRules = false
                }
                continue
            }
            if (inRules && t.startsWith("-")) {
                val p0 = t.removePrefix("-").trim().substringBefore(",").trim()
                if (p0.equals("MATCH", true)) matchIdx = i
            }
        }
        val suffix = if (ruleType.equals("IP-CIDR", true)) ",no-resolve" else ""
        val newLine = "  - ${ruleType.uppercase()},$cleanVal,$targetChain$suffix"
        when {
            matchIdx >= 0 -> lines.add(matchIdx, newLine)
            rulesIdx >= 0 -> lines.add(rulesIdx + 1, newLine)
            else -> {
                lines.add("rules:")
                lines.add(newLine)
                lines.add("  - MATCH,DIRECT")
            }
        }
        return lines.joinToString("\n")
    }

    fun removeRuleLine(yaml: String, rawRule: String): String {
        val lines = yaml.replace("\r\n", "\n").lines()
        return lines.filterNot { it.trim().removePrefix("-").trim().equals(rawRule.trim(), ignoreCase = true) }.joinToString("\n")
    }

    fun isProxyExplicitlyCommentedOut(yaml: String, proxyName: String): Boolean {
        var inProxies = false
        var hasActive = false
        var hasCommented = false
        val activeRx = Regex("^\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val commentRx = Regex("^\\s*#\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inProxies = t.startsWith("proxies:")
                continue
            }
            if (!inProxies) continue
            if (activeRx.containsMatchIn(line)) hasActive = true
            else if (commentRx.containsMatchIn(line)) hasCommented = true
        }
        return !hasActive && hasCommented
    }

    fun extractDomainsRoutedTo(yaml: String, targetName: String): List<String> {
        val out = LinkedHashSet<String>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && (parts[0].equals("DOMAIN-SUFFIX", true) || parts[0].equals("DOMAIN", true))) {
                if (parts.drop(2).any { it.equals(targetName, ignoreCase = true) }) {
                    out.add(parts[1])
                }
            }
        }
        return out.toList()
    }

    fun extractProcessRules(yaml: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && parts[0].equals("PROCESS-NAME", true)) {
                val target = parts.drop(2).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }.joinToString(",")
                if (parts[1].isNotEmpty() && target.isNotEmpty()) {
                    out[parts[1]] = target
                }
            }
        }
        return out
    }

    fun upsertProcessRule(yaml: String, processName: String, targetChain: String): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        var rulesIdx = -1
        var existingIdx = -1
        var matchIdx = -1
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    rulesIdx = i
                } else {
                    inRules = false
                }
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && parts[0].equals("PROCESS-NAME", true) && parts[1].equals(processName, true)) {
                existingIdx = i
            } else if (parts.isNotEmpty() && parts[0].equals("MATCH", true)) {
                matchIdx = i
            }
        }
        val newLine = "  - PROCESS-NAME,$processName,$targetChain"
        when {
            targetChain.isBlank() && existingIdx >= 0 -> lines.removeAt(existingIdx)
            existingIdx >= 0 -> lines[existingIdx] = newLine
            targetChain.isBlank() -> Unit
            matchIdx >= 0 -> lines.add(matchIdx, newLine)
            rulesIdx >= 0 -> lines.add(rulesIdx + 1, newLine)
            else -> {
                lines.add("rules:")
                lines.add(newLine)
                lines.add("  - MATCH,DIRECT")
            }
        }
        return lines.joinToString("\n")
    }

    fun extractAllProcessRules(yamlText: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        var inRules = false
        for (line in yamlText.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && parts[0].equals("PROCESS-NAME", true)) {
                out.add(parts[1] to parts.drop(2).joinToString(","))
            }
        }
        return out
    }

    private val LOOP_GUARD_RULES = listOf(
        "PROCESS-NAME,ciadpi.exe,DIRECT",
        "PROCESS-NAME,ciadpi,DIRECT",
        "PROCESS-NAME,pwdtt.exe,DIRECT",
        "PROCESS-NAME,pwdtt,DIRECT",
        "PROCESS-NAME,mwcore-desktop.exe,DIRECT",
        "PROCESS-NAME,mwcore-desktop,DIRECT",
        "PROCESS-NAME,winws.exe,DIRECT",
        "PROCESS-NAME,winws2.exe,DIRECT"
    )

    fun extractDnsListenPort(yaml: String): Int {
        var inDns = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inDns = t.startsWith("dns:")
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("listen:")) {
                val raw = t.substringAfter("listen:").trim().trim('"', '\'')
                val port = raw.substringAfterLast(":").takeWhile(Char::isDigit).toIntOrNull()
                if (port != null && port in 1..65535) return port
            }
        }
        return 1053
    }

    private fun replaceDnsListenPort(yaml: String, port: Int): String {
        val lines = yaml.split("\n").toMutableList()
        var inDns = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inDns = t.startsWith("dns:")
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("listen:")) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
                lines[i] = "${indent}listen: 127.0.0.1:$port"
                return lines.joinToString("\n")
            }
        }
        return yaml
    }

    private fun prependLoopGuardRules(yaml: String): String {
        val lines = yaml.split("\n").toMutableList()
        val rulesIdx = lines.indexOfFirst {
            it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && !it.trim().startsWith("#") && it.trim().startsWith("rules:")
        }
        if (rulesIdx < 0) {
            return yaml + "\nrules:\n" + LOOP_GUARD_RULES.joinToString("\n") { "  - $it" } + "\n  - MATCH,DIRECT\n"
        }
        val existing = lines.drop(rulesIdx + 1).take(20).map { it.trim().removePrefix("-").trim().lowercase(Locale.US) }.toSet()
        val toInsert = LOOP_GUARD_RULES.filterNot { it.lowercase(Locale.US) in existing }
        if (toInsert.isNotEmpty()) {
            lines.addAll(rulesIdx + 1, toInsert.map { "  - $it" })
        }
        return lines.joinToString("\n")
    }

    fun buildRuntimeYaml(
        rawYaml: String,
        settings: DesktopSettings,
        effectiveMixedPort: Int = settings.mixedPort,
        effectiveDnsPort: Int? = null
    ): String {
        var yaml = rawYaml.replace("\r\n", "\n")
        // 1. Обновляем mode, mixed-port, dns.listen (если порт занят) и DNS enhanced-mode (fake-ip / redir-host)
        val topMode = if (settings.routingMode == DesktopRoutingMode.APPS_ONLY) "rule" else settings.routingMode.key
        yaml = replaceTopLevelScalar(yaml, "mode", topMode)
        yaml = replaceTopLevelScalar(yaml, "mixed-port", effectiveMixedPort.toString())
        if (effectiveDnsPort != null) {
            yaml = replaceDnsListenPort(yaml, effectiveDnsPort)
        }
        yaml = applyDesktopDnsEnhancedMode(yaml, settings.dnsEnhancedMode)

        // 2. Управляем блоком tun: в зависимости от режима трафика (Системный прокси vs TUN)
        yaml = upsertDesktopTunBlock(yaml, enabled = settings.trafficMode == DesktopTrafficMode.TUN)

        // 3. Автодобавление встроенных ByeDPI, TG-WS-Proxy, PWDTT и Zapret в runtime-конфиг при явном включении
        if (settings.byeDpiEnabled) {
            yaml = ensureProxyPresent(
                yaml, "ByeDPI",
                "  - name: \"ByeDPI\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.byeDpiPort}\n    udp: false"
            )
        }
        if (settings.tgWsEnabled) {
            yaml = ensureProxyPresent(
                yaml, DesktopTgWsManager.PROXY_NAME,
                "  - name: \"${DesktopTgWsManager.PROXY_NAME}\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.tgWsPort}\n    udp: false"
            )
        }
        if (settings.pwdttEnabled && settings.pwdttLink.isNotBlank()) {
            yaml = ensureProxyPresent(
                yaml, DesktopPwdttManager.PROXY_NAME,
                "  - name: \"${DesktopPwdttManager.PROXY_NAME}\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.pwdttPort}\n    udp: true"
            )
        }
        if (settings.zapretEnabled) {
            yaml = ensureProxyPresent(
                yaml, ZapretManager.PROXY_NAME,
                "  - name: \"${ZapretManager.PROXY_NAME}\"\n    type: direct"
            )
        }

        // 4. Режим Global (выбор группы ИЛИ цепочки + фильтр «Туннелировать только выбранные приложения»)
        if (settings.routingMode == DesktopRoutingMode.GLOBAL) {
            val target = if (settings.globalProxyChain.isNotEmpty()) {
                settings.globalProxyChain.joinToString(",")
            } else {
                settings.globalSelectedGroup.ifBlank { "PROXY" }
            }
            if (settings.globalProxyChain.isNotEmpty() || settings.globalTunnelAppsOnly || !target.equals("GLOBAL", true)) {
                yaml = replaceTopLevelScalar(yaml, "mode", "rule")
                if (settings.globalTunnelAppsOnly) {
                    val selectedProcs = (settings.globalTunnelProcesses +
                        extractAllProcessRules(yaml).filter { !it.second.equals("DIRECT", true) }.map { it.first }).distinct()
                    val rules = selectedProcs.map { proc -> "PROCESS-NAME,$proc,$target" } + listOf("MATCH,DIRECT")
                    yaml = replaceRules(yaml, rules)
                } else {
                    yaml = replaceRules(yaml, listOf("MATCH,$target"))
                }
            }
        }

        // 5. Режим «Только приложения» (Белый список / Чёрный список)
        if (settings.routingMode == DesktopRoutingMode.APPS_ONLY) {
            yaml = replaceTopLevelScalar(yaml, "mode", "rule")
            val procRules = extractAllProcessRules(yaml)
            if (!settings.appsOnlyBlacklist) {
                val whitelistLines = procRules
                    .filter { (_, target) -> !target.equals("DIRECT", true) && !target.equals("REJECT", true) }
                    .map { (proc, target) -> "PROCESS-NAME,$proc,$target" }
                yaml = replaceRules(yaml, whitelistLines + listOf("MATCH,DIRECT"))
            } else {
                val target = settings.appsOnlyProxyTarget.ifBlank {
                    extractAllTargetsForPicker(yaml).firstOrNull() ?: "DIRECT"
                }
                val excluded = (settings.appsOnlyBlacklistProcesses +
                    procRules.filter { (_, t) -> t.equals("DIRECT", true) }.map { it.first }).distinct()
                val blRules = excluded.map { proc -> "PROCESS-NAME,$proc,DIRECT" } + listOf("MATCH,$target")
                yaml = replaceRules(yaml, blRules)
            }
        }

        // 6. Анти-петля TUN: процессы локальных движков (ciadpi, pwdtt, winws, mwcore-desktop) всегда идут в DIRECT
        yaml = prependLoopGuardRules(yaml)

        return expandMultiHopRules(yaml)
    }

    private fun replaceTopLevelScalar(yaml: String, key: String, value: String): String {
        val lines = yaml.split("\n").toMutableList()
        val idx = lines.indexOfFirst { it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && it.trim().startsWith("$key:") }
        if (idx >= 0) lines[idx] = "$key: $value" else lines.add(0, "$key: $value")
        return lines.joinToString("\n")
    }

    private fun applyDesktopDnsEnhancedMode(yaml: String, dnsMode: DesktopDnsEnhancedMode): String {
        val lines = yaml.split("\n").toMutableList()
        var inDns = false
        var dnsIdx = -1
        var enhancedIdx = -1
        var hasSnifferTop = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                if (t.startsWith("dns:")) {
                    inDns = true
                    dnsIdx = i
                } else {
                    inDns = false
                    if (t.startsWith("sniffer:")) hasSnifferTop = true
                }
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("enhanced-mode:")) {
                enhancedIdx = i
            }
        }
        if (enhancedIdx >= 0) {
            val indent = lines[enhancedIdx].takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
            lines[enhancedIdx] = "${indent}enhanced-mode: ${dnsMode.key}"
        } else if (dnsIdx >= 0) {
            lines.add(dnsIdx + 1, "  enhanced-mode: ${dnsMode.key}")
        }
        var out = lines.joinToString("\n")
        if (dnsMode == DesktopDnsEnhancedMode.REDIR_HOST && !hasSnifferTop) {
            out += "\nsniffer:\n  enable: true\n  force-dns-mapping: true\n  parse-pure-ip: true\n  sniff:\n    HTTP:\n      ports: [80, 8080-8880]\n      override-destination: true\n    TLS:\n      ports: [443, 8443]\n"
        }
        return out
    }

    private fun upsertDesktopTunBlock(yaml: String, enabled: Boolean): String {
        val lines = yaml.split("\n")
        val out = mutableListOf<String>()
        var skipping = false
        for (line in lines) {
            val t = line.trim()
            val top = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (top) {
                if (t.startsWith("tun:")) {
                    skipping = true
                    continue
                }
                skipping = false
            }
            if (!skipping) out.add(line)
        }
        val tunYaml = if (enabled) {
            "\ntun:\n  enable: true\n  device: mwExtendedRoutes\n  stack: gvisor\n  auto-route: true\n  auto-detect-interface: true\n  dns-hijack:\n    - \"any:53\"\n"
        } else {
            "\ntun:\n  enable: false\n"
        }
        return out.joinToString("\n") + tunYaml
    }

    private fun ensureProxyPresent(yaml: String, name: String, block: String): String {
        val activeRx = Regex("^\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(name)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        if (yaml.lines().any { activeRx.containsMatchIn(it) }) return yaml
        val lines = yaml.split("\n").toMutableList()
        val idx = lines.indexOfFirst { it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && it.trim().startsWith("proxies:") }
        return if (idx >= 0) {
            lines.add(idx + 1, block)
            lines.joinToString("\n")
        } else {
            yaml + "\nproxies:\n" + block + "\n"
        }
    }

    private fun replaceRules(yaml: String, rules: List<String>): String {
        val lines = yaml.split("\n")
        val out = mutableListOf<String>()
        var skipping = false
        for (line in lines) {
            val t = line.trim()
            val top = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (top) {
                if (t.startsWith("rules:")) {
                    skipping = true
                    continue
                }
                skipping = false
            }
            if (!skipping) out.add(line)
        }
        return out.joinToString("\n") + "\nrules:\n" + rules.joinToString("\n") { "  - $it" } + "\n"
    }

    private fun expandMultiHopRules(yaml: String): String {
        val lines = yaml.split("\n").toMutableList()
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            val isMatch = parts.firstOrNull().equals("MATCH", true)
            val targetStart = if (isMatch) 1 else 2
            val tail = parts.drop(targetStart)
            val modifiers = tail.filter { it.equals("no-resolve", true) || it.equals("src", true) }
            val hops = tail.filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
            if (hops.size >= 2) {
                val rebuilt = (parts.take(targetStart) + listOf(hops.last()) + modifiers).joinToString(",")
                lines[i] = "  - $rebuilt"
            }
        }
        return lines.joinToString("\n")
    }
}
