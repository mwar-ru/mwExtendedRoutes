package ru.mwar.extendedroutes

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.ProxyGroupYamlEntry
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.ProxyYamlEntry
import ru.mwar.extendedroutes.data.RoutingMode
import ru.mwar.extendedroutes.jni.CoreBridge
import ru.mwar.extendedroutes.service.ByeDpiHistoryStoreData
import ru.mwar.extendedroutes.service.ByeDpiManualScanFilter
import ru.mwar.extendedroutes.service.ByeDpiPrefs
import ru.mwar.extendedroutes.service.ByeDpiPreset
import ru.mwar.extendedroutes.service.ByeDpiResultSort
import ru.mwar.extendedroutes.service.ByeDpiScanKind
import ru.mwar.extendedroutes.service.ByeDpiSettings
import ru.mwar.extendedroutes.service.ByeDpiSniSummaryItem
import ru.mwar.extendedroutes.service.ByeDpiSpeedTestResult
import ru.mwar.extendedroutes.service.ByeDpiStrategyGroupResult
import ru.mwar.extendedroutes.service.ByeDpiStrategyHistoryRecord
import ru.mwar.extendedroutes.service.ByeDpiStrategyTestResult
import ru.mwar.extendedroutes.service.ByeDpiTestPlanItem
import ru.mwar.extendedroutes.service.ByeDpiTestScope
import ru.mwar.extendedroutes.service.ByeDpiTestSniMode
import ru.mwar.extendedroutes.service.ByeDpiTester
import ru.mwar.extendedroutes.service.MwVpnService
import ru.mwar.extendedroutes.service.SmartRulesOptimizer
import ru.mwar.extendedroutes.ui.ProxyColorPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal object ByeDpiLiveTesterState {
    private val testerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var testerJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)
    private var initialized = false

    var running by mutableStateOf(false)
    var speedPhase by mutableStateOf(false)
    var speedTestingKey by mutableStateOf<String?>(null)
    var scopeMode by mutableStateOf(ByeDpiTestScope.ALL)
    var sniMode by mutableStateOf(ByeDpiTestSniMode.ENABLED)
    var speedTestEnabled by mutableStateOf(true)
    var speedTestTopN by mutableIntStateOf(5)
    var resultTab by mutableIntStateOf(0)
    var resultSort by mutableStateOf(ByeDpiResultSort.SCORE)
    var requiredSites by mutableStateOf<Set<String>>(emptySet())
    var progressDone by mutableIntStateOf(0)
    var progressTotal by mutableIntStateOf(0)
    var currentLabel by mutableStateOf("Выберите охват стратегий и режим SNI, затем нажмите «▶ Запустить»")
    var groupedResults by mutableStateOf<List<ByeDpiStrategyGroupResult>>(emptyList())
    var sniSummaries by mutableStateOf<List<ByeDpiSniSummaryItem>>(emptyList())
    var savedAtMs by mutableLongStateOf(0L)
    var expandedKey by mutableStateOf<String?>(null)
    var expandedSniKey by mutableStateOf<String?>(null)
    var selectedSniByStrategy by mutableStateOf<Map<String, String>>(emptyMap())
    var sniTestStatsMap by mutableStateOf<Map<String, ByeDpiSniSummaryItem>>(emptyMap())
    var smartModeEnabled by mutableStateOf(true)
    var smartAutoUpdateRules by mutableStateOf(false)
    var smartRulesChecking by mutableStateOf(false)
    var smartPriorityGroups by mutableStateOf<List<List<String>>>(ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS)
    var smartTargets by mutableStateOf<List<String>>(ByeDpiSettings.DEFAULT_SMART_TARGETS)
    var smartAutoTested by mutableStateOf(false)
    var liveBestLabel by mutableStateOf("")
    var manualFilter by mutableStateOf(ByeDpiManualScanFilter(enabled = true, best = true, blacklisted = false))
    var historyStore by mutableStateOf(ByeDpiHistoryStoreData())

    val isBusy: Boolean
        get() = running || speedTestingKey != null || smartRulesChecking

    val shortStatusBadge: String
        get() = when {
            smartRulesChecking -> "✨ Проверка Rules…"
            speedTestingKey != null && !running -> "⚡ Скорость…"
            speedPhase && progressTotal > 0 -> "⚡ Скорость $progressDone/$progressTotal"
            running && progressTotal > 0 -> "⚡ Тест $progressDone/$progressTotal"
            running -> "⚡ Тест…"
            else -> ""
        }

    fun ensureLoaded(context: Context) {
        if (initialized) return
        initialized = true
        val appCtx = context.applicationContext
        speedTestEnabled = ByeDpiPrefs.loadSpeedTestEnabled(appCtx)
        speedTestTopN = ByeDpiPrefs.loadSpeedTestTopN(appCtx)
        smartModeEnabled = ByeDpiPrefs.loadSmartModeEnabled(appCtx)
        smartAutoUpdateRules = ByeDpiPrefs.loadSmartAutoUpdateRules(appCtx)
        smartPriorityGroups = ByeDpiPrefs.loadSmartPriorityGroups(appCtx)
        smartTargets = smartPriorityGroups.flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        smartAutoTested = ByeDpiPrefs.loadSmartAutoTested(appCtx)
        sniTestStatsMap = ByeDpiPrefs.loadSniTestStats(appCtx)
        historyStore = ByeDpiPrefs.loadStrategyHistory(appCtx)
        val cached = ByeDpiPrefs.loadLastTestResults(appCtx)
        groupedResults = cached.groupedResults
        sniSummaries = cached.sniSummaries
        savedAtMs = cached.savedAtMs
        if (cached.groupedResults.isNotEmpty()) {
            val best = cached.groupedResults.first()
            currentLabel = "Загружены прошлые результаты (${cached.groupedResults.size} стратегий · Лучшая: ${best.title} ${best.bestResult.scorePercent}%)"
        }
    }

    fun reloadFromCache(context: Context) {
        if (running || speedTestingKey != null || smartRulesChecking) return
        val appCtx = context.applicationContext
        smartModeEnabled = ByeDpiPrefs.loadSmartModeEnabled(appCtx)
        smartAutoUpdateRules = ByeDpiPrefs.loadSmartAutoUpdateRules(appCtx)
        smartPriorityGroups = ByeDpiPrefs.loadSmartPriorityGroups(appCtx)
        smartTargets = smartPriorityGroups.flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        smartAutoTested = ByeDpiPrefs.loadSmartAutoTested(appCtx)
        sniTestStatsMap = ByeDpiPrefs.loadSniTestStats(appCtx)
        historyStore = ByeDpiPrefs.loadStrategyHistory(appCtx)
        val cached = ByeDpiPrefs.loadLastTestResults(appCtx)
        if (cached.groupedResults.isNotEmpty()) {
            groupedResults = cached.groupedResults
            sniSummaries = cached.sniSummaries
            savedAtMs = cached.savedAtMs
        }
    }

    fun runSmartRulesOptimizationNow(context: Context, fallbackSites: List<String>) {
        if (running || speedTestingKey != null || smartRulesChecking) return
        val appCtx = context.applicationContext
        val passedFromBest = groupedResults.firstOrNull()?.bestResult?.siteResults
            ?.filter { it.ok }
            ?.map { it.domain }
            ?.distinct()
            .orEmpty()
        val candidates = if (passedFromBest.isNotEmpty()) passedFromBest else fallbackSites
        if (candidates.isEmpty()) {
            currentLabel = "Нет доменов для проверки Rules — сначала запустите тест стратегий"
            return
        }
        smartRulesChecking = true
        currentLabel = "✨ Умное обновление Rules: сравнение ${candidates.size} сайтов..."
        testerScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    SmartRulesOptimizer.optimizeRulesForDomains(appCtx, candidates) { step ->
                        testerScope.launch(Dispatchers.Main.immediate) {
                            currentLabel = step
                        }
                    }
                }
                if (res.summary.isNotBlank()) {
                    currentLabel = res.summary
                }
            } finally {
                smartRulesChecking = false
            }
        }
    }

    fun refreshHistory(context: Context) {
        historyStore = ByeDpiPrefs.loadStrategyHistory(context.applicationContext)
    }

    fun setStrategyBlacklisted(context: Context, strategyKey: String, blacklisted: Boolean, reason: String = "") {
        historyStore = ByeDpiPrefs.setStrategyBlacklisted(context.applicationContext, strategyKey, blacklisted, reason)
    }

    private fun persistCache(
        context: Context,
        groups: List<ByeDpiStrategyGroupResult>,
        snis: List<ByeDpiSniSummaryItem>
    ) {
        if (groups.isEmpty() && snis.isEmpty()) return
        val appCtx = context.applicationContext
        val nowMs = System.currentTimeMillis()
        savedAtMs = nowMs
        testerScope.launch(Dispatchers.IO) {
            ByeDpiPrefs.saveLastTestResults(appCtx, groups, snis, nowMs)
        }
    }

    private fun rebuildSniSummariesFromGroups(groups: List<ByeDpiStrategyGroupResult>): List<ByeDpiSniSummaryItem> {
        val runs = groups.flatMap { grp ->
            if (!grp.usesSni) emptyList()
            else grp.sniResults.filter { it.sni.isNotBlank() }
        }
        return runs
            .groupBy { it.sni.lowercase() }
            .map { (_, list) ->
                val displaySni = list.first().sni
                val scores = list.map { it.scorePercent }
                val latencies = list.map { it.avgLatencyMs }.filter { it > 0L }
                val speeds = list.mapNotNull { it.speedTest?.effectiveMbps?.takeIf { sp -> sp > 0.0 } }
                ByeDpiSniSummaryItem(
                    sni = displaySni,
                    runsCount = list.size,
                    avgScorePercent = if (scores.isNotEmpty()) scores.sum() / scores.size else 0,
                    bestScorePercent = scores.maxOrNull() ?: 0,
                    avgLatencyMs = if (latencies.isNotEmpty()) latencies.sum() / latencies.size else 0L,
                    avgSpeedMbps = if (speeds.isNotEmpty()) speeds.sum() / speeds.size else 0.0
                )
            }
            .sortedWith(
                compareByDescending<ByeDpiSniSummaryItem> { it.avgScorePercent }
                    .thenByDescending { it.bestScorePercent }
                    .thenByDescending { (it.avgSpeedMbps * 10.0).roundToInt() }
                    .thenBy { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs }
            )
    }

    fun stop(context: Context) {
        cancelFlag.set(true)
        testerJob?.cancel()
        testerJob = null
        speedPhase = false
        speedTestingKey = null
        CoreState.uiByeDpiTestRunning = false
        if (running) {
            running = false
            if (groupedResults.isNotEmpty() || sniSummaries.isNotEmpty()) {
                persistCache(context, groupedResults, sniSummaries)
            }
            currentLabel = "Остановлено пользователем ($progressDone/$progressTotal)"
        }
    }

    fun clearResults(context: Context) {
        groupedResults = emptyList()
        sniSummaries = emptyList()
        savedAtMs = 0L
        requiredSites = emptySet()
        expandedKey = null
        expandedSniKey = null
        currentLabel = "Результаты очищены"
        ByeDpiPrefs.clearLastTestResults(context.applicationContext)
    }

    fun startQuickSmartScan(context: Context) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (running || speedTestingKey != null) return
        val cur = ByeDpiPrefs.load(appCtx)
        val currentSni = cur.selectedSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        val plan = ByeDpiTester.buildFilteredManualPlan(
            context = appCtx,
            filter = ByeDpiManualScanFilter(enabled = true, best = true, blacklisted = false),
            snis = listOf(currentSni),
            fallbackSni = currentSni
        )
        if (plan.isEmpty()) return
        val tiersNow = smartPriorityGroups.filter { it.isNotEmpty() }
            .ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
        val targetsNow = tiersNow.flatten().distinct()
        val testSites = ByeDpiPrefs.loadTestSites(appCtx)
        startConfiguredTest(
            context = appCtx,
            plan = plan,
            sites = (targetsNow + testSites).distinct(),
            fallbackSni = currentSni,
            smartMode = true,
            smartTargetSites = targetsNow,
            priorityGroups = tiersNow,
            scanKind = ByeDpiScanKind.MANUAL,
            countsForBlacklist = true,
            onLiveBestStrategy = { title, resolvedArgs, targetSni, hits, total, _, isFinal ->
                val fresh = ByeDpiPrefs.load(appCtx)
                val nextSettings = fresh.copy(
                    enabled = true,
                    args = resolvedArgs,
                    selectedSni = targetSni.ifBlank { fresh.selectedSni }
                )
                ByeDpiPrefs.save(appCtx, nextSettings)
                if (isFinal) {
                    ByeDpiPrefs.recordRecentPreset(appCtx, title, resolvedArgs)
                    ByeDpiPrefs.saveSmartAutoTested(appCtx, true)
                }
                CoreState.bumpByeDpiStrategyRevision()
                CoreState.appendLog(
                    "INFO",
                    "ByeDPI",
                    if (isFinal) "🧠 Умный выбор: $title (П1 $hits/$total)" else "⚡ На лету: $title (П1 $hits/$total)"
                )
                if (CoreState.state.value.running) {
                    appCtx.startService(
                        Intent(appCtx, MwVpnService::class.java).setAction(MwVpnService.ACTION_RESTART_BYEDPI)
                    )
                }
            }
        )
    }

    fun runSingleSpeedTest(
        context: Context,
        group: ByeDpiStrategyGroupResult,
        targetRun: ByeDpiStrategyTestResult,
        fallbackSni: String
    ) {
        if (running || speedTestingKey != null) return
        val appCtx = context.applicationContext
        val key = group.strategyKey
        val runSni = targetRun.sni.ifBlank { fallbackSni }
        val sniNote = if (group.usesSni && targetRun.sni.isNotBlank()) " · SNI: ${targetRun.sni}" else ""
        cancelFlag.set(false)
        CoreState.uiByeDpiTestRunning = true
        speedTestingKey = "$key::${targetRun.sni.lowercase()}"
        currentLabel = "Проверка пинга и скорости (YT + CDN): ${group.title}$sniNote..."

        testerJob = testerScope.launch {
            try {
            val (pingRes, speedRes) = withContext(Dispatchers.IO) {
                val sites = ByeDpiPrefs.loadTestSites(appCtx)
                val freshPing = ByeDpiTester.testSingleStrategy(
                    context = appCtx,
                    title = group.title,
                    rawArgs = targetRun.args.ifBlank { targetRun.resolvedArgs },
                    sni = runSni,
                    sites = sites,
                    cancelFlag = cancelFlag,
                    usesSni = group.usesSni
                )
                val freshSpeed = if (cancelFlag.get()) {
                    ByeDpiSpeedTestResult(
                        ok = false,
                        youtubeMbps = 0.0,
                        youtubeBytes = 0L,
                        youtubeStalled = false,
                        cdnMbps = 0.0,
                        cdnBytes = 0L,
                        cdnStalled = false,
                        effectiveMbps = 0.0,
                        summaryLabel = "Отменено"
                    )
                } else {
                    ByeDpiTester.testStrategySpeed(
                        context = appCtx,
                        rawArgs = targetRun.resolvedArgs,
                        sni = runSni,
                        cancelFlag = cancelFlag
                    )
                }
                freshPing to freshSpeed
            }
            if (!cancelFlag.get()) {
                val runComp = compareByDescending<ByeDpiStrategyTestResult> { it.scorePercent }
                    .thenByDescending { it.successCount }
                    .thenByDescending { speedRankScoreForByeDpi(it.speedTest) }
                    .thenBy { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs }

                val updatedGroups = groupedResults.map { g ->
                    if (g.strategyKey != key) {
                        g
                    } else {
                        val updatedRuns = g.sniResults.map { r ->
                            if (r.sni.equals(targetRun.sni, ignoreCase = true) && r.resolvedArgs == targetRun.resolvedArgs) {
                                r.copy(
                                    successCount = pingRes.successCount,
                                    totalCount = pingRes.totalCount,
                                    scorePercent = pingRes.scorePercent,
                                    avgLatencyMs = pingRes.avgLatencyMs,
                                    siteResults = pingRes.siteResults,
                                    speedTest = speedRes
                                )
                            } else r
                        }.sortedWith(runComp)
                        g.copy(bestResult = updatedRuns.first(), sniResults = updatedRuns)
                    }
                }.sortedWith(
                    compareByDescending<ByeDpiStrategyGroupResult> { it.bestResult.scorePercent }
                        .thenByDescending { it.bestResult.successCount }
                        .thenByDescending { speedRankScoreForByeDpi(it.bestResult.speedTest) }
                        .thenBy { if (it.bestResult.avgLatencyMs <= 0L) Long.MAX_VALUE else it.bestResult.avgLatencyMs }
                )
                val updatedSnis = rebuildSniSummariesFromGroups(updatedGroups).ifEmpty { sniSummaries }
                groupedResults = updatedGroups
                sniSummaries = updatedSnis
                if (updatedSnis.isNotEmpty()) {
                    sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(appCtx, updatedSnis)
                }
                persistCache(appCtx, updatedGroups, updatedSnis)
                val pingLabel = if (pingRes.avgLatencyMs > 0L) "${pingRes.avgLatencyMs} мс" else "—"
                currentLabel = "«${group.title}»$sniNote → ${speedRes.summaryLabel} · ${pingRes.successCount}/${pingRes.totalCount} · $pingLabel"
            }
            } finally {
                speedTestingKey = null
                CoreState.uiByeDpiTestRunning = false
            }
        }
    }

    fun startConfiguredTest(
        context: Context,
        plan: List<ByeDpiTestPlanItem>,
        sites: List<String>,
        fallbackSni: String,
        smartMode: Boolean = false,
        smartTargetSites: List<String> = emptyList(),
        priorityGroups: List<List<String>> = emptyList(),
        scanKind: ByeDpiScanKind = ByeDpiScanKind.MANUAL,
        countsForBlacklist: Boolean = true,
        onLiveBestStrategy: ((title: String, resolvedArgs: String, sni: String, hits: Int, total: Int, avgMs: Long, isFinal: Boolean) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        stop(appCtx)
        if (plan.isEmpty()) {
            currentLabel = if (scopeMode == ByeDpiTestScope.FAVORITES) {
                "Нет включённых стратегий — включите нужные в списке стратегий"
            } else {
                "Нет стратегий по выбранным фильтрам (проверьте галочки ВКЛЮЧЕННЫЕ / ЛУЧШИЕ / ЧС)"
            }
            return
        }

        val scopeAtStart = scopeMode
        val speedEnabledAtStart = speedTestEnabled
        val speedTopNAtStart = if (speedTestTopN <= 0) 0 else speedTestTopN.coerceIn(1, 100)
        val effectiveTiers: List<List<String>> = if (smartMode || priorityGroups.isNotEmpty()) {
            val cleaned = priorityGroups
                .map { tier -> tier.map { ByeDpiSettings.normalizeTargetDomain(it) }.filter { it.isNotEmpty() }.distinct() }
                .filter { it.isNotEmpty() }
            when {
                cleaned.isNotEmpty() -> cleaned
                smartTargetSites.isNotEmpty() -> listOf(
                    smartTargetSites.map { ByeDpiSettings.normalizeTargetDomain(it) }.filter { it.isNotEmpty() }.distinct()
                ).filter { it.isNotEmpty() }
                else -> ByeDpiPrefs.loadSmartPriorityGroups(appCtx)
            }
        } else {
            emptyList()
        }
        val effectiveSmartTargets = effectiveTiers.flatten().distinct()
        val tier1Targets = effectiveTiers.firstOrNull().orEmpty()

        cancelFlag.set(false)
        CoreState.uiByeDpiTestRunning = true
        running = true
        speedPhase = false
        speedTestingKey = null
        liveBestLabel = ""
        progressDone = 0
        progressTotal = plan.size
        groupedResults = emptyList()
        sniSummaries = emptyList()
        requiredSites = emptySet()
        resultTab = if (scopeAtStart == ByeDpiTestScope.SNI_ONLY) 1 else 0
        selectedSniByStrategy = emptyMap()
        expandedKey = if (scopeAtStart == ByeDpiTestScope.CURRENT || scopeAtStart == ByeDpiTestScope.SNI_ONLY) {
            plan.firstOrNull()?.strategyKey
        } else null
        expandedSniKey = null
        val stagePrefix = if (smartMode) "🧠 Умный подбор · " else if (speedEnabledAtStart) "Этап 1/2 · " else ""
        currentLabel = "${stagePrefix}Запуск проверки: ${plan.size} тестов в ${ByeDpiSettings.TEST_PARALLEL_WORKERS} потока..."

        testerJob = testerScope.launch {
            try {
            val targetSites = (effectiveSmartTargets + sites).distinct().take(18).ifEmpty { ByeDpiSettings.DEFAULT_TEST_SITES }
            val resultLock = Any()
            val collected = mutableListOf<Pair<ByeDpiTestPlanItem, ByeDpiStrategyTestResult>>()
            var liveBestRes: ByeDpiStrategyTestResult? = null
            var liveBestAppliedKey = ""

            withContext(Dispatchers.IO) {
                ByeDpiTester.runParallelPlan(
                    context = appCtx,
                    plan = plan,
                    sites = targetSites,
                    cancelFlag = cancelFlag,
                    workerCount = ByeDpiSettings.TEST_PARALLEL_WORKERS
                ) { done, total, item, res ->
                    var promotedLeader: Triple<ByeDpiStrategyGroupResult, Int, Long>? = null
                    val snapshot = synchronized(resultLock) {
                        collected.add(item to res)
                        val agg = buildByeDpiAggregatedResults(collected.toList(), effectiveSmartTargets, effectiveTiers)
                        if (smartMode && effectiveTiers.isNotEmpty()) {
                            val topGrp = agg.first.firstOrNull()
                            if (topGrp != null) {
                                val br = topGrp.bestResult
                                val totalTargetHits = br.targetHitsCount(effectiveSmartTargets)
                                val hasAnyProgress = totalTargetHits > 0 || br.successCount > 0
                                val prev = liveBestRes
                                val isBetter = hasAnyProgress && (
                                    prev == null || ByeDpiTester.compareSmartResults(br, prev, effectiveTiers) < 0
                                )
                                if (isBetter && br.resolvedArgs != liveBestAppliedKey) {
                                    liveBestRes = br
                                    liveBestAppliedKey = br.resolvedArgs
                                    val t1Hits = if (tier1Targets.isNotEmpty()) br.targetHitsCount(tier1Targets) else totalTargetHits
                                    val pLat = br.priorityAvgLatencyMs(effectiveTiers)
                                    promotedLeader = Triple(topGrp, t1Hits, pLat)
                                }
                            }
                        }
                        agg
                    }
                    val sniLabel = if (item.usesSni && res.sni.isNotBlank()) " · SNI: ${res.sni}" else ""
                    val promoted = promotedLeader
                    testerScope.launch {
                        if (!cancelFlag.get()) {
                            progressDone = done
                            progressTotal = total
                            groupedResults = snapshot.first
                            sniSummaries = snapshot.second
                            if (snapshot.second.isNotEmpty()) {
                                sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(appCtx, snapshot.second)
                            }
                            if (promoted != null) {
                                val (grp, hits, tLat) = promoted
                                val br = grp.bestResult
                                val effectiveSni = br.sni.ifBlank { fallbackSni }
                                val latDisp = if (tLat in 1 until Long.MAX_VALUE) "${tLat} мс" else "${br.avgLatencyMs} мс"
                                val t1Total = tier1Targets.size.coerceAtLeast(effectiveSmartTargets.size).coerceAtLeast(1)
                                liveBestLabel = "${grp.title} (П1 $hits/$t1Total · $latDisp)"
                                onLiveBestStrategy?.invoke(
                                    grp.title,
                                    br.resolvedArgs,
                                    effectiveSni,
                                    hits,
                                    t1Total,
                                    if (tLat in 1 until Long.MAX_VALUE) tLat else br.avgLatencyMs,
                                    false
                                )
                            }
                            currentLabel = "${stagePrefix}[$done/$total] ${item.title}$sniLabel → ${res.scorePercent}% (${res.avgLatencyMs} мс)"
                        }
                    }
                }
            }

            if (!cancelFlag.get()) {
                val stage1Snapshot = synchronized(resultLock) {
                    buildByeDpiAggregatedResults(collected.toList(), effectiveSmartTargets, effectiveTiers)
                }
                groupedResults = stage1Snapshot.first
                sniSummaries = stage1Snapshot.second
                if (stage1Snapshot.second.isNotEmpty()) {
                    sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(appCtx, stage1Snapshot.second)
                }

                if (speedEnabledAtStart && !cancelFlag.get()) {
                    val isSingleStrategySniSweep = scopeAtStart == ByeDpiTestScope.CURRENT ||
                        scopeAtStart == ByeDpiTestScope.SNI_ONLY ||
                        stage1Snapshot.first.size == 1
                    val speedTargets: List<Pair<ByeDpiStrategyGroupResult, ByeDpiStrategyTestResult>> = if (isSingleStrategySniSweep) {
                        val singleGroup = stage1Snapshot.first.firstOrNull()
                        val workingRuns = singleGroup?.sniResults?.filter { it.scorePercent > 0 }.orEmpty()
                        val limited = if (speedTopNAtStart > 0) workingRuns.take(speedTopNAtStart) else workingRuns
                        if (singleGroup != null) limited.map { singleGroup to it } else emptyList()
                    } else {
                        val workingGroups = stage1Snapshot.first.filter { it.bestResult.scorePercent > 0 }
                        val limited = if (speedTopNAtStart > 0) workingGroups.take(speedTopNAtStart) else workingGroups
                        limited.map { it to it.bestResult }
                    }

                    if (speedTargets.isNotEmpty()) {
                        speedPhase = true
                        progressDone = 0
                        progressTotal = speedTargets.size
                        val speedScopeTag = when {
                            isSingleStrategySniSweep && speedTopNAtStart <= 0 -> "Скорость всех SNI"
                            isSingleStrategySniSweep -> "Скорость Топ-${speedTargets.size} SNI"
                            speedTopNAtStart <= 0 -> "Скорость всех"
                            else -> "Скорость Топ-${speedTargets.size}"
                        }

                        for ((idx, targetPair) in speedTargets.withIndex()) {
                            if (cancelFlag.get()) break
                            val (grp, targetRun) = targetPair
                            val runSni = targetRun.sni.ifBlank { fallbackSni }
                            val sniTag = if (grp.usesSni && targetRun.sni.isNotBlank()) " · SNI: ${targetRun.sni}" else ""
                            speedTestingKey = "${grp.strategyKey}::${targetRun.sni.lowercase()}"
                            currentLabel = "Этап 2/2 · $speedScopeTag [${idx + 1}/${speedTargets.size}]: ${grp.title}$sniTag..."

                            val speedRes = withContext(Dispatchers.IO) {
                                ByeDpiTester.testStrategySpeed(
                                    context = appCtx,
                                    rawArgs = targetRun.resolvedArgs,
                                    sni = runSni,
                                    cancelFlag = cancelFlag
                                )
                            }
                            if (cancelFlag.get()) break

                            val updatedSnapshot = synchronized(resultLock) {
                                val matchIdx = collected.indexOfFirst { (item, r) ->
                                    item.strategyKey == grp.strategyKey &&
                                        r.sni.equals(targetRun.sni, ignoreCase = true) &&
                                        r.resolvedArgs == targetRun.resolvedArgs
                                }
                                if (matchIdx >= 0) {
                                    val pair = collected[matchIdx]
                                    collected[matchIdx] = pair.first to pair.second.copy(speedTest = speedRes)
                                }
                                buildByeDpiAggregatedResults(collected.toList(), effectiveSmartTargets, effectiveTiers)
                            }
                            groupedResults = updatedSnapshot.first
                            sniSummaries = updatedSnapshot.second
                            if (updatedSnapshot.second.isNotEmpty()) {
                                sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(appCtx, updatedSnapshot.second)
                            }
                            progressDone = idx + 1
                            currentLabel = "Этап 2/2 [${idx + 1}/${speedTargets.size}] ${grp.title}$sniTag → ${speedRes.summaryLabel}"
                        }
                        speedTestingKey = null
                        speedPhase = false
                    }
                }

                if (!cancelFlag.get()) {
                    val finalSnapshot = synchronized(resultLock) {
                        buildByeDpiAggregatedResults(collected.toList(), effectiveSmartTargets, effectiveTiers)
                    }
                    groupedResults = finalSnapshot.first
                    sniSummaries = finalSnapshot.second
                    if (finalSnapshot.second.isNotEmpty()) {
                        sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(appCtx, finalSnapshot.second)
                    }
                    persistCache(appCtx, finalSnapshot.first, finalSnapshot.second)
                    if (finalSnapshot.first.isNotEmpty()) {
                        val historyTiers = effectiveTiers.ifEmpty { smartPriorityGroups }
                        historyStore = withContext(Dispatchers.IO) {
                            ByeDpiPrefs.recordScanIntoHistory(
                                context = appCtx,
                                groupedResults = finalSnapshot.first,
                                priorityGroups = historyTiers,
                                scanKind = scanKind,
                                countsForBlacklist = countsForBlacklist
                            )
                        }
                    }
                    progressDone = progressTotal.coerceAtLeast(1)
                    running = false
                    val bestGroup = finalSnapshot.first.firstOrNull()
                    val bestSni = finalSnapshot.second.firstOrNull()
                    if (smartMode) {
                        if (bestGroup != null) {
                            val br = bestGroup.bestResult
                            val t1Total = tier1Targets.size.coerceAtLeast(effectiveSmartTargets.size).coerceAtLeast(1)
                            val t1Hits = if (tier1Targets.isNotEmpty()) br.targetHitsCount(tier1Targets) else br.targetHitsCount(effectiveSmartTargets)
                            val tLat = br.priorityAvgLatencyMs(effectiveTiers)
                            if (t1Hits > 0 || br.successCount > 0) {
                                smartAutoTested = true
                                ByeDpiPrefs.saveSmartAutoTested(appCtx, true)
                                val effectiveSni = br.sni.ifBlank { fallbackSni }
                                val latDisp = if (tLat in 1 until Long.MAX_VALUE) "${tLat} мс" else "${br.avgLatencyMs} мс"
                                val spdDisp = if (br.effectiveSpeedMbps() > 0.0) " · " + String.format(Locale.US, "%.1f Мбит/с", br.effectiveSpeedMbps()) else ""
                                liveBestLabel = "${bestGroup.title} (П1 $t1Hits/$t1Total$spdDisp · $latDisp)"
                                onLiveBestStrategy?.invoke(
                                    bestGroup.title,
                                    br.resolvedArgs,
                                    effectiveSni,
                                    t1Hits,
                                    t1Total,
                                    if (tLat in 1 until Long.MAX_VALUE) tLat else br.avgLatencyMs,
                                    true
                                )
                            }
                        }
                    }
                    currentLabel = when {
                        scopeAtStart == ByeDpiTestScope.SNI_ONLY && bestSni != null ->
                            "Тест SNI завершён (${finalSnapshot.second.size} SNI) · Лучший: ${bestSni.sni} (${bestSni.avgScorePercent}% · ${bestSni.avgLatencyMs} мс)"
                        bestGroup != null -> {
                            val best = bestGroup.bestResult
                            val bestSniNote = if (bestGroup.usesSni && best.sni.isNotBlank()) " · SNI: ${best.sni}" else ""
                            val bestSpeedNote = best.speedTest?.let { " · ${it.summaryLabel}" } ?: ""
                            val smartNote = if (effectiveTiers.isNotEmpty()) {
                                val t1Total = tier1Targets.size.coerceAtLeast(1)
                                " · П1 ${best.targetHitsCount(tier1Targets)}/$t1Total"
                            } else ""
                            "Готово (${collected.size}/${plan.size}) · Лучшая: ${bestGroup.title} (${best.scorePercent}% · ${best.avgLatencyMs} мс$smartNote$bestSpeedNote$bestSniNote)"
                        }
                        else -> "Проверка завершена без результатов"
                    }
                    if (
                        smartMode &&
                        !cancelFlag.get() &&
                        smartAutoUpdateRules &&
                        bestGroup != null &&
                        CoreState.state.value.running &&
                        CoreState.state.value.routingMode == RoutingMode.RULE
                    ) {
                        val passedDomains = bestGroup.bestResult.siteResults
                            .filter { it.ok }
                            .map { it.domain }
                            .distinct()
                        if (passedDomains.isNotEmpty()) {
                            smartRulesChecking = true
                            currentLabel = "✨ Умное обновление Rules: сравнение ${passedDomains.size} сайтов..."
                            delay(350L)
                            val optRes = withContext(Dispatchers.IO) {
                                SmartRulesOptimizer.optimizeRulesForDomains(appCtx, passedDomains) { step ->
                                    testerScope.launch(Dispatchers.Main.immediate) {
                                        currentLabel = step
                                    }
                                }
                            }
                            if (optRes.summary.isNotBlank()) {
                                currentLabel = optRes.summary
                            }
                            smartRulesChecking = false
                        }
                    }
                }
            }
            } finally {
                running = false
                speedPhase = false
                speedTestingKey = null
                smartRulesChecking = false
                CoreState.uiByeDpiTestRunning = false
            }
        }
    }
}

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
    val enabledPresetKeys: Set<String>,
    val sniList: List<String>,
    val disabledSniSet: Set<String>,
    val sniTestStatsMap: Map<String, ByeDpiSniSummaryItem>,
    val newSniInput: String,
    val testSites: List<String>,
    val newTestSiteInput: String,
    val allStrategyCount: Int,
    val enabledStrategyCount: Int,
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
    val testerExpandedSniKey: String?,
    val testerSelectedSniByStrategy: Map<String, String>,
    val syncingGithub: Boolean,
    val byeDpiDelayMs: Int?,
    val isPingingByeDpi: Boolean,
    val detailedProxyGroups: List<ProxyGroupYamlEntry>,
    val rulesYaml: String,
    val minimalMode: Boolean = false,
    val smartModeEnabled: Boolean = true,
    val smartAutoUpdateRules: Boolean = false,
    val smartRulesChecking: Boolean = false,
    val canRunSmartRulesCheck: Boolean = false,
    val smartPriorityGroups: List<List<String>> = ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS,
    val smartTargets: List<String> = ByeDpiSettings.DEFAULT_SMART_TARGETS,
    val smartLiveLeaderLabel: String = "",
    val smartWatchdogRunning: Boolean = false,
    val smartWatchdogStatus: String = "",
    val smartWatchdogDone: Int = 0,
    val smartWatchdogTotal: Int = 0,
    val newSmartTargetInput: String = "",
    val manualFilter: ByeDpiManualScanFilter = ByeDpiManualScanFilter(),
    val historyStore: ByeDpiHistoryStoreData = ByeDpiHistoryStoreData(),
    val top20Keys: Set<String> = emptySet(),
    val blacklistedKeys: Set<String> = emptySet(),
    val blacklistedRecords: List<ByeDpiStrategyHistoryRecord> = emptyList()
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
    val onTogglePresetEnabled: (resolvedArgs: String) -> Unit,
    val onSetAllStrategiesEnabled: (Boolean) -> Unit,
    val onDeleteCustomPreset: (title: String) -> Unit,
    val onNewSniInputChange: (String) -> Unit,
    val onAddCustomSni: (String) -> Unit,
    val onResetDefaultSniList: () -> Unit,
    val onInjectDashN: () -> Unit,
    val onToggleSniEnabled: (String) -> Unit,
    val onSetAllSniEnabled: (Boolean) -> Unit,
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
    val onToggleExpandedSniKey: (String) -> Unit,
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
    val onMutateRulesYaml: (String, String) -> Unit,
    val onToggleSmartMode: (Boolean) -> Unit,
    val onToggleSmartAutoUpdateRules: (Boolean) -> Unit,
    val onRunSmartRulesCheckNow: () -> Unit,
    val onSetSmartPriorityGroups: (List<List<String>>) -> Unit,
    val onSetSmartTargets: (List<String>) -> Unit,
    val onNewSmartTargetInputChange: (String) -> Unit,
    val onAddSmartTarget: (String) -> Unit,
    val onRemoveSmartTarget: (String) -> Unit,
    val onStartSmartTest: () -> Unit,
    val onUpdateManualFilter: (ByeDpiManualScanFilter) -> Unit,
    val onSetStrategyBlacklisted: (strategyKey: String, blacklisted: Boolean) -> Unit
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

@OptIn(ExperimentalLayoutApi::class)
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
                    val byeColor = ProxyColorPalette.colorFor("ByeDPI", LocalProxyColors.current, palette.isDark)
                    Text(
                        text = "ByeDPI",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ui.byeDpiEnabled) byeColor else palette.textMuted,
                        maxLines = 1
                    )
                    Text(
                        text = "DPI :10809",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (state.byeDpiRunning) byeColor else palette.textMuted,
                        modifier = Modifier
                            .background(if (ui.byeDpiEnabled) byeColor.copy(alpha = 0.14f) else palette.surface, RoundedCornerShape(4.dp))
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
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.surface)
                                .border(0.75.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                .clickable { actions.onPingByeDpi() }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    if (ui.smartModeEnabled && ui.byeDpiEnabled) {
                        Text(
                            text = "🧠 Умный",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary,
                            modifier = Modifier
                                .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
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
                MwVectorIcon(kind = "settings", color = palette.primary, size = 14.dp)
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

            var byeDpiSubTab by rememberUiPersistedInt(UiPersistPrefs.KEY_BYEDPI_SUB_TAB, 0)
            var byeDpiTestMode by rememberUiPersistedInt(UiPersistPrefs.KEY_BYEDPI_TEST_MODE, 0)
            LaunchedEffect(ui.testerRunning) {
                if (ui.testerRunning) byeDpiSubTab = 0
            }

            val hasUnsavedByeDpiArgs = normalizeByeDpiArgs(ui.byeDpiArgs) != normalizeByeDpiArgs(ui.byeDpiSavedArgs)
            val linkedGroupsCount = remember(ui.detailedProxyGroups) {
                ui.detailedProxyGroups.count { grp -> grp.members.any { it.equals("ByeDPI", ignoreCase = true) } }
            }
            val priorityGroupsCount = remember(ui.smartPriorityGroups) {
                ui.smartPriorityGroups.filter { it.isNotEmpty() }.ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }.size
            }

            // Компактная строка быстрых действий (Аргументы / Группы)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val argsOpen = ui.byeDpiArgsExpanded || hasUnsavedByeDpiArgs
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (argsOpen) palette.primarySoftBg else palette.surface)
                        .border(
                            1.dp,
                            when {
                                hasUnsavedByeDpiArgs -> palette.warning
                                argsOpen -> palette.primary
                                else -> palette.border
                            },
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { actions.onToggleArgsExpanded(!ui.byeDpiArgsExpanded) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (hasUnsavedByeDpiArgs) "✎ Аргументы ●" else "✎ Аргументы " + if (argsOpen) "▴" else "▾",
                        fontSize = 10.sp,
                        fontWeight = if (argsOpen || hasUnsavedByeDpiArgs) FontWeight.SemiBold else FontWeight.Medium,
                        color = when {
                            hasUnsavedByeDpiArgs -> palette.warning
                            argsOpen -> palette.primary
                            else -> palette.textSecondary
                        }
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (ui.byeDpiRoutingExpanded) palette.primarySoftBg else palette.surface)
                        .border(1.dp, if (ui.byeDpiRoutingExpanded) palette.primary else palette.border, RoundedCornerShape(6.dp))
                        .clickable { actions.onToggleRoutingExpanded(!ui.byeDpiRoutingExpanded) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "🔗 Группы ($linkedGroupsCount) " + if (ui.byeDpiRoutingExpanded) "▴" else "▾",
                        fontSize = 10.sp,
                        fontWeight = if (ui.byeDpiRoutingExpanded) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (ui.byeDpiRoutingExpanded) palette.primary else palette.textSecondary
                    )
                }
            }

            if (ui.byeDpiArgsExpanded || hasUnsavedByeDpiArgs) {
                ByeDpiManualArgsSection(
                    palette = palette,
                    ui = ui,
                    actions = actions
                )
            }

            if (ui.byeDpiRoutingExpanded) {
                ByeDpiRoutingSection(
                    palette = palette,
                    ui = ui,
                    actions = actions
                )
            }

            // 4-вкладочная навигация вместо нагромождения вложенных аккордеонов
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    0 to "🧪 Тест",
                    1 to "🎯 Сайты",
                    2 to "📋 Стратегии",
                    3 to "🔑 SNI"
                ).forEach { (tabIdx, label) ->
                    val active = byeDpiSubTab == tabIdx
                    val showDot = tabIdx == 1 && priorityGroupsCount > 0 && !active
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) palette.primary else Color.Transparent)
                            .clickable { byeDpiSubTab = tabIdx }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showDot) "$label" else label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            when (byeDpiSubTab) {
                0 -> ByeDpiUnifiedTesterSection(
                    palette = palette,
                    ui = ui,
                    actions = actions,
                    testMode = byeDpiTestMode,
                    onTestModeChange = { byeDpiTestMode = it },
                    onOpenSitesTab = { byeDpiSubTab = 1 }
                )
                1 -> ByeDpiSitesAndPrioritiesSection(
                    palette = palette,
                    ui = ui,
                    actions = actions
                )
                2 -> ByeDpiStrategiesSection(
                    palette = palette,
                    ui = ui,
                    activePresetTitle = activeByeDpiPresetTitle,
                    actions = actions
                )
                else -> ByeDpiSniSection(
                    palette = palette,
                    ui = ui,
                    actions = actions
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiSitesAndPrioritiesSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val priorityGroups = remember(ui.smartPriorityGroups) {
        ui.smartPriorityGroups.filter { it.isNotEmpty() }.ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
    }
    var selectedTierIdx by remember { mutableIntStateOf(0) }
    if (selectedTierIdx >= priorityGroups.size) selectedTierIdx = (priorityGroups.size - 1).coerceAtLeast(0)

    val domainToTierIdx = remember(priorityGroups) {
        buildMap<String, Int> {
            priorityGroups.forEachIndexed { idx, tier ->
                tier.forEach { d ->
                    val k = ByeDpiSettings.normalizeTargetDomain(d).lowercase()
                    if (k.isNotEmpty() && k !in this) put(k, idx)
                }
            }
        }
    }

    fun updateGroups(next: List<List<String>>) {
        val cleaned = next
            .map { tier -> tier.map { ByeDpiSettings.normalizeTargetDomain(it) }.filter { it.isNotEmpty() }.distinct() }
            .filter { it.isNotEmpty() }
            .ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
        actions.onSetSmartPriorityGroups(cleaned)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Карточка 1: Приоритеты сайтов для умного подбора и сортировки
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(7.dp))
                .border(1.dp, palette.primary.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "🎯 Приоритет сайтов для подбора",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.primary
                    )
                    Text(
                        text = "Сначала максимум по П1, затем П2… при равенстве — скорость >35%, иначе пинг.",
                        fontSize = 9.5.sp,
                        color = palette.textSecondary
                    )
                }
                TextButton(
                    onClick = {
                        selectedTierIdx = 0
                        updateGroups(ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS)
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text("↺ Сброс", fontSize = 10.sp, color = palette.textSecondary)
                }
            }

            priorityGroups.forEachIndexed { tierIdx, tierDomains ->
                val isSelectedTier = tierIdx == selectedTierIdx
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelectedTier) palette.primarySoftBg.copy(alpha = 0.5f) else palette.editorBg)
                        .border(
                            1.dp,
                            if (isSelectedTier) palette.primary else palette.border.copy(alpha = 0.7f),
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { selectedTierIdx = tierIdx }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "П${tierIdx + 1}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = palette.primaryContent,
                            modifier = Modifier
                                .background(if (isSelectedTier) palette.primary else palette.textMuted, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                        Text(
                            text = "Приоритет №${tierIdx + 1}" + if (isSelectedTier) " ← добавление сюда" else "",
                            fontSize = 10.sp,
                            fontWeight = if (isSelectedTier) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelectedTier) palette.primary else palette.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tierIdx > 0) {
                            Text(
                                text = "↑",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                    .clickable {
                                        val mutable = priorityGroups.toMutableList()
                                        val tmp = mutable[tierIdx - 1]
                                        mutable[tierIdx - 1] = mutable[tierIdx]
                                        mutable[tierIdx] = tmp
                                        selectedTierIdx = tierIdx - 1
                                        updateGroups(mutable)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        if (tierIdx < priorityGroups.lastIndex) {
                            Text(
                                text = "↓",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                    .clickable {
                                        val mutable = priorityGroups.toMutableList()
                                        val tmp = mutable[tierIdx + 1]
                                        mutable[tierIdx + 1] = mutable[tierIdx]
                                        mutable[tierIdx] = tmp
                                        selectedTierIdx = tierIdx + 1
                                        updateGroups(mutable)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        if (priorityGroups.size > 1) {
                            Text(
                                text = "✕",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        val mutable = priorityGroups.toMutableList()
                                        mutable.removeAt(tierIdx)
                                        selectedTierIdx = selectedTierIdx.coerceAtMost(mutable.lastIndex.coerceAtLeast(0))
                                        updateGroups(mutable)
                                    }
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tierDomains.forEach { domain ->
                            val canRemove = tierDomains.size > 1 || priorityGroups.size > 1
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                                    .clickable(enabled = canRemove) {
                                        val mutable = priorityGroups.toMutableList()
                                        val nextTier = tierDomains.filterNot { it.equals(domain, ignoreCase = true) }
                                        if (nextTier.isEmpty()) {
                                            if (mutable.size > 1) mutable.removeAt(tierIdx)
                                        } else {
                                            mutable[tierIdx] = nextTier
                                        }
                                        updateGroups(mutable)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (canRemove) "$domain ✕" else domain,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    val existingAll = priorityGroups.flatten().map { it.lowercase() }.toSet()
                    val nextPreset = ByeDpiSettings.SMART_TARGET_PRESETS
                        .firstOrNull { (_, doms) -> doms.none { it.lowercase() in existingAll } }
                        ?.second ?: listOf("discord.com")
                    val next = priorityGroups + listOf(nextPreset)
                    selectedTierIdx = next.lastIndex
                    updateGroups(next)
                },
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("+ Добавить уровень (Приоритет №${priorityGroups.size + 1})", fontSize = 10.sp, color = palette.primary)
            }

            HorizontalDivider(color = palette.divider)

            Text(
                text = "Быстрые сервисы для «Приоритет №${selectedTierIdx + 1}»:",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )
            val activeTierDomains = priorityGroups.getOrElse(selectedTierIdx) { emptyList() }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ByeDpiSettings.SMART_TARGET_PRESETS.forEach { (presetLabel, presetDomains) ->
                    val allInTier = presetDomains.all { d ->
                        activeTierDomains.any { it.equals(d, ignoreCase = true) }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (allInTier) palette.primary else palette.editorBg)
                            .border(1.dp, if (allInTier) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                val mutable = priorityGroups.toMutableList()
                                val curTier = mutable.getOrElse(selectedTierIdx) { emptyList() }
                                val nextTier = if (allInTier) {
                                    curTier.filterNot { cur -> presetDomains.any { it.equals(cur, ignoreCase = true) } }
                                } else {
                                    (curTier + presetDomains).distinct()
                                }
                                if (nextTier.isNotEmpty()) {
                                    mutable[selectedTierIdx] = nextTier
                                    updateGroups(mutable)
                                } else if (mutable.size > 1) {
                                    mutable.removeAt(selectedTierIdx)
                                    updateGroups(mutable)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = (if (allInTier) "✓ " else "+ ") + presetLabel,
                            fontSize = 10.sp,
                            fontWeight = if (allInTier) FontWeight.Bold else FontWeight.Normal,
                            color = if (allInTier) palette.primaryContent else palette.textPrimary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ui.newSmartTargetInput,
                    onValueChange = actions.onNewSmartTargetInputChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("свой домен в П${selectedTierIdx + 1}, напр. rutracker.org", fontSize = 10.sp) },
                    textStyle = TextStyle(fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                )
                OutlinedButton(
                    onClick = {
                        val clean = ByeDpiSettings.normalizeTargetDomain(ui.newSmartTargetInput)
                        if (clean.contains(".")) {
                            val mutable = priorityGroups.toMutableList()
                            val curTier = mutable.getOrElse(selectedTierIdx) { emptyList() }
                            mutable[selectedTierIdx] = (curTier + clean).distinct()
                            actions.onNewSmartTargetInputChange("")
                            updateGroups(mutable)
                        }
                    },
                    enabled = ui.newSmartTargetInput.trim().contains("."),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("+", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Карточка 2: Дополнительные сайты проверки
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(7.dp))
                .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "🌐 Дополнительные сайты проверки (${ui.testSites.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Используются для общей статистики и фильтрации. Приоритетные сайты выше всегда входят в тест.",
                        fontSize = 9.5.sp,
                        color = palette.textSecondary
                    )
                }
                TextButton(
                    onClick = actions.onResetTestSites,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text("↺ Сброс", fontSize = 10.sp, color = palette.textSecondary)
                }
            }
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
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ui.testSites.forEach { domain ->
                    val tierIdx = domainToTierIdx[ByeDpiSettings.normalizeTargetDomain(domain).lowercase()]
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (tierIdx != null) palette.primarySoftBg else palette.editorBg)
                            .border(
                                1.dp,
                                if (tierIdx != null) palette.primary.copy(alpha = 0.55f) else palette.border,
                                RoundedCornerShape(5.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (tierIdx != null) {
                            Text(
                                text = "П${tierIdx + 1}",
                                fontSize = 8.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary
                            )
                        }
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
    var strategyFilterTab by rememberUiPersistedInt(UiPersistPrefs.KEY_BYEDPI_STRATEGY_FILTER_TAB, 0)
    var strategySearchQuery by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Активна: $activePresetTitle · Всего: ${totalPresetsList.size} · Вкл: ${ui.enabledStrategyCount} · Своих: ${ui.customPresets.size}",
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { actions.onSetAllStrategiesEnabled(true) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(28.dp)
                ) {
                    Text("Вкл все", fontSize = 10.sp, color = palette.success, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { actions.onSetAllStrategiesEnabled(false) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(28.dp)
                ) {
                    Text("Выкл все", fontSize = 10.sp, color = palette.textMuted, maxLines = 1)
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(
                    0 to "Все (${totalPresetsList.size})",
                    1 to "Включённые (${ui.enabledStrategyCount})",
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

            val visiblePresets = remember(strategyFilterTab, strategySearchQuery, totalPresetsList, ui.recentPresets, ui.customPresets, ui.enabledPresetKeys, ui.byeDpiSni) {
                val base = when (strategyFilterTab) {
                    1 -> totalPresetsList.filter { p ->
                        val k = ByeDpiSettings.normalizeStrategyTemplate(p.args)
                        val r = normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, ui.byeDpiSni, false))
                        k in ui.enabledPresetKeys || r in ui.enabledPresetKeys || ByeDpiSettings.normalizeStrategyTemplate(r) in ui.enabledPresetKeys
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
                    val isEnabledInPool = tplKey in ui.enabledPresetKeys ||
                        normalizeByeDpiArgs(resolved) in ui.enabledPresetKeys ||
                        ByeDpiSettings.normalizeStrategyTemplate(resolved) in ui.enabledPresetKeys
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (isEnabledInPool) palette.success.copy(alpha = 0.14f) else palette.surface)
                                .border(1.dp, if (isEnabledInPool) palette.success.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(5.dp))
                                .clickable { actions.onTogglePresetEnabled(tplKey) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isEnabledInPool) "Вкл" else "Выкл",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isEnabledInPool) palette.success else palette.textMuted
                            )
                        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiSniSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions
) {
    val sortedSniList = remember(ui.sniList, ui.disabledSniSet, ui.sniTestStatsMap) {
        val enabledRest = sortSniDomainsByTestsOrAlphabet(
            ui.sniList.filter { it.lowercase() !in ui.disabledSniSet },
            ui.sniTestStatsMap
        )
        val disabledRest = sortSniDomainsByTestsOrAlphabet(
            ui.sniList.filter { it.lowercase() in ui.disabledSniSet },
            ui.sniTestStatsMap
        )
        enabledRest + disabledRest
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
        Text(
            text = buildString {
                append("Выбран: ${ui.byeDpiSni} · Вкл: ${ui.enabledSniCount}/${ui.sniList.size}")
                if (bestTestedSni != null) {
                    append(" · Лучший: ${bestTestedSni.sni} (${bestTestedSni.avgScorePercent}%)")
                }
            },
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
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

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                OutlinedButton(
                    onClick = { actions.onSetAllSniEnabled(true) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Вкл все", fontSize = 10.sp, color = palette.success)
                }
                OutlinedButton(
                    onClick = { actions.onSetAllSniEnabled(false) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Выкл все", fontSize = 10.sp, color = palette.textMuted)
                }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiUnifiedTesterSection(
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    actions: DashboardByeDpiActions,
    testMode: Int,
    onTestModeChange: (Int) -> Unit,
    onOpenSitesTab: () -> Unit
) {
    val isAnyTesterBusy = ui.testerRunning || ui.testerSpeedTestingKey != null
    val savedAtLabel = remember(ui.testerSavedAtMs) {
        if (ui.testerSavedAtMs <= 0L) ""
        else runCatching { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(ui.testerSavedAtMs)) }.getOrDefault("")
    }
    val priorityGroups = remember(ui.smartPriorityGroups) {
        ui.smartPriorityGroups.filter { it.isNotEmpty() }.ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
    }
    val targetSummary = remember(priorityGroups) {
        priorityGroups.mapIndexed { idx, tier ->
            "П${idx + 1}: ${tier.joinToString(", ")}"
        }.joinToString(" · ")
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Панель запуска: переключатель Умный / Ручной + приоритеты + единый статус
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(7.dp))
                .border(
                    1.dp,
                    if (isAnyTesterBusy || ui.smartWatchdogRunning || ui.smartRulesChecking) palette.primary else palette.border.copy(alpha = 0.7f),
                    RoundedCornerShape(7.dp)
                )
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Переключатель режима теста
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.editorBg)
                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf(
                    0 to "🧠 Умный подбор",
                    1 to "⚙ Ручной тест"
                ).forEach { (idx, lbl) ->
                    val active = testMode == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) palette.primary else Color.Transparent)
                            .clickable { onTestModeChange(idx) }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            fontSize = 10.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary
                        )
                    }
                }
            }

            // Всегда видимая строка приоритетов сайтов с быстрым переходом в настройку
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.primarySoftBg.copy(alpha = 0.5f))
                    .border(1.dp, palette.primary.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .clickable { onOpenSitesTab() }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "🎯 Приоритет сайтов (${priorityGroups.size} ур.)",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                    Text(
                        text = targetSummary,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Настроить →",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
            }

            if (testMode == 0) {
                // Режим 0: Умный подбор
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isAnyTesterBusy) {
                        Button(
                            onClick = actions.onStopTest,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Text(
                                text = "⏹ Стоп (${ui.testerProgressDone}/${ui.testerProgressTotal})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    } else {
                        Button(
                            onClick = actions.onStartSmartTest,
                            enabled = ui.byeDpiEnabled && !ui.smartRulesChecking,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Text("🧠 Запустить умный подбор", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    if (!ui.minimalMode) {
                        OutlinedButton(
                            onClick = actions.onRunSmartRulesCheckNow,
                            enabled = ui.canRunSmartRulesCheck,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = if (ui.smartRulesChecking) "✨ …" else "✨ Rules",
                                fontSize = 10.5.sp,
                                color = if (ui.canRunSmartRulesCheck) palette.primary else palette.textMuted
                            )
                        }
                    }
                }

                // Компактные переключатели автоматизации
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = "Автоподбор в фоне",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ui.smartModeEnabled) palette.primary else palette.textPrimary
                            )
                            Text(
                                text = "Топ-20: ${ui.top20Keys.size} · ЧС: ${ui.blacklistedKeys.size} · каждые 30м / 8ч",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = ui.smartModeEnabled,
                            onCheckedChange = actions.onToggleSmartMode
                        )
                    }
                    if (!ui.minimalMode) {
                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "✨ Умное обновление Rules",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (ui.smartAutoUpdateRules) palette.primary else palette.textPrimary
                                )
                                Text(
                                    text = "В режиме Правила обновляет rules по скорости/пингу с сохранением версии",
                                    fontSize = 9.sp,
                                    color = palette.textSecondary,
                                    maxLines = 2,
                                    lineHeight = 11.5.sp
                                )
                            }
                            Switch(
                                checked = ui.smartAutoUpdateRules,
                                onCheckedChange = actions.onToggleSmartAutoUpdateRules
                            )
                        }
                    }
                }
            } else {
                // Режим 1: Ручной тест
                Text("Наборы стратегий:", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                val isPoolMode = ui.testerScope == ByeDpiTestScope.ALL || ui.testerScope == ByeDpiTestScope.FAVORITES
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val f = ui.manualFilter
                    val checkItems = listOf(
                        Triple("ВСЕ (${ui.allStrategyCount})", isPoolMode && f.all) {
                            val nextAll = !f.all
                            actions.onChangeScope(ByeDpiTestScope.ALL)
                            actions.onUpdateManualFilter(ByeDpiManualScanFilter(enabled = nextAll, best = nextAll, blacklisted = nextAll))
                        },
                        Triple("ВКЛ", isPoolMode && f.enabled) {
                            actions.onChangeScope(ByeDpiTestScope.ALL)
                            actions.onUpdateManualFilter(f.copy(enabled = !f.enabled))
                        },
                        Triple("ТОП (${ui.top20Keys.size})", isPoolMode && f.best) {
                            actions.onChangeScope(ByeDpiTestScope.ALL)
                            actions.onUpdateManualFilter(f.copy(best = !f.best))
                        },
                        Triple("ЧС (${ui.blacklistedKeys.size})", isPoolMode && f.blacklisted) {
                            actions.onChangeScope(ByeDpiTestScope.ALL)
                            actions.onUpdateManualFilter(f.copy(blacklisted = !f.blacklisted))
                        }
                    )
                    checkItems.forEach { (label, checked, onToggle) ->
                        val isBlackChip = label.startsWith("ЧС")
                        val activeBg = if (isBlackChip) palette.danger.copy(alpha = 0.16f) else palette.primarySoftBg
                        val activeBorder = if (isBlackChip) palette.danger else palette.primary
                        val activeText = if (isBlackChip) palette.danger else palette.primary
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (checked) activeBg else palette.editorBg)
                                .border(1.dp, if (checked) activeBorder else palette.border, RoundedCornerShape(6.dp))
                                .clickable(enabled = !isAnyTesterBusy) { onToggle() }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = (if (checked) "☑ " else "☐ ") + label,
                                fontSize = 10.sp,
                                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                color = if (checked) activeText else palette.textPrimary
                            )
                        }
                    }
                    listOf(
                        ByeDpiTestScope.CURRENT to "Текущая",
                        ByeDpiTestScope.SNI_ONLY to "Только SNI"
                    ).forEach { (mode, label) ->
                        val active = ui.testerScope == mode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable(enabled = !isAnyTesterBusy) { actions.onChangeScope(mode) }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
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

                Text("SNI и замер скорости:", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val sniModes = buildList {
                        if (ui.testerScope != ByeDpiTestScope.SNI_ONLY) {
                            add(ByeDpiTestSniMode.CURRENT to "SNI: Текущий")
                        }
                        add(ByeDpiTestSniMode.ENABLED to "SNI: Вкл (${ui.enabledSniCount})")
                        add(ByeDpiTestSniMode.ALL to "SNI: Все (${ui.sniList.size})")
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
                                .padding(horizontal = 7.dp, vertical = 4.dp)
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

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    listOf(
                        -1 to "Скорость: Выкл",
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
                                .padding(horizontal = 7.dp, vertical = 4.dp)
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
                            else -> "▶ Запустить тест (${ui.plannedRunsCount})"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Единый индикатор прогресса и статуса (без дублирования)
            if (isAnyTesterBusy && ui.testerProgressTotal > 0) {
                LinearProgressIndicator(
                    progress = { (ui.testerProgressDone.toFloat() / ui.testerProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = if (ui.testerSpeedPhase) palette.warning else palette.primary,
                    trackColor = palette.border
                )
            } else if (ui.smartWatchdogRunning) {
                if (ui.smartWatchdogTotal > 0) {
                    LinearProgressIndicator(
                        progress = { (ui.smartWatchdogDone.toFloat() / ui.smartWatchdogTotal.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = palette.primary,
                        trackColor = palette.border
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = palette.primary,
                        trackColor = palette.border
                    )
                }
            } else if (ui.smartRulesChecking) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = palette.primary,
                    trackColor = palette.border
                )
            }

            val singleStatusLine = when {
                isAnyTesterBusy -> if (ui.smartLiveLeaderLabel.isNotBlank()) {
                    "⚡ На лету: ${ui.smartLiveLeaderLabel} · ${ui.testerProgressDone}/${ui.testerProgressTotal}"
                } else ui.testerCurrentLabel
                ui.smartWatchdogRunning || ui.smartWatchdogStatus.isNotBlank() -> ui.smartWatchdogStatus
                ui.smartRulesChecking -> ui.testerCurrentLabel.ifBlank { "✨ Сравнение маршрутов Rules..." }
                ui.smartLiveLeaderLabel.isNotBlank() -> "✓ Лучшая по приоритетам: ${ui.smartLiveLeaderLabel}"
                ui.testerCurrentLabel.isNotBlank() -> ui.testerCurrentLabel
                else -> ""
            }
            if (singleStatusLine.isNotBlank()) {
                Text(
                    text = singleStatusLine,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = when {
                        isAnyTesterBusy || ui.smartWatchdogRunning || ui.smartRulesChecking -> palette.primary
                        ui.smartWatchdogStatus.startsWith("⚠") -> palette.warning
                        ui.smartLiveLeaderLabel.isNotBlank() -> palette.success
                        else -> palette.textSecondary
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Результаты тестирования сразу ниже (без лишнего аккордеона)
        ByeDpiTestResultsSubSection(
            palette = palette,
            ui = ui,
            savedAtLabel = savedAtLabel,
            actions = actions
        )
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

    var siteFilterExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = buildString {
                    append("📊 Результаты")
                    if (savedAtLabel.isNotBlank()) append(" · $savedAtLabel")
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            if (!isAnyTesterBusy && (ui.testerGroupedResults.isNotEmpty() || ui.testerSniSummaries.isNotEmpty())) {
                Text(
                    text = "Очистить",
                    fontSize = 10.sp,
                    color = palette.danger,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { actions.onClearTestResults() }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }

        if (ui.testerGroupedResults.isEmpty() && ui.testerSniSummaries.isEmpty() && ui.blacklistedRecords.isEmpty()) {
                Text(
                    text = "Пока нет сохранённых результатов. Запустите тестирование — итоги и 3-скановая история автоматически сохранятся.",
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
                        0 to "Стратегии (${filteredSortedResults.size})",
                        1 to "SNI (${ui.testerSniSummaries.size})",
                        2 to "⛔ ЧС (${ui.blacklistedRecords.size})"
                    ).forEach { (idx, label) ->
                        val active = ui.testerResultTab == idx
                        val activeBg = if (idx == 2) palette.danger else palette.primary
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) activeBg else palette.surface)
                                .border(1.dp, if (active) activeBg else palette.border, RoundedCornerShape(6.dp))
                                .clickable { actions.onChangeResultTab(idx) }
                                .padding(horizontal = 5.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 9.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else if (idx == 2 && ui.blacklistedRecords.isNotEmpty()) palette.danger else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!isAnyTesterBusy && (ui.testerGroupedResults.isNotEmpty() || ui.testerSniSummaries.isNotEmpty())) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .clickable { actions.onClearTestResults() }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text("✕", fontSize = 10.sp, color = palette.danger)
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
                                    .background(if (active) palette.primarySoftBg else palette.editorBg)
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
                        if (allTestedDomains.isNotEmpty()) {
                            val hasSiteFilter = ui.testerRequiredSites.isNotEmpty()
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (hasSiteFilter || siteFilterExpanded) palette.primarySoftBg else palette.editorBg)
                                    .border(1.dp, if (hasSiteFilter || siteFilterExpanded) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { siteFilterExpanded = !siteFilterExpanded }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "🔍 Сайты" + (if (hasSiteFilter) " (${ui.testerRequiredSites.size})" else "") + if (siteFilterExpanded) " ▴" else " ▾",
                                    fontSize = 10.sp,
                                    fontWeight = if (hasSiteFilter) FontWeight.Bold else FontWeight.Normal,
                                    color = if (hasSiteFilter || siteFilterExpanded) palette.primary else palette.textSecondary
                                )
                            }
                        }
                    }

                    if (allTestedDomains.isNotEmpty() && (siteFilterExpanded || ui.testerRequiredSites.isNotEmpty())) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Оставить стратегии, пробившие сайты:",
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
                        val activeTiers = ui.smartPriorityGroups.filter { it.isNotEmpty() }
                        filteredSortedResults.forEachIndexed { idx, group ->
                            val run = activeRunForGroup(group)
                            val isExpanded = ui.testerExpandedKey == group.strategyKey
                            val histRec = ui.historyStore.records[group.strategyKey]
                            val isBlacklisted = group.strategyKey in ui.blacklistedKeys
                            val isTop20 = group.strategyKey in ui.top20Keys
                            val scoreColor = when {
                                run.scorePercent >= 75 -> palette.success
                                run.scorePercent >= 40 -> palette.warning
                                else -> palette.danger
                            }
                            val isSpeedBusy = ui.testerSpeedTestingKey == "${group.strategyKey}::${run.sni.lowercase()}" ||
                                ui.testerSpeedTestingKey == group.strategyKey
                            val hasSpeed = run.speedTest != null && run.speedTest.ok && !run.speedTest.youtubeStalled
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(6.dp))
                                    .border(
                                        1.dp,
                                        when {
                                            isBlacklisted -> palette.danger.copy(alpha = 0.65f)
                                            isExpanded -> palette.primary.copy(alpha = 0.7f)
                                            else -> palette.border.copy(alpha = 0.7f)
                                        },
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { actions.onToggleExpandedResultKey(group.strategyKey) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "#${idx + 1} ${group.title}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (isBlacklisted) {
                                                Text(
                                                    text = "⛔ ЧС",
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.danger,
                                                    modifier = Modifier
                                                        .background(palette.danger.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            } else if (isTop20) {
                                                Text(
                                                    text = "⭐ Топ-20",
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.primary,
                                                    modifier = Modifier
                                                        .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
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
                                        if (activeTiers.isNotEmpty()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                activeTiers.forEachIndexed { tIdx, tier ->
                                                    val hits = run.targetHitsCount(tier)
                                                    val tCol = when {
                                                        hits >= tier.size -> palette.success
                                                        hits > 0 -> palette.warning
                                                        else -> palette.danger
                                                    }
                                                    Text(
                                                        text = "П${tIdx + 1}: $hits/${tier.size}",
                                                        fontSize = 8.5.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = tCol,
                                                        modifier = Modifier
                                                            .background(tCol.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                        if (histRec != null && histRec.lastScans.isNotEmpty()) {
                                            Text(
                                                text = "История (${histRec.lastScans.size}): ${histRec.summary3ScansLabel()}",
                                                fontSize = 8.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = palette.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (hasSpeed) palette.success.copy(alpha = 0.14f) else palette.editorBg)
                                            .border(
                                                1.dp,
                                                if (hasSpeed) palette.success.copy(alpha = 0.55f) else palette.border,
                                                RoundedCornerShape(5.dp)
                                            )
                                            .clickable(enabled = !isAnyTesterBusy) { actions.onRunSingleSpeedTest(group, run) }
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                isSpeedBusy -> "⚡ Замер…"
                                                run.speedTest != null -> "⚡ Скорость ↻"
                                                else -> "⚡ Скорость"
                                            },
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (hasSpeed) palette.success else palette.primary
                                        )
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
                                    if (histRec != null && histRec.lastScans.isNotEmpty()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(palette.editorBg, RoundedCornerShape(5.dp))
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Последние ${histRec.lastScans.size} сканирований (сбоев подряд: ${histRec.consecutiveFails}):",
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.textSecondary
                                                )
                                                Text(
                                                    text = if (isBlacklisted) "↩ Из ЧС" else "⛔ В ЧС",
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (isBlacklisted) palette.success else palette.danger,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .clickable { actions.onSetStrategyBlacklisted(group.strategyKey, !isBlacklisted) }
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                            histRec.lastScans.forEachIndexed { sIdx, sc ->
                                                val dt = runCatching {
                                                    SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(sc.timestampMs))
                                                }.getOrDefault("")
                                                Text(
                                                    text = "#${sIdx + 1} $dt (${sc.scanKind.label}): ${sc.shortLabel()} · всего ${sc.passed}/${sc.total}",
                                                    fontSize = 8.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = if (sc.passedPrimaryTier) palette.success else palette.textMuted
                                                )
                                            }
                                        }
                                    }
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
                } else if (ui.testerResultTab == 1) {
                    if (ui.testerSniSummaries.isEmpty()) {
                        Text(
                            text = "Нет данных по SNI (протестируйте стратегии с -n или режим «Только SNI»).",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    } else {
                        ui.testerSniSummaries.forEachIndexed { idx, item ->
                            ByeDpiSniRatingCard(
                                index = idx,
                                item = item,
                                palette = palette,
                                ui = ui,
                                isAnyTesterBusy = isAnyTesterBusy,
                                actions = actions
                            )
                        }
                    }
                } else {
                    Text(
                        text = "В Чёрный список автоматически попадают стратегии, не достигшие приоритетных целей 3 сканирования подряд. Авто-тесты их пропускают; при прохождении вручную или возврате они снова активны.",
                        fontSize = 9.5.sp,
                        color = palette.textMuted
                    )
                    if (ui.blacklistedRecords.isEmpty()) {
                        Text(
                            text = "Чёрный список пуст.",
                            fontSize = 10.sp,
                            color = palette.success
                        )
                    } else {
                        ui.blacklistedRecords.forEach { rec ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(6.dp))
                                    .border(1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = "⛔ ${rec.title}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.danger,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (rec.blacklistReason.isNotBlank()) {
                                            Text(
                                                text = rec.blacklistReason,
                                                fontSize = 9.sp,
                                                color = palette.textSecondary
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.success.copy(alpha = 0.14f))
                                            .border(1.dp, palette.success.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                            .clickable { actions.onSetStrategyBlacklisted(rec.strategyKey, false) }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text("↩ Вернуть из ЧС", fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = palette.success)
                                    }
                                }
                                Text(
                                    text = rec.templateArgs,
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                rec.lastScans.forEachIndexed { sIdx, sc ->
                                    val dt = runCatching {
                                        SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(sc.timestampMs))
                                    }.getOrDefault("")
                                    Text(
                                        text = "Скан #${sIdx + 1} $dt (${sc.scanKind.label}): ${sc.shortLabel()} · всего ${sc.passed}/${sc.total}",
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByeDpiSniRatingCard(
    index: Int,
    item: ByeDpiSniSummaryItem,
    palette: MwPalette,
    ui: DashboardByeDpiUiState,
    isAnyTesterBusy: Boolean,
    actions: DashboardByeDpiActions
) {
    val isSelectedSni = item.sni.equals(ui.byeDpiSni, ignoreCase = true)
    val isEnabledSni = item.sni.lowercase() !in ui.disabledSniSet
    val isExpanded = ui.testerExpandedSniKey?.equals(item.sni, ignoreCase = true) == true
    val sniRuns = remember(ui.testerGroupedResults, item.sni) {
        ui.testerGroupedResults
            .flatMap { grp ->
                grp.sniResults
                    .filter { it.sni.equals(item.sni, ignoreCase = true) }
                    .map { run -> grp to run }
            }
            .sortedWith(
                compareByDescending<Pair<ByeDpiStrategyGroupResult, ByeDpiStrategyTestResult>> { it.second.scorePercent }
                    .thenByDescending { speedRankScoreForByeDpi(it.second.speedTest) }
                    .thenBy { val l = it.second.avgLatencyMs; if (l <= 0L) Long.MAX_VALUE else l }
            )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelectedSni) palette.primarySoftBg else palette.surface, RoundedCornerShape(6.dp))
            .border(
                1.dp,
                when {
                    isSelectedSni -> palette.primary
                    isExpanded -> palette.primary.copy(alpha = 0.65f)
                    else -> palette.border.copy(alpha = 0.7f)
                },
                RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { actions.onToggleExpandedSniKey(item.sni) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "#${index + 1} ${item.sni} ${if (isExpanded) "▴" else "▾"}",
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
                    .background(if (isEnabledSni) palette.success.copy(alpha = 0.14f) else palette.editorBg)
                    .border(
                        1.dp,
                        if (isEnabledSni) palette.success.copy(alpha = 0.55f) else palette.border,
                        RoundedCornerShape(5.dp)
                    )
                    .clickable { actions.onToggleSniEnabled(item.sni) }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (isEnabledSni) "Вкл" else "Выкл",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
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

        if (isExpanded) {
            HorizontalDivider(color = palette.divider)
            if (sniRuns.isEmpty()) {
                Text(
                    text = "Детали по запускам для этого SNI отсутствуют — запустите новый тест.",
                    fontSize = 9.sp,
                    color = palette.textMuted
                )
            } else {
                sniRuns.forEach { (grp, run) ->
                    val runBusyKey = "${grp.strategyKey}::${run.sni.lowercase()}"
                    val isRunSpeedBusy = ui.testerSpeedTestingKey == runBusyKey || ui.testerSpeedTestingKey == grp.strategyKey
                    val hasRunSpeed = run.speedTest != null && run.speedTest.ok && !run.speedTest.youtubeStalled
                    val runScoreColor = when {
                        run.scorePercent >= 75 -> palette.success
                        run.scorePercent >= 40 -> palette.warning
                        else -> palette.danger
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(5.dp))
                            .border(0.75.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = grp.title,
                                    fontSize = 10.sp,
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
                                    },
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = runScoreColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (hasRunSpeed) palette.success.copy(alpha = 0.14f) else palette.surface)
                                    .border(
                                        1.dp,
                                        if (hasRunSpeed) palette.success.copy(alpha = 0.55f) else palette.border,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable(enabled = !isAnyTesterBusy) { actions.onRunSingleSpeedTest(grp, run) }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = when {
                                        isRunSpeedBusy -> "⚡ Замер…"
                                        run.speedTest != null -> "⚡ Скорость ↻"
                                        else -> "⚡ Скорость"
                                    },
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (hasRunSpeed) palette.success else palette.primary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.primarySoftBg)
                                    .border(1.dp, palette.primary.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                    .clickable {
                                        actions.onApplyStrategyRun(grp.title, run.resolvedArgs, item.sni, "Выбрана «${grp.title}» + SNI ${item.sni}")
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Применить", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                            }
                        }
                        if (run.siteResults.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                run.siteResults.forEach { site ->
                                    val bg = if (site.ok) palette.success.copy(alpha = 0.14f) else palette.danger.copy(alpha = 0.12f)
                                    val fg = if (site.ok) palette.success else palette.danger
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(bg)
                                            .border(0.75.dp, fg.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        val lat = if (site.ok && site.latencyMs > 0L) " ${site.latencyMs}ms" else ""
                                        Text(
                                            text = "${if (site.ok) "✓" else "✕"} ${site.domain}$lat",
                                            fontSize = 8.5.sp,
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
                    val byeProxyColors = LocalProxyColors.current
                    Text(
                        text = ProxyColorPalette.buildColoredSummary(
                            prefix = if (linkedGroups.isEmpty()) "" else "Группы: ",
                            entries = linkedGroups.map { it.name },
                            colorMap = byeProxyColors,
                            isDark = palette.isDark,
                            prefixColor = palette.textMuted,
                            sepColor = palette.textMuted,
                            separator = ", ",
                            emptyText = "Не привязан к группам"
                        ),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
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

private fun speedRankScoreForByeDpi(st: ByeDpiSpeedTestResult?): Int = when {
    st == null -> 0
    st.ok && !st.youtubeStalled && st.effectiveMbps > 0.0 -> (st.effectiveMbps * 10.0).roundToInt().coerceAtLeast(1)
    st.youtubeStalled || st.cdnStalled -> -100
    else -> -50
}

private fun buildByeDpiAggregatedResults(
    entries: List<Pair<ByeDpiTestPlanItem, ByeDpiStrategyTestResult>>,
    smartTargets: List<String> = emptyList(),
    priorityGroups: List<List<String>> = if (smartTargets.isNotEmpty()) listOf(smartTargets) else emptyList()
): Pair<List<ByeDpiStrategyGroupResult>, List<ByeDpiSniSummaryItem>> {
    return ByeDpiTester.aggregateResults(
        entries = entries,
        smartTargets = smartTargets,
        priorityGroups = priorityGroups
    )
}

@Composable
internal fun DashboardByeDpiSection(
    state: CoreUiState,
    palette: MwPalette,
    byeDpiDelayMs: Int?,
    isPingingByeDpi: Boolean,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onByeDpiSummaryChange: (enabled: Boolean, sni: String) -> Unit,
    onPingByeDpi: () -> Unit,
    onToggleGroup: (String, Boolean) -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onCreateGroupForByeDpi: () -> Unit,
    onMutateRulesYaml: (String, String) -> Unit,
    minimalMode: Boolean = false,
    forceExpanded: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var byeDpiBlockExpanded by remember(minimalMode, forceExpanded) {
        mutableStateOf(
            when {
                forceExpanded -> true
                minimalMode -> false
                else -> UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_BLOCK_EXPANDED, false)
            }
        )
    }
    var byeDpiStrategiesExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_STRATEGIES_EXPANDED, false))
    }
    var byeDpiSniExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_SNI_EXPANDED, false))
    }
    var byeDpiTesterExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_TESTER_EXPANDED, false))
    }
    var byeDpiTestSitesExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_TEST_SITES_EXPANDED, false))
    }
    var byeDpiTestResultsExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_TEST_RESULTS_EXPANDED, true))
    }
    var byeDpiArgsExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_ARGS_EXPANDED, false))
    }
    var byeDpiRoutingExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_ROUTING_EXPANDED, false))
    }

    val initialByeDpi = remember { ByeDpiPrefs.load(context) }
    var byeDpiEnabled by remember { mutableStateOf(initialByeDpi.enabled) }
    var byeDpiArgs by remember { mutableStateOf(initialByeDpi.args) }
    var byeDpiSavedArgs by remember { mutableStateOf(initialByeDpi.args) }
    var byeDpiSni by remember { mutableStateOf(initialByeDpi.selectedSni) }
    var byeDpiHint by remember { mutableStateOf("") }

    val testerState = ByeDpiLiveTesterState
    remember {
        testerState.ensureLoaded(context)
        true
    }

    var customPresets by remember { mutableStateOf(ByeDpiPrefs.loadCustomPresets(context)) }
    var syncedPresets by remember { mutableStateOf(ByeDpiPrefs.loadSyncedPresets(context)) }
    var recentPresets by remember { mutableStateOf(ByeDpiPrefs.loadRecentPresets(context)) }
    var enabledPresetKeys by remember { mutableStateOf(ByeDpiPrefs.loadFavoritePresetKeys(context)) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetTitle by remember { mutableStateOf("") }

    var sniList by remember { mutableStateOf(ByeDpiPrefs.loadSniList(context)) }
    var disabledSniSet by remember { mutableStateOf(ByeDpiPrefs.loadDisabledSniSet(context)) }
    var newSniInput by remember { mutableStateOf("") }

    var syncingGithub by remember { mutableStateOf(false) }

    var testSites by remember { mutableStateOf(ByeDpiPrefs.loadTestSites(context)) }
    var newTestSiteInput by remember { mutableStateOf("") }
    var newSmartTargetInput by remember { mutableStateOf("") }

    fun applyByeDpiSettings(enabled: Boolean, args: String, sni: String, message: String) {
        val cleanSni = sni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        val cleanArgs = ByeDpiSettings.applySniToArgs(
            rawArgs = args.trim().ifEmpty { ByeDpiSettings.DEFAULT_ARGS },
            sni = cleanSni,
            injectIfMissing = false
        )
        byeDpiEnabled = enabled
        byeDpiArgs = cleanArgs
        byeDpiSavedArgs = cleanArgs
        byeDpiSni = cleanSni
        onByeDpiSummaryChange(enabled, cleanSni)
        ByeDpiPrefs.save(context, ByeDpiSettings(enabled = enabled, args = cleanArgs, selectedSni = cleanSni))
        if (state.running) {
            context.startService(
                Intent(context, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_RESTART_BYEDPI)
            )
            byeDpiHint = "$message — перезапуск ByeDPI :10809 без разрыва VPN"
        } else {
            byeDpiHint = "$message — применится при запуске VPN"
        }
    }

    fun triggerGithubSync() {
        if (syncingGithub) return
        syncingGithub = true
        byeDpiHint = "Синхронизация стратегий и списков с GitHub (romanvht/ByeByeDPI)..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                ByeDpiPrefs.syncFromGithub(context, byeDpiSni)
            }
            syncingGithub = false
            syncedPresets = ByeDpiPrefs.loadSyncedPresets(context)
            sniList = ByeDpiPrefs.loadSniList(context)
            disabledSniSet = ByeDpiPrefs.loadDisabledSniSet(context)
            testSites = ByeDpiPrefs.loadTestSites(context)
            byeDpiHint = res.message
        }
    }

    fun buildStrategyCandidates(scopeMode: ByeDpiTestScope): List<ByeDpiPreset> {
        val currentArgs = byeDpiArgs.ifBlank { ByeDpiSettings.DEFAULT_ARGS }
        val currentPreset = ByeDpiPreset(
            title = "Текущая стратегия",
            description = "Выбранные сейчас аргументы",
            args = currentArgs
        )
        return when (scopeMode) {
            ByeDpiTestScope.CURRENT, ByeDpiTestScope.SNI_ONLY -> listOf(currentPreset)
            ByeDpiTestScope.FAVORITES -> {
                val pool = buildList {
                    add(currentPreset)
                    addAll(customPresets)
                    addAll(ByeDpiSettings.PRESETS)
                    addAll(syncedPresets)
                }.distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
                pool.filter { p ->
                    val resolvedKey = ByeDpiSettings.normalizeStrategyTemplate(p.args)
                    val normResolved = normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, byeDpiSni, false))
                    resolvedKey in enabledPresetKeys ||
                        normResolved in enabledPresetKeys ||
                        ByeDpiSettings.normalizeStrategyTemplate(normResolved) in enabledPresetKeys
                }
            }
            ByeDpiTestScope.ALL -> buildList {
                add(currentPreset)
                addAll(customPresets)
                addAll(ByeDpiSettings.PRESETS)
                addAll(syncedPresets)
            }.distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
        }
    }

    fun resolveTargetSnis(mode: ByeDpiTestSniMode): List<String> {
        val currentSni = byeDpiSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        return when (mode) {
            ByeDpiTestSniMode.CURRENT -> listOf(currentSni)
            ByeDpiTestSniMode.ENABLED -> sniList
                .filter { it.lowercase() !in disabledSniSet }
                .ifEmpty { listOf(currentSni) }
            ByeDpiTestSniMode.ALL -> sniList.ifEmpty { listOf(currentSni) }
        }
    }

    fun buildTestPlan(scopeMode: ByeDpiTestScope, sniMode: ByeDpiTestSniMode): List<ByeDpiTestPlanItem> {
        val candidates = buildStrategyCandidates(scopeMode)
        val effectiveSniMode = if (scopeMode == ByeDpiTestScope.SNI_ONLY && sniMode == ByeDpiTestSniMode.CURRENT) {
            ByeDpiTestSniMode.ENABLED
        } else {
            sniMode
        }
        val targetSnis = resolveTargetSnis(effectiveSniMode)
        val currentSni = byeDpiSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        return buildList {
            for (preset in candidates) {
                val strategyKey = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
                val usesSni = scopeMode == ByeDpiTestScope.SNI_ONLY || ByeDpiSettings.usesFakeSni(preset.args)
                if (usesSni) {
                    for (sni in targetSnis) {
                        val effectiveArgs = if (scopeMode == ByeDpiTestScope.SNI_ONLY && !ByeDpiSettings.usesFakeSni(preset.args)) {
                            ByeDpiSettings.applySniToArgs(preset.args, sni, injectIfMissing = true)
                        } else {
                            preset.args
                        }
                        add(
                            ByeDpiTestPlanItem(
                                strategyKey = strategyKey,
                                title = preset.title,
                                rawArgs = effectiveArgs,
                                sni = sni,
                                usesSni = true
                            )
                        )
                    }
                } else {
                    add(
                        ByeDpiTestPlanItem(
                            strategyKey = strategyKey,
                            title = preset.title,
                            rawArgs = preset.args,
                            sni = currentSni,
                            usesSni = false
                        )
                    )
                }
            }
        }
    }

    val allStrategyCount = remember(byeDpiArgs, customPresets, syncedPresets) {
        buildStrategyCandidates(ByeDpiTestScope.ALL).size
    }
    val enabledStrategyCount = remember(byeDpiArgs, byeDpiSni, customPresets, syncedPresets, enabledPresetKeys) {
        buildStrategyCandidates(ByeDpiTestScope.FAVORITES).size
    }
    val enabledSniCount = remember(sniList, disabledSniSet) {
        sniList.count { it.lowercase() !in disabledSniSet }
    }
    val top20Keys = remember(testerState.historyStore, testerState.smartPriorityGroups) {
        ByeDpiPrefs.computeTop20Records(testerState.historyStore, testerState.smartPriorityGroups, 20)
            .map { it.strategyKey }
            .toSet()
    }
    val blacklistedRecords = remember(testerState.historyStore) {
        testerState.historyStore.records.values
            .filter { it.blacklisted }
            .sortedByDescending { it.latestScan?.timestampMs ?: 0L }
    }
    val blacklistedKeys = remember(blacklistedRecords) {
        blacklistedRecords.map { it.strategyKey }.toSet()
    }

    fun buildManualOrScopedPlan(scopeMode: ByeDpiTestScope, sniMode: ByeDpiTestSniMode): List<ByeDpiTestPlanItem> {
        return if (scopeMode == ByeDpiTestScope.CURRENT || scopeMode == ByeDpiTestScope.SNI_ONLY) {
            buildTestPlan(scopeMode, sniMode)
        } else {
            val targetSnis = resolveTargetSnis(sniMode)
            ByeDpiTester.buildFilteredManualPlan(
                context = context,
                filter = testerState.manualFilter,
                snis = targetSnis,
                fallbackSni = byeDpiSni
            )
        }
    }

    val plannedRunsCount = remember(
        testerState.scopeMode,
        testerState.sniMode,
        testerState.manualFilter,
        testerState.historyStore,
        byeDpiArgs,
        byeDpiSni,
        customPresets,
        syncedPresets,
        sniList,
        disabledSniSet,
        enabledPresetKeys
    ) {
        buildManualOrScopedPlan(testerState.scopeMode, testerState.sniMode).size
    }

    fun triggerSmartStrategyTest() {
        val currentSni = byeDpiSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        val smartPlan = ByeDpiTester.buildFilteredManualPlan(
            context = context,
            filter = ByeDpiManualScanFilter(enabled = true, best = true, blacklisted = false),
            snis = listOf(currentSni),
            fallbackSni = currentSni
        )
        if (smartPlan.isEmpty()) return
        val tiersNow = testerState.smartPriorityGroups.filter { it.isNotEmpty() }
            .ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
        val targetsNow = tiersNow.flatten().distinct()
        testerState.startConfiguredTest(
            context = context,
            plan = smartPlan,
            sites = (targetsNow + testSites).distinct(),
            fallbackSni = byeDpiSni,
            smartMode = true,
            smartTargetSites = targetsNow,
            priorityGroups = tiersNow,
            scanKind = ByeDpiScanKind.MANUAL,
            countsForBlacklist = true,
            onLiveBestStrategy = { title, resolvedArgs, targetSni, hits, total, _, isFinal ->
                if (isFinal) {
                    recentPresets = ByeDpiPrefs.recordRecentPreset(context, title, resolvedArgs)
                }
                val msg = if (isFinal) {
                    "🧠 Умный выбор: $title (П1 $hits/$total)"
                } else {
                    "⚡ На лету: $title (П1 $hits/$total)"
                }
                applyByeDpiSettings(true, resolvedArgs, targetSni, msg)
            }
        )
    }

    LaunchedEffect(state.byeDpiStrategyRevision) {
        if (state.byeDpiStrategyRevision > 0L) {
            val fresh = ByeDpiPrefs.load(context)
            byeDpiEnabled = fresh.enabled
            byeDpiArgs = fresh.args
            byeDpiSavedArgs = fresh.args
            byeDpiSni = fresh.selectedSni
            recentPresets = ByeDpiPrefs.loadRecentPresets(context)
            testerState.reloadFromCache(context)
            onByeDpiSummaryChange(fresh.enabled, fresh.selectedSni)
        }
    }

    LaunchedEffect(byeDpiEnabled, testerState.smartModeEnabled, testerState.smartAutoTested, state.running, minimalMode) {
        // В Минимальном режиме первичный автоподбор стратегий запускается автоматически при старте VPN (MwVpnService).
        // Когда VPN уже запущен, универсальный сторож MwVpnService работает во всех режимах.
        val handledByServiceWatchdog = state.running || minimalMode
        if (!handledByServiceWatchdog &&
            byeDpiEnabled &&
            testerState.smartModeEnabled &&
            !testerState.smartAutoTested &&
            !testerState.running &&
            !state.byeDpiSmartAutoRunning
        ) {
            triggerSmartStrategyTest()
        }
    }

    fun notifySmartWatchdogCheck() {
        if (state.running) {
            context.startService(
                Intent(context, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_SMART_WATCHDOG_CHECK)
            )
        }
    }

    DashboardByeDpiConnectionCard(
        state = state,
        palette = palette,
        ui = DashboardByeDpiUiState(
            byeDpiEnabled = byeDpiEnabled,
            byeDpiArgs = byeDpiArgs,
            byeDpiSavedArgs = byeDpiSavedArgs,
            byeDpiSni = byeDpiSni,
            byeDpiHint = byeDpiHint,
            byeDpiBlockExpanded = byeDpiBlockExpanded,
            byeDpiStrategiesExpanded = byeDpiStrategiesExpanded,
            byeDpiSniExpanded = byeDpiSniExpanded,
            byeDpiTesterExpanded = byeDpiTesterExpanded,
            byeDpiTestSitesExpanded = byeDpiTestSitesExpanded,
            byeDpiTestResultsExpanded = byeDpiTestResultsExpanded,
            byeDpiArgsExpanded = byeDpiArgsExpanded,
            byeDpiRoutingExpanded = byeDpiRoutingExpanded,
            customPresets = customPresets,
            syncedPresets = syncedPresets,
            recentPresets = recentPresets,
            enabledPresetKeys = enabledPresetKeys,
            sniList = sniList,
            disabledSniSet = disabledSniSet,
            sniTestStatsMap = testerState.sniTestStatsMap,
            newSniInput = newSniInput,
            testSites = testSites,
            newTestSiteInput = newTestSiteInput,
            allStrategyCount = allStrategyCount,
            enabledStrategyCount = enabledStrategyCount,
            enabledSniCount = enabledSniCount,
            plannedRunsCount = plannedRunsCount,
            testerRunning = testerState.running,
            testerSpeedPhase = testerState.speedPhase,
            testerSpeedTestingKey = testerState.speedTestingKey,
            testerScope = testerState.scopeMode,
            testerSniMode = testerState.sniMode,
            testerSpeedTestEnabled = testerState.speedTestEnabled,
            testerSpeedTestTopN = testerState.speedTestTopN,
            testerResultTab = testerState.resultTab,
            testerResultSort = testerState.resultSort,
            testerRequiredSites = testerState.requiredSites,
            testerProgressDone = testerState.progressDone,
            testerProgressTotal = testerState.progressTotal,
            testerCurrentLabel = testerState.currentLabel,
            testerGroupedResults = testerState.groupedResults,
            testerSniSummaries = testerState.sniSummaries,
            testerSavedAtMs = testerState.savedAtMs,
            testerExpandedKey = testerState.expandedKey,
            testerExpandedSniKey = testerState.expandedSniKey,
            testerSelectedSniByStrategy = testerState.selectedSniByStrategy,
            syncingGithub = syncingGithub,
            byeDpiDelayMs = byeDpiDelayMs,
            isPingingByeDpi = isPingingByeDpi,
            detailedProxyGroups = detailedProxyGroups,
            rulesYaml = rulesYaml,
            minimalMode = minimalMode,
            smartModeEnabled = testerState.smartModeEnabled,
            smartAutoUpdateRules = testerState.smartAutoUpdateRules,
            smartRulesChecking = testerState.smartRulesChecking,
            canRunSmartRulesCheck = state.running && state.routingMode == RoutingMode.RULE && byeDpiEnabled && !testerState.running && !testerState.smartRulesChecking,
            smartPriorityGroups = testerState.smartPriorityGroups,
            smartTargets = testerState.smartTargets,
            smartLiveLeaderLabel = testerState.liveBestLabel,
            smartWatchdogRunning = state.byeDpiSmartAutoRunning,
            smartWatchdogStatus = state.byeDpiSmartStatus,
            smartWatchdogDone = state.byeDpiLiveTestProgressDone,
            smartWatchdogTotal = state.byeDpiLiveTestProgressTotal,
            newSmartTargetInput = newSmartTargetInput,
            manualFilter = testerState.manualFilter,
            historyStore = testerState.historyStore,
            top20Keys = top20Keys,
            blacklistedKeys = blacklistedKeys,
            blacklistedRecords = blacklistedRecords
        ),
        actions = DashboardByeDpiActions(
            onToggleBlockExpanded = { next ->
                byeDpiBlockExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_BLOCK_EXPANDED, next)
            },
            onToggleStrategiesExpanded = { next ->
                byeDpiStrategiesExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_STRATEGIES_EXPANDED, next)
            },
            onToggleSniExpanded = { next ->
                byeDpiSniExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_SNI_EXPANDED, next)
            },
            onToggleTesterExpanded = { next ->
                byeDpiTesterExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TESTER_EXPANDED, next)
            },
            onToggleTestSitesExpanded = { next ->
                byeDpiTestSitesExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TEST_SITES_EXPANDED, next)
            },
            onToggleTestResultsExpanded = { next ->
                byeDpiTestResultsExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TEST_RESULTS_EXPANDED, next)
            },
            onToggleArgsExpanded = { next ->
                byeDpiArgsExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_ARGS_EXPANDED, next)
            },
            onToggleRoutingExpanded = { next ->
                byeDpiRoutingExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_ROUTING_EXPANDED, next)
            },
            onArgsChange = { byeDpiArgs = it },
            onApplySettings = { en, a, s, msg ->
                applyByeDpiSettings(enabled = en, args = a, sni = s, message = msg)
            },
            onSelectPreset = { preset ->
                val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                recentPresets = ByeDpiPrefs.recordRecentPreset(context, preset.title, resolved)
                applyByeDpiSettings(true, resolved, byeDpiSni, "Пресет «${preset.title}»")
            },
            onTogglePresetEnabled = { resolvedArgs ->
                enabledPresetKeys = ByeDpiPrefs.toggleFavoritePreset(context, resolvedArgs)
            },
            onSetAllStrategiesEnabled = { enableAll ->
                val keys = if (enableAll) {
                    (customPresets + ByeDpiSettings.PRESETS + syncedPresets)
                        .map { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
                        .distinct()
                } else {
                    emptyList()
                }
                enabledPresetKeys = ByeDpiPrefs.saveFavoritePresetKeys(context, keys)
            },
            onDeleteCustomPreset = { title ->
                customPresets = ByeDpiPrefs.deleteCustomPreset(context, title)
            },
            onNewSniInputChange = { newSniInput = it },
            onAddCustomSni = { candidate ->
                sniList = ByeDpiPrefs.addCustomSni(context, candidate)
                disabledSniSet = ByeDpiPrefs.loadDisabledSniSet(context)
                val cleanAdded = candidate.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":").trim().lowercase()
                newSniInput = ""
                if (cleanAdded.isNotEmpty()) {
                    applyByeDpiSettings(byeDpiEnabled, byeDpiArgs, cleanAdded, "SNI: $cleanAdded")
                }
            },
            onResetDefaultSniList = {
                sniList = ByeDpiPrefs.resetDefaultSniList(context)
            },
            onInjectDashN = {
                val withDashN = ByeDpiSettings.applySniToArgs(byeDpiArgs, byeDpiSni, injectIfMissing = true)
                applyByeDpiSettings(byeDpiEnabled, withDashN, byeDpiSni, "Вставлен -n $byeDpiSni")
            },
            onToggleSniEnabled = { domain ->
                disabledSniSet = ByeDpiPrefs.toggleSniEnabled(context, domain)
            },
            onSetAllSniEnabled = { enableAll ->
                disabledSniSet = if (enableAll) {
                    ByeDpiPrefs.saveDisabledSniSet(context, emptyList())
                } else {
                    ByeDpiPrefs.saveDisabledSniSet(context, sniList)
                }
            },
            onDeleteCustomSni = { domain, wasSelected ->
                sniList = ByeDpiPrefs.removeSni(context, domain)
                disabledSniSet = ByeDpiPrefs.loadDisabledSniSet(context)
                if (wasSelected) {
                    byeDpiSni = sniList.firstOrNull() ?: ByeDpiSettings.DEFAULT_FAKE_SNI
                    onByeDpiSummaryChange(byeDpiEnabled, byeDpiSni)
                }
            },
            onNewTestSiteInputChange = { newTestSiteInput = it },
            onAddTestSite = { raw ->
                val clean = raw.trim().removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":").lowercase()
                if (clean.contains(".")) {
                    testSites = ByeDpiPrefs.saveTestSites(context, testSites + clean)
                    newTestSiteInput = ""
                }
            },
            onRemoveTestSite = { domain ->
                val updated = testSites.filterNot { it.equals(domain, ignoreCase = true) }
                if (updated.isNotEmpty()) {
                    testSites = ByeDpiPrefs.saveTestSites(context, updated)
                }
            },
            onResetTestSites = {
                testSites = ByeDpiPrefs.resetTestSites(context)
            },
            onChangeScope = { testerState.scopeMode = it },
            onChangeSniMode = { testerState.sniMode = it },
            onToggleSpeedTestEnabled = { enabled ->
                testerState.speedTestEnabled = enabled
                ByeDpiPrefs.saveSpeedTestEnabled(context, enabled)
            },
            onChangeSpeedTestTopN = { topN ->
                testerState.speedTestTopN = topN
                ByeDpiPrefs.saveSpeedTestTopN(context, topN)
            },
            onChangeResultTab = { testerState.resultTab = it },
            onChangeResultSort = { testerState.resultSort = it },
            onToggleRequiredSite = { domain ->
                testerState.requiredSites = if (domain in testerState.requiredSites) testerState.requiredSites - domain else testerState.requiredSites + domain
            },
            onClearRequiredSites = { testerState.requiredSites = emptySet() },
            onToggleExpandedResultKey = { key ->
                testerState.expandedKey = if (testerState.expandedKey == key) null else key
            },
            onToggleExpandedSniKey = { sniKey ->
                testerState.expandedSniKey = if (testerState.expandedSniKey?.equals(sniKey, ignoreCase = true) == true) null else sniKey
            },
            onSelectSniForStrategy = { strategyKey, sni ->
                testerState.selectedSniByStrategy = testerState.selectedSniByStrategy + (strategyKey to sni)
            },
            onRunSingleSpeedTest = { grp, run ->
                testerState.runSingleSpeedTest(context, grp, run, byeDpiSni)
            },
            onStartTest = {
                val plan = buildManualOrScopedPlan(testerState.scopeMode, testerState.sniMode)
                if (plan.isNotEmpty()) {
                    byeDpiTesterExpanded = true
                    UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TESTER_EXPANDED, true)
                    byeDpiTestResultsExpanded = true
                    UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TEST_RESULTS_EXPANDED, true)
                }
                val smartOn = testerState.smartModeEnabled
                val tiersNow = testerState.smartPriorityGroups.filter { it.isNotEmpty() }
                    .ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
                val targetsNow = tiersNow.flatten().distinct()
                testerState.startConfiguredTest(
                    context = context,
                    plan = plan,
                    sites = testSites,
                    fallbackSni = byeDpiSni,
                    smartMode = smartOn,
                    smartTargetSites = if (smartOn) targetsNow else emptyList(),
                    priorityGroups = tiersNow,
                    scanKind = ByeDpiScanKind.MANUAL,
                    countsForBlacklist = true,
                    onLiveBestStrategy = if (smartOn) {
                        { title, resolvedArgs, targetSni, hits, total, _, isFinal ->
                            if (isFinal) {
                                recentPresets = ByeDpiPrefs.recordRecentPreset(context, title, resolvedArgs)
                            }
                            applyByeDpiSettings(
                                true,
                                resolvedArgs,
                                targetSni,
                                if (isFinal) "🧠 Умный выбор: $title (П1 $hits/$total)" else "⚡ На лету: $title (П1 $hits/$total)"
                            )
                        }
                    } else null
                )
            },
            onStopTest = { testerState.stop(context) },
            onClearTestResults = { testerState.clearResults(context) },
            onApplyStrategyRun = { groupTitle, resolvedArgs, targetSni, message ->
                if (testerState.isBusy) testerState.stop(context)
                recentPresets = ByeDpiPrefs.recordRecentPreset(context, groupTitle, resolvedArgs)
                applyByeDpiSettings(true, resolvedArgs, targetSni, message)
            },
            onPingByeDpi = onPingByeDpi,
            onOpenSavePresetDialog = {
                newPresetTitle = ""
                showSavePresetDialog = true
            },
            onTriggerGithubSync = { triggerGithubSync() },
            onToggleGroup = onToggleGroup,
            onEditGroup = onEditGroup,
            onCreateGroupForByeDpi = onCreateGroupForByeDpi,
            onMutateRulesYaml = onMutateRulesYaml,
            onToggleSmartMode = { enabled ->
                testerState.smartModeEnabled = enabled
                ByeDpiPrefs.saveSmartModeEnabled(context, enabled)
                notifySmartWatchdogCheck()
            },
            onToggleSmartAutoUpdateRules = { enabled ->
                testerState.smartAutoUpdateRules = enabled
                ByeDpiPrefs.saveSmartAutoUpdateRules(context, enabled)
            },
            onRunSmartRulesCheckNow = {
                val fallback = testerState.smartTargets.ifEmpty { testSites }
                testerState.runSmartRulesOptimizationNow(context, fallback)
            },
            onSetSmartPriorityGroups = { groups ->
                val saved = ByeDpiPrefs.saveSmartPriorityGroups(context, groups)
                testerState.smartPriorityGroups = saved
                testerState.smartTargets = saved.flatten().distinct()
                notifySmartWatchdogCheck()
            },
            onSetSmartTargets = { list ->
                val saved = ByeDpiPrefs.saveSmartPriorityGroups(context, listOf(list))
                testerState.smartPriorityGroups = saved
                testerState.smartTargets = saved.flatten().distinct()
                notifySmartWatchdogCheck()
            },
            onNewSmartTargetInputChange = { newSmartTargetInput = it },
            onAddSmartTarget = { raw ->
                val clean = ByeDpiSettings.normalizeTargetDomain(raw)
                if (clean.contains(".")) {
                    val curGroups = testerState.smartPriorityGroups.toMutableList()
                    if (curGroups.isEmpty()) curGroups.add(listOf(clean))
                    else curGroups[0] = (curGroups[0] + clean).distinct()
                    val saved = ByeDpiPrefs.saveSmartPriorityGroups(context, curGroups)
                    testerState.smartPriorityGroups = saved
                    testerState.smartTargets = saved.flatten().distinct()
                    newSmartTargetInput = ""
                    notifySmartWatchdogCheck()
                }
            },
            onRemoveSmartTarget = { domain ->
                val updated = testerState.smartPriorityGroups
                    .map { tier -> tier.filterNot { it.equals(domain, ignoreCase = true) } }
                    .filter { it.isNotEmpty() }
                if (updated.isNotEmpty()) {
                    val saved = ByeDpiPrefs.saveSmartPriorityGroups(context, updated)
                    testerState.smartPriorityGroups = saved
                    testerState.smartTargets = saved.flatten().distinct()
                    notifySmartWatchdogCheck()
                }
            },
            onStartSmartTest = { triggerSmartStrategyTest() },
            onUpdateManualFilter = { nextFilter ->
                testerState.manualFilter = nextFilter
            },
            onSetStrategyBlacklisted = { strategyKey, blacklisted ->
                testerState.setStrategyBlacklisted(context, strategyKey, blacklisted)
            }
        )
    )

    if (showSavePresetDialog) {
        CompactModalDialog(
            title = "Сохранить пресет ByeDPI",
            palette = palette,
            onDismiss = { showSavePresetDialog = false },
            footer = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("Отмена") }
                Button(
                    enabled = newPresetTitle.isNotBlank() && byeDpiArgs.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        val title = newPresetTitle.trim()
                        customPresets = ByeDpiPrefs.saveCustomPreset(context, title, byeDpiArgs.trim())
                        byeDpiHint = "Пресет «$title» сохранён"
                        showSavePresetDialog = false
                    }
                ) {
                    Text("Сохранить", color = Color.White)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    byeDpiArgs.trim(),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(6.dp))
                        .padding(8.dp)
                )
                OutlinedTextField(
                    value = newPresetTitle,
                    onValueChange = { newPresetTitle = it },
                    singleLine = true,
                    label = { Text("Название пресета", fontSize = 12.sp) },
                    placeholder = { Text("Например: МТС YouTube 4G", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
internal fun DashboardAddProxyPanel(
    palette: MwPalette,
    unifiedLinkInput: String,
    groupsCount: Int,
    onLinkInputChange: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onScanQr: () -> Unit = {},
    onSubmitLink: () -> Unit,
    onAddManualProxy: () -> Unit,
    onOpenGroupsManager: () -> Unit
) {
    HorizontalDivider(color = palette.divider)
    OutlinedTextField(
        value = unifiedLinkInput,
        onValueChange = onLinkInputChange,
        label = { Text("Ссылка (wdtt://, wg://, vless://, hy2://, trojan://, ss://...)", fontSize = 11.sp) },
        placeholder = { Text("wdtt://... / wg://... / vless://... / hy2://...", fontSize = 11.sp) },
        singleLine = true,
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = palette.textPrimary
        ),
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = onPasteFromClipboard,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
        ) {
            Text("Из буфера", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
        }
        OutlinedButton(
            onClick = onScanQr,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(0.95f)
                .height(34.dp)
        ) {
            Text("📷 QR", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary, maxLines = 1)
        }
        Button(
            enabled = unifiedLinkInput.isNotBlank(),
            onClick = onSubmitLink,
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(1.05f)
                .height(34.dp)
        ) {
            Text("+ По ссылке", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = onAddManualProxy,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
        ) {
            Text("+ Прокси вручную", fontSize = 11.sp, color = palette.primary, maxLines = 1)
        }
        OutlinedButton(
            onClick = onOpenGroupsManager,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
        ) {
            Text("Группы ($groupsCount)", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
        }
    }
}

@Composable
internal fun DashboardProxyGroupsSection(
    state: CoreUiState,
    palette: MwPalette,
    expanded: Boolean,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    activeProxyGroupPreview: List<String>,
    liveGroupsByName: Map<String, LiveProxyGroupInfo>,
    proxyDelays: Map<String, Int>,
    rulesYaml: String,
    expandedRulesGroupName: String?,
    onToggleExpanded: (Boolean) -> Unit,
    onExpandedRulesGroupChange: (String?) -> Unit,
    onCreateGroup: () -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onToggleGroup: (String, Boolean) -> Unit,
    onRefreshLiveProxies: () -> Unit,
    onHint: (String) -> Unit,
    onMutateRulesYaml: (String, String) -> Unit,
    embeddedInTabs: Boolean = false
) {
    val scope = rememberCoroutineScope()
    val showContent = embeddedInTabs || expanded
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (embeddedInTabs) Modifier else Modifier
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp)
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (embeddedInTabs) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Активных групп: ${activeProxyGroupPreview.size}/${detailedProxyGroups.size}",
                    fontSize = 11.sp,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .clickable { onCreateGroup() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("+ Группа", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.primary, maxLines = 1, softWrap = false)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpanded(!expanded) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Группы прокси (${activeProxyGroupPreview.size}/${detailedProxyGroups.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    if (!expanded) {
                        val grpHeaderColors = LocalProxyColors.current
                        Text(
                            text = ProxyColorPalette.buildColoredSummary(
                                entries = activeProxyGroupPreview,
                                colorMap = grpHeaderColors,
                                isDark = palette.isDark,
                                prefixColor = palette.textSecondary,
                                sepColor = palette.textMuted,
                                separator = " · ",
                                emptyText = "Нет активных групп — раскройте для настройки"
                            ),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                            .clickable { onCreateGroup() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("+ Группа", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.primary, maxLines = 1, softWrap = false)
                    }
                    Text(
                        text = if (expanded) "Свернуть ▴" else "Развернуть ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (showContent) {
            if (!embeddedInTabs) HorizontalDivider(color = palette.divider)
            if (detailedProxyGroups.isEmpty()) {
                Text(
                    text = "Группы (proxy-groups) не найдены в конфиге.",
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            } else {
                val proxyColors = LocalProxyColors.current
                detailedProxyGroups.forEach { grp ->
                    val grpColor = ProxyColorPalette.colorFor(grp.name, proxyColors, palette.isDark)
                    val liveGrp = liveGroupsByName[grp.name]
                    val grpRulesCount = remember(rulesYaml, grp.name) {
                        ProxyLinkParser.extractRulesForConnection(rulesYaml, grp.name, emptyList()).size
                    }
                    val isRulesExpanded = expandedRulesGroupName == grp.name
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (embeddedInTabs) palette.editorBg else palette.surface, RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                if (isRulesExpanded) grpColor else if (grp.enabled) grpColor.copy(alpha = 0.55f) else palette.border.copy(alpha = 0.7f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = grp.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (grp.enabled) grpColor else palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = grp.type.ifBlank { "select" },
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = grpColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .background(grpColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                                val briefNodes = remember(liveGrp, grp.members) {
                                    buildList {
                                        if (liveGrp != null && liveGrp.now.isNotBlank()) add("Сейчас: ${liveGrp.now}")
                                        addAll(grp.members.take(4))
                                    }
                                }
                                Text(
                                    text = ProxyColorPalette.buildColoredSummary(
                                        prefix = if (liveGrp != null && liveGrp.now.isNotBlank()) "" else "Узлы (${grp.members.size}): ",
                                        entries = briefNodes,
                                        colorMap = proxyColors,
                                        isDark = palette.isDark,
                                        prefixColor = palette.textMuted,
                                        sepColor = palette.textMuted,
                                        separator = " · ",
                                        suffix = (if (grp.members.size > 4) " (+${grp.members.size - 4})" else "") +
                                            if (grpRulesCount > 0) " · правил: $grpRulesCount" else ""
                                    ),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .clickable { onEditGroup(grp) },
                                contentAlignment = Alignment.Center
                            ) {
                                MwVectorIcon(kind = "settings", color = palette.primary, size = 14.dp)
                            }
                            Switch(
                                checked = grp.enabled,
                                onCheckedChange = { checked -> onToggleGroup(grp.name, checked) }
                            )
                        }

                        if (state.running && liveGrp != null && liveGrp.selectable && liveGrp.all.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                liveGrp.all.forEach { node ->
                                    val isActiveNode = node == liveGrp.now
                                    val nodeColor = ProxyColorPalette.colorFor(node, proxyColors, palette.isDark)
                                    val dMs = proxyDelays[node]
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (isActiveNode) nodeColor else nodeColor.copy(alpha = 0.12f))
                                            .border(
                                                1.dp,
                                                if (isActiveNode) nodeColor else nodeColor.copy(alpha = 0.45f),
                                                RoundedCornerShape(5.dp)
                                            )
                                            .clickable(enabled = !isActiveNode) {
                                                scope.launch {
                                                    val err = withContext(Dispatchers.IO) { CoreBridge.selectProxy(grp.name, node) }
                                                    if (err.isBlank()) {
                                                        CoreState.appendLog("INFO", "Proxy", "Группа ${grp.name} → $node (без перезапуска)")
                                                        onRefreshLiveProxies()
                                                    } else {
                                                        onHint("Ошибка выбора ${grp.name}: $err")
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        val suffix = if (dMs != null && dMs > 0) " ${dMs}ms" else ""
                                        Text(
                                            text = "$node$suffix",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = if (isActiveNode) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isActiveNode) Color.White else nodeColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        if (isRulesExpanded) {
                            HorizontalDivider(color = palette.divider)
                            ConnectionRulesPanel(
                                proxyName = grp.name,
                                detailedProxyGroups = detailedProxyGroups,
                                rulesYaml = rulesYaml,
                                palette = palette,
                                onMutateRulesYaml = onMutateRulesYaml
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DashboardStandaloneProxiesSection(
    palette: MwPalette,
    expanded: Boolean,
    proxiesBlockExpanded: Boolean,
    nonPwdttYamlProxies: List<ProxyYamlEntry>,
    rulesYaml: String = "",
    proxyDelays: Map<String, Int>,
    pingingProxies: Set<String>,
    onToggleExpanded: (Boolean) -> Unit,
    onPingProxy: (String) -> Unit,
    onCopyLink: (ProxyYamlEntry) -> Unit = {},
    onShowQr: (ProxyYamlEntry) -> Unit = {},
    onEditProxy: (ProxyYamlEntry) -> Unit,
    onDeleteProxy: (ProxyYamlEntry) -> Unit,
    onToggleProxy: (ProxyYamlEntry, Boolean) -> Unit,
    embeddedInTabs: Boolean = false
) {
    val activeStandalone = remember(nonPwdttYamlProxies) {
        nonPwdttYamlProxies.filter { it.enabled }
    }
    val showList = embeddedInTabs || expanded
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (embeddedInTabs) Modifier else Modifier
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp)
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (!embeddedInTabs) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpanded(!expanded) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Отдельные прокси (${activeStandalone.size}/${nonPwdttYamlProxies.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    if (!expanded) {
                        val standaloneHeaderColors = LocalProxyColors.current
                        Text(
                            text = ProxyColorPalette.buildColoredSummary(
                                entries = activeStandalone.map { "${it.name} (${it.type})" },
                                colorMap = standaloneHeaderColors,
                                isDark = palette.isDark,
                                prefixColor = palette.textSecondary,
                                sepColor = palette.textMuted,
                                separator = " · ",
                                emptyText = "Нет активных отдельных прокси"
                            ),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = if (expanded) "Свернуть ▴" else "Развернуть ▾",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        if (showList) {
            if (!embeddedInTabs) HorizontalDivider(color = palette.divider)
            if (nonPwdttYamlProxies.isEmpty()) {
                Text(
                    text = "Прокси не найдены. Нажмите «+ Добавить», чтобы импортировать ссылку или QR.",
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            } else {
                nonPwdttYamlProxies.forEach { entry ->
                    val rulesCount = remember(rulesYaml, entry.name) {
                        ProxyLinkParser.extractRulesForConnection(rulesYaml, entry.name, emptyList()).size
                    }
                    DashboardYamlProxyRow(
                        entry = entry,
                        palette = palette,
                        proxiesBlockExpanded = proxiesBlockExpanded,
                        rulesCount = rulesCount,
                        delayMs = proxyDelays[entry.name],
                        isTestingDelay = entry.name in pingingProxies,
                        onPing = { onPingProxy(entry.name) },
                        onCopyLink = { onCopyLink(entry) },
                        onShowQr = { onShowQr(entry) },
                        onEdit = { onEditProxy(entry) },
                        onDelete = { onDeleteProxy(entry) },
                        onToggleEnabled = { checked -> onToggleProxy(entry, checked) }
                    )
                }
            }
        }
    }
}
