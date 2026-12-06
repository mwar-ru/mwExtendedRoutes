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
import java.util.Locale

private fun nodeAccentColor(nodeName: String, palette: MwPalette): Color {
    val low = nodeName.lowercase(Locale.US)
    return when {
        low == "direct" -> palette.textSecondary
        low == "reject" || low.contains("reject") || low.contains("block") -> palette.danger
        low.contains("byedpi") || low.contains("pwdtt") -> palette.success
        else -> palette.primary
    }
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
                            text = "Источников: ${monitor.topologySources.size} · Маршрутов: ${monitor.topologyExits.size}" +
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
                            sources = monitor.topologySources,
                            exits = monitor.topologyExits.take(6),
                            links = monitor.topologyLinks,
                            modeLabel = coreState.routingMode.label,
                            selectedChain = selectedChainFilter,
                            palette = palette,
                            onSelectChain = { chain ->
                                selectedChainFilter = if (selectedChainFilter == chain) null else chain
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
                            val accent = nodeAccentColor(exit.finalNode, palette)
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
                val accent = nodeAccentColor(conn.finalNode, palette)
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

@Composable
private fun LiveTopologyCanvasCard(
    sources: List<TopologySourceNode>,
    exits: List<TopologyExitNode>,
    links: List<TopologyFlowLink>,
    modeLabel: String,
    selectedChain: String?,
    palette: MwPalette,
    onSelectChain: (String) -> Unit
) {
    val rowsCount = maxOf(sources.size, exits.size, 2)
    val graphHeightDp = (rowsCount * 36).coerceIn(112, 232).dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(graphHeightDp)
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        val maxLinkWeight = remember(links) {
            links.maxOfOrNull { it.speedBps.coerceAtLeast(1L) + it.activeCount * 4096L }?.coerceAtLeast(1L) ?: 1L
        }

        // Кривые Безье потоков: Приложения (слева) → Ядро mihomo (центр) → Выходные цепочки (справа)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val leftX = w * 0.34f
            val centerX = w * 0.50f
            val centerY = h * 0.50f
            val rightX = w * 0.66f

            fun slotY(index: Int, count: Int): Float {
                if (count <= 1) return h * 0.5f
                val pad = 16f
                val span = (h - pad * 2f).coerceAtLeast(1f)
                return pad + span * (index.toFloat() / (count - 1).toFloat())
            }

            // Линии от источников к центру mihomo
            sources.forEachIndexed { sIdx, src ->
                val y1 = slotY(sIdx, sources.size)
                val weight = ((src.downSpeed + src.upSpeed).coerceAtLeast(1L) + src.activeCount * 4096L).toFloat() / maxLinkWeight.toFloat()
                val strokePx = (1.6f + weight.coerceIn(0f, 1f) * 3.2f) * density
                val path = Path().apply {
                    moveTo(leftX, y1)
                    cubicTo(
                        leftX + (centerX - leftX) * 0.55f, y1,
                        centerX - (centerX - leftX) * 0.45f, centerY,
                        centerX, centerY
                    )
                }
                drawPath(
                    path = path,
                    color = palette.primary.copy(alpha = 0.42f),
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            // Линии от центра mihomo к выходным узлам/цепочкам
            exits.forEachIndexed { eIdx, exit ->
                val y2 = slotY(eIdx, exits.size)
                val accent = nodeAccentColor(exit.finalNode, palette)
                val weight = ((exit.downSpeed + exit.upSpeed).coerceAtLeast(1L) + exit.activeCount * 4096L).toFloat() / maxLinkWeight.toFloat()
                val isSel = selectedChain == null || selectedChain == exit.chainPath
                val strokePx = (1.8f + weight.coerceIn(0f, 1f) * 3.6f) * density
                val path = Path().apply {
                    moveTo(centerX, centerY)
                    cubicTo(
                        centerX + (rightX - centerX) * 0.45f, centerY,
                        rightX - (rightX - centerX) * 0.55f, y2,
                        rightX, y2
                    )
                }
                drawPath(
                    path = path,
                    color = accent.copy(alpha = if (isSel) 0.72f else 0.18f),
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }

        // Три колонки поверх Canvas: Источники | Ядро mihomo | Выходы
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(0.35f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                sources.forEach { src ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surface.copy(alpha = 0.94f))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = shortProcessLabel(src.label),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${src.activeCount} · ${MihomoMonitor.formatSpeed(src.downSpeed + src.upSpeed)}",
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(0.30f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.primarySoftBg)
                        .border(1.5.dp, palette.primary, RoundedCornerShape(9.dp))
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "mihomo",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.primary
                    )
                    Text(
                        text = modeLabel,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.35f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                exits.forEach { exit ->
                    val accent = nodeAccentColor(exit.finalNode, palette)
                    val isSelected = selectedChain == exit.chainPath
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) accent.copy(alpha = 0.2f) else palette.surface.copy(alpha = 0.94f))
                            .border(if (isSelected) 1.5.dp else 1.dp, accent, RoundedCornerShape(6.dp))
                            .clickable { onSelectChain(exit.chainPath) }
                            .padding(horizontal = 5.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = exit.finalNode,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${exit.activeCount} · ${MihomoMonitor.formatSpeed(exit.downSpeed + exit.upSpeed)}",
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                        nodeAccentColor(bucket.key.substringAfterLast("→").trim(), palette)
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

@Composable
private fun LiveSpeedChart(
    samples: List<SpeedSample>,
    palette: MwPalette
) {
    val peakBps = remember(samples) {
        samples.maxOfOrNull { maxOf(it.downBps, it.upBps) }?.coerceAtLeast(16L * 1024L) ?: (64L * 1024L)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

            // Горизонтальная сетка (25%, 50%, 75%)
            listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                val y = h * frac
                drawLine(
                    color = palette.divider,
                    start = Offset(0f, y),
                    end = Offset(w, y),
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
                    val ratio = (selector(sample).toFloat() / peakBps.toFloat()).coerceIn(0f, 1f)
                    val y = h - (ratio * (h - 6f)) - 2f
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

        Text(
            text = "Пик: ${MihomoMonitor.formatSpeed(peakBps)}",
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.textMuted,
            modifier = Modifier.align(Alignment.TopEnd)
        )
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
