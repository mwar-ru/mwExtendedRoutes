package ru.mwar.extendedroutes.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import ru.mwar.extendedroutes.jni.CoreBridge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class MihomoConnection(
    val id: String,
    val network: String,
    val type: String,
    val host: String,
    val destinationIP: String,
    val destinationPort: String,
    val sourceIP: String,
    val sourcePort: String,
    val dnsMode: String,
    val process: String,
    val rule: String,
    val rulePayload: String,
    val chains: List<String>,
    val upload: Long,
    val download: Long,
    val upSpeed: Long,
    val downSpeed: Long,
    val startRaw: String,
    val startMs: Long,
    val active: Boolean,
    val closedAtMs: Long = 0L
) {
    val displayHost: String
        get() = host.ifBlank { destinationIP.ifBlank { "—" } }

    val displayTarget: String
        get() = if (destinationPort.isNotBlank()) "$displayHost:$destinationPort" else displayHost

    val chainPath: String
        get() = chains.joinToString(" → ").ifBlank { "DIRECT" }

    val finalNode: String
        get() = chains.lastOrNull().orEmpty().ifBlank { "DIRECT" }

    val entryGroup: String
        get() = chains.firstOrNull().orEmpty().ifBlank { "DIRECT" }

    val ruleDisplay: String
        get() = when {
            rule.isNotBlank() && rulePayload.isNotBlank() -> "$rule($rulePayload)"
            rule.isNotBlank() -> rule
            else -> "—"
        }

    val totalBytes: Long
        get() = upload + download

    val totalSpeed: Long
        get() = upSpeed + downSpeed
}

data class SpeedSample(
    val timestampMs: Long,
    val downBps: Long,
    val upBps: Long,
    val activeCount: Int,
    val memoryBytes: Long
)

data class UsageBucket(
    val key: String,
    val subtitle: String,
    val download: Long,
    val upload: Long,
    val downSpeed: Long,
    val upSpeed: Long,
    val activeCount: Int,
    val totalCount: Int
) {
    val totalBytes: Long
        get() = download + upload
}

data class TopologySourceNode(
    val label: String,
    val activeCount: Int,
    val downSpeed: Long,
    val upSpeed: Long,
    val totalBytes: Long
)

data class TopologyExitNode(
    val chainPath: String,
    val finalNode: String,
    val activeCount: Int,
    val downSpeed: Long,
    val upSpeed: Long,
    val totalBytes: Long,
    val topHosts: List<String>,
    val topProcesses: List<String>
)

data class TopologyFlowLink(
    val sourceIdx: Int,
    val exitIdx: Int,
    val activeCount: Int,
    val speedBps: Long,
    val totalBytes: Long
)

data class MihomoMonitorState(
    val upSpeed: Long = 0L,
    val downSpeed: Long = 0L,
    val uploadTotal: Long = 0L,
    val downloadTotal: Long = 0L,
    val memoryBytes: Long = 0L,
    val activeConnections: List<MihomoConnection> = emptyList(),
    val closedConnections: List<MihomoConnection> = emptyList(),
    val speedHistory: List<SpeedSample> = emptyList(),
    val byChainUsage: List<UsageBucket> = emptyList(),
    val byAppUsage: List<UsageBucket> = emptyList(),
    val byHostUsage: List<UsageBucket> = emptyList(),
    val byRuleUsage: List<UsageBucket> = emptyList(),
    val topologySources: List<TopologySourceNode> = emptyList(),
    val topologyExits: List<TopologyExitNode> = emptyList(),
    val topologyLinks: List<TopologyFlowLink> = emptyList(),
    val liveGroupNow: Map<String, String> = emptyMap(),
    val sessionStartedMs: Long = 0L,
    val oldestConnMs: Long = 0L,
    val lastUpdatedMs: Long = 0L,
    val error: String = ""
)

object MihomoMonitor {
    private const val MAX_HISTORY_SAMPLES = 60
    private const val MAX_CLOSED_CONNECTIONS = 250

    private val lock = Any()
    private val _state = MutableStateFlow(MihomoMonitorState())
    val state: StateFlow<MihomoMonitorState> = _state.asStateFlow()

    private val trackedById = LinkedHashMap<String, MihomoConnection>()
    private val prevConnBytes = HashMap<String, Pair<Long, Long>>()
    private val speedSamples = ArrayDeque<SpeedSample>(MAX_HISTORY_SAMPLES + 2)
    private var lastPollMs: Long = 0L
    private var lastProxiesPollMs: Long = 0L
    private var cachedLiveGroupNow: Map<String, String> = emptyMap()
    private var lastTotalUp: Long = 0L
    private var lastTotalDown: Long = 0L
    private var sessionStartedMs: Long = 0L
    private var stoppedSinceLastSession: Boolean = false

    private fun refreshLiveGroupNowIfNeeded(nowMs: Long): Map<String, String> {
        if (cachedLiveGroupNow.isNotEmpty() && nowMs - lastProxiesPollMs < 3_000L) {
            return cachedLiveGroupNow
        }
        lastProxiesPollMs = nowMs
        val parsed = runCatching {
            val rawProxies = CoreBridge.getProxiesJson()
            if (rawProxies.isBlank() || rawProxies == "{}") return@runCatching emptyMap<String, String>()
            val root = JSONObject(rawProxies)
            val proxiesObj = root.optJSONObject("proxies") ?: root
            val map = LinkedHashMap<String, String>()
            val keys = proxiesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = proxiesObj.optJSONObject(key) ?: continue
                val now = item.optString("now", "").trim()
                if (now.isNotEmpty()) {
                    val name = item.optString("name", key).trim().ifBlank { key }
                    map[name] = now
                }
            }
            map
        }.getOrDefault(cachedLiveGroupNow)
        cachedLiveGroupNow = parsed
        return parsed
    }

    fun pollOnce() {
        val raw = CoreBridge.getConnectionsSnapshotJson()
        val nowMs = System.currentTimeMillis()
        if (raw.isBlank() || raw == "{}") {
            return
        }
        val liveNowSnapshot = refreshLiveGroupNowIfNeeded(nowMs)
        try {
            val env = JSONObject(raw)
            val snap = env.optJSONObject("snapshot") ?: env
            val reportedUpSpeed = env.optLong("upSpeed", 0L).coerceAtLeast(0L)
            val reportedDownSpeed = env.optLong("downSpeed", 0L).coerceAtLeast(0L)
            val envMemory = env.optLong("memory", 0L).coerceAtLeast(0L)
            val snapMemory = snap.optLong("memory", 0L).coerceAtLeast(0L)
            val memoryBytes = if (snapMemory > 0L) snapMemory else envMemory

            val uploadTotal = snap.optLong("uploadTotal", 0L).coerceAtLeast(0L)
            val downloadTotal = snap.optLong("downloadTotal", 0L).coerceAtLeast(0L)
            val connArr = snap.optJSONArray("connections") ?: JSONArray()

            synchronized(lock) {
                if (sessionStartedMs == 0L || stoppedSinceLastSession) {
                    sessionStartedMs = nowMs
                    stoppedSinceLastSession = false
                }
                val dtSec = if (lastPollMs > 0L) {
                    ((nowMs - lastPollMs).coerceAtLeast(250L)) / 1000.0
                } else {
                    1.0
                }

                val activeIds = HashSet<String>(connArr.length() * 2 + 4)
                val activeList = ArrayList<MihomoConnection>(connArr.length())
                var sumConnUpSpeed = 0L
                var sumConnDownSpeed = 0L

                for (i in 0 until connArr.length()) {
                    val obj = connArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifBlank { "conn_$i" }
                    val meta = obj.optJSONObject("metadata") ?: JSONObject()

                    val network = meta.optString("network", "tcp").uppercase(Locale.US)
                    val type = meta.optString("type", "")
                    val host = meta.optString("host", "").trim()
                    val dstIp = meta.optString("destinationIP", "").trim()
                    val dstPort = meta.optString("destinationPort", "").trim()
                    val srcIp = meta.optString("sourceIP", "").trim()
                    val srcPort = meta.optString("sourcePort", "").trim()
                    val dnsMode = meta.optString("dnsMode", "").trim()
                    val rawProcess = meta.optString("process", "").trim()
                    val rawProcessPath = meta.optString("processPath", "").trim()
                    val processName = rawProcess.ifBlank {
                        rawProcessPath.substringAfterLast('/').substringAfterLast('\\').trim()
                    }
                    val rule = obj.optString("rule", "").trim()
                    val rulePayload = obj.optString("rulePayload", "").trim()

                    val chainsArr = obj.optJSONArray("chains")
                    val rawChains = ArrayList<String>()
                    if (chainsArr != null) {
                        for (cIdx in 0 until chainsArr.length()) {
                            val ch = chainsArr.optString(cIdx, "").trim()
                            if (ch.isNotEmpty()) rawChains.add(ch)
                        }
                    }
                    // В mihomo chains хранится от конечного узла к группе (обратный порядок) — разворачиваем в естественный путь
                    val orderedChains = if (rawChains.size > 1) rawChains.reversed() else rawChains

                    val upload = obj.optLong("upload", 0L).coerceAtLeast(0L)
                    val download = obj.optLong("download", 0L).coerceAtLeast(0L)
                    val prev = prevConnBytes[id]
                    val upSpd = if (prev != null && upload >= prev.first) {
                        ((upload - prev.first) / dtSec).toLong().coerceAtLeast(0L)
                    } else 0L
                    val downSpd = if (prev != null && download >= prev.second) {
                        ((download - prev.second) / dtSec).toLong().coerceAtLeast(0L)
                    } else 0L
                    prevConnBytes[id] = upload to download
                    sumConnUpSpeed += upSpd
                    sumConnDownSpeed += downSpd

                    val startRaw = obj.optString("start", "")
                    val startMs = trackedById[id]?.startMs ?: parseIsoTimeMs(startRaw, nowMs)

                    val conn = MihomoConnection(
                        id = id,
                        network = network,
                        type = type,
                        host = host,
                        destinationIP = dstIp,
                        destinationPort = dstPort,
                        sourceIP = srcIp,
                        sourcePort = srcPort,
                        dnsMode = dnsMode,
                        process = processName,
                        rule = rule,
                        rulePayload = rulePayload,
                        chains = orderedChains,
                        upload = upload,
                        download = download,
                        upSpeed = upSpd,
                        downSpeed = downSpd,
                        startRaw = startRaw,
                        startMs = startMs,
                        active = true,
                        closedAtMs = 0L
                    )
                    activeIds.add(id)
                    activeList.add(conn)
                    trackedById[id] = conn
                }

                // Переводим исчезнувшие из снапшота соединения в статус закрытых
                val staleByteKeys = ArrayList<String>()
                for ((id, prevConn) in trackedById.entries) {
                    if (id !in activeIds && prevConn.active) {
                        trackedById[id] = prevConn.copy(
                            active = false,
                            upSpeed = 0L,
                            downSpeed = 0L,
                            closedAtMs = nowMs
                        )
                        staleByteKeys.add(id)
                    }
                }
                staleByteKeys.forEach { prevConnBytes.remove(it) }

                // Ограничиваем количество хранимых закрытых соединений
                val closedList = trackedById.values
                    .filter { !it.active }
                    .sortedByDescending { it.closedAtMs }
                if (closedList.size > MAX_CLOSED_CONNECTIONS) {
                    closedList.drop(MAX_CLOSED_CONNECTIONS).forEach { old ->
                        trackedById.remove(old.id)
                    }
                }
                val trimmedClosed = closedList.take(MAX_CLOSED_CONNECTIONS)

                // Скорость: берём нативную из statistic.DefaultManager.Now(), с фолбэком на дельту байт
                val deltaUpSpd = if (lastPollMs > 0L && uploadTotal >= lastTotalUp) {
                    ((uploadTotal - lastTotalUp) / dtSec).toLong().coerceAtLeast(0L)
                } else 0L
                val deltaDownSpd = if (lastPollMs > 0L && downloadTotal >= lastTotalDown) {
                    ((downloadTotal - lastTotalDown) / dtSec).toLong().coerceAtLeast(0L)
                } else 0L

                val effectiveUpSpeed = when {
                    reportedUpSpeed > 0L -> reportedUpSpeed
                    deltaUpSpd > 0L -> deltaUpSpd
                    else -> sumConnUpSpeed
                }
                val effectiveDownSpeed = when {
                    reportedDownSpeed > 0L -> reportedDownSpeed
                    deltaDownSpd > 0L -> deltaDownSpd
                    else -> sumConnDownSpeed
                }

                lastPollMs = nowMs
                lastTotalUp = uploadTotal
                lastTotalDown = downloadTotal

                speedSamples.addLast(
                    SpeedSample(
                        timestampMs = nowMs,
                        downBps = effectiveDownSpeed,
                        upBps = effectiveUpSpeed,
                        activeCount = activeList.size,
                        memoryBytes = memoryBytes
                    )
                )
                while (speedSamples.size > MAX_HISTORY_SAMPLES) {
                    speedSamples.removeFirst()
                }

                val allTracked = trackedById.values.toList()
                val byChain = buildUsageBuckets(allTracked, keyOf = { it.chainPath }, subOf = { list ->
                    val hosts = list.map { it.displayHost }.distinct().take(2).joinToString(", ")
                    hosts.ifBlank { "Маршрут" }
                })
                val byApp = buildUsageBuckets(allTracked, keyOf = { it.process.ifBlank { "Система / без пакета" } }, subOf = { list ->
                    val chains = list.map { it.finalNode }.distinct().take(2).joinToString(", ")
                    chains.ifBlank { "DIRECT" }
                })
                val byHost = buildUsageBuckets(allTracked, keyOf = { it.displayHost }, subOf = { list ->
                    val chain = list.firstOrNull()?.chainPath ?: "DIRECT"
                    val proc = list.firstOrNull { it.process.isNotBlank() }?.process
                    if (!proc.isNullOrBlank()) "$chain · $proc" else chain
                })
                val byRule = buildUsageBuckets(allTracked, keyOf = { it.ruleDisplay }, subOf = { list ->
                    list.map { it.chainPath }.distinct().take(2).joinToString(", ")
                })

                val (topoSources, topoExits, topoLinks) = buildTopology(activeList)
                val oldestConnMs = allTracked.mapNotNull { it.startMs.takeIf { ts -> ts > 0L } }.minOrNull()
                    ?: sessionStartedMs

                _state.value = MihomoMonitorState(
                    upSpeed = effectiveUpSpeed,
                    downSpeed = effectiveDownSpeed,
                    uploadTotal = uploadTotal,
                    downloadTotal = downloadTotal,
                    memoryBytes = memoryBytes,
                    activeConnections = activeList,
                    closedConnections = trimmedClosed,
                    speedHistory = speedSamples.toList(),
                    byChainUsage = byChain,
                    byAppUsage = byApp,
                    byHostUsage = byHost,
                    byRuleUsage = byRule,
                    topologySources = topoSources,
                    topologyExits = topoExits,
                    topologyLinks = topoLinks,
                    liveGroupNow = liveNowSnapshot,
                    sessionStartedMs = sessionStartedMs,
                    oldestConnMs = oldestConnMs,
                    lastUpdatedMs = nowMs,
                    error = ""
                )
            }
        } catch (t: Throwable) {
            _state.value = _state.value.copy(
                error = t.message ?: "Ошибка чтения статистики ядра"
            )
        }
    }

    fun closeConnection(id: String) {
        if (id.isBlank()) return
        CoreBridge.closeConnection(id)
        pollOnce()
    }

    fun closeAndClearConnectionsForTarget(targetValue: String, isProcess: Boolean): Int {
        val clean = targetValue.trim()
        if (clean.isEmpty()) return 0
        fun matchesConn(c: MihomoConnection): Boolean = if (isProcess) {
            c.process.equals(clean, ignoreCase = true)
        } else {
            c.displayHost.equals(clean, ignoreCase = true) ||
                c.host.equals(clean, ignoreCase = true) ||
                c.destinationIP.equals(clean, ignoreCase = true)
        }
        val toCloseIds = mutableListOf<String>()
        synchronized(lock) {
            val iter = trackedById.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (matchesConn(entry.value)) {
                    if (entry.value.active && entry.key.isNotBlank()) {
                        toCloseIds.add(entry.key)
                    }
                    iter.remove()
                    prevConnBytes.remove(entry.key)
                }
            }
        }
        for (id in toCloseIds) {
            CoreBridge.closeConnection(id)
        }
        if (CoreState.state.value.running) {
            pollOnce()
        }
        return toCloseIds.size
    }

    private val UDP_QUIC_LOG_ERROR_HINTS = listOf(
        "i/o timeout", "context deadline exceeded", "connection refused",
        "eof", "reset", "broken pipe", "closed network connection", "handshake"
    )
    private val UDP_QUIC_LOG_HOST_RX = Regex("""(?:-->|to)\s+([A-Za-z0-9.-]+):443(?:\b|\s|$)""")

    fun closeUdp443ConnectionsForSuffix(suffix: String): Int {
        val clean = suffix.trim().lowercase(Locale.US).removePrefix(".").removeSuffix(".")
        if (clean.isEmpty()) return 0
        val toCloseIds = mutableListOf<String>()
        synchronized(lock) {
            val iter = trackedById.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                val c = entry.value
                if (!c.network.equals("UDP", ignoreCase = true) || c.destinationPort != "443") continue
                val h = c.host.trim().lowercase(Locale.US).removeSuffix(".")
                if (h.isNotEmpty() && (h == clean || h.endsWith(".$clean"))) {
                    if (c.active && entry.key.isNotBlank()) {
                        toCloseIds.add(entry.key)
                    }
                    iter.remove()
                    prevConnBytes.remove(entry.key)
                }
            }
        }
        for (id in toCloseIds) {
            CoreBridge.closeConnection(id)
        }
        if (toCloseIds.isNotEmpty() && CoreState.state.value.running) {
            pollOnce()
        }
        return toCloseIds.size
    }

    fun closeAllUdp443Connections(): Int {
        val toCloseIds = mutableListOf<String>()
        synchronized(lock) {
            val iter = trackedById.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                val c = entry.value
                if (!c.network.equals("UDP", ignoreCase = true) || c.destinationPort != "443") continue
                if (c.active && entry.key.isNotBlank()) {
                    toCloseIds.add(entry.key)
                }
                iter.remove()
                prevConnBytes.remove(entry.key)
            }
        }
        for (id in toCloseIds) {
            CoreBridge.closeConnection(id)
        }
        if (toCloseIds.isNotEmpty() && CoreState.state.value.running) {
            pollOnce()
        }
        return toCloseIds.size
    }

    fun detectUdp443QuicSuggestions(
        connections: List<MihomoConnection>,
        logs: List<CoreLogItem>,
        rulesYaml: String,
        dismissedSuffixesLower: Set<String> = emptySet(),
        quicBlockModeKey: String = "off",
        quicBlockDomains: List<String> = emptyList(),
        quicExcludeDomains: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): List<UdpQuicSuggestion> {
        val managedMode = quicBlockModeKey.trim().lowercase(Locale.US)
        val managedBlocked = quicBlockDomains.map { ProxyLinkParser.normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.toSet()
        val managedExcluded = quicExcludeDomains.map { ProxyLinkParser.normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.toSet()
        fun isCoveredByManagedQuic(suffix: String): Boolean = when (managedMode) {
            "off" -> false
            "all" -> managedExcluded.none { suffix == it || suffix.endsWith(".$it") }
            else -> managedBlocked.any { suffix == it || suffix.endsWith(".$it") }
        }
        data class Acc(
            val hosts: LinkedHashSet<String> = LinkedHashSet(),
            var sampleProcess: String = "",
            var failedConns: Int = 0,
            var logErrors: Int = 0,
            var healthyActive: Boolean = false
        )
        val bySuffix = linkedMapOf<String, Acc>()

        for (c in connections) {
            if (!c.network.equals("UDP", ignoreCase = true) || c.destinationPort != "443") continue
            val host = c.host.trim()
            if (host.isEmpty()) continue
            val suffix = ProxyLinkParser.extractSuggestedDomainSuffix(host)
            if (suffix.isEmpty() || suffix in dismissedSuffixesLower) continue
            val acc = bySuffix.getOrPut(suffix) { Acc() }
            if (c.active && c.download >= 64L * 1024L) {
                acc.healthyActive = true
            }
            val finalUp = c.finalNode.uppercase(Locale.US)
            val isRejected = c.chains.any { it.equals("REJECT", true) || it.equals("REJECT-DROP", true) }
            if (isRejected || finalUp == "DIRECT") continue
            val durationMs = if (c.startMs > 0L) (nowMs - c.startMs).coerceAtLeast(0L) else 0L
            val stalledActive = c.active && c.upload > 0L && c.download == 0L && durationMs >= 3_000L
            val failedClosed = !c.active && c.upload > 0L && c.download == 0L
            val handshakeChurn = c.upload >= 500L && c.download < 1_500L && (c.download * 2L < c.upload)
            if (stalledActive || failedClosed || handshakeChurn) {
                acc.failedConns++
                acc.hosts.add(host)
                if (acc.sampleProcess.isBlank() && c.process.isNotBlank()) {
                    acc.sampleProcess = c.process
                }
            }
        }

        for (entry in logs.take(250)) {
            val lvlUp = entry.level.trim().uppercase(Locale.US)
            val msg = entry.message
            val isWarnOrErr = lvlUp == "WARN" || lvlUp == "WARNING" || lvlUp == "ERROR" || lvlUp == "ERR" ||
                msg.contains("[WARN]", ignoreCase = true) || msg.contains("[ERR", ignoreCase = true)
            if (!isWarnOrErr) continue
            if (!msg.contains("[UDP]", ignoreCase = true) || !msg.contains(":443")) continue
            val msgLower = msg.lowercase(Locale.US)
            if (UDP_QUIC_LOG_ERROR_HINTS.none { msgLower.contains(it) }) continue
            val host = UDP_QUIC_LOG_HOST_RX.find(msg)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (host.isEmpty()) continue
            val suffix = ProxyLinkParser.extractSuggestedDomainSuffix(host)
            if (suffix.isEmpty() || suffix in dismissedSuffixesLower) continue
            val acc = bySuffix.getOrPut(suffix) { Acc() }
            acc.logErrors++
            acc.hosts.add(host)
        }

        val out = mutableListOf<UdpQuicSuggestion>()
        for ((suffix, acc) in bySuffix) {
            if (acc.healthyActive && acc.logErrors < 2) continue
            val triggered = acc.logErrors >= 2 ||
                (acc.logErrors >= 1 && acc.failedConns >= 1) ||
                acc.failedConns >= 2
            if (!triggered) continue
            if (isCoveredByManagedQuic(suffix) || ProxyLinkParser.hasUdp443RejectRule(rulesYaml, suffix)) continue
            val parts = mutableListOf<String>()
            if (acc.failedConns > 0) parts.add("${acc.failedConns} соед. UDP:443 без ответа")
            if (acc.logErrors > 0) parts.add("таймауты UDP:443 в логах (${acc.logErrors})")
            out.add(
                UdpQuicSuggestion(
                    suffix = suffix,
                    sampleHosts = acc.hosts.take(3),
                    sampleProcess = acc.sampleProcess,
                    issueCount = acc.failedConns + acc.logErrors,
                    fromLogs = acc.logErrors > 0,
                    fromConnections = acc.failedConns > 0,
                    reasonSummary = parts.joinToString(" · ").ifBlank { "Зависание UDP:443 (QUIC)" }
                )
            )
        }
        return out.sortedByDescending { it.issueCount }.take(6)
    }

    fun closeAllConnections() {
        CoreBridge.closeAllConnections()
        pollOnce()
    }

    fun resetHistory() {
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val activeOnly = trackedById.filterValues { it.active }
            trackedById.clear()
            trackedById.putAll(activeOnly)
            speedSamples.clear()
            sessionStartedMs = nowMs
            val oldest = activeOnly.values.mapNotNull { it.startMs.takeIf { ts -> ts > 0L } }.minOrNull() ?: nowMs
            _state.value = _state.value.copy(
                closedConnections = emptyList(),
                speedHistory = emptyList(),
                sessionStartedMs = nowMs,
                oldestConnMs = oldest
            )
        }
        if (CoreState.state.value.running) {
            pollOnce()
        }
    }

    fun onVpnStopped() {
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            stoppedSinceLastSession = true
            val updated = LinkedHashMap<String, MihomoConnection>()
            for ((k, v) in trackedById) {
                updated[k] = if (v.active) {
                    v.copy(active = false, upSpeed = 0L, downSpeed = 0L, closedAtMs = nowMs)
                } else v
            }
            trackedById.clear()
            trackedById.putAll(updated)
            prevConnBytes.clear()
            lastPollMs = 0L
            lastProxiesPollMs = 0L
            cachedLiveGroupNow = emptyMap()
            lastTotalUp = 0L
            lastTotalDown = 0L
            _state.value = _state.value.copy(
                upSpeed = 0L,
                downSpeed = 0L,
                activeConnections = emptyList(),
                closedConnections = trackedById.values.filter { !it.active }.sortedByDescending { it.closedAtMs }.take(MAX_CLOSED_CONNECTIONS),
                topologySources = emptyList(),
                topologyExits = emptyList(),
                topologyLinks = emptyList(),
                liveGroupNow = emptyMap()
            )
        }
    }

    fun buildUsageBucketsForTab(items: List<MihomoConnection>, tabIndex: Int): List<UsageBucket> {
        return when (tabIndex) {
            0 -> buildUsageBuckets(items, keyOf = { it.chainPath }, subOf = { list ->
                val hosts = list.map { it.displayHost }.distinct().take(2).joinToString(", ")
                hosts.ifBlank { "Маршрут" }
            })
            1 -> buildUsageBuckets(items, keyOf = { it.process.ifBlank { "Система / без пакета" } }, subOf = { list ->
                val chains = list.map { it.finalNode }.distinct().take(2).joinToString(", ")
                chains.ifBlank { "DIRECT" }
            })
            2 -> buildUsageBuckets(items, keyOf = { it.displayHost }, subOf = { list ->
                val chain = list.firstOrNull()?.chainPath ?: "DIRECT"
                val proc = list.firstOrNull { it.process.isNotBlank() }?.process
                if (!proc.isNullOrBlank()) "$chain · $proc" else chain
            })
            else -> buildUsageBuckets(items, keyOf = { it.ruleDisplay }, subOf = { list ->
                list.map { it.chainPath }.distinct().take(2).joinToString(", ")
            })
        }
    }

    private fun buildUsageBuckets(
        items: List<MihomoConnection>,
        keyOf: (MihomoConnection) -> String,
        subOf: (List<MihomoConnection>) -> String
    ): List<UsageBucket> {
        if (items.isEmpty()) return emptyList()
        return items.groupBy(keyOf)
            .map { (k, list) ->
                UsageBucket(
                    key = k,
                    subtitle = subOf(list),
                    download = list.sumOf { it.download },
                    upload = list.sumOf { it.upload },
                    downSpeed = list.sumOf { if (it.active) it.downSpeed else 0L },
                    upSpeed = list.sumOf { if (it.active) it.upSpeed else 0L },
                    activeCount = list.count { it.active },
                    totalCount = list.size
                )
            }
            .sortedWith(
                compareByDescending<UsageBucket> { it.totalBytes }
                    .thenByDescending { it.downSpeed + it.upSpeed }
                    .thenByDescending { it.activeCount }
            )
    }

    private fun buildTopology(
        active: List<MihomoConnection>
    ): Triple<List<TopologySourceNode>, List<TopologyExitNode>, List<TopologyFlowLink>> {
        if (active.isEmpty()) {
            return Triple(emptyList(), emptyList(), emptyList())
        }
        val exits = active.groupBy { it.chainPath }
            .map { (chainPath, list) ->
                TopologyExitNode(
                    chainPath = chainPath,
                    finalNode = list.firstOrNull()?.finalNode ?: "DIRECT",
                    activeCount = list.size,
                    downSpeed = list.sumOf { it.downSpeed },
                    upSpeed = list.sumOf { it.upSpeed },
                    totalBytes = list.sumOf { it.totalBytes },
                    topHosts = list.groupBy { it.displayHost }
                        .entries
                        .sortedByDescending { e -> e.value.sumOf { it.totalBytes + it.totalSpeed * 4 } }
                        .map { it.key }
                        .take(3),
                    topProcesses = list.map { it.process }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .take(3)
                )
            }
            .sortedWith(
                compareByDescending<TopologyExitNode> { it.downSpeed + it.upSpeed }
                    .thenByDescending { it.activeCount }
                    .thenByDescending { it.totalBytes }
            )

        val rawSources = active.groupBy { it.process.ifBlank { "Система / DNS" } }
            .map { (src, list) ->
                TopologySourceNode(
                    label = src,
                    activeCount = list.size,
                    downSpeed = list.sumOf { it.downSpeed },
                    upSpeed = list.sumOf { it.upSpeed },
                    totalBytes = list.sumOf { it.totalBytes }
                )
            }
            .sortedWith(
                compareByDescending<TopologySourceNode> { it.downSpeed + it.upSpeed }
                    .thenByDescending { it.activeCount }
                    .thenByDescending { it.totalBytes }
            )

        val maxVisualSources = 5
        val sources = if (rawSources.size <= maxVisualSources) {
            rawSources
        } else {
            val top = rawSources.take(maxVisualSources - 1)
            val rest = rawSources.drop(maxVisualSources - 1)
            top + TopologySourceNode(
                label = "Другие (${rest.size})",
                activeCount = rest.sumOf { it.activeCount },
                downSpeed = rest.sumOf { it.downSpeed },
                upSpeed = rest.sumOf { it.upSpeed },
                totalBytes = rest.sumOf { it.totalBytes }
            )
        }

        val topSourceLabels = sources.take(if (rawSources.size > maxVisualSources) maxVisualSources - 1 else sources.size)
            .mapIndexed { idx, node -> node.label to idx }
            .toMap()
        val otherSourceIdx = if (rawSources.size > maxVisualSources) maxVisualSources - 1 else -1

        val exitIdxByChain = exits.mapIndexed { idx, node -> node.chainPath to idx }.toMap()

        val linkMap = LinkedHashMap<Pair<Int, Int>, MutableList<MihomoConnection>>()
        for (c in active) {
            val srcLabel = c.process.ifBlank { "Система / DNS" }
            val sIdx = topSourceLabels[srcLabel] ?: otherSourceIdx
            val eIdx = exitIdxByChain[c.chainPath] ?: continue
            if (sIdx >= 0) {
                linkMap.getOrPut(sIdx to eIdx) { ArrayList() }.add(c)
            }
        }
        val links = linkMap.map { (pair, list) ->
            TopologyFlowLink(
                sourceIdx = pair.first,
                exitIdx = pair.second,
                activeCount = list.size,
                speedBps = list.sumOf { it.totalSpeed },
                totalBytes = list.sumOf { it.totalBytes }
            )
        }
        return Triple(sources, exits, links)
    }

    private fun parseIsoTimeMs(iso: String, fallbackMs: Long): Long {
        if (iso.isBlank()) return fallbackMs
        return try {
            // Обрезаем наносекунды RFC3339 до миллисекунд для совместимости с API 26+
            val cleaned = iso.trim()
                .replace(Regex("(\\.\\d{3})\\d+"), "$1")
                .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
                "yyyy-MM-dd'T'HH:mm:ssZ"
            )
            for (pat in patterns) {
                try {
                    val sdf = SimpleDateFormat(pat, Locale.US).apply {
                        if (pat.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = sdf.parse(cleaned)
                    if (parsed != null) return parsed.time
                } catch (_: Throwable) {
                }
            }
            fallbackMs
        } catch (_: Throwable) {
            fallbackMs
        }
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b Б"
            b < 1024L * 1024L -> String.format(Locale.US, "%.1f КБ", b / 1024.0)
            b < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f МБ", b / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f ГБ", b / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun formatSpeed(bps: Long): String {
        val b = bps.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b Б/с"
            b < 1024L * 1024L -> String.format(Locale.US, "%.1f КБ/с", b / 1024.0)
            else -> String.format(Locale.US, "%.2f МБ/с", b / (1024.0 * 1024.0))
        }
    }

    fun formatDuration(startMs: Long, nowMs: Long): String {
        val sec = ((nowMs - startMs) / 1000L).coerceAtLeast(0L)
        return when {
            sec < 60L -> "${sec}с"
            sec < 3600L -> "${sec / 60}м ${sec % 60}с"
            else -> "${sec / 3600}ч ${(sec % 3600) / 60}м"
        }
    }

    fun formatTimeWindow(sinceMs: Long, nowMs: Long): String {
        if (sinceMs <= 0L) return "ожидание данных"
        val safeEnd = nowMs.coerceAtLeast(sinceMs)
        val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(sinceMs))
        return "за ${formatDuration(sinceMs, safeEnd)} (с $clock)"
    }
}
