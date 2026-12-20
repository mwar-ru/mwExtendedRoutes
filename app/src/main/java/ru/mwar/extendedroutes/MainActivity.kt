@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package ru.mwar.extendedroutes

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mwar.extendedroutes.data.AndroidSyncConflict
import ru.mwar.extendedroutes.data.AppThemeMode
import ru.mwar.extendedroutes.data.ConfigHistoryManager
import ru.mwar.extendedroutes.data.ConfigParts
import ru.mwar.extendedroutes.data.ConfigVersion
import ru.mwar.extendedroutes.data.CoreErrorBannerEvent
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.DnsEnhancedMode
import ru.mwar.extendedroutes.data.EditableRuleEntry
import ru.mwar.extendedroutes.data.ExternalSyncCheckResult
import ru.mwar.extendedroutes.data.MihomoMonitor
import ru.mwar.extendedroutes.data.MihomoMonitorState
import ru.mwar.extendedroutes.data.MultiProxyMode
import ru.mwar.extendedroutes.data.ParsedProxyLink
import ru.mwar.extendedroutes.data.PendingChangeRecord
import ru.mwar.extendedroutes.data.ProfileCollection
import ru.mwar.extendedroutes.data.ProfileStore
import ru.mwar.extendedroutes.data.ProxyGroupRuleBackupPrefs
import ru.mwar.extendedroutes.data.ProxyGroupYamlEntry
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.ProxyYamlEntry
import ru.mwar.extendedroutes.data.RoutingMode
import ru.mwar.extendedroutes.data.RuleMultiHopMode
import ru.mwar.extendedroutes.data.RuleRedirectBackup
import ru.mwar.extendedroutes.data.SyncConfig
import ru.mwar.extendedroutes.jni.CoreBridge
import ru.mwar.extendedroutes.service.ByeDpiPrefs
import ru.mwar.extendedroutes.service.ByeDpiPreset
import ru.mwar.extendedroutes.service.ByeDpiResultSort
import ru.mwar.extendedroutes.service.ByeDpiSettings
import ru.mwar.extendedroutes.service.ByeDpiSiteCheckResult
import ru.mwar.extendedroutes.service.ByeDpiSniSummaryItem
import ru.mwar.extendedroutes.service.ByeDpiSpeedTestResult
import ru.mwar.extendedroutes.service.ByeDpiStrategyGroupResult
import ru.mwar.extendedroutes.service.ByeDpiStrategyTestResult
import ru.mwar.extendedroutes.service.ByeDpiTestPlanItem
import ru.mwar.extendedroutes.service.ByeDpiTestScope
import ru.mwar.extendedroutes.service.ByeDpiTestSniMode
import ru.mwar.extendedroutes.service.ByeDpiTester
import ru.mwar.extendedroutes.service.LocalSmartRuleOverrides
import ru.mwar.extendedroutes.service.MwVpnService
import ru.mwar.extendedroutes.service.ParsedWdttLink
import ru.mwar.extendedroutes.service.PwdttPrefs
import ru.mwar.extendedroutes.service.PwdttProfile
import ru.mwar.extendedroutes.service.TgWsManager
import ru.mwar.extendedroutes.service.TgWsPrefs
import ru.mwar.extendedroutes.service.TgWsReleaseCheck
import ru.mwar.extendedroutes.service.TgWsSettings
import ru.mwar.extendedroutes.ui.ConfigDiffResult
import ru.mwar.extendedroutes.ui.ProxyColorPalette
import ru.mwar.extendedroutes.ui.SimulatedRouteResult
import ru.mwar.extendedroutes.ui.YamlIssueSeverity
import ru.mwar.extendedroutes.ui.YamlSyntaxVisualTransformation
import ru.mwar.extendedroutes.ui.YamlValidationIssue
import ru.mwar.extendedroutes.ui.YamlValidatorAndSimulator
import ru.mwar.extendedroutes.ui.computeConfigLineDiff
import ru.mwar.extendedroutes.ui.findAllMatches
import ru.mwar.extendedroutes.update.ReleaseUpdateInfo
import ru.mwar.extendedroutes.update.UpdateManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_HISTORY_STEPS = 50

data class DeviceAppItem(
    val label: String,
    val packageName: String,
    val uid: Int,
    val isSystem: Boolean
)

private data class ConfigDraftSnapshot(
    val base: TextFieldValue,
    val proxies: TextFieldValue,
    val rules: TextFieldValue,
    val activeSection: Int,
    val unified: TextFieldValue = TextFieldValue(""),
    val isSplitMode: Boolean = true
)

private data class GlobalMatch(
    val section: Int,
    val range: TextRange
)

private data class AppRuleStatus(
    val enabled: Boolean,
    val target: String
)

private data class PendingQuickAdd(
    val packageName: String,
    val target: String,
    val ruleLine: String
)

private data class HighlightedChange(
    val section: Int,
    val range: TextRange,
    val seq: Long
)

private data class ProxyGroupEntry(
    val name: String,
    val enabled: Boolean,
    val sectionIndex: Int
)

private data class RuleArgContext(
    val lineStart: Int,
    val argIndex: Int, // 1 = тип правила (DOMAIN-SUFFIX/DOMAIN-KEYWORD/PROCESS-NAME), 3 = proxy-группа
    val tokenStart: Int,
    val tokenEnd: Int,
    val currentToken: String
)

private val RULE_TYPE_SUGGESTIONS = listOf(
    "DOMAIN-SUFFIX",
    "DOMAIN-KEYWORD",
    "PROCESS-NAME"
)

private val RULES_HEADER_REGEX = Regex("^rules\\s*:", RegexOption.MULTILINE)

private fun detectRuleArgumentContext(text: String, cursor: Int): RuleArgContext? {
    if (cursor < 0 || cursor > text.length) return null
    val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
    val lineEnd = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
    if (lineStart > lineEnd) return null

    // Проверяем, что мы в секции rules: (не срабатываем внутри proxy-groups:)
    val hasRulesHeader = RULES_HEADER_REGEX.containsMatchIn(text)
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

    // Отсекаем хвостовой inline-комментарий (# ...)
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

    if (!hasRulesHeader && !text.substring(payloadStart, payloadEnd).contains(',')) {
        return null
    }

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

    fun makeContext(segIdx: Int, argIndex: Int): RuleArgContext {
        var tStart = rawStarts[segIdx]
        var tEnd = rawEnds[segIdx]
        while (tStart < tEnd && (text[tStart] == ' ' || text[tStart] == '\t')) tStart++
        while (tEnd > tStart && (text[tEnd - 1] == ' ' || text[tEnd - 1] == '\t')) tEnd--
        return RuleArgContext(
            lineStart = lineStart,
            argIndex = argIndex,
            tokenStart = tStart,
            tokenEnd = tEnd,
            currentToken = text.substring(tStart, tEnd)
        )
    }

    // 1-й аргумент (DOMAIN-SUFFIX, DOMAIN-KEYWORD, PROCESS-NAME)
    if (cursor in rawStarts[0]..rawEnds[0]) {
        return makeContext(0, 1)
    }

    // 3-й и последующие аргументы (прокси / цепочка прокси) или 2-й+ для MATCH,<Group>
    val firstArg = text.substring(rawStarts[0], rawEnds[0]).trim()
    val targetStartSeg = if (firstArg.equals("MATCH", ignoreCase = true)) 1 else 2
    if (rawStarts.size > targetStartSeg) {
        val trailingMods = setOf("no-resolve", "src")
        var targetEndSeg = rawStarts.lastIndex
        while (targetEndSeg > targetStartSeg &&
            text.substring(rawStarts[targetEndSeg], rawEnds[targetEndSeg]).trim().lowercase() in trailingMods
        ) {
            targetEndSeg--
        }
        val spanStartRaw = rawStarts[targetStartSeg]
        val spanEndRaw = rawEnds[targetEndSeg]
        if (cursor in spanStartRaw..spanEndRaw) {
            var tStart = spanStartRaw
            var tEnd = spanEndRaw
            while (tStart < tEnd && (text[tStart] == ' ' || text[tStart] == '\t')) tStart++
            while (tEnd > tStart && (text[tEnd - 1] == ' ' || text[tEnd - 1] == '\t')) tEnd--
            return RuleArgContext(
                lineStart = lineStart,
                argIndex = 3,
                tokenStart = tStart,
                tokenEnd = tEnd,
                currentToken = text.substring(tStart, tEnd)
            )
        }
    }

    return null
}

private fun parseProxyChainHops(rawTarget: String): List<String> =
    ProxyLinkParser.parseTargetWithMode(rawTarget).second

private fun formatProxyChainDisplay(
    rawTarget: String,
    globalPriorityMode: Boolean = CoreState.state.value.multiProxyMode == MultiProxyMode.PRIORITY
): String = ProxyLinkParser.formatTargetDisplay(rawTarget, globalPriorityMode)

@Composable
private fun ProxyChainPickerDialog(
    title: String,
    subtitle: String = "",
    candidates: List<String>,
    initialTarget: String,
    allowEmptyConfirm: Boolean = false,
    allowModeSelection: Boolean = true,
    globalPriorityMode: Boolean = CoreState.state.value.multiProxyMode == MultiProxyMode.PRIORITY,
    palette: MwPalette,
    onDismiss: () -> Unit,
    onConfirm: (selectedTarget: String) -> Unit
) {
    val initialParsed = remember(initialTarget) { ProxyLinkParser.parseTargetWithMode(initialTarget) }
    var selectedHops by remember(initialTarget) { mutableStateOf(initialParsed.second) }
    var selectedMode by remember(initialTarget) { mutableStateOf(initialParsed.first) }
    val allOptions = remember(candidates, initialTarget) {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        (candidates + initialParsed.second).forEach { item ->
            val clean = item.trim()
            if (clean.isNotEmpty() && !RuleMultiHopMode.isModeToken(clean) && seen.add(clean.lowercase())) {
                result.add(clean)
            }
        }
        result
    }
    val effectiveIsPriority = when (selectedMode) {
        RuleMultiHopMode.CHAIN -> false
        RuleMultiHopMode.PRIO -> true
        RuleMultiHopMode.DEFAULT -> globalPriorityMode
    }
    val hasLocalLaterHop = remember(selectedHops, effectiveIsPriority) {
        !effectiveIsPriority && selectedHops.drop(1).any { h ->
            val low = h.lowercase()
            low.contains("byedpi") || low.contains("pwdtt") || low == "wdtt"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (allowModeSelection) {
                    val defaultHint = if (globalPriorityMode) "По умолч. (Приор.)" else "По умолч. (Цепь)"
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Логика нескольких прокси в правиле:",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            listOf(
                                RuleMultiHopMode.DEFAULT to defaultHint,
                                RuleMultiHopMode.CHAIN to "Цепочка",
                                RuleMultiHopMode.PRIO to "Приоритет"
                            ).forEach { (m, lbl) ->
                                val active = selectedMode == m
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (active) palette.primary else Color.Transparent)
                                        .clickable { selectedMode = m }
                                        .padding(horizontal = 4.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lbl,
                                        fontSize = 9.5.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) palette.primaryContent else palette.textSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                // Превью текущей выбранной цепочки с порядковыми номерами
                val previewSep = if (effectiveIsPriority) " > " else " → "
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(
                            1.dp,
                            if (selectedHops.isNotEmpty()) palette.primary.copy(alpha = 0.6f) else palette.border,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                selectedHops.isEmpty() -> "Нажмите на прокси по порядку (1, 2, 3…)"
                                selectedHops.size == 1 -> "Выбран 1 узел:"
                                effectiveIsPriority -> "Приоритет (${selectedHops.size}):"
                                else -> "Цепочка (${selectedHops.size}):"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedHops.isNotEmpty()) palette.primary else palette.textMuted
                        )
                        if (selectedHops.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                    .clickable { selectedHops = emptyList() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Сброс", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = palette.danger)
                            }
                        }
                    }
                    if (selectedHops.isNotEmpty()) {
                        Text(
                            text = selectedHops.mapIndexed { idx, hop -> "${idx + 1}. $hop" }.joinToString(previewSep),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        if (allowModeSelection && selectedHops.size >= 2) {
                            val yamlTarget = ProxyLinkParser.formatTargetWithMode(selectedHops, selectedMode)
                            Text(
                                text = "YAML: $yamlTarget",
                                fontSize = 9.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = "Повторный тап по выбранному прокси убирает его и пересчитывает номера.",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    }
                    if (hasLocalLaterHop) {
                        Text(
                            text = "В режиме цепочки локальные ByeDPI / WDTT работают только 1-м звеном.",
                            fontSize = 10.sp,
                            color = palette.warning
                        )
                    }
                }

                // Список прокси и групп с нумерацией выбранных
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 270.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    allOptions.forEach { option ->
                        val orderIdx = selectedHops.indexOfFirst { it.equals(option, ignoreCase = true) }
                        val isSelected = orderIdx >= 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) palette.primarySoftBg else palette.surface)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) palette.primary else palette.border,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    selectedHops = if (isSelected) {
                                        selectedHops.filterIndexed { i, _ -> i != orderIdx }
                                    } else {
                                        selectedHops + option
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) palette.primary else palette.editorBg)
                                    .border(
                                        1.dp,
                                        if (isSelected) palette.primary else palette.border,
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Text(
                                        text = "${orderIdx + 1}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.primaryContent
                                    )
                                }
                            }
                            Text(
                                text = option,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) palette.primarySoftText else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
        confirmButton = {
            Button(
                enabled = allowEmptyConfirm || selectedHops.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.primaryContent
                ),
                onClick = {
                    val result = if (allowModeSelection) {
                        ProxyLinkParser.formatTargetWithMode(selectedHops, selectedMode)
                    } else {
                        selectedHops.joinToString(",")
                    }
                    onConfirm(result)
                }
            ) {
                Text("ОК", fontWeight = FontWeight.SemiBold, color = palette.primaryContent)
            }
        }
    )
}

private fun computeDiffHighlight(oldText: String, newText: String): TextRange? {
    if (oldText == newText) return null
    val minLen = minOf(oldText.length, newText.length)
    var prefix = 0
    while (prefix < minLen && oldText[prefix] == newText[prefix]) {
        prefix++
    }
    var suffix = 0
    while (suffix < (minLen - prefix) &&
        oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
    ) {
        suffix++
    }
    val start = prefix
    val end = (newText.length - suffix).coerceAtLeast(start)
    if (end > start) {
        return TextRange(start, end)
    }
    // Если изменение было чистым удалением — подсвечиваем затронутую строку
    if (newText.isEmpty()) return TextRange(0, 0)
    val safePos = start.coerceIn(0, newText.length)
    val lineStart = if (safePos == 0) 0 else (newText.lastIndexOf('\n', (safePos - 1).coerceAtLeast(0)) + 1)
    val lineEndIdx = newText.indexOf('\n', safePos)
    val lineEnd = if (lineEndIdx < 0) newText.length else lineEndIdx
    return if (lineEnd > lineStart) {
        TextRange(lineStart, lineEnd)
    } else {
        val hiEnd = (safePos + 1).coerceAtMost(newText.length)
        val hiStart = (hiEnd - 1).coerceAtLeast(0)
        TextRange(hiStart, hiEnd)
    }
}

private fun findChangedSectionHighlight(
    oldSnap: ConfigDraftSnapshot,
    newSnap: ConfigDraftSnapshot,
    seq: Long,
    currentSplitMode: Boolean = newSnap.isSplitMode
): HighlightedChange? {
    if (!currentSplitMode) {
        val oldFull = if (!oldSnap.isSplitMode) oldSnap.unified.text else ConfigParts(oldSnap.base.text, oldSnap.proxies.text, oldSnap.rules.text).combineToConfigYaml()
        val newFull = if (!newSnap.isSplitMode) newSnap.unified.text else ConfigParts(newSnap.base.text, newSnap.proxies.text, newSnap.rules.text).combineToConfigYaml()
        if (oldFull != newFull) {
            val range = computeDiffHighlight(oldFull, newFull)
            if (range != null) return HighlightedChange(0, range, seq)
        }
        return null
    }
    val oldSplit = if (oldSnap.isSplitMode) ConfigParts(oldSnap.base.text, oldSnap.proxies.text, oldSnap.rules.text) else ConfigParts.splitFromConfigYaml(oldSnap.unified.text)
    val newSplit = if (newSnap.isSplitMode) ConfigParts(newSnap.base.text, newSnap.proxies.text, newSnap.rules.text) else ConfigParts.splitFromConfigYaml(newSnap.unified.text)
    val order = listOf(newSnap.activeSection.coerceIn(0, 2), 0, 1, 2).distinct()
    for (sec in order) {
        val oldT = when (sec) {
            0 -> oldSplit.base
            1 -> oldSplit.proxies
            else -> oldSplit.rules
        }
        val newT = when (sec) {
            0 -> newSplit.base
            1 -> newSplit.proxies
            else -> newSplit.rules
        }
        if (oldT != newT) {
            val range = computeDiffHighlight(oldT, newT) ?: continue
            return HighlightedChange(sec, range, seq)
        }
    }
    return null
}

private fun toggleCommentOnSelection(field: TextFieldValue): TextFieldValue {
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
private fun SaveFloppyIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(16.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        // Внешний контур дискеты
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.1f, h * 0.1f),
            size = Size(w * 0.8f, h * 0.8f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = stroke
        )
        // Верхняя шторка
        drawRect(
            color = tint,
            topLeft = Offset(w * 0.28f, h * 0.1f),
            size = Size(w * 0.40f, h * 0.28f),
            style = Stroke(width = 1.3.dp.toPx())
        )
        // Нижняя этикетка
        drawRect(
            color = tint,
            topLeft = Offset(w * 0.24f, h * 0.56f),
            size = Size(w * 0.52f, h * 0.34f),
            style = Stroke(width = 1.3.dp.toPx())
        )
    }
}

@Composable
private fun SearchLensIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(16.dp)
) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.30f
        val center = Offset(size.width * 0.42f, size.height * 0.42f)
        drawCircle(
            color = tint,
            radius = r,
            center = center,
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.65f, size.height * 0.65f),
            end = Offset(size.width * 0.89f, size.height * 0.89f),
            strokeWidth = 2.0.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun AppUpdateHeaderIcon(
    tint: Color,
    hasUpdate: Boolean,
    isChecking: Boolean,
    badgeColor: Color,
    modifier: Modifier = Modifier.size(16.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = 1.65.dp.toPx()
        val arcInset = w * 0.12f
        val arcSize = Size(w - arcInset * 2f, h - arcInset * 2f)
        // Круговая дуга обновления (↻)
        drawArc(
            color = tint,
            startAngle = if (isChecking) 15f else 40f,
            sweepAngle = if (isChecking) 290f else 265f,
            useCenter = false,
            topLeft = Offset(arcInset, arcInset),
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Стрелка обновления вверх в центре (↑)
        val cx = w * 0.50f
        val topY = h * 0.28f
        val botY = h * 0.72f
        val wingX = w * 0.16f
        val wingY = h * 0.45f
        drawLine(
            color = tint,
            start = Offset(cx, botY),
            end = Offset(cx, topY),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(cx - wingX, wingY),
            end = Offset(cx, topY),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(cx + wingX, wingY),
            end = Offset(cx, topY),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Индикаторная точка при наличии доступного обновления
        if (hasUpdate) {
            drawCircle(
                color = badgeColor,
                radius = 2.6.dp.toPx(),
                center = Offset(w * 0.84f, h * 0.16f)
            )
        }
    }
}

@Composable
private fun CompactToolButton(
    onClick: () -> Unit,
    palette: MwPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    filled: Boolean = false,
    heightDp: Int = 32,
    horizontalPadDp: Int = 6,
    tooltip: String = "",
    content: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var showTip by remember { mutableStateOf(false) }
    LaunchedEffect(showTip) {
        if (showTip) {
            delay(2400)
            showTip = false
        }
    }
    val bgBrush: Brush = when {
        filled && enabled -> palette.primaryActionBrush
        filled && !enabled -> SolidColor(palette.surfaceAlt)
        active -> palette.softAccentBrush
        else -> SolidColor(Color.Transparent)
    }
    val borderBrush: Brush? = when {
        filled && enabled -> palette.primaryActionBorderBrush
        filled -> null
        active -> palette.secondaryActionBorderBrush
        else -> SolidColor(palette.border)
    }
    Box(
        modifier = modifier
            .height(heightDp.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bgBrush)
            .then(
                if (borderBrush != null) {
                    Modifier.border(1.dp, borderBrush, RoundedCornerShape(7.dp))
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                enabled = true,
                onClick = { if (enabled) onClick() },
                onLongClick = {
                    if (tooltip.isNotBlank()) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showTip = true
                    }
                }
            )
            .padding(horizontal = horizontalPadDp.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
        if (showTip && tooltip.isNotBlank()) {
            Popup(
                alignment = Alignment.BottomCenter,
                offset = IntOffset(0, 82),
                onDismissRequest = { showTip = false }
            ) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = palette.surface,
                    shadowElevation = 6.dp,
                    modifier = Modifier.border(1.dp, palette.primary.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                ) {
                    Text(
                        text = tooltip,
                        fontSize = 11.sp,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

internal data class MwPalette(
    val isDark: Boolean,
    val bg: Color,
    val bgSecondary: Color = bg,
    val surface: Color,
    val surfaceSecondary: Color = surface,
    val surfaceAlt: Color,
    val editorBg: Color,
    val border: Color,
    val borderSecondary: Color = border,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primary: Color,
    val primaryContent: Color,
    val primarySoftBg: Color,
    val primarySoftText: Color,
    val secondary: Color = primary,
    val secondaryContent: Color = primaryContent,
    val secondarySoftBg: Color = primarySoftBg,
    val secondarySoftText: Color = primarySoftText,
    val gradientEnabled: Boolean = true,
    val resolvedAccent2Hex: String = "#7C3AED",
    val danger: Color,
    val dangerSoftBg: Color,
    val success: Color,
    val successSoftBg: Color,
    val warning: Color,
    val warningSoftBg: Color,
    val navBg: Color,
    val navSelectedBg: Color,
    val navSelectedText: Color,
    val navUnselectedText: Color
) {
    /** Уровень 1 (главные кнопки, Старт VPN, активные основные вкладки): ↙ -> ↗ (Accent 1 -> Accent 2) */
    val primaryActionBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(primary, secondary),
                start = Offset(0f, Float.POSITIVE_INFINITY),
                end = Offset(Float.POSITIVE_INFINITY, 0f)
            )
        } else {
            SolidColor(primary)
        }

    /** Уровень 2 (подвкладки, режимы маршрутизации/DNS/темы/масштаба): ↖ -> ↘ (Accent 2 -> Accent 1) */
    val secondaryActionBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(secondary, primary),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(secondary)
        }

    val secondaryActionContent: Color
        get() = if (gradientEnabled) primaryContent else secondaryContent

    val primaryActionBorderBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(primary, secondary),
                start = Offset(0f, Float.POSITIVE_INFINITY),
                end = Offset(Float.POSITIVE_INFINITY, 0f)
            )
        } else {
            SolidColor(primary)
        }

    val secondaryActionBorderBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(secondary, primary),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(secondary)
        }

    /** Карточки контента: мягкий перелив ↙ -> ↗ */
    val cardSurfaceBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(surface, surfaceSecondary),
                start = Offset(0f, Float.POSITIVE_INFINITY),
                end = Offset(Float.POSITIVE_INFINITY, 0f)
            )
        } else {
            SolidColor(surface)
        }

    /** Шапки и верхние панели: встречный перелив ↖ -> ↘ */
    val headerSurfaceBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(surfaceSecondary, surface),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(surface)
        }

    /** Нижняя навигационная панель: встречный перелив ↖ -> ↘ */
    val navSurfaceBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(surfaceSecondary, navBg),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(navBg)
        }

    /** Фон экрана приложения: деликатный перелив ↖ -> ↘ */
    val appBgBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(bg, bgSecondary),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(bg)
        }

    /** Рамки карточек: встречная диагональ ↖ -> ↘ */
    val cardBorderBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(borderSecondary, border),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(border)
        }

    /** Мягкие бейджи и плашки: ↖ -> ↘ */
    val softAccentBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(secondarySoftBg, primarySoftBg),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(secondarySoftBg)
        }

    /** Горизонтальный градиент для индикаторов и полос */
    val horizontalAccentBrush: Brush
        get() = if (gradientEnabled) {
            Brush.horizontalGradient(colors = listOf(primary, secondary))
        } else {
            SolidColor(primary)
        }
}

internal data class AccentColorPreset(
    val label: String,
    val hex: String,
    val color: Color
)

internal val ACCENT_COLOR_PRESETS: List<AccentColorPreset> = listOf(
    AccentColorPreset("Синий", "#2563EB", Color(0xFF2563EB)),
    AccentColorPreset("Голубой", "#0284C7", Color(0xFF0284C7)),
    AccentColorPreset("Бирюзовый", "#0D9488", Color(0xFF0D9488)),
    AccentColorPreset("Изумрудный", "#10B981", Color(0xFF10B981)),
    AccentColorPreset("Фиолетовый", "#7C3AED", Color(0xFF7C3AED)),
    AccentColorPreset("Розовый", "#DB2777", Color(0xFFDB2777)),
    AccentColorPreset("Коралловый", "#EA580C", Color(0xFFEA580C)),
    AccentColorPreset("Янтарный", "#D97706", Color(0xFFD97706)),
    AccentColorPreset("Красный", "#DC2626", Color(0xFFDC2626))
)

internal fun parseAccentHexOrNull(raw: String): Color? {
    val norm = CoreState.normalizeAccentHex(raw)
    if (norm.isBlank()) return null
    return runCatching { Color(android.graphics.Color.parseColor(norm)) }.getOrNull()
}

internal fun formatColorToHex(color: Color): String {
    return String.format(Locale.US, "#%06X", 0xFFFFFF and color.toArgb())
}

private fun computeReadableOnColor(color: Color): Color {
    val lum = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    return if (lum > 0.56f) Color(0xFF0F172A) else Color.White
}

private fun blendColors(from: Color, to: Color, fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * f,
        green = from.green + (to.green - from.green) * f,
        blue = from.blue + (to.blue - from.blue) * f,
        alpha = 1f
    )
}

private fun deriveAccentSoftText(accent: Color, isDark: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    if (isDark) {
        hsv[1] = hsv[1].coerceAtMost(0.55f)
        hsv[2] = hsv[2].coerceAtLeast(0.92f)
    } else {
        hsv[1] = hsv[1].coerceIn(0.45f, 0.95f)
        hsv[2] = hsv[2].coerceAtMost(0.56f)
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun hsvColor(h: Float, s: Float, v: Float): Color {
    return Color(
        android.graphics.Color.HSVToColor(
            floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
        )
    )
}

private fun applyTonalSurfacesFromAccent(
    neutralBase: MwPalette,
    accent: Color,
    isDark: Boolean,
    strengthFraction: Float
): MwPalette {
    val f = strengthFraction.coerceIn(0f, 1f)
    if (f <= 0f) return neutralBase
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    val h = hsv[0]
    val srcSat = hsv[1]
    val satFactor = (srcSat / 0.55f).coerceIn(0f, 1f)
    val fullTonal = if (isDark) {
        neutralBase.copy(
            bg = hsvColor(h, 0.58f * satFactor, 0.14f),
            surface = hsvColor(h, 0.54f * satFactor, 0.22f),
            surfaceAlt = hsvColor(h, 0.56f * satFactor, 0.29f),
            editorBg = hsvColor(h, 0.55f * satFactor, 0.17f),
            navBg = hsvColor(h, 0.54f * satFactor, 0.20f),
            border = hsvColor(h, 0.72f * satFactor, 0.54f),
            divider = hsvColor(h, 0.62f * satFactor, 0.38f),
            textSecondary = hsvColor(h, 0.24f * satFactor, 0.90f),
            textMuted = hsvColor(h, 0.32f * satFactor, 0.72f),
            navUnselectedText = hsvColor(h, 0.30f * satFactor, 0.74f)
        )
    } else {
        neutralBase.copy(
            bg = hsvColor(h, 0.30f * satFactor, 0.94f),
            surface = hsvColor(h, 0.18f * satFactor, 0.985f),
            surfaceAlt = hsvColor(h, 0.38f * satFactor, 0.89f),
            editorBg = hsvColor(h, 0.22f * satFactor, 0.96f),
            navBg = hsvColor(h, 0.20f * satFactor, 0.975f),
            border = hsvColor(h, 0.56f * satFactor, 0.74f),
            divider = hsvColor(h, 0.40f * satFactor, 0.84f),
            textSecondary = hsvColor(h, 0.45f * satFactor, 0.28f),
            textMuted = hsvColor(h, 0.38f * satFactor, 0.46f),
            navUnselectedText = hsvColor(h, 0.40f * satFactor, 0.40f)
        )
    }
    return neutralBase.copy(
        bg = blendColors(neutralBase.bg, fullTonal.bg, f),
        surface = blendColors(neutralBase.surface, fullTonal.surface, f),
        surfaceAlt = blendColors(neutralBase.surfaceAlt, fullTonal.surfaceAlt, f),
        editorBg = blendColors(neutralBase.editorBg, fullTonal.editorBg, f),
        navBg = blendColors(neutralBase.navBg, fullTonal.navBg, f),
        border = blendColors(neutralBase.border, fullTonal.border, f),
        divider = blendColors(neutralBase.divider, fullTonal.divider, f),
        textSecondary = blendColors(neutralBase.textSecondary, fullTonal.textSecondary, f),
        textMuted = blendColors(neutralBase.textMuted, fullTonal.textMuted, f),
        navUnselectedText = blendColors(neutralBase.navUnselectedText, fullTonal.navUnselectedText, f)
    )
}

internal fun deriveCompanionAccentColor(accent: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    val h = hsv[0]
    val s = hsv[1]
    val v = hsv[2]
    if (s < 0.10f) {
        return if (v > 0.55f) Color(0xFF64748B) else Color(0xFF71717A)
    }
    val deltaHue = when {
        h < 35f || h >= 340f -> 26f   // Красный -> Оранжевый, Оранжевый -> Янтарный
        h < 75f -> -26f               // Янтарный/Жёлтый -> Кораллово-оранжевый
        h < 165f -> 28f               // Зелёный/Изумрудный -> Бирюзово-голубой
        h < 235f -> 30f               // Голубой/Синий -> Индиго-фиолетовый
        h < 310f -> 30f               // Фиолетовый -> Розово-пурпурный
        else -> 28f                   // Розовый -> Кораллово-красный
    }
    val nextH = ((h + deltaHue) % 360f + 360f) % 360f
    val nextS = s.coerceIn(0.48f, 0.92f)
    val nextV = v.coerceIn(0.58f, 0.92f)
    return hsvColor(nextH, nextS, nextV)
}

private fun buildMwPalette(
    isDark: Boolean,
    dynamicScheme: ColorScheme? = null,
    customAccentHex: String = "",
    buttonsStrength: Int = CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH,
    surfacesStrength: Int = CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH,
    customAccentHex2: String = "",
    gradientEnabled: Boolean = true
): MwPalette {
    // На 0% оба ползунка дают чистую нейтральную ахроматическую палитру (чёрный, серый, белый)
    val neutralBase = if (isDark) {
        MwPalette(
            isDark = true,
            bg = Color(0xFF0A0A0A),
            bgSecondary = Color(0xFF101012),
            surface = Color(0xFF141414),
            surfaceSecondary = Color(0xFF1A1A1D),
            surfaceAlt = Color(0xFF1F1F1F),
            editorBg = Color(0xFF0E0E0E),
            border = Color(0xFF2E2E2E),
            borderSecondary = Color(0xFF38383D),
            divider = Color(0xFF242424),
            textPrimary = Color(0xFFF5F5F5),
            textSecondary = Color(0xFFD4D4D4),
            textMuted = Color(0xFF8E8E8E),
            primary = Color(0xFF424242),
            primaryContent = Color(0xFFF5F5F5),
            primarySoftBg = Color(0xFF262626),
            primarySoftText = Color(0xFFE0E0E0),
            secondary = Color(0xFF525252),
            secondaryContent = Color(0xFFF5F5F5),
            secondarySoftBg = Color(0xFF2E2E2E),
            secondarySoftText = Color(0xFFE5E5E5),
            gradientEnabled = gradientEnabled,
            danger = Color(0xFFDC2626),
            dangerSoftBg = Color(0xFF450A0A),
            success = Color(0xFF10B981),
            successSoftBg = Color(0xFF064E3B),
            warning = Color(0xFFF59E0B),
            warningSoftBg = Color(0xFF422006),
            navBg = Color(0xFF121212),
            navSelectedBg = Color(0xFF424242),
            navSelectedText = Color(0xFFF5F5F5),
            navUnselectedText = Color(0xFF949494)
        )
    } else {
        MwPalette(
            isDark = false,
            bg = Color(0xFFF2F2F2),
            bgSecondary = Color(0xFFECEEF2),
            surface = Color(0xFFFFFFFF),
            surfaceSecondary = Color(0xFFF7F8FA),
            surfaceAlt = Color(0xFFE5E5E5),
            editorBg = Color(0xFFF8F8F8),
            border = Color(0xFFD4D4D4),
            borderSecondary = Color(0xFFC7CBD2),
            divider = Color(0xFFE5E5E5),
            textPrimary = Color(0xFF121212),
            textSecondary = Color(0xFF383838),
            textMuted = Color(0xFF737373),
            primary = Color(0xFF2E2E2E),
            primaryContent = Color.White,
            primarySoftBg = Color(0xFFE6E6E6),
            primarySoftText = Color(0xFF262626),
            secondary = Color(0xFF474747),
            secondaryContent = Color.White,
            secondarySoftBg = Color(0xFFECECEC),
            secondarySoftText = Color(0xFF2E2E2E),
            gradientEnabled = gradientEnabled,
            danger = Color(0xFFDC2626),
            dangerSoftBg = Color(0xFFFEE2E2),
            success = Color(0xFF059669),
            successSoftBg = Color(0xFFD1FAE5),
            warning = Color(0xFFD97706),
            warningSoftBg = Color(0xFFFEF3C7),
            navBg = Color(0xFFFFFFFF),
            navSelectedBg = Color(0xFF2E2E2E),
            navSelectedText = Color.White,
            navUnselectedText = Color(0xFF525252)
        )
    }

    val bFrac = (buttonsStrength.coerceIn(0, 100) / 100f)
    val sFrac = (surfacesStrength.coerceIn(0, 100) / 100f)
    val customAccent = parseAccentHexOrNull(customAccentHex)
    val defaultBlueAccent = if (isDark) Color(0xFF2563EB) else Color(0xFF1D4ED8)
    val targetAccent = customAccent ?: dynamicScheme?.primary ?: defaultBlueAccent
    val customAccent2 = parseAccentHexOrNull(customAccentHex2)
    val targetAccent2 = customAccent2 ?: deriveCompanionAccentColor(targetAccent)
    val resolvedAccent2Hex = formatColorToHex(targetAccent2)

    var out = if (sFrac <= 0f) {
        neutralBase
    } else if (customAccent == null && dynamicScheme != null) {
        val fullTonal = applyTonalSurfacesFromAccent(neutralBase, targetAccent, isDark, 1f)
        val osMid = neutralBase.copy(
            bg = dynamicScheme.background,
            surface = dynamicScheme.surfaceContainerLow,
            surfaceAlt = dynamicScheme.surfaceVariant,
            editorBg = dynamicScheme.surfaceContainerLowest,
            border = dynamicScheme.outlineVariant,
            divider = dynamicScheme.outlineVariant.copy(alpha = 0.7f),
            textPrimary = dynamicScheme.onBackground,
            textSecondary = dynamicScheme.onSurfaceVariant,
            navBg = dynamicScheme.surfaceContainer
        )
        if (sFrac <= 0.5f) {
            val t = (sFrac / 0.5f).coerceIn(0f, 1f)
            neutralBase.copy(
                bg = blendColors(neutralBase.bg, osMid.bg, t),
                surface = blendColors(neutralBase.surface, osMid.surface, t),
                surfaceAlt = blendColors(neutralBase.surfaceAlt, osMid.surfaceAlt, t),
                editorBg = blendColors(neutralBase.editorBg, osMid.editorBg, t),
                navBg = blendColors(neutralBase.navBg, osMid.navBg, t),
                border = blendColors(neutralBase.border, osMid.border, t),
                divider = blendColors(neutralBase.divider, osMid.divider, t),
                textPrimary = blendColors(neutralBase.textPrimary, osMid.textPrimary, t),
                textSecondary = blendColors(neutralBase.textSecondary, osMid.textSecondary, t)
            )
        } else {
            val t = ((sFrac - 0.5f) / 0.5f).coerceIn(0f, 1f)
            osMid.copy(
                bg = blendColors(osMid.bg, fullTonal.bg, t),
                surface = blendColors(osMid.surface, fullTonal.surface, t),
                surfaceAlt = blendColors(osMid.surfaceAlt, fullTonal.surfaceAlt, t),
                editorBg = blendColors(osMid.editorBg, fullTonal.editorBg, t),
                navBg = blendColors(osMid.navBg, fullTonal.navBg, t),
                border = blendColors(osMid.border, fullTonal.border, t),
                divider = blendColors(osMid.divider, fullTonal.divider, t),
                textSecondary = blendColors(osMid.textSecondary, fullTonal.textSecondary, t),
                textMuted = blendColors(neutralBase.textMuted, fullTonal.textMuted, sFrac),
                navUnselectedText = blendColors(neutralBase.navUnselectedText, fullTonal.navUnselectedText, sFrac)
            )
        }
    } else {
        applyTonalSurfacesFromAccent(neutralBase, targetAccent, isDark, sFrac)
    }

    // Вторая поверхность для мягких направленных градиентов фонов, карточек и рамок
    val secondarySurfaces = if (sFrac > 0f) {
        applyTonalSurfacesFromAccent(neutralBase, targetAccent2, isDark, sFrac)
    } else {
        neutralBase
    }
    out = out.copy(
        bgSecondary = if (sFrac > 0f) secondarySurfaces.bg else neutralBase.bgSecondary,
        surfaceSecondary = if (sFrac > 0f) secondarySurfaces.surface else neutralBase.surfaceSecondary,
        borderSecondary = if (sFrac > 0f) secondarySurfaces.border else neutralBase.borderSecondary,
        gradientEnabled = gradientEnabled,
        resolvedAccent2Hex = resolvedAccent2Hex
    )

    if (bFrac > 0f) {
        val blendedPrimary = blendColors(neutralBase.primary, targetAccent, bFrac)
        val onPrimary = computeReadableOnColor(blendedPrimary)
        val fullSoftBg = if (customAccent == null && dynamicScheme != null) {
            blendColors(dynamicScheme.primaryContainer, targetAccent, 0.25f)
        } else if (isDark) {
            blendColors(out.surface, targetAccent, 0.30f)
        } else {
            blendColors(Color.White, targetAccent, 0.20f)
        }
        val fullSoftText = if (customAccent == null && dynamicScheme != null) {
            dynamicScheme.onPrimaryContainer
        } else {
            deriveAccentSoftText(targetAccent, isDark)
        }
        val blendedSoftBg = blendColors(neutralBase.primarySoftBg, fullSoftBg, bFrac)
        val blendedSoftText = blendColors(neutralBase.primarySoftText, fullSoftText, bFrac)

        val blendedSecondary = blendColors(neutralBase.secondary, targetAccent2, bFrac)
        val onSecondary = computeReadableOnColor(blendedSecondary)
        val fullSoftBg2 = if (isDark) {
            blendColors(out.surfaceSecondary, targetAccent2, 0.30f)
        } else {
            blendColors(Color.White, targetAccent2, 0.20f)
        }
        val fullSoftText2 = deriveAccentSoftText(targetAccent2, isDark)
        val blendedSoftBg2 = blendColors(neutralBase.secondarySoftBg, fullSoftBg2, bFrac)
        val blendedSoftText2 = blendColors(neutralBase.secondarySoftText, fullSoftText2, bFrac)

        out = out.copy(
            primary = blendedPrimary,
            primaryContent = onPrimary,
            primarySoftBg = blendedSoftBg,
            primarySoftText = blendedSoftText,
            secondary = blendedSecondary,
            secondaryContent = onSecondary,
            secondarySoftBg = blendedSoftBg2,
            secondarySoftText = blendedSoftText2,
            navSelectedBg = blendedPrimary,
            navSelectedText = onPrimary
        )
    }
    return out
}

class MainActivity : ComponentActivity() {

    private var shouldAutoStartOnResume = false
    private var awaitingVpnConsent = false
    private var isActivityForeground by mutableStateOf(true)

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        awaitingVpnConsent = false
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        } else {
            CoreState.appendLog("WARN", "UI", "Пользователь отклонил разрешение VpnService")
            CoreState.reportErrorBanner("VpnService", "Разрешение на запуск VPN отклонено пользователем")
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge: точный WindowInsets.ime + нижняя навигация всегда остаётся под клавиатурой
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val isFreshInstall = !File(filesDir, MwVpnService.CONFIG_FILE_NAME).exists() &&
            !File(filesDir, "base.yaml").exists() &&
            !UiPersistPrefs.hasKey(this, UiPersistPrefs.KEY_ANDROID_MINIMAL_MODE)

        CoreState.initPrefs(this)

        if (isFreshInstall) {
            // Для новых пользователей на Android включаем Минимальный режим + Global (ByeDPI Умный режим + TG-WS)
            UiPersistPrefs.setBool(this, UiPersistPrefs.KEY_ANDROID_MINIMAL_MODE, true)
            UiPersistPrefs.setBool(this, UiPersistPrefs.KEY_MINIMAL_V0911_MIGRATED, true)
            CoreState.setRoutingMode(this, RoutingMode.GLOBAL)
            CoreState.setGlobalProxyGroup(this, "Proxy-ByeDPI")
            val curBye = ByeDpiPrefs.load(this)
            ByeDpiPrefs.save(this, curBye.copy(enabled = true))
            ByeDpiPrefs.saveSmartModeEnabled(this, true)
            val curTg = TgWsPrefs.load(this)
            TgWsPrefs.save(this, curTg.copy(enabled = true))
        } else if (!UiPersistPrefs.getBool(this, UiPersistPrefs.KEY_MINIMAL_V0911_MIGRATED, false)) {
            // Однократная миграция v0.9.11: для всех режимов НЕ Rules включаем Минимальный режим по умолчанию,
            // далее выбор пользователя (Минимальный ↔ Полный) сохраняется навсегда.
            if (CoreState.state.value.routingMode != RoutingMode.RULE) {
                UiPersistPrefs.setBool(this, UiPersistPrefs.KEY_ANDROID_MINIMAL_MODE, true)
            } else if (!UiPersistPrefs.hasKey(this, UiPersistPrefs.KEY_ANDROID_MINIMAL_MODE)) {
                UiPersistPrefs.setBool(this, UiPersistPrefs.KEY_ANDROID_MINIMAL_MODE, false)
            }
            UiPersistPrefs.setBool(this, UiPersistPrefs.KEY_MINIMAL_V0911_MIGRATED, true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val loaded = ConfigHistoryManager.loadOrMigrate(filesDir)

        if (intent?.getBooleanExtra(EXTRA_AUTO_START_VPN, false) == true) {
            shouldAutoStartOnResume = false
            requestAndStartVpn()
        } else if (savedInstanceState == null) {
            shouldAutoStartOnResume = true
        }

        setContent {
            val coreState by CoreState.state.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (coreState.themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            val view = LocalView.current
            SideEffect {
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                val insetsController = WindowInsetsControllerCompat(window, view)
                insetsController.isAppearanceLightStatusBars = !isDark
                insetsController.isAppearanceLightNavigationBars = !isDark
            }
            val dynamicScheme = if (coreState.accentColorHex.isBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isDark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            } else {
                null
            }
            val palette = remember(
                isDark,
                dynamicScheme,
                coreState.accentColorHex,
                coreState.accentColorHex2,
                coreState.accentGradientEnabled,
                coreState.accentButtonsStrength,
                coreState.accentSurfacesStrength
            ) {
                buildMwPalette(
                    isDark = isDark,
                    dynamicScheme = dynamicScheme,
                    customAccentHex = coreState.accentColorHex,
                    buttonsStrength = coreState.accentButtonsStrength,
                    surfacesStrength = coreState.accentSurfacesStrength,
                    customAccentHex2 = coreState.accentColorHex2,
                    gradientEnabled = coreState.accentGradientEnabled
                )
            }
            val colorScheme = remember(isDark, palette) {
                if (isDark) {
                    darkColorScheme(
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
                        surfaceVariant = palette.surfaceAlt,
                        onSurfaceVariant = palette.textSecondary,
                        outline = palette.border
                    )
                } else {
                    lightColorScheme(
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
                        surfaceVariant = palette.surfaceAlt,
                        onSurfaceVariant = palette.textSecondary,
                        outline = palette.border
                    )
                }
            }

            MaterialTheme(colorScheme = colorScheme) {
                MwAppRoot(
                    palette = palette,
                    initialParts = loaded.parts,
                    initialMigrationWarning = loaded.migrationWarningPending,
                    initialVersions = ConfigHistoryManager.listVersions(filesDir),
                    isAppInForeground = isActivityForeground,
                    onToggleVpn = { running ->
                        if (running) stopVpnService() else requestAndStartVpn()
                    },
                    onRestartVpn = {
                        restartVpnService()
                    },
                    onSaveParts = { parts, markRestartIfRunning, note, isNamed ->
                        val prevDiskParts = ConfigHistoryManager.loadOrMigrate(filesDir).parts
                        ru.mwar.extendedroutes.service.LocalSmartRuleOverrides.clearOverridesForUserManualEdit(this, prevDiskParts.rules, parts.rules)
                        val prevIds = ConfigHistoryManager.listVersions(filesDir).map { it.id }.toSet()
                        val versions = ConfigHistoryManager.saveParts(filesDir, parts, note, isNamed)
                        val newlyCreated = versions.firstOrNull { it.id !in prevIds && !it.isNamed }
                        ProfileStore.snapshotCurrentIntoActiveProfile(this, parts)
                        val combinedLen = parts.combineToConfigYaml().length
                        if (markRestartIfRunning && CoreState.state.value.running) {
                            val baseline = CoreState.getSessionBaseline()
                            val beforeSnap = baseline?.parts ?: prevDiskParts
                            val structuralChanged = YamlValidatorAndSimulator.extractStructuralCoreFingerprint(beforeSnap.base) !=
                                YamlValidatorAndSimulator.extractStructuralCoreFingerprint(parts.base)
                            val beforeDirectApps = extractAppRuleStatuses(beforeSnap.rules)
                                .filterValues { it.enabled && it.target.equals("DIRECT", ignoreCase = true) }.keys
                            val afterDirectApps = extractAppRuleStatuses(parts.rules)
                                .filterValues { it.enabled && it.target.equals("DIRECT", ignoreCase = true) }.keys
                            val directAppsChanged = beforeDirectApps != afterDirectApps
                            val syncCfg = ProfileStore.loadSyncConfig(this)
                            val activeProf = ProfileStore.loadCollection(this)?.profiles
                                ?.firstOrNull { it.id == syncCfg.activeProfileId }
                            val profId = activeProf?.id ?: syncCfg.activeProfileId
                            val profName = activeProf?.name ?: "Основной"
                            if (CoreState.checkAndClearManualRollback(this, parts)) {
                                if (CoreState.state.value.running) {
                                    startService(
                                        Intent(this, MwVpnService::class.java)
                                            .setAction(MwVpnService.ACTION_RELOAD)
                                    )
                                }
                            } else if (structuralChanged || directAppsChanged) {
                                CoreState.setConfigNeedsRestart(true)
                                val reasonNote = if (directAppsChanged && !structuralChanged) {
                                    "$note (изменён список DIRECT-приложений ОС)"
                                } else note
                                CoreState.recordPendingChange(
                                    context = this,
                                    requiresRestart = true,
                                    beforeParts = beforeSnap,
                                    profileId = profId,
                                    profileName = profName,
                                    summary = reasonNote,
                                    beforeRoutingMode = baseline?.routingMode ?: CoreState.state.value.routingMode,
                                    beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                                    beforeGlobalGroup = baseline?.globalProxyGroup ?: CoreState.state.value.globalProxyGroup,
                                    beforeGlobalChain = baseline?.globalProxyChain ?: CoreState.state.value.globalProxyChain,
                                    currentParts = parts
                                )
                                CoreState.appendLog("INFO", "UI", "config.yaml сохранён ($combinedLen байт, $reasonNote) — требуется перезапуск службы")
                            } else {
                                if (newlyCreated != null) {
                                    CoreState.recordSessionHotVersionId(newlyCreated.id)
                                }
                                CoreState.recordPendingChange(
                                    context = this,
                                    requiresRestart = false,
                                    beforeParts = beforeSnap,
                                    profileId = profId,
                                    profileName = profName,
                                    summary = note,
                                    beforeRoutingMode = baseline?.routingMode ?: CoreState.state.value.routingMode,
                                    beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                                    beforeGlobalGroup = baseline?.globalProxyGroup ?: CoreState.state.value.globalProxyGroup,
                                    beforeGlobalChain = baseline?.globalProxyChain ?: CoreState.state.value.globalProxyChain,
                                    currentParts = parts
                                )
                                startService(
                                    Intent(this, MwVpnService::class.java)
                                        .setAction(MwVpnService.ACTION_RELOAD)
                                )
                                CoreState.refreshHotReloadState(parts, "На горячую: $note", this)
                                CoreState.appendLog("INFO", "UI", "config.yaml сохранён и применён на горячую ($combinedLen байт, $note)")
                            }
                        } else {
                            CoreState.checkAndClearManualRollback(this, parts)
                            CoreState.appendLog("INFO", "UI", "config.yaml сохранён ($combinedLen байт, $note)")
                        }
                        versions
                    },
                    onApplyExistingVersion = { parts, selectedVersionId, note ->
                        val prevDiskParts = ConfigHistoryManager.loadOrMigrate(filesDir).parts
                        val prevNorm = prevDiskParts.combineToConfigYaml().replace("\r\n", "\n").replace("\r", "\n").trimEnd()
                        val nextNorm = parts.combineToConfigYaml().replace("\r\n", "\n").replace("\r", "\n").trimEnd()
                        val contentChanged = prevNorm != nextNorm
                        ConfigHistoryManager.writeActivePartsWithoutSnapshot(filesDir, parts)
                        ConfigHistoryManager.setActiveVersionId(filesDir, selectedVersionId)
                        val versions = ConfigHistoryManager.listVersions(filesDir)
                        ProfileStore.snapshotCurrentIntoActiveProfile(this, parts)
                        val combinedLen = parts.combineToConfigYaml().length
                        if (contentChanged && CoreState.state.value.running) {
                            val baseline = CoreState.getSessionBaseline()
                            val beforeSnap = baseline?.parts ?: prevDiskParts
                            val structuralChanged = YamlValidatorAndSimulator.extractStructuralCoreFingerprint(beforeSnap.base) !=
                                YamlValidatorAndSimulator.extractStructuralCoreFingerprint(parts.base)
                            val beforeDirectApps = extractAppRuleStatuses(beforeSnap.rules)
                                .filterValues { it.enabled && it.target.equals("DIRECT", ignoreCase = true) }.keys
                            val afterDirectApps = extractAppRuleStatuses(parts.rules)
                                .filterValues { it.enabled && it.target.equals("DIRECT", ignoreCase = true) }.keys
                            val directAppsChanged = beforeDirectApps != afterDirectApps
                            val syncCfg = ProfileStore.loadSyncConfig(this)
                            val activeProf = ProfileStore.loadCollection(this)?.profiles
                                ?.firstOrNull { it.id == syncCfg.activeProfileId }
                            val profId = activeProf?.id ?: syncCfg.activeProfileId
                            val profName = activeProf?.name ?: "Основной"
                            if (CoreState.checkAndClearManualRollback(this, parts)) {
                                startService(
                                    Intent(this, MwVpnService::class.java)
                                        .setAction(MwVpnService.ACTION_RELOAD)
                                )
                            } else if (structuralChanged || directAppsChanged) {
                                CoreState.setConfigNeedsRestart(true)
                                val reasonNote = if (directAppsChanged && !structuralChanged) {
                                    "$note (изменён список DIRECT-приложений ОС)"
                                } else note
                                CoreState.recordPendingChange(
                                    context = this,
                                    requiresRestart = true,
                                    beforeParts = beforeSnap,
                                    profileId = profId,
                                    profileName = profName,
                                    summary = reasonNote,
                                    beforeRoutingMode = baseline?.routingMode ?: CoreState.state.value.routingMode,
                                    beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                                    beforeGlobalGroup = baseline?.globalProxyGroup ?: CoreState.state.value.globalProxyGroup,
                                    beforeGlobalChain = baseline?.globalProxyChain ?: CoreState.state.value.globalProxyChain,
                                    currentParts = parts
                                )
                                CoreState.appendLog("INFO", "UI", "config.yaml применён ($combinedLen байт, $reasonNote) — требуется перезапуск службы")
                            } else {
                                CoreState.recordPendingChange(
                                    context = this,
                                    requiresRestart = false,
                                    beforeParts = beforeSnap,
                                    profileId = profId,
                                    profileName = profName,
                                    summary = note,
                                    beforeRoutingMode = baseline?.routingMode ?: CoreState.state.value.routingMode,
                                    beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                                    beforeGlobalGroup = baseline?.globalProxyGroup ?: CoreState.state.value.globalProxyGroup,
                                    beforeGlobalChain = baseline?.globalProxyChain ?: CoreState.state.value.globalProxyChain,
                                    currentParts = parts
                                )
                                startService(
                                    Intent(this, MwVpnService::class.java)
                                        .setAction(MwVpnService.ACTION_RELOAD)
                                )
                                CoreState.refreshHotReloadState(parts, "На горячую: $note", this)
                                CoreState.appendLog("INFO", "UI", "config.yaml применён на горячую ($combinedLen байт, $note)")
                            }
                        } else {
                            CoreState.checkAndClearManualRollback(this, parts)
                            CoreState.appendLog("INFO", "UI", "Выбрана версия конфига ($combinedLen байт, $note)")
                        }
                        versions
                    },
                    onBackupBeforeReset = { currentSaved ->
                        ConfigHistoryManager.saveVersionSnapshot(filesDir, currentSaved, "До сброса", isNamed = false, markActive = false)
                        ConfigHistoryManager.listVersions(filesDir)
                    },
                    onRenameVersion = { version, newTitle ->
                        ConfigHistoryManager.renameVersion(filesDir, version, newTitle)
                    },
                    onOverwriteVersion = { version, parts ->
                        ConfigHistoryManager.overwriteVersion(filesDir, version, parts, markActive = true)
                    },
                    onDeleteVersion = { version ->
                        ConfigHistoryManager.deleteVersion(filesDir, version)
                    },
                    onDismissMigration = {
                        ConfigHistoryManager.dismissMigrationNotice(filesDir)
                    },
                    onCopyText = { label, text ->
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(label, text))
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isActivityForeground = true
        CoreState.setUiForeground(true)
        if (shouldAutoStartOnResume) {
            shouldAutoStartOnResume = false
            val st = CoreState.state.value
            if (st.autoStartOnOpen && !st.running) {
                CoreState.appendLog("INFO", "UI", "Автозапуск VPN при открытии приложения")
                requestAndStartVpn()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        isActivityForeground = false
        CoreState.setUiForeground(false)
        if (!isChangingConfigurations && !awaitingVpnConsent) {
            shouldAutoStartOnResume = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_START_VPN, false)) {
            shouldAutoStartOnResume = false
            requestAndStartVpn()
        }
    }

    private fun requestAndStartVpn() {
        val prep = VpnService.prepare(this)
        if (prep != null) {
            awaitingVpnConsent = true
            vpnPermissionLauncher.launch(prep)
        } else {
            startVpnService()
        }
    }

    private fun startVpnService() {
        runCatching {
            val intent = Intent(this, MwVpnService::class.java).setAction(MwVpnService.ACTION_START)
            startForegroundService(intent)
        }.onFailure { t ->
            val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            CoreState.appendLog("ERROR", "VpnService", "Не удалось запустить службу: $errText")
            CoreState.reportErrorBanner("VpnService", "Не удалось запустить службу: $errText")
        }
    }

    private fun restartVpnService() {
        val prep = VpnService.prepare(this)
        if (prep != null) {
            awaitingVpnConsent = true
            vpnPermissionLauncher.launch(prep)
        } else {
            runCatching {
                val intent = Intent(this, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_RESTART)
                    .putExtra(MwVpnService.EXTRA_FROM_HOME_UI, true)
                startForegroundService(intent)
            }.onFailure { t ->
                val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                CoreState.appendLog("ERROR", "VpnService", "Не удалось перезапустить службу: $errText")
                CoreState.reportErrorBanner("VpnService", "Не удалось перезапустить службу: $errText")
            }
        }
    }

    private fun stopVpnService() {
        val intent = Intent(this, MwVpnService::class.java)
            .setAction(MwVpnService.ACTION_STOP)
            .putExtra(MwVpnService.EXTRA_FROM_HOME_UI, true)
        startService(intent)
    }

    companion object {
        const val EXTRA_AUTO_START_VPN = "ru.mwar.extendedroutes.EXTRA_AUTO_START_VPN"
    }
}

@Composable
private fun HomeRouteShieldIcon(
    selected: Boolean,
    palette: MwPalette
) {
    val state by CoreState.state.collectAsState()
    val strokeColor = if (selected) palette.navSelectedText else palette.navUnselectedText
    val accentDotColor = when {
        state.running -> palette.success
        selected -> palette.primary
        else -> palette.textMuted.copy(alpha = 0.55f)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier.height(25.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(23.dp)) {
                val w = size.width
                val h = size.height
                val shield = Path().apply {
                    moveTo(w * 0.5f, h * 0.06f)
                    lineTo(w * 0.88f, h * 0.22f)
                    lineTo(w * 0.88f, h * 0.52f)
                    cubicTo(w * 0.88f, h * 0.76f, w * 0.68f, h * 0.89f, w * 0.5f, h * 0.95f)
                    cubicTo(w * 0.32f, h * 0.89f, w * 0.12f, h * 0.76f, w * 0.12f, h * 0.52f)
                    lineTo(w * 0.12f, h * 0.22f)
                    close()
                }
                if (selected) {
                    drawPath(path = shield, color = strokeColor.copy(alpha = 0.14f))
                }
                drawPath(
                    path = shield,
                    color = strokeColor,
                    style = Stroke(
                        width = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                // Внутренний узел маршрутизации (две ветви + центральный узел)
                val cx = w * 0.5f
                val cy = h * 0.49f
                drawLine(
                    color = strokeColor,
                    start = Offset(cx, h * 0.29f),
                    end = Offset(cx, h * 0.71f),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = strokeColor,
                    start = Offset(w * 0.33f, h * 0.49f),
                    end = Offset(w * 0.67f, h * 0.49f),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = accentDotColor,
                    radius = w * 0.12f,
                    center = Offset(cx, cy)
                )
            }
        }
        Box(
            modifier = Modifier.height(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(if (selected) 16.dp else 6.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(if (state.running) palette.success else if (selected) palette.primary else palette.textMuted.copy(alpha = 0.35f))
            )
        }
    }
}

@Composable
internal fun MwVectorIcon(
    kind: String,
    color: Color,
    size: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    val norm = when (kind) {
        "🧹" -> "dns_flush"
        "📊" -> "monitor"
        "⚙" -> "settings"
        "↻", "🔄" -> "restart"
        "↩" -> "rollback"
        "⚡" -> "bolt"
        "🛡" -> "shield"
        "⊞" -> "routes"
        else -> kind
    }
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.13f).coerceAtLeast(1.5f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (norm) {
            "routes" -> {
                val r = w * 0.13f
                drawCircle(color, radius = r, center = Offset(w * 0.24f, h * 0.26f), style = stroke)
                drawCircle(color, radius = r, center = Offset(w * 0.76f, h * 0.26f), style = stroke)
                drawCircle(color, radius = r, center = Offset(w * 0.24f, h * 0.74f), style = stroke)
                drawCircle(color, radius = r, center = Offset(w * 0.76f, h * 0.74f), style = stroke)
                drawLine(color, Offset(w * 0.37f, h * 0.26f), Offset(w * 0.63f, h * 0.26f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.24f, h * 0.39f), Offset(w * 0.24f, h * 0.61f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.36f, h * 0.66f), Offset(w * 0.64f, h * 0.34f), sw, StrokeCap.Round)
            }
            "monitor" -> {
                drawLine(color, Offset(w * 0.14f, h * 0.84f), Offset(w * 0.86f, h * 0.84f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.26f, h * 0.84f), Offset(w * 0.26f, h * 0.54f), sw * 1.45f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.84f), Offset(w * 0.50f, h * 0.34f), sw * 1.45f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.74f, h * 0.84f), Offset(w * 0.74f, h * 0.18f), sw * 1.45f, StrokeCap.Round)
            }
            "settings" -> {
                val cx = w * 0.50f
                val cy = h * 0.50f
                drawCircle(color, radius = w * 0.16f, center = Offset(cx, cy), style = stroke)
                drawCircle(color, radius = w * 0.31f, center = Offset(cx, cy), style = stroke)
                for (i in 0 until 8) {
                    val ang = Math.toRadians(i * 45.0)
                    val x1 = cx + (w * 0.31f * kotlin.math.cos(ang)).toFloat()
                    val y1 = cy + (h * 0.31f * kotlin.math.sin(ang)).toFloat()
                    val x2 = cx + (w * 0.43f * kotlin.math.cos(ang)).toFloat()
                    val y2 = cy + (h * 0.43f * kotlin.math.sin(ang)).toFloat()
                    drawLine(color, Offset(x1, y1), Offset(x2, y2), sw * 1.15f, StrokeCap.Round)
                }
            }
            "dns_flush" -> {
                val inset = w * 0.16f
                drawArc(
                    color = color,
                    startAngle = -35f,
                    sweepAngle = 285f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(w - inset * 2f, h - inset * 2f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.72f, h * 0.16f), Offset(w * 0.84f, h * 0.34f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.84f, h * 0.34f), Offset(w * 0.64f, h * 0.38f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.39f, h * 0.41f), Offset(w * 0.61f, h * 0.63f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.61f, h * 0.41f), Offset(w * 0.39f, h * 0.63f), sw, StrokeCap.Round)
            }
            "restart" -> {
                val inset = w * 0.16f
                drawArc(
                    color = color,
                    startAngle = -45f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(w - inset * 2f, h - inset * 2f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.74f, h * 0.15f), Offset(w * 0.84f, h * 0.34f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.84f, h * 0.34f), Offset(w * 0.64f, h * 0.37f), sw, StrokeCap.Round)
            }
            "rollback" -> {
                drawLine(color, Offset(w * 0.22f, h * 0.42f), Offset(w * 0.42f, h * 0.22f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.22f, h * 0.42f), Offset(w * 0.42f, h * 0.60f), sw, StrokeCap.Round)
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.42f)
                    lineTo(w * 0.62f, h * 0.42f)
                    cubicTo(w * 0.84f, h * 0.42f, w * 0.84f, h * 0.78f, w * 0.58f, h * 0.78f)
                    lineTo(w * 0.34f, h * 0.78f)
                }
                drawPath(p, color = color, style = stroke)
            }
            "sliders" -> {
                drawLine(color, Offset(w * 0.14f, h * 0.28f), Offset(w * 0.86f, h * 0.28f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.14f, h * 0.52f), Offset(w * 0.86f, h * 0.52f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.14f, h * 0.76f), Offset(w * 0.86f, h * 0.76f), sw, StrokeCap.Round)
                drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.34f, h * 0.28f))
                drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.68f, h * 0.52f))
                drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.44f, h * 0.76f))
            }
            "bolt" -> {
                val p = Path().apply {
                    moveTo(w * 0.58f, h * 0.12f)
                    lineTo(w * 0.24f, h * 0.54f)
                    lineTo(w * 0.50f, h * 0.54f)
                    lineTo(w * 0.42f, h * 0.88f)
                    lineTo(w * 0.78f, h * 0.44f)
                    lineTo(w * 0.52f, h * 0.44f)
                    close()
                }
                drawPath(p, color = color, style = stroke)
            }
            "shield" -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.82f, h * 0.24f)
                    lineTo(w * 0.82f, h * 0.52f)
                    cubicTo(w * 0.82f, h * 0.72f, w * 0.66f, h * 0.82f, w * 0.50f, h * 0.88f)
                    cubicTo(w * 0.34f, h * 0.82f, w * 0.18f, h * 0.72f, w * 0.18f, h * 0.52f)
                    lineTo(w * 0.18f, h * 0.24f)
                    close()
                }
                drawPath(p, color = color, style = stroke)
            }
        }
    }
}

private val MW_VECTOR_ICON_KEYS = setOf(
    "routes", "monitor", "settings", "dns_flush", "restart", "rollback", "sliders", "bolt", "shield",
    "🧹", "📊", "⚙", "↻", "🔄", "↩", "⚡", "🛡", "⊞"
)

@Composable
private fun StylizedNavBadge(
    label: String,
    prefixGlyph: String,
    selected: Boolean,
    palette: MwPalette,
    showDirtyDot: Boolean = false,
    subtitle: (@Composable (Color) -> Unit)? = null
) {
    val fg = if (selected) palette.primaryContent else palette.navUnselectedText
    val iconColor = if (selected) palette.primaryContent else palette.textMuted
    val chipBg = if (selected) Color.White.copy(alpha = 0.16f) else palette.surfaceAlt.copy(alpha = 0.65f)
    val chipBorder = if (selected) Color.White.copy(alpha = 0.32f) else palette.border

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier.height(25.dp),
            contentAlignment = Alignment.Center
        ) {
            Box {
                Row(
                    modifier = Modifier
                        .height(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(chipBg)
                        .border(1.1.dp, chipBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (prefixGlyph in MW_VECTOR_ICON_KEYS) {
                        MwVectorIcon(
                            kind = prefixGlyph,
                            color = iconColor,
                            size = 12.dp
                        )
                    } else {
                        Text(
                            text = prefixGlyph,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = iconColor,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = label,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp,
                        color = fg,
                        maxLines = 1
                    )
                }
                if (showDirtyDot) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(palette.warning)
                    )
                }
            }
        }
        Box(
            modifier = Modifier.height(14.dp),
            contentAlignment = Alignment.Center
        ) {
            if (subtitle != null) {
                subtitle(fg)
            } else if (selected) {
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(palette.primary)
                )
            }
        }
    }
}

@Composable
private fun LogsNavCountNumber(color: Color) {
    val state by CoreState.state.collectAsState()
    Text(
        text = "${state.logs.size}",
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = color.copy(alpha = 0.88f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun CompactNavItem(
    selected: Boolean,
    content: @Composable (Color) -> Unit,
    palette: MwPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bgBrush: Brush = if (selected) palette.primaryActionBrush else SolidColor(Color.Transparent)
    val fg = if (selected) palette.navSelectedText else palette.navUnselectedText
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgBrush)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        content(fg)
    }
}

internal object UiPersistPrefs {
    private const val PREFS_NAME = "mw_ui_prefs"

    const val KEY_GLOBAL_LIST_EXPANDED = "global_list_expanded"
    const val KEY_PROXIES_SECTION_COLLAPSED = "proxies_section_collapsed"
    const val KEY_PROXIES_HOME_EXPANDED = "proxies_home_expanded_v14"
    const val KEY_PROXIES_BLOCK_EXPANDED = "proxies_block_expanded"
    const val KEY_PROXIES_GROUPS_EXPANDED = "proxies_groups_expanded_v14"
    const val KEY_PROXIES_STANDALONE_EXPANDED = "proxies_standalone_expanded_v14"
    const val KEY_BYEDPI_BLOCK_EXPANDED = "byedpi_block_expanded"
    const val KEY_BYEDPI_STRATEGIES_EXPANDED = "byedpi_strategies_expanded"
    const val KEY_BYEDPI_SNI_EXPANDED = "byedpi_sni_expanded"
    const val KEY_BYEDPI_TESTER_EXPANDED = "byedpi_tester_expanded"
    const val KEY_BYEDPI_TEST_SITES_EXPANDED = "byedpi_test_sites_expanded"
    const val KEY_BYEDPI_TEST_RESULTS_EXPANDED = "byedpi_test_results_expanded"
    const val KEY_BYEDPI_ARGS_EXPANDED = "byedpi_args_expanded"
    const val KEY_BYEDPI_ROUTING_EXPANDED = "byedpi_routing_expanded"
    const val KEY_RELEASE_NOTES_EXPANDED = "release_notes_expanded"
    const val KEY_CONFIG_SEC0_EXPANDED = "config_sec0_expanded"
    const val KEY_CONFIG_SEC1_EXPANDED = "config_sec1_expanded"
    const val KEY_CONFIG_SEC2_EXPANDED = "config_sec2_expanded"
    const val KEY_CONFIG_SPLIT_BLOCKS = "config_split_blocks"
    const val KEY_LOGS_SUB_TAB = "logs_sub_tab"
    const val KEY_TOPOLOGY_GRAPH_EXPANDED = "topology_graph_expanded"
    const val KEY_SETTINGS_SUB_TAB = "settings_sub_tab"
    const val KEY_ROUTES_SUB_TAB = "routes_sub_tab"
    const val KEY_LIVE_GROUPS_EXPANDED = "live_groups_expanded"
    const val KEY_ANDROID_MINIMAL_MODE = "android_minimal_mode"
    const val KEY_MINIMAL_V0911_MIGRATED = "minimal_mode_v0911_migrated"

    private const val KEY_LAST_APP_VERSION_CODE = "last_app_version_code"
    private const val KEY_LAST_AUTO_EXPANDED_TAG = "last_auto_expanded_update_tag"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasKey(context: Context, key: String): Boolean =
        prefs(context).contains(key)

    fun getBool(context: Context, key: String, default: Boolean): Boolean =
        prefs(context).getBoolean(key, default)

    fun setBool(context: Context, key: String, value: Boolean) {
        prefs(context).edit().putBoolean(key, value).apply()
    }

    fun getInt(context: Context, key: String, default: Int): Int =
        prefs(context).getInt(key, default)

    fun setInt(context: Context, key: String, value: Int) {
        prefs(context).edit().putInt(key, value).apply()
    }

    /**
     * Блок «Описание релиза» по умолчанию свёрнут, а его состояние сохраняется навсегда.
     * Автоматически разворачивается только после обновления версии приложения.
     */
    fun resolveInitialReleaseNotesExpanded(context: Context): Boolean {
        val sp = prefs(context)
        val lastVer = sp.getInt(KEY_LAST_APP_VERSION_CODE, -1)
        val curVer = BuildConfig.VERSION_CODE
        if (lastVer == -1) {
            sp.edit().putInt(KEY_LAST_APP_VERSION_CODE, curVer).apply()
            return sp.getBoolean(KEY_RELEASE_NOTES_EXPANDED, false)
        }
        if (curVer > lastVer) {
            sp.edit()
                .putInt(KEY_LAST_APP_VERSION_CODE, curVer)
                .putBoolean(KEY_RELEASE_NOTES_EXPANDED, true)
                .apply()
            return true
        }
        return sp.getBoolean(KEY_RELEASE_NOTES_EXPANDED, false)
    }

    /**
     * Если при проверке обновлений обнаружен новый тег релиза (isNewer == true),
     * который ранее ещё не разворачивался автоматически — разворачиваем блок один раз.
     */
    fun maybeAutoExpandForNewRelease(context: Context, info: ReleaseUpdateInfo?): Boolean {
        if (info == null || !info.isNewer || info.latestTag.isBlank()) return false
        val sp = prefs(context)
        val lastTag = sp.getString(KEY_LAST_AUTO_EXPANDED_TAG, "").orEmpty()
        if (info.latestTag != lastTag) {
            sp.edit()
                .putString(KEY_LAST_AUTO_EXPANDED_TAG, info.latestTag)
                .putBoolean(KEY_RELEASE_NOTES_EXPANDED, true)
                .apply()
            return true
        }
        return false
    }
}

internal val LocalProxyColors = compositionLocalOf<Map<String, Color>> { emptyMap() }

@Composable
private fun AndroidTopStatusBar(
    palette: MwPalette,
    coreState: CoreUiState,
    profileCollection: ProfileCollection,
    activeProfileId: String,
    downSpeed: Long,
    upSpeed: Long,
    activeConnNames: List<String>,
    checkingUpdate: Boolean,
    hasUpdate: Boolean,
    latestUpdateTag: String = "",
    downloadingUpdate: Boolean = false,
    downloadProgress: Int = 0,
    downloadedApkReady: Boolean = false,
    updateStatusText: String,
    profilesEnabled: Boolean = false,
    onSelectProfile: (String) -> Unit,
    onOpenSettingsProfiles: () -> Unit,
    onCheckUpdateClick: () -> Unit,
    onDownloadOrInstallUpdateClick: () -> Unit = {},
    onOpenUpdateSettings: () -> Unit,
    onClickTestBadge: () -> Unit
) {
    val proxyColors = LocalProxyColors.current
    val haptic = LocalHapticFeedback.current
    var showUpdatePopup by remember { mutableStateOf(false) }
    var showLongTapTip by remember { mutableStateOf(false) }
    var showProfileMenu by remember { mutableStateOf(false) }

    val activeProfileName = remember(profileCollection, activeProfileId) {
        profileCollection.profiles.firstOrNull { it.id == activeProfileId }?.name
            ?: profileCollection.profiles.firstOrNull()?.name
            ?: "Основной"
    }

    LaunchedEffect(showUpdatePopup, checkingUpdate) {
        if (showUpdatePopup && !checkingUpdate) {
            delay(3800)
            showUpdatePopup = false
        }
    }
    LaunchedEffect(showLongTapTip) {
        if (showLongTapTip) {
            delay(2200)
            showLongTapTip = false
        }
    }

    // Единая компактная 2-строчная шапка (бренд + профиль + версия/обновление; статус + скорость + сеть/подключения + DPI-тест)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.headerSurfaceBrush, RoundedCornerShape(10.dp))
            .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Строка 1: Бренд + переключатель профиля + кнопка версии/обновления
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "mwExtendedRoutes",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Кликабельный переключатель профиля (виден только если включена опция профилей)
            if (profilesEnabled) {
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.surfaceAlt)
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .clickable { showProfileMenu = true }
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeProfileName,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 96.dp)
                    )
                    Text("▾", fontSize = 9.5.sp, color = palette.textMuted)
                }
                DropdownMenu(
                    expanded = showProfileMenu,
                    onDismissRequest = { showProfileMenu = false },
                    modifier = Modifier.background(palette.surface)
                ) {
                    profileCollection.profiles.forEach { prof ->
                        val active = prof.id == activeProfileId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (active) "✓ ${prof.name}" else prof.name,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) palette.primary else palette.textPrimary
                                )
                            },
                            onClick = {
                                showProfileMenu = false
                                if (!active) onSelectProfile(prof.id)
                            }
                        )
                    }
                    HorizontalDivider(color = palette.divider)
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "⚙ Управление профилями…",
                                fontSize = 11.5.sp,
                                color = palette.primary
                            )
                        },
                        onClick = {
                            showProfileMenu = false
                            onOpenSettingsProfiles()
                        }
                    )
                }
            }
            }
            // Кнопка версии + проверки обновлений (+ прямая кнопка скачивания/установки, если найдено обновление)
            if (hasUpdate || downloadingUpdate || downloadedApkReady) {
                val dlBg = when {
                    downloadedApkReady -> palette.success.copy(alpha = 0.16f)
                    else -> palette.primarySoftBg
                }
                val dlBorder = when {
                    downloadedApkReady -> palette.success
                    else -> palette.primary
                }
                val dlTint = when {
                    downloadedApkReady -> palette.success
                    else -> palette.primary
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(dlBg)
                        .border(1.dp, dlBorder, RoundedCornerShape(6.dp))
                        .clickable(enabled = !downloadingUpdate && !checkingUpdate) {
                            showLongTapTip = false
                            showUpdatePopup = false
                            onDownloadOrInstallUpdateClick()
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            downloadingUpdate -> "↓ ${downloadProgress}%"
                            downloadedApkReady -> "✓ Установить"
                            latestUpdateTag.isNotBlank() && !profilesEnabled -> "↓ Скачать ${latestUpdateTag}"
                            else -> "↓ Скачать"
                        },
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = dlTint,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Box {
                val btnBg = when {
                    hasUpdate -> palette.warningSoftBg
                    checkingUpdate -> palette.primarySoftBg.copy(alpha = 0.7f)
                    else -> palette.surfaceAlt
                }
                val btnBorder = when {
                    hasUpdate -> palette.warning
                    checkingUpdate -> palette.primary
                    else -> palette.border
                }
                val iconTint = when {
                    hasUpdate -> palette.warning
                    checkingUpdate -> palette.primary
                    else -> palette.textSecondary
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(btnBg)
                        .border(1.dp, btnBorder, RoundedCornerShape(6.dp))
                        .combinedClickable(
                            onClick = {
                                showLongTapTip = false
                                showUpdatePopup = true
                                if (!checkingUpdate) {
                                    onCheckUpdateClick()
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showLongTapTip = true
                            }
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppUpdateHeaderIcon(
                        tint = iconTint,
                        hasUpdate = hasUpdate,
                        isChecking = checkingUpdate,
                        badgeColor = palette.success,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (hasUpdate) FontWeight.Bold else FontWeight.Medium,
                        color = iconTint,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (showLongTapTip || showUpdatePopup) {
                    Popup(
                        alignment = Alignment.BottomEnd,
                        offset = IntOffset(0, 76),
                        onDismissRequest = {
                            showLongTapTip = false
                            showUpdatePopup = false
                        }
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = palette.surface,
                            shadowElevation = 6.dp,
                            modifier = Modifier.border(
                                1.dp,
                                if (hasUpdate) palette.warning else palette.border,
                                RoundedCornerShape(8.dp)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 260.dp)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = when {
                                        showLongTapTip && !showUpdatePopup -> "Проверить обновления приложения"
                                        checkingUpdate -> "⟳ Проверка обновлений GitHub..."
                                        updateStatusText.isNotBlank() -> updateStatusText
                                        else -> "Проверка обновлений"
                                    },
                                    fontSize = 11.sp,
                                    color = if (hasUpdate) palette.warning else palette.textPrimary
                                )
                                if (showUpdatePopup && !checkingUpdate) {
                                    if (hasUpdate || downloadingUpdate || downloadedApkReady) {
                                        Text(
                                            text = when {
                                                downloadingUpdate -> "↓ Загрузка: ${downloadProgress}%..."
                                                downloadedApkReady -> "✓ Установить APK →"
                                                else -> "↓ Скачать ${latestUpdateTag.ifBlank { "обновление" }} →"
                                            },
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (downloadedApkReady) palette.success else palette.warning,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .clickable(enabled = !downloadingUpdate) {
                                                    showUpdatePopup = false
                                                    onDownloadOrInstallUpdateClick()
                                                }
                                                .padding(vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "Открыть раздел «Обновления» →",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                showUpdatePopup = false
                                                onOpenUpdateSettings()
                                            }
                                            .padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // Строка 2: Статус подключения + скорость + сеть/активные прокси + бейдж DPI-теста
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(
                        fontWeight = FontWeight.SemiBold,
                        color = if (coreState.running) palette.success else palette.textMuted
                    )) {
                        append(if (coreState.running) "● Активен" else "○ Выкл")
                    }
                    if (coreState.running) {
                        withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                        withStyle(SpanStyle(color = palette.textSecondary)) {
                            append("↓${MihomoMonitor.formatSpeed(downSpeed)} ↑${MihomoMonitor.formatSpeed(upSpeed)}")
                        }
                    }
                    if (coreState.activeNetworkLabel.isNotBlank()) {
                        withStyle(SpanStyle(color = palette.textMuted)) { append(" · ${coreState.activeNetworkLabel}") }
                    }
                    if (activeConnNames.isNotEmpty()) {
                        withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                        activeConnNames.take(3).forEachIndexed { idx, name ->
                            if (idx > 0) {
                                withStyle(SpanStyle(color = palette.textMuted)) { append(" · ") }
                            }
                            val c = ProxyColorPalette.colorFor(name, proxyColors, palette.isDark)
                            withStyle(SpanStyle(color = c, fontWeight = FontWeight.SemiBold)) {
                                append(name)
                            }
                        }
                    } else if (coreState.running) {
                        withStyle(SpanStyle(color = palette.textMuted)) { append(" · DIRECT") }
                    }
                },
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (ByeDpiLiveTesterState.isBusy) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.primarySoftBg)
                        .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                        .clickable(onClick = onClickTestBadge)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = ByeDpiLiveTesterState.shortStatusBadge.ifBlank { "⚡ Тест" },
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun AndroidGlobalHotReloadBanner(
    palette: MwPalette,
    pendingChange: PendingChangeRecord,
    rulesYamlKey: String,
    onAcceptHotChanges: () -> Unit,
    onDismissHotChanges: () -> Unit,
    onRollbackHotChanges: () -> Unit
) {
    val ctx = LocalContext.current
    var showHotDiff by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.primarySoftBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.primary.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = "⚡ Конфиг изменён на горячую · ${pendingChange.formattedDateTime()} · ${pendingChange.profileName.ifBlank { "Основной" }}",
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (pendingChange.summary.isNotBlank()) {
            Text(
                text = pendingChange.summary,
                fontSize = 10.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.success.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                    .clickable(onClick = onAcceptHotChanges)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("✓ Принять изменения", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.success)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .clickable { showHotDiff = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("± Изменения", fontSize = 10.sp, fontWeight = FontWeight.Medium, color = palette.primary)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.warningSoftBg)
                    .border(1.dp, palette.warning.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                    .clickable(onClick = onRollbackHotChanges)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("↩ Откатить", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.warning)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                    .clickable(onClick = onDismissHotChanges)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("✕ Скрыть", fontSize = 10.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
            }
        }
    }
    if (showHotDiff) {
        val hotDiff = remember(pendingChange, rulesYamlKey) {
            val currentYaml = ConfigHistoryManager.loadOrMigrate(ctx.filesDir).parts.combineToConfigYaml()
            computeConfigLineDiff(pendingChange.beforeCombinedYaml(), currentYaml)
        }
        CompactModalDialog(
            title = "Горячие изменения · ${pendingChange.formattedDateTime()} (${pendingChange.profileName})",
            palette = palette,
            fillHeightFraction = 0.78f,
            onDismiss = { showHotDiff = false },
            footer = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = {
                            showHotDiff = false
                            onAcceptHotChanges()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("✓ Принять", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.success) }
                    TextButton(
                        onClick = {
                            showHotDiff = false
                            onDismissHotChanges()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("✕ Скрыть", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary) }
                    TextButton(
                        onClick = {
                            showHotDiff = false
                            onRollbackHotChanges()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("↩ Откатить", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.warning) }
                    TextButton(
                        onClick = { showHotDiff = false },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("Закрыть", fontSize = 11.5.sp, fontWeight = FontWeight.Medium) }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                AndroidConfigDiffView(diff = hotDiff, palette = palette)
            }
        }
    }
}

@Composable
private fun AndroidConfigDiffView(
    diff: ConfigDiffResult,
    palette: MwPalette,
    modifier: Modifier = Modifier
) {
    val addBg = if (palette.isDark) Color(0xFF143824) else Color(0xFFDCFCE7)
    val addFg = if (palette.isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
    val remBg = if (palette.isDark) Color(0xFF3F171A) else Color(0xFFFEE2E2)
    val remFg = if (palette.isDark) Color(0xFFF87171) else Color(0xFFB91C1C)

    if (!diff.hasChanges) {
        Text("Нет текстовых отличий в YAML (изменились только параметры режима).", fontSize = 11.sp, color = palette.textMuted)
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(7.dp))
            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = "+${diff.addedCount} добавлено · -${diff.removedCount} удалено",
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = palette.textSecondary,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        diff.lines.take(300).forEach { dl ->
            val bg = when (dl.kind) {
                '+' -> addBg
                '-' -> remBg
                else -> Color.Transparent
            }
            val fg = when (dl.kind) {
                '+' -> addFg
                '-' -> remFg
                '.' -> palette.textMuted
                else -> palette.textSecondary
            }
            Text(
                text = if (dl.kind == '.') "   …" else "${dl.kind} ${dl.text}",
                fontSize = 10.sp,
                lineHeight = 13.sp,
                fontFamily = FontFamily.Monospace,
                color = fg,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bg)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AndroidRestartNeededBanner(
    palette: MwPalette,
    oldYaml: String,
    newYaml: String,
    pendingRecord: PendingChangeRecord? = null,
    onRestartVpn: () -> Unit,
    onRevertChanges: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDiffModal by remember { mutableStateOf(false) }
    val diff = remember(oldYaml, newYaml) { computeConfigLineDiff(oldYaml, newYaml) }
    val metaText = if (pendingRecord != null) {
        " · ${pendingRecord.formattedDateTime()} · ${pendingRecord.profileName.ifBlank { "Основной" }}"
    } else ""

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.warningSoftBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.warning, RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "⚠ Требуется перезагрузка$metaText" + if (diff.hasChanges) " (+${diff.addedCount}/-${diff.removedCount})" else "",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                    .clickable { showDiffModal = true }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text("± Изменения", fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.danger.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                    .clickable(onClick = onRevertChanges)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text("↺ Откатить", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.danger)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.warning)
                    .clickable(onClick = onRestartVpn)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("↻ Перезагрузить", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }

    if (showDiffModal) {
        CompactModalDialog(
            title = "Неприменённые изменения$metaText",
            palette = palette,
            fillHeightFraction = 0.78f,
            onDismiss = { showDiffModal = false },
            footer = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = {
                            showDiffModal = false
                            onRevertChanges()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("↺ Откатить", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.danger) }
                    TextButton(
                        onClick = {
                            showDiffModal = false
                            onRestartVpn()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("↻ Перезагрузить", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.primary) }
                    TextButton(
                        onClick = { showDiffModal = false },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("Закрыть", fontSize = 11.5.sp, fontWeight = FontWeight.Medium) }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                AndroidConfigDiffView(diff = diff, palette = palette)
            }
        }
    }
}

@Composable
private fun AndroidSyncConflictDialog(
    conflict: AndroidSyncConflict,
    palette: MwPalette,
    onAcceptExternal: () -> Unit,
    onKeepLocal: () -> Unit,
    onDismiss: () -> Unit
) {
    val diff = remember(conflict.localYaml, conflict.externalYaml) {
        computeConfigLineDiff(conflict.localYaml, conflict.externalYaml)
    }
    CompactModalDialog(
        title = "Конфликт синхронизации (${conflict.displayName})",
        palette = palette,
        fillHeightFraction = 0.82f,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onKeepLocal) {
                Text("Оставить локальную", color = palette.danger)
            }
            TextButton(onClick = onAcceptExternal) {
                Text("Принять из файла", color = palette.primary)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Файл синхронизации изменился извне, пока у вас есть несинхронизированные локальные правки. Ниже отличия локальной версии (-) от внешней (+):",
                fontSize = 11.sp,
                color = palette.textSecondary
            )
            AndroidConfigDiffView(diff = diff, palette = palette)
        }
    }
}

@Composable
private fun MwAppRoot(
    palette: MwPalette,
    initialParts: ConfigParts,
    initialMigrationWarning: Boolean,
    initialVersions: List<ConfigVersion>,
    isAppInForeground: Boolean = true,
    onToggleVpn: (Boolean) -> Unit,
    onRestartVpn: () -> Unit,
    onSaveParts: (ConfigParts, Boolean, String, Boolean) -> List<ConfigVersion>,
    onApplyExistingVersion: (ConfigParts, String, String) -> List<ConfigVersion>,
    onBackupBeforeReset: (ConfigParts) -> List<ConfigVersion>,
    onRenameVersion: (ConfigVersion, String) -> List<ConfigVersion>,
    onOverwriteVersion: (ConfigVersion, ConfigParts) -> List<ConfigVersion>,
    onDeleteVersion: (ConfigVersion) -> List<ConfigVersion>,
    onDismissMigration: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var migrationWarning by remember { mutableStateOf(initialMigrationWarning) }

    var savedParts by remember { mutableStateOf(initialParts) }
    var appliedParts by remember { mutableStateOf(initialParts) }
    var appliedMultiProxyMode by remember { mutableStateOf(CoreState.state.value.multiProxyMode) }
    var pendingSyncConflict by remember { mutableStateOf<AndroidSyncConflict?>(null) }
    var externalSyncBanner by remember { mutableStateOf("") }
    var baseField by remember { mutableStateOf(TextFieldValue(initialParts.base)) }
    var proxiesField by remember { mutableStateOf(TextFieldValue(initialParts.proxies)) }
    var rulesField by remember { mutableStateOf(TextFieldValue(initialParts.rules)) }
    var configSplitBlocks by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_CONFIG_SPLIT_BLOCKS, true))
    }
    var unifiedField by remember { mutableStateOf(TextFieldValue(initialParts.combineToConfigYaml())) }
    var lastUnifiedSyncedCombined by remember { mutableStateOf(initialParts.combineToConfigYaml()) }

    LaunchedEffect(baseField.text, proxiesField.text, rulesField.text) {
        val combined = ConfigParts(baseField.text, proxiesField.text, rulesField.text).combineToConfigYaml()
        if (combined != lastUnifiedSyncedCombined) {
            lastUnifiedSyncedCombined = combined
            if (unifiedField.text != combined) {
                val cur = unifiedField.selection.start.coerceIn(0, combined.length)
                unifiedField = TextFieldValue(combined, TextRange(cur))
            }
        }
    }

    fun setConfigSplitBlocks(nextSplit: Boolean) {
        if (nextSplit == configSplitBlocks) return
        if (nextSplit) {
            val split = ConfigParts.splitFromConfigYaml(unifiedField.text)
            baseField = TextFieldValue(split.base)
            proxiesField = TextFieldValue(split.proxies)
            rulesField = TextFieldValue(split.rules)
            lastUnifiedSyncedCombined = split.combineToConfigYaml()
        } else {
            val combined = ConfigParts(baseField.text, proxiesField.text, rulesField.text).combineToConfigYaml()
            lastUnifiedSyncedCombined = combined
            unifiedField = TextFieldValue(combined)
        }
        configSplitBlocks = nextSplit
        UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_CONFIG_SPLIT_BLOCKS, nextSplit)
    }

    // Состояния сворачивания блоков конфига сохраняются навсегда (по умолчанию развёрнут только блок 3)
    var section0Expanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_CONFIG_SEC0_EXPANDED, false))
    }
    var section1Expanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_CONFIG_SEC1_EXPANDED, false))
    }
    var section2Expanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_CONFIG_SEC2_EXPANDED, true))
    }

    fun setSectionExpanded(idx: Int, expanded: Boolean) {
        when (idx) {
            0 -> {
                section0Expanded = expanded
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_CONFIG_SEC0_EXPANDED, expanded)
            }
            1 -> {
                section1Expanded = expanded
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_CONFIG_SEC1_EXPANDED, expanded)
            }
            else -> {
                section2Expanded = expanded
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_CONFIG_SEC2_EXPANDED, expanded)
            }
        }
    }

    // Состояния скролла всех 5 экранов (и подвкладок Log) хранятся на уровне корня, чтобы сохраняться при переключении
    val dashboardScroll = rememberScrollState()
    val appsListState = rememberLazyListState()
    val editorScroll = rememberScrollState()
    val logsListState = rememberLazyListState()
    val topologyListState = rememberLazyListState()
    val usageScrollState = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val rootScope = rememberCoroutineScope()

    val initialProfilePair = remember { ProfileStore.ensureInitialized(context, initialParts) }
    var profileCollection by remember { mutableStateOf(initialProfilePair.first) }
    var syncConfig by remember { mutableStateOf(initialProfilePair.second) }

    var logsSubTab by remember {
        mutableIntStateOf(UiPersistPrefs.getInt(context, UiPersistPrefs.KEY_LOGS_SUB_TAB, 0).coerceIn(0, 2))
    }
    var settingsSubTab by remember {
        mutableIntStateOf(UiPersistPrefs.getInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, 0).coerceIn(0, 2))
    }
    var routesSubTab by remember {
        mutableIntStateOf(UiPersistPrefs.getInt(context, UiPersistPrefs.KEY_ROUTES_SUB_TAB, 0).coerceIn(0, 1))
    }
    var activeHomeModuleModal by remember { mutableStateOf<String?>(null) }
    var liveGroupsExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_LIVE_GROUPS_EXPANDED, true))
    }
    var topologyGraphExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_TOPOLOGY_GRAPH_EXPANDED, true))
    }
    var monitorPaused by remember { mutableStateOf(false) }

    // Состояние автообновлений вынесено на корневой уровень (индикатор на Главной + в Настройках)
    val initialCachedUpdate = remember { UpdateManager.loadCachedRelease(context) }
    var releaseNotesExpanded by remember {
        val base = UiPersistPrefs.resolveInitialReleaseNotesExpanded(context)
        val expandedOnNewer = UiPersistPrefs.maybeAutoExpandForNewRelease(context, initialCachedUpdate)
        mutableStateOf(base || expandedOnNewer)
    }
    var checkingUpdate by remember { mutableStateOf(false) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var downloadProgressText by remember { mutableStateOf("") }
    var updateInfo by remember { mutableStateOf(initialCachedUpdate) }
    var updateStatus by remember {
        mutableStateOf(
            when {
                initialCachedUpdate != null && initialCachedUpdate.isNewer ->
                    "Доступна новая версия ${initialCachedUpdate.latestTag} (установлена v${BuildConfig.VERSION_NAME})"
                initialCachedUpdate != null ->
                    "Установлена актуальная версия v${BuildConfig.VERSION_NAME} (релиз ${initialCachedUpdate.latestTag})"
                !CoreState.state.value.autoCheckUpdates ->
                    "Автопроверка отключена · нажмите «Проверить»"
                else -> "Проверка обновлений..."
            }
        )
    }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var showInstallPermDialog by remember { mutableStateOf(false) }
    var showFullReleaseNotesModal by remember { mutableStateOf(false) }

    val installPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val apk = downloadedApk
        if (apk != null && apk.exists() && UpdateManager.canInstallPackages(context)) {
            UpdateManager.launchApkInstaller(context, apk)
        } else {
            updateStatus = "Разрешение на установку APK не выдано."
        }
    }

    fun triggerInstallOrAskPermission(apkFile: File) {
        if (UpdateManager.canInstallPackages(context)) {
            UpdateManager.launchApkInstaller(context, apkFile)
        } else {
            showInstallPermDialog = true
        }
    }

    fun runUpdateCheck(force: Boolean) {
        checkingUpdate = true
        updateStatus = "Проверка GitHub Releases..."
        rootScope.launch {
            val res = UpdateManager.checkLatestRelease(context, force = force)
            checkingUpdate = false
            res.onSuccess { info ->
                updateInfo = info
                if (UiPersistPrefs.maybeAutoExpandForNewRelease(context, info)) {
                    releaseNotesExpanded = true
                }
                downloadedApk = null
                val viaSuffix = if (info.checkedVia.isNotBlank() && !info.checkedVia.equals("DIRECT", ignoreCase = true)) {
                    " · через ${info.checkedVia}"
                } else ""
                val baseMsg = if (info.isNewer) {
                    "Доступна новая версия ${info.latestTag} (установлена v${BuildConfig.VERSION_NAME})$viaSuffix"
                } else {
                    "Установлена актуальная версия v${BuildConfig.VERSION_NAME} (релиз ${info.latestTag})$viaSuffix"
                }
                updateStatus = if (info.rateLimitNotice.isNotBlank()) {
                    "$baseMsg · ${info.rateLimitNotice}"
                } else {
                    baseMsg
                }
            }.onFailure { err ->
                if (force) {
                    updateStatus = err.message ?: "Ошибка проверки обновления"
                } else {
                    val cached = UpdateManager.loadCachedRelease(context)
                    if (cached != null) {
                        updateInfo = cached
                        if (UiPersistPrefs.maybeAutoExpandForNewRelease(context, cached)) {
                            releaseNotesExpanded = true
                        }
                        updateStatus = if (cached.isNewer) {
                            "Доступна новая версия ${cached.latestTag} (кэш)"
                        } else {
                            "Актуальная версия v${BuildConfig.VERSION_NAME} (кэш ${cached.latestTag})"
                        }
                    } else {
                        updateStatus = "Нажмите «Проверить» для поиска обновлений"
                    }
                }
            }
        }
    }

    fun handleDownloadOrInstallUpdate() {
        val readyApk = downloadedApk
        if (readyApk != null && readyApk.exists()) {
            triggerInstallOrAskPermission(readyApk)
        } else {
            val info = updateInfo ?: return
            downloadingUpdate = true
            downloadProgress = 0
            downloadProgressText = "Подключение..."
            updateStatus = "Загрузка ${info.assetName}..."
            rootScope.launch {
                val res = UpdateManager.downloadApk(
                    context = context,
                    info = info,
                    onProgress = { pct -> downloadProgress = pct },
                    onDetail = { detail ->
                        downloadProgressText = detail
                        updateStatus = "Загрузка: $detail"
                    }
                )
                downloadingUpdate = false
                downloadProgressText = ""
                res.onSuccess { apkFile ->
                    downloadedApk = apkFile
                    updateStatus = "Загружено (${apkFile.length() / 1024} КБ). Запуск установщика..."
                    triggerInstallOrAskPermission(apkFile)
                }.onFailure { err ->
                    updateStatus = err.message ?: "Не удалось скачать APK"
                }
            }
        }
    }

    // Кэш вкладки «Приложения», чтобы при возврате на неё список не перерисовывался с нуля и не сбрасывал скролл
    var cachedApps by remember { mutableStateOf<List<DeviceAppItem>>(emptyList()) }
    var appsLoading by remember { mutableStateOf(true) }
    var appsSearch by rememberSaveable { mutableStateOf("") }
    var appsShowSystem by rememberSaveable { mutableStateOf(false) }
    var appsSortMode by rememberSaveable { mutableIntStateOf(2) }
    var hasAutoCheckedUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!hasAutoCheckedUpdate) {
            hasAutoCheckedUpdate = true
            if (CoreState.state.value.autoCheckUpdates) {
                runUpdateCheck(force = false)
            } else if (updateInfo == null) {
                updateStatus = "Автопроверка отключена · нажмите «Проверить»"
            }
            val geoDays = CoreState.state.value.geoAutoUpdateDays
            if (geoDays > 0) {
                val nowMs = System.currentTimeMillis()
                val lastMs = CoreState.state.value.geoLastUpdatedMs
                val intervalMs = geoDays.toLong() * 86_400_000L
                if (nowMs - lastMs >= intervalMs) {
                    rootScope.launch(Dispatchers.IO) {
                        CoreState.appendLog("INFO", "GeoDB", "Автообновление Geo-баз (раз в $geoDays дн.)...")
                        val geoRes = ru.mwar.extendedroutes.data.SubscriptionManager.downloadGeoFiles(context.filesDir) {}
                        geoRes.fold(
                            onSuccess = { count ->
                                CoreState.setGeoLastUpdatedMs(context, System.currentTimeMillis())
                                CoreState.appendLog("INFO", "GeoDB", "Geo-базы автоматически обновлены (файлов: $count)")
                            },
                            onFailure = { err ->
                                CoreState.appendLog("WARN", "GeoDB", "Автообновление Geo-баз не удалось (старые базы сохранены): ${err.message}")
                            }
                        )
                    }
                }
            }
        }
    }

    var lastActiveSection by rememberSaveable { mutableIntStateOf(2) }
    var lastCursorOffset by rememberSaveable { mutableIntStateOf(0) }

    // Объединённый стек Undo + Redo на 50 действий для всех 3 блоков конфига
    var undoStack by remember { mutableStateOf<List<ConfigDraftSnapshot>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<ConfigDraftSnapshot>>(emptyList()) }
    var lastEditTimestampMs by remember { mutableLongStateOf(0L) }
    var undoRedoHighlight by remember { mutableStateOf<HighlightedChange?>(null) }
    var highlightSeq by remember { mutableLongStateOf(0L) }

    var configVersions by remember { mutableStateOf(initialVersions) }

    // Состояние Поиска и Замены
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var replaceVisible by rememberSaveable { mutableStateOf(false) }
    var searchExpandedOnly by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var replaceQuery by rememberSaveable { mutableStateOf("") }
    var activeMatchIndex by rememberSaveable { mutableIntStateOf(0) }

    fun currentSnapshot(): ConfigDraftSnapshot = ConfigDraftSnapshot(
        base = baseField,
        proxies = proxiesField,
        rules = rulesField,
        activeSection = lastActiveSection,
        unified = unifiedField,
        isSplitMode = configSplitBlocks
    )

    fun currentDraftParts(): ConfigParts = if (configSplitBlocks) {
        ConfigParts(
            base = baseField.text,
            proxies = proxiesField.text,
            rules = rulesField.text
        )
    } else {
        ConfigParts.splitFromConfigYaml(unifiedField.text)
    }

    fun pushUndoSnapshot(snap: ConfigDraftSnapshot) {
        val last = undoStack.lastOrNull()
        val same = if (snap.isSplitMode) {
            last != null && last.isSplitMode &&
                last.base.text == snap.base.text &&
                last.proxies.text == snap.proxies.text &&
                last.rules.text == snap.rules.text
        } else {
            last != null && !last.isSplitMode && last.unified.text == snap.unified.text
        }
        if (same) {
            return
        }
        undoStack = (undoStack + snap).takeLast(MAX_HISTORY_STEPS)
        redoStack = emptyList()
    }

    fun applyFieldUpdate(section: Int, next: TextFieldValue, forceUndoSnapshot: Boolean = false) {
        val prev = when (section) {
            0 -> baseField
            1 -> proxiesField
            else -> rulesField
        }
        lastActiveSection = section
        lastCursorOffset = next.selection.start

        if (next.text != prev.text) {
            undoRedoHighlight = null
            val now = System.currentTimeMillis()
            val delta = abs(next.text.length - prev.text.length)
            val bigChange = forceUndoSnapshot || delta > 1 || next.text.count { it == '\n' } != prev.text.count { it == '\n' }
            val pauseElapsed = (now - lastEditTimestampMs) > 1200L
            if (bigChange || pauseElapsed || undoStack.isEmpty()) {
                pushUndoSnapshot(currentSnapshot())
            }
            lastEditTimestampMs = now
        }
        when (section) {
            0 -> baseField = next
            1 -> proxiesField = next
            else -> rulesField = next
        }
    }

    fun applyUnifiedUpdate(next: TextFieldValue, forceUndoSnapshot: Boolean = false) {
        val prev = unifiedField
        lastActiveSection = 0
        lastCursorOffset = next.selection.start

        if (next.text != prev.text) {
            undoRedoHighlight = null
            val now = System.currentTimeMillis()
            val delta = abs(next.text.length - prev.text.length)
            val bigChange = forceUndoSnapshot || delta > 1 || next.text.count { it == '\n' } != prev.text.count { it == '\n' }
            val pauseElapsed = (now - lastEditTimestampMs) > 1200L
            if (bigChange || pauseElapsed || undoStack.isEmpty()) {
                pushUndoSnapshot(currentSnapshot())
            }
            lastEditTimestampMs = now
        }
        unifiedField = next
    }

    fun performToggleComment() {
        if (!configSplitBlocks) {
            val cur = unifiedField
            val toggled = toggleCommentOnSelection(cur)
            if (toggled.text != cur.text) {
                pushUndoSnapshot(currentSnapshot())
                undoRedoHighlight = null
                unifiedField = toggled
                lastActiveSection = 0
                lastCursorOffset = toggled.selection.start
            }
            return
        }
        val sec = lastActiveSection.coerceIn(0, 2)
        setSectionExpanded(sec, true)
        val cur = when (sec) {
            0 -> baseField
            1 -> proxiesField
            else -> rulesField
        }
        val toggled = toggleCommentOnSelection(cur)
        if (toggled.text != cur.text) {
            pushUndoSnapshot(currentSnapshot())
            undoRedoHighlight = null
            when (sec) {
                0 -> baseField = toggled
                1 -> proxiesField = toggled
                else -> rulesField = toggled
            }
            lastActiveSection = sec
            lastCursorOffset = toggled.selection.start
        }
    }

    fun restoreDraftSnapshot(target: ConfigDraftSnapshot) {
        if (target.isSplitMode == configSplitBlocks) {
            baseField = target.base
            proxiesField = target.proxies
            rulesField = target.rules
            unifiedField = target.unified
            lastUnifiedSyncedCombined = ConfigParts(target.base.text, target.proxies.text, target.rules.text).combineToConfigYaml()
        } else if (configSplitBlocks) {
            val sp = ConfigParts.splitFromConfigYaml(target.unified.text)
            baseField = TextFieldValue(sp.base)
            proxiesField = TextFieldValue(sp.proxies)
            rulesField = TextFieldValue(sp.rules)
            unifiedField = target.unified
            lastUnifiedSyncedCombined = sp.combineToConfigYaml()
        } else {
            baseField = target.base
            proxiesField = target.proxies
            rulesField = target.rules
            val comb = ConfigParts(target.base.text, target.proxies.text, target.rules.text).combineToConfigYaml()
            unifiedField = TextFieldValue(comb)
            lastUnifiedSyncedCombined = comb
        }
    }

    fun performUndo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.last()
        val current = currentSnapshot()
        val nextUndo = undoStack.dropLast(1)
        val allowedRedo = (MAX_HISTORY_STEPS - nextUndo.size).coerceAtLeast(0)
        undoStack = nextUndo
        redoStack = (redoStack + current).takeLast(allowedRedo)
        restoreDraftSnapshot(prev)
        val diff = findChangedSectionHighlight(current, prev, ++highlightSeq, currentSplitMode = configSplitBlocks)
        if (diff != null) {
            undoRedoHighlight = diff
            lastActiveSection = if (configSplitBlocks) diff.section else 0
            lastCursorOffset = diff.range.start
            if (!configSplitBlocks) {
                val p = diff.range.start.coerceIn(0, unifiedField.text.length)
                unifiedField = unifiedField.copy(selection = TextRange(p))
            } else {
                when (diff.section) {
                    0 -> baseField = baseField.copy(selection = TextRange(diff.range.start.coerceIn(0, baseField.text.length)))
                    1 -> proxiesField = proxiesField.copy(selection = TextRange(diff.range.start.coerceIn(0, proxiesField.text.length)))
                    else -> rulesField = rulesField.copy(selection = TextRange(diff.range.start.coerceIn(0, rulesField.text.length)))
                }
            }
        } else {
            lastActiveSection = if (configSplitBlocks) prev.activeSection else 0
            lastCursorOffset = if (!configSplitBlocks) {
                unifiedField.selection.start
            } else {
                when (prev.activeSection) {
                    0 -> prev.base.selection.start
                    1 -> prev.proxies.selection.start
                    else -> prev.rules.selection.start
                }
            }
        }
    }

    fun performRedo() {
        if (redoStack.isEmpty()) return
        val nextSnap = redoStack.last()
        val current = currentSnapshot()
        val nextRedo = redoStack.dropLast(1)
        val allowedUndo = (MAX_HISTORY_STEPS - nextRedo.size).coerceAtLeast(0)
        redoStack = nextRedo
        undoStack = (undoStack + current).takeLast(allowedUndo)
        restoreDraftSnapshot(nextSnap)
        val diff = findChangedSectionHighlight(current, nextSnap, ++highlightSeq, currentSplitMode = configSplitBlocks)
        if (diff != null) {
            undoRedoHighlight = diff
            lastActiveSection = if (configSplitBlocks) diff.section else 0
            lastCursorOffset = diff.range.start
            if (!configSplitBlocks) {
                val p = diff.range.start.coerceIn(0, unifiedField.text.length)
                unifiedField = unifiedField.copy(selection = TextRange(p))
            } else {
                when (diff.section) {
                    0 -> baseField = baseField.copy(selection = TextRange(diff.range.start.coerceIn(0, baseField.text.length)))
                    1 -> proxiesField = proxiesField.copy(selection = TextRange(diff.range.start.coerceIn(0, proxiesField.text.length)))
                    else -> rulesField = rulesField.copy(selection = TextRange(diff.range.start.coerceIn(0, rulesField.text.length)))
                }
            }
        } else {
            lastActiveSection = if (configSplitBlocks) nextSnap.activeSection else 0
            lastCursorOffset = if (!configSplitBlocks) {
                unifiedField.selection.start
            } else {
                when (nextSnap.activeSection) {
                    0 -> nextSnap.base.selection.start
                    1 -> nextSnap.proxies.selection.start
                    else -> nextSnap.rules.selection.start
                }
            }
        }
    }

    fun normYaml(s: String): String = s.replace("\r\n", "\n").replace("\r", "\n").trimEnd()
    val anySectionDirty = if (configSplitBlocks) {
        normYaml(baseField.text) != normYaml(savedParts.base) ||
            normYaml(proxiesField.text) != normYaml(savedParts.proxies) ||
            normYaml(rulesField.text) != normYaml(savedParts.rules)
    } else {
        normYaml(unifiedField.text) != normYaml(savedParts.combineToConfigYaml())
    }

    val proxyGroupEntries = remember(baseField.text, proxiesField.text, rulesField.text) {
        extractProxyGroupEntriesFromParts(baseField.text, proxiesField.text, rulesField.text)
    }

    val activeProxyNames = remember(proxiesField.text) {
        ProxyLinkParser.extractProxiesFromYaml(proxiesField.text)
            .filter { it.enabled }
            .map { it.name }
    }

    val availableProxyGroups = remember(proxyGroupEntries, activeProxyNames) {
        val activeGroups = proxyGroupEntries.filter { it.enabled }.map { it.name }
        val combined = (activeGroups + activeProxyNames + listOf(TgWsSettings.PROXY_NAME)).distinct()
        if (combined.isEmpty()) listOf("PROXY") else combined
    }

    var editorFontSizeSp by remember { mutableIntStateOf(CoreState.getEditorFontSize(context)) }
    val coreState by CoreState.state.collectAsState()

    LaunchedEffect(tab, routesSubTab, coreState.routingMode) {
        if (((tab == 1 && routesSubTab == 0) || coreState.routingMode == RoutingMode.APPS_ONLY) && appsLoading && cachedApps.isEmpty()) {
            val loaded = withContext(Dispatchers.IO) { loadInstalledApps(context) }
            cachedApps = loaded
            appsLoading = false
        }
    }

    fun mutateProxyGroupEnabled(entry: ProxyGroupEntry, enable: Boolean, markRestart: Boolean = true): ConfigParts {
        val updatedBase = if (entry.sectionIndex == 0) toggleProxyGroupInYaml(baseField.text, entry.name, enable) else baseField.text
        val updatedProxies = if (entry.sectionIndex == 1) toggleProxyGroupInYaml(proxiesField.text, entry.name, enable) else proxiesField.text
        val updatedRules = if (entry.sectionIndex == 2) toggleProxyGroupInYaml(rulesField.text, entry.name, enable) else rulesField.text
        val changed = updatedBase != baseField.text || updatedProxies != proxiesField.text || updatedRules != rulesField.text
        val parts = ConfigParts(base = updatedBase, proxies = updatedProxies, rules = updatedRules)
        if (changed) {
            pushUndoSnapshot(currentSnapshot())
            if (updatedBase != baseField.text) {
                baseField = TextFieldValue(updatedBase, TextRange(updatedBase.length))
            }
            if (updatedProxies != proxiesField.text) {
                proxiesField = TextFieldValue(updatedProxies, TextRange(updatedProxies.length))
            }
            if (updatedRules != rulesField.text) {
                rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
            }
            savedParts = parts
            val note = if (enable) "Группа вкл: ${entry.name}" else "Группа выкл: ${entry.name}"
            configVersions = onSaveParts(parts, markRestart, note, false)
        }
        return parts
    }

    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    var navBarHeightPx by remember { mutableIntStateOf(0) }
    val contentBottomPaddingDp = with(density) {
        maxOf(navBarHeightPx, imeBottomPx).toDp()
    }

    // Баннер конкретных ошибок запуска/перезапуска прокси в шапке всех экранов с управлением прокси (Главная, Приложения, Конфиг):
    // держится минимум 5 секунд, затем исчезает при первом тапе вне его области (как уведомление в Конфиге).
    val activeErrorBanner by CoreState.errorBanner.collectAsState()
    var errorBannerReadyToDismiss by remember { mutableStateOf(false) }
    var errorBannerBoundsInRoot by remember { mutableStateOf<Rect?>(null) }
    var appRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    LaunchedEffect(activeErrorBanner?.seq) {
        if (activeErrorBanner != null) {
            errorBannerReadyToDismiss = false
            delay(5_000L)
            errorBannerReadyToDismiss = true
        } else {
            errorBannerReadyToDismiss = false
            errorBannerBoundsInRoot = null
        }
    }

    val fullYamlForColors = remember(baseField.text, proxiesField.text, rulesField.text) {
        ConfigParts(baseField.text, proxiesField.text, rulesField.text).combineToConfigYaml()
    }
    val proxyColors = remember(fullYamlForColors, palette.isDark) {
        ProxyColorPalette.buildColorMapFromYaml(fullYamlForColors, palette.isDark)
    }
    val monitorState by MihomoMonitor.state.collectAsState()

    var pendingTopologyReroutes by remember { mutableStateOf<Map<String, AndroidTopologyPendingReroute>>(emptyMap()) }
    var topologyRerouteNotice by remember { mutableStateOf("") }

    // Автоскрытие информационного баннера синхронизации через 5 секунд
    LaunchedEffect(externalSyncBanner) {
        if (externalSyncBanner.isNotBlank()) {
            val currentMsg = externalSyncBanner
            delay(5_000L)
            if (externalSyncBanner == currentMsg) {
                externalSyncBanner = ""
            }
        }
    }

    val hasPendingRuntimeChanges = remember(appliedParts, savedParts, coreState.multiProxyMode, appliedMultiProxyMode) {
        normYaml(savedParts.combineToConfigYaml()) != normYaml(appliedParts.combineToConfigYaml()) ||
            coreState.multiProxyMode != appliedMultiProxyMode
    }

    // Фиксируем рабочий снапшот, когда VPN запущен и конфиг синхронизирован с работающим ядром,
    // а также автоматически снимаем флаг перезапуска, если фактических изменений относительно запущенного конфига нет
    LaunchedEffect(coreState.running, coreState.configNeedsRestart, savedParts, coreState.multiProxyMode, hasPendingRuntimeChanges) {
        val liveCore = CoreState.state.value
        if (!liveCore.running) {
            appliedParts = savedParts
            appliedMultiProxyMode = liveCore.multiProxyMode
            pendingTopologyReroutes = emptyMap()
            topologyRerouteNotice = ""
        } else if (!liveCore.configNeedsRestart) {
            appliedParts = savedParts
            appliedMultiProxyMode = liveCore.multiProxyMode
            if (pendingTopologyReroutes.isNotEmpty()) {
                pendingTopologyReroutes = pendingTopologyReroutes
                    .filterKeys { !it.startsWith("sim:") }
                    .mapValues { (_, v) -> if (v.appliedHot) v else v.copy(appliedHot = true) }
            }
            if (externalSyncBanner.contains("перезапустите VPN")) {
                externalSyncBanner = ""
            }
        } else if (!hasPendingRuntimeChanges) {
            CoreState.setConfigNeedsRestart(false)
            if (externalSyncBanner.contains("перезапустите VPN")) {
                externalSyncBanner = ""
            }
        }
    }

    // Синхронизация редактора, savedParts и истории версий при фоновом обновлении конфига (например, «Умное обновление Rules»)
    LaunchedEffect(coreState.configExternalRevision) {
        if (coreState.configExternalRevision > 0L) {
            val loadedParts = withContext(Dispatchers.IO) {
                ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
            }
            val loadedVersions = withContext(Dispatchers.IO) {
                ConfigHistoryManager.listVersions(context.filesDir)
            }
            baseField = TextFieldValue(loadedParts.base)
            proxiesField = TextFieldValue(loadedParts.proxies)
            rulesField = TextFieldValue(loadedParts.rules)
            val comb = loadedParts.combineToConfigYaml()
            unifiedField = TextFieldValue(comb)
            lastUnifiedSyncedCombined = comb
            savedParts = loadedParts
            appliedParts = loadedParts
            configVersions = loadedVersions
        }
    }

    // Живой опрос внешнего файла синхронизации (JSON) — только на переднем плане для экономии батареи
    LaunchedEffect(syncConfig.syncUri, syncConfig.autoSyncOnSave, isAppInForeground) {
        if (!syncConfig.autoSyncOnSave || syncConfig.syncUri.isBlank() || !isAppInForeground) return@LaunchedEffect
        val pollDelayMs = if (syncConfig.syncUri.startsWith("content://")) 30_000L else 15_000L
        while (isAppInForeground) {
            if (pendingSyncConflict == null) {
                val res = withContext(Dispatchers.IO) {
                    ProfileStore.checkExternalSync(context, savedParts)
                }
                when (res) {
                    is ExternalSyncCheckResult.NoChange -> {
                        if (syncConfig.lastSyncError.isNotBlank()) {
                            syncConfig = ProfileStore.clearSyncError(context)
                        }
                        val diskCol = withContext(Dispatchers.IO) { ProfileStore.loadCollection(context) }
                        if (diskCol != null && diskCol.syncHistory != profileCollection.syncHistory) {
                            profileCollection = diskCol
                        }
                    }
                    is ExternalSyncCheckResult.Error -> {
                        if (syncConfig.lastSyncError != res.message) {
                            syncConfig = ProfileStore.recordSyncError(context, res.message)
                        }
                    }
                    is ExternalSyncCheckResult.PullClean -> {
                        val prevSavedRules = savedParts.rules
                        val prevSavedYaml = normYaml(savedParts.combineToConfigYaml())
                        val appliedYaml = normYaml(appliedParts.combineToConfigYaml())
                        val imported = withContext(Dispatchers.IO) {
                            ProfileStore.importSharedBundleJson(context, res.rawJson, mergeProfiles = true)
                        }
                        imported.onSuccess { imp ->
                            val loadedParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                            val queuedSmartDomains = withContext(Dispatchers.IO) {
                                ru.mwar.extendedroutes.service.LocalSmartRuleOverrides.onIncomingSyncedRules(
                                    context,
                                    prevSavedRules,
                                    loadedParts.rules
                                )
                            }
                            if (queuedSmartDomains.isNotEmpty()) {
                                CoreState.appendLog(
                                    "INFO",
                                    "SmartRules-Local",
                                    "В синхронизации обнаружены ByeDPI-правила (${queuedSmartDomains.joinToString(", ")}) — запланирована локальная проверка для телефона"
                                )
                                if (CoreState.state.value.running) {
                                    runCatching {
                                        context.startService(
                                            Intent(context, MwVpnService::class.java)
                                                .setAction(MwVpnService.ACTION_VALIDATE_SYNCED_SMART_RULES)
                                        )
                                    }
                                }
                            }
                            val nextLoadedYaml = normYaml(loadedParts.combineToConfigYaml())
                            val changedFromSaved = nextLoadedYaml != prevSavedYaml
                            val changedFromApplied = nextLoadedYaml != appliedYaml ||
                                CoreState.state.value.multiProxyMode != appliedMultiProxyMode
                            if (changedFromSaved) {
                                baseField = TextFieldValue(loadedParts.base)
                                proxiesField = TextFieldValue(loadedParts.proxies)
                                rulesField = TextFieldValue(loadedParts.rules)
                                val comb = loadedParts.combineToConfigYaml()
                                unifiedField = TextFieldValue(comb)
                                lastUnifiedSyncedCombined = comb
                                savedParts = loadedParts
                                configVersions = ConfigHistoryManager.listVersions(context.filesDir)
                            }
                            profileCollection = imp.collection
                            ProfileStore.markSyncedState(
                                context,
                                res.externalHash,
                                ProfileStore.computeLocalFingerprint(context, loadedParts)
                            )
                            if (changedFromSaved) {
                                if (CoreState.state.value.running && changedFromApplied) {
                                    CoreState.setConfigNeedsRestart(true)
                                    externalSyncBanner = "Подтянуты внешние изменения из JSON — проверьте и перезапустите VPN"
                                } else {
                                    if (CoreState.state.value.running && !changedFromApplied) {
                                        CoreState.setConfigNeedsRestart(false)
                                    }
                                    externalSyncBanner = "Подтянуты внешние изменения из JSON"
                                }
                                syncConfig = ProfileStore.recordSyncStatus(context, "Подтянуто из файла", errorMsg = "")
                                pendingTopologyReroutes = emptyMap()
                                topologyRerouteNotice = ""
                                CoreState.appendLog("INFO", "Sync", "Автоматически подтянуты внешние изменения из файла синхронизации (без автоперезапуска)")
                            } else {
                                if (syncConfig.lastSyncError.isNotBlank()) {
                                    syncConfig = ProfileStore.clearSyncError(context)
                                }
                            }
                        }.onFailure { err ->
                            syncConfig = ProfileStore.recordSyncError(context, err.message ?: "ошибка разбора JSON")
                        }
                    }
                    is ExternalSyncCheckResult.Conflict -> {
                        if (syncConfig.lastSyncError.isNotBlank()) {
                            syncConfig = ProfileStore.clearSyncError(context)
                        }
                        pendingSyncConflict = res.conflict
                    }
                }
            }
            delay(pollDelayMs)
        }
    }

    fun revertPendingChanges() {
        val pc = CoreState.state.value.pendingChange
        val snap = if (pc != null && (pc.beforeBase.isNotBlank() || pc.beforeProxies.isNotBlank() || pc.beforeRules.isNotBlank())) {
            ConfigParts(pc.beforeBase, pc.beforeProxies, pc.beforeRules)
        } else {
            appliedParts
        }
        baseField = TextFieldValue(snap.base)
        proxiesField = TextFieldValue(snap.proxies)
        rulesField = TextFieldValue(snap.rules)
        val comb = snap.combineToConfigYaml()
        unifiedField = TextFieldValue(comb)
        lastUnifiedSyncedCombined = comb
        savedParts = snap
        if (pc != null) {
            CoreState.setMultiProxyMode(context, MultiProxyMode.fromKey(pc.beforeMultiProxyMode))
            if (pc.beforeGlobalGroup.isNotBlank()) CoreState.setGlobalProxyGroup(context, pc.beforeGlobalGroup)
            CoreState.setGlobalProxyChain(context, pc.beforeGlobalChain)
            CoreState.setAppsOnlyBlacklist(context, pc.beforeAppsOnlyBlacklist)
            CoreState.setAppsOnlyProxyTarget(context, pc.beforeAppsOnlyProxyTarget)
            CoreState.setAppsOnlyBlacklistPackages(context, pc.beforeAppsOnlyBlacklistPackages)
        } else if (CoreState.state.value.multiProxyMode != appliedMultiProxyMode) {
            CoreState.setMultiProxyMode(context, appliedMultiProxyMode)
        }
        configVersions = onSaveParts(snap, false, "Откат неприменённых изменений", false)
        CoreState.clearPendingChangeFromHome(context)
        CoreState.setConfigNeedsRestart(false)
        externalSyncBanner = ""
        pendingTopologyReroutes = emptyMap()
        topologyRerouteNotice = ""
        CoreState.appendLog("INFO", "UI", "Неприменённые изменения конфига откачены")
    }

    val topActiveConnNames = remember(
        coreState.running,
        coreState.byeDpiRunning,
        coreState.pwdttRunning,
        coreState.tgWsRunning,
        coreState.routingMode,
        coreState.globalProxyGroup,
        coreState.globalProxyChain,
        coreState.appsOnlyBlacklist,
        coreState.appsOnlyProxyTarget,
        appliedParts
    ) {
        val result = LinkedHashSet<String>()
        val seenLower = HashSet<String>()
        fun addUnique(name: String) {
            val clean = name.trim()
            if (clean.isNotEmpty() && seenLower.add(clean.lowercase(Locale.US))) {
                result.add(clean)
            }
        }
        if (coreState.tgWsRunning) addUnique("TG-WS")

        val builtinsSkip = setOf(
            "DIRECT", "REJECT", "REJECT-DROP", "PASS", "GLOBAL", "COMPATIBLE",
            "BYEDPI", "ZAPRET", "TG-WS", "TG-WS-PROXY", "WDTT", "PWDTT"
        )
        var byeDpiCoveredByGroup = false
        var pwdttCoveredByGroup = false
        var byeDpiDirectInRules = false
        var pwdttDirectInRules = false

        if (coreState.running) {
            val activeGroupsByLower = ProxyLinkParser.extractProxyGroupsDetailed(appliedParts.rules)
                .filter { it.enabled }
                .associateBy { it.name.trim().lowercase(Locale.US) }
            val activeProxiesByLower = ProxyLinkParser.extractProxiesFromYaml(appliedParts.proxies)
                .filter { it.enabled }
                .associateBy { it.name.trim().lowercase(Locale.US) }

            val ruleTargets: List<String> = when (coreState.routingMode) {
                RoutingMode.GLOBAL -> {
                    if (coreState.globalProxyChain.isNotEmpty()) coreState.globalProxyChain
                    else listOfNotNull(coreState.globalProxyGroup.takeIf { it.isNotBlank() })
                }
                RoutingMode.APPS_ONLY -> {
                    if (coreState.appsOnlyBlacklist) {
                        coreState.appsOnlyProxyTarget.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        extractAppRuleStatuses(appliedParts.rules).values
                            .filter { it.enabled }
                            .flatMap { st -> st.target.split(",").map { it.trim() } }
                            .filter { it.isNotEmpty() }
                    }
                }
                RoutingMode.RULE -> {
                    val out = LinkedHashSet<String>()
                    var inRules = false
                    for (line in appliedParts.rules.replace("\r\n", "\n").lines()) {
                        val t = line.trim()
                        if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                            inRules = t.startsWith("rules:")
                            continue
                        }
                        if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
                        val rawRule = t.removePrefix("-").substringBefore("#").trim()
                        if (rawRule.isEmpty()) continue
                        val parts = rawRule.split(",").map { it.trim() }
                        if (parts.size < 2) continue
                        val ruleType = parts[0].uppercase(Locale.US)
                        val targets = when {
                            ruleType in setOf("AND", "OR", "NOT", "SUB-RULE") -> {
                                val afterParen = rawRule.substringAfterLast(')', "")
                                if (afterParen.isNotBlank()) afterParen.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                else emptyList()
                            }
                            ruleType == "MATCH" -> parts.drop(1)
                            else -> parts.drop(2)
                        }
                        targets
                            .filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
                            .filter { it.isNotEmpty() }
                            .forEach { out.add(it) }
                    }
                    out.toList()
                }
                RoutingMode.DIRECT -> emptyList()
            }

            ruleTargets.forEach { rawTarget ->
                val clean = rawTarget.trim()
                val upper = clean.uppercase(Locale.US)
                if (clean.isEmpty() || clean.startsWith("__mw_")) return@forEach
                if (upper == "BYEDPI") {
                    byeDpiDirectInRules = true
                    return@forEach
                }
                if (upper == "WDTT" || upper == "PWDTT") {
                    pwdttDirectInRules = true
                    return@forEach
                }
                if (upper in builtinsSkip) return@forEach
                val lower = clean.lowercase(Locale.US)
                val grp = activeGroupsByLower[lower]
                if (grp != null) {
                    addUnique(grp.name.trim())
                    if (grp.members.any { it.equals("ByeDPI", true) }) {
                        byeDpiCoveredByGroup = true
                    }
                    if (grp.members.any { it.equals("WDTT", true) }) {
                        pwdttCoveredByGroup = true
                    }
                } else {
                    val proxy = activeProxiesByLower[lower]
                    if (proxy != null) {
                        addUnique(proxy.name.trim())
                    }
                }
            }
        }
        if (coreState.byeDpiRunning && (byeDpiDirectInRules || !byeDpiCoveredByGroup)) {
            addUnique("ByeDPI")
        }
        if (coreState.pwdttRunning && (pwdttDirectInRules || !pwdttCoveredByGroup)) {
            addUnique(PwdttPrefs.DEFAULT_FIRST_PROXY_NAME)
        }
        result.take(6)
    }
    val topProfileName = remember(profileCollection, syncConfig.activeProfileId) {
        profileCollection.profiles.firstOrNull { it.id == syncConfig.activeProfileId }?.name.orEmpty()
    }
    val uiScaleFactor = (coreState.uiScalePercent.coerceIn(65, 150)) / 100f
    val scaledDensity = remember(density, uiScaleFactor) {
        Density(
            density = density.density * uiScaleFactor,
            fontScale = density.fontScale
        )
    }

    CompositionLocalProvider(
        LocalProxyColors provides proxyColors,
        LocalDensity provides scaledDensity
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.appBgBrush)
            .onGloballyPositioned { coords -> appRootCoords = coords }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val currentBanner = CoreState.errorBanner.value
                        if (event.type == PointerEventType.Press && tab != 2 && currentBanner != null && errorBannerReadyToDismiss) {
                            val change = event.changes.firstOrNull()
                            if (change != null) {
                                val rootCoords = appRootCoords
                                val bannerRect = errorBannerBoundsInRoot
                                val touchInRoot = if (rootCoords != null && rootCoords.isAttached) {
                                    rootCoords.localToRoot(change.position)
                                } else {
                                    null
                                }
                                val insideBanner = touchInRoot != null && bannerRect != null && bannerRect.contains(touchInRoot)
                                if (!insideBanner) {
                                    CoreState.clearErrorBanner(currentBanner.seq)
                                }
                            }
                        }
                    }
                }
            }
    ) {
        val effectiveBottomPaddingDp = contentBottomPaddingDp + 4.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(
                    start = 10.dp,
                    end = 10.dp,
                    top = 6.dp,
                    bottom = effectiveBottomPaddingDp
                ),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            fun handleRollbackHotChanges() {
                val pc = CoreState.state.value.pendingChange
                val base = CoreState.getSessionBaseline()
                val restoreParts = when {
                    pc != null && (pc.beforeBase.isNotBlank() || pc.beforeProxies.isNotBlank() || pc.beforeRules.isNotBlank()) ->
                        ConfigParts(pc.beforeBase, pc.beforeProxies, pc.beforeRules)
                    base != null -> base.parts
                    else -> null
                }
                if (restoreParts != null) {
                    val dropIds = CoreState.takeSessionHotVersionIds()
                    ConfigHistoryManager.writeActivePartsWithoutSnapshot(context.filesDir, restoreParts)
                    configVersions = ConfigHistoryManager.deleteUnnamedVersionsByIds(context.filesDir, dropIds)
                    val normRestored = normYaml(restoreParts.combineToConfigYaml())
                    val lastManualId = ConfigHistoryManager.getLastManualVersionId(context.filesDir)
                    val matchedLastManual = lastManualId?.let { id ->
                        configVersions.firstOrNull {
                            it.id == id && normYaml(ConfigHistoryManager.readVersionParts(it).combineToConfigYaml()) == normRestored
                        }
                    }
                    val defaultComb = ConfigParts(
                        CoreState.defaultBaseConfigYaml,
                        CoreState.defaultProxiesConfigYaml,
                        CoreState.defaultRulesConfigYaml
                    ).combineToConfigYaml()
                    when {
                        matchedLastManual != null -> ConfigHistoryManager.setActiveVersionId(context.filesDir, matchedLastManual.id)
                        normRestored == normYaml(defaultComb) ->
                            ConfigHistoryManager.setActiveVersionId(context.filesDir, ConfigHistoryManager.REFERENCE_VERSION_ID)
                    }
                    if (pc != null) {
                        CoreState.setMultiProxyMode(context, MultiProxyMode.fromKey(pc.beforeMultiProxyMode))
                        if (pc.beforeGlobalGroup.isNotBlank()) CoreState.setGlobalProxyGroup(context, pc.beforeGlobalGroup)
                        CoreState.setGlobalProxyChain(context, pc.beforeGlobalChain)
                        CoreState.setAppsOnlyBlacklist(context, pc.beforeAppsOnlyBlacklist)
                        CoreState.setAppsOnlyProxyTarget(context, pc.beforeAppsOnlyProxyTarget)
                        CoreState.setAppsOnlyBlacklistPackages(context, pc.beforeAppsOnlyBlacklistPackages)
                    } else if (base != null) {
                        CoreState.setMultiProxyMode(context, base.multiProxyMode)
                        CoreState.setGlobalProxyGroup(context, base.globalProxyGroup)
                        CoreState.setGlobalProxyChain(context, base.globalProxyChain)
                    }
                    baseField = TextFieldValue(restoreParts.base)
                    proxiesField = TextFieldValue(restoreParts.proxies)
                    rulesField = TextFieldValue(restoreParts.rules)
                    val comb = restoreParts.combineToConfigYaml()
                    unifiedField = TextFieldValue(comb)
                    lastUnifiedSyncedCombined = comb
                    savedParts = restoreParts
                    pendingTopologyReroutes = emptyMap()
                    topologyRerouteNotice = ""
                    ProfileStore.snapshotCurrentIntoActiveProfile(context, restoreParts)
                    CoreState.clearPendingChangeFromHome(context)
                    CoreState.setSmartRulesUpdateNotice("")
                    if (CoreState.state.value.running) {
                        context.startService(
                            Intent(context, MwVpnService::class.java)
                                .setAction(MwVpnService.ACTION_RELOAD)
                        )
                    }
                    CoreState.refreshHotReloadState(restoreParts, "")
                    CoreState.appendLog("INFO", "UI", "Изменения откачены к исходной конфигурации (незакреплённые авто-версии удалены)")
                }
            }

            fun handleAcceptHotChanges() {
                val pc = CoreState.state.value.pendingChange
                val base = CoreState.getSessionBaseline()
                val beforeYaml = pc?.beforeCombinedYaml()?.takeIf { it.isNotBlank() }
                    ?: base?.parts?.combineToConfigYaml()
                var updatedManualName: String? = null
                if (!beforeYaml.isNullOrBlank()) {
                    val normBefore = normYaml(beforeYaml)
                    val allList = ConfigHistoryManager.listVersions(context.filesDir)
                    val lastManualId = ConfigHistoryManager.getLastManualVersionId(context.filesDir)
                    val matchedManual = lastManualId?.let { id ->
                        allList.firstOrNull { v ->
                            v.id == id &&
                                v.isNamed &&
                                !v.note.startsWith(ConfigHistoryManager.SMART_RULES_VERSION_PREFIX) &&
                                normYaml(ConfigHistoryManager.readVersionParts(v).combineToConfigYaml()) == normBefore
                        }
                    } ?: allList.firstOrNull { v ->
                        v.isNamed &&
                            !v.note.startsWith(ConfigHistoryManager.SMART_RULES_VERSION_PREFIX) &&
                            normYaml(ConfigHistoryManager.readVersionParts(v).combineToConfigYaml()) == normBefore
                    }
                    if (matchedManual != null) {
                        configVersions = ConfigHistoryManager.overwriteVersion(context.filesDir, matchedManual, savedParts, markActive = true)
                        updatedManualName = matchedManual.note
                    }
                }
                appliedParts = savedParts
                appliedMultiProxyMode = CoreState.state.value.multiProxyMode
                CoreState.captureSessionBaseline(savedParts, clearPendingNotice = true)
                CoreState.clearPendingChangeFromHome(context)
                CoreState.setSmartRulesUpdateNotice("")
                CoreState.refreshHotReloadState(savedParts, "")
                ProfileStore.snapshotCurrentIntoActiveProfile(context, savedParts, bumpTimestamp = false)
                if (updatedManualName != null) {
                    CoreState.appendLog("INFO", "UI", "Горячие изменения приняты и сохранены в ручной именованный конфиг «$updatedManualName» (стал текущей версией, без перезапуска)")
                } else {
                    CoreState.appendLog("INFO", "UI", "Горячие изменения приняты без перезапуска")
                }
            }

            fun handleDismissHotChanges() {
                appliedParts = savedParts
                appliedMultiProxyMode = CoreState.state.value.multiProxyMode
                CoreState.captureSessionBaseline(savedParts, clearPendingNotice = true)
                CoreState.clearPendingChangeFromHome(context)
                CoreState.setSmartRulesUpdateNotice("")
                CoreState.refreshHotReloadState(savedParts, "")
                ProfileStore.snapshotCurrentIntoActiveProfile(context, savedParts, bumpTimestamp = false)
                CoreState.appendLog("INFO", "UI", "Уведомление о горячих изменениях скрыто (без сохранения в ручной конфиг)")
            }

            fun reloadFieldsFromDisk() {
                val loadedParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                baseField = TextFieldValue(loadedParts.base)
                proxiesField = TextFieldValue(loadedParts.proxies)
                rulesField = TextFieldValue(loadedParts.rules)
                val comb = loadedParts.combineToConfigYaml()
                unifiedField = TextFieldValue(comb)
                lastUnifiedSyncedCombined = comb
                savedParts = loadedParts
                configVersions = ConfigHistoryManager.listVersions(context.filesDir)
                ProfileStore.loadCollection(context)?.let { profileCollection = it }
                syncConfig = ProfileStore.loadSyncConfig(context)
            }

            fun activateProfileAndReload(profileId: String) {
                val currentDraft = ConfigParts(baseField.text, proxiesField.text, rulesField.text)
                val activated = ProfileStore.activateProfile(
                    context = context,
                    profileId = profileId,
                    saveCurrentFirst = true,
                    currentPartsOverride = currentDraft
                ) ?: return
                reloadFieldsFromDisk()
                CoreState.appendLog("INFO", "Profiles", "Активирован профиль «${activated.name}»")
                if (CoreState.state.value.running) {
                    onRestartVpn()
                }
            }

            AndroidTopStatusBar(
                palette = palette,
                coreState = coreState,
                profileCollection = profileCollection,
                activeProfileId = syncConfig.activeProfileId,
                downSpeed = monitorState.downSpeed,
                upSpeed = monitorState.upSpeed,
                activeConnNames = topActiveConnNames,
                checkingUpdate = checkingUpdate,
                hasUpdate = updateInfo?.isNewer == true || downloadedApk != null,
                latestUpdateTag = updateInfo?.latestTag.orEmpty(),
                downloadingUpdate = downloadingUpdate,
                downloadProgress = downloadProgress,
                downloadedApkReady = downloadedApk?.exists() == true,
                updateStatusText = updateStatus,
                profilesEnabled = syncConfig.profilesEnabled,
                onSelectProfile = { profileId -> activateProfileAndReload(profileId) },
                onOpenSettingsProfiles = {
                    settingsSubTab = 0
                    UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, 0)
                    tab = 3
                },
                onCheckUpdateClick = { runUpdateCheck(force = true) },
                onDownloadOrInstallUpdateClick = { handleDownloadOrInstallUpdate() },
                onOpenUpdateSettings = {
                    settingsSubTab = 2
                    UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, 2)
                    tab = 3
                },
                onClickTestBadge = {
                    activeHomeModuleModal = "BYEDPI"
                    tab = 0
                }
            )
            if (externalSyncBanner.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.primarySoftBg, RoundedCornerShape(7.dp))
                        .border(1.dp, palette.primary.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⇄ $externalSyncBanner",
                        fontSize = 10.5.sp,
                        color = palette.primarySoftText,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "✕",
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        modifier = Modifier.clickable { externalSyncBanner = "" }.padding(start = 6.dp)
                    )
                }
            }
            val showGlobalRestartBanner = (coreState.running && coreState.configNeedsRestart && hasPendingRuntimeChanges) ||
                coreState.pendingChange?.requiresRestart == true
            if (showGlobalRestartBanner) {
                val appliedYamlText = remember(appliedParts, coreState.pendingChange) {
                    coreState.pendingChange?.beforeCombinedYaml()?.takeIf { it.isNotBlank() }
                        ?: appliedParts.combineToConfigYaml()
                }
                val currentSavedYamlText = remember(savedParts) { savedParts.combineToConfigYaml() }
                AndroidRestartNeededBanner(
                    palette = palette,
                    oldYaml = appliedYamlText,
                    newYaml = currentSavedYamlText,
                    pendingRecord = coreState.pendingChange,
                    onRestartVpn = {
                        externalSyncBanner = ""
                        onRestartVpn()
                    },
                    onRevertChanges = { revertPendingChanges() }
                )
            }
            // Сквозной баннер горячих изменений конфига: виден на ЛЮБОЙ вкладке
            val globalHotPending = coreState.pendingChange
            if (globalHotPending != null && !globalHotPending.requiresRestart) {
                AndroidGlobalHotReloadBanner(
                    palette = palette,
                    pendingChange = globalHotPending,
                    rulesYamlKey = rulesField.text,
                    onAcceptHotChanges = { handleAcceptHotChanges() },
                    onDismissHotChanges = { handleDismissHotChanges() },
                    onRollbackHotChanges = { handleRollbackHotChanges() }
                )
            }
            val currentErrorBanner = activeErrorBanner
            if (tab != 2 && currentErrorBanner != null) {
                ProxyErrorBanner(
                    banner = currentErrorBanner,
                    palette = palette,
                    onOpenLogs = {
                        tab = 2
                    },
                    onDismiss = {
                        CoreState.clearErrorBanner(currentErrorBanner.seq)
                    },
                    onBoundsChanged = { rect ->
                        errorBannerBoundsInRoot = rect
                    }
                )
            }
            if (ByeDpiLiveTesterState.isBusy && tab != 0) {
                val liveProgress = if (ByeDpiLiveTesterState.progressTotal > 0) {
                    (ByeDpiLiveTesterState.progressDone.toFloat() / ByeDpiLiveTesterState.progressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                } else 0f
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.primarySoftBg)
                        .border(1.dp, palette.primary.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .clickable {
                            activeHomeModuleModal = "BYEDPI"
                            tab = 0
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = ByeDpiLiveTesterState.shortStatusBadge.ifBlank { "⚡ Тест…" },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary,
                            maxLines = 1
                        )
                        Text(
                            text = ByeDpiLiveTesterState.currentLabel,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.danger)
                                .clickable { ByeDpiLiveTesterState.stop(context) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("⏹", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (ByeDpiLiveTesterState.progressTotal > 0) {
                        LinearProgressIndicator(
                            progress = { liveProgress },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                            color = if (ByeDpiLiveTesterState.speedPhase) palette.warning else palette.primary,
                            trackColor = palette.border
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (tab) {
                0 -> DashboardTab(
                    palette = palette,
                    scroll = dashboardScroll,
                    activeModuleModal = activeHomeModuleModal,
                    onActiveModuleModalChange = { activeHomeModuleModal = it },
                    onOpenAppsFull = {
                        routesSubTab = 0
                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_ROUTES_SUB_TAB, 0)
                        tab = 1
                    },
                    downSpeed = monitorState.downSpeed,
                    upSpeed = monitorState.upSpeed,
                    onSelectServerTarget = { targetName ->
                        val curMode = CoreState.state.value.routingMode
                        val clean = targetName.trim()
                        if (clean.isNotEmpty()) {
                            when (curMode) {
                                RoutingMode.APPS_ONLY -> {
                                    CoreState.setAppsOnlyProxyTarget(context, clean)
                                    if (CoreState.state.value.running) {
                                        context.startService(
                                            Intent(context, MwVpnService::class.java).setAction(MwVpnService.ACTION_RELOAD)
                                        )
                                        CoreState.refreshHotReloadState(savedParts, "Apps → $clean")
                                    }
                                }
                                RoutingMode.DIRECT -> {
                                    if (!clean.equals("DIRECT", ignoreCase = true)) {
                                        CoreState.setRoutingMode(context, RoutingMode.GLOBAL)
                                        CoreState.setGlobalProxyChain(context, emptyList())
                                        CoreState.setGlobalProxyGroup(context, clean)
                                        if (CoreState.state.value.running) {
                                            context.startService(
                                                Intent(context, MwVpnService::class.java).setAction(MwVpnService.ACTION_RELOAD)
                                            )
                                            CoreState.refreshHotReloadState(savedParts, "Global → $clean")
                                        }
                                    }
                                }
                                RoutingMode.GLOBAL -> {
                                    CoreState.setGlobalProxyChain(context, emptyList())
                                    CoreState.setGlobalProxyGroup(context, clean)
                                    if (CoreState.state.value.running) {
                                        context.startService(
                                            Intent(context, MwVpnService::class.java).setAction(MwVpnService.ACTION_RELOAD)
                                        )
                                        CoreState.refreshHotReloadState(savedParts, "Global → $clean")
                                    }
                                }
                                RoutingMode.RULE -> {
                                    CoreState.setRoutingMode(context, RoutingMode.GLOBAL)
                                    CoreState.setGlobalProxyChain(context, emptyList())
                                    CoreState.setGlobalProxyGroup(context, clean)
                                    if (CoreState.state.value.running) {
                                        context.startService(
                                            Intent(context, MwVpnService::class.java).setAction(MwVpnService.ACTION_RELOAD)
                                        )
                                        CoreState.refreshHotReloadState(savedParts, "Global → $clean")
                                    }
                                }
                            }
                        }
                    },
                    profileCollection = profileCollection,
                    syncConfig = syncConfig,
                    updateInfo = updateInfo,
                    downloadingUpdate = downloadingUpdate,
                    downloadProgress = downloadProgress,
                    downloadProgressText = downloadProgressText,
                    downloadedApk = downloadedApk,
                    onDownloadOrInstallUpdate = { handleDownloadOrInstallUpdate() },
                    liveGroupsExpanded = liveGroupsExpanded,
                    onToggleLiveGroupsExpanded = {
                        val next = !liveGroupsExpanded
                        liveGroupsExpanded = next
                        UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_LIVE_GROUPS_EXPANDED, next)
                    },
                    onSelectProfile = { profileId -> activateProfileAndReload(profileId) },
                    onOpenSettingsProfiles = {
                        settingsSubTab = 0
                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, 0)
                        tab = 3
                    },
                    onOpenSettingsUpdate = {
                        settingsSubTab = 2
                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, 2)
                        tab = 3
                    },
                    proxiesYaml = proxiesField.text,
                    rulesYaml = rulesField.text,
                    proxyGroupEntries = proxyGroupEntries,
                    deviceApps = cachedApps,
                    onRequestLoadDeviceApps = {
                        if (cachedApps.isEmpty()) {
                            rootScope.launch {
                                val loaded = withContext(Dispatchers.IO) { loadInstalledApps(context) }
                                cachedApps = loaded
                                appsLoading = false
                            }
                        }
                    },
                    onToggleVpn = onToggleVpn,
                    onRestartVpn = onRestartVpn,
                    onFlushDnsAndFakeIp = {
                        rootScope.launch(Dispatchers.IO) {
                            val msg = CoreBridge.flushDnsAndFakeIp()
                            CoreState.appendLog("INFO", "DNS", msg)
                            CoreState.setHotReloadNotice(msg)
                            delay(3500)
                            if (CoreState.state.value.hotReloadNotice == msg) {
                                CoreState.setHotReloadNotice("")
                            }
                        }
                    },
                    onRollbackHotChanges = { handleRollbackHotChanges() },
                    onAcceptHotChanges = { handleAcceptHotChanges() },
                    onDismissHotChanges = { handleDismissHotChanges() },
                    onSelectRoutingMode = { mode ->
                        val prevMode = CoreState.state.value.routingMode
                        if (mode == RoutingMode.GLOBAL) {
                            val current = CoreState.state.value.globalProxyGroup
                            val stillActive = proxyGroupEntries.any { it.enabled && it.name == current }
                            if (!stillActive) {
                                val firstActive = proxyGroupEntries.firstOrNull { it.enabled }?.name.orEmpty()
                                CoreState.setGlobalProxyGroup(context, firstActive)
                            }
                        }
                        if (mode == RoutingMode.APPS_ONLY && CoreState.state.value.appsOnlyProxyTarget.isBlank()) {
                            val firstActive = proxyGroupEntries.firstOrNull { it.enabled }?.name.orEmpty()
                            if (firstActive.isNotBlank()) {
                                CoreState.setAppsOnlyProxyTarget(context, firstActive)
                            }
                        }
                        CoreState.setRoutingMode(context, mode)
                        if (CoreState.state.value.running) {
                            val needsTunRebuild = prevMode == RoutingMode.APPS_ONLY ||
                                mode == RoutingMode.APPS_ONLY ||
                                (CoreState.state.value.globalSelectedAppsOnly && (prevMode == RoutingMode.GLOBAL || mode == RoutingMode.GLOBAL))
                            if (needsTunRebuild) {
                                onRestartVpn()
                            } else {
                                context.startService(
                                    Intent(context, MwVpnService::class.java)
                                        .setAction(MwVpnService.ACTION_RELOAD)
                                )
                                CoreState.appendLog("INFO", "UI", "Локальный режим маршрутизации: ${mode.label}")
                            }
                        }
                    },
                    onSelectGlobalProxyGroup = { entry ->
                        val prevGroup = CoreState.state.value.globalProxyGroup
                        if (!entry.enabled) {
                            mutateProxyGroupEnabled(entry, enable = true, markRestart = false)
                        }
                        CoreState.setGlobalProxyGroup(context, entry.name)
                        if (CoreState.state.value.running && CoreState.state.value.routingMode == RoutingMode.GLOBAL) {
                            val baseline = CoreState.getSessionBaseline()
                            CoreState.recordPendingChange(
                                context = context,
                                requiresRestart = false,
                                beforeParts = baseline?.parts ?: savedParts,
                                profileId = syncConfig.activeProfileId,
                                profileName = topProfileName.ifBlank { "Основной" },
                                summary = "Global → ${entry.name}",
                                beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                                beforeGlobalGroup = baseline?.globalProxyGroup ?: prevGroup,
                                beforeGlobalChain = baseline?.globalProxyChain ?: CoreState.state.value.globalProxyChain,
                                currentParts = savedParts
                            )
                            context.startService(
                                Intent(context, MwVpnService::class.java)
                                    .setAction(MwVpnService.ACTION_RELOAD)
                            )
                            CoreState.refreshHotReloadState(savedParts, "Global → ${entry.name}", context)
                        } else {
                            CoreState.checkAndClearManualRollback(context, savedParts)
                        }
                    },
                    onToggleGlobalSelectedAppsOnly = { enabled ->
                        CoreState.setGlobalSelectedAppsOnly(context, enabled)
                        if (CoreState.state.value.running && CoreState.state.value.routingMode == RoutingMode.GLOBAL) {
                            onRestartVpn()
                        }
                    },
                    onAddProxyAndGroup = { proxyName, groupName, proxyYamlBlock, logNote ->
                        val (cleanProxies, cleanRules) = ProxyLinkParser.cleanupLegacyPwdtt(
                            proxiesField.text,
                            rulesField.text
                        )
                        val updatedProxies = ProxyLinkParser.upsertProxyInProxiesYaml(
                            cleanProxies,
                            proxyName,
                            proxyYamlBlock
                        )
                        val updatedRules = if (groupName.isNotBlank()) {
                            ProxyLinkParser.upsertProxyGroupInRulesYaml(
                                cleanRules,
                                groupName,
                                proxyName
                            )
                        } else {
                            cleanRules
                        }
                        val updatedParts = ConfigParts(
                            base = baseField.text,
                            proxies = updatedProxies,
                            rules = updatedRules
                        )
                        pushUndoSnapshot(currentSnapshot())
                        proxiesField = TextFieldValue(updatedProxies, TextRange(updatedProxies.length))
                        rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                        savedParts = updatedParts
                        configVersions = onSaveParts(updatedParts, true, logNote, false)
                    },
                    onToggleProxyEnabled = { proxyName, enable, redirectTarget, rememberBackup, restoreBackup, linkedGroups ->
                        val updatedProxies = ProxyLinkParser.toggleProxyEnabledInYaml(
                            proxiesField.text,
                            proxyName,
                            enable
                        )
                        var updatedRules = ProxyLinkParser.syncProxyGroupsForProxyToggle(
                            rulesField.text,
                            proxyName,
                            enable
                        )
                        var extraLog = ""
                        if (!enable) {
                            linkedGroups.forEach { grp ->
                                updatedRules = ProxyLinkParser.toggleProxyGroupBlockInRulesYaml(updatedRules, grp, false)
                            }
                            var directPrefixes = emptyList<String>()
                            val extraGroupRules = LinkedHashMap<String, List<String>>()
                            if (!redirectTarget.isNullOrBlank()) {
                                val (r1, p1) = ProxyLinkParser.redirectActiveRulesForGroup(updatedRules, proxyName, redirectTarget)
                                updatedRules = r1
                                directPrefixes = p1
                                linkedGroups.forEach { grp ->
                                    val (r2, p2) = ProxyLinkParser.redirectActiveRulesForGroup(updatedRules, grp, redirectTarget)
                                    updatedRules = r2
                                    if (p2.isNotEmpty()) extraGroupRules[grp] = p2
                                }
                                val totalRedirected = directPrefixes.size + extraGroupRules.values.sumOf { it.size }
                                if (totalRedirected > 0) {
                                    extraLog = " · переведено правил: $totalRedirected → $redirectTarget"
                                }
                            }
                            if ((rememberBackup && (directPrefixes.isNotEmpty() || extraGroupRules.isNotEmpty())) || linkedGroups.isNotEmpty()) {
                                ProxyGroupRuleBackupPrefs.saveBackup(
                                    context,
                                    RuleRedirectBackup(
                                        disabledGroup = proxyName,
                                        redirectedTo = if (rememberBackup) redirectTarget.orEmpty() else "",
                                        rulePrefixes = if (rememberBackup) directPrefixes else emptyList(),
                                        isProxy = true,
                                        autoDisabledGroups = linkedGroups,
                                        extraGroupRules = if (rememberBackup) extraGroupRules else emptyMap()
                                    )
                                )
                            }
                        } else {
                            val existingBackup = restoreBackup ?: ProxyGroupRuleBackupPrefs.loadBackup(context, proxyName, isProxy = true)
                            val restoredGroups = mutableListOf<String>()
                            existingBackup?.autoDisabledGroups?.forEach { grp ->
                                val nextR = ProxyLinkParser.toggleProxyGroupBlockInRulesYaml(updatedRules, grp, true)
                                if (nextR != updatedRules) {
                                    updatedRules = nextR
                                    restoredGroups.add(grp)
                                }
                            }
                            if (restoredGroups.isNotEmpty()) {
                                extraLog += " · включены группы: ${restoredGroups.joinToString(", ")}"
                            }
                            if (restoreBackup != null) {
                                val (restoredYaml, restoredCount) = ProxyLinkParser.restoreRedirectedRulesForGroup(
                                    updatedRules,
                                    restoreBackup
                                )
                                updatedRules = restoredYaml
                                ProxyGroupRuleBackupPrefs.clearBackup(context, proxyName, isProxy = true)
                                if (restoredCount > 0) {
                                    extraLog += " · возвращено правил: $restoredCount"
                                }
                            } else if (existingBackup != null && existingBackup.rulePrefixes.isEmpty() && existingBackup.extraGroupRules.isEmpty()) {
                                ProxyGroupRuleBackupPrefs.clearBackup(context, proxyName, isProxy = true)
                            }
                        }
                        if (updatedProxies != proxiesField.text || updatedRules != rulesField.text) {
                            val updatedParts = ConfigParts(
                                base = baseField.text,
                                proxies = updatedProxies,
                                rules = updatedRules
                            )
                            pushUndoSnapshot(currentSnapshot())
                            proxiesField = TextFieldValue(updatedProxies, TextRange(updatedProxies.length))
                            rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                            savedParts = updatedParts
                            val remaining = extractProxyGroupEntriesFromParts(
                                updatedParts.base,
                                updatedParts.proxies,
                                updatedParts.rules
                            )
                            val curGlobal = CoreState.state.value.globalProxyGroup
                            if (curGlobal.isNotEmpty() && remaining.none { it.enabled && it.name == curGlobal }) {
                                val fallbackGlobal = if (!redirectTarget.isNullOrBlank() && remaining.any { it.enabled && it.name == redirectTarget }) {
                                    redirectTarget
                                } else {
                                    remaining.firstOrNull { it.enabled }?.name.orEmpty()
                                }
                                CoreState.setGlobalProxyGroup(context, fallbackGlobal)
                            }
                            val note = (if (enable) "Прокси вкл: $proxyName" else "Прокси выкл: $proxyName") + extraLog
                            configVersions = onSaveParts(updatedParts, true, note, false)
                        }
                    },
                    onSaveEditedProxy = { oldProxyName, newBlockYaml, enabled, autoCreateGroup, logNote ->
                        val (updatedProxies, finalName) = ProxyLinkParser.replaceOrUpsertProxyBlock(
                            proxiesField.text,
                            oldProxyName,
                            newBlockYaml,
                            enabled
                        )
                        var updatedRules = rulesField.text
                        if (!oldProxyName.isNullOrBlank() && finalName.isNotBlank() && oldProxyName != finalName) {
                            updatedRules = ProxyLinkParser.renameProxyReferencesInRulesYaml(
                                updatedRules,
                                oldProxyName,
                                finalName
                            )
                        }
                        if (autoCreateGroup && finalName.isNotBlank()) {
                            updatedRules = ProxyLinkParser.upsertProxyGroupInRulesYaml(
                                updatedRules,
                                "Proxy-$finalName",
                                finalName
                            )
                            if (!enabled) {
                                updatedRules = ProxyLinkParser.toggleProxyGroupBlockInRulesYaml(
                                    updatedRules,
                                    "Proxy-$finalName",
                                    false
                                )
                            }
                        }
                        val updatedParts = ConfigParts(
                            base = baseField.text,
                            proxies = updatedProxies,
                            rules = updatedRules
                        )
                        pushUndoSnapshot(currentSnapshot())
                        proxiesField = TextFieldValue(updatedProxies, TextRange(updatedProxies.length))
                        rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                        savedParts = updatedParts
                        configVersions = onSaveParts(updatedParts, true, logNote, false)
                    },
                    onDeleteProxyAndGroup = { proxyName, groupName, logNote ->
                        val updatedProxies = ProxyLinkParser.deleteProxyFromYaml(
                            proxiesField.text,
                            proxyName
                        )
                        val updatedRules = ProxyLinkParser.deleteProxyGroupFromRulesYaml(
                            rulesField.text,
                            groupName
                        )
                        if (updatedProxies != proxiesField.text || updatedRules != rulesField.text) {
                            val updatedParts = ConfigParts(
                                base = baseField.text,
                                proxies = updatedProxies,
                                rules = updatedRules
                            )
                            pushUndoSnapshot(currentSnapshot())
                            proxiesField = TextFieldValue(updatedProxies, TextRange(updatedProxies.length))
                            rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                            savedParts = updatedParts
                            configVersions = onSaveParts(updatedParts, true, logNote, false)
                        }
                    },
                    onToggleProxyGroupByName = { groupName, enable, redirectTarget, rememberBackup, restoreBackup, disableExclusiveProxies ->
                        var updatedProxies = proxiesField.text
                        var updatedRules = ProxyLinkParser.toggleProxyGroupBlockInRulesYaml(
                            rulesField.text,
                            groupName,
                            enable
                        )
                        var extraLog = ""
                        if (!enable) {
                            val disabledProxies = mutableListOf<String>()
                            disableExclusiveProxies.forEach { pName ->
                                val nextP = ProxyLinkParser.toggleProxyEnabledInYaml(updatedProxies, pName, false)
                                if (nextP != updatedProxies) {
                                    updatedProxies = nextP
                                    disabledProxies.add(pName)
                                }
                            }
                            if (disabledProxies.isNotEmpty()) {
                                extraLog += " · выкл. прокси: ${disabledProxies.joinToString(", ")}"
                            }
                            var redirectedPrefixes = emptyList<String>()
                            if (!redirectTarget.isNullOrBlank()) {
                                val (redirectedYaml, prefixes) = ProxyLinkParser.redirectActiveRulesForGroup(
                                    updatedRules,
                                    groupName,
                                    redirectTarget
                                )
                                updatedRules = redirectedYaml
                                redirectedPrefixes = prefixes
                                if (prefixes.isNotEmpty()) {
                                    extraLog += " · переведено правил: ${prefixes.size} → $redirectTarget"
                                }
                            }
                            if ((rememberBackup && redirectedPrefixes.isNotEmpty()) || disabledProxies.isNotEmpty()) {
                                ProxyGroupRuleBackupPrefs.saveBackup(
                                    context,
                                    RuleRedirectBackup(
                                        disabledGroup = groupName,
                                        redirectedTo = if (rememberBackup) redirectTarget.orEmpty() else "",
                                        rulePrefixes = if (rememberBackup) redirectedPrefixes else emptyList(),
                                        isProxy = false,
                                        autoDisabledProxies = disabledProxies
                                    )
                                )
                            }
                        } else {
                            val existingBackup = restoreBackup ?: ProxyGroupRuleBackupPrefs.loadBackup(context, groupName, isProxy = false)
                            val restoredProxies = mutableListOf<String>()
                            existingBackup?.autoDisabledProxies?.forEach { pName ->
                                val nextP = ProxyLinkParser.toggleProxyEnabledInYaml(updatedProxies, pName, true)
                                if (nextP != updatedProxies) {
                                    updatedProxies = nextP
                                    restoredProxies.add(pName)
                                }
                            }
                            if (restoredProxies.isNotEmpty()) {
                                extraLog += " · вкл. прокси: ${restoredProxies.joinToString(", ")}"
                            }
                            if (restoreBackup != null) {
                                val (restoredYaml, restoredCount) = ProxyLinkParser.restoreRedirectedRulesForGroup(
                                    updatedRules,
                                    restoreBackup
                                )
                                updatedRules = restoredYaml
                                ProxyGroupRuleBackupPrefs.clearBackup(context, groupName, isProxy = false)
                                if (restoredCount > 0) {
                                    extraLog += " · возвращено правил: $restoredCount"
                                }
                            } else if (existingBackup != null && existingBackup.rulePrefixes.isEmpty() && existingBackup.extraGroupRules.isEmpty()) {
                                ProxyGroupRuleBackupPrefs.clearBackup(context, groupName, isProxy = false)
                            }
                        }
                        if (updatedRules != rulesField.text || updatedProxies != proxiesField.text) {
                            val updatedParts = ConfigParts(
                                base = baseField.text,
                                proxies = updatedProxies,
                                rules = updatedRules
                            )
                            pushUndoSnapshot(currentSnapshot())
                            proxiesField = TextFieldValue(updatedProxies, TextRange(updatedProxies.length))
                            rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                            savedParts = updatedParts
                            if (!enable && CoreState.state.value.globalProxyGroup == groupName) {
                                val remaining = extractProxyGroupEntriesFromParts(
                                    updatedParts.base,
                                    updatedParts.proxies,
                                    updatedParts.rules
                                )
                                val fallbackGlobal = if (!redirectTarget.isNullOrBlank() && remaining.any { it.enabled && it.name == redirectTarget }) {
                                    redirectTarget
                                } else {
                                    remaining.firstOrNull { it.enabled }?.name.orEmpty()
                                }
                                CoreState.setGlobalProxyGroup(context, fallbackGlobal)
                            }
                            val note = (if (enable) "Группа вкл: $groupName" else "Группа выкл: $groupName") + extraLog
                            configVersions = onSaveParts(updatedParts, true, note, false)
                        }
                    },
                    onSaveEditedProxyGroup = { oldGroupName, newBlockYaml, enabled, logNote ->
                        var (updatedRules, finalGroupName) = ProxyLinkParser.replaceOrUpsertProxyGroupBlock(
                            rulesField.text,
                            oldGroupName,
                            newBlockYaml,
                            enabled
                        )
                        if (!oldGroupName.isNullOrBlank() && finalGroupName.isNotBlank() && oldGroupName != finalGroupName) {
                            updatedRules = ProxyLinkParser.renameProxyGroupReferencesInRulesYaml(
                                updatedRules,
                                oldGroupName,
                                finalGroupName
                            )
                            if (CoreState.state.value.globalProxyGroup == oldGroupName) {
                                CoreState.setGlobalProxyGroup(context, finalGroupName)
                            }
                        }
                        val updatedParts = ConfigParts(
                            base = baseField.text,
                            proxies = proxiesField.text,
                            rules = updatedRules
                        )
                        pushUndoSnapshot(currentSnapshot())
                        rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                        savedParts = updatedParts
                        configVersions = onSaveParts(updatedParts, true, logNote, false)
                    },
                    onDeleteProxyGroupByName = { groupName ->
                        val updatedRules = ProxyLinkParser.deleteProxyGroupFromRulesYaml(
                            rulesField.text,
                            groupName
                        )
                        if (updatedRules != rulesField.text) {
                            val updatedParts = ConfigParts(
                                base = baseField.text,
                                proxies = proxiesField.text,
                                rules = updatedRules
                            )
                            pushUndoSnapshot(currentSnapshot())
                            rulesField = TextFieldValue(updatedRules, TextRange(updatedRules.length))
                            savedParts = updatedParts
                            if (CoreState.state.value.globalProxyGroup == groupName) {
                                val remaining = extractProxyGroupEntriesFromParts(
                                    updatedParts.base,
                                    updatedParts.proxies,
                                    updatedParts.rules
                                )
                                CoreState.setGlobalProxyGroup(
                                    context,
                                    remaining.firstOrNull { it.enabled }?.name.orEmpty()
                                )
                            }
                            configVersions = onSaveParts(updatedParts, true, "Удалена группа: $groupName", false)
                        }
                    },
                    onSetGlobalProxyChain = { hops ->
                        val prevChain = CoreState.state.value.globalProxyChain
                        CoreState.setGlobalProxyChain(context, hops)
                        if (CoreState.state.value.running && CoreState.state.value.routingMode == RoutingMode.GLOBAL) {
                            val baseline = CoreState.getSessionBaseline()
                            CoreState.recordPendingChange(
                                context = context,
                                requiresRestart = false,
                                beforeParts = baseline?.parts ?: savedParts,
                                profileId = syncConfig.activeProfileId,
                                profileName = topProfileName.ifBlank { "Основной" },
                                summary = "Global цепь",
                                beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                                beforeGlobalGroup = baseline?.globalProxyGroup ?: CoreState.state.value.globalProxyGroup,
                                beforeGlobalChain = baseline?.globalProxyChain ?: prevChain,
                                currentParts = savedParts
                            )
                            context.startService(
                                Intent(context, MwVpnService::class.java)
                                    .setAction(MwVpnService.ACTION_RELOAD)
                            )
                            CoreState.refreshHotReloadState(savedParts, "Global цепь", context)
                        } else {
                            CoreState.checkAndClearManualRollback(context, savedParts)
                        }
                    },
                    onMutateRulesYaml = { newRulesYaml, logNote ->
                        if (newRulesYaml != rulesField.text) {
                            val updatedParts = ConfigParts(
                                base = baseField.text,
                                proxies = proxiesField.text,
                                rules = newRulesYaml
                            )
                            pushUndoSnapshot(currentSnapshot())
                            rulesField = TextFieldValue(newRulesYaml, TextRange(newRulesYaml.length))
                            savedParts = updatedParts
                            configVersions = onSaveParts(updatedParts, true, logNote, false)
                        }
                    },
                    onCopyText = onCopyText
                )
                1 -> Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(9.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            0 to "⊞ Правила",
                            1 to if (anySectionDirty) "{ } Конфиг (YAML) •" else "{ } Конфиг (YAML)"
                        ).forEach { (subIdx, label) ->
                            val active = routesSubTab == subIdx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (active) palette.primaryActionBrush else SolidColor(Color.Transparent))
                                    .clickable {
                                        routesSubTab = subIdx
                                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_ROUTES_SUB_TAB, subIdx)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) palette.primaryContent else palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (routesSubTab == 0) {
                            AppsTab(
                                palette = palette,
                                listState = appsListState,
                                apps = cachedApps,
                                loading = appsLoading,
                                search = appsSearch,
                                showSystem = appsShowSystem,
                                sortMode = appsSortMode,
                                onSearchChange = { appsSearch = it },
                                onShowSystemChange = { appsShowSystem = it },
                                onSortModeChange = { appsSortMode = it },
                                rulesYaml = rulesField.text,
                                proxyGroups = availableProxyGroups,
                                monitorState = monitorState,
                                globalPriorityMode = coreState.multiProxyMode == MultiProxyMode.PRIORITY,
                                onStartVpn = { onToggleVpn(false) },
                                onRestartVpn = onRestartVpn,
                                onCopyText = onCopyText,
                                onMutateRulesAndSave = { newRulesYaml, logNote ->
                                    pushUndoSnapshot(currentSnapshot())
                                    rulesField = TextFieldValue(
                                        text = newRulesYaml,
                                        selection = TextRange(newRulesYaml.length)
                                    )
                                    val updatedParts = ConfigParts(
                                        base = baseField.text,
                                        proxies = proxiesField.text,
                                        rules = newRulesYaml
                                    )
                                    savedParts = updatedParts
                                    configVersions = onSaveParts(updatedParts, true, logNote, false)
                                }
                            )
                        } else {
                            ConfigTab(
                    palette = palette,
                    savedParts = savedParts,
                    baseField = baseField,
                    proxiesField = proxiesField,
                    rulesField = rulesField,
                    splitBlocks = configSplitBlocks,
                    onSplitBlocksChange = { setConfigSplitBlocks(it) },
                    unifiedField = unifiedField,
                    onUnifiedFieldChange = { value, forceUndo -> applyUnifiedUpdate(value, forceUndo) },
                    onBatchReplaceUnified = { newUnified, focusOffset ->
                        pushUndoSnapshot(currentSnapshot())
                        undoRedoHighlight = null
                        unifiedField = TextFieldValue(
                            newUnified,
                            TextRange(focusOffset.coerceIn(0, newUnified.length))
                        )
                        lastActiveSection = 0
                        lastCursorOffset = focusOffset
                    },
                    allProxyGroupNames = remember(proxyGroupEntries, activeProxyNames) {
                        (proxyGroupEntries.map { it.name } + activeProxyNames + listOf(TgWsSettings.PROXY_NAME, "DIRECT", "REJECT")).distinct()
                    },
                    onStartVpn = { onToggleVpn(false) },
                    onRestartVpn = onRestartVpn,
                    section0Expanded = section0Expanded,
                    section1Expanded = section1Expanded,
                    section2Expanded = section2Expanded,
                    onToggleSection = { idx ->
                        when (idx) {
                            0 -> setSectionExpanded(0, !section0Expanded)
                            1 -> setSectionExpanded(1, !section1Expanded)
                            else -> setSectionExpanded(2, !section2Expanded)
                        }
                    },
                    onEnsureSectionExpanded = { idx ->
                        setSectionExpanded(idx, true)
                    },
                    editorScroll = editorScroll,
                    lastActiveSection = lastActiveSection,
                    lastCursorOffset = lastCursorOffset,
                    onCursorMoved = { sec, offset ->
                        lastActiveSection = sec
                        lastCursorOffset = offset
                    },
                    undoCount = undoStack.size,
                    redoCount = redoStack.size,
                    migrationWarning = migrationWarning,
                    versions = configVersions,
                    searchVisible = searchVisible,
                    replaceVisible = replaceVisible,
                    searchExpandedOnly = searchExpandedOnly,
                    searchQuery = searchQuery,
                    replaceQuery = replaceQuery,
                    activeMatchIndex = activeMatchIndex,
                    undoRedoHighlight = undoRedoHighlight,
                    editorFontSizeSp = editorFontSizeSp,
                    onEditorFontSizeChange = { nextSize ->
                        editorFontSizeSp = CoreState.setEditorFontSize(context, nextSize)
                    },
                    onSearchVisibleChange = { searchVisible = it },
                    onReplaceVisibleChange = { replaceVisible = it },
                    onSearchExpandedOnlyChange = { searchExpandedOnly = it },
                    onSearchQueryChange = { searchQuery = it },
                    onReplaceQueryChange = { replaceQuery = it },
                    onActiveMatchIndexChange = { activeMatchIndex = it },
                    onClearChangeHighlight = { undoRedoHighlight = null },
                    onFieldChange = { sec, value, forceUndo -> applyFieldUpdate(sec, value, forceUndo) },
                    onToggleComment = { performToggleComment() },
                    onBatchReplaceParts = { newBase, newProxies, newRules, focusSec, focusOffset ->
                        pushUndoSnapshot(currentSnapshot())
                        undoRedoHighlight = null
                        baseField = TextFieldValue(
                            newBase,
                            if (focusSec == 0) TextRange(focusOffset.coerceIn(0, newBase.length)) else baseField.selection
                        )
                        proxiesField = TextFieldValue(
                            newProxies,
                            if (focusSec == 1) TextRange(focusOffset.coerceIn(0, newProxies.length)) else proxiesField.selection
                        )
                        rulesField = TextFieldValue(
                            newRules,
                            if (focusSec == 2) TextRange(focusOffset.coerceIn(0, newRules.length)) else rulesField.selection
                        )
                        lastActiveSection = focusSec
                        lastCursorOffset = focusOffset
                    },
                    onUndo = { performUndo() },
                    onRedo = { performRedo() },
                    onDiscardChanges = {
                        if (anySectionDirty) {
                            pushUndoSnapshot(currentSnapshot())
                            undoRedoHighlight = null
                            baseField = TextFieldValue(savedParts.base)
                            proxiesField = TextFieldValue(savedParts.proxies)
                            rulesField = TextFieldValue(savedParts.rules)
                            val comb = savedParts.combineToConfigYaml()
                            unifiedField = TextFieldValue(comb)
                            lastUnifiedSyncedCombined = comb
                        }
                    },
                    onSaveNow = {
                        if (anySectionDirty) {
                            val parts = currentDraftParts()
                            if (normYaml(parts.combineToConfigYaml()) != normYaml(savedParts.combineToConfigYaml())) {
                                if (!configSplitBlocks) {
                                    baseField = TextFieldValue(parts.base)
                                    proxiesField = TextFieldValue(parts.proxies)
                                    rulesField = TextFieldValue(parts.rules)
                                    val comb = parts.combineToConfigYaml()
                                    unifiedField = TextFieldValue(comb, TextRange(unifiedField.selection.start.coerceIn(0, comb.length)))
                                    lastUnifiedSyncedCombined = comb
                                } else {
                                    val comb = parts.combineToConfigYaml()
                                    unifiedField = TextFieldValue(comb)
                                    lastUnifiedSyncedCombined = comb
                                }
                                savedParts = parts
                                migrationWarning = false
                                configVersions = onSaveParts(parts, true, "Сохранено", false)
                            }
                        }
                    },
                    onLoadVersionToDraft = { version ->
                        val parts = ConfigHistoryManager.readVersionParts(version)
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(parts.base)
                        proxiesField = TextFieldValue(parts.proxies)
                        rulesField = TextFieldValue(parts.rules)
                        val comb = parts.combineToConfigYaml()
                        unifiedField = TextFieldValue(comb)
                        lastUnifiedSyncedCombined = comb
                    },
                    onLoadReferenceToDraft = {
                        val def = ConfigParts(
                            base = CoreState.defaultBaseConfigYaml,
                            proxies = CoreState.defaultProxiesConfigYaml,
                            rules = CoreState.defaultRulesConfigYaml
                        )
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(def.base)
                        proxiesField = TextFieldValue(def.proxies)
                        rulesField = TextFieldValue(def.rules)
                        val comb = def.combineToConfigYaml()
                        unifiedField = TextFieldValue(comb)
                        lastUnifiedSyncedCombined = comb
                    },
                    onApplyVersionNow = { version ->
                        val parts = ConfigHistoryManager.readVersionParts(version)
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(parts.base)
                        proxiesField = TextFieldValue(parts.proxies)
                        rulesField = TextFieldValue(parts.rules)
                        val comb = parts.combineToConfigYaml()
                        unifiedField = TextFieldValue(comb)
                        lastUnifiedSyncedCombined = comb
                        savedParts = parts
                        migrationWarning = false
                        configVersions = onApplyExistingVersion(parts, version.id, "Применена: ${version.note}")
                    },
                    onSaveNamedVersion = { title ->
                        val parts = currentDraftParts()
                        configVersions = onSaveParts(parts, false, title.trim(), true)
                    },
                    onRenameVersion = { version, newTitle ->
                        configVersions = onRenameVersion(version, newTitle)
                    },
                    onOverwriteVersion = { version ->
                        configVersions = onOverwriteVersion(version, currentDraftParts())
                    },
                    onDeleteVersion = { version ->
                        configVersions = onDeleteVersion(version)
                    },
                    onResetAllToDefault = {
                        val def = ConfigParts(
                            base = CoreState.defaultBaseConfigYaml,
                            proxies = CoreState.defaultProxiesConfigYaml,
                            rules = CoreState.defaultRulesConfigYaml
                        )
                        if (normYaml(savedParts.combineToConfigYaml()) != normYaml(def.combineToConfigYaml())) {
                            configVersions = onBackupBeforeReset(savedParts)
                        }
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(def.base)
                        proxiesField = TextFieldValue(def.proxies)
                        rulesField = TextFieldValue(def.rules)
                        val comb = def.combineToConfigYaml()
                        unifiedField = TextFieldValue(comb)
                        lastUnifiedSyncedCombined = comb
                        savedParts = def
                        migrationWarning = false
                        configVersions = onApplyExistingVersion(def, ConfigHistoryManager.REFERENCE_VERSION_ID, "Стандартный конфиг")
                    },
                    onResetSectionToDefault = { section ->
                        configVersions = onBackupBeforeReset(savedParts)
                        pushUndoSnapshot(currentSnapshot())
                        when (section) {
                            0 -> baseField = TextFieldValue(CoreState.defaultBaseConfigYaml)
                            1 -> proxiesField = TextFieldValue(CoreState.defaultProxiesConfigYaml)
                            else -> rulesField = TextFieldValue(CoreState.defaultRulesConfigYaml)
                        }
                        val next = ConfigParts(baseField.text, proxiesField.text, rulesField.text)
                        val comb = next.combineToConfigYaml()
                        unifiedField = TextFieldValue(comb)
                        lastUnifiedSyncedCombined = comb
                        savedParts = next
                        migrationWarning = false
                        configVersions = onSaveParts(next, true, "Сброс раздела", false)
                    },
                    onDismissMigration = {
                        migrationWarning = false
                        onDismissMigration()
                    }
                )
                        }
                    }
                }
                2 -> {
                    val configuredTopologyTargets = remember(rulesField.text, proxiesField.text) {
                        val groups = ProxyLinkParser.extractProxyGroupsDetailed(rulesField.text)
                            .filter { it.enabled }
                            .map { it.name.trim() }
                        val proxies = ProxyLinkParser.extractProxiesFromYaml(proxiesField.text)
                            .filter { it.enabled }
                            .map { it.name.trim() }
                        (groups + proxies + listOf("DIRECT")).filter { it.isNotEmpty() }.distinct()
                    }
                    LogsTab(
                        palette = palette,
                        logsSubTab = logsSubTab,
                        isAppInForeground = isAppInForeground,
                        onLogsSubTabChange = { next ->
                            logsSubTab = next
                            UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_LOGS_SUB_TAB, next)
                        },
                        listState = logsListState,
                        topologyListState = topologyListState,
                        usageScrollState = usageScrollState,
                        topologyGraphExpanded = topologyGraphExpanded,
                        combinedYaml = listOf(baseField.text, proxiesField.text, rulesField.text)
                            .filter { it.isNotEmpty() }
                            .joinToString("\n"),
                        configuredTopologyTargets = configuredTopologyTargets,
                        pendingTopologyReroutes = pendingTopologyReroutes,
                        topologyRerouteNotice = topologyRerouteNotice,
                        onClearTopologyRerouteNotice = { topologyRerouteNotice = "" },
                        onDismissAppliedReroute = { k -> pendingTopologyReroutes = pendingTopologyReroutes - k },
                        onTopologyReroute = { rightKey, targetValue, isProcess, oldChainPaths, newLeftChain, editExistingRule ->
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
                            val res = if (editExistingRule != null) {
                                ProxyLinkParser.applyTopologyEditExistingRule(
                                    rulesYaml = rulesField.text,
                                    ruleType = editExistingRule.ruleType,
                                    ruleValue = editExistingRule.ruleValue,
                                    expectedCurrentTarget = editExistingRule.currentTarget,
                                    newProxyTarget = newTargetProxy
                                )
                            } else {
                                ProxyLinkParser.applyTopologyRerouteRule(
                                    rulesYaml = rulesField.text,
                                    targetValue = targetValue,
                                    isProcess = isProcess,
                                    newProxyTarget = newTargetProxy
                                )
                            }
                            if (res.changed) {
                                pushUndoSnapshot(currentSnapshot())
                                val updatedParts = ConfigParts(baseField.text, proxiesField.text, res.rulesYaml)
                                val baseOldChains = pendingTopologyReroutes[rightKey]?.oldChainPaths ?: oldChainPaths
                                val revertedToOriginal = baseOldChains.isNotEmpty() &&
                                    baseOldChains.all { extractRuleTarget(it).equals(newTargetProxy, ignoreCase = true) }
                                if (!rightKey.startsWith("sim:")) {
                                    val liveCore = CoreState.state.value
                                    val willHotApply = liveCore.running && !liveCore.configNeedsRestart
                                    pendingTopologyReroutes = if (revertedToOriginal) {
                                        pendingTopologyReroutes - rightKey
                                    } else {
                                        pendingTopologyReroutes + (rightKey to AndroidTopologyPendingReroute(
                                            rightKey = rightKey,
                                            targetValue = targetValue,
                                            isProcess = isProcess,
                                            oldChainPaths = baseOldChains,
                                            newTargetProxy = newTargetProxy,
                                            newLeftChainHint = newLeftChain,
                                            summary = res.summary,
                                            appliedHot = willHotApply
                                        ))
                                    }
                                }
                                configVersions = onSaveParts(
                                    updatedParts,
                                    true,
                                    "Топология: ${res.ruleType},${res.ruleValue} → ${res.targetProxy}",
                                    false
                                )
                                rulesField = TextFieldValue(res.rulesYaml, TextRange(res.rulesYaml.length))
                                savedParts = updatedParts
                                if (CoreState.state.value.running && !rightKey.startsWith("sim:")) {
                                    rootScope.launch(Dispatchers.IO) {
                                        delay(280L)
                                        MihomoMonitor.closeAndClearConnectionsForTarget(targetValue, isProcess)
                                        delay(220L)
                                        MihomoMonitor.pollOnce()
                                    }
                                }
                                topologyRerouteNotice = res.summary
                                CoreState.appendLog("INFO", "Topology", res.summary)
                            } else if (res.summary.isNotBlank()) {
                                topologyRerouteNotice = res.summary
                            }
                        },
                        onToggleTopologyGraphExpanded = {
                            val next = !topologyGraphExpanded
                            topologyGraphExpanded = next
                            UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_TOPOLOGY_GRAPH_EXPANDED, next)
                        },
                        monitorPaused = monitorPaused,
                        onToggleMonitorPaused = { monitorPaused = !monitorPaused },
                        onStartVpn = { onToggleVpn(false) },
                        onCopyText = onCopyText,
                        onCopyLogs = { onCopyText("mwExtendedRoutes.log", it) }
                    )
                }
                else -> SettingsTab(
                    palette = palette,
                    settingsSubTab = settingsSubTab,
                    onSettingsSubTabChange = { next ->
                        settingsSubTab = next
                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, next)
                    },
                    scroll = settingsScroll,
                    collection = profileCollection,
                    syncConfig = syncConfig,
                    baseYaml = baseField.text,
                    proxiesYaml = proxiesField.text,
                    rulesYaml = rulesField.text,
                    updateInfo = updateInfo,
                    updateStatus = updateStatus,
                    checkingUpdate = checkingUpdate,
                    downloadingUpdate = downloadingUpdate,
                    downloadProgress = downloadProgress,
                    downloadProgressText = downloadProgressText,
                    downloadedApk = downloadedApk,
                    releaseNotesExpanded = releaseNotesExpanded,
                    onToggleReleaseNotesExpanded = {
                        val next = !releaseNotesExpanded
                        releaseNotesExpanded = next
                        UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_RELEASE_NOTES_EXPANDED, next)
                    },
                    onShowFullReleaseNotes = { showFullReleaseNotesModal = true },
                    onRunUpdateCheck = { runUpdateCheck(force = true) },
                    onDownloadOrInstall = { handleDownloadOrInstallUpdate() },
                    onCopyText = onCopyText,
                    onCollectionChanged = { nextCol, nextSync ->
                        profileCollection = nextCol
                        syncConfig = nextSync
                    },
                    onActivateProfile = { profileId -> activateProfileAndReload(profileId) },
                    onApplySubscriptionYaml = { nextProxies, nextRules, logNote ->
                        pushUndoSnapshot(currentSnapshot())
                        proxiesField = TextFieldValue(nextProxies, TextRange(nextProxies.length))
                        rulesField = TextFieldValue(nextRules, TextRange(nextRules.length))
                        val updatedParts = ConfigParts(baseField.text, nextProxies, nextRules)
                        savedParts = updatedParts
                        configVersions = onSaveParts(updatedParts, true, logNote, false)
                    },
                    onApplyConfigParts = { nextParts, logNote ->
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(nextParts.base, TextRange(nextParts.base.length))
                        proxiesField = TextFieldValue(nextParts.proxies, TextRange(nextParts.proxies.length))
                        rulesField = TextFieldValue(nextParts.rules, TextRange(nextParts.rules.length))
                        savedParts = nextParts
                        configVersions = onSaveParts(nextParts, true, logNote, false)
                    },
                    onAfterFullRestore = {
                        val prevSavedYaml = normYaml(savedParts.combineToConfigYaml())
                        val appliedYaml = normYaml(appliedParts.combineToConfigYaml())
                        reloadFieldsFromDisk()
                        val newLoadedYaml = normYaml(savedParts.combineToConfigYaml())
                        val changedFromApplied = newLoadedYaml != appliedYaml ||
                            CoreState.state.value.multiProxyMode != appliedMultiProxyMode
                        val changedFromSaved = newLoadedYaml != prevSavedYaml
                        if (CoreState.state.value.running) {
                            if (changedFromApplied) {
                                CoreState.setConfigNeedsRestart(true)
                                externalSyncBanner = "Подтянуты внешние изменения из JSON — проверьте и перезапустите VPN"
                            } else {
                                CoreState.setConfigNeedsRestart(false)
                                if (changedFromSaved) {
                                    externalSyncBanner = "Подтянуты внешние изменения из JSON"
                                }
                            }
                        } else if (changedFromSaved) {
                            externalSyncBanner = "Подтянуты внешние изменения из JSON"
                        }
                        pendingTopologyReroutes = emptyMap()
                        topologyRerouteNotice = ""
                    }
                )
                }
            }
        }

        if (showFullReleaseNotesModal) {
            val fullNotes = updateInfo?.releaseNotes?.trim().orEmpty()
            val versionLabel = updateInfo?.latestTag?.takeIf { it.isNotBlank() } ?: ""
            if (fullNotes.isNotEmpty()) {
                CompactModalDialog(
                    title = if (versionLabel.isNotEmpty()) "Что нового ($versionLabel)" else "Описание релиза",
                    palette = palette,
                    fillHeightFraction = 0.85f,
                    onDismiss = { showFullReleaseNotesModal = false },
                    footer = {
                        TextButton(onClick = { showFullReleaseNotesModal = false }) { Text("Закрыть") }
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MarkdownReleaseNotesText(
                            markdown = fullNotes,
                            palette = palette,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        val activeConflict = pendingSyncConflict
        if (activeConflict != null) {
            AndroidSyncConflictDialog(
                conflict = activeConflict,
                palette = palette,
                onAcceptExternal = {
                    val c = activeConflict
                    pendingSyncConflict = null
                    rootScope.launch {
                        val appliedYaml = normYaml(appliedParts.combineToConfigYaml())
                        val res = withContext(Dispatchers.IO) {
                            ProfileStore.importSharedBundleJson(context, c.rawJson, mergeProfiles = true)
                        }
                        res.onSuccess { imp ->
                            val loadedParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                            val nextLoadedYaml = normYaml(loadedParts.combineToConfigYaml())
                            val changedFromApplied = nextLoadedYaml != appliedYaml ||
                                CoreState.state.value.multiProxyMode != appliedMultiProxyMode
                            if (CoreState.state.value.running && changedFromApplied) {
                                CoreState.setConfigNeedsRestart(true)
                                externalSyncBanner = "Принята внешняя версия из JSON — проверьте и перезапустите VPN"
                            } else {
                                if (CoreState.state.value.running) {
                                    CoreState.setConfigNeedsRestart(false)
                                }
                                externalSyncBanner = "Принята внешняя версия из JSON"
                            }
                            baseField = TextFieldValue(loadedParts.base)
                            proxiesField = TextFieldValue(loadedParts.proxies)
                            rulesField = TextFieldValue(loadedParts.rules)
                            val comb = loadedParts.combineToConfigYaml()
                            unifiedField = TextFieldValue(comb)
                            lastUnifiedSyncedCombined = comb
                            savedParts = loadedParts
                            configVersions = ConfigHistoryManager.listVersions(context.filesDir)
                            profileCollection = imp.collection
                            ProfileStore.markSyncedState(
                                context,
                                c.externalHash,
                                ProfileStore.computeLocalFingerprint(context, loadedParts)
                            )
                            syncConfig = ProfileStore.recordSyncStatus(context, "Принято из файла")
                            pendingTopologyReroutes = emptyMap()
                            topologyRerouteNotice = ""
                        }
                    }
                },
                onKeepLocal = {
                    val c = activeConflict
                    pendingSyncConflict = null
                    rootScope.launch {
                        withContext(Dispatchers.IO) {
                            val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = true)
                            ProfileStore.writeToTarget(context, c.syncUri, json).onSuccess {
                                ProfileStore.markLocalWriteCompleted(
                                    context,
                                    json,
                                    ProfileStore.computeLocalFingerprint(context, savedParts)
                                )
                            }
                        }
                        syncConfig = ProfileStore.recordSyncStatus(context, "Перезаписано локальной версией")
                        externalSyncBanner = "Файл синхронизации обновлён локальной версией"
                    }
                },
                onDismiss = { pendingSyncConflict = null }
            )
        }

        if (showInstallPermDialog) {
            CompactModalDialog(
                title = "Разрешение на установку APK",
                palette = palette,
                onDismiss = { showInstallPermDialog = false },
                footer = {
                    TextButton(onClick = { showInstallPermDialog = false }) { Text("Отмена") }
                    TextButton(onClick = {
                        showInstallPermDialog = false
                        installPermLauncher.launch(UpdateManager.createInstallPermissionIntent(context))
                    }) { Text("Открыть настройки") }
                }
            ) {
                Text(
                    "Чтобы устанавливать обновления прямо из приложения, разрешите «Установку неизвестных приложений» для mwExtendedRoutes.",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        }

        // Единая 4-вкладочная нижняя панель навигации: Главная · Маршруты · Монитор · Настройки
        Surface(
            color = Color.Transparent,
            tonalElevation = 0.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { navBarHeightPx = it.height }
        ) {
            Column(
                modifier = Modifier
                    .background(palette.navSurfaceBrush)
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(thickness = 1.dp, color = palette.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactNavItem(
                        selected = tab == 0,
                        content = {
                            HomeRouteShieldIcon(selected = tab == 0, palette = palette)
                        },
                        palette = palette,
                        modifier = Modifier.weight(0.85f),
                        onClick = { tab = 0 }
                    )
                    CompactNavItem(
                        selected = tab == 1,
                        content = {
                            StylizedNavBadge(
                                label = "Маршруты",
                                prefixGlyph = "routes",
                                selected = tab == 1,
                                palette = palette,
                                showDirtyDot = anySectionDirty
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(1.1f),
                        onClick = { tab = 1 }
                    )
                    CompactNavItem(
                        selected = tab == 2,
                        content = {
                            StylizedNavBadge(
                                label = "Монитор",
                                prefixGlyph = "monitor",
                                selected = tab == 2,
                                palette = palette,
                                showDirtyDot = false
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(1.05f),
                        onClick = { tab = 2 }
                    )
                    CompactNavItem(
                        selected = tab == 3,
                        content = {
                            StylizedNavBadge(
                                label = "Настр.",
                                prefixGlyph = "settings",
                                selected = tab == 3,
                                palette = palette,
                                showDirtyDot = updateInfo?.isNewer == true
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(0.95f),
                        onClick = { tab = 3 }
                    )
                }
            }
        }
    }
    }
}

private val ACTIVE_PROXY_GROUP_START_REGEX = Regex("^\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
private val COMMENTED_PROXY_GROUP_START_REGEX = Regex("^\\s*#\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
private val YAML_PROP_LINE_REGEX = Regex("^[a-zA-Z0-9_.-]+\\s*:")

private fun parseProxyGroupName(rawTail: String): String {
    val trimmed = rawTail.trim()
    return when {
        trimmed.startsWith("\"") -> {
            val endQuote = trimmed.indexOf('"', 1)
            if (endQuote > 1) trimmed.substring(1, endQuote) else trimmed.trim('"')
        }
        trimmed.startsWith("'") -> {
            val endQuote = trimmed.indexOf('\'', 1)
            if (endQuote > 1) trimmed.substring(1, endQuote) else trimmed.trim('\'')
        }
        else -> trimmed.substringBefore(" #").substringBefore(",").substringBefore("}").trim()
    }
}

private fun extractProxyGroupEntriesFromParts(
    baseYaml: String,
    proxiesYaml: String,
    rulesYaml: String
): List<ProxyGroupEntry> {
    val ordered = LinkedHashMap<String, ProxyGroupEntry>()
    val sections = listOf(2 to rulesYaml, 1 to proxiesYaml, 0 to baseYaml)
    for ((secIdx, block) in sections) {
        var inProxyGroups = false
        for (rawLine in block.replace("\r\n", "\n").lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val isTopLevel = rawLine.isNotEmpty() && rawLine[0] != ' ' && rawLine[0] != '\t' && rawLine[0] != '-' && !trimmed.startsWith("#")
            if (isTopLevel) {
                inProxyGroups = trimmed.startsWith("proxy-groups:")
                continue
            }
            if (!inProxyGroups) continue

            val activeMatch = ACTIVE_PROXY_GROUP_START_REGEX.matchEntire(rawLine)
            if (activeMatch != null) {
                val name = parseProxyGroupName(activeMatch.groupValues[1])
                if (name.isNotEmpty()) {
                    ordered[name] = ProxyGroupEntry(name = name, enabled = true, sectionIndex = secIdx)
                }
                continue
            }
            val commentedMatch = COMMENTED_PROXY_GROUP_START_REGEX.matchEntire(rawLine)
            if (commentedMatch != null) {
                val name = parseProxyGroupName(commentedMatch.groupValues[1])
                if (name.isNotEmpty() && !ordered.containsKey(name)) {
                    ordered[name] = ProxyGroupEntry(name = name, enabled = false, sectionIndex = secIdx)
                }
            }
        }
    }
    return ordered.values.toList()
}

private fun findProxyGroupBlockEnd(
    lines: List<String>,
    startIdx: Int,
    sectionEndExclusive: Int,
    isCommented: Boolean
): Int {
    var endIdx = startIdx
    for (j in (startIdx + 1) until sectionEndExclusive) {
        val line = lines[j]
        val trimmed = line.trim()
        if (trimmed.isEmpty()) break
        if (ACTIVE_PROXY_GROUP_START_REGEX.containsMatchIn(line) ||
            COMMENTED_PROXY_GROUP_START_REGEX.containsMatchIn(line)
        ) {
            break
        }
        if (isCommented) {
            if (!trimmed.startsWith("#")) break
            val bodyAfterHash = trimmed.removePrefix("#").trimStart()
            val belongsToGroup = bodyAfterHash.startsWith("-") ||
                bodyAfterHash.startsWith("#") ||
                YAML_PROP_LINE_REGEX.containsMatchIn(bodyAfterHash)
            if (!belongsToGroup) break
        } else {
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#")
            if (isTopLevel) break
        }
        endIdx = j
    }
    return endIdx
}

/**
 * Комментирует или раскомментирует весь блок указанной proxy-group в YAML (со всеми type/proxies/url/interval строками),
 * сохраняя отступы и вложенные комментарии.
 */
private fun toggleProxyGroupInYaml(yaml: String, groupName: String, enable: Boolean): String {
    val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
    var i = 0
    var changed = false
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        val isTopLevelProxyGroups = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' &&
            !trimmed.startsWith("#") && trimmed.startsWith("proxy-groups:")
        if (!isTopLevelProxyGroups) {
            i++
            continue
        }
        var secEnd = i + 1
        while (secEnd < lines.size) {
            val sl = lines[secEnd]
            val st = sl.trim()
            val isNextTop = sl.isNotEmpty() && sl[0] != ' ' && sl[0] != '\t' && !st.startsWith("#") && st.contains(":")
            if (isNextTop) break
            secEnd++
        }

        var j = i + 1
        while (j < secEnd) {
            val cur = lines[j]
            val activeMatch = ACTIVE_PROXY_GROUP_START_REGEX.matchEntire(cur)
            if (activeMatch != null && parseProxyGroupName(activeMatch.groupValues[1]) == groupName) {
                val endIdx = findProxyGroupBlockEnd(lines, j, secEnd, isCommented = false)
                if (!enable) {
                    val baseIndent = cur.takeWhile { it == ' ' || it == '\t' }
                    for (k in j..endIdx) {
                        val lk = lines[k]
                        lines[k] = if (lk.startsWith(baseIndent)) {
                            "$baseIndent# " + lk.removePrefix(baseIndent)
                        } else {
                            "# $lk"
                        }
                    }
                    changed = true
                }
                j = endIdx + 1
                continue
            }
            val commentedMatch = COMMENTED_PROXY_GROUP_START_REGEX.matchEntire(cur)
            if (commentedMatch != null && parseProxyGroupName(commentedMatch.groupValues[1]) == groupName) {
                val endIdx = findProxyGroupBlockEnd(lines, j, secEnd, isCommented = true)
                if (enable) {
                    val afterHash = cur.trimStart().removePrefix("#")
                    val stripSingleSpace = afterHash.startsWith(" -") || afterHash.startsWith(" {")
                    for (k in j..endIdx) {
                        val lk = lines[k]
                        val lead = lk.takeWhile { it == ' ' || it == '\t' }
                        val rest = lk.substring(lead.length)
                        if (rest.startsWith("#")) {
                            val noHash = rest.removePrefix("#")
                            val cleaned = if (stripSingleSpace && noHash.startsWith(" ")) {
                                noHash.removePrefix(" ")
                            } else {
                                noHash
                            }
                            lines[k] = lead + cleaned
                        }
                    }
                    changed = true
                }
                j = endIdx + 1
                continue
            }
            j++
        }
        i = secEnd
    }
    return if (changed) lines.joinToString("\n") else yaml
}

private val ACTIVE_APP_RULE_REGEX = Regex("^\\s*-\\s*PROCESS-NAME\\s*,\\s*([^,\\s#]+)\\s*,\\s*([^,\\s#]+)")
private val COMMENTED_APP_RULE_REGEX = Regex("^\\s*#\\s*-\\s*PROCESS-NAME\\s*,\\s*([^,\\s#]+)\\s*,\\s*([^,\\s#]+)")

private fun extractAppRuleStatuses(rulesYaml: String): Map<String, AppRuleStatus> {
    val map = linkedMapOf<String, AppRuleStatus>()
    rulesYaml.lineSequence().forEachIndexed { idx, line ->
        val parsed = ProxyLinkParser.parseRuleLineAny(line, idx)
        if (parsed != null && parsed.ruleType == "PROCESS-NAME" && parsed.value.isNotEmpty()) {
            if (parsed.enabled) {
                map[parsed.value] = AppRuleStatus(enabled = true, target = parsed.target)
            } else if (!map.containsKey(parsed.value)) {
                map[parsed.value] = AppRuleStatus(enabled = false, target = parsed.target)
            }
        }
    }
    return map
}

private fun toggleAppRuleInYaml(rulesYaml: String, packageName: String, enable: Boolean): String {
    val lines = rulesYaml.split("\n").toMutableList()
    var changed = false
    for (i in lines.indices) {
        val line = lines[i]
        val activeMatch = ACTIVE_APP_RULE_REGEX.find(line)
        if (activeMatch != null && activeMatch.groupValues[1].trim() == packageName) {
            if (!enable) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }
                val body = line.trimStart()
                lines[i] = "$indent# $body"
                changed = true
            }
            continue
        }
        val commentedMatch = COMMENTED_APP_RULE_REGEX.find(line)
        if (commentedMatch != null && commentedMatch.groupValues[1].trim() == packageName) {
            if (enable) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }
                val afterHash = line.trimStart().removePrefix("#").trimStart()
                lines[i] = "$indent$afterHash"
                changed = true
            }
        }
    }
    return if (changed) lines.joinToString("\n") else rulesYaml
}

private fun replaceTargetInAppRuleLine(line: String, packageName: String, newTarget: String): String {
    val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
    val parsed = ProxyLinkParser.parseRuleLineAny(line, 0)
    return if (parsed != null) {
        val body = ProxyLinkParser.formatRuleLine(
            enabled = true,
            ruleType = parsed.ruleType,
            value = packageName,
            target = newTarget,
            modifiers = parsed.modifiers,
            inlineComment = parsed.inlineComment
        ).trimStart()
        indent + body
    } else {
        "$indent- PROCESS-NAME,$packageName,$newTarget"
    }
}

/**
 * Если правило для [packageName] уже есть в конфиге (активное или закомментированное) —
 * обновляет существующую запись на месте (меняет цель и раскомментирует, без дублирования).
 * Если правила ещё нет — вставляет новую строку сразу после последней РАСКОММЕНТИРОВАННОЙ строки PROCESS-NAME.
 */
private fun upsertAppRuleInYaml(rulesYaml: String, packageName: String, target: String): Pair<String, Boolean> {
    val lines = rulesYaml.split("\n").toMutableList()

    // 1. Сначала ищем существующую запись (активную или закомментированную) для этого приложения
    var updatedExisting = false
    for (i in lines.indices) {
        val line = lines[i]
        val activeMatch = ACTIVE_APP_RULE_REGEX.find(line)
        if (activeMatch != null && activeMatch.groupValues[1].trim() == packageName) {
            lines[i] = replaceTargetInAppRuleLine(line, packageName, target)
            updatedExisting = true
            continue
        }
        val commentedMatch = COMMENTED_APP_RULE_REGEX.find(line)
        if (commentedMatch != null && commentedMatch.groupValues[1].trim() == packageName) {
            lines[i] = replaceTargetInAppRuleLine(line, packageName, target)
            updatedExisting = true
        }
    }
    if (updatedExisting) {
        return lines.joinToString("\n") to true
    }

    // 2. Если записи нет — вставляем сразу после последней РАСКОММЕНТИРОВАННОЙ строки PROCESS-NAME
    var lastActiveProcessIdx = -1
    var rulesHeaderIdx = -1
    for (i in lines.indices) {
        val line = lines[i]
        if (line.trim().startsWith("rules:")) {
            rulesHeaderIdx = i
        }
        if (ACTIVE_APP_RULE_REGEX.containsMatchIn(line)) {
            lastActiveProcessIdx = i
        }
    }
    val insertIdx = when {
        lastActiveProcessIdx >= 0 -> lastActiveProcessIdx + 1
        rulesHeaderIdx >= 0 -> rulesHeaderIdx + 1
        else -> lines.size
    }
    lines.add(insertIdx, "  - PROCESS-NAME,$packageName,$target")
    return lines.joinToString("\n") to false
}

private fun removeAppRuleFromYaml(rulesYaml: String, packageName: String): String {
    val lines = rulesYaml.split("\n")
    val out = ArrayList<String>(lines.size)
    var changed = false
    for (line in lines) {
        val activeMatch = ACTIVE_APP_RULE_REGEX.find(line)
        if (activeMatch != null && activeMatch.groupValues[1].trim() == packageName) {
            changed = true
            continue
        }
        val commentedMatch = COMMENTED_APP_RULE_REGEX.find(line)
        if (commentedMatch != null && commentedMatch.groupValues[1].trim() == packageName) {
            changed = true
            continue
        }
        out.add(line)
    }
    return if (changed) out.joinToString("\n") else rulesYaml
}

internal fun normalizeByeDpiArgs(raw: String): String =
    raw.trim().replace(Regex("\\s+"), " ")

private fun loadInstalledApps(context: Context): List<DeviceAppItem> {
    val pm = context.packageManager
    val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getInstalledApplications(0)
    }

    return installed.map { info ->
        val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
            (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
        val label = runCatching { pm.getApplicationLabel(info)?.toString() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: info.packageName
        DeviceAppItem(
            label = label,
            packageName = info.packageName,
            uid = info.uid,
            isSystem = isSys
        )
    }.sortedBy { it.label.lowercase() }
}

private fun Modifier.verticalLazyScrollbar(
    state: LazyListState,
    thumbColor: Color,
    trackColor: Color,
    widthDp: Dp = 4.dp
): Modifier = drawWithContent {
    drawContent()
    val layoutInfo = state.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo
    if (totalItems <= 0 || visibleItems.isEmpty()) return@drawWithContent
    if (visibleItems.size >= totalItems && !state.canScrollForward && !state.canScrollBackward) return@drawWithContent

    val barWidth = widthDp.toPx()
    val barX = size.width - barWidth - 1.dp.toPx()
    val trackTop = 2.dp.toPx()
    val trackHeight = (size.height - 4.dp.toPx()).coerceAtLeast(1f)
    val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

    drawRoundRect(
        color = trackColor,
        topLeft = Offset(barX, trackTop),
        size = Size(barWidth, trackHeight),
        cornerRadius = radius
    )

    val avgItemSize = visibleItems.sumOf { it.size }.toFloat() / visibleItems.size.coerceAtLeast(1)
    val estimatedTotalPx = (avgItemSize * totalItems).coerceAtLeast(size.height)
    val firstVisible = visibleItems.first()
    val estimatedScrollPx = (firstVisible.index * avgItemSize - firstVisible.offset).coerceAtLeast(0f)
    val viewportFraction = (size.height / estimatedTotalPx).coerceIn(0.08f, 1f)
    val thumbHeight = (trackHeight * viewportFraction).coerceAtLeast(22.dp.toPx()).coerceAtMost(trackHeight)
    val maxScrollPx = (estimatedTotalPx - size.height).coerceAtLeast(1f)
    val scrollFraction = (estimatedScrollPx / maxScrollPx).coerceIn(0f, 1f)
    val thumbTop = trackTop + (trackHeight - thumbHeight) * scrollFraction

    drawRoundRect(
        color = thumbColor,
        topLeft = Offset(barX, thumbTop),
        size = Size(barWidth, thumbHeight),
        cornerRadius = radius
    )
}

@Composable
private fun SniListRow(
    domain: String,
    selected: Boolean,
    enabled: Boolean,
    isFavorite: Boolean,
    canDelete: Boolean,
    testSummary: ByeDpiSniSummaryItem? = null,
    palette: MwPalette,
    onSelect: () -> Unit,
    onToggleEnabled: () -> Unit,
    onToggleFavorite: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val rowBg = when {
        selected -> palette.primarySoftBg
        !enabled -> palette.surfaceAlt.copy(alpha = 0.5f)
        else -> palette.editorBg
    }
    val rowBorder = when {
        selected -> palette.primary
        !enabled -> palette.divider
        else -> palette.border
    }
    val summaryColor = if (testSummary != null) {
        when {
            testSummary.avgScorePercent >= 70 -> palette.success
            testSummary.avgScorePercent >= 35 -> palette.warning
            else -> palette.danger
        }
    } else palette.textMuted

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(rowBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = rowBorder,
                shape = RoundedCornerShape(7.dp)
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = if (enabled) "Вкл" else "Выкл",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) palette.success else palette.textMuted,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(if (enabled) palette.successSoftBg else palette.surface)
                .border(
                    width = 1.dp,
                    color = if (enabled) palette.success.copy(alpha = 0.55f) else palette.border,
                    shape = RoundedCornerShape(5.dp)
                )
                .clickable(onClick = onToggleEnabled)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (selected) "✓ $domain" else domain,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                textDecoration = if (!enabled) TextDecoration.LineThrough else TextDecoration.None,
                color = when {
                    selected -> palette.primary
                    !enabled -> palette.textMuted
                    else -> palette.textPrimary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (testSummary != null) {
                Text(
                    text = "Ср: ${testSummary.avgScorePercent}% · Лучш: ${testSummary.bestScorePercent}% · ${testSummary.avgLatencyMs} мс (${testSummary.runsCount} т.)",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) summaryColor else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onToggleFavorite != null) {
            Text(
                text = if (isFavorite) "★" else "☆",
                fontSize = 15.sp,
                color = if (isFavorite) palette.warning else palette.textMuted,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onToggleFavorite)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        if (canDelete && onDelete != null) {
            Text(
                text = "✕",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = palette.danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
internal fun CompactModalDialog(
    title: String,
    palette: MwPalette,
    onDismiss: () -> Unit,
    fillHeightFraction: Float? = null,
    headerAction: (@Composable () -> Unit)? = null,
    footer: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val surfaceMod = if (fillHeightFraction != null) {
            Modifier
                .fillMaxWidth(0.98f)
                .fillMaxHeight(fillHeightFraction)
                .padding(vertical = 4.dp)
        } else {
            Modifier
                .fillMaxWidth(0.95f)
                .padding(vertical = 10.dp)
        }
        Surface(
            modifier = surfaceMod,
            shape = RoundedCornerShape(12.dp),
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = if (fillHeightFraction != null) {
                    Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                },
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (headerAction != null) {
                        Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                            headerAction()
                        }
                    }
                }
                HorizontalDivider(color = palette.divider)
                if (fillHeightFraction != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        content()
                    }
                } else {
                    content()
                }
                HorizontalDivider(color = palette.divider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    footer()
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AndroidLongTapIconButton(
    icon: String,
    tooltip: String,
    palette: MwPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    accent: Boolean = false,
    label: String = "",
    heightDp: Dp = 32.dp,
    borderColor: Color? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var showTip by remember { mutableStateOf(false) }
    LaunchedEffect(showTip) {
        if (showTip) {
            delay(2600)
            showTip = false
        }
    }
    val bg = containerColor ?: when {
        !enabled -> palette.editorBg.copy(alpha = 0.55f)
        accent -> palette.primary
        active -> palette.primarySoftBg
        else -> palette.surfaceAlt
    }
    val fg = contentColor ?: when {
        !enabled -> palette.textMuted.copy(alpha = 0.55f)
        accent -> Color.White
        active -> palette.primary
        else -> palette.textPrimary
    }
    val brd = borderColor ?: when {
        accent -> palette.primary
        active -> palette.primary.copy(alpha = 0.7f)
        else -> palette.border
    }
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .height(heightDp)
                .clip(RoundedCornerShape(7.dp))
                .background(bg)
                .border(1.dp, brd, RoundedCornerShape(7.dp))
                .combinedClickable(
                    enabled = true,
                    onClick = { if (enabled) onClick() },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showTip = true
                    }
                )
                .padding(horizontal = if (label.isNotBlank()) 9.dp else 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon in MW_VECTOR_ICON_KEYS) {
                    MwVectorIcon(kind = icon, color = fg, size = 14.dp)
                } else {
                    Text(icon, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
                }
                if (label.isNotBlank()) {
                    Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
                }
            }
        }
        if (showTip) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, -110),
                onDismissRequest = { showTip = false },
                properties = PopupProperties(focusable = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.5f)),
                    shadowElevation = 6.dp
                ) {
                    Text(
                        text = tooltip,
                        fontSize = 11.sp,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardTab(
    palette: MwPalette,
    scroll: ScrollState,
    activeModuleModal: String?,
    onActiveModuleModalChange: (String?) -> Unit,
    onOpenAppsFull: () -> Unit,
    downSpeed: Long,
    upSpeed: Long,
    onSelectServerTarget: (String) -> Unit,
    profileCollection: ProfileCollection,
    syncConfig: SyncConfig,
    updateInfo: ReleaseUpdateInfo?,
    downloadingUpdate: Boolean,
    downloadProgress: Int,
    downloadProgressText: String = "",
    downloadedApk: File?,
    onDownloadOrInstallUpdate: () -> Unit,
    liveGroupsExpanded: Boolean,
    onToggleLiveGroupsExpanded: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onOpenSettingsProfiles: () -> Unit,
    onOpenSettingsUpdate: () -> Unit,
    proxiesYaml: String,
    rulesYaml: String,
    proxyGroupEntries: List<ProxyGroupEntry>,
    deviceApps: List<DeviceAppItem>,
    onRequestLoadDeviceApps: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onRestartVpn: () -> Unit,
    onFlushDnsAndFakeIp: () -> Unit,
    onRollbackHotChanges: () -> Unit,
    onAcceptHotChanges: () -> Unit,
    onDismissHotChanges: () -> Unit,
    onSelectRoutingMode: (RoutingMode) -> Unit,
    onSelectGlobalProxyGroup: (ProxyGroupEntry) -> Unit,
    onToggleGlobalSelectedAppsOnly: (Boolean) -> Unit,
    onAddProxyAndGroup: (proxyName: String, groupName: String, proxyYamlBlock: String, logNote: String) -> Unit,
    onToggleProxyEnabled: (proxyName: String, enable: Boolean, redirectTarget: String?, rememberBackup: Boolean, restoreBackup: RuleRedirectBackup?, linkedGroups: List<String>) -> Unit,
    onSaveEditedProxy: (oldProxyName: String?, newBlockYaml: String, enabled: Boolean, autoCreateGroup: Boolean, logNote: String) -> Unit,
    onDeleteProxyAndGroup: (proxyName: String, groupName: String, logNote: String) -> Unit,
    onToggleProxyGroupByName: (groupName: String, enable: Boolean, redirectTarget: String?, rememberBackup: Boolean, restoreBackup: RuleRedirectBackup?, disableExclusiveProxies: List<String>) -> Unit,
    onSaveEditedProxyGroup: (oldGroupName: String?, newBlockYaml: String, enabled: Boolean, logNote: String) -> Unit,
    onDeleteProxyGroupByName: (groupName: String) -> Unit,
    onSetGlobalProxyChain: (List<String>) -> Unit,
    onMutateRulesYaml: (newRulesYaml: String, logNote: String) -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val state by CoreState.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Все состояния сворачиваемых блоков загружаются и сохраняются навсегда в SharedPreferences
    var globalListExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_GLOBAL_LIST_EXPANDED, true))
    }
    var showGlobalAppsTooltip by remember { mutableStateOf(false) }
    var showGlobalChainPicker by remember { mutableStateOf(false) }

    // Блок «Прокси и группы» на Главной по умолчанию свёрнут; внутри: 1. Прокси (развёрнуты), 2. Группы (свёрнуты)
    var proxiesHomeExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_HOME_EXPANDED, false))
    }
    var proxiesBlockExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_BLOCK_EXPANDED, false))
    }
    var proxiesGroupsExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_GROUPS_EXPANDED, false))
    }
    var proxiesStandaloneExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_STANDALONE_EXPANDED, true))
    }
    var expandedRulesGroupName by remember { mutableStateOf<String?>(null) }

    // Живые select-группы и замер пинга (delay test) через JNI mihomo
    var liveProxies by remember { mutableStateOf(LiveProxiesSnapshot(emptyList(), emptyMap())) }
    var proxyDelays by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var pingingAll by remember { mutableStateOf(false) }
    var pingingProxies by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun refreshLiveProxies() {
        if (!CoreState.state.value.running) {
            liveProxies = LiveProxiesSnapshot(emptyList(), emptyMap())
            return
        }
        scope.launch {
            val snap = withContext(Dispatchers.IO) { parseLiveProxiesJson(CoreBridge.getProxiesJson()) }
            liveProxies = snap
            if (snap.delays.isNotEmpty()) {
                proxyDelays = proxyDelays + snap.delays
            }
        }
    }

    LaunchedEffect(state.running, state.statusText) {
        if (state.running) {
            delay(350)
            refreshLiveProxies()
        } else {
            liveProxies = LiveProxiesSnapshot(emptyList(), emptyMap())
        }
    }

    // Единый блок «Прокси и подключения»: ByeDPI + PWDTT + любые прокси и proxy-groups из конфига
    var pwdttProfiles by remember { mutableStateOf(PwdttPrefs.loadProfiles(context)) }
    val yamlProxies = remember(proxiesYaml) { ProxyLinkParser.extractProxiesFromYaml(proxiesYaml) }
    val detailedProxyGroups = remember(rulesYaml) { ProxyLinkParser.extractProxyGroupsDetailed(rulesYaml) }
    val activeNonDirectAppCount = remember(rulesYaml) {
        extractAppRuleStatuses(rulesYaml).count { (_, st) ->
            st.enabled && !st.target.equals("DIRECT", ignoreCase = true) && !st.target.equals("REJECT", ignoreCase = true)
        }
    }
    var unifiedLinkInput by remember { mutableStateOf("") }
    var unifiedProxyHint by remember { mutableStateOf("") }

    var pendingWdttLink by remember { mutableStateOf<Pair<ParsedWdttLink, String>?>(null) }
    var pendingWdttIsFirst by remember { mutableStateOf(false) }
    var pendingWdttName by remember { mutableStateOf("") }
    var pendingWdttHashes by remember { mutableStateOf("") }
    var editingPwdttProfile by remember { mutableStateOf<PwdttProfile?>(null) }
    var editPwdttLink by remember { mutableStateOf("") }
    var editPwdttDeviceId by remember { mutableStateOf("") }
    var editPwdttPort by remember { mutableStateOf("10808") }
    var editPwdttHashes by remember { mutableStateOf("") }
    var editPwdttObfs by remember { mutableStateOf("audio") }
    var editPwdttTurnTcp by remember { mutableStateOf(false) }
    var editPwdttWorkers by remember { mutableStateOf("18") }
    var editPwdttVkTeams by remember { mutableStateOf(false) }
    var editPwdttTurnSni by remember { mutableStateOf("") }

    var pendingProxyLink by remember { mutableStateOf<ParsedProxyLink?>(null) }
    var pendingProxyName by remember { mutableStateOf("") }

    // Полноценное создание / редактирование любого прокси (ручного, импортированного, закомментированного)
    var showProxyEditorModal by remember { mutableStateOf(false) }
    var proxyEditorOldName by remember { mutableStateOf<String?>(null) }
    var proxyEditorYaml by remember { mutableStateOf("") }
    var proxyEditorEnabled by remember { mutableStateOf(true) }
    var proxyEditorAutoGroup by remember { mutableStateOf(true) }
    var proxyEditorQuickName by remember { mutableStateOf("") }
    var proxyEditorQuickType by remember { mutableStateOf("socks5") }
    var proxyEditorQuickServer by remember { mutableStateOf("") }
    var proxyEditorQuickPort by remember { mutableStateOf("1080") }

    // Менеджер и редактор всех proxy-groups (вкл и закомментированных)
    var showGroupsManagerModal by remember { mutableStateOf(false) }
    var showGroupEditorModal by remember { mutableStateOf(false) }
    var groupEditorOldName by remember { mutableStateOf<String?>(null) }
    var groupEditorName by remember { mutableStateOf("") }
    var groupEditorType by remember { mutableStateOf("select") }
    var groupEditorSelectedMembers by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupEditorYaml by remember { mutableStateOf("") }
    var groupEditorEnabled by remember { mutableStateOf(true) }
    var groupEditorRawMode by remember { mutableStateOf(false) }

    // Диалоги переназначения правил при отключении прокси или прокси-группы и возврата при повторном включении
    var pendingDisableGroupName by remember { mutableStateOf<String?>(null) }
    var pendingDisableIsProxy by remember { mutableStateOf(false) }
    var disableGroupRuleCount by remember { mutableIntStateOf(0) }
    var disableGroupSelectedTarget by remember { mutableStateOf("DIRECT") }
    var disableGroupRememberBackup by remember { mutableStateOf(true) }
    var disableExclusiveProxies by remember { mutableStateOf<List<String>>(emptyList()) }
    var disableExclusiveProxiesChecked by remember { mutableStateOf(true) }
    var disableLinkedGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingDisableAfterConfirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingRestoreBackup by remember { mutableStateOf<RuleRedirectBackup?>(null) }
    var restoreBackupRuleCount by remember { mutableIntStateOf(0) }

    fun openGroupEditorFor(grp: ProxyGroupYamlEntry) {
        groupEditorOldName = grp.name
        groupEditorName = grp.name
        groupEditorType = grp.type
        groupEditorSelectedMembers = grp.members
        groupEditorYaml = grp.uncommentedBlock
        groupEditorEnabled = grp.enabled
        groupEditorRawMode = false
        showGroupEditorModal = true
    }

    fun openNewGroupEditorForProxy(proxyName: String) {
        val suggested = if (proxyName.isNotBlank()) "Proxy-$proxyName" else "Proxy-Custom"
        groupEditorOldName = null
        groupEditorName = suggested
        groupEditorType = "select"
        val initialMembers = if (proxyName.isNotBlank()) listOf(proxyName) else listOf(yamlProxies.firstOrNull { it.enabled }?.name ?: "DIRECT")
        groupEditorSelectedMembers = initialMembers
        groupEditorYaml = ProxyLinkParser.buildProxyGroupYaml(suggested, "select", initialMembers)
        groupEditorEnabled = true
        groupEditorRawMode = false
        showGroupEditorModal = true
    }

    fun requestToggleProxyGroup(groupName: String, enable: Boolean) {
        if (!enable) {
            val activeRulesCount = ProxyLinkParser.countActiveRulesTargetingGroup(rulesYaml, groupName)
            val exclusiveMembers = ProxyLinkParser.findExclusiveActiveMemberProxies(proxiesYaml, rulesYaml, groupName)
            if (activeRulesCount > 0 || exclusiveMembers.isNotEmpty()) {
                val defaultReplacement = if (activeRulesCount > 0) {
                    detailedProxyGroups
                        .firstOrNull { it.enabled && !it.name.equals(groupName, ignoreCase = true) }
                        ?.name ?: "DIRECT"
                } else ""
                pendingDisableGroupName = groupName
                pendingDisableIsProxy = false
                disableGroupRuleCount = activeRulesCount
                disableGroupSelectedTarget = defaultReplacement
                disableGroupRememberBackup = true
                disableExclusiveProxies = exclusiveMembers
                disableExclusiveProxiesChecked = true
                disableLinkedGroups = emptyList()
                pendingDisableAfterConfirm = null
            } else {
                onToggleProxyGroupByName(groupName, false, null, false, null, emptyList())
                unifiedProxyHint = "Группа $groupName закомментирована"
            }
        } else {
            val backup = ProxyGroupRuleBackupPrefs.loadBackup(context, groupName, isProxy = false)
            val restorable = if (backup != null) ProxyLinkParser.countRestorableRules(rulesYaml, backup) else 0
            onToggleProxyGroupByName(groupName, true, null, false, null, emptyList())
            val restoredMembersSuffix = if (!backup?.autoDisabledProxies.isNullOrEmpty()) {
                " · включены прокси: ${backup!!.autoDisabledProxies.joinToString(", ")}"
            } else ""
            unifiedProxyHint = "Группа $groupName включена$restoredMembersSuffix"
            if (backup != null && restorable > 0) {
                pendingRestoreBackup = backup
                restoreBackupRuleCount = restorable
            }
        }
    }

    fun requestToggleProxy(proxyName: String, enable: Boolean, onCommitted: (() -> Unit)? = null) {
        if (!enable) {
            val linkedGroups = ProxyLinkParser.findLinkedGroupsForProxy(rulesYaml, proxyName, onlyActive = true)
            val directRules = ProxyLinkParser.countActiveRulesTargetingGroup(rulesYaml, proxyName)
            val linkedRules = linkedGroups.sumOf { ProxyLinkParser.countActiveRulesTargetingGroup(rulesYaml, it) }
            val totalRules = directRules + linkedRules
            if (totalRules > 0) {
                val excludedNames = (linkedGroups + proxyName).map { it.lowercase() }.toSet()
                val defaultReplacement = detailedProxyGroups
                    .firstOrNull { it.enabled && it.name.lowercase() !in excludedNames }
                    ?.name
                    ?: yamlProxies.firstOrNull { it.enabled && it.name.lowercase() !in excludedNames }?.name
                    ?: "DIRECT"
                pendingDisableGroupName = proxyName
                pendingDisableIsProxy = true
                disableGroupRuleCount = totalRules
                disableGroupSelectedTarget = defaultReplacement
                disableGroupRememberBackup = true
                disableExclusiveProxies = emptyList()
                disableExclusiveProxiesChecked = false
                disableLinkedGroups = linkedGroups
                pendingDisableAfterConfirm = onCommitted
            } else {
                onToggleProxyEnabled(proxyName, false, null, false, null, linkedGroups)
                onCommitted?.invoke()
                unifiedProxyHint = if (linkedGroups.isNotEmpty()) {
                    "Прокси $proxyName и связанные группы (${linkedGroups.joinToString(", ")}) закомментированы"
                } else {
                    "Прокси $proxyName закомментирован в конфиге"
                }
            }
        } else {
            val backup = ProxyGroupRuleBackupPrefs.loadBackup(context, proxyName, isProxy = true)
            val restorable = if (backup != null) ProxyLinkParser.countRestorableRules(rulesYaml, backup) else 0
            onToggleProxyEnabled(proxyName, true, null, false, null, emptyList())
            onCommitted?.invoke()
            val restoredGroupsSuffix = if (!backup?.autoDisabledGroups.isNullOrEmpty()) {
                " · включены группы: ${backup!!.autoDisabledGroups.joinToString(", ")}"
            } else ""
            unifiedProxyHint = "Прокси $proxyName включён$restoredGroupsSuffix"
            if (backup != null && restorable > 0) {
                pendingRestoreBackup = backup
                restoreBackupRuleCount = restorable
            }
        }
    }

    fun readClipboardText(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        return cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    }

    fun notifyServiceRestartPwdtt() {
        if (CoreState.state.value.running) {
            context.startService(
                Intent(context, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_RESTART_PWDTT)
            )
        }
    }

    fun commitPwdttProfile(
        parsed: ParsedWdttLink,
        rawLink: String,
        proxyNameInput: String,
        hashesOverride: List<String>,
        isFirstStandard: Boolean
    ) {
        val cleanName = if (isFirstStandard) {
            PwdttPrefs.DEFAULT_FIRST_PROXY_NAME
        } else {
            ProxyLinkParser.sanitizeProxyName(proxyNameInput)
        }
        if (cleanName.isEmpty()) {
            unifiedProxyHint = "Укажите имя прокси"
            return
        }
        // Для WDTT отдельная proxy-group НЕ создаётся (прокси используется напрямую под именем WDTT)
        val groupName = ""
        val existingIdx = pwdttProfiles.indexOfFirst { it.proxyName.equals(cleanName, ignoreCase = true) }
        val localPort = if (existingIdx >= 0) {
            pwdttProfiles[existingIdx].localPort
        } else if (isFirstStandard && pwdttProfiles.none { it.localPort == PwdttPrefs.DEFAULT_FIRST_PORT }) {
            PwdttPrefs.DEFAULT_FIRST_PORT
        } else {
            PwdttPrefs.nextAvailablePort(pwdttProfiles)
        }
        val profile = PwdttProfile(
            id = if (existingIdx >= 0) pwdttProfiles[existingIdx].id else UUID.randomUUID().toString(),
            proxyName = cleanName,
            groupName = groupName,
            localPort = localPort,
            peerAddr = parsed.peerAddr,
            password = parsed.password,
            hashes = hashesOverride,
            deviceId = if (existingIdx >= 0) pwdttProfiles[existingIdx].deviceId else UUID.randomUUID().toString(),
            workers = PwdttPrefs.normalizeWorkers(parsed.workers),
            obfsMode = if (existingIdx >= 0) pwdttProfiles[existingIdx].obfsMode else "audio",
            turnTcp = if (existingIdx >= 0) pwdttProfiles[existingIdx].turnTcp else false,
            enabled = true,
            rawLink = rawLink,
            vkTeams = if (existingIdx >= 0) pwdttProfiles[existingIdx].vkTeams else (parsed.vkTeams || hashesOverride.isEmpty()),
            turnSni = if (existingIdx >= 0) pwdttProfiles[existingIdx].turnSni else parsed.turnSni
        )
        val nextList = if (existingIdx >= 0) {
            pwdttProfiles.toMutableList().apply { set(existingIdx, profile) }
        } else {
            pwdttProfiles + profile
        }
        pwdttProfiles = nextList
        PwdttPrefs.saveProfiles(context, nextList)

        val proxyYaml = ProxyLinkParser.buildSocks5ProxyYaml(cleanName, localPort, "127.0.0.1", true)
        onAddProxyAndGroup(cleanName, "", proxyYaml, "WDTT: $cleanName (:$localPort)")
        notifyServiceRestartPwdtt()
        unifiedLinkInput = ""
        unifiedProxyHint = if (state.running) {
            "Добавлен прокси $cleanName (127.0.0.1:$localPort) — перезапустите VPN для применения"
        } else {
            "Добавлен прокси $cleanName (127.0.0.1:$localPort)"
        }
    }

    fun handleUnifiedLinkSubmit(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        if (
            trimmed.startsWith("wdtt://", ignoreCase = true) ||
            trimmed.startsWith("tarvis://", ignoreCase = true) ||
            trimmed.startsWith("qwdtt://", ignoreCase = true)
        ) {
            val parsed = PwdttPrefs.parseWdttLink(trimmed)
            if (parsed == null) {
                unifiedProxyHint = "Неверный формат ссылки. Ожидается wdtt://connect?..., tarvis://connect?..., wdtt://IP:DTLS:WG:PROXY:PASS или qwdtt://config?..."
                return
            }
            val isFirst = pwdttProfiles.isEmpty()
            if (isFirst && (parsed.hashes.isNotEmpty() || parsed.vkTeams)) {
                commitPwdttProfile(
                    parsed = parsed,
                    rawLink = trimmed,
                    proxyNameInput = PwdttPrefs.DEFAULT_FIRST_PROXY_NAME,
                    hashesOverride = parsed.hashes,
                    isFirstStandard = true
                )
            } else {
                pendingWdttLink = parsed to trimmed
                pendingWdttIsFirst = isFirst
                pendingWdttName = if (isFirst) {
                    PwdttPrefs.DEFAULT_FIRST_PROXY_NAME
                } else {
                    ProxyLinkParser.sanitizeProxyName(parsed.suggestedName)
                        .ifEmpty { "WDTT-${pwdttProfiles.size + 1}" }
                }
                pendingWdttHashes = parsed.hashes.joinToString(", ")
            }
            return
        }

        val res = ProxyLinkParser.parseProxyLink(trimmed)
        res.onSuccess { parsed ->
            unifiedProxyHint = ""
            pendingProxyLink = parsed
            pendingProxyName = parsed.suggestedName
        }.onFailure { err ->
            unifiedProxyHint = err.message ?: "Не удалось распознать ссылку"
        }
    }

    // Сводка состояния ByeDPI для заголовка «Прокси и подключения» и общего пинга (полное состояние и тестер вынесены в DashboardByeDpiSection)
    val initialByeDpiSummary = remember { ByeDpiPrefs.load(context) }
    var byeDpiEnabled by remember { mutableStateOf(initialByeDpiSummary.enabled) }
    var byeDpiSni by remember { mutableStateOf(initialByeDpiSummary.selectedSni) }

    // Список стандартных прокси из YAML (исключая ByeDPI и прокси, управляемые через PWDTT-профили)
    val pwdttNamesLower = remember(pwdttProfiles) {
        pwdttProfiles.map { it.proxyName.lowercase() }.toSet()
    }
    val nonPwdttYamlProxies = remember(yamlProxies, pwdttNamesLower) {
        yamlProxies.filterNot { entry ->
            entry.name.equals("ByeDPI", ignoreCase = true) ||
                entry.name.equals("Zapret", ignoreCase = true) ||
                entry.name.equals(TgWsSettings.PROXY_NAME, ignoreCase = true) ||
                entry.name.equals("PWDTT", ignoreCase = true) ||
                entry.name.equals("WDTT", ignoreCase = true) ||
                entry.name.lowercase() in pwdttNamesLower
        }
    }

    var tgWsSettings by remember { mutableStateOf(TgWsPrefs.load(context)) }
    var tgWsCheckingUpdate by remember { mutableStateOf(false) }
    var tgWsUpdateCheck by remember { mutableStateOf<TgWsReleaseCheck?>(null) }

    var showQrScanChoiceDialog by remember { mutableStateOf(false) }
    var qrSharePayload by remember { mutableStateOf<Pair<String, String>?>(null) }

    val qrCameraLauncher = rememberLauncherForActivityResult(
        contract = com.journeyapps.barcodescanner.ScanContract()
    ) { res ->
        val scanned = res.contents?.trim().orEmpty()
        if (scanned.isNotEmpty()) {
            unifiedLinkInput = scanned
            handleUnifiedLinkSubmit(scanned)
        }
    }

    val qrGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        val bmp = context.contentResolver.openInputStream(uri)?.use { inp ->
                            android.graphics.BitmapFactory.decodeStream(inp)
                        } ?: return@runCatching null
                        val w = bmp.width
                        val h = bmp.height
                        val pixels = IntArray(w * h)
                        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                        val source = com.google.zxing.RGBLuminanceSource(w, h, pixels)
                        val binary = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source))
                        val hints = mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)
                        com.google.zxing.MultiFormatReader().decode(binary, hints).text?.trim()
                    }.getOrNull()
                }
                if (!decoded.isNullOrBlank()) {
                    unifiedLinkInput = decoded
                    handleUnifiedLinkSubmit(decoded)
                } else {
                    unifiedProxyHint = "Не удалось распознать QR-код на выбранном изображении"
                }
            }
        }
    }

    fun copyShareLinkToClipboard(label: String, link: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
            ?.setPrimaryClip(ClipData.newPlainText(label, link))
        unifiedProxyHint = "Ссылка скопирована: $label"
    }

    LaunchedEffect(Unit) {
        if (tgWsSettings.enabled && !CoreState.state.value.tgWsRunning) {
            withContext(Dispatchers.IO) {
                TgWsManager(context).startIfActive(tgWsSettings)
            }
        }
    }

    fun applyTgWsSettings(next: TgWsSettings, syncYamlToggle: Boolean = false, note: String = "") {
        tgWsSettings = next
        TgWsPrefs.save(context, next)
        if (syncYamlToggle && yamlProxies.any { it.name.equals(TgWsSettings.PROXY_NAME, ignoreCase = true) }) {
            onToggleProxyEnabled(TgWsSettings.PROXY_NAME, next.enabled, null, false, null, emptyList())
        }
        scope.launch(Dispatchers.IO) {
            TgWsManager(context).startIfActive(next)
        }
        if (CoreState.state.value.running) {
            context.startService(
                Intent(context, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_RESTART_TGWS)
            )
            context.startService(
                Intent(context, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_RELOAD)
            )
        }
        if (note.isNotEmpty()) {
            unifiedProxyHint = note
        }
    }

    fun openTelegramSocksProxy(port: Int) {
        if (!tgWsSettings.enabled) {
            applyTgWsSettings(
                next = tgWsSettings.copy(enabled = true, port = port),
                syncYamlToggle = true,
                note = "TG-WS-Proxy включён на 127.0.0.1:$port"
            )
        }
        val tgUri = Uri.parse("tg://socks?server=127.0.0.1&port=$port")
        val webUri = Uri.parse("https://t.me/socks?server=127.0.0.1&port=$port")
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, tgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        if (!opened) {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.setPrimaryClip(ClipData.newPlainText("tg-ws-proxy", tgUri.toString()))
            unifiedProxyHint = "Ссылка скопирована: $tgUri (откройте её в Telegram)"
        }
    }

    suspend fun measureProxyDelay(proxyName: String): Int {
        val running = CoreState.state.value.running
        val yamlEntry = yamlProxies.firstOrNull { it.name.equals(proxyName, ignoreCase = true) }
        val pwdttEntry = pwdttProfiles.firstOrNull { it.proxyName.equals(proxyName, ignoreCase = true) }
        val isActiveInCore = running && (
            yamlEntry?.enabled == true ||
                pwdttEntry?.enabled == true ||
                proxyName.equals("ByeDPI", ignoreCase = true) ||
                proxyName.equals(TgWsSettings.PROXY_NAME, ignoreCase = true)
            )
        if (isActiveInCore) {
            val viaCore = CoreBridge.testProxyDelay(proxyName)
            if (viaCore > 0) return viaCore
        }
        if (yamlEntry != null && yamlEntry.server.isNotBlank() && yamlEntry.port in 1..65535) {
            return ProxyLinkParser.tcpPingHostPort(yamlEntry.server, yamlEntry.port, 2500)
        }
        if (pwdttEntry != null) {
            val host = pwdttEntry.peerAddr.substringBefore(':').trim()
            val port = pwdttEntry.peerAddr.substringAfter(':', "").toIntOrNull() ?: 443
            if (host.isNotBlank() && port in 1..65535) {
                return ProxyLinkParser.tcpPingHostPort(host, port, 2500)
            }
        }
        return -1
    }

    fun pingSingleProxy(proxyName: String) {
        if (proxyName in pingingProxies) return
        scope.launch {
            pingingProxies = pingingProxies + proxyName
            val ms = withContext(Dispatchers.IO) { measureProxyDelay(proxyName) }
            proxyDelays = proxyDelays + (proxyName to ms)
            pingingProxies = pingingProxies - proxyName
        }
    }

    fun pingAllActiveProxies() {
        if (pingingAll) return
        val running = CoreState.state.value.running
        val targets = buildList {
            if (running && byeDpiEnabled) add("ByeDPI")
            if (running && tgWsSettings.enabled) add(TgWsSettings.PROXY_NAME)
            pwdttProfiles.forEach { add(it.proxyName) }
            nonPwdttYamlProxies.forEach { add(it.name) }
        }.distinct()
        if (targets.isEmpty()) {
            unifiedProxyHint = "Нет прокси для замера"
            return
        }
        scope.launch {
            pingingAll = true
            pingingProxies = pingingProxies + targets
            unifiedProxyHint = "Замер пинга (${targets.size} узлов)..."
            val results = withContext(Dispatchers.IO) {
                coroutineScope {
                    targets.chunked(6).flatMap { batch ->
                        batch.map { name ->
                            async { name to measureProxyDelay(name) }
                        }.awaitAll()
                    }
                }
            }
            val nextMap = proxyDelays.toMutableMap()
            var okCnt = 0
            results.forEach { (name, ms) ->
                nextMap[name] = ms
                if (ms > 0) okCnt++
            }
            proxyDelays = nextMap
            pingingProxies = pingingProxies - targets.toSet()
            pingingAll = false
            unifiedProxyHint = "Пинг завершён: ответили $okCnt/${targets.size}"
        }
    }

    // В Минимальном режиме скрываем закомментированные шаблонные демо-прокси, чтобы строка «Дополнительные подключения» начиналась пустой
    val minimalExtraProxies = remember(nonPwdttYamlProxies) {
        nonPwdttYamlProxies.filterNot { p ->
            val srv = p.server.trim().lowercase()
            !p.enabled && (
                srv.startsWith("198.51.100.") ||
                    srv.endsWith(".example.com") ||
                    srv == "example.com" ||
                    srv.isEmpty()
                )
        }
    }

    val serverOptions = remember(detailedProxyGroups, minimalExtraProxies, pwdttProfiles, byeDpiEnabled) {
        val list = LinkedHashMap<String, String>()
        detailedProxyGroups.filter { it.enabled }.forEach { grp ->
            list.putIfAbsent(grp.name, "группа")
        }
        minimalExtraProxies.filter { it.enabled }.forEach { p ->
            list.putIfAbsent(p.name, p.type.uppercase(Locale.US))
        }
        if (byeDpiEnabled) {
            list.putIfAbsent("ByeDPI", "DPI-обход")
        }
        pwdttProfiles.filter { it.enabled }.forEach { pw ->
            list.putIfAbsent(pw.proxyName, "WDTT")
        }
        list.putIfAbsent("DIRECT", "напрямую")
        list.entries.map { it.key to it.value }
    }
    val liveSelectGroups = remember(liveProxies.groups) {
        liveProxies.groups.filter {
            it.type.equals("Selector", ignoreCase = true) && it.all.size > 1
        }.take(6)
    }

    val totalProxyItems = nonPwdttYamlProxies.size + pwdttProfiles.size
    val enabledProxyItems = nonPwdttYamlProxies.count { it.enabled } + pwdttProfiles.count { it.enabled }
    val liveGroupsByName = remember(liveProxies.groups) {
        liveProxies.groups.associateBy { it.name }
    }
    val activeProxyGroupPreview = remember(detailedProxyGroups, liveGroupsByName) {
        detailedProxyGroups.filter { it.enabled }.map { grp ->
            val nowNode = liveGroupsByName[grp.name]?.now?.takeIf { it.isNotBlank() }
            if (nowNode != null) "${grp.name}→$nowNode" else grp.name
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Быстрая кнопка обновления на Главной (появляется только при наличии новой версии)
        DashboardQuickUpdateBanner(
            palette = palette,
            updateInfo = updateInfo,
            downloadingUpdate = downloadingUpdate,
            downloadProgress = downloadProgress,
            downloadProgressText = downloadProgressText,
            downloadedApk = downloadedApk,
            onDownloadOrInstallUpdate = onDownloadOrInstallUpdate,
            onOpenSettingsUpdate = onOpenSettingsUpdate
        )

        // Единая Hero-карточка подключения + режим маршрутизации + выбор сервера / групп + сворачиваемые «Расширенные»
        val activeGlobalGroup = state.globalProxyGroup.takeIf { chosen ->
            chosen.isNotBlank() && proxyGroupEntries.any { it.enabled && it.name == chosen }
        } ?: proxyGroupEntries.firstOrNull { it.enabled }?.name.orEmpty()

        DashboardVpnRoutingCard(
            state = state,
            palette = palette,
            downSpeed = downSpeed,
            upSpeed = upSpeed,
            activeGlobalGroup = activeGlobalGroup,
            serverOptions = serverOptions,
            proxyDelays = proxyDelays,
            pingingAll = pingingAll,
            liveSelectGroups = liveSelectGroups,
            proxyGroupEntries = proxyGroupEntries,
            detailedProxyGroups = detailedProxyGroups,
            yamlProxies = yamlProxies,
            rulesYaml = rulesYaml,
            deviceApps = deviceApps,
            onRequestLoadDeviceApps = onRequestLoadDeviceApps,
            activeNonDirectAppCount = activeNonDirectAppCount,
            globalListExpanded = globalListExpanded,
            showGlobalChainPicker = showGlobalChainPicker,
            onGlobalListExpandedChange = { next ->
                globalListExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_GLOBAL_LIST_EXPANDED, next)
            },
            onShowGlobalChainPickerChange = { showGlobalChainPicker = it },
            onShowGlobalAppsTooltip = { showGlobalAppsTooltip = true },
            onToggleVpn = onToggleVpn,
            onRestartVpn = onRestartVpn,
            onFlushDnsAndFakeIp = onFlushDnsAndFakeIp,
            onRollbackHotChanges = onRollbackHotChanges,
            onAcceptHotChanges = onAcceptHotChanges,
            onDismissHotChanges = onDismissHotChanges,
            onSelectRoutingMode = onSelectRoutingMode,
            onSelectServerTarget = onSelectServerTarget,
            onPingAll = { pingAllActiveProxies() },
            onSelectLiveGroupNode = { grpName, nodeName ->
                scope.launch {
                    val err = withContext(Dispatchers.IO) { CoreBridge.selectProxy(grpName, nodeName) }
                    if (err.isBlank()) {
                        CoreState.appendLog("INFO", "Proxy", "Группа $grpName → $nodeName (без перезапуска)")
                        refreshLiveProxies()
                    } else {
                        unifiedProxyHint = "Ошибка выбора $grpName: $err"
                    }
                }
            },
            onOpenAddProxy = { onActiveModuleModalChange("ADD_PROXY") },
            onOpenProxiesManager = {
                val next = !proxiesHomeExpanded
                proxiesHomeExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_HOME_EXPANDED, next)
            },
            onSelectGlobalProxyGroup = onSelectGlobalProxyGroup,
            onSetGlobalProxyChain = onSetGlobalProxyChain,
            onToggleGlobalSelectedAppsOnly = onToggleGlobalSelectedAppsOnly,
            onRequestToggleProxyGroup = { gName, checked -> requestToggleProxyGroup(gName, checked) },
            onMutateRulesYaml = onMutateRulesYaml
        )

        // Компактная строка чипов основных модулей (ByeDPI, TG-WS) — WDTT-Plus находится внутри «Прокси и подключения»
        val byeTesting = ByeDpiLiveTesterState.isBusy || state.byeDpiSmartAutoRunning
        val byeDotColor = when {
            byeTesting -> palette.warning
            byeDpiEnabled -> palette.success
            else -> palette.textMuted
        }
        val byeSubtitle = when {
            byeTesting -> "Тест…"
            byeDpiEnabled -> proxyDelays["ByeDPI"]?.takeIf { it > 0 }?.let { "${it} ms" }
                ?: byeDpiSni.ifBlank { "Активен" }
            else -> "Выкл"
        }
        val tgDotColor = if (tgWsSettings.enabled) palette.success else palette.textMuted
        val tgSubtitle = if (tgWsSettings.enabled) ":${tgWsSettings.port}" else "Выкл"

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                Triple("BYEDPI", "ByeDPI", Pair(byeDotColor, byeSubtitle)),
                Triple("TG_WS", "TG-WS", Pair(tgDotColor, tgSubtitle))
            ).forEach { (key, title, meta) ->
                val (dotColor, sub) = meta
                val isActiveChip = dotColor != palette.textMuted
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isActiveChip) dotColor.copy(alpha = 0.09f) else palette.surface)
                        .border(
                            1.dp,
                            if (isActiveChip) dotColor.copy(alpha = 0.55f) else palette.border,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onActiveModuleModalChange(key) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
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
                                .background(dotColor)
                        )
                        Text(
                            text = title,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = sub,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (isActiveChip) dotColor else palette.textMuted,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Раскрываемая inline-карточка «Прокси и подключения» с вкладками: Прокси | WDTT-Plus | Группы
        DashboardInlineProxiesCard(
            state = state,
            palette = palette,
            expanded = proxiesHomeExpanded,
            proxiesBlockExpanded = proxiesBlockExpanded,
            proxiesStandaloneExpanded = proxiesStandaloneExpanded,
            proxiesGroupsExpanded = proxiesGroupsExpanded,
            enabledProxyItems = enabledProxyItems,
            totalProxyItems = totalProxyItems,
            activeProxyGroupPreview = activeProxyGroupPreview,
            detailedProxyGroups = detailedProxyGroups,
            nonPwdttYamlProxies = nonPwdttYamlProxies,
            pwdttProfiles = pwdttProfiles,
            liveProxies = liveProxies,
            liveGroupsByName = liveGroupsByName,
            liveGroupsExpanded = liveGroupsExpanded,
            proxyDelays = proxyDelays,
            pingingAll = pingingAll,
            pingingProxies = pingingProxies,
            rulesYaml = rulesYaml,
            expandedRulesGroupName = expandedRulesGroupName,
            unifiedLinkInput = unifiedLinkInput,
            onToggleCardExpanded = {
                val next = !proxiesHomeExpanded
                proxiesHomeExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_HOME_EXPANDED, next)
            },
            onToggleAddFormExpanded = {
                val next = !proxiesBlockExpanded
                proxiesBlockExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_BLOCK_EXPANDED, next)
            },
            onToggleStandaloneExpanded = { next ->
                proxiesStandaloneExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_STANDALONE_EXPANDED, next)
            },
            onToggleGroupsExpanded = { next ->
                proxiesGroupsExpanded = next
                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_GROUPS_EXPANDED, next)
            },
            onToggleLiveGroupsExpanded = onToggleLiveGroupsExpanded,
            onPingAll = { pingAllActiveProxies() },
            onPingProxy = { pingSingleProxy(it) },
            onLinkInputChange = { unifiedLinkInput = it },
            onPasteFromClipboard = {
                val clip = readClipboardText()
                if (clip.isNotEmpty()) {
                    unifiedLinkInput = clip
                    unifiedProxyHint = ""
                } else {
                    unifiedProxyHint = "Буфер обмена пуст"
                }
            },
            onScanQr = { showQrScanChoiceDialog = true },
            onSubmitLink = { handleUnifiedLinkSubmit(unifiedLinkInput) },
            onSubmitDirectLink = { rawLink ->
                val link = rawLink.trim().ifEmpty { readClipboardText().trim() }
                if (link.isNotEmpty()) {
                    handleUnifiedLinkSubmit(link)
                } else {
                    unifiedProxyHint = "Буфер обмена пуст"
                }
            },
            onAddManualProxy = {
                proxyEditorOldName = null
                proxyEditorQuickName = "MyProxy"
                proxyEditorQuickType = "socks5"
                proxyEditorQuickServer = "127.0.0.1"
                proxyEditorQuickPort = "1080"
                proxyEditorYaml = ProxyLinkParser.buildManualProxyYaml("MyProxy", "socks5", "127.0.0.1", 1080)
                proxyEditorEnabled = true
                proxyEditorAutoGroup = true
                showProxyEditorModal = true
            },
            onOpenGroupsManager = { showGroupsManagerModal = true },
            onSelectLiveNode = { grpName, nodeName ->
                scope.launch {
                    val err = withContext(Dispatchers.IO) { CoreBridge.selectProxy(grpName, nodeName) }
                    if (err.isBlank()) {
                        CoreState.appendLog("INFO", "Proxy", "Группа $grpName → $nodeName (без перезапуска)")
                        refreshLiveProxies()
                    } else {
                        unifiedProxyHint = "Ошибка выбора $grpName: $err"
                    }
                }
            },
            onRefreshLiveProxies = { refreshLiveProxies() },
            onExpandedRulesGroupChange = { expandedRulesGroupName = it },
            onCreateGroup = { openNewGroupEditorForProxy("") },
            onEditGroup = { grp -> openGroupEditorFor(grp) },
            onToggleGroup = { gName, checked -> requestToggleProxyGroup(gName, checked) },
            onCopyProxyLink = { entry ->
                copyShareLinkToClipboard(entry.name, ProxyLinkParser.buildShareUri(entry))
            },
            onShowProxyQr = { entry ->
                qrSharePayload = entry.name to ProxyLinkParser.buildShareUri(entry)
            },
            onEditProxy = { entry ->
                proxyEditorOldName = entry.name
                proxyEditorQuickName = entry.name
                proxyEditorQuickType = entry.type
                proxyEditorQuickServer = entry.server
                proxyEditorQuickPort = if (entry.port > 0) entry.port.toString() else ""
                proxyEditorYaml = entry.uncommentedBlock
                proxyEditorEnabled = entry.enabled
                proxyEditorAutoGroup = false
                showProxyEditorModal = true
            },
            onDeleteProxy = { entry ->
                onDeleteProxyAndGroup(
                    entry.name,
                    "Proxy-${entry.name}",
                    "Удалён прокси: ${entry.name}"
                )
                unifiedProxyHint = "Прокси ${entry.name} удалён из конфига"
            },
            onToggleProxy = { entry, checked ->
                requestToggleProxy(entry.name, checked)
            },
            onEditPwdtt = { profile ->
                editingPwdttProfile = profile
                editPwdttLink = profile.rawLink.ifBlank { PwdttPrefs.buildShareLink(profile) }
                editPwdttDeviceId = profile.deviceId
                editPwdttPort = profile.localPort.toString()
                editPwdttHashes = profile.hashes.joinToString(", ")
                editPwdttObfs = profile.obfsMode
                editPwdttTurnTcp = profile.turnTcp
                editPwdttWorkers = profile.workers.toString()
                editPwdttVkTeams = profile.vkTeams
                editPwdttTurnSni = profile.turnSni
            },
            onTogglePwdtt = { profile, checked ->
                requestToggleProxy(profile.proxyName, checked) {
                    val updated = pwdttProfiles.map {
                        if (it.id == profile.id) it.copy(enabled = checked) else it
                    }
                    pwdttProfiles = updated
                    PwdttPrefs.saveProfiles(context, updated)
                    notifyServiceRestartPwdtt()
                }
            },
            onHint = { unifiedProxyHint = it },
            onMutateRulesYaml = onMutateRulesYaml
        )

        if (unifiedProxyHint.isNotEmpty()) {
            Text(
                text = unifiedProxyHint,
                fontSize = 11.sp,
                color = palette.primarySoftText,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
    }

    // Полные модальные окна модулей и добавления прокси
    when (activeModuleModal) {
        "ADD_PROXY" -> {
            CompactModalDialog(
                title = "Добавить прокси / сервер",
                palette = palette,
                fillHeightFraction = 0.78f,
                onDismiss = { onActiveModuleModalChange(null) },
                footer = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            onActiveModuleModalChange(null)
                            proxiesHomeExpanded = true
                            UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_HOME_EXPANDED, true)
                        }) {
                            Text("Список прокси")
                        }
                        TextButton(onClick = { onActiveModuleModalChange(null) }) { Text("Закрыть") }
                    }
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DashboardAddProxyPanel(
                        palette = palette,
                        unifiedLinkInput = unifiedLinkInput,
                        groupsCount = detailedProxyGroups.size,
                        onLinkInputChange = { unifiedLinkInput = it },
                        onPasteFromClipboard = {
                            val clip = readClipboardText()
                            if (clip.isNotEmpty()) {
                                unifiedLinkInput = clip
                                unifiedProxyHint = ""
                            } else {
                                unifiedProxyHint = "Буфер обмена пуст"
                            }
                        },
                        onScanQr = { showQrScanChoiceDialog = true },
                        onSubmitLink = { handleUnifiedLinkSubmit(unifiedLinkInput) },
                        onAddManualProxy = {
                            proxyEditorOldName = null
                            proxyEditorQuickName = "MyProxy"
                            proxyEditorQuickType = "socks5"
                            proxyEditorQuickServer = "127.0.0.1"
                            proxyEditorQuickPort = "1080"
                            proxyEditorYaml = ProxyLinkParser.buildManualProxyYaml("MyProxy", "socks5", "127.0.0.1", 1080)
                            proxyEditorEnabled = true
                            proxyEditorAutoGroup = true
                            showProxyEditorModal = true
                        },
                        onOpenGroupsManager = { showGroupsManagerModal = true }
                    )
                    if (unifiedProxyHint.isNotEmpty()) {
                        Text(unifiedProxyHint, fontSize = 11.sp, color = palette.primarySoftText)
                    }
                }
            }
        }
        "BYEDPI" -> {
                CompactModalDialog(
                    title = "ByeDPI · Обход DPI и тестер",
                    palette = palette,
                    fillHeightFraction = 0.88f,
                    onDismiss = { onActiveModuleModalChange(null) },
                    footer = {
                        TextButton(onClick = { onActiveModuleModalChange(null) }) { Text("Закрыть") }
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DashboardByeDpiSection(
                            state = state,
                            palette = palette,
                            byeDpiDelayMs = proxyDelays["ByeDPI"],
                            isPingingByeDpi = "ByeDPI" in pingingProxies,
                            detailedProxyGroups = detailedProxyGroups,
                            rulesYaml = rulesYaml,
                            onByeDpiSummaryChange = { enabled, sni ->
                                byeDpiEnabled = enabled
                                byeDpiSni = sni
                            },
                            onPingByeDpi = { pingSingleProxy("ByeDPI") },
                            onToggleGroup = { gName, en -> requestToggleProxyGroup(gName, en) },
                            onEditGroup = { grp -> openGroupEditorFor(grp) },
                            onCreateGroupForByeDpi = { openNewGroupEditorForProxy("ByeDPI") },
                            onMutateRulesYaml = onMutateRulesYaml,
                            forceExpanded = true
                        )
                    }
                }
            }
            "TG_WS" -> {
                CompactModalDialog(
                    title = "TG-WS-Proxy · Telegram MTProto",
                    palette = palette,
                    fillHeightFraction = 0.82f,
                    onDismiss = { onActiveModuleModalChange(null) },
                    footer = {
                        TextButton(onClick = { onActiveModuleModalChange(null) }) { Text("Закрыть") }
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DashboardTgWsRow(
                            settings = tgWsSettings,
                            coreState = state,
                            palette = palette,
                            expanded = true,
                            delayMs = proxyDelays[TgWsSettings.PROXY_NAME],
                            isTestingDelay = TgWsSettings.PROXY_NAME in pingingProxies,
                            checkingUpdate = tgWsCheckingUpdate,
                            updateCheck = tgWsUpdateCheck,
                            detailedProxyGroups = detailedProxyGroups,
                            rulesYaml = rulesYaml,
                            onToggleExpanded = { },
                            onToggleEnabled = { checked ->
                                applyTgWsSettings(
                                    next = tgWsSettings.copy(enabled = checked),
                                    syncYamlToggle = true,
                                    note = if (checked) {
                                        "TG-WS-Proxy v${TgWsSettings.RECOMMENDED_VERSION} включён (127.0.0.1:${tgWsSettings.port})"
                                    } else {
                                        "TG-WS-Proxy выключен (ресурсы освобождены)"
                                    }
                                )
                            },
                            onSaveSettings = { updated ->
                                applyTgWsSettings(
                                    next = updated,
                                    syncYamlToggle = false,
                                    note = "Настройки TG-WS-Proxy сохранены (127.0.0.1:${updated.port})"
                                )
                            },
                            onOpenInTelegram = { openTelegramSocksProxy(tgWsSettings.port) },
                            onCopyTelegramLink = {
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                                    ?.setPrimaryClip(ClipData.newPlainText("tg-ws-proxy", tgWsSettings.tgSocksLink))
                                unifiedProxyHint = "Ссылка скопирована: ${tgWsSettings.tgSocksLink}"
                            },
                            onPing = { pingSingleProxy(TgWsSettings.PROXY_NAME) },
                            onCheckUpdates = {
                                if (!tgWsCheckingUpdate) {
                                    scope.launch {
                                        tgWsCheckingUpdate = true
                                        val res = withContext(Dispatchers.IO) { TgWsManager.checkLatestRelease() }
                                        tgWsUpdateCheck = res
                                        tgWsCheckingUpdate = false
                                    }
                                }
                            },
                            onMutateRulesYaml = onMutateRulesYaml
                        )
                    }
                }
            }
            "WDTT", "PWDTT" -> {
                CompactModalDialog(
                    title = "WDTT · VK Teams / TURN",
                    palette = palette,
                    fillHeightFraction = 0.80f,
                    onDismiss = { onActiveModuleModalChange(null) },
                    footer = {
                        TextButton(onClick = { onActiveModuleModalChange(null) }) { Text("Закрыть") }
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (pwdttProfiles.isEmpty()) {
                            Text(
                                text = "Профили WDTT (TARVIS) ещё не добавлены. Нажмите верхнюю кнопку «+ Доб.» в блоке прокси и вставьте ссылку wdtt:// или tarvis:// (или отсканируйте QR).",
                                fontSize = 11.5.sp,
                                color = palette.textSecondary
                            )
                        } else {
                            pwdttProfiles.forEach { profile ->
                                val rulesCount = remember(rulesYaml, profile.proxyName) {
                                    ProxyLinkParser.extractRulesForConnection(rulesYaml, profile.proxyName, emptyList()).size
                                }
                                DashboardPwdttProfileRow(
                                    profile = profile,
                                    palette = palette,
                                    proxiesBlockExpanded = true,
                                    rulesCount = rulesCount,
                                    delayMs = proxyDelays[profile.proxyName],
                                    isTestingDelay = profile.proxyName in pingingProxies,
                                    onPing = { pingSingleProxy(profile.proxyName) },
                                    onCopyLink = {
                                        copyShareLinkToClipboard(profile.proxyName, PwdttPrefs.buildShareLink(profile))
                                    },
                                    onShowQr = {
                                        qrSharePayload = profile.proxyName to PwdttPrefs.buildShareLink(profile)
                                    },
                                    onEdit = {
                                        editingPwdttProfile = profile
                                        editPwdttLink = profile.rawLink.ifBlank { PwdttPrefs.buildShareLink(profile) }
                                        editPwdttDeviceId = profile.deviceId
                                        editPwdttPort = profile.localPort.toString()
                                        editPwdttHashes = profile.hashes.joinToString(", ")
                                        editPwdttObfs = profile.obfsMode
                                        editPwdttTurnTcp = profile.turnTcp
                                        editPwdttWorkers = profile.workers.toString()
                                        editPwdttVkTeams = profile.vkTeams
                                        editPwdttTurnSni = profile.turnSni
                                    },
                                    onDelete = {
                                        val updated = pwdttProfiles.filterNot { it.id == profile.id }
                                        pwdttProfiles = updated
                                        PwdttPrefs.saveProfiles(context, updated)
                                        notifyServiceRestartPwdtt()
                                        onDeleteProxyAndGroup(
                                            profile.proxyName,
                                            "",
                                            "Удалён WDTT: ${profile.proxyName}"
                                        )
                                        unifiedProxyHint = "Профиль ${profile.proxyName} удалён"
                                    },
                                    onToggleEnabled = { checked ->
                                        requestToggleProxy(profile.proxyName, checked) {
                                            val updated = pwdttProfiles.map {
                                                if (it.id == profile.id) it.copy(enabled = checked) else it
                                            }
                                            pwdttProfiles = updated
                                            PwdttPrefs.saveProfiles(context, updated)
                                            notifyServiceRestartPwdtt()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

    if (showQrScanChoiceDialog) {
        CompactModalDialog(
            title = "Сканировать QR-код прокси",
            palette = palette,
            onDismiss = { showQrScanChoiceDialog = false },
            footer = {
                TextButton(onClick = { showQrScanChoiceDialog = false }) { Text("Отмена") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Поддерживаются QR-коды Mihomo (vless://, vmess://, hy2://, trojan://, ss://, tuic://, wg://, awg://, socks5://) и WDTT (wdtt://, tarvis://, qwdtt://).",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Button(
                    onClick = {
                        showQrScanChoiceDialog = false
                        val opts = com.journeyapps.barcodescanner.ScanOptions().apply {
                            setDesiredBarcodeFormats(com.journeyapps.barcodescanner.ScanOptions.QR_CODE)
                            setPrompt("Наведите камеру на QR-код прокси (Mihomo / WDTT)")
                            setBeepEnabled(false)
                            setOrientationLocked(false)
                        }
                        qrCameraLauncher.launch(opts)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Text("📷 Сканировать камерой", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                OutlinedButton(
                    onClick = {
                        showQrScanChoiceDialog = false
                        qrGalleryLauncher.launch("image/*")
                    },
                    modifier = Modifier.fillMaxWidth().height(38.dp)
                ) {
                    Text("🖼 Выбрать изображение из галереи", fontSize = 12.sp, color = palette.textPrimary)
                }
            }
        }
    }

    qrSharePayload?.let { (shareTitle, shareLink) ->
        AndroidShareProxyQrDialog(
            title = shareTitle,
            shareLink = shareLink,
            palette = palette,
            onCopy = { copyShareLinkToClipboard(shareTitle, shareLink) },
            onDismiss = { qrSharePayload = null }
        )
    }

    val wdttDialogState = pendingWdttLink
    if (wdttDialogState != null) {
        DashboardPendingWdttModal(
            palette = palette,
            parsedWdtt = wdttDialogState.first,
            rawWdtt = wdttDialogState.second,
            pendingWdttIsFirst = pendingWdttIsFirst,
            pendingWdttName = pendingWdttName,
            pendingWdttHashes = pendingWdttHashes,
            pwdttProfiles = pwdttProfiles,
            onNameChange = { pendingWdttName = it },
            onHashesChange = { pendingWdttHashes = it },
            onDismiss = { pendingWdttLink = null },
            onConfirm = { previewName, parsedHashesList ->
                pendingWdttLink = null
                commitPwdttProfile(
                    parsed = wdttDialogState.first,
                    rawLink = wdttDialogState.second,
                    proxyNameInput = previewName,
                    hashesOverride = parsedHashesList,
                    isFirstStandard = pendingWdttIsFirst
                )
            }
        )
    }

    val editingProfile = editingPwdttProfile
    if (editingProfile != null) {
        val clipboardMgr = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }
        DashboardEditPwdttModal(
            context = context,
            palette = palette,
            editingProfile = editingProfile,
            editPwdttLink = editPwdttLink,
            editPwdttDeviceId = editPwdttDeviceId,
            editPwdttPort = editPwdttPort,
            editPwdttHashes = editPwdttHashes,
            editPwdttObfs = editPwdttObfs,
            editPwdttTurnTcp = editPwdttTurnTcp,
            editPwdttWorkers = editPwdttWorkers,
            editPwdttVkTeams = editPwdttVkTeams,
            editPwdttTurnSni = editPwdttTurnSni,
            delayMs = proxyDelays[editingProfile.proxyName],
            isTestingDelay = editingProfile.proxyName in pingingProxies,
            detailedProxyGroups = detailedProxyGroups,
            rulesYaml = rulesYaml,
            onLinkChange = { editPwdttLink = it },
            onDeviceIdChange = { editPwdttDeviceId = it },
            onPortChange = { editPwdttPort = it },
            onHashesChange = { editPwdttHashes = it },
            onObfsChange = { editPwdttObfs = it },
            onTurnTcpChange = { editPwdttTurnTcp = it },
            onWorkersChange = { editPwdttWorkers = it },
            onVkTeamsChange = { editPwdttVkTeams = it },
            onTurnSniChange = { editPwdttTurnSni = it },
            onPing = { pingSingleProxy(editingProfile.proxyName) },
            onCopyLink = {
                val lnk = editPwdttLink.trim().ifBlank { PwdttPrefs.buildShareLink(editingProfile) }
                copyShareLinkToClipboard(editingProfile.proxyName, lnk)
            },
            onCopyDeviceId = {
                val dId = editPwdttDeviceId.trim()
                if (dId.isNotEmpty()) {
                    clipboardMgr?.setPrimaryClip(ClipData.newPlainText("device_id", dId))
                    unifiedProxyHint = "device_id скопирован"
                }
            },
            onShowQr = {
                val lnk = editPwdttLink.trim().ifBlank { PwdttPrefs.buildShareLink(editingProfile) }
                qrSharePayload = editingProfile.proxyName to lnk
            },
            onRestoreWorkingPair = {
                if (editingProfile.lastWorkingLink.isNotBlank() && editingProfile.lastWorkingDeviceId.isNotBlank()) {
                    editPwdttLink = editingProfile.lastWorkingLink
                    editPwdttDeviceId = editingProfile.lastWorkingDeviceId
                    val parsedBack = PwdttPrefs.parseWdttLink(editingProfile.lastWorkingLink)
                    val updated = pwdttProfiles.map { p ->
                        if (p.id == editingProfile.id) {
                            p.copy(
                                rawLink = editingProfile.lastWorkingLink,
                                peerAddr = parsedBack?.peerAddr?.ifBlank { p.peerAddr } ?: p.peerAddr,
                                password = parsedBack?.password?.ifBlank { p.password } ?: p.password,
                                hashes = parsedBack?.hashes?.ifEmpty { p.hashes } ?: p.hashes,
                                deviceId = editingProfile.lastWorkingDeviceId,
                                enabled = true
                            )
                        } else p
                    }
                    pwdttProfiles = updated
                    PwdttPrefs.saveProfiles(context, updated)
                    notifyServiceRestartPwdtt()
                    editingPwdttProfile = updated.firstOrNull { it.id == editingProfile.id }
                    unifiedProxyHint = "Восстановлена рабочая пара ${editingProfile.proxyName}"
                }
            },
            onDelete = {
                val updated = pwdttProfiles.filterNot { it.id == editingProfile.id }
                pwdttProfiles = updated
                PwdttPrefs.saveProfiles(context, updated)
                notifyServiceRestartPwdtt()
                onDeleteProxyAndGroup(
                    editingProfile.proxyName,
                    editingProfile.groupName,
                    "Удалён WDTT-Plus: ${editingProfile.proxyName}"
                )
                editingPwdttProfile = null
                unifiedProxyHint = "Профиль ${editingProfile.proxyName} удалён"
            },
            onToggleGroup = { gName, en -> requestToggleProxyGroup(gName, en) },
            onEditGroup = { grp -> openGroupEditorFor(grp) },
            onCreateGroup = { openNewGroupEditorForProxy(editingProfile.proxyName) },
            onMutateRulesYaml = onMutateRulesYaml,
            onDismiss = { editingPwdttProfile = null },
            onSave = { nextHashes, workersNum, nextPort, cleanLink, cleanDeviceId ->
                val parsedLink = PwdttPrefs.parseWdttLink(cleanLink)
                val updated = pwdttProfiles.map { p ->
                    if (p.id == editingProfile.id) {
                        p.copy(
                            rawLink = cleanLink.ifBlank { p.rawLink },
                            peerAddr = parsedLink?.peerAddr?.ifBlank { p.peerAddr } ?: p.peerAddr,
                            password = parsedLink?.password?.ifBlank { p.password } ?: p.password,
                            deviceId = cleanDeviceId.ifBlank { p.deviceId },
                            localPort = nextPort,
                            hashes = nextHashes.ifEmpty { parsedLink?.hashes ?: p.hashes },
                            obfsMode = editPwdttObfs,
                            turnTcp = editPwdttTurnTcp,
                            workers = PwdttPrefs.normalizeWorkers(workersNum),
                            vkTeams = editPwdttVkTeams,
                            turnSni = editPwdttTurnSni.trim().ifBlank { parsedLink?.turnSni.orEmpty() }
                        )
                    } else p
                }
                pwdttProfiles = updated
                PwdttPrefs.saveProfiles(context, updated)
                notifyServiceRestartPwdtt()
                editingPwdttProfile = null
                unifiedProxyHint = "Параметры ${editingProfile.proxyName} обновлены"
            }
        )
    }

    val parsedProxy = pendingProxyLink
    if (parsedProxy != null) {
        val cleanName = ProxyLinkParser.sanitizeProxyName(pendingProxyName)
        val autoGroup = if (cleanName.isNotEmpty()) "Proxy-$cleanName" else "Proxy-..."
        CompactModalDialog(
            title = "Добавить ${parsedProxy.protocolLabel}",
            palette = palette,
            onDismiss = { pendingProxyLink = null },
            footer = {
                TextButton(onClick = { pendingProxyLink = null }) { Text("Отмена") }
                Button(
                    enabled = cleanName.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        val yamlBlock = parsedProxy.buildYamlForName(cleanName)
                        onAddProxyAndGroup(
                            cleanName,
                            autoGroup,
                            yamlBlock,
                            "Прокси ${parsedProxy.protocolLabel}: $cleanName"
                        )
                        pendingProxyLink = null
                        unifiedLinkInput = ""
                        unifiedProxyHint = if (state.running) {
                            "Добавлен $cleanName → $autoGroup (перезапустите VPN для применения)"
                        } else {
                            "Добавлен $cleanName → $autoGroup"
                        }
                    }
                ) {
                    Text("Добавить", color = Color.White)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Сервер: ${parsedProxy.serverSummary}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary
                )
                OutlinedTextField(
                    value = pendingProxyName,
                    onValueChange = { pendingProxyName = it },
                    singleLine = true,
                    label = { Text("Имя прокси", fontSize = 12.sp) },
                    placeholder = { Text("Например: WG-NekoBox", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Прокси-группа: $autoGroup",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    color = palette.primary
                )
            }
        }
    }

    if (showGlobalAppsTooltip) {
        CompactModalDialog(
            title = "Только выбранные приложения",
            palette = palette,
            onDismiss = { showGlobalAppsTooltip = false },
            footer = {
                TextButton(onClick = { showGlobalAppsTooltip = false }) { Text("Понятно") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "В режиме Global с этой галочкой через выбранную прокси-группу идут только те приложения, для которых в конфиге есть активное (незакомментированное) правило PROCESS-NAME с любой группой кроме DIRECT и REJECT.",
                    fontSize = 12.sp,
                    color = palette.textPrimary
                )
                Text(
                    "Неважно, какая именно прокси-группа прописана для приложения в конфиге — все такие приложения временно направляются через выбранную Global-группу, а остальные приложения и системный трафик идут напрямую (DIRECT).",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Text(
                    "Ваш исходный config.yaml на диске при этом не изменяется.",
                    fontSize = 11.sp,
                    color = palette.primary
                )
            }
        }
    }

    if (showProxyEditorModal) {
        val currentEditorEntry = remember(yamlProxies, proxyEditorOldName) {
            proxyEditorOldName?.let { target -> yamlProxies.firstOrNull { it.name.equals(target, ignoreCase = true) } }
        }
        DashboardProxyEditorModal(
            palette = palette,
            proxyEditorOldName = proxyEditorOldName,
            proxyEditorYaml = proxyEditorYaml,
            proxyEditorEnabled = proxyEditorEnabled,
            proxyEditorAutoGroup = proxyEditorAutoGroup,
            proxyEditorQuickName = proxyEditorQuickName,
            proxyEditorQuickType = proxyEditorQuickType,
            proxyEditorQuickServer = proxyEditorQuickServer,
            proxyEditorQuickPort = proxyEditorQuickPort,
            delayMs = proxyEditorOldName?.let { proxyDelays[it] },
            isTestingDelay = proxyEditorOldName != null && proxyEditorOldName in pingingProxies,
            detailedProxyGroups = detailedProxyGroups,
            rulesYaml = rulesYaml,
            onYamlChange = { proxyEditorYaml = it },
            onEnabledChange = { proxyEditorEnabled = it },
            onAutoGroupChange = { proxyEditorAutoGroup = it },
            onQuickFieldsChange = { qName, qType, qServer, qPort, builtYaml ->
                proxyEditorQuickName = qName
                proxyEditorQuickType = qType
                proxyEditorQuickServer = qServer
                proxyEditorQuickPort = qPort
                proxyEditorYaml = builtYaml
            },
            onPingProxy = { pName -> pingSingleProxy(pName) },
            onCopyLink = {
                if (currentEditorEntry != null) {
                    copyShareLinkToClipboard(currentEditorEntry.name, ProxyLinkParser.buildShareUri(currentEditorEntry))
                }
            },
            onShowQr = {
                if (currentEditorEntry != null) {
                    qrSharePayload = currentEditorEntry.name to ProxyLinkParser.buildShareUri(currentEditorEntry)
                }
            },
            onToggleGroup = { gName, en -> requestToggleProxyGroup(gName, en) },
            onEditGroup = { grp -> openGroupEditorFor(grp) },
            onCreateGroup = { pName -> openNewGroupEditorForProxy(pName) },
            onMutateRulesYaml = onMutateRulesYaml,
            onDeleteProxy = { target ->
                onDeleteProxyAndGroup(target, "Proxy-$target", "Удалён прокси: $target")
                showProxyEditorModal = false
                unifiedProxyHint = "Прокси $target удалён"
            },
            onSaveProxy = { extractedName ->
                val isCreating = proxyEditorOldName == null
                onSaveEditedProxy(
                    proxyEditorOldName,
                    proxyEditorYaml,
                    proxyEditorEnabled,
                    proxyEditorAutoGroup,
                    if (isCreating) "Создан прокси: $extractedName" else "Изменён прокси: $extractedName"
                )
                showProxyEditorModal = false
                unifiedProxyHint = if (isCreating) {
                    "Прокси $extractedName добавлен в конфиг"
                } else {
                    "Прокси $extractedName сохранён"
                }
            },
            onDismiss = { showProxyEditorModal = false }
        )
    }

    if (showGroupsManagerModal) {
        DashboardGroupsManagerModal(
            palette = palette,
            detailedProxyGroups = detailedProxyGroups,
            onDismiss = { showGroupsManagerModal = false },
            onNewGroup = {
                groupEditorOldName = null
                groupEditorName = "Proxy-Custom"
                groupEditorType = "select"
                val firstProxy = yamlProxies.firstOrNull { it.enabled }?.name ?: "DIRECT"
                groupEditorSelectedMembers = listOf(firstProxy)
                groupEditorYaml = ProxyLinkParser.buildProxyGroupYaml("Proxy-Custom", "select", listOf(firstProxy))
                groupEditorEnabled = true
                groupEditorRawMode = false
                showGroupEditorModal = true
            },
            onEditGroup = { grp -> openGroupEditorFor(grp) },
            onDeleteGroup = { gName -> onDeleteProxyGroupByName(gName) },
            onToggleGroup = { gName, en -> requestToggleProxyGroup(gName, en) }
        )
    }

    if (showGroupEditorModal) {
        DashboardGroupEditorModal(
            palette = palette,
            groupEditorOldName = groupEditorOldName,
            groupEditorName = groupEditorName,
            groupEditorType = groupEditorType,
            groupEditorSelectedMembers = groupEditorSelectedMembers,
            groupEditorYaml = groupEditorYaml,
            groupEditorEnabled = groupEditorEnabled,
            groupEditorRawMode = groupEditorRawMode,
            yamlProxies = yamlProxies,
            detailedProxyGroups = detailedProxyGroups,
            rulesYaml = rulesYaml,
            onNameChange = { groupEditorName = it },
            onTypeChange = { groupEditorType = it },
            onMembersChange = { groupEditorSelectedMembers = it },
            onYamlChange = { groupEditorYaml = it },
            onEnabledChange = { groupEditorEnabled = it },
            onRawModeChange = { nextRaw, syncedYaml ->
                groupEditorYaml = syncedYaml
                groupEditorRawMode = nextRaw
            },
            onMutateRulesYaml = onMutateRulesYaml,
            onDeleteGroup = { gName ->
                onDeleteProxyGroupByName(gName)
                showGroupEditorModal = false
                unifiedProxyHint = "Группа $gName удалена"
            },
            onDismiss = { showGroupEditorModal = false },
            onSave = { effectiveGroupYaml, parsedGrpName ->
                val isNewGroup = groupEditorOldName == null
                onSaveEditedProxyGroup(
                    groupEditorOldName,
                    effectiveGroupYaml,
                    groupEditorEnabled,
                    if (isNewGroup) "Создана группа: $parsedGrpName" else "Изменена группа: $parsedGrpName"
                )
                showGroupEditorModal = false
                unifiedProxyHint = "Группа $parsedGrpName сохранена"
            }
        )
    }

    val disablingGroup = pendingDisableGroupName
    if (disablingGroup != null) {
        DashboardDisableGroupRedirectModal(
            palette = palette,
            disablingGroup = disablingGroup,
            isProxy = pendingDisableIsProxy,
            disableGroupRuleCount = disableGroupRuleCount,
            disableGroupSelectedTarget = disableGroupSelectedTarget,
            disableGroupRememberBackup = disableGroupRememberBackup,
            exclusiveMemberProxies = disableExclusiveProxies,
            disableExclusiveProxies = disableExclusiveProxiesChecked,
            linkedGroups = disableLinkedGroups,
            detailedProxyGroups = detailedProxyGroups,
            yamlProxies = yamlProxies,
            onSelectTarget = { disableGroupSelectedTarget = it },
            onRememberBackupChange = { disableGroupRememberBackup = it },
            onDisableExclusiveProxiesChange = { disableExclusiveProxiesChecked = it },
            onDismiss = {
                pendingDisableGroupName = null
                pendingDisableAfterConfirm = null
            },
            onConfirm = { chosen ->
                if (pendingDisableIsProxy) {
                    onToggleProxyEnabled(
                        disablingGroup,
                        false,
                        chosen,
                        disableGroupRememberBackup,
                        null,
                        disableLinkedGroups
                    )
                    pendingDisableAfterConfirm?.invoke()
                    unifiedProxyHint = if (chosen != null) {
                        "Прокси $disablingGroup выкл · $disableGroupRuleCount правил переведено на $chosen"
                    } else {
                        "Прокси $disablingGroup закомментирован (правила не изменены)"
                    }
                } else {
                    val toDisableProxies = if (disableExclusiveProxiesChecked) disableExclusiveProxies else emptyList()
                    onToggleProxyGroupByName(
                        disablingGroup,
                        false,
                        chosen,
                        disableGroupRememberBackup,
                        null,
                        toDisableProxies
                    )
                    val exclSuffix = if (toDisableProxies.isNotEmpty()) " · выкл. прокси: ${toDisableProxies.joinToString(", ")}" else ""
                    unifiedProxyHint = if (chosen != null) {
                        "Группа $disablingGroup выкл · $disableGroupRuleCount правил → $chosen$exclSuffix"
                    } else {
                        "Группа $disablingGroup закомментирована$exclSuffix"
                    }
                }
                pendingDisableGroupName = null
                pendingDisableAfterConfirm = null
            }
        )
    }

    val restoreBackup = pendingRestoreBackup
    if (restoreBackup != null) {
        val kindLabel = if (restoreBackup.isProxy) "прокси" else "группы"
        val kindTarget = if (restoreBackup.isProxy && restoreBackup.autoDisabledGroups.isNotEmpty()) {
            "${restoreBackup.disabledGroup} (и ${restoreBackup.autoDisabledGroups.joinToString(", ")})"
        } else {
            restoreBackup.disabledGroup
        }
        CompactModalDialog(
            title = "Вернуть правила на ${restoreBackup.disabledGroup}?",
            palette = palette,
            onDismiss = {
                ProxyGroupRuleBackupPrefs.clearBackup(context, restoreBackup.disabledGroup, isProxy = restoreBackup.isProxy)
                pendingRestoreBackup = null
            },
            footer = {
                TextButton(
                    onClick = {
                        ProxyGroupRuleBackupPrefs.clearBackup(context, restoreBackup.disabledGroup, isProxy = restoreBackup.isProxy)
                        pendingRestoreBackup = null
                    }
                ) {
                    Text("Оставить как есть")
                }
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        if (restoreBackup.isProxy) {
                            onToggleProxyEnabled(
                                restoreBackup.disabledGroup,
                                true,
                                null,
                                false,
                                restoreBackup,
                                emptyList()
                            )
                        } else {
                            onToggleProxyGroupByName(
                                restoreBackup.disabledGroup,
                                true,
                                null,
                                false,
                                restoreBackup,
                                emptyList()
                            )
                        }
                        unifiedProxyHint = "Возвращено правил на $kindTarget: $restoreBackupRuleCount"
                        pendingRestoreBackup = null
                    }
                ) {
                    Text("Вернуть ($restoreBackupRuleCount)", color = Color.White)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "При отключении $kindLabel $kindTarget правила были временно переведены на ${restoreBackup.redirectedTo}.",
                    fontSize = 12.sp,
                    color = palette.textPrimary
                )
                Text(
                    text = "Найдено правил для возврата: $restoreBackupRuleCount. Вернуть их обратно?",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun DashboardQuickUpdateBanner(
    palette: MwPalette,
    updateInfo: ReleaseUpdateInfo?,
    downloadingUpdate: Boolean,
    downloadProgress: Int,
    downloadProgressText: String = "",
    downloadedApk: File?,
    onDownloadOrInstallUpdate: () -> Unit,
    onOpenSettingsUpdate: () -> Unit
) {
    val hasNewVersion = updateInfo?.isNewer == true || downloadedApk != null
    if (!hasNewVersion) return
    val tagLabel = updateInfo?.latestTag?.takeIf { it.isNotBlank() } ?: "новой версии"
    val readyApk = downloadedApk
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                enabled = !downloadingUpdate,
                onClick = onDownloadOrInstallUpdate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.success,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
            ) {
                Text(
                    text = when {
                        downloadingUpdate -> "Загрузка $tagLabel... $downloadProgress%"
                        readyApk != null -> "↑ Установить обновление $tagLabel"
                        else -> "↑ Обновить до $tagLabel"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onOpenSettingsUpdate,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(38.dp)
            ) {
                Text(
                    text = "О релизе",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    maxLines = 1
                )
            }
        }
        if (downloadingUpdate) {
            LinearProgressIndicator(
                progress = { downloadProgress / 100f },
                color = palette.success,
                trackColor = palette.divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
            )
            if (downloadProgressText.isNotBlank()) {
                Text(
                    text = downloadProgressText,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DashboardTgWsRow(
    settings: TgWsSettings,
    coreState: CoreUiState,
    palette: MwPalette,
    expanded: Boolean,
    delayMs: Int?,
    isTestingDelay: Boolean,
    checkingUpdate: Boolean,
    updateCheck: TgWsReleaseCheck?,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onToggleExpanded: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSaveSettings: (TgWsSettings) -> Unit,
    onOpenInTelegram: () -> Unit,
    onCopyTelegramLink: () -> Unit,
    onPing: () -> Unit,
    onCheckUpdates: () -> Unit,
    onMutateRulesYaml: (String, String) -> Unit
) {
    var portInput by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var dcIpsInput by remember(settings.dcIps) { mutableStateOf(settings.dcIps) }
    var verboseInput by remember(settings.verbose) { mutableStateOf(settings.verbose) }
    var routingExpanded by remember { mutableStateOf(false) }
    var showHowToDialog by remember { mutableStateOf(false) }

    val tgColor = ProxyColorPalette.colorFor(TgWsSettings.PROXY_NAME, LocalProxyColors.current, palette.isDark)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(
                width = 1.dp,
                color = if (settings.enabled) tgColor.copy(alpha = 0.6f) else palette.border.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = TgWsSettings.PROXY_NAME,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (settings.enabled) tgColor else palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${TgWsSettings.RECOMMENDED_VERSION} :${settings.port}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (settings.enabled) tgColor else palette.textMuted,
                        modifier = Modifier
                            .background(if (settings.enabled) tgColor.copy(alpha = 0.14f) else palette.surface, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(palette.surface)
                            .border(1.dp, palette.border, CircleShape)
                            .clickable { showHowToDialog = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "?",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                    if (settings.enabled) {
                        val badgeText = when {
                            isTestingDelay -> "…"
                            delayMs == null -> "⚡"
                            delayMs < 0 -> "✕"
                            else -> "${delayMs}ms"
                        }
                        val badgeColor = when {
                            isTestingDelay -> palette.primary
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
                                .clickable(onClick = onPing)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = if (settings.enabled) coreState.tgWsStatus else "Telegram WSS · выключен (не тратит ресурсы)",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (coreState.tgWsRunning) palette.success else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (expanded) palette.primarySoftBg else palette.surface)
                    .border(1.dp, if (expanded) palette.primary else palette.border, RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleExpanded),
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", fontSize = 13.sp, color = palette.primary)
            }
            Switch(
                checked = settings.enabled,
                onCheckedChange = onToggleEnabled
            )
        }

        // Быстрая панель подключения прокси прямо в Telegram (1 клик по ссылке tg://socks?server=127.0.0.1&port=...)
        if (settings.enabled || expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenInTelegram,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primarySoftBg,
                        contentColor = palette.primary
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                ) {
                    Text(
                        text = "📲 Подключить в Telegram (127.0.0.1:${settings.port})",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onCopyTelegramLink,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("📋 Ссылка", fontSize = 10.sp, color = palette.textPrimary)
                }
            }
        }

        if (expanded) {
            HorizontalDivider(color = palette.divider)
            Text(
                text = "Основной режим: нажмите «📲 Подключить в Telegram» — откроется окно добавления SOCKS5 (127.0.0.1:${settings.port}) внутри Telegram. В config.yaml при этом ничего прописывать не нужно (работает даже без запуска основного VPN).",
                fontSize = 10.sp,
                color = palette.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                    label = { Text("Порт", fontSize = 10.sp) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                    modifier = Modifier.width(86.dp)
                )
                OutlinedTextField(
                    value = dcIpsInput,
                    onValueChange = { dcIpsInput = it },
                    label = { Text("dc_ip (DC:IP через запятую)", fontSize = 10.sp) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Checkbox(
                        checked = verboseInput,
                        onCheckedChange = { verboseInput = it }
                    )
                    Text("Подробный лог (verbose)", fontSize = 11.sp, color = palette.textSecondary)
                }
                Button(
                    onClick = {
                        val parsedPort = portInput.toIntOrNull()?.coerceIn(1024, 65535) ?: TgWsSettings.DEFAULT_PORT
                        onSaveSettings(
                            settings.copy(
                                port = parsedPort,
                                dcIps = dcIpsInput.trim().ifBlank { TgWsSettings.DEFAULT_DC_IPS },
                                verbose = verboseInput
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("Сохранить", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primaryContent)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Встроенная база: Flowseal/tg-ws-proxy v${TgWsSettings.RECOMMENDED_VERSION}",
                    fontSize = 10.sp,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    enabled = !checkingUpdate,
                    onClick = onCheckUpdates,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(
                        text = if (checkingUpdate) "Проверка…" else "Проверить версии",
                        fontSize = 10.sp,
                        color = palette.primary
                    )
                }
            }
            if (updateCheck != null && updateCheck.message.isNotBlank()) {
                Text(
                    text = updateCheck.message,
                    fontSize = 10.sp,
                    color = if (updateCheck.hasUpdate) palette.warning else palette.textSecondary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { routingExpanded = !routingExpanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Альтернативно: правила mihomo (только для TUN без прокси в Telegram)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = if (routingExpanded) "▴" else "▾",
                    fontSize = 11.sp,
                    color = palette.primary
                )
            }
            if (routingExpanded) {
                ConnectionRulesPanel(
                    proxyName = TgWsSettings.PROXY_NAME,
                    detailedProxyGroups = detailedProxyGroups,
                    rulesYaml = rulesYaml,
                    palette = palette,
                    onMutateRulesYaml = onMutateRulesYaml
                )
            }
        }
    }

    if (showHowToDialog) {
        CompactModalDialog(
            title = "Как пользоваться TG-WS-Proxy (v${TgWsSettings.RECOMMENDED_VERSION})",
            palette = palette,
            onDismiss = { showHowToDialog = false },
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            showHowToDialog = false
                            onOpenInTelegram()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("📲 Подключить в Telegram", fontSize = 11.sp, color = palette.primary)
                    }
                    Button(
                        onClick = { showHowToDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Понятно", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "1. Основной способ — прокси внутри самого Telegram (рекомендуется, без config.yaml):",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
                Text(
                    text = "• Включите переключатель TG-WS-Proxy и нажмите кнопку «📲 Подключить в Telegram».\n" +
                        "• Откроется сам Telegram с предложением добавить локальный SOCKS5-прокси 127.0.0.1:${settings.port} (${settings.tgSocksLink}).\n" +
                        "• В config.yaml этот прокси прописывать НЕ нужно — Telegram сам отправляет свой MTProto-трафик напрямую в 127.0.0.1:${settings.port} (он работает даже при выключенном основном VPN).\n" +
                        "• Если параллельно включён основной VPN (mihomo), для приложения Telegram в списке приложений оставьте DIRECT, чтобы избежать двойного проксирования.",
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
                    text = "• Если вы не хотите включать SOCKS5 внутри самого Telegram, включите TG-WS-Proxy и при запущенном VPN выберите маршрут TG-WS-Proxy для приложения Telegram во вкладке «Приложения» (или в режиме «Только прил.»).\n" +
                        "• Так как Telegram подключается к своим дата-центрам (149.154.160.0/20, 91.108.x.x) напрямую по IP, mihomo в режиме TUN перехватит эти подключения и направит их в локальный порт 127.0.0.1:${settings.port}.",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun DashboardPwdttProfileRow(
    profile: PwdttProfile,
    palette: MwPalette,
    proxiesBlockExpanded: Boolean,
    rulesCount: Int = 0,
    delayMs: Int?,
    isTestingDelay: Boolean,
    onPing: () -> Unit,
    onCopyLink: () -> Unit = {},
    onShowQr: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val pwdttColor = ProxyColorPalette.colorFor(profile.proxyName, LocalProxyColors.current, palette.isDark)
    val badgeText = when {
        isTestingDelay -> "…"
        delayMs == null -> "—"
        delayMs < 0 -> "✕"
        else -> "${delayMs}ms"
    }
    val badgeColor = when {
        isTestingDelay -> palette.primary
        delayMs == null -> palette.textMuted
        delayMs < 0 -> palette.danger
        delayMs < 180 -> palette.success
        delayMs < 450 -> palette.warning
        else -> palette.danger
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, if (profile.enabled) pwdttColor.copy(alpha = 0.55f) else palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = profile.proxyName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (profile.enabled) pwdttColor else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "WDTT :${profile.localPort}",
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (profile.enabled) pwdttColor else palette.textMuted,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .background(if (profile.enabled) pwdttColor.copy(alpha = 0.14f) else palette.surface, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            val modeMeta = if (profile.vkTeams || profile.hashes.isEmpty()) "VK Teams" else "${profile.hashes.size} хеш."
            Text(
                text = (if (profile.enabled) "Вкл" else "Выкл (#)") +
                    " · Правил: $rulesCount · ${profile.peerAddr} · $modeMeta",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = badgeText,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = badgeColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(palette.surface)
                .border(0.75.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                .clickable(onClick = onPing)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                .clickable(onClick = onEdit),
            contentAlignment = Alignment.Center
        ) {
            MwVectorIcon(kind = "settings", color = palette.primary, size = 14.dp)
        }
        Switch(
            checked = profile.enabled,
            onCheckedChange = onToggleEnabled
        )
    }
}

@Composable
internal fun DashboardYamlProxyRow(
    entry: ProxyYamlEntry,
    palette: MwPalette,
    proxiesBlockExpanded: Boolean,
    rulesCount: Int = 0,
    delayMs: Int?,
    isTestingDelay: Boolean,
    onPing: () -> Unit,
    onCopyLink: () -> Unit = {},
    onShowQr: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val proxyColor = ProxyColorPalette.colorFor(entry.name, LocalProxyColors.current, palette.isDark)
    val badgeText = when {
        isTestingDelay -> "…"
        delayMs == null -> "—"
        delayMs < 0 -> "✕"
        else -> "${delayMs}ms"
    }
    val badgeColor = when {
        isTestingDelay -> palette.primary
        delayMs == null -> palette.textMuted
        delayMs < 0 -> palette.danger
        delayMs < 180 -> palette.success
        delayMs < 450 -> palette.warning
        else -> palette.danger
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, if (entry.enabled) proxyColor.copy(alpha = 0.55f) else palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = entry.name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.enabled) proxyColor else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = entry.type.uppercase(),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (entry.enabled) proxyColor else palette.textMuted,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .background(
                            if (entry.enabled) proxyColor.copy(alpha = 0.14f) else palette.surface,
                            RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            Text(
                text = buildString {
                    append(if (entry.enabled) "Вкл" else "Выкл (#)")
                    append(" · Правил: $rulesCount")
                    if (entry.serverSummary.isNotEmpty()) {
                        append(" · ${entry.serverSummary}")
                    }
                },
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = badgeText,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = badgeColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(palette.surface)
                .border(0.75.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                .clickable(onClick = onPing)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                .clickable(onClick = onEdit),
            contentAlignment = Alignment.Center
        ) {
            MwVectorIcon(kind = "settings", color = palette.primary, size = 14.dp)
        }
        Switch(
            checked = entry.enabled,
            onCheckedChange = onToggleEnabled
        )
    }
}

@Composable
private fun AndroidQrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier
) {
    val matrix = remember(content) {
        runCatching {
            val hints = mapOf(
                com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8",
                com.google.zxing.EncodeHintType.MARGIN to 1
            )
            com.google.zxing.qrcode.QRCodeWriter().encode(
                content,
                com.google.zxing.BarcodeFormat.QR_CODE,
                0,
                0,
                hints
            )
        }.getOrNull()
    }
    Box(
        modifier = modifier
            .background(Color.White, RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFFD1D5DB), RoundedCornerShape(10.dp))
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (matrix != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cols = matrix.width.coerceAtLeast(1)
                val rows = matrix.height.coerceAtLeast(1)
                val cellW = size.width / cols
                val cellH = size.height / rows
                for (y in 0 until rows) {
                    for (x in 0 until cols) {
                        if (matrix.get(x, y)) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x * cellW, y * cellH),
                                size = androidx.compose.ui.geometry.Size(cellW + 0.4f, cellH + 0.4f)
                            )
                        }
                    }
                }
            }
        } else {
            Text("Слишком длинный текст для QR", fontSize = 11.sp, color = Color(0xFF475569))
        }
    }
}

@Composable
private fun AndroidShareProxyQrDialog(
    title: String,
    shareLink: String,
    palette: MwPalette,
    onCopy: () -> Unit,
    onDismiss: () -> Unit
) {
    var copied by remember { mutableStateOf(false) }
    CompactModalDialog(
        title = "QR и ссылка · $title",
        palette = palette,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = {
                    onCopy()
                    copied = true
                }
            ) {
                Text("📋 Копировать ссылку", color = Color.White, fontSize = 12.sp)
            }
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AndroidQrCodeCanvas(
                content = shareLink,
                modifier = Modifier.size(210.dp)
            )
            SelectionContainer {
                Text(
                    text = shareLink,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 110.dp)
                        .verticalScroll(rememberScrollState())
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                )
            }
            if (copied) {
                Text("✓ Ссылка скопирована в буфер обмена", fontSize = 11.sp, color = palette.success)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardVpnRoutingCard(
    state: CoreUiState,
    palette: MwPalette,
    downSpeed: Long = 0L,
    upSpeed: Long = 0L,
    activeGlobalGroup: String,
    serverOptions: List<Pair<String, String>>,
    proxyDelays: Map<String, Int>,
    pingingAll: Boolean,
    liveSelectGroups: List<LiveProxyGroupInfo>,
    proxyGroupEntries: List<ProxyGroupEntry>,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    yamlProxies: List<ProxyYamlEntry>,
    rulesYaml: String,
    deviceApps: List<DeviceAppItem>,
    onRequestLoadDeviceApps: () -> Unit,
    activeNonDirectAppCount: Int,
    globalListExpanded: Boolean,
    showGlobalChainPicker: Boolean,
    onGlobalListExpandedChange: (Boolean) -> Unit,
    onShowGlobalChainPickerChange: (Boolean) -> Unit,
    onShowGlobalAppsTooltip: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onRestartVpn: () -> Unit,
    onFlushDnsAndFakeIp: () -> Unit,
    onRollbackHotChanges: () -> Unit,
    onAcceptHotChanges: () -> Unit,
    onDismissHotChanges: () -> Unit,
    onSelectRoutingMode: (RoutingMode) -> Unit,
    onSelectServerTarget: (String) -> Unit,
    onPingAll: () -> Unit,
    onSelectLiveGroupNode: (String, String) -> Unit,
    onOpenAddProxy: () -> Unit,
    onOpenProxiesManager: () -> Unit,
    onSelectGlobalProxyGroup: (ProxyGroupEntry) -> Unit,
    onSetGlobalProxyChain: (List<String>) -> Unit,
    onToggleGlobalSelectedAppsOnly: (Boolean) -> Unit,
    onRequestToggleProxyGroup: (String, Boolean) -> Unit,
    onMutateRulesYaml: (String, String) -> Unit
) {
    val proxyColors = LocalProxyColors.current
    var showServerMenu by remember { mutableStateOf(false) }
    var showAdvancedParams by remember { mutableStateOf(false) }

    val activeServerName = when (state.routingMode) {
        RoutingMode.GLOBAL -> state.globalProxyChain.takeIf { it.isNotEmpty() }?.joinToString(" → ")
            ?: activeGlobalGroup.ifBlank { serverOptions.firstOrNull()?.first ?: "DIRECT" }
        RoutingMode.APPS_ONLY -> state.appsOnlyProxyTarget.ifBlank { serverOptions.firstOrNull()?.first ?: "DIRECT" }
        RoutingMode.DIRECT -> "DIRECT"
        RoutingMode.RULE -> "По правилам"
    }
    val activeServerPing = proxyDelays[activeServerName]
    val activeServerColor = ProxyColorPalette.colorFor(activeServerName, proxyColors, palette.isDark)
    val activeProxiesAndGroupsCount = remember(yamlProxies, detailedProxyGroups) {
        yamlProxies.count { it.enabled } + detailedProxyGroups.count { it.enabled }
    }
    val protectionSummary = remember(
        state.routingMode,
        activeServerName,
        activeServerPing,
        activeProxiesAndGroupsCount,
        activeNonDirectAppCount,
        state.appsOnlyBlacklist,
        state.appsOnlyBlacklistPackages.size,
        state.globalSelectedAppsOnly
    ) {
        val pingSuffix = if (activeServerPing != null && activeServerPing > 0) " (${activeServerPing} ms)" else ""
        when (state.routingMode) {
            RoutingMode.RULE -> "По правилам · активно прокси и групп: $activeProxiesAndGroupsCount"
            RoutingMode.GLOBAL -> if (state.globalSelectedAppsOnly) {
                "Выбранные прил. ($activeNonDirectAppCount) → $activeServerName$pingSuffix"
            } else {
                "Весь трафик → $activeServerName$pingSuffix"
            }
            RoutingMode.APPS_ONLY -> if (state.appsOnlyBlacklist) {
                "Все кроме ${state.appsOnlyBlacklistPackages.size} прил. → $activeServerName$pingSuffix"
            } else {
                "Только $activeNonDirectAppCount прил. → $activeServerName$pingSuffix"
            }
            RoutingMode.DIRECT -> "Напрямую (без прокси, только обход DPI при включении)"
        }
    }
    val modeDescription = when (state.routingMode) {
        RoutingMode.RULE -> "Сайты и приложения распределяются по правилам конфига и группам."
        RoutingMode.APPS_ONLY -> "Через прокси идут только выбранные приложения, остальной трафик — напрямую."
        RoutingMode.GLOBAL -> if (state.globalSelectedAppsOnly) {
            "Выбранные приложения идут через один сервер/цепочку, остальные — напрямую."
        } else {
            "Весь интернет-трафик телефона направляется через выбранный сервер."
        }
        RoutingMode.DIRECT -> "Весь трафик идёт напрямую без прокси (полезно для теста или чистого ByeDPI)."
    }
    var heroUptimeSec by remember(state.running, state.connectedSinceMs) { mutableLongStateOf(0L) }
    LaunchedEffect(state.running, state.connectedSinceMs) {
        if (!state.running) {
            heroUptimeSec = 0L
        } else {
            val base = if (state.connectedSinceMs > 0L) state.connectedSinceMs else System.currentTimeMillis()
            while (true) {
                heroUptimeSec = ((System.currentTimeMillis() - base) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        }
    }
    val heroPulseTransition = rememberInfiniteTransition(label = "fullHeroVpnPulse")
    val heroPulseAlpha by heroPulseTransition.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.52f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heroPulseAlpha"
    )
    val heroTesting = ByeDpiLiveTesterState.isBusy || state.byeDpiSmartAutoRunning
    val heroAccent = when {
        state.running -> palette.success
        heroTesting -> palette.warning
        else -> palette.primary
    }
    val formattedUptime = String.format(
        Locale.US,
        "%02d:%02d:%02d",
        heroUptimeSec / 3600L,
        (heroUptimeSec % 3600L) / 60L,
        heroUptimeSec % 60L
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.cardSurfaceBrush, RoundedCornerShape(12.dp))
            .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Центральный Hero-блок в стиле Минимального режима: большая круглая кнопка + таймер + скорость + быстрые действия
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.size(134.dp),
                contentAlignment = Alignment.Center
            ) {
                val ringAlpha = if (state.running || heroTesting) heroPulseAlpha else 0.14f
                Box(
                    modifier = Modifier
                        .size(134.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    heroAccent.copy(alpha = ringAlpha),
                                    heroAccent.copy(alpha = 0.02f)
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = if (state.running) {
                                    listOf(palette.success, palette.success.copy(alpha = 0.78f))
                                } else {
                                    listOf(palette.primary, palette.primary.copy(alpha = 0.78f))
                                }
                            )
                        )
                        .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                        .clickable { onToggleVpn(state.running) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Canvas(modifier = Modifier.size(34.dp)) {
                            val stroke = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round)
                            val pad = 4.dp.toPx()
                            drawArc(
                                color = Color.White,
                                startAngle = -55f,
                                sweepAngle = 290f,
                                useCenter = false,
                                topLeft = Offset(pad, pad),
                                size = Size(size.width - pad * 2, size.height - pad * 2),
                                style = stroke
                            )
                            drawLine(
                                color = Color.White,
                                start = Offset(size.width / 2f, pad * 0.45f),
                                end = Offset(size.width / 2f, size.height * 0.46f),
                                strokeWidth = 3.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        Text(
                            text = if (state.running) "ОТКЛЮЧИТЬ" else "ПОДКЛЮЧИТЬ",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.95f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Text(
                text = if (state.running) "● Защита активна · $formattedUptime" else "○ VPN остановлен",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (state.running) palette.success else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = protectionSummary,
                fontSize = 11.5.sp,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (state.running) {
                Text(
                    text = buildString {
                        append("↓${MihomoMonitor.formatSpeed(downSpeed)}  ↑${MihomoMonitor.formatSpeed(upSpeed)}")
                        if (state.activeNetworkLabel.isNotBlank()) append(" · ${state.activeNetworkLabel}")
                    },
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (state.running) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AndroidLongTapIconButton(
                        icon = "restart",
                        label = if (state.configNeedsRestart) "Применить" else "Рестарт",
                        tooltip = "Полный перезапуск VPN и ядра mihomo",
                        palette = palette,
                        heightDp = 32.dp,
                        active = state.configNeedsRestart,
                        borderColor = if (state.configNeedsRestart) palette.warning else palette.border,
                        containerColor = if (state.configNeedsRestart) palette.warningSoftBg else palette.surfaceAlt,
                        contentColor = if (state.configNeedsRestart) palette.warning else palette.primary,
                        onClick = { onRestartVpn() }
                    )
                    AndroidLongTapIconButton(
                        icon = "dns_flush",
                        label = "DNS",
                        tooltip = "Сбросить кэш DNS и пул FakeIP без перезапуска",
                        palette = palette,
                        heightDp = 32.dp,
                        onClick = { onFlushDnsAndFakeIp() }
                    )
                    if (state.hasHotReloadChanges) {
                        AndroidLongTapIconButton(
                            icon = "rollback",
                            label = "Откат",
                            tooltip = "Откатить горячие изменения к исходному виду сессии (незакреплённые авто-версии удалятся)",
                            palette = palette,
                            heightDp = 32.dp,
                            borderColor = palette.warning.copy(alpha = 0.85f),
                            containerColor = palette.warningSoftBg,
                            contentColor = palette.warning,
                            onClick = { onRollbackHotChanges() }
                        )
                    }
                }
            }
        }
        if (state.hotReloadNotice.isNotBlank()) {
            Text(
                text = "⚡ ${state.hotReloadNotice}",
                fontSize = 11.sp,
                color = palette.primary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (state.smartRulesUpdateNotice.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.warningSoftBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.warning.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "⚠ Конфиг обновлён по результатам умного тестирования Rules",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.warning,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.warning.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                            .clickable { CoreState.setSmartRulesUpdateNotice("") }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text("✕ Скрыть", fontSize = 10.sp, fontWeight = FontWeight.Medium, color = palette.warning)
                    }
                }
                Text(
                    text = state.smartRulesUpdateNotice,
                    fontSize = 10.5.sp,
                    color = palette.textPrimary,
                    lineHeight = 14.sp
                )
                if (state.smartRulesUpdateDetails.isNotEmpty()) {
                    state.smartRulesUpdateDetails.take(8).forEach { line ->
                        Text(
                            text = "• $line",
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.smartRulesUpdateDetails.size > 8) {
                        Text(
                            text = "… и ещё ${state.smartRulesUpdateDetails.size - 8}",
                            fontSize = 9.5.sp,
                            color = palette.textMuted
                        )
                    }
                }
            }
        }

        // Общий баннер горячих изменений («✓ Принять изменения», «± Изменения», «↩ Откатить») теперь отображается глобально в MwExtendedRoutesApp на любой вкладке.

        HorizontalDivider(color = palette.divider)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Режим маршрутизации",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                RoutingMode.entries.forEach { mode ->
                    val selected = state.routingMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) palette.secondaryActionBrush else SolidColor(Color.Transparent))
                            .clickable {
                                if (state.routingMode != mode) {
                                    onSelectRoutingMode(mode)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) palette.secondaryActionContent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Text(
                text = modeDescription,
                fontSize = 10.5.sp,
                color = palette.textMuted
            )

            // Выбор сервера / быстрый вход в прокси и группы + живые select-группы
            if (state.routingMode == RoutingMode.GLOBAL || state.routingMode == RoutingMode.APPS_ONLY) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(9.dp))
                                .clickable { showServerMenu = true }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(activeServerColor))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeServerName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        activeServerPing != null && activeServerPing > 0 -> "Пинг: ${activeServerPing} ms"
                                        activeServerPing != null && activeServerPing < 0 -> "Нет ответа"
                                        else -> "Выбрать сервер"
                                    },
                                    fontSize = 9.5.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Text("▾", fontSize = 12.sp, color = palette.textSecondary)
                        }
                        DropdownMenu(
                            expanded = showServerMenu,
                            onDismissRequest = { showServerMenu = false },
                            modifier = Modifier.background(palette.surface)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (pingingAll) "Проверка пинга…" else "Проверить пинг всех",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.primary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                enabled = !pingingAll,
                                onClick = { onPingAll() }
                            )
                            HorizontalDivider(color = palette.divider)
                            serverOptions.forEach { (srvName, srvKind) ->
                                val isCur = srvName.equals(activeServerName, ignoreCase = true)
                                val srvColor = ProxyColorPalette.colorFor(srvName, proxyColors, palette.isDark)
                                val dMs = proxyDelays[srvName]
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(srvColor))
                                                Column {
                                                    Text(
                                                        text = srvName,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isCur) palette.primary else palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(srvKind, fontSize = 9.5.sp, color = palette.textMuted)
                                                }
                                            }
                                            if (dMs != null) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = if (dMs > 0) "${dMs} ms" else "✕",
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = if (dMs > 0) palette.success else palette.danger,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        showServerMenu = false
                                        onSelectServerTarget(srvName)
                                    }
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.primarySoftBg)
                            .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                            .clickable(onClick = onOpenAddProxy)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+ Доб.", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary, maxLines = 1, softWrap = false)
                    }
                }
            } else {
                // В режимах «По правилам» и «Напрямую» дубль кнопки «Прокси и группы» убран — единый блок находится внизу Главной
                if (state.routingMode == RoutingMode.RULE && state.running && liveSelectGroups.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        liveSelectGroups.forEach { grp ->
                            var grpMenu by remember(grp.name) { mutableStateOf(false) }
                            val grpColor = ProxyColorPalette.colorFor(grp.now.ifBlank { grp.name }, proxyColors, palette.isDark)
                            Box {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(grpColor.copy(alpha = 0.11f))
                                        .border(1.dp, grpColor.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                                        .clickable { grpMenu = true }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(grp.name, fontSize = 10.sp, color = palette.textSecondary, maxLines = 1)
                                    Text("→", fontSize = 9.5.sp, color = palette.textMuted)
                                    Text(grp.now.ifBlank { "—" }, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = grpColor, maxLines = 1)
                                    Text("▾", fontSize = 9.5.sp, color = palette.textMuted)
                                }
                                DropdownMenu(
                                    expanded = grpMenu,
                                    onDismissRequest = { grpMenu = false },
                                    modifier = Modifier.background(palette.surface)
                                ) {
                                    grp.all.forEach { candidate ->
                                        val isCur = candidate == grp.now
                                        val dMs = proxyDelays[candidate]
                                        DropdownMenuItem(
                                            text = {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = if (isCur) "✓ $candidate" else candidate,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isCur) palette.primary else palette.textPrimary
                                                    )
                                                    if (dMs != null && dMs > 0) {
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = "${dMs} ms",
                                                            fontSize = 10.sp,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = palette.success,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                }
                                            },
                                            onClick = {
                                                grpMenu = false
                                                onSelectLiveGroupNode(grp.name, candidate)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Сворачиваемый блок «Расширенные»: DNS, несколько прокси, цепочка Global, фильтр приложений
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.editorBg)
                    .border(1.dp, if (showAdvancedParams) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(8.dp))
                    .clickable { showAdvancedParams = !showAdvancedParams }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MwVectorIcon(
                        kind = "sliders",
                        color = if (showAdvancedParams) palette.primary else palette.textSecondary,
                        size = 12.dp
                    )
                    Text(
                        text = "Расширенные · DNS: ${state.dnsEnhancedMode.label} · ${state.multiProxyMode.label}",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (showAdvancedParams) palette.primary else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (showAdvancedParams) "Свернуть ▴" else "Развернуть ▾",
                    fontSize = 10.sp,
                    color = palette.primary
                )
            }

            if (showAdvancedParams) {
            // Переключатель DNS enhanced-mode (fake-ip / redir-host) + всплывающая подсказка «?»
            val dnsCtx = LocalContext.current
            var showDnsModeTooltip by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Режим DNS:",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary
                    )
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, CircleShape)
                            .clickable { showDnsModeTooltip = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "?",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .background(palette.editorBg, RoundedCornerShape(7.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    DnsEnhancedMode.entries.forEach { dnsMode ->
                        val active = state.dnsEnhancedMode == dnsMode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(Color.Transparent))
                                .clickable {
                                    if (state.dnsEnhancedMode != dnsMode) {
                                        CoreState.setDnsEnhancedMode(dnsCtx, dnsMode)
                                        if (state.running) {
                                            onRestartVpn()
                                        }
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dnsMode.label,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) palette.secondaryActionContent else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (showDnsModeTooltip) {
                CompactModalDialog(
                    title = "Режим DNS: fake-ip или redir-host",
                    palette = palette,
                    onDismiss = { showDnsModeTooltip = false },
                    footer = {
                        TextButton(onClick = { showDnsModeTooltip = false }) { Text("Понятно") }
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            text = "• fake-ip — мгновенно возвращает приложениям виртуальный IP из подсети 198.18.0.1/16 без ожидания DNS-ответа. Сайты открываются максимально быстро, но играм, P2P/STUN, Xbox и приложениям с проверкой настоящего IP могут требоваться исключения в fake-ip-filter.",
                            fontSize = 12.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "• redir-host (+ sniffer) — DNS сразу возвращает приложениям настоящие IP-адреса. Игры, STUN/WebRTC, голосовые чаты и все DIRECT-приложения или сайты работают с реальными IP без необходимости вручную пополнять список fake-ip-filter.",
                            fontSize = 12.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Ваш существующий блок fake-ip-filter в конфиге удалять не нужно — в режиме redir-host он просто игнорируется и не мешает работе.",
                            fontSize = 11.sp,
                            color = palette.primary
                        )
                    }
                }
            }

            // Переключатель режима нескольких прокси в правиле: Цепочка (dialer-proxy) / Приоритет (fallback)
            var showMultiProxyTooltip by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Несколько прокси:",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary
                    )
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, CircleShape)
                            .clickable { showMultiProxyTooltip = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "?",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .background(palette.editorBg, RoundedCornerShape(7.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    MultiProxyMode.entries.forEach { mpMode ->
                        val active = state.multiProxyMode == mpMode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.secondaryActionBrush else SolidColor(Color.Transparent))
                                .clickable {
                                    if (state.multiProxyMode != mpMode) {
                                        CoreState.setMultiProxyMode(dnsCtx, mpMode)
                                        if (state.running) {
                                            CoreState.setConfigNeedsRestart(true)
                                        }
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mpMode.label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) palette.secondaryActionContent else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Text(
                text = if (state.multiProxyMode == MultiProxyMode.PRIORITY) {
                    "По умолчанию — Приоритет (A > B > C): трафик идёт через 1-й доступный прокси; для любого правила можно отдельно задать Цепочка/Приоритет."
                } else {
                    "По умолчанию — Цепочка (A → B → C): трафик идёт каскадом через все узлы; для любого правила можно отдельно задать Цепочка/Приоритет."
                },
                fontSize = 10.5.sp,
                color = palette.textMuted,
                modifier = Modifier.padding(horizontal = 2.dp)
            )

            if (showMultiProxyTooltip) {
                CompactModalDialog(
                    title = "Режим нескольких прокси: Цепочка или Приоритет",
                    palette = palette,
                    onDismiss = { showMultiProxyTooltip = false },
                    footer = {
                        TextButton(onClick = { showMultiProxyTooltip = false }) { Text("Понятно") }
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            text = "• Цепочка (dialer-proxy) — трафик идёт каскадом последовательно: сначала через 1-й прокси, затем внутри него через 2-й и далее (удобно для ByeDPI/WDTT → VLESS/WG).",
                            fontSize = 12.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "• Приоритет (fallback) — создаётся группа авто-переключения: используется 1-й доступный прокси из списка, а при его отказе или недоступности трафик автоматически переходит на 2-й и далее.",
                            fontSize = 12.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "• Переопределение в правилах — эта настройка действует по умолчанию (DEFAULT или без метки). Для любого правила или приложения можно явно указать CHAIN или PRIO (например: DOMAIN-KEYWORD,site,CHAIN,P1,P2 или DOMAIN-SUFFIX,2ip.io,PRIO,P1,P2).",
                            fontSize = 12.sp,
                            color = palette.textSecondary
                        )
                    }
                }
            }
            }

            if (state.routingMode == RoutingMode.GLOBAL) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onGlobalListExpandedChange(!globalListExpanded) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (activeGlobalGroup.isNotEmpty()) {
                                "Global через: $activeGlobalGroup"
                            } else {
                                "Global: выберите proxy-group"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (globalListExpanded) "▴" else "▾",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }

                    if (globalListExpanded) {
                        HorizontalDivider(color = palette.divider)
                        if (proxyGroupEntries.isEmpty()) {
                            Text(
                                text = "В конфиге не найдены proxy-groups",
                                fontSize = 11.sp,
                                color = palette.textMuted,
                                modifier = Modifier.padding(10.dp)
                            )
                        } else {
                            val globalProxyColors = LocalProxyColors.current
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                proxyGroupEntries.forEach { entry ->
                                    val isChosen = entry.enabled && entry.name == activeGlobalGroup
                                    val grpColor = ProxyColorPalette.colorFor(entry.name, globalProxyColors, palette.isDark)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isChosen) grpColor.copy(alpha = 0.16f) else palette.surface)
                                            .border(
                                                width = if (isChosen) 1.5.dp else 1.dp,
                                                color = if (isChosen) grpColor else if (entry.enabled) grpColor.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.6f),
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .clickable { onSelectGlobalProxyGroup(entry) }
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Checkbox(
                                            checked = entry.enabled,
                                            onCheckedChange = { checked ->
                                                onRequestToggleProxyGroup(entry.name, checked)
                                            },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = grpColor,
                                                uncheckedColor = palette.textMuted,
                                                checkmarkColor = Color.White
                                            ),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = entry.name,
                                            fontSize = 12.sp,
                                            fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (entry.enabled) grpColor else palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (!entry.enabled) {
                                            Text(
                                                text = "# выкл",
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = palette.textMuted
                                            )
                                        } else if (isChosen) {
                                            Text(
                                                text = "Выбрана",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                modifier = Modifier
                                                    .background(grpColor, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val chainHopCandidates = remember(detailedProxyGroups, yamlProxies) {
                    buildList {
                        detailedProxyGroups.filter { it.enabled }.forEach { add(it.name) }
                        yamlProxies.filter { it.enabled }.forEach { add(it.name) }
                    }.distinct()
                }
                val activeGlobalChain = state.globalProxyChain
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(
                            width = if (activeGlobalChain.size >= 2) 1.5.dp else 1.dp,
                            color = if (activeGlobalChain.size >= 2) palette.primary else palette.border.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Цепочка прокси (Global)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (activeGlobalChain.size >= 2) palette.primary else palette.textPrimary
                            )
                            Text(
                                text = if (activeGlobalChain.size >= 2) {
                                    "Активна: ${activeGlobalChain.joinToString(" → ")}"
                                } else {
                                    "Опционально: ≥ 2 звеньев каскадом через dialer-proxy"
                                },
                                fontSize = 10.sp,
                                fontFamily = if (activeGlobalChain.size >= 2) FontFamily.Monospace else FontFamily.Default,
                                color = if (activeGlobalChain.size >= 2) palette.success else palette.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeGlobalChain.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surface)
                                        .border(1.dp, palette.danger.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                        .clickable { onSetGlobalProxyChain(emptyList()) }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Сброс",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.danger
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.primarySoftBg)
                                    .border(1.dp, palette.primary, RoundedCornerShape(6.dp))
                                    .clickable(enabled = chainHopCandidates.isNotEmpty()) {
                                        onShowGlobalChainPickerChange(true)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (activeGlobalChain.isEmpty()) "Настроить" else "Изменить",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.primary
                                )
                            }
                            if (showGlobalChainPicker) {
                                ProxyChainPickerDialog(
                                    title = "Цепочка прокси (Global)",
                                    subtitle = "Выберите ≥ 2 звеньев по порядку",
                                    candidates = chainHopCandidates,
                                    initialTarget = activeGlobalChain.joinToString(","),
                                    allowEmptyConfirm = true,
                                    allowModeSelection = false,
                                    palette = palette,
                                    onDismiss = { onShowGlobalChainPickerChange(false) },
                                    onConfirm = { target ->
                                        onShowGlobalChainPickerChange(false)
                                        onSetGlobalProxyChain(parseProxyChainHops(target))
                                    }
                                )
                            }
                        }
                    }

                    if (activeGlobalChain.isNotEmpty()) {
                        val chainProxyColors = LocalProxyColors.current
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            activeGlobalChain.forEachIndexed { hopIdx, hopName ->
                                val hopColor = ProxyColorPalette.colorFor(hopName, chainProxyColors, palette.isDark)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(hopColor.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                                        .border(1.dp, hopColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${hopIdx + 1}.",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = hopColor
                                    )
                                    Text(
                                        text = hopName,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = hopColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (hopIdx < activeGlobalChain.lastIndex) {
                                        Text("↓", fontSize = 11.sp, color = palette.textMuted)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(palette.editorBg)
                                            .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                            .clickable {
                                                val next = activeGlobalChain.toMutableList()
                                                next.removeAt(hopIdx)
                                                onSetGlobalProxyChain(next)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("✕", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                                    }
                                }
                            }
                        }
                        if (activeGlobalChain.size == 1) {
                            Text(
                                text = "Добавьте 2-е звено, чтобы включить цепочку (при 1 звене работает обычная Global-группа выше).",
                                fontSize = 10.sp,
                                color = palette.textMuted
                            )
                        } else {
                            val hasLocalLaterHop = activeGlobalChain.drop(1).any { h ->
                                val low = h.lowercase()
                                low.contains("byedpi") || low.contains("wdtt")
                            }
                            if (hasLocalLaterHop) {
                                Text(
                                    text = "Локальные прокси (ByeDPI / WDTT) работают только 1-м звеном цепочки.",
                                    fontSize = 10.sp,
                                    color = palette.warning
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .clickable { onToggleGlobalSelectedAppsOnly(!state.globalSelectedAppsOnly) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = state.globalSelectedAppsOnly,
                        onCheckedChange = { checked -> onToggleGlobalSelectedAppsOnly(checked) },
                        colors = CheckboxDefaults.colors(
                            checkedColor = palette.primary,
                            uncheckedColor = palette.textMuted,
                            checkmarkColor = Color.White
                        ),
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Туннелировать только выбранные приложения",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (activeNonDirectAppCount > 0) {
                                "Активных приложений в правилах: $activeNonDirectAppCount (остальные → DIRECT)"
                            } else {
                                "Нет активных PROCESS-NAME правил не-DIRECT"
                            },
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.primarySoftBg)
                            .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .clickable { onShowGlobalAppsTooltip() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "?",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                }
            }

            if (state.routingMode == RoutingMode.APPS_ONLY) {
                val context = LocalContext.current
                var showAddAppModal by remember { mutableStateOf(false) }
                var editingAppPkg by remember { mutableStateOf<String?>(null) }
                var showBlacklistTargetPicker by remember { mutableStateOf(false) }

                val appLabelMap = remember(deviceApps) {
                    deviceApps.associate { it.packageName to it.label }
                }
                val appRuleStatuses = remember(rulesYaml) { extractAppRuleStatuses(rulesYaml) }
                val whitelistEntries = remember(appRuleStatuses) {
                    appRuleStatuses.entries.filter { (_, st) ->
                        !st.target.equals("DIRECT", ignoreCase = true) && !st.target.equals("REJECT", ignoreCase = true)
                    }
                }
                val chainHopCandidates = remember(detailedProxyGroups, yamlProxies) {
                    buildList {
                        detailedProxyGroups.filter { it.enabled }.forEach { add(it.name) }
                        yamlProxies.filter { it.enabled }.forEach { add(it.name) }
                        add("ByeDPI")
                        add(TgWsSettings.PROXY_NAME)
                    }.distinct()
                }
                val activeBlacklistTarget = state.appsOnlyProxyTarget.takeIf { it.isNotBlank() }
                    ?: activeGlobalGroup.ifBlank { chainHopCandidates.firstOrNull().orEmpty() }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Переключатель «Белый список» / «Чёрный список»
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(7.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            true to "Чёрный список",
                            false to "Белый список"
                        ).forEach { (isBlacklist, title) ->
                            val selected = state.appsOnlyBlacklist == isBlacklist
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (selected) palette.primary else Color.Transparent)
                                    .clickable {
                                        if (state.appsOnlyBlacklist != isBlacklist) {
                                            CoreState.setAppsOnlyBlacklist(context, isBlacklist)
                                            if (state.running) onRestartVpn()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) Color.White else palette.textPrimary
                                )
                            }
                        }
                    }

                    if (!state.appsOnlyBlacklist) {
                        Text(
                            text = "Только выбранные приложения маршрутизируются через свои прокси / цепочки, всё остальное (сайты и приложения) → DIRECT.",
                            fontSize = 10.sp,
                            color = palette.textSecondary
                        )

                        if (whitelistEntries.isEmpty()) {
                            Text(
                                text = "Список приложений пуст — весь трафик идёт напрямую (DIRECT).",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                whitelistEntries.forEach { (pkg, ruleSt) ->
                                    val label = appLabelMap[pkg] ?: pkg
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 7.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Checkbox(
                                            checked = ruleSt.enabled,
                                            onCheckedChange = { checked ->
                                                val updated = toggleAppRuleInYaml(rulesYaml, pkg, checked)
                                                if (updated != rulesYaml) {
                                                    onMutateRulesYaml(updated, if (checked) "Вкл. прил. $pkg" else "Выкл. прил. $pkg")
                                                    if (state.running) onRestartVpn()
                                                }
                                            },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = palette.primary,
                                                uncheckedColor = palette.textMuted,
                                                checkmarkColor = Color.White
                                            ),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = label,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (ruleSt.enabled) palette.textPrimary else palette.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (label != pkg) {
                                                Text(
                                                    text = pkg,
                                                    fontSize = 9.sp,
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
                                                .background(palette.primarySoftBg)
                                                .border(1.dp, palette.primary.copy(alpha = 0.75f), RoundedCornerShape(5.dp))
                                                .clickable { editingAppPkg = pkg }
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = formatProxyChainDisplay(ruleSt.target),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.primary,
                                                maxLines = 1
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                .clickable {
                                                    val updated = removeAppRuleFromYaml(rulesYaml, pkg)
                                                    if (updated != rulesYaml) {
                                                        onMutateRulesYaml(updated, "Удалено правило $pkg")
                                                        if (state.running) onRestartVpn()
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("✕", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onRequestLoadDeviceApps()
                                showAddAppModal = true
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                        ) {
                            Text(
                                text = "+ Добавить приложение и выбрать прокси / цепочку",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                    } else {
                        Text(
                            text = "Все невыбранные приложения идут через 1 общий прокси (или цепочку), а выбранные ниже приложения-исключения → DIRECT.",
                            fontSize = 10.sp,
                            color = palette.textSecondary
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Прокси / цепочка для невыбранных приложений",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = formatProxyChainDisplay(activeBlacklistTarget.ifBlank { "DIRECT" }),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.primarySoftBg)
                                    .border(1.dp, palette.primary, RoundedCornerShape(6.dp))
                                    .clickable { showBlacklistTargetPicker = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Выбрать ▾",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.primary
                                )
                            }
                        }

                        val excludedPkgs = remember(state.appsOnlyBlacklistPackages, appRuleStatuses) {
                            val fromYamlDirect = appRuleStatuses.entries
                                .filter { (_, st) -> st.enabled && st.target.equals("DIRECT", ignoreCase = true) }
                                .map { it.key }
                            (state.appsOnlyBlacklistPackages + fromYamlDirect).distinct()
                        }

                        if (excludedPkgs.isEmpty()) {
                            Text(
                                text = "Исключений нет — все приложения идут через выбранный прокси.",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                excludedPkgs.forEach { pkg ->
                                    val label = appLabelMap[pkg] ?: pkg
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = label,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (label != pkg) {
                                                Text(
                                                    text = pkg,
                                                    fontSize = 9.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = palette.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Text(
                                            text = "DIRECT",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = palette.textMuted
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                .clickable {
                                                    val nextList = state.appsOnlyBlacklistPackages.filterNot { it == pkg }
                                                    CoreState.setAppsOnlyBlacklistPackages(context, nextList)
                                                    val updatedYaml = removeAppRuleFromYaml(rulesYaml, pkg)
                                                    if (updatedYaml != rulesYaml) {
                                                        onMutateRulesYaml(updatedYaml, "Убрано исключение $pkg")
                                                    }
                                                    if (state.running) onRestartVpn()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("✕", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onRequestLoadDeviceApps()
                                showAddAppModal = true
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                        ) {
                            Text(
                                text = "+ Добавить приложение в чёрный список (DIRECT)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                    }

                    if (showBlacklistTargetPicker) {
                        ProxyChainPickerDialog(
                            title = "Прокси / цепочка (Чёрный список)",
                            subtitle = "Все невыбранные приложения пойдут через этот маршрут",
                            candidates = chainHopCandidates,
                            initialTarget = activeBlacklistTarget,
                            palette = palette,
                            onDismiss = { showBlacklistTargetPicker = false },
                            onConfirm = { target ->
                                showBlacklistTargetPicker = false
                                CoreState.setAppsOnlyProxyTarget(context, target)
                                if (state.running) onRestartVpn()
                            }
                        )
                    }

                    val targetPkgForProxy = editingAppPkg
                    if (targetPkgForProxy != null) {
                        val currentTarget = appRuleStatuses[targetPkgForProxy]?.target ?: activeBlacklistTarget
                        val appLabel = appLabelMap[targetPkgForProxy] ?: targetPkgForProxy
                        ProxyChainPickerDialog(
                            title = appLabel,
                            subtitle = targetPkgForProxy,
                            candidates = (chainHopCandidates + listOf("DIRECT")).distinct(),
                            initialTarget = currentTarget,
                            palette = palette,
                            onDismiss = { editingAppPkg = null },
                            onConfirm = { selectedTarget ->
                                editingAppPkg = null
                                val (updatedYaml, _) = upsertAppRuleInYaml(rulesYaml, targetPkgForProxy, selectedTarget)
                                onMutateRulesYaml(updatedYaml, "$targetPkgForProxy → ${formatProxyChainDisplay(selectedTarget)}")
                                if (state.running) onRestartVpn()
                            }
                        )
                    }

                    if (showAddAppModal) {
                        var appSearch by remember { mutableStateOf("") }
                        var includeSystemApps by remember { mutableStateOf(false) }
                        val filteredApps = remember(deviceApps, appSearch, includeSystemApps) {
                            val q = appSearch.trim().lowercase()
                            deviceApps.filter { item ->
                                (includeSystemApps || !item.isSystem) &&
                                    (q.isEmpty() || item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q))
                            }
                        }
                        AlertDialog(
                            onDismissRequest = { showAddAppModal = false },
                            containerColor = palette.surface,
                            title = {
                                Text(
                                    text = if (!state.appsOnlyBlacklist) "Выберите приложение для прокси" else "Добавить приложение в исключения (DIRECT)",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = appSearch,
                                        onValueChange = { appSearch = it },
                                        placeholder = {
                                            Text(
                                                "Поиск приложения или пакета...",
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { includeSystemApps = !includeSystemApps },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Checkbox(
                                            checked = includeSystemApps,
                                            onCheckedChange = { includeSystemApps = it },
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text("Показывать системные приложения", fontSize = 11.sp, color = palette.textSecondary)
                                    }
                                    if (deviceApps.isEmpty()) {
                                        Text("Загрузка списка приложений...", fontSize = 11.sp, color = palette.textMuted)
                                    } else {
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 320.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            items(filteredApps, key = { it.packageName }) { app ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(palette.editorBg)
                                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                        .clickable {
                                                            showAddAppModal = false
                                                            if (!state.appsOnlyBlacklist) {
                                                                editingAppPkg = app.packageName
                                                            } else {
                                                                val next = (state.appsOnlyBlacklistPackages + app.packageName).distinct()
                                                                CoreState.setAppsOnlyBlacklistPackages(context, next)
                                                                if (state.running) onRestartVpn()
                                                            }
                                                        }
                                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = app.label,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = palette.textPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = app.packageName,
                                                            fontSize = 10.sp,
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
                            },
                            confirmButton = {
                                TextButton(onClick = { showAddAppModal = false }) {
                                    Text("Закрыть")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardThemeAndUpdateSection(
    state: CoreUiState,
    palette: MwPalette,
    updateInfo: ReleaseUpdateInfo?,
    updateStatus: String,
    checkingUpdate: Boolean,
    downloadingUpdate: Boolean,
    downloadProgress: Int,
    downloadProgressText: String = "",
    downloadedApk: File?,
    releaseNotesExpanded: Boolean,
    onToggleReleaseNotesExpanded: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetAccentColorHex: (String) -> Unit = {},
    onSetAccentColorHex2: (String) -> Unit = {},
    onSetAccentGradientEnabled: (Boolean) -> Unit = {},
    onSetAccentButtonsStrength: (Int) -> Unit = {},
    onSetAccentSurfacesStrength: (Int) -> Unit = {},
    onSetUiScalePercent: (Int) -> Unit = {},
    onSetAutoCheckUpdates: (Boolean) -> Unit,
    onShowFullReleaseNotes: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onRunUpdateCheck: () -> Unit,
    onDownloadOrInstall: () -> Unit
) {
    var accentPickerTarget by remember { mutableStateOf(0) } // 0 = скрыт, 1 = Акцент 1, 2 = Акцент 2
    var showAccentAdvanced by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.cardSurfaceBrush, RoundedCornerShape(12.dp))
            .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Оформление",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.editorBg, RoundedCornerShape(8.dp))
                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AppThemeMode.entries.forEach { mode ->
                val selected = state.themeMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selected) palette.secondaryActionBrush else SolidColor(Color.Transparent))
                        .clickable { onSetThemeMode(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.secondaryActionContent else palette.textPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        // Масштабирование интерфейса (65% — 150%, стандарт = 100%) — крупные кнопки − / + и отдельная кнопка сброса
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.editorBg, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Масштаб интерфейса",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Шаг 5% · от 65% до 150%",
                        fontSize = 10.sp,
                        color = palette.textMuted
                    )
                }
                val canResetScale = state.uiScalePercent != 100
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (canResetScale) palette.surface else palette.editorBg)
                        .border(1.dp, if (canResetScale) palette.primary.copy(alpha = 0.6f) else palette.border, RoundedCornerShape(6.dp))
                        .clickable(enabled = canResetScale) { onSetUiScalePercent(100) }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "Сбросить (100%)",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canResetScale) palette.primary else palette.textMuted
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val canDec = state.uiScalePercent > 65
                val canInc = state.uiScalePercent < 150
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (canDec) palette.surface else palette.editorBg)
                        .border(1.dp, if (canDec) palette.primary.copy(alpha = 0.65f) else palette.border, RoundedCornerShape(8.dp))
                        .clickable(enabled = canDec) { onSetUiScalePercent((state.uiScalePercent - 5).coerceIn(65, 150)) },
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
                        .weight(1.1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.softAccentBrush, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.secondaryActionBorderBrush, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${state.uiScalePercent}%",
                        fontSize = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = palette.primarySoftText
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (canInc) palette.surface else palette.editorBg)
                        .border(1.dp, if (canInc) palette.secondary.copy(alpha = 0.65f) else palette.border, RoundedCornerShape(8.dp))
                        .clickable(enabled = canInc) { onSetUiScalePercent((state.uiScalePercent + 5).coerceIn(65, 150)) },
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(65, 75, 85, 100, 115, 130, 150).forEach { presetPct ->
                    val isSel = state.uiScalePercent == presetPct
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSel) palette.secondaryActionBrush else SolidColor(palette.surface))
                            .border(1.dp, if (isSel) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(6.dp))
                            .clickable { onSetUiScalePercent(presetPct) }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${presetPct}%",
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) palette.secondaryActionContent else palette.textSecondary
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = palette.divider)

        val currentAccentNorm = CoreState.normalizeAccentHex(state.accentColorHex)
        val isPresetAccent = ACCENT_COLOR_PRESETS.any { it.hex.equals(currentAccentNorm, ignoreCase = true) }
        val hasCustomNonPresetAccent = currentAccentNorm.isNotBlank() && !isPresetAccent
        val customAccentColor = parseAccentHexOrNull(currentAccentNorm)
        val autoAccentLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Авто (ОС)" else "Авто"

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Акцент 1",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
                Box(
                    modifier = Modifier
                        .background(palette.primarySoftBg, RoundedCornerShape(5.dp))
                        .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (currentAccentNorm.isBlank()) autoAccentLabel else currentAccentNorm,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primarySoftText
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.primarySoftBg)
                    .border(1.dp, palette.primary, RoundedCornerShape(6.dp))
                    .clickable { accentPickerTarget = 1 }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Палитра / HEX",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primarySoftText
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isAutoSelected = currentAccentNorm.isBlank()
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isAutoSelected) palette.primary else palette.editorBg)
                    .border(
                        width = if (isAutoSelected) 2.dp else 1.dp,
                        color = if (isAutoSelected) palette.textPrimary else palette.border,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { onSetAccentColorHex("") }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = autoAccentLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isAutoSelected) palette.primaryContent else palette.textSecondary
                )
            }

            ACCENT_COLOR_PRESETS.forEach { preset ->
                val isSelected = currentAccentNorm.equals(preset.hex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(preset.color)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) palette.textPrimary else palette.border.copy(alpha = 0.6f),
                            shape = CircleShape
                        )
                        .clickable { onSetAccentColorHex(preset.hex) },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Text(
                            text = "✓",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = computeReadableOnColor(preset.color)
                        )
                    }
                }
            }

            if (hasCustomNonPresetAccent && customAccentColor != null) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(customAccentColor)
                        .border(2.5.dp, palette.textPrimary, CircleShape)
                        .clickable { accentPickerTarget = 1 },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "✓",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = computeReadableOnColor(customAccentColor)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(palette.editorBg)
                    .border(1.dp, palette.primary, CircleShape)
                    .clickable { accentPickerTarget = 1 },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.primary
                )
            }
        }

        // Сворачиваемый блок «Расширенные · Второй акцент, градиент и насыщенность»
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.editorBg)
                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                .clickable { showAccentAdvanced = !showAccentAdvanced }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MwVectorIcon(
                    kind = "sliders",
                    color = if (showAccentAdvanced) palette.primary else palette.textSecondary,
                    size = 12.dp
                )
                Text(
                    text = "Расширенные · Второй акцент, градиент и насыщенность",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (showAccentAdvanced) "Свернуть ▴" else "Развернуть ▾",
                fontSize = 10.sp,
                color = palette.primary
            )
        }

        if (showAccentAdvanced) {
        // Второй акцентный цвет (авто-пара или ручной выбор)
        val currentAccent2Norm = CoreState.normalizeAccentHex(state.accentColorHex2)
        val isAutoAccent2 = currentAccent2Norm.isBlank()
        val isPresetAccent2 = ACCENT_COLOR_PRESETS.any { it.hex.equals(currentAccent2Norm, ignoreCase = true) }
        val hasCustomNonPresetAccent2 = currentAccent2Norm.isNotBlank() && !isPresetAccent2
        val customAccent2Color = parseAccentHexOrNull(currentAccent2Norm)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Акцент 2",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
                Box(
                    modifier = Modifier
                        .background(palette.secondarySoftBg, RoundedCornerShape(5.dp))
                        .border(1.dp, palette.secondary.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (isAutoAccent2) "Авто · ${palette.resolvedAccent2Hex}" else currentAccent2Norm,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.secondarySoftText
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.secondarySoftBg)
                    .border(1.dp, palette.secondary, RoundedCornerShape(6.dp))
                    .clickable { accentPickerTarget = 2 }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Палитра / HEX",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.secondarySoftText
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isAutoAccent2) palette.secondaryActionBrush else SolidColor(palette.editorBg))
                    .border(
                        width = if (isAutoAccent2) 2.dp else 1.dp,
                        color = if (isAutoAccent2) palette.textPrimary else palette.border,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { onSetAccentColorHex2("") }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Авто-пара",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isAutoAccent2) palette.secondaryActionContent else palette.textSecondary
                )
            }

            ACCENT_COLOR_PRESETS.forEach { preset ->
                val isSelected = !isAutoAccent2 && currentAccent2Norm.equals(preset.hex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(preset.color)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) palette.textPrimary else palette.border.copy(alpha = 0.6f),
                            shape = CircleShape
                        )
                        .clickable { onSetAccentColorHex2(preset.hex) },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Text(
                            text = "✓",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = computeReadableOnColor(preset.color)
                        )
                    }
                }
            }

            if (hasCustomNonPresetAccent2 && customAccent2Color != null) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(customAccent2Color)
                        .border(2.5.dp, palette.textPrimary, CircleShape)
                        .clickable { accentPickerTarget = 2 },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "✓",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = computeReadableOnColor(customAccent2Color)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(palette.editorBg)
                    .border(1.dp, palette.secondary, CircleShape)
                    .clickable { accentPickerTarget = 2 },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.secondary
                )
            }
        }

        // Отдельная функция «Градиент акцентов» + превью направлений
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.editorBg, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Градиент акцентов",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (state.accentGradientEnabled) {
                            "Главные кнопки и вкладки: ↙→↗ · Подвкладки, чипы и шапки: ↖→↘"
                        } else {
                            "Выкл: ровные цвета — цвет 1 для главных кнопок, цвет 2 для подвкладок"
                        },
                        fontSize = 10.sp,
                        color = palette.textMuted
                    )
                }
                Switch(
                    checked = state.accentGradientEnabled,
                    onCheckedChange = { onSetAccentGradientEnabled(it) }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.primaryActionBrush, RoundedCornerShape(7.dp))
                        .border(1.dp, palette.primaryActionBorderBrush, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.accentGradientEnabled) "↙ → ↗ Кнопки" else "Цвет 1",
                        fontSize = 10.5.sp,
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
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.accentGradientEnabled) "↖ → ↘ Вкладки" else "Цвет 2",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.secondaryActionContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.editorBg, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Ползунок 1: Влияние на кнопки и акценты
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Влияние на кнопки и акценты",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(0, 25, 50, 75, 100).forEach { presetPct ->
                            val isPctSelected = state.accentButtonsStrength == presetPct
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isPctSelected) palette.secondaryActionBrush else SolidColor(palette.surface))
                                    .border(1.dp, if (isPctSelected) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(5.dp))
                                    .clickable { onSetAccentButtonsStrength(presetPct) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${presetPct}%",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPctSelected) palette.secondaryActionContent else palette.textMuted
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .background(palette.primarySoftBg, RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${state.accentButtonsStrength}%",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = palette.primarySoftText
                            )
                        }
                    }
                }
                Text(
                    text = "0% — нейтральные серые тона, 100% — насыщенный цвет кнопок и вкладок",
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
                Slider(
                    value = state.accentButtonsStrength.toFloat(),
                    onValueChange = { onSetAccentButtonsStrength(it.roundToInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = palette.primary,
                        activeTrackColor = palette.primary,
                        inactiveTrackColor = palette.border
                    )
                )
            }

            HorizontalDivider(color = palette.divider)

            // Ползунок 2: Влияние на фоны и рамки
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Влияние на фоны и рамки",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(0, 25, 50, 75, 100).forEach { presetPct ->
                            val isPctSelected = state.accentSurfacesStrength == presetPct
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isPctSelected) palette.secondaryActionBrush else SolidColor(palette.surface))
                                    .border(1.dp, if (isPctSelected) palette.secondaryActionBorderBrush else SolidColor(palette.border), RoundedCornerShape(5.dp))
                                    .clickable { onSetAccentSurfacesStrength(presetPct) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${presetPct}%",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPctSelected) palette.secondaryActionContent else palette.textMuted
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .background(palette.secondarySoftBg, RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${state.accentSurfacesStrength}%",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = palette.secondarySoftText
                            )
                        }
                    }
                }
                Text(
                    text = "0% — чистый белый/серый/чёрный, 100% — глубокая окраска карточек, фонов и рамок",
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
                Slider(
                    value = state.accentSurfacesStrength.toFloat(),
                    onValueChange = { onSetAccentSurfacesStrength(it.roundToInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = palette.secondary,
                        activeTrackColor = palette.secondary,
                        inactiveTrackColor = palette.border
                    )
                )
            }

            if (state.accentButtonsStrength != CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH ||
                state.accentSurfacesStrength != CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH ||
                state.accentColorHex2.isNotBlank() ||
                !state.accentGradientEnabled
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                onSetAccentColorHex2("")
                                onSetAccentGradientEnabled(true)
                                onSetAccentButtonsStrength(CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH)
                                onSetAccentSurfacesStrength(CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Сбросить цвета и градиент по умолчанию",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }
        }
    }

    if (accentPickerTarget != 0) {
        val isPickingSecond = accentPickerTarget == 2
        AccentColorPickerDialog(
            initialHex = if (isPickingSecond) state.accentColorHex2.ifBlank { palette.resolvedAccent2Hex } else state.accentColorHex,
            fallbackColor = if (isPickingSecond) palette.secondary else palette.primary,
            palette = palette,
            dialogTitle = if (isPickingSecond) "Выбор второго акцентного цвета" else "Выбор основного акцентного цвета",
            autoResetLabel = if (isPickingSecond) "Авто-пара" else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Авто (ОС)" else "Авто (сброс)",
            onDismiss = { accentPickerTarget = 0 },
            onResetAuto = {
                if (isPickingSecond) onSetAccentColorHex2("") else onSetAccentColorHex("")
                accentPickerTarget = 0
            },
            onApply = { selectedHex ->
                if (isPickingSecond) onSetAccentColorHex2(selectedHex) else onSetAccentColorHex(selectedHex)
                accentPickerTarget = 0
            }
        )
    }

    val directUrl = updateInfo?.releasePageUrl?.takeIf { it.isNotBlank() } ?: UpdateManager.latestReleaseFallbackUrl
    val hasNewVersion = updateInfo?.isNewer == true || downloadedApk != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Автообновление",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSetAutoCheckUpdates(!state.autoCheckUpdates) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Checkbox(
                    checked = state.autoCheckUpdates,
                    onCheckedChange = { onSetAutoCheckUpdates(it) },
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Авто (6 ч)",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
        }
        Text(updateStatus, fontSize = 12.sp, color = palette.textSecondary)

        val notesPreview = updateInfo?.releaseNotes?.trim().orEmpty()
        if (notesPreview.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { onToggleReleaseNotesExpanded() }
                        .padding(vertical = 1.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Описание релиза ${updateInfo?.latestTag?.takeIf { it.isNotBlank() } ?: ""}".trim(),
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (releaseNotesExpanded) palette.surface else palette.primarySoftBg)
                                .border(
                                    1.dp,
                                    if (releaseNotesExpanded) palette.border else palette.primary,
                                    RoundedCornerShape(5.dp)
                                )
                                .clickable { onToggleReleaseNotesExpanded() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (releaseNotesExpanded) "Свернуть ▴" else "Развернуть ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (releaseNotesExpanded) palette.textSecondary else palette.primary,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.primarySoftBg)
                                .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                                .clickable { onShowFullReleaseNotes() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Читать полностью ⤢",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (releaseNotesExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        MarkdownReleaseNotesText(
                            markdown = notesPreview,
                            palette = palette,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (downloadingUpdate) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                LinearProgressIndicator(
                    progress = { downloadProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                if (downloadProgressText.isNotBlank()) {
                    Text(
                        text = downloadProgressText,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primary
                    )
                }
            }
        }

        Text(
            text = directUrl,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.primary,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(palette.editorBg)
                .border(1.dp, palette.divider, RoundedCornerShape(6.dp))
                .combinedClickable(
                    onClick = { onOpenUrl(directUrl) },
                    onLongClick = { onCopyUrl(directUrl) }
                )
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                enabled = !checkingUpdate && !downloadingUpdate,
                onClick = onRunUpdateCheck,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
            ) {
                Text(
                    text = if (checkingUpdate) "Проверка..." else "Проверить",
                    fontSize = 13.sp,
                    color = palette.textPrimary,
                    maxLines = 1
                )
            }

            if (hasNewVersion) {
                val readyApk = downloadedApk
                Button(
                    enabled = !downloadingUpdate && !checkingUpdate,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (readyApk != null) palette.success else palette.primary,
                        contentColor = if (readyApk != null) Color.White else palette.primaryContent
                    ),
                    onClick = onDownloadOrInstall,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                ) {
                    Text(
                        text = when {
                            downloadingUpdate -> "$downloadProgress%"
                            readyApk != null -> "Установить APK"
                            else -> "Скачать и установить"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (readyApk != null) Color.White else palette.primaryContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                OutlinedButton(
                    onClick = { onCopyUrl(directUrl) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                ) {
                    Text(
                        text = "Копировать ссылку",
                        fontSize = 12.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        HorizontalDivider(color = palette.divider)

        AndroidEmbeddedComponentsCard(
            palette = palette,
            onOpenUrl = onOpenUrl
        )
    }
}

private data class AndroidComponentVersionRow(
    val id: String,
    val title: String,
    val installedVersion: String,
    val repo: String,
    val latestVersion: String = "",
    val hasUpdate: Boolean = false,
    val checked: Boolean = false
)

@Composable
private fun AndroidEmbeddedComponentsCard(
    palette: MwPalette,
    onOpenUrl: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var rows by remember {
        mutableStateOf(
            listOf(
                AndroidComponentVersionRow("mihomo", "Mihomo (libmwcore)", "1.19.35", "MetaCubeX/mihomo"),
                AndroidComponentVersionRow("byedpi", "ByeDPI (libciadpi)", "0.17.3", "hufrea/byedpi"),
                AndroidComponentVersionRow("tgws", "TG-WS Proxy", "1.12.0", "Flowseal/tg-ws-proxy"),
                AndroidComponentVersionRow("pwdtt", "WDTT-Plus (TARVIS)", "22", "Ivan4537/WDTT-Plus")
            )
        )
    }
    var checking by remember { mutableStateOf(false) }
    var statusErr by remember { mutableStateOf("") }

    fun compareSemver(a: String, b: String): Int {
        val pa = a.removePrefix("v").removePrefix("V").split(".").mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val pb = b.removePrefix("v").removePrefix("V").split(".").mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val d = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Компоненты и модули",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.editorBg)
                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                    .clickable(enabled = !checking) {
                        checking = true
                        statusErr = ""
                        scope.launch {
                            val updated = withContext(Dispatchers.IO) {
                                rows.map { item ->
                                    runCatching {
                                        val conn = java.net.URL("https://api.github.com/repos/${item.repo}/releases/latest")
                                            .openConnection() as java.net.HttpURLConnection
                                        conn.connectTimeout = 6000
                                        conn.readTimeout = 6000
                                        conn.setRequestProperty("Accept", "application/vnd.github+json")
                                        conn.setRequestProperty("User-Agent", "mwExtendedRoutes")
                                        val code = conn.responseCode
                                        if (code in 200..299) {
                                            val body = conn.inputStream.bufferedReader().use { it.readText() }
                                            val tag = org.json.JSONObject(body).optString("tag_name", "").trim()
                                            val cleanLatest = Regex("""(\d+\.\d+(?:\.\d+)?)""").find(tag)?.groupValues?.getOrNull(1)
                                                ?: tag.removePrefix("v").removePrefix("V")
                                            item.copy(
                                                latestVersion = cleanLatest,
                                                hasUpdate = cleanLatest.isNotBlank() && compareSemver(cleanLatest, item.installedVersion) > 0,
                                                checked = true
                                            )
                                        } else {
                                            item
                                        }
                                    }.getOrElse { item }
                                }
                            }
                            if (updated.none { it.checked }) {
                                statusErr = "Не удалось связаться с GitHub API"
                            }
                            rows = updated
                            checking = false
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (checking) "Проверка…" else "Проверить компоненты",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
            }
        }
        if (statusErr.isNotBlank()) {
            Text(statusErr, fontSize = 10.5.sp, color = palette.warning)
        }
        rows.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(palette.editorBg)
                    .border(1.dp, if (item.hasUpdate) palette.warning.copy(alpha = 0.65f) else palette.divider, RoundedCornerShape(7.dp))
                    .clickable { onOpenUrl("https://github.com/${item.repo}/releases") }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(item.title, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                    Text("Встроен: v${item.installedVersion}", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                }
                Text(
                    text = when {
                        item.hasUpdate -> "Доступна v${item.latestVersion} ↗"
                        item.checked -> "✓ Актуально"
                        else -> "Релизы ↗"
                    },
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (item.hasUpdate) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        item.hasUpdate -> palette.warning
                        item.checked -> palette.success
                        else -> palette.primary
                    }
                )
            }
        }
        Text(
            text = "Встроенные модули на Android обновляются вместе с релизом приложения.",
            fontSize = 10.sp,
            color = palette.textMuted
        )
    }
}

@Composable
private fun DashboardInlineProxiesCard(
    state: CoreUiState,
    palette: MwPalette,
    expanded: Boolean,
    proxiesBlockExpanded: Boolean,
    proxiesStandaloneExpanded: Boolean,
    proxiesGroupsExpanded: Boolean,
    enabledProxyItems: Int,
    totalProxyItems: Int,
    activeProxyGroupPreview: List<String>,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    nonPwdttYamlProxies: List<ProxyYamlEntry>,
    pwdttProfiles: List<PwdttProfile>,
    liveProxies: LiveProxiesSnapshot,
    liveGroupsByName: Map<String, LiveProxyGroupInfo>,
    liveGroupsExpanded: Boolean,
    proxyDelays: Map<String, Int>,
    pingingAll: Boolean,
    pingingProxies: Set<String>,
    rulesYaml: String,
    expandedRulesGroupName: String?,
    unifiedLinkInput: String,
    onToggleCardExpanded: () -> Unit,
    onToggleAddFormExpanded: () -> Unit,
    onToggleStandaloneExpanded: (Boolean) -> Unit,
    onToggleGroupsExpanded: (Boolean) -> Unit,
    onToggleLiveGroupsExpanded: () -> Unit,
    onPingAll: () -> Unit,
    onPingProxy: (String) -> Unit,
    onLinkInputChange: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onScanQr: () -> Unit,
    onSubmitLink: () -> Unit,
    onSubmitDirectLink: (String) -> Unit,
    onAddManualProxy: () -> Unit,
    onOpenGroupsManager: () -> Unit,
    onSelectLiveNode: (String, String) -> Unit,
    onRefreshLiveProxies: () -> Unit,
    onExpandedRulesGroupChange: (String?) -> Unit,
    onCreateGroup: () -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onToggleGroup: (String, Boolean) -> Unit,
    onCopyProxyLink: (ProxyYamlEntry) -> Unit,
    onShowProxyQr: (ProxyYamlEntry) -> Unit,
    onEditProxy: (ProxyYamlEntry) -> Unit,
    onDeleteProxy: (ProxyYamlEntry) -> Unit,
    onToggleProxy: (ProxyYamlEntry, Boolean) -> Unit,
    onEditPwdtt: (PwdttProfile) -> Unit,
    onTogglePwdtt: (PwdttProfile, Boolean) -> Unit,
    onHint: (String) -> Unit,
    onMutateRulesYaml: (String, String) -> Unit
) {
    var activeSubTab by remember { mutableIntStateOf(0) } // 0 = Прокси, 1 = WDTT-Plus, 2 = Группы
    val activeProxyNames = remember(nonPwdttYamlProxies, pwdttProfiles) {
        nonPwdttYamlProxies.filter { it.enabled }.map { it.name } +
            pwdttProfiles.filter { it.enabled }.map { it.proxyName }
    }
    val enabledYamlCount = remember(nonPwdttYamlProxies) { nonPwdttYamlProxies.count { it.enabled } }
    val enabledWdttCount = remember(pwdttProfiles) { pwdttProfiles.count { it.enabled } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, if (expanded) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .clickable(onClick = onToggleCardExpanded)
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MwVectorIcon(kind = "sliders", color = palette.primary, size = 13.dp)
                    Text(
                        text = "Прокси и подключения ($enabledProxyItems/$totalProxyItems)",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!expanded) {
                    val previewText = when {
                        activeProxyNames.isNotEmpty() -> activeProxyNames.take(3).joinToString(", ") +
                            if (activeProxyNames.size > 3) " (+${activeProxyNames.size - 3})" else ""
                        activeProxyGroupPreview.isNotEmpty() -> activeProxyGroupPreview.take(3).joinToString(", ")
                        else -> "Прокси: $enabledYamlCount · WDTT: $enabledWdttCount · Групп: ${activeProxyGroupPreview.size}/${detailedProxyGroups.size}"
                    }
                    Text(
                        text = previewText,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.primarySoftBg)
                        .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                        .clickable {
                            if (!expanded) onToggleCardExpanded()
                            if (!proxiesBlockExpanded) onToggleAddFormExpanded()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("+ Доб.", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.primary, maxLines = 1, softWrap = false)
                }
                Text(
                    text = if (expanded) "Свернуть ▴" else "Развернуть ▾",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Все узлы: $enabledProxyItems/$totalProxyItems · Групп: ${activeProxyGroupPreview.size}/${detailedProxyGroups.size}",
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable(enabled = !pingingAll, onClick = onPingAll)
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MwVectorIcon(kind = "bolt", color = palette.primary, size = 11.dp)
                        Text(
                            text = if (pingingAll) "Пинг…" else "Пинг всех",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (proxiesBlockExpanded) palette.primarySoftBg else palette.editorBg)
                            .border(1.dp, if (proxiesBlockExpanded) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable(onClick = onToggleAddFormExpanded)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (proxiesBlockExpanded) "Скрыть ▴" else "+ Добавить",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (proxiesBlockExpanded) {
                DashboardAddProxyPanel(
                    palette = palette,
                    unifiedLinkInput = unifiedLinkInput,
                    groupsCount = detailedProxyGroups.size,
                    onLinkInputChange = onLinkInputChange,
                    onPasteFromClipboard = onPasteFromClipboard,
                    onScanQr = onScanQr,
                    onSubmitLink = onSubmitLink,
                    onAddManualProxy = onAddManualProxy,
                    onOpenGroupsManager = onOpenGroupsManager
                )
            }

            // Сегментированная навигация внутри карточки: Прокси | WDTT-Plus | Группы
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    Triple(0, "Прокси", "$enabledYamlCount/${nonPwdttYamlProxies.size}"),
                    Triple(1, "WDTT-Plus", "$enabledWdttCount/${pwdttProfiles.size}"),
                    Triple(2, "Группы", "${activeProxyGroupPreview.size}/${detailedProxyGroups.size}")
                ).forEach { (idx, label, countText) ->
                    val sel = activeSubTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) palette.primary else Color.Transparent)
                            .clickable { activeSubTab = idx }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$label ($countText)",
                            fontSize = 10.5.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) palette.primaryContent else palette.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (state.running && liveProxies.groups.isNotEmpty() && activeSubTab == 2) {
                LiveProxyGroupsCard(
                    palette = palette,
                    groups = liveProxies.groups,
                    delays = proxyDelays,
                    expanded = liveGroupsExpanded,
                    onToggleExpanded = onToggleLiveGroupsExpanded,
                    onSelectNode = onSelectLiveNode,
                    onRefreshGroups = onRefreshLiveProxies
                )
            }

            when (activeSubTab) {
                0 -> {
                    DashboardStandaloneProxiesSection(
                        palette = palette,
                        expanded = true,
                        proxiesBlockExpanded = true,
                        nonPwdttYamlProxies = nonPwdttYamlProxies,
                        rulesYaml = rulesYaml,
                        proxyDelays = proxyDelays,
                        pingingProxies = pingingProxies,
                        onToggleExpanded = onToggleStandaloneExpanded,
                        onPingProxy = onPingProxy,
                        onCopyLink = onCopyProxyLink,
                        onShowQr = onShowProxyQr,
                        onEditProxy = onEditProxy,
                        onDeleteProxy = onDeleteProxy,
                        onToggleProxy = onToggleProxy,
                        embeddedInTabs = true
                    )
                }
                1 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (pwdttProfiles.isEmpty()) {
                            Text(
                                text = "Профили WDTT (TARVIS) ещё не добавлены. Нажмите верхнюю кнопку «+ Доб.» и вставьте ссылку wdtt:// или tarvis:// (VK Teams работает без хешей звонка).",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        } else {
                            pwdttProfiles.forEach { profile ->
                                val rulesCount = remember(rulesYaml, profile.proxyName) {
                                    ProxyLinkParser.extractRulesForConnection(rulesYaml, profile.proxyName, emptyList()).size
                                }
                                DashboardPwdttProfileRow(
                                    profile = profile,
                                    palette = palette,
                                    proxiesBlockExpanded = true,
                                    rulesCount = rulesCount,
                                    delayMs = proxyDelays[profile.proxyName],
                                    isTestingDelay = profile.proxyName in pingingProxies,
                                    onPing = { onPingProxy(profile.proxyName) },
                                    onEdit = { onEditPwdtt(profile) },
                                    onDelete = {},
                                    onToggleEnabled = { checked -> onTogglePwdtt(profile, checked) }
                                )
                            }
                        }
                    }
                }
                else -> {
                    DashboardProxyGroupsSection(
                        state = state,
                        palette = palette,
                        expanded = true,
                        detailedProxyGroups = detailedProxyGroups,
                        activeProxyGroupPreview = activeProxyGroupPreview,
                        liveGroupsByName = liveGroupsByName,
                        proxyDelays = proxyDelays,
                        rulesYaml = rulesYaml,
                        expandedRulesGroupName = expandedRulesGroupName,
                        onToggleExpanded = onToggleGroupsExpanded,
                        onExpandedRulesGroupChange = onExpandedRulesGroupChange,
                        onCreateGroup = onCreateGroup,
                        onEditGroup = onEditGroup,
                        onToggleGroup = onToggleGroup,
                        onRefreshLiveProxies = onRefreshLiveProxies,
                        onHint = onHint,
                        onMutateRulesYaml = onMutateRulesYaml,
                        embeddedInTabs = true
                    )
                }
            }
        }
    }
}

@Composable
private fun AccentColorPickerDialog(
    initialHex: String,
    fallbackColor: Color,
    palette: MwPalette,
    dialogTitle: String = "Выбор акцентного цвета",
    autoResetLabel: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Авто (ОС)" else "Авто (сброс)",
    onDismiss: () -> Unit,
    onResetAuto: () -> Unit,
    onApply: (String) -> Unit
) {
    val startColor = remember(initialHex, fallbackColor) {
        parseAccentHexOrNull(initialHex) ?: fallbackColor
    }
    val initialHsv = remember(startColor) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(startColor.toArgb(), it) }
    }
    var hue by remember { mutableStateOf(initialHsv[0].coerceIn(0f, 360f)) }
    var sat by remember { mutableStateOf(initialHsv[1].coerceIn(0f, 1f)) }
    var value by remember { mutableStateOf(initialHsv[2].coerceIn(0f, 1f)) }
    var hexInput by remember { mutableStateOf(formatColorToHex(startColor)) }
    var hexInvalid by remember { mutableStateOf(false) }

    val previewColor = remember(hue, sat, value) {
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    }
    val previewHex = remember(previewColor) { formatColorToHex(previewColor) }
    val previewOnColor = remember(previewColor) { computeReadableOnColor(previewColor) }
    val previewSoftBg = remember(previewColor, palette.isDark, palette.surface) {
        if (palette.isDark) {
            blendColors(palette.surface, previewColor, 0.24f)
        } else {
            blendColors(Color.White, previewColor, 0.14f)
        }
    }
    val previewSoftText = remember(previewColor, palette.isDark) {
        deriveAccentSoftText(previewColor, palette.isDark)
    }

    fun applyHsv(newH: Float, newS: Float, newV: Float) {
        val h = newH.coerceIn(0f, 360f)
        val s = newS.coerceIn(0f, 1f)
        val v = newV.coerceIn(0f, 1f)
        hue = h
        sat = s
        value = v
        val c = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
        hexInput = formatColorToHex(c)
        hexInvalid = false
    }

    val hueRainbow = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }

    CompactModalDialog(
        title = dialogTitle,
        palette = palette,
        onDismiss = onDismiss,
        footer = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onResetAuto,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = autoResetLabel,
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Отмена", fontSize = 12.sp, color = palette.textSecondary)
                    }
                    Button(
                        enabled = !hexInvalid,
                        onClick = { onApply(previewHex) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = previewColor,
                            contentColor = previewOnColor
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Применить",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = previewOnColor
                        )
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 2D палитра: Насыщенность (X) × Яркость (Y)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            applyHsv(hue, offset.x / w, 1f - (offset.y / h))
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            applyHsv(hue, change.position.x / w, 1f - (change.position.y / h))
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pureHue = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHue)))
                    drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))

                    val cx = (sat * size.width).coerceIn(0f, size.width)
                    val cy = ((1f - value) * size.height).coerceIn(0f, size.height)
                    val r = 9.dp.toPx()
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.65f),
                        radius = r + 1.5.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        color = previewColor,
                        radius = r - 1.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Полоса оттенка (Hue 0°..360°)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            applyHsv((offset.x / w).coerceIn(0f, 1f) * 360f, sat, value)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            applyHsv((change.position.x / w).coerceIn(0f, 1f) * 360f, sat, value)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(brush = Brush.horizontalGradient(hueRainbow))
                    val thumbX = ((hue / 360f) * size.width).coerceIn(10.dp.toPx(), (size.width - 10.dp.toPx()).coerceAtLeast(10.dp.toPx()))
                    val center = Offset(thumbX, size.height / 2f)
                    val thumbR = (size.height / 2f) - 2.dp.toPx()
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.55f),
                        radius = thumbR + 1.dp.toPx(),
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        color = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))),
                        radius = (thumbR - 2.dp.toPx()).coerceAtLeast(2f),
                        center = center
                    )
                    drawCircle(
                        color = Color.White,
                        radius = thumbR,
                        center = center,
                        style = Stroke(width = 2.2.dp.toPx())
                    )
                }
            }

            // Живой предпросмотр: кнопка, бейдж и HSV-параметры
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.divider, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(previewColor)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "Кнопка",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = previewOnColor
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(previewSoftBg)
                        .border(1.dp, previewColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "Бейдж",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = previewSoftText
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "H:${hue.roundToInt()}° S:${(sat * 100).roundToInt()}% V:${(value * 100).roundToInt()}%",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted
                )
            }

            // Ручной ввод HEX-кода цвета
            OutlinedTextField(
                value = hexInput,
                onValueChange = { raw ->
                    val filtered = raw
                        .uppercase(Locale.US)
                        .filterIndexed { idx, ch ->
                            (ch == '#' && idx == 0) || ch in "0123456789ABCDEF"
                        }
                        .take(9)
                    hexInput = filtered
                    val parsed = parseAccentHexOrNull(filtered)
                    if (parsed != null) {
                        val hsv = FloatArray(3)
                        android.graphics.Color.colorToHSV(parsed.toArgb(), hsv)
                        hue = hsv[0].coerceIn(0f, 360f)
                        sat = hsv[1].coerceIn(0f, 1f)
                        value = hsv[2].coerceIn(0f, 1f)
                        hexInvalid = false
                    } else {
                        hexInvalid = true
                    }
                },
                label = { Text("HEX-код цвета (#RRGGBB или #RGB)", fontSize = 11.sp) },
                placeholder = { Text("#2563EB", fontSize = 12.sp, fontFamily = FontFamily.Monospace) },
                singleLine = true,
                isError = hexInvalid,
                textStyle = TextStyle(
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                ),
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(previewColor)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (hexInvalid) {
                Text(
                    text = "Введите 3 или 6 HEX-символов, например #10B981 или #0AF",
                    fontSize = 10.sp,
                    color = palette.danger
                )
            }

            // Быстрые пресеты внутри палитры
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ACCENT_COLOR_PRESETS.forEach { preset ->
                    val selected = previewHex.equals(preset.hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(preset.color)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) palette.textPrimary else palette.border.copy(alpha = 0.6f),
                                shape = CircleShape
                            )
                            .clickable {
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(preset.color.toArgb(), hsv)
                                applyHsv(hsv[0], hsv[1], hsv[2])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Text(
                                text = "✓",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = computeReadableOnColor(preset.color)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardPendingWdttModal(
    palette: MwPalette,
    parsedWdtt: ParsedWdttLink,
    rawWdtt: String,
    pendingWdttIsFirst: Boolean,
    pendingWdttName: String,
    pendingWdttHashes: String,
    pwdttProfiles: List<PwdttProfile>,
    onNameChange: (String) -> Unit,
    onHashesChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (previewName: String, parsedHashesList: List<String>) -> Unit
) {
    val previewName = if (pendingWdttIsFirst) {
        PwdttPrefs.DEFAULT_FIRST_PROXY_NAME
    } else {
        ProxyLinkParser.sanitizeProxyName(pendingWdttName)
    }
    val previewPort = if (pendingWdttIsFirst) {
        PwdttPrefs.DEFAULT_FIRST_PORT
    } else {
        val existingPort = pwdttProfiles.firstOrNull {
            it.proxyName.equals(previewName, ignoreCase = true)
        }?.localPort
        existingPort ?: PwdttPrefs.nextAvailablePort(pwdttProfiles)
    }
    val parsedHashesList = PwdttPrefs.parseHashesInput(pendingWdttHashes)
    CompactModalDialog(
        title = if (pendingWdttIsFirst) "Настройка WDTT (TARVIS)" else "Новое подключение WDTT",
        palette = palette,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                enabled = previewName.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = { onConfirm(previewName, parsedHashesList) }
            ) {
                Text("Добавить", color = Color.White)
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Сервер: ${parsedWdtt.peerAddr}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary
            )
            if (!pendingWdttIsFirst) {
                OutlinedTextField(
                    value = pendingWdttName,
                    onValueChange = onNameChange,
                    singleLine = true,
                    label = { Text("Имя прокси", fontSize = 12.sp) },
                    placeholder = { Text("Например: WDTT-2", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                text = "Прокси: ${previewName.ifEmpty { "..." }} · 127.0.0.1:$previewPort (без proxy-group)",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.primary
            )
            OutlinedTextField(
                value = pendingWdttHashes,
                onValueChange = onHashesChange,
                label = { Text("VK-хеши звонков (необязательно для VK Teams)", fontSize = 11.sp) },
                placeholder = { Text("Оставьте пустым для VK Teams или вставьте хеши", fontSize = 11.sp) },
                minLines = 1,
                maxLines = 3,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )
            if (parsedHashesList.isEmpty()) {
                Text(
                    text = "Без хешей будет включён гостевой режим VK Teams (WDTT-Plus).",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun DashboardEditPwdttModal(
    context: Context,
    palette: MwPalette,
    editingProfile: PwdttProfile,
    editPwdttLink: String,
    editPwdttDeviceId: String,
    editPwdttPort: String,
    editPwdttHashes: String,
    editPwdttObfs: String,
    editPwdttTurnTcp: Boolean,
    editPwdttWorkers: String,
    editPwdttVkTeams: Boolean,
    editPwdttTurnSni: String,
    delayMs: Int?,
    isTestingDelay: Boolean,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onLinkChange: (String) -> Unit,
    onDeviceIdChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onHashesChange: (String) -> Unit,
    onObfsChange: (String) -> Unit,
    onTurnTcpChange: (Boolean) -> Unit,
    onWorkersChange: (String) -> Unit,
    onVkTeamsChange: (Boolean) -> Unit,
    onTurnSniChange: (String) -> Unit,
    onPing: () -> Unit,
    onCopyLink: () -> Unit,
    onCopyDeviceId: () -> Unit,
    onShowQr: () -> Unit,
    onRestoreWorkingPair: () -> Unit,
    onDelete: () -> Unit,
    onToggleGroup: (String, Boolean) -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onCreateGroup: () -> Unit,
    onMutateRulesYaml: (String, String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (nextHashes: List<String>, workersNum: Int, nextPort: Int, cleanLink: String, cleanDeviceId: String) -> Unit
) {
    val nextHashes = PwdttPrefs.parseHashesInput(editPwdttHashes)
    val portNumPreview = editPwdttPort.toIntOrNull()
    val portCollisionWarn = portNumPreview == 10809
    val hasSavedWorkingPair = editingProfile.lastWorkingLink.isNotBlank() && editingProfile.lastWorkingDeviceId.isNotBlank()
    val currentDiffersFromWorking = hasSavedWorkingPair && (
        editPwdttLink.trim() != editingProfile.lastWorkingLink.trim() ||
            editPwdttDeviceId.trim() != editingProfile.lastWorkingDeviceId.trim()
    )
    val knownDevForTypedLink = remember(editPwdttLink) {
        PwdttPrefs.lookupWorkingDeviceId(context, editPwdttLink.trim())
    }
    val pingLabel = when {
        isTestingDelay -> "Пинг…"
        delayMs == null -> "Пинг"
        delayMs < 0 -> "Нет ответа"
        else -> "Пинг ${delayMs}ms"
    }
    CompactModalDialog(
        title = "WDTT: ${editingProfile.proxyName}",
        palette = palette,
        fillHeightFraction = 0.90f,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDelete) {
                Text("Удалить", fontSize = 12.sp, color = palette.danger)
            }
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                enabled = editPwdttVkTeams || nextHashes.isNotEmpty() || editPwdttLink.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = {
                    val workersNum = PwdttPrefs.normalizeWorkers(editPwdttWorkers.toIntOrNull() ?: 18)
                    val safePort = (portNumPreview ?: editingProfile.localPort).coerceIn(1024, 65535)
                    onSave(nextHashes, workersNum, safePort, editPwdttLink.trim(), editPwdttDeviceId.trim())
                }
            ) {
                Text("Сохранить", color = Color.White)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "127.0.0.1:${editingProfile.localPort} · ${editingProfile.peerAddr}",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted
            )
            // Быстрые действия (Пинг, Ссылка, QR) внутри шестерёнки
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onPing,
                    enabled = !isTestingDelay,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1.1f).height(32.dp)
                ) {
                    Text(pingLabel, fontSize = 10.5.sp, color = palette.primary, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onCopyLink,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) {
                    Text("Ссылка", fontSize = 10.5.sp, color = palette.textPrimary, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onShowQr,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(0.75f).height(32.dp)
                ) {
                    Text("QR", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.primary, maxLines = 1, softWrap = false)
                }
            }
            Text(
                text = "⚠ Рекомендуется использовать разные WDTT-ссылки для разных устройств. Общий device_id (из единого конфига) стабильно работает только по очереди.",
                fontSize = 10.sp,
                color = palette.warning,
                lineHeight = 13.sp
            )
            if (hasSavedWorkingPair) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.success.copy(alpha = 0.40f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Сохранена рабочая пара",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.success
                        )
                        Text(
                            text = editingProfile.lastWorkingDeviceId,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (currentDiffersFromWorking) {
                        OutlinedButton(
                            onClick = onRestoreWorkingPair,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Вернуть пару", fontSize = 10.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            OutlinedTextField(
                value = editPwdttLink,
                onValueChange = onLinkChange,
                singleLine = true,
                label = { Text("Ссылка wdtt://connect?... или tarvis://connect?...", fontSize = 10.sp) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = palette.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = editPwdttDeviceId,
                onValueChange = { onDeviceIdChange(it.trim()) },
                singleLine = true,
                label = { Text("device_id (можно указать вручную)", fontSize = 10.sp) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = palette.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onCopyDeviceId,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(30.dp)
                ) {
                    Text("Копировать ID", fontSize = 10.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { onDeviceIdChange(java.util.UUID.randomUUID().toString()) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(30.dp)
                ) {
                    Text("Новый ID", fontSize = 10.sp, maxLines = 1, softWrap = false)
                }
            }
            if (knownDevForTypedLink.isNotBlank() && knownDevForTypedLink != editPwdttDeviceId.trim()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Найден device_id для ссылки: $knownDevForTypedLink",
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = { onDeviceIdChange(knownDevForTypedLink) }) {
                        Text("Подставить", fontSize = 10.sp)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onVkTeamsChange(!editPwdttVkTeams) }
            ) {
                Checkbox(
                    checked = editPwdttVkTeams,
                    onCheckedChange = onVkTeamsChange,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Без аккаунта (VK Teams)", fontSize = 12.sp, color = palette.textPrimary)
            }
            OutlinedTextField(
                value = editPwdttHashes,
                onValueChange = onHashesChange,
                label = { Text("VK-хеши звонков (если без VK Teams)", fontSize = 11.sp) },
                minLines = 2,
                maxLines = 4,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = editPwdttTurnSni,
                onValueChange = onTurnSniChange,
                singleLine = true,
                label = { Text("TURN SNI (опц., например calls.vk.com)", fontSize = 10.5.sp) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = editPwdttPort,
                    onValueChange = { onPortChange(it.filter { ch -> ch.isDigit() }.take(5)) },
                    singleLine = true,
                    label = { Text("SOCKS5 порт", fontSize = 10.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = editPwdttWorkers,
                    onValueChange = { onWorkersChange(it.filter { ch -> ch.isDigit() }.take(3)) },
                    singleLine = true,
                    label = { Text("Ворк. (9–108)", fontSize = 10.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            if (portCollisionWarn) {
                Text(
                    text = "⚠ Порт 10809 обычно занят встроенным ByeDPI — выберите другой (например, 10808).",
                    fontSize = 10.sp,
                    color = palette.warning
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTurnTcpChange(!editPwdttTurnTcp) }
            ) {
                Checkbox(
                    checked = editPwdttTurnTcp,
                    onCheckedChange = onTurnTcpChange,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("TURN TCP/TLS", fontSize = 12.sp, color = palette.textPrimary)
            }
            LinkedProxyGroupsPanel(
                proxyName = editingProfile.proxyName,
                detailedProxyGroups = detailedProxyGroups,
                rulesYaml = rulesYaml,
                palette = palette,
                onToggleGroup = onToggleGroup,
                onEditGroup = onEditGroup,
                onCreateGroup = onCreateGroup
            )
            ConnectionRulesPanel(
                proxyName = editingProfile.proxyName,
                detailedProxyGroups = detailedProxyGroups,
                rulesYaml = rulesYaml,
                palette = palette,
                onMutateRulesYaml = onMutateRulesYaml
            )
        }
    }
}

@Composable
private fun DashboardProxyEditorModal(
    palette: MwPalette,
    proxyEditorOldName: String?,
    proxyEditorYaml: String,
    proxyEditorEnabled: Boolean,
    proxyEditorAutoGroup: Boolean,
    proxyEditorQuickName: String,
    proxyEditorQuickType: String,
    proxyEditorQuickServer: String,
    proxyEditorQuickPort: String,
    delayMs: Int? = null,
    isTestingDelay: Boolean = false,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onYamlChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onAutoGroupChange: (Boolean) -> Unit,
    onQuickFieldsChange: (name: String, type: String, server: String, port: String, builtYaml: String) -> Unit,
    onPingProxy: (String) -> Unit = {},
    onCopyLink: () -> Unit = {},
    onShowQr: () -> Unit = {},
    onToggleGroup: (String, Boolean) -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onCreateGroup: (String) -> Unit,
    onMutateRulesYaml: (String, String) -> Unit,
    onDeleteProxy: (String) -> Unit,
    onSaveProxy: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val isCreating = proxyEditorOldName == null
    val extractedName = ProxyLinkParser.extractFirstNameFromYamlBlock(proxyEditorYaml)
    val pingLabel = when {
        isTestingDelay -> "Пинг…"
        delayMs == null -> "Пинг"
        delayMs < 0 -> "Нет ответа"
        else -> "Пинг ${delayMs}ms"
    }
    CompactModalDialog(
        title = if (isCreating) "Создать прокси вручную" else "Настройки прокси: $proxyEditorOldName",
        palette = palette,
        fillHeightFraction = if (isCreating) null else 0.88f,
        onDismiss = onDismiss,
        footer = {
            if (!isCreating && proxyEditorOldName != null) {
                TextButton(onClick = { onDeleteProxy(proxyEditorOldName) }) {
                    Text("Удалить", fontSize = 12.sp, color = palette.danger)
                }
            }
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                enabled = extractedName.isNotEmpty() && proxyEditorYaml.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = { onSaveProxy(extractedName) }
            ) {
                Text("Сохранить", color = Color.White)
            }
        }
    ) {
        Column(
            modifier = if (isCreating) {
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            } else {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            },
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (!isCreating && proxyEditorOldName != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onPingProxy(proxyEditorOldName) },
                        enabled = !isTestingDelay,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1.1f).height(32.dp)
                    ) {
                        Text(pingLabel, fontSize = 10.5.sp, color = palette.primary, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onCopyLink,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).height(32.dp)
                    ) {
                        Text("Ссылка", fontSize = 10.5.sp, color = palette.textPrimary, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onShowQr,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(0.75f).height(32.dp)
                    ) {
                        Text("QR", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.primary, maxLines = 1, softWrap = false)
                    }
                }
            }
            if (isCreating) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = proxyEditorQuickName,
                        onValueChange = {
                            val built = ProxyLinkParser.buildManualProxyYaml(
                                name = it.ifBlank { "MyProxy" },
                                type = proxyEditorQuickType,
                                server = proxyEditorQuickServer.ifBlank { "127.0.0.1" },
                                port = proxyEditorQuickPort.toIntOrNull() ?: 1080
                            )
                            onQuickFieldsChange(it, proxyEditorQuickType, proxyEditorQuickServer, proxyEditorQuickPort, built)
                        },
                        singleLine = true,
                        label = { Text("Имя", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = proxyEditorQuickPort,
                        onValueChange = { rawP ->
                            val digits = rawP.filter { it.isDigit() }.take(5)
                            val built = ProxyLinkParser.buildManualProxyYaml(
                                name = proxyEditorQuickName.ifBlank { "MyProxy" },
                                type = proxyEditorQuickType,
                                server = proxyEditorQuickServer.ifBlank { "127.0.0.1" },
                                port = digits.toIntOrNull() ?: 1080
                            )
                            onQuickFieldsChange(proxyEditorQuickName, proxyEditorQuickType, proxyEditorQuickServer, digits, built)
                        },
                        singleLine = true,
                        label = { Text("Порт", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(88.dp)
                    )
                }
                OutlinedTextField(
                    value = proxyEditorQuickServer,
                    onValueChange = {
                        val built = ProxyLinkParser.buildManualProxyYaml(
                            name = proxyEditorQuickName.ifBlank { "MyProxy" },
                            type = proxyEditorQuickType,
                            server = it.ifBlank { "127.0.0.1" },
                            port = proxyEditorQuickPort.toIntOrNull() ?: 1080
                        )
                        onQuickFieldsChange(proxyEditorQuickName, proxyEditorQuickType, it, proxyEditorQuickPort, built)
                    },
                    singleLine = true,
                    label = { Text("Сервер (IP или домен)", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("socks5", "http", "wireguard", "vless", "hysteria2").forEach { proto ->
                        val sel = proxyEditorQuickType == proto
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sel) palette.primary else palette.editorBg)
                                .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    val built = ProxyLinkParser.buildManualProxyYaml(
                                        name = proxyEditorQuickName.ifBlank { "MyProxy" },
                                        type = proto,
                                        server = proxyEditorQuickServer.ifBlank { "127.0.0.1" },
                                        port = proxyEditorQuickPort.toIntOrNull() ?: 1080
                                    )
                                    onQuickFieldsChange(proxyEditorQuickName, proto, proxyEditorQuickServer, proxyEditorQuickPort, built)
                                }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (proto == "wireguard") "wg" else if (proto == "hysteria2") "hy2" else proto,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (sel) Color.White else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (proxyEditorEnabled) "Активен в config.yaml" else "Закомментирован (#)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (proxyEditorEnabled) palette.success else palette.textMuted
                )
                Switch(
                    checked = proxyEditorEnabled,
                    onCheckedChange = onEnabledChange
                )
            }

            if (isCreating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAutoGroupChange(!proxyEditorAutoGroup) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = proxyEditorAutoGroup,
                        onCheckedChange = onAutoGroupChange,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        "Автоматически создать группу Proxy-${extractedName.ifEmpty { "..." }}",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
            }

            OutlinedTextField(
                value = proxyEditorYaml,
                onValueChange = onYamlChange,
                label = { Text("YAML-блок прокси (любые поля mihomo)", fontSize = 11.sp) },
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = palette.textPrimary
                ),
                minLines = 6,
                maxLines = 14,
                modifier = Modifier.fillMaxWidth()
            )
            if (extractedName.isEmpty()) {
                Text(
                    "В YAML-блоке должна присутствовать строка «  - name: ...»",
                    fontSize = 11.sp,
                    color = palette.danger
                )
            }
            if (!isCreating) {
                val linkedProxyName = extractedName.ifEmpty { proxyEditorOldName.orEmpty() }
                LinkedProxyGroupsPanel(
                    proxyName = linkedProxyName,
                    detailedProxyGroups = detailedProxyGroups,
                    rulesYaml = rulesYaml,
                    palette = palette,
                    onToggleGroup = onToggleGroup,
                    onEditGroup = onEditGroup,
                    onCreateGroup = { onCreateGroup(linkedProxyName) }
                )
                ConnectionRulesPanel(
                    proxyName = linkedProxyName,
                    detailedProxyGroups = detailedProxyGroups,
                    rulesYaml = rulesYaml,
                    palette = palette,
                    onMutateRulesYaml = onMutateRulesYaml
                )
            }
        }
    }
}

@Composable
private fun DashboardGroupsManagerModal(
    palette: MwPalette,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    onDismiss: () -> Unit,
    onNewGroup: () -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onToggleGroup: (String, Boolean) -> Unit
) {
    CompactModalDialog(
        title = "Прокси-группы (${detailedProxyGroups.size})",
        palette = palette,
        onDismiss = onDismiss,
        headerAction = {
            Button(
                onClick = onNewGroup,
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("+ Группа", fontSize = 11.sp, color = Color.White)
            }
        },
        footer = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    ) {
        if (detailedProxyGroups.isEmpty()) {
            Text(
                "В разделе «3. Группы и правила» пока нет proxy-groups.",
                fontSize = 12.sp,
                color = palette.textMuted,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                items(detailedProxyGroups, key = { "grp_${it.name}" }) { grp ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = grp.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (grp.enabled) palette.textPrimary else palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = grp.type,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.primary,
                                    modifier = Modifier
                                        .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            Text(
                                text = (if (grp.enabled) "Вкл" else "Выкл (#)") + " · " +
                                    grp.members.joinToString(", ").ifEmpty { "—" },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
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
                }
            }
        }
    }
}

@Composable
private fun DashboardGroupEditorModal(
    palette: MwPalette,
    groupEditorOldName: String?,
    groupEditorName: String,
    groupEditorType: String,
    groupEditorSelectedMembers: List<String>,
    groupEditorYaml: String,
    groupEditorEnabled: Boolean,
    groupEditorRawMode: Boolean,
    yamlProxies: List<ProxyYamlEntry>,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String = "",
    onNameChange: (String) -> Unit,
    onTypeChange: (String) -> Unit,
    onMembersChange: (List<String>) -> Unit,
    onYamlChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onRawModeChange: (nextRaw: Boolean, syncedYaml: String) -> Unit,
    onMutateRulesYaml: (String, String) -> Unit = { _, _ -> },
    onDeleteGroup: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (effectiveGroupYaml: String, parsedGrpName: String) -> Unit
) {
    val isNewGroup = groupEditorOldName == null
    val allCandidateMembers = remember(yamlProxies, detailedProxyGroups, groupEditorOldName) {
        buildList {
            yamlProxies.forEach { add(it.name) }
            detailedProxyGroups.forEach { g ->
                if (g.name != groupEditorOldName) add(g.name)
            }
            add("DIRECT")
            add("REJECT")
        }.distinct()
    }
    val effectiveGroupYaml = if (groupEditorRawMode) {
        groupEditorYaml
    } else {
        ProxyLinkParser.buildProxyGroupYaml(
            name = groupEditorName.ifBlank { "Proxy-Group" },
            type = groupEditorType,
            members = groupEditorSelectedMembers
        )
    }
    val parsedGrpName = ProxyLinkParser.extractFirstNameFromYamlBlock(effectiveGroupYaml)

    CompactModalDialog(
        title = if (isNewGroup) "Новая proxy-group" else "Группа: $groupEditorOldName",
        palette = palette,
        fillHeightFraction = if (isNewGroup) null else 0.86f,
        onDismiss = onDismiss,
        headerAction = {
            OutlinedButton(
                onClick = { onRawModeChange(!groupEditorRawMode, effectiveGroupYaml) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text(
                    text = if (groupEditorRawMode) "Конструктор" else "YAML",
                    fontSize = 11.sp,
                    color = palette.primary
                )
            }
        },
        footer = {
            if (!isNewGroup && groupEditorOldName != null) {
                TextButton(onClick = { onDeleteGroup(groupEditorOldName) }) {
                    Text("Удалить", fontSize = 12.sp, color = palette.danger)
                }
            }
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                enabled = parsedGrpName.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = { onSave(effectiveGroupYaml, parsedGrpName) }
            ) {
                Text("Сохранить", color = Color.White)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 430.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (groupEditorEnabled) "Активна в config.yaml" else "Закомментирована (#)",
                    fontSize = 12.sp,
                    color = if (groupEditorEnabled) palette.success else palette.textMuted
                )
                Switch(
                    checked = groupEditorEnabled,
                    onCheckedChange = onEnabledChange
                )
            }

            if (groupEditorRawMode) {
                OutlinedTextField(
                    value = groupEditorYaml,
                    onValueChange = onYamlChange,
                    label = { Text("YAML-блок proxy-group", fontSize = 11.sp) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                    minLines = 6,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = groupEditorName,
                    onValueChange = onNameChange,
                    singleLine = true,
                    label = { Text("Имя proxy-group", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("select", "url-test", "fallback", "load-balance").forEach { gType ->
                        val sel = groupEditorType == gType
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sel) palette.primary else palette.editorBg)
                                .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { onTypeChange(gType) }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (gType == "load-balance") "balance" else gType,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (sel) Color.White else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    text = "Участники группы (${groupEditorSelectedMembers.size}):",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    allCandidateMembers.forEach { member ->
                        val chosen = member in groupEditorSelectedMembers
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (chosen) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (chosen) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    val next = if (chosen) {
                                        groupEditorSelectedMembers.filterNot { it == member }
                                    } else {
                                        groupEditorSelectedMembers + member
                                    }
                                    onMembersChange(next)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Checkbox(
                                checked = chosen,
                                onCheckedChange = { ck ->
                                    val next = if (ck) {
                                        (groupEditorSelectedMembers + member).distinct()
                                    } else {
                                        groupEditorSelectedMembers.filterNot { it == member }
                                    }
                                    onMembersChange(next)
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = member,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (chosen) palette.primary else palette.textPrimary
                            )
                        }
                    }
                }
            }
            if (!isNewGroup && groupEditorOldName != null && rulesYaml.isNotBlank()) {
                HorizontalDivider(color = palette.divider)
                ConnectionRulesPanel(
                    proxyName = parsedGrpName.ifEmpty { groupEditorOldName },
                    detailedProxyGroups = detailedProxyGroups,
                    rulesYaml = rulesYaml,
                    palette = palette,
                    onMutateRulesYaml = onMutateRulesYaml
                )
            }
        }
    }
}

@Composable
private fun DashboardDisableGroupRedirectModal(
    palette: MwPalette,
    disablingGroup: String,
    isProxy: Boolean = false,
    disableGroupRuleCount: Int,
    disableGroupSelectedTarget: String,
    disableGroupRememberBackup: Boolean,
    exclusiveMemberProxies: List<String> = emptyList(),
    disableExclusiveProxies: Boolean = true,
    linkedGroups: List<String> = emptyList(),
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    yamlProxies: List<ProxyYamlEntry> = emptyList(),
    onSelectTarget: (String) -> Unit,
    onRememberBackupChange: (Boolean) -> Unit,
    onDisableExclusiveProxiesChange: (Boolean) -> Unit = {},
    onDismiss: () -> Unit,
    onConfirm: (chosenTarget: String?) -> Unit
) {
    val candidateTargets = remember(detailedProxyGroups, yamlProxies, disablingGroup, linkedGroups, exclusiveMemberProxies) {
        val excluded = buildSet {
            add(disablingGroup.lowercase())
            linkedGroups.forEach { add(it.lowercase()) }
            exclusiveMemberProxies.forEach { add(it.lowercase()) }
        }
        buildList {
            detailedProxyGroups
                .filter { it.enabled && it.name.lowercase() !in excluded }
                .forEach { add(it.name) }
            yamlProxies
                .filter { it.enabled && it.name.lowercase() !in excluded && none { ex -> ex.equals(it.name, ignoreCase = true) } }
                .forEach { add(it.name) }
            add("DIRECT")
            add("REJECT")
            add("")
        }
    }
    val entityLabel = if (isProxy) "прокси" else "группы"
    val entityLabelAcc = if (isProxy) "прокси" else "группу"
    CompactModalDialog(
        title = if (isProxy) "Отключение прокси: $disablingGroup" else "Отключение группы: $disablingGroup",
        palette = palette,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = { onConfirm(if (disableGroupRuleCount > 0) disableGroupSelectedTarget.ifBlank { null } else null) }
            ) {
                Text("Применить", color = Color.White)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (isProxy && linkedGroups.isNotEmpty()) {
                Text(
                    text = "Связанные группы, которые также будут отключены: ${linkedGroups.joinToString(", ")}",
                    fontSize = 11.sp,
                    color = palette.warning
                )
            }
            if (disableGroupRuleCount > 0) {
                Text(
                    text = "Найдено активных правил для $entityLabel $disablingGroup: $disableGroupRuleCount. Выберите, куда перевести эти правила:",
                    fontSize = 12.sp,
                    color = palette.textPrimary
                )
                candidateTargets.forEach { target ->
                    val isSelected = disableGroupSelectedTarget == target
                    val label = if (target.isEmpty()) "Не менять правила (только закомментировать $entityLabelAcc)" else target
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) palette.primary else palette.border,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable { onSelectTarget(target) }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isSelected) "◉" else "○",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) palette.primary else palette.textMuted
                        )
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontFamily = if (target.isNotEmpty()) FontFamily.Monospace else FontFamily.Default,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) palette.primary else palette.textPrimary
                        )
                    }
                }
                if (disableGroupSelectedTarget.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onRememberBackupChange(!disableGroupRememberBackup) }
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Checkbox(
                            checked = disableGroupRememberBackup,
                            onCheckedChange = onRememberBackupChange,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Запомнить исходные правила и предложить вернуть их при повторном включении",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )
                    }
                }
            }
            if (!isProxy && exclusiveMemberProxies.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .clickable { onDisableExclusiveProxiesChange(!disableExclusiveProxies) }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Checkbox(
                        checked = disableExclusiveProxies,
                        onCheckedChange = onDisableExclusiveProxiesChange,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Также отключить прокси, используемые только этой группой:",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = exclusiveMemberProxies.joinToString(", ") + " (вернутся автоматически при включении группы)",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LinkedProxyGroupsPanel(
    proxyName: String,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    palette: MwPalette,
    onToggleGroup: (String, Boolean) -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onCreateGroup: () -> Unit
) {
    val linkedGroups = remember(detailedProxyGroups, proxyName) {
        if (proxyName.isBlank()) emptyList()
        else detailedProxyGroups.filter { grp ->
            grp.members.any { it.equals(proxyName, ignoreCase = true) }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Связанные прокси-группы (${linkedGroups.size})",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            OutlinedButton(
                onClick = onCreateGroup,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(26.dp)
            ) {
                Text("+ Группа", fontSize = 10.sp, color = palette.primary)
            }
        }
        if (linkedGroups.isEmpty()) {
            Text(
                text = "Прокси «$proxyName» пока не добавлен ни в одну proxy-group.",
                fontSize = 11.sp,
                color = palette.textMuted
            )
        } else {
            linkedGroups.forEach { grp ->
                val ruleCount = remember(rulesYaml, grp.name) {
                    ProxyLinkParser.countActiveRulesTargetingGroup(rulesYaml, grp.name)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(6.dp))
                        .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = grp.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (grp.enabled) palette.textPrimary else palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = grp.type,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.primary,
                                modifier = Modifier
                                    .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = (if (grp.enabled) "Вкл" else "Выкл (#)") +
                                " · Правил: $ruleCount · " +
                                grp.members.joinToString(", ").ifEmpty { "—" },
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable { onEditGroup(grp) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⚙", fontSize = 13.sp, color = palette.primary)
                    }
                    Switch(
                        checked = grp.enabled,
                        onCheckedChange = { checked -> onToggleGroup(grp.name, checked) }
                    )
                }
            }
        }
    }
}

private fun parseInlineMarkdown(text: String, palette: MwPalette): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        val n = text.length
        while (i < n) {
            when {
                // Inline code: backtick ... backtick
                text[i] == '\u0060' -> {
                    val end = text.indexOf('\u0060', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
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
                // Bold: **text**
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
                // Markdown link: [label](url)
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
                // Italic: *text* (not followed by space or another *)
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
internal fun MarkdownReleaseNotesText(
    markdown: String,
    palette: MwPalette,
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
                    fontFamily = FontFamily.Monospace,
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
                        text = parseInlineMarkdown(trimmed.removePrefix("### ").trim(), palette),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = parseInlineMarkdown(trimmed.removePrefix("## ").trim(), palette),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = parseInlineMarkdown(trimmed.removePrefix("# ").trim(), palette),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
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
                            text = parseInlineMarkdown(body, palette),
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
                            text = parseInlineMarkdown(numberedMatch.groupValues[2].trim(), palette),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseInlineMarkdown(trimmed, palette),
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
internal fun ConnectionRulesPanel(
    proxyName: String,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    palette: MwPalette,
    onMutateRulesYaml: (newRulesYaml: String, logNote: String) -> Unit
) {
    val linkedGroupNames = remember(detailedProxyGroups, proxyName) {
        if (proxyName.isBlank()) emptyList()
        else detailedProxyGroups
            .filter { grp -> grp.members.any { it.equals(proxyName, ignoreCase = true) } }
            .map { it.name }
    }
    val matchingRules = remember(rulesYaml, proxyName, linkedGroupNames) {
        ProxyLinkParser.extractRulesForConnection(rulesYaml, proxyName, linkedGroupNames)
    }
    val targetCandidates = remember(detailedProxyGroups, proxyName) {
        buildList {
            detailedProxyGroups.forEach { add(it.name) }
            detailedProxyGroups.forEach { grp ->
                grp.members.forEach { m ->
                    if (m.isNotBlank() && !m.equals("DIRECT", ignoreCase = true) && !m.equals("REJECT", ignoreCase = true)) {
                        add(m)
                    }
                }
            }
            if (proxyName.isNotBlank()) add(proxyName)
            add("DIRECT")
            add("REJECT")
        }.distinct()
    }
    val defaultTargetGroup = linkedGroupNames.firstOrNull() ?: proxyName.ifBlank { "DIRECT" }

    var filterQuery by remember(proxyName) { mutableStateOf("") }
    var selectedLineForInsert by remember(proxyName) { mutableStateOf<Int?>(null) }
    var insertRuleType by remember(proxyName) { mutableStateOf("DOMAIN-SUFFIX") }
    var insertRuleValue by remember(proxyName) { mutableStateOf("") }
    var insertRuleTarget by remember(proxyName, defaultTargetGroup) { mutableStateOf(defaultTargetGroup) }
    var showInsertTypeMenu by remember { mutableStateOf(false) }

    var showNewRuleForm by remember(proxyName) { mutableStateOf(false) }
    var newRuleType by remember(proxyName) { mutableStateOf("DOMAIN-SUFFIX") }
    var newRuleValue by remember(proxyName) { mutableStateOf("") }
    var newRuleTarget by remember(proxyName, defaultTargetGroup) { mutableStateOf(defaultTargetGroup) }
    var showNewTypeMenu by remember { mutableStateOf(false) }

    // Единый диалог выбора прокси / цепочки для нового, вставляемого или существующего правила
    var chainPickerForNew by remember(proxyName) { mutableStateOf(false) }
    var chainPickerForInsert by remember(proxyName) { mutableStateOf(false) }
    var chainPickerRule by remember(proxyName) { mutableStateOf<EditableRuleEntry?>(null) }

    val filteredRules = remember(matchingRules, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) matchingRules
        else matchingRules.filter { r ->
            r.value.lowercase().contains(q) ||
                r.ruleType.lowercase().contains(q) ||
                r.target.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Правила подключения (${matchingRules.count { it.enabled }}/${matchingRules.size})",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = "Тап по прокси — выбрать узел или цепочку · Тап по правилу — вставить ниже",
                    fontSize = 9.sp,
                    color = palette.textMuted
                )
            }
            OutlinedButton(
                onClick = {
                    showNewRuleForm = !showNewRuleForm
                    if (showNewRuleForm) {
                        selectedLineForInsert = null
                        newRuleTarget = defaultTargetGroup
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(26.dp)
            ) {
                Text(if (showNewRuleForm) "Скрыть" else "+ Правило", fontSize = 10.sp, color = palette.primary)
            }
        }

        if (showNewRuleForm) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(6.dp))
                    .border(1.dp, palette.primary, RoundedCornerShape(6.dp))
                    .padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Новое правило (в секцию rules:)",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                .clickable { showNewTypeMenu = true }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text("$newRuleType ▾", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                        }
                        DropdownMenu(expanded = showNewTypeMenu, onDismissRequest = { showNewTypeMenu = false }) {
                            ProxyLinkParser.SUPPORTED_RULE_TYPES.forEach { rt ->
                                DropdownMenuItem(
                                    text = { Text(rt, fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                                    onClick = {
                                        newRuleType = rt
                                        showNewTypeMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.primarySoftBg)
                            .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                            .clickable { chainPickerForNew = true }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${formatProxyChainDisplay(newRuleTarget)} ▾",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (newRuleType != "MATCH") {
                    OutlinedTextField(
                        value = newRuleValue,
                        onValueChange = { newRuleValue = it },
                        singleLine = true,
                        label = { Text("Домен, пакет (com.example) или CIDR", fontSize = 10.sp) },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showNewRuleForm = false }) { Text("Отмена", fontSize = 11.sp) }
                    Button(
                        enabled = newRuleType == "MATCH" || newRuleValue.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp),
                        onClick = {
                            val cleanVal = if (newRuleType == "MATCH") "" else newRuleValue.trim()
                            val updated = ProxyLinkParser.insertRuleLineAfter(
                                rulesYaml = rulesYaml,
                                afterLineIndex = matchingRules.lastOrNull()?.lineIndex ?: -1,
                                ruleType = newRuleType,
                                value = cleanVal,
                                target = newRuleTarget,
                                enabled = true
                            )
                            onMutateRulesYaml(updated, "Добавлено правило: $newRuleType,$cleanVal")
                            newRuleValue = ""
                            showNewRuleForm = false
                        }
                    ) {
                        Text("Добавить", fontSize = 11.sp, color = Color.White)
                    }
                }
            }
        }

        if (matchingRules.size > 4) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                singleLine = true,
                placeholder = { Text("Фильтр правил (домен, пакет, тип)...", fontSize = 10.sp) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (filteredRules.isEmpty()) {
            Text(
                text = if (matchingRules.isEmpty()) {
                    "Нет правил, обращающихся к «$proxyName» или его группам."
                } else {
                    "По фильтру ничего не найдено."
                },
                fontSize = 11.sp,
                color = palette.textMuted
            )
        } else {
            filteredRules.forEach { rule ->
                key(rule.lineIndex) {
                    var typeMenuOpen by remember { mutableStateOf(false) }
                    var draftValue by remember(rule.lineIndex, rule.value) { mutableStateOf(rule.value) }
                    val isDirty = rule.ruleType != "MATCH" && draftValue.trim() != rule.value
                    val isInsertSelected = selectedLineForInsert == rule.lineIndex

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (rule.enabled) palette.surface else palette.surface.copy(alpha = 0.72f),
                                RoundedCornerShape(6.dp)
                            )
                            .border(
                                width = if (isInsertSelected) 1.5.dp else 1.dp,
                                color = if (isInsertSelected) palette.primary else palette.border.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 7.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isInsertSelected) {
                                        selectedLineForInsert = null
                                    } else {
                                        selectedLineForInsert = rule.lineIndex
                                        insertRuleType = if (rule.ruleType == "MATCH") "DOMAIN-SUFFIX" else rule.ruleType
                                        insertRuleTarget = rule.target
                                        insertRuleValue = ""
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            // Кнопка быстрого вкл/выкл (#)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (rule.enabled) palette.successSoftBg else palette.editorBg)
                                    .border(
                                        1.dp,
                                        if (rule.enabled) palette.success else palette.border,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable {
                                        val nextEn = !rule.enabled
                                        val updated = ProxyLinkParser.updateRuleLineAt(
                                            rulesYaml = rulesYaml,
                                            lineIndex = rule.lineIndex,
                                            enabled = nextEn,
                                            ruleType = rule.ruleType,
                                            value = rule.value,
                                            target = rule.target,
                                            modifiers = rule.modifiers,
                                            inlineComment = rule.inlineComment
                                        )
                                        onMutateRulesYaml(
                                            updated,
                                            if (nextEn) "Правило вкл: ${rule.value.ifEmpty { rule.ruleType }}" else "Правило # выкл: ${rule.value.ifEmpty { rule.ruleType }}"
                                        )
                                    }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (rule.enabled) "Вкл" else "#",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (rule.enabled) palette.success else palette.textMuted
                                )
                            }

                            // Выбор типа правила
                            Box {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.editorBg)
                                        .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                        .clickable { typeMenuOpen = true }
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${rule.ruleType} ▾",
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (rule.enabled) palette.textPrimary else palette.textMuted,
                                        maxLines = 1
                                    )
                                }
                                DropdownMenu(expanded = typeMenuOpen, onDismissRequest = { typeMenuOpen = false }) {
                                    ProxyLinkParser.SUPPORTED_RULE_TYPES.forEach { rt ->
                                        DropdownMenuItem(
                                            text = { Text(rt, fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                                            onClick = {
                                                typeMenuOpen = false
                                                if (rt != rule.ruleType) {
                                                    val nextVal = if (rt == "MATCH") "" else rule.value.ifBlank { "example.com" }
                                                    val updated = ProxyLinkParser.updateRuleLineAt(
                                                        rulesYaml = rulesYaml,
                                                        lineIndex = rule.lineIndex,
                                                        enabled = rule.enabled,
                                                        ruleType = rt,
                                                        value = nextVal,
                                                        target = rule.target,
                                                        modifiers = rule.modifiers,
                                                        inlineComment = rule.inlineComment
                                                    )
                                                    onMutateRulesYaml(updated, "Тип правила → $rt")
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            // Выбор целевой группы / прокси или цепочки (с нумерацией 1, 2, 3...)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.primarySoftBg)
                                    .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                    .clickable { chainPickerRule = rule }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${formatProxyChainDisplay(rule.target)} ▾",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Вставить правило сразу на следующую строку (+↓)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isInsertSelected) palette.primary else palette.editorBg)
                                    .border(1.dp, if (isInsertSelected) palette.primary else palette.border, RoundedCornerShape(4.dp))
                                    .clickable {
                                        if (isInsertSelected) {
                                            selectedLineForInsert = null
                                        } else {
                                            selectedLineForInsert = rule.lineIndex
                                            insertRuleType = if (rule.ruleType == "MATCH") "DOMAIN-SUFFIX" else rule.ruleType
                                            insertRuleTarget = rule.target
                                            insertRuleValue = ""
                                        }
                                    }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "+↓",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isInsertSelected) Color.White else palette.primary
                                )
                            }

                            // Удалить строку правила
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                    .clickable {
                                        if (selectedLineForInsert == rule.lineIndex) {
                                            selectedLineForInsert = null
                                        }
                                        val updated = ProxyLinkParser.deleteRuleLineAt(rulesYaml, rule.lineIndex)
                                        onMutateRulesYaml(updated, "Удалено правило: ${rule.value.ifEmpty { rule.ruleType }}")
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("✕", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                            }
                        }

                        // Инлайн-редактирование значения правила (домена / пакета / CIDR)
                        if (rule.ruleType != "MATCH") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(palette.editorBg, RoundedCornerShape(5.dp))
                                        .border(
                                            1.dp,
                                            if (isDirty) palette.primary else palette.border.copy(alpha = 0.6f),
                                            RoundedCornerShape(5.dp)
                                        )
                                        .padding(horizontal = 7.dp, vertical = 5.dp)
                                ) {
                                    BasicTextField(
                                        value = draftValue,
                                        onValueChange = { draftValue = it },
                                        singleLine = true,
                                        cursorBrush = SolidColor(palette.primary),
                                        textStyle = TextStyle(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = if (rule.enabled) palette.textPrimary else palette.textMuted,
                                            textDecoration = if (rule.enabled) TextDecoration.None else TextDecoration.LineThrough
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (isDirty && draftValue.trim().isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.success)
                                            .clickable {
                                                val cleanVal = draftValue.trim()
                                                val updated = ProxyLinkParser.updateRuleLineAt(
                                                    rulesYaml = rulesYaml,
                                                    lineIndex = rule.lineIndex,
                                                    enabled = rule.enabled,
                                                    ruleType = rule.ruleType,
                                                    value = cleanVal,
                                                    target = rule.target,
                                                    modifiers = rule.modifiers,
                                                    inlineComment = rule.inlineComment
                                                )
                                                onMutateRulesYaml(updated, "Правило изменено: $cleanVal")
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("✓", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Правило по умолчанию MATCH (без значения)",
                                fontSize = 10.sp,
                                color = palette.textMuted
                            )
                        }

                        // Панель быстрой вставки нового правила СТРОГО НА СЛЕДУЮЩУЮ СТРОКУ
                        if (isInsertSelected) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.primarySoftBg, RoundedCornerShape(6.dp))
                                    .border(1.dp, palette.primary, RoundedCornerShape(6.dp))
                                    .padding(7.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "Добавить правило на следующую строку (после стр. ${rule.lineIndex + 1})",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.primary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.surface)
                                                .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                                .clickable { showInsertTypeMenu = true }
                                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                        ) {
                                            Text("$insertRuleType ▾", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                                        }
                                        DropdownMenu(expanded = showInsertTypeMenu, onDismissRequest = { showInsertTypeMenu = false }) {
                                            ProxyLinkParser.SUPPORTED_RULE_TYPES.forEach { rt ->
                                                DropdownMenuItem(
                                                    text = { Text(rt, fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                                                    onClick = {
                                                        insertRuleType = rt
                                                        showInsertTypeMenu = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.primary, RoundedCornerShape(4.dp))
                                            .clickable { chainPickerForInsert = true }
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "${formatProxyChainDisplay(insertRuleTarget)} ▾",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = palette.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (insertRuleType != "MATCH") {
                                    OutlinedTextField(
                                        value = insertRuleValue,
                                        onValueChange = { insertRuleValue = it },
                                        singleLine = true,
                                        placeholder = { Text("Домен / пакет (com.app) / CIDR...", fontSize = 10.sp) },
                                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = { selectedLineForInsert = null }) { Text("Отмена", fontSize = 10.sp) }
                                    Button(
                                        enabled = insertRuleType == "MATCH" || insertRuleValue.trim().isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp),
                                        onClick = {
                                            val cleanVal = if (insertRuleType == "MATCH") "" else insertRuleValue.trim()
                                            val updated = ProxyLinkParser.insertRuleLineAfter(
                                                rulesYaml = rulesYaml,
                                                afterLineIndex = rule.lineIndex,
                                                ruleType = insertRuleType,
                                                value = cleanVal,
                                                target = insertRuleTarget,
                                                enabled = true
                                            )
                                            onMutateRulesYaml(updated, "Вставлено правило ниже: $insertRuleType,$cleanVal")
                                            insertRuleValue = ""
                                            selectedLineForInsert = null
                                        }
                                    ) {
                                        Text("Вставить ниже", fontSize = 10.sp, color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (chainPickerForNew) {
        ProxyChainPickerDialog(
            title = "Прокси / Цепочка для нового правила",
            subtitle = if (newRuleType == "MATCH") "MATCH" else "$newRuleType, ${newRuleValue.ifBlank { "..." }}",
            candidates = targetCandidates,
            initialTarget = newRuleTarget,
            palette = palette,
            onDismiss = { chainPickerForNew = false },
            onConfirm = { target ->
                newRuleTarget = target
                chainPickerForNew = false
            }
        )
    }

    if (chainPickerForInsert) {
        ProxyChainPickerDialog(
            title = "Прокси / Цепочка для правила",
            subtitle = if (insertRuleType == "MATCH") "MATCH" else "$insertRuleType, ${insertRuleValue.ifBlank { "..." }}",
            candidates = targetCandidates,
            initialTarget = insertRuleTarget,
            palette = palette,
            onDismiss = { chainPickerForInsert = false },
            onConfirm = { target ->
                insertRuleTarget = target
                chainPickerForInsert = false
            }
        )
    }

    val editingTargetRule = chainPickerRule
    if (editingTargetRule != null) {
        ProxyChainPickerDialog(
            title = "Прокси / Цепочка для правила",
            subtitle = if (editingTargetRule.ruleType == "MATCH") "MATCH" else "${editingTargetRule.ruleType}, ${editingTargetRule.value}",
            candidates = targetCandidates,
            initialTarget = editingTargetRule.target,
            palette = palette,
            onDismiss = { chainPickerRule = null },
            onConfirm = { target ->
                chainPickerRule = null
                if (target != editingTargetRule.target) {
                    val updated = ProxyLinkParser.updateRuleLineAt(
                        rulesYaml = rulesYaml,
                        lineIndex = editingTargetRule.lineIndex,
                        enabled = editingTargetRule.enabled,
                        ruleType = editingTargetRule.ruleType,
                        value = editingTargetRule.value,
                        target = target,
                        modifiers = editingTargetRule.modifiers,
                        inlineComment = editingTargetRule.inlineComment
                    )
                    onMutateRulesYaml(updated, "Цель правила → ${formatProxyChainDisplay(target)}")
                }
            }
        )
    }
}

@Composable
private fun PresetItemCard(
    preset: ByeDpiPreset,
    isSelected: Boolean,
    isFavorite: Boolean,
    palette: MwPalette,
    onSelect: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) palette.primary else palette.border,
                shape = RoundedCornerShape(7.dp)
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isSelected) "✓ ${preset.title}" else preset.title,
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isSelected) palette.primarySoftText else palette.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isSelected) {
                Text(
                    text = "Выбран",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            if (onToggleFavorite != null) {
                Text(
                    text = if (isFavorite) "★" else "☆",
                    fontSize = 15.sp,
                    color = if (isFavorite) palette.warning else palette.textMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onToggleFavorite)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            if (onDelete != null) {
                Text(
                    text = "✕",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.danger,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onDelete)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
        Text(
            preset.args,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppsHeaderVpnActionButton(
    palette: MwPalette,
    onStartVpn: () -> Unit,
    onRestartVpn: () -> Unit
) {
    val vpnState by CoreState.state.collectAsState()
    if (vpnState.running) {
        if (vpnState.configNeedsRestart) {
            Button(
                onClick = onRestartVpn,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.warning,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("↻ Перезап.", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
            }
        } else {
            OutlinedButton(
                onClick = onRestartVpn,
                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("↻ Перезап.", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.primary, maxLines = 1)
            }
        }
    } else {
        Button(
            onClick = onStartVpn,
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.success,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
            modifier = Modifier.height(32.dp)
        ) {
            Text("▶ Старт", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
    }
}

private data class RecentMatchPathCandidate(
    val host: String,
    val isIp: Boolean,
    val isIpv6: Boolean,
    val hitCount: Int,
    val totalBytes: Long,
    val sampleProcess: String,
    val currentRoute: String,
    val lastSeenMs: Long
) {
    val suggestedRuleType: String
        get() = when {
            isIpv6 -> "IP-CIDR6"
            isIp -> "IP-CIDR"
            else -> "DOMAIN-SUFFIX"
        }
    val suggestedRuleValue: String
        get() = when {
            isIpv6 -> "$host/128"
            isIp -> "$host/32"
            else -> host
        }
    val suggestedModifiers: String
        get() = if (isIp || isIpv6) "no-resolve" else ""
}

private data class RuleEditorDraft(
    val existingLineIndex: Int?,
    val ruleType: String,
    val value: String,
    val target: String,
    val modifiers: String,
    val enabled: Boolean,
    val inlineComment: String = ""
)

private val ANDROID_RULE_TYPES = listOf(
    "DOMAIN-SUFFIX",
    "DOMAIN",
    "DOMAIN-KEYWORD",
    "IP-CIDR",
    "IP-CIDR6",
    "GEOSITE",
    "GEOIP",
    "DST-PORT",
    "DOMAIN-REGEX",
    "PROCESS-NAME"
)

private fun isIpv4Literal(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    return parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } && (p.toIntOrNull() in 0..255) }
}

private fun isIpv6Literal(host: String): Boolean = host.contains(':') && !host.contains(' ')

private fun isIgnoredLocalHost(host: String): Boolean {
    val h = host.trim().lowercase()
    if (h.isEmpty() || h == "—" || h == "unknown" || h == "localhost") return true
    if (h.startsWith("127.") || h.startsWith("198.18.") || h.startsWith("198.19.") || h == "::1" || h == "0.0.0.0") return true
    return false
}

private fun normalizeRuleValueInput(ruleType: String, raw: String): String {
    var v = raw.trim()
    if (ruleType in setOf("DOMAIN-SUFFIX", "DOMAIN", "DOMAIN-KEYWORD")) {
        v = v.removePrefix("https://").removePrefix("http://")
        val slashIdx = v.indexOf('/')
        if (slashIdx > 0) v = v.substring(0, slashIdx)
        val colonIdx = v.indexOf(':')
        if (colonIdx > 0) v = v.substring(0, colonIdx)
        v = v.trim().trimStart('.').lowercase()
    } else if (ruleType == "IP-CIDR" && v.isNotEmpty() && !v.contains("/") && isIpv4Literal(v)) {
        v = "$v/32"
    } else if (ruleType == "IP-CIDR6" && v.isNotEmpty() && !v.contains("/") && isIpv6Literal(v)) {
        v = "$v/128"
    }
    return v
}

private fun isHostCoveredByPathRules(host: String, pathRules: List<EditableRuleEntry>): Boolean {
    val h = host.lowercase()
    return pathRules.any { r ->
        val v = r.value.trim().lowercase()
        if (v.isEmpty()) return@any false
        when (r.ruleType.uppercase()) {
            "DOMAIN" -> h == v
            "DOMAIN-SUFFIX" -> h == v || h.endsWith(".$v")
            "DOMAIN-KEYWORD" -> h.contains(v)
            "IP-CIDR", "IP-CIDR6" -> v == h || v.substringBefore('/') == h
            else -> false
        }
    }
}

private fun extractRecentMatchPaths(
    monitorState: MihomoMonitorState,
    existingPathRules: List<EditableRuleEntry>
): List<RecentMatchPathCandidate> {
    val all = monitorState.activeConnections + monitorState.closedConnections
    if (all.isEmpty()) return emptyList()
    data class Acc(
        var host: String,
        var isIp: Boolean,
        var isIpv6: Boolean,
        var count: Int,
        var bytes: Long,
        var process: String,
        var route: String,
        var lastMs: Long
    )
    val map = LinkedHashMap<String, Acc>()
    for (conn in all) {
        val ruleUp = conn.rule.trim().uppercase()
        val isMatchRule = ruleUp.isEmpty() || ruleUp == "MATCH" || ruleUp.startsWith("MATCH")
        if (!isMatchRule) continue
        val rawHost = conn.host.trim().ifBlank { conn.destinationIP.trim() }
        if (isIgnoredLocalHost(rawHost)) continue
        val normHost = rawHost.lowercase()
        if (isHostCoveredByPathRules(normHost, existingPathRules)) continue
        val ipv4 = isIpv4Literal(normHost)
        val ipv6 = !ipv4 && isIpv6Literal(normHost)
        val ts = maxOf(conn.closedAtMs, conn.startMs)
        val route = conn.chains.firstOrNull()?.takeIf { it.isNotBlank() } ?: "DIRECT"
        val prev = map[normHost]
        if (prev == null) {
            map[normHost] = Acc(
                host = normHost,
                isIp = ipv4,
                isIpv6 = ipv6,
                count = 1,
                bytes = conn.upload + conn.download,
                process = conn.process.trim(),
                route = route,
                lastMs = ts
            )
        } else {
            prev.count += 1
            prev.bytes += (conn.upload + conn.download)
            if (prev.process.isBlank() && conn.process.isNotBlank()) prev.process = conn.process.trim()
            if (ts > prev.lastMs) {
                prev.lastMs = ts
                prev.route = route
            }
        }
    }
    return map.values
        .sortedWith(compareByDescending<Acc> { it.lastMs }.thenByDescending { it.count })
        .take(60)
        .map {
            RecentMatchPathCandidate(
                host = it.host,
                isIp = it.isIp,
                isIpv6 = it.isIpv6,
                hitCount = it.count,
                totalBytes = it.bytes,
                sampleProcess = it.process,
                currentRoute = it.route,
                lastSeenMs = it.lastMs
            )
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleTargetFlowChips(
    rawTarget: String,
    enabled: Boolean,
    globalPriorityMode: Boolean,
    palette: MwPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val proxyColors = LocalProxyColors.current
    val parsed = remember(rawTarget) { ProxyLinkParser.parseTargetWithMode(rawTarget) }
    val mode = parsed.first
    val hops = parsed.second.ifEmpty { listOf(rawTarget.ifBlank { "DIRECT" }) }
    val effectiveIsPriority = when (mode) {
        RuleMultiHopMode.CHAIN -> false
        RuleMultiHopMode.PRIO -> true
        RuleMultiHopMode.DEFAULT -> globalPriorityMode
    }
    val sep = if (effectiveIsPriority) ">" else "→"

    FlowRow(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (!enabled) {
            Text("#", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
        }
        if (hops.size >= 2 && mode != RuleMultiHopMode.DEFAULT) {
            val modeColor = if (mode == RuleMultiHopMode.PRIO) palette.warning else palette.primary
            val modeLabel = if (mode == RuleMultiHopMode.PRIO) "Приор." else "Цепь"
            Text(
                text = modeLabel,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) modeColor else palette.textMuted,
                modifier = Modifier
                    .background((if (enabled) modeColor else palette.textMuted).copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                    .border(0.75.dp, (if (enabled) modeColor else palette.textMuted).copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        hops.forEachIndexed { hIdx, hop ->
            if (hIdx > 0) {
                Text(sep, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.textMuted)
            }
            val hColor = if (enabled) {
                ProxyColorPalette.colorFor(hop, proxyColors, palette.isDark)
            } else palette.textMuted
            Text(
                text = hop,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = hColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(hColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                    .border(0.75.dp, hColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RulePathEditorDialog(
    draft: RuleEditorDraft,
    candidates: List<String>,
    globalPriorityMode: Boolean,
    palette: MwPalette,
    onDismiss: () -> Unit,
    onSave: (ruleType: String, value: String, target: String, modifiers: String, enabled: Boolean) -> Unit
) {
    val isMatch = draft.ruleType.equals("MATCH", ignoreCase = true)
    var ruleType by remember(draft) { mutableStateOf(draft.ruleType.ifBlank { "DOMAIN-SUFFIX" }) }
    var valueText by remember(draft) { mutableStateOf(draft.value) }
    var targetText by remember(draft) { mutableStateOf(draft.target.ifBlank { "DIRECT" }) }
    var noResolve by remember(draft) { mutableStateOf(draft.modifiers.lowercase().contains("no-resolve")) }
    var enabled by remember(draft) { mutableStateOf(draft.enabled) }
    var showTargetPicker by remember { mutableStateOf(false) }

    val normalizedVal = normalizeRuleValueInput(ruleType, valueText)
    val effectiveMods = if (noResolve && ruleType in setOf("IP-CIDR", "IP-CIDR6", "GEOIP")) "no-resolve" else ""
    val previewLine = ProxyLinkParser.formatRuleLine(
        enabled = enabled,
        ruleType = ruleType,
        value = if (isMatch) "" else normalizedVal,
        target = targetText.ifBlank { "DIRECT" },
        modifiers = effectiveMods
    ).trim()
    val canSave = (isMatch || normalizedVal.isNotEmpty()) && targetText.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (draft.existingLineIndex != null) "Редактирование правила" else "Новое правило маршрутизации",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isMatch) {
                    Text("Тип правила:", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ANDROID_RULE_TYPES.forEach { t ->
                            val selected = ruleType.equals(t, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) palette.primary else palette.editorBg)
                                    .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable {
                                        ruleType = t
                                        if (t in setOf("IP-CIDR", "IP-CIDR6", "GEOIP")) {
                                            noResolve = true
                                        }
                                    }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = t,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) palette.primaryContent else palette.textPrimary
                                )
                            }
                        }
                    }

                    val placeholder = when (ruleType) {
                        "DOMAIN-SUFFIX" -> "example.com (и все поддомены)"
                        "DOMAIN" -> "exact.example.com"
                        "DOMAIN-KEYWORD" -> "wago-addons (часть адреса)"
                        "IP-CIDR" -> "1.2.3.4/32 или 10.0.0.0/8"
                        "IP-CIDR6" -> "2001:db8::/32"
                        "GEOSITE" -> "youtube, telegram, google"
                        "GEOIP" -> "RU, US, TELEGRAM"
                        "DST-PORT" -> "443 или 8000-8080"
                        "DOMAIN-REGEX" -> "^.*\\.example\\.com$"
                        "PROCESS-NAME" -> "com.example.app"
                        else -> "Значение..."
                    }
                    Text("Путь / адрес / значение:", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .background(palette.editorBg, RoundedCornerShape(7.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (valueText.isEmpty()) {
                            Text(placeholder, fontSize = 11.5.sp, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        BasicTextField(
                            value = valueText,
                            onValueChange = { valueText = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary),
                            cursorBrush = SolidColor(palette.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (ruleType in setOf("IP-CIDR", "IP-CIDR6", "GEOIP")) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.clickable { noResolve = !noResolve }
                        ) {
                            Checkbox(
                                checked = noResolve,
                                onCheckedChange = { noResolve = it },
                                modifier = Modifier.size(20.dp)
                            )
                            Text("no-resolve (не делать DNS-запрос для IP/GEOIP)", fontSize = 11.sp, color = palette.textPrimary)
                        }
                    }
                } else {
                    Text(
                        text = "Правило MATCH — маршрут по умолчанию для всего трафика, не попавшего в правила выше.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }

                Text("Маршрут (прокси / цепочка / режим):", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.primary.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                        .clickable { showTargetPicker = true }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatProxyChainDisplay(targetText, globalPriorityMode),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("Выбрать ▾", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable { enabled = !enabled }
                ) {
                    Checkbox(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        modifier = Modifier.size(20.dp)
                    )
                    Text("Правило активно (включено)", fontSize = 11.sp, color = palette.textPrimary)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(6.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("YAML:", fontSize = 9.5.sp, color = palette.textMuted)
                    Text(
                        text = previewLine,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    onSave(ruleType, if (isMatch) "" else normalizedVal, targetText, effectiveMods, enabled)
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent)
            ) {
                Text(if (draft.existingLineIndex != null) "Сохранить" else "Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )

    if (showTargetPicker) {
        ProxyChainPickerDialog(
            title = "Прокси / Цепочка / Режим",
            subtitle = if (isMatch) "MATCH" else "$ruleType, ${normalizedVal.ifBlank { "..." }}",
            candidates = candidates,
            initialTarget = targetText,
            allowModeSelection = true,
            globalPriorityMode = globalPriorityMode,
            palette = palette,
            onDismiss = { showTargetPicker = false },
            onConfirm = { chosen ->
                targetText = chosen
                showTargetPicker = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppsTab(
    palette: MwPalette,
    listState: LazyListState,
    apps: List<DeviceAppItem>,
    loading: Boolean,
    search: String,
    showSystem: Boolean,
    sortMode: Int,
    onSearchChange: (String) -> Unit,
    onShowSystemChange: (Boolean) -> Unit,
    onSortModeChange: (Int) -> Unit,
    rulesYaml: String,
    proxyGroups: List<String>,
    monitorState: MihomoMonitorState = MihomoMonitorState(),
    globalPriorityMode: Boolean = false,
    onStartVpn: () -> Unit,
    onRestartVpn: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onMutateRulesAndSave: (String, String) -> Unit
) {
    var bannerText by remember { mutableStateOf("") }
    var sectionFilter by remember { mutableStateOf(0) } // 0=Все, 1=Пути, 2=Недавние, 3=Приложения
    var proxyPickerApp by remember { mutableStateOf<DeviceAppItem?>(null) }
    var proxyPickerRule by remember { mutableStateOf<EditableRuleEntry?>(null) }
    var proxyPickerRecent by remember { mutableStateOf<RecentMatchPathCandidate?>(null) }
    var editingDraft by remember { mutableStateOf<RuleEditorDraft?>(null) }
    var pendingQuickAdd by remember { mutableStateOf<PendingQuickAdd?>(null) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && pendingQuickAdd != null) {
            pendingQuickAdd = null
        }
    }

    val allParsedRules = remember(rulesYaml) { ProxyLinkParser.extractAllRules(rulesYaml) }
    val pathRules = remember(allParsedRules) {
        allParsedRules.filter { !it.ruleType.equals("PROCESS-NAME", ignoreCase = true) }
    }
    val appRuleStatuses = remember(rulesYaml) { extractAppRuleStatuses(rulesYaml) }
    val recentMatchPaths = remember(monitorState.activeConnections, monitorState.closedConnections, pathRules) {
        extractRecentMatchPaths(monitorState, pathRules)
    }
    val pickerCandidates = remember(proxyGroups) {
        (proxyGroups + listOf("DIRECT", "REJECT")).distinct()
    }
    val defaultNewTarget = remember(proxyGroups) {
        proxyGroups.firstOrNull { !it.equals("DIRECT", true) && !it.equals("REJECT", true) } ?: "DIRECT"
    }

    val sortLabel = when (sortMode) {
        0 -> "А→Я"
        1 -> "Я→А"
        2 -> "★ А→Я"
        else -> "★ Я→А"
    }

    val q = search.trim().lowercase()

    val filteredPathRules = remember(pathRules, q) {
        if (q.isEmpty()) pathRules
        else pathRules.filter { r ->
            r.ruleType.lowercase().contains(q) ||
                r.value.lowercase().contains(q) ||
                r.target.lowercase().contains(q) ||
                r.modifiers.lowercase().contains(q)
        }
    }

    val filteredRecent = remember(recentMatchPaths, q) {
        if (q.isEmpty()) recentMatchPaths
        else recentMatchPaths.filter { c ->
            c.host.lowercase().contains(q) ||
                c.sampleProcess.lowercase().contains(q) ||
                c.currentRoute.lowercase().contains(q)
        }
    }

    val filteredApps = remember(apps, q, showSystem, sortMode, appRuleStatuses) {
        val base = apps.filter { item ->
            (showSystem || !item.isSystem) &&
                (q.isEmpty() ||
                    item.label.lowercase().contains(q) ||
                    item.packageName.lowercase().contains(q) ||
                    item.uid.toString().contains(q))
        }
        when (sortMode) {
            0 -> base.sortedBy { it.label.lowercase() }
            1 -> base.sortedByDescending { it.label.lowercase() }
            2 -> base.sortedWith(
                compareByDescending<DeviceAppItem> { appRuleStatuses.containsKey(it.packageName) }
                    .thenBy { it.label.lowercase() }
            )
            else -> base.sortedWith(
                compareByDescending<DeviceAppItem> { appRuleStatuses.containsKey(it.packageName) }
                    .thenByDescending { it.label.lowercase() }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    if (pendingQuickAdd != null) pendingQuickAdd = null
                })
            },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Правила (${pathRules.size} + ${appRuleStatuses.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        pendingQuickAdd = null
                        editingDraft = RuleEditorDraft(
                            existingLineIndex = null,
                            ruleType = "DOMAIN-SUFFIX",
                            value = "",
                            target = defaultNewTarget,
                            modifiers = "",
                            enabled = true
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.primaryContent
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("+ Правило", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primaryContent, maxLines = 1)
                }
                AppsHeaderVpnActionButton(
                    palette = palette,
                    onStartVpn = {
                        pendingQuickAdd = null
                        onStartVpn()
                    },
                    onRestartVpn = {
                        pendingQuickAdd = null
                        onRestartVpn()
                    }
                )
            }
        }

        // Фильтры разделов
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                0 to "Все",
                1 to "Пути (${filteredPathRules.size})",
                2 to "Недавние (${filteredRecent.size})",
                3 to "Приложения (${filteredApps.size})"
            ).forEach { (idx, lbl) ->
                val active = sectionFilter == idx
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) palette.primary else palette.surface)
                        .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(7.dp))
                        .clickable {
                            pendingQuickAdd = null
                            sectionFilter = idx
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = lbl,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) palette.primaryContent else palette.textPrimary,
                        maxLines = 1
                    )
                }
            }
            if (sectionFilter == 0 || sectionFilter == 3) {
                OutlinedButton(
                    onClick = {
                        pendingQuickAdd = null
                        onSortModeChange((sortMode + 1) % 4)
                    },
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(sortLabel, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = {
                        pendingQuickAdd = null
                        onShowSystemChange(!showSystem)
                    },
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(
                        if (showSystem) "Сист.: да" else "Сист.: нет",
                        fontSize = 10.5.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Компактное поле поиска
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .background(palette.surface, RoundedCornerShape(8.dp))
                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (search.isEmpty()) {
                Text(
                    "Поиск по домену, IP, правилу или приложению...",
                    fontSize = 12.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = search,
                onValueChange = {
                    pendingQuickAdd = null
                    onSearchChange(it)
                },
                singleLine = true,
                textStyle = TextStyle(fontSize = 13.sp, color = palette.textPrimary),
                cursorBrush = SolidColor(palette.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) pendingQuickAdd = null }
            )
        }

        // Кнопка быстрого добавления или обновления существующего правила
        val quickAdd = pendingQuickAdd
        if (quickAdd != null) {
            val alreadyInConfig = appRuleStatuses.containsKey(quickAdd.packageName)
            Button(
                onClick = {
                    val (updatedYaml, updatedExisting) = upsertAppRuleInYaml(
                        rulesYaml = rulesYaml,
                        packageName = quickAdd.packageName,
                        target = quickAdd.target
                    )
                    if (updatedExisting) {
                        onMutateRulesAndSave(updatedYaml, "Обновл. ${quickAdd.packageName} → ${quickAdd.target}")
                        bannerText = "Обновлено правило: ${quickAdd.packageName} → ${quickAdd.target}"
                    } else {
                        onMutateRulesAndSave(updatedYaml, "+ ${quickAdd.packageName}")
                        bannerText = "Добавлено правило: ${quickAdd.packageName} → ${quickAdd.target}"
                    }
                    pendingQuickAdd = null
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (alreadyInConfig) palette.primary else palette.success,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (alreadyInConfig) {
                        "↻ Обновить запись (${quickAdd.packageName} → ${quickAdd.target})"
                    } else {
                        "+ Добавить правило (${quickAdd.packageName} → ${quickAdd.target})"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (bannerText.isNotEmpty()) {
            Text(bannerText, fontSize = 11.sp, color = palette.success, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        val appsProxyColors = LocalProxyColors.current
        val showPaths = sectionFilter == 0 || sectionFilter == 1
        val showRecent = sectionFilter == 0 || sectionFilter == 2
        val showApps = sectionFilter == 0 || sectionFilter == 3

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showPaths) {
                item(key = "hdr_paths") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Пути и правила в конфиге (${filteredPathRules.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textSecondary
                        )
                        Text(
                            text = if (globalPriorityMode) "По умолч.: Приоритет" else "По умолч.: Цепочка",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    }
                }
                if (filteredPathRules.isEmpty()) {
                    item(key = "empty_paths") {
                        Text(
                            text = if (q.isEmpty()) "Нет правил для путей/доменов. Нажмите «+ Правило»." else "Нет путей по запросу «$search».",
                            fontSize = 11.5.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                } else {
                    items(filteredPathRules, key = { "rule_${it.lineIndex}_${it.ruleType}_${it.value}" }) { rule ->
                        val parsedHops = remember(rule.target) { ProxyLinkParser.parseTargetWithMode(rule.target).second }
                        val firstHopColor = if (parsedHops.isNotEmpty()) {
                            ProxyColorPalette.colorFor(parsedHops.first(), appsProxyColors, palette.isDark)
                        } else palette.primary
                        val isMatchRule = rule.ruleType.equals("MATCH", ignoreCase = true)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    if (rule.enabled) firstHopColor.copy(alpha = 0.55f) else palette.border,
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Row(
                                    modifier = Modifier.weight(0.50f),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Checkbox(
                                        checked = rule.enabled,
                                        onCheckedChange = { checked ->
                                            pendingQuickAdd = null
                                            val updated = ProxyLinkParser.updateRuleLineAt(
                                                rulesYaml = rulesYaml,
                                                lineIndex = rule.lineIndex,
                                                enabled = checked,
                                                ruleType = rule.ruleType,
                                                value = rule.value,
                                                target = rule.target,
                                                modifiers = rule.modifiers,
                                                inlineComment = rule.inlineComment
                                            )
                                            if (updated != rulesYaml) {
                                                val label = if (isMatchRule) "MATCH" else "${rule.ruleType},${rule.value}"
                                                onMutateRulesAndSave(updated, if (checked) "Вкл. $label" else "Выкл. $label")
                                                bannerText = if (checked) "Правило включено: $label" else "Правило отключено: $label"
                                            }
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = firstHopColor,
                                            uncheckedColor = palette.textMuted,
                                            checkmarkColor = Color.White
                                        ),
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (isMatchRule) "MATCH (по умолчанию)" else rule.value,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = if (isMatchRule) FontFamily.Default else FontFamily.Monospace,
                                            color = if (rule.enabled) palette.textPrimary else palette.textMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = rule.ruleType,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.primary,
                                                modifier = Modifier
                                                    .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                            if (rule.modifiers.isNotBlank()) {
                                                Text(
                                                    text = rule.modifiers,
                                                    fontSize = 9.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = palette.textMuted
                                                )
                                            }
                                        }
                                    }
                                }

                                RuleTargetFlowChips(
                                    rawTarget = rule.target,
                                    enabled = rule.enabled,
                                    globalPriorityMode = globalPriorityMode,
                                    palette = palette,
                                    modifier = Modifier.weight(0.50f),
                                    onClick = {
                                        pendingQuickAdd = null
                                        proxyPickerRule = rule
                                    }
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = {
                                        pendingQuickAdd = null
                                        proxyPickerRule = rule
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.primary,
                                        contentColor = palette.primaryContent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(29.dp)
                                ) { Text("Proxy / Цепочка ▾", fontSize = 10.5.sp, color = palette.primaryContent) }

                                OutlinedButton(
                                    onClick = {
                                        pendingQuickAdd = null
                                        editingDraft = RuleEditorDraft(
                                            existingLineIndex = rule.lineIndex,
                                            ruleType = rule.ruleType,
                                            value = rule.value,
                                            target = rule.target,
                                            modifiers = rule.modifiers,
                                            enabled = rule.enabled,
                                            inlineComment = rule.inlineComment
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(29.dp)
                                ) { Text("✎ Изменить", fontSize = 10.5.sp, color = palette.textPrimary) }

                                if (!isMatchRule) {
                                    OutlinedButton(
                                        onClick = {
                                            pendingQuickAdd = null
                                            val updated = ProxyLinkParser.deleteRuleLineAt(rulesYaml, rule.lineIndex)
                                            if (updated != rulesYaml) {
                                                onMutateRulesAndSave(updated, "Удалено: ${rule.ruleType},${rule.value}")
                                                bannerText = "Удалено правило: ${rule.value}"
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(29.dp)
                                    ) { Text("✕", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.danger) }
                                }
                            }
                        }
                    }
                }
            }

            if (showRecent) {
                item(key = "hdr_recent") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Недавние без правила — через MATCH (${filteredRecent.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textSecondary
                        )
                        Text(
                            text = "Адреса из недавних соединений, прошедших по общему правилу MATCH.",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    }
                }
                if (filteredRecent.isEmpty()) {
                    item(key = "empty_recent") {
                        Text(
                            text = if (monitorState.activeConnections.isEmpty() && monitorState.closedConnections.isEmpty()) {
                                "Пока нет данных: запустите VPN и откройте сайты/приложения — пути через MATCH появятся здесь."
                            } else {
                                "Нет недавних ненастроенных адресов через MATCH."
                            },
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                } else {
                    items(filteredRecent, key = { "recent_${it.host}" }) { cand ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cand.host,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaParts = buildList {
                                        add("MATCH → ${cand.currentRoute}")
                                        add("${cand.hitCount} соед.")
                                        if (cand.totalBytes > 0L) add(MihomoMonitor.formatBytes(cand.totalBytes))
                                        if (cand.sampleProcess.isNotBlank()) add(cand.sampleProcess)
                                    }
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        fontSize = 10.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = cand.suggestedRuleType,
                                    fontSize = 9.5.sp,
                                    color = palette.textSecondary,
                                    modifier = Modifier
                                        .background(palette.surface, RoundedCornerShape(4.dp))
                                        .border(0.75.dp, palette.border, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        pendingQuickAdd = null
                                        proxyPickerRecent = cand
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.primary,
                                        contentColor = palette.primaryContent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(29.dp)
                                ) { Text("+ Proxy / Цепочка ▾", fontSize = 10.5.sp, color = palette.primaryContent) }

                                OutlinedButton(
                                    onClick = {
                                        pendingQuickAdd = null
                                        editingDraft = RuleEditorDraft(
                                            existingLineIndex = null,
                                            ruleType = cand.suggestedRuleType,
                                            value = cand.suggestedRuleValue,
                                            target = defaultNewTarget,
                                            modifiers = cand.suggestedModifiers,
                                            enabled = true
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(29.dp)
                                ) { Text("⚙ Настроить", fontSize = 10.5.sp, color = palette.textPrimary) }

                                OutlinedButton(
                                    onClick = {
                                        onCopyText("Host", cand.host)
                                        bannerText = "Скопирован адрес: ${cand.host}"
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(29.dp)
                                ) { Text("Копир.", fontSize = 10.5.sp, color = palette.textPrimary) }
                            }
                        }
                    }
                }
            }

            if (showApps) {
                item(key = "hdr_apps") {
                    Text(
                        text = "Приложения (${filteredApps.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                if (loading) {
                    item(key = "loading_apps") {
                        Text("Загрузка списка приложений...", fontSize = 12.sp, color = palette.textMuted)
                    }
                } else {
                    items(filteredApps, key = { "app_${it.packageName}" }) { app ->
                        val ruleStatus = appRuleStatuses[app.packageName]
                        val ruleHops = remember(ruleStatus?.target) {
                            if (ruleStatus == null) emptyList() else parseProxyChainHops(ruleStatus.target)
                        }
                        val firstHopColor = if (ruleHops.isNotEmpty()) {
                            ProxyColorPalette.colorFor(ruleHops.first(), appsProxyColors, palette.isDark)
                        } else palette.primary
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    if (ruleStatus != null && ruleStatus.enabled) firstHopColor.copy(alpha = 0.55f) else palette.border,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    if (pendingQuickAdd != null) pendingQuickAdd = null
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Row(
                                    modifier = Modifier.weight(if (ruleStatus != null) 0.46f else 0.82f),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    if (ruleStatus != null) {
                                        Checkbox(
                                            checked = ruleStatus.enabled,
                                            onCheckedChange = { checked ->
                                                pendingQuickAdd = null
                                                val updatedYaml = toggleAppRuleInYaml(rulesYaml, app.packageName, checked)
                                                if (updatedYaml != rulesYaml) {
                                                    onMutateRulesAndSave(
                                                        updatedYaml,
                                                        if (checked) "Вкл. ${app.packageName}" else "Выкл. ${app.packageName}"
                                                    )
                                                    bannerText = if (checked) {
                                                        "Правило включено: ${app.packageName} (${formatProxyChainDisplay(ruleStatus.target, globalPriorityMode)})"
                                                    } else {
                                                        "Правило закомментировано: ${app.packageName}"
                                                    }
                                                }
                                            },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = firstHopColor,
                                                uncheckedColor = palette.textMuted,
                                                checkmarkColor = Color.White
                                            ),
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = app.packageName,
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text("UID ${app.uid}", fontSize = 9.5.sp, color = palette.textMuted)
                                    }
                                }

                                if (ruleStatus != null) {
                                    RuleTargetFlowChips(
                                        rawTarget = ruleStatus.target,
                                        enabled = ruleStatus.enabled,
                                        globalPriorityMode = globalPriorityMode,
                                        palette = palette,
                                        modifier = Modifier.weight(0.54f),
                                        onClick = {
                                            pendingQuickAdd = null
                                            proxyPickerApp = app
                                        }
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        pendingQuickAdd = null
                                        onCopyText("PROCESS-NAME", app.packageName)
                                        bannerText = "Скопирован пакет: ${app.packageName}"
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text("Пакет", fontSize = 11.sp, color = palette.textPrimary) }

                                OutlinedButton(
                                    onClick = {
                                        val rule = "  - PROCESS-NAME,${app.packageName},DIRECT"
                                        onCopyText("Rule DIRECT", rule)
                                        bannerText = "Скопировано: PROCESS-NAME,${app.packageName},DIRECT"
                                        pendingQuickAdd = PendingQuickAdd(app.packageName, "DIRECT", rule)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text("DIRECT", fontSize = 11.sp, color = palette.textPrimary) }

                                Button(
                                    onClick = {
                                        pendingQuickAdd = null
                                        proxyPickerApp = app
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.primary,
                                        contentColor = palette.primaryContent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text("Proxy / Цепочка ▾", fontSize = 11.sp, color = palette.primaryContent) }
                            }
                        }
                    }
                }
            }
        }
    }

    val pickedApp = proxyPickerApp
    if (pickedApp != null) {
        val currentRuleTarget = appRuleStatuses[pickedApp.packageName]?.target.orEmpty()
        ProxyChainPickerDialog(
            title = pickedApp.label,
            subtitle = pickedApp.packageName,
            candidates = pickerCandidates,
            initialTarget = currentRuleTarget,
            allowModeSelection = true,
            globalPriorityMode = globalPriorityMode,
            palette = palette,
            onDismiss = { proxyPickerApp = null },
            onConfirm = { selectedTarget ->
                val (updatedYaml, updatedExisting) = upsertAppRuleInYaml(
                    rulesYaml = rulesYaml,
                    packageName = pickedApp.packageName,
                    target = selectedTarget
                )
                val prettyTarget = formatProxyChainDisplay(selectedTarget, globalPriorityMode)
                if (updatedExisting) {
                    onMutateRulesAndSave(updatedYaml, "Обновл. ${pickedApp.packageName} → $prettyTarget")
                    bannerText = "Обновлено правило: ${pickedApp.label} → $prettyTarget"
                } else {
                    onMutateRulesAndSave(updatedYaml, "+ ${pickedApp.packageName} → $prettyTarget")
                    bannerText = "Добавлено правило: ${pickedApp.label} → $prettyTarget"
                }
                proxyPickerApp = null
            }
        )
    }

    val pickedRule = proxyPickerRule
    if (pickedRule != null) {
        ProxyChainPickerDialog(
            title = if (pickedRule.ruleType.equals("MATCH", true)) "Правило MATCH" else pickedRule.value,
            subtitle = pickedRule.ruleType,
            candidates = pickerCandidates,
            initialTarget = pickedRule.target,
            allowModeSelection = true,
            globalPriorityMode = globalPriorityMode,
            palette = palette,
            onDismiss = { proxyPickerRule = null },
            onConfirm = { selectedTarget ->
                val updatedYaml = ProxyLinkParser.updateRuleLineAt(
                    rulesYaml = rulesYaml,
                    lineIndex = pickedRule.lineIndex,
                    enabled = pickedRule.enabled,
                    ruleType = pickedRule.ruleType,
                    value = pickedRule.value,
                    target = selectedTarget,
                    modifiers = pickedRule.modifiers,
                    inlineComment = pickedRule.inlineComment
                )
                val prettyTarget = formatProxyChainDisplay(selectedTarget, globalPriorityMode)
                val label = if (pickedRule.ruleType.equals("MATCH", true)) "MATCH" else pickedRule.value
                onMutateRulesAndSave(updatedYaml, "Обновл. $label → $prettyTarget")
                bannerText = "Обновлено правило: $label → $prettyTarget"
                proxyPickerRule = null
            }
        )
    }

    val pickedRecent = proxyPickerRecent
    if (pickedRecent != null) {
        ProxyChainPickerDialog(
            title = pickedRecent.host,
            subtitle = "Новое правило: ${pickedRecent.suggestedRuleType},${pickedRecent.suggestedRuleValue}",
            candidates = pickerCandidates,
            initialTarget = defaultNewTarget,
            allowModeSelection = true,
            globalPriorityMode = globalPriorityMode,
            palette = palette,
            onDismiss = { proxyPickerRecent = null },
            onConfirm = { selectedTarget ->
                val (updatedYaml, updatedExisting) = ProxyLinkParser.upsertPathRule(
                    rulesYaml = rulesYaml,
                    ruleType = pickedRecent.suggestedRuleType,
                    value = pickedRecent.suggestedRuleValue,
                    target = selectedTarget,
                    modifiers = pickedRecent.suggestedModifiers,
                    enabled = true
                )
                val prettyTarget = formatProxyChainDisplay(selectedTarget, globalPriorityMode)
                val verb = if (updatedExisting) "Обновлено" else "Добавлено"
                onMutateRulesAndSave(updatedYaml, "$verb ${pickedRecent.host} → $prettyTarget")
                bannerText = "$verb правило: ${pickedRecent.host} → $prettyTarget"
                proxyPickerRecent = null
            }
        )
    }

    val draft = editingDraft
    if (draft != null) {
        RulePathEditorDialog(
            draft = draft,
            candidates = pickerCandidates,
            globalPriorityMode = globalPriorityMode,
            palette = palette,
            onDismiss = { editingDraft = null },
            onSave = { ruleType, value, target, modifiers, enabled ->
                val prettyTarget = formatProxyChainDisplay(target, globalPriorityMode)
                val updatedYaml = if (draft.existingLineIndex != null) {
                    ProxyLinkParser.updateRuleLineAt(
                        rulesYaml = rulesYaml,
                        lineIndex = draft.existingLineIndex,
                        enabled = enabled,
                        ruleType = ruleType,
                        value = value,
                        target = target,
                        modifiers = modifiers,
                        inlineComment = draft.inlineComment
                    )
                } else {
                    ProxyLinkParser.upsertPathRule(
                        rulesYaml = rulesYaml,
                        ruleType = ruleType,
                        value = value,
                        target = target,
                        modifiers = modifiers,
                        enabled = enabled
                    ).first
                }
                val label = if (ruleType.equals("MATCH", true)) "MATCH" else "$ruleType,$value"
                onMutateRulesAndSave(updatedYaml, "$label → $prettyTarget")
                bannerText = if (draft.existingLineIndex != null) {
                    "Сохранено правило: $label → $prettyTarget"
                } else {
                    "Добавлено правило: $label → $prettyTarget"
                }
                editingDraft = null
            }
        )
    }
}

@Composable
private fun ProxyErrorBanner(
    banner: CoreErrorBannerEvent,
    palette: MwPalette,
    onOpenLogs: () -> Unit,
    onDismiss: () -> Unit,
    onBoundsChanged: (Rect) -> Unit
) {
    val accentRed = if (palette.isDark) Color(0xFFFCA5A5) else palette.danger
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    onBoundsChanged(coords.boundsInRoot())
                }
            }
            .background(palette.dangerSoftBg, RoundedCornerShape(7.dp))
            .border(1.dp, palette.danger.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = "⚠ Ошибка (${banner.source})",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accentRed,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = banner.message,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = palette.textPrimary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "Логи",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = accentRed,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                .clickable(onClick = onOpenLogs)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
        Text(
            text = "✕",
            fontSize = 12.sp,
            color = palette.textMuted,
            modifier = Modifier
                .clickable(onClick = onDismiss)
                .padding(horizontal = 3.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ConfigStatusBanner(
    message: String,
    palette: MwPalette,
    showVpnAction: Boolean,
    onStartVpn: () -> Unit,
    onRestartVpn: () -> Unit,
    onDismiss: () -> Unit,
    onBoundsChanged: (Rect) -> Unit
) {
    val vpnState by CoreState.state.collectAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    onBoundsChanged(coords.boundsInRoot())
                }
            }
            .background(palette.surface, RoundedCornerShape(7.dp))
            .border(1.dp, palette.success.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            fontSize = 11.sp,
            color = palette.success,
            modifier = Modifier.weight(1f)
        )
        if (showVpnAction) {
            if (vpnState.running) {
                Button(
                    onClick = onRestartVpn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (vpnState.configNeedsRestart) palette.warning else palette.primary,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text("↻ Перезапустить", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                }
            } else {
                Button(
                    onClick = onStartVpn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.success,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text("▶ Запустить", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                }
            }
        }
        Text(
            text = "✕",
            fontSize = 12.sp,
            color = palette.textMuted,
            modifier = Modifier
                .clickable(onClick = onDismiss)
                .padding(horizontal = 3.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConfigTab(
    palette: MwPalette,
    savedParts: ConfigParts,
    baseField: TextFieldValue,
    proxiesField: TextFieldValue,
    rulesField: TextFieldValue,
    splitBlocks: Boolean,
    onSplitBlocksChange: (Boolean) -> Unit,
    unifiedField: TextFieldValue,
    onUnifiedFieldChange: (TextFieldValue, Boolean) -> Unit,
    onBatchReplaceUnified: (String, Int) -> Unit,
    allProxyGroupNames: List<String>,
    onStartVpn: () -> Unit,
    onRestartVpn: () -> Unit,
    section0Expanded: Boolean,
    section1Expanded: Boolean,
    section2Expanded: Boolean,
    onToggleSection: (Int) -> Unit,
    onEnsureSectionExpanded: (Int) -> Unit,
    editorScroll: ScrollState,
    lastActiveSection: Int,
    lastCursorOffset: Int,
    onCursorMoved: (Int, Int) -> Unit,
    undoCount: Int,
    redoCount: Int,
    migrationWarning: Boolean,
    versions: List<ConfigVersion>,
    searchVisible: Boolean,
    replaceVisible: Boolean,
    searchExpandedOnly: Boolean,
    searchQuery: String,
    replaceQuery: String,
    activeMatchIndex: Int,
    undoRedoHighlight: HighlightedChange?,
    editorFontSizeSp: Int,
    onEditorFontSizeChange: (Int) -> Unit,
    onSearchVisibleChange: (Boolean) -> Unit,
    onReplaceVisibleChange: (Boolean) -> Unit,
    onSearchExpandedOnlyChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onReplaceQueryChange: (String) -> Unit,
    onActiveMatchIndexChange: (Int) -> Unit,
    onClearChangeHighlight: () -> Unit,
    onFieldChange: (Int, TextFieldValue, Boolean) -> Unit,
    onToggleComment: () -> Unit,
    onBatchReplaceParts: (String, String, String, Int, Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDiscardChanges: () -> Unit,
    onSaveNow: () -> Unit,
    onLoadVersionToDraft: (ConfigVersion) -> Unit,
    onLoadReferenceToDraft: () -> Unit,
    onApplyVersionNow: (ConfigVersion) -> Unit,
    onSaveNamedVersion: (String) -> Unit,
    onRenameVersion: (ConfigVersion, String) -> Unit,
    onOverwriteVersion: (ConfigVersion) -> Unit,
    onDeleteVersion: (ConfigVersion) -> Unit,
    onResetAllToDefault: () -> Unit,
    onResetSectionToDefault: (Int) -> Unit,
    onDismissMigration: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val view = LocalView.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isImeVisible = imeBottomPx > 0 ||
        (ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true)

    // Уведомление в конфиге: держится минимум 5 секунд, затем исчезает при первом взаимодействии с любым элементом вне этого блока;
    // встроенная кнопка перезапуска/запуска скрывается сразу после нажатия.
    var statusBanner by remember { mutableStateOf("") }
    var statusBannerSeq by remember { mutableLongStateOf(0L) }
    var statusBannerReadyToDismiss by remember { mutableStateOf(false) }
    var statusBannerShowVpnAction by remember { mutableStateOf(true) }
    var statusBannerBoundsInRoot by remember { mutableStateOf<Rect?>(null) }
    var configRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun showStatusBanner(msg: String) {
        statusBanner = msg
        statusBannerReadyToDismiss = false
        statusBannerShowVpnAction = true
        statusBannerSeq++
    }

    fun clearStatusBanner() {
        statusBanner = ""
        statusBannerReadyToDismiss = false
        statusBannerShowVpnAction = false
        statusBannerBoundsInRoot = null
    }

    LaunchedEffect(statusBannerSeq) {
        if (statusBanner.isNotEmpty()) {
            statusBannerReadyToDismiss = false
            delay(5_000L)
            statusBannerReadyToDismiss = true
        }
    }

    // Состояние автодополнения аргументов правил (1-й аргумент и 3-й аргумент proxy-group)
    var rulesFieldFocused by remember { mutableStateOf(false) }
    var rulesFieldCoordsState by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rulesTextLayoutState by remember { mutableStateOf<TextLayoutResult?>(null) }
    var dismissedRuleAnchorKey by remember { mutableStateOf<String?>(null) }

    var overflowMenuOpen by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showSaveNamedDialog by remember { mutableStateOf(false) }
    var namedSnapshotInput by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }
    var renamingVersion by remember { mutableStateOf<ConfigVersion?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var overwritingVersion by remember { mutableStateOf<ConfigVersion?>(null) }
    var deletingVersion by remember { mutableStateOf<ConfigVersion?>(null) }
    var fullDiffModal by remember { mutableStateOf<Triple<String, String, ConfigDiffResult>?>(null) }
    var showConfigChainDialog by remember { mutableStateOf(false) }
    var configChainRuleLineIdx by remember { mutableStateOf<Int?>(null) }
    var configChainInitialTarget by remember { mutableStateOf("") }
    var configChainSubtitle by remember { mutableStateOf("") }

    // Режим просмотра стандартного шаблона конфига (в том же редакторе, без сохранения изменений)
    var isViewingDefault by rememberSaveable { mutableStateOf(false) }
    var previewBaseField by remember { mutableStateOf(TextFieldValue(CoreState.defaultBaseConfigYaml)) }
    var previewProxiesField by remember { mutableStateOf(TextFieldValue(CoreState.defaultProxiesConfigYaml)) }
    var previewRulesField by remember { mutableStateOf(TextFieldValue(CoreState.defaultRulesConfigYaml)) }
    var previewExpanded0 by rememberSaveable { mutableStateOf(true) }
    var previewExpanded1 by rememberSaveable { mutableStateOf(true) }
    var previewExpanded2 by rememberSaveable { mutableStateOf(true) }
    val previewScroll = rememberScrollState()

    val activeScroll = if (isViewingDefault) previewScroll else editorScroll
    val effBaseField = if (isViewingDefault) previewBaseField else baseField
    val effProxiesField = if (isViewingDefault) previewProxiesField else proxiesField
    val effRulesField = if (isViewingDefault) previewRulesField else rulesField
    val effExpanded0 = if (isViewingDefault) previewExpanded0 else section0Expanded
    val effExpanded1 = if (isViewingDefault) previewExpanded1 else section1Expanded
    val effExpanded2 = if (isViewingDefault) previewExpanded2 else section2Expanded

    fun ensureEffectiveSectionExpanded(sec: Int) {
        if (isViewingDefault) {
            when (sec) {
                0 -> previewExpanded0 = true
                1 -> previewExpanded1 = true
                else -> previewExpanded2 = true
            }
        } else {
            onEnsureSectionExpanded(sec)
        }
    }

    fun toggleEffectiveSection(sec: Int) {
        if (isViewingDefault) {
            when (sec) {
                0 -> previewExpanded0 = !previewExpanded0
                1 -> previewExpanded1 = !previewExpanded1
                else -> previewExpanded2 = !previewExpanded2
            }
        } else {
            onToggleSection(sec)
        }
    }

    fun enterDefaultPreview() {
        previewBaseField = TextFieldValue(CoreState.defaultBaseConfigYaml)
        previewProxiesField = TextFieldValue(CoreState.defaultProxiesConfigYaml)
        previewRulesField = TextFieldValue(CoreState.defaultRulesConfigYaml)
        previewExpanded0 = true
        previewExpanded1 = true
        previewExpanded2 = true
        onReplaceVisibleChange(false)
        onActiveMatchIndexChange(0)
        focusManager.clearFocus(force = true)
        isViewingDefault = true
        scope.launch { previewScroll.scrollTo(0) }
    }

    fun exitDefaultPreview() {
        onActiveMatchIndexChange(0)
        focusManager.clearFocus(force = true)
        isViewingDefault = false
    }

    val focusRequesters = remember { List(3) { FocusRequester() } }
    val searchFocusRequester = remember { FocusRequester() }
    val replaceFocusRequester = remember { FocusRequester() }
    var searchFieldValue by remember { mutableStateOf(TextFieldValue(searchQuery, TextRange(searchQuery.length))) }
    var replaceFieldValue by remember { mutableStateOf(TextFieldValue(replaceQuery, TextRange(replaceQuery.length))) }
    var searchFocusSeq by remember { mutableIntStateOf(0) }
    var replaceFocusSeq by remember { mutableIntStateOf(0) }
    var prevSearchVisible by remember { mutableStateOf(searchVisible) }
    var prevReplaceVisible by remember { mutableStateOf(replaceVisible) }
    var isSearchOrReplaceFocused by remember { mutableStateOf(false) }

    LaunchedEffect(searchQuery) {
        if (searchFieldValue.text != searchQuery) {
            searchFieldValue = TextFieldValue(searchQuery, TextRange(searchQuery.length))
        }
    }
    LaunchedEffect(replaceQuery) {
        if (replaceFieldValue.text != replaceQuery) {
            replaceFieldValue = TextFieldValue(replaceQuery, TextRange(replaceQuery.length))
        }
    }

    // При открытии панели поиска сразу переводим фокус в поле поиска, выделяем прошлый запрос (без очистки) и открываем клавиатуру
    LaunchedEffect(searchVisible, isLandscape) {
        if (!isLandscape && searchVisible && !prevSearchVisible) {
            searchFocusSeq++
        }
        prevSearchVisible = searchVisible
    }

    // При включении панели замены (в ландшафте или при уже открытом поиске в портрете) фокусируем поле замены и открываем клавиатуру
    LaunchedEffect(replaceVisible, searchVisible, isLandscape) {
        val searchWasAlreadyOpen = isLandscape || (searchVisible && prevSearchVisible)
        if (!isViewingDefault && replaceVisible && !prevReplaceVisible && searchWasAlreadyOpen) {
            replaceFocusSeq++
        }
        prevReplaceVisible = replaceVisible
    }

    LaunchedEffect(searchFocusSeq) {
        if (searchFocusSeq > 0) {
            val textAtOpen = searchFieldValue.text
            withFrameNanos { }
            delay(35)
            if (searchFieldValue.text == textAtOpen) {
                searchFieldValue = searchFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            runCatching { searchFocusRequester.requestFocus() }
            keyboardController?.show()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            @Suppress("DEPRECATION")
            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            withFrameNanos { }
            delay(25)
            if (searchFieldValue.text == textAtOpen) {
                searchFieldValue = searchFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            keyboardController?.show()
        }
    }

    LaunchedEffect(replaceFocusSeq) {
        if (replaceFocusSeq > 0) {
            val textAtOpen = replaceFieldValue.text
            withFrameNanos { }
            delay(35)
            if (replaceFieldValue.text == textAtOpen) {
                replaceFieldValue = replaceFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            runCatching { replaceFocusRequester.requestFocus() }
            keyboardController?.show()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            @Suppress("DEPRECATION")
            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            withFrameNanos { }
            delay(25)
            if (replaceFieldValue.text == textAtOpen) {
                replaceFieldValue = replaceFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            keyboardController?.show()
        }
    }

    var viewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val blockFieldCoords = remember { mutableListOf<LayoutCoordinates?>(null, null, null) }
    val blockLayouts = remember { mutableListOf<TextLayoutResult?>(null, null, null) }
    var editorViewportHeightPx by remember { mutableIntStateOf(0) }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    // Отключаем встроенные скачки BringIntoView у BasicTextField при тапе/фокусе
    val noBringIntoViewSpec = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float = 0f
        }
    }

    // Точный живой расчёт координат курсора относительно видимого окна редактора
    fun getCurrentCursorViewportBoundsY(): Pair<Float, Float>? {
        val sec = lastActiveSection.coerceIn(0, 2)
        val expanded = when (sec) {
            0 -> effExpanded0
            1 -> effExpanded1
            else -> effExpanded2
        }
        if (!expanded) return null
        val vp = viewportCoords ?: return null
        val fc = blockFieldCoords[sec] ?: return null
        if (!vp.isAttached || !fc.isAttached) return null
        val layout = blockLayouts[sec] ?: return null
        val text = when (sec) {
            0 -> effBaseField.text
            1 -> effProxiesField.text
            else -> effRulesField.text
        }
        if (text.isEmpty() || layout.layoutInput.text.length != text.length) return null
        val safePos = lastCursorOffset.coerceIn(0, text.length)
        val line = layout.getLineForOffset(safePos)
        val fieldTopInViewport = vp.localPositionOf(fc, Offset.Zero).y
        return (fieldTopInViewport + layout.getLineTop(line)) to (fieldTopInViewport + layout.getLineBottom(line))
    }

    // Умная прокрутка при открытии клавиатуры: сдвигаем ТОЛЬКО если курсор был виден до открытия и оказался под клавиатурой
    var preImeViewportHeightPx by remember { mutableIntStateOf(0) }
    var wasImeOpen by remember { mutableStateOf(false) }
    var allowKeyboardUncoverScroll by remember { mutableStateOf(false) }

    LaunchedEffect(imeBottomPx, editorViewportHeightPx, isViewingDefault, isSearchOrReplaceFocused) {
        if (imeBottomPx <= 0) {
            wasImeOpen = false
            allowKeyboardUncoverScroll = false
            if (editorViewportHeightPx > 0) {
                preImeViewportHeightPx = editorViewportHeightPx
            }
        } else {
            if (!wasImeOpen) {
                wasImeOpen = true
                val bounds = getCurrentCursorViewportBoundsY()
                val fullHeight = if (preImeViewportHeightPx > 0) preImeViewportHeightPx else editorViewportHeightPx
                // Если открыта клавиатура для поля поиска/замены или курсор был вне экрана — редактор не сдвигаем
                allowKeyboardUncoverScroll = !isViewingDefault &&
                    !isSearchOrReplaceFocused &&
                    bounds != null &&
                    bounds.second >= 0f &&
                    bounds.first <= fullHeight.toFloat()
            }
            if (allowKeyboardUncoverScroll && editorViewportHeightPx > 0) {
                val bounds = getCurrentCursorViewportBoundsY()
                if (bounds != null) {
                    val marginPx = with(density) { 24.dp.toPx() }
                    val limitBottom = editorViewportHeightPx - marginPx
                    if (bounds.second > limitBottom) {
                        val delta = bounds.second - limitBottom
                        val target = (activeScroll.value + delta)
                            .toInt()
                            .coerceIn(0, activeScroll.maxValue)
                        if (target > activeScroll.value) {
                            activeScroll.scrollTo(target)
                        }
                    }
                }
            }
        }
    }

    // Стабилизация прокрутки при открытии/закрытии/изменении высоты панели поиска (нижняя строка остаётся на месте)
    var searchPanelHeightPx by remember { mutableIntStateOf(0) }
    var lastAppliedSearchHeightPx by remember { mutableIntStateOf(-1) }
    LaunchedEffect(searchPanelHeightPx) {
        if (lastAppliedSearchHeightPx >= 0) {
            val delta = searchPanelHeightPx - lastAppliedSearchHeightPx
            if (delta != 0) {
                val target = (activeScroll.value + delta).coerceIn(0, activeScroll.maxValue)
                activeScroll.scrollTo(target)
            }
        }
        lastAppliedSearchHeightPx = searchPanelHeightPx
    }

    // Точная прокрутка к символу в нужном блоке на базе живых LayoutCoordinates (без кривых смещений)
    suspend fun scrollToOffsetInSection(section: Int, charOffset: Int) {
        val targetSec = if (!splitBlocks && !isViewingDefault) 0 else section
        if (splitBlocks || isViewingDefault) {
            ensureEffectiveSectionExpanded(targetSec)
        }
        for (attempt in 0 until 18) {
            delay(28)
            val vp = viewportCoords ?: continue
            val fc = blockFieldCoords[targetSec] ?: continue
            if (!vp.isAttached || !fc.isAttached) continue
            val text = if (!splitBlocks && !isViewingDefault) {
                unifiedField.text
            } else {
                when (targetSec) {
                    0 -> effBaseField.text
                    1 -> effProxiesField.text
                    else -> effRulesField.text
                }
            }
            val fieldTopInViewport = vp.localPositionOf(fc, Offset.Zero).y
            val desiredYInViewport = (editorViewportHeightPx * 0.30f).coerceAtLeast(16f)
            if (text.isEmpty()) {
                val delta = fieldTopInViewport - desiredYInViewport
                val target = (activeScroll.value + delta).toInt().coerceIn(0, activeScroll.maxValue)
                activeScroll.animateScrollTo(target)
                return
            }
            val safePos = charOffset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
            val layout = blockLayouts[targetSec]
            if (layout != null && layout.layoutInput.text.length == text.length) {
                val line = layout.getLineForOffset(safePos)
                val lineTop = layout.getLineTop(line)
                val matchYInViewport = fieldTopInViewport + lineTop
                val delta = matchYInViewport - desiredYInViewport
                val target = (activeScroll.value + delta).toInt().coerceIn(0, activeScroll.maxValue)
                activeScroll.animateScrollTo(target)
                return
            }
            // На последних попытках используем точный пропорциональный фоллбэк по номеру строки,
            // чтобы прокрутка сработала даже на больших конфигах во время пересчёта подсветки
            if (attempt >= 14) {
                val totalLines = (text.count { it == '\n' } + 1).coerceAtLeast(1)
                val targetLine = text.substring(0, safePos).count { it == '\n' }
                val estY = fieldTopInViewport + (fc.size.height.toFloat() * (targetLine.toFloat() / totalLines.toFloat()))
                val delta = estY - desiredYInViewport
                val target = (activeScroll.value + delta).toInt().coerceIn(0, activeScroll.maxValue)
                activeScroll.animateScrollTo(target)
                return
            }
        }
    }

    // Автопрокрутка и подсветка изменённого места при нажатии Отмена / Возврат
    LaunchedEffect(undoRedoHighlight?.seq) {
        val hl = undoRedoHighlight ?: return@LaunchedEffect
        if (!isViewingDefault) {
            scrollToOffsetInSection(hl.section, hl.range.start)
        }
        delay(4500)
        if (undoRedoHighlight?.seq == hl.seq) {
            onClearChangeHighlight()
        }
    }

    val isDirty0 = !isViewingDefault && baseField.text != savedParts.base
    val isDirty1 = !isViewingDefault && proxiesField.text != savedParts.proxies
    val isDirty2 = !isViewingDefault && rulesField.text != savedParts.rules
    val anyDirty = !isViewingDefault && if (splitBlocks) {
        baseField.text != savedParts.base || proxiesField.text != savedParts.proxies || rulesField.text != savedParts.rules
    } else {
        unifiedField.text != savedParts.combineToConfigYaml()
    }
    val canSave = !isViewingDefault && anyDirty
    val canUndo = !isViewingDefault && undoCount > 0
    val canRedo = !isViewingDefault && redoCount > 0

    fun isSectionSearchable(sec: Int): Boolean {
        if (!splitBlocks && !isViewingDefault) return sec == 0
        if (!searchExpandedOnly) return true
        return when (sec) {
            0 -> effExpanded0
            1 -> effExpanded1
            else -> effExpanded2
        }
    }

    // Глобальный поиск по блокам (с учётом галочки «Только развёрн.» и режима сплошного YAML)
    val globalMatches = remember(
        splitBlocks,
        isViewingDefault,
        effBaseField.text,
        effProxiesField.text,
        effRulesField.text,
        unifiedField.text,
        searchQuery,
        searchExpandedOnly,
        effExpanded0,
        effExpanded1,
        effExpanded2
    ) {
        if (searchQuery.isBlank()) {
            emptyList()
        } else if (!splitBlocks && !isViewingDefault) {
            findAllMatches(unifiedField.text, searchQuery).map { GlobalMatch(0, it) }
        } else {
            buildList {
                if (!searchExpandedOnly || effExpanded0) {
                    findAllMatches(effBaseField.text, searchQuery).forEach { add(GlobalMatch(0, it)) }
                }
                if (!searchExpandedOnly || effExpanded1) {
                    findAllMatches(effProxiesField.text, searchQuery).forEach { add(GlobalMatch(1, it)) }
                }
                if (!searchExpandedOnly || effExpanded2) {
                    findAllMatches(effRulesField.text, searchQuery).forEach { add(GlobalMatch(2, it)) }
                }
            }
        }
    }

    val safeMatchIndex = if (globalMatches.isEmpty()) 0 else activeMatchIndex.coerceIn(0, globalMatches.lastIndex)
    val activeMatch = globalMatches.getOrNull(safeMatchIndex)

    fun scrollToMatch(match: GlobalMatch) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            scrollToOffsetInSection(match.section, match.range.start)
        }
    }

    fun handleSearchQueryTyped(q: String) {
        onSearchQueryChange(q)
        if (q.isNotBlank()) {
            val nextMatches = if (!splitBlocks && !isViewingDefault) {
                findAllMatches(unifiedField.text, q).map { GlobalMatch(0, it) }
            } else {
                buildList {
                    if (isSectionSearchable(0)) findAllMatches(effBaseField.text, q).forEach { add(GlobalMatch(0, it)) }
                    if (isSectionSearchable(1)) findAllMatches(effProxiesField.text, q).forEach { add(GlobalMatch(1, it)) }
                    if (isSectionSearchable(2)) findAllMatches(effRulesField.text, q).forEach { add(GlobalMatch(2, it)) }
                }
            }
            if (nextMatches.isNotEmpty()) {
                val idx = if (isViewingDefault) {
                    0
                } else {
                    val activeSec = if (splitBlocks) lastActiveSection else 0
                    nextMatches.indexOfFirst { m ->
                        m.section > activeSec ||
                            (m.section == activeSec && m.range.start >= lastCursorOffset)
                    }.let { if (it >= 0) it else 0 }
                }
                onActiveMatchIndexChange(idx)
                scrollToMatch(nextMatches[idx])
            } else {
                onActiveMatchIndexChange(0)
            }
        } else {
            onActiveMatchIndexChange(0)
        }
    }

    fun toggleKeyboard() {
        val currentlyVisible = imeBottomPx > 0 ||
            (ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
        if (currentlyVisible) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        } else if (!isViewingDefault) {
            val sec = if (splitBlocks) lastActiveSection.coerceIn(0, 2) else 0
            if (splitBlocks) onEnsureSectionExpanded(sec)
            scope.launch {
                delay(30)
                runCatching { focusRequesters[sec].requestFocus() }
                keyboardController?.show()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                @Suppress("DEPRECATION")
                imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    fun findFromCursor(): Int {
        if (globalMatches.isEmpty()) return 0
        if (isViewingDefault) return 0
        val activeSec = if (splitBlocks) lastActiveSection else 0
        val idx = globalMatches.indexOfFirst { m ->
            m.section > activeSec ||
                (m.section == activeSec && m.range.start >= lastCursorOffset)
        }
        return if (idx >= 0) idx else 0
    }

    fun replaceActiveAndMove(direction: Int) {
        if (isViewingDefault) return
        val m = activeMatch ?: return
        if (!splitBlocks) {
            val src = unifiedField.text
            if (m.range.start < 0 || m.range.end > src.length) return
            val replaced = src.substring(0, m.range.start) + replaceQuery + src.substring(m.range.end)
            val newOffset = m.range.start + replaceQuery.length
            onBatchReplaceUnified(replaced, newOffset)
            val nextList = findAllMatches(replaced, searchQuery).map { GlobalMatch(0, it) }
            if (nextList.isEmpty()) {
                onActiveMatchIndexChange(0)
                showStatusBanner("Заменено, совпадений больше нет")
                return
            }
            val nextIdx = if (direction >= 0) {
                nextList.indexOfFirst { it.range.start >= newOffset }.let { if (it >= 0) it else 0 }
            } else {
                nextList.indexOfLast { it.range.start < m.range.start }.let { if (it >= 0) it else nextList.lastIndex }
            }
            onActiveMatchIndexChange(nextIdx)
            scrollToMatch(nextList[nextIdx])
            return
        }
        val curTexts = arrayOf(baseField.text, proxiesField.text, rulesField.text)
        val src = curTexts[m.section]
        if (m.range.start < 0 || m.range.end > src.length) return
        val replaced = src.substring(0, m.range.start) + replaceQuery + src.substring(m.range.end)
        curTexts[m.section] = replaced
        val newOffset = m.range.start + replaceQuery.length
        onBatchReplaceParts(curTexts[0], curTexts[1], curTexts[2], m.section, newOffset)

        val nextList = buildList {
            if (isSectionSearchable(0)) findAllMatches(curTexts[0], searchQuery).forEach { add(GlobalMatch(0, it)) }
            if (isSectionSearchable(1)) findAllMatches(curTexts[1], searchQuery).forEach { add(GlobalMatch(1, it)) }
            if (isSectionSearchable(2)) findAllMatches(curTexts[2], searchQuery).forEach { add(GlobalMatch(2, it)) }
        }
        if (nextList.isEmpty()) {
            onActiveMatchIndexChange(0)
            showStatusBanner("Заменено, совпадений больше нет")
            return
        }
        val nextIdx = if (direction >= 0) {
            val found = nextList.indexOfFirst { nm ->
                nm.section > m.section || (nm.section == m.section && nm.range.start >= newOffset)
            }
            if (found >= 0) found else 0
        } else {
            val found = nextList.indexOfLast { nm ->
                nm.section < m.section || (nm.section == m.section && nm.range.start < m.range.start)
            }
            if (found >= 0) found else nextList.lastIndex
        }
        onActiveMatchIndexChange(nextIdx)
        scrollToMatch(nextList[nextIdx])
    }

    fun replaceAllMatches() {
        if (isViewingDefault) return
        if (searchQuery.isBlank() || globalMatches.isEmpty()) return
        val regex = Regex(Regex.escape(searchQuery), RegexOption.IGNORE_CASE)
        val count = globalMatches.size
        if (!splitBlocks) {
            val nextUnified = regex.replace(unifiedField.text, Regex.escapeReplacement(replaceQuery))
            onBatchReplaceUnified(nextUnified, lastCursorOffset.coerceIn(0, nextUnified.length))
        } else {
            val b = if (isSectionSearchable(0)) regex.replace(baseField.text, Regex.escapeReplacement(replaceQuery)) else baseField.text
            val p = if (isSectionSearchable(1)) regex.replace(proxiesField.text, Regex.escapeReplacement(replaceQuery)) else proxiesField.text
            val r = if (isSectionSearchable(2)) regex.replace(rulesField.text, Regex.escapeReplacement(replaceQuery)) else rulesField.text
            onBatchReplaceParts(b, p, r, lastActiveSection, lastCursorOffset)
        }
        onActiveMatchIndexChange(0)
        showStatusBanner("Заменено совпадений: $count")
    }

    // В горизонтальной ориентации поиск всегда отображается на верхней панели
    val searchHighlightsActive = isLandscape || searchVisible

    val configProxyColors = LocalProxyColors.current

    val vt0 = remember(searchQuery, activeMatch, searchHighlightsActive, searchExpandedOnly, effExpanded0, undoRedoHighlight, isViewingDefault, palette.isDark, configProxyColors) {
        val searchEnabled = searchHighlightsActive && (!searchExpandedOnly || effExpanded0)
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchEnabled) searchQuery else "",
            activeMatchRange = if (searchEnabled && activeMatch?.section == 0) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 0) undoRedoHighlight.range else null,
            isDark = palette.isDark,
            proxyColors = configProxyColors
        )
    }
    val vt1 = remember(searchQuery, activeMatch, searchHighlightsActive, searchExpandedOnly, effExpanded1, undoRedoHighlight, isViewingDefault, palette.isDark, configProxyColors) {
        val searchEnabled = searchHighlightsActive && (!searchExpandedOnly || effExpanded1)
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchEnabled) searchQuery else "",
            activeMatchRange = if (searchEnabled && activeMatch?.section == 1) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 1) undoRedoHighlight.range else null,
            isDark = palette.isDark,
            proxyColors = configProxyColors
        )
    }
    val vt2 = remember(searchQuery, activeMatch, searchHighlightsActive, searchExpandedOnly, effExpanded2, undoRedoHighlight, isViewingDefault, palette.isDark, configProxyColors) {
        val searchEnabled = searchHighlightsActive && (!searchExpandedOnly || effExpanded2)
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchEnabled) searchQuery else "",
            activeMatchRange = if (searchEnabled && activeMatch?.section == 2) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 2) undoRedoHighlight.range else null,
            isDark = palette.isDark,
            proxyColors = configProxyColors
        )
    }
    val vtUnified = remember(searchQuery, activeMatch, searchHighlightsActive, undoRedoHighlight, isViewingDefault, palette.isDark, configProxyColors) {
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchHighlightsActive) searchQuery else "",
            activeMatchRange = if (searchHighlightsActive && activeMatch?.section == 0) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 0) undoRedoHighlight.range else null,
            isDark = palette.isDark,
            proxyColors = configProxyColors
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val ctrl = ev.isCtrlPressed || ev.isMetaPressed
                when {
                    ctrl && ev.key == Key.F -> {
                        if (!isLandscape && !searchVisible) {
                            onSearchVisibleChange(true)
                        } else {
                            searchFocusSeq++
                        }
                        true
                    }
                    ctrl && ev.key == Key.H && !isViewingDefault -> {
                        if (!isLandscape && !searchVisible) {
                            onSearchVisibleChange(true)
                        }
                        if (!replaceVisible) {
                            onReplaceVisibleChange(true)
                        }
                        if (searchQuery.isEmpty()) {
                            searchFocusSeq++
                        } else {
                            replaceFocusSeq++
                        }
                        true
                    }
                    ev.key == Key.Escape && (searchVisible || replaceVisible) -> {
                        onSearchVisibleChange(false)
                        onReplaceVisibleChange(false)
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        true
                    }
                    else -> false
                }
            }
            .onGloballyPositioned { coords -> configRootCoords = coords }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press && statusBanner.isNotEmpty() && statusBannerReadyToDismiss) {
                            val change = event.changes.firstOrNull()
                            if (change != null) {
                                val rootCoords = configRootCoords
                                val bannerRect = statusBannerBoundsInRoot
                                val touchInRoot = if (rootCoords != null && rootCoords.isAttached) {
                                    rootCoords.localToRoot(change.position)
                                } else {
                                    null
                                }
                                val insideBanner = touchInRoot != null && bannerRect != null && bannerRect.contains(touchInRoot)
                                if (!insideBanner) {
                                    clearStatusBanner()
                                }
                            }
                        }
                    }
                }
            },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        var showValidationIssues by remember { mutableStateOf(false) }
        var showSaveErrorConfirm by remember { mutableStateOf(false) }
        val currentComposedYaml = remember(isViewingDefault, splitBlocks, unifiedField.text, effBaseField.text, effProxiesField.text, effRulesField.text) {
            if (!splitBlocks && !isViewingDefault) {
                unifiedField.text
            } else {
                listOf(effBaseField.text, effProxiesField.text, effRulesField.text)
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
            }
        }
        var yamlValidationIssues by remember { mutableStateOf<List<YamlValidationIssue>>(emptyList()) }
        LaunchedEffect(currentComposedYaml) {
            delay(240)
            yamlValidationIssues = YamlValidatorAndSimulator.validateYaml(currentComposedYaml)
            if (yamlValidationIssues.isEmpty()) showValidationIssues = false
        }
        val yamlErrorCount = remember(yamlValidationIssues) {
            yamlValidationIssues.count { it.severity == YamlIssueSeverity.ERROR }
        }
        val yamlWarnCount = remember(yamlValidationIssues) {
            yamlValidationIssues.count { it.severity == YamlIssueSeverity.WARNING }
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
            if (!splitBlocks && !isViewingDefault) {
                val off = offsetForLine(unifiedField.text, targetLineIdx)
                activeScrollJob?.cancel()
                activeScrollJob = scope.launch { scrollToOffsetInSection(0, off) }
            } else {
                val parts = listOf(effBaseField.text, effProxiesField.text, effRulesField.text)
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
                activeScrollJob?.cancel()
                activeScrollJob = scope.launch { scrollToOffsetInSection(targetSec, off) }
            }
        }
        fun triggerSaveWithValidation() {
            val fresh = YamlValidatorAndSimulator.validateYaml(currentComposedYaml)
            yamlValidationIssues = fresh
            if (fresh.any { it.severity == YamlIssueSeverity.ERROR }) {
                showValidationIssues = true
                showSaveErrorConfirm = true
            } else {
                onSaveNow()
                showStatusBanner("Сохранено в config.yaml и историю версий")
            }
        }
        var fontSizeDraft by remember(editorFontSizeSp) { mutableStateOf(editorFontSizeSp.toString()) }

        val valBadgeColor = when {
            yamlErrorCount > 0 -> palette.danger
            yamlWarnCount > 0 -> palette.warning
            else -> palette.success
        }
        val valBadgeBg = when {
            yamlErrorCount > 0 -> palette.dangerSoftBg
            yamlWarnCount > 0 -> palette.warningSoftBg
            else -> palette.successSoftBg
        }
        val valBadgeText = when {
            yamlErrorCount > 0 && yamlWarnCount > 0 -> "❌$yamlErrorCount·⚠$yamlWarnCount"
            yamlErrorCount > 0 -> "❌$yamlErrorCount"
            yamlWarnCount > 0 -> "⚠$yamlWarnCount"
            else -> "✓"
        }

        if (isLandscape) {
            // ГОРИЗОНТАЛЬНАЯ ВЕРСТКА: компактные иконки с подсказками по удержанию, «Версии» отдельно у правого края
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactToolButton(
                    enabled = canSave,
                    filled = true,
                    onClick = { triggerSaveWithValidation() },
                    palette = palette,
                    horizontalPadDp = 0,
                    tooltip = "Сохранить config.yaml (Ctrl+S)",
                    modifier = Modifier.width(34.dp)
                ) {
                    SaveFloppyIcon(tint = if (canSave) Color.White else palette.textMuted, modifier = Modifier.size(15.dp))
                }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    onClick = { onToggleComment() },
                    palette = palette,
                    horizontalPadDp = 0,
                    tooltip = "Закомментировать / раскомментировать строки (#)",
                    modifier = Modifier.width(30.dp)
                ) {
                    Text("#", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (!isViewingDefault) palette.textPrimary else palette.textMuted)
                }

                CompactToolButton(
                    enabled = canUndo,
                    onClick = { onUndo() },
                    palette = palette,
                    horizontalPadDp = 5,
                    tooltip = "Отменить последнее изменение (Ctrl+Z)",
                    modifier = Modifier.widthIn(min = 32.dp)
                ) {
                    Text(
                        text = "↶$undoCount",
                        fontSize = 11.sp,
                        color = if (canUndo) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    enabled = canRedo,
                    onClick = { onRedo() },
                    palette = palette,
                    horizontalPadDp = 5,
                    tooltip = "Повторить отменённое изменение (Ctrl+Y)",
                    modifier = Modifier.widthIn(min = 32.dp)
                ) {
                    Text(
                        text = "↷$redoCount",
                        fontSize = 11.sp,
                        color = if (canRedo) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                }

                // Поле поиска прямо в верхней строке
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.editorBg, RoundedCornerShape(6.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text("Найти...", fontSize = 11.sp, color = palette.textMuted, maxLines = 1)
                        }
                        BasicTextField(
                            value = searchFieldValue,
                            onValueChange = { nextVal ->
                                val textChanged = nextVal.text != searchFieldValue.text
                                searchFieldValue = nextVal
                                if (textChanged) {
                                    handleSearchQueryTyped(nextVal.text)
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                            cursorBrush = SolidColor(palette.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocusRequester)
                                .onFocusChanged { isSearchOrReplaceFocused = it.isFocused }
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Text(
                            text = "✕",
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            modifier = Modifier
                                .clickable {
                                    searchFieldValue = TextFieldValue("")
                                    handleSearchQueryTyped("")
                                }
                                .padding(start = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (globalMatches.isEmpty()) "0/0" else "${safeMatchIndex + 1}/${globalMatches.size}",
                    fontSize = 10.sp,
                    color = palette.textMuted,
                    maxLines = 1
                )

                CompactToolButton(
                    enabled = globalMatches.isNotEmpty(),
                    onClick = {
                        val next = if (safeMatchIndex - 1 < 0) globalMatches.lastIndex else safeMatchIndex - 1
                        onActiveMatchIndexChange(next)
                        scrollToMatch(globalMatches[next])
                    },
                    palette = palette,
                    horizontalPadDp = 0,
                    tooltip = "Предыдущее совпадение",
                    modifier = Modifier.width(28.dp)
                ) { Text("▲", fontSize = 10.sp, color = if (globalMatches.isNotEmpty()) palette.textPrimary else palette.textMuted) }

                CompactToolButton(
                    enabled = globalMatches.isNotEmpty(),
                    onClick = {
                        val next = (safeMatchIndex + 1) % globalMatches.size
                        onActiveMatchIndexChange(next)
                        scrollToMatch(globalMatches[next])
                    },
                    palette = palette,
                    horizontalPadDp = 0,
                    tooltip = "Следующее совпадение",
                    modifier = Modifier.width(28.dp)
                ) { Text("▼", fontSize = 10.sp, color = if (globalMatches.isNotEmpty()) palette.textPrimary else palette.textMuted) }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    active = !isViewingDefault && replaceVisible,
                    onClick = { onReplaceVisibleChange(!replaceVisible) },
                    palette = palette,
                    horizontalPadDp = 5,
                    tooltip = "Показать / скрыть замену текста",
                    modifier = Modifier.widthIn(min = 30.dp)
                ) {
                    Text(
                        text = "⇄",
                        fontSize = 12.sp,
                        fontWeight = if (!isViewingDefault && replaceVisible) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isViewingDefault -> palette.textMuted
                            replaceVisible -> palette.primary
                            else -> palette.textPrimary
                        },
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    active = searchExpandedOnly,
                    onClick = { onSearchExpandedOnlyChange(!searchExpandedOnly) },
                    palette = palette,
                    horizontalPadDp = 5,
                    tooltip = "Искать только в развёрнутых блоках"
                ) {
                    Text(
                        text = "Разв.",
                        fontSize = 9.5.sp,
                        fontWeight = if (searchExpandedOnly) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (searchExpandedOnly) palette.primary else palette.textPrimary,
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    enabled = !isViewingDefault || isImeVisible,
                    active = isImeVisible,
                    onClick = { toggleKeyboard() },
                    palette = palette,
                    horizontalPadDp = 0,
                    tooltip = "Показать / скрыть экранную клавиатуру",
                    modifier = Modifier.width(30.dp)
                ) {
                    Text(
                        "⌨",
                        fontSize = 13.sp,
                        color = when {
                            isImeVisible -> palette.primary
                            isViewingDefault -> palette.textMuted
                            else -> palette.textPrimary
                        }
                    )
                }

                CompactToolButton(
                    enabled = yamlValidationIssues.isNotEmpty(),
                    active = showValidationIssues,
                    onClick = { showValidationIssues = !showValidationIssues },
                    palette = palette,
                    horizontalPadDp = 5,
                    tooltip = if (yamlValidationIssues.isEmpty()) "YAML валиден (ошибок нет)" else "Проверка YAML: ${yamlValidationIssues.size} замеч. (нажмите для перехода)",
                    modifier = Modifier.widthIn(min = 30.dp)
                ) {
                    Text(valBadgeText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = valBadgeColor, maxLines = 1)
                }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    onClick = { showHistoryDialog = true },
                    palette = palette,
                    horizontalPadDp = 0,
                    tooltip = "История версий config.yaml (${versions.size + 1})",
                    modifier = Modifier.width(32.dp)
                ) {
                    Text("🕒", fontSize = 13.sp, color = if (!isViewingDefault) palette.textPrimary else palette.textMuted)
                }

                Box {
                    CompactToolButton(
                        onClick = { overflowMenuOpen = true },
                        palette = palette,
                        horizontalPadDp = 0,
                        tooltip = "Режим редактора, размер шрифта, сброс",
                        modifier = Modifier.width(34.dp)
                    ) {
                        Text("⋮", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    }
                    DropdownMenu(
                        expanded = overflowMenuOpen,
                        onDismissRequest = { overflowMenuOpen = false }
                    ) {
                        if (isViewingDefault) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "← Вернуться к редактированию",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.primary
                                    )
                                },
                                onClick = {
                                    overflowMenuOpen = false
                                    exitDefaultPreview()
                                }
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text("Режим редактора", fontSize = 12.sp, color = palette.textSecondary)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surfaceAlt)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (splitBlocks) palette.primary else Color.Transparent)
                                            .clickable {
                                                onSplitBlocksChange(true)
                                                overflowMenuOpen = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "1·2·3 Блоки",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (splitBlocks) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (splitBlocks) Color.White else palette.textPrimary,
                                            maxLines = 1
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (!splitBlocks) palette.primary else Color.Transparent)
                                            .clickable {
                                                onSplitBlocksChange(false)
                                                overflowMenuOpen = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "Сплошной",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (!splitBlocks) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (!splitBlocks) Color.White else palette.textPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Шрифт (8–28)", fontSize = 13.sp, color = palette.textPrimary)
                            Row(
                                modifier = Modifier
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = fontSizeDraft,
                                    onValueChange = { raw ->
                                        val digits = raw.filter { it.isDigit() }.take(2)
                                        fontSizeDraft = digits
                                        val parsed = digits.toIntOrNull()
                                        if (parsed != null && parsed in 8..28 && parsed != editorFontSizeSp) {
                                            onEditorFontSizeChange(parsed)
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    textStyle = TextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.primary
                                    ),
                                    cursorBrush = SolidColor(palette.primary),
                                    modifier = Modifier.width(26.dp)
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "▲",
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        color = if (editorFontSizeSp < 28) palette.textPrimary else palette.textMuted,
                                        modifier = Modifier
                                            .clickable(enabled = editorFontSizeSp < 28) {
                                                onEditorFontSizeChange((editorFontSizeSp + 1).coerceIn(8, 28))
                                            }
                                            .padding(horizontal = 3.dp)
                                    )
                                    Text(
                                        "▼",
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        color = if (editorFontSizeSp > 8) palette.textPrimary else palette.textMuted,
                                        modifier = Modifier
                                            .clickable(enabled = editorFontSizeSp > 8) {
                                                onEditorFontSizeChange((editorFontSizeSp - 1).coerceIn(8, 28))
                                            }
                                            .padding(horizontal = 3.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Версии (${versions.size + 1})",
                                    fontSize = 13.sp,
                                    color = if (!isViewingDefault) palette.textPrimary else palette.textMuted
                                )
                            },
                            enabled = !isViewingDefault,
                            onClick = {
                                overflowMenuOpen = false
                                showHistoryDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "↗ Открыть config.yaml в системе",
                                    fontSize = 13.sp,
                                    color = palette.textPrimary
                                )
                            },
                            onClick = {
                                overflowMenuOpen = false
                                val cfgFile = File(context.filesDir, "config.yaml")
                                openLocalFileInDefaultApp(context, cfgFile, "text/plain").onFailure { err ->
                                    showStatusBanner("Не удалось открыть файл: ${err.message}")
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Снять правки",
                                    fontSize = 13.sp,
                                    color = if (canSave) palette.textPrimary else palette.textMuted
                                )
                            },
                            enabled = canSave,
                            onClick = {
                                overflowMenuOpen = false
                                onDiscardChanges()
                                showStatusBanner("Несохранённые правки отменены")
                            }
                        )
                        HorizontalDivider(color = palette.divider)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Сброс к шаблону...",
                                    fontSize = 13.sp,
                                    color = if (!isViewingDefault) palette.danger else palette.textMuted
                                )
                            },
                            enabled = !isViewingDefault,
                            onClick = {
                                overflowMenuOpen = false
                                showResetConfirm = true
                            }
                        )
                    }
                }
            }
        } else {
            // ВЕРТИКАЛЬНАЯ ВЕРСТКА: сбалансированные компактные кнопки + отступ + валидатор, «Версии» и «⋮» у правого края
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactToolButton(
                    enabled = canSave,
                    filled = true,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    tooltip = "Сохранить config.yaml",
                    onClick = { triggerSaveWithValidation() },
                    palette = palette,
                    modifier = Modifier.width(34.dp)
                ) {
                    SaveFloppyIcon(tint = if (canSave) Color.White else palette.textMuted)
                }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    tooltip = "Закомментировать / раскомментировать строки (#)",
                    onClick = { onToggleComment() },
                    palette = palette,
                    modifier = Modifier.width(32.dp)
                ) {
                    Text("#", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (!isViewingDefault) palette.textPrimary else palette.textMuted)
                }

                CompactToolButton(
                    active = searchVisible,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    tooltip = "Поиск и замена по config.yaml",
                    onClick = {
                        val next = !searchVisible
                        onSearchVisibleChange(next)
                        if (next && searchQuery.isNotBlank() && globalMatches.isNotEmpty()) {
                            val idx = findFromCursor()
                            onActiveMatchIndexChange(idx)
                            scrollToMatch(globalMatches[idx])
                        }
                    },
                    palette = palette,
                    modifier = Modifier.width(32.dp)
                ) {
                    SearchLensIcon(tint = if (searchVisible) palette.primary else palette.textPrimary)
                }

                CompactToolButton(
                    enabled = canUndo,
                    heightDp = 34,
                    horizontalPadDp = 5,
                    tooltip = "Отменить последнее изменение",
                    onClick = { onUndo() },
                    palette = palette,
                    modifier = Modifier.widthIn(min = 34.dp)
                ) {
                    Text(
                        text = "↶$undoCount",
                        fontSize = 11.5.sp,
                        color = if (canUndo) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    enabled = canRedo,
                    heightDp = 34,
                    horizontalPadDp = 5,
                    tooltip = "Повторить отменённое изменение",
                    onClick = { onRedo() },
                    palette = palette,
                    modifier = Modifier.widthIn(min = 34.dp)
                ) {
                    Text(
                        text = "↷$redoCount",
                        fontSize = 11.5.sp,
                        color = if (canRedo) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    enabled = !isViewingDefault || isImeVisible,
                    active = isImeVisible,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    tooltip = "Показать / скрыть клавиатуру",
                    onClick = { toggleKeyboard() },
                    palette = palette,
                    modifier = Modifier.width(32.dp)
                ) {
                    Text(
                        "⌨",
                        fontSize = 13.5.sp,
                        color = when {
                            isImeVisible -> palette.primary
                            isViewingDefault -> palette.textMuted
                            else -> palette.textPrimary
                        }
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                CompactToolButton(
                    enabled = yamlValidationIssues.isNotEmpty(),
                    active = showValidationIssues,
                    heightDp = 34,
                    horizontalPadDp = 5,
                    tooltip = if (yamlValidationIssues.isEmpty()) "YAML валиден (ошибок нет)" else "Проверка YAML: ${yamlValidationIssues.size} замеч. (нажмите для перехода)",
                    onClick = { showValidationIssues = !showValidationIssues },
                    palette = palette,
                    modifier = Modifier.widthIn(min = 30.dp)
                ) {
                    Text(valBadgeText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = valBadgeColor, maxLines = 1)
                }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    tooltip = "История версий config.yaml (${versions.size + 1})",
                    onClick = { showHistoryDialog = true },
                    palette = palette,
                    modifier = Modifier.width(34.dp)
                ) {
                    Text("🕒", fontSize = 13.5.sp, color = if (!isViewingDefault) palette.textPrimary else palette.textMuted)
                }

                Box {
                    CompactToolButton(
                        heightDp = 34,
                        horizontalPadDp = 0,
                        tooltip = "Режим редактора, шрифт, сброс",
                        onClick = { overflowMenuOpen = true },
                        palette = palette,
                        modifier = Modifier.width(36.dp)
                    ) {
                        Text("⋮", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    }
                    DropdownMenu(
                        expanded = overflowMenuOpen,
                        onDismissRequest = { overflowMenuOpen = false }
                    ) {
                        if (isViewingDefault) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "← Вернуться к редактированию",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.primary
                                    )
                                },
                                onClick = {
                                    overflowMenuOpen = false
                                    exitDefaultPreview()
                                }
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text("Режим редактора", fontSize = 12.sp, color = palette.textSecondary)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surfaceAlt)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (splitBlocks) palette.primary else Color.Transparent)
                                            .clickable {
                                                onSplitBlocksChange(true)
                                                overflowMenuOpen = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "1·2·3 Блоки",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (splitBlocks) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (splitBlocks) Color.White else palette.textPrimary,
                                            maxLines = 1
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (!splitBlocks) palette.primary else Color.Transparent)
                                            .clickable {
                                                onSplitBlocksChange(false)
                                                overflowMenuOpen = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "Сплошной",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (!splitBlocks) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (!splitBlocks) Color.White else palette.textPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Шрифт (8–28)", fontSize = 13.sp, color = palette.textPrimary)
                            Row(
                                modifier = Modifier
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = fontSizeDraft,
                                    onValueChange = { raw ->
                                        val digits = raw.filter { it.isDigit() }.take(2)
                                        fontSizeDraft = digits
                                        val parsed = digits.toIntOrNull()
                                        if (parsed != null && parsed in 8..28 && parsed != editorFontSizeSp) {
                                            onEditorFontSizeChange(parsed)
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    textStyle = TextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.primary
                                    ),
                                    cursorBrush = SolidColor(palette.primary),
                                    modifier = Modifier.width(26.dp)
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "▲",
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        color = if (editorFontSizeSp < 28) palette.textPrimary else palette.textMuted,
                                        modifier = Modifier
                                            .clickable(enabled = editorFontSizeSp < 28) {
                                                onEditorFontSizeChange((editorFontSizeSp + 1).coerceIn(8, 28))
                                            }
                                            .padding(horizontal = 3.dp)
                                    )
                                    Text(
                                        "▼",
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        color = if (editorFontSizeSp > 8) palette.textPrimary else palette.textMuted,
                                        modifier = Modifier
                                            .clickable(enabled = editorFontSizeSp > 8) {
                                                onEditorFontSizeChange((editorFontSizeSp - 1).coerceIn(8, 28))
                                            }
                                            .padding(horizontal = 3.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Версии (${versions.size + 1})",
                                    fontSize = 13.sp,
                                    color = if (!isViewingDefault) palette.textPrimary else palette.textMuted
                                )
                            },
                            enabled = !isViewingDefault,
                            onClick = {
                                overflowMenuOpen = false
                                showHistoryDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "↗ Открыть config.yaml в системе",
                                    fontSize = 13.sp,
                                    color = palette.textPrimary
                                )
                            },
                            onClick = {
                                overflowMenuOpen = false
                                val cfgFile = File(context.filesDir, "config.yaml")
                                openLocalFileInDefaultApp(context, cfgFile, "text/plain").onFailure { err ->
                                    showStatusBanner("Не удалось открыть файл: ${err.message}")
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Снять правки",
                                    fontSize = 13.sp,
                                    color = if (canSave) palette.textPrimary else palette.textMuted
                                )
                            },
                            enabled = canSave,
                            onClick = {
                                overflowMenuOpen = false
                                onDiscardChanges()
                                showStatusBanner("Несохранённые правки отменены")
                            }
                        )
                        HorizontalDivider(color = palette.divider)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Сброс к шаблону...",
                                    fontSize = 13.sp,
                                    color = if (!isViewingDefault) palette.danger else palette.textMuted
                                )
                            },
                            enabled = !isViewingDefault,
                            onClick = {
                                overflowMenuOpen = false
                                showResetConfirm = true
                            }
                        )
                    }
                }
            }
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
                        .heightIn(max = 140.dp)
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
                            "Проверка YAML (${yamlValidationIssues.size}) — нажмите для перехода",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            "✕",
                            fontSize = 12.sp,
                            color = palette.textMuted,
                            modifier = Modifier
                                .clickable { showValidationIssues = false }
                                .padding(horizontal = 4.dp)
                        )
                    }
                    yamlValidationIssues.forEach { issue ->
                        val isErr = issue.severity == YamlIssueSeverity.ERROR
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
                            Text(if (isErr) "❌" else "⚠", fontSize = 10.sp)
                            Text(
                                "стр. ${issue.line}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = icColor
                            )
                            Text(
                                issue.message,
                                fontSize = 10.5.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        if (showSaveErrorConfirm) {
            AlertDialog(
                onDismissRequest = { showSaveErrorConfirm = false },
                title = { Text("Критические ошибки YAML", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Найдены ошибки синтаксиса ($yamlErrorCount). Mihomo может не загрузить такой конфиг. Всё равно сохранить?",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showSaveErrorConfirm = false
                            onSaveNow()
                            showStatusBanner("Сохранено в config.yaml и историю версий")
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

        if (isViewingDefault) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.primarySoftBg, RoundedCornerShape(7.dp))
                    .border(1.dp, palette.primary.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Стандартный шаблон (просмотр, изменения не сохраняются)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (!isViewingDefault && migrationWarning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.warningSoftBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.warning, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Конфиг мигрирован в блок «3. Правила». Удалите дубли и нажмите кнопку сохранения.",
                    fontSize = 11.sp,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onDismissMigration,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("Ок", fontSize = 11.sp)
                }
            }
        }

        if (statusBanner.isNotEmpty()) {
            ConfigStatusBanner(
                message = statusBanner,
                palette = palette,
                showVpnAction = statusBannerShowVpnAction,
                onStartVpn = {
                    statusBannerShowVpnAction = false
                    onStartVpn()
                },
                onRestartVpn = {
                    statusBannerShowVpnAction = false
                    onRestartVpn()
                },
                onDismiss = { clearStatusBanner() },
                onBoundsChanged = { statusBannerBoundsInRoot = it }
            )
        }

        // Дополнительная панель Поиска/Замены (в ландшафте — ТОЛЬКО 2-я строка если включена «Замена»; в портрете — вся панель поиска)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { size -> searchPanelHeightPx = size.height }
        ) {
            if (isLandscape) {
                if (!isViewingDefault && replaceVisible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(7.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                            .padding(horizontal = 5.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .background(palette.editorBg, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (replaceQuery.isEmpty()) {
                                Text("Заменить на...", fontSize = 11.sp, color = palette.textMuted)
                            }
                            BasicTextField(
                                value = replaceFieldValue,
                                onValueChange = { nextVal ->
                                    val textChanged = nextVal.text != replaceFieldValue.text
                                    replaceFieldValue = nextVal
                                    if (textChanged) {
                                        onReplaceQueryChange(nextVal.text)
                                    }
                                },
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                                cursorBrush = SolidColor(palette.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(replaceFocusRequester)
                                    .onFocusChanged { isSearchOrReplaceFocused = it.isFocused }
                            )
                        }

                        CompactToolButton(
                            enabled = activeMatch != null,
                            heightDp = 30,
                            horizontalPadDp = 6,
                            onClick = { replaceActiveAndMove(-1) },
                            palette = palette
                        ) { Text("Зам.▲", fontSize = 10.sp, color = if (activeMatch != null) palette.textPrimary else palette.textMuted) }

                        CompactToolButton(
                            enabled = activeMatch != null,
                            heightDp = 30,
                            horizontalPadDp = 6,
                            onClick = { replaceActiveAndMove(1) },
                            palette = palette
                        ) { Text("Зам.▼", fontSize = 10.sp, color = if (activeMatch != null) palette.textPrimary else palette.textMuted) }

                        CompactToolButton(
                            enabled = globalMatches.isNotEmpty(),
                            filled = true,
                            heightDp = 30,
                            horizontalPadDp = 8,
                            onClick = { replaceAllMatches() },
                            palette = palette
                        ) { Text("Все", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (globalMatches.isNotEmpty()) Color.White else palette.textMuted) }

                        CompactToolButton(
                            heightDp = 30,
                            horizontalPadDp = 0,
                            onClick = {
                                onReplaceVisibleChange(false)
                                if (isSearchOrReplaceFocused) {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                }
                            },
                            palette = palette,
                            modifier = Modifier.width(26.dp)
                        ) { Text("✕", fontSize = 10.sp, color = palette.textPrimary) }
                    }
                }
            } else if (searchVisible) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Ряд 1: Поле поиска + счётчик + компактные ▲ + ▼ + ✕
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .background(palette.editorBg, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text("Найти в конфиге...", fontSize = 11.sp, color = palette.textMuted)
                            }
                            BasicTextField(
                                value = searchFieldValue,
                                onValueChange = { nextVal ->
                                    val textChanged = nextVal.text != searchFieldValue.text
                                    searchFieldValue = nextVal
                                    if (textChanged) {
                                        handleSearchQueryTyped(nextVal.text)
                                    }
                                },
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                                cursorBrush = SolidColor(palette.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                                    .onFocusChanged { isSearchOrReplaceFocused = it.isFocused }
                            )
                        }

                        Text(
                            text = if (globalMatches.isEmpty()) "0/0" else "${safeMatchIndex + 1}/${globalMatches.size}",
                            fontSize = 11.sp,
                            color = palette.textMuted
                        )

                        CompactToolButton(
                            enabled = globalMatches.isNotEmpty(),
                            heightDp = 30,
                            horizontalPadDp = 0,
                            onClick = {
                                val next = if (safeMatchIndex - 1 < 0) globalMatches.lastIndex else safeMatchIndex - 1
                                onActiveMatchIndexChange(next)
                                scrollToMatch(globalMatches[next])
                            },
                            palette = palette,
                            modifier = Modifier.width(28.dp)
                        ) { Text("▲", fontSize = 11.sp, color = if (globalMatches.isNotEmpty()) palette.textPrimary else palette.textMuted) }

                        CompactToolButton(
                            enabled = globalMatches.isNotEmpty(),
                            heightDp = 30,
                            horizontalPadDp = 0,
                            onClick = {
                                val next = (safeMatchIndex + 1) % globalMatches.size
                                onActiveMatchIndexChange(next)
                                scrollToMatch(globalMatches[next])
                            },
                            palette = palette,
                            modifier = Modifier.width(28.dp)
                        ) { Text("▼", fontSize = 11.sp, color = if (globalMatches.isNotEmpty()) palette.textPrimary else palette.textMuted) }

                        CompactToolButton(
                            heightDp = 30,
                            horizontalPadDp = 0,
                            onClick = {
                                onSearchVisibleChange(false)
                                onReplaceVisibleChange(false)
                                if (isSearchOrReplaceFocused) {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                }
                            },
                            palette = palette,
                            modifier = Modifier.width(28.dp)
                        ) { Text("✕", fontSize = 11.sp, color = palette.textPrimary) }
                    }

                    // Ряд 2: Чекбоксы «Замена» и «Только развёрн.» + компактная кнопка «Найти все»
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isViewingDefault) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { onReplaceVisibleChange(!replaceVisible) }
                                        .padding(end = 2.dp)
                                ) {
                                    Checkbox(
                                        checked = replaceVisible,
                                        onCheckedChange = { onReplaceVisibleChange(it) },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = palette.primary,
                                            uncheckedColor = palette.textMuted,
                                            checkmarkColor = Color.White
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Замена", fontSize = 11.sp, color = palette.textSecondary)
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { onSearchExpandedOnlyChange(!searchExpandedOnly) }
                                    .padding(end = 2.dp)
                            ) {
                                Checkbox(
                                    checked = searchExpandedOnly,
                                    onCheckedChange = { onSearchExpandedOnlyChange(it) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = palette.primary,
                                        uncheckedColor = palette.textMuted,
                                        checkmarkColor = Color.White
                                    ),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Только развёрн.", fontSize = 11.sp, color = palette.textSecondary)
                            }
                        }

                        CompactToolButton(
                            enabled = searchQuery.isNotBlank(),
                            heightDp = 26,
                            horizontalPadDp = 8,
                            onClick = {
                                if (globalMatches.isNotEmpty()) {
                                    val idx = findFromCursor()
                                    onActiveMatchIndexChange(idx)
                                    scrollToMatch(globalMatches[idx])
                                    showStatusBanner("Найдено совпадений: ${globalMatches.size}")
                                } else {
                                    showStatusBanner("Совпадений не найдено")
                                }
                            },
                            palette = palette
                        ) {
                            Text("Найти все", fontSize = 11.sp, color = if (searchQuery.isNotBlank()) palette.textPrimary else palette.textMuted)
                        }
                    }

                    // Ряд 3 (если включена Замена и это не просмотр шаблона): Поле замены + компактные Зам.▲ + Зам.▼ + Все
                    if (!isViewingDefault && replaceVisible) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .background(palette.editorBg, RoundedCornerShape(6.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (replaceQuery.isEmpty()) {
                                    Text("Заменить на...", fontSize = 11.sp, color = palette.textMuted)
                                }
                                BasicTextField(
                                    value = replaceFieldValue,
                                    onValueChange = { nextVal ->
                                        val textChanged = nextVal.text != replaceFieldValue.text
                                        replaceFieldValue = nextVal
                                        if (textChanged) {
                                            onReplaceQueryChange(nextVal.text)
                                        }
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                                    cursorBrush = SolidColor(palette.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(replaceFocusRequester)
                                        .onFocusChanged { isSearchOrReplaceFocused = it.isFocused }
                                )
                            }

                            CompactToolButton(
                                enabled = activeMatch != null,
                                heightDp = 30,
                                horizontalPadDp = 5,
                                onClick = { replaceActiveAndMove(-1) },
                                palette = palette
                            ) { Text("Зам.▲", fontSize = 10.sp, color = if (activeMatch != null) palette.textPrimary else palette.textMuted) }

                            CompactToolButton(
                                enabled = activeMatch != null,
                                heightDp = 30,
                                horizontalPadDp = 5,
                                onClick = { replaceActiveAndMove(1) },
                                palette = palette
                            ) { Text("Зам.▼", fontSize = 10.sp, color = if (activeMatch != null) palette.textPrimary else palette.textMuted) }

                            CompactToolButton(
                                enabled = globalMatches.isNotEmpty(),
                                filled = true,
                                heightDp = 30,
                                horizontalPadDp = 8,
                                onClick = { replaceAllMatches() },
                                palette = palette
                            ) { Text("Все", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (globalMatches.isNotEmpty()) Color.White else palette.textMuted) }
                        }
                    }
                }
            }
        }

        // Единый прокручиваемый редактор с нумерацией строк и 3 сворачиваемыми блоками-аккордеонами (без авто-скачков BringIntoView)
        val editorCornerShape = RoundedCornerShape(8.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(editorCornerShape)
                .background(palette.editorBg, editorCornerShape)
                .border(1.dp, palette.border, editorCornerShape)
                .onGloballyPositioned { viewportCoords = it }
                .onSizeChanged { editorViewportHeightPx = it.height }
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides noBringIntoViewSpec) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(editorCornerShape)
                        .verticalScroll(activeScroll)
                ) {
                    if (!splitBlocks && !isViewingDefault) {
                        AccordionConfigBlock(
                            title = "Сплошной config.yaml",
                            field = unifiedField,
                            expanded = true,
                            collapsible = false,
                            isDirty = anyDirty,
                            readOnly = false,
                            fontSizeSp = editorFontSizeSp,
                            palette = palette,
                            visualTransformation = vtUnified,
                            focusRequester = focusRequesters[0],
                            headerActionLabel = "⛓ Цепочка",
                            onHeaderAction = {
                                val text = unifiedField.text
                                val cursor = unifiedField.selection.start.coerceIn(0, text.length)
                                val lines = text.split('\n')
                                val curLineIdx = text.substring(0, cursor).count { it == '\n' }.coerceIn(0, lines.lastIndex.coerceAtLeast(0))
                                val parsed = lines.getOrNull(curLineIdx)?.let { ProxyLinkParser.parseRuleLineAny(it, curLineIdx) }
                                if (parsed != null) {
                                    configChainRuleLineIdx = curLineIdx
                                    configChainInitialTarget = parsed.target
                                    configChainSubtitle = if (parsed.ruleType == "MATCH") "Стр. ${curLineIdx + 1}: MATCH" else "Стр. ${curLineIdx + 1}: ${parsed.ruleType}, ${parsed.value}"
                                } else {
                                    configChainRuleLineIdx = null
                                    configChainInitialTarget = ""
                                    configChainSubtitle = "Вставка цепочки в позицию курсора (стр. ${curLineIdx + 1})"
                                }
                                showConfigChainDialog = true
                            },
                            onToggle = {},
                            onValueChange = { next ->
                                if (statusBannerReadyToDismiss && next.text != unifiedField.text) clearStatusBanner()
                                if (next.text != unifiedField.text || next.selection != unifiedField.selection) {
                                    dismissedRuleAnchorKey = null
                                }
                                onUnifiedFieldChange(next, false)
                            },
                            onFocusChanged = { focused ->
                                rulesFieldFocused = focused
                                if (focused) {
                                    dismissedRuleAnchorKey = null
                                    onCursorMoved(0, unifiedField.selection.start)
                                }
                            },
                            onFieldCoords = {
                                blockFieldCoords[0] = it
                                rulesFieldCoordsState = it
                            },
                            onLayoutResult = {
                                blockLayouts[0] = it
                                rulesTextLayoutState = it
                            }
                        )
                    } else {
                        AccordionConfigBlock(
                            title = "1. Основной (DNS, sniffer, режим)",
                            field = effBaseField,
                            expanded = effExpanded0,
                            isDirty = isDirty0,
                            readOnly = isViewingDefault,
                            fontSizeSp = editorFontSizeSp,
                            palette = palette,
                            visualTransformation = vt0,
                            focusRequester = focusRequesters[0],
                            onToggle = { toggleEffectiveSection(0) },
                            onValueChange = { next ->
                                if (isViewingDefault) {
                                    previewBaseField = next.copy(text = previewBaseField.text)
                                } else {
                                    if (statusBannerReadyToDismiss && next.text != baseField.text) clearStatusBanner()
                                    onFieldChange(0, next, false)
                                }
                            },
                            onFocusChanged = { focused ->
                                if (focused && !isViewingDefault) onCursorMoved(0, baseField.selection.start)
                            },
                            onFieldCoords = { blockFieldCoords[0] = it },
                            onLayoutResult = { blockLayouts[0] = it }
                        )

                        HorizontalDivider(thickness = 1.dp, color = palette.divider)

                        AccordionConfigBlock(
                            title = "2. Прокси (proxies)",
                            field = effProxiesField,
                            expanded = effExpanded1,
                            isDirty = isDirty1,
                            readOnly = isViewingDefault,
                            fontSizeSp = editorFontSizeSp,
                            palette = palette,
                            visualTransformation = vt1,
                            focusRequester = focusRequesters[1],
                            onToggle = { toggleEffectiveSection(1) },
                            onValueChange = { next ->
                                if (isViewingDefault) {
                                    previewProxiesField = next.copy(text = previewProxiesField.text)
                                } else {
                                    if (statusBannerReadyToDismiss && next.text != proxiesField.text) clearStatusBanner()
                                    onFieldChange(1, next, false)
                                }
                            },
                            onFocusChanged = { focused ->
                                if (focused && !isViewingDefault) onCursorMoved(1, proxiesField.selection.start)
                            },
                            onFieldCoords = { blockFieldCoords[1] = it },
                            onLayoutResult = { blockLayouts[1] = it }
                        )

                        HorizontalDivider(thickness = 1.dp, color = palette.divider)

                        AccordionConfigBlock(
                            title = "3. Группы и правила (proxy-groups, rules)",
                            field = effRulesField,
                            expanded = effExpanded2,
                            isDirty = isDirty2,
                            readOnly = isViewingDefault,
                            fontSizeSp = editorFontSizeSp,
                            palette = palette,
                            visualTransformation = vt2,
                            focusRequester = focusRequesters[2],
                            headerActionLabel = if (!isViewingDefault) "⛓ Цепочка" else null,
                            onHeaderAction = if (!isViewingDefault) {
                                {
                                    val text = rulesField.text
                                    val cursor = rulesField.selection.start.coerceIn(0, text.length)
                                    val lines = text.split('\n')
                                    val curLineIdx = text.substring(0, cursor).count { it == '\n' }.coerceIn(0, lines.lastIndex.coerceAtLeast(0))
                                    val parsed = lines.getOrNull(curLineIdx)?.let { ProxyLinkParser.parseRuleLineAny(it, curLineIdx) }
                                    if (parsed != null) {
                                        configChainRuleLineIdx = curLineIdx
                                        configChainInitialTarget = parsed.target
                                        configChainSubtitle = if (parsed.ruleType == "MATCH") "Стр. ${curLineIdx + 1}: MATCH" else "Стр. ${curLineIdx + 1}: ${parsed.ruleType}, ${parsed.value}"
                                    } else {
                                        configChainRuleLineIdx = null
                                        configChainInitialTarget = ""
                                        configChainSubtitle = "Вставка цепочки в позицию курсора (стр. ${curLineIdx + 1})"
                                    }
                                    showConfigChainDialog = true
                                }
                            } else null,
                            onToggle = { toggleEffectiveSection(2) },
                            onValueChange = { next ->
                                if (isViewingDefault) {
                                    previewRulesField = next.copy(text = previewRulesField.text)
                                } else {
                                    if (statusBannerReadyToDismiss && next.text != rulesField.text) clearStatusBanner()
                                    if (next.text != rulesField.text || next.selection != rulesField.selection) {
                                        dismissedRuleAnchorKey = null
                                    }
                                    onFieldChange(2, next, false)
                                }
                            },
                            onFocusChanged = { focused ->
                                rulesFieldFocused = focused
                                if (focused && !isViewingDefault) {
                                    dismissedRuleAnchorKey = null
                                    onCursorMoved(2, rulesField.selection.start)
                                }
                            },
                            onFieldCoords = {
                                blockFieldCoords[2] = it
                                rulesFieldCoordsState = it
                            },
                            onLayoutResult = {
                                blockLayouts[2] = it
                                rulesTextLayoutState = it
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(28.dp))
                }
            }

            // Инлайн-подсказка вариантов для 1-го и 3-го аргументов правил (в блоке «3. Группы и правила» или в секции rules: сплошного YAML)
            val activeRuleField = if (!splitBlocks && !isViewingDefault) unifiedField else rulesField
            val activeRuleArg = remember(isViewingDefault, splitBlocks, rulesFieldFocused, effExpanded2, activeRuleField) {
                val allowed = !isViewingDefault && rulesFieldFocused && (!splitBlocks || effExpanded2) && activeRuleField.selection.collapsed
                if (!allowed) {
                    null
                } else {
                    detectRuleArgumentContext(activeRuleField.text, activeRuleField.selection.start)
                }
            }
            val activeRuleSuggestions = remember(activeRuleArg, allProxyGroupNames) {
                when (activeRuleArg?.argIndex) {
                    1 -> RULE_TYPE_SUGGESTIONS
                    3 -> allProxyGroupNames
                    else -> emptyList()
                }
            }
            val currentRuleAnchorKey = activeRuleArg?.let {
                "${activeRuleField.selection.start}:${it.lineStart}:${it.argIndex}:${it.currentToken}"
            }
            val rulesCoords = rulesFieldCoordsState
            val rulesLayout = rulesTextLayoutState
            val vpCoords = viewportCoords
            val scrollVal = activeScroll.value

            val cursorWindowMetrics = remember(
                activeRuleArg,
                activeRuleField.selection.start,
                activeRuleField.text.length,
                rulesCoords,
                rulesLayout,
                vpCoords,
                scrollVal
            ) {
                if (activeRuleArg == null || rulesCoords == null || !rulesCoords.isAttached || rulesLayout == null) {
                    null
                } else if (rulesLayout.layoutInput.text.length != activeRuleField.text.length) {
                    null
                } else {
                    val safeCursor = activeRuleField.selection.start.coerceIn(0, activeRuleField.text.length)
                    val cursorRect = rulesLayout.getCursorRect(safeCursor)
                    val fieldOrigin = rulesCoords.positionInWindow()
                    val cursorX = fieldOrigin.x + cursorRect.left
                    val cursorTopY = fieldOrigin.y + cursorRect.top
                    val cursorBottomY = fieldOrigin.y + cursorRect.bottom
                    val vpBounds = if (vpCoords != null && vpCoords.isAttached) vpCoords.boundsInWindow() else null
                    val visibleInViewport = vpBounds == null ||
                        (cursorBottomY >= vpBounds.top && cursorTopY <= vpBounds.bottom)
                    if (!visibleInViewport) {
                        null
                    } else {
                        Triple(
                            Offset(cursorX, cursorTopY),
                            cursorBottomY,
                            vpBounds?.bottom
                        )
                    }
                }
            }

            if (activeRuleArg != null &&
                activeRuleSuggestions.isNotEmpty() &&
                currentRuleAnchorKey != dismissedRuleAnchorKey &&
                cursorWindowMetrics != null
            ) {
                val (cursorTopLeft, cursorBottomY, viewportBottomY) = cursorWindowMetrics
                val gapPx = with(density) { 10.dp.roundToPx() }
                val marginPx = with(density) { 8.dp.roundToPx() }
                val verticalGapPx = with(density) { 4.dp.roundToPx() }

                val positionProvider = remember(cursorTopLeft, cursorBottomY, viewportBottomY, imeBottomPx) {
                    object : PopupPositionProvider {
                        override fun calculatePosition(
                            anchorBounds: IntRect,
                            windowSize: IntSize,
                            layoutDirection: LayoutDirection,
                            popupContentSize: IntSize
                        ): IntOffset {
                            val cursorX = cursorTopLeft.x.roundToInt()
                            val cursorTop = cursorTopLeft.y.roundToInt()
                            val cursorBottom = cursorBottomY.roundToInt()
                            val safeBottom = if (viewportBottomY != null) {
                                minOf(windowSize.height, viewportBottomY.roundToInt())
                            } else {
                                windowSize.height
                            }

                            val rightX = cursorX + gapPx
                            val fitsRight = rightX + popupContentSize.width + marginPx <= windowSize.width

                            return if (fitsRight) {
                                val x = rightX.coerceAtLeast(marginPx)
                                val maxY = (safeBottom - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
                                val y = cursorTop.coerceIn(marginPx, maxY)
                                IntOffset(x, y)
                            } else {
                                // Если справа не влезает — прижимаем максимально вправо до края экрана с отступом и ставим ниже текущей строки
                                val x = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                                val belowY = cursorBottom + verticalGapPx
                                val y = when {
                                    belowY + popupContentSize.height + marginPx <= safeBottom -> belowY
                                    belowY + popupContentSize.height + marginPx <= windowSize.height -> belowY
                                    else -> (cursorTop - popupContentSize.height - verticalGapPx).coerceAtLeast(marginPx)
                                }
                                IntOffset(x, y)
                            }
                        }
                    }
                }

                Popup(
                    popupPositionProvider = positionProvider,
                    properties = PopupProperties(
                        focusable = false,
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false
                    )
                ) {
                    ConfigRuleSuggestionsPopupContent(
                        activeRuleArg = activeRuleArg,
                        suggestions = activeRuleSuggestions,
                        anchorKey = currentRuleAnchorKey.orEmpty(),
                        palette = palette,
                        onDismiss = { dismissedRuleAnchorKey = currentRuleAnchorKey },
                        onApplyReplacement = { replacement ->
                            val src = activeRuleField.text
                            if (activeRuleArg.tokenStart in 0..src.length &&
                                activeRuleArg.tokenEnd in activeRuleArg.tokenStart..src.length
                            ) {
                                val nextText = src.substring(0, activeRuleArg.tokenStart) +
                                    replacement +
                                    src.substring(activeRuleArg.tokenEnd)
                                val nextCursor = activeRuleArg.tokenStart + replacement.length
                                dismissedRuleAnchorKey = "$nextCursor:${activeRuleArg.lineStart}:${activeRuleArg.argIndex}:$replacement"
                                if (!splitBlocks) {
                                    onUnifiedFieldChange(TextFieldValue(nextText, TextRange(nextCursor)), true)
                                } else {
                                    onFieldChange(
                                        2,
                                        TextFieldValue(nextText, TextRange(nextCursor)),
                                        true
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showConfigChainDialog) {
        ProxyChainPickerDialog(
            title = "Прокси / Цепочка (YAML)",
            subtitle = configChainSubtitle,
            candidates = allProxyGroupNames,
            initialTarget = configChainInitialTarget,
            palette = palette,
            onDismiss = { showConfigChainDialog = false },
            onConfirm = { selectedTarget ->
                showConfigChainDialog = false
                val targetLineIdx = configChainRuleLineIdx
                val srcField = if (!splitBlocks) unifiedField else rulesField
                val src = srcField.text
                if (targetLineIdx != null) {
                    val lines = src.split('\n')
                    val parsed = lines.getOrNull(targetLineIdx)?.let { ProxyLinkParser.parseRuleLineAny(it, targetLineIdx) }
                    if (parsed != null) {
                        val updated = ProxyLinkParser.updateRuleLineAt(
                            rulesYaml = src,
                            lineIndex = targetLineIdx,
                            enabled = parsed.enabled,
                            ruleType = parsed.ruleType,
                            value = parsed.value,
                            target = selectedTarget,
                            modifiers = parsed.modifiers,
                            inlineComment = parsed.inlineComment
                        )
                        val newCursor = updated.split('\n').take(targetLineIdx + 1).joinToString("\n").length
                        if (!splitBlocks) {
                            onUnifiedFieldChange(TextFieldValue(updated, TextRange(newCursor)), true)
                        } else {
                            onFieldChange(2, TextFieldValue(updated, TextRange(newCursor)), true)
                        }
                        showStatusBanner("Правило обновлено: ${formatProxyChainDisplay(selectedTarget)}")
                    }
                } else {
                    val safeCursor = srcField.selection.start.coerceIn(0, src.length)
                    val nextText = src.substring(0, safeCursor) + selectedTarget + src.substring(safeCursor)
                    val nextCursor = safeCursor + selectedTarget.length
                    if (!splitBlocks) {
                        onUnifiedFieldChange(TextFieldValue(nextText, TextRange(nextCursor)), true)
                    } else {
                        onFieldChange(2, TextFieldValue(nextText, TextRange(nextCursor)), true)
                    }
                    showStatusBanner("Вставлено: ${formatProxyChainDisplay(selectedTarget)}")
                }
            }
        )
    }

    // Обновлённый полноразмерный диалог «История версий» со стандартной версией снизу и рамками статуса
    if (showHistoryDialog) {
        val ctxForHistory = LocalContext.current
        val referenceVersionId = ConfigHistoryManager.REFERENCE_VERSION_ID
        val defaultYaml = remember {
            ConfigParts(
                CoreState.defaultBaseConfigYaml,
                CoreState.defaultProxiesConfigYaml,
                CoreState.defaultRulesConfigYaml
            ).combineToConfigYaml()
        }
        val referenceVersion = remember(defaultYaml) {
            ConfigVersion(
                id = referenceVersionId,
                timestampMs = 0L,
                formattedTime = "Встроенный",
                sizeBytes = defaultYaml.toByteArray(Charsets.UTF_8).size,
                lineCount = if (defaultYaml.isEmpty()) 0 else defaultYaml.count { it == '\n' } + 1,
                note = "Стандартная (эталонный config.yaml)",
                isNamed = true,
                file = java.io.File("")
            )
        }
        var historyFilter by remember { mutableIntStateOf(0) } // 0: Все, 1: ★ Именованные, 2: Авто
        var previewState by remember { mutableStateOf<Pair<String, Int>?>(null) } // version.id to mode (1 = vs Current, 2 = vs Previous version)
        val activeVersionId = remember(versions, showHistoryDialog, showSaveNamedDialog, overwritingVersion, deletingVersion) {
            ConfigHistoryManager.getActiveVersionId(ctxForHistory.filesDir)
        }
        val allVersions = remember(versions, referenceVersion) { versions + referenceVersion }
        val namedCount = allVersions.count { it.isNamed }
        val unnamedCount = versions.count { !it.isNamed }
        val shownVersions = when (historyFilter) {
            1 -> allVersions.filter { it.isNamed }
            2 -> versions.filter { !it.isNamed }
            else -> allVersions
        }
        val currentEditorYaml = remember(splitBlocks, baseField.text, proxiesField.text, rulesField.text, unifiedField.text) {
            if (splitBlocks) {
                ConfigParts(baseField.text, proxiesField.text, rulesField.text).combineToConfigYaml()
            } else {
                unifiedField.text
            }
        }
        val versionYamls = remember(versions, defaultYaml) {
            buildMap {
                put(referenceVersionId, defaultYaml)
                versions.forEach { v ->
                    put(v.id, ConfigHistoryManager.readVersionParts(v).combineToConfigYaml())
                }
            }
        }
        val identicalOrange = if (palette.isDark) Color(0xFFFB923C) else Color(0xFFEA580C)

        CompactModalDialog(
            title = "Версии config.yaml (${shownVersions.size}/${allVersions.size})",
            palette = palette,
            fillHeightFraction = 0.94f,
            onDismiss = { showHistoryDialog = false },
            headerAction = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            namedSnapshotInput = "Версия " + SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date())
                            showSaveNamedDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("📌 Сохранить текущую", fontSize = 11.sp, maxLines = 1)
                    }
                    TextButton(
                        onClick = { showHistoryDialog = false },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Закрыть", fontSize = 12.sp, maxLines = 1)
                    }
                }
            },
            footer = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("Закрыть") }
            }
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "★ Именованные — без лимита · Авто — последние ${ConfigHistoryManager.MAX_UNNAMED_VERSIONS} · Стандартная снизу · Зелёная: текущая · Оранжевая: идентичная · Красная: стандартная",
                    fontSize = 10.5.sp,
                    color = palette.textMuted,
                    lineHeight = 14.sp,
                    modifier = Modifier.fillMaxWidth()
                )

                // Вкладки фильтрации
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf(
                        0 to "Все (${allVersions.size})",
                        1 to "★ Именованные ($namedCount)",
                        2 to "Авто ($unnamedCount)"
                    )
                    tabs.forEach { (idx, title) ->
                        val selected = historyFilter == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) palette.primary else palette.surfaceAlt)
                                .clickable { historyFilter = idx }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) Color.White else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (shownVersions.isEmpty()) {
                    Text(
                        "В этой категории версий пока нет.",
                        fontSize = 12.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        shownVersions.forEach { version ->
                            val isReference = version.id == referenceVersionId
                            val userIdx = if (isReference) -1 else versions.indexOfFirst { it.id == version.id }
                            val prevVersion = if (!isReference && userIdx >= 0 && userIdx + 1 < versions.size) versions[userIdx + 1] else null
                            val snapYaml = versionYamls[version.id].orEmpty()
                            val prevYaml = prevVersion?.let { versionYamls[it.id] }.orEmpty()
                            val diffVsCurrent = remember(snapYaml, currentEditorYaml) {
                                computeConfigLineDiff(snapYaml, currentEditorYaml)
                            }
                            val diffVsPrev = remember(prevYaml, snapYaml) {
                                computeConfigLineDiff(prevYaml, snapYaml)
                            }
                            val activePreviewMode = if (previewState?.first == version.id) previewState?.second else null
                            val isIdenticalToCurrent = !diffVsCurrent.hasChanges
                            val isActiveCurrent = activeVersionId != null && version.id == activeVersionId && isIdenticalToCurrent
                            val isIdenticalOnly = !isActiveCurrent && isIdenticalToCurrent
                            val cardBorderColor = when {
                                isActiveCurrent -> palette.success
                                isReference -> palette.danger.copy(alpha = 0.85f)
                                isIdenticalOnly -> identicalOrange
                                version.isNamed -> palette.primary.copy(alpha = 0.6f)
                                else -> palette.border
                            }
                            val cardBorderWidth = when {
                                isActiveCurrent -> 2.dp
                                isReference || isIdenticalOnly -> 1.5.dp
                                else -> 1.dp
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .then(
                                        when {
                                            isActiveCurrent -> Modifier.background(palette.success.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                            isReference -> Modifier.background(palette.danger.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                                            isIdenticalOnly -> Modifier.background(identicalOrange.copy(alpha = 0.07f), RoundedCornerShape(8.dp))
                                            else -> Modifier
                                        }
                                    )
                                    .border(cardBorderWidth, cardBorderColor, RoundedCornerShape(8.dp))
                                    .padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when {
                                                isReference -> "📄 ${version.note}"
                                                version.isNamed -> "★ ${version.note}"
                                                else -> version.formattedTime
                                            },
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = when {
                                                isReference -> palette.danger
                                                isActiveCurrent -> palette.success
                                                version.isNamed -> palette.primary
                                                else -> palette.textPrimary
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = when {
                                                isReference -> "Встроенный · неудаляемый · ${version.lineCount} стр. · ${version.sizeBytes / 1024} КБ"
                                                version.isNamed -> "${version.formattedTime} · ${version.lineCount} стр. · ${version.sizeBytes / 1024} КБ"
                                                else -> "${version.note} · ${version.lineCount} стр. · ${version.sizeBytes / 1024} КБ"
                                            },
                                            fontSize = 10.5.sp,
                                            color = palette.textMuted
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        when {
                                            isActiveCurrent -> {
                                                Text(
                                                    text = "● текущая",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = palette.success
                                                )
                                            }
                                            isIdenticalOnly -> {
                                                Text(
                                                    text = "= идентичная",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = identicalOrange
                                                )
                                            }
                                            else -> {
                                                Text(
                                                    text = "±тек: +${diffVsCurrent.addedCount}/-${diffVsCurrent.removedCount}",
                                                    fontSize = 9.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = palette.warning
                                                )
                                            }
                                        }
                                        if (!isReference) {
                                            Text(
                                                text = "✕",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.danger,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable { deletingVersion = version }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                // Кнопки быстрого сравнения и действий
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    val isMode1 = activePreviewMode == 1
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isMode1) palette.primary else palette.surface)
                                            .border(1.dp, if (isMode1) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                previewState = if (isMode1) null else (version.id to 1)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "± С текущей (+${diffVsCurrent.addedCount}/-${diffVsCurrent.removedCount})",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isMode1) Color.White else palette.textPrimary
                                        )
                                    }

                                    val isMode2 = activePreviewMode == 2
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isMode2) palette.primary else palette.surface)
                                            .border(1.dp, if (isMode2) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                previewState = if (isMode2) null else (version.id to 2)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (isReference) {
                                                "Δ Содержимое эталона (${version.lineCount} стр.)"
                                            } else if (prevVersion != null) {
                                                "Δ Изменения версии (+${diffVsPrev.addedCount}/-${diffVsPrev.removedCount})"
                                            } else {
                                                "Δ Содержимое версии (${version.lineCount} стр.)"
                                            },
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isMode2) Color.White else palette.textPrimary
                                        )
                                    }

                                    if (!isReference) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.surface)
                                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                .clickable {
                                                    renamingVersion = version
                                                    renameDraft = if (version.isNamed) version.note else ""
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text("✎ Имя", fontSize = 10.5.sp, color = palette.textPrimary)
                                        }

                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.surface)
                                                .border(1.dp, palette.warning.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                                .clickable {
                                                    overwritingVersion = version
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text("↻ Перезаписать", fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = palette.warning)
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                if (isReference) {
                                                    onLoadReferenceToDraft()
                                                    showStatusBanner("Эталон загружен в редактор (не забудьте сохранить)")
                                                } else {
                                                    onLoadVersionToDraft(version)
                                                    showStatusBanner("Загружено в редактор: ${version.note}")
                                                }
                                                showHistoryDialog = false
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("В редактор", fontSize = 10.5.sp, color = palette.textPrimary)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(palette.primary)
                                            .clickable {
                                                if (isReference) {
                                                    onResetAllToDefault()
                                                    showStatusBanner("Применена стандартная версия config.yaml")
                                                } else {
                                                    onApplyVersionNow(version)
                                                    showStatusBanner("Применена версия: ${version.note}")
                                                }
                                                showHistoryDialog = false
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text("Применить", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                    }
                                }

                                // Компактное inline-превью изменений прямо внутри карточки версии
                                if (activePreviewMode != null) {
                                    val previewDiff = if (activePreviewMode == 1) diffVsCurrent else diffVsPrev
                                    val previewTitle = if (activePreviewMode == 1) {
                                        "Отличия текущей версии от «${version.note}» (− сохранённая, + текущая)"
                                    } else if (isReference) {
                                        "Полное содержимое эталонного шаблона config.yaml"
                                    } else if (prevVersion != null) {
                                        "Что изменилось в «${version.note}» относительно «${prevVersion.note}» (${prevVersion.formattedTime})"
                                    } else {
                                        "Первая сохранённая версия в истории («${version.note}»)"
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(7.dp))
                                            .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                                            .padding(7.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = previewTitle,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textSecondary,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "На весь экран ↗",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.primary,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        fullDiffModal = Triple(
                                                            version.note,
                                                            previewTitle,
                                                            previewDiff
                                                        )
                                                    }
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 170.dp)
                                                .verticalScroll(rememberScrollState())
                                        ) {
                                            AndroidConfigDiffView(diff = previewDiff, palette = palette)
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

    if (showSaveNamedDialog) {
        AlertDialog(
            onDismissRequest = { showSaveNamedDialog = false },
            title = { Text("Сохранить именованную версию YAML", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Именованные снимки закрепляются в истории и никогда не вытесняются автоматическими сохранениями.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = namedSnapshotInput,
                        onValueChange = { namedSnapshotInput = it.take(48) },
                        singleLine = true,
                        label = { Text("Название версии", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = namedSnapshotInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        val trimmed = namedSnapshotInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onSaveNamedVersion(trimmed)
                            showStatusBanner("Сохранена именованная версия «$trimmed»")
                        }
                        showSaveNamedDialog = false
                    }
                ) { Text("📌 Сохранить", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveNamedDialog = false }) { Text("Отмена") }
            }
        )
    }

    // Диалог задания / изменения названия версии (ТОЛЬКО из «Истории версий»)
    val targetRename = renamingVersion
    if (targetRename != null) {
        AlertDialog(
            onDismissRequest = { renamingVersion = null },
            title = { Text("Название версии", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Именованные версии помечаются ★ и никогда не удаляются автоматически. Оставьте пустым, чтобы вернуть в авто-историю.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it.take(48) },
                        singleLine = true,
                        label = { Text("Название", fontSize = 12.sp) },
                        placeholder = { Text("Например: Рабочий ByeDPI + YouTube", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        onRenameVersion(targetRename, renameDraft)
                        renamingVersion = null
                    }
                ) { Text("Сохранить", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { renamingVersion = null }) { Text("Отмена") }
            }
        )
    }

    // Подтверждение удаления версии
    val targetDelete = deletingVersion
    if (targetDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingVersion = null },
            title = { Text("Удалить версию?") },
            text = {
                Text("Версия «${targetDelete.note}» (${targetDelete.formattedTime}) будет удалена безвозвратно.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                    onClick = {
                        onDeleteVersion(targetDelete)
                        deletingVersion = null
                    }
                ) { Text("Удалить", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { deletingVersion = null }) { Text("Отмена") }
            }
        )
    }

    // Подтверждение перезаписи существующей версии текущими настройками редактора (с возможностью открыть сравнение прямо здесь)
    val targetOverwrite = overwritingVersion
    if (targetOverwrite != null) {
        val currentEditorYamlForOverwrite = remember(splitBlocks, baseField.text, proxiesField.text, rulesField.text, unifiedField.text) {
            if (splitBlocks) {
                ConfigParts(baseField.text, proxiesField.text, rulesField.text).combineToConfigYaml()
            } else {
                unifiedField.text
            }
        }
        val overwriteDiff = remember(targetOverwrite.id, currentEditorYamlForOverwrite) {
            val savedYaml = ConfigHistoryManager.readVersionParts(targetOverwrite).combineToConfigYaml()
            computeConfigLineDiff(savedYaml, currentEditorYamlForOverwrite)
        }
        var showOverwriteDiff by remember(targetOverwrite.id) { mutableStateOf(false) }
        val overwriteDiffTitle = "Сравнение с текущим конфигом перед перезаписью «${targetOverwrite.note}» (− сохранённая, + текущая)"
        CompactModalDialog(
            title = "Перезаписать версию?",
            palette = palette,
            fillHeightFraction = if (showOverwriteDiff) 0.84f else null,
            onDismiss = { overwritingVersion = null },
            footer = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = { overwritingVersion = null },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("Отмена", fontSize = 11.5.sp) }
                    TextButton(
                        onClick = { showOverwriteDiff = !showOverwriteDiff },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (showOverwriteDiff) {
                                "Скрыть сравнение"
                            } else {
                                "± Сравнить (+${overwriteDiff.addedCount}/-${overwriteDiff.removedCount})"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.primary
                        )
                    }
                    Button(
                        onClick = {
                            onOverwriteVersion(targetOverwrite)
                            showStatusBanner("Версия «${targetOverwrite.note}» перезаписана текущими настройками")
                            overwritingVersion = null
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) { Text("↻ Перезаписать", fontSize = 11.5.sp, color = Color.White) }
                }
            }
        ) {
            Column(
                modifier = if (showOverwriteDiff) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Содержимое версии «${targetOverwrite.note}» будет заменено текущими настройками из редактора. Название и статус закрепления сохранятся.",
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
                    fontFamily = FontFamily.Monospace,
                    color = if (overwriteDiff.hasChanges) palette.warning else palette.success
                )
                if (showOverwriteDiff) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(7.dp))
                            .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                            .padding(7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = overwriteDiffTitle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "На весь экран ↗",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        fullDiffModal = Triple(targetOverwrite.note, overwriteDiffTitle, overwriteDiff)
                                    }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            AndroidConfigDiffView(diff = overwriteDiff, palette = palette)
                        }
                    }
                }
            }
        }
    }

    val activeFullDiff = fullDiffModal
    if (activeFullDiff != null) {
        CompactModalDialog(
            title = "Сравнение: ${activeFullDiff.first}",
            palette = palette,
            fillHeightFraction = 0.94f,
            onDismiss = { fullDiffModal = null },
            footer = {
                TextButton(onClick = { fullDiffModal = null }) { Text("Закрыть") }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = activeFullDiff.second,
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                AndroidConfigDiffView(diff = activeFullDiff.third, palette = palette)
            }
        }
    }

    // Подтверждение сброса к шаблону
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Сброс конфига к шаблону") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "История версий НЕ очищается — текущая версия сначала сохраняется в бэкап «До сброса».",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    OutlinedButton(
                        onClick = {
                            onResetSectionToDefault(0)
                            showResetConfirm = false
                            showStatusBanner("Раздел «1. Основной» сброшен")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сбросить «1. Основной»", fontSize = 12.sp, color = palette.textPrimary) }
                    OutlinedButton(
                        onClick = {
                            onResetSectionToDefault(1)
                            showResetConfirm = false
                            showStatusBanner("Раздел «2. Прокси» сброшен")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сбросить «2. Прокси»", fontSize = 12.sp, color = palette.textPrimary) }
                    OutlinedButton(
                        onClick = {
                            onResetSectionToDefault(2)
                            showResetConfirm = false
                            showStatusBanner("Раздел «3. Правила» сброшен")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сбросить «3. Правила»", fontSize = 12.sp, color = palette.textPrimary) }
                    Button(
                        onClick = {
                            onResetAllToDefault()
                            showResetConfirm = false
                            showStatusBanner("Все 3 раздела сброшены к шаблону")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сбросить все 3 раздела", fontSize = 12.sp, color = Color.White) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun ConfigRuleSuggestionsPopupContent(
    activeRuleArg: RuleArgContext,
    suggestions: List<String>,
    anchorKey: String,
    palette: MwPalette,
    onDismiss: () -> Unit,
    onApplyReplacement: (String) -> Unit
) {
    val isChainMode = activeRuleArg.argIndex == 3
    val initialParsed = remember(anchorKey) {
        if (isChainMode) ProxyLinkParser.parseTargetWithMode(activeRuleArg.currentToken)
        else RuleMultiHopMode.DEFAULT to emptyList()
    }
    var selectedHops by remember(anchorKey) { mutableStateOf(initialParsed.second) }
    var selectedMode by remember(anchorKey) { mutableStateOf(initialParsed.first) }
    val allOptions = remember(suggestions, activeRuleArg.currentToken, isChainMode) {
        if (!isChainMode) suggestions
        else (suggestions + initialParsed.second).filter { it.isNotBlank() && !RuleMultiHopMode.isModeToken(it) }.distinct()
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.6f)),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .width(if (isChainMode) 238.dp else 184.dp)
                .heightIn(max = if (isChainMode) 310.dp else 216.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceAlt)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isChainMode) "Прокси / Цепочка / Приор." else "Тип правила",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1
                )
                Text(
                    text = "✕",
                    fontSize = 11.sp,
                    color = palette.textMuted,
                    modifier = Modifier
                        .clickable { onDismiss() }
                        .padding(horizontal = 3.dp)
                )
            }
            if (isChainMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg)
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf(
                        RuleMultiHopMode.DEFAULT to "Умолч.",
                        RuleMultiHopMode.CHAIN to "Цепь",
                        RuleMultiHopMode.PRIO to "Приор."
                    ).forEach { (m, lbl) ->
                        val active = selectedMode == m
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (active) palette.primary else Color.Transparent)
                                .clickable { selectedMode = m }
                                .padding(vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 8.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) palette.primaryContent else palette.textSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
            if (isChainMode && selectedHops.isNotEmpty()) {
                val sep = if (selectedMode == RuleMultiHopMode.PRIO) " > " else " → "
                Text(
                    text = selectedHops.mapIndexed { idx, h -> "${idx + 1}.$h" }.joinToString(sep),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.primarySoftBg.copy(alpha = 0.6f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            HorizontalDivider(thickness = 1.dp, color = palette.divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                allOptions.forEachIndexed { idx, option ->
                    val orderIdx = if (isChainMode) selectedHops.indexOfFirst { it.equals(option, ignoreCase = true) } else -1
                    val isCurrent = if (isChainMode) {
                        orderIdx >= 0
                    } else {
                        activeRuleArg.currentToken.equals(option, ignoreCase = true)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrent) palette.primarySoftBg else Color.Transparent)
                            .clickable {
                                if (!isChainMode) {
                                    onApplyReplacement(option)
                                } else {
                                    selectedHops = if (orderIdx >= 0) {
                                        selectedHops.filterIndexed { i, _ -> i != orderIdx }
                                    } else {
                                        selectedHops + option
                                    }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isChainMode) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(if (isCurrent) palette.primary else palette.editorBg)
                                    .border(1.dp, if (isCurrent) palette.primary else palette.border, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isCurrent) {
                                    Text(
                                        text = "${orderIdx + 1}",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.primaryContent
                                    )
                                }
                            }
                        }
                        Text(
                            text = option,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            color = if (isCurrent) palette.primarySoftText else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isChainMode && isCurrent) {
                            Text(
                                text = "✓",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary
                            )
                        }
                    }
                    if (idx < allOptions.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = palette.divider.copy(alpha = 0.6f))
                    }
                }
            }
            if (isChainMode) {
                HorizontalDivider(thickness = 1.dp, color = palette.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceAlt)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                            .clickable(enabled = selectedHops.isNotEmpty()) { selectedHops = emptyList() }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Сброс",
                            fontSize = 10.sp,
                            color = if (selectedHops.isNotEmpty()) palette.danger else palette.textMuted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (selectedHops.isNotEmpty()) palette.primary else palette.border)
                            .clickable(enabled = selectedHops.isNotEmpty()) {
                                onApplyReplacement(ProxyLinkParser.formatTargetWithMode(selectedHops, selectedMode))
                            }
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "ОК",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedHops.isNotEmpty()) palette.primaryContent else palette.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccordionConfigBlock(
    title: String,
    field: TextFieldValue,
    expanded: Boolean,
    isDirty: Boolean,
    collapsible: Boolean = true,
    readOnly: Boolean = false,
    fontSizeSp: Int,
    palette: MwPalette,
    visualTransformation: YamlSyntaxVisualTransformation,
    focusRequester: FocusRequester,
    headerActionLabel: String? = null,
    onHeaderAction: (() -> Unit)? = null,
    onToggle: () -> Unit,
    onValueChange: (TextFieldValue) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onFieldCoords: (LayoutCoordinates?) -> Unit,
    onLayoutResult: (TextLayoutResult?) -> Unit
) {
    val lineCount = remember(field.text) {
        if (field.text.isEmpty()) 1 else field.text.count { it == '\n' } + 1
    }
    var localLayout by remember { mutableStateOf<TextLayoutResult?>(null) }

    // При сворачивании блока очищаем устаревшие координаты и TextLayoutResult
    DisposableEffect(expanded) {
        if (!expanded) {
            localLayout = null
            onFieldCoords(null)
            onLayoutResult(null)
        }
        onDispose {
            if (!expanded) {
                onFieldCoords(null)
                onLayoutResult(null)
            }
        }
    }

    val lineHeightSp = remember(fontSizeSp) {
        (fontSizeSp * 1.42f).coerceAtLeast(fontSizeSp + 3f)
    }

    // Точная нумерация строк с учётом переноса длинных строк (visual lines <-> logical lines)
    val gutterText = remember(field.text, localLayout) {
        val layout = localLayout
        val raw = field.text
        if (layout != null && layout.layoutInput.text.length == raw.length && layout.lineCount > 0) {
            buildString {
                var logicalNum = 0
                for (v in 0 until layout.lineCount) {
                    val startOff = layout.getLineStart(v)
                    val isNewLogicalLine = v == 0 || (startOff > 0 && startOff <= raw.length && raw[startOff - 1] == '\n')
                    if (isNewLogicalLine) {
                        logicalNum++
                        append(logicalNum)
                    }
                    if (v < layout.lineCount - 1) append('\n')
                }
            }
        } else {
            (1..lineCount).joinToString("\n")
        }
    }

    val gutterWidthDp = remember(lineCount, fontSizeSp) {
        val digits = lineCount.toString().length.coerceAtLeast(2)
        ((digits * fontSizeSp * 0.68f) + 12f).dp
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Компактный сворачиваемый заголовок раздела
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .then(if (collapsible) Modifier.clickable(onClick = onToggle) else Modifier)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = (if (!collapsible) "" else if (expanded) "▼ " else "▶ ") + title + (if (isDirty) " *" else ""),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isDirty) palette.primary else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (headerActionLabel != null && onHeaderAction != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.primarySoftBg)
                        .border(1.dp, palette.primary.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                        .clickable(onClick = onHeaderAction)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = headerActionLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primarySoftText
                    )
                }
            }
            Text(
                text = "$lineCount стр.",
                fontSize = 10.sp,
                color = palette.textMuted
            )
        }

        if (expanded) {
            val gutterBgColor = palette.surface.copy(alpha = 0.45f)
            val dividerColor = palette.divider
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val gutterPx = gutterWidthDp.toPx()
                        drawRect(
                            color = gutterBgColor,
                            topLeft = Offset.Zero,
                            size = Size(gutterPx, size.height)
                        )
                        drawLine(
                            color = dividerColor,
                            start = Offset(gutterPx, 0f),
                            end = Offset(gutterPx, size.height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .padding(vertical = 6.dp)
            ) {
                // Полоса нумерации строк (100% совпадает с высотой строк BasicTextField)
                Text(
                    text = gutterText,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSizeSp.sp,
                        lineHeight = lineHeightSp.sp,
                        color = palette.textMuted,
                        textAlign = TextAlign.End
                    ),
                    modifier = Modifier
                        .width(gutterWidthDp)
                        .padding(start = 2.dp, end = 6.dp)
                )

                BasicTextField(
                    value = field,
                    onValueChange = onValueChange,
                    readOnly = readOnly,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSizeSp.sp,
                        lineHeight = lineHeightSp.sp,
                        color = palette.textPrimary
                    ),
                    cursorBrush = SolidColor(palette.primary),
                    visualTransformation = visualTransformation,
                    onTextLayout = { result ->
                        localLayout = result
                        onLayoutResult(result)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .onGloballyPositioned { coords -> onFieldCoords(coords) }
                        .focusRequester(focusRequester)
                        .onFocusChanged { onFocusChanged(it.isFocused) }
                )
            }
        }
    }
}

@Composable
private fun LogsTab(
    palette: MwPalette,
    logsSubTab: Int,
    isAppInForeground: Boolean = true,
    onLogsSubTabChange: (Int) -> Unit,
    listState: LazyListState,
    topologyListState: LazyListState,
    usageScrollState: ScrollState,
    topologyGraphExpanded: Boolean,
    combinedYaml: String = "",
    configuredTopologyTargets: List<String> = emptyList(),
    pendingTopologyReroutes: Map<String, AndroidTopologyPendingReroute> = emptyMap(),
    topologyRerouteNotice: String = "",
    onClearTopologyRerouteNotice: () -> Unit = {},
    onDismissAppliedReroute: (String) -> Unit = {},
    onTopologyReroute: (rightKey: String, targetValue: String, isProcess: Boolean, oldChainPaths: Set<String>, newLeftChain: String, editExistingRule: ProxyLinkParser.MatchedTopologyRule?) -> Unit = { _, _, _, _, _, _ -> },
    onToggleTopologyGraphExpanded: () -> Unit,
    monitorPaused: Boolean,
    onToggleMonitorPaused: () -> Unit,
    onStartVpn: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onCopyLogs: (String) -> Unit
) {
    val state by CoreState.state.collectAsState()
    val monitor by MihomoMonitor.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var menuOpen by remember { mutableStateOf(false) }
    var showLimitDialog by remember { mutableStateOf(false) }
    var limitInput by remember { mutableStateOf(state.maxLogs.toString()) }
    var banner by remember { mutableStateOf("") }

    // Живой опрос mihomo работает только когда приложение на переднем плане, открыты «Топология» или «Использование» и VPN запущен
    LaunchedEffect(state.running, logsSubTab, monitorPaused, isAppInForeground) {
        if (logsSubTab == 0 || !isAppInForeground) return@LaunchedEffect
        if (!state.running) {
            MihomoMonitor.onVpnStopped()
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) { MihomoMonitor.pollOnce() }
        while (!monitorPaused && state.running && isAppInForeground) {
            delay(1_500L)
            withContext(Dispatchers.IO) { MihomoMonitor.pollOnce() }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 3-режимный переключатель вкладки Log: Журнал / Топология / Использование (как в MetaCubeXD)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(palette.cardSurfaceBrush, RoundedCornerShape(9.dp))
                .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(9.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val tabItems = listOf(
                0 to "Журнал (${state.logs.size}/${state.maxLogs})",
                1 to if (state.running) "Топология (${monitor.activeConnections.size})" else "Топология",
                2 to "Использование"
            )
            tabItems.forEach { (idx, label) ->
                val selected = logsSubTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) palette.secondaryActionBrush else SolidColor(Color.Transparent))
                        .clickable { onLogsSubTabChange(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.secondaryActionContent else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (logsSubTab) {
            0 -> {
                var logFilterText by remember { mutableStateOf("") }
                var logLevelFilter by remember { mutableStateOf("ALL") }
                val logProxyColors = LocalProxyColors.current
                val filteredLogs = remember(state.logs, logFilterText, logLevelFilter) {
                    val q = logFilterText.trim()
                    state.logs.filter { item ->
                        val normLvl = ProxyColorPalette.normalizeLogLevel(item.level, item.message)
                        (logLevelFilter == "ALL" || normLvl == logLevelFilter) &&
                            (q.isEmpty() || item.message.contains(q, true) || item.tag.contains(q, true) || item.level.contains(q, true))
                    }
                }
                val logDebugColor = if (palette.isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Поле живого поиска/фильтра логов прямо на строке действий
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(palette.editorBg, RoundedCornerShape(7.dp))
                            .border(
                                1.dp,
                                if (logFilterText.isNotEmpty() || logLevelFilter != "ALL") palette.primary else palette.border,
                                RoundedCornerShape(7.dp)
                            )
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (logFilterText.isEmpty()) {
                                    Text(
                                        text = if (logLevelFilter == "ALL") "Фильтр логов..." else "[$logLevelFilter] Фильтр...",
                                        fontSize = 11.5.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = logFilterText,
                                    onValueChange = { logFilterText = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textPrimary
                                    ),
                                    cursorBrush = SolidColor(palette.primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (logFilterText.isNotEmpty()) {
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    color = palette.textMuted,
                                    modifier = Modifier.clickable { logFilterText = "" }.padding(horizontal = 2.dp)
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val raw = filteredLogs.joinToString("\n") { "[${it.time}] [${it.level}] [${it.tag}] ${it.message}" }
                            onCopyLogs(raw)
                            banner = "Логи скопированы (${filteredLogs.size} строк)"
                        },
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) { Text("Копировать", fontSize = 11.5.sp, color = palette.textPrimary, maxLines = 1) }

                    OutlinedButton(
                        onClick = {
                            CoreState.clearLogs()
                            banner = "Журнал очищен"
                        },
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) { Text("Очистить", fontSize = 11.5.sp, color = palette.textPrimary, maxLines = 1) }

                    Box {
                        OutlinedButton(
                            onClick = { menuOpen = true },
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = if (logLevelFilter == "ALL") "⋮" else "⋮•",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (logLevelFilter == "ALL") palette.textPrimary else palette.primary
                            )
                        }

                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
                            Text(
                                text = "Фильтр уровня (${filteredLogs.size}/${state.logs.size})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textMuted,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                            listOf(
                                "ALL" to "Все уровни",
                                "INFO" to "INFO",
                                "WARN" to "WARN / WARNING",
                                "ERROR" to "ERROR",
                                "DEBUG" to "DEBUG"
                            ).forEach { (lvl, lbl) ->
                                val active = logLevelFilter == lvl
                                val itemColor = when (lvl) {
                                    "ERROR" -> palette.danger
                                    "WARN" -> palette.warning
                                    "DEBUG" -> logDebugColor
                                    "INFO" -> palette.success
                                    else -> palette.textPrimary
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = (if (active) "✓ " else "   ") + lbl,
                                            fontSize = 13.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            color = if (active) itemColor else palette.textPrimary
                                        )
                                    },
                                    onClick = {
                                        logLevelFilter = lvl
                                        menuOpen = false
                                    }
                                )
                            }
                            HorizontalDivider(color = palette.divider)
                            DropdownMenuItem(
                                text = { Text("Настроить длину лога (${state.maxLogs})", fontSize = 13.sp) },
                                onClick = {
                                    menuOpen = false
                                    limitInput = state.maxLogs.toString()
                                    showLimitDialog = true
                                }
                            )
                        }
                    }
                }

                if (banner.isNotEmpty()) {
                    Text(banner, fontSize = 11.sp, color = palette.success)
                }

                SelectionContainer(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(filteredLogs) { item ->
                            Text(
                                text = ProxyColorPalette.buildColoredLogLine(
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
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            1 -> {
                NetworkTopologyView(
                    palette = palette,
                    coreState = state,
                    monitor = monitor,
                    listState = topologyListState,
                    paused = monitorPaused,
                    graphExpanded = topologyGraphExpanded,
                    combinedYaml = combinedYaml,
                    configuredTargets = configuredTopologyTargets,
                    pendingReroutes = pendingTopologyReroutes,
                    rerouteNotice = topologyRerouteNotice,
                    onClearRerouteNotice = onClearTopologyRerouteNotice,
                    onDismissAppliedReroute = onDismissAppliedReroute,
                    onRerouteConnection = onTopologyReroute,
                    onTogglePaused = onToggleMonitorPaused,
                    onToggleGraphExpanded = onToggleTopologyGraphExpanded,
                    onStartVpn = onStartVpn,
                    onCloseConnection = { id ->
                        scope.launch(Dispatchers.IO) { MihomoMonitor.closeConnection(id) }
                    },
                    onCloseAllConnections = {
                        scope.launch(Dispatchers.IO) { MihomoMonitor.closeAllConnections() }
                    },
                    onCopyText = onCopyText
                )
            }
            else -> {
                NetworkUsageView(
                    palette = palette,
                    coreState = state,
                    monitor = monitor,
                    scrollState = usageScrollState,
                    paused = monitorPaused,
                    onTogglePaused = onToggleMonitorPaused,
                    onStartVpn = onStartVpn,
                    onResetHistory = { MihomoMonitor.resetHistory() },
                    onCopyText = onCopyText
                )
            }
        }
    }

    if (showLimitDialog) {
        AlertDialog(
            onDismissRequest = { showLimitDialog = false },
            title = { Text("Длина журнала логов", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Максимальное число хранимых строк (от 50 до 20000, по умолчанию 300):",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(300, 1000, 3000, 5000).forEach { preset ->
                            OutlinedButton(
                                onClick = { limitInput = preset.toString() },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                            ) {
                                Text("$preset", fontSize = 11.sp, color = palette.textPrimary)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { s -> limitInput = s.filter { it.isDigit() }.take(5) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("Количество строк", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        val parsed = limitInput.toIntOrNull() ?: CoreState.DEFAULT_MAX_LOGS
                        CoreState.setMaxLogs(context, parsed)
                        banner = "Длина лога установлена: ${parsed.coerceIn(50, 20000)} строк"
                        showLimitDialog = false
                    }
                ) { Text("Сохранить", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showLimitDialog = false }) { Text("Отмена") }
            }
        )
    }
}
