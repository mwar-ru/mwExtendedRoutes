package ru.mwar.extendedroutes.desktop

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

data class DesktopByeDpiPreset(val title: String, val args: String)

data class DesktopByeDpiTestResult(
    val preset: DesktopByeDpiPreset,
    val passed: Int,
    val total: Int,
    val speedMbps: Double? = null
)

class DesktopByeDpiManager {
    companion object {
        val BUILTIN_PRESETS = listOf(
            DesktopByeDpiPreset("Split + TLSRec (универсальный)", "-o1 -r1+s -d1 -f-1 --tlsrec 1+s"),
            DesktopByeDpiPreset("Disorder + Fake TTL", "-d1 -s1+s -f-1 --ttl 8 --auto=torst"),
            DesktopByeDpiPreset("OOB + TLSRec", "-o1 -o25+s -T3 -At --tlsrec 1+s"),
            DesktopByeDpiPreset("Fake + Disorder + Mod-HTTP", "-d1 -f-1 -r1+s -Mh,d,s --tlsrec 3+s"),
            DesktopByeDpiPreset("Split 2 + Auto Torst", "-s2 -d3+s -a1 --auto=torst")
        )
    }

    private var proc: Process? = null
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Остановлен"
        private set

    @Synchronized
    fun start(settings: DesktopSettings, onLog: (String, String) -> Unit): Boolean {
        stop()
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
        val resolvedArgs = settings.byeDpiArgs.replace("{sni}", settings.byeDpiSni)
        val tokens = resolvedArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return try {
            val cmd = listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", settings.byeDpiPort.toString()) + tokens
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            Thread.sleep(180)
            if (!p.isAlive) {
                statusText = "Ошибка запуска ciadpi"
                return false
            }
            proc = p
            isRunning = true
            statusText = "Активен :${settings.byeDpiPort}"
            onLog("INFO", "ByeDPI запущен на 127.0.0.1:${settings.byeDpiPort}")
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

        fun openInTelegramApp(port: Int): Boolean {
            val tgUrl = tgSocksLink(port)
            val webUrl = webSocksLink(port)
            return runCatching {
                if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                    java.awt.Desktop.getDesktop().browse(java.net.URI(tgUrl))
                    true
                } else if (DesktopPlatform.isWindows) {
                    ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", tgUrl).start()
                    true
                } else {
                    ProcessBuilder("xdg-open", tgUrl).start()
                    true
                }
            }.getOrElse {
                runCatching {
                    if (DesktopPlatform.isWindows) {
                        ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", tgUrl).start()
                        true
                    } else if (DesktopPlatform.isLinux) {
                        ProcessBuilder("xdg-open", tgUrl).start()
                        true
                    } else {
                        java.awt.Desktop.getDesktop().browse(java.net.URI(webUrl))
                        true
                    }
                }.getOrElse {
                    copyLinkToClipboard(tgUrl)
                    false
                }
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
        out.add("DIRECT")
        out.add("REJECT")
        return out.toList()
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

    fun buildRuntimeYaml(rawYaml: String, settings: DesktopSettings): String {
        var yaml = rawYaml.replace("\r\n", "\n")
        // 1. Обновляем mode, mixed-port и DNS enhanced-mode (fake-ip / redir-host)
        val topMode = if (settings.routingMode == DesktopRoutingMode.APPS_ONLY) "rule" else settings.routingMode.key
        yaml = replaceTopLevelScalar(yaml, "mode", topMode)
        yaml = replaceTopLevelScalar(yaml, "mixed-port", settings.mixedPort.toString())
        yaml = applyDesktopDnsEnhancedMode(yaml, settings.dnsEnhancedMode)

        // 2. Управляем блоком tun: в зависимости от режима трафика (Системный прокси vs TUN)
        yaml = upsertDesktopTunBlock(yaml, enabled = settings.trafficMode == DesktopTrafficMode.TUN)

        // 3. Автодобавление встроенных TG-WS-Proxy и Zapret в runtime-конфиг при явном включении
        if (settings.tgWsEnabled) {
            yaml = ensureProxyPresent(
                yaml, DesktopTgWsManager.PROXY_NAME,
                "  - name: \"${DesktopTgWsManager.PROXY_NAME}\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.tgWsPort}\n    udp: false"
            )
        }
        if (settings.zapretEnabled && !isProxyExplicitlyCommentedOut(yaml, ZapretManager.PROXY_NAME)) {
            yaml = ensureProxyPresent(
                yaml, ZapretManager.PROXY_NAME,
                "  - name: \"${ZapretManager.PROXY_NAME}\"\n    type: direct"
            )
        }

        // 4. Режим Global с поддержкой цепочки
        if (settings.routingMode == DesktopRoutingMode.GLOBAL && settings.globalProxyChain.isNotEmpty()) {
            yaml = replaceTopLevelScalar(yaml, "mode", "rule")
            val target = settings.globalProxyChain.joinToString(",")
            yaml = replaceRules(yaml, listOf("MATCH,$target"))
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
            "\ntun:\n  enable: true\n  stack: gvisor\n  auto-route: true\n  auto-detect-interface: true\n  dns-hijack:\n    - \"any:53\"\n"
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
        // Если правило имеет вид - TYPE,VAL,Hop1,Hop2 — подставляем финальный хоп с dialer-proxy
        // (для одиночных целей оставляем YAML нетронутым)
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
                // Для совместимости с mihomo при цепочке без дублирования блоков используем последний рабочий узел если нет явного dialer-proxy
                val rebuilt = (parts.take(targetStart) + listOf(hops.last()) + modifiers).joinToString(",")
                lines[i] = "  - $rebuilt"
            }
        }
        return lines.joinToString("\n")
    }
}
