package ru.mwar.extendedroutes.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

data class DesktopLogEntry(
    val time: String,
    val level: String,
    val tag: String,
    val message: String
)

data class DesktopProxyGroupLive(
    val name: String,
    val type: String,
    val now: String,
    val all: List<String>
)

data class DesktopProxyHttpResponse(
    val ok: Boolean,
    val statusCode: Int = 0,
    val body: String = "",
    val location: String = "",
    val etag: String = "",
    val retryAfter: String = "",
    val rateLimitReset: String = "",
    val proxyUsed: String = "DIRECT",
    val error: String = ""
)

data class DesktopConnectionItem(
    val id: String,
    val host: String,
    val dstIp: String,
    val dstPort: String,
    val process: String,
    val network: String = "TCP",
    val rule: String,
    val chains: List<String>,
    val upload: Long,
    val download: Long,
    val upSpeed: Long = 0L,
    val downSpeed: Long = 0L,
    val isActive: Boolean = true,
    val startMs: Long = 0L,
    val closedAtMs: Long = 0L
) {
    val displayHost: String get() = host.ifBlank { dstIp }.ifBlank { "unknown" }
    val chainPath: String get() = chains.reversed().joinToString(" → ").ifBlank { "DIRECT" }
    val finalNode: String get() = chains.firstOrNull().orEmpty().ifBlank { "DIRECT" }
}

data class DesktopConnectionsSnapshot(
    val upSpeed: Long = 0L,
    val downSpeed: Long = 0L,
    val downloadTotal: Long = 0L,
    val uploadTotal: Long = 0L,
    val memoryBytes: Long = 0L,
    val connections: List<DesktopConnectionItem> = emptyList(),
    val closedConnections: List<DesktopConnectionItem> = emptyList(),
    val sessionStartedMs: Long = 0L,
    val oldestConnMs: Long = 0L,
    val lastUpdatedMs: Long = 0L
)

class DesktopCoreClient {
    private var process: Process? = null
    private var apiPort: Int = 19099
    private val token: String = UUID.randomUUID().toString().replace("-", "")
    private var prevConnSampleMs: Long = 0L
    private var sessionStartedMs: Long = 0L
    private var prevTotalUp: Long = 0L
    private var prevTotalDown: Long = 0L
    private var prevConnMap: Map<String, DesktopConnectionItem> = emptyMap()
    private val recentClosedBuffer = java.util.LinkedList<DesktopConnectionItem>()

    private fun baseUrl(path: String): String = "http://127.0.0.1:$apiPort$path"

    private val pidFile: File get() = File(DesktopDirs.dataDir, "mwcore-desktop.pid")

    private fun exeBaseName(ph: ProcessHandle): String {
        val raw = ph.info().command().orElse("").trim()
        if (raw.isEmpty()) return ""
        val fileName = raw.substringAfterLast('\\').substringAfterLast('/').lowercase()
        return fileName.removeSuffix(".exe")
    }

    private fun findRunningConflictingWindowsServices(candidates: List<String>): List<String> {
        if (!DesktopPlatform.isWindows || candidates.isEmpty()) return emptyList()
        return runCatching {
            // Один вызов sc.exe вместо 7 последовательных — экономит 500-2000 мс на холодном старте Windows
            val p = ProcessBuilder("sc.exe", "query", "type=", "service", "state=", "active")
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
            val activeNames = out.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("SERVICE_NAME:", ignoreCase = true) || it.startsWith("DISPLAY_NAME:", ignoreCase = true) }
                .map { it.substringAfter(':').trim().lowercase(Locale.US) }
                .toSet()
            candidates.filter { it.lowercase(Locale.US) in activeNames }
        }.getOrDefault(emptyList())
    }

    /**
     * Ищет и принудительно останавливает конфликтующие процессы и службы mihomo / clash / старые mwcore-desktop
     * перед запуском нашего ядра, чтобы освободить порты (7897 / 1053) и WinTUN без костыльной смены порта.
     */
    fun stopConflictingMihomoProcesses(onLog: (String, String) -> Unit): Int {
        val selfPid = ProcessHandle.current().pid()
        val myDaemonPid = process?.pid()
        val conflictTargets = mutableListOf<Pair<ProcessHandle, String>>()

        runCatching {
            ProcessHandle.allProcesses().forEach { ph ->
                val pid = ph.pid()
                if (pid == selfPid || pid == myDaemonPid || !ph.isAlive) return@forEach
                val base = exeBaseName(ph)
                val isConflict = base == "mwcore-desktop" ||
                    base == "mihomo" ||
                    base.startsWith("mihomo-") ||
                    base.startsWith("verge-mihomo") ||
                    base == "clash" ||
                    base == "clash-meta" ||
                    base == "clash-core" ||
                    base == "clash-verge-service" ||
                    base == "clash-nyanpasu-service" ||
                    base == "flclashcore"
                if (isConflict) {
                    conflictTargets.add(ph to base)
                }
            }
        }

        val runningServices = if (DesktopPlatform.isWindows) {
            findRunningConflictingWindowsServices(
                listOf(
                    "clash_verge_service",
                    "Clash Verge Service",
                    "MihomoPartyService",
                    "ClashMetaService",
                    "mihomo",
                    "mihomo-service",
                    "clash-verge-service"
                )
            )
        } else {
            emptyList()
        }

        if (conflictTargets.isEmpty() && runningServices.isEmpty()) {
            return 0
        }

        var stoppedCount = 0
        val stubborn = mutableListOf<Pair<Long, String>>()
        for ((ph, base) in conflictTargets) {
            val pid = ph.pid()
            onLog("WARN", "Обнаружен конфликтующий процесс $base (PID $pid) — принудительная остановка...")
            runCatching { ph.destroy() }
        }
        if (conflictTargets.isNotEmpty()) {
            Thread.sleep(150)
        }
        for ((ph, base) in conflictTargets) {
            if (ph.isAlive) {
                runCatching { ph.destroyForcibly() }
            }
        }
        if (conflictTargets.isNotEmpty()) {
            Thread.sleep(150)
        }
        for ((ph, base) in conflictTargets) {
            if (ph.isAlive) {
                stubborn.add(ph.pid() to base)
            } else {
                stoppedCount++
                onLog("INFO", "Остановлен конфликтующий процесс $base (PID ${ph.pid()})")
            }
        }

        if (DesktopPlatform.isWindows && (stubborn.isNotEmpty() || runningServices.isNotEmpty())) {
            val scriptFile = File(DesktopDirs.dataDir, "stop-mihomo-conflicts.ps1")
            val ps = buildString {
                for (svc in runningServices) {
                    val safeSvc = svc.replace("'", "''")
                    append("Stop-Service -Name '$safeSvc' -Force -ErrorAction SilentlyContinue\n")
                    append("sc.exe stop '$safeSvc' | Out-Null\n")
                }
                for ((pid, _) in stubborn) {
                    append("Stop-Process -Id $pid -Force -ErrorAction SilentlyContinue\n")
                    append("taskkill.exe /F /PID $pid 2>\$null | Out-Null\n")
                }
                // На случай если служба успела перезапустить дочерний mihomo до своей остановки
                if (runningServices.isNotEmpty()) {
                    append("Start-Sleep -Milliseconds 150\n")
                    append("Get-Process -ErrorAction SilentlyContinue | Where-Object { \$_.ProcessName -match '^(mihomo|verge-mihomo|clash-meta|clash-core|clash-verge-service|flclashcore)' } | Stop-Process -Force -ErrorAction SilentlyContinue\n")
                }
            }
            runCatching { scriptFile.writeText(ps, Charsets.UTF_8) }
            if (runningServices.isNotEmpty()) {
                onLog("WARN", "Остановка конфликтующих служб Windows: ${runningServices.joinToString(", ")}")
            }
            val ok = runCatching {
                val cmd = if (DesktopPlatform.isAdmin) {
                    listOf(
                        "powershell.exe", "-ExecutionPolicy", "Bypass", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-File", scriptFile.absolutePath
                    )
                } else {
                    val safeScript = scriptFile.absolutePath.replace("'", "''")
                    onLog("INFO", "Запрос UAC для остановки системных процессов/служб mihomo...")
                    listOf(
                        "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-Command", "Start-Process powershell.exe -ArgumentList '-ExecutionPolicy','Bypass','-NoProfile','-WindowStyle','Hidden','-File','$safeScript' -Verb RunAs -WindowStyle Hidden -Wait"
                    )
                }
                val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
                p.waitFor(18, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
            }.getOrDefault(false)
            if (ok) {
                stoppedCount += stubborn.size + runningServices.size
                onLog("INFO", "Конфликтующие процессы/службы mihomo остановлены")
            } else {
                onLog("WARN", "Не удалось полностью остановить часть конфликтующих процессов mihomo (возможно отклонён UAC)")
            }
        } else if (DesktopPlatform.isLinux && stubborn.isNotEmpty()) {
            val pidArgs = stubborn.map { it.first.toString() }
            val ok = runCatching {
                val p = ProcessBuilder(listOf("pkexec", "kill", "-9") + pidArgs)
                    .redirectErrorStream(true).start()
                p.waitFor(12, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
            }.getOrDefault(false)
            if (ok) {
                stoppedCount += stubborn.size
                onLog("INFO", "Конфликтующие процессы mihomo остановлены через pkexec")
            }
        }

        if (stoppedCount > 0) {
            Thread.sleep(350)
        }
        return stoppedCount
    }

    private fun killStaleDaemon() {
        runCatching {
            if (!pidFile.exists()) return
            val oldPid = pidFile.readText(Charsets.UTF_8).trim().toLongOrNull() ?: return
            ProcessHandle.of(oldPid).ifPresent { ph ->
                val cmd = ph.info().command().orElse("").lowercase()
                if (cmd.contains("mwcore-desktop")) {
                    ph.destroy()
                    Thread.sleep(150)
                    if (ph.isAlive) ph.destroyForcibly()
                }
            }
            pidFile.delete()
        }
    }

    fun isTcpPortAvailable(port: Int): Boolean = runCatching {
        ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1")).use { true }
    }.getOrDefault(false)

    fun isUdpPortAvailable(port: Int): Boolean = runCatching {
        java.net.DatagramSocket(port, java.net.InetAddress.getByName("127.0.0.1")).use { true }
    }.getOrDefault(false)

    fun findFreePort(preferred: Int, requireUdp: Boolean = false): Int {
        if (isTcpPortAvailable(preferred) && (!requireUdp || isUdpPortAvailable(preferred))) {
            return preferred
        }
        val base = if (preferred < 10000) preferred + 10000 else preferred + 100
        for (candidate in base..(base + 60)) {
            if (candidate in 1024..65535 && isTcpPortAvailable(candidate) && (!requireUdp || isUdpPortAvailable(candidate))) {
                return candidate
            }
        }
        return runCatching { ServerSocket(0).use { it.localPort } }.getOrDefault(preferred + 1)
    }

    @Synchronized
    fun ensureDaemonRunning(): Result<Unit> {
        val p = process
        if (p != null && p.isAlive && checkHealth()) {
            return Result.success(Unit)
        }
        killStaleDaemon()
        val bin = DesktopDirs.resolveBin("mwcore-desktop")
        if (!bin.exists()) {
            return Result.failure(IllegalStateException("Бинарник ядра не найден: ${bin.absolutePath}"))
        }
        if (!DesktopPlatform.isWindows && !bin.canExecute()) {
            bin.setExecutable(true)
        }
        apiPort = runCatching { ServerSocket(0).use { it.localPort } }.getOrDefault(19099)
        val pb = ProcessBuilder(
            bin.absolutePath,
            "-listen", "127.0.0.1:$apiPort",
            "-token", token
        ).directory(DesktopDirs.dataDir)
        pb.redirectErrorStream(true)
        val started = pb.start()
        process = started
        runCatching { pidFile.writeText(started.pid().toString(), Charsets.UTF_8) }
        Thread {
            runCatching { started.inputStream.use { inp -> val buf = ByteArray(4096); while (inp.read(buf) >= 0) {} } }
        }.apply { isDaemon = true; name = "mwcore-stdout-drain" }.start()

        repeat(30) {
            Thread.sleep(100)
            if (checkHealth()) return Result.success(Unit)
        }
        return Result.failure(IllegalStateException("mwcore-desktop не ответил на порту $apiPort"))
    }

    fun checkHealth(): Boolean = runCatching {
        val resp = request("GET", "/api/health", null)
        JSONObject(resp).optBoolean("ok", false)
    }.getOrDefault(false)

    fun startCore(configYaml: String): Result<String> {
        ensureDaemonRunning().onFailure { return Result.failure(it) }
        val payload = JSONObject().apply {
            put("homeDir", DesktopDirs.dataDir.absolutePath)
            put("configYaml", configYaml)
        }
        return runCatching {
            val resp = JSONObject(request("POST", "/api/start", payload.toString()))
            if (!resp.optBoolean("ok", false)) {
                error(resp.optString("error", "Неизвестная ошибка запуска mihomo"))
            }
            sessionStartedMs = System.currentTimeMillis()
            resp.optString("coreInfo", "mihomo desktop")
        }
    }

    fun reloadCore(configYaml: String): Result<Unit> {
        if (!checkHealth()) return Result.failure(IllegalStateException("Ядро не запущено"))
        val payload = JSONObject().put("configYaml", configYaml)
        return runCatching {
            val resp = JSONObject(request("POST", "/api/reload", payload.toString()))
            if (!resp.optBoolean("ok", false)) {
                error(resp.optString("error", "Ошибка reload"))
            }
        }
    }

    fun stopCore() {
        runCatching { request("POST", "/api/stop", "{}") }
        prevConnSampleMs = 0L
        sessionStartedMs = 0L
        prevTotalUp = 0L
        prevTotalDown = 0L
        prevConnMap = emptyMap()
        synchronized(recentClosedBuffer) {
            recentClosedBuffer.clear()
        }
    }

    fun waitPortsReleased(mixedPort: Int, dnsPort: Int, timeoutMs: Long = 1200L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isTcpPortAvailable(mixedPort) && isTcpPortAvailable(dnsPort) && isUdpPortAvailable(dnsPort)) {
                return true
            }
            Thread.sleep(80)
        }
        return isTcpPortAvailable(mixedPort) && isTcpPortAvailable(dnsPort) && isUdpPortAvailable(dnsPort)
    }

    fun restartDaemon(): Result<Unit> {
        shutdown()
        Thread.sleep(150)
        return ensureDaemonRunning()
    }

    fun flushWindowsDnsCacheAsync() {
        if (!DesktopPlatform.isWindows) return
        Thread {
            runCatching {
                ProcessBuilder("ipconfig.exe", "/flushdns")
                    .redirectErrorStream(true)
                    .start()
                    .waitFor(4, java.util.concurrent.TimeUnit.SECONDS)
            }
        }.apply { isDaemon = true; name = "win-flushdns" }.start()
    }

    fun startEmbeddedTgWs(listenAddr: String, dcIps: String, verbose: Boolean): Result<String> {
        ensureDaemonRunning().onFailure { return Result.failure(it) }
        val payload = JSONObject().apply {
            put("listenAddr", listenAddr)
            put("dcIps", dcIps)
            put("verbose", verbose)
        }
        return runCatching {
            val resp = JSONObject(request("POST", "/api/tgws/start", payload.toString()))
            if (!resp.optBoolean("ok", false)) {
                error(resp.optString("error", "Ошибка запуска TG-WS-Proxy"))
            }
            resp.optString("status", "Активен")
        }
    }

    fun stopEmbeddedTgWs() {
        runCatching { request("POST", "/api/tgws/stop", "{}") }
    }

    fun getConnectionsSnapshot(): DesktopConnectionsSnapshot {
        return runCatching {
            val nowMs = System.currentTimeMillis()
            val dtSec = if (prevConnSampleMs > 0L) ((nowMs - prevConnSampleMs) / 1000.0).coerceAtLeast(0.25) else 1.0
            val j = JSONObject(request("GET", "/api/connections", null))
            val snapObj = j.optJSONObject("snapshot") ?: j
            val arr = snapObj.optJSONArray("connections") ?: JSONArray()
            val list = ArrayList<DesktopConnectionItem>(arr.length())
            val currentMap = LinkedHashMap<String, DesktopConnectionItem>(arr.length())
            var sumUpSpeed = 0L
            var sumDownSpeed = 0L
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val id = c.optString("id", "").ifBlank { "conn_$i" }
                val meta = c.optJSONObject("metadata") ?: JSONObject()
                val chainsArr = c.optJSONArray("chains") ?: JSONArray()
                val chains = (0 until chainsArr.length()).mapNotNull { chainsArr.optString(it).takeIf(String::isNotBlank) }
                val ruleBase = c.optString("rule", "")
                val rulePayload = c.optString("rulePayload", "")
                val ruleFull = if (rulePayload.isNotBlank()) "$ruleBase($rulePayload)" else ruleBase
                val upBytes = c.optLong("upload", 0L).coerceAtLeast(0L)
                val downBytes = c.optLong("download", 0L).coerceAtLeast(0L)
                val prev = prevConnMap[id]
                val itemUpSpeed = if (prev != null && upBytes >= prev.upload) ((upBytes - prev.upload) / dtSec).toLong().coerceAtLeast(0L) else 0L
                val itemDownSpeed = if (prev != null && downBytes >= prev.download) ((downBytes - prev.download) / dtSec).toLong().coerceAtLeast(0L) else 0L
                sumUpSpeed += itemUpSpeed
                sumDownSpeed += itemDownSpeed
                val rawProc = meta.optString("process", "").trim()
                val rawProcPath = meta.optString("processPath", "").trim()
                val procName = rawProc.ifBlank {
                    rawProcPath.substringAfterLast('/').substringAfterLast('\\').trim()
                }
                val startRaw = c.optString("start", "").trim()
                val parsedStartMs = prev?.startMs?.takeIf { it > 0L } ?: runCatching {
                    if (startRaw.isNotEmpty()) java.time.OffsetDateTime.parse(startRaw).toInstant().toEpochMilli() else nowMs
                }.getOrDefault(nowMs)
                val network = meta.optString("network", "tcp").trim().ifBlank { "tcp" }.uppercase(Locale.US)
                val item = DesktopConnectionItem(
                    id = id,
                    host = meta.optString("host", "").trim(),
                    dstIp = meta.optString("destinationIP", "").trim(),
                    dstPort = meta.optString("destinationPort", "").trim(),
                    process = procName,
                    network = network,
                    rule = ruleFull,
                    chains = chains,
                    upload = upBytes,
                    download = downBytes,
                    upSpeed = itemUpSpeed,
                    downSpeed = itemDownSpeed,
                    isActive = true,
                    startMs = parsedStartMs,
                    closedAtMs = 0L
                )
                list.add(item)
                if (id.isNotBlank()) {
                    currentMap[id] = item
                }
            }
            val closedSnap: List<DesktopConnectionItem>
            synchronized(recentClosedBuffer) {
                for ((oldId, oldItem) in prevConnMap) {
                    if (oldId !in currentMap) {
                        recentClosedBuffer.removeAll { it.id == oldId }
                        recentClosedBuffer.addFirst(
                            oldItem.copy(
                                upSpeed = 0L,
                                downSpeed = 0L,
                                isActive = false,
                                closedAtMs = nowMs
                            )
                        )
                    }
                }
                while (recentClosedBuffer.size > 200) {
                    recentClosedBuffer.removeLast()
                }
                closedSnap = recentClosedBuffer.toList()
            }
            if (sessionStartedMs == 0L) {
                sessionStartedMs = nowMs
            }
            val oldestConnMs = (list + closedSnap).mapNotNull { it.startMs.takeIf { ts -> ts > 0L } }.minOrNull()
                ?: sessionStartedMs
            val downloadTotal = snapObj.optLong("downloadTotal", j.optLong("downloadTotal", 0L)).coerceAtLeast(0L)
            val uploadTotal = snapObj.optLong("uploadTotal", j.optLong("uploadTotal", 0L)).coerceAtLeast(0L)
            val snapMem = snapObj.optLong("memory", 0L).coerceAtLeast(0L)
            val envMem = j.optLong("memory", 0L).coerceAtLeast(0L)
            val memoryBytes = if (snapMem > 0L) snapMem else envMem
            val reportedUpSpeed = j.optLong("upSpeed", 0L).coerceAtLeast(0L)
            val reportedDownSpeed = j.optLong("downSpeed", 0L).coerceAtLeast(0L)
            val deltaUpSpeed = if (prevConnSampleMs > 0L && uploadTotal >= prevTotalUp) ((uploadTotal - prevTotalUp) / dtSec).toLong().coerceAtLeast(0L) else 0L
            val deltaDownSpeed = if (prevConnSampleMs > 0L && downloadTotal >= prevTotalDown) ((downloadTotal - prevTotalDown) / dtSec).toLong().coerceAtLeast(0L) else 0L
            val effUpSpeed = when {
                reportedUpSpeed > 0L -> reportedUpSpeed
                deltaUpSpeed > 0L -> deltaUpSpeed
                else -> sumUpSpeed
            }
            val effDownSpeed = when {
                reportedDownSpeed > 0L -> reportedDownSpeed
                deltaDownSpeed > 0L -> deltaDownSpeed
                else -> sumDownSpeed
            }
            prevConnMap = currentMap
            prevTotalUp = uploadTotal
            prevTotalDown = downloadTotal
            prevConnSampleMs = nowMs
            DesktopConnectionsSnapshot(
                upSpeed = effUpSpeed,
                downSpeed = effDownSpeed,
                downloadTotal = downloadTotal,
                uploadTotal = uploadTotal,
                memoryBytes = memoryBytes,
                connections = list,
                closedConnections = closedSnap,
                sessionStartedMs = sessionStartedMs,
                oldestConnMs = oldestConnMs,
                lastUpdatedMs = nowMs
            )
        }.getOrDefault(DesktopConnectionsSnapshot())
    }

    fun closeAllConnections() {
        runCatching { request("POST", "/api/connections/close-all", "{}") }
    }

    fun closeConnection(id: String) {
        val enc = URLEncoder.encode(id, Charsets.UTF_8)
        runCatching { request("POST", "/api/connections/close?id=$enc", "{}") }
    }

    fun closeAndPurgeConnectionsMatching(targetValue: String, isProcess: Boolean): Int {
        val clean = targetValue.trim()
        if (clean.isEmpty()) return 0
        fun matchesConn(item: DesktopConnectionItem): Boolean = if (isProcess) {
            item.process.equals(clean, ignoreCase = true)
        } else {
            item.displayHost.equals(clean, ignoreCase = true) ||
                item.host.equals(clean, ignoreCase = true) ||
                item.dstIp.equals(clean, ignoreCase = true)
        }
        val activeIds = mutableListOf<String>()
        val curSnap = getConnectionsSnapshot()
        for (c in curSnap.connections) {
            if (c.id.isNotBlank() && matchesConn(c)) {
                activeIds.add(c.id)
            }
        }
        for (id in activeIds) {
            closeConnection(id)
        }
        synchronized(recentClosedBuffer) {
            recentClosedBuffer.removeAll { matchesConn(it) }
        }
        prevConnMap = prevConnMap.filterValues { !matchesConn(it) }
        return activeIds.size
    }

    fun closeUdp443ConnectionsForSuffix(suffix: String): Int {
        val cleanSuffix = suffix.trim().lowercase(Locale.US).removePrefix(".")
        if (cleanSuffix.isEmpty()) return 0
        fun matchesUdp443(item: DesktopConnectionItem): Boolean {
            if (!item.network.equals("UDP", ignoreCase = true) || item.dstPort != "443") return false
            val h = item.host.ifBlank { item.displayHost }.trim().lowercase(Locale.US).removeSuffix(".")
            return h == cleanSuffix || h.endsWith(".$cleanSuffix")
        }
        val activeIds = mutableListOf<String>()
        val curSnap = getConnectionsSnapshot()
        for (c in curSnap.connections) {
            if (c.id.isNotBlank() && matchesUdp443(c)) {
                activeIds.add(c.id)
            }
        }
        for (id in activeIds) {
            closeConnection(id)
        }
        synchronized(recentClosedBuffer) {
            recentClosedBuffer.removeAll { matchesUdp443(it) }
        }
        prevConnMap = prevConnMap.filterValues { !matchesUdp443(it) }
        return activeIds.size
    }

    fun closeAllUdp443Connections(): Int {
        fun isUdp443(item: DesktopConnectionItem): Boolean =
            item.network.equals("UDP", ignoreCase = true) && item.dstPort == "443"
        val activeIds = mutableListOf<String>()
        val curSnap = getConnectionsSnapshot()
        for (c in curSnap.connections) {
            if (c.id.isNotBlank() && isUdp443(c)) {
                activeIds.add(c.id)
            }
        }
        for (id in activeIds) {
            closeConnection(id)
        }
        synchronized(recentClosedBuffer) {
            recentClosedBuffer.removeAll { isUdp443(it) }
        }
        prevConnMap = prevConnMap.filterValues { !isUdp443(it) }
        return activeIds.size
    }

    fun flushDnsAndFakeIp(): String = runCatching {
        val j = JSONObject(request("POST", "/api/cache/flush", "{}"))
        j.optString("message", "DNS-кэш и FakeIP очищены")
    }.getOrDefault("Ошибка сброса DNS/FakeIP")

    fun getProxyGroupsLive(): List<DesktopProxyGroupLive> = runCatching {
        val j = JSONObject(request("GET", "/api/proxies", null))
        val proxiesObj = j.optJSONObject("proxies") ?: j
        val out = mutableListOf<DesktopProxyGroupLive>()
        for (key in proxiesObj.keys()) {
            val item = proxiesObj.optJSONObject(key) ?: continue
            val allArr = item.optJSONArray("all") ?: continue
            val all = (0 until allArr.length()).mapNotNull { allArr.optString(it).takeIf(String::isNotBlank) }
            if (all.isEmpty()) continue
            out.add(
                DesktopProxyGroupLive(
                    name = item.optString("name", key),
                    type = item.optString("type", "Selector"),
                    now = item.optString("now", all.firstOrNull().orEmpty()),
                    all = all
                )
            )
        }
        out.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    fun selectProxyInGroup(groupName: String, proxyName: String): Boolean = runCatching {
        val payload = JSONObject().apply {
            put("group", groupName)
            put("proxy", proxyName)
        }
        val j = JSONObject(request("POST", "/api/proxies/select", payload.toString()))
        j.optBoolean("ok", false)
    }.getOrDefault(false)

    fun testProxyDelay(name: String, url: String = "https://www.gstatic.com/generate_204"): Int = runCatching {
        val enc = URLEncoder.encode(name, Charsets.UTF_8)
        val encUrl = URLEncoder.encode(url, Charsets.UTF_8)
        val j = JSONObject(request("GET", "/api/proxies/delay?name=$enc&url=$encUrl", null))
        j.optInt("delay", -1)
    }.getOrDefault(-1)

    fun getUpdateRouteCandidates(): Pair<Boolean, List<String>> = runCatching {
        val p = process
        if (p == null || !p.isAlive) return@runCatching false to listOf("DIRECT")
        val j = JSONObject(request("GET", "/api/proxies/update-routes", null, readTimeoutMs = 4000))
        val running = j.optBoolean("running", false)
        val arr = j.optJSONArray("routes")
        val list = if (arr != null) {
            (0 until arr.length()).mapNotNull { idx -> arr.optString(idx).trim().takeIf { it.isNotEmpty() } }
        } else {
            listOf("DIRECT")
        }
        running to list.ifEmpty { listOf("DIRECT") }
    }.getOrDefault(false to listOf("DIRECT"))

    fun fetchUrlViaProxy(
        proxyName: String,
        method: String = "GET",
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 6500,
        followRedirects: Boolean = true
    ): DesktopProxyHttpResponse = runCatching {
        val payload = JSONObject().apply {
            put("proxy", proxyName)
            put("method", method)
            put("url", url)
            put("timeoutMs", timeoutMs)
            put("followRedirects", followRedirects)
            if (headers.isNotEmpty()) {
                val hObj = JSONObject()
                headers.forEach { (k, v) -> hObj.put(k, v) }
                put("headers", hObj)
            }
        }
        val raw = request(
            method = "POST",
            path = "/api/http/fetch",
            body = payload.toString(),
            readTimeoutMs = (timeoutMs + 4000).coerceAtLeast(10_000)
        )
        val j = JSONObject(raw)
        DesktopProxyHttpResponse(
            ok = j.optBoolean("ok", false),
            statusCode = j.optInt("statusCode", 0),
            body = j.optString("body", ""),
            location = j.optString("location", ""),
            etag = j.optString("etag", ""),
            retryAfter = j.optString("retryAfter", ""),
            rateLimitReset = j.optString("rateLimitReset", ""),
            proxyUsed = j.optString("proxyUsed", proxyName).ifBlank { proxyName },
            error = j.optString("error", "")
        )
    }.getOrElse { err ->
        DesktopProxyHttpResponse(
            ok = false,
            proxyUsed = proxyName,
            error = err.message ?: "Ошибка запроса к ядру"
        )
    }

    fun fetchLogs(): List<DesktopLogEntry> = runCatching {
        val arr = JSONArray(request("GET", "/api/logs", null))
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            DesktopLogEntry(
                time = o.optString("time"),
                level = o.optString("level"),
                tag = o.optString("tag"),
                message = o.optString("message")
            )
        }
    }.getOrDefault(emptyList())

    fun shutdown() {
        runCatching { request("POST", "/api/shutdown", "{}") }
        runCatching {
            val p = process
            if (p != null) {
                p.destroy()
                if (!p.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly()
                }
            }
        }
        process = null
        runCatching { pidFile.delete() }
    }

    private fun request(method: String, path: String, body: String?, readTimeoutMs: Int = 8000): String {
        val conn = (URL(baseUrl(path)).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = readTimeoutMs
            setRequestProperty("X-Mw-Token", token)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }
}

object SystemProxyHelper {
    private const val WIN_REG_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings"

    fun enable(port: Int) {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f")
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyServer", "/t", "REG_SZ", "/d", "127.0.0.1:$port", "/f")
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyOverride", "/t", "REG_SZ", "/d", "localhost;127.*;10.*;192.168.*;<local>", "/f")
                notifyWinInetRefresh()
            }
            DesktopOs.LINUX -> {
                runCmd("gsettings", "set", "org.gnome.system.proxy", "mode", "manual")
                runCmd("gsettings", "set", "org.gnome.system.proxy.http", "host", "127.0.0.1")
                runCmd("gsettings", "set", "org.gnome.system.proxy.http", "port", port.toString())
                runCmd("gsettings", "set", "org.gnome.system.proxy.https", "host", "127.0.0.1")
                runCmd("gsettings", "set", "org.gnome.system.proxy.https", "port", port.toString())
                runCmd("gsettings", "set", "org.gnome.system.proxy.socks", "host", "127.0.0.1")
                runCmd("gsettings", "set", "org.gnome.system.proxy.socks", "port", port.toString())
            }
            DesktopOs.MAC -> Unit
        }
    }

    fun disable() {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f")
                notifyWinInetRefresh()
            }
            DesktopOs.LINUX -> {
                runCmd("gsettings", "set", "org.gnome.system.proxy", "mode", "none")
            }
            DesktopOs.MAC -> Unit
        }
    }

    /**
     * Уведомляет Windows WinINet (INTERNET_OPTION_SETTINGS_CHANGED=39 / INTERNET_OPTION_REFRESH=37),
     * чтобы браузеры и системные приложения мгновенно подхватили включение или отключение прокси.
     */
    private fun notifyWinInetRefresh() {
        runCatching {
            val ps = "Add-Type -MemberDefinition '[DllImport(\"wininet.dll\")] public static extern bool InternetSetOption(IntPtr hInternet, int dwOption, IntPtr lpBuffer, int dwBufferLength);' -Name WinInetRef -Namespace MwProxy -PassThru | Out-Null; [MwProxy.WinInetRef]::InternetSetOption([IntPtr]::Zero, 39, [IntPtr]::Zero, 0) | Out-Null; [MwProxy.WinInetRef]::InternetSetOption([IntPtr]::Zero, 37, [IntPtr]::Zero, 0) | Out-Null"
            ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-Command", ps
            ).redirectErrorStream(true).start().waitFor(4, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    private fun runCmd(vararg args: String) {
        runCatching {
            ProcessBuilder(*args).redirectErrorStream(true).start().waitFor()
        }
    }
}
