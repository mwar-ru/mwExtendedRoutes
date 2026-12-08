package ru.mwar.extendedroutes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.ProxyGroupYamlEntry
import ru.mwar.extendedroutes.service.ByeDpiPreset
import ru.mwar.extendedroutes.service.ByeDpiResultSort
import ru.mwar.extendedroutes.service.ByeDpiSettings
import ru.mwar.extendedroutes.service.ByeDpiSniSummaryItem
import ru.mwar.extendedroutes.service.ByeDpiStrategyGroupResult
import ru.mwar.extendedroutes.service.ByeDpiStrategyTestResult
import ru.mwar.extendedroutes.service.ByeDpiTestScope
import ru.mwar.extendedroutes.service.ByeDpiTestSniMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal data class DashboardByeDpiUiState(
    val byeDpiEnabled: Boolean,
    val byeDpiArgs: String,
    val byeDpiSavedArgs: String,
    val byeDpiSni: String,
    val byeDpiHint: String,
    val byeDpiBlockExpanded: Boolean,
    val byeDpiStrategiesExpanded: Boolean,
    val byeDpiSniExpanded: Boolean,
    val byeDpiTesterExpanded: Boolean,
    val byeDpiTestSitesExpanded: Boolean,
    val byeDpiTestResultsExpanded: Boolean,
    val byeDpiArgsExpanded: Boolean,
    val byeDpiRoutingExpanded: Boolean,
    val customPresets: List<ByeDpiPreset>,
    val syncedPresets: List<ByeDpiPreset>,
    val recentPresets: List<ByeDpiPreset>,
    val favoritePresetKeys: Set<String>,
    val sniList: List<String>,
    val favoriteSniSet: Set<String>,
    val disabledSniSet: Set<String>,
    val sniTestStatsMap: Map<String, ByeDpiSniSummaryItem>,
    val newSniInput: String,
    val testSites: List<String>,
    val newTestSiteInput: String,
    val allStrategyCount: Int,
    val favoriteStrategyCount: Int,
    val enabledSniCount: Int,
    val plannedRunsCount: Int,
    val testerRunning: Boolean,
    val testerSpeedPhase: Boolean,
    val testerSpeedTestingKey: String?,
    val testerScope: ByeDpiTestScope,
    val testerSniMode: ByeDpiTestSniMode,
    val testerSpeedTestEnabled: Boolean,
    val testerSpeedTestTopN: Int,
    val testerResultTab: Int,
    val testerResultSort: ByeDpiResultSort,
    val testerRequiredSites: Set<String>,
    val testerProgressDone: Int,
    val testerProgressTotal: Int,
    val testerCurrentLabel: String,
    val testerGroupedResults: List<ByeDpiStrategyGroupResult>,
    val testerSniSummaries: List<ByeDpiSniSummaryItem>,
    val testerSavedAtMs: Long,
    val testerExpandedKey: String?,
    val testerSelectedSniByStrategy: Map<String, String>,
    val syncingGithub: Boolean,
    val byeDpiDelayMs: Int?,
    val isPingingByeDpi: Boolean,
    val detailedProxyGroups: List<ProxyGroupYamlEntry>,
    val rulesYaml: String
)

internal class DashboardByeDpiActions(
    val onToggleBlockExpanded: (Boolean) -> Unit,
    val onToggleStrategiesExpanded: (Boolean) -> Unit,
    val onToggleSniExpanded: (Boolean) -> Unit,
    val onToggleTesterExpanded: (Boolean) -> Unit,
    val onToggleTestSitesExpanded: (Boolean) -> Unit,
    val onToggleTestResultsExpanded: (Boolean) -> Unit,
    val onToggleArgsExpanded: (Boolean) -> Unit,
    val onToggleRoutingExpanded: (Boolean) -> Unit,
    val onArgsChange: (String) -> Unit,
    val onApplySettings: (enabled: Boolean, args: String, sni: String, message: String) -> Unit,
    val onSelectPreset: (ByeDpiPreset) -> Unit,
    val onToggleFavoritePreset: (resolvedArgs: String) -> Unit,
    val onDeleteCustomPreset: (title: String) -> Unit,
    val onNewSniInputChange: (String) -> Unit,
    val onAddCustomSni: (String) -> Unit,
    val onResetDefaultSniList: () -> Unit,
    val onInjectDashN: () -> Unit,
    val onToggleSniEnabled: (String) -> Unit,
    val onToggleFavoriteSni: (String) -> Unit,
    val onDeleteCustomSni: (domain: String, wasSelected: Boolean) -> Unit,
    val onNewTestSiteInputChange: (String) -> Unit,
    val onAddTestSite: (String) -> Unit,
    val onRemoveTestSite: (String) -> Unit,
    val onResetTestSites: () -> Unit,
    val onChangeScope: (ByeDpiTestScope) -> Unit,
    val onChangeSniMode: (ByeDpiTestSniMode) -> Unit,
    val onToggleSpeedTestEnabled: (Boolean) -> Unit,
    val onChangeSpeedTestTopN: (Int) -> Unit,
    val onChangeResultTab: (Int) -> Unit,
    val onChangeResultSort: (ByeDpiResultSort) -> Unit,
    val onToggleRequiredSite: (String) -> Unit,
    val onClearRequiredSites: () -> Unit,
    val onToggleExpandedResultKey: (String) -> Unit,
    val onSelectSniForStrategy: (strategyKey: String, sni: String) -> Unit,
    val onRunSingleSpeedTest: (ByeDpiStrategyGroupResult, ByeDpiStrategyTestResult) -> Unit,
    val onStartTest: () -> Unit,
    val onStopTest: () -> Unit,
    val onClearTestResults: () -> Unit,
    val onApplyStrategyRun: (groupTitle: String, resolvedArgs: String, targetSni: String, message: String) -> Unit,
    val onPingByeDpi: () -> Unit,
    val onOpenSavePresetDialog: () -> Unit,
    val onTriggerGithubSync: () -> Unit,
    val onToggleGroup: (String, Boolean) -> Unit,
    val onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    val onCreateGroupForByeDpi: () -> Unit,
    val onMutateRulesYaml: (String, String) -> Unit
)

internal fun sortSniDomainsByTestsOrAlphabet(
    domains: List<String>,
    statsMap: Map<String, ByeDpiSniSummaryItem>
): List<String> {
    if (statsMap.isEmpty()) {
        return domains.sortedBy { it.lowercase() }
    }
    return domains.sortedWith { a, b ->
        val sa = statsMap[a.lowercase()]
        val sb = statsMap[b.lowercase()]
        when {
            sa != null && sb != null -> {
                val c1 = sb.avgScorePercent.compareTo(sa.avgScorePercent)
                if (c1 != 0) c1
                else {
                    val c2 = sb.bestScorePercent.compareTo(sa.bestScorePercent)
                    if (c2 != 0) c2
                    else {
                        val la = if (sa.avgLatencyMs <= 0L) Long.MAX_VALUE else sa.avgLatencyMs
                        val lb = if (sb.avgLatencyMs <= 0L) Long.MAX_VALUE else sb.avgLatencyMs
                        val c3 = la.compareTo(lb)
                        if (c3 != 0) c3 else a.lowercase().compareTo(b.lowercase())
                    }
                }
            }
            sa != null -> -1
            sb != null -> 1
            else -> a.lowercase().compareTo(b.lowercase())
        }
    }
}

@Composable
internal fun DashboardByeDpiConnectionCard(
    state: CoreUiState,
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val activeByeDpiPresetTitle = remember(ui.byeDpiSavedArgs, ui.byeDpiSni, ui.customPresets, ui.syncedPresets) {
        val normSaved = normalizeByeDpiArgs(ui.byeDpiSavedArgs)
        val allPresets = ui.customPresets + ui.syncedPresets + ByeDpiSettings.PRESETS
        allPresets.firstOrNull { p ->
            normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, ui.byeDpiSni, false)) == normSaved ||
                ByeDpiSettings.normalizeStrategyTemplate(p.args) == ByeDpiSettings.normalizeStrategyTemplate(ui.byeDpiSavedArgs)
        }?.title ?: "Своя стратегия"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(
                1.dp,
                if (ui.byeDpiBlockExpanded) palette.primary.copy(alpha = 0.7f) else palette.border.copy(alpha = 0.7f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Заголовок карточки ByeDPI с превью активной стратегии, SNI и статуса
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleBlockExpanded(!ui.byeDpiBlockExpanded) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "ByeDPI",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ui.byeDpiEnabled) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                    Text(
                        text = "DPI :10809",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (state.byeDpiRunning) palette.success else palette.primary,
                        modifier = Modifier
                            .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    if (ui.byeDpiEnabled) {
                        val delayMs = ui.byeDpiDelayMs
                        val badgeText = when {
                            ui.isPingingByeDpi -> "…"
                            delayMs == null -> "⚡"
                            delayMs < 0 -> "✕"
                            else -> "${delayMs}ms"
                        }
                        val badgeColor = when {
                            ui.isPingingByeDpi -> palette.primary
                            delayMs == null -> palette.textMuted
                            delayMs < 0 -> palette.danger
                            delayMs < 180 -> palette.success
                            delayMs < 450 -> palette.warning
                            else -> palette.danger
                        }
                        Text(
                            text = badgeText,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.surface)
                                .border(0.75.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                .clickable { actions.onPingByeDpi() }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = if (ui.byeDpiBlockExpanded) "▴" else "▾",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
                Text(
                    text = buildString {
                        append(
                            when {
                                state.byeDpiRunning -> "Активен"
                                !ui.byeDpiEnabled -> "Выкл"
                                else -> state.byeDpiStatus
                            }
                        )
                        append(" · $activeByeDpiPresetTitle · SNI: ${ui.byeDpiSni}")
                    },
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (state.byeDpiRunning) palette.success else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (ui.byeDpiBlockExpanded) palette.primarySoftBg else palette.surface)
                    .border(1.dp, if (ui.byeDpiBlockExpanded) palette.primary else palette.border, RoundedCornerShape(6.dp))
                    .clickable { actions.onToggleBlockExpanded(!ui.byeDpiBlockExpanded) },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", fontSize = 13.sp, color = palette.primary)
            }
            Switch(
                checked = ui.byeDpiEnabled,
                onCheckedChange = { enabled ->
                    actions.onApplySettings(
                        enabled,
                        ui.byeDpiSavedArgs,
                        ui.byeDpiSni,
                        if (enabled) "ByeDPI включён" else "ByeDPI отключён"
                    )
                }
            )
        }

        if (ui.byeDpiBlockExpanded) {
            HorizontalDivider(color = palette.divider)

            if (ui.byeDpiHint.isNotEmpty()) {
                Text(ui.byeDpiHint, fontSize = 11.sp, color = palette.primarySoftText)
            }

            ByeDpiStrategiesSection(
                palette = palette,
                ui = ui,
                activePresetTitle = activeByeDpiPresetTitle,
                actions = actions
            )

            ByeDpiSniSection(
                palette = palette,
                ui = ui,
                actions = actions
            )

            ByeDpiUnifiedTesterSection(
                palette = palette,
                ui = ui,
                actions = actions
            )

            ByeDpiManualArgsSection(
                palette = palette,
                ui = ui,
                actions = actions
            )

            ByeDpiRoutingSection(
                palette = palette,
                ui = ui,
                actions = actions
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiStrategiesSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    activePresetTitle: String,
    actions: DashboardByeDpiActions
) {
    val totalPresetsList = remember(ui.customPresets, ui.syncedPresets) {
        (ui.customPresets + ByeDpiSettings.PRESETS + ui.syncedPresets)
            .distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
    }
    val customPresetTitles = remember(ui.customPresets) { ui.customPresets.map { it.title }.toSet() }
    var strategyFilterTab by remember { mutableIntStateOf(0) }
    var strategySearchQuery by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleStrategiesExpanded(!ui.byeDpiStrategiesExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "Список стратегий (${totalPresetsList.size})",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                if (!ui.byeDpiStrategiesExpanded) {
                    Text(
                        text = "Активна: $activePresetTitle · ★ Избранных: ${ui.favoriteStrategyCount} · Своих: ${ui.customPresets.size}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiStrategiesExpanded) "Свернуть ▴" else "Развернуть ▾",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primary
            )
        }

        if (ui.byeDpiStrategiesExpanded) {
            HorizontalDivider(color = palette.divider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !ui.syncingGithub,
                    onClick = actions.onTriggerGithubSync,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(30.dp)
                ) {
                    Text(
                        text = if (ui.syncingGithub) "Синхр..." else "↻ С GitHub",
                        fontSize = 10.sp,
                        color = palette.textPrimary,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    enabled = ui.byeDpiArgs.isNotBlank(),
                    onClick = actions.onOpenSavePresetDialog,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(30.dp)
                ) {
                    Text("+ Сохранить текущую", fontSize = 10.sp, color = palette.primary, maxLines = 1)
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(
                    0 to "Все (${totalPresetsList.size})",
                    1 to "★ Избранные (${ui.favoriteStrategyCount})",
                    2 to "Недавние (${ui.recentPresets.size})",
                    3 to "Свои (${ui.customPresets.size})"
                ).forEach { (tabIdx, label) ->
                    val active = strategyFilterTab == tabIdx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { strategyFilterTab = tabIdx }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary
                        )
                    }
                }
            }

            OutlinedTextField(
                value = strategySearchQuery,
                onValueChange = { strategySearchQuery = it },
                singleLine = true,
                placeholder = { Text("Поиск стратегии по названию или аргументам...", fontSize = 10.sp) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )

            val visiblePresets = remember(strategyFilterTab, strategySearchQuery, totalPresetsList, ui.recentPresets, ui.customPresets, ui.favoritePresetKeys, ui.byeDpiSni) {
                val base = when (strategyFilterTab) {
                    1 -> totalPresetsList.filter { p ->
                        val k = ByeDpiSettings.normalizeStrategyTemplate(p.args)
                        val r = normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, ui.byeDpiSni, false))
                        k in ui.favoritePresetKeys || r in ui.favoritePresetKeys || ByeDpiSettings.normalizeStrategyTemplate(r) in ui.favoritePresetKeys
                    }
                    2 -> ui.recentPresets
                    3 -> ui.customPresets
                    else -> totalPresetsList
                }
                val q = strategySearchQuery.trim()
                if (q.isEmpty()) base
                else base.filter { it.title.contains(q, ignoreCase = true) || it.args.contains(q, ignoreCase = true) || it.description.contains(q, ignoreCase = true) }
            }

            if (visiblePresets.isEmpty()) {
                Text("Стратегии по фильтру не найдены.", fontSize = 11.sp, color = palette.textMuted)
            } else {
                val normCurrent = normalizeByeDpiArgs(ui.byeDpiSavedArgs)
                val normCurrentTpl = ByeDpiSettings.normalizeStrategyTemplate(ui.byeDpiSavedArgs)
                visiblePresets.forEach { preset ->
                    val resolved = ByeDpiSettings.applySniToArgs(preset.args, ui.byeDpiSni, false)
                    val tplKey = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
                    val isSelected = normalizeByeDpiArgs(resolved) == normCurrent || tplKey == normCurrentTpl
                    val isFav = tplKey in ui.favoritePresetKeys ||
                        normalizeByeDpiArgs(resolved) in ui.favoritePresetKeys ||
                        ByeDpiSettings.normalizeStrategyTemplate(resolved) in ui.favoritePresetKeys
                    val isCustom = preset.title in customPresetTitles
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                            .border(1.dp, if (isSelected) palette.primary else palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                            .clickable { actions.onSelectPreset(preset) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = if (isSelected) "✓ ${preset.title}" else preset.title,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isSelected) palette.primary else palette.textPrimary
                            )
                            Text(
                                text = preset.args,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (isFav) "★" else "☆",
                            fontSize = 15.sp,
                            color = if (isFav) palette.warning else palette.textMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .clickable { actions.onToggleFavoritePreset(tplKey) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                        if (isCustom) {
                            Text(
                                text = "✕",
                                fontSize = 12.sp,
                                color = palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { actions.onDeleteCustomPreset(preset.title) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ByeDpiSniSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val sortedSniList = remember(ui.sniList, ui.favoriteSniSet, ui.disabledSniSet, ui.sniTestStatsMap) {
        val fav = sortSniDomainsByTestsOrAlphabet(
            ui.sniList.filter { it.lowercase() in ui.favoriteSniSet },
            ui.sniTestStatsMap
        )
        val enabledRest = sortSniDomainsByTestsOrAlphabet(
            ui.sniList.filter { it.lowercase() !in ui.favoriteSniSet && it.lowercase() !in ui.disabledSniSet },
            ui.sniTestStatsMap
        )
        val disabledRest = sortSniDomainsByTestsOrAlphabet(
            ui.sniList.filter { it.lowercase() !in ui.favoriteSniSet && it.lowercase() in ui.disabledSniSet },
            ui.sniTestStatsMap
        )
        fav + enabledRest + disabledRest
    }
    val bestTestedSni = remember(ui.sniTestStatsMap) {
        ui.sniTestStatsMap.values
            .filter { it.avgScorePercent > 0 }
            .maxWithOrNull(
                compareBy<ByeDpiSniSummaryItem> { it.avgScorePercent }
                    .thenBy { it.bestScorePercent }
                    .thenByDescending { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs }
            )
    }
    val currentUsesSni = remember(ui.byeDpiArgs) { ByeDpiSettings.usesFakeSni(ui.byeDpiArgs) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleSniExpanded(!ui.byeDpiSniExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "Список Fake SNI (${ui.enabledSniCount}/${ui.sniList.size} вкл)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                if (!ui.byeDpiSniExpanded) {
                    Text(
                        text = buildString {
                            append("Выбран: ${ui.byeDpiSni}")
                            if (bestTestedSni != null) {
                                append(" · Лучший: ${bestTestedSni.sni} (${bestTestedSni.avgScorePercent}%)")
                            }
                        },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiSniExpanded) "Свернуть ▴" else "Развернуть ▾",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primary
            )
        }

        if (ui.byeDpiSniExpanded) {
            HorizontalDivider(color = palette.divider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ui.newSniInput,
                    onValueChange = actions.onNewSniInputChange,
                    singleLine = true,
                    placeholder = { Text("Добавить домен SNI (напр. max.ru)", fontSize = 10.sp) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = ui.newSniInput.trim().contains("."),
                    onClick = { actions.onAddCustomSni(ui.newSniInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text("+", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.primaryContent)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = actions.onResetDefaultSniList,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Сбросить список", fontSize = 10.sp, color = palette.textPrimary)
                }
                if (!currentUsesSni) {
                    OutlinedButton(
                        onClick = actions.onInjectDashN,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("+ Вставить -n ${ui.byeDpiSni}", fontSize = 10.sp, color = palette.primary)
                    }
                }
            }

            val defaultSnisLower = remember { ByeDpiSettings.DEFAULT_SNI_LIST.map { it.lowercase() }.toSet() }
            sortedSniList.forEach { domain ->
                val lower = domain.lowercase()
                val isSelected = domain.equals(ui.byeDpiSni, ignoreCase = true)
                val isEnabled = lower !in ui.disabledSniSet
                val isFav = lower in ui.favoriteSniSet
                val stat = ui.sniTestStatsMap[lower]
                val isCustomSni = lower !in defaultSnisLower
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                        .border(1.dp, if (isSelected) palette.primary else palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .clickable {
                            if (!isSelected) {
                                actions.onApplySettings(ui.byeDpiEnabled, ui.byeDpiArgs, domain, "Выбран SNI: $domain")
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isSelected) "✓ $domain" else domain,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                isSelected -> palette.primary
                                isEnabled -> palette.textPrimary
                                else -> palette.textMuted
                            }
                        )
                        if (stat != null && stat.runsCount > 0) {
                            val spStr = if (stat.avgSpeedMbps > 0.0) " · ${String.format(Locale.US, "%.1f", stat.avgSpeedMbps)} Мбит/с" else ""
                            Text(
                                text = "Тест: ${stat.avgScorePercent}% (макс ${stat.bestScorePercent}%) · ${stat.avgLatencyMs} мс$spStr",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (stat.avgScorePercent >= 60) palette.success else palette.textMuted
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (isEnabled) palette.success.copy(alpha = 0.14f) else palette.surface)
                            .border(1.dp, if (isEnabled) palette.success.copy(alpha = 0.5f) else palette.border, RoundedCornerShape(5.dp))
                            .clickable { actions.onToggleSniEnabled(domain) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isEnabled) "Вкл" else "Выкл",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isEnabled) palette.success else palette.textMuted
                        )
                    }
                    Text(
                        text = if (isFav) "★" else "☆",
                        fontSize = 14.sp,
                        color = if (isFav) palette.warning else palette.textMuted,
                        modifier = Modifier
                            .clickable { actions.onToggleFavoriteSni(domain) }
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    )
                    if (isCustomSni) {
                        Text(
                            text = "✕",
                            fontSize = 11.sp,
                            color = palette.danger,
                            modifier = Modifier
                                .clickable { actions.onDeleteCustomSni(domain, isSelected) }
                                .padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiUnifiedTesterSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val isAnyTesterBusy = ui.testerRunning || ui.testerSpeedTestingKey != null
    val bestSavedGroup = ui.testerGroupedResults.firstOrNull()
    val savedAtLabel = remember(ui.testerSavedAtMs) {
        if (ui.testerSavedAtMs <= 0L) ""
        else runCatching { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(ui.testerSavedAtMs)) }.getOrDefault("")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(
                1.dp,
                if (isAnyTesterBusy) palette.primary else palette.border.copy(alpha = 0.7f),
                RoundedCornerShape(7.dp)
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleTesterExpanded(!ui.byeDpiTesterExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = if (isAnyTesterBusy) "⚡ Тестирование (идёт проверка...)" else "⚡ Единый интерфейс тестирования",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isAnyTesterBusy) palette.primary else palette.textPrimary
                )
                if (!ui.byeDpiTesterExpanded) {
                    Text(
                        text = when {
                            isAnyTesterBusy -> ui.testerCurrentLabel
                            bestSavedGroup != null -> {
                                val b = bestSavedGroup.bestResult
                                val ts = if (savedAtLabel.isNotBlank()) " ($savedAtLabel)" else ""
                                "Лидер$ts: ${bestSavedGroup.title} · ${b.scorePercent}% · ${b.avgLatencyMs} мс (${ui.testerGroupedResults.size} рез.)"
                            }
                            else -> "Тест стратегий и SNI · Сайтов: ${ui.testSites.size}"
                        },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (bestSavedGroup != null && bestSavedGroup.bestResult.scorePercent >= 60) palette.success else palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiTesterExpanded) "Свернуть ▴" else "Развернуть ▾",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primary
            )
        }

        if (ui.byeDpiTesterExpanded) {
            HorizontalDivider(color = palette.divider)

            ByeDpiTestSitesSubSection(palette = palette, ui = ui, actions = actions)

            Text("Что тестировать:", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(
                    ByeDpiTestScope.ALL to "Все (${ui.allStrategyCount})",
                    ByeDpiTestScope.FAVORITES to "★ Избранные (${ui.favoriteStrategyCount})",
                    ByeDpiTestScope.CURRENT to "Текущая",
                    ByeDpiTestScope.SNI_ONLY to "Только SNI (${ui.sniList.size})"
                ).forEach { (mode, label) ->
                    val active = ui.testerScope == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable(enabled = !isAnyTesterBusy) { actions.onChangeScope(mode) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary
                        )
                    }
                }
            }

            Text("Режим SNI:", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val sniModes = buildList {
                    if (ui.testerScope != ByeDpiTestScope.SNI_ONLY) {
                        add(ByeDpiTestSniMode.CURRENT to "Текущий")
                    }
                    add(ByeDpiTestSniMode.ENABLED to "Включённые (${ui.enabledSniCount})")
                    add(ByeDpiTestSniMode.ALL to "Все (${ui.sniList.size})")
                }
                sniModes.forEach { (mode, label) ->
                    val effectiveMode = if (ui.testerScope == ByeDpiTestScope.SNI_ONLY && ui.testerSniMode == ByeDpiTestSniMode.CURRENT) {
                        ByeDpiTestSniMode.ENABLED
                    } else ui.testerSniMode
                    val active = effectiveMode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable(enabled = !isAnyTesterBusy) { actions.onChangeSniMode(mode) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary
                        )
                    }
                }
            }

            Text("Этап 2 — замер скорости (YT + CDN):", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(
                    -1 to "Выкл",
                    3 to "Топ-3",
                    5 to "Топ-5",
                    10 to "Топ-10",
                    0 to "Все рабочие"
                ).forEach { (optVal, label) ->
                    val active = if (optVal == -1) !ui.testerSpeedTestEnabled else (ui.testerSpeedTestEnabled && ui.testerSpeedTestTopN == optVal)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable(enabled = !isAnyTesterBusy) {
                                if (optVal == -1) {
                                    actions.onToggleSpeedTestEnabled(false)
                                } else {
                                    actions.onToggleSpeedTestEnabled(true)
                                    actions.onChangeSpeedTestTopN(optVal)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary
                        )
                    }
                }
            }

            Button(
                onClick = { if (isAnyTesterBusy) actions.onStopTest() else actions.onStartTest() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isAnyTesterBusy) palette.danger else palette.primary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.fillMaxWidth().height(34.dp)
            ) {
                Text(
                    text = when {
                        isAnyTesterBusy -> "⏹ Остановить (${ui.testerProgressDone}/${ui.testerProgressTotal})"
                        ui.testerScope == ByeDpiTestScope.SNI_ONLY -> "▶ Запустить тест SNI (${ui.plannedRunsCount})"
                        else -> "▶ Запустить тестирование (${ui.plannedRunsCount})"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isAnyTesterBusy && ui.testerProgressTotal > 0) {
                LinearProgressIndicator(
                    progress = { (ui.testerProgressDone.toFloat() / ui.testerProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = if (ui.testerSpeedPhase) palette.warning else palette.primary,
                    trackColor = palette.border
                )
            }

            Text(
                text = ui.testerCurrentLabel,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = if (isAnyTesterBusy) palette.primary else palette.textSecondary
            )

            ByeDpiTestResultsSubSection(
                palette = palette,
                ui = ui,
                savedAtLabel = savedAtLabel,
                actions = actions
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiTestSitesSubSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(6.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleTestSitesExpanded(!ui.byeDpiTestSitesExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "Целевые сайты тестирования (${ui.testSites.size})",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                if (!ui.byeDpiTestSitesExpanded) {
                    Text(
                        text = ui.testSites.take(4).joinToString(", ") + if (ui.testSites.size > 4) "…" else "",
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiTestSitesExpanded) "Свернуть ▴" else "Настроить ▾",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primary
            )
        }

        if (ui.byeDpiTestSitesExpanded) {
            HorizontalDivider(color = palette.divider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ui.newTestSiteInput,
                    onValueChange = actions.onNewTestSiteInputChange,
                    singleLine = true,
                    placeholder = { Text("Добавить домен (напр. youtube.com)", fontSize = 10.sp) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = ui.newTestSiteInput.trim().contains("."),
                    onClick = { actions.onAddTestSite(ui.newTestSiteInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("+", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.primaryContent)
                }
                OutlinedButton(
                    onClick = actions.onResetTestSites,
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("Сброс", fontSize = 10.sp, color = palette.textPrimary)
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ui.testSites.forEach { domain ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(domain, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                        if (ui.testSites.size > 1) {
                            Text(
                                text = "✕",
                                fontSize = 10.sp,
                                color = palette.danger,
                                modifier = Modifier.clickable { actions.onRemoveTestSite(domain) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiTestResultsSubSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    savedAtLabel: String,
    actions: DashboardByeDpiActions
) {
    val isAnyTesterBusy = ui.testerRunning || ui.testerSpeedTestingKey != null
    val bestSavedGroup = ui.testerGroupedResults.firstOrNull()
    val activeRunForGroup: (ByeDpiStrategyGroupResult) -> ByeDpiStrategyTestResult = { grp ->
        val chosenSni = ui.testerSelectedSniByStrategy[grp.strategyKey]
        if (chosenSni != null) {
            grp.sniResults.firstOrNull { it.sni.equals(chosenSni, ignoreCase = true) } ?: grp.bestResult
        } else {
            grp.bestResult
        }
    }
    val allTestedDomains = remember(ui.testerGroupedResults, ui.testerSelectedSniByStrategy) {
        ui.testerGroupedResults
            .flatMap { grp -> activeRunForGroup(grp).siteResults.map { it.domain } }
            .distinct()
    }
    val filteredSortedResults = remember(ui.testerGroupedResults, ui.testerSelectedSniByStrategy, ui.testerRequiredSites, ui.testerResultSort) {
        val filtered = if (ui.testerRequiredSites.isEmpty()) {
            ui.testerGroupedResults
        } else {
            ui.testerGroupedResults.filter { grp ->
                val run = activeRunForGroup(grp)
                val okSet = run.siteResults.filter { it.ok }.map { it.domain }.toSet()
                ui.testerRequiredSites.all { it in okSet }
            }
        }
        when (ui.testerResultSort) {
            ByeDpiResultSort.SCORE -> filtered.sortedWith(
                compareByDescending<ByeDpiStrategyGroupResult> { activeRunForGroup(it).scorePercent }
                    .thenByDescending { activeRunForGroup(it).successCount }
                    .thenBy { val l = activeRunForGroup(it).avgLatencyMs; if (l <= 0L) Long.MAX_VALUE else l }
            )
            ByeDpiResultSort.LATENCY -> filtered.sortedWith(
                compareBy<ByeDpiStrategyGroupResult> {
                    val run = activeRunForGroup(it)
                    if (run.scorePercent <= 0 || run.avgLatencyMs <= 0L) Long.MAX_VALUE else run.avgLatencyMs
                }.thenByDescending { activeRunForGroup(it).scorePercent }
            )
            ByeDpiResultSort.SPEED -> filtered.sortedWith(
                compareByDescending<ByeDpiStrategyGroupResult> {
                    val st = activeRunForGroup(it).speedTest
                    if (st != null && st.ok && !st.youtubeStalled) (st.effectiveMbps * 100.0).roundToInt() else -1
                }.thenByDescending { activeRunForGroup(it).scorePercent }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(6.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleTestResultsExpanded(!ui.byeDpiTestResultsExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = buildString {
                        append("Детальные результаты (${ui.testerGroupedResults.size} стр. · ${ui.testerSniSummaries.size} SNI)")
                        if (savedAtLabel.isNotBlank()) append(" · $savedAtLabel")
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                if (!ui.byeDpiTestResultsExpanded) {
                    Text(
                        text = if (bestSavedGroup != null) {
                            val b = bestSavedGroup.bestResult
                            "Лидер: ${bestSavedGroup.title} · ${b.scorePercent}% · ${b.avgLatencyMs} мс"
                        } else {
                            "Результатов пока нет — запустите тестирование выше"
                        },
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiTestResultsExpanded) "Свернуть ▴" else "Развернуть ▾",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primary
            )
        }

        if (ui.byeDpiTestResultsExpanded) {
            HorizontalDivider(color = palette.divider)
            if (ui.testerGroupedResults.isEmpty() && ui.testerSniSummaries.isEmpty()) {
                Text(
                    text = "Пока нет сохранённых результатов. Запустите тестирование — итоги автоматически сохранятся на устройство.",
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        0 to "Стратегии (${filteredSortedResults.size}/${ui.testerGroupedResults.size})",
                        1 to "Рейтинг SNI (${ui.testerSniSummaries.size})"
                    ).forEach { (idx, label) ->
                        val active = ui.testerResultTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.surface)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { actions.onChangeResultTab(idx) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) palette.primaryContent else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!isAnyTesterBusy) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .clickable { actions.onClearTestResults() }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text("Очистить", fontSize = 10.sp, color = palette.danger)
                        }
                    }
                }

                if (ui.testerResultTab == 0) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        ByeDpiResultSort.entries.forEach { sortMode ->
                            val active = ui.testerResultSort == sortMode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.primarySoftBg else palette.surface)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { actions.onChangeResultSort(sortMode) }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = sortMode.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) palette.primary else palette.textSecondary
                                )
                            }
                        }
                    }

                    if (allTestedDomains.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Фильтр по сайтам (нажмите, чтобы оставить только рабочие):",
                                    fontSize = 9.sp,
                                    color = palette.textMuted
                                )
                                if (ui.testerRequiredSites.isNotEmpty()) {
                                    Text(
                                        text = "Сбросить ✕",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.danger,
                                        modifier = Modifier.clickable { actions.onClearRequiredSites() }
                                    )
                                }
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                allTestedDomains.forEach { domain ->
                                    val isReq = domain in ui.testerRequiredSites
                                    val passCount = ui.testerGroupedResults.count { grp ->
                                        activeRunForGroup(grp).siteResults.any { it.domain == domain && it.ok }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (isReq) palette.success else palette.surface)
                                            .border(1.dp, if (isReq) palette.success else palette.border, RoundedCornerShape(5.dp))
                                            .clickable { actions.onToggleRequiredSite(domain) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "${if (isReq) "✓ " else ""}$domain ($passCount/${ui.testerGroupedResults.size})",
                                            fontSize = 9.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = if (isReq) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isReq) Color.White else palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (filteredSortedResults.isEmpty()) {
                        Text("Нет стратегий, прошедших все выбранные сайты.", fontSize = 10.sp, color = palette.textMuted)
                    } else {
                        filteredSortedResults.forEachIndexed { idx, group ->
                            val run = activeRunForGroup(group)
                            val isExpanded = ui.testerExpandedKey == group.strategyKey
                            val scoreColor = when {
                                run.scorePercent >= 75 -> palette.success
                                run.scorePercent >= 40 -> palette.warning
                                else -> palette.danger
                            }
                            val isSpeedBusy = ui.testerSpeedTestingKey == group.strategyKey
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(6.dp))
                                    .border(
                                        1.dp,
                                        if (isExpanded) palette.primary.copy(alpha = 0.7f) else palette.border.copy(alpha = 0.7f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { actions.onToggleExpandedResultKey(group.strategyKey) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = "#${idx + 1} ${group.title}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append("${run.scorePercent}% (${run.successCount}/${run.totalCount})")
                                                if (run.avgLatencyMs > 0L) append(" · ${run.avgLatencyMs} мс")
                                                run.speedTest?.let { append(" · ${it.summaryLabel}") }
                                                if (group.usesSni && run.sni.isNotBlank()) append(" · SNI: ${run.sni}")
                                            },
                                            fontSize = 9.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = scoreColor,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.editorBg)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .clickable(enabled = !isAnyTesterBusy) { actions.onRunSingleSpeedTest(group, run) }
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    ) {
                                        Text(if (isSpeedBusy) "…" else "⚡", fontSize = 10.sp, color = palette.primary)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.primary)
                                            .clickable {
                                                val targetSni = if (group.usesSni && run.sni.isNotBlank()) run.sni else ui.byeDpiSni
                                                actions.onApplyStrategyRun(group.title, run.resolvedArgs, targetSni, "Выбрана стратегия: ${group.title}")
                                            }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text("Выбрать", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.primaryContent)
                                    }
                                }

                                if (isExpanded) {
                                    HorizontalDivider(color = palette.divider)
                                    Text(run.resolvedArgs, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                                    if (group.usesSni && group.sniResults.size > 1) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            group.sniResults.forEach { sRun ->
                                                val isCurrentRun = sRun.sni.equals(run.sni, ignoreCase = true)
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(if (isCurrentRun) palette.primarySoftBg else palette.editorBg)
                                                        .border(1.dp, if (isCurrentRun) palette.primary else palette.border, RoundedCornerShape(4.dp))
                                                        .clickable { actions.onSelectSniForStrategy(group.strategyKey, sRun.sni) }
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "${sRun.sni} (${sRun.scorePercent}%)",
                                                        fontSize = 9.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = if (isCurrentRun) palette.primary else palette.textSecondary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (run.siteResults.isNotEmpty()) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            run.siteResults.forEach { site ->
                                                val isReq = site.domain in ui.testerRequiredSites
                                                val bg = if (site.ok) palette.success.copy(alpha = 0.14f) else palette.danger.copy(alpha = 0.12f)
                                                val fg = if (site.ok) palette.success else palette.danger
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(bg)
                                                        .border(
                                                            if (isReq) 1.2.dp else 0.75.dp,
                                                            if (isReq) palette.primary else fg.copy(alpha = 0.4f),
                                                            RoundedCornerShape(4.dp)
                                                        )
                                                        .clickable { actions.onToggleRequiredSite(site.domain) }
                                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                                ) {
                                                    val lat = if (site.ok && site.latencyMs > 0L) " ${site.latencyMs}ms" else ""
                                                    Text(
                                                        text = "${if (site.ok) "✓" else "✕"} ${site.domain}$lat",
                                                        fontSize = 9.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = fg
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (ui.testerSniSummaries.isEmpty()) {
                        Text(
                            text = "Нет данных по SNI (протестируйте стратегии с -n или режим «Только SNI»).",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    } else {
                        ui.testerSniSummaries.forEachIndexed { idx, item ->
                            val isSelectedSni = item.sni.equals(ui.byeDpiSni, ignoreCase = true)
                            val isEnabledSni = item.sni.lowercase() !in ui.disabledSniSet
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelectedSni) palette.primarySoftBg else palette.surface, RoundedCornerShape(6.dp))
                                    .border(1.dp, if (isSelectedSni) palette.primary else palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "#${idx + 1} ${item.sni}",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isSelectedSni) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelectedSni) palette.primary else palette.textPrimary
                                    )
                                    val spStr = if (item.avgSpeedMbps > 0.0) " · ${String.format(Locale.US, "%.1f", item.avgSpeedMbps)} Мбит/с" else ""
                                    Text(
                                        text = "Среднее: ${item.avgScorePercent}% (макс ${item.bestScorePercent}%) · ${item.avgLatencyMs} мс · ${item.runsCount} тест.$spStr",
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (item.avgScorePercent >= 60) palette.success else palette.textMuted
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.editorBg)
                                        .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                        .clickable { actions.onToggleSniEnabled(item.sni) }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (isEnabledSni) "Вкл" else "Выкл",
                                        fontSize = 9.sp,
                                        color = if (isEnabledSni) palette.success else palette.textMuted
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.primary)
                                        .clickable {
                                            actions.onApplySettings(ui.byeDpiEnabled, ui.byeDpiArgs, item.sni, "Выбран SNI: ${item.sni}")
                                        }
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text("Выбрать", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.primaryContent)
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
private fun ByeDpiManualArgsSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val hasUnsavedByeDpiArgs = normalizeByeDpiArgs(ui.byeDpiArgs) != normalizeByeDpiArgs(ui.byeDpiSavedArgs)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(
                1.dp,
                if (hasUnsavedByeDpiArgs) palette.warning else palette.border.copy(alpha = 0.7f),
                RoundedCornerShape(7.dp)
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleArgsExpanded(!ui.byeDpiArgsExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Аргументы ciadpi (ручная настройка)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    if (hasUnsavedByeDpiArgs) {
                        Text("изменено", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = palette.warning)
                    }
                }
                if (!ui.byeDpiArgsExpanded) {
                    Text(
                        text = ui.byeDpiArgs,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiArgsExpanded) "Скрыть ▴" else "Изменить ▾",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primary
            )
        }

        if (ui.byeDpiArgsExpanded || hasUnsavedByeDpiArgs) {
            OutlinedTextField(
                value = ui.byeDpiArgs,
                onValueChange = actions.onArgsChange,
                label = { Text("Флаги ciadpi (:10809, {sni} или -n подставляет выбранный SNI)", fontSize = 10.sp) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = palette.textPrimary),
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = actions.onOpenSavePresetDialog,
                    enabled = ui.byeDpiArgs.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("+ Сохранить как пресет", fontSize = 10.sp, color = palette.textPrimary, maxLines = 1)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (hasUnsavedByeDpiArgs) {
                    TextButton(
                        onClick = { actions.onArgsChange(ui.byeDpiSavedArgs) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Отмена", fontSize = 10.sp, color = palette.textMuted)
                    }
                    Button(
                        onClick = {
                            actions.onApplySettings(ui.byeDpiEnabled, ui.byeDpiArgs, ui.byeDpiSni, "Аргументы ciadpi применены")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Применить", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primaryContent, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ByeDpiRoutingSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val linkedGroups = remember(ui.detailedProxyGroups) {
        ui.detailedProxyGroups.filter { grp ->
            grp.members.any { it.equals("ByeDPI", ignoreCase = true) }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleRoutingExpanded(!ui.byeDpiRoutingExpanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "Группы (${linkedGroups.size}) и правила маршрутизации ByeDPI",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                if (!ui.byeDpiRoutingExpanded) {
                    Text(
                        text = if (linkedGroups.isEmpty()) "Не привязан к группам" else "Группы: ${linkedGroups.joinToString(", ") { it.name }}",
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = if (ui.byeDpiRoutingExpanded) "▴" else "▾",
                fontSize = 11.sp,
                color = palette.primary
            )
        }
        if (ui.byeDpiRoutingExpanded) {
            HorizontalDivider(color = palette.divider)
            LinkedProxyGroupsPanel(
                proxyName = "ByeDPI",
                detailedProxyGroups = ui.detailedProxyGroups,
                rulesYaml = ui.rulesYaml,
                palette = palette,
                onToggleGroup = actions.onToggleGroup,
                onEditGroup = actions.onEditGroup,
                onCreateGroup = actions.onCreateGroupForByeDpi
            )
            ConnectionRulesPanel(
                proxyName = "ByeDPI",
                detailedProxyGroups = ui.detailedProxyGroups,
                rulesYaml = ui.rulesYaml,
                palette = palette,
                onMutateRulesYaml = actions.onMutateRulesYaml
            )
        }
    }
}
