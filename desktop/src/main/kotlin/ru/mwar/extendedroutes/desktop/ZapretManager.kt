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
    val speedMbps: Double? = null,
    val speedTested: Boolean = false
)

class ZapretManager {
    companion object {
        const val PROXY_NAME = "Zapret"
        const val RECOMMENDED_VERSION = "2.0.0"
        const val VERSION_FILE_NAME = "zapret.version"
        const val REPO_OWNER = "Flowseal"
        const val REPO_NAME = "zapret-discord-youtube"

        val DEFAULT_TEST_SITES = listOf(
            "https://www.youtube.com/generate_204",
            "https://discord.com/api/v10/gateway",
            "https://i.ytimg.com/generate_204",
            "https://telegram.org/",
            "https://x.com/"
        )

        private const val SPEED_TEST_URL = "https://speed.cloudflare.com/__down?bytes=2500000"
    }

    private var activeProcess: Process? = null
    @Volatile
    var isRunning: Boolean = false
        private set
    @Volatile
    var statusText: String = "Отключён (рек. v$RECOMMENDED_VERSION)"
        private set

    fun readInstalledVersion(dir: File): String {
        val vf = File(dir, VERSION_FILE_NAME)
        if (vf.exists()) {
            val txt = runCatching { vf.readText(Charsets.UTF_8).trim() }.getOrDefault("")
            if (txt.isNotEmpty()) return txt
        }
        return if (dir.exists() && listStrategies(dir).isNotEmpty()) "неизвестна" else "не установлен"
    }

    fun listStrategies(dir: File): List<ZapretStrategyItem> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files = dir.listFiles { f ->
            f.isFile && f.name.lowercase().endsWith(".bat") && f.name.lowercase().startsWith("general")
        }?.sortedBy { it.name.lowercase() } ?: return emptyList()

        return files.mapNotNull { bat ->
            val args = parseBatWinwsArgs(bat, dir)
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
     * подставляя пути %BIN% и %LISTS% без необходимости запускать cmd-окно.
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
        if (afterExe.isEmpty()) return emptyList()

        val binPath = File(zapretDir, "bin").absolutePath + File.separator
        val listsPath = File(zapretDir, "lists").absolutePath + File.separator
        val resolved = afterExe
            .replace("%BIN%", binPath, ignoreCase = true)
            .replace("%LISTS%", listsPath, ignoreCase = true)
            .replace("%GameFilter%", "1024-65535", ignoreCase = true)
            .replace("%GameFilterTCP%", "1024-65535", ignoreCase = true)
            .replace("%GameFilterUDP%", "1024-65535", ignoreCase = true)

        return splitShellArgs(resolved)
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

    fun shouldRun(settings: DesktopSettings, rawYaml: String): Boolean {
        if (!settings.zapretEnabled) return false
        if (DesktopYamlHelper.isProxyExplicitlyCommentedOut(rawYaml, PROXY_NAME)) return false
        return true
    }

    fun syncRuleHosts(dir: File, rawYaml: String) {
        val listsDir = File(dir, "lists")
        if (!listsDir.exists()) return
        val hosts = DesktopYamlHelper.extractDomainsRoutedTo(rawYaml, PROXY_NAME)
        if (hosts.isEmpty()) return
        runCatching {
            File(listsDir, "mw-rules-hosts.txt").writeText(hosts.joinToString("\n") + "\n", Charsets.UTF_8)
        }
    }

    @Synchronized
    fun startIfActive(settings: DesktopSettings, rawYaml: String, onLog: (String, String) -> Unit): Boolean {
        if (!settings.zapretEnabled) {
            stop(silent = true)
            statusText = "Отключён (v${readInstalledVersion(settings.resolvedZapretDir())})"
            return false
        }
        if (DesktopYamlHelper.isProxyExplicitlyCommentedOut(rawYaml, PROXY_NAME)) {
            stop(silent = true)
            statusText = "Закомментирован в YAML"
            onLog("INFO", "Zapret закомментирован в YAML — запуск пропущен")
            return false
        }
        val dir = settings.resolvedZapretDir()
        val strategies = listStrategies(dir)
        val chosen = strategies.firstOrNull { it.fileName.equals(settings.zapretStrategy, ignoreCase = true) }
            ?: strategies.firstOrNull()
        if (chosen == null) {
            stop(silent = true)
            statusText = "Стратегии не найдены в ${dir.name}"
            onLog("WARN", "Zapret: не найдены файлы general*.bat в ${dir.absolutePath}")
            return false
        }
        syncRuleHosts(dir, rawYaml)
        return startStrategy(dir, chosen, onLog)
    }

    @Synchronized
    fun startStrategy(dir: File, strategy: ZapretStrategyItem, onLog: (String, String) -> Unit): Boolean {
        stop(silent = true)
        return try {
            val cmd = buildLaunchCommand(dir, strategy)
            if (cmd.isEmpty()) {
                statusText = if (DesktopPlatform.isLinux) {
                    "Установите nfqws (zapret) в системе"
                } else {
                    "winws.exe не найден в ${dir.absolutePath}"
                }
                onLog("ERROR", "Zapret: $statusText")
                return false
            }
            val pb = ProcessBuilder(cmd).directory(dir)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            Thread.sleep(250)
            if (!proc.isAlive) {
                val errOut = runCatching { proc.inputStream.bufferedReader().readText().take(240) }.getOrDefault("")
                statusText = "Не запустился (нужны права администратора)"
                onLog("ERROR", "Zapret завершился сразу: $errOut")
                return false
            }
            activeProcess = proc
            isRunning = true
            val ver = readInstalledVersion(dir)
            statusText = "Активен · ${strategy.displayName} (v$ver)"
            onLog("INFO", "Zapret запущен: ${strategy.displayName} (v$ver)")
            true
        } catch (t: Throwable) {
            statusText = "Ошибка: ${t.message ?: t.javaClass.simpleName}"
            onLog("ERROR", "Zapret сбой запуска: $statusText")
            false
        }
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
            val localNfqws = File(dir, "bin/nfqws")
            val sysNfqws = listOf("/usr/bin/nfqws", "/usr/local/bin/nfqws", "/opt/zapret/nfq/nfqws")
                .map(::File).firstOrNull { it.exists() && it.canExecute() }
            val exe = when {
                localNfqws.exists() -> localNfqws.absolutePath
                sysNfqws != null -> sysNfqws.absolutePath
                else -> return emptyList()
            }
            val translated = strategy.winwsArgs.filterNot { it.startsWith("--wf-") }
            listOf("pkexec", exe, "--qnum=200") + translated
        }
    }

    @Synchronized
    fun stop(silent: Boolean = false) {
        val p = activeProcess
        activeProcess = null
        isRunning = false
        if (p != null) {
            runCatching { p.destroy() }
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
        if (!silent) {
            statusText = "Остановлен"
        }
    }

    fun checkLatestVersion(dir: File): ZapretVersionInfo {
        val installed = readInstalledVersion(dir)
        val exists = dir.exists() && dir.isDirectory
        return try {
            val conn = (URL("https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest").openConnection() as HttpURLConnection).apply {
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
                return ZapretVersionInfo(installed, RECOMMENDED_VERSION, "", false, exists, "GitHub HTTP $code")
            }
            val tag = JSONObject(body).optString("tag_name", "").trim().removePrefix("v")
            val newer = tag.isNotBlank() && compareSemver(tag, installed) > 0
            ZapretVersionInfo(
                installedVersion = installed,
                recommendedVersion = RECOMMENDED_VERSION,
                latestVersion = tag,
                hasUpdate = newer,
                folderExists = exists,
                message = if (newer) "Доступна v$tag (установлена $installed)" else "Актуально: $installed (последняя v$tag)"
            )
        } catch (t: Throwable) {
            ZapretVersionInfo(installed, RECOMMENDED_VERSION, "", false, exists, "Ошибка проверки: ${t.message}")
        }
    }

    /**
     * Скачивает и распаковывает выбранную версию (рекомендуемую 2.0.0 или latest) в целевую папку zapret,
     * сохраняя пользовательские файлы lists/*-user.txt и обновляя zapret.version.
     */
    fun installOrUpdate(dir: File, targetVersion: String?, onProgress: (String) -> Unit): Result<String> = runCatching {
        stop(silent = true)
        val version = if (targetVersion.isNullOrBlank() || targetVersion == "latest") {
            onProgress("Поиск последней версии $REPO_OWNER/$REPO_NAME...")
            val info = checkLatestVersion(dir)
            info.latestVersion.ifBlank { RECOMMENDED_VERSION }
        } else {
            targetVersion.removePrefix("v")
        }

        // Резервируем пользовательские списки
        val preserved = mutableMapOf<String, ByteArray>()
        val listsDir = File(dir, "lists")
        if (listsDir.exists()) {
            listsDir.listFiles()?.filter { it.isFile && (it.name.contains("user") || it.name == "mw-rules-hosts.txt") }?.forEach {
                preserved[it.name] = it.readBytes()
            }
        }

        val zipUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$version/zapret-discord-youtube-$version.zip"
        onProgress("Загрузка zapret v$version...")
        val tmpZip = File.createTempFile("zapret-$version-", ".zip")
        try {
            val conn = (URL(zipUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12000
                readTimeout = 30000
                setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
            }
            if (conn.responseCode !in 200..299) {
                error("Не удалось скачать v$version (HTTP ${conn.responseCode})")
            }
            conn.inputStream.use { input ->
                FileOutputStream(tmpZip).use { output -> input.copyTo(output) }
            }
            conn.disconnect()

            onProgress("Распаковка в ${dir.absolutePath}...")
            dir.mkdirs()
            val canonicalRoot = dir.canonicalFile
            ZipInputStream(tmpZip.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val cleanName = entry.name.removePrefix("/").let { n ->
                        val parts = n.split('/')
                        if (parts.size > 1 && parts[0].startsWith("zapret-discord-youtube")) parts.drop(1).joinToString("/") else n
                    }
                    if (cleanName.isNotEmpty()) {
                        val dest = File(dir, cleanName).canonicalFile
                        if (dest.path.startsWith(canonicalRoot.path)) {
                            if (entry.isDirectory) {
                                dest.mkdirs()
                            } else {
                                dest.parentFile?.mkdirs()
                                FileOutputStream(dest).use { out -> zis.copyTo(out) }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            // Восстанавливаем пользовательские списки
            if (preserved.isNotEmpty()) {
                val targetLists = File(dir, "lists").apply { mkdirs() }
                preserved.forEach { (name, bytes) -> File(targetLists, name).writeBytes(bytes) }
            }

            File(dir, VERSION_FILE_NAME).writeText(version + "\n", Charsets.UTF_8)
            onProgress("Zapret v$version установлен")
            version
        } finally {
            tmpZip.delete()
        }
    }

    /**
     * Полный прогон всех стратегий Zapret + тест скорости для Топ-N (или всех) лучших стратегий,
     * аналогично тестеру ByeDPI.
     */
    suspend fun testAllStrategies(
        dir: File,
        speedTopCount: Int, // 3, 5, 10, или 0 (= все)
        onProgress: (String) -> Unit,
        onLog: (String, String) -> Unit
    ): List<ZapretTestResult> = withContext(Dispatchers.IO) {
        val strategies = listStrategies(dir)
        if (strategies.isEmpty()) {
            onProgress("Стратегии не найдены в ${dir.absolutePath}")
            return@withContext emptyList()
        }

        val initialResults = mutableListOf<ZapretTestResult>()
        strategies.forEachIndexed { idx, strat ->
            onProgress("Тест ${idx + 1}/${strategies.size}: ${strat.displayName}...")
            val started = startStrategy(dir, strat, onLog)
            if (!started) {
                initialResults.add(ZapretTestResult(strat, 0, DEFAULT_TEST_SITES.size, 9999))
                return@forEachIndexed
            }
            Thread.sleep(350)
            val siteChecks = coroutineScope {
                DEFAULT_TEST_SITES.map { url ->
                    async(Dispatchers.IO) { probeSite(url) }
                }.awaitAll()
            }
            val passed = siteChecks.count { it.first }
            val avgMs = siteChecks.filter { it.first }.map { it.second }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
            initialResults.add(ZapretTestResult(strat, passed, DEFAULT_TEST_SITES.size, avgMs))
            stop(silent = true)
        }

        val ranked = initialResults.sortedWith(
            compareByDescending<ZapretTestResult> { it.passedSites }.thenBy { it.avgLatencyMs }
        )

        val candidatesForSpeed = ranked.filter { it.passedSites > 0 }.let { working ->
            if (speedTopCount <= 0) working else working.take(speedTopCount)
        }

        val speedByFile = mutableMapOf<String, Double>()
        candidatesForSpeed.forEachIndexed { idx, item ->
            onProgress("Тест скорости ${idx + 1}/${candidatesForSpeed.size}: ${item.strategy.displayName}...")
            if (startStrategy(dir, item.strategy, onLog)) {
                Thread.sleep(350)
                val mbps = measureDownloadMbps()
                speedByFile[item.strategy.fileName] = mbps
                stop(silent = true)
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

    private fun probeSite(urlStr: String): Pair<Boolean, Int> {
        val t0 = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 3500
                readTimeout = 3500
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val code = conn.responseCode
            val ms = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
            (code in 200..499) to ms
        } catch (_: Throwable) {
            false to 9999
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun measureDownloadMbps(): Double {
        var conn: HttpURLConnection? = null
        return try {
            val t0 = System.nanoTime()
            conn = (URL(SPEED_TEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 6000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            var totalBytes = 0L
            val buf = ByteArray(16 * 1024)
            conn.inputStream.use { inp ->
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    totalBytes += n
                    if ((System.nanoTime() - t0) > 4_000_000_000L) break
                }
            }
            val sec = ((System.nanoTime() - t0) / 1_000_000_000.0).coerceAtLeast(0.05)
            ((totalBytes * 8.0) / 1_000_000.0) / sec
        } catch (_: Throwable) {
            0.0
        } finally {
            runCatching { conn?.disconnect() }
        }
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
