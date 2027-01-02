package ru.mwar.extendedroutes

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.MihomoConnection
import ru.mwar.extendedroutes.data.MihomoMonitor
import ru.mwar.extendedroutes.data.MihomoMonitorState
import ru.mwar.extendedroutes.data.MultiProxyMode
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.RoutingMode
import ru.mwar.extendedroutes.data.SpeedSample
import ru.mwar.extendedroutes.data.TopologyExitNode
import ru.mwar.extendedroutes.data.TopologyFlowLink
import ru.mwar.extendedroutes.data.TopologySourceNode
import ru.mwar.extendedroutes.data.UdpQuicSuggestion
import ru.mwar.extendedroutes.data.UsageBucket
import ru.mwar.extendedroutes.ui.ProxyColorPalette
import ru.mwar.extendedroutes.ui.SimulatedRouteResult
import ru.mwar.extendedroutes.ui.YamlValidatorAndSimulator
import java.util.Locale
import kotlin.math.abs

internal data class AndroidTopologyPendingReroute(
    val rightKey: String,
    val targetValue: String,
    val isProcess: Boolean,
    val oldChainPaths: Set<String>,
    val newTargetProxy: String,
    val newLeftChainHint: String,
    val summary: String,
    val appliedHot: Boolean = false
)

private data class PriorityChainDisplay(
    val priorityHeader: String,
    val activeProxyPath: String,
    val leafProxy: String,
    val isLiveFallbackNow: Boolean
)

private fun isPriorityNodeName(token: String): Boolean =
    token.startsWith("Приоритет ·") || token.startsWith("Приоритет:")

private fun resolveLiveBranchAndroid(startGroup: String, liveGroupNow: Map<String, String>): List<String> {
    if (liveGroupNow.isEmpty()) return emptyList()
    val liveLower = liveGroupNow.entries.associate { (k, v) -> k.trim().lowercase(Locale.US) to v }
    val out = mutableListOf<String>()
    val visited = HashSet<String>()
    var cur = startGroup.trim()
    visited.add(cur.lowercase(Locale.US))
    var steps = 0
    while (steps < 6) {
        val next = liveGroupNow[cur]?.takeIf { it.isNotBlank() }
            ?: liveLower[cur.lowercase(Locale.US)]?.takeIf { it.isNotBlank() }
            ?: break
        if (!visited.add(next.lowercase(Locale.US))) break
        out.add(next)
        cur = next
        steps++
    }
    return out
}

private fun parsePriorityChainDisplay(
    chainPath: String,
    liveGroupNow: Map<String, String> = emptyMap()
): PriorityChainDisplay? {
    val parts = chainPath.split("→").map { it.trim() }.filter { it.isNotEmpty() }
    val prioIdx = parts.indexOfFirst { isPriorityNodeName(it) }
    if (prioIdx < 0) return null
    val prioHeader = parts.take(prioIdx + 1).joinToString(" → ")
    val tail = parts.drop(prioIdx + 1)
    if (tail.isNotEmpty()) {
        return PriorityChainDisplay(
            priorityHeader = prioHeader,
            activeProxyPath = tail.joinToString(" → "),
            leafProxy = tail.last(),
            isLiveFallbackNow = false
        )
    }
    val liveBranch = resolveLiveBranchAndroid(parts[prioIdx], liveGroupNow)
    if (liveBranch.isNotEmpty()) {
        return PriorityChainDisplay(
            priorityHeader = prioHeader,
            activeProxyPath = liveBranch.joinToString(" → "),
            leafProxy = liveBranch.last(),
            isLiveFallbackNow = true
        )
    }
    val fallbackCandidate = parts[prioIdx]
        .removePrefix("Приоритет ·").removePrefix("Приоритет:").trim()
        .replace(Regex("""\s+#\d+$"""), "")
        .replace(Regex("""\s*\([^()]+\)\s*$"""), "")
        .split("|").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: parts[prioIdx]
    return PriorityChainDisplay(
        priorityHeader = prioHeader,
        activeProxyPath = "",
        leafProxy = fallbackCandidate,
        isLiveFallbackNow = false
    )
}

private fun nodeAccentColor(
    nodeName: String,
    palette: MwPalette,
    proxyColors: Map<String, Color> = emptyMap()
): Color {
    val clean = nodeName.trim()
    val resolved = when {
        clean.startsWith("Цепочка ·") || clean.startsWith("Цепочка:") -> clean
            .removePrefix("Цепочка ·").removePrefix("Цепочка:").trim()
            .replace(Regex("\\s+#\\d+$"), "")
            .split("»").map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: clean
        isPriorityNodeName(clean) -> clean
            .removePrefix("Приоритет ·").removePrefix("Приоритет:").trim()
            .replace(Regex("\\s+#\\d+$"), "")
            .replace(Regex("\\s*\\([^()]+\\)\\s*$"), "")
            .split("|").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: clean
        else -> clean
    }
    return ProxyColorPalette.colorFor(resolved, proxyColors, palette.isDark)
}

private fun shortProcessLabel(proc: String): String {
    if (proc.isBlank()) return "Система / DNS"
    if (!proc.contains('.')) return proc
    val parts = proc.split('.')
    return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else proc
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AndroidUdpQuicSuggestionBanner(
    suggestions: List<UdpQuicSuggestion>,
    palette: MwPalette,
    onApply: (String) -> Unit,
    onEnableGlobal: () -> Unit = {},
    onDismiss: (String) -> Unit
) {
    if (suggestions.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.warning.copy(alpha = 0.11f))
            .border(1.dp, palette.warning.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "⚡ Обнаружены зависания UDP:443 (QUIC)",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = palette.warning
            )
            Text(
                text = "Правило добавится в 4-ю группу «Защита QUIC» (не захламляя config.yaml) и автоматически встанет выше правил доменов.",
                fontSize = 10.5.sp,
                color = palette.textSecondary
            )
            OutlinedButton(
                onClick = onEnableGlobal,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("⚡ Блок весь QUIC (как Disable QUIC)", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.warning)
            }
        }
        suggestions.take(6).forEach { s ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surface.copy(alpha = 0.92f))
                    .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val hostInfo = buildString {
                    append(s.reasonSummary)
                    if (s.sampleHosts.isNotEmpty()) {
                        append(" · ")
                        append(s.sampleHosts.joinToString(", "))
                    }
                    if (s.sampleProcess.isNotBlank()) {
                        append(" · ")
                        append(s.sampleProcess)
                    }
                }
                Text(
                    text = s.suffix,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = hostInfo,
                    fontSize = 10.sp,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = s.ruleLine,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { onApply(s.suffix) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.warning,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Блок UDP:443 → TCP", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onDismiss(s.suffix) },
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Скрыть", fontSize = 10.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NetworkTopologyView(
    palette: MwPalette,
    coreState: CoreUiState,
    monitor: MihomoMonitorState,
    listState: LazyListState,
    paused: Boolean,
    graphExpanded: Boolean,
    combinedYaml: String = "",
    configuredTargets: List<String> = emptyList(),
    pendingReroutes: Map<String, AndroidTopologyPendingReroute> = emptyMap(),
    rerouteNotice: String = "",
    onClearRerouteNotice: () -> Unit = {},
    onDismissAppliedReroute: (String) -> Unit = {},
    onRerouteConnection: (rightKey: String, targetValue: String, isProcess: Boolean, oldChainPaths: Set<String>, newLeftChain: String, editExistingRule: ProxyLinkParser.MatchedTopologyRule?) -> Unit = { _, _, _, _, _, _ -> },
    onTogglePaused: () -> Unit,
    onToggleGraphExpanded: () -> Unit,
    onStartVpn: () -> Unit,
    onCloseConnection: (String) -> Unit,
    onCloseAllConnections: () -> Unit,
    onCopyText: (String, String) -> Unit,
    udpQuicSuggestions: List<UdpQuicSuggestion> = emptyList(),
    onApplyUdpQuicSuggestion: (String) -> Unit = {},
    onEnableGlobalQuicBlock: () -> Unit = {},
    onDismissUdpQuicSuggestion: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var showClosed by remember { mutableStateOf(false) }
    // 0: Скорость, 1: Трафик, 2: Новые
    var sortMode by rememberUiPersistedInt(UiPersistPrefs.KEY_CONNECTIONS_SORT_MODE, 0)
    var selectedChainFilter by remember { mutableStateOf<String?>(null) }
    var expandedConnId by remember { mutableStateOf<String?>(null) }
    var actionHint by remember { mutableStateOf("") }
    var showSimManagerDialog by remember { mutableStateOf(false) }
    var newSimInput by remember { mutableStateOf("") }
    val proxyColors = LocalProxyColors.current

    val simTargets = coreState.topologySimTargets
    val simEnabled = coreState.topologySimEnabled
    val simulatedRoutes = remember(
        simTargets,
        combinedYaml,
        coreState.routingMode,
        coreState.globalProxyGroup,
        coreState.globalProxyChain,
        coreState.multiProxyMode,
        monitor.liveGroupNow
    ) {
        val isPrioMode = coreState.multiProxyMode == MultiProxyMode.PRIORITY
        simTargets.map { addr ->
            YamlValidatorAndSimulator.simulateRoute(
                combinedYaml = combinedYaml,
                rawAddress = addr,
                routingModeKey = coreState.routingMode.key,
                globalGroup = coreState.globalProxyGroup,
                globalChain = coreState.globalProxyChain,
                liveGroupNow = monitor.liveGroupNow,
                priorityMode = isPrioMode
            )
        }
    }
    val activeSimRoutes = if (simEnabled) simulatedRoutes else emptyList()

    val baseList = if (showClosed) monitor.closedConnections else monitor.activeConnections
    val filtered = remember(baseList, search, selectedChainFilter, sortMode) {
        val q = search.trim().lowercase(Locale.US)
        val narrowed = baseList.filter { c ->
            val chainOk = selectedChainFilter == null || c.chainPath == selectedChainFilter
            val queryOk = q.isEmpty() ||
                c.displayTarget.lowercase(Locale.US).contains(q) ||
                c.destinationIP.lowercase(Locale.US).contains(q) ||
                c.process.lowercase(Locale.US).contains(q) ||
                c.chainPath.lowercase(Locale.US).contains(q) ||
                c.ruleDisplay.lowercase(Locale.US).contains(q) ||
                c.network.lowercase(Locale.US).contains(q)
            chainOk && queryOk
        }
        when (sortMode) {
            0 -> narrowed.sortedWith(
                compareByDescending<MihomoConnection> { it.totalSpeed }
                    .thenByDescending { it.totalBytes }
            )
            1 -> narrowed.sortedByDescending { it.totalBytes }
            else -> narrowed.sortedByDescending { if (showClosed) it.closedAtMs else it.startMs }
        }
    }

    val sortLabel = when (sortMode) {
        0 -> "⚡ Скор."
        1 -> "↓↑ Трафик"
        else -> "⏱ Новые"
    }

    val nowMs = if (monitor.lastUpdatedMs > 0L) monitor.lastUpdatedMs else System.currentTimeMillis()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Баннер, если VPN остановлен
        if (!coreState.running) {
            item(key = "vpn_off_banner") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.warning.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VPN не запущен",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.warning
                        )
                        Text(
                            text = "Запустите VPN для отображения живой топологии и соединений mihomo.",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onStartVpn,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("▶ Пуск", fontSize = 11.sp, color = Color.White)
                    }
                }
            }
        }

        if (udpQuicSuggestions.isNotEmpty()) {
            item(key = "udp_quic_banner") {
                AndroidUdpQuicSuggestionBanner(
                    suggestions = udpQuicSuggestions,
                    palette = palette,
                    onApply = onApplyUdpQuicSuggestion,
                    onEnableGlobal = onEnableGlobalQuicBlock,
                    onDismiss = onDismissUdpQuicSuggestion
                )
            }
        }

        // Верхняя полоса живых метрик (как в шапке MetaCubeXD)
        item(key = "live_strip") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                CompactMetricTile(
                    label = "↓ Скор.",
                    value = MihomoMonitor.formatSpeed(monitor.downSpeed),
                    accent = palette.primary,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
                CompactMetricTile(
                    label = "↑ Скор.",
                    value = MihomoMonitor.formatSpeed(monitor.upSpeed),
                    accent = palette.success,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
                CompactMetricTile(
                    label = "Соед.",
                    value = "${monitor.activeConnections.size}",
                    accent = palette.textPrimary,
                    palette = palette,
                    modifier = Modifier.weight(0.75f)
                )
                CompactMetricTile(
                    label = "RAM",
                    value = MihomoMonitor.formatBytes(monitor.memoryBytes),
                    accent = palette.warning,
                    palette = palette,
                    modifier = Modifier.weight(0.95f)
                )
            }
        }

        // Карточка визуальной топологии потоков (Источники → mihomo → Выходные цепочки)
        item(key = "topology_graph_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onToggleGraphExpanded() }
                        .padding(vertical = 1.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Схема маршрутизации (${coreState.routingMode.label})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Прокси: ${monitor.topologyExits.size} · Активных: ${monitor.activeConnections.size} · Закр.: ${monitor.closedConnections.size}" +
                                if (paused) " · ПАУЗА" else " · Live",
                            fontSize = 10.sp,
                            color = if (paused) palette.warning else palette.textMuted
                        )
                        val windowSinceMs = when {
                            monitor.oldestConnMs > 0L -> monitor.oldestConnMs
                            monitor.sessionStartedMs > 0L -> monitor.sessionStartedMs
                            else -> 0L
                        }
                        Text(
                            text = "⏱ Окно: ${MihomoMonitor.formatTimeWindow(windowSinceMs, nowMs)} (активные сейчас + до 250 закрытых)",
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.danger.copy(alpha = 0.14f))
                                .border(1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .clickable { onCloseAllConnections() }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Сбросить соед.",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.danger
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (paused) palette.warning.copy(alpha = 0.16f) else palette.editorBg)
                                .border(1.dp, if (paused) palette.warning else palette.border, RoundedCornerShape(6.dp))
                                .clickable { onTogglePaused() }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (paused) "▶ Live" else "⏸ Пауза",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (paused) palette.warning else palette.textPrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .clickable { onToggleGraphExpanded() }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (graphExpanded) "Свернуть ▴" else "Развернуть ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary
                            )
                        }
                    }
                }

                // Панель симуляции соединений + быстрый фильтр схемы и списка по адресу/приложению
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (simTargets.isNotEmpty()) palette.primarySoftBg else palette.editorBg)
                            .border(
                                1.dp,
                                if (simTargets.isNotEmpty()) palette.primary else palette.border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { showSimManagerDialog = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "◎ Симуляция (${simTargets.size})",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (simTargets.isNotEmpty()) palette.primary else palette.textPrimary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (simEnabled) palette.successSoftBg else palette.editorBg)
                            .border(
                                1.dp,
                                if (simEnabled) palette.success else palette.border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                CoreState.setTopologySimEnabled(context, !simEnabled)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (simEnabled) "Вкл" else "Выкл",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (simEnabled) palette.success else palette.textMuted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .background(palette.editorBg, RoundedCornerShape(6.dp))
                            .border(
                                1.dp,
                                if (search.isNotBlank()) palette.primary else palette.border,
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 7.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (search.isEmpty()) {
                            Text(
                                "🔍 Фильтр схемы: хост, приложение...",
                                fontSize = 10.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 11.sp, color = palette.textPrimary),
                            cursorBrush = SolidColor(palette.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = if (search.isNotEmpty()) 18.dp else 0.dp)
                        )
                        if (search.isNotEmpty()) {
                            Text(
                                text = "✕",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textMuted,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clickable { search = "" }
                                    .padding(horizontal = 2.dp)
                            )
                        }
                    }
                }

                if (graphExpanded) {
                    if (monitor.topologyExits.isEmpty() && configuredTargets.isEmpty() && activeSimRoutes.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
                                .padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (coreState.running) {
                                    "Нет активных соединений — откройте любой сайт или добавьте адрес в «◎ Симуляция»"
                                } else {
                                    "Запустите VPN или добавьте адреса в «◎ Симуляция» для проверки маршрутов"
                                },
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        }
                    } else {
                        LiveTopologyCanvasCard(
                            activeConnections = monitor.activeConnections,
                            exits = monitor.topologyExits,
                            configuredTargets = configuredTargets,
                            liveGroupNow = monitor.liveGroupNow,
                            simulatedRoutes = activeSimRoutes,
                            combinedYaml = combinedYaml,
                            routingModeKey = coreState.routingMode.key,
                            globalGroup = coreState.globalProxyGroup,
                            globalChain = coreState.globalProxyChain,
                            priorityMode = coreState.multiProxyMode == MultiProxyMode.PRIORITY,
                            isRulesMode = coreState.routingMode == RoutingMode.RULE,
                            pendingReroutes = pendingReroutes,
                            rerouteNotice = rerouteNotice,
                            onClearRerouteNotice = onClearRerouteNotice,
                            onDismissAppliedReroute = onDismissAppliedReroute,
                            onRerouteConnection = onRerouteConnection,
                            selectedChain = selectedChainFilter,
                            currentSearch = search,
                            palette = palette,
                            onSelectChain = { chain ->
                                selectedChainFilter = if (selectedChainFilter == chain) null else chain
                            },
                            onSelectTargetFilter = { query ->
                                search = if (search.equals(query, ignoreCase = true)) "" else query
                            }
                        )
                    }
                }

                // Горизонтальная лента активных маршрутов/цепочек с быстрой фильтрацией по тапу
                if (monitor.topologyExits.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        monitor.topologyExits.forEach { exit ->
                            val isSelected = selectedChainFilter == exit.chainPath
                            val prioInfo = parsePriorityChainDisplay(exit.chainPath, monitor.liveGroupNow)
                            val accent = nodeAccentColor(
                                prioInfo?.leafProxy?.ifBlank { exit.finalNode } ?: exit.finalNode,
                                palette,
                                proxyColors
                            )
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) accent.copy(alpha = 0.16f) else palette.editorBg)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) accent else palette.border,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        selectedChainFilter = if (isSelected) null else exit.chainPath
                                    }
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(accent)
                                    )
                                    if (prioInfo != null && prioInfo.activeProxyPath.isNotEmpty()) {
                                        Text(
                                            text = prioInfo.priorityHeader,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.textSecondary,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "→ ${prioInfo.activeProxyPath}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                            maxLines = 1
                                        )
                                    } else {
                                        Text(
                                            text = exit.chainPath,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            maxLines = 1
                                        )
                                    }
                                    Text(
                                        text = "(${exit.activeCount})",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = accent
                                    )
                                }
                                Text(
                                    text = "↓ ${MihomoMonitor.formatSpeed(exit.downSpeed)} · ↑ ${MihomoMonitor.formatSpeed(exit.upSpeed)}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (exit.topHosts.isNotEmpty()) {
                                    Text(
                                        text = exit.topHosts.joinToString(", "),
                                        fontSize = 9.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Панель управления списком соединений (Активные / Закрытые, Поиск, Сортировка, Закрыть все)
        item(key = "conn_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (!showClosed) palette.primary else Color.Transparent)
                                .clickable { showClosed = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Активные (${monitor.activeConnections.size})",
                                fontSize = 11.sp,
                                fontWeight = if (!showClosed) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (!showClosed) palette.primaryContent else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (showClosed) palette.primary else Color.Transparent)
                                .clickable { showClosed = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Закрытые (${monitor.closedConnections.size})",
                                fontSize = 11.sp,
                                fontWeight = if (showClosed) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (showClosed) palette.primaryContent else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { sortMode = (sortMode + 1) % 3 },
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(sortLabel, fontSize = 10.sp, color = palette.textPrimary, maxLines = 1)
                    }

                    if (!showClosed && monitor.activeConnections.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                onCloseAllConnections()
                                actionHint = "Все активные соединения закрыты"
                            },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("✕ Все", fontSize = 10.sp, color = palette.danger, maxLines = 1)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (search.isEmpty()) {
                            Text("Фильтр: хост, IP, приложение, правило, цепочка...", fontSize = 11.sp, color = palette.textMuted, maxLines = 1)
                        }
                        BasicTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                            cursorBrush = SolidColor(palette.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (selectedChainFilter != null) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.primarySoftBg)
                                .border(1.dp, palette.primary, RoundedCornerShape(8.dp))
                                .clickable { selectedChainFilter = null }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "✕ Фильтр",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                    }
                }

                if (actionHint.isNotEmpty()) {
                    Text(actionHint, fontSize = 10.sp, color = palette.success)
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty_conns") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (showClosed) "Закрытых соединений пока нет" else "Нет подходящих активных соединений",
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }
            }
        } else {
            items(filtered, key = { "${if (it.active) "a" else "c"}_${it.id}" }) { conn ->
                val isExpanded = expandedConnId == conn.id
                val accent = nodeAccentColor(conn.finalNode, palette, proxyColors)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.surface)
                        .border(
                            1.dp,
                            if (isExpanded) accent else palette.border,
                            RoundedCornerShape(9.dp)
                        )
                        .clickable {
                            expandedConnId = if (isExpanded) null else conn.id
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = conn.network,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (conn.network == "UDP") palette.warning else palette.primary,
                            modifier = Modifier
                                .background(
                                    if (conn.network == "UDP") palette.warning.copy(alpha = 0.14f) else palette.primarySoftBg,
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                        Text(
                            text = conn.displayTarget,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (conn.active && conn.totalSpeed > 0L) {
                            Text(
                                text = "↓${MihomoMonitor.formatSpeed(conn.downSpeed)}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (conn.active) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                    .clickable {
                                        onCloseConnection(conn.id)
                                        actionHint = "Закрыто: ${conn.displayTarget}"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("✕", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = conn.chainPath,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = conn.ruleDisplay,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = conn.process.ifBlank { "Система / без процесса" },
                            fontSize = 10.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "↓ ${MihomoMonitor.formatBytes(conn.download)} · ↑ ${MihomoMonitor.formatBytes(conn.upload)} · ${MihomoMonitor.formatDuration(conn.startMs, if (conn.active) nowMs else conn.closedAtMs)}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1
                        )
                    }

                    if (isExpanded) {
                        HorizontalDivider(color = palette.divider, modifier = Modifier.padding(vertical = 3.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(6.dp))
                                .padding(7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Источник: ${conn.sourceIP.ifBlank { "—" }}:${conn.sourcePort.ifBlank { "—" }} → Назначение: ${conn.destinationIP.ifBlank { "—" }}:${conn.destinationPort.ifBlank { "—" }}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary
                            )
                            Text(
                                text = "Тип: ${conn.type.ifBlank { "TUN" }} · DNS: ${conn.dnsMode.ifBlank { "normal" }} · Скор.: ↓ ${MihomoMonitor.formatSpeed(conn.downSpeed)} / ↑ ${MihomoMonitor.formatSpeed(conn.upSpeed)}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary
                            )
                            Text(
                                text = "ID: ${conn.id}",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.primarySoftBg)
                                        .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                                        .clickable {
                                            onCopyText("Хост", conn.displayHost)
                                            actionHint = "Скопирован хост: ${conn.displayHost}"
                                        }
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text("Копировать хост", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                                }
                                if (conn.process.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .clickable {
                                                onCopyText("Процесс", conn.process)
                                                actionHint = "Скопирован пакет: ${conn.process}"
                                            }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text("Копировать пакет", fontSize = 10.sp, color = palette.textPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSimManagerDialog) {
        val addSimTarget: () -> Unit = {
            val raw = newSimInput.trim()
            val hostRegex = Regex("""^[A-Za-z0-9](?:[A-Za-z0-9._-]{0,251}[A-Za-z0-9])?$""")
            val ipv6Regex = Regex("""^[0-9a-fA-F:]{2,45}$""")
            val isBlobWithPunctuation = raw.contains('{') || raw.contains('}') || raw.contains('"') || raw.contains("\n")
            val tokens = raw.split(',', ';', '\n', '\r', '\t', ' ')
            val cleanedList = tokens.mapNotNull { tok ->
                val t = tok.trim { it <= ' ' || it in "\"'{}[]()<>," }
                if (t.isBlank()) return@mapNotNull null
                val hadScheme = t.startsWith("http://", true) || t.startsWith("https://", true)
                val stripped = t
                    .removePrefix("https://").removePrefix("http://")
                    .removePrefix("HTTPS://").removePrefix("HTTP://")
                    .substringBefore("/").substringBefore("?").substringBefore("#")
                    .trimEnd('.', ':', ';', ',')
                val host = if (stripped.contains(':') && !stripped.startsWith("[") && stripped.count { it == ':' } == 1) {
                    stripped.substringBefore(':')
                } else {
                    stripped.removePrefix("[").substringBefore("]")
                }
                if (host.isBlank() || host.length > 253) return@mapNotNull null
                val validHost = hostRegex.matches(host) || (host.contains(':') && ipv6Regex.matches(host))
                if (!validHost) return@mapNotNull null
                if (isBlobWithPunctuation && !hadScheme && !host.contains('.') && !host.contains(':')) return@mapNotNull null
                host
            }
            if (cleanedList.isNotEmpty()) {
                val next = (simTargets + cleanedList).distinctBy { it.lowercase(Locale.US) }.take(50)
                CoreState.setTopologySimTargets(context, next)
                newSimInput = ""
            }
        }
        AlertDialog(
            onDismissRequest = { showSimManagerDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Симуляция (${simTargets.size})", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (simEnabled) palette.successSoftBg else palette.editorBg)
                            .border(1.dp, if (simEnabled) palette.success else palette.border, RoundedCornerShape(6.dp))
                            .clickable { CoreState.setTopologySimEnabled(context, !simEnabled) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            if (simEnabled) "Показ: Вкл" else "Показ: Выкл",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (simEnabled) palette.success else palette.textMuted
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Добавьте домены или IP. Они закрепляются первыми справа в топологии и наглядно показывают маршрут по текущему конфигу.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newSimInput,
                            onValueChange = { newSimInput = it },
                            placeholder = { Text("youtube.com, 1.1.1.1...", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { addSimTarget() },
                            enabled = newSimInput.trim().isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text("+", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (simTargets.isEmpty()) {
                        Text(
                            "Список пуст. Добавьте адреса выше.",
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            simTargets.forEachIndexed { idx, addr ->
                                val simRes = simulatedRoutes.getOrNull(idx)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(palette.editorBg)
                                        .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        "${idx + 1}.",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textMuted
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(addr, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (simRes != null) {
                                            Text(
                                                "→ ${simRes.resolvedChain.joinToString(" → ")} · ${simRes.ruleText}",
                                                fontSize = 9.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = palette.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .clickable(enabled = idx > 0) {
                                                val mut = simTargets.toMutableList()
                                                val tmp = mut[idx - 1]
                                                mut[idx - 1] = mut[idx]
                                                mut[idx] = tmp
                                                CoreState.setTopologySimTargets(context, mut)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("↑", fontSize = 11.sp, color = if (idx > 0) palette.textPrimary else palette.textMuted)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .clickable(enabled = idx < simTargets.lastIndex) {
                                                val mut = simTargets.toMutableList()
                                                val tmp = mut[idx + 1]
                                                mut[idx + 1] = mut[idx]
                                                mut[idx] = tmp
                                                CoreState.setTopologySimTargets(context, mut)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("↓", fontSize = 11.sp, color = if (idx < simTargets.lastIndex) palette.textPrimary else palette.textMuted)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .clickable {
                                                val next = simTargets.toMutableList().apply { removeAt(idx) }
                                                CoreState.setTopologySimTargets(context, next)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("✕", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (simTargets.isNotEmpty()) {
                        OutlinedButton(onClick = { CoreState.setTopologySimTargets(context, emptyList()) }) {
                            Text("Сбросить всё", fontSize = 11.sp, color = palette.danger)
                        }
                    }
                    Button(onClick = { showSimManagerDialog = false }) {
                        Text("Закрыть", fontSize = 11.sp)
                    }
                }
            }
        )
    }
}

private data class TopologyRuleHit(
    val rule: String,
    val chainPath: String,
    val activeCount: Int,
    val totalCount: Int,
    val speedBps: Long,
    val totalBytes: Long,
    val samplePeers: List<String> = emptyList()
)

private fun isFallbackMatchRule(rule: String): Boolean {
    val clean = rule.trim().uppercase(Locale.US)
    return clean == "MATCH" ||
        clean == "FINAL" ||
        clean.startsWith("MATCH,") ||
        clean.startsWith("FINAL,") ||
        clean.startsWith("MATCH ") ||
        clean.startsWith("MATCH(")
}

private fun formatTopologyRuleChip(rule: String): String {
    val clean = rule.trim()
    if (clean.equals("Match", ignoreCase = true) || clean.equals("FINAL", ignoreCase = true)) {
        return "MATCH (по умолчанию)"
    }
    return clean
}

private fun buildTopologyRuleBreakdown(
    conns: List<MihomoConnection>,
    isProcessMode: Boolean
): List<TopologyRuleHit> {
    if (conns.isEmpty()) return emptyList()
    return conns
        .groupBy { (it.ruleDisplay.ifBlank { "—" }) to it.chainPath }
        .entries
        .map { (key, sub) ->
            val peers = if (isProcessMode) {
                sub.groupBy { it.displayHost }
                    .entries
                    .sortedByDescending { e -> e.value.sumOf { it.totalSpeed * 4 + it.totalBytes } }
                    .map { it.key }
                    .filter { it.isNotBlank() && it != "—" }
                    .take(4)
            } else {
                sub.map { it.process }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .map { shortProcessLabel(it) }
                    .take(4)
            }
            TopologyRuleHit(
                rule = key.first,
                chainPath = key.second,
                activeCount = sub.count { it.active },
                totalCount = sub.size,
                speedBps = sub.sumOf { it.totalSpeed },
                totalBytes = sub.sumOf { it.totalBytes },
                samplePeers = peers
            )
        }
        .sortedWith(
            compareByDescending<TopologyRuleHit> { it.rule != "—" }
                .thenByDescending { it.activeCount }
                .thenByDescending { it.speedBps }
                .thenByDescending { it.totalBytes }
                .thenByDescending { it.totalCount }
        )
}

private data class TopologyRightItem(
    val key: String,
    val title: String,
    val rawValue: String,
    val subtitle: String,
    val filterQuery: String,
    val activeCount: Int,
    val speedBps: Long,
    val totalBytes: Long,
    val chainPaths: Set<String>,
    val simRoute: SimulatedRouteResult? = null,
    val isPinnedDragSim: Boolean = false,
    val appliedReroute: AndroidTopologyPendingReroute? = null,
    val observedRules: List<String> = emptyList(),
    val ruleBreakdown: List<TopologyRuleHit> = emptyList()
)

private data class AndroidTopologyRuleChoiceState(
    val rightKey: String,
    val targetValue: String,
    val isProcess: Boolean,
    val oldChainPaths: Set<String>,
    val newLeftChain: String,
    val newTargetProxy: String,
    val matchedRules: List<ProxyLinkParser.MatchedTopologyRule>
)

private data class TopologyDirectLink(
    val leftKey: String,
    val rightKey: String,
    val chainPath: String,
    val activeCount: Int,
    val speedBps: Long,
    val isSimulated: Boolean = false
)

@Composable
private fun LiveTopologyCanvasCard(
    activeConnections: List<MihomoConnection>,
    exits: List<TopologyExitNode>,
    configuredTargets: List<String>,
    liveGroupNow: Map<String, String> = emptyMap(),
    simulatedRoutes: List<SimulatedRouteResult> = emptyList(),
    combinedYaml: String = "",
    routingModeKey: String = "rule",
    globalGroup: String = "",
    globalChain: List<String> = emptyList(),
    priorityMode: Boolean = false,
    isRulesMode: Boolean,
    pendingReroutes: Map<String, AndroidTopologyPendingReroute>,
    rerouteNotice: String,
    onClearRerouteNotice: () -> Unit,
    onDismissAppliedReroute: (String) -> Unit = {},
    onRerouteConnection: (rightKey: String, targetValue: String, isProcess: Boolean, oldChainPaths: Set<String>, newLeftChain: String, editExistingRule: ProxyLinkParser.MatchedTopologyRule?) -> Unit,
    selectedChain: String?,
    currentSearch: String,
    palette: MwPalette,
    onSelectChain: (String) -> Unit,
    onSelectTargetFilter: (String) -> Unit
) {
    // 0: Адреса (хост + приложение), 1: Приложения (пакет + домены)
    var rightMode by rememberUiPersistedInt(UiPersistPrefs.KEY_TOPOLOGY_RIGHT_MODE, 0)
    var showAllTargets by remember { mutableStateOf(false) }
    var pendingRuleChoice by remember { mutableStateOf<AndroidTopologyRuleChoiceState?>(null) }
    var selectedChoiceRuleIdx by remember { mutableIntStateOf(0) }
    var inspectedRuleItem by remember { mutableStateOf<TopologyRightItem?>(null) }

    // Состояние перетаскивания по стабильному ключу (не по индексу!)
    var dragFromSide by remember { mutableIntStateOf(-1) } // -1 none, 0 left, 1 right
    var dragFromKey by remember { mutableStateOf<String?>(null) }
    var draggedLeftChain by remember { mutableStateOf<String?>(null) }
    var draggedRightTitle by remember { mutableStateOf("") }
    var draggedRightRawVal by remember { mutableStateOf("") }
    var draggedRightIsProcess by remember { mutableStateOf(false) }
    var draggedRightOldChains by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dragStartPos by remember { mutableStateOf(Offset.Zero) }
    var dragCurPos by remember { mutableStateOf(Offset.Zero) }
    var dragHoverOppositeKey by remember { mutableStateOf<String?>(null) }

    val searchQuery = currentSearch.trim().lowercase(Locale.US)

    // Объединяем активные маршруты, цели симуляций, цели перенаправлений и настроенные в конфиге прокси/группы
    val displayExits = remember(
        exits,
        activeConnections,
        configuredTargets,
        liveGroupNow,
        simulatedRoutes,
        pendingReroutes,
        dragFromSide,
        draggedLeftChain,
        searchQuery
    ) {
        val existingChains = exits.map { it.chainPath }.toSet()
        val existingEntries = exits.map { it.chainPath.substringBefore(" → ").trim().lowercase(Locale.US) }.toSet()
        val simNeeded = simulatedRoutes.map { sim ->
            if (sim.resolvedChain.size > 1) sim.resolvedChain.joinToString(" → ") else sim.targetProxy
        }.distinct()
        val pendingNeeded = pendingReroutes.values.map { it.newLeftChainHint.ifBlank { it.newTargetProxy } }.distinct()
        val liveGroupsNeeded = liveGroupNow.keys.map { grp ->
            val branch = resolveLiveBranchAndroid(grp, liveGroupNow)
            if (branch.isNotEmpty()) "$grp → ${branch.joinToString(" → ")}" else grp
        }
        val expandedConfigured = configuredTargets.map { t ->
            val clean = t.trim()
            if (clean.contains("→")) {
                clean
            } else {
                val branch = resolveLiveBranchAndroid(clean, liveGroupNow)
                if (branch.isNotEmpty()) "$clean → ${branch.joinToString(" → ")}" else clean
            }
        }
        val idle = (simNeeded + pendingNeeded + liveGroupsNeeded + expandedConfigured)
            .distinct()
            .filter { t ->
                val clean = t.trim()
                val head = clean.substringBefore(" → ").trim().lowercase(Locale.US)
                clean.isNotEmpty() &&
                    clean !in existingChains &&
                    head !in existingEntries
            }
            .distinctBy { it.substringBefore(" → ").trim().lowercase(Locale.US) }
            .take(16)
            .map { t ->
                TopologyExitNode(
                    chainPath = t,
                    finalNode = t.substringAfterLast("→").trim().ifBlank { t },
                    activeCount = 0,
                    downSpeed = 0L,
                    upSpeed = 0L,
                    totalBytes = 0L,
                    topHosts = emptyList(),
                    topProcesses = emptyList()
                )
            }
        val baseAll = exits + idle
        val base = if (searchQuery.isEmpty() || dragFromSide != -1) {
            baseAll
        } else {
            val matchingConnChains = activeConnections.filter { c ->
                c.displayTarget.lowercase(Locale.US).contains(searchQuery) ||
                    c.destinationIP.lowercase(Locale.US).contains(searchQuery) ||
                    c.process.lowercase(Locale.US).contains(searchQuery) ||
                    c.chainPath.lowercase(Locale.US).contains(searchQuery) ||
                    c.ruleDisplay.lowercase(Locale.US).contains(searchQuery)
            }.map { it.chainPath }.toSet()
            val matchingSimTargets = simulatedRoutes.filter { sim ->
                sim.address.lowercase(Locale.US).contains(searchQuery) ||
                    sim.ruleText.lowercase(Locale.US).contains(searchQuery) ||
                    sim.targetProxy.lowercase(Locale.US).contains(searchQuery) ||
                    sim.resolvedChain.any { it.lowercase(Locale.US).contains(searchQuery) }
            }.flatMap { listOf(it.resolvedChain.joinToString(" → "), it.targetProxy) }.map { it.lowercase(Locale.US) }.toSet()
            val narrowed = baseAll.filter { ex ->
                ex.chainPath in matchingConnChains ||
                    ex.chainPath.lowercase(Locale.US).contains(searchQuery) ||
                    ex.chainPath.lowercase(Locale.US) in matchingSimTargets ||
                    ex.chainPath.substringBefore(" → ").trim().lowercase(Locale.US) in matchingSimTargets
            }
            narrowed.ifEmpty { baseAll }
        }
        val pinnedLeft = if (dragFromSide == 0 && !draggedLeftChain.isNullOrBlank() && base.none { it.chainPath == draggedLeftChain }) {
            val ch = draggedLeftChain!!
            listOf(
                TopologyExitNode(
                    chainPath = ch,
                    finalNode = ch.substringAfterLast("→").trim().ifBlank { ch },
                    activeCount = 0,
                    downSpeed = 0L,
                    upSpeed = 0L,
                    totalBytes = 0L,
                    topHosts = emptyList(),
                    topProcesses = emptyList()
                )
            )
        } else emptyList()
        pinnedLeft + base
    }

    fun findLeftKeyForTarget(targetProxy: String, hintChain: String, exitsList: List<TopologyExitNode>): String? {
        return exitsList.firstOrNull { it.chainPath == hintChain }?.chainPath
            ?: exitsList.firstOrNull {
                it.chainPath.substringBefore(" → ").trim().equals(targetProxy, ignoreCase = true)
            }?.chainPath
            ?: exitsList.firstOrNull { it.chainPath.equals(targetProxy, ignoreCase = true) }?.chainPath
    }

    val (rightItems, totalRightCount, directLinks) = remember(
        activeConnections,
        displayExits,
        simulatedRoutes,
        pendingReroutes,
        rightMode,
        showAllTargets,
        selectedChain,
        searchQuery,
        dragFromSide,
        dragFromKey,
        draggedRightTitle,
        draggedRightRawVal,
        draggedRightIsProcess,
        draggedRightOldChains,
        combinedYaml,
        routingModeKey,
        globalGroup,
        globalChain
    ) {
        val exitChainSet = displayExits.map { it.chainPath }.toHashSet()
        fun findSimLeftKey(sim: SimulatedRouteResult): String? {
            val fullChain = sim.resolvedChain.joinToString(" → ")
            return displayExits.firstOrNull { it.chainPath.equals(fullChain, ignoreCase = true) }?.chainPath
                ?: displayExits.firstOrNull { it.chainPath.equals(sim.targetProxy, ignoreCase = true) }?.chainPath
                ?: displayExits.firstOrNull {
                    it.chainPath.substringBefore(" → ").trim().equals(sim.targetProxy, ignoreCase = true)
                }?.chainPath
                ?: displayExits.firstOrNull {
                    val last = sim.resolvedChain.lastOrNull() ?: sim.targetProxy
                    it.finalNode.equals(last, ignoreCase = true)
                }?.chainPath
        }

        val filteredSimsByChain = if (selectedChain != null) {
            val selHead = selectedChain.substringBefore(" → ").trim()
            simulatedRoutes.filter { sim ->
                val full = sim.resolvedChain.joinToString(" → ")
                full.equals(selectedChain, ignoreCase = true) ||
                    sim.targetProxy.equals(selHead, ignoreCase = true) ||
                    sim.resolvedChain.any { it.equals(selHead, ignoreCase = true) }
            }
        } else {
            simulatedRoutes
        }
        val filteredSims = if (searchQuery.isEmpty()) {
            filteredSimsByChain
        } else {
            filteredSimsByChain.filter { sim ->
                sim.address.lowercase(Locale.US).contains(searchQuery) ||
                    sim.ruleText.lowercase(Locale.US).contains(searchQuery) ||
                    sim.targetProxy.lowercase(Locale.US).contains(searchQuery) ||
                    sim.resolvedChain.any { it.lowercase(Locale.US).contains(searchQuery) }
            }
        }
        val simItems = filteredSims.map { sim ->
            val chainLabel = sim.resolvedChain.joinToString(" → ")
            val simRule = sim.ruleText.trim()
            TopologyRightItem(
                key = "sim:${sim.address}",
                title = sim.address,
                rawValue = sim.address,
                subtitle = "→ $chainLabel",
                filterQuery = sim.address,
                activeCount = 0,
                speedBps = 0L,
                totalBytes = 0L,
                chainPaths = setOf(chainLabel),
                simRoute = sim,
                observedRules = listOfNotNull(simRule.takeIf { it.isNotBlank() }),
                ruleBreakdown = if (simRule.isNotBlank()) {
                    listOf(
                        TopologyRuleHit(
                            rule = simRule,
                            chainPath = chainLabel,
                            activeCount = 0,
                            totalCount = 1,
                            speedBps = 0L,
                            totalBytes = 0L
                        )
                    )
                } else emptyList()
            )
        }

        val connsForGraphByChain = if (selectedChain != null) {
            activeConnections.filter { it.chainPath == selectedChain }
        } else {
            activeConnections
        }
        val connsForGraph = if (searchQuery.isEmpty()) {
            connsForGraphByChain
        } else {
            connsForGraphByChain.filter { c ->
                c.displayTarget.lowercase(Locale.US).contains(searchQuery) ||
                    c.destinationIP.lowercase(Locale.US).contains(searchQuery) ||
                    c.process.lowercase(Locale.US).contains(searchQuery) ||
                    c.chainPath.lowercase(Locale.US).contains(searchQuery) ||
                    c.ruleDisplay.lowercase(Locale.US).contains(searchQuery) ||
                    c.network.lowercase(Locale.US).contains(searchQuery)
            }
        }
        val grouped = if (rightMode == 0) {
            connsForGraph.groupBy { it.displayHost }.map { (host, list) ->
                val procs = list.map { it.process }.filter { it.isNotBlank() }.distinct()
                val procText = when {
                    procs.isEmpty() -> "Система"
                    procs.size == 1 -> shortProcessLabel(procs.first())
                    else -> "${shortProcessLabel(procs.first())} +${procs.size - 1}"
                }
                val protoText = list.map { it.network.trim().uppercase(Locale.US) }.filter { it.isNotEmpty() }.distinct().sorted().joinToString("+")
                val speed = list.sumOf { it.totalSpeed }
                val breakdown = buildTopologyRuleBreakdown(list, isProcessMode = false)
                TopologyRightItem(
                    key = "h:$host",
                    title = host,
                    rawValue = host,
                    subtitle = (if (protoText.isNotEmpty()) "$protoText · " else "") + "$procText · ${list.size}" + if (speed > 0L) " · ${MihomoMonitor.formatSpeed(speed)}" else "",
                    filterQuery = host,
                    activeCount = list.size,
                    speedBps = speed,
                    totalBytes = list.sumOf { it.totalBytes },
                    chainPaths = list.map { it.chainPath }.toSet(),
                    observedRules = breakdown.map { it.rule }.filter { it.isNotBlank() && it != "—" }.distinct(),
                    ruleBreakdown = breakdown
                ) to list
            }
        } else {
            connsForGraph.groupBy { it.process.ifBlank { "Система / DNS" } }.map { (proc, list) ->
                val hosts = list.groupBy { it.displayHost }
                    .entries
                    .sortedByDescending { e -> e.value.sumOf { it.totalSpeed * 4 + it.totalBytes } }
                    .map { it.key }
                val hostsPreview = when {
                    hosts.isEmpty() -> "—"
                    hosts.size == 1 -> hosts.first()
                    else -> "${hosts.first()} +${hosts.size - 1}"
                }
                val protoText = list.map { it.network.trim().uppercase(Locale.US) }.filter { it.isNotEmpty() }.distinct().sorted().joinToString("+")
                val speed = list.sumOf { it.totalSpeed }
                val breakdown = buildTopologyRuleBreakdown(list, isProcessMode = true)
                TopologyRightItem(
                    key = "p:$proc",
                    title = shortProcessLabel(proc),
                    rawValue = if (proc == "Система / DNS") "" else proc,
                    subtitle = (if (protoText.isNotEmpty()) "$protoText · " else "") + "$hostsPreview · ${list.size}" + if (speed > 0L) " · ${MihomoMonitor.formatSpeed(speed)}" else "",
                    filterQuery = if (proc == "Система / DNS") "" else proc,
                    activeCount = list.size,
                    speedBps = speed,
                    totalBytes = list.sumOf { it.totalBytes },
                    chainPaths = list.map { it.chainPath }.toSet(),
                    observedRules = breakdown.map { it.rule }.filter { it.isNotBlank() && it != "—" }.distinct(),
                    ruleBreakdown = breakdown
                ) to list
            }
        }.sortedWith(
            compareByDescending<Pair<TopologyRightItem, List<MihomoConnection>>> { it.first.speedBps }
                .thenByDescending { it.first.activeCount }
                .thenByDescending { it.first.totalBytes }
        )

        val maxVisible = if (showAllTargets) grouped.size.coerceAtLeast(1) else 10
        val visiblePairs = grouped.take(maxVisible)
        val existingKeys = (simItems.map { it.key } + visiblePairs.map { it.first.key }).toHashSet()

        // Если перетаскиваемый блок исчез из видимого списка — переносим наверх как симулированный с сохранением его key!
        val pinnedDragItems = if (dragFromSide == 1 && !dragFromKey.isNullOrBlank() && dragFromKey !in existingKeys && draggedRightRawVal.isNotBlank()) {
            val dKey = dragFromKey!!
            val simRouteForPinned = if (!draggedRightIsProcess && combinedYaml.isNotBlank()) {
                YamlValidatorAndSimulator.simulateRoute(
                    combinedYaml = combinedYaml,
                    rawAddress = draggedRightRawVal,
                    routingModeKey = routingModeKey,
                    globalGroup = globalGroup,
                    globalChain = globalChain,
                    liveGroupNow = liveGroupNow,
                    priorityMode = priorityMode
                )
            } else {
                val fallbackChain = draggedRightOldChains.firstOrNull().orEmpty().ifBlank { "DIRECT" }
                SimulatedRouteResult(
                    address = draggedRightRawVal,
                    ruleText = "Удерживается при перетаскивании",
                    targetProxy = fallbackChain.substringBefore(" → ").trim().ifBlank { "DIRECT" },
                    resolvedChain = fallbackChain.split("→").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("DIRECT") }
                )
            }
            existingKeys.add(dKey)
            listOf(
                TopologyRightItem(
                    key = dKey,
                    title = draggedRightTitle.ifBlank { draggedRightRawVal },
                    rawValue = draggedRightRawVal,
                    subtitle = "Удерживается как симулированный",
                    filterQuery = draggedRightRawVal,
                    activeCount = 0,
                    speedBps = 0L,
                    totalBytes = 0L,
                    chainPaths = draggedRightOldChains,
                    simRoute = simRouteForPinned,
                    isPinnedDragSim = true,
                    appliedReroute = pendingReroutes[dKey]
                )
            )
        } else emptyList()

        // Закрепляем только что переназначенные на горячую узлы, если их старые соединения закрылись
        val pinnedAppliedItems = pendingReroutes.values
            .filter { pr ->
                pr.appliedHot &&
                    pr.rightKey !in existingKeys &&
                    ((rightMode == 1 && pr.isProcess) || (rightMode == 0 && !pr.isProcess))
            }
            .map { pr ->
                val chainParts = pr.newLeftChainHint.split("→").map { it.trim() }.filter { it.isNotEmpty() }
                    .ifEmpty { listOf(pr.newTargetProxy) }
                val syntheticSim = SimulatedRouteResult(
                    address = pr.targetValue,
                    ruleText = pr.summary.ifBlank { "Перенаправлено → ${pr.newTargetProxy}" },
                    targetProxy = pr.newTargetProxy,
                    resolvedChain = chainParts
                )
                TopologyRightItem(
                    key = pr.rightKey,
                    title = if (pr.isProcess) shortProcessLabel(pr.targetValue) else pr.targetValue,
                    rawValue = pr.targetValue,
                    subtitle = "✓ → ${pr.newTargetProxy}",
                    filterQuery = pr.targetValue,
                    activeCount = 0,
                    speedBps = 0L,
                    totalBytes = 0L,
                    chainPaths = setOf(chainParts.joinToString(" → ")),
                    simRoute = syntheticSim,
                    appliedReroute = pr
                )
            }

        val items = pinnedDragItems + simItems + pinnedAppliedItems + visiblePairs.map { it.first }

        val linksList = mutableListOf<TopologyDirectLink>()
        (pinnedDragItems + simItems + pinnedAppliedItems).forEach { simItem ->
            val sim = simItem.simRoute ?: return@forEach
            val lKey = if (simItem.appliedReroute != null && simItem.appliedReroute.appliedHot) {
                findLeftKeyForTarget(simItem.appliedReroute.newTargetProxy, simItem.appliedReroute.newLeftChainHint, displayExits)
            } else {
                findSimLeftKey(sim)
            }
            if (lKey != null) {
                linksList.add(
                    TopologyDirectLink(
                        leftKey = lKey,
                        rightKey = simItem.key,
                        chainPath = lKey,
                        activeCount = 1,
                        speedBps = 0L,
                        isSimulated = true
                    )
                )
            }
        }
        visiblePairs.forEach { (rItem, connList) ->
            connList.groupBy { it.chainPath }.forEach { (chainPath, sub) ->
                if (chainPath in exitChainSet) {
                    linksList.add(
                        TopologyDirectLink(
                            leftKey = chainPath,
                            rightKey = rItem.key,
                            chainPath = chainPath,
                            activeCount = sub.size,
                            speedBps = sub.sumOf { it.totalSpeed }
                        )
                    )
                }
            }
        }
        Triple(items, grouped.size, linksList)
    }

    // Автоматически убираем временное закрепление после того как по новому прокси пошёл реальный трафик
    LaunchedEffect(activeConnections, pendingReroutes, rightMode) {
        if (pendingReroutes.isEmpty()) return@LaunchedEffect
        pendingReroutes.forEach { (rKey, pr) ->
            if (!pr.appliedHot) return@forEach
            val hasNewLive = activeConnections.any { c ->
                val matchesTarget = if (pr.isProcess) {
                    c.process.equals(pr.targetValue, ignoreCase = true)
                } else {
                    c.displayHost.equals(pr.targetValue, ignoreCase = true) ||
                        c.host.equals(pr.targetValue, ignoreCase = true) ||
                        c.destinationIP.equals(pr.targetValue, ignoreCase = true)
                }
                matchesTarget && c.chainPath.substringBefore(" → ").trim().equals(pr.newTargetProxy, ignoreCase = true)
            }
            if (hasNewLive) {
                onDismissAppliedReroute(rKey)
            }
        }
    }

    val maxLinkWeight = remember(directLinks) {
        directLinks.filterNot { it.isSimulated }.maxOfOrNull { it.speedBps.coerceAtLeast(1L) + it.activeCount * 4096L }?.coerceAtLeast(1L) ?: 1L
    }

    var boxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val leftCoords = remember { mutableStateMapOf<String, LayoutCoordinates>() }
    val rightCoords = remember { mutableStateMapOf<String, LayoutCoordinates>() }

    LaunchedEffect(displayExits, dragFromKey) {
        val valid = displayExits.map { it.chainPath }.toHashSet()
        if (dragFromSide == 0 && dragFromKey != null) valid.add(dragFromKey!!)
        leftCoords.keys.toList().forEach { k -> if (k !in valid) leftCoords.remove(k) }
    }
    LaunchedEffect(rightItems, dragFromKey) {
        val valid = rightItems.map { it.key }.toHashSet()
        if (dragFromSide == 1 && dragFromKey != null) valid.add(dragFromKey!!)
        rightCoords.keys.toList().forEach { k -> if (k !in valid) rightCoords.remove(k) }
    }

    val shimmerTransition = rememberInfiniteTransition(label = "android_topo_shimmer")
    val shimmerAlpha by shimmerTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "android_topo_shimmer_alpha"
    )

    val latestExits by rememberUpdatedState(displayExits)
    val latestRightItems by rememberUpdatedState(rightItems)
    val latestBoxCoords by rememberUpdatedState(boxCoords)
    val latestRightMode by rememberUpdatedState(rightMode)
    val latestOnReroute by rememberUpdatedState(onRerouteConnection)
    val densityPx = LocalDensity.current.density

    fun findOppositeHitKey(fromSide: Int, pointerInBox: Offset): String? {
        val parent = latestBoxCoords?.takeIf { it.isAttached } ?: return null
        val map = if (fromSide == 0) rightCoords else leftCoords
        val validKeys = if (fromSide == 0) {
            latestRightItems.map { it.key }.toHashSet()
        } else {
            latestExits.map { it.chainPath }.toHashSet()
        }
        val pad = 12f * densityPx
        var bestKey: String? = null
        var bestDist = Float.MAX_VALUE
        map.forEach { (k, c) ->
            if (k !in validKeys || !c.isAttached) return@forEach
            val tl = parent.localPositionOf(c, Offset.Zero)
            val w = c.size.width.toFloat()
            val h = c.size.height.toFloat()
            if (pointerInBox.x in (tl.x - pad * 2.2f)..(tl.x + w + pad * 2.2f) &&
                pointerInBox.y in (tl.y - pad)..(tl.y + h + pad)
            ) {
                val cy = tl.y + h / 2f
                val d = abs(pointerInBox.y - cy)
                if (d < bestDist) {
                    bestDist = d
                    bestKey = k
                }
            }
        }
        return bestKey
    }

    val latestCombinedYaml by rememberUpdatedState(combinedYaml)

    fun commitTopologyDropByKey(
        fromSide: Int,
        fromKey: String,
        toKey: String,
        fallbackRawVal: String,
        fallbackIsProc: Boolean,
        fallbackOldChains: Set<String>
    ) {
        val leftKey = if (fromSide == 0) fromKey else toKey
        val rightKey = if (fromSide == 0) toKey else fromKey
        val leftChain = latestExits.firstOrNull { it.chainPath == leftKey }?.chainPath ?: leftKey
        if (leftChain.isBlank()) return
        val rightNode = latestRightItems.firstOrNull { it.key == rightKey }
        val isProc: Boolean
        val rawVal: String
        val oldChains: Set<String>
        val observedRules: List<String>
        if (rightNode != null) {
            isProc = when {
                rightNode.isPinnedDragSim -> fallbackIsProc
                rightKey.startsWith("sim:") -> false
                rightKey.startsWith("p:") -> true
                rightKey.startsWith("h:") -> false
                rightNode.simRoute != null -> false
                else -> latestRightMode == 1
            }
            rawVal = rightNode.rawValue.trim()
            oldChains = if (rightNode.isPinnedDragSim) fallbackOldChains else rightNode.chainPaths
            observedRules = if (rightNode.isPinnedDragSim) emptyList() else rightNode.observedRules
        } else if (fallbackRawVal.isNotBlank()) {
            isProc = fallbackIsProc
            rawVal = fallbackRawVal.trim()
            oldChains = fallbackOldChains
            observedRules = emptyList()
        } else {
            return
        }
        if (rawVal.isEmpty()) return
        val head = leftChain.substringBefore(" → ").trim()
        val previewTarget = when {
            head.startsWith("Цепочка ·") || head.startsWith("Цепочка:") -> head
                .removePrefix("Цепочка ·").removePrefix("Цепочка:").trim()
                .replace(Regex("\\s+#\\d+$"), "")
                .split("»").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
            head.startsWith("Приоритет ·") || head.startsWith("Приоритет:") -> {
                val prioHops = head
                    .removePrefix("Приоритет ·").removePrefix("Приоритет:").trim()
                    .replace(Regex("\\s+#\\d+$"), "")
                    .replace(Regex("\\s*\\([^()]+\\)\\s*$"), "")
                    .split("|").map { it.trim() }.filter { it.isNotEmpty() }
                if (prioHops.size >= 2) "PRIO," + prioHops.joinToString(",") else prioHops.joinToString(",")
            }
            else -> head
        }.ifBlank { "DIRECT" }

        val matchedRules = ProxyLinkParser.findMatchingRulesForTopologyTarget(
            yamlOrRules = latestCombinedYaml,
            targetValue = rawVal,
            isProcess = isProc,
            observedRules = observedRules
        )
        if (matchedRules.isNotEmpty() && !matchedRules.first().isExactSingleTarget) {
            selectedChoiceRuleIdx = 0
            pendingRuleChoice = AndroidTopologyRuleChoiceState(
                rightKey = rightKey,
                targetValue = rawVal,
                isProcess = isProc,
                oldChainPaths = oldChains,
                newLeftChain = leftChain,
                newTargetProxy = previewTarget,
                matchedRules = matchedRules
            )
        } else {
            latestOnReroute(
                rightKey,
                rawVal,
                isProc,
                oldChains,
                leftChain,
                matchedRules.firstOrNull()
            )
        }
    }

    pendingRuleChoice?.let { choice ->
        val safeIdx = selectedChoiceRuleIdx.coerceIn(0, choice.matchedRules.lastIndex)
        val chosenRule = choice.matchedRules[safeIdx]
        AlertDialog(
            onDismissRequest = { pendingRuleChoice = null },
            containerColor = palette.surface,
            title = {
                Text(
                    text = "Изменить правило маршрута",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Маршрут для «${choice.targetValue}» сейчас идёт по существующему правилу. Изменить его или добавить новое правило поверх?",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        choice.matchedRules.forEachIndexed { idx, mr ->
                            val isSel = idx == safeIdx
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (isSel) palette.primary.copy(alpha = 0.14f) else palette.editorBg)
                                    .border(
                                        1.dp,
                                        if (isSel) palette.primary else palette.border,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable { selectedChoiceRuleIdx = idx }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = (if (isSel) "● " else "○ ") + "${mr.ruleType},${mr.ruleValue},${mr.currentTarget}",
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (isSel) palette.textPrimary else palette.textSecondary
                                )
                            }
                        }
                    }
                    Text(
                        text = "После изменения: ${chosenRule.ruleType},${chosenRule.ruleValue} → ${choice.newTargetProxy}",
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primary
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                pendingRuleChoice = null
                                latestOnReroute(
                                    choice.rightKey,
                                    choice.targetValue,
                                    choice.isProcess,
                                    choice.oldChainPaths,
                                    choice.newLeftChain,
                                    chosenRule
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text("✏️ Изменить правило (${chosenRule.ruleValue})", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                pendingRuleChoice = null
                                latestOnReroute(
                                    choice.rightKey,
                                    choice.targetValue,
                                    choice.isProcess,
                                    choice.oldChainPaths,
                                    choice.newLeftChain,
                                    null
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text("➕ Новое правило только для ${choice.targetValue}", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingRuleChoice = null }) {
                    Text("Отмена", fontSize = 11.sp)
                }
            }
        )
    }

    inspectedRuleItem?.let { inspected ->
        val ctx = LocalContext.current
        val isProcTarget = inspected.key.startsWith("p:")
        val isSimTarget = inspected.simRoute != null
        val yamlMatchedRules = remember(inspected.key, inspected.rawValue, inspected.observedRules, combinedYaml) {
            if (combinedYaml.isNotBlank() && inspected.rawValue.isNotBlank()) {
                ProxyLinkParser.findMatchingRulesForTopologyTarget(
                    yamlOrRules = combinedYaml,
                    targetValue = inspected.rawValue,
                    isProcess = isProcTarget,
                    observedRules = inspected.observedRules
                )
            } else emptyList()
        }
        val hits = remember(inspected.key, inspected.ruleBreakdown, inspected.observedRules, inspected.chainPaths) {
            if (inspected.ruleBreakdown.isNotEmpty()) {
                inspected.ruleBreakdown
            } else {
                inspected.observedRules.map { r ->
                    TopologyRuleHit(
                        rule = r,
                        chainPath = inspected.chainPaths.firstOrNull().orEmpty().ifBlank { "DIRECT" },
                        activeCount = inspected.activeCount,
                        totalCount = inspected.activeCount.coerceAtLeast(1),
                        speedBps = inspected.speedBps,
                        totalBytes = inspected.totalBytes
                    )
                }
            }
        }
        val proxyColorsDialog = LocalProxyColors.current
        AlertDialog(
            onDismissRequest = { inspectedRuleItem = null },
            containerColor = palette.surface,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "⚖ Сработавшие правила",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    val targetKind = when {
                        isSimTarget -> "Симуляция"
                        isProcTarget -> "Приложение"
                        else -> "Адрес"
                    }
                    Text(
                        text = "$targetKind: ${inspected.title}" +
                            if (inspected.rawValue.isNotBlank() && !inspected.rawValue.equals(inspected.title, ignoreCase = true)) {
                                " (${inspected.rawValue})"
                            } else "",
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hits.isNotEmpty()) {
                        Text(
                            text = if (isSimTarget) "Результат проверки маршрута" else "Правила в активном трафике (${hits.size})",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary
                        )
                        hits.forEach { hit ->
                            val isFallback = isFallbackMatchRule(hit.rule)
                            val chainLeaf = hit.chainPath.substringAfterLast("→").trim().ifBlank { hit.chainPath }
                            val chainAccent = nodeAccentColor(chainLeaf, palette, proxyColorsDialog)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(palette.editorBg)
                                    .border(
                                        1.dp,
                                        if (isFallback) palette.border else palette.primary.copy(alpha = 0.35f),
                                        RoundedCornerShape(7.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = formatTopologyRuleChip(hit.rule),
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isFallback) palette.textSecondary else palette.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!isSimTarget && hit.rule.isNotBlank() && hit.rule != "—") {
                                        Box(
                                            modifier = Modifier
                                                .padding(start = 6.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.primarySoftBg)
                                                .border(0.8.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                                .clickable {
                                                    onSelectTargetFilter(hit.rule)
                                                    inspectedRuleItem = null
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text("Фильтр", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "→ ${hit.chainPath}",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = chainAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!isSimTarget) {
                                        Text(
                                            text = "${hit.totalCount} соед. · ${MihomoMonitor.formatBytes(hit.totalBytes)}",
                                            fontSize = 9.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = palette.textMuted,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }
                                if (hit.samplePeers.isNotEmpty()) {
                                    Text(
                                        text = (if (isProcTarget) "Адреса: " else "Процессы: ") + hit.samplePeers.joinToString(", "),
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.divider)

                    Text(
                        text = "Строки в config.yaml",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary
                    )
                    if (yamlMatchedRules.isEmpty()) {
                        Text(
                            text = "Точечная строка в rules: не найдена — сработало правило по умолчанию (MATCH), внешний rule-set или режим Global/Direct.",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    } else {
                        yamlMatchedRules.take(8).forEach { mr ->
                            val cleanRuleLine = mr.rawLine.trim().removePrefix("-").trim().trim('"', '\'')
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = cleanRuleLine,
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "Строка #${mr.lineIndex + 1} · цель: ${mr.currentTarget}",
                                        fontSize = 8.5.sp,
                                        color = palette.textMuted
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.surface)
                                        .border(0.8.dp, palette.border, RoundedCornerShape(4.dp))
                                        .clickable {
                                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("rule", cleanRuleLine))
                                            android.widget.Toast.makeText(ctx, "Правило скопировано", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("Копир.", fontSize = 9.sp, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedRuleItem = null }) {
                    Text("Закрыть", fontSize = 11.sp)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Шапка схемы: Прокси (слева) → Активные адреса / приложения (справа) + переключатель вида
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Прокси (${displayExits.size}) →",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(0 to "Адреса", 1 to "Приложения").forEach { (mode, label) ->
                    val active = rightMode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) palette.primary else palette.surface)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                            .clickable { rightMode = mode }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) palette.primaryContent else palette.textMuted
                        )
                    }
                }
            }
        }

        if (isRulesMode) {
            val dragPreviewText = if (dragFromSide != -1 && dragFromKey != null) {
                val srcLabel = if (dragFromSide == 0) {
                    dragFromKey!!.substringBefore(" → ").trim()
                } else {
                    rightItems.firstOrNull { it.key == dragFromKey }?.title ?: draggedRightTitle
                }
                val dstLabel = dragHoverOppositeKey?.let { hKey ->
                    if (dragFromSide == 0) rightItems.firstOrNull { it.key == hKey }?.title
                    else hKey.substringBefore(" → ").trim()
                }
                if (!dstLabel.isNullOrBlank()) "⇄ Назначить: $srcLabel ↔ $dstLabel"
                else "⇄ Тяните к противоположному узлу: $srcLabel → …"
            } else null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = dragPreviewText
                        ?: rerouteNotice.takeIf { it.isNotBlank() }?.let { "✓ $it" }
                        ?: "⇄ Rules: потяните за точку • (или зажмите узел) и перетащите прокси ↔ цель",
                    fontSize = 9.sp,
                    color = when {
                        dragPreviewText != null -> palette.primary
                        rerouteNotice.isNotBlank() -> palette.success
                        else -> palette.textMuted
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (rerouteNotice.isNotBlank() && dragPreviewText == null) {
                    Text(
                        text = "✕",
                        fontSize = 10.sp,
                        color = palette.textMuted,
                        modifier = Modifier.clickable { onClearRerouteNotice() }.padding(start = 6.dp)
                    )
                }
            }
        }

        val topoProxyColors = LocalProxyColors.current

        // Авто-расширяемый контейнер схемы (без фиксированной высоты — ничего не обрезается)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { boxCoords = it }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val parent = boxCoords?.takeIf { it.isAttached } ?: return@Canvas
                val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(9f * density, 7f * density), 0f)
                val exitByChain = displayExits.associateBy { it.chainPath }
                val rightByKey = rightItems.associateBy { it.key }

                fun buildBezier(start: Offset, end: Offset): Path {
                    val dx = abs(end.x - start.x).coerceAtLeast(14f * density)
                    val dir = if (end.x >= start.x) 1f else -1f
                    return Path().apply {
                        moveTo(start.x, start.y)
                        cubicTo(
                            start.x + dir * dx * 0.48f, start.y,
                            end.x - dir * dx * 0.48f, end.y,
                            end.x, end.y
                        )
                    }
                }

                // Определяем, какая связь заменяется прямо сейчас во время перетаскивания (по ключу)
                val activeDragRightKey: String? = when (dragFromSide) {
                    0 -> dragHoverOppositeKey
                    1 -> dragFromKey
                    else -> null
                }
                val activeDragTargetProxy: String? = when (dragFromSide) {
                    0 -> dragFromKey?.substringBefore(" → ")?.trim()
                    1 -> dragHoverOppositeKey?.substringBefore(" → ")?.trim()
                    else -> null
                }

                // 1. Существующие связи
                directLinks.forEach { link ->
                    val exit = exitByChain[link.leftKey] ?: return@forEach
                    val rItem = rightByKey[link.rightKey] ?: return@forEach
                    val accent = nodeAccentColor(exit.finalNode, palette, topoProxyColors)
                    val isHighlighted = selectedChain == null || selectedChain == exit.chainPath
                    val lChild = leftCoords[link.leftKey]?.takeIf { it.isAttached } ?: return@forEach
                    val rChild = rightCoords[link.rightKey]?.takeIf { it.isAttached } ?: return@forEach
                    val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                    val end = parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                    val weight = (link.speedBps.coerceAtLeast(1L) + link.activeCount * 4096L).toFloat() / maxLinkWeight.toFloat()
                    val strokePx = if (link.activeCount > 0) {
                        (1.6f + weight.coerceIn(0f, 1f) * 1.1f) * density
                    } else {
                        1.2f * density
                    }
                    val path = buildBezier(start, end)
                    if (link.isSimulated) {
                        val isConfirmedApplied = rItem.appliedReroute?.appliedHot == true
                        val simDash = PathEffect.dashPathEffect(floatArrayOf(11f * density, 5f * density), 0f)
                        drawPath(
                            path = path,
                            color = accent.copy(alpha = 0.24f),
                            style = Stroke(width = 5.2f * density, cap = StrokeCap.Round)
                        )
                        drawPath(
                            path = path,
                            color = accent.copy(alpha = 0.96f),
                            style = Stroke(
                                width = 2.4f * density,
                                cap = StrokeCap.Round,
                                pathEffect = if (isConfirmedApplied) null else simDash
                            )
                        )
                        drawCircle(accent, radius = 3.2f * density, center = start)
                        drawCircle(accent, radius = 3.2f * density, center = end)
                        return@forEach
                    }
                    val linkProxyRoot = link.chainPath.substringBefore(" → ").trim()
                    val pending = pendingReroutes[rItem.key]
                    val isOldSuperseded = pending != null && (
                        link.chainPath in pending.oldChainPaths ||
                            !linkProxyRoot.equals(pending.newTargetProxy, ignoreCase = true)
                        )
                    if (pending != null && pending.appliedHot && isOldSuperseded) return@forEach
                    val isBeingReplacedOnDrag = activeDragRightKey != null &&
                        link.rightKey == activeDragRightKey &&
                        (activeDragTargetProxy == null || !linkProxyRoot.equals(activeDragTargetProxy, ignoreCase = true))
                    when {
                        isBeingReplacedOnDrag -> {
                            drawPath(
                                path = path,
                                color = accent.copy(alpha = (0.18f + shimmerAlpha * 0.34f).coerceIn(0f, 1f)),
                                style = Stroke(width = 6.2f * density, cap = StrokeCap.Round)
                            )
                            drawPath(
                                path = path,
                                color = accent.copy(alpha = (0.35f + shimmerAlpha * 0.65f).coerceIn(0f, 1f)),
                                style = Stroke(
                                    width = 3.6f * density,
                                    cap = StrokeCap.Round,
                                    pathEffect = if (isOldSuperseded) dashedEffect else null
                                )
                            )
                        }
                        isOldSuperseded -> {
                            drawPath(
                                path = path,
                                color = accent.copy(alpha = 0.85f),
                                style = Stroke(width = strokePx.coerceAtMost(2.2f * density), cap = StrokeCap.Round, pathEffect = dashedEffect)
                            )
                        }
                        else -> {
                            drawPath(
                                path = path,
                                color = accent.copy(alpha = if (isHighlighted) (if (link.activeCount > 0) 0.82f else 0.36f) else 0.16f),
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                        }
                    }
                }

                // 2. Новые перенаправленные связи (мерцающая белая до перезагрузки; акцентная после горячего применения)
                if (pendingReroutes.isNotEmpty()) {
                    rightItems.forEach { item ->
                        if (item.simRoute != null) return@forEach // уже нарисовано в шаге 1
                        val pending = pendingReroutes[item.key] ?: return@forEach
                        val rChild = rightCoords[item.key]?.takeIf { it.isAttached } ?: return@forEach
                        val lKey = findLeftKeyForTarget(pending.newTargetProxy, pending.newLeftChainHint, displayExits) ?: return@forEach
                        val lChild = leftCoords[lKey]?.takeIf { it.isAttached } ?: return@forEach
                        val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                        val end = parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                        val path = buildBezier(start, end)
                        if (pending.appliedHot) {
                            val exitNode = exitByChain[lKey]
                            val col = nodeAccentColor(exitNode?.finalNode ?: pending.newTargetProxy, palette, topoProxyColors)
                            drawPath(path, col.copy(alpha = 0.24f), style = Stroke(width = 5.0f * density, cap = StrokeCap.Round))
                            drawPath(path, col.copy(alpha = 0.94f), style = Stroke(width = 2.4f * density, cap = StrokeCap.Round))
                            drawCircle(col, radius = 3.5f * density, center = start)
                            drawCircle(col, radius = 3.5f * density, center = end)
                        } else {
                            val haloColor = if (palette.isDark) {
                                Color.White.copy(alpha = shimmerAlpha * 0.32f)
                            } else {
                                palette.primary.copy(alpha = shimmerAlpha * 0.55f)
                            }
                            drawPath(path, haloColor, style = Stroke(width = 5.0f * density, cap = StrokeCap.Round))
                            drawPath(path, Color.White.copy(alpha = shimmerAlpha), style = Stroke(width = 2.5f * density, cap = StrokeCap.Round))
                            drawCircle(Color.White.copy(alpha = shimmerAlpha), radius = 3.5f * density, center = start)
                            drawCircle(Color.White.copy(alpha = shimmerAlpha), radius = 3.5f * density, center = end)
                        }
                    }
                }

                // 3. Интерактивная превью-линия при перетаскивании (источник ВСЕГДА берётся по живым координатам ключа!)
                if (dragFromSide != -1 && dragFromKey != null) {
                    val liveStartPos = run {
                        val srcChild = if (dragFromSide == 0) {
                            leftCoords[dragFromKey]?.takeIf { it.isAttached }
                        } else {
                            rightCoords[dragFromKey]?.takeIf { it.isAttached }
                        }
                        if (srcChild != null) {
                            val portX = if (dragFromSide == 0) srcChild.size.width.toFloat() else 0f
                            parent.localPositionOf(srcChild, Offset(portX, srcChild.size.height / 2f))
                        } else {
                            dragStartPos
                        }
                    }
                    val snappedEnd = dragHoverOppositeKey?.let { hKey ->
                        val oppMap = if (dragFromSide == 0) rightCoords else leftCoords
                        val oppChild = oppMap[hKey]?.takeIf { it.isAttached }
                        if (oppChild != null) {
                            val portX = if (dragFromSide == 0) 0f else oppChild.size.width.toFloat()
                            parent.localPositionOf(oppChild, Offset(portX, oppChild.size.height / 2f))
                        } else null
                    } ?: dragCurPos
                    val previewPath = buildBezier(liveStartPos, snappedEnd)
                    val haloCol = if (palette.isDark) Color.White.copy(alpha = 0.35f) else palette.primary.copy(alpha = 0.55f)
                    drawPath(previewPath, haloCol, style = Stroke(width = 5.2f * density, cap = StrokeCap.Round))
                    drawPath(previewPath, Color.White.copy(alpha = 0.96f), style = Stroke(width = 2.6f * density, cap = StrokeCap.Round))
                    drawCircle(Color.White, radius = 4.2f * density, center = liveStartPos)
                    drawCircle(Color.White, radius = 4.6f * density, center = snappedEnd)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Левая колонка: Прокси / цепочки
                Column(
                    modifier = Modifier.weight(0.40f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    displayExits.forEach { exit ->
                        key(exit.chainPath) {
                            val prioInfo = parsePriorityChainDisplay(exit.chainPath, liveGroupNow)
                            val accent = nodeAccentColor(
                                prioInfo?.leafProxy?.ifBlank { exit.finalNode } ?: exit.finalNode,
                                palette,
                                topoProxyColors
                            )
                            val isSelected = selectedChain == exit.chainPath
                            val isDragSource = dragFromSide == 0 && dragFromKey == exit.chainPath
                            val isDragHovered = dragFromSide == 1 && dragHoverOppositeKey == exit.chainPath
                            val hasChainArrow = exit.chainPath.contains("→")
                            var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coords ->
                                        leftCoords[exit.chainPath] = coords
                                    }
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when {
                                            isDragHovered -> palette.primarySoftBg
                                            isDragSource -> accent.copy(alpha = 0.28f)
                                            isSelected -> accent.copy(alpha = 0.22f)
                                            else -> palette.surface.copy(alpha = 0.95f)
                                        }
                                    )
                                    .border(
                                        width = if (isSelected || isDragHovered || isDragSource) 1.8.dp else 1.dp,
                                        color = when {
                                            isDragHovered -> if (palette.isDark) Color.White else palette.primary
                                            isDragSource -> Color.White.copy(alpha = 0.9f)
                                            isSelected || selectedChain == null -> if (exit.activeCount > 0) accent else accent.copy(alpha = 0.45f)
                                            else -> palette.border.copy(alpha = 0.6f)
                                        },
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .then(
                                        if (isRulesMode) {
                                            Modifier.pointerInput(isRulesMode, exit.chainPath) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { localOff ->
                                                        val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                        val selfCoord = leftCoords[exit.chainPath]?.takeIf { it.isAttached }
                                                        if (parent != null && selfCoord != null) {
                                                            dragFromSide = 0
                                                            dragFromKey = exit.chainPath
                                                            draggedLeftChain = exit.chainPath
                                                            dragStartPos = parent.localPositionOf(selfCoord, Offset(selfCoord.size.width.toFloat(), selfCoord.size.height / 2f))
                                                            dragCurPos = parent.localPositionOf(selfCoord, localOff)
                                                            dragHoverOppositeKey = findOppositeHitKey(0, dragCurPos)
                                                        }
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        if (dragFromSide == 0 && dragFromKey == exit.chainPath) {
                                                            change.consume()
                                                            val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                            val selfCoord = leftCoords[exit.chainPath]?.takeIf { it.isAttached }
                                                            dragCurPos = if (parent != null && selfCoord != null) {
                                                                parent.localPositionOf(selfCoord, change.position)
                                                            } else {
                                                                dragCurPos + dragAmount
                                                            }
                                                            dragHoverOppositeKey = findOppositeHitKey(0, dragCurPos)
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        val sKey = dragFromKey
                                                        val hKey = dragHoverOppositeKey
                                                        dragFromSide = -1
                                                        dragFromKey = null
                                                        draggedLeftChain = null
                                                        dragHoverOppositeKey = null
                                                        if (!sKey.isNullOrBlank() && !hKey.isNullOrBlank()) {
                                                            commitTopologyDropByKey(0, sKey, hKey, "", false, emptySet())
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        dragFromSide = -1
                                                        dragFromKey = null
                                                        draggedLeftChain = null
                                                        dragHoverOppositeKey = null
                                                    }
                                                )
                                            }
                                        } else Modifier
                                    )
                                    .clickable { onSelectChain(exit.chainPath) }
                                    .padding(start = 6.dp, end = if (isRulesMode) 2.dp else 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (prioInfo != null) {
                                        Text(
                                            text = prioInfo.priorityHeader,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(accent.copy(alpha = if (palette.isDark) 0.18f else 0.12f))
                                                .border(0.7.dp, accent.copy(alpha = 0.50f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(4.5.dp)
                                                    .clip(CircleShape)
                                                    .background(accent)
                                            )
                                            Text(
                                                text = when {
                                                    prioInfo.activeProxyPath.isNotEmpty() && exit.activeCount > 0 -> "через: ${prioInfo.activeProxyPath}"
                                                    prioInfo.activeProxyPath.isNotEmpty() -> "сейчас: ${prioInfo.activeProxyPath}"
                                                    else -> "ожидание выбора"
                                                },
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = accent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = if (hasChainArrow) exit.chainPath else exit.finalNode,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (exit.activeCount > 0) {
                                            "${exit.activeCount} соед. · ${MihomoMonitor.formatSpeed(exit.downSpeed + exit.upSpeed)}"
                                        } else {
                                            "0 соед."
                                        },
                                        fontSize = 8.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (exit.activeCount > 0) palette.textSecondary else palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isRulesMode) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 18.dp, height = 24.dp)
                                            .onGloballyPositioned { handleCoords = it }
                                            .pointerInput(isRulesMode, exit.chainPath) {
                                                detectDragGestures(
                                                    onDragStart = { localOff ->
                                                        val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                        val selfCoord = leftCoords[exit.chainPath]?.takeIf { it.isAttached }
                                                        val hCoord = handleCoords?.takeIf { it.isAttached }
                                                        if (parent != null && selfCoord != null) {
                                                            val port = parent.localPositionOf(selfCoord, Offset(selfCoord.size.width.toFloat(), selfCoord.size.height / 2f))
                                                            dragFromSide = 0
                                                            dragFromKey = exit.chainPath
                                                            draggedLeftChain = exit.chainPath
                                                            dragStartPos = port
                                                            dragCurPos = if (hCoord != null) parent.localPositionOf(hCoord, localOff) else port
                                                            dragHoverOppositeKey = findOppositeHitKey(0, dragCurPos)
                                                        }
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        if (dragFromSide == 0 && dragFromKey == exit.chainPath) {
                                                            change.consume()
                                                            val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                            val hCoord = handleCoords?.takeIf { it.isAttached }
                                                            dragCurPos = if (parent != null && hCoord != null) {
                                                                parent.localPositionOf(hCoord, change.position)
                                                            } else {
                                                                dragCurPos + dragAmount
                                                            }
                                                            dragHoverOppositeKey = findOppositeHitKey(0, dragCurPos)
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        val sKey = dragFromKey
                                                        val hKey = dragHoverOppositeKey
                                                        dragFromSide = -1
                                                        dragFromKey = null
                                                        draggedLeftChain = null
                                                        dragHoverOppositeKey = null
                                                        if (!sKey.isNullOrBlank() && !hKey.isNullOrBlank()) {
                                                            commitTopologyDropByKey(0, sKey, hKey, "", false, emptySet())
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        dragFromSide = -1
                                                        dragFromKey = null
                                                        draggedLeftChain = null
                                                        dragHoverOppositeKey = null
                                                    }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (isDragSource || isDragHovered) Color.White else accent.copy(alpha = 0.85f))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(0.14f))

                // Правая колонка: Конкретные активные адреса или приложения
                Column(
                    modifier = Modifier.weight(0.46f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (rightItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Нет активных", fontSize = 9.sp, color = palette.textMuted)
                        }
                    } else {
                        rightItems.forEach { item ->
                            key(item.key) {
                                val isSim = item.simRoute != null
                                val pending = pendingReroutes[item.key] ?: item.appliedReroute
                                val isAppliedHot = pending != null && pending.appliedHot
                                val isPendingRestart = pending != null && !pending.appliedHot
                                val simAccent = when {
                                    pending != null -> nodeAccentColor(pending.newLeftChainHint.substringAfterLast("→").trim().ifBlank { pending.newTargetProxy }, palette, topoProxyColors)
                                    item.simRoute != null -> nodeAccentColor(item.simRoute.resolvedChain.lastOrNull() ?: item.simRoute.targetProxy, palette, topoProxyColors)
                                    else -> palette.primary
                                }
                                val isFiltered = item.filterQuery.isNotBlank() &&
                                    currentSearch.equals(item.filterQuery, ignoreCase = true)
                                val canDragThis = isRulesMode && (item.rawValue.isNotBlank() || item.isPinnedDragSim)
                                val hasPending = isPendingRestart
                                val isDragSource = dragFromSide == 1 && dragFromKey == item.key
                                val isDragHovered = dragFromSide == 0 && dragHoverOppositeKey == item.key
                                val latestItem by rememberUpdatedState(item)
                                var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onGloballyPositioned { coords ->
                                            rightCoords[item.key] = coords
                                        }
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            when {
                                                isDragHovered -> palette.primarySoftBg
                                                isPendingRestart -> palette.warningSoftBg
                                                isAppliedHot -> simAccent.copy(alpha = 0.14f)
                                                isSim -> simAccent.copy(alpha = 0.14f)
                                                isFiltered -> palette.primarySoftBg
                                                else -> palette.surface.copy(alpha = 0.95f)
                                            }
                                        )
                                        .border(
                                            width = if (isFiltered || isDragHovered || isDragSource || isPendingRestart || isAppliedHot || isSim) 1.6.dp else 1.dp,
                                            color = when {
                                                isDragHovered -> if (palette.isDark) Color.White else palette.primary
                                                isDragSource -> Color.White.copy(alpha = 0.9f)
                                                isPendingRestart -> Color.White.copy(alpha = shimmerAlpha.coerceAtLeast(0.55f))
                                                isAppliedHot -> simAccent
                                                isSim -> simAccent
                                                isFiltered -> palette.primary
                                                else -> palette.border
                                            },
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .then(
                                            if (canDragThis) {
                                                Modifier.pointerInput(canDragThis, item.key) {
                                                    detectDragGesturesAfterLongPress(
                                                        onDragStart = { localOff ->
                                                            val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                            val selfCoord = rightCoords[item.key]?.takeIf { it.isAttached }
                                                            if (parent != null && selfCoord != null) {
                                                                dragFromSide = 1
                                                                dragFromKey = item.key
                                                                draggedRightTitle = latestItem.title
                                                                draggedRightRawVal = latestItem.rawValue
                                                                draggedRightIsProcess = item.key.startsWith("p:")
                                                                draggedRightOldChains = latestItem.chainPaths
                                                                dragStartPos = parent.localPositionOf(selfCoord, Offset(0f, selfCoord.size.height / 2f))
                                                                dragCurPos = parent.localPositionOf(selfCoord, localOff)
                                                                dragHoverOppositeKey = findOppositeHitKey(1, dragCurPos)
                                                            }
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            if (dragFromSide == 1 && dragFromKey == item.key) {
                                                                change.consume()
                                                                val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                                val selfCoord = rightCoords[item.key]?.takeIf { it.isAttached }
                                                                dragCurPos = if (parent != null && selfCoord != null) {
                                                                    parent.localPositionOf(selfCoord, change.position)
                                                                } else {
                                                                    dragCurPos + dragAmount
                                                                }
                                                                dragHoverOppositeKey = findOppositeHitKey(1, dragCurPos)
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            val sKey = dragFromKey
                                                            val hKey = dragHoverOppositeKey
                                                            val snapRaw = draggedRightRawVal
                                                            val snapProc = draggedRightIsProcess
                                                            val snapOld = draggedRightOldChains
                                                            dragFromSide = -1
                                                            dragFromKey = null
                                                            draggedRightTitle = ""
                                                            draggedRightRawVal = ""
                                                            draggedRightOldChains = emptySet()
                                                            dragHoverOppositeKey = null
                                                            if (!sKey.isNullOrBlank() && !hKey.isNullOrBlank()) {
                                                                commitTopologyDropByKey(1, sKey, hKey, snapRaw, snapProc, snapOld)
                                                            }
                                                        },
                                                        onDragCancel = {
                                                            dragFromSide = -1
                                                            dragFromKey = null
                                                            draggedRightTitle = ""
                                                            draggedRightRawVal = ""
                                                            draggedRightOldChains = emptySet()
                                                            dragHoverOppositeKey = null
                                                        }
                                                    )
                                                }
                                            } else Modifier
                                        )
                                        .clickable(enabled = item.filterQuery.isNotBlank()) {
                                            onSelectTargetFilter(item.filterQuery)
                                        }
                                        .padding(start = if (canDragThis) 2.dp else 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (canDragThis) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 18.dp, height = 24.dp)
                                                .onGloballyPositioned { handleCoords = it }
                                                .pointerInput(canDragThis, item.key) {
                                                    detectDragGestures(
                                                        onDragStart = { localOff ->
                                                            val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                            val selfCoord = rightCoords[item.key]?.takeIf { it.isAttached }
                                                            val hCoord = handleCoords?.takeIf { it.isAttached }
                                                            if (parent != null && selfCoord != null) {
                                                                val port = parent.localPositionOf(selfCoord, Offset(0f, selfCoord.size.height / 2f))
                                                                dragFromSide = 1
                                                                dragFromKey = item.key
                                                                draggedRightTitle = latestItem.title
                                                                draggedRightRawVal = latestItem.rawValue
                                                                draggedRightIsProcess = item.key.startsWith("p:")
                                                                draggedRightOldChains = latestItem.chainPaths
                                                                dragStartPos = port
                                                                dragCurPos = if (hCoord != null) parent.localPositionOf(hCoord, localOff) else port
                                                                dragHoverOppositeKey = findOppositeHitKey(1, dragCurPos)
                                                            }
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            if (dragFromSide == 1 && dragFromKey == item.key) {
                                                                change.consume()
                                                                val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                                val hCoord = handleCoords?.takeIf { it.isAttached }
                                                                dragCurPos = if (parent != null && hCoord != null) {
                                                                    parent.localPositionOf(hCoord, change.position)
                                                                } else {
                                                                    dragCurPos + dragAmount
                                                                }
                                                                dragHoverOppositeKey = findOppositeHitKey(1, dragCurPos)
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            val sKey = dragFromKey
                                                            val hKey = dragHoverOppositeKey
                                                            val snapRaw = draggedRightRawVal
                                                            val snapProc = draggedRightIsProcess
                                                            val snapOld = draggedRightOldChains
                                                            dragFromSide = -1
                                                            dragFromKey = null
                                                            draggedRightTitle = ""
                                                            draggedRightRawVal = ""
                                                            draggedRightOldChains = emptySet()
                                                            dragHoverOppositeKey = null
                                                            if (!sKey.isNullOrBlank() && !hKey.isNullOrBlank()) {
                                                                commitTopologyDropByKey(1, sKey, hKey, snapRaw, snapProc, snapOld)
                                                            }
                                                        },
                                                        onDragCancel = {
                                                            dragFromSide = -1
                                                            dragFromKey = null
                                                            draggedRightTitle = ""
                                                            draggedRightRawVal = ""
                                                            draggedRightOldChains = emptySet()
                                                            dragHoverOppositeKey = null
                                                        }
                                                    )
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        when {
                                                            isDragSource || isDragHovered || hasPending -> Color.White
                                                            isAppliedHot || isSim -> simAccent
                                                            else -> palette.primary.copy(alpha = 0.78f)
                                                        }
                                                    )
                                            )
                                        }
                                    }
                                    val prioDisplays = item.chainPaths
                                        .mapNotNull { parsePriorityChainDisplay(it, liveGroupNow) }
                                        .filter { it.activeProxyPath.isNotEmpty() }
                                        .distinctBy { it.activeProxyPath }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            if (item.isPinnedDragSim) {
                                                Text(
                                                    text = "◎",
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(palette.primary)
                                                        .padding(horizontal = 3.dp, vertical = 0.dp)
                                                )
                                            } else if (isAppliedHot && item.activeCount == 0) {
                                                Text(
                                                    text = "✓",
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(simAccent)
                                                        .padding(horizontal = 3.dp, vertical = 0.dp)
                                                )
                                            } else if (isSim) {
                                                Text(
                                                    text = "◎",
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(simAccent)
                                                        .padding(horizontal = 3.dp, vertical = 0.dp)
                                                )
                                            }
                                            Text(
                                                text = item.title,
                                                fontSize = 9.sp,
                                                fontWeight = if (isSim || isAppliedHot) FontWeight.Bold else FontWeight.SemiBold,
                                                fontFamily = if (rightMode == 0 || isSim) FontFamily.Monospace else FontFamily.Default,
                                                color = if (isFiltered) palette.primary else palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (isAppliedHot && item.activeCount == 0) {
                                                Text(
                                                    text = "✕",
                                                    fontSize = 9.sp,
                                                    color = palette.textMuted,
                                                    modifier = Modifier.clickable { onDismissAppliedReroute(item.key) }
                                                )
                                            }
                                        }
                                        if (pending == null && prioDisplays.isNotEmpty()) {
                                            val firstPrio = prioDisplays.first()
                                            val badgeColor = nodeAccentColor(firstPrio.leafProxy, palette, topoProxyColors)
                                            val badgeText = "Приоритет → " + prioDisplays.joinToString(", ") { it.activeProxyPath }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(badgeColor.copy(alpha = if (palette.isDark) 0.16f else 0.11f))
                                                    .border(0.7.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 4.dp, vertical = 0.5.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(4.5.dp)
                                                        .clip(CircleShape)
                                                        .background(badgeColor)
                                                )
                                                Text(
                                                    text = badgeText,
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = badgeColor,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        val distinctRules = item.ruleBreakdown
                                            .map { it.rule }
                                            .filter { it.isNotBlank() && it != "—" }
                                            .distinct()
                                            .ifEmpty { item.observedRules.filter { it.isNotBlank() && it != "—" }.distinct() }
                                        val primaryRule = distinctRules.firstOrNull()
                                        val extraRulesCount = (distinctRules.size - 1).coerceAtLeast(0)
                                        if (primaryRule != null && !item.isPinnedDragSim && !isPendingRestart) {
                                            val isFallback = isFallbackMatchRule(primaryRule)
                                            val ruleTint = when {
                                                isSim || isAppliedHot -> simAccent
                                                isFallback -> palette.textSecondary
                                                else -> palette.primary
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(
                                                        if (isFallback) palette.editorBg
                                                        else ruleTint.copy(alpha = if (palette.isDark) 0.14f else 0.09f)
                                                    )
                                                    .border(
                                                        0.7.dp,
                                                        if (isFallback) palette.border else ruleTint.copy(alpha = 0.36f),
                                                        RoundedCornerShape(4.dp)
                                                    )
                                                    .clickable { inspectedRuleItem = item }
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "⚖ ${formatTopologyRuleChip(primaryRule)}",
                                                    fontSize = 7.8.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = if (isFallback) FontWeight.Normal else FontWeight.SemiBold,
                                                    color = ruleTint,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (extraRulesCount > 0) {
                                                    Text(
                                                        text = "+$extraRulesCount",
                                                        fontSize = 7.5.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isFallback) palette.textPrimary else ruleTint
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = when {
                                                pending != null -> (if (pending.appliedHot) "✓ → " else "→ ") + pending.newTargetProxy
                                                isSim && prioDisplays.isNotEmpty() -> "Симуляция маршрута"
                                                else -> item.subtitle
                                            },
                                            fontSize = 8.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = when {
                                                isPendingRestart -> palette.warning
                                                isAppliedHot -> simAccent
                                                isSim -> simAccent
                                                else -> palette.textMuted
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (totalRightCount > 10) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                        .clickable { showAllTargets = !showAllTargets }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (showAllTargets) "Свернуть до топ-10 ▴" else "Показать все ($totalRightCount) ▾",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.primary
                    )
                }
            }
        }
    }
}

@Composable
internal fun NetworkUsageView(
    palette: MwPalette,
    coreState: CoreUiState,
    monitor: MihomoMonitorState,
    scrollState: ScrollState,
    paused: Boolean,
    onTogglePaused: () -> Unit,
    onStartVpn: () -> Unit,
    onResetHistory: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    // 0: Прокси/Цепочки, 1: Приложения, 2: Домены, 3: Правила, 4: Все соединения
    var breakdownTab by rememberUiPersistedInt(UiPersistPrefs.KEY_USAGE_BREAKDOWN_TAB, 0)
    var usageSearch by remember { mutableStateOf("") }
    var copyHint by remember { mutableStateOf("") }
    val usageProxyColors = LocalProxyColors.current
    val nowMs = if (monitor.lastUpdatedMs > 0L) monitor.lastUpdatedMs else System.currentTimeMillis()
    val windowSinceMs = when {
        monitor.oldestConnMs > 0L -> monitor.oldestConnMs
        monitor.sessionStartedMs > 0L -> monitor.sessionStartedMs
        else -> 0L
    }

    val allConnections = remember(monitor.activeConnections, monitor.closedConnections) {
        monitor.activeConnections + monitor.closedConnections
    }
    val filteredConnections = remember(allConnections, usageSearch) {
        val q = usageSearch.trim().lowercase(Locale.US)
        val narrowed = if (q.isEmpty()) {
            allConnections
        } else {
            allConnections.filter { c ->
                c.displayTarget.lowercase(Locale.US).contains(q) ||
                    c.destinationIP.lowercase(Locale.US).contains(q) ||
                    c.process.lowercase(Locale.US).contains(q) ||
                    c.chainPath.lowercase(Locale.US).contains(q) ||
                    c.ruleDisplay.lowercase(Locale.US).contains(q) ||
                    c.network.lowercase(Locale.US).contains(q)
            }
        }
        narrowed.sortedWith(
            compareByDescending<MihomoConnection> { it.totalBytes }
                .thenByDescending { it.totalSpeed }
                .thenByDescending { if (it.active) 1 else 0 }
        )
    }

    val activeBuckets = remember(
        breakdownTab,
        usageSearch,
        filteredConnections,
        monitor.byChainUsage,
        monitor.byAppUsage,
        monitor.byHostUsage,
        monitor.byRuleUsage
    ) {
        if (breakdownTab !in 0..3) {
            emptyList()
        } else if (usageSearch.isBlank()) {
            when (breakdownTab) {
                0 -> monitor.byChainUsage
                1 -> monitor.byAppUsage
                2 -> monitor.byHostUsage
                else -> monitor.byRuleUsage
            }
        } else {
            MihomoMonitor.buildUsageBucketsForTab(filteredConnections, breakdownTab)
        }
    }
    val totalBucketBytes = remember(activeBuckets) {
        activeBuckets.sumOf { it.totalBytes }.coerceAtLeast(1L)
    }
    val totalConnBytes = remember(filteredConnections) {
        filteredConnections.sumOf { it.totalBytes }.coerceAtLeast(1L)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!coreState.running) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.warning.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("VPN остановлен", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.warning)
                    Text(
                        "Показана статистика последней сессии. Запустите VPN для живого графика.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onStartVpn,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("▶ Пуск", fontSize = 11.sp, color = Color.White)
                }
            }
        }

        // График скорости в реальном времени (как Overview-график в MetaCubeXD)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Скорость трафика (60 сек)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "↓ ${MihomoMonitor.formatSpeed(monitor.downSpeed)}   ↑ ${MihomoMonitor.formatSpeed(monitor.upSpeed)}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "⏱ Сессия: ${MihomoMonitor.formatTimeWindow(windowSinceMs, nowMs)}",
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (paused) palette.warning.copy(alpha = 0.16f) else palette.editorBg)
                            .border(1.dp, if (paused) palette.warning else palette.border, RoundedCornerShape(6.dp))
                            .clickable { onTogglePaused() }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (paused) "▶ Live" else "⏸ Пауза",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (paused) palette.warning else palette.textPrimary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                onResetHistory()
                                copyHint = "История сессии сброшена"
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text("Сброс", fontSize = 10.sp, color = palette.textSecondary)
                    }
                }
            }

            LiveSpeedChart(
                samples = monitor.speedHistory,
                palette = palette
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(palette.primary))
                    Text("Скачивание (↓)", fontSize = 10.sp, color = palette.textSecondary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(palette.success))
                    Text("Отдача (↑)", fontSize = 10.sp, color = palette.textSecondary)
                }
            }
        }

        // Сетка 2x2 сводных KPI (MetaCubeXD Overview Cards)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            UsageKpiCard(
                title = "↓ Скачано всего",
                primary = MihomoMonitor.formatBytes(monitor.downloadTotal),
                secondary = "Сейчас: ${MihomoMonitor.formatSpeed(monitor.downSpeed)}",
                accent = palette.primary,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            UsageKpiCard(
                title = "↑ Отдано всего",
                primary = MihomoMonitor.formatBytes(monitor.uploadTotal),
                secondary = "Сейчас: ${MihomoMonitor.formatSpeed(monitor.upSpeed)}",
                accent = palette.success,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            UsageKpiCard(
                title = "Соединения",
                primary = "${monitor.activeConnections.size} акт. / ${monitor.closedConnections.size} закр.",
                secondary = "Сокетов protect(fd): ${coreState.protectedSockets}",
                accent = palette.textPrimary,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            UsageKpiCard(
                title = "Память ядра",
                primary = MihomoMonitor.formatBytes(monitor.memoryBytes),
                secondary = buildString {
                    append(if (coreState.byeDpiRunning) "ByeDPI ✓" else "ByeDPI —")
                    append(" · ")
                    append(if (coreState.pwdttRunning) "WDTT ✓" else "WDTT —")
                },
                accent = palette.warning,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        // Разбивка использования трафика по категориям + Все соединения
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Распределение трафика",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = "⏱ Период: ${MihomoMonitor.formatTimeWindow(windowSinceMs, nowMs)} · ${monitor.activeConnections.size} акт. + ${monitor.closedConnections.size} закр. (до 250)",
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf("Прокси", "Прилож.", "Домены", "Правила", "Все соед.").forEachIndexed { idx, title ->
                    val sel = breakdownTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) palette.primary else Color.Transparent)
                            .clickable { breakdownTab = idx },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            fontSize = 9.5.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (sel) palette.primaryContent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Быстрый фильтр по хосту, приложению, правилу или цепочке
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(
                        1.dp,
                        if (usageSearch.isNotBlank()) palette.primary else palette.border,
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (usageSearch.isEmpty()) {
                    Text(
                        "🔍 Фильтр: хост, IP, приложение, правило, цепочка...",
                        fontSize = 10.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = usageSearch,
                    onValueChange = { usageSearch = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 11.5.sp, color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = if (usageSearch.isNotEmpty()) 20.dp else 0.dp)
                )
                if (usageSearch.isNotEmpty()) {
                    Text(
                        text = "✕",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textMuted,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clickable { usageSearch = "" }
                            .padding(horizontal = 3.dp)
                    )
                }
            }

            if (copyHint.isNotEmpty()) {
                Text(copyHint, fontSize = 10.sp, color = palette.success)
            }

            if (breakdownTab in 0..3) {
                if (activeBuckets.isEmpty()) {
                    Text(
                        text = if (usageSearch.isNotBlank()) {
                            "По фильтру «${usageSearch.trim()}» совпадений нет."
                        } else {
                            "Данных по трафику пока нет. Как только пойдут соединения через VPN, статистика появится автоматически."
                        },
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    activeBuckets.take(35).forEach { bucket ->
                        val share = (bucket.totalBytes.toFloat() / totalBucketBytes.toFloat()).coerceIn(0f, 1f)
                        val pct = (share * 100f)
                        val accent = if (breakdownTab == 0) {
                            nodeAccentColor(bucket.key.substringAfterLast("→").trim(), palette, usageProxyColors)
                        } else {
                            palette.primary
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.divider, RoundedCornerShape(7.dp))
                                .clickable {
                                    onCopyText("Значение", bucket.key)
                                    copyHint = "Скопировано: ${bucket.key}"
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = bucket.key,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = String.format(Locale.US, "%s (%.0f%%)", MihomoMonitor.formatBytes(bucket.totalBytes), pct),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = accent
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(palette.surface)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(share.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(accent)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${bucket.subtitle} · соед: ${bucket.activeCount}/${bucket.totalCount}",
                                    fontSize = 10.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                val liveSpd = bucket.downSpeed + bucket.upSpeed
                                Text(
                                    text = if (liveSpd > 0L) {
                                        "⚡ ${MihomoMonitor.formatSpeed(liveSpd)}"
                                    } else {
                                        "↓${MihomoMonitor.formatBytes(bucket.download)} ↑${MihomoMonitor.formatBytes(bucket.upload)}"
                                    },
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (liveSpd > 0L) palette.success else palette.textSecondary
                                )
                            }
                        }
                    }
                }
            } else {
                // Вкладка «Все соединения» с наглядными шкалами доли трафика
                if (filteredConnections.isEmpty()) {
                    Text(
                        text = if (usageSearch.isNotBlank()) {
                            "По фильтру «${usageSearch.trim()}» соединений не найдено."
                        } else {
                            "Соединений пока нет."
                        },
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    filteredConnections.take(60).forEach { conn ->
                        val share = (conn.totalBytes.toFloat() / totalConnBytes.toFloat()).coerceIn(0f, 1f)
                        val pct = share * 100f
                        val accent = nodeAccentColor(conn.finalNode, palette, usageProxyColors)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(palette.editorBg)
                                .border(
                                    1.dp,
                                    if (conn.active) accent.copy(alpha = 0.55f) else palette.divider,
                                    RoundedCornerShape(7.dp)
                                )
                                .clickable {
                                    onCopyText("Хост", conn.displayHost)
                                    copyHint = "Скопировано: ${conn.displayHost}"
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = (if (conn.active) "● " else "○ ") + conn.displayTarget,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (conn.active) palette.textPrimary else palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = String.format(Locale.US, "%s (%.0f%%)", MihomoMonitor.formatBytes(conn.totalBytes), pct),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = accent
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(palette.surface)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(share.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(accent)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${conn.process.ifBlank { "Система" }} · ${conn.chainPath} · ${conn.ruleDisplay}",
                                    fontSize = 9.5.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "↓${MihomoMonitor.formatBytes(conn.download)} ↑${MihomoMonitor.formatBytes(conn.upload)} · ${MihomoMonitor.formatDuration(conn.startMs, if (conn.active) nowMs else conn.closedAtMs)}",
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeNiceSpeedCeiling(rawMaxBps: Long): Long {
    val kb = 1024L
    val mb = 1024L * 1024L
    val gb = 1024L * 1024L * 1024L
    val steps = longArrayOf(
        16L * kb, 30L * kb, 60L * kb, 120L * kb, 240L * kb, 480L * kb, 960L * kb,
        1536L * kb, 3L * mb, 6L * mb, 12L * mb, 24L * mb, 48L * mb, 96L * mb,
        150L * mb, 300L * mb, 600L * mb, 1200L * mb, 3L * gb
    )
    val safeMax = rawMaxBps.coerceAtLeast(16L * kb)
    return steps.firstOrNull { it >= safeMax } ?: ((safeMax / (3L * mb) + 1L) * (3L * mb))
}

@Composable
private fun LiveSpeedChart(
    samples: List<SpeedSample>,
    palette: MwPalette
) {
    val rawPeakBps = remember(samples) {
        samples.maxOfOrNull { maxOf(it.downBps, it.upBps) } ?: 0L
    }
    val ceilingBps = remember(rawPeakBps) { computeNiceSpeedCeiling(rawPeakBps) }
    val tick2Bps = (ceilingBps * 2L) / 3L
    val tick1Bps = ceilingBps / 3L

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(7.dp).background(palette.primary, CircleShape))
                    Text("↓ Вход", fontSize = 9.sp, color = palette.textSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(7.dp).background(palette.success, CircleShape))
                    Text("↑ Исход", fontSize = 9.sp, color = palette.textSecondary)
                }
            }
            Text(
                text = "Пик: ${MihomoMonitor.formatSpeed(rawPeakBps)} · Шкала: ${MihomoMonitor.formatSpeed(ceilingBps)}",
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(114.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(
                modifier = Modifier.width(56.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                listOf(
                    MihomoMonitor.formatSpeed(ceilingBps),
                    MihomoMonitor.formatSpeed(tick2Bps),
                    MihomoMonitor.formatSpeed(tick1Bps),
                    "0 B/s"
                ).forEach { lbl ->
                    Text(
                        text = lbl,
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(vertical = 4.dp)
            ) {
                val w = size.width
                val h = size.height
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                val gridColor = palette.divider.copy(alpha = 0.85f)

                // Горизонтальная сетка (100%, 67%, 33%, 0%)
                listOf(0f, 1f / 3f, 2f / 3f, 1f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (frac == 1f) 1.2f else 1f,
                        pathEffect = if (frac == 1f) null else dashEffect
                    )
                }

                // Вертикальная сетка времени (-60s, -45s, -30s, -15s, 0s)
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                    val x = w * frac
                    drawLine(
                        color = gridColor.copy(alpha = 0.55f),
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1f,
                        pathEffect = dashEffect
                    )
                }

                if (samples.size < 2) return@Canvas
                val maxPoints = 60
                val stepX = w / (maxPoints - 1).coerceAtLeast(1)
                val startOffset = (maxPoints - samples.size).coerceAtLeast(0)

                fun drawSeries(color: Color, selector: (SpeedSample) -> Long) {
                    val linePath = Path()
                    val fillPath = Path()
                    samples.forEachIndexed { idx, sample ->
                        val x = (startOffset + idx) * stepX
                        val ratio = (selector(sample).toFloat() / ceilingBps.toFloat()).coerceIn(0f, 1f)
                        val y = h - (ratio * h)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        if (idx == samples.lastIndex) {
                            fillPath.lineTo(x, h)
                            fillPath.close()
                        }
                    }
                    drawPath(fillPath, color = color.copy(alpha = 0.16f))
                    drawPath(linePath, color = color, style = Stroke(width = 2f * density, cap = StrokeCap.Round))
                }

                drawSeries(palette.primary) { it.downBps }
                drawSeries(palette.success) { it.upBps }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 62.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("-60с", fontSize = 8.5.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
            Text("-30с", fontSize = 8.5.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
            Text("0с", fontSize = 8.5.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
        }
    }
}

@Composable
private fun CompactMetricTile(
    label: String,
    value: String,
    accent: Color,
    palette: MwPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(palette.surface, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            color = palette.textMuted,
            maxLines = 1
        )
        Text(
            text = value,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UsageKpiCard(
    title: String,
    primary: String,
    secondary: String,
    accent: Color,
    palette: MwPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(palette.surface, RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            fontSize = 10.sp,
            color = palette.textMuted,
            maxLines = 1
        )
        Text(
            text = primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = secondary,
            fontSize = 10.sp,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
