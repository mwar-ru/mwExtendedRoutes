@file:OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package ru.mwar.extendedroutes.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import java.awt.event.KeyEvent as AwtKeyEvent
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Реестр горячих клавиш на уровне окна Compose Desktop (Window.onPreviewKeyEvent).
 * Гарантирует работу Ctrl+F / Ctrl+H / Ctrl+S / Ctrl+Z / Ctrl+Y / Esc даже когда ни одно
 * поле ввода не держит фокус (например, сразу после закрытия панели поиска клавишей Esc).
 */
object DesktopShortcutRegistry {
    @Volatile
    var onWindowPreviewKeyEvent: ((KeyEvent) -> Boolean)? = null
}

data class DesktopYamlMatch(
    val section: Int,
    val range: IntRange
)

data class DesktopYamlUndoSnapshot(
    val f1: TextFieldValue,
    val f2: TextFieldValue,
    val f3: TextFieldValue,
    val unified: TextFieldValue = TextFieldValue(""),
    val focusedSection: Int,
    val isSplitMode: Boolean = true
)

data class DesktopTopologyPendingReroute(
    val rightKey: String,
    val targetValue: String,
    val isProcess: Boolean,
    val oldChainPaths: Set<String>,
    val newTargetProxy: String,
    val newLeftChainHint: String,
    val summary: String,
    val appliedHot: Boolean = false
)

data class DesktopRuleArgContext(
    val lineStart: Int,
    val argIndex: Int, // 1 = тип правила, 3 = цель/прокси/группа
    val tokenStart: Int,
    val tokenEnd: Int,
    val currentToken: String
)

private val DESKTOP_RULE_TYPE_SUGGESTIONS = listOf(
    "DOMAIN-SUFFIX",
    "DOMAIN-KEYWORD",
    "DOMAIN",
    "PROCESS-NAME",
    "PROCESS-PATH",
    "IP-CIDR",
    "IP-CIDR6",
    "GEOIP",
    "GEOSITE",
    "DST-PORT",
    "MATCH"
)

private val DESKTOP_RULES_HEADER_RX = Regex("^rules\\s*:", RegexOption.MULTILINE)

private fun detectDesktopRuleArgumentContext(text: String, cursor: Int): DesktopRuleArgContext? {
    if (cursor < 0 || cursor > text.length) return null
    val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
    val lineEnd = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
    if (lineStart > lineEnd) return null

    val hasRulesHeader = DESKTOP_RULES_HEADER_RX.containsMatchIn(text)
    if (hasRulesHeader) {
        var inRulesSection = false
        var scanIdx = 0
        while (scanIdx < lineStart) {
            val nl = text.indexOf('\n', scanIdx).let { if (it < 0 || it > lineStart) lineStart else it }
            val prevLine = text.substring(scanIdx, nl)
            val trimmedPrev = prevLine.trimStart()
            val indent = prevLine.length - trimmedPrev.length
            if (trimmedPrev.isNotEmpty() && !trimmedPrev.startsWith("#")) {
                if (indent == 0 && trimmedPrev.startsWith("rules:")) {
                    inRulesSection = true
                } else if (indent == 0 && trimmedPrev.contains(":") && !trimmedPrev.startsWith("-")) {
                    inRulesSection = false
                }
            }
            scanIdx = nl + 1
        }
        if (!inRulesSection) return null
    }

    val line = text.substring(lineStart, lineEnd)
    var rel = 0
    while (rel < line.length && (line[rel] == ' ' || line[rel] == '\t')) rel++
    if (rel < line.length && line[rel] == '#') {
        rel++
        while (rel < line.length && (line[rel] == ' ' || line[rel] == '\t')) rel++
    }
    if (rel >= line.length || line[rel] != '-') return null
    rel++
    if (rel >= line.length || (line[rel] != ' ' && line[rel] != '\t')) return null
    while (rel < line.length && (line[rel] == ' ' || line[rel] == '\t')) rel++

    val payloadStart = lineStart + rel
    if (cursor < payloadStart) return null

    var payloadEnd = lineEnd
    var inQuotes = false
    var quoteChar = '\u0000'
    var k = rel
    while (k < line.length) {
        val ch = line[k]
        if (inQuotes) {
            if (ch == quoteChar) inQuotes = false
        } else if (ch == '"' || ch == '\'') {
            inQuotes = true
            quoteChar = ch
        } else if (ch == '#' && (k == rel || line[k - 1] == ' ' || line[k - 1] == '\t')) {
            payloadEnd = lineStart + k
            break
        }
        k++
    }
    if (cursor > payloadEnd) return null
    if (!hasRulesHeader && !text.substring(payloadStart, payloadEnd).contains(',')) return null

    val rawStarts = mutableListOf<Int>()
    val rawEnds = mutableListOf<Int>()
    var segStart = payloadStart
    for (p in payloadStart until payloadEnd) {
        if (text[p] == ',') {
            rawStarts.add(segStart)
            rawEnds.add(p)
            segStart = p + 1
        }
    }
    rawStarts.add(segStart)
    rawEnds.add(payloadEnd)

    fun makeCtx(segIdx: Int, argIndex: Int): DesktopRuleArgContext {
        var tStart = rawStarts[segIdx]
        var tEnd = rawEnds[segIdx]
        while (tStart < tEnd && (text[tStart] == ' ' || text[tStart] == '\t')) tStart++
        while (tEnd > tStart && (text[tEnd - 1] == ' ' || text[tEnd - 1] == '\t')) tEnd--
        return DesktopRuleArgContext(
            lineStart = lineStart,
            argIndex = argIndex,
            tokenStart = tStart,
            tokenEnd = tEnd,
            currentToken = text.substring(tStart, tEnd)
        )
    }

    if (cursor in rawStarts[0]..rawEnds[0]) {
        return makeCtx(0, 1)
    }

    val firstArg = text.substring(rawStarts[0], rawEnds[0]).trim()
    val targetStartSeg = if (firstArg.equals("MATCH", ignoreCase = true)) 1 else 2
    if (rawStarts.size > targetStartSeg) {
        val trailingMods = setOf("no-resolve", "src")
        var targetEndSeg = rawStarts.lastIndex
        while (targetEndSeg > targetStartSeg &&
            text.substring(rawStarts[targetEndSeg], rawEnds[targetEndSeg]).trim().lowercase(Locale.US) in trailingMods
        ) {
            targetEndSeg--
        }
        // Если пользователь редактирует конкретный сегмент цели/цепочки (3-й или последующий)
        for (segIdx in targetStartSeg..targetEndSeg) {
            if (cursor in rawStarts[segIdx]..rawEnds[segIdx]) {
                return makeCtx(segIdx, 3)
            }
        }
    }
    return null
}

/**
 * Сохраняет состояние редактора YAML (черновик 3 блоков, undo/redo с позициями курсора, панель поиска и индекс совпадения)
 * при переключении между вкладками Desktop-приложения.
 */
class DesktopYamlUiState(initialYaml: String) {
    private val normalizedInitial = DesktopYamlHelper.normalizeYaml(initialYaml)
    private val initialSplit = DesktopYamlHelper.splitYamlInto3Parts(normalizedInitial)
    var lastSyncedConfig by mutableStateOf(normalizedInitial)
    var field1 by mutableStateOf(TextFieldValue(initialSplit.first))
    var field2 by mutableStateOf(TextFieldValue(initialSplit.second))
    var field3 by mutableStateOf(TextFieldValue(initialSplit.third))
    var unifiedField by mutableStateOf(TextFieldValue(normalizedInitial))
    var focusedSection by mutableIntStateOf(-1)

    var part1: String
        get() = field1.text
        set(v) {
            if (field1.text != v) {
                val cur = field1.selection.start.coerceIn(0, v.length)
                field1 = TextFieldValue(v, TextRange(cur))
            }
        }
    var part2: String
        get() = field2.text
        set(v) {
            if (field2.text != v) {
                val cur = field2.selection.start.coerceIn(0, v.length)
                field2 = TextFieldValue(v, TextRange(cur))
            }
        }
    var part3: String
        get() = field3.text
        set(v) {
            if (field3.text != v) {
                val cur = field3.selection.start.coerceIn(0, v.length)
                field3 = TextFieldValue(v, TextRange(cur))
            }
        }
    var unifiedText: String
        get() = unifiedField.text
        set(v) {
            if (unifiedField.text != v) {
                val cur = unifiedField.selection.start.coerceIn(0, v.length)
                unifiedField = TextFieldValue(v, TextRange(cur))
            }
        }

    var showSearchBar by mutableStateOf(false)
    var findFieldValue by mutableStateOf(TextFieldValue(""))
    var replaceQuery by mutableStateOf("")
    var activeMatchIndex by mutableIntStateOf(0)
    var undoStack by mutableStateOf<List<DesktopYamlUndoSnapshot>>(emptyList())
    var redoStack by mutableStateOf<List<DesktopYamlUndoSnapshot>>(emptyList())

    fun snapshot(isSplitMode: Boolean = true): DesktopYamlUndoSnapshot = DesktopYamlUndoSnapshot(
        f1 = field1,
        f2 = field2,
        f3 = field3,
        unified = unifiedField,
        focusedSection = focusedSection,
        isSplitMode = isSplitMode
    )

    fun setFromFullYaml(fullYaml: String) {
        val norm = DesktopYamlHelper.normalizeYaml(fullYaml)
        val split = DesktopYamlHelper.splitYamlInto3Parts(norm)
        field1 = TextFieldValue(split.first)
        field2 = TextFieldValue(split.second)
        field3 = TextFieldValue(split.third)
        unifiedField = TextFieldValue(norm)
    }

    fun syncFromExternalConfig(configYaml: String) {
        val norm = DesktopYamlHelper.normalizeYaml(configYaml)
        if (norm != lastSyncedConfig) {
            setFromFullYaml(norm)
            lastSyncedConfig = norm
        }
    }

    fun markSaved(mergedYaml: String) {
        lastSyncedConfig = DesktopYamlHelper.normalizeYaml(mergedYaml)
    }

    fun composeFullYaml(isSplitMode: Boolean = true): String =
        if (isSplitMode) DesktopYamlHelper.mergeYaml3Parts(part1, part2, part3) else DesktopYamlHelper.normalizeYaml(unifiedField.text)

    fun hasRealChanges(savedYaml: String, isSplitMode: Boolean): Boolean {
        return if (isSplitMode) {
            val savedSplit = DesktopYamlHelper.splitYamlInto3Parts(savedYaml)
            part1.replace("\r\n", "\n").replace("\r", "\n").trim() != savedSplit.first ||
                part2.replace("\r\n", "\n").replace("\r", "\n").trim() != savedSplit.second ||
                part3.replace("\r\n", "\n").replace("\r", "\n").trim() != savedSplit.third
        } else {
            DesktopYamlHelper.normalizeYaml(unifiedField.text) != DesktopYamlHelper.normalizeYaml(savedYaml)
        }
    }
}

data class DesktopSyncConflict(
    val filePath: String,
    val localYaml: String,
    val externalYaml: String,
    val rawJson: String,
    val externalHash: String
)

class DesktopAppController {
    val coreClient = DesktopCoreClient()
    val byeDpiManager = DesktopByeDpiManager()
    val zapretManager = ZapretManager()
    val tgWsManager = DesktopTgWsManager(coreClient)
    val pwdttManager = DesktopPwdttManager()

    init {
        DesktopUpdateManager.bindCoreClient(coreClient)
        DesktopUpdateManager.bindLogger { lvl, msg -> addLog(lvl, "Updater", msg) }
    }

    var settings by mutableStateOf(DesktopSettingsStore.load())
    var configYaml by mutableStateOf(loadOrCreateConfig())
    var profiles by mutableStateOf(DesktopStoreManager.loadProfiles(configYaml))
    var subscriptions by mutableStateOf(DesktopStoreManager.loadSubscriptions())
    var proxyPatches by mutableStateOf(DesktopStoreManager.loadProxyPatches())
    var syncHistory by mutableStateOf(DesktopStoreManager.loadSyncHistory())
    var settingsSubTab by mutableIntStateOf(0) // 0: Профили и синхронизация, 1: Подписки и Geo-базы, 2: Система и тема
    var logsSubTab by mutableIntStateOf(1) // 0: Журнал, 1: Топология, 2: Использование
    var running by mutableStateOf(false)
    var restarting by mutableStateOf(false)
    var configNeedsRestart by mutableStateOf(false)
    var appliedConfigYaml by mutableStateOf<String?>(null)
    var appliedSettings by mutableStateOf<DesktopSettings?>(null)
    var sessionBaselineConfigYaml by mutableStateOf<String?>(null)
    var sessionBaselineSettings by mutableStateOf<DesktopSettings?>(null)
    var sessionHotVersionIds by mutableStateOf<List<String>>(emptyList())
    var hasHotReloadChanges by mutableStateOf(false)
    var hotReloadNotice by mutableStateOf("")
    var dnsFlushNotice by mutableStateOf("")
    var pendingSyncConflict by mutableStateOf<DesktopSyncConflict?>(null)
    var syncBannerMsg by mutableStateOf("")
    var syncLastError by mutableStateOf("")
    var pendingChangesFromExternalSync by mutableStateOf(false)
    var pendingTopologyReroutes by mutableStateOf<Map<String, DesktopTopologyPendingReroute>>(emptyMap())
    var topologyRerouteNotice by mutableStateOf("")
    // Режим симуляции обезличенного JSON (песочница без записи на диск и без запуска реального ядра)
    var simModeActive by mutableStateOf(false)
    var simReport by mutableStateOf<DesktopSimValidationReport?>(null)
    var simShowReportDialog by mutableStateOf(false)
    var simShowPasteDialog by mutableStateOf(false)
    private var simSavedSettings: DesktopSettings? = null
    private var simSavedConfigYaml: String? = null
    private var simSavedProfiles: List<DesktopProfileEntry>? = null
    private var simSavedProxyPatches: List<DesktopProxyPatchEntry>? = null
    private var simSavedSyncHistory: List<DesktopSyncHistoryEntry>? = null
    private var simSavedRunning: Boolean = false
    private var simSavedStatusText: String = "Остановлен"
    private var simSavedSnapshot: DesktopConnectionsSnapshot? = null
    private var simSavedLiveGroups: List<DesktopProxyGroupLive>? = null
    private var simSavedProxyDelays: Map<String, Int>? = null
    private var simSavedLogs: List<DesktopLogEntry>? = null
    private var simSavedBannerText: String = ""
    private var lastSyncedFileHash: String? = null
    private var lastSyncedLocalFingerprint: String? = null
    private val restartGuard = AtomicBoolean(false)
    private var appliedRuntimeFingerprint: String? = null
    var statusText by mutableStateOf("Остановлен")
    var coreInfo by mutableStateOf("mwcore-desktop (mihomo + tg-ws v1.12.0)")
    var bannerText by mutableStateOf("")
    var snapshot by mutableStateOf(DesktopConnectionsSnapshot())
    var liveProxyGroups by mutableStateOf<List<DesktopProxyGroupLive>>(emptyList())
    var proxyDelays by mutableStateOf<Map<String, Int>>(emptyMap())
    var speedHistory by mutableStateOf<List<Pair<Long, Long>>>(emptyList())
    var speedHistoryPaused by mutableStateOf(false)
    var logs by mutableStateOf<List<DesktopLogEntry>>(emptyList())
    var releaseInfo by mutableStateOf<DesktopReleaseInfo?>(null)
    var updateBusy by mutableStateOf(false)
    var updateProgressPct by mutableIntStateOf(0)
    var updateStatusMsg by mutableStateOf("")
    var tgWsRunning by mutableStateOf(false)
    var tgWsStatus by mutableStateOf("Отключён (v${DesktopTgWsManager.RECOMMENDED_VERSION})")
    var zapretRunning by mutableStateOf(false)
    var zapretStatus by mutableStateOf("Отключён (рек. v${ZapretManager.RECOMMENDED_VERSION})")
    var byeDpiRunning by mutableStateOf(false)
    var byeDpiStatus by mutableStateOf("Остановлен")
    var activeMixedPort by mutableIntStateOf(settings.mixedPort)
    var activeDnsPort by mutableIntStateOf(1053)
    val isAdmin: Boolean = DesktopPlatform.isAdmin

    var moduleVersions by mutableStateOf(
        DesktopModuleVersionChecker.initialModules(
            zapretManager = zapretManager,
            zapretDir = zapretManager.resolveEffectiveDir(settings.resolvedZapretDir()),
            coreInfo = coreInfo
        )
    )
    var moduleVersionsChecking by mutableStateOf(false)
    var moduleVersionsError by mutableStateOf("")
    var zapretUpdatingInline by mutableStateOf(false)
    var zapretUpdateInlineMsg by mutableStateOf("")

    val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshModuleVersions() {
        if (moduleVersionsChecking) return
        moduleVersionsChecking = true
        moduleVersionsError = ""
        controllerScope.launch {
            try {
                val appUpdateDeferred = async { DesktopUpdateManager.checkLatestRelease() }
                val effDir = zapretManager.resolveEffectiveDir(settings.resolvedZapretDir())
                val checked = DesktopModuleVersionChecker.checkAllModules(
                    zapretManager = zapretManager,
                    zapretDir = effDir,
                    coreInfo = coreInfo
                )
                moduleVersions = checked
                val appRes = appUpdateDeferred.await()
                appRes.onSuccess { info ->
                    releaseInfo = info
                    if (updateStatusMsg.startsWith("Ошибка")) {
                        updateStatusMsg = ""
                    }
                }.onFailure { err ->
                    val errText = err.message ?: "Ошибка проверки обновлений"
                    updateStatusMsg = "Ошибка проверки: $errText"
                    moduleVersionsError = "Ошибка поиска: $errText"
                }
                if (moduleVersionsError.isBlank()) {
                    val failedModules = checked.filter { !it.checked && it.errorMsg.isNotBlank() }
                    if (failedModules.isNotEmpty()) {
                        val firstErr = failedModules.first().errorMsg
                        moduleVersionsError = if (failedModules.size == checked.size) {
                            "Ошибка поиска: $firstErr"
                        } else {
                            "Не проверено (${failedModules.size}): $firstErr"
                        }
                    }
                }
            } catch (t: Throwable) {
                val errText = t.message ?: "Ошибка проверки обновлений"
                moduleVersionsError = "Ошибка поиска: $errText"
                updateStatusMsg = "Ошибка проверки: $errText"
            } finally {
                moduleVersionsChecking = false
            }
        }
    }

    fun updateZapretFromSidebar() {
        if (zapretUpdatingInline || dpiTesting) return
        zapretUpdatingInline = true
        zapretUpdateInlineMsg = "Обновление..."
        controllerScope.launch {
            try {
                val effDir = zapretManager.resolveEffectiveDir(settings.resolvedZapretDir())
                zapretManager.installOrUpdate(effDir, "latest") { msg ->
                    zapretUpdateInlineMsg = msg
                }
                val checked = DesktopModuleVersionChecker.checkAllModules(
                    zapretManager = zapretManager,
                    zapretDir = effDir,
                    coreInfo = coreInfo
                )
                moduleVersions = checked
                zapretUpdateInlineMsg = ""
            } catch (t: Throwable) {
                zapretUpdateInlineMsg = "Ошибка: ${t.message}"
            } finally {
                zapretUpdatingInline = false
            }
        }
    }

    private val initialDpiTestCache = DesktopDpiTestCacheStore.load()
    var lastDpiTestResults by mutableStateOf(initialDpiTestCache.results)
    var lastDpiSniScores by mutableStateOf(initialDpiTestCache.sniScores)
    var lastDpiTestSavedAtMs by mutableStateOf(initialDpiTestCache.savedAtMs)

    // Живое состояние тестера DPI (сохраняется при переключении вкладок)
    var dpiTesting by mutableStateOf(false)
    var dpiSpeedPhase by mutableStateOf(false)
    var dpiSpeedTestingKey by mutableStateOf<String?>(null)
    var dpiProgressDone by mutableIntStateOf(0)
    var dpiProgressTotal by mutableIntStateOf(0)
    var dpiBusyMsg by mutableStateOf("")
    var dpiTestScope by mutableStateOf(DesktopUnifiedTestScope.ALL)
    var dpiSniMode by mutableStateOf(DesktopByeDpiSniMode.CURRENT)
    var dpiSpeedTop by mutableIntStateOf(5)
    var dpiResultsTab by mutableIntStateOf(0)
    var dpiResultsSort by mutableStateOf(DesktopDpiResultSort.SCORE)
    var dpiResultsEngineFilter by mutableStateOf<DesktopDpiEngineType?>(null)
    var dpiRequiredSites by mutableStateOf<Set<String>>(emptySet())
    var dpiLiveLeaderLabel by mutableStateOf("")
    var dpiExpandedResultKey by mutableStateOf<String?>(null)
    var dpiExpandedSniKey by mutableStateOf<String?>(null)
    private var dpiCancelFlag = AtomicBoolean(false)
    private var dpiTestJob: Job? = null

    fun enterAnonymizedSimulation(rawJson: String, sourceName: String): Result<DesktopSimValidationReport> {
        return runCatching {
            val baseSettings = if (simModeActive) (simSavedSettings ?: settings) else settings
            val bundle = DesktopAnonymizedSimulator.parseAndValidate(rawJson, sourceName, baseSettings)
            if (!simModeActive) {
                simSavedSettings = settings
                simSavedConfigYaml = configYaml
                simSavedProfiles = profiles
                simSavedProxyPatches = proxyPatches
                simSavedSyncHistory = syncHistory
                simSavedRunning = running
                simSavedStatusText = statusText
                simSavedSnapshot = snapshot
                simSavedLiveGroups = liveProxyGroups
                simSavedProxyDelays = proxyDelays
                simSavedLogs = logs
                simSavedBannerText = bannerText
            }
            simModeActive = true
            settings = bundle.settings
            configYaml = bundle.configYaml
            profiles = bundle.profiles
            proxyPatches = bundle.proxyPatches
            syncHistory = bundle.syncHistory
            simReport = bundle.report
            val (simSnap, simGroups, simDelays) = DesktopAnonymizedSimulator.buildSimulatedRuntime(
                bundle.configYaml,
                bundle.settings
            )
            snapshot = simSnap
            liveProxyGroups = simGroups
            proxyDelays = simDelays
            running = bundle.report.errorCount == 0
            statusText = if (bundle.report.errorCount == 0) {
                "🧪 Симуляция активна · ${bundle.settings.routingMode.label} (${bundle.report.anonymizedFieldsAccepted} обезл. полей)"
            } else {
                "🧪 Симуляция: найдено ошибок: ${bundle.report.errorCount}"
            }
            bannerText = if (bundle.report.errorCount > 0) {
                "Симуляция ($sourceName): найдено ${bundle.report.errorCount} реальных ошибок в необезличенных данных (нажмите «📋 Отчёт»)."
            } else ""
            val timeNow = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val diagLogs = bundle.report.diagnostics.map { d ->
                val suffix = if (d.detail.isNotBlank()) " — ${d.detail}" else ""
                DesktopLogEntry(timeNow, d.level, "Sim/${d.category}", "${d.message}$suffix")
            }
            logs = diagLogs.reversed().take(bundle.settings.logMaxLines.coerceIn(50, 20000))
            simShowReportDialog = true
            bundle.report
        }
    }

    fun revalidateSimulation() {
        if (!simModeActive) return
        val prevRep = simReport
        val report = DesktopAnonymizedSimulator.validateSimulatedYaml(
            yaml = configYaml,
            sourceName = prevRep?.sourceName ?: "Симуляция JSON",
            isAnonymizedDetected = prevRep?.isAnonymizedDetected ?: true,
            settings = settings
        )
        simReport = report
        val (simSnap, simGroups, simDelays) = DesktopAnonymizedSimulator.buildSimulatedRuntime(configYaml, settings)
        snapshot = simSnap
        liveProxyGroups = simGroups
        proxyDelays = simDelays
        running = report.errorCount == 0
        statusText = if (report.errorCount == 0) {
            "🧪 Симуляция активна · ${settings.routingMode.label} (${report.anonymizedFieldsAccepted} обезл. полей)"
        } else {
            "🧪 Симуляция: найдено ошибок: ${report.errorCount}"
        }
        bannerText = if (report.errorCount > 0) {
            "Симуляция (${report.sourceName}): найдено ${report.errorCount} реальных ошибок (нажмите «📋 Отчёт»)."
        } else ""
        val timeNow = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logs = report.diagnostics.map { d ->
            val suffix = if (d.detail.isNotBlank()) " — ${d.detail}" else ""
            DesktopLogEntry(timeNow, d.level, "Sim/${d.category}", "${d.message}$suffix")
        }.reversed().take(settings.logMaxLines.coerceIn(50, 20000))
    }

    fun exitAnonymizedSimulation() {
        if (!simModeActive) return
        simModeActive = false
        simReport = null
        simShowReportDialog = false
        simSavedSettings?.let { settings = it }
        simSavedConfigYaml?.let { configYaml = it }
        simSavedProfiles?.let { profiles = it }
        simSavedProxyPatches?.let { proxyPatches = it }
        simSavedSyncHistory?.let { syncHistory = it }
        running = simSavedRunning
        statusText = simSavedStatusText
        simSavedSnapshot?.let { snapshot = it }
        simSavedLiveGroups?.let { liveProxyGroups = it }
        simSavedProxyDelays?.let { proxyDelays = it }
        simSavedLogs?.let { logs = it }
        bannerText = simSavedBannerText
        simSavedSettings = null
        simSavedConfigYaml = null
        simSavedProfiles = null
        simSavedProxyPatches = null
        simSavedSyncHistory = null
        simSavedSnapshot = null
        simSavedLiveGroups = null
        simSavedProxyDelays = null
        simSavedLogs = null
    }

    // Сохранение состояния сворачивания блоков главной страницы при переключении вкладок
    var homeProxiesCardExpanded by mutableStateOf(true)
    var homeGroupsBlockExpanded by mutableStateOf(true)
    var homeProxiesListExpanded by mutableStateOf(false)
    var homeAddProxyExpanded by mutableStateOf(false)
    var homeBuiltinCardExpanded by mutableStateOf(true)
    var homeByeDpiExpanded by mutableStateOf(false)
    var homeStrategiesExpanded by mutableStateOf(false)
    var homeSniListExpanded by mutableStateOf(false)
    var homeTesterExpanded by mutableStateOf(false)
    var homeTestSitesExpanded by mutableStateOf(false)
    var homeTestResultsExpanded by mutableStateOf(true)

    fun saveDpiTestCache(results: List<DesktopUnifiedDpiResult>, sniScores: Map<String, Int>) {
        val now = System.currentTimeMillis()
        lastDpiTestResults = results
        lastDpiSniScores = sniScores
        lastDpiTestSavedAtMs = now
        DesktopDpiTestCacheStore.save(results, sniScores, now)
    }

    fun clearDpiTestCache() {
        lastDpiTestResults = emptyList()
        lastDpiSniScores = emptyMap()
        lastDpiTestSavedAtMs = 0L
        DesktopDpiTestCacheStore.save(emptyList(), emptyMap(), 0L)
    }

    fun stopDpiTest() {
        dpiCancelFlag.set(true)
        dpiBusyMsg = "Остановка тестирования..."
    }

    fun startUnifiedDpiTest(
        byeDpiPresets: List<DesktopByeDpiPreset>,
        zapretStrategies: List<ZapretStrategyItem>,
        snis: List<String>,
        sites: List<String>,
        speedTopCount: Int,
        injectSniIfMissing: Boolean = false,
        initialResultsTab: Int = 0,
        smartMode: Boolean = settings.dpiSmartMode,
        smartTargets: List<String> = if (smartMode) settings.resolvedSmartTargets() else emptyList()
    ) {
        if (dpiTesting || simModeActive) return
        val s = settings
        val effectiveSmartTargets = if (smartMode && !injectSniIfMissing) {
            smartTargets.ifEmpty { s.resolvedSmartTargets() }
        } else emptyList()
        val flag = AtomicBoolean(false)
        dpiCancelFlag = flag
        dpiTesting = true
        dpiSpeedPhase = false
        dpiProgressDone = 0
        dpiProgressTotal = (byeDpiPresets.size + zapretStrategies.size).coerceAtLeast(1)
        dpiLiveLeaderLabel = ""
        dpiBusyMsg = when {
            injectSniIfMissing -> "Подготовка теста SNI..."
            effectiveSmartTargets.isNotEmpty() -> "🧠 Умный подбор (${effectiveSmartTargets.joinToString(", ")})..."
            else -> "Подготовка тестирования..."
        }
        dpiResultsTab = initialResultsTab
        homeTestResultsExpanded = true
        dpiTestJob = controllerScope.launch(Dispatchers.IO) {
            if (!smartMode) {
                byeDpiManager.stop()
            }
            zapretManager.stop(silent = true)
            var accSniScores = lastDpiSniScores
            val prevNonSniResults = if (injectSniIfMissing) lastDpiTestResults else emptyList()
            val finalRes = byeDpiManager.runUnifiedDpiTester(
                byeDpiPresets = byeDpiPresets,
                zapretStrategies = zapretStrategies,
                zapretDir = s.resolvedZapretDir(),
                zapretManager = zapretManager,
                snis = snis,
                fallbackSni = s.byeDpiSni,
                sites = sites,
                speedTopCount = speedTopCount,
                cancelFlag = flag,
                injectSniIfMissing = injectSniIfMissing,
                smartTargets = effectiveSmartTargets,
                onLog = { lvl, m -> addLog(lvl, "DpiTest", m) },
                onLiveLeader = if (effectiveSmartTargets.isNotEmpty()) { leader ->
                    val hits = leader.targetHitsCount(effectiveSmartTargets)
                    val tMs = leader.targetAvgLatencyMs(effectiveSmartTargets)
                    val msText = if (tMs in 1..9998) "${tMs}мс" else "—"
                    dpiLiveLeaderLabel = "[${leader.engine.badge}] ${leader.title} (🎯 $hits/${effectiveSmartTargets.size} · $msText)"
                    // Прямо во время теста активируем лучшую рабочую ByeDPI-стратегию на основном порту :10809
                    if (leader.engine == DesktopDpiEngineType.BYEDPI && !flag.get()) {
                        val cur = settings
                        val nextSni = leader.sni.ifBlank { cur.byeDpiSni }
                        val nextArgs = leader.byeDpiPreset?.args ?: leader.resolvedArgs
                        val liveNext = cur.copy(
                            byeDpiEnabled = true,
                            dpiActiveEngine = "BYEDPI",
                            byeDpiArgs = nextArgs,
                            byeDpiSni = nextSni,
                            zapretEnabled = false
                        )
                        updateSettings(liveNext, save = true, writeSync = false)
                        byeDpiManager.startIfActive(liveNext) { lvl, m -> addLog(lvl, "ByeDPI-Smart", m) }
                        byeDpiRunning = byeDpiManager.isRunning
                        byeDpiStatus = byeDpiManager.statusText
                        addLog("INFO", "DpiSmart", "Живое переключение на лидера: ${leader.title} (🎯 $hits/${effectiveSmartTargets.size}, $msText)")
                    }
                } else null
            ) { done, total, status, liveResults, liveSniScores ->
                dpiProgressDone = done
                dpiProgressTotal = total
                dpiSpeedPhase = status.startsWith("Этап 2/2")
                dpiBusyMsg = status
                val mergedLive = if (injectSniIfMissing && prevNonSniResults.isNotEmpty()) {
                    val liveKeys = liveResults.map { it.key }.toSet()
                    liveResults + prevNonSniResults.filterNot { it.key in liveKeys }
                } else {
                    liveResults
                }
                lastDpiTestResults = mergedLive
                if (liveSniScores.isNotEmpty()) {
                    accSniScores = accSniScores + liveSniScores
                    lastDpiSniScores = accSniScores
                }
            }
            val mergedFinal = if (injectSniIfMissing && prevNonSniResults.isNotEmpty()) {
                val newKeys = finalRes.map { it.key }.toSet()
                finalRes + prevNonSniResults.filterNot { it.key in newKeys }
            } else {
                finalRes
            }
            saveDpiTestCache(mergedFinal, accSniScores)

            var autoSelectedNote = ""
            if (effectiveSmartTargets.isNotEmpty() && !flag.get() && mergedFinal.isNotEmpty()) {
                val winner = mergedFinal.first()
                val winHits = winner.targetHitsCount(effectiveSmartTargets)
                val winMs = winner.targetAvgLatencyMs(effectiveSmartTargets)
                val cur = settings
                if (winHits > 0 || winner.passed > 0) {
                    val nextSettings = when (winner.engine) {
                        DesktopDpiEngineType.BYEDPI -> cur.copy(
                            byeDpiEnabled = true,
                            dpiActiveEngine = "BYEDPI",
                            byeDpiArgs = winner.byeDpiPreset?.args ?: winner.resolvedArgs,
                            byeDpiSni = winner.sni.ifBlank { cur.byeDpiSni },
                            zapretEnabled = false,
                            dpiSmartAutoTested = true
                        )
                        DesktopDpiEngineType.ZAPRET -> cur.copy(
                            byeDpiEnabled = true,
                            dpiActiveEngine = "ZAPRET",
                            zapretEnabled = true,
                            zapretStrategy = winner.zapretStrategy?.fileName ?: cur.zapretStrategy,
                            dpiSmartAutoTested = true
                        )
                    }
                    updateSettings(nextSettings, save = true, writeSync = false)
                    val msTxt = if (winMs in 1..9998) "${winMs}мс" else "—"
                    autoSelectedNote = " · Выбрана лучшая: [${winner.engine.badge}] ${winner.title} (🎯 $winHits/${effectiveSmartTargets.size} · $msTxt)"
                    dpiLiveLeaderLabel = "[${winner.engine.badge}] ${winner.title} (🎯 $winHits/${effectiveSmartTargets.size} · $msTxt)"
                    addLog("INFO", "DpiSmart", "Умный подбор завершён$autoSelectedNote")
                } else if (!cur.dpiSmartAutoTested) {
                    updateSettings(cur.copy(dpiSmartAutoTested = true), save = true, writeSync = false)
                }
            }

            syncDpiEngine(settings)
            dpiTesting = false
            dpiSpeedPhase = false
            dpiBusyMsg = when {
                flag.get() -> "Тест остановлен пользователем (результаты сохранены)"
                injectSniIfMissing -> "Тест SNI завершён (${finalRes.size} проверок)"
                autoSelectedNote.isNotBlank() -> "🧠 Умный подбор завершён$autoSelectedNote"
                else -> "Тестирование завершено (${finalRes.size} стратегий)"
            }
        }
    }

    fun runSingleDpiSpeedTest(res: DesktopUnifiedDpiResult) {
        if (dpiTesting || dpiSpeedTestingKey != null) return
        val rowKey = res.key
        dpiSpeedTestingKey = rowKey
        dpiBusyMsg = "Проверка пинга и скорости [${res.engine.badge}] ${res.title}" + (if (res.sni.isNotBlank()) " · ${res.sni}" else "") + "..."
        controllerScope.launch(Dispatchers.IO) {
            var checkRes: DesktopSingleSpeedAndPingResult? = null
            try {
                val s = settings
                val sites = s.resolvedTestSites()
                byeDpiManager.stop()
                zapretManager.stop(silent = true)
                checkRes = when (res.engine) {
                    DesktopDpiEngineType.BYEDPI -> byeDpiManager.testSingleStrategySpeedAndPing(
                        res.resolvedArgs.ifBlank { res.byeDpiPreset?.args.orEmpty() },
                        res.sni.ifBlank { s.byeDpiSni },
                        sites
                    )
                    DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let {
                        zapretManager.testSingleStrategySpeedAndPing(s.resolvedZapretDir(), it, sites) { lvl, m -> addLog(lvl, "DpiTest", m) }
                    }
                }
                val finalRes = checkRes
                if (finalRes != null) {
                    val updatedList = lastDpiTestResults.map { item ->
                        if (item.key == rowKey) {
                            item.copy(
                                passed = finalRes.passedSites,
                                total = finalRes.totalSites,
                                avgLatencyMs = finalRes.avgLatencyMs,
                                siteChecks = finalRes.siteDetails,
                                speedMbps = finalRes.speedMbps,
                                speedTested = true
                            )
                        } else item
                    }
                    saveDpiTestCache(updatedList, lastDpiSniScores)
                }
            } finally {
                syncDpiEngine(settings)
                dpiSpeedTestingKey = null
                val r = checkRes
                dpiBusyMsg = if (r != null) {
                    val pingText = if (r.avgLatencyMs in 1..9998) "${r.avgLatencyMs} мс" else "—"
                    "[${res.engine.badge}] ${res.title}: ${String.format(Locale.US, "%.1f Mbps", r.speedMbps)} · ${r.passedSites}/${r.totalSites} · $pingText"
                } else {
                    "Скорость [${res.engine.badge}] ${res.title}: 0.0 Mbps"
                }
            }
        }
    }

    private fun sha256Text(raw: String): String = runCatching {
        MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }.getOrElse { "${raw.length}:${raw.hashCode()}" }

    private fun computeRuntimeFingerprint(s: DesktopSettings = settings, yaml: String = configYaml): String {
        val raw = buildString {
            append(DesktopYamlHelper.normalizeYaml(yaml))
            append("|rm=").append(s.routingMode.name)
            append("|mpm=").append(s.multiProxyMode.name)
            append("|tm=").append(s.trafficMode.name)
            append("|gsg=").append(s.globalSelectedGroup)
            append("|gpc=").append(s.globalProxyChain.joinToString(","))
            append("|gta=").append(s.globalTunnelAppsOnly).append(":").append(s.globalTunnelProcesses.joinToString(","))
            append("|aob=").append(s.appsOnlyBlacklist).append(":").append(s.appsOnlyProxyTarget).append(":").append(s.appsOnlyBlacklistProcesses.joinToString(","))
            append("|dns=").append(s.dnsEnhancedMode.name).append(":lan=").append(s.lanBypassEnabled)
            append("|mp=").append(s.mixedPort)
            append("|bd=").append(s.byeDpiEnabled).append(":").append(s.dpiActiveEngine).append(":").append(s.byeDpiPort).append(":").append(s.byeDpiArgs).append(":").append(s.byeDpiSni)
            append("|zp=").append(s.zapretEnabled).append(":").append(s.zapretStrategy)
            append("|tg=").append(s.tgWsEnabled).append(":").append(s.tgWsPort).append(":").append(s.tgWsDcIps)
            append("|pw=").append(s.pwdttEnabled).append(":").append(s.pwdttPort).append(":").append(s.pwdttLink).append(":").append(s.pwdttWorkers).append(":").append(s.pwdttObfsMode).append(":").append(s.pwdttTurnTcp)
        }
        return sha256Text(raw)
    }

    fun buildSettingsDiffSummary(s: DesktopSettings): String = buildString {
        appendLine("# Режим маршрутизации: ${s.routingMode.label}")
        appendLine("# Трафик: ${s.trafficMode.label}")
        appendLine("# DNS: ${s.dnsEnhancedMode.label}")
        appendLine("# Мульти-прокси: ${s.multiProxyMode.label}")
        if (s.globalProxyChain.isNotEmpty()) appendLine("# Global-цепь: ${s.globalProxyChain.joinToString(" → ")}")
        if (s.byeDpiEnabled) appendLine("# DPI: ${if (s.isZapretActiveStrategy) "Zapret (${s.zapretStrategy})" else "ByeDPI (${s.byeDpiSni})"}")
        if (s.tgWsEnabled) appendLine("# TG-WS: :${s.tgWsPort}")
        if (s.pwdttEnabled) appendLine("# PWDTT: :${s.pwdttPort}")
    }

    fun computePendingRestartDiff(): DesktopConfigDiffResult {
        val oldYaml = appliedConfigYaml ?: return DesktopConfigDiffResult(emptyList(), 0, 0)
        val oldSet = appliedSettings ?: settings
        val oldDoc = buildSettingsDiffSummary(oldSet) + "\n" + DesktopYamlHelper.normalizeYaml(oldYaml)
        val newDoc = buildSettingsDiffSummary(settings) + "\n" + DesktopYamlHelper.normalizeYaml(configYaml)
        return computeDesktopConfigDiff(oldDoc, newDoc)
    }

    fun revertPendingChanges() {
        val prevYaml = appliedConfigYaml
        val prevSettings = appliedSettings
        if (prevYaml == null && prevSettings == null) {
            configNeedsRestart = false
            return
        }
        if (prevSettings != null) {
            settings = prevSettings
            DesktopSettingsStore.save(prevSettings)
        }
        if (prevYaml != null) {
            configYaml = prevYaml
            DesktopDirs.configFile.writeText(prevYaml, Charsets.UTF_8)
            val updatedProfiles = profiles.map { p ->
                if (p.id == settings.activeProfileId) p.copy(configYaml = prevYaml, updatedAt = System.currentTimeMillis()) else p
            }
            profiles = updatedProfiles
            DesktopStoreManager.saveProfiles(updatedProfiles)
        }
        pendingSyncConflict = null
        val wasExternal = pendingChangesFromExternalSync
        pendingChangesFromExternalSync = false
        syncBannerMsg = ""
        topologyRerouteNotice = ""
        pendingTopologyReroutes = emptyMap()
        if (!wasExternal) {
            maybeWriteAutoSyncFile(settings, configYaml, forceOverwrite = true)
        }
        refreshConfigNeedsRestart()
        addLog("INFO", "Config", "Изменения отменены — восстановлена активная конфигурация")
    }

    private val pendingCloseRerouteTargets = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Boolean>>()

    fun dismissTopologyReroute(rightKey: String) {
        if (pendingTopologyReroutes.containsKey(rightKey)) {
            pendingTopologyReroutes = pendingTopologyReroutes - rightKey
        }
    }

    fun rerouteFromTopology(
        rightKey: String,
        targetValue: String,
        isProcess: Boolean,
        oldChainPaths: Set<String>,
        newLeftChain: String
    ): String {
        fun extractRuleTarget(leftChain: String): String {
            val head = leftChain.substringBefore(" → ").trim()
            return when {
                head.startsWith("Цепочка ·") || head.startsWith("Цепочка:") -> head
                    .removePrefix("Цепочка ·").removePrefix("Цепочка:").trim()
                    .replace(Regex("\\s+#\\d+$"), "")
                    .split("»").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
                head.startsWith("Приоритет ·") || head.startsWith("Приоритет:") -> head
                    .removePrefix("Приоритет ·").removePrefix("Приоритет:").trim()
                    .replace(Regex("\\s+#\\d+$"), "")
                    .split("|").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
                else -> head
            }.ifBlank { "DIRECT" }
        }
        val newTargetProxy = extractRuleTarget(newLeftChain)
        val res = DesktopYamlHelper.applyTopologyRerouteRule(
            yaml = configYaml,
            targetValue = targetValue,
            isProcess = isProcess,
            newProxyTarget = newTargetProxy
        )
        if (res.changed) {
            pendingChangesFromExternalSync = false
            val isSimKey = rightKey.startsWith("sim:")
            if (!isSimKey) {
                val baseOldChains = pendingTopologyReroutes[rightKey]?.oldChainPaths ?: oldChainPaths
                val revertedToOriginal = baseOldChains.isNotEmpty() &&
                    baseOldChains.all { extractRuleTarget(it).equals(newTargetProxy, ignoreCase = true) }
                pendingTopologyReroutes = if (revertedToOriginal) {
                    pendingTopologyReroutes - rightKey
                } else {
                    pendingTopologyReroutes + (rightKey to DesktopTopologyPendingReroute(
                        rightKey = rightKey,
                        targetValue = targetValue,
                        isProcess = isProcess,
                        oldChainPaths = baseOldChains,
                        newTargetProxy = newTargetProxy,
                        newLeftChainHint = newLeftChain,
                        summary = res.summary,
                        appliedHot = false
                    ))
                }
                if (running) {
                    pendingCloseRerouteTargets.add(targetValue to isProcess)
                }
            }
            saveConfigYaml(res.yaml, "Топология: ${res.ruleType},${res.ruleValue} → ${res.targetProxy}")
            topologyRerouteNotice = res.summary
            addLog("INFO", "Topology", res.summary)
        } else if (res.summary.isNotBlank()) {
            topologyRerouteNotice = res.summary
        }
        return res.summary
    }

    fun requiresFullRestart(
        prevS: DesktopSettings,
        nextS: DesktopSettings,
        prevYaml: String,
        nextYaml: String
    ): Boolean {
        if (prevS.trafficMode != nextS.trafficMode) return true
        if (prevS.dnsEnhancedMode != nextS.dnsEnhancedMode) return true
        if (prevS.mixedPort != nextS.mixedPort) return true
        if (prevS.lanBypassEnabled != nextS.lanBypassEnabled) return true
        if (prevS.byeDpiEnabled != nextS.byeDpiEnabled ||
            prevS.dpiActiveEngine != nextS.dpiActiveEngine ||
            prevS.byeDpiPort != nextS.byeDpiPort ||
            prevS.byeDpiArgs != nextS.byeDpiArgs ||
            prevS.byeDpiSni != nextS.byeDpiSni ||
            prevS.zapretEnabled != nextS.zapretEnabled ||
            prevS.zapretStrategy != nextS.zapretStrategy ||
            prevS.zapretDirPath != nextS.zapretDirPath
        ) return true
        if (prevS.tgWsEnabled != nextS.tgWsEnabled ||
            prevS.tgWsPort != nextS.tgWsPort ||
            prevS.tgWsDcIps != nextS.tgWsDcIps
        ) return true
        if (prevS.pwdttEnabled != nextS.pwdttEnabled ||
            prevS.pwdttPort != nextS.pwdttPort ||
            prevS.pwdttLink != nextS.pwdttLink ||
            prevS.pwdttWorkers != nextS.pwdttWorkers ||
            prevS.pwdttObfsMode != nextS.pwdttObfsMode ||
            prevS.pwdttTurnTcp != nextS.pwdttTurnTcp
        ) return true
        return DesktopYamlHelper.extractStructuralCoreFingerprint(prevYaml) !=
            DesktopYamlHelper.extractStructuralCoreFingerprint(nextYaml)
    }

    private fun hotSettingsKey(s: DesktopSettings): String = buildString {
        append(s.routingMode.name).append('|')
        append(s.multiProxyMode.name).append('|')
        append(s.globalSelectedGroup).append('|')
        append(s.globalProxyChain.joinToString(",")).append('|')
        append(s.globalTunnelAppsOnly).append('|')
        append(s.globalTunnelProcesses.joinToString(",")).append('|')
        append(s.appsOnlyBlacklist).append('|')
        append(s.appsOnlyProxyTarget).append('|')
        append(s.appsOnlyBlacklistProcesses.joinToString(","))
    }

    private fun refreshHotReloadChangedFlag() {
        val baseYaml = sessionBaselineConfigYaml
        val baseS = sessionBaselineSettings
        hasHotReloadChanges = running && baseYaml != null && baseS != null && (
            DesktopYamlHelper.normalizeYaml(configYaml) != DesktopYamlHelper.normalizeYaml(baseYaml) ||
                hotSettingsKey(settings) != hotSettingsKey(baseS)
            )
    }

    fun applyHotReloadIfPossible(reason: String = "") {
        if (simModeActive) {
            revalidateSimulation()
            return
        }
        if (!running) {
            refreshConfigNeedsRestart()
            return
        }
        val prevS = appliedSettings ?: settings
        val prevYaml = appliedConfigYaml ?: configYaml
        if (computeRuntimeFingerprint() == appliedRuntimeFingerprint) {
            configNeedsRestart = false
            refreshHotReloadChangedFlag()
            return
        }
        if (requiresFullRestart(prevS, settings, prevYaml, configYaml)) {
            configNeedsRestart = true
            return
        }
        val targetSettings = settings
        val targetYaml = configYaml
        val targetFp = computeRuntimeFingerprint(targetSettings, targetYaml)
        controllerScope.launch(Dispatchers.IO) {
            val runtimeYaml = DesktopYamlHelper.buildRuntimeYaml(
                rawYaml = targetYaml,
                settings = targetSettings,
                effectiveMixedPort = activeMixedPort,
                effectiveDnsPort = activeDnsPort
            )
            coreClient.reloadCore(runtimeYaml).fold(
                onSuccess = {
                    appliedConfigYaml = targetYaml
                    appliedSettings = targetSettings
                    appliedRuntimeFingerprint = targetFp
                    configNeedsRestart = false
                    val targetsToClose = pendingCloseRerouteTargets.toList()
                    pendingCloseRerouteTargets.clear()
                    if (targetsToClose.isNotEmpty()) {
                        targetsToClose.distinct().forEach { (tv, isProc) ->
                            coreClient.closeAndPurgeConnectionsMatching(tv, isProc)
                        }
                        snapshot = coreClient.getConnectionsSnapshot()
                    }
                    pendingTopologyReroutes = pendingTopologyReroutes
                        .filterKeys { !it.startsWith("sim:") }
                        .mapValues { (_, v) -> v.copy(appliedHot = true) }
                    liveProxyGroups = coreClient.getProxyGroupsLive()
                    val portNote = if (activeMixedPort != targetSettings.mixedPort) " (порт $activeMixedPort)" else ""
                    statusText = "Активен · ${targetSettings.routingMode.label} · ${targetSettings.trafficMode.label}$portNote"
                    refreshHotReloadChangedFlag()
                    hotReloadNotice = if (reason.isNotBlank()) "На горячую: $reason" else "Применено на горячую"
                    addLog("INFO", "Router", "Применено на горячую без перезапуска${if (reason.isNotBlank()) " ($reason)" else ""}")
                },
                onFailure = { err ->
                    pendingCloseRerouteTargets.clear()
                    configNeedsRestart = true
                    bannerText = "Ошибка горячего применения: ${err.message ?: "неизвестная ошибка"}"
                    addLog("ERROR", "Router", bannerText)
                }
            )
        }
    }

    /** Откатывает все горячие изменения к исходному виду сессии и удаляет незакреплённые авто-версии этой сессии. */
    fun rollbackHotChanges() {
        val baseYaml = sessionBaselineConfigYaml ?: return
        val baseS = sessionBaselineSettings ?: return
        val idsToDrop = sessionHotVersionIds.toSet()
        if (idsToDrop.isNotEmpty()) {
            DesktopStoreManager.deleteUnnamedSnapshotsByIds(idsToDrop)
        }
        sessionHotVersionIds = emptyList()
        val restoredSettings = settings.copy(
            routingMode = baseS.routingMode,
            multiProxyMode = baseS.multiProxyMode,
            globalSelectedGroup = baseS.globalSelectedGroup,
            globalProxyChain = baseS.globalProxyChain,
            globalTunnelAppsOnly = baseS.globalTunnelAppsOnly,
            globalTunnelProcesses = baseS.globalTunnelProcesses,
            appsOnlyBlacklist = baseS.appsOnlyBlacklist,
            appsOnlyProxyTarget = baseS.appsOnlyProxyTarget,
            appsOnlyBlacklistProcesses = baseS.appsOnlyBlacklistProcesses
        )
        settings = restoredSettings
        DesktopSettingsStore.save(restoredSettings)
        configYaml = baseYaml
        DesktopDirs.configFile.writeText(baseYaml, Charsets.UTF_8)
        val updatedProfiles = profiles.map { p ->
            if (p.id == restoredSettings.activeProfileId) p.copy(configYaml = baseYaml, updatedAt = System.currentTimeMillis()) else p
        }
        profiles = updatedProfiles
        DesktopStoreManager.saveProfiles(updatedProfiles)
        pendingTopologyReroutes = emptyMap()
        topologyRerouteNotice = ""
        maybeWriteAutoSyncFile(restoredSettings, baseYaml, forceOverwrite = true)
        if (running) {
            applyHotReloadIfPossible("откат к исходной сессии")
        } else {
            hasHotReloadChanges = false
            hotReloadNotice = ""
        }
        addLog("INFO", "Router", "Горячие изменения откачены к исходной конфигурации сессии (незакреплённые авто-версии удалены)")
    }

    fun flushDnsAndFakeIp() {
        if (!running) {
            dnsFlushNotice = "Запустите маршрутизатор для сброса DNS/FakeIP"
            return
        }
        controllerScope.launch(Dispatchers.IO) {
            val msg = coreClient.flushDnsAndFakeIp()
            if (DesktopPlatform.isWindows) {
                coreClient.flushWindowsDnsCacheAsync()
            }
            dnsFlushNotice = msg
            addLog("INFO", "DNS", msg)
            delay(3500)
            if (dnsFlushNotice == msg) dnsFlushNotice = ""
        }
    }

    fun refreshConfigNeedsRestart() {
        val applied = appliedRuntimeFingerprint
        val diff = running && applied != null && computeRuntimeFingerprint() != applied
        if (!diff) {
            configNeedsRestart = false
        } else {
            val prevS = appliedSettings ?: settings
            val prevYaml = appliedConfigYaml ?: configYaml
            configNeedsRestart = requiresFullRestart(prevS, settings, prevYaml, configYaml)
        }
        refreshHotReloadChangedFlag()
    }

    /**
     * Список активных конечных подключений для панели статуса:
     * показываются только цели (proxy-groups или отдельные прокси), явно указанные в активных rules (или режиме),
     * без раскрытия внутренних участников proxy-groups.
     */
    fun activeConnectionNames(): List<String> {
        val result = LinkedHashSet<String>()
        val seenLower = HashSet<String>()
        fun addUnique(name: String) {
            val clean = name.trim()
            if (clean.isNotEmpty() && seenLower.add(clean.lowercase(Locale.US))) {
                result.add(clean)
            }
        }
        if (zapretRunning) addUnique("Zapret")
        if (tgWsRunning) addUnique("TG-WS")

        val builtinsSkip = setOf(
            "DIRECT", "REJECT", "REJECT-DROP", "PASS", "GLOBAL", "COMPATIBLE",
            "BYEDPI", "ZAPRET", "TG-WS", "TG-WS-PROXY", "PWDTT"
        )
        var byeDpiCoveredByGroup = false
        var pwdttCoveredByGroup = false
        var byeDpiDirectInRules = false
        var pwdttDirectInRules = false

        if (running) {
            val yamlSource = appliedConfigYaml ?: configYaml
            val sActive = appliedSettings ?: settings
            val activeGroupsByLower = DesktopYamlHelper.parseProxyGroupEntries(yamlSource)
                .filter { !it.commented }
                .associateBy { it.name.trim().lowercase(Locale.US) }
            val activeProxiesByLower = DesktopYamlHelper.parseProxyEntries(yamlSource)
                .filter { !it.commented }
                .associateBy { it.name.trim().lowercase(Locale.US) }
            val liveGroupByLower = liveProxyGroups.associateBy { it.name.trim().lowercase(Locale.US) }

            val ruleTargets: List<String> = when (sActive.routingMode) {
                DesktopRoutingMode.GLOBAL -> {
                    when {
                        sActive.globalProxyChain.isNotEmpty() -> sActive.globalProxyChain
                        sActive.globalSelectedGroup.equals("GLOBAL", true) ->
                            listOfNotNull(liveGroupByLower["global"]?.now?.takeIf { it.isNotBlank() })
                        else -> listOfNotNull(sActive.globalSelectedGroup.takeIf { it.isNotBlank() })
                    }
                }
                DesktopRoutingMode.APPS_ONLY -> {
                    if (sActive.appsOnlyBlacklist) {
                        sActive.appsOnlyProxyTarget.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        DesktopYamlHelper.extractAllProcessRules(yamlSource)
                            .flatMap { (_, target) -> target.split(",").map { it.trim() } }
                            .filter { it.isNotEmpty() }
                    }
                }
                DesktopRoutingMode.RULE -> {
                    DesktopYamlHelper.extractActiveRuleTargets(yamlSource)
                }
                DesktopRoutingMode.DIRECT -> emptyList()
            }

            ruleTargets.forEach { rawTarget ->
                val clean = rawTarget.trim()
                val upper = clean.uppercase(Locale.US)
                if (clean.isEmpty() || clean.startsWith("__mw_")) return@forEach
                if (upper == "BYEDPI") {
                    byeDpiDirectInRules = true
                    return@forEach
                }
                if (upper == "PWDTT") {
                    pwdttDirectInRules = true
                    return@forEach
                }
                if (upper in builtinsSkip) return@forEach

                val lower = clean.lowercase(Locale.US)
                val grp = activeGroupsByLower[lower]
                if (grp != null) {
                    val live = liveGroupByLower[lower]
                    val liveNowUpper = live?.now?.trim()?.uppercase(Locale.US).orEmpty()
                    val isGroupRoutedActive = live == null || liveNowUpper !in setOf("DIRECT", "REJECT", "REJECT-DROP")
                    if (isGroupRoutedActive) {
                        addUnique(grp.name.trim())
                        if (liveNowUpper == "BYEDPI" || grp.proxies.any { it.equals("ByeDPI", true) }) {
                            byeDpiCoveredByGroup = true
                        }
                        if (liveNowUpper == "PWDTT" || grp.proxies.any { it.equals("PWDTT", true) }) {
                            pwdttCoveredByGroup = true
                        }
                    }
                } else {
                    val proxy = activeProxiesByLower[lower]
                    if (proxy != null) {
                        addUnique(proxy.name.trim())
                    }
                }
            }
        }

        if (byeDpiRunning && (byeDpiDirectInRules || !byeDpiCoveredByGroup)) {
            addUnique("ByeDPI")
        }
        if (pwdttManager.isRunning && (pwdttDirectInRules || !pwdttCoveredByGroup)) {
            addUnique("PWDTT")
        }

        return result.toList()
    }

    fun syncTgWs(targetSettings: DesktopSettings = settings): Boolean {
        val ok = tgWsManager.startIfActive(targetSettings, configYaml) { lvl, m -> addLog(lvl, "TG-WS", m) }
        tgWsRunning = tgWsManager.isRunning
        tgWsStatus = tgWsManager.statusText
        return ok
    }

    fun stopTgWsNow() {
        tgWsManager.stop()
        tgWsRunning = false
        tgWsStatus = tgWsManager.statusText
    }

    /**
     * Единый контроллер движка обхода DPI (прокси "ByeDPI" в config.yaml):
     * - Если обход DPI выключен: останавливаются и ciadpi (включая зависшие процессы), и Zapret;
     * - Если выбрана стратегия Zapret: работает только Zapret (WinDivert/nfqws), а ciadpi полностью остановлен;
     * - Если выбрана стратегия ByeDPI: Zapret остановлен, а ciadpi запускается ТОЛЬКО когда запущен маршрутизатор
     *   (forceStartByeDpi = true), чтобы ciadpi.exe не висел постоянно в фоне на Windows при остановленном маршрутизаторе.
     */
    fun syncDpiEngine(targetSettings: DesktopSettings = settings, forceStartByeDpi: Boolean = running): Boolean {
        if (!targetSettings.byeDpiEnabled) {
            byeDpiManager.stop()
            byeDpiRunning = false
            byeDpiStatus = "Отключён"
            zapretManager.stop(silent = true)
            zapretRunning = false
            zapretStatus = "Отключён"
            return false
        }
        return if (targetSettings.isZapretActiveStrategy) {
            byeDpiManager.stop()
            byeDpiRunning = false
            byeDpiStatus = "Неактивен (выбрана стратегия Zapret: ${targetSettings.zapretStrategy.removeSuffix(".bat")})"
            val ok = zapretManager.startIfActive(targetSettings, configYaml) { lvl, m -> addLog(lvl, "Zapret", m) }
            zapretRunning = zapretManager.isRunning
            zapretStatus = zapretManager.statusText
            ok
        } else {
            zapretManager.stop(silent = true)
            zapretRunning = false
            zapretStatus = "Неактивен (выбрана стратегия ByeDPI)"
            if (!forceStartByeDpi) {
                byeDpiManager.stop()
                byeDpiRunning = false
                byeDpiStatus = "Готов (запустится с маршрутизатором · :${targetSettings.byeDpiPort})"
                return false
            }
            val ok = byeDpiManager.start(targetSettings) { lvl, m -> addLog(lvl, "ByeDPI", m) }
            byeDpiRunning = byeDpiManager.isRunning
            byeDpiStatus = byeDpiManager.statusText
            ok
        }
    }

    fun refreshEngineStates() {
        val byeAlive = byeDpiManager.isProcessAlive()
        if (byeDpiRunning != byeAlive) {
            byeDpiRunning = byeAlive
            byeDpiStatus = if (byeAlive) {
                byeDpiManager.statusText
            } else if (!settings.byeDpiEnabled) {
                "Отключён"
            } else if (settings.isZapretActiveStrategy) {
                "Неактивен (выбрана стратегия Zapret)"
            } else if (!running) {
                "Готов (запустится с маршрутизатором · :${settings.byeDpiPort})"
            } else {
                "Остановлен"
            }
        }
        val zapAlive = zapretManager.isProcessAlive()
        if (zapretRunning != zapAlive) {
            zapretRunning = zapAlive
            zapretStatus = if (zapAlive) zapretManager.statusText else "Остановлен"
        }
        if (tgWsRunning != tgWsManager.isRunning) {
            tgWsRunning = tgWsManager.isRunning
            tgWsStatus = tgWsManager.statusText
        }
    }

    fun syncZapret(targetSettings: DesktopSettings = settings): Boolean = syncDpiEngine(targetSettings)

    fun stopZapretNow() {
        zapretManager.stop()
        zapretRunning = false
        zapretStatus = zapretManager.statusText
    }

    fun syncByeDpi(targetSettings: DesktopSettings = settings): Boolean = syncDpiEngine(targetSettings)

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun loadOrCreateConfig(): String {
        val f = DesktopDirs.configFile
        if (!f.exists()) {
            f.writeText(DesktopYamlHelper.normalizeYaml(DefaultDesktopConfig.defaultYaml), Charsets.UTF_8)
        }
        return DesktopYamlHelper.normalizeYaml(f.readText(Charsets.UTF_8))
    }

    fun addLog(level: String, tag: String, msg: String) {
        val item = DesktopLogEntry(timeFmt.format(Date()), level, tag, msg)
        val limit = settings.logMaxLines.coerceIn(50, 20000)
        logs = (listOf(item) + logs).take(limit)
    }

    fun recordLocalSyncHistory(forSettings: DesktopSettings = settings) {
        val activeProfName = profiles.firstOrNull { it.id == forSettings.activeProfileId }?.name
            ?: profiles.firstOrNull()?.name
            ?: "Профиль ${forSettings.deviceName}"
        syncHistory = DesktopStoreManager.recordSyncHistoryModification(
            profileName = activeProfName,
            deviceName = forSettings.deviceName
        )
    }

    fun updateSettings(next: DesktopSettings, save: Boolean = true, writeSync: Boolean = true) {
        if (simModeActive) {
            settings = next
            revalidateSimulation()
            return
        }
        val prevFp = computeRuntimeFingerprint(settings, configYaml)
        val prevLogMax = settings.logMaxLines.coerceIn(50, 20000)
        val nextLogMax = next.logMaxLines.coerceIn(50, 20000)
        settings = next
        if (logs.size > nextLogMax) {
            logs = logs.take(nextLogMax)
        } else if (running && nextLogMax > prevLogMax) {
            runCatching {
                val coreLogs = coreClient.fetchLogs()
                if (coreLogs.isNotEmpty()) {
                    logs = (coreLogs.reversed() + logs).distinctBy { it.time + it.tag + it.message }.take(nextLogMax)
                }
            }
        }
        if (save) {
            DesktopSettingsStore.save(next)
            if (writeSync) {
                recordLocalSyncHistory(next)
                maybeWriteAutoSyncFile(next, configYaml)
            }
        }
        if (running && computeRuntimeFingerprint(next, configYaml) != prevFp) {
            applyHotReloadIfPossible("настройки маршрутизации")
        } else {
            refreshConfigNeedsRestart()
        }
    }

    fun saveConfigYaml(newYaml: String, label: String = "Сохранение YAML", writeSync: Boolean = true): Boolean {
        val normalized = DesktopYamlHelper.normalizeYaml(newYaml)
        if (simModeActive) {
            if (normalized == DesktopYamlHelper.normalizeYaml(configYaml)) return false
            configYaml = normalized
            profiles = profiles.map { p ->
                if (p.id == settings.activeProfileId) p.copy(configYaml = normalized, updatedAt = System.currentTimeMillis()) else p
            }
            revalidateSimulation()
            return true
        }
        if (normalized == DesktopYamlHelper.normalizeYaml(configYaml)) {
            refreshConfigNeedsRestart()
            return false
        }
        configYaml = normalized
        DesktopDirs.configFile.writeText(normalized, Charsets.UTF_8)
        val createdId = DesktopStoreManager.recordYamlSnapshot(normalized, label, isNamed = false)
        if (running && !createdId.isNullOrBlank()) {
            sessionHotVersionIds = sessionHotVersionIds + createdId
        }
        val updatedProfiles = profiles.map { p ->
            if (p.id == settings.activeProfileId) p.copy(configYaml = normalized, updatedAt = System.currentTimeMillis()) else p
        }
        profiles = updatedProfiles
        DesktopStoreManager.saveProfiles(updatedProfiles)
        if (writeSync) {
            recordLocalSyncHistory(settings)
            maybeWriteAutoSyncFile(settings, normalized)
        }
        if (running) {
            applyHotReloadIfPossible(label)
        } else {
            refreshConfigNeedsRestart()
        }
        return true
    }

    fun switchProfile(profileId: String) {
        val target = profiles.firstOrNull { it.id == profileId } ?: return
        val nextSettings = settings.copy(activeProfileId = target.id)
        val (patchedYaml, applied) = DesktopStoreManager.applyProxyPatchesForProfile(
            yaml = target.configYaml,
            patches = proxyPatches,
            profileId = target.id,
            profileName = target.name,
            deviceName = nextSettings.deviceName
        )
        configYaml = patchedYaml
        DesktopDirs.configFile.writeText(patchedYaml, Charsets.UTF_8)
        updateSettings(nextSettings)
        val suffix = if (applied.isNotEmpty()) " (точечные патчи: ${applied.joinToString(", ")})" else ""
        addLog("INFO", "Profile", "Активирован профиль: ${target.name}$suffix")
        refreshConfigNeedsRestart()
    }

    fun applyActiveProxyPatches(note: String = "Точечный патч прокси"): List<String> {
        val activeProf = profiles.firstOrNull { it.id == settings.activeProfileId }
        val (patchedYaml, applied) = DesktopStoreManager.applyProxyPatchesForProfile(
            yaml = configYaml,
            patches = proxyPatches,
            profileId = settings.activeProfileId,
            profileName = activeProf?.name.orEmpty(),
            deviceName = settings.deviceName
        )
        if (applied.isNotEmpty() && patchedYaml != configYaml) {
            saveConfigYaml(patchedYaml, "$note (${applied.joinToString(", ")})")
            addLog("INFO", "ProxyPatch", "Применены точечные патчи для ${activeProf?.name ?: settings.activeProfileId}: ${applied.joinToString(", ")}")
        }
        return applied
    }

    fun resetSyncTracking() {
        lastSyncedFileHash = null
        pendingSyncConflict = null
        syncLastError = ""
    }

    fun forceWriteSyncFileNow(): Result<File> {
        val s = settings
        val path = s.autoSyncFilePath.trim()
        if (!s.autoSyncEnabled) return Result.failure(IllegalStateException("Синхронизация остановлена"))
        if (path.isEmpty()) return Result.failure(IllegalStateException("Путь к файлу не указан"))
        return runCatching {
            val f = File(path)
            if (f.exists() && f.isDirectory) error("Указанный путь — папка, а не файл")
            f.parentFile?.mkdirs()
            val payload = DesktopSettingsStore.exportSharedJsonV1(s, configYaml, profiles, proxyPatches)
            syncHistory = DesktopStoreManager.loadSyncHistory()
            f.writeText(payload, Charsets.UTF_8)
            lastSyncedFileHash = sha256Text(payload)
            lastSyncedLocalFingerprint = computeRuntimeFingerprint(s, configYaml)
            syncLastError = ""
            pendingSyncConflict = null
            f
        }.onFailure { err ->
            syncLastError = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка записи файла"
        }
    }

    private fun maybeWriteAutoSyncFile(s: DesktopSettings, yaml: String, forceOverwrite: Boolean = false) {
        if (!s.autoSyncEnabled) return
        val path = s.autoSyncFilePath.trim()
        if (path.isEmpty()) return
        if (pendingSyncConflict != null && !forceOverwrite) return
        runCatching {
            val f = File(path)
            if (f.exists() && f.isDirectory) error("Указанный путь — папка, а не файл")
            f.parentFile?.mkdirs()
            val payload = DesktopSettingsStore.exportSharedJsonV1(s, yaml, profiles, proxyPatches)
            syncHistory = DesktopStoreManager.loadSyncHistory()
            f.writeText(payload, Charsets.UTF_8)
            lastSyncedFileHash = sha256Text(payload)
            lastSyncedLocalFingerprint = computeRuntimeFingerprint(s, yaml)
            syncLastError = ""
        }.onFailure { err ->
            syncLastError = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка записи файла"
        }
    }

    fun checkExternalSyncFile() {
        if (simModeActive) return
        val path = settings.autoSyncFilePath.trim()
        if (!settings.autoSyncEnabled || path.isEmpty()) {
            lastSyncedFileHash = null
            pendingSyncConflict = null
            syncLastError = ""
            return
        }
        val f = File(path)
        if (!f.exists()) {
            syncLastError = if (f.parentFile != null && !f.parentFile.exists()) {
                "папка не найдена"
            } else {
                "файл не найден"
            }
            return
        }
        if (!f.isFile) {
            syncLastError = "указанный путь — папка, а не файл"
            return
        }
        if (!f.canRead()) {
            syncLastError = "нет прав на чтение файла"
            return
        }
        val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrElse { err ->
            syncLastError = err.message?.takeIf { it.isNotBlank() } ?: "ошибка чтения файла"
            return
        }
        if (raw.isBlank()) {
            syncLastError = "файл пуст"
            return
        }
        val fileHash = sha256Text(raw)
        if (fileHash == lastSyncedFileHash) {
            syncLastError = ""
            return
        }
        if (pendingSyncConflict?.externalHash == fileHash) {
            syncLastError = ""
            return
        }

        val parsed = runCatching { DesktopSettingsStore.importSharedJsonV1(raw, settings) }.getOrElse {
            syncLastError = "некорректный JSON-файл"
            return
        }
        syncLastError = ""
        syncHistory = DesktopStoreManager.loadSyncHistory()
        val (extSettings, extYaml) = parsed
        val resolvedExtYaml = extYaml ?: configYaml
        if (resolvedExtYaml == configYaml && extSettings.routingMode == settings.routingMode &&
            extSettings.byeDpiArgs == settings.byeDpiArgs && extSettings.byeDpiSni == settings.byeDpiSni
        ) {
            lastSyncedFileHash = fileHash
            lastSyncedLocalFingerprint = computeRuntimeFingerprint()
            return
        }

        val currentFp = computeRuntimeFingerprint()
        val hasLocalUnsyncedChanges = lastSyncedLocalFingerprint != null && currentFp != lastSyncedLocalFingerprint
        if (!hasLocalUnsyncedChanges || settings.syncAutoOverwriteConflicts) {
            applyExternalSyncPayload(raw, fileHash, extSettings, resolvedExtYaml)
        } else {
            pendingSyncConflict = DesktopSyncConflict(
                filePath = path,
                localYaml = configYaml,
                externalYaml = resolvedExtYaml,
                rawJson = raw,
                externalHash = fileHash
            )
            addLog("WARN", "Sync", "Обнаружен конфликт с внешним файлом синхронизации: ${f.name}")
        }
    }

    private fun applyExternalSyncPayload(
        rawJson: String,
        fileHash: String,
        extSettings: DesktopSettings,
        extYaml: String
    ) {
        val mergedSettings = extSettings.copy(
            autoSyncFilePath = settings.autoSyncFilePath,
            autoSyncEnabled = settings.autoSyncEnabled,
            syncAutoOverwriteConflicts = settings.syncAutoOverwriteConflicts
        )
        profiles = DesktopStoreManager.loadProfiles(extYaml)
        proxyPatches = DesktopStoreManager.loadProxyPatches()
        syncHistory = DesktopStoreManager.loadSyncHistory()
        settings = mergedSettings
        DesktopSettingsStore.save(mergedSettings)
        configYaml = extYaml
        DesktopDirs.configFile.writeText(extYaml, Charsets.UTF_8)
        DesktopStoreManager.recordYamlSnapshot(extYaml, "Внешняя синхронизация JSON")
        lastSyncedFileHash = fileHash
        lastSyncedLocalFingerprint = computeRuntimeFingerprint(mergedSettings, extYaml)
        syncLastError = ""
        pendingSyncConflict = null
        pendingChangesFromExternalSync = true
        pendingTopologyReroutes = emptyMap()
        topologyRerouteNotice = ""
        refreshConfigNeedsRestart()
        syncBannerMsg = if (running && configNeedsRestart) {
            "Подтянуты внешние изменения из JSON — проверьте и перезапустите роутер"
        } else {
            "Подтянуты изменения из файла синхронизации"
        }
        addLog("INFO", "Sync", "Подтянуты внешние изменения из JSON (без авто-перезапуска)")
    }

    fun resolveSyncConflictAcceptExternal() {
        val c = pendingSyncConflict ?: return
        runCatching {
            val (extSettings, extYaml) = DesktopSettingsStore.importSharedJsonV1(c.rawJson, settings)
            applyExternalSyncPayload(c.rawJson, c.externalHash, extSettings, extYaml ?: configYaml)
        }
    }

    fun resolveSyncConflictKeepLocal() {
        pendingSyncConflict = null
        maybeWriteAutoSyncFile(settings, configYaml, forceOverwrite = true)
        syncBannerMsg = "Файл синхронизации перезаписан локальной версией"
        addLog("INFO", "Sync", "Конфликт решён: файл синхронизации перезаписан локальной версией")
    }

    fun startAll(): Boolean {
        if (simModeActive) {
            revalidateSimulation()
            return simReport?.errorCount == 0
        }
        bannerText = ""
        val s = settings

        if (s.trafficMode == DesktopTrafficMode.TUN && DesktopPlatform.isWindows && !isAdmin) {
            bannerText = "Режим TUN (весь трафик) на Windows требует прав администратора — нажмите «🛡 Перезапустить от администратора» либо выберите режим «Системный прокси»."
            addLog("WARN", "Router", bannerText)
        }

        // 1. В первую очередь находим и принудительно останавливаем конфликтующие процессы/службы mihomo/clash
        coreClient.stopConflictingMihomoProcesses { lvl, m -> addLog(lvl, "Router", m) }

        val desiredDnsPort = DesktopYamlHelper.extractDnsListenPort(configYaml)
        // Если порты всё ещё удерживает наш собственный демон (например, после аварийной остановки),
        // мягко сбрасываем ядро и при необходимости перезапускаем mwcore-desktop до смены порта.
        if (coreClient.checkHealth() && (!coreClient.isTcpPortAvailable(s.mixedPort) || !coreClient.isTcpPortAvailable(desiredDnsPort) || !coreClient.isUdpPortAvailable(desiredDnsPort))) {
            coreClient.stopCore()
            if (!coreClient.waitPortsReleased(s.mixedPort, desiredDnsPort, timeoutMs = 1000L)) {
                addLog("WARN", "Router", "Перезапуск локального демона mwcore-desktop для гарантированного освобождения портов ${s.mixedPort}/$desiredDnsPort...")
                coreClient.restartDaemon()
                coreClient.waitPortsReleased(s.mixedPort, desiredDnsPort, timeoutMs = 1200L)
            }
        }

        // 2. Смена порта — только крайняя мера, если после очистки mihomo порт всё ещё занят сторонней программой
        val effMixedPort = coreClient.findFreePort(s.mixedPort, requireUdp = false)
        if (effMixedPort != s.mixedPort) {
            addLog("WARN", "Router", "Порт ${s.mixedPort} занят сторонним процессом (не mihomo) — резервный переход на свободный порт $effMixedPort")
        }
        val effDnsPort = coreClient.findFreePort(desiredDnsPort, requireUdp = true)
        if (effDnsPort != desiredDnsPort) {
            addLog("WARN", "Router", "DNS-порт $desiredDnsPort занят сторонним процессом (не mihomo) — резервный переход на свободный порт $effDnsPort")
        }
        activeMixedPort = effMixedPort
        activeDnsPort = effDnsPort

        val appliedFp = computeRuntimeFingerprint(s, configYaml)
        val runtimeYaml = DesktopYamlHelper.buildRuntimeYaml(
            rawYaml = configYaml,
            settings = s,
            effectiveMixedPort = effMixedPort,
            effectiveDnsPort = if (effDnsPort != desiredDnsPort) effDnsPort else null
        )

        // Запускаем вспомогательные движки ТОЛЬКО если явно включены (взаимоисключающий запуск ByeDPI vs Zapret)
        syncDpiEngine(s, forceStartByeDpi = true)
        pwdttManager.startIfActive(s) { lvl, m -> addLog(lvl, "PWDTT", m) }

        val res = coreClient.startCore(runtimeYaml)
        return res.fold(
            onSuccess = { info ->
                coreInfo = info
                syncTgWs(s)
                if (s.trafficMode == DesktopTrafficMode.SYSTEM_PROXY) {
                    SystemProxyHelper.enable(effMixedPort)
                } else if (s.trafficMode == DesktopTrafficMode.TUN) {
                    coreClient.flushWindowsDnsCacheAsync()
                }
                Thread.sleep(250)
                val coreLogs = coreClient.fetchLogs()
                if (coreLogs.isNotEmpty()) {
                    logs = (coreLogs.reversed() + logs).distinctBy { it.time + it.tag + it.message }.take(s.logMaxLines)
                }
                val tunErr = coreLogs.takeLast(20).firstOrNull {
                    (it.level == "ERROR" || it.level == "WARNING") && (
                        it.message.contains("Start TUN", true) ||
                            it.message.contains("create tun", true) ||
                            it.message.contains("wintun", true) ||
                            it.message.contains("Start Mixed", true) ||
                            it.message.contains("Start DNS", true)
                        )
                }
                if (tunErr != null) {
                    bannerText = "Ошибка ядра mihomo: ${tunErr.message}"
                }
                liveProxyGroups = coreClient.getProxyGroupsLive()
                appliedRuntimeFingerprint = appliedFp
                appliedConfigYaml = configYaml
                appliedSettings = s
                sessionBaselineConfigYaml = configYaml
                sessionBaselineSettings = s
                sessionHotVersionIds = emptyList()
                hasHotReloadChanges = false
                hotReloadNotice = ""
                configNeedsRestart = false
                pendingChangesFromExternalSync = false
                pendingTopologyReroutes = emptyMap()
                topologyRerouteNotice = ""
                syncBannerMsg = ""
                running = true
                val portNote = if (effMixedPort != s.mixedPort) " (порт $effMixedPort)" else ""
                val dpiSummary = when {
                    !s.byeDpiEnabled -> "DPI: Выкл"
                    s.isZapretActiveStrategy && zapretRunning -> "DPI: Zapret (${s.zapretStrategy.removeSuffix(".bat")})"
                    !s.isZapretActiveStrategy && byeDpiRunning -> "DPI: ByeDPI (:${s.byeDpiPort})"
                    else -> "DPI: Ошибка запуска"
                }
                val tgSummary = if (s.tgWsEnabled && tgWsRunning) "TG-WS: :${s.tgWsPort}" else "TG-WS: Выкл"
                statusText = "Активен · ${s.routingMode.label} · ${s.trafficMode.label}$portNote"
                addLog("INFO", "Router", "Запущен ($statusText · DNS:$effDnsPort · $dpiSummary · $tgSummary)")
                true
            },
            onFailure = { err ->
                byeDpiManager.stop()
                byeDpiRunning = false
                byeDpiStatus = "Остановлен"
                appliedRuntimeFingerprint = null
                configNeedsRestart = false
                running = false
                statusText = "Ошибка запуска"
                bannerText = err.message ?: "Не удалось запустить ядро"
                addLog("ERROR", "Router", bannerText)
                false
            }
        )
    }

    /**
     * Фиксирует, что конфиг/настройки изменились после последнего запуска (показывает баннер «Перезапустить»,
     * как в Android-версии), без ненадёжной «горячей» подмены поверх старого TUN/DNS.
     */
    fun reloadIfRunning() {
        applyHotReloadIfPossible()
    }

    /**
     * Полный чистый перезапуск маршрутизатора с актуальным config.yaml и настройками
     * (эквивалентен ручной остановке и запуску: закрывает старые соединения, сбрасывает DNS и пересобирает TUN).
     */
    fun restartAll(): Boolean {
        if (!restartGuard.compareAndSet(false, true)) return false
        return try {
            restarting = true
            statusText = "Перезапуск..."
            addLog("INFO", "Router", "Перезапуск роутера с актуальным config.yaml...")
            if (running) {
                stopAll(forRestart = true)
                Thread.sleep(220)
            }
            startAll()
        } finally {
            restarting = false
            restartGuard.set(false)
        }
    }

    fun stopAll(forRestart: Boolean = false) {
        if (simModeActive) {
            running = false
            statusText = "🧪 Симуляция остановлена"
            return
        }
        val wasTun = settings.trafficMode == DesktopTrafficMode.TUN
        SystemProxyHelper.disable()
        if (!settings.tgWsEnabled) {
            stopTgWsNow()
        }
        if (!settings.byeDpiEnabled || !settings.isZapretActiveStrategy) {
            stopZapretNow()
        }
        pwdttManager.stop()
        byeDpiManager.stop()
        byeDpiRunning = false
        byeDpiStatus = if (settings.byeDpiEnabled && !settings.isZapretActiveStrategy) {
            "Готов (запустится с маршрутизатором · :${settings.byeDpiPort})"
        } else {
            byeDpiManager.statusText
        }
        coreClient.stopCore()
        coreClient.waitPortsReleased(activeMixedPort, activeDnsPort, timeoutMs = 1200L)
        if (wasTun) {
            coreClient.flushWindowsDnsCacheAsync()
        }
        appliedRuntimeFingerprint = null
        sessionBaselineConfigYaml = null
        sessionBaselineSettings = null
        sessionHotVersionIds = emptyList()
        hasHotReloadChanges = false
        hotReloadNotice = ""
        if (!forRestart) {
            appliedConfigYaml = null
            appliedSettings = null
        }
        configNeedsRestart = false
        pendingChangesFromExternalSync = false
        pendingTopologyReroutes = emptyMap()
        topologyRerouteNotice = ""
        if (!forRestart) syncBannerMsg = ""
        running = false
        if (!forRestart) {
            statusText = "Остановлен"
            addLog("INFO", "Router", "Остановлен")
        }
        snapshot = DesktopConnectionsSnapshot()
        liveProxyGroups = emptyList()
    }

    fun shutdown() {
        dpiCancelFlag.set(true)
        runCatching { controllerScope.cancel() }
        SystemProxyHelper.disable()
        stopTgWsNow()
        stopZapretNow()
        pwdttManager.stop()
        byeDpiManager.stop()
        byeDpiRunning = false
        coreClient.stopCore()
        coreClient.shutdown()
    }
}

private val LocalCompactMode = compositionLocalOf { false }
private val LocalDesktopProxyColors = compositionLocalOf<Map<String, Color>> { emptyMap() }

@Composable
fun DesktopTooltipIconButton(
    icon: String,
    tooltip: String,
    shortcut: String = "",
    palette: DesktopPalette,
    enabled: Boolean = true,
    active: Boolean = false,
    accent: Boolean = false,
    borderColor: Color? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    label: String = "",
    onClick: () -> Unit
) {
    val bgBrush: Brush = containerColor?.let { SolidColor(it) } ?: when {
        !enabled -> SolidColor(palette.editorBg.copy(alpha = 0.55f))
        accent -> palette.primaryActionBrush
        active -> palette.softAccentBrush
        else -> SolidColor(Color.Transparent)
    }
    val fg = contentColor ?: when {
        !enabled -> palette.textMuted.copy(alpha = 0.55f)
        accent -> palette.primaryContent
        active -> palette.secondarySoftText
        else -> palette.textPrimary
    }
    val brdBrush: Brush = borderColor?.let { SolidColor(it) } ?: when {
        accent -> palette.primaryActionBorderBrush
        active -> palette.secondaryActionBorderBrush
        else -> SolidColor(palette.border)
    }
    TooltipArea(
        tooltip = {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tooltip, fontSize = 11.sp, color = palette.textPrimary)
                    if (shortcut.isNotBlank()) {
                        Text(
                            shortcut,
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        },
        delayMillis = 280,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 14.dp))
    ) {
        Box(
            modifier = Modifier
                .height(28.dp)
                .widthIn(min = 30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(bgBrush, RoundedCornerShape(6.dp))
                .border(1.dp, brdBrush, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = if (label.isNotBlank()) 8.dp else 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(icon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
                if (label.isNotBlank()) {
                    Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun DesktopAppRoot(controller: DesktopAppController) {
    val s = controller.settings
    val isDark = when (s.themeMode) {
        DesktopThemeMode.DARK -> true
        DesktopThemeMode.LIGHT -> false
        DesktopThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = remember(
        isDark,
        s.accentColorHex,
        s.accentColorHex2,
        s.accentGradientEnabled,
        s.accentButtonsStrength,
        s.accentSurfacesStrength
    ) {
        buildDesktopPalette(
            isDark = isDark,
            accentHex = s.accentColorHex,
            buttonsStrength = s.accentButtonsStrength,
            surfacesStrength = s.accentSurfacesStrength,
            accentHex2 = s.accentColorHex2,
            gradientEnabled = s.accentGradientEnabled
        )
    }
    val proxyColors = remember(controller.configYaml, isDark) {
        DesktopProxyColorPalette.buildColorMapFromYaml(controller.configYaml, isDark)
    }

    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val yamlScrollState = rememberScrollState()
    val yamlState = remember { DesktopYamlUiState(controller.configYaml) }

    LaunchedEffect(controller.configYaml) {
        yamlState.syncFromExternalConfig(controller.configYaml)
    }

    LaunchedEffect(Unit) {
        while (true) {
            controller.refreshEngineStates()
            delay(2000)
        }
    }

    LaunchedEffect(s.autoSyncFilePath, s.autoSyncEnabled) {
        if (!s.autoSyncEnabled || s.autoSyncFilePath.isBlank()) {
            controller.resetSyncTracking()
            return@LaunchedEffect
        }
        delay(350)
        while (true) {
            withContext(Dispatchers.IO) { controller.checkExternalSyncFile() }
            delay(4000)
        }
    }

    LaunchedEffect(controller.running, controller.simModeActive) {
        var tick = 0
        while (controller.running) {
            if (controller.simModeActive) {
                val baseDown = controller.snapshot.downSpeed.coerceAtLeast(12_000L)
                val baseUp = controller.snapshot.upSpeed.coerceAtLeast(3_000L)
                if (!controller.speedHistoryPaused) {
                    val jitter = ((tick % 5) - 2) * 1400L
                    controller.speedHistory = (controller.speedHistory + ((baseDown + jitter).coerceAtLeast(1024L) to baseUp)).takeLast(60)
                }
                tick++
                delay(1000)
                continue
            }
            val snap = withContext(Dispatchers.IO) { controller.coreClient.getConnectionsSnapshot() }
            val coreLogs = withContext(Dispatchers.IO) { controller.coreClient.fetchLogs() }
            controller.snapshot = snap
            if (!controller.speedHistoryPaused) {
                controller.speedHistory = (controller.speedHistory + (snap.downSpeed to snap.upSpeed)).takeLast(60)
            }
            val currentLogLimit = controller.settings.logMaxLines.coerceIn(50, 20000)
            if (coreLogs.isNotEmpty()) {
                controller.logs = (coreLogs.reversed() + controller.logs).distinctBy { it.time + it.tag + it.message }.take(currentLogLimit)
            } else if (controller.logs.size > currentLogLimit) {
                controller.logs = controller.logs.take(currentLogLimit)
            }
            if (tick % 3 == 0) {
                controller.liveProxyGroups = withContext(Dispatchers.IO) { controller.coreClient.getProxyGroupsLive() }
            }
            tick++
            delay(1000)
        }
    }

    val targetCandidates = remember(controller.configYaml) {
        DesktopYamlHelper.extractAllTargetCandidates(controller.configYaml)
    }

    val tabs = remember {
        listOf(
            Triple(0, "Главная", "⌂"),
            Triple(1, "Приложения", "⊞"),
            Triple(2, "YAML", "{}"),
            Triple(3, "Log / Топология", "☍"),
            Triple(4, "Настройки", "⚙")
        )
    }
    val compactLabels = remember {
        mapOf(0 to "Главная", 1 to "Прилож.", 2 to "YAML", 3 to "Топол.", 4 to "Настр.")
    }

    val activeConnNames = remember(
        controller.running, controller.zapretRunning, controller.byeDpiRunning,
        controller.tgWsRunning, controller.pwdttManager.isRunning,
        controller.liveProxyGroups, controller.configYaml, controller.appliedConfigYaml,
        controller.settings, controller.appliedSettings
    ) {
        controller.activeConnectionNames()
    }
    val activeProfNameGlobal = controller.profiles.firstOrNull { it.id == s.activeProfileId }?.name ?: s.activeProfileId

    MaterialTheme(
        colorScheme = if (isDark) darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.primaryContent,
            primaryContainer = palette.primarySoftBg,
            onPrimaryContainer = palette.primarySoftText,
            secondary = palette.secondary,
            onSecondary = palette.secondaryContent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            outlineVariant = palette.divider,
            error = palette.danger
        ) else lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.primaryContent,
            primaryContainer = palette.primarySoftBg,
            onPrimaryContainer = palette.primarySoftText,
            secondary = palette.secondary,
            onSecondary = palette.secondaryContent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            outlineVariant = palette.divider,
            error = palette.danger
        ),
        typography = DesktopTypography
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.appBgBrush)
        ) {
            val isCompact = maxWidth < 760.dp
            val baseDensity = LocalDensity.current
            val uiScaleFactor = (s.uiScalePercent.coerceIn(65, 150)) / 100f
            val scaledDensity = remember(baseDensity, uiScaleFactor) {
                Density(
                    density = baseDensity.density * uiScaleFactor,
                    fontScale = baseDensity.fontScale
                )
            }

            CompositionLocalProvider(
                LocalDesktopPalette provides palette,
                LocalDesktopProxyColors provides proxyColors,
                LocalCompactMode provides isCompact,
                LocalDensity provides scaledDensity,
                LocalTextStyle provides DesktopTypography.bodyMedium
            ) {
                val latestTargets by rememberUpdatedState(targetCandidates)
                val activeTabContent = remember {
                    movableContentOf {
                        val curPalette = LocalDesktopPalette.current
                        when (tab) {
                            0 -> DesktopDashboardTab(controller, curPalette, latestTargets)
                            1 -> DesktopProcessesTab(controller, curPalette, latestTargets)
                            2 -> DesktopYamlTab(controller, curPalette, latestTargets, yamlScrollState, yamlState)
                            3 -> DesktopLogAndTopologyTab(controller, curPalette)
                            4 -> DesktopSettingsTab(controller, curPalette)
                        }
                    }
                }
                val mainContent: @Composable ColumnScope.() -> Unit = {
                    val activeSimRep = controller.simReport
                    if (controller.simModeActive && activeSimRep != null) {
                        val hasErr = activeSimRep.errorCount > 0
                        val simTint = if (hasErr) palette.danger else palette.warning
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(simTint.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                .border(1.dp, simTint.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "🧪 РЕЖИМ СИМУЛЯЦИИ ОБЕЗЛИЧЕННОГО JSON · ${activeSimRep.sourceName}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = simTint
                                )
                                Text(
                                    text = "${activeSimRep.summaryLine} (песочница: ваш реальный конфиг и VPN не затронуты)",
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textSecondary
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(onClick = { controller.simShowReportDialog = true }) {
                                    Text(
                                        if (hasErr) "📋 Ошибки (${activeSimRep.errorCount})" else "📋 Отчёт валидации",
                                        fontSize = 10.5.sp,
                                        color = simTint
                                    )
                                }
                                Button(
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                                    onClick = { controller.exitAnonymizedSimulation() }
                                ) {
                                    Text("✕ Выйти из симуляции", fontSize = 10.5.sp)
                                }
                            }
                        }
                    }

                    if (controller.bannerText.isNotBlank()) {
                        if (isCompact) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.danger.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(controller.bannerText, fontSize = 11.sp, color = palette.danger)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (DesktopPlatform.isWindows && !controller.isAdmin) {
                                        OutlinedButton(onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                if (DesktopPlatform.relaunchAsAdmin()) {
                                                    controller.shutdown()
                                                    kotlin.system.exitProcess(0)
                                                }
                                            }
                                        }) {
                                            Text("🛡 От администратора", fontSize = 10.sp)
                                        }
                                    }
                                    TextButton(onClick = { controller.bannerText = "" }) {
                                        Text("Скрыть", fontSize = 11.sp, color = palette.danger)
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.danger.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(controller.bannerText, fontSize = 11.sp, color = palette.danger, modifier = Modifier.weight(1f))
                                if (DesktopPlatform.isWindows && !controller.isAdmin) {
                                    OutlinedButton(onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            if (DesktopPlatform.relaunchAsAdmin()) {
                                                controller.shutdown()
                                                kotlin.system.exitProcess(0)
                                            }
                                        }
                                    }) {
                                        Text("🛡 От администратора", fontSize = 10.sp)
                                    }
                                }
                                TextButton(onClick = { controller.bannerText = "" }) {
                                    Text("Скрыть", fontSize = 11.sp, color = palette.danger)
                                }
                            }
                        }
                    }

                    if (controller.syncBannerMsg.isNotBlank()) {
                        LaunchedEffect(controller.syncBannerMsg) {
                            val currentMsg = controller.syncBannerMsg
                            delay(5_000L)
                            if (controller.syncBannerMsg == currentMsg) {
                                controller.syncBannerMsg = ""
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(palette.softAccentBrush, RoundedCornerShape(7.dp))
                                .border(1.dp, palette.secondaryActionBorderBrush, RoundedCornerShape(7.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "⇄ ${controller.syncBannerMsg}",
                                fontSize = 11.sp,
                                color = palette.primarySoftText,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "✕",
                                fontSize = 11.sp,
                                color = palette.textMuted,
                                modifier = Modifier.clickable { controller.syncBannerMsg = "" }.padding(start = 8.dp)
                            )
                        }
                    }

                    DesktopRestartNeededBanner(controller, palette)

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        activeTabContent()
                    }
                }

                if (isCompact) {
                    // Мобильный вертикальный макет: компактный TopBar + контент на всю ширину + нижняя панель 5 вкладок как на Android
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.headerSurfaceBrush)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // Строка 1: Название + версия + статус + активный профиль
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = palette.textPrimary)) {
                                            append("mwExtendedRoutes")
                                        }
                                        withStyle(SpanStyle(fontFamily = DesktopMonoFont, color = palette.textMuted, fontSize = 10.sp)) {
                                            append(" v${DesktopPlatform.appVersion}")
                                        }
                                        withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                                        withStyle(SpanStyle(
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (controller.running) palette.success else palette.textMuted,
                                            fontSize = 11.sp
                                        )) {
                                            append(if (controller.running) "● Подкл." else "○ Выкл")
                                        }
                                        withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                                        withStyle(SpanStyle(color = palette.primarySoftText, fontWeight = FontWeight.Medium, fontSize = 11.sp)) {
                                            append(activeProfNameGlobal)
                                        }
                                    },
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                // Строка 2: Скорость + цветной список активных подключений (строго в 1 строку с Ellipsis)
                                Text(
                                    text = buildAnnotatedString {
                                        if (controller.running) {
                                            withStyle(SpanStyle(color = palette.textSecondary)) {
                                                append("↓${formatSpeedDesktop(controller.snapshot.downSpeed)} ↑${formatSpeedDesktop(controller.snapshot.upSpeed)}")
                                            }
                                            if (activeConnNames.isNotEmpty()) {
                                                withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                                            }
                                        }
                                        if (activeConnNames.isEmpty()) {
                                            withStyle(SpanStyle(color = palette.textMuted)) {
                                                append(if (controller.running) "DIRECT" else "Нет активных подключений")
                                            }
                                        } else {
                                            activeConnNames.forEachIndexed { cIdx, connName ->
                                                if (cIdx > 0) {
                                                    withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                                                }
                                                val cColor = DesktopProxyColorPalette.colorFor(connName, proxyColors, isDark)
                                                withStyle(SpanStyle(color = cColor, fontWeight = FontWeight.SemiBold)) {
                                                    append(connName)
                                                }
                                            }
                                        }
                                    },
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (controller.dpiTesting || controller.dpiSpeedTestingKey != null) {
                                val badgeText = if (controller.dpiTesting) {
                                    "⚡ ${controller.dpiProgressDone}/${controller.dpiProgressTotal.coerceAtLeast(1)}"
                                } else {
                                    "⚡ Скор."
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.primarySoftBg)
                                        .border(1.dp, palette.primary, RoundedCornerShape(6.dp))
                                        .clickable {
                                            controller.homeByeDpiExpanded = true
                                            controller.homeTesterExpanded = true
                                            tab = 0
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Text(badgeText, fontSize = 10.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.primary)
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            controller.releaseInfo?.takeIf { it.isNewer }?.let { rel ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.warning.copy(alpha = 0.16f))
                                        .border(1.dp, palette.warning, RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (!controller.updateBusy) {
                                                scope.launch(Dispatchers.IO) {
                                                    controller.updateBusy = true
                                                    DesktopUpdateManager.downloadAndApplyUpdate(rel) { pct, msg ->
                                                        controller.updateProgressPct = pct
                                                        controller.updateStatusMsg = msg
                                                    }.onFailure { err ->
                                                        controller.updateStatusMsg = "Ошибка: ${err.message}"
                                                        controller.updateBusy = false
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (controller.updateBusy) "${controller.updateProgressPct}%" else "↑ v${rel.cleanVersion}",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.warning
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            content = mainContent
                        )

                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.headerSurfaceBrush)
                                .padding(horizontal = 4.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEach { (idx, _, icon) ->
                                val active = tab == idx
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) palette.primaryActionBrush else SolidColor(Color.Transparent))
                                        .clickable { tab = idx }
                                        .padding(vertical = 5.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = icon,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) palette.primaryContent else palette.textMuted
                                    )
                                    Text(
                                        text = compactLabels[idx] ?: "",
                                        fontSize = 10.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) palette.primaryContent else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Широкий десктопный макет с аккуратной левой навигацией и индикаторами движков
                    val activeProfName = controller.profiles.firstOrNull { it.id == s.activeProfileId }?.name ?: s.activeProfileId
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .width(204.dp)
                                .fillMaxHeight()
                                .background(palette.headerSurfaceBrush)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "mwExtendedRoutes",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "v${DesktopPlatform.appVersion} · ${DesktopPlatform.os.name}",
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                if (controller.dpiTesting || controller.dpiSpeedTestingKey != null) {
                                    Text(
                                        text = if (controller.dpiTesting) "⚡ ${controller.dpiProgressDone}/${controller.dpiProgressTotal.coerceAtLeast(1)}" else "⚡ Скор.",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(palette.primarySoftBg)
                                            .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                            .clickable {
                                                controller.homeByeDpiExpanded = true
                                                controller.homeTesterExpanded = true
                                                tab = 0
                                            }
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            // Компактный блок версий всех модулей (mihomo, tg-ws, byedpi, zapret, pwdtt) с подсветкой обновлений, проверкой обновлений самой программы и кнопкой Обновить для Zapret
                            val anyModuleUpdate = controller.moduleVersions.any { it.hasUpdate }
                            val hasAppUpdate = controller.releaseInfo?.isNewer == true
                            val anyUpdateAvailable = anyModuleUpdate || hasAppUpdate
                            val hasCheckError = controller.moduleVersionsError.isNotBlank()
                            val allModulesChecked = controller.moduleVersions.all { it.checked } && !hasCheckError
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.editorBg)
                                    .border(
                                        1.dp,
                                        when {
                                            anyUpdateAvailable -> palette.warning.copy(alpha = 0.6f)
                                            hasCheckError -> palette.danger.copy(alpha = 0.6f)
                                            else -> palette.border
                                        },
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Модули",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary
                                    )
                                    Text(
                                        text = when {
                                            controller.moduleVersionsChecking -> "проверка…"
                                            anyUpdateAvailable -> "↑ есть обновл."
                                            hasCheckError -> "⚠ ошибка"
                                            allModulesChecked -> "✓ актуальные"
                                            else -> "встроенные"
                                        },
                                        fontSize = 9.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = if (anyUpdateAvailable || hasCheckError) FontWeight.Bold else FontWeight.Medium,
                                        color = when {
                                            controller.moduleVersionsChecking -> palette.textMuted
                                            anyUpdateAvailable -> palette.warning
                                            hasCheckError -> palette.danger
                                            allModulesChecked -> palette.success
                                            else -> palette.textMuted
                                        },
                                        modifier = Modifier.clickable(enabled = !controller.moduleVersionsChecking) {
                                            controller.refreshModuleVersions()
                                        }
                                    )
                                }
                                controller.moduleVersions.forEach { mod ->
                                    val openGithubOnClick = mod.hasUpdate && !mod.canSelfUpdate && mod.releaseUrl.isNotBlank()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .then(
                                                if (openGithubOnClick) {
                                                    Modifier.clickable { DesktopUpdateManager.openReleasePage(mod.releaseUrl) }
                                                } else Modifier
                                            ),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${mod.title} v${mod.currentVersion}",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            fontWeight = if (mod.hasUpdate) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (mod.hasUpdate) palette.warning else palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (mod.id == "zapret" && controller.zapretUpdatingInline) {
                                            Text(
                                                text = "обновл…",
                                                fontSize = 9.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.primary
                                            )
                                        } else if (mod.hasUpdate) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (mod.canSelfUpdate) {
                                                    Text(
                                                        text = "↑v${mod.latestVersion}",
                                                        fontSize = 9.sp,
                                                        fontFamily = DesktopMonoFont,
                                                        fontWeight = FontWeight.Bold,
                                                        color = palette.warning
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(palette.warning.copy(alpha = 0.18f))
                                                            .border(1.dp, palette.warning, RoundedCornerShape(4.dp))
                                                            .clickable(enabled = !controller.zapretUpdatingInline && !controller.dpiTesting) {
                                                                controller.updateZapretFromSidebar()
                                                            }
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    ) {
                                                        Text(
                                                            text = "Обновить",
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = palette.warning
                                                        )
                                                    }
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(palette.warning.copy(alpha = 0.14f))
                                                            .border(1.dp, palette.warning.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                                                            .clickable(enabled = mod.releaseUrl.isNotBlank()) {
                                                                DesktopUpdateManager.openReleasePage(mod.releaseUrl)
                                                            }
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    ) {
                                                        Text(
                                                            text = "↑v${mod.latestVersion} ↗",
                                                            fontSize = 9.sp,
                                                            fontFamily = DesktopMonoFont,
                                                            fontWeight = FontWeight.Bold,
                                                            color = palette.warning
                                                        )
                                                    }
                                                }
                                            }
                                        } else if (mod.errorMsg.isNotBlank()) {
                                            Text(
                                                text = "!",
                                                fontSize = 9.sp,
                                                fontFamily = DesktopMonoFont,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.danger
                                            )
                                        } else if (mod.checked) {
                                            Text(
                                                text = "✓",
                                                fontSize = 9.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.success
                                            )
                                        }
                                    }
                                }
                                if (controller.moduleVersionsError.isNotBlank() && !controller.moduleVersionsChecking) {
                                    Text(
                                        text = controller.moduleVersionsError,
                                        fontSize = 9.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.danger,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (controller.zapretUpdateInlineMsg.isNotBlank()) {
                                    Text(
                                        text = controller.zapretUpdateInlineMsg,
                                        fontSize = 9.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .clickable { tab = 4 }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Профиль: $activeProfName",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.primarySoftText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            controller.releaseInfo?.takeIf { it.isNewer }?.let { rel ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.warning.copy(alpha = 0.16f))
                                        .border(1.dp, palette.warning, RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (!controller.updateBusy) {
                                                scope.launch(Dispatchers.IO) {
                                                    controller.updateBusy = true
                                                    DesktopUpdateManager.downloadAndApplyUpdate(rel) { pct, msg ->
                                                        controller.updateProgressPct = pct
                                                        controller.updateStatusMsg = msg
                                                    }.onFailure { err ->
                                                        controller.updateStatusMsg = "Ошибка: ${err.message}"
                                                        controller.updateBusy = false
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (controller.updateBusy) {
                                            controller.updateStatusMsg.ifBlank { "Обновление ${controller.updateProgressPct}%..." }
                                        } else {
                                            "↑ Обновить до v${rel.cleanVersion}"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.warning,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = palette.divider, modifier = Modifier.padding(vertical = 2.dp))

                            tabs.forEach { (idx, label, icon) ->
                                val active = tab == idx
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (active) palette.primaryActionBrush else SolidColor(Color.Transparent))
                                        .border(
                                            width = 1.dp,
                                            brush = if (active) palette.primaryActionBorderBrush else SolidColor(Color.Transparent),
                                            shape = RoundedCornerShape(7.dp)
                                        )
                                        .clickable { tab = idx }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = icon,
                                        fontSize = 12.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) palette.primaryContent else palette.textMuted
                                    )
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) palette.primaryContent else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.weight(1f))
                            if (controller.dpiTesting || controller.dpiSpeedTestingKey != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.primarySoftBg)
                                        .border(1.dp, palette.primary.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                        .clickable {
                                            controller.homeByeDpiExpanded = true
                                            controller.homeTesterExpanded = true
                                            tab = 0
                                        }
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = when {
                                                controller.dpiSpeedTestingKey != null -> "⚡ Замер скорости"
                                                controller.dpiSpeedPhase -> "⚡ Скорость ${controller.dpiProgressDone}/${controller.dpiProgressTotal.coerceAtLeast(1)}"
                                                else -> "⚡ Тест ${controller.dpiProgressDone}/${controller.dpiProgressTotal.coerceAtLeast(1)}"
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.primary
                                        )
                                        if (controller.dpiTesting) {
                                            Text(
                                                text = "⏹",
                                                fontSize = 11.sp,
                                                color = palette.danger,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable { controller.stopDpiTest() }
                                                    .padding(horizontal = 4.dp)
                                            )
                                        }
                                    }
                                    if (controller.dpiTesting && controller.dpiProgressTotal > 0) {
                                        LinearProgressIndicator(
                                            progress = {
                                                (controller.dpiProgressDone.toFloat() / controller.dpiProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                                            },
                                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                            color = palette.primary,
                                            trackColor = palette.surface
                                        )
                                    }
                                    if (controller.dpiBusyMsg.isNotBlank()) {
                                        Text(
                                            text = controller.dpiBusyMsg,
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = palette.divider)

                            // Статусы движков в подвале сайдбара
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (controller.running) "● Маршрутизатор активен" else "○ Остановлен",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (controller.running) palette.success else palette.textMuted
                                )
                                if (controller.running) {
                                    Text(
                                        text = "↓ ${formatSpeedDesktop(controller.snapshot.downSpeed)} · ↑ ${formatSpeedDesktop(controller.snapshot.upSpeed)}",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.textSecondary
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val sidebarEntries = buildList<Pair<String, Boolean>> {
                                        activeConnNames
                                            .take(10)
                                            .forEach { connName -> add(connName to true) }
                                        if (isEmpty() && controller.running) {
                                            add("DIRECT" to true)
                                        }
                                    }
                                    if (sidebarEntries.isEmpty()) {
                                        Text(
                                            text = "Нет активных подключений",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted
                                        )
                                    } else {
                                        sidebarEntries.forEach { (connName, isOn) ->
                                            val connColor = DesktopProxyColorPalette.colorFor(connName, proxyColors, isDark)
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(if (isOn) connColor.copy(alpha = 0.16f) else palette.surface)
                                                    .border(
                                                        1.dp,
                                                        if (isOn) connColor.copy(alpha = 0.65f) else palette.border,
                                                        RoundedCornerShape(4.dp)
                                                    )
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = connName,
                                                    fontSize = 9.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isOn) connColor else palette.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(palette.divider)
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            content = mainContent
                        )
                    }
                }
                DesktopMiddleMouseOverlay()
                controller.pendingSyncConflict?.let { conflict ->
                    DesktopSyncConflictDialog(
                        conflict = conflict,
                        palette = palette,
                        onAcceptExternal = { controller.resolveSyncConflictAcceptExternal() },
                        onKeepLocal = { controller.resolveSyncConflictKeepLocal() }
                    )
                }
                if (controller.simShowReportDialog) {
                    controller.simReport?.let { simRep ->
                        DesktopSimValidationReportDialog(
                            report = simRep,
                            palette = palette,
                            onDismiss = { controller.simShowReportDialog = false },
                            onRevalidate = { controller.revalidateSimulation() },
                            onExitSimulation = { controller.exitAnonymizedSimulation() }
                        )
                    }
                }
                if (controller.simShowPasteDialog) {
                    DesktopSimPasteJsonDialog(
                        palette = palette,
                        onDismiss = { controller.simShowPasteDialog = false },
                        onRunSimulation = { rawJson ->
                            val res = controller.enterAnonymizedSimulation(rawJson, "вставленный JSON")
                            if (res.isSuccess) {
                                controller.simShowPasteDialog = false
                                null
                            } else {
                                res.exceptionOrNull()?.message ?: "Не удалось разобрать JSON"
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopDashboardTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Быстрое переключение профилей (как на Android, с горизонтальным скроллом на узких окнах)
        if (controller.profiles.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Профиль:", fontSize = 11.sp, color = palette.textSecondary)
                controller.profiles.forEach { prof ->
                    val active = prof.id == s.activeProfileId
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                controller.switchProfile(prof.id)
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(prof.name, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                    }
                }
            }
        }

        DesktopDashboardRoutingCard(controller, palette, targetCandidates)
        DesktopDashboardProxiesCard(controller, palette)

        // Сворачиваемая карточка «Встроенные подключения»: ByeDPI + Zapret (Desktop) + TG-WS-Proxy + PWDTT
        val activeBuiltinSummary = buildList {
            if (s.byeDpiEnabled) {
                if (s.isZapretActiveStrategy) {
                    add("Zapret (${s.zapretStrategy.removeSuffix(".bat")})")
                } else {
                    add("ByeDPI (:${s.byeDpiPort} · SNI: ${s.byeDpiSni})")
                }
            }
            if (s.tgWsEnabled) add("TG-WS (:${s.tgWsPort})")
            if (s.pwdttEnabled) add("PWDTT (:${s.pwdttPort})")
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { controller.homeBuiltinCardExpanded = !controller.homeBuiltinCardExpanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Встроенные подключения (${activeBuiltinSummary.size}/3)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (activeBuiltinSummary.isEmpty()) {
                            "Все встроенные подключения выключены (запускаются только при включении)"
                        } else {
                            "Активны: ${activeBuiltinSummary.joinToString(" · ")}"
                        },
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (activeBuiltinSummary.isNotEmpty()) palette.primary else palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(onClick = { controller.homeBuiltinCardExpanded = !controller.homeBuiltinCardExpanded }) {
                    Text(if (controller.homeBuiltinCardExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 11.sp)
                }
            }
            if (controller.homeBuiltinCardExpanded) {
                DesktopDashboardByeDpiCard(controller, palette)
                DesktopDashboardTgWsCard(controller, palette)
                DesktopDashboardPwdttCard(controller, palette)
            }
        }
    }
}

@Composable
private fun DesktopDashboardRoutingCard(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var showGlobalChainDialog by remember { mutableStateOf(false) }
    var showGlobalAppTooltip by remember { mutableStateOf(false) }

    val isCompact = LocalCompactMode.current
    var showDesktopDnsTooltip by remember { mutableStateOf(false) }

    // Карточка запуска и режимов маршрутизации
    Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.cardSurfaceBrush, RoundedCornerShape(12.dp))
                .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(12.dp))
                .padding(if (isCompact) 11.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        Text(controller.statusText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text(controller.coreInfo, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val startBgBrush: Brush = if (controller.running) SolidColor(palette.danger) else palette.primaryActionBrush
                        val startBrdBrush: Brush = if (controller.running) SolidColor(palette.danger) else palette.primaryActionBorderBrush
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(startBgBrush, RoundedCornerShape(8.dp))
                                .border(1.dp, startBrdBrush, RoundedCornerShape(8.dp))
                                .clickable(enabled = !controller.restarting) {
                                    scope.launch(Dispatchers.IO) {
                                        if (controller.running) controller.stopAll() else controller.startAll()
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    controller.restarting -> "Перезапуск..."
                                    controller.running -> "Остановить"
                                    else -> "Запустить"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (controller.running) Color.White else palette.primaryContent
                            )
                        }
                        if (controller.running) {
                            DesktopTooltipIconButton(
                                icon = "↻",
                                tooltip = "Полный перезапуск маршрутизатора",
                                palette = palette,
                                enabled = !controller.restarting,
                                active = controller.configNeedsRestart,
                                borderColor = if (controller.configNeedsRestart) palette.warning else palette.border,
                                containerColor = if (controller.configNeedsRestart) palette.warning.copy(alpha = 0.14f) else Color.Transparent,
                                contentColor = if (controller.configNeedsRestart) palette.warning else palette.primary,
                                onClick = { scope.launch(Dispatchers.IO) { controller.restartAll() } }
                            )
                            DesktopTooltipIconButton(
                                icon = "🧹",
                                tooltip = "Сбросить кэш DNS и пул FakeIP",
                                palette = palette,
                                enabled = !controller.restarting,
                                onClick = { controller.flushDnsAndFakeIp() }
                            )
                            if (controller.hasHotReloadChanges) {
                                DesktopTooltipIconButton(
                                    icon = "↩",
                                    label = "Откатить",
                                    tooltip = "Откатить горячие изменения к исходному виду сессии (незакреплённые авто-версии удалятся)",
                                    palette = palette,
                                    enabled = !controller.restarting,
                                    borderColor = palette.warning.copy(alpha = 0.8f),
                                    containerColor = palette.warning.copy(alpha = 0.12f),
                                    contentColor = palette.warning,
                                    onClick = { controller.rollbackHotChanges() }
                                )
                            }
                        }
                    }
                    if (controller.dnsFlushNotice.isNotBlank()) {
                        Text(controller.dnsFlushNotice, fontSize = 11.sp, color = palette.primary)
                    } else if (controller.hasHotReloadChanges && controller.hotReloadNotice.isNotBlank()) {
                        Text("⚡ ${controller.hotReloadNotice} (можно откатить кнопкой ↩ до остановки VPN)", fontSize = 11.sp, color = palette.textSecondary)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(controller.statusText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text(controller.coreInfo, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                        if (controller.dnsFlushNotice.isNotBlank()) {
                            Text(controller.dnsFlushNotice, fontSize = 11.sp, color = palette.primary)
                        } else if (controller.hasHotReloadChanges && controller.hotReloadNotice.isNotBlank()) {
                            Text("⚡ ${controller.hotReloadNotice}", fontSize = 11.sp, color = palette.textSecondary)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (controller.running) {
                            if (controller.hasHotReloadChanges) {
                                DesktopTooltipIconButton(
                                    icon = "↩",
                                    label = "Откатить",
                                    tooltip = "Откатить горячие изменения к исходному виду сессии (незакреплённые авто-версии удалятся)",
                                    palette = palette,
                                    enabled = !controller.restarting,
                                    borderColor = palette.warning.copy(alpha = 0.8f),
                                    containerColor = palette.warning.copy(alpha = 0.12f),
                                    contentColor = palette.warning,
                                    onClick = { controller.rollbackHotChanges() }
                                )
                            }
                            DesktopTooltipIconButton(
                                icon = "🧹",
                                tooltip = "Сбросить кэш DNS и пул FakeIP",
                                palette = palette,
                                enabled = !controller.restarting,
                                onClick = { controller.flushDnsAndFakeIp() }
                            )
                            DesktopTooltipIconButton(
                                icon = "↻",
                                tooltip = if (controller.restarting) "Перезапуск..." else "Полный перезапуск маршрутизатора",
                                palette = palette,
                                enabled = !controller.restarting,
                                active = controller.configNeedsRestart,
                                borderColor = if (controller.configNeedsRestart) palette.warning else palette.border,
                                containerColor = if (controller.configNeedsRestart) palette.warning.copy(alpha = 0.14f) else Color.Transparent,
                                contentColor = if (controller.configNeedsRestart) palette.warning else palette.primary,
                                onClick = { scope.launch(Dispatchers.IO) { controller.restartAll() } }
                            )
                        }
                        DesktopTooltipIconButton(
                            icon = when {
                                controller.restarting -> "…"
                                controller.running -> "⏹"
                                else -> "▶"
                            },
                            label = when {
                                controller.restarting -> "Перезапуск..."
                                controller.running -> "Стоп"
                                else -> "Старт"
                            },
                            tooltip = if (controller.running) "Остановить маршрутизатор" else "Запустить маршрутизатор",
                            palette = palette,
                            enabled = !controller.restarting,
                            accent = !controller.running,
                            containerColor = if (controller.running) palette.danger else null,
                            borderColor = if (controller.running) palette.danger else null,
                            contentColor = if (controller.running) Color.White else palette.primaryContent,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    if (controller.running) controller.stopAll() else controller.startAll()
                                }
                            }
                        )
                    }
                }
            }

            // Режим перехвата трафика, маршрутизация, DNS и режим мульти-прокси
            var showMultiProxyTooltip by remember { mutableStateOf(false) }
            val proxyColors = LocalDesktopProxyColors.current
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Трафик:", fontSize = 11.sp, color = palette.textSecondary)
                    DesktopTrafficMode.entries.forEach { tm ->
                        val active = s.trafficMode == tm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                                .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                .clickable {
                                    controller.updateSettings(s.copy(trafficMode = tm))
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.restartAll() }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(tm.label, fontSize = 11.sp, color = if (active) palette.secondaryActionContent else palette.textPrimary)
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("Режим:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                    DesktopRoutingMode.entries.forEach { rm ->
                        val active = s.routingMode == rm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                                .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                .clickable {
                                    controller.updateSettings(s.copy(routingMode = rm))
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(rm.label, fontSize = 11.sp, color = if (active) palette.secondaryActionContent else palette.textPrimary)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("DNS:", fontSize = 11.sp, color = palette.textSecondary)
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, CircleShape)
                            .clickable { showDesktopDnsTooltip = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("?", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.secondary)
                    }
                    DesktopDnsEnhancedMode.entries.forEach { dm ->
                        val active = s.dnsEnhancedMode == dm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                                .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                .clickable {
                                    if (s.dnsEnhancedMode != dm) {
                                        controller.updateSettings(s.copy(dnsEnhancedMode = dm))
                                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(dm.label, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = if (active) palette.secondaryActionContent else palette.textPrimary)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Несколько прокси:", fontSize = 11.sp, color = palette.textSecondary)
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, CircleShape)
                            .clickable { showMultiProxyTooltip = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("?", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.secondary)
                    }
                    DesktopMultiProxyMode.entries.forEach { mp ->
                        val active = s.multiProxyMode == mp
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                                .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                .clickable {
                                    if (s.multiProxyMode != mp) {
                                        controller.updateSettings(s.copy(multiProxyMode = mp))
                                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(mp.label, fontSize = 11.sp, color = if (active) palette.secondaryActionContent else palette.textPrimary)
                        }
                    }
                }
            }
            Text(
                text = if (s.multiProxyMode == DesktopMultiProxyMode.PRIORITY) {
                    "Приоритет (fallback): используется 1-й доступный прокси (A > B > C); при его отказе трафик автоматически переключается на следующий."
                } else {
                    "Цепочка (dialer-proxy): трафик проходит последовательно каскадом через все указанные узлы (A → B → C)."
                },
                fontSize = 11.sp,
                color = palette.textSecondary
            )
            if (showMultiProxyTooltip) {
                AlertDialog(
                    onDismissRequest = { showMultiProxyTooltip = false },
                    containerColor = palette.surface,
                    title = { Text("Режим работы нескольких прокси в правиле", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "• Цепочка (dialer-proxy) — трафик проходит последовательно через все указанные узлы (A → B → C). Например: сначала ByeDPI, затем зарубежный VLESS.",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "• Приоритет (fallback) — трафик идёт через первый доступный прокси из списка (A). Если он временно недоступен, mihomo автоматически переключается на следующий по приоритету (B, затем C).",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showMultiProxyTooltip = false }) { Text("Понятно") }
                    }
                )
            }
            if (showDesktopDnsTooltip) {
                AlertDialog(
                    onDismissRequest = { showDesktopDnsTooltip = false },
                    containerColor = palette.surface,
                    title = {
                        Text(
                            text = "Режим DNS: fake-ip или redir-host",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "• fake-ip — мгновенно возвращает приложениям виртуальный IP из диапазона 198.18.0.1/16 без ожидания DNS-ответа. Сайты открываются максимально быстро, но для игр, P2P/STUN, Xbox и прямых проверок IP могут требоваться исключения в fake-ip-filter.",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "• redir-host (+ sniffer) — DNS сразу возвращает всем приложениям настоящие IP-адреса. Игры, STUN/WebRTC, голосовые чаты и все DIRECT-приложения или сайты работают с реальными IP без необходимости вручную пополнять список fake-ip-filter.",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Ваш существующий блок fake-ip-filter в конфиге удалять не нужно — в режиме redir-host он просто игнорируется и не мешает работе.",
                                fontSize = 11.sp,
                                color = palette.primary
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showDesktopDnsTooltip = false }) { Text("Понятно") }
                    }
                )
            }

            if (s.routingMode == DesktopRoutingMode.GLOBAL) {
                val groupNames = remember(controller.configYaml) {
                    DesktopYamlHelper.extractProxyGroupNames(controller.configYaml)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Группа Global:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                        groupNames.forEach { gName ->
                            val active = s.globalSelectedGroup == gName && s.globalProxyChain.isEmpty()
                            val gColor = DesktopProxyColorPalette.colorFor(gName, proxyColors, palette.isDark)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) gColor else gColor.copy(alpha = 0.12f))
                                    .border(1.dp, if (active) gColor else gColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                    .clickable {
                                        controller.updateSettings(s.copy(globalSelectedGroup = gName, globalProxyChain = emptyList()))
                                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(gName, fontSize = 11.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else gColor)
                            }
                        }
                        OutlinedButton(onClick = { showGlobalChainDialog = true }) {
                            val sep = if (s.multiProxyMode == DesktopMultiProxyMode.PRIORITY) " > " else " → "
                            val lbl = if (s.multiProxyMode == DesktopMultiProxyMode.PRIORITY) "Приоритет" else "Цепочка"
                            Text(
                                text = if (s.globalProxyChain.isEmpty()) "⛓ $lbl прокси" else "⛓ ${s.globalProxyChain.joinToString(sep)}",
                                fontSize = 11.sp,
                                color = palette.primary
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Checkbox(
                            checked = s.globalTunnelAppsOnly,
                            onCheckedChange = { checked ->
                                controller.updateSettings(s.copy(globalTunnelAppsOnly = checked))
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                        )
                        Text(
                            text = "Туннелировать только выбранные приложения (из вкладки «Приложения»)",
                            fontSize = 11.sp,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(palette.surface)
                                .border(1.dp, palette.border, CircleShape)
                                .clickable { showGlobalAppTooltip = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("?", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.primary)
                        }
                    }
                }
                if (showGlobalAppTooltip) {
                    AlertDialog(
                        onDismissRequest = { showGlobalAppTooltip = false },
                        containerColor = palette.surface,
                        title = { Text("Фильтр приложений в режиме Global", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
                        text = {
                            Text(
                                "Если галочка включена, выбранная группа или цепочка Global применяется только к тем приложениям, которым задан маршрут во вкладке «Приложения», а все остальные процессы ОС идут напрямую (DIRECT).",
                                fontSize = 12.sp,
                                color = palette.textSecondary
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { showGlobalAppTooltip = false }) { Text("Понятно") }
                        }
                    )
                }
            }

            if (s.routingMode == DesktopRoutingMode.APPS_ONLY) {
                DesktopDashboardAppsOnlyPanel(controller, palette)
            }
        }

    if (showGlobalChainDialog) {
        DesktopProxyChainDialog(
            title = "Цепочка прокси (Global)",
            candidates = targetCandidates,
            initialHops = s.globalProxyChain,
            palette = palette,
            onDismiss = { showGlobalChainDialog = false },
            onConfirm = { hops ->
                showGlobalChainDialog = false
                controller.updateSettings(s.copy(globalProxyChain = hops))
                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
        )
    }
}

@Composable
private fun DesktopDashboardAppsOnlyPanel(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var showAddProcessDialog by remember { mutableStateOf(false) }
    var editingProcessForChain by remember { mutableStateOf<String?>(null) }
    var showBlacklistChainDialog by remember { mutableStateOf(false) }

                val allCandidates = remember(controller.configYaml) {
                    DesktopYamlHelper.extractAllTargetsForPicker(controller.configYaml)
                }
                val allProcessRules = remember(controller.configYaml) {
                    DesktopYamlHelper.extractAllProcessRules(controller.configYaml)
                }
                val whitelistRules = remember(allProcessRules) {
                    allProcessRules.filter { (_, target) ->
                        !target.equals("DIRECT", true) && !target.equals("REJECT", true)
                    }
                }
                val activeBlacklistTarget = s.appsOnlyProxyTarget.ifBlank {
                    allCandidates.firstOrNull { !it.equals("DIRECT", true) && !it.equals("REJECT", true) } ?: "DIRECT"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isCompact = LocalCompactMode.current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(6.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            false to (if (isCompact) "Белый список" else "Белый список (Выбранные → свои прокси, остальное → DIRECT)"),
                            true to (if (isCompact) "Чёрный список" else "Чёрный список (Невыбранные → 1 прокси / цепочка, выбранные → DIRECT)")
                        ).forEach { (isBl, title) ->
                            val active = s.appsOnlyBlacklist == isBl
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.primary else Color.Transparent)
                                    .clickable {
                                        if (s.appsOnlyBlacklist != isBl) {
                                            controller.updateSettings(s.copy(appsOnlyBlacklist = isBl))
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) palette.primaryContent else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!s.appsOnlyBlacklist) {
                        if (whitelistRules.isEmpty()) {
                            Text("Список приложений пуст — весь трафик идёт напрямую (DIRECT).", fontSize = 11.sp, color = palette.textMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                whitelistRules.forEach { (proc, target) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(proc, fontSize = 12.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.primarySoftBg)
                                                .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                                                .clickable { editingProcessForChain = proc }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(target.split(",").joinToString(" → "), fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                                        }
                                        TextButton(onClick = {
                                            val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc, "")
                                            controller.saveConfigYaml(updated)
                                        }) {
                                            Text("✕", fontSize = 11.sp, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = { showAddProcessDialog = true }) {
                            Text("+ Добавить приложение и выбрать прокси", fontSize = 11.sp, color = palette.primary)
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Единый прокси / цепочка для невыбранных:", fontSize = 11.sp, color = palette.textSecondary)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(activeBlacklistTarget.split(",").joinToString(" → "), fontSize = 12.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.primary, modifier = Modifier.align(Alignment.CenterVertically))
                                OutlinedButton(onClick = { showBlacklistChainDialog = true }) {
                                    Text("Выбрать прокси / цепочку", fontSize = 11.sp, color = palette.primary)
                                }
                            }
                        }

                        val excludedProcs = remember(s.appsOnlyBlacklistProcesses, allProcessRules) {
                            (s.appsOnlyBlacklistProcesses + allProcessRules.filter { it.second.equals("DIRECT", true) }.map { it.first }).distinct()
                        }
                        if (excludedProcs.isEmpty()) {
                            Text("Исключений нет — все приложения идут через выбранный маршрут.", fontSize = 11.sp, color = palette.textMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                excludedProcs.forEach { proc ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(proc, fontSize = 12.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                        Text("DIRECT", fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                        TextButton(onClick = {
                                            controller.updateSettings(s.copy(appsOnlyBlacklistProcesses = s.appsOnlyBlacklistProcesses.filterNot { it.equals(proc, true) }))
                                            val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc, "")
                                            if (updated != controller.configYaml) controller.saveConfigYaml(updated)
                                            else if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }) {
                                            Text("✕", fontSize = 11.sp, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = { showAddProcessDialog = true }) {
                            Text("+ Добавить приложение / процесс в чёрный список (DIRECT)", fontSize = 11.sp, color = palette.primary)
                        }
                    }

                    if (showBlacklistChainDialog) {
                        DesktopProxyChainDialog(
                            title = "Прокси / цепочка (Чёрный список)",
                            candidates = allCandidates,
                            initialHops = activeBlacklistTarget.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                            palette = palette,
                            onDismiss = { showBlacklistChainDialog = false },
                            onConfirm = { hops ->
                                showBlacklistChainDialog = false
                                controller.updateSettings(s.copy(appsOnlyProxyTarget = hops.joinToString(",")))
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                        )
                    }

                    val targetProc = editingProcessForChain
                    if (targetProc != null) {
                        val currentHops = allProcessRules.firstOrNull { it.first.equals(targetProc, true) }?.second
                            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
                        DesktopProxyChainDialog(
                            title = "Маршрут для $targetProc",
                            candidates = allCandidates,
                            initialHops = currentHops,
                            palette = palette,
                            onDismiss = { editingProcessForChain = null },
                            onConfirm = { hops ->
                                editingProcessForChain = null
                                val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, targetProc, hops.joinToString(","))
                                controller.saveConfigYaml(updated)
                            }
                        )
                    }

                    if (showAddProcessDialog) {
                        var customProc by remember { mutableStateOf("") }
                        var runningProcs by remember { mutableStateOf<List<DesktopProcessItem>>(emptyList()) }
                        LaunchedEffect(Unit) {
                            runningProcs = withContext(Dispatchers.IO) { DesktopProcessScanner.scanRunningProcesses() }
                        }
                        AlertDialog(
                            onDismissRequest = { showAddProcessDialog = false },
                            containerColor = palette.surface,
                            title = {
                                Text(
                                    text = if (!s.appsOnlyBlacklist) "Добавить приложение и выбрать прокси" else "Добавить приложение в исключения (DIRECT)",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = customProc,
                                            onValueChange = { customProc = it },
                                            label = { Text("Имя процесса (например chrome.exe или telegram-desktop)", fontSize = 10.sp) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            enabled = customProc.isNotBlank(),
                                            onClick = {
                                                val p = customProc.trim()
                                                showAddProcessDialog = false
                                                if (!s.appsOnlyBlacklist) {
                                                    editingProcessForChain = p
                                                } else {
                                                    controller.updateSettings(s.copy(appsOnlyBlacklistProcesses = (s.appsOnlyBlacklistProcesses + p).distinct()))
                                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                                }
                                            }
                                        ) { Text("ОК", fontSize = 11.sp) }
                                    }
                                    val filtered = remember(runningProcs, customProc) {
                                        val q = customProc.trim().lowercase()
                                        if (q.isEmpty()) runningProcs else runningProcs.filter { it.name.lowercase().contains(q) }
                                    }
                                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        items(filtered) { item ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.editorBg)
                                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        showAddProcessDialog = false
                                                        if (!s.appsOnlyBlacklist) {
                                                            editingProcessForChain = item.name
                                                        } else {
                                                            controller.updateSettings(s.copy(appsOnlyBlacklistProcesses = (s.appsOnlyBlacklistProcesses + item.name).distinct()))
                                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                                        }
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(item.name, fontSize = 12.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                                Text("${item.instances} инст.", fontSize = 10.sp, color = palette.textMuted)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showAddProcessDialog = false }) { Text("Закрыть") }
                            }
                        )
                    }
                }
}

@Composable
private fun DesktopTargetRulesInlinePanel(
    targetName: String,
    rules: List<DesktopTargetRuleItem>,
    newRuleType: String,
    newRuleValue: String,
    palette: DesktopPalette,
    onNewRuleTypeChange: (String) -> Unit,
    onNewRuleValueChange: (String) -> Unit,
    onToggleRule: (DesktopTargetRuleItem, Boolean) -> Unit,
    onEditRuleTarget: (DesktopTargetRuleItem) -> Unit,
    onDeleteRule: (DesktopTargetRuleItem) -> Unit,
    onAddRule: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(color = palette.divider)
        if (rules.isEmpty()) {
            Text(
                text = "Нет правил rules, напрямую указывающих на «$targetName». Можно добавить правило ниже:",
                fontSize = 11.sp,
                color = palette.textMuted
            )
        } else {
            rules.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = !r.commented,
                        onCheckedChange = { en -> onToggleRule(r, en) }
                    )
                    Text(
                        text = "${r.type} · ${r.value}",
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (r.commented) palette.textMuted else palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                            .clickable { onEditRuleTarget(r) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "→ ${r.target}",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primarySoftText
                        )
                    }
                    TextButton(onClick = { onDeleteRule(r) }) {
                        Text("✕", fontSize = 10.sp, color = palette.danger)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf("DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "IP-CIDR", "PROCESS-NAME").forEach { rt ->
                    val act = newRuleType == rt
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (act) palette.primary else palette.surface)
                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                            .clickable { onNewRuleTypeChange(rt) }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(rt, fontSize = 9.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textSecondary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newRuleValue,
                    onValueChange = onNewRuleValueChange,
                    label = { Text("Домен / IP / процесс для $targetName", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newRuleValue.isNotBlank(),
                    onClick = onAddRule
                ) {
                    Text("+ Правило", fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun DesktopDashboardProxiesCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var proxyUriInput by remember { mutableStateOf("") }
    var proxyImportFeedback by remember { mutableStateOf("") }
    var expandedRulesForTarget by remember { mutableStateOf<String?>(null) }
    var newRuleType by remember { mutableStateOf("DOMAIN-SUFFIX") }
    var newRuleValue by remember { mutableStateOf("") }
    var pingingAll by remember { mutableStateOf(false) }

    // Модальные окна редактирования YAML-блоков и перенаправления правил
    var editingProxyEntry by remember { mutableStateOf<DesktopProxyEntry?>(null) }
    var editingProxyYamlText by remember { mutableStateOf("") }
    var showAddRawProxyDialog by remember { mutableStateOf(false) }
    var rawProxyBlockInput by remember {
        mutableStateOf("  - name: \"My-Proxy\"\n    type: socks5\n    server: 127.0.0.1\n    port: 1080\n    udp: true")
    }
    var editingGroupYamlName by remember { mutableStateOf<String?>(null) }
    var editingGroupYamlBlock by remember { mutableStateOf("") }
    var deletingGroupTarget by remember { mutableStateOf<String?>(null) }
    var groupRedirectChoice by remember { mutableStateOf("DIRECT") }
    var editingRuleForTarget by remember { mutableStateOf<DesktopTargetRuleItem?>(null) }

    // Диалоги переназначения правил при отключении прокси/группы и возврата при повторном включении
    var pendingDisableTargetName by remember { mutableStateOf<String?>(null) }
    var pendingDisableIsProxy by remember { mutableStateOf(false) }
    var disableRuleCount by remember { mutableStateOf(0) }
    var disableRedirectChoice by remember { mutableStateOf("DIRECT") }
    var disableRememberBackup by remember { mutableStateOf(true) }
    var disableExclusiveProxies by remember { mutableStateOf<List<String>>(emptyList()) }
    var disableExclusiveProxiesChecked by remember { mutableStateOf(true) }
    var disableLinkedGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingRestoreBackup by remember { mutableStateOf<DesktopRuleRedirectBackup?>(null) }
    var restoreBackupRuleCount by remember { mutableStateOf(0) }

    val parsedProxies = remember(controller.configYaml) {
        DesktopYamlHelper.parseProxyEntries(controller.configYaml)
    }
    val parsedGroups = remember(controller.configYaml) {
        DesktopYamlHelper.parseProxyGroupEntries(controller.configYaml)
    }
    val allTargets = remember(controller.configYaml) {
        DesktopYamlHelper.extractAllTargetCandidates(controller.configYaml)
    }
    val liveGroupsByName = remember(controller.liveProxyGroups) {
        controller.liveProxyGroups.associateBy { it.name.lowercase() }
    }
    val activeGroups = remember(parsedGroups) { parsedGroups.filter { !it.commented } }
    val activeProxies = remember(parsedProxies) { parsedProxies.filter { !it.commented } }
    val activeGroupPreviewItems = remember(activeGroups, liveGroupsByName) {
        activeGroups.take(4).map { g ->
            val liveNow = liveGroupsByName[g.name.lowercase()]?.now?.takeIf { it.isNotBlank() }
            if (liveNow != null) "${g.name}→$liveNow" else g.name
        }
    }
    val activeGroupOverflowSuffix = if (activeGroups.size > 4) " (+${activeGroups.size - 4})" else ""
    val activeProxiesPreviewItems = remember(activeProxies, s) {
        buildList {
            if (s.byeDpiEnabled) add(if (s.isZapretActiveStrategy) "Zapret" else "ByeDPI")
            if (s.tgWsEnabled) add("TG-WS")
            if (s.pwdttEnabled) add("PWDTT")
            activeProxies.forEach { p ->
                if (none { it.equals(p.name, ignoreCase = true) }) add(p.name)
            }
        }
    }
    val activeProxiesVisibleItems = remember(activeProxiesPreviewItems) { activeProxiesPreviewItems.take(5) }
    val activeProxiesOverflowSuffix = if (activeProxiesPreviewItems.size > 5) " (+${activeProxiesPreviewItems.size - 5})" else ""
    val homeProxyColors = LocalDesktopProxyColors.current
    val isCompact = LocalCompactMode.current

    fun applyDesktopGroupToggle(
        groupName: String,
        enable: Boolean,
        redirectTarget: String?,
        rememberBackup: Boolean,
        restoreBackup: DesktopRuleRedirectBackup?,
        exclusiveToDisable: List<String>
    ) {
        var updated = DesktopYamlHelper.toggleProxyGroupCommented(controller.configYaml, groupName, enable)
        var extraNote = ""
        if (!enable) {
            val disabledProxies = mutableListOf<String>()
            exclusiveToDisable.forEach { pName ->
                val nextYaml = DesktopYamlHelper.toggleProxyCommented(updated, pName, false)
                if (nextYaml != updated) {
                    updated = nextYaml
                    disabledProxies.add(pName)
                }
            }
            if (disabledProxies.isNotEmpty()) {
                extraNote += " · выкл. прокси: ${disabledProxies.joinToString(", ")}"
            }
            var prefixes = emptyList<String>()
            if (!redirectTarget.isNullOrBlank()) {
                val (redirectedYaml, pfx) = DesktopYamlHelper.redirectActiveRulesForTarget(updated, groupName, redirectTarget)
                updated = redirectedYaml
                prefixes = pfx
                if (pfx.isNotEmpty()) {
                    extraNote += " · правил: ${pfx.size} → $redirectTarget"
                }
            }
            if ((rememberBackup && prefixes.isNotEmpty()) || disabledProxies.isNotEmpty()) {
                DesktopRuleBackupStore.saveBackup(
                    DesktopRuleRedirectBackup(
                        disabledTarget = groupName,
                        redirectedTo = if (rememberBackup) redirectTarget.orEmpty() else "",
                        rulePrefixes = if (rememberBackup) prefixes else emptyList(),
                        isProxy = false,
                        autoDisabledProxies = disabledProxies
                    )
                )
            }
        } else {
            val existingBackup = restoreBackup ?: DesktopRuleBackupStore.loadBackup(groupName, isProxy = false)
            val restoredProxies = mutableListOf<String>()
            existingBackup?.autoDisabledProxies?.forEach { pName ->
                val nextYaml = DesktopYamlHelper.toggleProxyCommented(updated, pName, true)
                if (nextYaml != updated) {
                    updated = nextYaml
                    restoredProxies.add(pName)
                }
            }
            if (restoredProxies.isNotEmpty()) {
                extraNote += " · вкл. прокси: ${restoredProxies.joinToString(", ")}"
            }
            if (restoreBackup != null) {
                val (restoredYaml, count) = DesktopYamlHelper.restoreRedirectedRulesForTarget(updated, restoreBackup)
                updated = restoredYaml
                DesktopRuleBackupStore.clearBackup(groupName, isProxy = false)
                if (count > 0) extraNote += " · возвращено правил: $count"
            } else if (existingBackup != null && existingBackup.rulePrefixes.isEmpty() && existingBackup.extraGroupRules.isEmpty()) {
                DesktopRuleBackupStore.clearBackup(groupName, isProxy = false)
            }
        }
        val logLabel = (if (enable) "Включена группа $groupName" else "Отключена группа $groupName") + extraNote
        controller.saveConfigYaml(updated, logLabel)
        if (!enable && controller.settings.globalSelectedGroup.equals(groupName, ignoreCase = true)) {
            val remainingGroups = DesktopYamlHelper.parseProxyGroupEntries(updated).filter { !it.commented }
            val fallback = if (!redirectTarget.isNullOrBlank() && remainingGroups.any { it.name.equals(redirectTarget, ignoreCase = true) }) {
                redirectTarget
            } else {
                remainingGroups.firstOrNull()?.name.orEmpty()
            }
            controller.updateSettings(controller.settings.copy(globalSelectedGroup = fallback))
        }
        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
    }

    fun applyDesktopProxyToggle(
        proxyName: String,
        enable: Boolean,
        redirectTarget: String?,
        rememberBackup: Boolean,
        restoreBackup: DesktopRuleRedirectBackup?,
        linkedGroups: List<String>
    ) {
        var updated = DesktopYamlHelper.toggleProxyCommented(controller.configYaml, proxyName, enable)
        var extraNote = ""
        if (!enable) {
            val disabledGrps = mutableListOf<String>()
            linkedGroups.forEach { gName ->
                val nextYaml = DesktopYamlHelper.toggleProxyGroupCommented(updated, gName, false)
                if (nextYaml != updated) {
                    updated = nextYaml
                    disabledGrps.add(gName)
                }
            }
            if (disabledGrps.isNotEmpty()) {
                extraNote += " · выкл. группы: ${disabledGrps.joinToString(", ")}"
            }
            var directPrefixes = emptyList<String>()
            val extraMap = LinkedHashMap<String, List<String>>()
            if (!redirectTarget.isNullOrBlank()) {
                val (r1, p1) = DesktopYamlHelper.redirectActiveRulesForTarget(updated, proxyName, redirectTarget)
                updated = r1
                directPrefixes = p1
                linkedGroups.forEach { gName ->
                    val (r2, p2) = DesktopYamlHelper.redirectActiveRulesForTarget(updated, gName, redirectTarget)
                    updated = r2
                    if (p2.isNotEmpty()) extraMap[gName] = p2
                }
                val totalRedirected = directPrefixes.size + extraMap.values.sumOf { it.size }
                if (totalRedirected > 0) {
                    extraNote += " · правил: $totalRedirected → $redirectTarget"
                }
            }
            if ((rememberBackup && (directPrefixes.isNotEmpty() || extraMap.isNotEmpty())) || disabledGrps.isNotEmpty()) {
                DesktopRuleBackupStore.saveBackup(
                    DesktopRuleRedirectBackup(
                        disabledTarget = proxyName,
                        redirectedTo = if (rememberBackup) redirectTarget.orEmpty() else "",
                        rulePrefixes = if (rememberBackup) directPrefixes else emptyList(),
                        isProxy = true,
                        autoDisabledGroups = disabledGrps,
                        extraGroupRules = if (rememberBackup) extraMap else emptyMap()
                    )
                )
            }
        } else {
            val existingBackup = restoreBackup ?: DesktopRuleBackupStore.loadBackup(proxyName, isProxy = true)
            val restoredGrps = mutableListOf<String>()
            existingBackup?.autoDisabledGroups?.forEach { gName ->
                val nextYaml = DesktopYamlHelper.toggleProxyGroupCommented(updated, gName, true)
                if (nextYaml != updated) {
                    updated = nextYaml
                    restoredGrps.add(gName)
                }
            }
            if (restoredGrps.isNotEmpty()) {
                extraNote += " · вкл. группы: ${restoredGrps.joinToString(", ")}"
            }
            if (restoreBackup != null) {
                val (restoredYaml, count) = DesktopYamlHelper.restoreRedirectedRulesForTarget(updated, restoreBackup)
                updated = restoredYaml
                DesktopRuleBackupStore.clearBackup(proxyName, isProxy = true)
                if (count > 0) extraNote += " · возвращено правил: $count"
            } else if (existingBackup != null && existingBackup.rulePrefixes.isEmpty() && existingBackup.extraGroupRules.isEmpty()) {
                DesktopRuleBackupStore.clearBackup(proxyName, isProxy = true)
            }
        }
        val logLabel = (if (enable) "Включён прокси $proxyName" else "Отключён прокси $proxyName") + extraNote
        controller.saveConfigYaml(updated, logLabel)
        if (!enable) {
            val curGlobal = controller.settings.globalSelectedGroup
            if (curGlobal.isNotBlank() && (curGlobal.equals(proxyName, ignoreCase = true) || linkedGroups.any { it.equals(curGlobal, ignoreCase = true) })) {
                val remainingGroups = DesktopYamlHelper.parseProxyGroupEntries(updated).filter { !it.commented }
                val fallback = if (!redirectTarget.isNullOrBlank() && remainingGroups.any { it.name.equals(redirectTarget, ignoreCase = true) }) {
                    redirectTarget
                } else {
                    remainingGroups.firstOrNull()?.name.orEmpty()
                }
                controller.updateSettings(controller.settings.copy(globalSelectedGroup = fallback))
            }
        }
        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
    }

    fun requestToggleDesktopGroup(groupName: String, enable: Boolean) {
        if (!enable) {
            val activeRulesCount = DesktopYamlHelper.countActiveRulesTargeting(controller.configYaml, groupName)
            val exclusiveMembers = DesktopYamlHelper.findExclusiveActiveMemberProxies(controller.configYaml, groupName)
            if (activeRulesCount > 0 || exclusiveMembers.isNotEmpty()) {
                val defaultReplacement = if (activeRulesCount > 0) {
                    activeGroups.firstOrNull { !it.name.equals(groupName, ignoreCase = true) }?.name ?: "DIRECT"
                } else ""
                pendingDisableTargetName = groupName
                pendingDisableIsProxy = false
                disableRuleCount = activeRulesCount
                disableRedirectChoice = defaultReplacement
                disableRememberBackup = true
                disableExclusiveProxies = exclusiveMembers
                disableExclusiveProxiesChecked = true
                disableLinkedGroups = emptyList()
            } else {
                applyDesktopGroupToggle(groupName, false, null, false, null, emptyList())
            }
        } else {
            val backup = DesktopRuleBackupStore.loadBackup(groupName, isProxy = false)
            val restorable = if (backup != null) DesktopYamlHelper.countRestorableRulesForTarget(controller.configYaml, backup) else 0
            applyDesktopGroupToggle(groupName, true, null, false, null, emptyList())
            if (backup != null && restorable > 0) {
                pendingRestoreBackup = backup
                restoreBackupRuleCount = restorable
            }
        }
    }

    fun requestToggleDesktopProxy(proxyName: String, enable: Boolean) {
        if (!enable) {
            val linkedGroups = DesktopYamlHelper.findLinkedGroupsForProxy(controller.configYaml, proxyName, onlyActive = true)
            val directRules = DesktopYamlHelper.countActiveRulesTargeting(controller.configYaml, proxyName)
            val linkedRules = linkedGroups.sumOf { DesktopYamlHelper.countActiveRulesTargeting(controller.configYaml, it) }
            val totalRules = directRules + linkedRules
            if (totalRules > 0) {
                val excluded = (linkedGroups + proxyName).map { it.lowercase() }.toSet()
                val defaultReplacement = activeGroups.firstOrNull { it.name.lowercase() !in excluded }?.name
                    ?: activeProxies.firstOrNull { it.name.lowercase() !in excluded }?.name
                    ?: "DIRECT"
                pendingDisableTargetName = proxyName
                pendingDisableIsProxy = true
                disableRuleCount = totalRules
                disableRedirectChoice = defaultReplacement
                disableRememberBackup = true
                disableExclusiveProxies = emptyList()
                disableExclusiveProxiesChecked = false
                disableLinkedGroups = linkedGroups
            } else {
                applyDesktopProxyToggle(proxyName, false, null, false, null, linkedGroups)
            }
        } else {
            val backup = DesktopRuleBackupStore.loadBackup(proxyName, isProxy = true)
            val restorable = if (backup != null) DesktopYamlHelper.countRestorableRulesForTarget(controller.configYaml, backup) else 0
            applyDesktopProxyToggle(proxyName, true, null, false, null, emptyList())
            if (backup != null && restorable > 0) {
                pendingRestoreBackup = backup
                restoreBackupRuleCount = restorable
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(if (isCompact) 11.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Шапка блока «Прокси и подключения» с информативным цветным превью при сворачивании
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { controller.homeProxiesCardExpanded = !controller.homeProxiesCardExpanded }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Прокси и подключения · Групп: ${activeGroups.size}/${parsedGroups.size} · Прокси: ${activeProxies.size}/${parsedProxies.size}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = DesktopProxyColorPalette.buildColoredSummary(
                        prefix = "Группы: ",
                        entries = activeGroupPreviewItems,
                        colorMap = homeProxyColors,
                        isDark = palette.isDark,
                        prefixColor = palette.textMuted,
                        sepColor = palette.textMuted,
                        separator = ", ",
                        suffix = activeGroupOverflowSuffix,
                        emptyText = "нет активных групп"
                    ),
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!controller.homeProxiesCardExpanded) {
                    Text(
                        text = DesktopProxyColorPalette.buildColoredSummary(
                            prefix = "Подключения: ",
                            entries = activeProxiesVisibleItems,
                            colorMap = homeProxyColors,
                            isDark = palette.isDark,
                            prefixColor = palette.textMuted,
                            sepColor = palette.textMuted,
                            separator = ", ",
                            suffix = activeProxiesOverflowSuffix,
                            emptyText = "нет активных подключений"
                        ),
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (controller.homeProxiesCardExpanded && controller.running) {
                    OutlinedButton(
                        enabled = !pingingAll,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                pingingAll = true
                                val newDelays = controller.proxyDelays.toMutableMap()
                                activeProxies.forEach { p ->
                                    newDelays[p.name] = controller.coreClient.testProxyDelay(p.name)
                                    controller.proxyDelays = newDelays.toMap()
                                }
                                pingingAll = false
                            }
                        }
                    ) {
                        Text(if (pingingAll) "Пинг..." else "⚡ Пинг всех", fontSize = 11.sp)
                    }
                }
                if (controller.homeProxiesCardExpanded) {
                    OutlinedButton(onClick = { controller.homeAddProxyExpanded = !controller.homeAddProxyExpanded }) {
                        Text(if (controller.homeAddProxyExpanded) "Скрыть доб. ▴" else "+ Добавить ▾", fontSize = 11.sp)
                    }
                }
                OutlinedButton(onClick = { controller.homeProxiesCardExpanded = !controller.homeProxiesCardExpanded }) {
                    Text(if (controller.homeProxiesCardExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 11.sp)
                }
            }
        }

        if (controller.homeProxiesCardExpanded) {
            // Сворачиваемая форма добавления прокси / YAML-блока / новой группы
            if (controller.homeAddProxyExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val addProxyAction = {
                        val raw = proxyUriInput.trim()
                        if (raw.startsWith("wdtt://", true) || raw.startsWith("qwdtt://", true)) {
                            val next = s.copy(pwdttLink = raw, pwdttEnabled = true)
                            controller.updateSettings(next)
                            proxyUriInput = ""
                            proxyImportFeedback = "Добавлен профиль PWDTT (127.0.0.1:${next.pwdttPort})"
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        } else {
                            val res = DesktopYamlHelper.appendProxyFromUri(controller.configYaml, raw)
                            if (res != null) {
                                controller.saveConfigYaml(res.first, "Добавлен прокси ${res.second}")
                                proxyUriInput = ""
                                proxyImportFeedback = "Добавлен прокси «${res.second}» в proxies и группу Proxy-${res.second}"
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            } else {
                                proxyImportFeedback = "Не удалось распознать ссылку (поддерживаются vless, vmess, hy2, trojan, tuic, ss, wg/awg, socks5, http, wdtt)"
                            }
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = proxyUriInput,
                                onValueChange = { proxyUriInput = it },
                                label = { Text("Ссылка прокси (vless://, vmess://, hy2://, trojan://, tuic://, wg://, awg://...)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = proxyUriInput.isNotBlank(),
                                onClick = addProxyAction,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("+ Добавить по ссылке", fontSize = 11.sp)
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = proxyUriInput,
                                onValueChange = { proxyUriInput = it },
                                label = { Text("Ссылка прокси (vless://, vmess://, hy2://, trojan://, tuic://, ss://, wg://, awg://, socks5://, wdtt://)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = proxyUriInput.isNotBlank(),
                                onClick = addProxyAction
                            ) {
                                Text("+ По ссылке", fontSize = 11.sp)
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = { showAddRawProxyDialog = true }) {
                            Text("+ YAML-блок прокси", fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = {
                            editingGroupYamlName = ""
                            editingGroupYamlBlock = "  - name: \"New-Group\"\n    type: select\n    proxies:\n      - DIRECT"
                        }) {
                            Text("+ Новая группа прокси", fontSize = 11.sp)
                        }
                    }
                    if (proxyImportFeedback.isNotBlank()) {
                        Text(proxyImportFeedback, fontSize = 11.sp, color = palette.primary)
                    }
                }
            }

            // 1. Встроенный сворачиваемый блок «Группы прокси (proxy-groups)» — БЕЗ внутреннего скролла!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeGroupsBlockExpanded = !controller.homeGroupsBlockExpanded }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Группы прокси (${activeGroups.size}/${parsedGroups.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (!controller.homeGroupsBlockExpanded) {
                            Text(
                                text = DesktopProxyColorPalette.buildColoredSummary(
                                    entries = activeGroupPreviewItems,
                                    colorMap = homeProxyColors,
                                    isDark = palette.isDark,
                                    prefixColor = palette.textMuted,
                                    sepColor = palette.textMuted,
                                    separator = ", ",
                                    suffix = activeGroupOverflowSuffix,
                                    emptyText = "нет активных групп"
                                ),
                                fontSize = 11.sp,
                                fontFamily = DesktopMonoFont,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = if (controller.running) {
                                    "Нажмите на узел внутри группы для переключения на лету · управляйте правилами каждой группы ниже"
                                } else {
                                    "Группы из секции proxy-groups · просмотр участников, включение/выключение и правила маршрутизации"
                                },
                                fontSize = 10.sp,
                                color = palette.textMuted
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (controller.homeGroupsBlockExpanded) {
                            OutlinedButton(onClick = {
                                editingGroupYamlName = ""
                                editingGroupYamlBlock = "  - name: \"New-Group\"\n    type: select\n    proxies:\n      - DIRECT"
                            }) {
                                Text("+ Группа", fontSize = 10.sp)
                            }
                        }
                        OutlinedButton(onClick = { controller.homeGroupsBlockExpanded = !controller.homeGroupsBlockExpanded }) {
                            Text(if (controller.homeGroupsBlockExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                        }
                    }
                }

                if (controller.homeGroupsBlockExpanded) {
                    if (parsedGroups.isEmpty()) {
                        Text(
                            "Секция proxy-groups пуста. Нажмите «+ Группа», чтобы создать группу маршрутизации.",
                            fontSize = 11.sp,
                            color = palette.textMuted
                        )
                    } else {
                        val proxyColors = LocalDesktopProxyColors.current
                        parsedGroups.forEach { grp ->
                            val grpColor = DesktopProxyColorPalette.colorFor(grp.name, proxyColors, palette.isDark)
                            val liveGrp = liveGroupsByName[grp.name.lowercase()]
                            val rulesForGroup = remember(controller.configYaml, grp.name) {
                                DesktopYamlHelper.extractRulesForTarget(controller.configYaml, grp.name)
                            }
                            val targetKey = "group::${grp.name}"
                            val rulesOpen = expandedRulesForTarget == targetKey
                            val membersList = liveGrp?.all?.takeIf { it.isNotEmpty() } ?: grp.proxies
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(8.dp))
                                    .border(
                                        1.dp,
                                        if (!grp.commented) grpColor.copy(alpha = 0.65f) else palette.border,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = grp.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (grp.commented) palette.textMuted else grpColor
                                            )
                                            Text(
                                                text = grp.type,
                                                fontSize = 10.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.textSecondary,
                                                modifier = Modifier
                                                    .background(palette.editorBg, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                            if (liveGrp != null && liveGrp.now.isNotBlank()) {
                                                val nowColor = DesktopProxyColorPalette.colorFor(liveGrp.now, proxyColors, palette.isDark)
                                                Text(
                                                    text = "→ ${liveGrp.now}",
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = nowColor,
                                                    modifier = Modifier
                                                        .background(nowColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                                        .border(1.dp, nowColor.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Узлов: ${membersList.size} · Правил: ${rulesForGroup.count { !it.commented }}/${rulesForGroup.size}",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted
                                        )
                                    }
                                    if (!isCompact) {
                                        OutlinedButton(onClick = {
                                            editingGroupYamlName = grp.name
                                            editingGroupYamlBlock = grp.rawBlock
                                        }) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(onClick = {
                                            expandedRulesForTarget = if (rulesOpen) null else targetKey
                                        }) { Text("Правила (${rulesForGroup.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(onClick = {
                                            deletingGroupTarget = grp.name
                                            groupRedirectChoice = "DIRECT"
                                        }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                    }
                                    Switch(
                                        checked = !grp.commented,
                                        onCheckedChange = { en ->
                                            requestToggleDesktopGroup(grp.name, en)
                                        }
                                    )
                                }
                                if (isCompact) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        OutlinedButton(onClick = {
                                            editingGroupYamlName = grp.name
                                            editingGroupYamlBlock = grp.rawBlock
                                        }) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(onClick = {
                                            expandedRulesForTarget = if (rulesOpen) null else targetKey
                                        }) { Text("Правила (${rulesForGroup.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(onClick = {
                                            deletingGroupTarget = grp.name
                                            groupRedirectChoice = "DIRECT"
                                        }) { Text("Удалить", fontSize = 10.sp, color = palette.danger) }
                                    }
                                }

                                // Участники группы (с живым переключением на лету при запущенном ядре)
                                if (membersList.isNotEmpty() && !grp.commented) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        membersList.forEach { candidate ->
                                            val isCurrent = liveGrp?.now == candidate
                                            val candColor = DesktopProxyColorPalette.colorFor(candidate, proxyColors, palette.isDark)
                                            val delayMs = controller.proxyDelays[candidate]
                                            val canSelectLive = controller.running && liveGrp != null
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (isCurrent) candColor else candColor.copy(alpha = 0.10f))
                                                    .border(
                                                        1.dp,
                                                        if (isCurrent) candColor else candColor.copy(alpha = 0.45f),
                                                        RoundedCornerShape(5.dp)
                                                    )
                                                    .then(
                                                        if (canSelectLive) {
                                                            Modifier.clickable {
                                                                scope.launch(Dispatchers.IO) {
                                                                    if (controller.coreClient.selectProxyInGroup(grp.name, candidate)) {
                                                                        controller.liveProxyGroups = controller.coreClient.getProxyGroupsLive()
                                                                    }
                                                                }
                                                            }
                                                        } else Modifier
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = candidate + (delayMs?.takeIf { it > 0 }?.let { " (${it}ms)" } ?: ""),
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isCurrent) Color.White else candColor
                                                )
                                            }
                                        }
                                    }
                                }

                                if (rulesOpen) {
                                    DesktopTargetRulesInlinePanel(
                                        targetName = grp.name,
                                        rules = rulesForGroup,
                                        newRuleType = newRuleType,
                                        newRuleValue = newRuleValue,
                                        palette = palette,
                                        onNewRuleTypeChange = { newRuleType = it },
                                        onNewRuleValueChange = { newRuleValue = it },
                                        onToggleRule = { r, en ->
                                            val updated = DesktopYamlHelper.toggleRuleLineCommented(controller.configYaml, r.rawLine, en)
                                            controller.saveConfigYaml(updated, if (en) "Включено правило ${r.value}" else "Отключено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onEditRuleTarget = { editingRuleForTarget = it },
                                        onDeleteRule = { r ->
                                            val updated = DesktopYamlHelper.removeRuleLine(controller.configYaml, r.rawLine)
                                            controller.saveConfigYaml(updated, "Удалено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onAddRule = {
                                            val updated = DesktopYamlHelper.addRuleForTarget(controller.configYaml, newRuleType, newRuleValue, grp.name)
                                            controller.saveConfigYaml(updated, "Правило ${newRuleValue} → ${grp.name}")
                                            newRuleValue = ""
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Встроенный сворачиваемый блок «Прокси из конфига (proxies)» — БЕЗ внутреннего скролла!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeProxiesListExpanded = !controller.homeProxiesListExpanded }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Отдельные прокси из конфига (${activeProxies.size}/${parsedProxies.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (!controller.homeProxiesListExpanded) {
                            Text(
                                text = DesktopProxyColorPalette.buildColoredSummary(
                                    entries = activeProxies.take(5).map { it.name },
                                    colorMap = homeProxyColors,
                                    isDark = palette.isDark,
                                    prefixColor = palette.textMuted,
                                    sepColor = palette.textMuted,
                                    separator = ", ",
                                    suffix = if (activeProxies.size > 5) " (+${activeProxies.size - 5})" else "",
                                    emptyText = "Нет активных прокси"
                                ),
                                fontSize = 11.sp,
                                fontFamily = DesktopMonoFont,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(onClick = { controller.homeProxiesListExpanded = !controller.homeProxiesListExpanded }) {
                        Text(if (controller.homeProxiesListExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                    }
                }

                if (controller.homeProxiesListExpanded) {
                    if (parsedProxies.isEmpty()) {
                        Text("Секция proxies пуста. Добавьте прокси по ссылке или YAML-блоком выше.", fontSize = 11.sp, color = palette.textMuted)
                    } else {
                        val proxyColorsList = LocalDesktopProxyColors.current
                        parsedProxies.forEach { p ->
                            val pColor = DesktopProxyColorPalette.colorFor(p.name, proxyColorsList, palette.isDark)
                            val delayMs = controller.proxyDelays[p.name]
                            val rulesForProxy = remember(controller.configYaml, p.name) {
                                DesktopYamlHelper.extractRulesForTarget(controller.configYaml, p.name)
                            }
                            val memberOfGroups = remember(parsedGroups, p.name) {
                                parsedGroups.filter { g -> g.proxies.any { it.equals(p.name, ignoreCase = true) } }.map { it.name }
                            }
                            val targetKey = "proxy::${p.name}"
                            val rulesOpen = expandedRulesForTarget == targetKey
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (!p.commented) pColor.copy(alpha = 0.6f) else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = p.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (p.commented) palette.textMuted else pColor
                                            )
                                            if (delayMs != null) {
                                                Text(
                                                    text = if (delayMs > 0) "${delayMs} ms" else "timeout",
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = if (delayMs in 1..350) palette.success else if (delayMs > 350) palette.warning else palette.danger
                                                )
                                            }
                                            if (memberOfGroups.isNotEmpty()) {
                                                Text(
                                                    text = DesktopProxyColorPalette.buildColoredSummary(
                                                        prefix = "Группы: ",
                                                        entries = memberOfGroups,
                                                        colorMap = proxyColorsList,
                                                        isDark = palette.isDark,
                                                        prefixColor = palette.textMuted,
                                                        sepColor = palette.textMuted,
                                                        separator = ", "
                                                    ),
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    modifier = Modifier
                                                        .background(palette.editorBg, RoundedCornerShape(4.dp))
                                                        .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${p.type.uppercase()} · ${p.server}:${p.port}",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (!isCompact) {
                                        if (controller.running && !p.commented) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch(Dispatchers.IO) {
                                                        val ms = controller.coreClient.testProxyDelay(p.name)
                                                        controller.proxyDelays = controller.proxyDelays + (p.name to ms)
                                                    }
                                                }
                                            ) { Text("⚡ ms", fontSize = 10.sp) }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                editingProxyEntry = p
                                                editingProxyYamlText = p.rawBlock
                                            }
                                        ) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(
                                            onClick = { expandedRulesForTarget = if (rulesOpen) null else targetKey }
                                        ) { Text("Правила (${rulesForProxy.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(
                                            onClick = {
                                                val updated = DesktopYamlHelper.deleteProxyByName(controller.configYaml, p.name)
                                                controller.saveConfigYaml(updated, "Удалён прокси ${p.name}")
                                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                            }
                                        ) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                    }
                                    Switch(
                                        checked = !p.commented,
                                        onCheckedChange = { en ->
                                            requestToggleDesktopProxy(p.name, en)
                                        }
                                    )
                                }
                                if (isCompact) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (controller.running && !p.commented) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch(Dispatchers.IO) {
                                                        val ms = controller.coreClient.testProxyDelay(p.name)
                                                        controller.proxyDelays = controller.proxyDelays + (p.name to ms)
                                                    }
                                                }
                                            ) { Text("⚡ ms", fontSize = 10.sp) }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                editingProxyEntry = p
                                                editingProxyYamlText = p.rawBlock
                                            }
                                        ) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(
                                            onClick = { expandedRulesForTarget = if (rulesOpen) null else targetKey }
                                        ) { Text("Правила (${rulesForProxy.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(
                                            onClick = {
                                                val updated = DesktopYamlHelper.deleteProxyByName(controller.configYaml, p.name)
                                                controller.saveConfigYaml(updated, "Удалён прокси ${p.name}")
                                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                            }
                                        ) { Text("Удалить", fontSize = 10.sp, color = palette.danger) }
                                    }
                                }

                                if (rulesOpen) {
                                    DesktopTargetRulesInlinePanel(
                                        targetName = p.name,
                                        rules = rulesForProxy,
                                        newRuleType = newRuleType,
                                        newRuleValue = newRuleValue,
                                        palette = palette,
                                        onNewRuleTypeChange = { newRuleType = it },
                                        onNewRuleValueChange = { newRuleValue = it },
                                        onToggleRule = { r, en ->
                                            val updated = DesktopYamlHelper.toggleRuleLineCommented(controller.configYaml, r.rawLine, en)
                                            controller.saveConfigYaml(updated, if (en) "Включено правило ${r.value}" else "Отключено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onEditRuleTarget = { editingRuleForTarget = it },
                                        onDeleteRule = { r ->
                                            val updated = DesktopYamlHelper.removeRuleLine(controller.configYaml, r.rawLine)
                                            controller.saveConfigYaml(updated, "Удалено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onAddRule = {
                                            val updated = DesktopYamlHelper.addRuleForTarget(controller.configYaml, newRuleType, newRuleValue, p.name)
                                            controller.saveConfigYaml(updated, "Правило ${newRuleValue} → ${p.name}")
                                            newRuleValue = ""
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Модальное окно редактирования YAML-блока прокси (с автопереименованием во всех proxy-groups и rules)
    editingProxyEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { editingProxyEntry = null },
            title = { Text("Редактировать прокси «${entry.name}»", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Если вы измените поле name:, новое имя автоматически обновится во всех proxy-groups и правилах rules.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = editingProxyYamlText,
                        onValueChange = { editingProxyYamlText = it },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 12.sp, color = palette.textPrimary),
                        minLines = 6,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { editingProxyEntry = null }) { Text("Отмена") }
                    Button(
                        enabled = editingProxyYamlText.isNotBlank(),
                        onClick = {
                            val nameMatch = Regex("""name\s*:\s*["']?([^"'\n,}]+)["']?""").find(editingProxyYamlText)
                            val newName = nameMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: entry.name
                            val updated = DesktopYamlHelper.renameProxyEverywhere(
                                yaml = controller.configYaml,
                                oldName = entry.name,
                                newName = newName,
                                newRawBlock = editingProxyYamlText
                            )
                            controller.saveConfigYaml(updated, "Обновлён прокси $newName")
                            editingProxyEntry = null
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    ) { Text("Сохранить") }
                }
            }
        )
    }

    // Модальное окно вставки произвольного YAML-блока прокси
    if (showAddRawProxyDialog) {
        AlertDialog(
            onDismissRequest = { showAddRawProxyDialog = false },
            title = { Text("Добавить YAML-блок прокси", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Вставьте YAML-блок прокси для секции proxies: (группа Proxy-<Имя> создастся автоматически):", fontSize = 11.sp, color = palette.textSecondary)
                    OutlinedTextField(
                        value = rawProxyBlockInput,
                        onValueChange = { rawProxyBlockInput = it },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 12.sp, color = palette.textPrimary),
                        minLines = 6,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showAddRawProxyDialog = false }) { Text("Отмена") }
                    Button(
                        enabled = rawProxyBlockInput.isNotBlank(),
                        onClick = {
                            val nameMatch = Regex("""name\s*:\s*["']?([^"'\n,}]+)["']?""").find(rawProxyBlockInput)
                            val pName = nameMatch?.groupValues?.get(1)?.trim()?.ifEmpty { "Custom-Proxy" } ?: "Custom-Proxy"
                            val updated = DesktopYamlHelper.insertRawProxyBlock(controller.configYaml, rawProxyBlockInput, pName)
                            controller.saveConfigYaml(updated, "Добавлен YAML-прокси $pName")
                            showAddRawProxyDialog = false
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    ) { Text("+ Добавить") }
                }
            }
        )
    }

    // Редактирование или создание YAML-блока группы proxy-groups
    editingGroupYamlName?.let { origName ->
        AlertDialog(
            onDismissRequest = { editingGroupYamlName = null },
            title = { Text(if (origName.isEmpty()) "Новая группа proxy-groups" else "Группа «$origName»", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = editingGroupYamlBlock,
                    onValueChange = { editingGroupYamlBlock = it },
                    textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 12.sp, color = palette.textPrimary),
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { editingGroupYamlName = null }) { Text("Отмена") }
                    Button(
                        enabled = editingGroupYamlBlock.isNotBlank(),
                        onClick = {
                            val nameMatch = Regex("""name\s*:\s*["']?([^"'\n,}]+)["']?""").find(editingGroupYamlBlock)
                            val targetName = origName.ifEmpty { nameMatch?.groupValues?.get(1)?.trim() ?: "New-Group" }
                            val updated = DesktopYamlHelper.upsertProxyGroupBlock(controller.configYaml, targetName, editingGroupYamlBlock)
                            controller.saveConfigYaml(updated, "Сохранена группа $targetName")
                            editingGroupYamlName = null
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    ) { Text("Сохранить") }
                }
            }
        )
    }

    // Удаление группы с перенаправлением правил rules
    deletingGroupTarget?.let { grpName ->
        AlertDialog(
            onDismissRequest = { deletingGroupTarget = null },
            title = { Text("Удалить группу «$grpName»?", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Выберите, куда перенаправить правила rules, ссылающиеся на «$grpName»:", fontSize = 11.sp, color = palette.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        (listOf("DIRECT", "REJECT") + allTargets.filterNot { it.equals(grpName, ignoreCase = true) }).distinct().forEach { cand ->
                            val act = groupRedirectChoice == cand
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (act) palette.primary else palette.editorBg)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { groupRedirectChoice = cand }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(cand, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { deletingGroupTarget = null }) { Text("Отмена") }
                    Button(onClick = {
                        val updated = DesktopYamlHelper.deleteProxyGroupByName(controller.configYaml, grpName, groupRedirectChoice)
                        controller.saveConfigYaml(updated, "Удалена группа $grpName (правила → $groupRedirectChoice)")
                        deletingGroupTarget = null
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }) { Text("Удалить") }
                }
            }
        )
    }

    // Смена целевого прокси/цепочки у существующего правила
    editingRuleForTarget?.let { ruleItem ->
        DesktopProxyChainDialog(
            title = "Цель для правила ${ruleItem.value}",
            candidates = allTargets,
            initialHops = ruleItem.target.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            palette = palette,
            onDismiss = { editingRuleForTarget = null },
            onConfirm = { hops ->
                editingRuleForTarget = null
                if (hops.isNotEmpty()) {
                    val newChain = hops.joinToString(",")
                    val updated = DesktopYamlHelper.replaceRuleLineTarget(controller.configYaml, ruleItem.rawLine, newChain)
                    controller.saveConfigYaml(updated, "Правило ${ruleItem.value} → $newChain")
                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                }
            }
        )
    }

    // Отключение прокси или прокси-группы с переводом правил, запоминанием и отключением эксклюзивных прокси
    pendingDisableTargetName?.let { targetName ->
        val excluded = remember(targetName, disableLinkedGroups, disableExclusiveProxies) {
            buildSet {
                add(targetName.lowercase())
                disableLinkedGroups.forEach { add(it.lowercase()) }
                disableExclusiveProxies.forEach { add(it.lowercase()) }
            }
        }
        val candidates = remember(activeGroups, activeProxies, excluded) {
            buildList {
                activeGroups.filter { it.name.lowercase() !in excluded }.forEach { add(it.name) }
                activeProxies.filter { it.name.lowercase() !in excluded && none { ex -> ex.equals(it.name, ignoreCase = true) } }.forEach { add(it.name) }
                add("DIRECT")
                add("REJECT")
                add("")
            }
        }
        val entityLabel = if (pendingDisableIsProxy) "прокси" else "группы"
        val entityLabelAcc = if (pendingDisableIsProxy) "прокси" else "группу"
        AlertDialog(
            onDismissRequest = { pendingDisableTargetName = null },
            title = {
                Text(
                    text = if (pendingDisableIsProxy) "Отключение прокси «$targetName»" else "Отключение группы «$targetName»",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (pendingDisableIsProxy && disableLinkedGroups.isNotEmpty()) {
                        Text(
                            text = "Связанные группы, которые также будут отключены: ${disableLinkedGroups.joinToString(", ")}",
                            fontSize = 11.sp,
                            color = palette.warning
                        )
                    }
                    if (disableRuleCount > 0) {
                        Text(
                            text = "Найдено активных правил для $entityLabel «$targetName»: $disableRuleCount. Выберите, куда перевести эти правила:",
                            fontSize = 11.sp,
                            color = palette.textPrimary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            candidates.forEach { cand ->
                                val isSel = disableRedirectChoice == cand
                                val label = if (cand.isEmpty()) "Не менять правила (только закомментировать $entityLabelAcc)" else cand
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) palette.primarySoftBg else palette.editorBg)
                                        .border(
                                            width = if (isSel) 1.5.dp else 1.dp,
                                            color = if (isSel) palette.primary else palette.border,
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .clickable { disableRedirectChoice = cand }
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Text(
                                        text = if (isSel) "◉" else "○",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) palette.primary else palette.textMuted
                                    )
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        fontFamily = if (cand.isNotEmpty()) DesktopMonoFont else FontFamily.Default,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSel) palette.primary else palette.textPrimary
                                    )
                                }
                            }
                        }
                        if (disableRedirectChoice.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { disableRememberBackup = !disableRememberBackup }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Checkbox(
                                    checked = disableRememberBackup,
                                    onCheckedChange = { disableRememberBackup = it }
                                )
                                Text(
                                    text = "Запомнить исходные правила и предложить вернуть их при повторном включении",
                                    fontSize = 11.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                    if (!pendingDisableIsProxy && disableExclusiveProxies.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .clickable { disableExclusiveProxiesChecked = !disableExclusiveProxiesChecked }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Checkbox(
                                checked = disableExclusiveProxiesChecked,
                                onCheckedChange = { disableExclusiveProxiesChecked = it }
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Также отключить прокси, используемые только этой группой:",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = disableExclusiveProxies.joinToString(", ") + " (вернутся автоматически при включении группы)",
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { pendingDisableTargetName = null }) { Text("Отмена") }
                    Button(onClick = {
                        val chosen = if (disableRuleCount > 0) disableRedirectChoice.ifBlank { null } else null
                        if (pendingDisableIsProxy) {
                            applyDesktopProxyToggle(
                                proxyName = targetName,
                                enable = false,
                                redirectTarget = chosen,
                                rememberBackup = disableRememberBackup,
                                restoreBackup = null,
                                linkedGroups = disableLinkedGroups
                            )
                        } else {
                            applyDesktopGroupToggle(
                                groupName = targetName,
                                enable = false,
                                redirectTarget = chosen,
                                rememberBackup = disableRememberBackup,
                                restoreBackup = null,
                                exclusiveToDisable = if (disableExclusiveProxiesChecked) disableExclusiveProxies else emptyList()
                            )
                        }
                        pendingDisableTargetName = null
                    }) { Text("Применить") }
                }
            }
        )
    }

    // Предложение вернуть ранее перенаправленные правила при обратном включении прокси/группы
    pendingRestoreBackup?.let { backup ->
        val kindLabel = if (backup.isProxy) "прокси" else "группы"
        val kindTarget = if (backup.isProxy && backup.autoDisabledGroups.isNotEmpty()) {
            "${backup.disabledTarget} (и ${backup.autoDisabledGroups.joinToString(", ")})"
        } else {
            backup.disabledTarget
        }
        AlertDialog(
            onDismissRequest = {
                DesktopRuleBackupStore.clearBackup(backup.disabledTarget, isProxy = backup.isProxy)
                pendingRestoreBackup = null
            },
            title = { Text("Вернуть правила на «${backup.disabledTarget}»?", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "При отключении $kindLabel $kindTarget правила были временно переведены на ${backup.redirectedTo}.",
                        fontSize = 11.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Найдено правил для возврата: $restoreBackupRuleCount. Вернуть их обратно?",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        DesktopRuleBackupStore.clearBackup(backup.disabledTarget, isProxy = backup.isProxy)
                        pendingRestoreBackup = null
                    }) { Text("Оставить как есть") }
                    Button(onClick = {
                        if (backup.isProxy) {
                            applyDesktopProxyToggle(
                                proxyName = backup.disabledTarget,
                                enable = true,
                                redirectTarget = null,
                                rememberBackup = false,
                                restoreBackup = backup,
                                linkedGroups = emptyList()
                            )
                        } else {
                            applyDesktopGroupToggle(
                                groupName = backup.disabledTarget,
                                enable = true,
                                redirectTarget = null,
                                rememberBackup = false,
                                restoreBackup = backup,
                                exclusiveToDisable = emptyList()
                            )
                        }
                        pendingRestoreBackup = null
                    }) { Text("Вернуть ($restoreBackupRuleCount)") }
                }
            }
        )
    }
}


@Composable
private fun DesktopDashboardTgWsCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var tgWsExpanded by remember { mutableStateOf(false) }
    var tgWsPortInput by remember(s.tgWsPort) { mutableStateOf(s.tgWsPort.toString()) }
    var tgWsDcInput by remember(s.tgWsDcIps) { mutableStateOf(s.tgWsDcIps) }
    var showTgWsHowToDialog by remember { mutableStateOf(false) }
    var tgWsLinkFeedback by remember { mutableStateOf("") }

    val isCompact = LocalCompactMode.current
    // 2. TG-WS-Proxy (встроенная база v1.12.0, выключен по умолчанию)
    Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, if (s.tgWsEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(DesktopTgWsManager.PROXY_NAME, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = "v${DesktopTgWsManager.RECOMMENDED_VERSION} :${s.tgWsPort}",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.primary,
                                modifier = Modifier
                                    .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, CircleShape)
                                    .clickable { showTgWsHowToDialog = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("?", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.primary)
                            }
                        }
                        Text(
                            text = if (s.tgWsEnabled) controller.tgWsStatus else "Telegram WSS · выключен (ресурсы не расходуются)",
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = if (controller.tgWsRunning) palette.success else palette.textMuted
                        )
                    }
                    if (!isCompact) {
                        OutlinedButton(onClick = { tgWsExpanded = !tgWsExpanded }) {
                            Text(if (tgWsExpanded) "Скрыть ▴" else "Настройки ▾", fontSize = 11.sp)
                        }
                    }
                    Switch(
                        checked = s.tgWsEnabled,
                        onCheckedChange = { checked ->
                            val next = s.copy(tgWsEnabled = checked)
                            controller.updateSettings(next)
                            scope.launch(Dispatchers.IO) {
                                controller.syncTgWs(next)
                                if (controller.running) controller.reloadIfRunning()
                            }
                        }
                    )
                }
                if (isCompact) {
                    OutlinedButton(onClick = { tgWsExpanded = !tgWsExpanded }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (tgWsExpanded) "Скрыть настройки TG-WS ▴" else "Настройки TG-WS ▾", fontSize = 11.sp)
                    }
                }

                // Быстрое подключение прокси прямо внутри Telegram (tg://socks?server=127.0.0.1&port=...)
                if (s.tgWsEnabled || tgWsExpanded) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                val next = if (!s.tgWsEnabled) s.copy(tgWsEnabled = true) else s
                                if (!s.tgWsEnabled) {
                                    controller.updateSettings(next)
                                }
                                scope.launch(Dispatchers.IO) {
                                    if (!controller.tgWsRunning) {
                                        controller.syncTgWs(next)
                                    }
                                    val opened = DesktopTgWsManager.openInTelegramApp(next.tgWsPort)
                                    tgWsLinkFeedback = if (opened) {
                                        "Открыто окно добавления прокси в Telegram (${DesktopTgWsManager.tgSocksLink(next.tgWsPort)})"
                                    } else {
                                        "Telegram не найден автоматически — ссылка скопирована: ${DesktopTgWsManager.tgSocksLink(next.tgWsPort)}"
                                    }
                                }
                            }
                        ) {
                            Text("📲 Подключить в Telegram (:${s.tgWsPort})", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val link = DesktopTgWsManager.tgSocksLink(s.tgWsPort)
                                DesktopTgWsManager.copyLinkToClipboard(link)
                                tgWsLinkFeedback = "Ссылка скопирована: $link"
                            }
                        ) {
                            Text("📋 Копировать ссылку", fontSize = 11.sp)
                        }
                    }
                    if (tgWsLinkFeedback.isNotBlank()) {
                        Text(tgWsLinkFeedback, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                    }
                }

                if (tgWsExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Text(
                        text = "Основной режим: нажмите «📲 Подключить в Telegram» — Telegram сам добавит локальный SOCKS5 (127.0.0.1:${s.tgWsPort}). В config.yaml при этом ничего прописывать не нужно (работает даже без запуска основного роутера и без прав администратора).",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    val saveTgWsAction = {
                        val port = tgWsPortInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 10810
                        val next = s.copy(tgWsPort = port, tgWsDcIps = tgWsDcInput.trim())
                        controller.updateSettings(next)
                        scope.launch(Dispatchers.IO) {
                            controller.syncTgWs(next)
                            if (controller.running) controller.reloadIfRunning()
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = tgWsPortInput,
                                    onValueChange = { tgWsPortInput = it.filter(Char::isDigit).take(5) },
                                    label = { Text("Порт", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.width(90.dp)
                                )
                                OutlinedTextField(
                                    value = tgWsDcInput,
                                    onValueChange = { tgWsDcInput = it },
                                    label = { Text("dc_ip", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(onClick = { saveTgWsAction() }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = tgWsPortInput,
                                onValueChange = { tgWsPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Порт", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.width(96.dp)
                            )
                            OutlinedTextField(
                                value = tgWsDcInput,
                                onValueChange = { tgWsDcInput = it },
                                label = { Text("dc_ip (DC:IP через запятую)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { saveTgWsAction() }) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    }
                    Text(
                        text = "База: Flowseal/tg-ws-proxy v${DesktopTgWsManager.RECOMMENDED_VERSION}",
                        fontSize = 11.sp,
                        color = palette.textMuted
                    )
                }
            }

            if (showTgWsHowToDialog) {
                AlertDialog(
                    onDismissRequest = { showTgWsHowToDialog = false },
                    containerColor = palette.surface,
                    title = {
                        Text(
                            text = "Как пользоваться TG-WS-Proxy (v${DesktopTgWsManager.RECOMMENDED_VERSION})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "1. Основной способ — прокси внутри самого Telegram (рекомендуется, без config.yaml):",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                            Text(
                                text = "• Включите переключатель TG-WS-Proxy и нажмите кнопку «📲 Подключить в Telegram».\n" +
                                    "• Откроется сам Telegram Desktop с готовым окном добавления локального SOCKS5-прокси 127.0.0.1:${s.tgWsPort} (${DesktopTgWsManager.tgSocksLink(s.tgWsPort)}).\n" +
                                    "• В config.yaml этот прокси прописывать НЕ нужно — Telegram сам отправляет свой MTProto-трафик напрямую в 127.0.0.1:${s.tgWsPort}.\n" +
                                    "• Работает даже при выключенном основном роутере mihomo и без режима TUN / прав администратора (а если основной роутер запущен, для Telegram.exe в правилах оставьте DIRECT).",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                            HorizontalDivider(color = palette.divider)
                            Text(
                                text = "2. Альтернативный способ — через маршрутизацию mihomo (только в режиме TUN):",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                            Text(
                                text = "• Если вы используете режим TUN и не хотите добавлять прокси внутри Telegram, можно во вкладке «Приложения» (или в режиме «Только прил.») выбрать для процесса Telegram.exe маршрут TG-WS-Proxy.\n" +
                                    "• В режиме «Системный прокси» используйте Способ 1 (кнопку «📲 Подключить в Telegram»), так как Telegram Desktop по умолчанию игнорирует системный HTTP-прокси ОС.",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    showTgWsHowToDialog = false
                                    val next = if (!s.tgWsEnabled) s.copy(tgWsEnabled = true) else s
                                    if (!s.tgWsEnabled) controller.updateSettings(next)
                                    scope.launch(Dispatchers.IO) {
                                        if (!controller.tgWsRunning) {
                                            controller.syncTgWs(next)
                                        }
                                        DesktopTgWsManager.openInTelegramApp(next.tgWsPort)
                                    }
                                }
                            ) {
                                Text("📲 Подключить в Telegram")
                            }
                            TextButton(onClick = { showTgWsHowToDialog = false }) {
                                Text("Понятно")
                            }
                        }
                    }
                )
            }
}

@Composable
private fun DesktopDashboardByeDpiCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var showZapretFolderPanel by remember { mutableStateOf(false) }
    var showManualArgsPanel by remember { mutableStateOf(false) }
    val effZapretDir = remember(s.zapretDirPath) { controller.zapretManager.resolveEffectiveDir(s.resolvedZapretDir()) }
    var zapretPathInput by remember(s.zapretDirPath) { mutableStateOf(s.zapretDirPath.ifBlank { effZapretDir.absolutePath }) }
    var zapretVersionInfo by remember(s.zapretDirPath) {
        mutableStateOf(
            ZapretVersionInfo(
                installedVersion = controller.zapretManager.readInstalledVersion(effZapretDir),
                folderExists = effZapretDir.exists()
            )
        )
    }
    var zapretStrategies by remember(s.zapretDirPath, zapretVersionInfo.installedVersion) {
        mutableStateOf(controller.zapretManager.listStrategies(effZapretDir))
    }

    var localActionMsg by remember { mutableStateOf("") }
    var syncingGithub by remember { mutableStateOf(false) }
    var customArgsInput by remember(s.byeDpiArgs) { mutableStateOf(s.byeDpiArgs) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var savePresetName by remember { mutableStateOf("") }

    val unifiedTestResults = controller.lastDpiTestResults
    val byeDpiSniScores = controller.lastDpiSniScores
    val savedTestTimeLabel = remember(controller.lastDpiTestSavedAtMs) {
        if (controller.lastDpiTestSavedAtMs > 0L) {
            SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date(controller.lastDpiTestSavedAtMs))
        } else ""
    }

    val activeTestSites = remember(s.dpiTestSites) { s.resolvedTestSites() }
    val allPresets = remember(s.byeDpiCustomPresets, s.byeDpiSyncedPresets) {
        val seen = linkedSetOf<String>()
        buildList {
            (s.byeDpiCustomPresets + s.byeDpiSyncedPresets + DesktopByeDpiManager.BUILTIN_PRESETS).forEach { p ->
                val norm = DesktopByeDpiManager.normalizeStrategyTemplate(p.args)
                if (norm.isNotBlank() && seen.add(norm)) add(p)
            }
        }
    }
    val enabledByeKeySet = remember(s.byeDpiFavoritePresetKeys) { s.byeDpiFavoritePresetKeys.toSet() }
    val enabledByePresets = remember(allPresets, enabledByeKeySet) {
        allPresets.filter { enabledByeKeySet.contains(DesktopByeDpiManager.normalizeStrategyTemplate(it.args)) }
    }
    val enabledZapretSet = remember(s.zapretFavoriteStrategies) { s.zapretFavoriteStrategies.map { it.lowercase() }.toSet() }
    val enabledZapretStrategies = remember(zapretStrategies, enabledZapretSet) {
        zapretStrategies.filter { it.fileName.lowercase() in enabledZapretSet }
    }
    val currentNorm = remember(s.byeDpiArgs) { DesktopByeDpiManager.normalizeStrategyTemplate(s.byeDpiArgs) }
    val activePresetTitle = remember(allPresets, currentNorm) {
        allPresets.firstOrNull { DesktopByeDpiManager.normalizeStrategyTemplate(it.args) == currentNorm }?.title ?: "Своя стратегия"
    }
    val totalStrategiesCount = allPresets.size + zapretStrategies.size
    val totalEnabledStrategiesCount = enabledByePresets.size + enabledZapretStrategies.size

    val enabledSniSet = remember(s.byeDpiFavoriteSnis) { s.byeDpiFavoriteSnis.toSet() }
    val allSnis = remember(s.byeDpiCustomSnis, s.byeDpiFavoriteSnis, byeDpiSniScores) {
        (DesktopByeDpiManager.DEFAULT_SNIS + s.byeDpiCustomSnis).distinct().sortedWith(
            compareByDescending<String> { byeDpiSniScores[it] ?: -1 }
                .thenByDescending { s.byeDpiFavoriteSnis.contains(it) }
        )
    }
    val sniSummaries = remember(unifiedTestResults, byeDpiSniScores, activeTestSites.size) {
        buildDesktopSniSummaries(unifiedTestResults, byeDpiSniScores, activeTestSites.size)
    }
    val bestSniSummary = remember(sniSummaries) { sniSummaries.firstOrNull() }
    val topLeaderResult = remember(unifiedTestResults) { unifiedTestResults.firstOrNull() }
    val lastTestPreviewText = remember(topLeaderResult, unifiedTestResults.size, sniSummaries.size, bestSniSummary, savedTestTimeLabel) {
        when {
            topLeaderResult != null -> buildString {
                if (savedTestTimeLabel.isNotBlank()) append("[$savedTestTimeLabel] ")
                append("Лидер: [${topLeaderResult.engine.badge}] ${topLeaderResult.title} (${topLeaderResult.scorePercent}% · ${topLeaderResult.avgLatencyMs}ms")
                topLeaderResult.speedMbps?.takeIf { it > 0.0 }?.let { append(" · " + String.format(Locale.US, "%.1f Mbps", it)) }
                append(") · всего ${unifiedTestResults.size}")
            }
            bestSniSummary != null -> {
                val timePart = if (savedTestTimeLabel.isNotBlank()) "[$savedTestTimeLabel] " else ""
                "${timePart}Проверено SNI: ${sniSummaries.size} · Лучший: ${bestSniSummary.sni} (${bestSniSummary.bestPassed}/${bestSniSummary.totalSites})"
            }
            else -> "Результатов тестов пока нет · Сайтов: ${activeTestSites.size} · Стратегий: $totalStrategiesCount · SNI: ${allSnis.size}"
        }
    }

    fun applyByeDpiStrategy(preset: DesktopByeDpiPreset, newSni: String = s.byeDpiSni, enableNow: Boolean = s.byeDpiEnabled) {
        customArgsInput = preset.args
        val recents = (listOf(preset) + s.byeDpiRecentPresets.filterNot {
            DesktopByeDpiManager.normalizeStrategyTemplate(it.args) == DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
        }).take(8)
        val next = s.copy(
            dpiActiveEngine = "BYEDPI",
            byeDpiArgs = preset.args,
            byeDpiSni = newSni.ifBlank { s.byeDpiSni },
            byeDpiEnabled = enableNow,
            zapretEnabled = false,
            byeDpiRecentPresets = recents
        )
        controller.updateSettings(next)
        scope.launch(Dispatchers.IO) {
            controller.syncDpiEngine(next)
            if (controller.running) controller.reloadIfRunning()
        }
    }

    fun applyZapretStrategy(strat: ZapretStrategyItem, enableNow: Boolean = s.byeDpiEnabled) {
        val recents = (listOf(strat.fileName) + s.zapretRecentStrategies.filterNot {
            it.equals(strat.fileName, ignoreCase = true)
        }).take(8)
        val next = s.copy(
            dpiActiveEngine = "ZAPRET",
            zapretStrategy = strat.fileName,
            byeDpiEnabled = enableNow,
            zapretEnabled = enableNow,
            zapretRecentStrategies = recents
        )
        controller.updateSettings(next)
        scope.launch(Dispatchers.IO) {
            controller.syncDpiEngine(next)
            if (controller.running) controller.reloadIfRunning()
        }
    }

    fun toggleByeDpiEnabled(preset: DesktopByeDpiPreset) {
        val norm = DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
        val nextList = if (s.byeDpiFavoritePresetKeys.contains(norm)) {
            s.byeDpiFavoritePresetKeys - norm
        } else {
            s.byeDpiFavoritePresetKeys + norm
        }
        controller.updateSettings(s.copy(byeDpiFavoritePresetKeys = nextList))
    }

    fun toggleZapretEnabled(fileName: String) {
        val exists = s.zapretFavoriteStrategies.any { it.equals(fileName, ignoreCase = true) }
        val nextList = if (exists) {
            s.zapretFavoriteStrategies.filterNot { it.equals(fileName, ignoreCase = true) }
        } else {
            s.zapretFavoriteStrategies + fileName
        }
        controller.updateSettings(s.copy(zapretFavoriteStrategies = nextList))
    }

    fun toggleSniEnabled(sniName: String) {
        val nextList = if (s.byeDpiFavoriteSnis.contains(sniName)) {
            s.byeDpiFavoriteSnis - sniName
        } else {
            s.byeDpiFavoriteSnis + sniName
        }
        controller.updateSettings(s.copy(byeDpiFavoriteSnis = nextList))
    }

    fun selectSni(sniName: String) {
        val next = s.copy(byeDpiSni = sniName)
        controller.updateSettings(next)
        if (next.byeDpiEnabled && !next.isZapretActiveStrategy) {
            scope.launch(Dispatchers.IO) { controller.syncDpiEngine(next) }
        }
    }

    val isCompact = LocalCompactMode.current
    val isEngineRunning = if (s.isZapretActiveStrategy) controller.zapretRunning else controller.byeDpiRunning
    val unifiedStatusText = when {
        !s.byeDpiEnabled -> "Выключен · прокси конфига: ByeDPI · 0% нагрузки на ОС (стратегий: $totalStrategiesCount)"
        s.isZapretActiveStrategy -> "Активный движок: Zapret (ciadpi остановлен) · ${controller.zapretStatus}"
        else -> "Активный движок: ByeDPI (Zapret остановлен) · ${controller.byeDpiStatus}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(10.dp))
            .border(1.dp, if (s.byeDpiEnabled || controller.dpiTesting) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { controller.homeByeDpiExpanded = !controller.homeByeDpiExpanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text("ByeDPI + Zapret", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text(
                        text = "прокси: ByeDPI",
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.primary,
                        modifier = Modifier
                            .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = if (s.isZapretActiveStrategy) {
                            "[Zapret v${zapretVersionInfo.installedVersion}] ${s.zapretStrategy.removeSuffix(".bat")}"
                        } else {
                            "[ByeDPI :${s.byeDpiPort}] $activePresetTitle"
                        },
                        fontSize = 11.sp,
                        color = if (s.isZapretActiveStrategy) palette.warning else palette.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(
                                if (s.isZapretActiveStrategy) palette.warning.copy(alpha = 0.14f) else palette.primarySoftBg,
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    if (!s.isZapretActiveStrategy) {
                        Text(
                            text = "SNI: ${s.byeDpiSni}",
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textSecondary
                        )
                    }
                    if (controller.dpiTesting) {
                        Text(
                            text = "⚡ Тест ${controller.dpiProgressDone}/${controller.dpiProgressTotal.coerceAtLeast(1)}",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary,
                            modifier = Modifier
                                .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    if (DesktopPlatform.isWindows && !controller.isAdmin) {
                        Text(
                            text = "Zapret: UAC по запросу",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.warning,
                            modifier = Modifier
                                .background(palette.warning.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = unifiedStatusText,
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = if (isEngineRunning) palette.success else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!controller.homeByeDpiExpanded && (controller.dpiTesting || topLeaderResult != null || sniSummaries.isNotEmpty())) {
                    Text(
                        text = if (controller.dpiTesting && controller.dpiBusyMsg.isNotBlank()) controller.dpiBusyMsg else lastTestPreviewText,
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (controller.dpiTesting) palette.primary else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isCompact) {
                OutlinedButton(onClick = { controller.homeByeDpiExpanded = !controller.homeByeDpiExpanded }) {
                    Text(if (controller.homeByeDpiExpanded) "Свернуть ▴" else "Настроить и тестировать ▾", fontSize = 11.sp)
                }
            }
            Switch(
                checked = s.byeDpiEnabled,
                onCheckedChange = { checked ->
                    val next = s.copy(
                        byeDpiEnabled = checked,
                        zapretEnabled = checked && s.isZapretActiveStrategy
                    )
                    controller.updateSettings(next)
                    scope.launch(Dispatchers.IO) {
                        controller.syncDpiEngine(next)
                        if (controller.running) controller.reloadIfRunning()
                    }
                }
            )
        }
        if (isCompact) {
            OutlinedButton(onClick = { controller.homeByeDpiExpanded = !controller.homeByeDpiExpanded }, modifier = Modifier.fillMaxWidth()) {
                Text(if (controller.homeByeDpiExpanded) "Свернуть настройки ByeDPI + Zapret ▴" else "Стратегии ($totalStrategiesCount), SNI и тест ▾", fontSize = 11.sp)
            }
        }

        if (controller.homeByeDpiExpanded) {
            HorizontalDivider(color = palette.divider)

            if (DesktopPlatform.isWindows && !controller.isAdmin) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.warning.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                        .border(1.dp, palette.warning.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ByeDPI работает без прав администратора. Для запуска стратегий Zapret (WinDivert) будет запрошен UAC (или перезапустите приложение от администратора).",
                        fontSize = 10.sp,
                        color = palette.warning,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            if (DesktopPlatform.relaunchAsAdmin()) {
                                controller.shutdown()
                                kotlin.system.exitProcess(0)
                            }
                        }
                    }) { Text("🛡 Права адм.", fontSize = 10.sp) }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Активный движок:", fontSize = 11.sp, color = palette.textSecondary)
                    listOf(
                        false to "ByeDPI (:${s.byeDpiPort})",
                        true to "Zapret (${s.zapretStrategy.removeSuffix(".bat")})"
                    ).forEach { (useZapret, lbl) ->
                        val active = s.isZapretActiveStrategy == useZapret
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.primary else palette.surface)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                .clickable {
                                    val next = s.copy(
                                        dpiActiveEngine = if (useZapret) "ZAPRET" else "BYEDPI",
                                        zapretEnabled = s.byeDpiEnabled && useZapret
                                    )
                                    controller.updateSettings(next)
                                    scope.launch(Dispatchers.IO) {
                                        controller.syncDpiEngine(next)
                                        if (controller.running) controller.reloadIfRunning()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
                OutlinedButton(onClick = { showManualArgsPanel = !showManualArgsPanel }) {
                    Text(if (showManualArgsPanel) "✎ Аргументы ByeDPI ▴" else "✎ Аргументы ByeDPI ▾", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { showZapretFolderPanel = !showZapretFolderPanel }) {
                    Text(
                        if (showZapretFolderPanel) "⚙ Zapret v${zapretVersionInfo.installedVersion} ▴"
                        else "⚙ Папка Zapret (v${zapretVersionInfo.installedVersion}) ▾",
                        fontSize = 11.sp
                    )
                }
            }

            // Умный режим выбора стратегий (ByeDPI + Zapret): по умолчанию цель YouTube (youtube.com, googlevideo.com),
            // во время тестов переключает активную стратегию на лучшего лидера, а по завершении выбирает №1 по цели.
            var smartTargetsExpanded by remember { mutableStateOf(false) }
            var newSmartTargetInput by remember { mutableStateOf("") }
            val smartTargets = remember(s.dpiSmartTargets) { s.resolvedSmartTargets() }
            LaunchedEffect(s.byeDpiEnabled, s.dpiSmartMode, s.dpiSmartAutoTested, controller.running, controller.simModeActive) {
                if (s.byeDpiEnabled && s.dpiSmartMode && !s.dpiSmartAutoTested && !controller.simModeActive &&
                    controller.running && !controller.dpiTesting && controller.lastDpiTestResults.isEmpty()
                ) {
                    val autoZapret = if (!DesktopPlatform.isWindows || controller.isAdmin) zapretStrategies else emptyList()
                    controller.startUnifiedDpiTest(
                        byeDpiPresets = allPresets,
                        zapretStrategies = autoZapret,
                        snis = listOf(s.byeDpiSni.ifBlank { DesktopByeDpiManager.DEFAULT_FAKE_SNI }),
                        sites = activeTestSites,
                        speedTopCount = 3,
                        injectSniIfMissing = false,
                        initialResultsTab = 0,
                        smartMode = true,
                        smartTargets = smartTargets
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, if (s.dpiSmartMode) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(8.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "🧠 Умный режим стратегий (ByeDPI + Zapret)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Цели: ${smartTargets.joinToString(", ")} · в реальном времени включает лучшего лидера по цели",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = s.dpiSmartMode,
                        onCheckedChange = { enabled ->
                            controller.updateSettings(s.copy(dpiSmartMode = enabled))
                        }
                    )
                }
                if (controller.dpiLiveLeaderLabel.isNotBlank()) {
                    Text(
                        text = "⚡ Активный лидер по цели: ${controller.dpiLiveLeaderLabel}",
                        fontSize = 10.5.sp,
                        fontFamily = DesktopMonoFont,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.success
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (controller.dpiTesting) {
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                            onClick = { controller.stopDpiTest() }
                        ) { Text("⏹ Остановить подбор", fontSize = 11.sp) }
                    } else {
                        Button(
                            enabled = !controller.simModeActive,
                            onClick = {
                                val smartZapret = if (!DesktopPlatform.isWindows || controller.isAdmin) zapretStrategies else emptyList()
                                controller.homeTesterExpanded = true
                                controller.startUnifiedDpiTest(
                                    byeDpiPresets = allPresets,
                                    zapretStrategies = smartZapret,
                                    snis = listOf(s.byeDpiSni.ifBlank { DesktopByeDpiManager.DEFAULT_FAKE_SNI }),
                                    sites = activeTestSites,
                                    speedTopCount = controller.dpiSpeedTop,
                                    injectSniIfMissing = false,
                                    initialResultsTab = 0,
                                    smartMode = true,
                                    smartTargets = smartTargets
                                )
                            }
                        ) { Text("🧠 Умный подбор сейчас", fontSize = 11.sp) }
                    }
                    OutlinedButton(onClick = { smartTargetsExpanded = !smartTargetsExpanded }) {
                        Text(if (smartTargetsExpanded) "🎯 Цели (ручной выбор) ▴" else "🎯 Свои цели (${smartTargets.size}) ▾", fontSize = 11.sp)
                    }
                }
                if (smartTargetsExpanded) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        DesktopSettings.SMART_TARGET_PRESETS.forEach { (presetLabel, domains) ->
                            val allIncluded = domains.all { d -> smartTargets.any { it.equals(d, ignoreCase = true) } }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (allIncluded) palette.primary else palette.editorBg)
                                    .border(1.dp, if (allIncluded) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable {
                                        val nextTargets = if (allIncluded) {
                                            smartTargets.filterNot { t -> domains.any { it.equals(t, ignoreCase = true) } }
                                                .ifEmpty { DesktopSettings.DEFAULT_SMART_TARGETS }
                                        } else {
                                            (smartTargets + domains).distinctBy { it.lowercase(Locale.US) }
                                        }
                                        controller.updateSettings(s.copy(dpiSmartTargets = nextTargets))
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(presetLabel, fontSize = 10.5.sp, color = if (allIncluded) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newSmartTargetInput,
                            onValueChange = { newSmartTargetInput = it },
                            label = { Text("Добавить целевой сайт (напр. discord.com)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = newSmartTargetInput.isNotBlank(),
                            onClick = {
                                val clean = ZapretManager.displaySiteName(newSmartTargetInput.trim())
                                if (clean.isNotBlank()) {
                                    controller.updateSettings(s.copy(dpiSmartTargets = (smartTargets + clean).distinctBy { it.lowercase(Locale.US) }))
                                    newSmartTargetInput = ""
                                }
                            }
                        ) { Text("+ Цель", fontSize = 10.sp) }
                        TextButton(onClick = {
                            controller.updateSettings(s.copy(dpiSmartTargets = DesktopSettings.DEFAULT_SMART_TARGETS))
                        }) { Text("YouTube по умолч.", fontSize = 10.sp) }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        smartTargets.forEach { tgt ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.primary.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("🎯 $tgt", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                                if (smartTargets.size > 1) {
                                    Text(
                                        text = "✕",
                                        fontSize = 10.sp,
                                        color = palette.danger,
                                        modifier = Modifier.clickable {
                                            controller.updateSettings(s.copy(dpiSmartTargets = smartTargets.filterNot { it == tgt }))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (localActionMsg.isNotBlank()) {
                Text(localActionMsg, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
            }

            if (showManualArgsPanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val applyArgsAction = {
                        val trimmed = customArgsInput.trim()
                        val next = s.copy(dpiActiveEngine = "BYEDPI", byeDpiArgs = trimmed, zapretEnabled = false)
                        controller.updateSettings(next)
                        if (next.byeDpiEnabled) {
                            scope.launch(Dispatchers.IO) {
                                controller.syncDpiEngine(next)
                                if (controller.running) controller.reloadIfRunning()
                            }
                        }
                    }
                    OutlinedTextField(
                        value = customArgsInput,
                        onValueChange = { customArgsInput = it },
                        label = { Text("Аргументы ByeDPI (поддерживается {sni})", fontSize = 11.sp) },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 12.sp, color = palette.textPrimary),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = { applyArgsAction() }) { Text("Применить аргументы", fontSize = 11.sp) }
                        OutlinedButton(onClick = {
                            savePresetName = "Мой пресет ${s.byeDpiCustomPresets.size + 1}"
                            showSavePresetDialog = true
                        }) { Text("💾 Сохранить как пресет", fontSize = 11.sp) }
                    }
                }
            }

            if (showZapretFolderPanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val browseZapretAction = {
                        val chooser = JFileChooser(File(zapretPathInput).takeIf { it.exists() } ?: DesktopDirs.appDir).apply {
                            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        }
                        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            val resolved = controller.zapretManager.resolveEffectiveDir(chooser.selectedFile)
                            zapretPathInput = resolved.absolutePath
                            controller.updateSettings(s.copy(zapretDirPath = zapretPathInput))
                            zapretVersionInfo = ZapretVersionInfo(
                                installedVersion = controller.zapretManager.readInstalledVersion(resolved),
                                folderExists = resolved.exists()
                            )
                            zapretStrategies = controller.zapretManager.listStrategies(resolved)
                        }
                    }
                    val applyZapretPathAction = {
                        val resolved = controller.zapretManager.resolveEffectiveDir(File(zapretPathInput.trim()))
                        zapretPathInput = resolved.absolutePath
                        controller.updateSettings(s.copy(zapretDirPath = resolved.absolutePath))
                        zapretVersionInfo = ZapretVersionInfo(
                            installedVersion = controller.zapretManager.readInstalledVersion(resolved),
                            folderExists = resolved.exists()
                        )
                        zapretStrategies = controller.zapretManager.listStrategies(resolved)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = zapretPathInput,
                            onValueChange = { zapretPathInput = it },
                            label = { Text("Папка zapret (по умолчанию ./zapret)", fontSize = 10.sp) },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.sp, color = palette.textPrimary),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = browseZapretAction) { Text("Обзор…", fontSize = 11.sp) }
                        Button(onClick = applyZapretPathAction) { Text("ОК", fontSize = 11.sp) }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            enabled = !controller.dpiTesting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    localActionMsg = "Проверка обновлений Zapret..."
                                    zapretVersionInfo = controller.zapretManager.checkLatestVersion(s.resolvedZapretDir())
                                    controller.refreshModuleVersions()
                                    localActionMsg = ""
                                }
                            }
                        ) { Text("Проверить версии", fontSize = 11.sp) }
                        Button(
                            enabled = !controller.dpiTesting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.zapretManager.installOrUpdate(s.resolvedZapretDir(), "latest") { msg -> localActionMsg = msg }
                                    zapretVersionInfo = controller.zapretManager.checkLatestVersion(s.resolvedZapretDir())
                                    zapretStrategies = controller.zapretManager.listStrategies(s.resolvedZapretDir())
                                    controller.refreshModuleVersions()
                                    localActionMsg = ""
                                }
                            }
                        ) { Text("Обновить Zapret", fontSize = 11.sp) }
                        OutlinedButton(
                            enabled = !controller.dpiTesting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.zapretManager.installOrUpdate(s.resolvedZapretDir(), ZapretManager.RECOMMENDED_VERSION) { msg -> localActionMsg = msg }
                                    zapretVersionInfo = ZapretVersionInfo(
                                        installedVersion = controller.zapretManager.readInstalledVersion(s.resolvedZapretDir()),
                                        folderExists = true,
                                        message = "Установлена рекомендуемая v${ZapretManager.RECOMMENDED_VERSION}"
                                    )
                                    zapretStrategies = controller.zapretManager.listStrategies(s.resolvedZapretDir())
                                    controller.refreshModuleVersions()
                                    localActionMsg = ""
                                }
                            }
                        ) { Text("Рек. v${ZapretManager.RECOMMENDED_VERSION}", fontSize = 11.sp) }
                    }
                    if (zapretVersionInfo.message.isNotBlank()) {
                        Text(zapretVersionInfo.message, fontSize = 11.sp, color = if (zapretVersionInfo.hasUpdate) palette.warning else palette.textSecondary)
                    }
                }
            }

            // БЛОК А: Список стратегий (ByeDPI + Zapret)
            DesktopByeDpiStrategiesSection(
                controller = controller,
                palette = palette,
                allPresets = allPresets,
                zapretStrategies = zapretStrategies,
                enabledByeKeySet = enabledByeKeySet,
                enabledZapretSet = enabledZapretSet,
                enabledByePresets = enabledByePresets,
                enabledZapretStrategies = enabledZapretStrategies,
                currentNorm = currentNorm,
                activePresetTitle = activePresetTitle,
                syncingGithub = syncingGithub,
                onSyncGithub = {
                    syncingGithub = true
                    localActionMsg = "Синхронизация стратегий ByeDPI с GitHub..."
                    scope.launch(Dispatchers.IO) {
                        val res = DesktopByeDpiManager.syncPresetsFromGithub()
                        res.onSuccess { synced ->
                            controller.updateSettings(controller.settings.copy(byeDpiSyncedPresets = synced))
                            localActionMsg = "Синхронизировано стратегий с GitHub: ${synced.size}"
                        }.onFailure { err ->
                            localActionMsg = "Ошибка синхронизации GitHub: ${err.message}"
                        }
                        syncingGithub = false
                    }
                },
                onApplyByeDpi = { p -> applyByeDpiStrategy(p, s.byeDpiSni, enableNow = s.byeDpiEnabled) },
                onApplyZapret = { z -> applyZapretStrategy(z, enableNow = s.byeDpiEnabled) },
                onToggleByeEnabled = ::toggleByeDpiEnabled,
                onToggleZapretEnabled = ::toggleZapretEnabled
            )

            // БЛОК Б: Список Fake SNI
            DesktopByeDpiSniSection(
                controller = controller,
                palette = palette,
                allSnis = allSnis,
                enabledSniSet = enabledSniSet,
                byeDpiSniScores = byeDpiSniScores,
                bestSniSummary = bestSniSummary,
                totalSitesCount = activeTestSites.size,
                onSelectSni = ::selectSni,
                onToggleSniEnabled = ::toggleSniEnabled
            )

            // БЛОК В: Единый тестер + Детальные результаты (с сохранением прогресса между вкладками)
            DesktopByeDpiTesterAndResultsSection(
                controller = controller,
                palette = palette,
                allPresets = allPresets,
                zapretStrategies = zapretStrategies,
                enabledByeKeySet = enabledByeKeySet,
                enabledZapretSet = enabledZapretSet,
                enabledByePresets = enabledByePresets,
                enabledZapretStrategies = enabledZapretStrategies,
                allSnis = allSnis,
                enabledSniSet = enabledSniSet,
                activeTestSites = activeTestSites,
                currentNorm = currentNorm,
                activePresetTitle = activePresetTitle,
                sniSummaries = sniSummaries,
                savedTestTimeLabel = savedTestTimeLabel,
                lastTestPreviewText = lastTestPreviewText,
                onApplyByeDpi = { p, sn -> applyByeDpiStrategy(p, sn, enableNow = true) },
                onApplyZapret = { z -> applyZapretStrategy(z, enableNow = true) },
                onToggleByeEnabled = ::toggleByeDpiEnabled,
                onToggleZapretEnabled = ::toggleZapretEnabled,
                onSelectSni = ::selectSni,
                onToggleSniEnabled = ::toggleSniEnabled
            )
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = palette.surface,
            title = { Text("Сохранить пресет ByeDPI", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = savePresetName,
                        onValueChange = { savePresetName = it },
                        label = { Text("Название пресета", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        customArgsInput.trim(),
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.textMuted
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showSavePresetDialog = false }) { Text("Отмена") }
                    Button(
                        enabled = savePresetName.isNotBlank() && customArgsInput.isNotBlank(),
                        onClick = {
                            val preset = DesktopByeDpiPreset(
                                title = savePresetName.trim(),
                                args = customArgsInput.trim(),
                                description = "Пользовательский пресет",
                                isCustom = true
                            )
                            val nextCustom = (listOf(preset) + s.byeDpiCustomPresets.filterNot { it.title == preset.title })
                            controller.updateSettings(s.copy(byeDpiCustomPresets = nextCustom, byeDpiArgs = preset.args))
                            showSavePresetDialog = false
                        }
                    ) { Text("Сохранить") }
                }
            }
        )
    }
}

@Composable
private fun DesktopByeDpiStrategiesSection(
    controller: DesktopAppController,
    palette: DesktopPalette,
    allPresets: List<DesktopByeDpiPreset>,
    zapretStrategies: List<ZapretStrategyItem>,
    enabledByeKeySet: Set<String>,
    enabledZapretSet: Set<String>,
    enabledByePresets: List<DesktopByeDpiPreset>,
    enabledZapretStrategies: List<ZapretStrategyItem>,
    currentNorm: String,
    activePresetTitle: String,
    syncingGithub: Boolean,
    onSyncGithub: () -> Unit,
    onApplyByeDpi: (DesktopByeDpiPreset) -> Unit,
    onApplyZapret: (ZapretStrategyItem) -> Unit,
    onToggleByeEnabled: (DesktopByeDpiPreset) -> Unit,
    onToggleZapretEnabled: (String) -> Unit
) {
    val s = controller.settings
    var strategyListFilter by remember { mutableIntStateOf(0) } // 0=Все, 1=Включённые, 2=ByeDPI, 3=Zapret, 4=Недавние
    var strategySearchQuery by remember { mutableStateOf("") }
    val totalCount = allPresets.size + zapretStrategies.size
    val enabledCount = enabledByePresets.size + enabledZapretStrategies.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { controller.homeStrategiesExpanded = !controller.homeStrategiesExpanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Список стратегий ($totalCount · Вкл: $enabledCount)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = if (s.isZapretActiveStrategy) {
                        "Активна: [Zapret] ${s.zapretStrategy.removeSuffix(".bat")} · ByeDPI: ${allPresets.size}, Zapret: ${zapretStrategies.size}"
                    } else {
                        "Активна: [ByeDPI] $activePresetTitle · ByeDPI: ${allPresets.size}, Zapret: ${zapretStrategies.size}"
                    },
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(onClick = { controller.homeStrategiesExpanded = !controller.homeStrategiesExpanded }) {
                Text(if (controller.homeStrategiesExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
            }
        }

        if (controller.homeStrategiesExpanded) {
            HorizontalDivider(color = palette.divider)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(
                    0 to "Все ($totalCount)",
                    1 to "Включённые ($enabledCount)",
                    2 to "ByeDPI (${allPresets.size})",
                    3 to "Zapret (${zapretStrategies.size})",
                    4 to "Недавние (${s.byeDpiRecentPresets.size + s.zapretRecentStrategies.size})"
                ).forEach { (idx, lbl) ->
                    val act = strategyListFilter == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (act) palette.primary else palette.editorBg)
                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                            .clickable { strategyListFilter = idx }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) { Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary) }
                }
                OutlinedButton(
                    onClick = {
                        controller.updateSettings(
                            s.copy(
                                byeDpiFavoritePresetKeys = allPresets.map { DesktopByeDpiManager.normalizeStrategyTemplate(it.args) }.distinct(),
                                zapretFavoriteStrategies = zapretStrategies.map { it.fileName }.distinct()
                            )
                        )
                    }
                ) { Text("Вкл все", fontSize = 10.sp) }
                OutlinedButton(
                    onClick = {
                        controller.updateSettings(s.copy(byeDpiFavoritePresetKeys = emptyList(), zapretFavoriteStrategies = emptyList()))
                    }
                ) { Text("Выкл все", fontSize = 10.sp) }
                OutlinedButton(enabled = !syncingGithub, onClick = onSyncGithub) {
                    Text(if (syncingGithub) "Синхр..." else "↻ Синхр. GitHub", fontSize = 10.sp)
                }
            }
            OutlinedTextField(
                value = strategySearchQuery,
                onValueChange = { strategySearchQuery = it },
                label = { Text("Фильтр по названию или флагам стратегии", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            val qLow = strategySearchQuery.trim().lowercase()
            val visibleBye = remember(allPresets, enabledByePresets, s.byeDpiRecentPresets, strategyListFilter, qLow) {
                val base = when (strategyListFilter) {
                    0, 2 -> allPresets
                    1 -> enabledByePresets
                    4 -> s.byeDpiRecentPresets
                    else -> emptyList()
                }
                if (qLow.isEmpty()) base else base.filter {
                    it.title.lowercase().contains(qLow) || it.args.lowercase().contains(qLow)
                }
            }
            val visibleZap = remember(zapretStrategies, enabledZapretStrategies, s.zapretRecentStrategies, strategyListFilter, qLow) {
                val base = when (strategyListFilter) {
                    0, 3 -> zapretStrategies
                    1 -> enabledZapretStrategies
                    4 -> s.zapretRecentStrategies.mapNotNull { fn ->
                        zapretStrategies.firstOrNull { it.fileName.equals(fn, ignoreCase = true) }
                    }
                    else -> emptyList()
                }
                if (qLow.isEmpty()) base else base.filter {
                    it.displayName.lowercase().contains(qLow) || it.fileName.lowercase().contains(qLow)
                }
            }

            if (visibleBye.isEmpty() && visibleZap.isEmpty()) {
                Text("По выбранному фильтру стратегий нет.", fontSize = 11.sp, color = palette.textMuted)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visibleBye.forEach { preset ->
                        val norm = DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
                        val isActive = !s.isZapretActiveStrategy && norm == currentNorm
                        val isEnabled = enabledByeKeySet.contains(norm)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isActive) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (isActive) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { onApplyByeDpi(preset) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("[ByeDPI]", fontSize = 10.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.title,
                                    fontSize = 11.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) palette.primary else palette.textPrimary
                                )
                                Text(
                                    text = preset.args,
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isEnabled) palette.primarySoftBg else palette.surface)
                                    .border(1.dp, if (isEnabled) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { onToggleByeEnabled(preset) }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isEnabled) "Вкл" else "Выкл",
                                    fontSize = 10.sp,
                                    fontWeight = if (isEnabled) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isEnabled) palette.primary else palette.textMuted
                                )
                            }
                            if (preset.isCustom) {
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    color = palette.danger,
                                    modifier = Modifier
                                        .clickable {
                                            controller.updateSettings(
                                                s.copy(byeDpiCustomPresets = s.byeDpiCustomPresets.filterNot {
                                                    DesktopByeDpiManager.normalizeStrategyTemplate(it.args) == norm && it.title == preset.title
                                                })
                                            )
                                        }
                                        .padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                    visibleZap.forEach { st ->
                        val isActive = s.isZapretActiveStrategy && s.zapretStrategy.equals(st.fileName, ignoreCase = true)
                        val isEnabled = st.fileName.lowercase() in enabledZapretSet
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isActive) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (isActive) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { onApplyZapret(st) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("[Zapret]", fontSize = 10.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.warning)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = st.displayName,
                                    fontSize = 11.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) palette.primary else palette.textPrimary
                                )
                                Text(
                                    text = st.fileName,
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isEnabled) palette.primarySoftBg else palette.surface)
                                    .border(1.dp, if (isEnabled) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { onToggleZapretEnabled(st.fileName) }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isEnabled) "Вкл" else "Выкл",
                                    fontSize = 10.sp,
                                    fontWeight = if (isEnabled) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isEnabled) palette.primary else palette.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopByeDpiSniSection(
    controller: DesktopAppController,
    palette: DesktopPalette,
    allSnis: List<String>,
    enabledSniSet: Set<String>,
    byeDpiSniScores: Map<String, Int>,
    bestSniSummary: DesktopSniSummary?,
    totalSitesCount: Int,
    onSelectSni: (String) -> Unit,
    onToggleSniEnabled: (String) -> Unit
) {
    val s = controller.settings
    val isCompact = LocalCompactMode.current
    var customSniInput by remember { mutableStateOf("") }
    val enabledCount = allSnis.count { it in enabledSniSet }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { controller.homeSniListExpanded = !controller.homeSniListExpanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Список Fake SNI (${allSnis.size} · Вкл: $enabledCount)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = buildString {
                        append("Выбран: ${s.byeDpiSni}")
                        bestSniSummary?.let { append(" · Лучший по тесту: ${it.sni} (${it.bestPassed}/${it.totalSites})") }
                    },
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(onClick = { controller.homeSniListExpanded = !controller.homeSniListExpanded }) {
                Text(if (controller.homeSniListExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
            }
        }

        if (controller.homeSniListExpanded) {
            HorizontalDivider(color = palette.divider)
            val addSniAction = {
                val added = customSniInput.trim()
                if (added.isNotBlank()) {
                    customSniInput = ""
                    val next = s.copy(
                        byeDpiSni = added,
                        byeDpiCustomSnis = (s.byeDpiCustomSnis + added).distinct(),
                        byeDpiFavoriteSnis = (s.byeDpiFavoriteSnis + added).distinct()
                    )
                    controller.updateSettings(next)
                    onSelectSni(added)
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = customSniInput,
                    onValueChange = { customSniInput = it },
                    label = { Text("Добавить свой SNI (например eh.vk.com)", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.widthIn(min = 210.dp).weight(1f, fill = false)
                )
                OutlinedButton(enabled = customSniInput.isNotBlank(), onClick = { addSniAction() }) {
                    Text("+ SNI", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { controller.updateSettings(s.copy(byeDpiFavoriteSnis = allSnis.distinct())) }) {
                    Text("Вкл все", fontSize = 10.sp)
                }
                OutlinedButton(onClick = { controller.updateSettings(s.copy(byeDpiFavoriteSnis = emptyList())) }) {
                    Text("Выкл все", fontSize = 10.sp)
                }
            }

            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                allSnis.chunked(if (isCompact) 2 else 3).forEach { rowSnis ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                        rowSnis.forEach { sniItem ->
                            val isCurrent = s.byeDpiSni.equals(sniItem, true)
                            val isEnabled = sniItem in enabledSniSet
                            val isCustom = s.byeDpiCustomSnis.contains(sniItem) && !DesktopByeDpiManager.DEFAULT_SNIS.contains(sniItem)
                            val score = byeDpiSniScores[sniItem]
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isCurrent) palette.primarySoftBg else palette.editorBg)
                                    .border(1.dp, if (isCurrent) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { onSelectSni(sniItem) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = (if (score != null) "[$score/$totalSitesCount] " else "") + sniItem,
                                    fontSize = 11.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = if (isCurrent) palette.primary else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isEnabled) palette.primarySoftBg else palette.surface)
                                        .border(1.dp, if (isEnabled) palette.primary else palette.border, RoundedCornerShape(4.dp))
                                        .clickable { onToggleSniEnabled(sniItem) }
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (isEnabled) "Вкл" else "Выкл",
                                        fontSize = 9.sp,
                                        fontWeight = if (isEnabled) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isEnabled) palette.primary else palette.textMuted
                                    )
                                }
                                if (isCustom) {
                                    Text(
                                        text = "✕",
                                        fontSize = 10.sp,
                                        color = palette.danger,
                                        modifier = Modifier.clickable {
                                            controller.updateSettings(
                                                s.copy(
                                                    byeDpiCustomSnis = s.byeDpiCustomSnis - sniItem,
                                                    byeDpiFavoriteSnis = s.byeDpiFavoriteSnis - sniItem
                                                )
                                            )
                                        }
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

@Composable
private fun DesktopByeDpiTesterAndResultsSection(
    controller: DesktopAppController,
    palette: DesktopPalette,
    allPresets: List<DesktopByeDpiPreset>,
    zapretStrategies: List<ZapretStrategyItem>,
    enabledByeKeySet: Set<String>,
    enabledZapretSet: Set<String>,
    enabledByePresets: List<DesktopByeDpiPreset>,
    enabledZapretStrategies: List<ZapretStrategyItem>,
    allSnis: List<String>,
    enabledSniSet: Set<String>,
    activeTestSites: List<String>,
    currentNorm: String,
    activePresetTitle: String,
    sniSummaries: List<DesktopSniSummary>,
    savedTestTimeLabel: String,
    lastTestPreviewText: String,
    onApplyByeDpi: (DesktopByeDpiPreset, String) -> Unit,
    onApplyZapret: (ZapretStrategyItem) -> Unit,
    onToggleByeEnabled: (DesktopByeDpiPreset) -> Unit,
    onToggleZapretEnabled: (String) -> Unit,
    onSelectSni: (String) -> Unit,
    onToggleSniEnabled: (String) -> Unit
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var newTestSiteInput by remember { mutableStateOf("") }
    val unifiedTestResults = controller.lastDpiTestResults
    val byeDpiTesting = controller.dpiTesting
    val totalStrategiesCount = allPresets.size + zapretStrategies.size
    val totalEnabledCount = enabledByePresets.size + enabledZapretStrategies.size
    val enabledSnisList = remember(allSnis, enabledSniSet) { allSnis.filter { it in enabledSniSet } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(8.dp))
            .border(1.dp, if (byeDpiTesting) palette.primary else palette.border, RoundedCornerShape(8.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { controller.homeTesterExpanded = !controller.homeTesterExpanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "⚡ Единый интерфейс тестирования (Стратегии + SNI)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = if ((byeDpiTesting || controller.dpiSpeedTestingKey != null) && controller.dpiBusyMsg.isNotBlank()) controller.dpiBusyMsg else lastTestPreviewText,
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    color = if (byeDpiTesting || controller.dpiSpeedTestingKey != null) palette.primary else palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(onClick = { controller.homeTesterExpanded = !controller.homeTesterExpanded }) {
                Text(if (controller.homeTesterExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
            }
        }

        if (controller.homeTesterExpanded) {
            HorizontalDivider(color = palette.divider)

            // Подблок В1: Целевые сайты тестирования
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(7.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { controller.homeTestSitesExpanded = !controller.homeTestSitesExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "🌐 Целевые сайты тестирования (${activeTestSites.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        if (!controller.homeTestSitesExpanded) {
                            Text(
                                text = activeTestSites.take(4).joinToString(", ") { ZapretManager.displaySiteName(it) } +
                                    if (activeTestSites.size > 4) " (+${activeTestSites.size - 4})" else "",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = if (controller.homeTestSitesExpanded) "Свернуть ▴" else "Изменить ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }
                if (controller.homeTestSitesExpanded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newTestSiteInput,
                            onValueChange = { newTestSiteInput = it },
                            label = { Text("Добавить сайт (например youtube.com)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = newTestSiteInput.isNotBlank() && !byeDpiTesting,
                            onClick = {
                                val clean = newTestSiteInput.trim()
                                if (clean.isNotEmpty()) {
                                    controller.updateSettings(s.copy(dpiTestSites = (activeTestSites + clean).distinct()))
                                    newTestSiteInput = ""
                                }
                            }
                        ) { Text("+ Сайт", fontSize = 10.sp) }
                        TextButton(
                            enabled = !byeDpiTesting,
                            onClick = { controller.updateSettings(s.copy(dpiTestSites = emptyList())) }
                        ) { Text("Сброс", fontSize = 10.sp) }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        activeTestSites.forEach { site ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(ZapretManager.displaySiteName(site), fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary)
                                if (activeTestSites.size > 1 && !byeDpiTesting) {
                                    Text(
                                        text = "✕",
                                        fontSize = 10.sp,
                                        color = palette.danger,
                                        modifier = Modifier.clickable {
                                            controller.updateSettings(s.copy(dpiTestSites = activeTestSites.filterNot { it == site }))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Охват стратегий (Текущая / Включённые / Все / Только ByeDPI / Только Zapret / Только SNI)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text("Охват:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                listOf(
                    DesktopUnifiedTestScope.CURRENT to "Текущая",
                    DesktopUnifiedTestScope.ENABLED to "Включённые ($totalEnabledCount)",
                    DesktopUnifiedTestScope.ALL to "Все ($totalStrategiesCount)",
                    DesktopUnifiedTestScope.BYEDPI_ONLY to "Только ByeDPI (${allPresets.size})",
                    DesktopUnifiedTestScope.ZAPRET_ONLY to "Только Zapret (${zapretStrategies.size})",
                    DesktopUnifiedTestScope.SNI_ONLY to "Только SNI"
                ).forEach { (sc, lbl) ->
                    val active = controller.dpiTestScope == sc
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                            .clickable(enabled = !byeDpiTesting) { controller.dpiTestScope = sc }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                }
            }

            // Охват SNI (Текущий / Включённые / Все)
            if (controller.dpiTestScope != DesktopUnifiedTestScope.ZAPRET_ONLY) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("SNI:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                    listOf(
                        DesktopByeDpiSniMode.CURRENT to "Текущий (${s.byeDpiSni})",
                        DesktopByeDpiSniMode.ENABLED to "Включённые (${enabledSnisList.size})",
                        DesktopByeDpiSniMode.ALL to "Все (${allSnis.size})"
                    ).forEach { (sm, lbl) ->
                        val active = controller.dpiSniMode == sm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                .clickable(enabled = !byeDpiTesting) { controller.dpiSniMode = sm }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                    }
                }
            }

            // Этап замера скорости + Старт / Стоп
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Скорость (топ):", fontSize = 11.sp, color = palette.textSecondary)
                    listOf(-1 to "Выкл", 3 to "Т3", 5 to "Т5", 10 to "Т10", 0 to "Все").forEach { (cnt, lbl) ->
                        val active = controller.dpiSpeedTop == cnt
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                .clickable(enabled = !byeDpiTesting) { controller.dpiSpeedTop = cnt }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                    }
                }
                if (byeDpiTesting) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                        onClick = { controller.stopDpiTest() }
                    ) { Text("⏹ Стоп", fontSize = 11.sp) }
                } else {
                    Button(
                        onClick = {
                            val sc = controller.dpiTestScope
                            val targetSnis = when (controller.dpiSniMode) {
                                DesktopByeDpiSniMode.CURRENT -> listOf(s.byeDpiSni.ifBlank { DesktopByeDpiManager.DEFAULT_FAKE_SNI })
                                DesktopByeDpiSniMode.ENABLED -> enabledSnisList.ifEmpty { allSnis }
                                DesktopByeDpiSniMode.ALL -> allSnis
                            }
                            if (sc == DesktopUnifiedTestScope.SNI_ONLY) {
                                val snisForTest = when (controller.dpiSniMode) {
                                    DesktopByeDpiSniMode.CURRENT -> listOf(s.byeDpiSni.ifBlank { DesktopByeDpiManager.DEFAULT_FAKE_SNI })
                                    DesktopByeDpiSniMode.ENABLED -> enabledSnisList.ifEmpty { allSnis }
                                    DesktopByeDpiSniMode.ALL -> allSnis
                                }
                                controller.startUnifiedDpiTest(
                                    byeDpiPresets = listOf(DesktopByeDpiPreset(activePresetTitle, s.byeDpiArgs)),
                                    zapretStrategies = emptyList(),
                                    snis = snisForTest,
                                    sites = activeTestSites,
                                    speedTopCount = controller.dpiSpeedTop,
                                    injectSniIfMissing = true,
                                    initialResultsTab = 1
                                )
                                return@Button
                            }
                            val targetByePresets: List<DesktopByeDpiPreset> = when (sc) {
                                DesktopUnifiedTestScope.ALL, DesktopUnifiedTestScope.BYEDPI_ONLY -> allPresets
                                DesktopUnifiedTestScope.ENABLED -> enabledByePresets
                                DesktopUnifiedTestScope.ZAPRET_ONLY, DesktopUnifiedTestScope.SNI_ONLY -> emptyList()
                                DesktopUnifiedTestScope.CURRENT -> if (!s.isZapretActiveStrategy) listOf(DesktopByeDpiPreset(activePresetTitle, s.byeDpiArgs)) else emptyList()
                            }
                            val targetZapret: List<ZapretStrategyItem> = when (sc) {
                                DesktopUnifiedTestScope.ALL, DesktopUnifiedTestScope.ZAPRET_ONLY -> zapretStrategies
                                DesktopUnifiedTestScope.ENABLED -> enabledZapretStrategies
                                DesktopUnifiedTestScope.BYEDPI_ONLY, DesktopUnifiedTestScope.SNI_ONLY -> emptyList()
                                DesktopUnifiedTestScope.CURRENT -> if (s.isZapretActiveStrategy) {
                                    zapretStrategies.filter { it.fileName.equals(s.zapretStrategy, ignoreCase = true) }.ifEmpty { zapretStrategies.take(1) }
                                } else emptyList()
                            }
                            if (targetZapret.isNotEmpty() && DesktopPlatform.isWindows && !controller.isAdmin) {
                                scope.launch(Dispatchers.IO) {
                                    controller.dpiBusyMsg = "Для пакетного теста Zapret на Windows нужны права администратора (UAC) — перезапуск..."
                                    if (DesktopPlatform.relaunchAsAdmin()) {
                                        controller.shutdown()
                                        kotlin.system.exitProcess(0)
                                    } else {
                                        controller.dpiBusyMsg = "Запрос UAC отклонён — выберите «Только ByeDPI» или перезапустите от администратора"
                                    }
                                }
                                return@Button
                            }
                            if (targetByePresets.isEmpty() && targetZapret.isEmpty()) {
                                controller.dpiBusyMsg = "Нет включённых стратегий для выбранного охвата — включите нужные в списке выше"
                                return@Button
                            }
                            controller.startUnifiedDpiTest(
                                byeDpiPresets = targetByePresets,
                                zapretStrategies = targetZapret,
                                snis = targetSnis,
                                sites = activeTestSites,
                                speedTopCount = controller.dpiSpeedTop,
                                injectSniIfMissing = false,
                                initialResultsTab = 0
                            )
                        }
                    ) {
                        Text(
                            if (controller.dpiTestScope == DesktopUnifiedTestScope.SNI_ONLY) "▶ Запустить тест SNI" else "▶ Запустить тестирование",
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (byeDpiTesting && controller.dpiProgressTotal > 0) {
                LinearProgressIndicator(
                    progress = { (controller.dpiProgressDone.toFloat() / controller.dpiProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = palette.primary,
                    trackColor = palette.border
                )
            }
            if (controller.dpiBusyMsg.isNotBlank()) {
                Text(controller.dpiBusyMsg, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
            }

            // Подблок В2: Детальные результаты тестирования (Стратегии + раскрываемый Рейтинг SNI)
            if (unifiedTestResults.isNotEmpty() || sniSummaries.isNotEmpty()) {
                val availableSiteDomains = remember(unifiedTestResults, activeTestSites) {
                    val fromResults = unifiedTestResults.flatMap { r -> r.siteChecks.map { it.domain } }.distinct()
                    fromResults.ifEmpty { activeTestSites.map { ZapretManager.displaySiteName(it) }.distinct() }
                }
                val smartTargetsForList = remember(s.dpiSmartMode, s.dpiSmartTargets) {
                    if (s.dpiSmartMode) s.resolvedSmartTargets() else emptyList()
                }
                val filteredSortedResults = remember(
                    unifiedTestResults,
                    controller.dpiRequiredSites,
                    controller.dpiResultsEngineFilter,
                    controller.dpiResultsSort,
                    smartTargetsForList
                ) {
                    val base = unifiedTestResults.filter { res ->
                        (controller.dpiResultsEngineFilter == null || res.engine == controller.dpiResultsEngineFilter) &&
                            res.matchesRequiredSites(controller.dpiRequiredSites)
                    }
                    when (controller.dpiResultsSort) {
                        DesktopDpiResultSort.SCORE -> base.sortedWith(
                            compareByDescending<DesktopUnifiedDpiResult> {
                                if (smartTargetsForList.isNotEmpty()) it.targetHitsCount(smartTargetsForList) else 0
                            }
                                .thenBy {
                                    if (smartTargetsForList.isNotEmpty() && it.targetHitsCount(smartTargetsForList) > 0) {
                                        it.targetAvgLatencyMs(smartTargetsForList)
                                    } else {
                                        Int.MAX_VALUE
                                    }
                                }
                                .thenByDescending { it.scorePercent }
                                .thenByDescending { it.passed }
                                .thenByDescending { it.speedMbps ?: -1.0 }
                                .thenBy { it.avgLatencyForSites(controller.dpiRequiredSites) }
                        )
                        DesktopDpiResultSort.LATENCY -> base.sortedWith(
                            compareBy<DesktopUnifiedDpiResult> { if (it.passed <= 0) Int.MAX_VALUE else it.avgLatencyForSites(controller.dpiRequiredSites) }
                                .thenByDescending { it.scorePercent }
                                .thenByDescending { it.speedMbps ?: -1.0 }
                        )
                        DesktopDpiResultSort.SPEED -> base.sortedWith(
                            compareByDescending<DesktopUnifiedDpiResult> { it.speedMbps ?: -1.0 }
                                .thenByDescending { it.scorePercent }
                                .thenBy { it.avgLatencyForSites(controller.dpiRequiredSites) }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(7.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .clickable { controller.homeTestResultsExpanded = !controller.homeTestResultsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = "📊 Детальные результаты тестирования" + (if (savedTestTimeLabel.isNotBlank()) " ($savedTestTimeLabel)" else ""),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = lastTestPreviewText,
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!byeDpiTesting && controller.homeTestResultsExpanded) {
                                TextButton(onClick = {
                                    controller.dpiRequiredSites = emptySet()
                                    controller.clearDpiTestCache()
                                }) { Text("Очистить", fontSize = 10.sp, color = palette.danger) }
                            }
                            Text(
                                text = if (controller.homeTestResultsExpanded) "Свернуть ▴" else "Развернуть ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                    }

                    if (controller.homeTestResultsExpanded) {
                        HorizontalDivider(color = palette.divider)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(
                                0 to "Стратегии (${filteredSortedResults.size}/${unifiedTestResults.size})",
                                1 to "Рейтинг SNI (${sniSummaries.size})"
                            ).forEach { (tabIdx, lbl) ->
                                val active = controller.dpiResultsTab == tabIdx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) palette.primarySoftBg else palette.surface)
                                        .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable { controller.dpiResultsTab = tabIdx }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(lbl, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.primary else palette.textSecondary)
                                }
                            }
                        }

                        if (controller.dpiResultsTab == 0) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text("Сортировка:", fontSize = 10.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                                DesktopDpiResultSort.entries.forEach { sm ->
                                    val active = controller.dpiResultsSort == sm
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (active) palette.primary else palette.surface)
                                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                            .clickable { controller.dpiResultsSort = sm }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) { Text(sm.label, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                                }
                                Text("· Движок:", fontSize = 10.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                                listOf<Pair<DesktopDpiEngineType?, String>>(
                                    null to "Все",
                                    DesktopDpiEngineType.BYEDPI to "ByeDPI",
                                    DesktopDpiEngineType.ZAPRET to "Zapret"
                                ).forEach { (eng, lbl) ->
                                    val active = controller.dpiResultsEngineFilter == eng
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (active) palette.primary else palette.surface)
                                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                            .clickable { controller.dpiResultsEngineFilter = eng }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) { Text(lbl, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                                }
                            }

                            if (availableSiteDomains.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(7.dp))
                                        .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (controller.dpiRequiredSites.isEmpty()) {
                                                "Фильтр по успешности сайтов (выберите нужные сайты):"
                                            } else {
                                                "Фильтр по сайтам (${controller.dpiRequiredSites.size}) · Подходят: ${filteredSortedResults.size}/${unifiedTestResults.size}"
                                            },
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (controller.dpiRequiredSites.isEmpty()) palette.textSecondary else palette.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (controller.dpiRequiredSites.isNotEmpty()) {
                                            Text(
                                                text = "Сбросить ✕",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.danger,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable { controller.dpiRequiredSites = emptySet() }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        availableSiteDomains.forEach { domain ->
                                            val selected = domain in controller.dpiRequiredSites
                                            val passCountForDomain = unifiedTestResults.count { r ->
                                                r.siteChecks.any { it.domain.equals(domain, ignoreCase = true) && it.ok }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (selected) palette.primary else palette.editorBg)
                                                    .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                                    .clickable {
                                                        controller.dpiRequiredSites = if (selected) {
                                                            controller.dpiRequiredSites - domain
                                                        } else {
                                                            controller.dpiRequiredSites + domain
                                                        }
                                                    }
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = (if (selected) "✓ " else "") + "$domain ($passCountForDomain)",
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = if (selected) palette.primaryContent else palette.textPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (filteredSortedResults.isEmpty()) {
                                    Text(
                                        "Нет стратегий, удовлетворяющих текущим фильтрам. Попробуйте сбросить фильтр сайтов или движка.",
                                        fontSize = 11.sp,
                                        color = palette.warning,
                                        modifier = Modifier.padding(4.dp)
                                    )
                                }
                                filteredSortedResults.forEach { res ->
                                    DesktopDpiResultCard(
                                        res = res,
                                        controller = controller,
                                        palette = palette,
                                        enabledByeKeySet = enabledByeKeySet,
                                        enabledZapretSet = enabledZapretSet,
                                        currentNorm = currentNorm,
                                        onApplyByeDpi = onApplyByeDpi,
                                        onApplyZapret = onApplyZapret,
                                        onToggleByeEnabled = onToggleByeEnabled,
                                        onToggleZapretEnabled = onToggleZapretEnabled
                                    )
                                }
                            }
                        } else {
                            // Вкладка «Рейтинг SNI» с раскрытием всех проведённых тестов, кнопкой Вкл/Выкл, принудительным ⚡ тестом скорости и Выбрать
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (sniSummaries.isEmpty()) {
                                    Text(
                                        "Нет результатов SNI. Запустите тестирование с охватом «Только SNI» или режимом SNI «Включённые» / «Все».",
                                        fontSize = 11.sp,
                                        color = palette.textMuted
                                    )
                                }
                                sniSummaries.forEach { summary ->
                                    DesktopSniSummaryCard(
                                        summary = summary,
                                        controller = controller,
                                        palette = palette,
                                        isEnabled = summary.sni in enabledSniSet,
                                        isCurrentSni = s.byeDpiSni.equals(summary.sni, ignoreCase = true),
                                        onSelectSni = { onSelectSni(summary.sni) },
                                        onToggleEnabled = { onToggleSniEnabled(summary.sni) },
                                        onApplyByeDpi = onApplyByeDpi,
                                        onApplyZapret = onApplyZapret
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

@Composable
private fun DesktopDpiResultCard(
    res: DesktopUnifiedDpiResult,
    controller: DesktopAppController,
    palette: DesktopPalette,
    enabledByeKeySet: Set<String>,
    enabledZapretSet: Set<String>,
    currentNorm: String,
    onApplyByeDpi: (DesktopByeDpiPreset, String) -> Unit,
    onApplyZapret: (ZapretStrategyItem) -> Unit,
    onToggleByeEnabled: (DesktopByeDpiPreset) -> Unit,
    onToggleZapretEnabled: (String) -> Unit
) {
    val s = controller.settings
    val rowKey = res.key
    val isRowExpanded = controller.dpiExpandedResultKey == rowKey
    val isSpeedBusy = controller.dpiSpeedTestingKey == rowKey
    val isEnabled = when (res.engine) {
        DesktopDpiEngineType.BYEDPI -> res.byeDpiPreset?.let {
            enabledByeKeySet.contains(DesktopByeDpiManager.normalizeStrategyTemplate(it.args))
        } == true
        DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let {
            it.fileName.lowercase() in enabledZapretSet
        } == true
    }
    val isCurrentlyActive = when (res.engine) {
        DesktopDpiEngineType.BYEDPI -> !s.isZapretActiveStrategy && res.byeDpiPreset != null &&
            DesktopByeDpiManager.normalizeStrategyTemplate(res.byeDpiPreset.args) == currentNorm
        DesktopDpiEngineType.ZAPRET -> s.isZapretActiveStrategy && res.zapretStrategy != null &&
            s.zapretStrategy.equals(res.zapretStrategy.fileName, ignoreCase = true)
    }
    val scoreColor = when {
        res.scorePercent >= 80 -> palette.success
        res.scorePercent >= 45 -> palette.warning
        else -> palette.danger
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isCurrentlyActive) palette.primarySoftBg else palette.surface)
            .border(1.dp, if (isCurrentlyActive) palette.primary else palette.border, RoundedCornerShape(7.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { controller.dpiExpandedResultKey = if (isRowExpanded) null else rowKey },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "[${res.engine.badge}]",
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        fontWeight = FontWeight.Bold,
                        color = if (res.engine == DesktopDpiEngineType.ZAPRET) palette.warning else palette.primary,
                        modifier = Modifier
                            .background(
                                if (res.engine == DesktopDpiEngineType.ZAPRET) palette.warning.copy(alpha = 0.14f) else palette.primarySoftBg,
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    Text(res.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    if (res.usesSni && res.sni.isNotBlank()) {
                        Text(
                            res.sni,
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primary,
                            modifier = Modifier
                                .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (s.dpiSmartMode) {
                        val smartTargets = s.resolvedSmartTargets()
                        val tHits = res.targetHitsCount(smartTargets)
                        val tTotal = smartTargets.size
                        val tLat = res.targetAvgLatencyMs(smartTargets)
                        val tColor = when {
                            tTotal > 0 && tHits >= tTotal -> palette.success
                            tHits > 0 -> palette.warning
                            else -> palette.danger
                        }
                        Text(
                            text = if (tHits > 0 && tLat in 1 until Int.MAX_VALUE) {
                                "🎯 $tHits/$tTotal · ${tLat}ms"
                            } else {
                                "🎯 $tHits/$tTotal"
                            },
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.SemiBold,
                            color = tColor,
                            modifier = Modifier
                                .background(tColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = buildString {
                        append("${res.passed}/${res.total} (${res.scorePercent}%) · ${res.avgLatencyForSites(controller.dpiRequiredSites)}ms")
                        if (res.speedMbps != null) append(" · " + String.format(Locale.US, "%.1f Mbps", res.speedMbps))
                    },
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = scoreColor
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isEnabled) palette.primarySoftBg else palette.editorBg)
                    .border(1.dp, if (isEnabled) palette.primary else palette.border, RoundedCornerShape(5.dp))
                    .clickable {
                        when (res.engine) {
                            DesktopDpiEngineType.BYEDPI -> res.byeDpiPreset?.let { onToggleByeEnabled(it) }
                            DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let { onToggleZapretEnabled(it.fileName) }
                        }
                    }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isEnabled) "Вкл" else "Выкл",
                    fontSize = 10.sp,
                    fontWeight = if (isEnabled) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isEnabled) palette.primary else palette.textMuted
                )
            }
            val hasMeasuredSpeed = (res.speedMbps ?: 0.0) > 0.0
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (hasMeasuredSpeed) palette.success.copy(alpha = 0.14f) else palette.editorBg)
                    .border(
                        1.dp,
                        if (hasMeasuredSpeed) palette.success.copy(alpha = 0.55f) else palette.border,
                        RoundedCornerShape(5.dp)
                    )
                    .clickable(enabled = !isSpeedBusy && !controller.dpiTesting && controller.dpiSpeedTestingKey == null) {
                        controller.runSingleDpiSpeedTest(res)
                    }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(
                    text = when {
                        isSpeedBusy -> "⚡ Замер…"
                        res.speedMbps != null -> "⚡ Скорость ↻"
                        else -> "⚡ Скорость"
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (hasMeasuredSpeed) palette.success else palette.primary
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.editorBg)
                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                    .clickable { controller.dpiExpandedResultKey = if (isRowExpanded) null else rowKey }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(if (isRowExpanded) "▴" else "▾", fontSize = 11.sp, color = palette.textSecondary)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.primary)
                    .clickable {
                        when (res.engine) {
                            DesktopDpiEngineType.BYEDPI -> res.byeDpiPreset?.let { onApplyByeDpi(it, res.sni) }
                            DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let { onApplyZapret(it) }
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(if (isCurrentlyActive) "Активна" else "Выбрать", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.primaryContent)
            }
        }
        if (isRowExpanded) {
            val detailCmd = when (res.engine) {
                DesktopDpiEngineType.BYEDPI -> res.resolvedArgs
                DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.winwsArgs?.joinToString(" ").orEmpty().ifBlank { res.subtitle }
            }
            Text(detailCmd, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
            if (res.siteChecks.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    res.siteChecks.forEach { chk ->
                        val isHighlightedFilter = chk.domain in controller.dpiRequiredSites
                        Text(
                            text = if (chk.ok) "✓ ${chk.domain} ${chk.latencyMs}ms" else "✗ ${chk.domain}",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = if (isHighlightedFilter) FontWeight.Bold else FontWeight.Normal,
                            color = if (chk.ok) palette.success else palette.danger,
                            modifier = Modifier
                                .background((if (chk.ok) palette.success else palette.danger).copy(alpha = if (isHighlightedFilter) 0.24f else 0.12f), RoundedCornerShape(4.dp))
                                .border(
                                    width = if (isHighlightedFilter) 1.dp else 0.dp,
                                    color = if (isHighlightedFilter) palette.primary else Color.Transparent,
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .clickable {
                                    controller.dpiRequiredSites = if (chk.domain in controller.dpiRequiredSites) {
                                        controller.dpiRequiredSites - chk.domain
                                    } else {
                                        controller.dpiRequiredSites + chk.domain
                                    }
                                }
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSniSummaryCard(
    summary: DesktopSniSummary,
    controller: DesktopAppController,
    palette: DesktopPalette,
    isEnabled: Boolean,
    isCurrentSni: Boolean,
    onSelectSni: () -> Unit,
    onToggleEnabled: () -> Unit,
    onApplyByeDpi: (DesktopByeDpiPreset, String) -> Unit,
    onApplyZapret: (ZapretStrategyItem) -> Unit
) {
    val isExpanded = controller.dpiExpandedSniKey == summary.sni
    val scoreColor = when {
        summary.bestScorePercent >= 80 -> palette.success
        summary.bestScorePercent >= 45 -> palette.warning
        else -> palette.danger
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isCurrentSni) palette.primarySoftBg else palette.surface)
            .border(1.dp, if (isCurrentSni) palette.primary else palette.border, RoundedCornerShape(7.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { controller.dpiExpandedSniKey = if (isExpanded) null else summary.sni },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = summary.sni,
                        fontSize = 12.sp,
                        fontFamily = DesktopMonoFont,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCurrentSni) palette.primary else palette.textPrimary
                    )
                    if (summary.runs.isNotEmpty()) {
                        Text(
                            text = "тестов: ${summary.runs.size}",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textMuted,
                            modifier = Modifier
                                .background(palette.editorBg, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = buildString {
                        append("Лучший: ${summary.bestPassed}/${summary.totalSites} (${summary.bestScorePercent}%)")
                        if (summary.runs.size > 1) append(" · Средн: ${summary.avgScorePercent}%")
                        if (summary.avgLatencyMs < 9999) append(" · ${summary.avgLatencyMs}ms")
                        summary.bestSpeedMbps?.let { append(" · " + String.format(Locale.US, "%.1f Mbps", it)) }
                    },
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    color = scoreColor
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isEnabled) palette.primarySoftBg else palette.editorBg)
                    .border(1.dp, if (isEnabled) palette.primary else palette.border, RoundedCornerShape(5.dp))
                    .clickable { onToggleEnabled() }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isEnabled) "Вкл" else "Выкл",
                    fontSize = 10.sp,
                    fontWeight = if (isEnabled) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isEnabled) palette.primary else palette.textMuted
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.editorBg)
                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                    .clickable { controller.dpiExpandedSniKey = if (isExpanded) null else summary.sni }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(if (isExpanded) "▴" else "▾", fontSize = 11.sp, color = palette.textSecondary)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.primary)
                    .clickable { onSelectSni() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(if (isCurrentSni) "Активен" else "Выбрать", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.primaryContent)
            }
        }

        if (isExpanded) {
            HorizontalDivider(color = palette.divider)
            if (summary.runs.isEmpty()) {
                Text(
                    "Подробности по отдельным тестам недоступны (результат из старого кэша). Перезапустите тест SNI для полной детализации.",
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    summary.runs.forEach { run ->
                        val isRunSpeedBusy = controller.dpiSpeedTestingKey == run.key
                        val runColor = when {
                            run.scorePercent >= 80 -> palette.success
                            run.scorePercent >= 45 -> palette.warning
                            else -> palette.danger
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(7.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = "[${run.engine.badge}] ${run.title}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = buildString {
                                            append("${run.passed}/${run.total} (${run.scorePercent}%) · ${run.avgLatencyMs}ms")
                                            run.speedMbps?.let { append(" · " + String.format(Locale.US, "%.1f Mbps", it)) }
                                        },
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = runColor
                                    )
                                }
                                val hasRunSpeed = (run.speedMbps ?: 0.0) > 0.0
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (hasRunSpeed) palette.success.copy(alpha = 0.14f) else palette.surface)
                                        .border(
                                            1.dp,
                                            if (hasRunSpeed) palette.success.copy(alpha = 0.55f) else palette.border,
                                            RoundedCornerShape(4.dp)
                                        )
                                        .clickable(enabled = !isRunSpeedBusy && !controller.dpiTesting && controller.dpiSpeedTestingKey == null) {
                                            controller.runSingleDpiSpeedTest(run)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = when {
                                            isRunSpeedBusy -> "⚡ Замер…"
                                            run.speedMbps != null -> "⚡ Скорость ↻"
                                            else -> "⚡ Скорость"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (hasRunSpeed) palette.success else palette.primary
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.primary)
                                        .clickable {
                                            when (run.engine) {
                                                DesktopDpiEngineType.BYEDPI -> run.byeDpiPreset?.let { onApplyByeDpi(it, summary.sni) }
                                                DesktopDpiEngineType.ZAPRET -> run.zapretStrategy?.let { onApplyZapret(it) }
                                            }
                                        }
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text("Применить", fontSize = 10.sp, fontWeight = FontWeight.Medium, color = palette.primaryContent)
                                }
                            }
                            if (run.siteChecks.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    run.siteChecks.forEach { chk ->
                                        Text(
                                            text = if (chk.ok) "✓ ${chk.domain} ${chk.latencyMs}ms" else "✗ ${chk.domain}",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = if (chk.ok) palette.success else palette.danger,
                                            modifier = Modifier
                                                .background((if (chk.ok) palette.success else palette.danger).copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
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
private fun DesktopDashboardPwdttCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val isCompact = LocalCompactMode.current
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var pwdttExpanded by remember { mutableStateOf(false) }
    var linkInput by remember(s.pwdttLink) { mutableStateOf(s.pwdttLink) }
    var portInput by remember(s.pwdttPort) { mutableStateOf(s.pwdttPort.toString()) }
    var workersInput by remember(s.pwdttWorkers) { mutableStateOf(s.pwdttWorkers.toString()) }
    var newPwdttRuleType by remember { mutableStateOf("DOMAIN-SUFFIX") }
    var newPwdttRuleValue by remember { mutableStateOf("") }

    val pwdttRules = remember(controller.configYaml) {
        DesktopYamlHelper.extractRulesForTarget(controller.configYaml, DesktopPwdttManager.PROXY_NAME)
    }

    // 4. PWDTT (VK Calls TURN туннель wdtt:// / qwdtt://) — всегда отображается во «Встроенных подключениях», как на Android
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(10.dp))
            .border(1.dp, if (s.pwdttEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("PWDTT (VK Calls TURN · 127.0.0.1:${s.pwdttPort})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                    text = controller.pwdttManager.statusText + (if (s.pwdttLink.isBlank()) " · укажите ссылку wdtt://" else " · w:${s.pwdttWorkers} · ${s.pwdttObfsMode}"),
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = if (controller.pwdttManager.isRunning) palette.success else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isCompact) {
                OutlinedButton(onClick = { pwdttExpanded = !pwdttExpanded }) {
                    Text(if (pwdttExpanded) "Скрыть ▴" else "Настройки (${pwdttRules.size}) ▾", fontSize = 11.sp)
                }
            }
            Switch(
                checked = s.pwdttEnabled,
                onCheckedChange = { checked ->
                    val next = s.copy(pwdttEnabled = checked)
                    controller.updateSettings(next)
                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                }
            )
        }
        if (isCompact) {
            OutlinedButton(onClick = { pwdttExpanded = !pwdttExpanded }, modifier = Modifier.fillMaxWidth()) {
                Text(if (pwdttExpanded) "Скрыть настройки PWDTT ▴" else "Настройки PWDTT (${pwdttRules.size}) ▾", fontSize = 11.sp)
            }
        }

        if (pwdttExpanded) {
            HorizontalDivider(color = palette.divider)
            val savePwdttAction = {
                val nextPort = portInput.toIntOrNull()?.coerceIn(1024, 65535) ?: s.pwdttPort
                val nextWorkers = workersInput.toIntOrNull()?.coerceIn(1, 8) ?: s.pwdttWorkers
                val next = s.copy(
                    pwdttLink = linkInput.trim(),
                    pwdttPort = nextPort,
                    pwdttWorkers = nextWorkers
                )
                controller.updateSettings(next)
                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
            OutlinedTextField(
                value = linkInput,
                onValueChange = { linkInput = it },
                label = { Text("Ссылка wdtt:// или qwdtt://", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("SOCKS5 порт", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.width(105.dp)
                )
                OutlinedTextField(
                    value = workersInput,
                    onValueChange = { workersInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Потоки (1-8)", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.width(105.dp)
                )
                listOf("video" to "Obfs: video", "audio" to "Obfs: audio").forEach { (modeKey, modeLabel) ->
                    val act = s.pwdttObfsMode.equals(modeKey, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (act) palette.primary else palette.surface)
                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                controller.updateSettings(s.copy(pwdttObfsMode = modeKey))
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(modeLabel, fontSize = 11.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                    }
                }
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = s.pwdttTurnTcp,
                        onCheckedChange = { tcp ->
                            controller.updateSettings(s.copy(pwdttTurnTcp = tcp))
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    )
                    Text("TURN TCP", fontSize = 11.sp, color = palette.textPrimary)
                }
                Button(
                    onClick = { savePwdttAction() },
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) { Text("Применить PWDTT", fontSize = 11.sp) }
            }

            // Правила маршрутизации через PWDTT
            Text("Правила для PWDTT (${pwdttRules.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
            pwdttRules.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = !r.commented,
                        onCheckedChange = { en ->
                            val updated = DesktopYamlHelper.toggleRuleLineCommented(controller.configYaml, r.rawLine, en)
                            controller.saveConfigYaml(updated, if (en) "Включено правило ${r.value}" else "Отключено правило ${r.value}")
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    )
                    Text(
                        text = "${r.type} · ${r.value}",
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (r.commented) palette.textMuted else palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val updated = DesktopYamlHelper.removeRuleLine(controller.configYaml, r.rawLine)
                        controller.saveConfigYaml(updated, "Удалено правило PWDTT ${r.value}")
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }) { Text("✕", fontSize = 10.sp, color = palette.danger) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "IP-CIDR", "PROCESS-NAME").forEach { rt ->
                    val act = newPwdttRuleType == rt
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (act) palette.primary else palette.surface)
                            .clickable { newPwdttRuleType = rt }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(rt, fontSize = 9.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textSecondary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPwdttRuleValue,
                    onValueChange = { newPwdttRuleValue = it },
                    label = { Text("Домен / IP / процесс для PWDTT", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newPwdttRuleValue.isNotBlank(),
                    onClick = {
                        val updated = DesktopYamlHelper.addRuleForTarget(controller.configYaml, newPwdttRuleType, newPwdttRuleValue, DesktopPwdttManager.PROXY_NAME)
                        controller.saveConfigYaml(updated, "Правило ${newPwdttRuleValue} → PWDTT")
                        newPwdttRuleValue = ""
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }
                ) { Text("+ В PWDTT", fontSize = 10.sp) }
            }
        }
    }
}

private fun parseDesktopInlineMarkdown(text: String, palette: DesktopPalette): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        val n = text.length
        while (i < n) {
            when {
                text[i] == '\u0060' -> {
                    val end = text.indexOf('\u0060', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = DesktopMonoFont,
                                color = palette.primary,
                                background = palette.surface
                            )
                        ) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                        ) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen > closeBracket + 2) {
                            withStyle(
                                SpanStyle(
                                    color = palette.primary,
                                    textDecoration = TextDecoration.Underline
                                )
                            ) {
                                append(text.substring(i + 1, closeBracket))
                            }
                            i = closeParen + 1
                        } else {
                            append(text[i])
                            i++
                        }
                    } else {
                        append(text[i])
                        i++
                    }
                }
                text[i] == '*' && i + 1 < n && text[i + 1] != ' ' && text[i + 1] != '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}

@Composable
private fun DesktopMarkdownReleaseNotesText(
    markdown: String,
    palette: DesktopPalette,
    modifier: Modifier = Modifier
) {
    val lines = remember(markdown) {
        markdown.replace("\r\n", "\n").replace("\r", "\n").split('\n')
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        var inCodeBlock = false
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("\u0060\u0060\u0060")) {
                inCodeBlock = !inCodeBlock
                continue
            }
            if (inCodeBlock) {
                Text(
                    text = rawLine,
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                continue
            }
            if (trimmed.isEmpty()) {
                Spacer(Modifier.height(2.dp))
                continue
            }
            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                HorizontalDivider(color = palette.divider)
                continue
            }
            val leadingSpaces = rawLine.takeWhile { it == ' ' || it == '\t' }.length
            val numberedMatch = Regex("""^(\d+\.)\s+(.*)$""").matchEntire(trimmed)
            when {
                trimmed.startsWith("### ") -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed.removePrefix("### ").trim(), palette),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed.removePrefix("## ").trim(), palette),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed.removePrefix("# ").trim(), palette),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("> ") -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                            .border(1.dp, palette.divider, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = parseDesktopInlineMarkdown(trimmed.removePrefix("> ").trim(), palette),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary
                        )
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    val body = trimmed.substring(2).trim()
                    val isNested = leadingSpaces >= 2
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (isNested) 14.dp else 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (isNested) "◦" else "•",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                        Text(
                            text = parseDesktopInlineMarkdown(body, palette),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                numberedMatch != null -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = numberedMatch.groupValues[1],
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary
                        )
                        Text(
                            text = parseDesktopInlineMarkdown(numberedMatch.groupValues[2].trim(), palette),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed, palette),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopDashboardUpdateCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val scope = rememberCoroutineScope()
    // Карточка «Обновление приложения (GitHub Releases)» — автообновление ПК в 1 клик + Markdown-описание релиза
    var releaseNotesExpanded by remember { mutableStateOf(false) }
    var checkingAppUpdate by remember { mutableStateOf(false) }
    val isCompact = LocalCompactMode.current
    Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, if (controller.releaseInfo?.isNewer == true) palette.warning else palette.border, RoundedCornerShape(12.dp))
                .padding(if (isCompact) 11.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    Text(
                        text = "Обновление приложения (текущая v${DesktopPlatform.appVersion})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    val rel = controller.releaseInfo
                    val viaSuffix = rel?.checkedVia?.takeIf { it.isNotBlank() && !it.equals("DIRECT", ignoreCase = true) }?.let { " · через $it" }.orEmpty()
                    val isErrMsg = controller.updateStatusMsg.startsWith("Ошибка")
                    Text(
                        text = when {
                            controller.updateStatusMsg.isNotBlank() -> controller.updateStatusMsg
                            rel == null -> "Нажмите «Проверить обновления» для сверки с GitHub Releases"
                            rel.isNewer -> {
                                val sizeStr = if (rel.downloadSizeMb > 0.0) " (${String.format(Locale.US, "%.1f", rel.downloadSizeMb)} МБ)" else ""
                                "Доступна новая версия ${rel.tagName}$sizeStr$viaSuffix — ваши настройки и конфиги сохраняются"
                            }
                            else -> "Установлена актуальная версия (${rel.tagName})$viaSuffix"
                        },
                        fontSize = 11.sp,
                        color = when {
                            isErrMsg -> palette.danger
                            rel?.isNewer == true -> palette.warning
                            else -> palette.textSecondary
                        }
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        enabled = !checkingAppUpdate && !controller.updateBusy,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                checkingAppUpdate = true
                                controller.updateStatusMsg = ""
                                DesktopUpdateManager.checkLatestRelease().onSuccess { info ->
                                    controller.releaseInfo = info
                                    controller.updateStatusMsg = ""
                                }.onFailure { err ->
                                    controller.updateStatusMsg = "Ошибка проверки: ${err.message}"
                                }
                                checkingAppUpdate = false
                            }
                        }
                    ) {
                        Text(if (checkingAppUpdate) "Проверка..." else "Проверить обновления", fontSize = 11.sp)
                    }
                    controller.releaseInfo?.let { rel ->
                        if (rel.releaseNotes.isNotBlank()) {
                            OutlinedButton(onClick = { releaseNotesExpanded = !releaseNotesExpanded }) {
                                Text(if (releaseNotesExpanded) "Скрыть изменения ▴" else "Что нового ▾", fontSize = 11.sp)
                            }
                        }
                        Button(
                            enabled = !controller.updateBusy && rel.downloadUrl != null,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.updateBusy = true
                                    DesktopUpdateManager.downloadAndApplyUpdate(rel) { pct, msg ->
                                        controller.updateProgressPct = pct
                                        controller.updateStatusMsg = msg
                                    }.onFailure { err ->
                                        controller.updateStatusMsg = "Ошибка: ${err.message}"
                                        controller.updateBusy = false
                                    }
                                }
                            }
                        ) {
                            Text(
                                text = if (controller.updateBusy) "Установка ${controller.updateProgressPct}%..."
                                else if (rel.isNewer) "↑ Обновить до v${rel.cleanVersion}"
                                else "Переустановить v${rel.cleanVersion}",
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            if (controller.updateBusy) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { (controller.updateProgressPct / 100f).coerceIn(0f, 1f) },
                        color = palette.primary,
                        trackColor = palette.divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    if (controller.updateStatusMsg.isNotBlank()) {
                        Text(
                            text = controller.updateStatusMsg,
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primary
                        )
                    }
                }
            }
            if (releaseNotesExpanded && controller.releaseInfo != null) {
                HorizontalDivider(color = palette.divider)
                DesktopMarkdownReleaseNotesText(
                    markdown = controller.releaseInfo?.releaseNotes.orEmpty(),
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                )
            }
        }
}

@Composable
private fun DesktopConfigDiffView(
    diff: DesktopConfigDiffResult,
    palette: DesktopPalette,
    maxHeightDp: Int = 360
) {
    val addBg = if (palette.isDark) Color(0xFF14532D).copy(alpha = 0.55f) else Color(0xFFDCFCE7)
    val addFg = if (palette.isDark) Color(0xFF86EFAC) else Color(0xFF166534)
    val delBg = if (palette.isDark) Color(0xFF7F1D1D).copy(alpha = 0.55f) else Color(0xFFFEE2E2)
    val delFg = if (palette.isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(palette.editorBg)
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .verticalScroll(rememberScrollState())
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        if (diff.lines.isEmpty()) {
            Text("Нет текстовых отличий.", fontSize = 11.sp, color = palette.textMuted, modifier = Modifier.padding(6.dp))
        } else {
            diff.lines.forEach { line ->
                val bg = when (line.kind) {
                    '+' -> addBg
                    '-' -> delBg
                    else -> Color.Transparent
                }
                val fg = when (line.kind) {
                    '+' -> addFg
                    '-' -> delFg
                    else -> palette.textMuted
                }
                val prefix = if (line.kind == ' ') "  " else "${line.kind} "
                Text(
                    text = prefix + line.text,
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = fg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bg, RoundedCornerShape(3.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun DesktopSyncConflictDialog(
    conflict: DesktopSyncConflict,
    palette: DesktopPalette,
    onAcceptExternal: () -> Unit,
    onKeepLocal: () -> Unit
) {
    val diff = remember(conflict.localYaml, conflict.externalYaml) {
        computeDesktopConfigDiff(conflict.localYaml, conflict.externalYaml)
    }
    AlertDialog(
        onDismissRequest = {},
        containerColor = palette.surface,
        title = {
            Text(
                text = "Конфликт синхронизации JSON (+${diff.addedCount} / -${diff.removedCount})",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = palette.warning
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Файл синхронизации изменился извне, но есть и несохранённые локальные правки. Зелёным показаны строки из файла, красным — локальные:",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                DesktopConfigDiffView(diff, palette)
            }
        },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onKeepLocal) {
                    Text("Перезаписать локальной версией", fontSize = 11.sp)
                }
                Button(onClick = onAcceptExternal) {
                    Text("Принять из файла", fontSize = 11.sp)
                }
            }
        }
    )
}

@Composable
private fun DesktopSimValidationReportDialog(
    report: DesktopSimValidationReport,
    palette: DesktopPalette,
    onDismiss: () -> Unit,
    onRevalidate: () -> Unit,
    onExitSimulation: () -> Unit
) {
    val scroll = rememberScrollState()
    var filterLevel by remember { mutableStateOf("ALL") } // ALL | ERROR | WARN | INFO
    val filteredDiags = remember(report.diagnostics, filterLevel) {
        if (filterLevel == "ALL") report.diagnostics else report.diagnostics.filter { it.level == filterLevel }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "🧪 Отчёт симуляции обезличенного JSON",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (report.errorCount > 0) palette.danger else palette.primary
                )
                Text(
                    text = "Источник: ${report.sourceName} · ${report.summaryLine}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.textSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .widthIn(min = 520.dp, max = 760.dp)
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val infoCount = report.diagnostics.count { it.level == "INFO" }
                    listOf(
                        "ALL" to "Все (${report.diagnostics.size})",
                        "ERROR" to "Ошибки (${report.errorCount})",
                        "WARN" to "Предупр. (${report.warnCount})",
                        "INFO" to "Инфо ($infoCount)"
                    ).forEach { (lvl, lbl) ->
                        val active = filterLevel == lvl
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { filterLevel = lvl }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) palette.primaryContent else palette.textPrimary
                            )
                        }
                    }
                    if (report.isAnonymizedDetected) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.success.copy(alpha = 0.14f))
                                .border(1.dp, palette.success.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "✓ Обезличенные поля валидны (${report.anonymizedFieldsAccepted})",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.success
                            )
                        }
                    }
                }
                Text(
                    text = "Реальные файлы на диске и рабочий VPN не изменены. Обезличенные серверы, порты и ключи (A/a/0, 0000, Proxy1…) считаются валидными; ниже показаны реальные ошибки в структуре и необезличенных полях.",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .verticalScroll(scroll)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (filteredDiags.isEmpty()) {
                        Text(
                            text = if (report.errorCount == 0 && filterLevel == "ERROR") {
                                "✓ Реальных структурных ошибок в необезличенных данных не найдено!"
                            } else {
                                "Нет записей для выбранного фильтра."
                            },
                            fontSize = 11.sp,
                            color = palette.success,
                            modifier = Modifier.padding(4.dp)
                        )
                    } else {
                        filteredDiags.forEach { d ->
                            val accent = when (d.level) {
                                "ERROR" -> palette.danger
                                "WARN" -> palette.warning
                                else -> palette.primary
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(accent.copy(alpha = 0.09f), RoundedCornerShape(6.dp))
                                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "[${d.level}]",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                    Text(
                                        text = d.category,
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary
                                    )
                                }
                                Text(
                                    text = d.message,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                if (d.detail.isNotBlank()) {
                                    Text(
                                        text = d.detail,
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onExitSimulation) {
                Text("✕ Выйти из симуляции", fontSize = 11.sp, color = palette.danger)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onRevalidate) {
                    Text("↻ Перепроверить", fontSize = 11.sp)
                }
                Button(onClick = onDismiss) {
                    Text("Смотреть в интерфейсе", fontSize = 11.sp)
                }
            }
        }
    )
}

@Composable
private fun DesktopSimPasteJsonDialog(
    palette: DesktopPalette,
    onDismiss: () -> Unit,
    onRunSimulation: (String) -> String?
) {
    var jsonText by remember { mutableStateOf("") }
    var parseErr by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text(
                text = "🧪 Вставить обезличенный JSON в симуляцию",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = palette.primary
            )
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 500.dp, max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Вставьте содержимое экспортированного (или обезличенного) JSON-бэкапа. Программа откроет его в изолированной песочнице в памяти без изменения ваших файлов и настроек.",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = {
                        jsonText = it
                        parseErr = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    placeholder = {
                        Text(
                            "{ \"schemaVersion\": 2, \"configYaml\": \"...\" }",
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont
                        )
                    },
                    textStyle = TextStyle(fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary)
                )
                if (!parseErr.isNullOrBlank()) {
                    Text(
                        text = "⚠ $parseErr",
                        fontSize = 11.sp,
                        color = palette.danger
                    )
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Отмена", fontSize = 11.sp)
            }
        },
        confirmButton = {
            Button(
                enabled = jsonText.isNotBlank(),
                onClick = {
                    val err = onRunSimulation(jsonText)
                    if (!err.isNullOrBlank()) {
                        parseErr = err
                    }
                }
            ) {
                Text("🧪 Запустить симуляцию", fontSize = 11.sp)
            }
        }
    )
}

@Composable
private fun DesktopRestartNeededBanner(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    if (!controller.running || !controller.configNeedsRestart) return
    val scope = rememberCoroutineScope()
    var showDiffDialog by remember { mutableStateOf(false) }
    val diff = remember(controller.configYaml, controller.settings, controller.appliedConfigYaml, controller.appliedSettings) {
        controller.computePendingRestartDiff()
    }
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.warning.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .border(1.dp, palette.warning, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "⚠ В конфиг внесены изменения" + if (diff.addedCount + diff.removedCount > 0) " (+${diff.addedCount} / -${diff.removedCount})" else "",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
        OutlinedButton(
            onClick = { showDiffDialog = true },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text("± Изменения", fontSize = 11.sp, color = palette.primary)
        }
        OutlinedButton(
            enabled = !controller.restarting,
            onClick = { controller.revertPendingChanges() },
            border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.65f)),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text("↺ Отменить", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.danger)
        }
        Button(
            enabled = !controller.restarting,
            onClick = { scope.launch(Dispatchers.IO) { controller.restartAll() } },
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.warning,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text(
                text = if (controller.restarting) "Перезапуск..." else "↻ Перезапустить",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }

    if (showDiffDialog) {
        AlertDialog(
            onDismissRequest = { showDiffDialog = false },
            containerColor = palette.surface,
            title = {
                Text(
                    text = "Неприменённые изменения (+${diff.addedCount} / -${diff.removedCount})",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            },
            text = { DesktopConfigDiffView(diff, palette) },
            confirmButton = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showDiffDialog = false }) { Text("Закрыть") }
                    OutlinedButton(onClick = {
                        showDiffDialog = false
                        controller.revertPendingChanges()
                    }) { Text("↺ Отменить", color = palette.danger) }
                    Button(onClick = {
                        showDiffDialog = false
                        scope.launch(Dispatchers.IO) { controller.restartAll() }
                    }) { Text("↻ Перезапустить") }
                }
            }
        )
    }
}

@Composable
private fun DesktopProcessesTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val isCompact = LocalCompactMode.current
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var sortMode by remember { mutableIntStateOf(2) } // 0: А→Я, 1: Я→А, 2: ★ А→Я, 3: ★ Я→А
    var onlyWithRules by remember { mutableStateOf(false) }
    var processes by remember { mutableStateOf<List<RunningProcessItem>>(emptyList()) }
    var editingProc by remember { mutableStateOf<String?>(null) }
    val rulesMap = remember(controller.configYaml) { DesktopYamlHelper.extractProcessRules(controller.configYaml) }

    LaunchedEffect(Unit) {
        processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() }
    }

    val mergedProcesses = remember(processes, rulesMap) {
        val byName = linkedMapOf<String, RunningProcessItem>()
        processes.forEach { byName[it.processName] = it }
        rulesMap.keys.forEach { procName ->
            if (!byName.containsKey(procName)) {
                byName[procName] = RunningProcessItem(procName, "Правило из config.yaml (процесс сейчас не запущен)", 0)
            }
        }
        byName.values.toList()
    }

    val filtered = remember(mergedProcesses, search, sortMode, onlyWithRules, rulesMap) {
        val base = mergedProcesses.filter { item ->
            (!onlyWithRules || rulesMap.containsKey(item.processName)) &&
                (search.isBlank() || item.processName.contains(search, ignoreCase = true) || item.fullPath.contains(search, ignoreCase = true))
        }
        when (sortMode) {
            0 -> base.sortedBy { it.processName.lowercase() }
            1 -> base.sortedByDescending { it.processName.lowercase() }
            2 -> base.sortedWith(compareByDescending<RunningProcessItem> { rulesMap.containsKey(it.processName) }.thenBy { it.processName.lowercase() })
            else -> base.sortedWith(compareByDescending<RunningProcessItem> { rulesMap.containsKey(it.processName) }.thenByDescending { it.processName.lowercase() })
        }
    }

    val sortLabels = listOf(0 to "А→Я", 1 to "Я→А", 2 to "★ А→Я", 3 to "★ Я→А")

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val inlineSearchRow = !isCompact && maxWidth >= 900.dp
        if (!inlineSearchRow) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = {
                        Text(
                            if (isCompact) "Поиск процесса (chrome, Telegram...)"
                            else "Поиск процесса (chrome.exe, Telegram.exe, Discord.exe, firefox...)",
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sortLabels.forEach { (idx, lbl) ->
                        val active = sortMode == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.surface)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { sortMode = idx }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, maxLines = 1, softWrap = false, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (onlyWithRules) palette.primary else palette.surface)
                            .border(1.dp, if (onlyWithRules) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { onlyWithRules = !onlyWithRules }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            if (isCompact) "С маршрутом (${rulesMap.size})" else "Только с маршрутом (${rulesMap.size})",
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            color = if (onlyWithRules) palette.primaryContent else palette.textPrimary
                        )
                    }
                    OutlinedButton(onClick = {
                        scope.launch { processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() } }
                    }) { Text("Обновить", fontSize = 11.sp, maxLines = 1, softWrap = false) }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = {
                        Text(
                            "Поиск процесса (chrome.exe, Telegram.exe, Discord.exe, firefox...)",
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                sortLabels.forEach { (idx, lbl) ->
                    val active = sortMode == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.surface)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { sortMode = idx }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(lbl, fontSize = 11.sp, maxLines = 1, softWrap = false, color = if (active) palette.primaryContent else palette.textPrimary)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (onlyWithRules) palette.primary else palette.surface)
                        .border(1.dp, if (onlyWithRules) palette.primary else palette.border, RoundedCornerShape(6.dp))
                        .clickable { onlyWithRules = !onlyWithRules }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("Только с маршрутом (${rulesMap.size})", fontSize = 11.sp, maxLines = 1, softWrap = false, color = if (onlyWithRules) palette.primaryContent else palette.textPrimary)
                }
                OutlinedButton(onClick = {
                    scope.launch { processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() } }
                }) { Text("Обновить", fontSize = 11.sp, maxLines = 1, softWrap = false) }
            }
        }
    }

        val proxyColors = LocalDesktopProxyColors.current
        val sep = if (controller.settings.multiProxyMode == DesktopMultiProxyMode.PRIORITY) ">" else "→"
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(filtered, key = { it.processName }) { proc ->
                val currentRule = rulesMap[proc.processName]
                val hops = remember(currentRule) {
                    currentRule?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                }
                val primaryHopColor = hops.firstOrNull()?.let { DesktopProxyColorPalette.colorFor(it, proxyColors, palette.isDark) }
                if (isCompact) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(1.dp, primaryHopColor?.copy(alpha = 0.55f) ?: palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(proc.processName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(proc.fullPath, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            hops.forEachIndexed { hIdx, hop ->
                                if (hIdx > 0) {
                                    Text(sep, fontSize = 10.sp, color = palette.textMuted, modifier = Modifier.align(Alignment.CenterVertically))
                                }
                                val hColor = DesktopProxyColorPalette.colorFor(hop, proxyColors, palette.isDark)
                                Text(
                                    text = hop,
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    fontWeight = FontWeight.SemiBold,
                                    color = hColor,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(hColor.copy(alpha = 0.14f))
                                        .border(1.dp, hColor.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                                        .clickable { editingProc = proc.processName }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            OutlinedButton(onClick = { editingProc = proc.processName }) {
                                Text(if (currentRule != null) "Изменить ▾" else "Прокси / Цепочка ▾", fontSize = 11.sp)
                            }
                            if (currentRule != null) {
                                TextButton(onClick = {
                                    val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc.processName, "")
                                    controller.saveConfigYaml(updated, "Сброшен маршрут ${proc.processName}")
                                    scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                }) {
                                    Text("✕ Сбросить", fontSize = 11.sp, color = palette.danger)
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(1.dp, primaryHopColor?.copy(alpha = 0.55f) ?: palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Пропорциональное распределение ширины: название программы (44%) и цепочка/кнопки (56%) с аккуратными переносами
                        Column(modifier = Modifier.weight(0.44f)) {
                            Text(
                                text = proc.processName,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = proc.fullPath,
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FlowRow(
                            modifier = Modifier.weight(0.56f),
                            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            hops.forEachIndexed { hIdx, hop ->
                                if (hIdx > 0) {
                                    Text(sep, fontSize = 10.sp, color = palette.textMuted, modifier = Modifier.align(Alignment.CenterVertically))
                                }
                                val hColor = DesktopProxyColorPalette.colorFor(hop, proxyColors, palette.isDark)
                                Text(
                                    text = hop,
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    fontWeight = FontWeight.SemiBold,
                                    color = hColor,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(hColor.copy(alpha = 0.14f))
                                        .border(1.dp, hColor.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                                        .clickable { editingProc = proc.processName }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            if (currentRule != null) {
                                TextButton(
                                    onClick = {
                                        val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc.processName, "")
                                        controller.saveConfigYaml(updated, "Сброшен маршрут ${proc.processName}")
                                        scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text("✕", fontSize = 11.sp, color = palette.danger)
                                }
                            }
                            OutlinedButton(
                                onClick = { editingProc = proc.processName },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(if (currentRule != null) "Изменить ▾" else "Прокси / Цепочка ▾", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    editingProc?.let { procName ->
        val existingHops = rulesMap[procName]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        DesktopProxyChainDialog(
            title = "Цепочка для $procName",
            candidates = targetCandidates,
            initialHops = existingHops,
            palette = palette,
            onDismiss = { editingProc = null },
            onConfirm = { hops ->
                editingProc = null
                val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, procName, hops.joinToString(","))
                controller.saveConfigYaml(updated, "Маршрут для $procName")
                scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
        )
    }
}

private fun findAllDesktopYamlMatches(text: String, query: String): List<IntRange> {
    if (query.isEmpty() || text.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var idx = text.indexOf(query, ignoreCase = true)
    while (idx >= 0) {
        out.add(idx until (idx + query.length))
        idx = text.indexOf(query, startIndex = idx + query.length.coerceAtLeast(1), ignoreCase = true)
    }
    return out
}

private fun toggleDesktopCommentOnSelection(field: TextFieldValue): TextFieldValue {
    val text = field.text
    val selMin = minOf(field.selection.start, field.selection.end).coerceIn(0, text.length)
    val selMax = maxOf(field.selection.start, field.selection.end).coerceIn(0, text.length)
    val effectiveEnd = if (selMax > selMin && text[selMax - 1] == '\n') selMax - 1 else selMax

    val blockStart = if (selMin == 0) 0 else text.lastIndexOf('\n', selMin - 1) + 1
    val nlAfter = text.indexOf('\n', effectiveEnd)
    val blockEnd = if (nlAfter < 0) text.length else nlAfter

    val originalBlock = text.substring(blockStart, blockEnd)
    val lines = originalBlock.split('\n')
    val transformedLines = lines.map { line ->
        val firstNonWs = line.indexOfFirst { it != ' ' && it != '\t' }
        if (firstNonWs >= 0 && line[firstNonWs] == '#') {
            val removeLen = if (firstNonWs + 1 < line.length && line[firstNonWs + 1] == ' ') 2 else 1
            line.substring(0, firstNonWs) + line.substring(firstNonWs + removeLen)
        } else if (firstNonWs < 0) {
            line + "# "
        } else {
            line.substring(0, firstNonWs) + "# " + line.substring(firstNonWs)
        }
    }

    val replacement = transformedLines.joinToString("\n")
    val newText = text.substring(0, blockStart) + replacement + text.substring(blockEnd)
    val newSelection = if (selMin == selMax && lines.size == 1) {
        val delta = transformedLines[0].length - lines[0].length
        val newCursor = (selMin + delta).coerceIn(blockStart, blockStart + transformedLines[0].length)
        TextRange(newCursor)
    } else {
        TextRange(blockStart, blockStart + replacement.length)
    }
    return TextFieldValue(text = newText, selection = newSelection)
}

@Composable
private fun DesktopYamlCodeBlock(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    fontSizeSp: Int,
    palette: DesktopPalette,
    visualTransformation: VisualTransformation,
    yamlScrollState: ScrollState,
    onTextLayout: (TextLayoutResult) -> Unit,
    onFieldPositioned: (LayoutCoordinates) -> Unit
) {
    val lineCount = remember(value.text) { (value.text.count { it == '\n' } + 1).coerceAtLeast(1) }
    val lineNumbersText = remember(lineCount) { (1..lineCount).joinToString("\n") }
    val lineHeightSp = remember(fontSizeSp) { (fontSizeSp * 1.35f).sp }
    val minHeightDp = remember(fontSizeSp) { (fontSizeSp * 1.35f * 3.5f + 8f).dp }
    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    val blockScope = rememberCoroutineScope()
    var codeViewportWidthDp by remember { mutableStateOf(480.dp) }
    var localLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var isFieldFocused by remember { mutableStateOf(false) }
    var focusScrollGuardJob by remember { mutableStateOf<Job?>(null) }
    var lastPointerDownMs by remember { mutableStateOf(0L) }
    var lastPointerDownScroll by remember { mutableIntStateOf(0) }
    var lastPointerDownOffset by remember { mutableIntStateOf(-1) }
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    fun pinScrollDuringFocusTransition(pinnedScroll: Int, frames: Int = 6) {
        focusScrollGuardJob?.cancel()
        focusScrollGuardJob = blockScope.launch {
            repeat(frames) {
                withFrameNanos { }
                if (yamlScrollState.value != pinnedScroll) {
                    yamlScrollState.scrollTo(pinnedScroll)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            focusScrollGuardJob?.cancel()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(palette.editorBg)
            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
    ) {
        // Колонка номеров строк (всегда синхронна по высоте со строками кода)
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 32.dp, minHeight = minHeightDp)
                .background(palette.surface.copy(alpha = 0.65f))
                .drawBehind {
                    drawLine(
                        color = palette.divider,
                        start = Offset(size.width - 0.5f, 0f),
                        end = Offset(size.width - 0.5f, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(horizontal = 5.dp, vertical = 4.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            Text(
                text = lineNumbersText,
                style = TextStyle(
                    fontFamily = DesktopMonoFont,
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp,
                    color = palette.textMuted,
                    textAlign = TextAlign.End
                )
            )
        }
        // Поле кода на полную высоту блока (без внутреннего вертикального скролла — единый скролл окна!)
        Box(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { sz ->
                    val w = with(density) { sz.width.toDp() }
                    if (w > 40.dp) codeViewportWidthDp = w
                }
                .horizontalScroll(hScroll)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = TextStyle(
                    fontFamily = DesktopMonoFont,
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp,
                    color = palette.textPrimary
                ),
                visualTransformation = visualTransformation,
                cursorBrush = SolidColor(palette.primary),
                onTextLayout = { layout ->
                    localLayout = layout
                    onTextLayout(layout)
                },
                modifier = Modifier
                    .defaultMinSize(minWidth = (codeViewportWidthDp - 12.dp).coerceAtLeast(200.dp), minHeight = (minHeightDp - 8.dp).coerceAtLeast(48.dp))
                    .onFocusChanged { st ->
                        val wasFocused = isFieldFocused
                        isFieldFocused = st.isFocused
                        if (st.isFocused && !wasFocused) {
                            val now = System.currentTimeMillis()
                            if (now - lastPointerDownMs < 450L) {
                                val targetOffset = lastPointerDownOffset
                                if (targetOffset >= 0) {
                                    val cur = latestValue
                                    val clamped = targetOffset.coerceIn(0, cur.text.length)
                                    if (cur.selection.start != clamped || cur.selection.end != clamped) {
                                        latestOnValueChange(cur.copy(selection = TextRange(clamped)))
                                    }
                                }
                                pinScrollDuringFocusTransition(lastPointerDownScroll, frames = 6)
                            } else {
                                // Если Compose сам восстановил фокус после смены вкладки/настроек — не прыгаем скроллом
                                pinScrollDuringFocusTransition(yamlScrollState.value, frames = 5)
                            }
                        }
                        onFocusChanged(st.isFocused)
                    }
                    // При клике по полю после возврата со вкладки, смены настроек просмотра или скролла:
                    // 1) выставляем курсор в точку клика на фазе Initial,
                    // 2) блокируем отложенный bringIntoView от CoreTextField к старому курсору на время фокусировки,
                    // 3) немедленно снимаем блокировку при прокрутке колесом или перетаскивании выделения.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            var pressStartY = 0f
                            var isPressed = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                when (event.type) {
                                    PointerEventType.Scroll -> {
                                        focusScrollGuardJob?.cancel()
                                    }
                                    PointerEventType.Press -> {
                                        val down = event.changes.firstOrNull { it.pressed }
                                        if (down != null) {
                                            isPressed = true
                                            pressStartY = down.position.y
                                            val pinnedScroll = yamlScrollState.value
                                            lastPointerDownMs = System.currentTimeMillis()
                                            lastPointerDownScroll = pinnedScroll
                                            val layout = localLayout
                                            val cur = latestValue
                                            val clickedOffset = layout?.getOffsetForPosition(down.position)?.coerceIn(0, cur.text.length)
                                            lastPointerDownOffset = clickedOffset ?: -1
                                            if (!isFieldFocused) {
                                                if (clickedOffset != null && (cur.selection.start != clickedOffset || cur.selection.end != clickedOffset)) {
                                                    latestOnValueChange(cur.copy(selection = TextRange(clickedOffset)))
                                                }
                                                pinScrollDuringFocusTransition(pinnedScroll, frames = 6)
                                            } else if (layout != null && clickedOffset != null) {
                                                val curLine = layout.getLineForOffset(cur.selection.start.coerceIn(0, cur.text.length))
                                                val clickLine = layout.getLineForOffset(clickedOffset)
                                                if (abs(curLine - clickLine) > 4) {
                                                    pinScrollDuringFocusTransition(pinnedScroll, frames = 3)
                                                }
                                            }
                                        }
                                    }
                                    PointerEventType.Move -> {
                                        if (isPressed) {
                                            val pos = event.changes.firstOrNull()?.position
                                            if (pos != null && abs(pos.y - pressStartY) > 12f) {
                                                focusScrollGuardJob?.cancel()
                                            }
                                        }
                                    }
                                    PointerEventType.Release -> {
                                        isPressed = false
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                    .onGloballyPositioned(onFieldPositioned)
            )
        }
    }
}

@Composable
private fun DesktopYamlTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>,
    yamlScrollState: ScrollState,
    yamlState: DesktopYamlUiState
) {
    val isCompact = LocalCompactMode.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val s = controller.settings

    val splitBlocks = s.yamlSplitBlocks
    val expand1 = s.yamlExpanded0
    val expand2 = s.yamlExpanded1
    val expand3 = s.yamlExpanded2
    val searchExpandedOnly = s.yamlSearchExpandedOnly
    val fontSizeSp = s.yamlFontSizeSp

    val findQuery = yamlState.findFieldValue.text
    val findFocusRequester = remember { FocusRequester() }
    var findFocusSeq by remember { mutableIntStateOf(0) }
    var showChainInsert by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showSaveNamedDialog by remember { mutableStateOf(false) }
    var namedSnapshotInput by remember { mutableStateOf("") }
    var yamlFeedbackMsg by remember { mutableStateOf("") }

    var viewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var viewportHeightPx by remember { mutableStateOf(420f) }
    val blockFieldCoords = remember { Array<LayoutCoordinates?>(3) { null } }
    val blockLayouts = remember { Array<TextLayoutResult?>(3) { null } }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun adjustYamlFontSize(delta: Int, clearEditorFocus: Boolean = false) {
        if (clearEditorFocus) {
            focusManager.clearFocus(force = true)
            yamlState.focusedSection = -1
        }
        val cur = controller.settings
        val nextSize = (cur.yamlFontSizeSp + delta).coerceIn(9, 20)
        if (nextSize != cur.yamlFontSizeSp) {
            controller.updateSettings(cur.copy(yamlFontSizeSp = nextSize), writeSync = false)
        }
    }

    fun toggleSplitMode(nextSplit: Boolean) {
        if (nextSplit == splitBlocks) return
        focusManager.clearFocus(force = true)
        if (nextSplit) {
            val sp = DesktopYamlHelper.splitYamlInto3Parts(yamlState.unifiedField.text)
            yamlState.field1 = TextFieldValue(sp.first)
            yamlState.field2 = TextFieldValue(sp.second)
            yamlState.field3 = TextFieldValue(sp.third)
        } else {
            val nextUnified = if (yamlState.hasRealChanges(controller.configYaml, isSplitMode = true)) {
                DesktopYamlHelper.mergeYaml3Parts(yamlState.part1, yamlState.part2, yamlState.part3)
            } else {
                DesktopYamlHelper.normalizeYaml(controller.configYaml)
            }
            yamlState.unifiedField = TextFieldValue(nextUnified)
        }
        yamlState.focusedSection = -1
        yamlState.activeMatchIndex = 0
        controller.updateSettings(s.copy(yamlSplitBlocks = nextSplit), writeSync = false)
    }

    fun setSectionExpanded(secIdx: Int, expanded: Boolean) {
        focusManager.clearFocus(force = true)
        yamlState.focusedSection = -1
        val cur = controller.settings
        val next = when (secIdx) {
            0 -> cur.copy(yamlExpanded0 = expanded)
            1 -> cur.copy(yamlExpanded1 = expanded)
            else -> cur.copy(yamlExpanded2 = expanded)
        }
        if (next != cur) controller.updateSettings(next, writeSync = false)
    }

    fun isSectionExpanded(secIdx: Int): Boolean = when (secIdx) {
        0 -> controller.settings.yamlExpanded0
        1 -> controller.settings.yamlExpanded1
        else -> controller.settings.yamlExpanded2
    }

    fun isSectionSearchable(secIdx: Int, expOnly: Boolean = controller.settings.yamlSearchExpandedOnly): Boolean =
        if (!splitBlocks) secIdx == 0 else (!expOnly || isSectionExpanded(secIdx))

    fun computeMatches(q: String, expOnly: Boolean = searchExpandedOnly, e0: Boolean = expand1, e1: Boolean = expand2, e2: Boolean = expand3): List<DesktopYamlMatch> {
        if (q.isEmpty()) return emptyList()
        if (!splitBlocks) {
            return findAllDesktopYamlMatches(yamlState.unifiedText, q).map { DesktopYamlMatch(0, it) }
        }
        return buildList {
            if (!expOnly || e0) findAllDesktopYamlMatches(yamlState.part1, q).forEach { add(DesktopYamlMatch(0, it)) }
            if (!expOnly || e1) findAllDesktopYamlMatches(yamlState.part2, q).forEach { add(DesktopYamlMatch(1, it)) }
            if (!expOnly || e2) findAllDesktopYamlMatches(yamlState.part3, q).forEach { add(DesktopYamlMatch(2, it)) }
        }
    }

    val globalMatches = remember(
        splitBlocks,
        yamlState.part1,
        yamlState.part2,
        yamlState.part3,
        yamlState.unifiedText,
        findQuery,
        searchExpandedOnly,
        expand1,
        expand2,
        expand3
    ) {
        computeMatches(findQuery, searchExpandedOnly, expand1, expand2, expand3)
    }

    val safeMatchIndex = if (globalMatches.isEmpty()) 0 else yamlState.activeMatchIndex.coerceIn(0, globalMatches.lastIndex)
    val activeMatch = if (yamlState.showSearchBar) globalMatches.getOrNull(safeMatchIndex) else null

    suspend fun scrollToOffsetInSection(section: Int, charOffset: Int) {
        if (splitBlocks && !isSectionExpanded(section)) {
            setSectionExpanded(section, true)
        }
        for (attempt in 0 until 16) {
            delay(25)
            val vp = viewportCoords ?: continue
            val fc = blockFieldCoords[section] ?: continue
            if (!vp.isAttached || !fc.isAttached) continue
            val layout = blockLayouts[section] ?: continue
            val text = if (!splitBlocks) {
                yamlState.unifiedText
            } else {
                when (section) {
                    0 -> yamlState.part1
                    1 -> yamlState.part2
                    else -> yamlState.part3
                }
            }
            val fieldTopInViewport = vp.localPositionOf(fc, Offset.Zero).y
            val desiredYInViewport = (viewportHeightPx * 0.30f).coerceAtLeast(24f)
            if (text.isEmpty()) {
                val target = (yamlScrollState.value + (fieldTopInViewport - desiredYInViewport))
                    .toInt().coerceIn(0, yamlScrollState.maxValue)
                yamlScrollState.animateScrollTo(target)
                return
            }
            if (layout.layoutInput.text.length < text.length) continue
            val safePos = charOffset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
            val line = layout.getLineForOffset(safePos)
            val lineTop = layout.getLineTop(line)
            val matchYInViewport = fieldTopInViewport + lineTop
            val delta = matchYInViewport - desiredYInViewport
            val target = (yamlScrollState.value + delta).toInt().coerceIn(0, yamlScrollState.maxValue)
            yamlScrollState.animateScrollTo(target)
            return
        }
    }

    fun scrollToMatch(match: DesktopYamlMatch) {
        // Заодно сдвигаем курсор неактивного блока к найденному совпадению, чтобы исключить откат скролла при фокусе
        if (!splitBlocks) {
            if (yamlState.focusedSection != 0) {
                yamlState.unifiedField = yamlState.unifiedField.copy(
                    selection = TextRange(match.range.first.coerceIn(0, yamlState.unifiedField.text.length))
                )
            }
        } else if (yamlState.focusedSection != match.section) {
            when (match.section) {
                0 -> yamlState.field1 = yamlState.field1.copy(selection = TextRange(match.range.first.coerceIn(0, yamlState.field1.text.length)))
                1 -> yamlState.field2 = yamlState.field2.copy(selection = TextRange(match.range.first.coerceIn(0, yamlState.field2.text.length)))
                else -> yamlState.field3 = yamlState.field3.copy(selection = TextRange(match.range.first.coerceIn(0, yamlState.field3.text.length)))
            }
        }
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            scrollToOffsetInSection(if (splitBlocks) match.section else 0, match.range.first)
        }
    }

    fun navigateMatch(delta: Int) {
        if (globalMatches.isEmpty()) return
        val nextIdx = ((safeMatchIndex + delta) % globalMatches.size + globalMatches.size) % globalMatches.size
        yamlState.activeMatchIndex = nextIdx
        scrollToMatch(globalMatches[nextIdx])
    }

    fun openSearchBarAndSelectAll() {
        yamlState.showSearchBar = true
        findFocusSeq++
        if (findQuery.isNotEmpty() && globalMatches.isNotEmpty()) {
            scrollToMatch(globalMatches[safeMatchIndex])
        }
    }

    fun closeSearchBar() {
        yamlState.showSearchBar = false
        focusManager.clearFocus(force = true)
    }

    // При открытии панели поиска или повторном Ctrl+F / Ctrl+H сразу ставим фокус
    // в поле поиска и выделяем весь предыдущий запрос (не очищая его автоматически).
    LaunchedEffect(yamlState.showSearchBar, findFocusSeq) {
        if (yamlState.showSearchBar && findFocusSeq > 0) {
            val textAtOpen = yamlState.findFieldValue.text
            withFrameNanos { }
            if (yamlState.findFieldValue.text == textAtOpen) {
                yamlState.findFieldValue = yamlState.findFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            runCatching { findFocusRequester.requestFocus() }
            withFrameNanos { }
            if (yamlState.findFieldValue.text == textAtOpen) {
                yamlState.findFieldValue = yamlState.findFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            runCatching { findFocusRequester.requestFocus() }
        }
    }

    fun pushUndo(snap: DesktopYamlUndoSnapshot = yamlState.snapshot(splitBlocks)) {
        val last = yamlState.undoStack.lastOrNull()
        val same = if (splitBlocks) {
            last != null && last.isSplitMode && last.f1.text == snap.f1.text && last.f2.text == snap.f2.text && last.f3.text == snap.f3.text
        } else {
            last != null && !last.isSplitMode && last.unified.text == snap.unified.text
        }
        if (same) {
            yamlState.undoStack = yamlState.undoStack.dropLast(1) + snap
            return
        }
        yamlState.undoStack = (yamlState.undoStack + snap).takeLast(50)
        yamlState.redoStack = emptyList()
    }

    fun applyUndoSnapshot(snap: DesktopYamlUndoSnapshot) {
        if (snap.isSplitMode == splitBlocks) {
            yamlState.field1 = snap.f1
            yamlState.field2 = snap.f2
            yamlState.field3 = snap.f3
            yamlState.unifiedField = snap.unified
            if (snap.focusedSection in 0..2) {
                yamlState.focusedSection = snap.focusedSection
            }
        } else if (splitBlocks) {
            val sp = DesktopYamlHelper.splitYamlInto3Parts(snap.unified.text)
            yamlState.field1 = TextFieldValue(sp.first)
            yamlState.field2 = TextFieldValue(sp.second)
            yamlState.field3 = TextFieldValue(sp.third)
            yamlState.unifiedField = snap.unified
        } else {
            yamlState.field1 = snap.f1
            yamlState.field2 = snap.f2
            yamlState.field3 = snap.f3
            yamlState.unifiedField = TextFieldValue(DesktopYamlHelper.mergeYaml3Parts(snap.f1.text, snap.f2.text, snap.f3.text))
        }
    }

    val performUndo = {
        if (yamlState.undoStack.isNotEmpty()) {
            val last = yamlState.undoStack.last()
            yamlState.redoStack = (yamlState.redoStack + yamlState.snapshot(splitBlocks)).takeLast(50)
            yamlState.undoStack = yamlState.undoStack.dropLast(1)
            applyUndoSnapshot(last)
        }
    }

    val performRedo = {
        if (yamlState.redoStack.isNotEmpty()) {
            val last = yamlState.redoStack.last()
            yamlState.undoStack = (yamlState.undoStack + yamlState.snapshot(splitBlocks)).takeLast(50)
            yamlState.redoStack = yamlState.redoStack.dropLast(1)
            applyUndoSnapshot(last)
        }
    }

    var showValidationIssues by remember { mutableStateOf(false) }
    var showSaveErrorConfirm by remember { mutableStateOf(false) }
    val currentFullYaml = remember(splitBlocks, yamlState.part1, yamlState.part2, yamlState.part3, yamlState.unifiedText) {
        yamlState.composeFullYaml(splitBlocks)
    }
    var yamlValidationIssues by remember { mutableStateOf<List<DesktopYamlValidationIssue>>(emptyList()) }
    LaunchedEffect(currentFullYaml) {
        delay(220)
        yamlValidationIssues = DesktopYamlHelper.validateYaml(currentFullYaml)
        if (yamlValidationIssues.isEmpty()) showValidationIssues = false
    }
    val yamlErrorCount = remember(yamlValidationIssues) {
        yamlValidationIssues.count { it.severity == DesktopYamlIssueSeverity.ERROR }
    }
    val yamlWarnCount = remember(yamlValidationIssues) {
        yamlValidationIssues.count { it.severity == DesktopYamlIssueSeverity.WARNING }
    }

    fun jumpToYamlLine(oneBasedLine: Int) {
        val targetLineIdx = (oneBasedLine - 1).coerceAtLeast(0)
        fun offsetForLine(text: String, lineIdx: Int): Int {
            var cur = 0
            var idx = 0
            while (idx < lineIdx && cur < text.length) {
                val nl = text.indexOf('\n', cur)
                if (nl < 0) return text.length
                cur = nl + 1
                idx++
            }
            return cur.coerceIn(0, text.length)
        }
        if (!splitBlocks) {
            val off = offsetForLine(yamlState.unifiedText, targetLineIdx)
            yamlState.unifiedField = yamlState.unifiedField.copy(selection = TextRange(off))
            activeScrollJob?.cancel()
            activeScrollJob = scope.launch { scrollToOffsetInSection(0, off) }
        } else {
            val parts = listOf(yamlState.part1, yamlState.part2, yamlState.part3)
            var remaining = targetLineIdx
            var targetSec = 2
            var localLine = 0
            for (sec in 0..2) {
                val linesInSec = if (parts[sec].isEmpty()) 0 else parts[sec].count { it == '\n' } + 1
                if (remaining < linesInSec || sec == 2) {
                    targetSec = sec
                    localLine = remaining.coerceAtLeast(0)
                    break
                }
                remaining -= linesInSec
            }
            val off = offsetForLine(parts[targetSec], localLine)
            when (targetSec) {
                0 -> yamlState.field1 = yamlState.field1.copy(selection = TextRange(off))
                1 -> yamlState.field2 = yamlState.field2.copy(selection = TextRange(off))
                else -> yamlState.field3 = yamlState.field3.copy(selection = TextRange(off))
            }
            activeScrollJob?.cancel()
            activeScrollJob = scope.launch { scrollToOffsetInSection(targetSec, off) }
        }
    }

    val executeSaveYaml = {
        val merged = yamlState.composeFullYaml(splitBlocks)
        if (!splitBlocks) {
            val sp = DesktopYamlHelper.splitYamlInto3Parts(merged)
            yamlState.field1 = TextFieldValue(sp.first)
            yamlState.field2 = TextFieldValue(sp.second)
            yamlState.field3 = TextFieldValue(sp.third)
        } else {
            yamlState.unifiedField = TextFieldValue(merged)
        }
        yamlState.markSaved(merged)
        val saved = controller.saveConfigYaml(merged, "Ручное сохранение YAML")
        yamlFeedbackMsg = when {
            !saved -> "Изменений нет — сохранять нечего"
            controller.running && !controller.configNeedsRestart -> "Сохранено и применено на горячую"
            controller.running -> "Сохранено — требуется перезапуск (изменены базовые настройки ядра)"
            else -> "Сохранено в config.yaml"
        }
    }

    val performSaveYaml = {
        if (!yamlState.hasRealChanges(controller.configYaml, splitBlocks)) {
            yamlFeedbackMsg = "Изменений нет — сохранять нечего"
        } else {
            val freshIssues = DesktopYamlHelper.validateYaml(yamlState.composeFullYaml(splitBlocks))
            yamlValidationIssues = freshIssues
            if (freshIssues.any { it.severity == DesktopYamlIssueSeverity.ERROR }) {
                showValidationIssues = true
                showSaveErrorConfirm = true
            } else {
                executeSaveYaml()
            }
        }
    }

    fun replaceCurrentMatch() {
        val m = activeMatch ?: return
        val src = if (!splitBlocks) {
            yamlState.unifiedText
        } else {
            when (m.section) {
                0 -> yamlState.part1
                1 -> yamlState.part2
                else -> yamlState.part3
            }
        }
        val start = m.range.first
        val endExclusive = m.range.last + 1
        if (start < 0 || endExclusive > src.length) return
        pushUndo()
        val replaced = src.substring(0, start) + yamlState.replaceQuery + src.substring(endExclusive)
        val cursorAfter = start + yamlState.replaceQuery.length
        if (!splitBlocks) {
            yamlState.unifiedField = TextFieldValue(replaced, TextRange(cursorAfter))
        } else {
            when (m.section) {
                0 -> yamlState.field1 = TextFieldValue(replaced, TextRange(cursorAfter))
                1 -> yamlState.field2 = TextFieldValue(replaced, TextRange(cursorAfter))
                else -> yamlState.field3 = TextFieldValue(replaced, TextRange(cursorAfter))
            }
        }
        val afterMatches = computeMatches(findQuery)
        if (afterMatches.isNotEmpty()) {
            val nextIdx = afterMatches.indexOfFirst { nm ->
                nm.section > m.section || (nm.section == m.section && nm.range.first >= cursorAfter)
            }.let { if (it >= 0) it else 0 }
            yamlState.activeMatchIndex = nextIdx
            scrollToMatch(afterMatches[nextIdx])
        } else {
            yamlState.activeMatchIndex = 0
        }
        yamlFeedbackMsg = "Заменено текущее совпадение (осталось: ${afterMatches.size})"
    }

    fun replaceAllMatches() {
        if (findQuery.isEmpty() || globalMatches.isEmpty()) return
        val totalReplaced = globalMatches.size
        pushUndo()
        if (!splitBlocks) {
            yamlState.unifiedText = yamlState.unifiedText.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
        } else {
            if (isSectionSearchable(0)) {
                yamlState.part1 = yamlState.part1.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
            }
            if (isSectionSearchable(1)) {
                yamlState.part2 = yamlState.part2.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
            }
            if (isSectionSearchable(2)) {
                yamlState.part3 = yamlState.part3.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
            }
        }
        yamlState.activeMatchIndex = 0
        yamlFeedbackMsg = "Заменено совпадений: $totalReplaced" + if (splitBlocks && searchExpandedOnly) " (только в развёрнутых блоках)" else ""
    }

    // Инлайн-подсказки правил (серым текстом прямо у курсора, перебор ↑/↓, принятие Tab/→, без выпадающих списков)
    val allTargetSuggestionPool = remember(targetCandidates) {
        (targetCandidates + listOf("DIRECT", "REJECT", "PROXY", "ByeDPI", "TG-WS-Proxy", "PWDTT"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
    }
    val knownTargetSet = remember(allTargetSuggestionPool) { allTargetSuggestionPool.toSet() }

    var ghostSuggestionIdx by remember { mutableIntStateOf(0) }
    var dismissedGhostAnchor by remember { mutableStateOf<String?>(null) }
    var forceGhostAnchor by remember { mutableStateOf<String?>(null) }
    var lastEditedRuleLineStart by remember { mutableIntStateOf(-1) }

    val ghostTargetSection = if (splitBlocks) 2 else 0
    val ghostTargetField = if (splitBlocks) yamlState.field3 else yamlState.unifiedField

    val activeRuleCtx = remember(splitBlocks, yamlState.focusedSection, expand3, ghostTargetField, yamlState.showSearchBar) {
        val allowed = if (splitBlocks) (yamlState.focusedSection == 2 && expand3) else (yamlState.focusedSection == 0)
        if (!allowed || yamlState.showSearchBar || !ghostTargetField.selection.collapsed) {
            null
        } else {
            detectDesktopRuleArgumentContext(ghostTargetField.text, ghostTargetField.selection.start)
        }
    }
    val currentGhostAnchor = activeRuleCtx?.let {
        "${it.lineStart}:${it.argIndex}:${it.currentToken}"
    }
    LaunchedEffect(currentGhostAnchor) {
        ghostSuggestionIdx = 0
    }

    val activeGhostCandidates = remember(activeRuleCtx, allTargetSuggestionPool, dismissedGhostAnchor, forceGhostAnchor, lastEditedRuleLineStart, ghostTargetField.selection.start) {
        val ctx = activeRuleCtx ?: return@remember emptyList<String>()
        val anchor = "${ctx.lineStart}:${ctx.argIndex}:${ctx.currentToken}"
        if (anchor == dismissedGhostAnchor) return@remember emptyList<String>()
        val pool = if (ctx.argIndex == 1) DESKTOP_RULE_TYPE_SUGGESTIONS else allTargetSuggestionPool
        val tok = ctx.currentToken.trim()
        val isForced = anchor == forceGhostAnchor
        val isExactValid = tok.isNotEmpty() && pool.any { it.equals(tok, ignoreCase = true) }
        val wasRecentlyEditedLine = lastEditedRuleLineStart == ctx.lineStart

        // Не перехватываем стрелки ↑/↓ при обычной навигации по уже завершённым строкам правил
        if (isExactValid && !isForced && !wasRecentlyEditedLine) {
            return@remember emptyList<String>()
        }

        val candidates = if (tok.isEmpty()) {
            pool
        } else {
            val prefixMatches = pool.filter { it.startsWith(tok, ignoreCase = true) && !it.equals(tok, ignoreCase = true) }
            val containsMatches = pool.filter {
                !it.startsWith(tok, ignoreCase = true) && it.contains(tok, ignoreCase = true) && !it.equals(tok, ignoreCase = true)
            }
            if (isForced) {
                (prefixMatches + containsMatches + pool.filterNot { it.equals(tok, ignoreCase = true) }).distinct()
            } else {
                (prefixMatches + containsMatches).distinct()
            }
        }
        candidates
    }

    val selectedGhostCandidate = activeGhostCandidates.getOrNull(
        if (activeGhostCandidates.isEmpty()) 0 else ((ghostSuggestionIdx % activeGhostCandidates.size) + activeGhostCandidates.size) % activeGhostCandidates.size
    )
    val computedGhostText = remember(activeRuleCtx, selectedGhostCandidate) {
        val ctx = activeRuleCtx ?: return@remember ""
        val cand = selectedGhostCandidate ?: return@remember ""
        val tok = ctx.currentToken
        when {
            tok.isEmpty() -> cand
            cand.startsWith(tok, ignoreCase = true) -> cand.substring(tok.length)
            else -> " → $cand"
        }
    }
    val computedGhostOffset = remember(activeRuleCtx, computedGhostText, ghostTargetField.selection.start) {
        val ctx = activeRuleCtx ?: return@remember null
        if (computedGhostText.isEmpty()) null else ctx.tokenEnd.coerceIn(0, ghostTargetField.text.length)
    }

    fun applyActiveGhostSuggestion(): Boolean {
        val ctx = activeRuleCtx ?: return false
        val cand = selectedGhostCandidate ?: return false
        val src = ghostTargetField.text
        if (ctx.tokenStart !in 0..src.length || ctx.tokenEnd !in ctx.tokenStart..src.length) return false
        pushUndo()
        val nextText = src.substring(0, ctx.tokenStart) + cand + src.substring(ctx.tokenEnd)
        val nextCursor = ctx.tokenStart + cand.length
        if (splitBlocks) {
            yamlState.field3 = TextFieldValue(nextText, TextRange(nextCursor))
        } else {
            yamlState.unifiedField = TextFieldValue(nextText, TextRange(nextCursor))
        }
        dismissedGhostAnchor = "${ctx.lineStart}:${ctx.argIndex}:$cand"
        forceGhostAnchor = null
        lastEditedRuleLineStart = -1
        return true
    }

    val proxyColors = LocalDesktopProxyColors.current
    val vt0 = remember(palette, yamlState.showSearchBar, findQuery, searchExpandedOnly, expand1, activeMatch, knownTargetSet, proxyColors) {
        val enabled = yamlState.showSearchBar && (!searchExpandedOnly || expand1)
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 0) activeMatch.range else null,
            knownTargets = knownTargetSet,
            proxyColors = proxyColors
        )
    }
    val vt1 = remember(palette, yamlState.showSearchBar, findQuery, searchExpandedOnly, expand2, activeMatch, knownTargetSet, proxyColors) {
        val enabled = yamlState.showSearchBar && (!searchExpandedOnly || expand2)
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 1) activeMatch.range else null,
            knownTargets = knownTargetSet,
            proxyColors = proxyColors
        )
    }
    val vt2 = remember(palette, yamlState.showSearchBar, findQuery, searchExpandedOnly, expand3, activeMatch, knownTargetSet, computedGhostOffset, computedGhostText, proxyColors) {
        val enabled = yamlState.showSearchBar && (!searchExpandedOnly || expand3)
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 2) activeMatch.range else null,
            knownTargets = knownTargetSet,
            ghostOffset = if (splitBlocks) computedGhostOffset else null,
            ghostText = if (splitBlocks) computedGhostText else "",
            proxyColors = proxyColors
        )
    }
    val vtUnified = remember(palette, yamlState.showSearchBar, findQuery, activeMatch, knownTargetSet, computedGhostOffset, computedGhostText, proxyColors, splitBlocks) {
        val enabled = yamlState.showSearchBar
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 0) activeMatch.range else null,
            knownTargets = knownTargetSet,
            ghostOffset = if (!splitBlocks) computedGhostOffset else null,
            ghostText = if (!splitBlocks) computedGhostText else "",
            proxyColors = proxyColors
        )
    }

    fun performToggleComment(): Boolean {
        if (!splitBlocks) {
            if (yamlState.focusedSection != 0) return false
            val cur = yamlState.unifiedField
            val toggled = toggleDesktopCommentOnSelection(cur)
            if (toggled.text != cur.text) pushUndo()
            yamlState.unifiedField = toggled
            return true
        }
        val sec = yamlState.focusedSection
        if (sec !in 0..2) return false
        val cur = when (sec) {
            0 -> yamlState.field1
            1 -> yamlState.field2
            else -> yamlState.field3
        }
        val toggled = toggleDesktopCommentOnSelection(cur)
        if (toggled.text != cur.text) {
            pushUndo()
        }
        when (sec) {
            0 -> yamlState.field1 = toggled
            1 -> yamlState.field2 = toggled
            else -> yamlState.field3 = toggled
        }
        return true
    }

    val windowKeyHandler by rememberUpdatedState<(KeyEvent) -> Boolean> { ev ->
        if (ev.type != KeyEventType.KeyDown) return@rememberUpdatedState false
        if (showChainInsert || showHistoryDialog || showSaveNamedDialog || showSaveErrorConfirm) {
            return@rememberUpdatedState false
        }
        val ctrl = ev.isCtrlPressed || ev.isMetaPressed
        val hasGhost = activeGhostCandidates.isNotEmpty() && selectedGhostCandidate != null && yamlState.focusedSection == ghostTargetSection
        val rawKeyCode = (ev.nativeKeyEvent as? AwtKeyEvent)?.keyCode
        val keyChar = ev.utf16CodePoint.takeIf { it > 0 }?.toChar()
        val isCommentShortcut = ctrl && !ev.isAltPressed && (
            ev.key == Key.Slash || ev.key == Key.Period || ev.key == Key.NumPadDivide ||
                rawKeyCode == AwtKeyEvent.VK_SLASH || rawKeyCode == AwtKeyEvent.VK_PERIOD ||
                keyChar == '/' || keyChar == '.'
        )
        val isZoomInShortcut = ctrl && !ev.isAltPressed && (
            ev.key == Key.Plus || ev.key == Key.Equals || ev.key == Key.NumPadAdd ||
                rawKeyCode == AwtKeyEvent.VK_PLUS || rawKeyCode == AwtKeyEvent.VK_EQUALS || rawKeyCode == AwtKeyEvent.VK_ADD ||
                keyChar == '+' || keyChar == '='
        )
        val isZoomOutShortcut = ctrl && !ev.isAltPressed && (
            ev.key == Key.Minus || ev.key == Key.NumPadSubtract ||
                rawKeyCode == AwtKeyEvent.VK_MINUS || rawKeyCode == AwtKeyEvent.VK_SUBTRACT ||
                keyChar == '-' || keyChar == '_'
        )
        when {
            // При наличии инлайн-подсказки в правилах: ↑/↓ пролистывают варианты прямо в тексте, Tab/→ принимают, Esc скрывает.
            // Если подсказок нет — стрелки работают как обычно и перемещают курсор по строкам!
            hasGhost && !ctrl && !ev.isAltPressed && !ev.isShiftPressed && ev.key == Key.DirectionDown -> {
                ghostSuggestionIdx = (ghostSuggestionIdx + 1) % activeGhostCandidates.size
                true
            }
            hasGhost && !ctrl && !ev.isAltPressed && !ev.isShiftPressed && ev.key == Key.DirectionUp -> {
                ghostSuggestionIdx = (ghostSuggestionIdx - 1 + activeGhostCandidates.size) % activeGhostCandidates.size
                true
            }
            hasGhost && !ctrl && !ev.isAltPressed && ev.key == Key.Tab -> {
                applyActiveGhostSuggestion()
            }
            hasGhost && !ctrl && !ev.isAltPressed && !ev.isShiftPressed && ev.key == Key.DirectionRight &&
                activeRuleCtx != null && ghostTargetField.selection.start == activeRuleCtx.tokenEnd -> {
                applyActiveGhostSuggestion()
            }
            hasGhost && ev.key == Key.Escape -> {
                dismissedGhostAnchor = currentGhostAnchor
                forceGhostAnchor = null
                true
            }
            ctrl && ev.key == Key.Spacebar && yamlState.focusedSection == ghostTargetSection && activeRuleCtx != null -> {
                dismissedGhostAnchor = null
                forceGhostAnchor = currentGhostAnchor
                ghostSuggestionIdx = 0
                true
            }
            isZoomInShortcut -> {
                adjustYamlFontSize(1)
                true
            }
            isZoomOutShortcut -> {
                adjustYamlFontSize(-1)
                true
            }
            isCommentShortcut && (if (splitBlocks) yamlState.focusedSection in 0..2 else yamlState.focusedSection == 0) -> {
                performToggleComment()
            }
            ctrl && ev.key == Key.F -> {
                openSearchBarAndSelectAll()
                true
            }
            ctrl && ev.key == Key.H -> {
                openSearchBarAndSelectAll()
                true
            }
            ctrl && ev.key == Key.S -> {
                performSaveYaml()
                true
            }
            ctrl && !ev.isShiftPressed && ev.key == Key.Z -> {
                performUndo()
                true
            }
            ctrl && (ev.key == Key.Y || (ev.isShiftPressed && ev.key == Key.Z)) -> {
                performRedo()
                true
            }
            ev.key == Key.Escape && yamlState.showSearchBar -> {
                closeSearchBar()
                true
            }
            else -> false
        }
    }

    DisposableEffect(Unit) {
        val dispatch: (KeyEvent) -> Boolean = { ev -> windowKeyHandler(ev) }
        DesktopShortcutRegistry.onWindowPreviewKeyEvent = dispatch
        onDispose {
            yamlState.focusedSection = -1
            if (DesktopShortcutRegistry.onWindowPreviewKeyEvent === dispatch) {
                DesktopShortcutRegistry.onWindowPreviewKeyEvent = null
            }
        }
    }

    val isDirty = remember(splitBlocks, yamlState.part1, yamlState.part2, yamlState.part3, yamlState.unifiedText, controller.configYaml) {
        yamlState.hasRealChanges(controller.configYaml, splitBlocks)
    }

    var fontSizeInput by remember(fontSizeSp) { mutableStateOf(fontSizeSp.toString()) }
    var fontFieldFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Верхняя компактная панель инструментов редактора YAML: иконки с подсказками слева, «Версии» отдельно у правого края
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    if (isDirty) "config.yaml ●" else "config.yaml",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDirty) palette.warning else palette.textPrimary,
                    modifier = Modifier.align(Alignment.CenterVertically).padding(end = 2.dp)
                )
                // Компактный переключатель режима: 1·2·3 (3 блока) или ≡ (сплошной YAML)
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TooltipArea(
                        tooltip = {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = palette.surface,
                                shadowElevation = 4.dp,
                                modifier = Modifier.border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            ) {
                                Text(
                                    "Режим 3 блоков (Ядро / Прокси / Правила)",
                                    fontSize = 11.sp,
                                    color = palette.textPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        },
                        delayMillis = 320,
                        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (splitBlocks) palette.primary else Color.Transparent)
                                .clickable { toggleSplitMode(true) }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "1·2·3",
                                fontSize = 11.sp,
                                fontWeight = if (splitBlocks) FontWeight.Bold else FontWeight.Medium,
                                color = if (splitBlocks) palette.primaryContent else palette.textSecondary
                            )
                        }
                    }
                    TooltipArea(
                        tooltip = {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = palette.surface,
                                shadowElevation = 4.dp,
                                modifier = Modifier.border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            ) {
                                Text(
                                    "Сплошной config.yaml",
                                    fontSize = 11.sp,
                                    color = palette.textPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        },
                        delayMillis = 320,
                        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (!splitBlocks) palette.primary else Color.Transparent)
                                .clickable { toggleSplitMode(false) }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "≡",
                                fontSize = 12.sp,
                                fontWeight = if (!splitBlocks) FontWeight.Bold else FontWeight.Medium,
                                color = if (!splitBlocks) palette.primaryContent else palette.textSecondary
                            )
                        }
                    }
                }
                DesktopTooltipIconButton(
                    icon = "↶",
                    tooltip = "Отменить последнее изменение",
                    shortcut = "Ctrl+Z",
                    palette = palette,
                    enabled = yamlState.undoStack.isNotEmpty(),
                    onClick = { performUndo() }
                )
                DesktopTooltipIconButton(
                    icon = "↷",
                    tooltip = "Повторить отменённое изменение",
                    shortcut = "Ctrl+Y",
                    palette = palette,
                    enabled = yamlState.redoStack.isNotEmpty(),
                    onClick = { performRedo() }
                )
                DesktopTooltipIconButton(
                    icon = "🔍",
                    tooltip = "Поиск и замена по config.yaml",
                    shortcut = "Ctrl+F",
                    palette = palette,
                    active = yamlState.showSearchBar,
                    onClick = {
                        if (yamlState.showSearchBar) closeSearchBar() else openSearchBarAndSelectAll()
                    }
                )
                // Поле размера шрифта редактора в виде числа (редактируется вводом цифр или стрелками ↑/↓ в реальном времени)
                TooltipArea(
                    tooltip = {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = palette.surface,
                            shadowElevation = 4.dp,
                            modifier = Modifier.border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        ) {
                            Text(
                                "Размер шрифта (9–20, ввод цифр, ↑/↓ или Ctrl+/Ctrl−)",
                                fontSize = 11.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    },
                    delayMillis = 320,
                    tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.editorBg)
                            .border(
                                1.dp,
                                if (fontFieldFocused) palette.primary else palette.border,
                                RoundedCornerShape(6.dp)
                            )
                            .padding(start = 5.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Aa", fontSize = 10.sp, color = palette.textMuted)
                        BasicTextField(
                            value = fontSizeInput,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(2)
                                fontSizeInput = digits
                                val parsed = digits.toIntOrNull()
                                if (parsed != null && parsed in 9..20 && parsed != controller.settings.yamlFontSizeSp) {
                                    controller.updateSettings(
                                        controller.settings.copy(yamlFontSizeSp = parsed),
                                        writeSync = false
                                    )
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textPrimary
                            ),
                            cursorBrush = SolidColor(palette.primary),
                            modifier = Modifier
                                .width(22.dp)
                                .onFocusChanged { st ->
                                    fontFieldFocused = st.isFocused
                                    if (!st.isFocused) {
                                        val clamped = (fontSizeInput.toIntOrNull() ?: fontSizeSp).coerceIn(9, 20)
                                        fontSizeInput = clamped.toString()
                                        if (clamped != controller.settings.yamlFontSizeSp) {
                                            controller.updateSettings(
                                                controller.settings.copy(yamlFontSizeSp = clamped),
                                                writeSync = false
                                            )
                                        }
                                    }
                                }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        Key.DirectionUp -> {
                                            adjustYamlFontSize(1)
                                            true
                                        }
                                        Key.DirectionDown -> {
                                            adjustYamlFontSize(-1)
                                            true
                                        }
                                        Key.Enter, Key.NumPadEnter -> {
                                            val clamped = (fontSizeInput.toIntOrNull() ?: fontSizeSp).coerceIn(9, 20)
                                            fontSizeInput = clamped.toString()
                                            if (clamped != controller.settings.yamlFontSizeSp) {
                                                controller.updateSettings(
                                                    controller.settings.copy(yamlFontSizeSp = clamped),
                                                    writeSync = false
                                                )
                                            }
                                            focusManager.clearFocus(force = true)
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "▲",
                                fontSize = 7.sp,
                                lineHeight = 8.sp,
                                color = if (fontSizeSp < 20) palette.textSecondary else palette.textMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(2.dp))
                                    .clickable(enabled = fontSizeSp < 20) { adjustYamlFontSize(1, clearEditorFocus = true) }
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                            Text(
                                "▼",
                                fontSize = 7.sp,
                                lineHeight = 8.sp,
                                color = if (fontSizeSp > 9) palette.textSecondary else palette.textMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(2.dp))
                                    .clickable(enabled = fontSizeSp > 9) { adjustYamlFontSize(-1, clearEditorFocus = true) }
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                DesktopTooltipIconButton(
                    icon = "⛓",
                    tooltip = "Вставить цепочку прокси (dialer-proxy)",
                    palette = palette,
                    onClick = { showChainInsert = true }
                )
                DesktopTooltipIconButton(
                    icon = "💾",
                    tooltip = if (isDirty) "Сохранить изменения в config.yaml" else "Изменений нет",
                    shortcut = "Ctrl+S",
                    palette = palette,
                    enabled = isDirty,
                    accent = isDirty,
                    onClick = { performSaveYaml() }
                )
                // Живой индикатор валидации YAML
                val valColor = when {
                    yamlErrorCount > 0 -> palette.danger
                    yamlWarnCount > 0 -> palette.warning
                    else -> palette.success
                }
                val valBg = when {
                    yamlErrorCount > 0 -> palette.dangerSoftBg
                    yamlWarnCount > 0 -> palette.warningSoftBg
                    else -> palette.successSoftBg
                }
                val valLabel = when {
                    yamlErrorCount > 0 && yamlWarnCount > 0 -> "❌ $yamlErrorCount · ⚠ $yamlWarnCount"
                    yamlErrorCount > 0 -> "❌ $yamlErrorCount"
                    yamlWarnCount > 0 -> "⚠ $yamlWarnCount"
                    else -> "✓"
                }
                val valTip = when {
                    yamlValidationIssues.isEmpty() -> "YAML проверен — ошибок и предупреждений нет"
                    else -> "Найдено замечаний: ${yamlValidationIssues.size}. Нажмите, чтобы показать список и перейти к строке"
                }
                TooltipArea(
                    tooltip = {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = palette.surface,
                            shadowElevation = 4.dp,
                            modifier = Modifier.border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        ) {
                            Text(
                                valTip,
                                fontSize = 11.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    },
                    delayMillis = 280,
                    tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(valBg)
                            .border(1.dp, valColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .clickable(enabled = yamlValidationIssues.isNotEmpty()) {
                                showValidationIssues = !showValidationIssues
                            }
                            .padding(horizontal = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            valLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = valColor
                        )
                    }
                }
            }
            // Отдельная зона у правого края: открыть config.yaml в системе и история версий
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(22.dp)
                    .background(palette.divider)
            )
            DesktopTooltipIconButton(
                icon = "↗",
                tooltip = "Открыть локальный config.yaml в системной программе",
                palette = palette,
                onClick = {
                    DesktopUpdateManager.openFileInDefaultApp(DesktopDirs.configFile).fold(
                        onSuccess = { yamlFeedbackMsg = "Открыт локальный config.yaml" },
                        onFailure = { err -> yamlFeedbackMsg = "Не удалось открыть файл: ${err.message}" }
                    )
                }
            )
            DesktopTooltipIconButton(
                icon = "🕒",
                tooltip = "История версий config.yaml (откат, эталон, закреплённые снимки)",
                palette = palette,
                onClick = { showHistoryDialog = true }
            )
        }
        if (showValidationIssues && yamlValidationIssues.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = palette.surfaceAlt,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (yamlErrorCount > 0) palette.danger.copy(alpha = 0.55f) else palette.warning.copy(alpha = 0.55f),
                        RoundedCornerShape(7.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 132.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Проверка YAML (${yamlValidationIssues.size}) — кликните для перехода к строке",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            "✕",
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { showValidationIssues = false }
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    yamlValidationIssues.forEach { issue ->
                        val isErr = issue.severity == DesktopYamlIssueSeverity.ERROR
                        val icColor = if (isErr) palette.danger else palette.warning
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.editorBg)
                                .clickable { jumpToYamlLine(issue.line) }
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (isErr) "❌" else "⚠",
                                fontSize = 10.sp
                            )
                            Text(
                                "стр. ${issue.line}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = icColor
                            )
                            Text(
                                issue.message,
                                fontSize = 11.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
        if (yamlFeedbackMsg.isNotBlank()) {
            Text(yamlFeedbackMsg, fontSize = 11.sp, color = palette.primary)
        }
        if (showSaveErrorConfirm) {
            AlertDialog(
                onDismissRequest = { showSaveErrorConfirm = false },
                title = { Text("В config.yaml найдены критические ошибки", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Валидатор обнаружил ошибки синтаксиса ($yamlErrorCount). Mihomo может не принять такой конфиг. Всё равно сохранить?",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showSaveErrorConfirm = false
                            executeSaveYaml()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White)
                    ) {
                        Text("Сохранить всё равно", fontSize = 12.sp)
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showSaveErrorConfirm = false }) {
                        Text("Исправить", fontSize = 12.sp)
                    }
                }
            )
        }

        if (yamlState.showSearchBar) {
            val counterText = if (globalMatches.isEmpty()) "0/0" else "${safeMatchIndex + 1}/${globalMatches.size}"
            val findInputKeyModifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    ev.key == Key.Enter || ev.key == Key.NumPadEnter -> {
                        if (ev.isShiftPressed) navigateMatch(-1) else navigateMatch(1)
                        true
                    }
                    ev.key == Key.Escape -> {
                        closeSearchBar()
                        true
                    }
                    else -> false
                }
            }
            val onFindChanged: (TextFieldValue) -> Unit = { nextVal ->
                val textChanged = nextVal.text != yamlState.findFieldValue.text
                yamlState.findFieldValue = nextVal
                if (textChanged) {
                    val nextMatches = computeMatches(nextVal.text)
                    yamlState.activeMatchIndex = 0
                    if (nextMatches.isNotEmpty()) {
                        scrollToMatch(nextMatches[0])
                    }
                }
            }
            val toggleExpandedOnlyChip: @Composable () -> Unit = {
                if (splitBlocks) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (searchExpandedOnly) palette.primarySoftBg else palette.editorBg)
                            .border(
                                1.dp,
                                if (searchExpandedOnly) palette.primary else palette.border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                val nextFlag = !searchExpandedOnly
                                controller.updateSettings(s.copy(yamlSearchExpandedOnly = nextFlag), writeSync = false)
                                val nextMatches = computeMatches(findQuery, expOnly = nextFlag)
                                yamlState.activeMatchIndex = 0
                                if (nextMatches.isNotEmpty()) scrollToMatch(nextMatches[0])
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (searchExpandedOnly) "✓ Только развёрн." else "Все блоки",
                            fontSize = 11.sp,
                            fontWeight = if (searchExpandedOnly) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (searchExpandedOnly) palette.primary else palette.textSecondary
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(7.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val toolbarBtnPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                if (isCompact) {
                    OutlinedTextField(
                        value = yamlState.findFieldValue,
                        onValueChange = onFindChanged,
                        label = { Text("Найти (Enter / Shift+Enter)", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(findFocusRequester)
                            .then(findInputKeyModifier)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            counterText,
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.SemiBold,
                            color = if (globalMatches.isNotEmpty()) palette.primary else palette.textMuted,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(-1) },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) { Text("▲", fontSize = 11.sp) }
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(1) },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) { Text("▼", fontSize = 11.sp) }
                        toggleExpandedOnlyChip()
                        OutlinedButton(
                            onClick = { closeSearchBar() },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) { Text("✕", fontSize = 11.sp) }
                    }
                    OutlinedTextField(
                        value = yamlState.replaceQuery,
                        onValueChange = { yamlState.replaceQuery = it },
                        label = { Text("Заменить на", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        OutlinedButton(
                            enabled = activeMatch != null,
                            onClick = { replaceCurrentMatch() },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.weight(1f).heightIn(min = 28.dp)
                        ) { Text("Заменить", fontSize = 11.sp) }
                        Button(
                            enabled = findQuery.isNotEmpty() && globalMatches.isNotEmpty(),
                            onClick = { replaceAllMatches() },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.weight(1f).heightIn(min = 28.dp)
                        ) { Text("Заменить все", fontSize = 11.sp) }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = yamlState.findFieldValue,
                            onValueChange = onFindChanged,
                            label = { Text("Найти (Enter / Shift+Enter)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(findFocusRequester)
                                .then(findInputKeyModifier)
                        )
                        Text(
                            counterText,
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.SemiBold,
                            color = if (globalMatches.isNotEmpty()) palette.primary else palette.textMuted
                        )
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(-1) },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) { Text("▲", fontSize = 11.sp) }
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(1) },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) { Text("▼", fontSize = 11.sp) }
                        toggleExpandedOnlyChip()
                        OutlinedButton(
                            onClick = { closeSearchBar() },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) {
                            Text("✕", fontSize = 11.sp)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = yamlState.replaceQuery,
                            onValueChange = { yamlState.replaceQuery = it },
                            label = { Text("Заменить на", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = activeMatch != null,
                            onClick = { replaceCurrentMatch() },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) {
                            Text("Заменить", fontSize = 11.sp)
                        }
                        Button(
                            enabled = findQuery.isNotEmpty() && globalMatches.isNotEmpty(),
                            onClick = { replaceAllMatches() },
                            contentPadding = toolbarBtnPadding,
                            modifier = Modifier.heightIn(min = 28.dp)
                        ) {
                            Text("Заменить все", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Редактор конфига: либо 3 компактных аккордеона (1·2·3), либо единый сплошной YAML
        val defaultParts = remember { DesktopYamlHelper.splitYamlInto3Parts(DefaultDesktopConfig.defaultYaml) }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    viewportCoords = coords
                    viewportHeightPx = coords.size.height.toFloat()
                }
                .verticalScroll(yamlScrollState),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!splitBlocks) {
                val unifiedLines = remember(yamlState.unifiedText) {
                    (yamlState.unifiedText.count { it == '\n' } + 1).coerceAtLeast(1)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(7.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Сплошной config.yaml",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "$unifiedLines стр.",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textMuted
                        )
                        if (yamlState.showSearchBar && findQuery.isNotEmpty()) {
                            Text(
                                text = "${globalMatches.size} совп.",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = if (globalMatches.isNotEmpty()) palette.warning else palette.textMuted,
                                modifier = Modifier
                                    .background(
                                        if (globalMatches.isNotEmpty()) palette.warning.copy(alpha = 0.14f) else palette.editorBg,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                .clickable {
                                    runCatching {
                                        val sel = java.awt.datatransfer.StringSelection(yamlState.unifiedText)
                                        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
                                        yamlFeedbackMsg = "Весь config.yaml скопирован в буфер обмена"
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("Копировать", fontSize = 10.sp, color = palette.textPrimary)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                .clickable {
                                    pushUndo()
                                    yamlState.setFromFullYaml(DefaultDesktopConfig.defaultYaml)
                                    yamlFeedbackMsg = "Конфиг сброшен к эталону (не забудьте сохранить)"
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("Сброс", fontSize = 10.sp, color = palette.textPrimary)
                        }
                    }
                    if (activeGhostCandidates.isNotEmpty() && selectedGhostCandidate != null) {
                        val curPos = ((ghostSuggestionIdx % activeGhostCandidates.size) + activeGhostCandidates.size) % activeGhostCandidates.size + 1
                        Text(
                            text = "Подсказка ($curPos/${activeGhostCandidates.size}): $selectedGhostCandidate · ↑↓ перебор · Tab / → принять · Esc скрыть",
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textMuted
                        )
                    }
                    DesktopYamlCodeBlock(
                        value = yamlState.unifiedField,
                        onValueChange = { nextVal: TextFieldValue ->
                            val curField = yamlState.unifiedField
                            if (nextVal.text != curField.text) {
                                pushUndo(
                                    yamlState.snapshot(isSplitMode = false).copy(
                                        unified = curField,
                                        focusedSection = 0
                                    )
                                )
                                val cPos = nextVal.selection.start.coerceIn(0, nextVal.text.length)
                                val lStart = nextVal.text.lastIndexOf('\n', (cPos - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                                lastEditedRuleLineStart = lStart
                                dismissedGhostAnchor = null
                                forceGhostAnchor = null
                            } else {
                                val cPos = nextVal.selection.start.coerceIn(0, nextVal.text.length)
                                val lStart = nextVal.text.lastIndexOf('\n', (cPos - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                                if (lStart != lastEditedRuleLineStart) {
                                    lastEditedRuleLineStart = -1
                                    forceGhostAnchor = null
                                }
                            }
                            yamlState.unifiedField = nextVal
                        },
                        onFocusChanged = { focused ->
                            if (focused) {
                                yamlState.focusedSection = 0
                            } else if (yamlState.focusedSection == 0) {
                                yamlState.focusedSection = -1
                                lastEditedRuleLineStart = -1
                                forceGhostAnchor = null
                            }
                        },
                        fontSizeSp = fontSizeSp,
                        palette = palette,
                        visualTransformation = vtUnified,
                        yamlScrollState = yamlScrollState,
                        onTextLayout = { layout -> blockLayouts[0] = layout },
                        onFieldPositioned = { coords -> blockFieldCoords[0] = coords }
                    )
                }
            } else {
                val sections = listOf(
                    Triple(0, "1. Основной конфиг (порты, DNS, sniffer, TUN)", expand1),
                    Triple(1, "2. Прокси и подключения (proxies)", expand2),
                    Triple(2, "3. Группы и правила маршрутизации (proxy-groups и rules)", expand3)
                )
                sections.forEach { (secIdx, title, isExpanded) ->
                    val secNum = secIdx + 1
                    val secValue = when (secIdx) { 0 -> yamlState.part1; 1 -> yamlState.part2; else -> yamlState.part3 }
                    val secLines = remember(secValue) { (secValue.count { it == '\n' } + 1).coerceAtLeast(1) }
                    val secMatchesCount = remember(globalMatches, secIdx) { globalMatches.count { it.section == secIdx } }
                    val secVt = when (secIdx) { 0 -> vt0; 1 -> vt1; else -> vt2 }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(7.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { setSectionExpanded(secIdx, !isExpanded) }
                                    .padding(vertical = 1.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Text(
                                    text = "$secLines стр.",
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textMuted
                                )
                                if (yamlState.showSearchBar && findQuery.isNotEmpty()) {
                                    val badgeText = if (!isExpanded && searchExpandedOnly) {
                                        "свёрнут"
                                    } else {
                                        "$secMatchesCount совп."
                                    }
                                    Text(
                                        text = badgeText,
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = if (secMatchesCount > 0) palette.warning else palette.textMuted,
                                        modifier = Modifier
                                            .background(
                                                if (secMatchesCount > 0) palette.warning.copy(alpha = 0.14f) else palette.editorBg,
                                                RoundedCornerShape(4.dp)
                                            )
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                    .clickable {
                                        runCatching {
                                            val sel = java.awt.datatransfer.StringSelection(secValue)
                                            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
                                            yamlFeedbackMsg = "Часть $secNum скопирована в буфер обмена"
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Копировать", fontSize = 10.sp, color = palette.textPrimary)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                    .clickable {
                                        pushUndo()
                                        when (secIdx) {
                                            0 -> yamlState.part1 = defaultParts.first
                                            1 -> yamlState.part2 = defaultParts.second
                                            else -> yamlState.part3 = defaultParts.third
                                        }
                                        yamlFeedbackMsg = "Часть $secNum сброшена к эталону"
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Сброс ч.$secNum", fontSize = 10.sp, color = palette.textPrimary)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { setSectionExpanded(secIdx, !isExpanded) }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    if (isExpanded) "Свернуть ▴" else "Развернуть ▾",
                                    fontSize = 10.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        if (isExpanded) {
                            val secField = when (secIdx) {
                                0 -> yamlState.field1
                                1 -> yamlState.field2
                                else -> yamlState.field3
                            }
                            if (secIdx == 2 && activeGhostCandidates.isNotEmpty() && selectedGhostCandidate != null) {
                                val curPos = ((ghostSuggestionIdx % activeGhostCandidates.size) + activeGhostCandidates.size) % activeGhostCandidates.size + 1
                                Text(
                                    text = "Подсказка ($curPos/${activeGhostCandidates.size}): $selectedGhostCandidate · ↑↓ перебор · Tab / → принять · Esc скрыть",
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.textMuted
                                )
                            }
                            DesktopYamlCodeBlock(
                                value = secField,
                                onValueChange = { nextVal: TextFieldValue ->
                                    if (nextVal.text != secField.text) {
                                        pushUndo(
                                            yamlState.snapshot(isSplitMode = true).copy(
                                                f1 = if (secIdx == 0) secField else yamlState.field1,
                                                f2 = if (secIdx == 1) secField else yamlState.field2,
                                                f3 = if (secIdx == 2) secField else yamlState.field3,
                                                focusedSection = secIdx
                                            )
                                        )
                                        if (secIdx == 2) {
                                            val cPos = nextVal.selection.start.coerceIn(0, nextVal.text.length)
                                            val lStart = nextVal.text.lastIndexOf('\n', (cPos - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                                            lastEditedRuleLineStart = lStart
                                            dismissedGhostAnchor = null
                                            forceGhostAnchor = null
                                        }
                                    } else if (secIdx == 2) {
                                        // Если пользователь перешёл на другую строку — сбрасываем режим редактирования строки
                                        val cPos = nextVal.selection.start.coerceIn(0, nextVal.text.length)
                                        val lStart = nextVal.text.lastIndexOf('\n', (cPos - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                                        if (lStart != lastEditedRuleLineStart) {
                                            lastEditedRuleLineStart = -1
                                            forceGhostAnchor = null
                                        }
                                    }
                                    when (secIdx) {
                                        0 -> yamlState.field1 = nextVal
                                        1 -> yamlState.field2 = nextVal
                                        else -> yamlState.field3 = nextVal
                                    }
                                },
                                onFocusChanged = { focused ->
                                    if (focused) {
                                        yamlState.focusedSection = secIdx
                                    } else if (yamlState.focusedSection == secIdx) {
                                        yamlState.focusedSection = -1
                                        if (secIdx == 2) {
                                            lastEditedRuleLineStart = -1
                                            forceGhostAnchor = null
                                        }
                                    }
                                },
                                fontSizeSp = fontSizeSp,
                                palette = palette,
                                visualTransformation = secVt,
                                yamlScrollState = yamlScrollState,
                                onTextLayout = { layout -> blockLayouts[secIdx] = layout },
                                onFieldPositioned = { coords -> blockFieldCoords[secIdx] = coords }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showChainInsert) {
        DesktopProxyChainDialog(
            title = "Добавить правило с цепочкой",
            candidates = targetCandidates,
            initialHops = emptyList(),
            palette = palette,
            onDismiss = { showChainInsert = false },
            onConfirm = { hops ->
                showChainInsert = false
                if (hops.isNotEmpty()) {
                    pushUndo()
                    val ruleLine = "\n  - DOMAIN-SUFFIX,example.com,${hops.joinToString(",")}"
                    if (splitBlocks) {
                        yamlState.part3 = yamlState.part3.trimEnd() + ruleLine
                    } else {
                        yamlState.unifiedText = yamlState.unifiedText.trimEnd() + ruleLine
                    }
                }
            }
        )
    }

    if (showHistoryDialog) {
        val referenceSnapId = "__reference_default__"
        val referenceSnap = remember {
            DesktopYamlSnapshot(
                id = referenceSnapId,
                timestamp = "Встроенный",
                label = "Эталон (стандартный config.yaml)",
                yaml = DefaultDesktopConfig.defaultYaml,
                isNamed = true
            )
        }
        var historyList by remember(showSaveNamedDialog) { mutableStateOf(DesktopStoreManager.loadYamlHistory()) }
        var historyFilter by remember { mutableIntStateOf(0) } // 0: Все, 1: 📌 Именованные, 2: Авто
        var renamingSnapId by remember { mutableStateOf<String?>(null) }
        var renameSnapInput by remember { mutableStateOf("") }
        var overwritingSnap by remember { mutableStateOf<DesktopYamlSnapshot?>(null) }
        var previewState by remember { mutableStateOf<Pair<String, Int>?>(null) } // snap.id to mode (1 = vs Current, 2 = vs Previous version)
        var fullDiffModal by remember { mutableStateOf<Triple<String, String, DesktopConfigDiffResult>?>(null) }
        val allHistoryList = remember(historyList, referenceSnap) { listOf(referenceSnap) + historyList }
        val namedCount = allHistoryList.count { it.isNamed }
        val autoCount = historyList.count { !it.isNamed }
        val visibleHistory = remember(allHistoryList, historyList, historyFilter) {
            when (historyFilter) {
                1 -> allHistoryList.filter { it.isNamed }
                2 -> historyList.filter { !it.isNamed }
                else -> allHistoryList
            }
        }
        val currentEditorYaml = remember(splitBlocks, yamlState.part1, yamlState.part2, yamlState.part3, yamlState.unifiedText) {
            yamlState.composeFullYaml(splitBlocks)
        }

        Dialog(
            onDismissRequest = { showHistoryDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .fillMaxHeight(0.92f)
                    .padding(vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Версии config.yaml (${visibleHistory.size}/${allHistoryList.size})",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        namedSnapshotInput = "Версия " + SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date())
                                        showSaveNamedDialog = true
                                    }
                                ) {
                                    Text("📌 Сохранить текущую", fontSize = 11.sp, maxLines = 1)
                                }
                                TextButton(onClick = { showHistoryDialog = false }) {
                                    Text("Закрыть", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                        Text(
                            text = "📄 Эталон закреплён первым (неудаляемый) · 📌 Именованные — без лимита · Авто — последние изменения",
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            lineHeight = 14.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(color = palette.divider)

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            0 to "Все (${allHistoryList.size})",
                            1 to "📌 Именованные ($namedCount)",
                            2 to "Авто ($autoCount)"
                        ).forEach { (idx, lbl) ->
                            val act = historyFilter == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (act) palette.primary else palette.editorBg)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { historyFilter = idx }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(lbl, fontSize = 11.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }

                    if (visibleHistory.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("Снимков в выбранной категории пока нет.", fontSize = 12.sp, color = palette.textSecondary)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            items(visibleHistory, key = { it.id }) { snap ->
                                val isReference = snap.id == referenceSnapId
                                val userIdx = if (isReference) -1 else historyList.indexOfFirst { it.id == snap.id }
                                val prevSnap = if (!isReference && userIdx >= 0 && userIdx + 1 < historyList.size) historyList[userIdx + 1] else null
                                val diffVsCurrent = remember(snap.yaml, currentEditorYaml) {
                                    computeDesktopConfigDiff(snap.yaml, currentEditorYaml)
                                }
                                val diffVsPrev = remember(prevSnap?.yaml.orEmpty(), snap.yaml) {
                                    computeDesktopConfigDiff(prevSnap?.yaml.orEmpty(), snap.yaml)
                                }
                                val activePreviewMode = if (previewState?.first == snap.id) previewState?.second else null
                                val snapLineCount = remember(snap.yaml) {
                                    if (snap.yaml.isEmpty()) 0 else snap.yaml.count { it == '\n' } + 1
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                                        .border(
                                            1.dp,
                                            if (isReference) palette.success.copy(alpha = 0.65f) else if (snap.isNamed) palette.primary.copy(alpha = 0.55f) else palette.border,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = (if (isReference) "📄 " else if (snap.isNamed) "📌 " else "") + snap.label,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isReference) palette.success else if (snap.isNamed) palette.primary else palette.textPrimary
                                            )
                                            Text(
                                                text = (if (isReference) "Встроенный · неудаляемый" else snap.timestamp) +
                                                    " · $snapLineCount стр. · ${snap.yaml.length} байт",
                                                fontSize = 11.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.textMuted
                                            )
                                        }
                                        if (diffVsCurrent.hasChanges) {
                                            Text(
                                                text = "±тек: +${diffVsCurrent.addedCount}/-${diffVsCurrent.removedCount}",
                                                fontSize = 10.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.warning
                                            )
                                        } else {
                                            Text(
                                                text = "= текущая",
                                                fontSize = 10.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.success
                                            )
                                        }
                                    }

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        val isMode1 = activePreviewMode == 1
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isMode1) palette.primary else palette.surface)
                                                .border(1.dp, if (isMode1) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                .clickable {
                                                    previewState = if (isMode1) null else (snap.id to 1)
                                                }
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = "± С текущей (+${diffVsCurrent.addedCount}/-${diffVsCurrent.removedCount})",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isMode1) palette.primaryContent else palette.textPrimary
                                            )
                                        }

                                        val isMode2 = activePreviewMode == 2
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isMode2) palette.primary else palette.surface)
                                                .border(1.dp, if (isMode2) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                .clickable {
                                                    previewState = if (isMode2) null else (snap.id to 2)
                                                }
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = if (isReference) {
                                                    "Δ Содержимое эталона ($snapLineCount стр.)"
                                                } else if (prevSnap != null) {
                                                    "Δ Изменения версии (+${diffVsPrev.addedCount}/-${diffVsPrev.removedCount})"
                                                } else {
                                                    "Δ Содержимое версии ($snapLineCount стр.)"
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isMode2) palette.primaryContent else palette.textPrimary
                                            )
                                        }

                                        if (!isReference) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.surface)
                                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        renamingSnapId = if (renamingSnapId == snap.id) null else snap.id
                                                        renameSnapInput = snap.label
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                            ) {
                                                Text("✎ Имя", fontSize = 11.sp, color = palette.textPrimary)
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.surface)
                                                    .border(1.dp, palette.warning.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        overwritingSnap = snap
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                            ) {
                                                Text("↻ Перезаписать", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.warning)
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.surface)
                                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                .clickable {
                                                    pushUndo()
                                                    yamlState.setFromFullYaml(snap.yaml)
                                                    showHistoryDialog = false
                                                }
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        ) {
                                            Text("В редактор", fontSize = 11.sp, color = palette.textPrimary)
                                        }

                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.primary)
                                                .clickable {
                                                    pushUndo()
                                                    yamlState.setFromFullYaml(snap.yaml)
                                                    yamlState.markSaved(snap.yaml)
                                                    controller.saveConfigYaml(snap.yaml, "Восстановлено: ${snap.label}")
                                                    showHistoryDialog = false
                                                }
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Text("Применить", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primaryContent)
                                        }

                                        if (!isReference) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.surface)
                                                    .border(1.dp, palette.danger.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        DesktopStoreManager.deleteYamlSnapshot(snap.id)
                                                        historyList = DesktopStoreManager.loadYamlHistory()
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Text("✕", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                                            }
                                        }
                                    }

                                    if (!isReference && renamingSnapId == snap.id) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(
                                                value = renameSnapInput,
                                                onValueChange = { renameSnapInput = it },
                                                label = { Text("Новое название снимка", fontSize = 10.sp) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                enabled = renameSnapInput.isNotBlank(),
                                                onClick = {
                                                    DesktopStoreManager.renameYamlSnapshot(snap.id, renameSnapInput.trim())
                                                    historyList = DesktopStoreManager.loadYamlHistory()
                                                    renamingSnapId = null
                                                }
                                            ) { Text("ОК", fontSize = 10.sp) }
                                        }
                                    }

                                    if (activePreviewMode != null) {
                                        val previewDiff = if (activePreviewMode == 1) diffVsCurrent else diffVsPrev
                                        val previewTitle = if (activePreviewMode == 1) {
                                            "Отличия текущей версии от «${snap.label}» (− сохранённая, + текущая)"
                                        } else if (isReference) {
                                            "Полное содержимое эталонного шаблона config.yaml"
                                        } else if (prevSnap != null) {
                                            "Что изменилось в «${snap.label}» относительно «${prevSnap.label}» (${prevSnap.timestamp})"
                                        } else {
                                            "Первая сохранённая версия в истории («${snap.label}»)"
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(palette.surface, RoundedCornerShape(7.dp))
                                                .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = previewTitle,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.textSecondary,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "Развернуть на всё окно ↗",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.primary,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .clickable {
                                                            fullDiffModal = Triple(snap.label, previewTitle, previewDiff)
                                                        }
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            DesktopConfigDiffView(
                                                diff = previewDiff,
                                                palette = palette,
                                                maxHeightDp = 210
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

        val activeFullDiff = fullDiffModal
        if (activeFullDiff != null) {
            Dialog(
                onDismissRequest = { fullDiffModal = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.94f)
                        .fillMaxHeight(0.92f)
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Сравнение: ${activeFullDiff.first}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                                TextButton(
                                    onClick = { fullDiffModal = null },
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                ) {
                                    Text("Закрыть", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                            Text(
                                text = activeFullDiff.second,
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        HorizontalDivider(color = palette.divider)
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            DesktopConfigDiffView(
                                diff = activeFullDiff.third,
                                palette = palette,
                                maxHeightDp = 1200
                            )
                        }
                    }
                }
            }
        }

        val targetOverwriteSnap = overwritingSnap
        if (targetOverwriteSnap != null) {
            val overwriteDiff = remember(targetOverwriteSnap.yaml, currentEditorYaml) {
                computeDesktopConfigDiff(targetOverwriteSnap.yaml, currentEditorYaml)
            }
            AlertDialog(
                onDismissRequest = { overwritingSnap = null },
                title = {
                    Text(
                        "Перезаписать версию?",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Содержимое версии «${targetOverwriteSnap.label}» будет заменено текущими настройками из редактора. Название и статус закрепления сохранятся.",
                            fontSize = 12.sp,
                            color = palette.textSecondary
                        )
                        Text(
                            text = if (overwriteDiff.hasChanges) {
                                "Отличия от сохранённой версии: +${overwriteDiff.addedCount} / -${overwriteDiff.removedCount} строк"
                            } else {
                                "Содержимое уже совпадает с текущими настройками (обновится только дата)."
                            },
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = if (overwriteDiff.hasChanges) palette.warning else palette.success
                        )
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { overwritingSnap = null }) { Text("Отмена") }
                        Button(
                            onClick = {
                                historyList = DesktopStoreManager.overwriteYamlSnapshot(
                                    targetOverwriteSnap.id,
                                    currentEditorYaml
                                )
                                yamlFeedbackMsg = "Версия «${targetOverwriteSnap.label}» перезаписана текущими настройками"
                                overwritingSnap = null
                            }
                        ) { Text("↻ Перезаписать") }
                    }
                }
            )
        }
    }

    if (showSaveNamedDialog) {
        AlertDialog(
            onDismissRequest = { showSaveNamedDialog = false },
            title = { Text("Сохранить именованную версию YAML", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Именованные снимки закрепляются в истории и никогда не вытесняются автоматическими сохранениями.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = namedSnapshotInput,
                        onValueChange = { namedSnapshotInput = it },
                        label = { Text("Название версии", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showSaveNamedDialog = false }) { Text("Отмена") }
                    Button(
                        enabled = namedSnapshotInput.isNotBlank(),
                        onClick = {
                            val merged = yamlState.composeFullYaml(splitBlocks)
                            DesktopStoreManager.recordYamlSnapshot(merged, namedSnapshotInput.trim(), isNamed = true)
                            yamlFeedbackMsg = "Сохранена именованная версия «${namedSnapshotInput.trim()}»"
                            showSaveNamedDialog = false
                        }
                    ) { Text("📌 Сохранить") }
                }
            }
        )
    }
}

private fun computeNiceDesktopSpeedCeiling(rawMaxBps: Long): Long {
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
private fun DesktopLiveSpeedChartCard(
    history: List<Pair<Long, Long>>,
    currentDownBps: Long,
    currentUpBps: Long,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onReset: () -> Unit,
    palette: DesktopPalette
) {
    val rawPeakBps = remember(history) {
        history.maxOfOrNull { maxOf(it.first, it.second) } ?: 0L
    }
    val ceilingBps = remember(rawPeakBps) { computeNiceDesktopSpeedCeiling(rawPeakBps) }
    val tick2Bps = (ceilingBps * 2L) / 3L
    val tick1Bps = ceilingBps / 3L

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "Скорость (60 сек)",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(7.dp).background(palette.primary, CircleShape))
                Text(
                    "↓ ${formatSpeedDesktop(currentDownBps)}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(7.dp).background(palette.success, CircleShape))
                Text(
                    "↑ ${formatSpeedDesktop(currentUpBps)}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.success
                )
            }
            Text(
                "Пик: ${formatSpeedDesktop(rawPeakBps)} · Шкала: ${formatSpeedDesktop(ceilingBps)}",
                fontSize = 10.sp,
                fontFamily = DesktopMonoFont,
                color = palette.textMuted,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (paused) palette.warning.copy(alpha = 0.16f) else palette.editorBg)
                        .border(1.dp, if (paused) palette.warning else palette.border, RoundedCornerShape(5.dp))
                        .clickable { onTogglePause() }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        if (paused) "▶ Live" else "⏸ Пауза",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (paused) palette.warning else palette.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                        .clickable { onReset() }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text("Сброс", fontSize = 10.sp, color = palette.textSecondary)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.editorBg, RoundedCornerShape(8.dp))
                .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(112.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.width(64.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    listOf(
                        formatSpeedDesktop(ceilingBps),
                        formatSpeedDesktop(tick2Bps),
                        formatSpeedDesktop(tick1Bps),
                        "0 B/s"
                    ).forEach { lbl ->
                        Text(
                            text = lbl,
                            fontSize = 9.sp,
                            fontFamily = DesktopMonoFont,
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

                    if (history.size < 2) return@Canvas
                    val maxPoints = 60
                    val stepX = w / (maxPoints - 1).coerceAtLeast(1)
                    val startOffset = (maxPoints - history.size).coerceAtLeast(0)

                    fun drawSeries(color: Color, selector: (Pair<Long, Long>) -> Long) {
                        val linePath = Path()
                        val fillPath = Path()
                        history.forEachIndexed { idx, sample ->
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
                            if (idx == history.lastIndex) {
                                fillPath.lineTo(x, h)
                                fillPath.close()
                            }
                        }
                        drawPath(fillPath, color = color.copy(alpha = 0.16f))
                        drawPath(linePath, color = color, style = Stroke(width = 2.1f, cap = StrokeCap.Round))
                    }

                    drawSeries(palette.primary) { it.first }
                    drawSeries(palette.success) { it.second }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 72.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("-60с", fontSize = 9.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                Text("-45с", fontSize = 9.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                Text("-30с", fontSize = 9.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                Text("-15с", fontSize = 9.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                Text("0с", fontSize = 9.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
            }
        }
    }
}

@Composable
private fun DesktopLogAndTopologyTab(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val isCompact = LocalCompactMode.current
    val mode = controller.logsSubTab // 0: Журнал, 1: Топология, 2: Использование
    var rightMode by remember { mutableIntStateOf(0) } // 0: Адреса, 1: Приложения
    var includeRecentClosed by remember { mutableStateOf(true) }
    var selectedChain by remember { mutableStateOf<String?>(null) }
    var logFilterText by remember { mutableStateOf("") }
    var logLevelFilter by remember { mutableStateOf("ALL") }
    var connSearchText by remember { mutableStateOf("") }
    var usageSlice by remember { mutableIntStateOf(0) } // 0: Цепочки, 1: Приложения, 2: Хосты, 3: Правила
    val snap = controller.snapshot
    val combinedConns = remember(snap.connections, snap.closedConnections, includeRecentClosed) {
        if (includeRecentClosed) (snap.connections + snap.closedConnections) else snap.connections
    }

    val logMaxLimit = controller.settings.logMaxLines.coerceIn(50, 20000)
    var showCustomLogLimitDialog by remember { mutableStateOf(false) }
    var customLogLimitInput by remember { mutableStateOf(logMaxLimit.toString()) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isCompact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Журнал (${controller.logs.size}/$logMaxLimit)", 1 to "Топология", 2 to "Трафик").forEach { (idx, lbl) ->
                        val active = mode == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(palette.surface))
                                .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                .clickable { controller.logsSubTab = idx }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.secondaryActionContent else palette.textPrimary) }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "↓ ${formatBytesDesktop(snap.downloadTotal)} · ↑ ${formatBytesDesktop(snap.uploadTotal)} · Акт: ${snap.connections.size} (Недавних: ${snap.closedConnections.size}) · RAM: ${formatBytesDesktop(snap.memoryBytes)}",
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.textSecondary,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(0 to "Журнал (${controller.logs.size}/$logMaxLimit)", 1 to "Топология сети", 2 to "Использование").forEach { (idx, lbl) ->
                    val active = mode == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.secondaryActionBrush else SolidColor(palette.surface))
                            .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                            .clickable { controller.logsSubTab = idx }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.secondaryActionContent else palette.textPrimary) }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "↓ ${formatBytesDesktop(snap.downloadTotal)} · ↑ ${formatBytesDesktop(snap.uploadTotal)} · Активных: ${snap.connections.size} · Недавних: ${snap.closedConnections.size} · RAM: ${formatBytesDesktop(snap.memoryBytes)}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.textSecondary
                )
            }
        }

        when (mode) {
            0 -> {
                val applyLogLimit: (Int) -> Unit = { newLimit ->
                    val clamped = newLimit.coerceIn(50, 20000)
                    controller.updateSettings(controller.settings.copy(logMaxLines = clamped), save = true, writeSync = false)
                }
                val logLimitPresets = listOf(100, 300, 500, 1000, 3000, 5000)
                val isCustomLogLimit = logMaxLimit !in logLimitPresets
                val logProxyColors = LocalDesktopProxyColors.current
                val logDebugColor = if (palette.isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
                val filteredLogs = remember(controller.logs, logFilterText, logLevelFilter) {
                    val q = logFilterText.trim()
                    controller.logs.filter { item ->
                        val normLvl = DesktopProxyColorPalette.normalizeLogLevel(item.level, item.message)
                        (logLevelFilter == "ALL" || normLvl == logLevelFilter) &&
                            (q.isEmpty() || item.message.contains(q, true) || item.tag.contains(q, true) || item.level.contains(q, true))
                    }
                }
                val levelChips = listOf("ALL" to "Все", "INFO" to "INFO", "WARN" to "WARN", "ERROR" to "ERROR", "DEBUG" to "DEBUG")
                if (isCompact) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = logFilterText,
                            onValueChange = { logFilterText = it },
                            label = { Text("Фильтр логов (по тегу или тексту)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            levelChips.forEach { (lvl, lbl) ->
                                val act = logLevelFilter == lvl
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (act) palette.primary else palette.surface)
                                        .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable { logLevelFilter = lvl }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                                }
                            }
                            OutlinedButton(onClick = {
                                val text = filteredLogs.joinToString("\n") { "[${it.time}] [${it.level}] [${it.tag}] ${it.message}" }
                                DesktopTgWsManager.copyLinkToClipboard(text)
                            }) { Text("Копировать", fontSize = 10.sp) }
                            OutlinedButton(onClick = { controller.logs = emptyList() }) { Text("Очистить", fontSize = 10.sp) }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Лимит строк:", fontSize = 10.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                            logLimitPresets.forEach { lim ->
                                val act = logMaxLimit == lim
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (act) palette.primary else palette.surface)
                                        .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable { applyLogLimit(lim) }
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) { Text("$lim", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textPrimary) }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isCustomLogLimit) palette.primary else palette.surface)
                                    .border(1.dp, if (isCustomLogLimit) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable {
                                        customLogLimitInput = logMaxLimit.toString()
                                        showCustomLogLimitDialog = true
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isCustomLogLimit) "✎ Свой ($logMaxLimit)" else "✎ Свой...",
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = if (isCustomLogLimit) palette.primaryContent else palette.textPrimary
                                )
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = logFilterText,
                                onValueChange = { logFilterText = it },
                                label = { Text("Фильтр логов (по тегу или тексту)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            levelChips.forEach { (lvl, lbl) ->
                                val act = logLevelFilter == lvl
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (act) palette.primary else palette.surface)
                                        .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable { logLevelFilter = lvl }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                                }
                            }
                            OutlinedButton(onClick = {
                                val text = filteredLogs.joinToString("\n") { "[${it.time}] [${it.level}] [${it.tag}] ${it.message}" }
                                DesktopTgWsManager.copyLinkToClipboard(text)
                            }) { Text("Копировать", fontSize = 10.sp) }
                            OutlinedButton(onClick = { controller.logs = emptyList() }) { Text("Очистить", fontSize = 10.sp) }
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Лимит буфера журнала (строк):", fontSize = 11.sp, color = palette.textSecondary)
                                logLimitPresets.forEach { lim ->
                                    val act = logMaxLimit == lim
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (act) palette.primary else palette.surface)
                                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                            .clickable { applyLogLimit(lim) }
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) { Text("$lim", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textPrimary) }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (isCustomLogLimit) palette.primary else palette.surface)
                                        .border(1.dp, if (isCustomLogLimit) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable {
                                            customLogLimitInput = logMaxLimit.toString()
                                            showCustomLogLimitDialog = true
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (isCustomLogLimit) "✎ Свой ($logMaxLimit)" else "✎ Свой...",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = if (isCustomLogLimit) palette.primaryContent else palette.textPrimary
                                    )
                                }
                            }
                            Text(
                                text = "Показано: ${filteredLogs.size} / ${controller.logs.size} (лимит $logMaxLimit)",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textMuted,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                }
                SelectionContainer(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().background(palette.editorBg, RoundedCornerShape(8.dp)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        items(filteredLogs) { item ->
                            Text(
                                text = DesktopProxyColorPalette.buildColoredLogLine(
                                    time = item.time,
                                    rawLevel = item.level,
                                    tag = item.tag,
                                    message = item.message,
                                    colorMap = logProxyColors,
                                    isDark = palette.isDark,
                                    baseColor = palette.textSecondary,
                                    mutedColor = palette.textMuted,
                                    infoColor = palette.success,
                                    warnColor = palette.warning,
                                    errorColor = palette.danger,
                                    debugColor = logDebugColor
                                ),
                                fontSize = 11.sp,
                                fontFamily = DesktopMonoFont
                            )
                        }
                    }
                }
                if (showCustomLogLimitDialog) {
                    AlertDialog(
                        onDismissRequest = { showCustomLogLimitDialog = false },
                        title = { Text("Длина журнала логов", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Максимальное число хранимых строк (от 50 до 20000, по умолчанию 500):",
                                    fontSize = 12.sp,
                                    color = palette.textSecondary
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(300, 1000, 3000, 5000, 10000).forEach { preset ->
                                        val selected = customLogLimitInput == preset.toString()
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (selected) palette.primary else palette.editorBg)
                                                .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                .clickable { customLogLimitInput = preset.toString() }
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = preset.toString(),
                                                fontSize = 11.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = if (selected) palette.primaryContent else palette.textPrimary
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = customLogLimitInput,
                                    onValueChange = { next ->
                                        customLogLimitInput = next.filter { it.isDigit() }.take(5)
                                    },
                                    label = { Text("Произвольное число строк (50–20000)", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { showCustomLogLimitDialog = false }) {
                                    Text("Отмена")
                                }
                                Button(
                                    onClick = {
                                        val parsed = customLogLimitInput.toIntOrNull() ?: 500
                                        applyLogLimit(parsed)
                                        showCustomLogLimitDialog = false
                                    }
                                ) {
                                    Text("Сохранить")
                                }
                            }
                        }
                    )
                }
            }
            1 -> {
                var showSimManagerDialog by remember { mutableStateOf(false) }
                var newSimInput by remember { mutableStateOf("") }
                val simTargets = controller.settings.topologySimTargets
                val simEnabled = controller.settings.topologySimEnabled
                val simulatedRoutes = remember(
                    simTargets,
                    controller.configYaml,
                    controller.settings.routingMode,
                    controller.settings.globalSelectedGroup,
                    controller.settings.globalProxyChain,
                    controller.liveProxyGroups
                ) {
                    simTargets.map { addr ->
                        DesktopYamlHelper.simulateRoute(
                            yaml = controller.configYaml,
                            rawAddress = addr,
                            routingMode = controller.settings.routingMode,
                            globalGroup = controller.settings.globalSelectedGroup,
                            globalChain = controller.settings.globalProxyChain,
                            liveGroups = controller.liveProxyGroups
                        )
                    }
                }
                val activeSimRoutes = if (simEnabled) simulatedRoutes else emptyList()

                val isRulesMode = controller.settings.routingMode == DesktopRoutingMode.RULE
                val pendingReroutes = controller.pendingTopologyReroutes

                // Состояние перетаскивания (привязано к стабильному ключу узла, а не к индексу!)
                var dragFromSide by remember { mutableIntStateOf(-1) } // -1 none, 0 left, 1 right
                var dragFromKey by remember { mutableStateOf<String?>(null) }
                var draggedLeftChain by remember { mutableStateOf<String?>(null) }
                var draggedRightTarget by remember { mutableStateOf<String?>(null) }
                var draggedRightIsProcess by remember { mutableStateOf(false) }
                var draggedRightOldChains by remember { mutableStateOf<Set<String>>(emptySet()) }
                var dragStartPos by remember { mutableStateOf(Offset.Zero) }
                var dragCurPos by remember { mutableStateOf(Offset.Zero) }
                var dragHoverOppositeKey by remember { mutableStateOf<String?>(null) }

                val configuredTargets = remember(controller.configYaml, controller.liveProxyGroups, activeSimRoutes, pendingReroutes) {
                    val fromYaml = DesktopYamlHelper.extractAllTargetsForPicker(controller.configYaml)
                    val fromLive = controller.liveProxyGroups.map { grp -> "${grp.name} → ${grp.now}" }
                    val fromSim = activeSimRoutes.map { sim ->
                        if (sim.resolvedChain.size > 1) sim.resolvedChain.joinToString(" → ") else sim.targetProxy
                    }
                    val fromPending = pendingReroutes.values.map { it.newLeftChainHint.ifBlank { it.newTargetProxy } }
                    (fromLive + fromYaml + fromSim + fromPending + listOf("DIRECT")).filter { it.isNotBlank() }.distinct()
                }
                // Левая колонка: все активные/недавние маршруты + все настроенные в конфиге прокси/группы + цели симуляций + удерживаемый при перетаскивании узел
                val exits = remember(combinedConns, configuredTargets, activeSimRoutes, dragFromSide, draggedLeftChain) {
                    val byChain = combinedConns.groupBy { it.chainPath }
                    val activeEntries = byChain.entries.map { (chain, list) ->
                        val activeCnt = list.count { it.isActive }
                        val totalBytes = list.sumOf { it.download + it.upload }
                        Triple(chain, list.size, activeCnt to totalBytes)
                    }.sortedWith(compareByDescending<Triple<String, Int, Pair<Int, Long>>> { it.third.first }.thenByDescending { it.second })

                    val existingNames = activeEntries.map { it.first }.toSet()
                    val simNeeded = activeSimRoutes.map { sim ->
                        if (sim.resolvedChain.size > 1) sim.resolvedChain.joinToString(" → ") else sim.targetProxy
                    }.distinct()
                    val idleEntries = (simNeeded + configuredTargets)
                        .distinct()
                        .filterNot { t ->
                            val head = t.substringBefore(" → ").trim()
                            existingNames.any { ex ->
                                ex.equals(t, ignoreCase = true) ||
                                    ex.substringBefore(" → ").trim().equals(head, ignoreCase = true)
                            }
                        }
                        .take(16)
                        .map { Triple(it, 0, 0 to 0L) }
                    val base = activeEntries + idleEntries
                    val pinnedLeft = if (dragFromSide == 0 && !draggedLeftChain.isNullOrBlank() && base.none { it.first == draggedLeftChain }) {
                        listOf(Triple(draggedLeftChain!!, 0, 0 to 0L))
                    } else emptyList()
                    pinnedLeft + base
                }

                fun findSimLeftKey(sim: DesktopSimulatedRoute, exitsList: List<Triple<String, Int, Pair<Int, Long>>>): String? {
                    val fullChain = sim.resolvedChain.joinToString(" → ")
                    return exitsList.firstOrNull { it.first.equals(fullChain, ignoreCase = true) }?.first
                        ?: exitsList.firstOrNull { it.first.equals(sim.targetProxy, ignoreCase = true) }?.first
                        ?: exitsList.firstOrNull {
                            it.first.substringBefore(" → ").trim().equals(sim.targetProxy, ignoreCase = true)
                        }?.first
                        ?: exitsList.firstOrNull {
                            val last = sim.resolvedChain.lastOrNull() ?: sim.targetProxy
                            it.first.substringAfterLast("→").trim().equals(last, ignoreCase = true)
                        }?.first
                }

                fun findLeftKeyForTarget(targetProxy: String, hintChain: String, exitsList: List<Triple<String, Int, Pair<Int, Long>>>): String? {
                    return exitsList.firstOrNull { it.first == hintChain }?.first
                        ?: exitsList.firstOrNull {
                            it.first.substringBefore(" → ").trim().equals(targetProxy, ignoreCase = true)
                        }?.first
                        ?: exitsList.firstOrNull {
                            it.first.equals(targetProxy, ignoreCase = true)
                        }?.first
                }

                val realRightItems = remember(combinedConns, rightMode, selectedChain) {
                    val src = if (selectedChain != null) {
                        combinedConns.filter { it.chainPath == selectedChain || it.chains.contains(selectedChain!!.substringBefore(" → ")) }
                    } else {
                        combinedConns
                    }
                    if (rightMode == 0) {
                        src.groupBy { it.displayHost }.entries.map { (h, list) ->
                            Triple(h, list.firstOrNull()?.process.orEmpty().ifBlank { "Система" }, list)
                        }
                    } else {
                        src.groupBy { it.process.ifBlank { "Система" } }.entries.map { (p, list) ->
                            Triple(p, list.firstOrNull()?.displayHost.orEmpty(), list)
                        }
                    }.sortedWith(
                        compareByDescending<Triple<String, String, List<DesktopConnectionItem>>> { it.third.count { c -> c.isActive } }
                            .thenByDescending { it.third.sumOf { c -> c.download + c.upload } }
                    ).take(45)
                }

                // Автоматически снимаем статус «применено на горячую», как только по новому прокси появился реальный живой трафик
                LaunchedEffect(realRightItems, pendingReroutes, rightMode) {
                    if (pendingReroutes.isEmpty()) return@LaunchedEffect
                    val fulfilledKeys = mutableListOf<String>()
                    pendingReroutes.forEach { (rKey, pr) ->
                        if (!pr.appliedHot) return@forEach
                        val matchesMode = (rightMode == 1 && pr.isProcess) || (rightMode == 0 && !pr.isProcess)
                        if (!matchesMode) return@forEach
                        val real = realRightItems.firstOrNull {
                            ((if (rightMode == 1) "p:" else "h:") + it.first.trim()) == rKey
                        }
                        if (real != null && real.third.any { c ->
                                c.isActive && c.chainPath.substringBefore(" → ").trim().equals(pr.newTargetProxy, ignoreCase = true)
                            }
                        ) {
                            fulfilledKeys.add(rKey)
                        }
                    }
                    fulfilledKeys.forEach { controller.dismissTopologyReroute(it) }
                }

                // Единый список правой колонки:
                // 1) если перетаскиваемый блок исчез из списка — переносим его наверх как симулированный с сохранением его ключа rKey!
                // 2) далее симулированные адреса и временно закреплённые только что переназначенные узлы
                // 3) далее реальные активные/недавние соединения
                // Triple(rowTriple, simRoute, overrideKeyAndFlags) где overrideKeyAndFlags = Triple(key, isPinnedDragSim, appliedReroute)
                val rightItems = remember(
                    activeSimRoutes,
                    realRightItems,
                    selectedChain,
                    rightMode,
                    pendingReroutes,
                    dragFromSide,
                    dragFromKey,
                    draggedRightTarget,
                    draggedRightIsProcess,
                    draggedRightOldChains,
                    controller.configYaml,
                    controller.settings.routingMode,
                    controller.settings.globalSelectedGroup,
                    controller.settings.globalProxyChain,
                    controller.liveProxyGroups
                ) {
                    val filteredSims = if (selectedChain != null) {
                        val selHead = selectedChain!!.substringBefore(" → ").trim()
                        activeSimRoutes.filter { sim ->
                            val full = sim.resolvedChain.joinToString(" → ")
                            full.equals(selectedChain, ignoreCase = true) ||
                                sim.targetProxy.equals(selHead, ignoreCase = true) ||
                                sim.resolvedChain.any { it.equals(selHead, ignoreCase = true) }
                        }
                    } else {
                        activeSimRoutes
                    }
                    val simEntries = filteredSims.map { sim ->
                        Triple(
                            Triple(sim.address, sim.ruleText, emptyList<DesktopConnectionItem>()),
                            sim as DesktopSimulatedRoute?,
                            Triple("sim:" + sim.address.trim(), false, null as DesktopTopologyPendingReroute?)
                        )
                    }
                    val realEntries = realRightItems.map { item ->
                        val k = (if (rightMode == 1) "p:" else "h:") + item.first.trim()
                        Triple(item, null as DesktopSimulatedRoute?, Triple(k, false, pendingReroutes[k]))
                    }
                    val existingKeys = (simEntries.map { it.third.first } + realEntries.map { it.third.first }).toHashSet()

                    // Если перетаскиваемый блок исчез во время перетаскивания — удерживаем его наверху как симулированный с тем же ключом!
                    val pinnedDragList = if (dragFromSide == 1 && !dragFromKey.isNullOrBlank() && dragFromKey !in existingKeys && !draggedRightTarget.isNullOrBlank()) {
                        val dKey = dragFromKey!!
                        val dVal = draggedRightTarget!!
                        val simRouteForPinned = if (!draggedRightIsProcess) {
                            DesktopYamlHelper.simulateRoute(
                                yaml = controller.configYaml,
                                rawAddress = dVal,
                                routingMode = controller.settings.routingMode,
                                globalGroup = controller.settings.globalSelectedGroup,
                                globalChain = controller.settings.globalProxyChain,
                                liveGroups = controller.liveProxyGroups
                            )
                        } else {
                            val fallbackChain = draggedRightOldChains.firstOrNull().orEmpty().ifBlank { "DIRECT" }
                            DesktopSimulatedRoute(
                                address = dVal,
                                targetProxy = fallbackChain.substringBefore(" → ").trim().ifBlank { "DIRECT" },
                                resolvedChain = fallbackChain.split("→").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("DIRECT") },
                                ruleText = "Удерживается при перетаскивании"
                            )
                        }
                        existingKeys.add(dKey)
                        listOf(
                            Triple(
                                Triple(dVal, simRouteForPinned.ruleText, emptyList<DesktopConnectionItem>()),
                                simRouteForPinned as DesktopSimulatedRoute?,
                                Triple(dKey, true, pendingReroutes[dKey])
                            )
                        )
                    } else emptyList()

                    // Только что переназначенные на горячую узлы, чьи старые соединения закрылись (чтобы новая связь сразу была видна в топологии)
                    val pinnedAppliedEntries = pendingReroutes.values
                        .filter { pr ->
                            pr.appliedHot &&
                                pr.rightKey !in existingKeys &&
                                ((rightMode == 1 && pr.isProcess) || (rightMode == 0 && !pr.isProcess))
                        }
                        .map { pr ->
                            val chainParts = pr.newLeftChainHint.split("→").map { it.trim() }.filter { it.isNotEmpty() }
                                .ifEmpty { listOf(pr.newTargetProxy) }
                            val syntheticSim = DesktopSimulatedRoute(
                                address = pr.targetValue,
                                targetProxy = pr.newTargetProxy,
                                resolvedChain = chainParts,
                                ruleText = pr.summary.ifBlank { "Перенаправлено → ${pr.newTargetProxy}" }
                            )
                            Triple(
                                Triple(pr.targetValue, syntheticSim.ruleText, emptyList<DesktopConnectionItem>()),
                                syntheticSim as DesktopSimulatedRoute?,
                                Triple(pr.rightKey, false, pr)
                            )
                        }

                    pinnedDragList + simEntries + pinnedAppliedEntries + realEntries
                }

                var boxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                val leftCoords = remember { mutableStateMapOf<String, LayoutCoordinates>() }
                val rightCoords = remember { mutableStateMapOf<String, LayoutCoordinates>() }

                LaunchedEffect(exits, dragFromKey) {
                    val valid = exits.map { it.first }.toHashSet()
                    if (dragFromSide == 0 && dragFromKey != null) valid.add(dragFromKey!!)
                    leftCoords.keys.toList().forEach { k -> if (k !in valid) leftCoords.remove(k) }
                }
                LaunchedEffect(rightItems, dragFromKey) {
                    val valid = rightItems.map { it.third.first }.toHashSet()
                    if (dragFromSide == 1 && dragFromKey != null) valid.add(dragFromKey!!)
                    rightCoords.keys.toList().forEach { k -> if (k !in valid) rightCoords.remove(k) }
                }

                val shimmerTransition = rememberInfiniteTransition(label = "desktop_topo_shimmer")
                val shimmerAlpha by shimmerTransition.animateFloat(
                    initialValue = 0.30f,
                    targetValue = 1.0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 820, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "desktop_topo_shimmer_alpha"
                )

                val latestExits by rememberUpdatedState(exits)
                val latestRightItems by rememberUpdatedState(rightItems)
                val latestBoxCoords by rememberUpdatedState(boxCoords)
                val latestRightMode by rememberUpdatedState(rightMode)
                val densityPx = LocalDensity.current.density

                fun findOppositeHitKey(fromSide: Int, pointerInBox: Offset): String? {
                    val parent = latestBoxCoords?.takeIf { it.isAttached } ?: return null
                    val map = if (fromSide == 0) rightCoords else leftCoords
                    val validKeys = if (fromSide == 0) {
                        latestRightItems.map { it.third.first }.toHashSet()
                    } else {
                        latestExits.map { it.first }.toHashSet()
                    }
                    val pad = 10f * densityPx
                    var bestKey: String? = null
                    var bestDist = Float.MAX_VALUE
                    map.forEach { (k, c) ->
                        if (k !in validKeys || !c.isAttached) return@forEach
                        val tl = parent.localPositionOf(c, Offset.Zero)
                        val w = c.size.width.toFloat()
                        val h = c.size.height.toFloat()
                        if (pointerInBox.x in (tl.x - pad * 2f)..(tl.x + w + pad * 2f) &&
                            pointerInBox.y in (tl.y - pad)..(tl.y + h + pad)
                        ) {
                            val cy = tl.y + h / 2f
                            val d = kotlin.math.abs(pointerInBox.y - cy)
                            if (d < bestDist) {
                                bestDist = d
                                bestKey = k
                            }
                        }
                    }
                    return bestKey
                }

                fun commitTopologyDropByKey(
                    fromSide: Int,
                    fromKey: String,
                    toKey: String,
                    fallbackRightTarget: String?,
                    fallbackRightIsProc: Boolean,
                    fallbackOldChains: Set<String>
                ) {
                    val leftKey = if (fromSide == 0) fromKey else toKey
                    val rightKey = if (fromSide == 0) toKey else fromKey
                    val leftChain = latestExits.firstOrNull { it.first == leftKey }?.first ?: leftKey
                    if (leftChain.isBlank()) return
                    val rightMatch = latestRightItems.firstOrNull { it.third.first == rightKey }
                    val isProc: Boolean
                    val rawTargetVal: String
                    val oldChains: Set<String>
                    if (rightMatch != null) {
                        val rightEntry = rightMatch.first
                        val simRoute = rightMatch.second
                        val isDragPinned = rightMatch.third.second
                        isProc = when {
                            isDragPinned -> fallbackRightIsProc
                            rightKey.startsWith("sim:") -> false
                            rightKey.startsWith("p:") -> true
                            rightKey.startsWith("h:") -> false
                            simRoute != null -> false
                            else -> latestRightMode == 1
                        }
                        rawTargetVal = rightEntry.first.trim()
                        oldChains = when {
                            isDragPinned -> fallbackOldChains
                            simRoute != null -> setOf(simRoute.resolvedChain.joinToString(" → "))
                            else -> rightEntry.third.map { it.chainPath }.toSet()
                        }
                    } else if (!fallbackRightTarget.isNullOrBlank()) {
                        isProc = fallbackRightIsProc
                        rawTargetVal = fallbackRightTarget.trim()
                        oldChains = fallbackOldChains
                    } else {
                        return
                    }
                    if (rawTargetVal.isEmpty() || (isProc && (rawTargetVal == "Система" || rawTargetVal == "Система / DNS"))) return
                    controller.rerouteFromTopology(
                        rightKey = rightKey,
                        targetValue = rawTargetVal,
                        isProcess = isProc,
                        oldChainPaths = oldChains,
                        newLeftChain = leftChain
                    )
                }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // График скорости за последние 60 секунд (↓ / ↑) с сеткой, шкалой скорости и паузой
                    DesktopLiveSpeedChartCard(
                        history = controller.speedHistory,
                        currentDownBps = snap.downSpeed,
                        currentUpBps = snap.upSpeed,
                        paused = controller.speedHistoryPaused,
                        onTogglePause = { controller.speedHistoryPaused = !controller.speedHistoryPaused },
                        onReset = { controller.speedHistory = emptyList() },
                        palette = palette
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Маршруты и прокси (${exits.size}) → Цели трафика (${rightItems.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0 to "Адреса", 1 to "Приложения").forEach { (rm, lbl) ->
                                    val act = rightMode == rm
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (act) palette.primary else palette.editorBg)
                                            .clickable { rightMode = rm }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textSecondary) }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(
                                    true to "Активные + Недавние (${snap.connections.size + snap.closedConnections.size})",
                                    false to "Только активные (${snap.connections.size})"
                                ).forEach { (incClosed, lbl) ->
                                    val act = includeRecentClosed == incClosed
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (act) palette.primarySoftBg else palette.editorBg)
                                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                            .clickable { includeRecentClosed = incClosed }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text(lbl, fontSize = 10.sp, color = if (act) palette.primary else palette.textSecondary) }
                                }
                            }
                            // Кнопка списка симуляций соединений + переключатель Вкл/Выкл прямо рядом
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (simTargets.isNotEmpty()) palette.primarySoftBg else palette.editorBg)
                                        .border(
                                            1.dp,
                                            if (simTargets.isNotEmpty()) palette.primary else palette.border,
                                            RoundedCornerShape(5.dp)
                                        )
                                        .clickable { showSimManagerDialog = true }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        "◎ Симуляция (${simTargets.size})",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (simTargets.isNotEmpty()) palette.primary else palette.textPrimary
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (simEnabled) palette.successSoftBg else palette.editorBg)
                                        .border(
                                            1.dp,
                                            if (simEnabled) palette.success else palette.border,
                                            RoundedCornerShape(5.dp)
                                        )
                                        .clickable {
                                            controller.updateSettings(
                                                controller.settings.copy(topologySimEnabled = !simEnabled)
                                            )
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        if (simEnabled) "Вкл" else "Выкл",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (simEnabled) palette.success else palette.textMuted
                                    )
                                }
                            }
                            if (selectedChain != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.warning.copy(alpha = 0.14f))
                                        .border(1.dp, palette.warning, RoundedCornerShape(5.dp))
                                        .clickable { selectedChain = null }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Фильтр: $selectedChain ✕", fontSize = 10.sp, color = palette.warning)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.danger.copy(alpha = 0.14f))
                                    .border(1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                    .clickable { controller.coreClient.closeAllConnections() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("Сбросить соед.", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.danger)
                            }
                        }

                        if (isRulesMode) {
                            val dragPreviewText = if (dragFromSide != -1 && dragFromKey != null) {
                                val srcLabel = if (dragFromSide == 0) {
                                    dragFromKey!!.substringBefore(" → ").trim()
                                } else {
                                    rightItems.firstOrNull { it.third.first == dragFromKey }?.first?.first
                                        ?: draggedRightTarget.orEmpty()
                                }
                                val dstLabel = dragHoverOppositeKey?.let { hKey ->
                                    if (dragFromSide == 0) rightItems.firstOrNull { it.third.first == hKey }?.first?.first
                                    else hKey.substringBefore(" → ").trim()
                                }
                                if (!dstLabel.isNullOrBlank()) "⇄ Назначить правило: $srcLabel ↔ $dstLabel"
                                else "⇄ Перетащите к противоположному узлу: $srcLabel → …"
                            } else null
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = dragPreviewText
                                        ?: controller.topologyRerouteNotice.takeIf { it.isNotBlank() }?.let { "✓ $it" }
                                        ?: "⇄ Режим Rules: перетащите прокси/группу ↔ адрес (или приложение), чтобы изменить или добавить правило",
                                    fontSize = 10.sp,
                                    color = when {
                                        dragPreviewText != null -> palette.primary
                                        controller.topologyRerouteNotice.isNotBlank() -> palette.success
                                        else -> palette.textMuted
                                    },
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (controller.topologyRerouteNotice.isNotBlank() && dragPreviewText == null) {
                                    Text(
                                        text = "✕",
                                        fontSize = 10.sp,
                                        color = palette.textMuted,
                                        modifier = Modifier.clickable { controller.topologyRerouteNotice = "" }.padding(start = 6.dp)
                                    )
                                }
                            }
                        }

                        if (!controller.running && combinedConns.isEmpty() && activeSimRoutes.isEmpty()) {
                            Text(
                                "Роутер сейчас остановлен — слева показаны прокси и группы из текущего config.yaml. Нажмите «Запустить роутер» или добавьте адреса в «◎ Симуляция», чтобы проверить маршруты.",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }

                        // Авто-расширяемый блок схемы без фиксированной высоты и без обрезки
                        val topoProxyColors = LocalDesktopProxyColors.current
                        fun chainPrimaryColor(chainStr: String): Color {
                            val rawToken = chainStr.split("→").map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: chainStr
                            val token = when {
                                rawToken.startsWith("Цепочка ·") || rawToken.startsWith("Цепочка:") -> rawToken
                                    .removePrefix("Цепочка ·").removePrefix("Цепочка:").trim()
                                    .replace(Regex("\\s+#\\d+$"), "")
                                    .split("»").map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: rawToken
                                rawToken.startsWith("Приоритет ·") || rawToken.startsWith("Приоритет:") -> rawToken
                                    .removePrefix("Приоритет ·").removePrefix("Приоритет:").trim()
                                    .replace(Regex("\\s+#\\d+$"), "")
                                    .split("|").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: rawToken
                                else -> rawToken
                            }
                            return DesktopProxyColorPalette.colorFor(token, topoProxyColors, palette.isDark)
                        }
                        Box(modifier = Modifier.fillMaxWidth().onGloballyPositioned { boxCoords = it }) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val parent = boxCoords?.takeIf { it.isAttached } ?: return@Canvas
                                val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(9f * density, 7f * density), 0f)
                                val simDashEffect = PathEffect.dashPathEffect(floatArrayOf(11f * density, 5f * density), 0f)

                                fun buildBezier(start: Offset, end: Offset): Path {
                                    val dx = kotlin.math.abs(end.x - start.x).coerceAtLeast(18f * density)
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

                                // Определяем заменяемые связи прямо во время перетаскивания (по стабильному ключу)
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
                                val maxConnWeight = rightItems
                                    .filter { it.second == null }
                                    .flatMap { it.first.third.groupBy { c -> c.chainPath }.values }
                                    .maxOfOrNull { list ->
                                        list.sumOf { it.download + it.upload }.coerceAtLeast(1L) + list.count { it.isActive } * 4096L
                                    }?.coerceAtLeast(1L) ?: 1L

                                // 1. Связи (симулированные / применённые / реальные)
                                rightItems.forEach { (rowTriple, simRoute, meta) ->
                                    val (_, _, conns) = rowTriple
                                    val (rKey, _, _) = meta
                                    val rChild = rightCoords[rKey]?.takeIf { it.isAttached } ?: return@forEach
                                    val end = parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                                    val pending = pendingReroutes[rKey]
                                    if (simRoute != null) {
                                        val lKey = if (pending != null && pending.appliedHot) {
                                            findLeftKeyForTarget(pending.newTargetProxy, pending.newLeftChainHint, exits)
                                        } else {
                                            findSimLeftKey(simRoute, exits)
                                        }
                                        if (lKey != null) {
                                            val lChild = leftCoords[lKey]?.takeIf { it.isAttached } ?: return@forEach
                                            val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                                            val path = buildBezier(start, end)
                                            val simCol = chainPrimaryColor(lKey)
                                            val isConfirmedApplied = pending != null && pending.appliedHot
                                            drawPath(
                                                path = path,
                                                color = simCol.copy(alpha = 0.24f),
                                                style = Stroke(width = 5.4f * density, cap = StrokeCap.Round)
                                            )
                                            drawPath(
                                                path = path,
                                                color = simCol.copy(alpha = 0.96f),
                                                style = Stroke(
                                                    width = 2.4f * density,
                                                    cap = StrokeCap.Round,
                                                    pathEffect = if (isConfirmedApplied) null else simDashEffect
                                                )
                                            )
                                            drawCircle(simCol, radius = 3.5f * density, center = start)
                                            drawCircle(simCol, radius = 3.5f * density, center = end)
                                        }
                                        return@forEach
                                    }
                                    conns.groupBy { it.chainPath }.forEach { (ch, chConns) ->
                                        val chProxyRoot = ch.substringBefore(" → ").trim()
                                        val isOldSuperseded = pending != null && (
                                            ch in pending.oldChainPaths ||
                                                !chProxyRoot.equals(pending.newTargetProxy, ignoreCase = true)
                                            )
                                        // Если перенаправление уже применено на горячую — не рисуем старую линию, чтобы не путать пользователя
                                        if (pending != null && pending.appliedHot && isOldSuperseded) return@forEach
                                        val lChild = leftCoords[ch]?.takeIf { it.isAttached } ?: return@forEach
                                        val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                                        val path = buildBezier(start, end)
                                        val baseCol = chainPrimaryColor(ch)
                                        val activeCnt = chConns.count { it.isActive }
                                        val hasLive = activeCnt > 0
                                        val linkBytes = chConns.sumOf { it.download + it.upload }
                                        val weight = ((linkBytes.coerceAtLeast(1L) + activeCnt * 4096L).toFloat() / maxConnWeight.toFloat()).coerceIn(0f, 1f)
                                        val strokePx = if (hasLive) {
                                            (1.6f + weight * 1.1f) * density
                                        } else {
                                            1.2f * density
                                        }
                                        val isBeingReplacedOnDrag = activeDragRightKey != null &&
                                            rKey == activeDragRightKey &&
                                            (activeDragTargetProxy == null || !chProxyRoot.equals(activeDragTargetProxy, ignoreCase = true))
                                        when {
                                            isBeingReplacedOnDrag -> {
                                                drawPath(
                                                    path = path,
                                                    color = baseCol.copy(alpha = (0.18f + shimmerAlpha * 0.34f).coerceIn(0f, 1f)),
                                                    style = Stroke(width = 6.2f * density, cap = StrokeCap.Round)
                                                )
                                                drawPath(
                                                    path = path,
                                                    color = baseCol.copy(alpha = (0.35f + shimmerAlpha * 0.65f).coerceIn(0f, 1f)),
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
                                                    color = baseCol.copy(alpha = 0.85f),
                                                    style = Stroke(
                                                        width = strokePx.coerceAtMost(2.2f * density),
                                                        cap = StrokeCap.Round,
                                                        pathEffect = dashedEffect
                                                    )
                                                )
                                            }
                                            else -> {
                                                val lineColor = if (hasLive) baseCol.copy(alpha = 0.82f) else baseCol.copy(alpha = 0.36f)
                                                drawPath(path, lineColor, style = Stroke(width = strokePx, cap = StrokeCap.Round))
                                            }
                                        }
                                    }
                                }

                                // 2. Новые перенаправленные связи (мерцающая белая до перезапуска; акцентная подтверждённая после горячего применения)
                                if (pendingReroutes.isNotEmpty()) {
                                    rightItems.forEach { (_, simRoute, meta) ->
                                        if (simRoute != null) return@forEach // уже нарисовано в шаге 1
                                        val rKey = meta.first
                                        val pending = pendingReroutes[rKey] ?: return@forEach
                                        val rChild = rightCoords[rKey]?.takeIf { it.isAttached } ?: return@forEach
                                        val lKey = findLeftKeyForTarget(pending.newTargetProxy, pending.newLeftChainHint, exits) ?: return@forEach
                                        val lChild = leftCoords[lKey]?.takeIf { it.isAttached } ?: return@forEach
                                        val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                                        val end = parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                                        val path = buildBezier(start, end)
                                        if (pending.appliedHot) {
                                            val col = chainPrimaryColor(lKey)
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
                                            drawPath(path, haloColor, style = Stroke(width = 5.2f * density, cap = StrokeCap.Round))
                                            drawPath(path, Color.White.copy(alpha = shimmerAlpha), style = Stroke(width = 2.6f * density, cap = StrokeCap.Round))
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
                                    drawPath(previewPath, haloCol, style = Stroke(width = 5.5f * density, cap = StrokeCap.Round))
                                    drawPath(previewPath, Color.White.copy(alpha = 0.96f), style = Stroke(width = 2.6f * density, cap = StrokeCap.Round))
                                    drawCircle(Color.White, radius = 4.2f * density, center = liveStartPos)
                                    drawCircle(Color.White, radius = 4.6f * density, center = snappedEnd)
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                Column(modifier = Modifier.weight(0.38f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    exits.forEach { (chain, totalCnt, activeAndBytes) ->
                                        key(chain) {
                                            val (activeCnt, totalBytes) = activeAndBytes
                                            val sel = selectedChain == chain
                                            val isDragSource = dragFromSide == 0 && dragFromKey == chain
                                            val isDragHovered = dragFromSide == 1 && dragHoverOppositeKey == chain
                                            val nodeColor = chainPrimaryColor(chain)
                                            val displayChain = if (chain == "ByeDPI" || chain.endsWith("→ ByeDPI")) {
                                                val modeTag = if (controller.settings.isZapretActiveStrategy) "Zapret" else "ByeDPI"
                                                "$chain [$modeTag]"
                                            } else chain
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onGloballyPositioned { leftCoords[chain] = it }
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        when {
                                                            isDragHovered -> palette.primarySoftBg
                                                            isDragSource -> nodeColor.copy(alpha = 0.24f)
                                                            sel -> nodeColor.copy(alpha = 0.18f)
                                                            else -> palette.editorBg
                                                        }
                                                    )
                                                    .border(
                                                        width = if (sel || isDragHovered || isDragSource) 2.dp else 1.dp,
                                                        color = when {
                                                            isDragHovered -> if (palette.isDark) Color.White else palette.primary
                                                            isDragSource -> Color.White.copy(alpha = 0.9f)
                                                            sel -> nodeColor
                                                            activeCnt > 0 -> nodeColor.copy(alpha = 0.7f)
                                                            else -> nodeColor.copy(alpha = 0.35f)
                                                        },
                                                        shape = RoundedCornerShape(6.dp)
                                                    )
                                                    .then(
                                                        if (isRulesMode) {
                                                            Modifier.pointerInput(isRulesMode, chain) {
                                                                detectDragGestures(
                                                                    onDragStart = { localOff ->
                                                                        val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                                        val selfCoord = leftCoords[chain]?.takeIf { it.isAttached }
                                                                        if (parent != null && selfCoord != null) {
                                                                            dragFromSide = 0
                                                                            dragFromKey = chain
                                                                            draggedLeftChain = chain
                                                                            dragStartPos = parent.localPositionOf(selfCoord, Offset(selfCoord.size.width.toFloat(), selfCoord.size.height / 2f))
                                                                            dragCurPos = parent.localPositionOf(selfCoord, localOff)
                                                                            dragHoverOppositeKey = findOppositeHitKey(0, dragCurPos)
                                                                        }
                                                                    },
                                                                    onDrag = { change, dragAmount ->
                                                                        if (dragFromSide == 0 && dragFromKey == chain) {
                                                                            change.consume()
                                                                            val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                                            val selfCoord = leftCoords[chain]?.takeIf { it.isAttached }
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
                                                                            commitTopologyDropByKey(0, sKey, hKey, null, false, emptySet())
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
                                                    .clickable { selectedChain = if (sel) null else chain }
                                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(displayChain, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = nodeColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        text = if (totalCnt > 0) {
                                                            "Акт: $activeCnt / Всего: $totalCnt · ${formatBytesDesktop(totalBytes)}"
                                                        } else {
                                                            "Ожидание трафика (0 соед.)"
                                                        },
                                                        fontSize = 9.sp,
                                                        fontFamily = DesktopMonoFont,
                                                        color = if (activeCnt > 0) palette.success else palette.textMuted
                                                    )
                                                }
                                                if (isRulesMode) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(7.dp)
                                                            .clip(CircleShape)
                                                            .background(if (isDragSource || isDragHovered) Color.White else nodeColor.copy(alpha = 0.85f))
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.weight(0.16f))
                                Column(modifier = Modifier.weight(0.46f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (rightItems.isEmpty()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text("Нет зафиксированных соединений", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                            Text("Откройте любой сайт или добавьте тестовый адрес через «◎ Симуляция» — здесь сразу появятся целевые хосты и линии маршрутов.", fontSize = 10.sp, color = palette.textMuted)
                                        }
                                    }
                                    rightItems.forEach { (rowTriple, simRoute, meta) ->
                                        val (rKey, isPinnedDragSim, appliedObj) = meta
                                        key(rKey) {
                                            val (title, sub, list) = rowTriple
                                            val isSim = simRoute != null
                                            val pending = pendingReroutes[rKey] ?: appliedObj
                                            val isAppliedHot = pending != null && pending.appliedHot
                                            val isPendingRestart = pending != null && !pending.appliedHot
                                            val simAccent = when {
                                                pending != null -> chainPrimaryColor(pending.newLeftChainHint.ifBlank { pending.newTargetProxy })
                                                simRoute != null -> chainPrimaryColor(simRoute.resolvedChain.joinToString(" → "))
                                                else -> palette.primary
                                            }
                                            val activeCnt = list.count { it.isActive }
                                            val totalBytes = list.sumOf { it.download + it.upload }
                                            val liveDown = list.sumOf { it.downSpeed }
                                            val liveUp = list.sumOf { it.upSpeed }
                                            val isProcRow = rKey.startsWith("p:")
                                            val canDragThis = isRulesMode && (isSim || isPinnedDragSim || !(isProcRow && (title == "Система" || title == "Система / DNS")))
                                            val isDragSource = dragFromSide == 1 && dragFromKey == rKey
                                            val isDragHovered = dragFromSide == 0 && dragHoverOppositeKey == rKey
                                            val latestTitle by rememberUpdatedState(title)
                                            val latestList by rememberUpdatedState(list)
                                            val latestSim by rememberUpdatedState(simRoute)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onGloballyPositioned { rightCoords[rKey] = it }
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        when {
                                                            isDragHovered -> palette.primarySoftBg
                                                            isPendingRestart -> palette.warning.copy(alpha = 0.10f)
                                                            isAppliedHot -> simAccent.copy(alpha = 0.14f)
                                                            isSim -> simAccent.copy(alpha = 0.14f)
                                                            else -> palette.editorBg
                                                        }
                                                    )
                                                    .border(
                                                        width = if (isDragHovered || isDragSource || isPendingRestart || isAppliedHot || isSim) 1.8.dp else 1.dp,
                                                        color = when {
                                                            isDragHovered -> if (palette.isDark) Color.White else palette.primary
                                                            isDragSource -> Color.White.copy(alpha = 0.9f)
                                                            isPendingRestart -> Color.White.copy(alpha = shimmerAlpha.coerceAtLeast(0.55f))
                                                            isAppliedHot -> simAccent
                                                            isSim -> simAccent
                                                            activeCnt > 0 -> palette.primary.copy(alpha = 0.45f)
                                                            else -> palette.border
                                                        },
                                                        shape = RoundedCornerShape(6.dp)
                                                    )
                                                    .then(
                                                        if (canDragThis) {
                                                            Modifier.pointerInput(canDragThis, rKey) {
                                                                detectDragGestures(
                                                                    onDragStart = { localOff ->
                                                                        val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                                        val selfCoord = rightCoords[rKey]?.takeIf { it.isAttached }
                                                                        if (parent != null && selfCoord != null) {
                                                                            dragFromSide = 1
                                                                            dragFromKey = rKey
                                                                            draggedRightTarget = latestTitle.trim()
                                                                            draggedRightIsProcess = rKey.startsWith("p:")
                                                                            draggedRightOldChains = latestSim?.let {
                                                                                setOf(it.resolvedChain.joinToString(" → "))
                                                                            } ?: latestList.map { it.chainPath }.toSet()
                                                                            dragStartPos = parent.localPositionOf(selfCoord, Offset(0f, selfCoord.size.height / 2f))
                                                                            dragCurPos = parent.localPositionOf(selfCoord, localOff)
                                                                            dragHoverOppositeKey = findOppositeHitKey(1, dragCurPos)
                                                                        }
                                                                    },
                                                                    onDrag = { change, dragAmount ->
                                                                        if (dragFromSide == 1 && dragFromKey == rKey) {
                                                                            change.consume()
                                                                            val parent = latestBoxCoords?.takeIf { it.isAttached }
                                                                            val selfCoord = rightCoords[rKey]?.takeIf { it.isAttached }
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
                                                                        val snapTarget = draggedRightTarget
                                                                        val snapIsProc = draggedRightIsProcess
                                                                        val snapOld = draggedRightOldChains
                                                                        dragFromSide = -1
                                                                        dragFromKey = null
                                                                        draggedRightTarget = null
                                                                        draggedRightOldChains = emptySet()
                                                                        dragHoverOppositeKey = null
                                                                        if (!sKey.isNullOrBlank() && !hKey.isNullOrBlank()) {
                                                                            commitTopologyDropByKey(1, sKey, hKey, snapTarget, snapIsProc, snapOld)
                                                                        }
                                                                    },
                                                                    onDragCancel = {
                                                                        dragFromSide = -1
                                                                        dragFromKey = null
                                                                        draggedRightTarget = null
                                                                        draggedRightOldChains = emptySet()
                                                                        dragHoverOppositeKey = null
                                                                    }
                                                                )
                                                            }
                                                        } else Modifier
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (canDragThis) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(7.dp)
                                                            .clip(CircleShape)
                                                            .background(
                                                                when {
                                                                    isDragSource || isDragHovered || isPendingRestart -> Color.White
                                                                    isAppliedHot || isSim -> simAccent
                                                                    else -> palette.primary.copy(alpha = 0.75f)
                                                                }
                                                            )
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.weight(1f),
                                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            if (isPinnedDragSim) {
                                                                Text(
                                                                    "◎ СИМ",
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = Color.White,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(4.dp))
                                                                        .background(palette.primary)
                                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                                )
                                                            } else if (isAppliedHot && list.isEmpty()) {
                                                                Text(
                                                                    "✓ НОВ.",
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = Color.White,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(4.dp))
                                                                        .background(simAccent)
                                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                                )
                                                            } else if (isSim) {
                                                                Text(
                                                                    "◎ СИМ",
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = Color.White,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(4.dp))
                                                                        .background(simAccent)
                                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                                )
                                                            }
                                                            Text(
                                                                title,
                                                                fontSize = 11.sp,
                                                                fontWeight = if (isSim || isAppliedHot) FontWeight.Bold else FontWeight.SemiBold,
                                                                color = palette.textPrimary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                        }
                                                        Row(
                                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = when {
                                                                    pending != null -> (if (pending.appliedHot) "✓ → " else "→ ") + pending.newTargetProxy
                                                                    simRoute != null -> "→ ${simRoute.resolvedChain.joinToString(" → ")}"
                                                                    activeCnt > 0 -> "● $activeCnt акт."
                                                                    else -> "закр. (${list.size})"
                                                                },
                                                                fontSize = 9.sp,
                                                                fontFamily = DesktopMonoFont,
                                                                fontWeight = if (pending != null || isSim) FontWeight.Bold else FontWeight.Normal,
                                                                color = when {
                                                                    isPendingRestart -> palette.warning
                                                                    isAppliedHot -> simAccent
                                                                    isSim -> simAccent
                                                                    activeCnt > 0 -> palette.success
                                                                    else -> palette.textMuted
                                                                }
                                                            )
                                                            if (isAppliedHot && list.isEmpty()) {
                                                                Text(
                                                                    text = "✕",
                                                                    fontSize = 9.sp,
                                                                    color = palette.textMuted,
                                                                    modifier = Modifier.clickable { controller.dismissTopologyReroute(rKey) }
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Text(
                                                        text = if (simRoute != null) {
                                                            if (isPinnedDragSim) "Удерживается как симулированный узел" else "Правило: ${simRoute.ruleText}"
                                                        } else {
                                                            buildString {
                                                                append("$sub · ${formatBytesDesktop(totalBytes)}")
                                                                if (liveDown + liveUp > 0L) {
                                                                    append(" · ↓${formatSpeedDesktop(liveDown)} ↑${formatSpeedDesktop(liveUp)}")
                                                                }
                                                            }
                                                        },
                                                        fontSize = 9.sp,
                                                        fontFamily = DesktopMonoFont,
                                                        color = if (isSim || isAppliedHot) palette.textSecondary else palette.textMuted,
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
                            controller.updateSettings(controller.settings.copy(topologySimTargets = next))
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
                                Text("Симуляция соединений (${simTargets.size})", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (simEnabled) palette.successSoftBg else palette.editorBg)
                                        .border(1.dp, if (simEnabled) palette.success else palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            controller.updateSettings(controller.settings.copy(topologySimEnabled = !simEnabled))
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        if (simEnabled) "Показ: Вкл" else "Показ: Выкл",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (simEnabled) palette.success else palette.textMuted
                                    )
                                }
                            }
                        },
                        text = {
                            Column(
                                modifier = Modifier.widthIn(min = 420.dp, max = 560.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Добавьте домены или IP (например, youtube.com, 1.1.1.1). Они отображаются первыми в правой колонке топологии, показывают фактический маршрут по текущему конфигу и сохраняются между перезапусками.",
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
                                        placeholder = { Text("Домен или IP (youtube.com, 1.1.1.1...)", fontSize = 11.sp) },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                                                    addSimTarget()
                                                    true
                                                } else false
                                            }
                                    )
                                    Button(
                                        onClick = { addSimTarget() },
                                        enabled = newSimInput.trim().isNotEmpty(),
                                        modifier = Modifier.height(40.dp)
                                    ) {
                                        Text("+ Добавить", fontSize = 11.sp)
                                    }
                                }
                                if (simTargets.isEmpty()) {
                                    Text(
                                        "Список пуст. Добавьте адреса выше для симуляции маршрутизации.",
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 260.dp)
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
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    "${idx + 1}.",
                                                    fontSize = 11.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = palette.textMuted
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(addr, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                                    if (simRes != null) {
                                                        Text(
                                                            "→ ${simRes.resolvedChain.joinToString(" → ")} · ${simRes.ruleText}",
                                                            fontSize = 10.sp,
                                                            fontFamily = DesktopMonoFont,
                                                            color = palette.primary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                                DesktopTooltipIconButton(
                                                    icon = "↑",
                                                    tooltip = "Переместить выше",
                                                    palette = palette,
                                                    enabled = idx > 0,
                                                    onClick = {
                                                        val mut = simTargets.toMutableList()
                                                        val tmp = mut[idx - 1]
                                                        mut[idx - 1] = mut[idx]
                                                        mut[idx] = tmp
                                                        controller.updateSettings(controller.settings.copy(topologySimTargets = mut))
                                                    }
                                                )
                                                DesktopTooltipIconButton(
                                                    icon = "↓",
                                                    tooltip = "Переместить ниже",
                                                    palette = palette,
                                                    enabled = idx < simTargets.lastIndex,
                                                    onClick = {
                                                        val mut = simTargets.toMutableList()
                                                        val tmp = mut[idx + 1]
                                                        mut[idx + 1] = mut[idx]
                                                        mut[idx] = tmp
                                                        controller.updateSettings(controller.settings.copy(topologySimTargets = mut))
                                                    }
                                                )
                                                DesktopTooltipIconButton(
                                                    icon = "✕",
                                                    tooltip = "Удалить из списка",
                                                    palette = palette,
                                                    contentColor = palette.danger,
                                                    onClick = {
                                                        val next = simTargets.toMutableList().apply { removeAt(idx) }
                                                        controller.updateSettings(controller.settings.copy(topologySimTargets = next))
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (simTargets.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            controller.updateSettings(controller.settings.copy(topologySimTargets = emptyList()))
                                        }
                                    ) {
                                        Text("Сбросить всё", fontSize = 12.sp, color = palette.danger)
                                    }
                                }
                                Button(onClick = { showSimManagerDialog = false }) {
                                    Text("Закрыть", fontSize = 12.sp)
                                }
                            }
                        }
                    )
                }
            }
            2 -> {
                // Аналитика использования трафика в 4 разрезах (Цепочки / Приложения / Хосты / Правила) + список соединений
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "Прокси / цепочки", 1 to "Приложения", 2 to "Хосты", 3 to "Правила", 4 to "Все соединения (${combinedConns.size})").forEach { (idx, lbl) ->
                            val act = usageSlice == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (act) palette.primary else palette.surface)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { usageSlice = idx }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = connSearchText,
                        onValueChange = { connSearchText = it },
                        label = { Text("Фильтр по хосту, приложению или цепочке", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (usageSlice in 0..3) {
                    val groupedStats = remember(combinedConns, usageSlice, connSearchText) {
                        val map = linkedMapOf<String, Triple<Long, Long, Int>>()
                        combinedConns.forEach { c ->
                            val key = when (usageSlice) {
                                0 -> c.chainPath
                                1 -> c.process.ifBlank { "Система" }
                                2 -> c.displayHost
                                else -> c.rule.ifBlank { "MATCH" }
                            }
                            if (connSearchText.isBlank() || key.contains(connSearchText, true)) {
                                val prev = map[key] ?: Triple(0L, 0L, 0)
                                map[key] = Triple(prev.first + c.download, prev.second + c.upload, prev.third + 1)
                            }
                        }
                        map.entries.sortedByDescending { it.value.first + it.value.second }
                    }
                    val totalTraffic = remember(groupedStats) {
                        groupedStats.sumOf { it.value.first + it.value.second }.coerceAtLeast(1L)
                    }
                    val usageProxyColors = LocalDesktopProxyColors.current
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(groupedStats, key = { it.key }) { (title, stats) ->
                            val (dl, ul, count) = stats
                            val share = ((dl + ul).toDouble() / totalTraffic.toDouble()).toFloat().coerceIn(0f, 1f)
                            val barColor = if (usageSlice == 0) {
                                val tok = title.split("→").map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: title
                                DesktopProxyColorPalette.colorFor(tok, usageProxyColors, palette.isDark)
                            } else palette.primary
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (usageSlice == 0) barColor.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isCompact) {
                                    Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = DesktopMonoFont, color = if (usageSlice == 0) barColor else palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "↓${formatBytesDesktop(dl)} · ↑${formatBytesDesktop(ul)} · $count соед. (${(share * 100).toInt()}%)",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = barColor
                                    )
                                } else {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = DesktopMonoFont, color = if (usageSlice == 0) barColor else palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(
                                            text = "↓${formatBytesDesktop(dl)} · ↑${formatBytesDesktop(ul)} · $count соед. (${(share * 100).toInt()}%)",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = barColor
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(palette.editorBg)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(share.coerceAtLeast(0.02f))
                                            .fillMaxHeight()
                                            .background(barColor)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val filteredConns = remember(combinedConns, connSearchText) {
                        if (connSearchText.isBlank()) combinedConns
                        else combinedConns.filter {
                            it.displayHost.contains(connSearchText, true) ||
                                it.process.contains(connSearchText, true) ||
                                it.chainPath.contains(connSearchText, true)
                        }
                    }
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(filteredConns, key = { it.id + "_" + it.isActive }) { conn ->
                            if (isCompact) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(8.dp))
                                        .border(1.dp, if (conn.isActive) palette.primary.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = (if (conn.isActive) "● " else "○ ") + "${conn.displayHost}:${conn.dstPort}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = DesktopMonoFont,
                                        color = if (conn.isActive) palette.textPrimary else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text("${conn.process.ifBlank { "Система" }} · ${conn.chainPath} · ${conn.rule}", fontSize = 10.sp, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("↓${formatBytesDesktop(conn.download)} ↑${formatBytesDesktop(conn.upload)}", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                                        if (conn.isActive) {
                                            TextButton(onClick = { controller.coreClient.closeConnection(conn.id) }) {
                                                Text("✕ Закрыть", fontSize = 10.sp, color = palette.danger)
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(8.dp))
                                        .border(1.dp, if (conn.isActive) palette.primary.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = (if (conn.isActive) "● " else "○ ") + "${conn.displayHost}:${conn.dstPort}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = DesktopMonoFont,
                                            color = if (conn.isActive) palette.textPrimary else palette.textSecondary
                                        )
                                        Text("${conn.process.ifBlank { "Система" }} · ${conn.chainPath} · ${conn.rule}", fontSize = 10.sp, color = palette.textMuted)
                                    }
                                    Text("↓${formatBytesDesktop(conn.download)} ↑${formatBytesDesktop(conn.upload)}", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                                    if (conn.isActive) {
                                        TextButton(onClick = { controller.coreClient.closeConnection(conn.id) }) {
                                            Text("✕", fontSize = 11.sp, color = palette.danger)
                                        }
                                    } else {
                                        Text("завершено", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, modifier = Modifier.padding(horizontal = 6.dp))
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
private fun DesktopSettingsTab(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val isCompact = LocalCompactMode.current
    val s = controller.settings
    val scope = rememberCoroutineScope()
    val subTab = controller.settingsSubTab // 0: Профили и синхронизация, 1: Подписки и Geo-базы, 2: Система и тема
    var hexInput by remember(s.accentColorHex) { mutableStateOf(s.accentColorHex) }
    var hexInput2 by remember(s.accentColorHex2) { mutableStateOf(s.accentColorHex2) }
    var syncStatus by remember { mutableStateOf("") }
    var newProfileName by remember { mutableStateOf("") }
    var newSubName by remember { mutableStateOf("") }
    var newSubUrl by remember { mutableStateOf("") }
    var subStatusMsg by remember { mutableStateOf("") }
    var geoBusy by remember { mutableStateOf(false) }
    var geoStatus by remember { mutableStateOf(DesktopStoreManager.geoStatusSummary()) }
    var mixedPortInput by remember(s.mixedPort) { mutableStateOf(s.mixedPort.toString()) }
    var deviceNameInput by remember(s.deviceName) { mutableStateOf(s.deviceName) }
    var osAutoStartStatus by remember { mutableStateOf("") }
    var osAutoStartBusy by remember { mutableStateOf(false) }

    LaunchedEffect(subTab) {
        if (subTab == 2) {
            val actual = withContext(Dispatchers.IO) { DesktopAutoStartManager.isEnabled() }
            if (actual != s.autoStartWithOs) {
                controller.updateSettings(s.copy(autoStartWithOs = actual))
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Переключатель 3 подвкладок Настроек (адаптивный, как на Android)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to (if (isCompact) "Профили и синк" else "Профили и синхронизация"),
                1 to (if (isCompact) "Подписки и Geo" else "Подписки и Geo-базы"),
                2 to (if (isCompact) "Система и тема" else "Система и оформление")
            ).forEach { (idx, title) ->
                val active = subTab == idx
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) palette.secondaryActionBrush else SolidColor(palette.surface))
                        .border(1.dp, if (active) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(7.dp))
                        .clickable { controller.settingsSubTab = idx }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(title, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.secondaryActionContent else palette.textPrimary)
                }
            }
        }

        when (subTab) {
            0 -> {
                // Управление профилями (создание, переключение, дублирование, удаление)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Коллекция профилей (${controller.profiles.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    val createProfileAction = {
                        val id = "prof-" + System.currentTimeMillis()
                        val entry = DesktopProfileEntry(id, newProfileName.trim(), controller.configYaml)
                        val updated = controller.profiles + entry
                        controller.profiles = updated
                        DesktopStoreManager.saveProfiles(updated)
                        controller.switchProfile(id)
                        newProfileName = ""
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = newProfileName,
                                onValueChange = { newProfileName = it },
                                label = { Text("Название нового профиля", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = newProfileName.isNotBlank(),
                                onClick = createProfileAction,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("+ Создать из текущего YAML", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newProfileName,
                                onValueChange = { newProfileName = it },
                                label = { Text("Название нового профиля", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = newProfileName.isNotBlank(),
                                onClick = createProfileAction
                            ) { Text("+ Создать из текущего YAML", fontSize = 11.sp) }
                        }
                    }

                    var editingProfileMeta by remember { mutableStateOf<DesktopProfileEntry?>(null) }
                    var metaNameInput by remember { mutableStateOf("") }
                    var metaDevicesInput by remember { mutableStateOf("") }
                    var metaTriggerChoice by remember { mutableStateOf("any") }
                    var metaSsidsInput by remember { mutableStateOf("") }

                    controller.profiles.forEach { prof ->
                        val active = prof.id == s.activeProfileId
                        val isPinnedHere = prof.deviceNames.any { it.equals(s.deviceName, ignoreCase = true) }
                        val triggerBadge = when (prof.networkTrigger.lowercase(Locale.US)) {
                            "wifi" -> if (prof.wifiSsids.isNotEmpty()) "Wi-Fi (${prof.wifiSsids.joinToString(", ")})" else "Wi-Fi"
                            "mobile" -> "Мобильная сеть"
                            else -> ""
                        }
                        val metaSubLine = buildString {
                            append("ID: ${prof.id} · ${prof.configYaml.length} байт")
                            if (prof.deviceNames.isNotEmpty()) append(" · ★ ${prof.deviceNames.joinToString(", ")}")
                            if (triggerBadge.isNotEmpty()) append(" · 📡 $triggerBadge")
                        }
                        val togglePinAction = {
                            val updatedList = controller.profiles.map { p ->
                                if (p.id == prof.id) {
                                    val nextDevs = if (isPinnedHere) {
                                        p.deviceNames.filterNot { it.equals(s.deviceName, ignoreCase = true) }
                                    } else {
                                        (p.deviceNames + s.deviceName).distinct()
                                    }
                                    p.copy(deviceNames = nextDevs)
                                } else p
                            }
                            controller.profiles = updatedList
                            DesktopStoreManager.saveProfiles(updatedList)
                        }
                        val openMetaEditor = {
                            editingProfileMeta = prof
                            metaNameInput = prof.name
                            metaDevicesInput = prof.deviceNames.joinToString(", ")
                            metaTriggerChoice = prof.networkTrigger.ifBlank { "any" }
                            metaSsidsInput = prof.wifiSsids.joinToString(", ")
                        }
                        if (isCompact) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (active) palette.primarySoftBg else palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column {
                                    Text(prof.name + (if (active) " (активен)" else ""), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(metaSubLine, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!active) {
                                        Button(onClick = {
                                            controller.switchProfile(prof.id)
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }) { Text("Активировать", fontSize = 11.sp) }
                                    }
                                    OutlinedButton(onClick = togglePinAction) {
                                        Text(if (isPinnedHere) "★ Закреплён" else "☆ Закрепить за ПК", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = openMetaEditor) { Text("⚙ Параметры", fontSize = 11.sp) }
                                    OutlinedButton(onClick = {
                                        val dupId = "prof-" + System.currentTimeMillis()
                                        val dup = prof.copy(id = dupId, name = "${prof.name} (копия)")
                                        val updated = controller.profiles + dup
                                        controller.profiles = updated
                                        DesktopStoreManager.saveProfiles(updated)
                                    }) { Text("Дублировать", fontSize = 11.sp) }
                                    if (controller.profiles.size > 1) {
                                        TextButton(onClick = {
                                            val updated = controller.profiles.filterNot { it.id == prof.id }
                                            controller.profiles = updated
                                            DesktopStoreManager.saveProfiles(updated)
                                            if (active) controller.switchProfile(updated.first().id)
                                        }) { Text("✕ Удалить", fontSize = 11.sp, color = palette.danger) }
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (active) palette.primarySoftBg else palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(prof.name + (if (active) " (активен)" else ""), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(metaSubLine, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!active) {
                                        Button(onClick = {
                                            controller.switchProfile(prof.id)
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }) { Text("Активировать", fontSize = 11.sp) }
                                    }
                                    OutlinedButton(onClick = togglePinAction) {
                                        Text(if (isPinnedHere) "★ На этом ПК" else "☆ Закрепить", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = openMetaEditor) { Text("⚙", fontSize = 11.sp) }
                                    OutlinedButton(onClick = {
                                        val dupId = "prof-" + System.currentTimeMillis()
                                        val dup = prof.copy(id = dupId, name = "${prof.name} (копия)")
                                        val updated = controller.profiles + dup
                                        controller.profiles = updated
                                        DesktopStoreManager.saveProfiles(updated)
                                    }) { Text("Дублировать", fontSize = 11.sp) }
                                    if (controller.profiles.size > 1) {
                                        TextButton(onClick = {
                                            val updated = controller.profiles.filterNot { it.id == prof.id }
                                            controller.profiles = updated
                                            DesktopStoreManager.saveProfiles(updated)
                                            if (active) controller.switchProfile(updated.first().id)
                                        }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                    }
                                }
                            }
                        }
                    }

                    editingProfileMeta?.let { targetProf ->
                        AlertDialog(
                            onDismissRequest = { editingProfileMeta = null },
                            title = { Text("Параметры профиля «${targetProf.name}»", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = metaNameInput,
                                        onValueChange = { metaNameInput = it },
                                        label = { Text("Название профиля", fontSize = 10.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = metaDevicesInput,
                                        onValueChange = { metaDevicesInput = it },
                                        label = { Text("Привязанные устройства (через запятую, например: ${s.deviceName}, Phone)", fontSize = 10.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text("Автопереключение по типу сети (для синхронизации с Android):", fontSize = 11.sp, color = palette.textSecondary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("any" to "Любая сеть", "wifi" to "Только Wi-Fi", "mobile" to "Мобильная сеть").forEach { (k, lbl) ->
                                            val act = metaTriggerChoice.equals(k, ignoreCase = true)
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (act) palette.primary else palette.editorBg)
                                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                    .clickable { metaTriggerChoice = k }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                            ) {
                                                Text(lbl, fontSize = 11.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                                            }
                                        }
                                    }
                                    if (metaTriggerChoice.equals("wifi", ignoreCase = true)) {
                                        OutlinedTextField(
                                            value = metaSsidsInput,
                                            onValueChange = { metaSsidsInput = it },
                                            label = { Text("Wi-Fi SSID (через запятую, пусто = любой Wi-Fi)", fontSize = 10.sp) },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { editingProfileMeta = null }) { Text("Отмена") }
                                    Button(
                                        enabled = metaNameInput.isNotBlank(),
                                        onClick = {
                                            val devs = metaDevicesInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                            val ssids = metaSsidsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                            val updatedList = controller.profiles.map { p ->
                                                if (p.id == targetProf.id) {
                                                    p.copy(
                                                        name = metaNameInput.trim(),
                                                        deviceNames = devs,
                                                        networkTrigger = metaTriggerChoice,
                                                        wifiSsids = ssids
                                                    )
                                                } else p
                                            }
                                            controller.profiles = updatedList
                                            DesktopStoreManager.saveProfiles(updatedList)
                                            editingProfileMeta = null
                                        }
                                    ) { Text("Сохранить") }
                                }
                            }
                        )
                    }
                }

                // Упрощённая синхронизация через единый JSON-файл + Экспорт в Загрузки / Импорт JSON
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Синхронизация и бэкап (JSON)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                            Text(
                                text = "Включите или остановите синхронизацию без удаления пути к файлу. Когда выключено — файл не читается и не перезаписывается.",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (s.autoSyncEnabled) "Вкл" else "Остановлена",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    s.autoSyncFilePath.isBlank() -> palette.textMuted
                                    !s.autoSyncEnabled -> palette.warning
                                    controller.syncLastError.isNotBlank() -> palette.danger
                                    else -> palette.success
                                }
                            )
                            Switch(
                                checked = s.autoSyncEnabled,
                                onCheckedChange = { enabled ->
                                    controller.resetSyncTracking()
                                    controller.updateSettings(s.copy(autoSyncEnabled = enabled), save = true, writeSync = false)
                                    syncStatus = if (enabled) {
                                        if (s.autoSyncFilePath.isNotBlank()) "Синхронизация включена" else "Синхронизация включена — укажите путь к файлу"
                                    } else {
                                        "Синхронизация остановлена (путь сохранён)"
                                    }
                                }
                            )
                        }
                    }
                    Text(
                        text = "Укажите путь к общему JSON-файлу (например, в Syncthing / OneDrive / Яндекс.Диск). Локальные изменения сохраняются в файл автоматически, а внешние подтягиваются без автоперезапуска.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    val pickSyncFile = {
                        val initialDir = s.autoSyncFilePath.trim().takeIf { it.isNotEmpty() }
                            ?.let { runCatching { File(it).parentFile }.getOrNull() }
                            ?.takeIf { it.exists() && it.isDirectory }
                            ?: DesktopDirs.dataDir
                        val chooser = JFileChooser(initialDir).apply {
                            selectedFile = if (s.autoSyncFilePath.isNotBlank()) {
                                File(s.autoSyncFilePath.trim())
                            } else {
                                File(DesktopDirs.dataDir, "mwExtendedRoutes-sync.json")
                            }
                            fileFilter = FileNameExtensionFilter("JSON", "json")
                        }
                        if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                            val chosenFile = chooser.selectedFile
                            val chosenPath = chosenFile.absolutePath
                            val existsAlready = chosenFile.exists() && chosenFile.isFile
                            controller.resetSyncTracking()
                            controller.updateSettings(
                                s.copy(autoSyncFilePath = chosenPath, autoSyncEnabled = true),
                                save = true,
                                writeSync = !existsAlready
                            )
                            if (existsAlready) {
                                scope.launch(Dispatchers.IO) { controller.checkExternalSyncFile() }
                            }
                            syncStatus = "Назначен файл синхронизации: $chosenPath"
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = s.autoSyncFilePath,
                                onValueChange = {
                                    controller.resetSyncTracking()
                                    controller.updateSettings(s.copy(autoSyncFilePath = it), save = true, writeSync = false)
                                },
                                label = { Text("Путь к JSON-файлу синхронизации", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = pickSyncFile, modifier = Modifier.weight(1f)) { Text("Выбрать файл...", fontSize = 11.sp) }
                                if (s.autoSyncFilePath.isNotBlank()) {
                                    TextButton(onClick = {
                                        controller.resetSyncTracking()
                                        controller.updateSettings(s.copy(autoSyncFilePath = ""), save = true, writeSync = false)
                                        syncStatus = "Путь к файлу синхронизации очищен"
                                    }) { Text("Очистить", fontSize = 11.sp, color = palette.danger) }
                                }
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = s.autoSyncFilePath,
                                onValueChange = {
                                    controller.resetSyncTracking()
                                    controller.updateSettings(s.copy(autoSyncFilePath = it), save = true, writeSync = false)
                                },
                                label = { Text("Путь к JSON-файлу синхронизации", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = pickSyncFile) { Text("Выбрать...", fontSize = 11.sp) }
                            if (s.autoSyncFilePath.isNotBlank()) {
                                TextButton(onClick = {
                                    controller.resetSyncTracking()
                                    controller.updateSettings(s.copy(autoSyncFilePath = ""), save = true, writeSync = false)
                                    syncStatus = "Путь к файлу синхронизации очищен"
                                }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                            }
                        }
                    }
                    // Актуальный полный путь и цветовой статус синхронизации под полем пути
                    val trimmedSyncPath = s.autoSyncFilePath.trim()
                    val resolvedFullSyncPath = remember(trimmedSyncPath) {
                        if (trimmedSyncPath.isEmpty()) "" else runCatching { File(trimmedSyncPath).absolutePath }.getOrDefault(trimmedSyncPath)
                    }
                    val (syncLineText, syncLineColor) = when {
                        resolvedFullSyncPath.isEmpty() -> {
                            "Файл синхронизации не подключён" to palette.textMuted
                        }
                        !s.autoSyncEnabled -> {
                            "Синхронизация остановлена: $resolvedFullSyncPath" to palette.warning
                        }
                        controller.syncLastError.isNotBlank() -> {
                            "Ошибка синхронизации (${controller.syncLastError}): $resolvedFullSyncPath" to palette.danger
                        }
                        else -> {
                            "Синхронизация подключена: $resolvedFullSyncPath" to palette.success
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (resolvedFullSyncPath.isEmpty()) palette.editorBg else syncLineColor.copy(alpha = 0.12f)
                            )
                            .border(
                                1.dp,
                                if (resolvedFullSyncPath.isEmpty()) palette.border else syncLineColor.copy(alpha = 0.55f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = syncLineText,
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.SemiBold,
                            color = syncLineColor
                        )
                    }
                    // Блок последнего изменения конфига (профиль + устройство без дублей) и кнопка модалки на 50 записей
                    var showSyncHistoryModal by remember { mutableStateOf(false) }
                    val syncHistoryList = controller.syncHistory
                    val latestHistoryEntry = syncHistoryList.firstOrNull()
                    val fullDateFmt = remember { SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()) }
                    val shortDateFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (latestHistoryEntry != null) {
                                        "Последние изменения конфига: ${fullDateFmt.format(Date(latestHistoryEntry.timestampMs))}"
                                    } else {
                                        "Последние изменения конфига: пока нет записей"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = if (latestHistoryEntry != null) {
                                        "От имени: ${latestHistoryEntry.actorLabel} · хранится записей: ${syncHistoryList.size} из ${DesktopStoreManager.MAX_SYNC_HISTORY}"
                                    } else {
                                        "История изменений (до ${DesktopStoreManager.MAX_SYNC_HISTORY} записей) автоматически сохраняется в синхронизируемый конфиг"
                                    },
                                    fontSize = 10.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showSyncHistoryModal = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (latestHistoryEntry != null) {
                                    "🕒 Последнее изменение: ${latestHistoryEntry.actorLabel} · ${shortDateFmt.format(Date(latestHistoryEntry.timestampMs))} (${syncHistoryList.size}/${DesktopStoreManager.MAX_SYNC_HISTORY})"
                                } else {
                                    "🕒 История изменений конфига (нет записей)"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primarySoftText
                            )
                        }
                    }
                    if (showSyncHistoryModal) {
                        AlertDialog(
                            onDismissRequest = { showSyncHistoryModal = false },
                            title = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "История изменений конфига (${syncHistoryList.size} / ${DesktopStoreManager.MAX_SYNC_HISTORY})",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    if (latestHistoryEntry != null) {
                                        Text(
                                            text = "Последнее изменение: ${latestHistoryEntry.actorLabel} (${fullDateFmt.format(Date(latestHistoryEntry.timestampMs))})",
                                            fontSize = 11.sp,
                                            color = palette.primarySoftText
                                        )
                                    }
                                }
                            },
                            text = {
                                Column(
                                    modifier = Modifier.widthIn(min = 420.dp, max = 560.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Отображается до 50 последних правок конфига с указанием времени, профиля и устройства (если имя профиля и устройства совпадает — выводится одно имя).",
                                        fontSize = 11.sp,
                                        color = palette.textSecondary
                                    )
                                    if (syncHistoryList.isEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                                .padding(14.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Записей об изменениях конфига пока нет", fontSize = 12.sp, color = palette.textMuted)
                                        }
                                    } else {
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 360.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            itemsIndexed(syncHistoryList) { idx, entry ->
                                                val isLatest = idx == 0
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(if (isLatest) palette.primarySoftBg else palette.surface)
                                                        .border(
                                                            1.dp,
                                                            if (isLatest) palette.primary.copy(alpha = 0.65f) else palette.border,
                                                            RoundedCornerShape(6.dp)
                                                        )
                                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(
                                                        modifier = Modifier.weight(1f),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(if (isLatest) palette.primary else palette.editorBg)
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        ) {
                                                            Text(
                                                                text = if (isLatest) "#1 · Последнее" else "#${idx + 1}",
                                                                fontSize = 10.sp,
                                                                fontFamily = DesktopMonoFont,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = if (isLatest) palette.primaryContent else palette.textMuted
                                                            )
                                                        }
                                                        Text(
                                                            text = entry.actorLabel,
                                                            fontSize = 12.sp,
                                                            fontWeight = if (isLatest) FontWeight.Bold else FontWeight.Medium,
                                                            color = palette.textPrimary
                                                        )
                                                    }
                                                    Text(
                                                        text = fullDateFmt.format(Date(entry.timestampMs)),
                                                        fontSize = 11.sp,
                                                        fontFamily = DesktopMonoFont,
                                                        color = if (isLatest) palette.primarySoftText else palette.textSecondary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                Button(onClick = { showSyncHistoryModal = false }) {
                                    Text("Закрыть", fontSize = 12.sp)
                                }
                            }
                        )
                    }
                    if (resolvedFullSyncPath.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = s.autoSyncEnabled,
                                onClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) { controller.forceWriteSyncFileNow() }
                                        syncStatus = res.fold(
                                            onSuccess = { f -> "Записано в файл синхронизации: ${f.absolutePath}" },
                                            onFailure = { err -> "Ошибка записи: ${err.message}" }
                                        )
                                    }
                                }
                            ) { Text("↑ Записать в файл", fontSize = 11.sp) }
                            OutlinedButton(
                                enabled = s.autoSyncEnabled,
                                onClick = {
                                    scope.launch {
                                        controller.resetSyncTracking()
                                        withContext(Dispatchers.IO) { controller.checkExternalSyncFile() }
                                        syncStatus = if (controller.syncLastError.isBlank()) {
                                            "Проверка файла выполнена успешно"
                                        } else {
                                            "Ошибка проверки: ${controller.syncLastError}"
                                        }
                                    }
                                }
                            ) { Text("↓ Проверить файл", fontSize = 11.sp) }
                            OutlinedButton(
                                onClick = {
                                    DesktopUpdateManager.openFileInDefaultApp(File(resolvedFullSyncPath)).fold(
                                        onSuccess = { syncStatus = "Открыт синхронизируемый файл: $resolvedFullSyncPath" },
                                        onFailure = { err -> syncStatus = "Не удалось открыть: ${err.message}" }
                                    )
                                }
                            ) { Text("↗ Открыть синхр. файл", fontSize = 11.sp) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Автоматически перезаписывать конфликтующие изменения",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Если выключено — при одновременных локальных и внешних правках откроется окно сравнения изменений.",
                                fontSize = 10.sp,
                                color = palette.textMuted
                            )
                        }
                        Switch(
                            checked = s.syncAutoOverwriteConflicts,
                            onCheckedChange = { enabled ->
                                controller.updateSettings(s.copy(syncAutoOverwriteConflicts = enabled), save = true, writeSync = false)
                            }
                        )
                    }
                    HorizontalDivider(color = palette.divider)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = {
                            runCatching {
                                val json = DesktopSettingsStore.exportSharedJsonV1(s, controller.configYaml, controller.profiles, controller.proxyPatches)
                                controller.syncHistory = DesktopStoreManager.loadSyncHistory()
                                val savedFile = DesktopSettingsStore.exportJsonToDownloads(json)
                                syncStatus = "Сохранено в Загрузки: ${savedFile.absolutePath}"
                            }.onFailure { err ->
                                syncStatus = "Ошибка экспорта: ${err.message}"
                            }
                        }) { Text("Экспорт JSON (в Загрузки)", fontSize = 11.sp) }

                        OutlinedButton(onClick = {
                            runCatching {
                                val rawJson = DesktopSettingsStore.exportSharedJsonV1(
                                    s,
                                    controller.configYaml,
                                    controller.profiles,
                                    controller.proxyPatches,
                                    recordHistoryEntry = false
                                )
                                val anonJson = DesktopConfigAnonymizer.anonymizeSharedJson(rawJson)
                                val savedFile = DesktopSettingsStore.exportJsonToDownloads(
                                    anonJson,
                                    filePrefix = "mwExtendedRoutes-anonymized"
                                )
                                syncStatus = "Обезличенный JSON сохранён в Загрузки: ${savedFile.absolutePath}"
                            }.onFailure { err ->
                                syncStatus = "Ошибка обезличенного экспорта: ${err.message}"
                            }
                        }) { Text("🛡 Обезличенный JSON (в Загрузки)", fontSize = 11.sp) }

                        OutlinedButton(onClick = {
                            val chooser = JFileChooser(DesktopSettingsStore.resolveDownloadsDir()).apply {
                                fileFilter = FileNameExtensionFilter("JSON", "json")
                            }
                            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                val file = chooser.selectedFile
                                val res = controller.enterAnonymizedSimulation(
                                    rawJson = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault(""),
                                    sourceName = file.name
                                )
                                res.fold(
                                    onSuccess = { rep ->
                                        syncStatus = "🧪 Симуляция запущена (${file.name}): ${rep.summaryLine}"
                                    },
                                    onFailure = { err ->
                                        syncStatus = "Ошибка симуляции JSON: ${err.message}"
                                    }
                                )
                            }
                        }) { Text("🧪 Симуляция JSON (песочница)", fontSize = 11.sp) }

                        OutlinedButton(onClick = {
                            controller.simShowPasteDialog = true
                        }) { Text("📋 Вставить JSON в симуляцию", fontSize = 11.sp) }

                        OutlinedButton(onClick = {
                            val chooser = JFileChooser(DesktopSettingsStore.resolveDownloadsDir()).apply {
                                fileFilter = FileNameExtensionFilter("JSON", "json")
                            }
                            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                runCatching {
                                    val (nextSettings, importedYaml) = DesktopSettingsStore.importSharedJsonV1(chooser.selectedFile.readText(Charsets.UTF_8), s)
                                    controller.profiles = DesktopStoreManager.loadProfiles(importedYaml ?: controller.configYaml)
                                    controller.proxyPatches = DesktopStoreManager.loadProxyPatches()
                                    controller.syncHistory = DesktopStoreManager.loadSyncHistory()
                                    controller.updateSettings(nextSettings.copy(
                                        autoSyncFilePath = s.autoSyncFilePath,
                                        autoSyncEnabled = s.autoSyncEnabled,
                                        syncAutoOverwriteConflicts = s.syncAutoOverwriteConflicts
                                    ), save = true, writeSync = false)
                                    if (importedYaml != null) {
                                        controller.saveConfigYaml(importedYaml, "Импорт JSON", writeSync = false)
                                    }
                                    controller.refreshConfigNeedsRestart()
                                    controller.pendingChangesFromExternalSync = controller.configNeedsRestart
                                    controller.syncBannerMsg = if (controller.running && controller.configNeedsRestart) {
                                        "Импортированы изменения из JSON (${chooser.selectedFile.name}) — проверьте и перезапустите роутер"
                                    } else {
                                        "Импортировано: ${chooser.selectedFile.name}"
                                    }
                                    syncStatus = "Импортировано: ${chooser.selectedFile.name}"
                                }.onFailure { syncStatus = "Ошибка импорта: ${it.message}" }
                            }
                        }) { Text("Импорт JSON", fontSize = 11.sp) }
                    }
                    Text(
                        text = "Обезличенный JSON вырезает комментарии, заменяет ключи, серверы, порты, AWG-параметры и пароли на A/a/0 и переименовывает сущности (Proxy1, ProxyGroup1, Profile1). Режим «🧪 Симуляция JSON» загружает такой файл в изолированную песочницу: обезличенные заглушки считаются валидными, а реальные ошибки в структуре YAML/правилах/группах отображаются в отчёте и логах без изменения вашего конфига.",
                        fontSize = 10.sp,
                        color = palette.textMuted
                    )
                    HorizontalDivider(color = palette.divider)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Локальные файлы конфигурации (открыть в программе по умолчанию)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(onClick = {
                                DesktopUpdateManager.openFileInDefaultApp(DesktopDirs.configFile).fold(
                                    onSuccess = { syncStatus = "Открыт локальный config.yaml" },
                                    onFailure = { err -> syncStatus = "Не удалось открыть config.yaml: ${err.message}" }
                                )
                            }) { Text("↗ Открыть config.yaml", fontSize = 11.sp) }
                            OutlinedButton(onClick = {
                                DesktopUpdateManager.openFileInDefaultApp(DesktopDirs.settingsFile).fold(
                                    onSuccess = { syncStatus = "Открыт локальный settings.json" },
                                    onFailure = { err -> syncStatus = "Не удалось открыть settings.json: ${err.message}" }
                                )
                            }) { Text("↗ Открыть settings.json", fontSize = 11.sp) }
                            OutlinedButton(onClick = {
                                DesktopUpdateManager.openFileInDefaultApp(DesktopDirs.dataDir).fold(
                                    onSuccess = { syncStatus = "Открыта папка: ${DesktopDirs.dataDir.absolutePath}" },
                                    onFailure = { err -> syncStatus = "Не удалось открыть папку: ${err.message}" }
                                )
                            }) { Text("📁 Папка данных", fontSize = 11.sp) }
                        }
                    }
                    if (syncStatus.isNotBlank()) Text(syncStatus, fontSize = 11.sp, color = palette.primarySoftText)
                }
            }
            1 -> {
                var showSubHelp by remember { mutableStateOf(false) }
                var showGeoHelp by remember { mutableStateOf(false) }

                // Подписки Clash YAML / Base64 URI
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Подписки прокси (Clash YAML / Base64 vless, hy2, trojan, ss)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, modifier = Modifier.weight(1f, fill = false))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (showSubHelp) palette.primary else palette.editorBg)
                                    .border(1.dp, if (showSubHelp) palette.primary else palette.border, RoundedCornerShape(10.dp))
                                    .clickable { showSubHelp = !showSubHelp }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (showSubHelp) "? Скрыть ▴" else "? Подсказка ▾",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (showSubHelp) palette.primaryContent else palette.primary
                                )
                            }
                        }
                    }
                    if (showSubHelp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.primarySoftBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Как работают подписки и зачем они нужны:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.primarySoftText)
                            Text(
                                text = "• Подписка — это единая HTTPS-ссылка от вашего VPN-провайдера, по которой загружается актуальный список серверов (форматы Clash/Mihomo YAML или Base64 со строками vless://, hy2://, trojan://, ss://, wg://).\n" +
                                    "• Введите произвольное название и вставьте URL подписки, затем нажмите «+ Добавить и обновить» — все серверы автоматически добавятся в секцию proxies: конфига и объединятся в отдельную группу «Sub-Имя».\n" +
                                    "• Эту группу можно выбрать на вкладке Главная или назначить в правилах маршрутизации (rules:). Если провайдер сменит серверы или ключи, достаточно нажать «Обновить» напротив подписки.",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                                lineHeight = 15.sp
                            )
                        }
                    }
                    val addSubAction = {
                        val sub = DesktopSubscriptionEntry(
                            id = "sub-" + System.currentTimeMillis(),
                            name = newSubName.trim().ifBlank { "Подписка #${controller.subscriptions.size + 1}" },
                            url = newSubUrl.trim()
                        )
                        newSubName = ""; newSubUrl = ""
                        scope.launch(Dispatchers.IO) {
                            subStatusMsg = "Загрузка подписки ${sub.name}..."
                            DesktopStoreManager.fetchAndMergeSubscription(sub, controller.configYaml).fold(
                                onSuccess = { (mergedYaml, count) ->
                                    val updatedSub = sub.copy(lastUpdated = System.currentTimeMillis(), proxyCount = count)
                                    val nextList = controller.subscriptions + updatedSub
                                    controller.subscriptions = nextList
                                    DesktopStoreManager.saveSubscriptions(nextList)
                                    controller.saveConfigYaml(mergedYaml, "Подписка ${sub.name} (+$count)")
                                    subStatusMsg = "Добавлено прокси из «${sub.name}»: $count"
                                    if (controller.running) controller.reloadIfRunning()
                                },
                                onFailure = { err ->
                                    subStatusMsg = "Ошибка загрузки подписки: ${err.message}"
                                }
                            )
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = newSubName,
                                onValueChange = { newSubName = it },
                                label = { Text("Название подписки", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newSubUrl,
                                onValueChange = { newSubUrl = it },
                                label = { Text("URL подписки (https://...)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = newSubUrl.isNotBlank(),
                                onClick = { addSubAction() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("+ Добавить и обновить", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newSubName,
                                onValueChange = { newSubName = it },
                                label = { Text("Название подписки", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.width(180.dp)
                            )
                            OutlinedTextField(
                                value = newSubUrl,
                                onValueChange = { newSubUrl = it },
                                label = { Text("URL подписки (https://...)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = newSubUrl.isNotBlank(),
                                onClick = { addSubAction() }
                            ) { Text("+ Добавить и обновить", fontSize = 11.sp) }
                        }
                    }
                    if (subStatusMsg.isNotBlank()) {
                        Text(subStatusMsg, fontSize = 11.sp, color = palette.primary)
                    }
                    controller.subscriptions.forEach { sub ->
                        val refreshSub = {
                            scope.launch(Dispatchers.IO) {
                                subStatusMsg = "Обновление ${sub.name}..."
                                DesktopStoreManager.fetchAndMergeSubscription(sub, controller.configYaml).fold(
                                    onSuccess = { (mergedYaml, count) ->
                                        val nextList = controller.subscriptions.map {
                                            if (it.id == sub.id) it.copy(lastUpdated = System.currentTimeMillis(), proxyCount = count) else it
                                        }
                                        controller.subscriptions = nextList
                                        DesktopStoreManager.saveSubscriptions(nextList)
                                        controller.saveConfigYaml(mergedYaml, "Обновлена подписка ${sub.name}")
                                        subStatusMsg = "Подписка «${sub.name}» обновлена (новых узлов: $count)"
                                        if (controller.running) controller.reloadIfRunning()
                                    },
                                    onFailure = { err ->
                                        subStatusMsg = "Ошибка: ${err.message}"
                                    }
                                )
                            }
                        }
                        if (isCompact) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column {
                                    Text("${sub.name} (узлов: ${sub.proxyCount})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(sub.url, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { refreshSub() }) { Text("Обновить", fontSize = 11.sp) }
                                    TextButton(onClick = {
                                        val nextList = controller.subscriptions.filterNot { it.id == sub.id }
                                        controller.subscriptions = nextList
                                        DesktopStoreManager.saveSubscriptions(nextList)
                                    }) { Text("✕ Удалить", fontSize = 11.sp, color = palette.danger) }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${sub.name} (узлов: ${sub.proxyCount})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(sub.url, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { refreshSub() }) { Text("Обновить", fontSize = 11.sp) }
                                    TextButton(onClick = {
                                        val nextList = controller.subscriptions.filterNot { it.id == sub.id }
                                        controller.subscriptions = nextList
                                        DesktopStoreManager.saveSubscriptions(nextList)
                                    }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                }
                            }
                        }
                    }
                }

                // Geo-базы (geoip.metadb, geosite.dat, country.mmdb)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val updateGeoAction = {
                        scope.launch(Dispatchers.IO) {
                            geoBusy = true
                            DesktopStoreManager.updateGeoDatabases { msg -> geoStatus = msg }.fold(
                                onSuccess = {
                                    controller.updateSettings(controller.settings.copy(geoLastUpdatedMs = System.currentTimeMillis()))
                                    geoStatus = DesktopStoreManager.geoStatusSummary()
                                },
                                onFailure = { err -> geoStatus = "Ошибка: ${err.message}" }
                            )
                            geoBusy = false
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("GeoIP / GeoSite базы данных (MetaCubeX)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (showGeoHelp) palette.primary else palette.editorBg)
                                        .border(1.dp, if (showGeoHelp) palette.primary else palette.border, RoundedCornerShape(10.dp))
                                        .clickable { showGeoHelp = !showGeoHelp }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (showGeoHelp) "? Скрыть ▴" else "? Подсказка ▾",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (showGeoHelp) palette.primaryContent else palette.primary
                                    )
                                }
                            }
                            Text(geoStatus, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                            Button(
                                enabled = !geoBusy,
                                onClick = { updateGeoAction() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (geoBusy) "Скачивание..." else "Скачать / обновить Geo-базы", fontSize = 11.sp)
                            }
                        }
                    } else {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("GeoIP / GeoSite базы данных (MetaCubeX)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (showGeoHelp) palette.primary else palette.editorBg)
                                            .border(1.dp, if (showGeoHelp) palette.primary else palette.border, RoundedCornerShape(10.dp))
                                            .clickable { showGeoHelp = !showGeoHelp }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (showGeoHelp) "? Скрыть ▴" else "? Подсказка ▾",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (showGeoHelp) palette.primaryContent else palette.primary
                                        )
                                    }
                                }
                                Text(geoStatus, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                            }
                            Button(
                                enabled = !geoBusy,
                                onClick = { updateGeoAction() }
                            ) {
                                Text(if (geoBusy) "Скачивание..." else "Скачать / обновить Geo-базы", fontSize = 11.sp)
                            }
                        }
                    }
                    if (showGeoHelp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.primarySoftBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text("Зачем нужны Geo-базы и в чём разница GEOSITE / GEOIP:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.primarySoftText)
                            Text(
                                text = "• GEOSITE (geosite.dat) — готовые списки доменов целых сервисов и категорий. Одно правило GEOSITE,youtube заменяет сотни вручную прописанных доменов YouTube, googlevideo и CDN.\n" +
                                    "• GEOIP (geoip.metadb / country.mmdb) — определяет страну или сеть по IP-адресу. Например, GEOIP,RU,DIRECT пустит все российские IP-адреса напрямую, а GEOIP,PRIVATE,DIRECT не тронет локальную сеть (роутер, NAS).\n" +
                                    "• Опция no-resolve для GEOIP: пропускает DNS-запрос для доменных подключений (срабатывает только когда клиент уже подключается по IP), что ускоряет загрузку сайтов.\n" +
                                    "• Нажмите «Скачать / обновить Geo-базы» (раз в месяц достаточно), затем перезапустите маршрутизатор и соберите правило в конструкторе ниже.",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    // Автообновление Geo-баз (периодичность)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val lastGeoLabel = remember(controller.settings.geoLastUpdatedMs) {
                            val ts = controller.settings.geoLastUpdatedMs
                            if (ts > 0L) {
                                "Обновл.: " + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(java.util.Date(ts))
                            } else {
                                "Ещё не обновлялось"
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Автообновление Geo-баз", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(lastGeoLabel, fontSize = 11.sp, color = palette.textMuted)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0 to "Выкл", 3 to "3 дн.", 7 to "7 дн.", 30 to "30 дн.").forEach { (days, label) ->
                                val selected = controller.settings.geoAutoUpdateDays == days
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (selected) palette.primary else palette.surface)
                                        .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(7.dp))
                                        .clickable {
                                            controller.updateSettings(controller.settings.copy(geoAutoUpdateDays = days))
                                        }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) palette.primaryContent else palette.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Интерактивный конструктор Geo-правил (GEOSITE / GEOIP)
                    val geoProxyColors = LocalDesktopProxyColors.current
                    val geoTargets = remember(controller.configYaml) {
                        val parsed = DesktopYamlHelper.extractAllTargetsForPicker(controller.configYaml)
                        (parsed + listOf("DIRECT", "REJECT")).distinct()
                    }
                    val geositePresets = remember {
                        listOf(
                            "youtube" to "YouTube + CDN",
                            "google" to "Сервисы Google",
                            "openai" to "ChatGPT / OpenAI",
                            "telegram" to "Домены Telegram",
                            "discord" to "Discord",
                            "instagram" to "Instagram / Meta",
                            "twitter" to "X / Twitter",
                            "category-ads-all" to "Реклама и трекеры",
                            "ru" to "Сайты РФ",
                            "cn" to "Сайты Китая"
                        )
                    }
                    val geoipPresets = remember {
                        listOf(
                            "RU" to "IP России",
                            "PRIVATE" to "Локальная сеть (LAN)",
                            "US" to "IP США",
                            "DE" to "IP Германии",
                            "NL" to "IP Нидерландов",
                            "TELEGRAM" to "IP-сети Telegram",
                            "GOOGLE" to "IP-сети Google"
                        )
                    }
                    var geoRuleType by remember { mutableStateOf("GEOSITE") }
                    var geoTagInput by remember { mutableStateOf("youtube") }
                    var geoNoResolve by remember { mutableStateOf(false) }
                    var geoSelectedTarget by remember(geoTargets) {
                        mutableStateOf(
                            geoTargets.firstOrNull { !it.equals("DIRECT", true) && !it.equals("REJECT", true) }
                                ?: geoTargets.firstOrNull()
                                ?: "DIRECT"
                        )
                    }
                    var geoBuilderFeedback by remember { mutableStateOf("") }
                    var geoBuilderFeedbackIsError by remember { mutableStateOf(false) }

                    val currentGeoPresets = if (geoRuleType == "GEOSITE") geositePresets else geoipPresets
                    val cleanGeoTag = geoTagInput.trim().let { if (geoRuleType == "GEOIP") it.uppercase(Locale.US) else it.lowercase(Locale.US) }
                    val effectiveTag = cleanGeoTag.ifBlank { if (geoRuleType == "GEOSITE") "youtube" else "RU" }
                    val noResolveSuffix = if (geoRuleType == "GEOIP" && geoNoResolve) ",no-resolve" else ""
                    val previewGeoRule = "- $geoRuleType,$effectiveTag,$geoSelectedTarget$noResolveSuffix"
                    val presetHumanHint = currentGeoPresets.firstOrNull { it.first.equals(effectiveTag, ignoreCase = true) }?.second
                    val targetHumanText = when (geoSelectedTarget.uppercase(Locale.US)) {
                        "DIRECT" -> "пойдут напрямую (DIRECT), минуя прокси"
                        "REJECT" -> "будут заблокированы (REJECT)"
                        else -> "пойдут через «$geoSelectedTarget»"
                    }
                    val previewExplanation = if (geoRuleType == "GEOSITE") {
                        val what = if (presetHumanHint != null) "категории «$effectiveTag» ($presetHumanHint)" else "категории «$effectiveTag»"
                        "Все домены $what $targetHumanText."
                    } else {
                        val what = if (presetHumanHint != null) "«$effectiveTag» ($presetHumanHint)" else "«$effectiveTag»"
                        val nr = if (geoNoResolve) " (без DNS-резолва доменов)" else ""
                        "Все IP-адреса $what$nr $targetHumanText."
                    }

                    HorizontalDivider(color = palette.divider)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Конструктор Geo-правила",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Соберите правило, скопируйте или сразу добавьте в config.yaml",
                                fontSize = 10.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Шаг 1: Тип правила (GEOSITE / GEOIP)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "GEOSITE" to "GEOSITE · Сервисы и домены",
                                "GEOIP" to "GEOIP · Страны и IP-сети"
                            ).forEach { (typeKey, typeLabel) ->
                                val active = geoRuleType == typeKey
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) palette.primary else palette.surface)
                                        .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (geoRuleType != typeKey) {
                                                geoRuleType = typeKey
                                                geoTagInput = if (typeKey == "GEOSITE") "youtube" else "RU"
                                                if (typeKey == "GEOIP" && geoSelectedTarget != "DIRECT" && geoTagInput == "RU") {
                                                    geoSelectedTarget = "DIRECT"
                                                }
                                                geoBuilderFeedback = ""
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = typeLabel,
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) palette.primaryContent else palette.textPrimary
                                    )
                                }
                            }
                        }

                        // Шаг 2: Популярные пресеты + ручной ввод тега
                        Text(
                            text = if (geoRuleType == "GEOSITE") "1. Выберите сервис / категорию (или введите своё имя из geosite.dat):" else "1. Выберите страну / сеть (или введите 2-буквенный код страны):",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            currentGeoPresets.forEach { (code, caption) ->
                                val isSel = cleanGeoTag.equals(code, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) palette.primarySoftBg else palette.surface)
                                        .border(1.dp, if (isSel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            geoTagInput = code
                                            if (code == "category-ads-all") geoSelectedTarget = "REJECT"
                                            else if (code == "RU" || code == "PRIVATE" || code == "ru") geoSelectedTarget = "DIRECT"
                                            geoBuilderFeedback = ""
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = code,
                                            fontSize = 11.sp,
                                            fontFamily = DesktopMonoFont,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSel) palette.primary else palette.textPrimary
                                        )
                                        Text(
                                            text = caption,
                                            fontSize = 10.sp,
                                            color = palette.textMuted
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = geoTagInput,
                                onValueChange = {
                                    geoTagInput = it.filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '@' || ch == '!' }
                                    geoBuilderFeedback = ""
                                },
                                label = { Text(if (geoRuleType == "GEOSITE") "Категория GEOSITE" else "Код страны / сети GEOIP", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            if (geoRuleType == "GEOIP") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { geoNoResolve = !geoNoResolve }
                                        .padding(end = 4.dp)
                                ) {
                                    Checkbox(checked = geoNoResolve, onCheckedChange = { geoNoResolve = it })
                                    Text("no-resolve", fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary)
                                }
                            }
                        }

                        // Шаг 3: Выбор целевого подключения / группы
                        Text(
                            text = "2. Куда направить трафик:",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            geoTargets.forEach { targetName ->
                                val isSel = geoSelectedTarget == targetName
                                val tColor = DesktopProxyColorPalette.colorFor(targetName, geoProxyColors, palette.isDark)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) tColor.copy(alpha = 0.22f) else palette.surface)
                                        .border(if (isSel) 1.5.dp else 1.dp, if (isSel) tColor else palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            geoSelectedTarget = targetName
                                            geoBuilderFeedback = ""
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = when (targetName) {
                                            "DIRECT" -> "DIRECT (напрямую)"
                                            "REJECT" -> "REJECT (блокировать)"
                                            else -> targetName
                                        },
                                        fontSize = 11.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = tColor
                                    )
                                }
                            }
                        }

                        // Предпросмотр собранного YAML-правила + понятное описание на русском
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = previewGeoRule,
                                fontSize = 12.sp,
                                fontFamily = DesktopMonoFont,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary
                            )
                            Text(
                                text = previewExplanation,
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = cleanGeoTag.isNotBlank(),
                                onClick = {
                                    DesktopTgWsManager.copyLinkToClipboard(previewGeoRule)
                                    geoBuilderFeedbackIsError = false
                                    geoBuilderFeedback = "Скопировано в буфер: $previewGeoRule"
                                }
                            ) {
                                Text("📋 Скопировать правило", fontSize = 11.sp)
                            }
                            Button(
                                enabled = cleanGeoTag.isNotBlank(),
                                onClick = {
                                    val normalizedTargetLine = previewGeoRule.removePrefix("-").trim()
                                    val alreadyExists = controller.configYaml.lineSequence().any { ln ->
                                        val tr = ln.trim()
                                        tr.startsWith("-") && tr.removePrefix("-").trim().equals(normalizedTargetLine, ignoreCase = true)
                                    }
                                    if (alreadyExists) {
                                        geoBuilderFeedbackIsError = true
                                        geoBuilderFeedback = "Такое правило уже есть в секции rules: вашего конфига"
                                    } else {
                                        val nextYaml = if (geoRuleType == "GEOIP" && geoNoResolve) {
                                            val rawLines = controller.configYaml.replace("\r\n", "\n").split("\n").toMutableList()
                                            var rulesIdx = -1
                                            var matchIdx = -1
                                            var inRules = false
                                            for (i in rawLines.indices) {
                                                val line = rawLines[i]
                                                val t = line.trim()
                                                if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                                                    inRules = t.startsWith("rules:")
                                                    if (inRules) rulesIdx = i
                                                    continue
                                                }
                                                if (inRules && t.startsWith("-") && t.removePrefix("-").trim().substringBefore(",").trim().equals("MATCH", true)) {
                                                    matchIdx = i
                                                }
                                            }
                                            val inserted = "  $previewGeoRule"
                                            when {
                                                matchIdx >= 0 -> rawLines.add(matchIdx, inserted)
                                                rulesIdx >= 0 -> rawLines.add(rulesIdx + 1, inserted)
                                                else -> {
                                                    rawLines.add("rules:")
                                                    rawLines.add(inserted)
                                                    rawLines.add("  - MATCH,DIRECT")
                                                }
                                            }
                                            rawLines.joinToString("\n")
                                        } else {
                                            DesktopYamlHelper.addRuleForTarget(controller.configYaml, geoRuleType, effectiveTag, geoSelectedTarget)
                                        }
                                        controller.saveConfigYaml(nextYaml, "Geo-правило: $geoRuleType,$effectiveTag → $geoSelectedTarget")
                                        geoBuilderFeedbackIsError = false
                                        geoBuilderFeedback = if (controller.running) {
                                            "Добавлено в rules: перед MATCH (нажмите «Перезапустить» в верхнем баннере для применения)"
                                        } else {
                                            "Добавлено в rules: перед MATCH и сохранено в config.yaml"
                                        }
                                    }
                                }
                            ) {
                                Text("+ Вставить в конфиг", fontSize = 11.sp)
                            }
                        }

                        if (geoBuilderFeedback.isNotBlank()) {
                            Text(
                                text = geoBuilderFeedback,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (geoBuilderFeedbackIsError) palette.warning else palette.success
                            )
                        }
                    }
                }
            }
            2 -> {
                // Системные параметры ПК
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Системные параметры Desktop", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    val saveSysParams = {
                        val port = mixedPortInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 7897
                        controller.updateSettings(s.copy(mixedPort = port, deviceName = deviceNameInput.trim().ifBlank { "Desktop" }))
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = mixedPortInput,
                                onValueChange = { mixedPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Локальный mixed-port (HTTP + SOCKS)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = deviceNameInput,
                                onValueChange = { deviceNameInput = it },
                                label = { Text("Имя устройства (для привязки профиля)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = saveSysParams, modifier = Modifier.fillMaxWidth()) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = mixedPortInput,
                                onValueChange = { mixedPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Локальный mixed-port (HTTP + SOCKS)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.width(200.dp)
                            )
                            OutlinedTextField(
                                value = deviceNameInput,
                                onValueChange = { deviceNameInput = it },
                                label = { Text("Имя устройства (для привязки профиля)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = saveSysParams) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                enabled = !osAutoStartBusy,
                                checked = s.autoStartWithOs,
                                onCheckedChange = { checked ->
                                    osAutoStartBusy = true
                                    scope.launch(Dispatchers.IO) {
                                        DesktopAutoStartManager.setEnabled(checked, s.startMinimizedToTray).fold(
                                            onSuccess = { msg ->
                                                controller.updateSettings(s.copy(autoStartWithOs = checked))
                                                osAutoStartStatus = msg
                                            },
                                            onFailure = { err ->
                                                osAutoStartStatus = "Ошибка автозапуска: ${err.message}"
                                            }
                                        )
                                        osAutoStartBusy = false
                                    }
                                }
                            )
                            Text(
                                if (DesktopPlatform.isWindows) "Автозапуск с системой (Windows: Планировщик с правами админа — без UAC)" else "Автозапуск с системой (Linux)",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                enabled = !osAutoStartBusy,
                                checked = s.startMinimizedToTray,
                                onCheckedChange = { checked ->
                                    val next = s.copy(startMinimizedToTray = checked)
                                    controller.updateSettings(next)
                                    if (next.autoStartWithOs) {
                                        osAutoStartBusy = true
                                        scope.launch(Dispatchers.IO) {
                                            DesktopAutoStartManager.setEnabled(true, checked).fold(
                                                onSuccess = { msg -> osAutoStartStatus = msg },
                                                onFailure = { err -> osAutoStartStatus = "Ошибка: ${err.message}" }
                                            )
                                            osAutoStartBusy = false
                                        }
                                    }
                                }
                            )
                            Text("При автозапуске стартовать свёрнутым в трей", fontSize = 12.sp, color = palette.textPrimary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = s.autoStartRouter,
                                onCheckedChange = { controller.updateSettings(s.copy(autoStartRouter = it)) }
                            )
                            Text("Автозапуск маршрутизатора при открытии", fontSize = 12.sp, color = palette.textPrimary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = s.minimizeToTray,
                                onCheckedChange = { controller.updateSettings(s.copy(minimizeToTray = it)) }
                            )
                            Text("Сворачивать в системный трей при закрытии", fontSize = 12.sp, color = palette.textPrimary)
                        }
                    }
                    if (osAutoStartStatus.isNotBlank()) {
                        Text(osAutoStartStatus, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                    }
                }

                // Оформление, два акцентных цвета, градиенты и ползунки влияния (0–100%)
                var hsvPickerTarget by remember { mutableIntStateOf(0) } // 0 = скрыт, 1 = Акцент 1, 2 = Акцент 2
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.cardSurfaceBrush, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Оформление и акцентные цвета", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DesktopThemeMode.entries.forEach { tm ->
                            val act = s.themeMode == tm
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (act) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                                    .border(1.dp, if (act) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                    .clickable { controller.updateSettings(s.copy(themeMode = tm)) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text(tm.label, fontSize = 11.sp, color = if (act) palette.secondaryActionContent else palette.textPrimary) }
                        }
                    }

                    // Масштабирование интерфейса (65% — 150%, стандарт = 100%) — крупные кнопки − / + без срывающегося ползунка + отдельная кнопка сброса
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Масштаб интерфейса",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Шаг 5% (от 65% до 150%, стандарт — 100%)",
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                            OutlinedButton(
                                enabled = s.uiScalePercent != 100,
                                onClick = { controller.updateSettings(s.copy(uiScalePercent = 100)) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("Сбросить масштаб (100%)", fontSize = 11.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val canDec = s.uiScalePercent > 65
                            val canInc = s.uiScalePercent < 150
                            Box(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (canDec) palette.surface else palette.editorBg)
                                    .border(1.dp, if (canDec) palette.primary.copy(alpha = 0.65f) else palette.border, RoundedCornerShape(8.dp))
                                    .clickable(enabled = canDec) {
                                        controller.updateSettings(s.copy(uiScalePercent = (s.uiScalePercent - 5).coerceIn(65, 150)))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "−",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (canDec) palette.primary else palette.textMuted
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .widthIn(min = 84.dp)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.softAccentBrush, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.secondaryActionBorderBrush, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${s.uiScalePercent}%",
                                    fontSize = 16.sp,
                                    fontFamily = DesktopMonoFont,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.primarySoftText
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (canInc) palette.surface else palette.editorBg)
                                    .border(1.dp, if (canInc) palette.secondary.copy(alpha = 0.65f) else palette.border, RoundedCornerShape(8.dp))
                                    .clickable(enabled = canInc) {
                                        controller.updateSettings(s.copy(uiScalePercent = (s.uiScalePercent + 5).coerceIn(65, 150)))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (canInc) palette.secondary else palette.textMuted
                                )
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(65, 75, 85, 100, 115, 130, 150).forEach { presetPct ->
                                val isSel = s.uiScalePercent == presetPct
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) palette.secondaryActionBrush else SolidColor(palette.surface))
                                        .border(1.dp, if (isSel) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                        .clickable { controller.updateSettings(s.copy(uiScalePercent = presetPct)) }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "${presetPct}%",
                                        fontSize = 11.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) palette.secondaryActionContent else palette.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Рендеринг окна и чёткость шрифтов (обход размытия FXAA драйверов NVIDIA/AMD на Direct3D)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Рендеринг окна и чёткость шрифтов (Skiko API)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Если на вашем ПК драйвер видеокарты (NVIDIA FXAA / AMD Radeon) размывает шрифты в режиме Direct3D, переключите на OpenGL или Программный (CPU) и перезапустите программу.",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(
                                "AUTO" to "Авто (по умолчанию)",
                                "OPENGL" to "OpenGL (без FXAA драйвера)",
                                "SOFTWARE_FAST" to "Программный (CPU · макс. чёткость)",
                                "DIRECT3D" to "Direct3D"
                            ).forEach { (apiKey, apiLabel) ->
                                val isSel = s.renderApi.equals(apiKey, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) palette.secondaryActionBrush else SolidColor(palette.surface))
                                        .border(1.dp, if (isSel) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                        .clickable { controller.updateSettings(s.copy(renderApi = apiKey)) }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = apiLabel,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSel) palette.secondaryActionContent else palette.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.divider)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Два акцентных цвета и градиент", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        OutlinedButton(
                            enabled = s.accentButtonsStrength != 85 || s.accentSurfacesStrength != 55 || s.accentColorHex2.isNotBlank() || !s.accentGradientEnabled,
                            onClick = {
                                hexInput2 = ""
                                controller.updateSettings(
                                    s.copy(
                                        accentColorHex2 = "",
                                        accentGradientEnabled = true,
                                        accentButtonsStrength = 85,
                                        accentSurfacesStrength = 55
                                    )
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Сбросить цвета", fontSize = 11.sp)
                        }
                    }

                    Text("Основной акцент (цвет 1): ${s.accentColorHex}", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DESKTOP_ACCENT_PRESETS.forEach { pr ->
                            val c = parseHexColor(pr.hex)
                            val selected = s.accentColorHex.equals(pr.hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) palette.textPrimary else palette.border, CircleShape)
                                    .clickable {
                                        hexInput = pr.hex
                                        controller.updateSettings(s.copy(accentColorHex = pr.hex))
                                    }
                            )
                        }
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = {
                                hexInput = it
                                if (it.trim().matches(Regex("^#?[0-9A-Fa-f]{6}$"))) {
                                    val norm = "#" + it.trim().removePrefix("#").uppercase(Locale.US)
                                    controller.updateSettings(s.copy(accentColorHex = norm))
                                }
                            },
                            label = { Text("HEX 1", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.width(108.dp).align(Alignment.CenterVertically)
                        )
                        OutlinedButton(
                            onClick = { hsvPickerTarget = 1 },
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text("🎨 Палитра HSV", fontSize = 11.sp)
                        }
                    }

                    val isAutoAccent2 = s.accentColorHex2.isBlank()
                    Text(
                        text = if (isAutoAccent2) {
                            "Второй акцент (цвет 2): Авто-пара (${palette.resolvedAccent2Hex})"
                        } else {
                            "Второй акцент (цвет 2): ${palette.resolvedAccent2Hex}"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isAutoAccent2) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                                .border(1.dp, if (isAutoAccent2) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                                .clickable {
                                    hexInput2 = ""
                                    controller.updateSettings(s.copy(accentColorHex2 = ""))
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Авто-пара",
                                fontSize = 11.sp,
                                fontWeight = if (isAutoAccent2) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isAutoAccent2) palette.secondaryActionContent else palette.textPrimary
                            )
                        }
                        DESKTOP_ACCENT_PRESETS.forEach { pr ->
                            val c = parseHexColor(pr.hex)
                            val selected = !isAutoAccent2 && s.accentColorHex2.equals(pr.hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) palette.textPrimary else palette.border, CircleShape)
                                    .clickable {
                                        hexInput2 = pr.hex
                                        controller.updateSettings(s.copy(accentColorHex2 = pr.hex))
                                    }
                            )
                        }
                        OutlinedTextField(
                            value = hexInput2,
                            onValueChange = {
                                hexInput2 = it
                                val trimmed = it.trim()
                                if (trimmed.isEmpty()) {
                                    controller.updateSettings(s.copy(accentColorHex2 = ""))
                                } else if (trimmed.matches(Regex("^#?[0-9A-Fa-f]{6}$"))) {
                                    val norm = "#" + trimmed.removePrefix("#").uppercase(Locale.US)
                                    controller.updateSettings(s.copy(accentColorHex2 = norm))
                                }
                            },
                            label = { Text("HEX 2", fontSize = 10.sp) },
                            placeholder = { Text(palette.resolvedAccent2Hex, fontSize = 10.sp, color = palette.textMuted) },
                            singleLine = true,
                            modifier = Modifier.width(108.dp).align(Alignment.CenterVertically)
                        )
                        OutlinedButton(
                            onClick = { hsvPickerTarget = 2 },
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text("🎨 Палитра HSV", fontSize = 11.sp)
                        }
                    }

                    // Отдельный переключатель "Градиент акцентов" + живое превью направлений
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Градиент акцентов", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(
                                    text = if (s.accentGradientEnabled) {
                                        "Вкл: главные кнопки и вкладки переливаются ↙→↗ (цвет 1 → цвет 2), а подвкладки, чипы и шапки — ↖→↘ (цвет 2 → цвет 1)"
                                    } else {
                                        "Выкл: ровная заливка — главные кнопки берут цвет 1, подвкладки и чипы берут цвет 2"
                                    },
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                            Switch(
                                checked = s.accentGradientEnabled,
                                onCheckedChange = { controller.updateSettings(s.copy(accentGradientEnabled = it)) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(palette.primaryActionBrush, RoundedCornerShape(7.dp))
                                    .border(1.dp, palette.primaryActionBorderBrush, RoundedCornerShape(7.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (s.accentGradientEnabled) "↙ → ↗ Главные кнопки" else "Цвет 1 · Главные",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.primaryContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(palette.secondaryActionBrush, RoundedCornerShape(7.dp))
                                    .border(1.dp, palette.secondaryActionBorderBrush, RoundedCornerShape(7.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (s.accentGradientEnabled) "↖ → ↘ Подвкладки и чипы" else "Цвет 2 · Подвкладки",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.secondaryActionContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text("Влияние на кнопки и акценты: ${s.accentButtonsStrength}%", fontSize = 11.sp, color = palette.textSecondary)
                    Slider(
                        value = s.accentButtonsStrength.toFloat(),
                        onValueChange = { controller.updateSettings(s.copy(accentButtonsStrength = it.toInt())) },
                        valueRange = 0f..100f
                    )

                    Text("Влияние на фоны и рамки: ${s.accentSurfacesStrength}%", fontSize = 11.sp, color = palette.textSecondary)
                    Slider(
                        value = s.accentSurfacesStrength.toFloat(),
                        onValueChange = { controller.updateSettings(s.copy(accentSurfacesStrength = it.toInt())) },
                        valueRange = 0f..100f
                    )
                }

                // Обновление приложения (GitHub Releases) — в Настройках, как на Android
                DesktopDashboardUpdateCard(controller, palette)

                if (hsvPickerTarget != 0) {
                    val isPickingSecond = hsvPickerTarget == 2
                    val startHex = if (isPickingSecond) palette.resolvedAccent2Hex else s.accentColorHex
                    val initHsv = remember(hsvPickerTarget, startHex) { hexToHsv(startHex) }
                    var hue by remember(hsvPickerTarget) { mutableFloatStateOf(initHsv.first) }
                    var sat by remember(hsvPickerTarget) { mutableFloatStateOf(initHsv.second) }
                    var bri by remember(hsvPickerTarget) { mutableFloatStateOf(initHsv.third) }
                    val currentHex = remember(hue, sat, bri) { hsvToHex(hue, sat, bri) }
                    val previewColor = remember(currentHex) { parseHexColor(currentHex) }

                    AlertDialog(
                        onDismissRequest = { hsvPickerTarget = 0 },
                        title = {
                            Text(
                                text = if (isPickingSecond) "Палитра HSV — Второй акцент (цвет 2)" else "Палитра HSV — Основной акцент (цвет 1)",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(previewColor)
                                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    )
                                    Column {
                                        Text("Выбранный цвет: $currentHex", fontSize = 12.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                                        Text("H: ${hue.toInt()}° · S: ${sat.toInt()}% · V: ${bri.toInt()}%", fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                    }
                                }
                                Text("Оттенок (Hue): ${hue.toInt()}°", fontSize = 11.sp, color = palette.textSecondary)
                                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
                                Text("Насыщенность (Saturation): ${sat.toInt()}%", fontSize = 11.sp, color = palette.textSecondary)
                                Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..100f)
                                Text("Яркость (Value): ${bri.toInt()}%", fontSize = 11.sp, color = palette.textSecondary)
                                Slider(value = bri, onValueChange = { bri = it }, valueRange = 0f..100f)
                            }
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = { hsvPickerTarget = 0 }) { Text("Отмена") }
                                Button(onClick = {
                                    if (isPickingSecond) {
                                        hexInput2 = currentHex
                                        controller.updateSettings(s.copy(accentColorHex2 = currentHex))
                                    } else {
                                        hexInput = currentHex
                                        controller.updateSettings(s.copy(accentColorHex = currentHex))
                                    }
                                    hsvPickerTarget = 0
                                }) { Text("Применить $currentHex") }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun DesktopProxyChainDialog(
    title: String,
    candidates: List<String>,
    initialHops: List<String>,
    palette: DesktopPalette,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    var selected by remember(initialHops) { mutableStateOf(initialHops) }
    val allItems = remember(candidates, initialHops) { (candidates + initialHops).distinct() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = if (selected.isEmpty()) "Кликайте по прокси в нужном порядке" else "Цепочка: ${selected.joinToString(" → ")}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary
                )
            }
        },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(allItems) { name ->
                    val idx = selected.indexOf(name)
                    val isSelected = idx >= 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                            .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(7.dp))
                            .clickable {
                                selected = if (isSelected) selected.filterNot { it == name } else selected + name
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) palette.primary else palette.surface)
                                .border(1.dp, if (isSelected) palette.primary else palette.border, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSelected) "${idx + 1}" else "",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primaryContent
                            )
                        }
                        Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (selected.isNotEmpty()) {
                    TextButton(onClick = { selected = emptyList() }) { Text("Сбросить", color = palette.danger) }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
                Button(onClick = { onConfirm(selected) }) { Text("ОК") }
            }
        }
    )
}

@Composable
private fun DesktopByeDpiPresetsDialog(
    settings: DesktopSettings,
    zapretStrategies: List<ZapretStrategyItem>,
    palette: DesktopPalette,
    onSelectByeDpi: (DesktopByeDpiPreset) -> Unit,
    onSelectZapret: (ZapretStrategyItem) -> Unit,
    onToggleByeDpiFavorite: (DesktopByeDpiPreset) -> Unit,
    onToggleZapretFavorite: (ZapretStrategyItem) -> Unit,
    onDeleteCustom: (DesktopByeDpiPreset) -> Unit,
    onSyncedPresets: (List<DesktopByeDpiPreset>) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0: Все, 1: ★ Избранные, 2: Zapret, 3: ByeDPI
    var syncBusy by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf("") }
    val favSet = remember(settings.byeDpiFavoritePresetKeys) { settings.byeDpiFavoritePresetKeys.toSet() }
    val favZapretSet = remember(settings.zapretFavoriteStrategies) { settings.zapretFavoriteStrategies.map { it.lowercase() }.toSet() }
    val activeNorm = remember(settings.byeDpiArgs) { DesktopByeDpiManager.normalizeStrategyTemplate(settings.byeDpiArgs) }
    val allCombined = remember(settings.byeDpiCustomPresets, settings.byeDpiSyncedPresets) {
        val seen = linkedSetOf<String>()
        buildList {
            (settings.byeDpiCustomPresets + settings.byeDpiSyncedPresets + DesktopByeDpiManager.BUILTIN_PRESETS).forEach { p ->
                val n = DesktopByeDpiManager.normalizeStrategyTemplate(p.args)
                if (n.isNotBlank() && seen.add(n)) add(p)
            }
        }
    }
    val q = query.trim().lowercase(Locale.US)
    fun matchesBye(p: DesktopByeDpiPreset): Boolean =
        q.isEmpty() || p.title.lowercase(Locale.US).contains(q) || p.args.lowercase(Locale.US).contains(q) || p.description.lowercase(Locale.US).contains(q)
    fun matchesZap(s: ZapretStrategyItem): Boolean =
        q.isEmpty() || s.displayName.lowercase(Locale.US).contains(q) || s.fileName.lowercase(Locale.US).contains(q) || s.winwsArgs.any { it.lowercase(Locale.US).contains(q) }

    val favByeItems = allCombined.filter { favSet.contains(DesktopByeDpiManager.normalizeStrategyTemplate(it.args)) && matchesBye(it) }
    val favZapItems = zapretStrategies.filter { it.fileName.lowercase() in favZapretSet && matchesZap(it) }
    val recentByeItems = settings.byeDpiRecentPresets.filter { matchesBye(it) }
    val recentZapItems = settings.zapretRecentStrategies.mapNotNull { fn ->
        zapretStrategies.firstOrNull { it.fileName.equals(fn, ignoreCase = true) }
    }.filter { matchesZap(it) }
    val customItems = settings.byeDpiCustomPresets.filter { matchesBye(it) }
    val syncedItems = settings.byeDpiSyncedPresets.filter { matchesBye(it) }
    val builtinItems = DesktopByeDpiManager.BUILTIN_PRESETS.filter { matchesBye(it) }
    val filteredZapItems = zapretStrategies.filter { matchesZap(it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Каталог стратегий ByeDPI + Zapret (${allCombined.size + zapretStrategies.size})",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    OutlinedButton(
                        enabled = !syncBusy,
                        onClick = {
                            syncBusy = true
                            syncStatus = "Загрузка стратегий ByeDPI с GitHub..."
                            scope.launch(Dispatchers.IO) {
                                val res = DesktopByeDpiManager.syncPresetsFromGithub()
                                res.onSuccess { list ->
                                    onSyncedPresets(list)
                                    syncStatus = "Загружено ${list.size} стратегий (romanvht/ByeByeDPI)"
                                }.onFailure { err ->
                                    syncStatus = "Ошибка: ${err.message ?: "нет сети"}"
                                }
                                syncBusy = false
                            }
                        }
                    ) { Text(if (syncBusy) "Загрузка…" else "↻ ByeDPI с GitHub", fontSize = 11.sp) }
                }
                if (syncStatus.isNotBlank()) {
                    Text(syncStatus, fontSize = 11.sp, color = palette.primary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 360.dp, max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(
                        0 to "Все (${allCombined.size + zapretStrategies.size})",
                        1 to "Включённые (${favByeItems.size + favZapItems.size})",
                        2 to "Zapret (${zapretStrategies.size})",
                        3 to "ByeDPI (${allCombined.size})"
                    ).forEach { (idx, lbl) ->
                        val act = filterTab == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (act) palette.primary else palette.editorBg)
                                .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { filterTab = idx }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Поиск по названию, файлу general*.bat или аргументам...", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 410.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val showZapret = filterTab == 0 || filterTab == 1 || filterTab == 2
                    val showByeDpi = filterTab == 0 || filterTab == 1 || filterTab == 3
                    val onlyFavs = filterTab == 1

                    if (!onlyFavs && (recentZapItems.isNotEmpty() || recentByeItems.isNotEmpty())) {
                        Text("🕒 Недавно выбранные", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                        if (showZapret) {
                            recentZapItems.forEach { st ->
                                DesktopZapretStrategyCatalogRow(
                                    strategy = st,
                                    isSelected = settings.isZapretActiveStrategy && settings.zapretStrategy.equals(st.fileName, ignoreCase = true),
                                    isFav = st.fileName.lowercase() in favZapretSet,
                                    palette = palette,
                                    onSelect = { onSelectZapret(st) },
                                    onToggleFavorite = { onToggleZapretFavorite(st) }
                                )
                            }
                        }
                        if (showByeDpi) {
                            recentByeItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                    }
                    if (favZapItems.isNotEmpty() || favByeItems.isNotEmpty()) {
                        Text("Включённые стратегии (${favZapItems.size + favByeItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                        if (showZapret) {
                            favZapItems.forEach { st ->
                                DesktopZapretStrategyCatalogRow(
                                    strategy = st,
                                    isSelected = settings.isZapretActiveStrategy && settings.zapretStrategy.equals(st.fileName, ignoreCase = true),
                                    isFav = true,
                                    palette = palette,
                                    onSelect = { onSelectZapret(st) },
                                    onToggleFavorite = { onToggleZapretFavorite(st) }
                                )
                            }
                        }
                        if (showByeDpi) {
                            favByeItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                    }
                    if (!onlyFavs && showZapret && filteredZapItems.isNotEmpty()) {
                        Text("🛡 Стратегии Zapret (${filteredZapItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.warning)
                        filteredZapItems.forEach { st ->
                            DesktopZapretStrategyCatalogRow(
                                strategy = st,
                                isSelected = settings.isZapretActiveStrategy && settings.zapretStrategy.equals(st.fileName, ignoreCase = true),
                                isFav = st.fileName.lowercase() in favZapretSet,
                                palette = palette,
                                onSelect = { onSelectZapret(st) },
                                onToggleFavorite = { onToggleZapretFavorite(st) }
                            )
                        }
                    }
                    if (!onlyFavs && showByeDpi) {
                        if (customItems.isNotEmpty()) {
                            Text("💾 Мои пресеты ByeDPI (${customItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                            customItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, true, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                        if (syncedItems.isNotEmpty()) {
                            Text("↻ Обновлённые с GitHub (${syncedItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.success)
                            syncedItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                        Text("📚 Встроенные пресеты ByeDPI (${builtinItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                        builtinItems.forEach {
                            DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}

@Composable
private fun DesktopZapretStrategyCatalogRow(
    strategy: ZapretStrategyItem,
    isSelected: Boolean,
    isFav: Boolean,
    palette: DesktopPalette,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
            .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(7.dp))
            .clickable { onSelect() }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "[Zapret]",
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    fontWeight = FontWeight.Bold,
                    color = palette.warning
                )
                Text(
                    text = (if (isSelected) "✓ " else "") + strategy.displayName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) palette.primary else palette.textPrimary
                )
            }
            Text(
                text = strategy.winwsArgs.joinToString(" "),
                fontSize = 10.sp,
                fontFamily = DesktopMonoFont,
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(if (isFav) palette.primarySoftBg else palette.surface)
                .border(1.dp, if (isFav) palette.primary else palette.border, RoundedCornerShape(5.dp))
                .clickable { onToggleFavorite() }
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (isFav) "Вкл" else "Выкл",
                fontSize = 10.sp,
                fontWeight = if (isFav) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isFav) palette.primary else palette.textMuted
            )
        }
    }
}

@Composable
private fun DesktopByeDpiPresetRow(
    preset: DesktopByeDpiPreset,
    isByeDpiEngineActive: Boolean,
    activeNorm: String,
    favSet: Set<String>,
    palette: DesktopPalette,
    canDelete: Boolean,
    onSelect: (DesktopByeDpiPreset) -> Unit,
    onToggleFavorite: (DesktopByeDpiPreset) -> Unit,
    onDeleteCustom: (DesktopByeDpiPreset) -> Unit
) {
    val norm = DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
    val isSelected = isByeDpiEngineActive && norm == activeNorm
    val isFav = favSet.contains(norm)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
            .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(7.dp))
            .clickable { onSelect(preset) }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "[ByeDPI]",
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    fontWeight = FontWeight.Bold,
                    color = palette.primary
                )
                Text(
                    text = (if (isSelected) "✓ " else "") + preset.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) palette.primary else palette.textPrimary
                )
            }
            Text(
                text = preset.args,
                fontSize = 11.sp,
                fontFamily = DesktopMonoFont,
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(if (isFav) palette.primarySoftBg else palette.surface)
                .border(1.dp, if (isFav) palette.primary else palette.border, RoundedCornerShape(5.dp))
                .clickable { onToggleFavorite(preset) }
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (isFav) "Вкл" else "Выкл",
                fontSize = 10.sp,
                fontWeight = if (isFav) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isFav) palette.primary else palette.textMuted
            )
        }
        if (canDelete) {
            Text(
                text = "✕",
                fontSize = 12.sp,
                color = palette.danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onDeleteCustom(preset) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun DesktopTestSitesDialog(
    sites: List<String>,
    palette: DesktopPalette,
    onSave: (List<String>) -> Unit,
    onResetDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    var items by remember(sites) { mutableStateOf(sites) }
    var newSite by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Сайты для проверки DPI (${items.size})", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 320.dp, max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Общий список сайтов для тестеров Zapret и ByeDPI. Можно указывать домены (instagram.com) или полные URL.",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newSite,
                        onValueChange = { newSite = it },
                        label = { Text("Домен или URL", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newSite.isNotBlank(),
                        onClick = {
                            val normalized = ZapretManager.normalizeTestUrl(newSite)
                            if (normalized.isNotBlank() && !items.contains(normalized)) {
                                items = items + normalized
                            }
                            newSite = ""
                        }
                    ) { Text("+ Добавить", fontSize = 11.sp) }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items.forEachIndexed { idx, site ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}. ${ZapretManager.displaySiteName(site)}",
                                fontSize = 12.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "✕",
                                fontSize = 12.sp,
                                color = palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { items = items.filterIndexed { i, _ -> i != idx } }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onResetDefault) { Text("По умолчанию (${ZapretManager.DEFAULT_TEST_SITES.size})", color = palette.warning) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
                Button(enabled = items.isNotEmpty(), onClick = { onSave(items) }) { Text("Сохранить") }
            }
        }
    )
}
