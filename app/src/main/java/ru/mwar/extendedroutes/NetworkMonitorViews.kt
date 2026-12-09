package ru.mwar.extendedroutes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.MihomoConnection
import ru.mwar.extendedroutes.data.MihomoMonitor
import ru.mwar.extendedroutes.data.MihomoMonitorState
import ru.mwar.extendedroutes.data.SpeedSample
import ru.mwar.extendedroutes.data.TopologyExitNode
import ru.mwar.extendedroutes.data.TopologyFlowLink
import ru.mwar.extendedroutes.data.TopologySourceNode
import ru.mwar.extendedroutes.data.UsageBucket
import ru.mwar.extendedroutes.ui.ProxyColorPalette
import java.util.Locale

private fun nodeAccentColor(
    nodeName: String,
    palette: MwPalette,
    proxyColors: Map<String, Color> = emptyMap()
): Color {
    return ProxyColorPalette.colorFor(nodeName, proxyColors, palette.isDark)
}

private fun shortProcessLabel(proc: String): String {
    if (proc.isBlank()) return "Система / DNS"
    if (!proc.contains('.')) return proc
    val parts = proc.split('.')
    return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else proc
}

@Composable
internal fun NetworkTopologyView(
    palette: MwPalette,
    coreState: CoreUiState,
    monitor: MihomoMonitorState,
    listState: LazyListState,
    paused: Boolean,
    graphExpanded: Boolean,
    onTogglePaused: () -> Unit,
    onToggleGraphExpanded: () -> Unit,
    onStartVpn: () -> Unit,
    onCloseConnection: (String) -> Unit,
    onCloseAllConnections: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showClosed by remember { mutableStateOf(false) }
    // 0: Скорость, 1: Трафик, 2: Новые
    var sortMode by remember { mutableIntStateOf(0) }
    var selectedChainFilter by remember { mutableStateOf<String?>(null) }
    var expandedConnId by remember { mutableStateOf<String?>(null) }
    var actionHint by remember { mutableStateOf("") }
    val proxyColors = LocalProxyColors.current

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
                            text = "Прокси: ${monitor.topologyExits.size} · Активных соед.: ${monitor.activeConnections.size}" +
                                if (paused) " · ПАУЗА" else " · Live 1с",
                            fontSize = 10.sp,
                            color = if (paused) palette.warning else palette.textMuted
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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

                if (graphExpanded) {
                    if (monitor.topologyExits.isEmpty()) {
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
                                    "Нет активных соединений — откройте любой сайт или приложение"
                                } else {
                                    "Топология появится после запуска VPN"
                                },
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        }
                    } else {
                        LiveTopologyCanvasCard(
                            activeConnections = monitor.activeConnections,
                            exits = monitor.topologyExits,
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
                            val accent = nodeAccentColor(exit.finalNode, palette, proxyColors)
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
                                    Text(
                                        text = exit.chainPath,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1
                                    )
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
                                    color = palette.textSecondary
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
                                color = palette.primary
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
}

private data class TopologyRightItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val filterQuery: String,
    val activeCount: Int,
    val speedBps: Long,
    val totalBytes: Long
)

private data class TopologyDirectLink(
    val leftIdx: Int,
    val rightIdx: Int,
    val activeCount: Int,
    val speedBps: Long
)

@Composable
private fun LiveTopologyCanvasCard(
    activeConnections: List<MihomoConnection>,
    exits: List<TopologyExitNode>,
    selectedChain: String?,
    currentSearch: String,
    palette: MwPalette,
    onSelectChain: (String) -> Unit,
    onSelectTargetFilter: (String) -> Unit
) {
    // 0: Адреса (хост + приложение), 1: Приложения (пакет + домены)
    var rightMode by remember { mutableIntStateOf(0) }
    var showAllTargets by remember { mutableStateOf(false) }

    val (rightItems, totalRightCount, directLinks) = remember(activeConnections, exits, rightMode, showAllTargets, selectedChain) {
        val exitIdxByChain = exits.mapIndexed { idx, node -> node.chainPath to idx }.toMap()
        val connsForGraph = if (selectedChain != null) {
            activeConnections.filter { it.chainPath == selectedChain }
        } else {
            activeConnections
        }
        val grouped = if (rightMode == 0) {
            connsForGraph.groupBy { it.displayHost }.map { (host, list) ->
                val procs = list.map { it.process }.filter { it.isNotBlank() }.distinct()
                val procText = when {
                    procs.isEmpty() -> "Система"
                    procs.size == 1 -> shortProcessLabel(procs.first())
                    else -> "${shortProcessLabel(procs.first())} +${procs.size - 1}"
                }
                val speed = list.sumOf { it.totalSpeed }
                TopologyRightItem(
                    key = "h:$host",
                    title = host,
                    subtitle = "$procText · ${list.size}" + if (speed > 0L) " · ${MihomoMonitor.formatSpeed(speed)}" else "",
                    filterQuery = host,
                    activeCount = list.size,
                    speedBps = speed,
                    totalBytes = list.sumOf { it.totalBytes }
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
                val speed = list.sumOf { it.totalSpeed }
                TopologyRightItem(
                    key = "p:$proc",
                    title = shortProcessLabel(proc),
                    subtitle = "$hostsPreview · ${list.size}" + if (speed > 0L) " · ${MihomoMonitor.formatSpeed(speed)}" else "",
                    filterQuery = if (proc == "Система / DNS") "" else proc,
                    activeCount = list.size,
                    speedBps = speed,
                    totalBytes = list.sumOf { it.totalBytes }
                ) to list
            }
        }.sortedWith(
            compareByDescending<Pair<TopologyRightItem, List<MihomoConnection>>> { it.first.speedBps }
                .thenByDescending { it.first.activeCount }
                .thenByDescending { it.first.totalBytes }
        )

        val maxVisible = if (showAllTargets) grouped.size.coerceAtLeast(1) else 10
        val visiblePairs = grouped.take(maxVisible)
        val items = visiblePairs.map { it.first }

        val linksList = mutableListOf<TopologyDirectLink>()
        visiblePairs.forEachIndexed { rIdx, (_, connList) ->
            connList.groupBy { it.chainPath }.forEach { (chainPath, sub) ->
                val lIdx = exitIdxByChain[chainPath]
                if (lIdx != null) {
                    linksList.add(
                        TopologyDirectLink(
                            leftIdx = lIdx,
                            rightIdx = rIdx,
                            activeCount = sub.size,
                            speedBps = sub.sumOf { it.totalSpeed }
                        )
                    )
                }
            }
        }
        Triple(items, grouped.size, linksList)
    }

    val maxLinkWeight = remember(directLinks) {
        directLinks.maxOfOrNull { it.speedBps.coerceAtLeast(1L) + it.activeCount * 4096L }?.coerceAtLeast(1L) ?: 1L
    }

    var boxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val leftCoords = remember(exits.size) { mutableStateMapOf<Int, LayoutCoordinates>() }
    val rightCoords = remember(rightItems.size, rightMode) { mutableStateMapOf<Int, LayoutCoordinates>() }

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
                text = "Прокси (${exits.size}) →",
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

        val topoProxyColors = LocalProxyColors.current

        // Авто-расширяемый контейнер схемы (без фиксированной высоты — ничего не обрезается)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { boxCoords = it }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val fallbackLeftX = w * 0.40f
                val fallbackRightX = w * 0.56f
                val parent = boxCoords?.takeIf { it.isAttached }

                fun fallbackY(index: Int, count: Int): Float {
                    if (count <= 1) return h * 0.5f
                    val pad = 18f
                    val span = (h - pad * 2f).coerceAtLeast(1f)
                    return pad + span * (index.toFloat() / (count - 1).toFloat())
                }

                directLinks.forEach { link ->
                    val exit = exits.getOrNull(link.leftIdx) ?: return@forEach
                    val accent = nodeAccentColor(exit.finalNode, palette, topoProxyColors)
                    val isHighlighted = selectedChain == null || selectedChain == exit.chainPath
                    val lChild = leftCoords[link.leftIdx]?.takeIf { it.isAttached }
                    val rChild = rightCoords[link.rightIdx]?.takeIf { it.isAttached }
                    val start = if (parent != null && lChild != null) {
                        parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                    } else {
                        Offset(fallbackLeftX, fallbackY(link.leftIdx, exits.size))
                    }
                    val end = if (parent != null && rChild != null) {
                        parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                    } else {
                        Offset(fallbackRightX, fallbackY(link.rightIdx, rightItems.size))
                    }
                    val weight = (link.speedBps.coerceAtLeast(1L) + link.activeCount * 4096L).toFloat() / maxLinkWeight.toFloat()
                    val strokePx = (1.5f + weight.coerceIn(0f, 1f) * 3.0f) * density
                    val dx = (end.x - start.x).coerceAtLeast(12f)
                    val path = Path().apply {
                        moveTo(start.x, start.y)
                        cubicTo(
                            start.x + dx * 0.48f, start.y,
                            end.x - dx * 0.48f, end.y,
                            end.x, end.y
                        )
                    }
                    drawPath(
                        path = path,
                        color = accent.copy(alpha = if (isHighlighted) 0.72f else 0.16f),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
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
                    exits.forEachIndexed { idx, exit ->
                        val accent = nodeAccentColor(exit.finalNode, palette, topoProxyColors)
                        val isSelected = selectedChain == exit.chainPath
                        val hasChainArrow = exit.chainPath.contains("→")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    leftCoords[idx] = coords
                                }
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSelected) accent.copy(alpha = 0.22f) else palette.surface.copy(alpha = 0.95f))
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected || selectedChain == null) accent else palette.border.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable { onSelectChain(exit.chainPath) }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (hasChainArrow) exit.chainPath else exit.finalNode,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${exit.activeCount} соед. · ${MihomoMonitor.formatSpeed(exit.downSpeed + exit.upSpeed)}",
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                        rightItems.forEachIndexed { idx, item ->
                            val isFiltered = item.filterQuery.isNotBlank() &&
                                currentSearch.equals(item.filterQuery, ignoreCase = true)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coords ->
                                        rightCoords[idx] = coords
                                    }
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isFiltered) palette.primarySoftBg else palette.surface.copy(alpha = 0.95f))
                                    .border(
                                        width = if (isFiltered) 1.5.dp else 1.dp,
                                        color = if (isFiltered) palette.primary else palette.border,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable(enabled = item.filterQuery.isNotBlank()) {
                                        onSelectTargetFilter(item.filterQuery)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = if (rightMode == 0) FontFamily.Monospace else FontFamily.Default,
                                    color = if (isFiltered) palette.primary else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.subtitle,
                                    fontSize = 8.sp,
                                    fontFamily = FontFamily.Monospace,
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
    // 0: Прокси/Цепочки, 1: Приложения, 2: Домены, 3: Правила
    var breakdownTab by remember { mutableIntStateOf(0) }
    var copyHint by remember { mutableStateOf("") }
    val usageProxyColors = LocalProxyColors.current

    val activeBuckets = when (breakdownTab) {
        0 -> monitor.byChainUsage
        1 -> monitor.byAppUsage
        2 -> monitor.byHostUsage
        else -> monitor.byRuleUsage
    }
    val totalBucketBytes = remember(activeBuckets) {
        activeBuckets.sumOf { it.totalBytes }.coerceAtLeast(1L)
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
                        color = palette.primary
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
                    append(if (coreState.pwdttRunning) "PWDTT ✓" else "PWDTT —")
                },
                accent = palette.warning,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        // Разбивка использования трафика по категориям
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Распределение трафика",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf("Прокси", "Приложения", "Домены", "Правила").forEachIndexed { idx, title ->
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
                            fontSize = 10.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (sel) palette.primaryContent else palette.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            if (copyHint.isNotEmpty()) {
                Text(copyHint, fontSize = 10.sp, color = palette.success)
            }

            if (activeBuckets.isEmpty()) {
                Text(
                    text = "Данных по трафику пока нет. Как только пойдут соединения через VPN, статистика появится автоматически.",
                    fontSize = 11.sp,
                    color = palette.textMuted,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                activeBuckets.take(30).forEach { bucket ->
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
