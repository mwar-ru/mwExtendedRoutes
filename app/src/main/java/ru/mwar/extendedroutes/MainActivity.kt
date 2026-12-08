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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalFocusManager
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
import ru.mwar.extendedroutes.data.AppThemeMode
import ru.mwar.extendedroutes.data.ConfigHistoryManager
import ru.mwar.extendedroutes.data.ConfigParts
import ru.mwar.extendedroutes.data.ConfigVersion
import ru.mwar.extendedroutes.data.CoreErrorBannerEvent
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.DnsEnhancedMode
import ru.mwar.extendedroutes.data.EditableRuleEntry
import ru.mwar.extendedroutes.data.MihomoMonitor
import ru.mwar.extendedroutes.data.ParsedProxyLink
import ru.mwar.extendedroutes.data.ProfileCollection
import ru.mwar.extendedroutes.data.ProfileStore
import ru.mwar.extendedroutes.data.ProxyGroupRuleBackupPrefs
import ru.mwar.extendedroutes.data.ProxyGroupYamlEntry
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.ProxyYamlEntry
import ru.mwar.extendedroutes.data.RoutingMode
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
import ru.mwar.extendedroutes.service.MwVpnService
import ru.mwar.extendedroutes.service.ParsedWdttLink
import ru.mwar.extendedroutes.service.PwdttPrefs
import ru.mwar.extendedroutes.service.PwdttProfile
import ru.mwar.extendedroutes.service.TgWsManager
import ru.mwar.extendedroutes.service.TgWsPrefs
import ru.mwar.extendedroutes.service.TgWsReleaseCheck
import ru.mwar.extendedroutes.service.TgWsSettings
import ru.mwar.extendedroutes.ui.YamlSyntaxVisualTransformation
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
    val activeSection: Int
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

private fun parseProxyChainHops(rawTarget: String): List<String> {
    if (rawTarget.isBlank()) return emptyList()
    val out = mutableListOf<String>()
    for (part in rawTarget.split(',')) {
        val clean = part.trim()
        if (clean.isNotEmpty() && out.none { it.equals(clean, ignoreCase = true) }) {
            out.add(clean)
        }
    }
    return out
}

private fun formatProxyChainDisplay(rawTarget: String): String {
    val hops = parseProxyChainHops(rawTarget)
    return if (hops.isEmpty()) rawTarget.trim() else hops.joinToString(" → ")
}

@Composable
private fun ProxyChainPickerDialog(
    title: String,
    subtitle: String = "",
    candidates: List<String>,
    initialTarget: String,
    allowEmptyConfirm: Boolean = false,
    palette: MwPalette,
    onDismiss: () -> Unit,
    onConfirm: (selectedTarget: String) -> Unit
) {
    var selectedHops by remember(initialTarget) { mutableStateOf(parseProxyChainHops(initialTarget)) }
    val allOptions = remember(candidates, initialTarget) {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        (candidates + parseProxyChainHops(initialTarget)).forEach { item ->
            val clean = item.trim()
            if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
                result.add(clean)
            }
        }
        result
    }
    val hasLocalLaterHop = remember(selectedHops) {
        selectedHops.drop(1).any { h ->
            val low = h.lowercase()
            low.contains("byedpi") || low.contains("pwdtt")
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
                // Превью текущей выбранной цепочки с порядковыми номерами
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
                            text = when (selectedHops.size) {
                                0 -> "Нажмите на прокси по порядку (1, 2, 3…)"
                                1 -> "Выбран 1 узел:"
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
                            text = selectedHops.mapIndexed { idx, hop -> "${idx + 1}. $hop" }.joinToString(" → "),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                    } else {
                        Text(
                            text = "Повторный тап по выбранному прокси убирает его и пересчитывает номера.",
                            fontSize = 10.sp,
                            color = palette.textMuted
                        )
                    }
                    if (hasLocalLaterHop) {
                        Text(
                            text = "Локальные ByeDPI / PWDTT работают только 1-м звеном цепочки.",
                            fontSize = 10.sp,
                            color = palette.warning
                        )
                    }
                }

                // Список прокси и групп с нумерацией выбранных
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 310.dp)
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
                onClick = { onConfirm(selectedHops.joinToString(",")) }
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
    seq: Long
): HighlightedChange? {
    val order = listOf(newSnap.activeSection.coerceIn(0, 2), 0, 1, 2).distinct()
    for (sec in order) {
        val oldT = when (sec) {
            0 -> oldSnap.base.text
            1 -> oldSnap.proxies.text
            else -> oldSnap.rules.text
        }
        val newT = when (sec) {
            0 -> newSnap.base.text
            1 -> newSnap.proxies.text
            else -> newSnap.rules.text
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
private fun CompactToolButton(
    onClick: () -> Unit,
    palette: MwPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    filled: Boolean = false,
    heightDp: Int = 32,
    horizontalPadDp: Int = 6,
    content: @Composable () -> Unit
) {
    val bg = when {
        filled && enabled -> palette.primary
        filled && !enabled -> palette.surfaceAlt
        active -> palette.primarySoftBg
        else -> Color.Transparent
    }
    val borderColor = when {
        filled -> Color.Transparent
        active -> palette.primary
        else -> palette.border
    }
    Box(
        modifier = modifier
            .height(heightDp.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(7.dp))
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadDp.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

internal data class MwPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val editorBg: Color,
    val border: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primary: Color,
    val primaryContent: Color,
    val primarySoftBg: Color,
    val primarySoftText: Color,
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
)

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

private fun buildMwPalette(
    isDark: Boolean,
    dynamicScheme: ColorScheme? = null,
    customAccentHex: String = "",
    buttonsStrength: Int = CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH,
    surfacesStrength: Int = CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH
): MwPalette {
    // На 0% оба ползунка дают чистую нейтральную ахроматическую палитру (чёрный, серый, белый)
    val neutralBase = if (isDark) {
        MwPalette(
            isDark = true,
            bg = Color(0xFF0A0A0A),
            surface = Color(0xFF141414),
            surfaceAlt = Color(0xFF1F1F1F),
            editorBg = Color(0xFF0E0E0E),
            border = Color(0xFF2E2E2E),
            divider = Color(0xFF242424),
            textPrimary = Color(0xFFF5F5F5),
            textSecondary = Color(0xFFD4D4D4),
            textMuted = Color(0xFF8E8E8E),
            primary = Color(0xFF424242),
            primaryContent = Color(0xFFF5F5F5),
            primarySoftBg = Color(0xFF262626),
            primarySoftText = Color(0xFFE0E0E0),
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
            surface = Color(0xFFFFFFFF),
            surfaceAlt = Color(0xFFE5E5E5),
            editorBg = Color(0xFFF8F8F8),
            border = Color(0xFFD4D4D4),
            divider = Color(0xFFE5E5E5),
            textPrimary = Color(0xFF121212),
            textSecondary = Color(0xFF383838),
            textMuted = Color(0xFF737373),
            primary = Color(0xFF2E2E2E),
            primaryContent = Color.White,
            primarySoftBg = Color(0xFFE6E6E6),
            primarySoftText = Color(0xFF262626),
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
        out = out.copy(
            primary = blendedPrimary,
            primaryContent = onPrimary,
            primarySoftBg = blendedSoftBg,
            primarySoftText = blendedSoftText,
            navSelectedBg = blendedPrimary,
            navSelectedText = onPrimary
        )
    }
    return out
}

class MainActivity : ComponentActivity() {

    private var shouldAutoStartOnResume = false
    private var awaitingVpnConsent = false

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
        CoreState.initPrefs(this)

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
                coreState.accentButtonsStrength,
                coreState.accentSurfacesStrength
            ) {
                buildMwPalette(
                    isDark = isDark,
                    dynamicScheme = dynamicScheme,
                    customAccentHex = coreState.accentColorHex,
                    buttonsStrength = coreState.accentButtonsStrength,
                    surfacesStrength = coreState.accentSurfacesStrength
                )
            }
            val colorScheme = remember(isDark, palette) {
                if (isDark) {
                    darkColorScheme(
                        primary = palette.primary,
                        onPrimary = palette.primaryContent,
                        primaryContainer = palette.primarySoftBg,
                        onPrimaryContainer = palette.primarySoftText,
                        secondary = palette.primarySoftText,
                        onSecondary = Color(0xFF0F172A),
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
                        secondary = palette.primarySoftText,
                        onSecondary = palette.primaryContent,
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
                    onToggleVpn = { running ->
                        if (running) stopVpnService() else requestAndStartVpn()
                    },
                    onRestartVpn = {
                        restartVpnService()
                    },
                    onSaveParts = { parts, markRestartIfRunning, note, isNamed ->
                        val versions = ConfigHistoryManager.saveParts(filesDir, parts, note, isNamed)
                        ProfileStore.snapshotCurrentIntoActiveProfile(this, parts)
                        val combinedLen = parts.combineToConfigYaml().length
                        if (markRestartIfRunning && CoreState.state.value.running) {
                            CoreState.setConfigNeedsRestart(true)
                            CoreState.appendLog("INFO", "UI", "config.yaml сохранён ($combinedLen байт, $note) — требуется перезапуск службы")
                        } else {
                            CoreState.appendLog("INFO", "UI", "config.yaml сохранён ($combinedLen байт, $note)")
                        }
                        versions
                    },
                    onBackupBeforeReset = { currentSaved ->
                        ConfigHistoryManager.saveVersionSnapshot(filesDir, currentSaved, "До сброса", isNamed = false)
                        ConfigHistoryManager.listVersions(filesDir)
                    },
                    onRenameVersion = { version, newTitle ->
                        ConfigHistoryManager.renameVersion(filesDir, version, newTitle)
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
                val intent = Intent(this, MwVpnService::class.java).setAction(MwVpnService.ACTION_RESTART)
                startForegroundService(intent)
            }.onFailure { t ->
                val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                CoreState.appendLog("ERROR", "VpnService", "Не удалось перезапустить службу: $errText")
                CoreState.reportErrorBanner("VpnService", "Не удалось перезапустить службу: $errText")
            }
        }
    }

    private fun stopVpnService() {
        val intent = Intent(this, MwVpnService::class.java).setAction(MwVpnService.ACTION_STOP)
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
private fun StylizedNavBadge(
    label: String,
    prefixGlyph: String,
    selected: Boolean,
    palette: MwPalette,
    showDirtyDot: Boolean = false,
    subtitle: (@Composable (Color) -> Unit)? = null
) {
    val fg = if (selected) palette.navSelectedText else palette.navUnselectedText
    val chipBg = if (selected) palette.primary.copy(alpha = if (palette.isDark) 0.24f else 0.14f) else palette.surfaceAlt.copy(alpha = 0.65f)
    val chipBorder = if (selected) palette.primary.copy(alpha = 0.7f) else palette.border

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
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = prefixGlyph,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) palette.primary else palette.textMuted,
                        maxLines = 1
                    )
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
    val bg = if (selected) palette.navSelectedBg else Color.Transparent
    val fg = if (selected) palette.navSelectedText else palette.navUnselectedText
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        content(fg)
    }
}

private object UiPersistPrefs {
    private const val PREFS_NAME = "mw_ui_prefs"

    const val KEY_GLOBAL_LIST_EXPANDED = "global_list_expanded"
    const val KEY_PROXIES_SECTION_COLLAPSED = "proxies_section_collapsed"
    const val KEY_PROXIES_BLOCK_EXPANDED = "proxies_block_expanded"
    const val KEY_PROXIES_GROUPS_EXPANDED = "proxies_groups_expanded"
    const val KEY_PROXIES_STANDALONE_EXPANDED = "proxies_standalone_expanded"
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
    const val KEY_LOGS_SUB_TAB = "logs_sub_tab"
    const val KEY_TOPOLOGY_GRAPH_EXPANDED = "topology_graph_expanded"
    const val KEY_SETTINGS_SUB_TAB = "settings_sub_tab"
    const val KEY_LIVE_GROUPS_EXPANDED = "live_groups_expanded"

    private const val KEY_LAST_APP_VERSION_CODE = "last_app_version_code"
    private const val KEY_LAST_AUTO_EXPANDED_TAG = "last_auto_expanded_update_tag"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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

@Composable
private fun MwAppRoot(
    palette: MwPalette,
    initialParts: ConfigParts,
    initialMigrationWarning: Boolean,
    initialVersions: List<ConfigVersion>,
    onToggleVpn: (Boolean) -> Unit,
    onRestartVpn: () -> Unit,
    onSaveParts: (ConfigParts, Boolean, String, Boolean) -> List<ConfigVersion>,
    onBackupBeforeReset: (ConfigParts) -> List<ConfigVersion>,
    onRenameVersion: (ConfigVersion, String) -> List<ConfigVersion>,
    onDeleteVersion: (ConfigVersion) -> List<ConfigVersion>,
    onDismissMigration: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var migrationWarning by remember { mutableStateOf(initialMigrationWarning) }

    var savedParts by remember { mutableStateOf(initialParts) }
    var baseField by remember { mutableStateOf(TextFieldValue(initialParts.base)) }
    var proxiesField by remember { mutableStateOf(TextFieldValue(initialParts.proxies)) }
    var rulesField by remember { mutableStateOf(TextFieldValue(initialParts.rules)) }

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
                val baseMsg = if (info.isNewer) {
                    "Доступна новая версия ${info.latestTag} (установлена v${BuildConfig.VERSION_NAME})"
                } else {
                    "Установлена актуальная версия v${BuildConfig.VERSION_NAME} (релиз ${info.latestTag})"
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
        activeSection = lastActiveSection
    )

    fun currentDraftParts(): ConfigParts = ConfigParts(
        base = baseField.text,
        proxies = proxiesField.text,
        rules = rulesField.text
    )

    fun pushUndoSnapshot(snap: ConfigDraftSnapshot) {
        val last = undoStack.lastOrNull()
        if (last != null &&
            last.base.text == snap.base.text &&
            last.proxies.text == snap.proxies.text &&
            last.rules.text == snap.rules.text
        ) {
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

    fun performToggleComment() {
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

    fun performUndo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.last()
        val current = currentSnapshot()
        val nextUndo = undoStack.dropLast(1)
        val allowedRedo = (MAX_HISTORY_STEPS - nextUndo.size).coerceAtLeast(0)
        undoStack = nextUndo
        redoStack = (redoStack + current).takeLast(allowedRedo)
        baseField = prev.base
        proxiesField = prev.proxies
        rulesField = prev.rules
        val diff = findChangedSectionHighlight(current, prev, ++highlightSeq)
        if (diff != null) {
            undoRedoHighlight = diff
            lastActiveSection = diff.section
            lastCursorOffset = diff.range.start
        } else {
            lastActiveSection = prev.activeSection
            lastCursorOffset = when (prev.activeSection) {
                0 -> prev.base.selection.start
                1 -> prev.proxies.selection.start
                else -> prev.rules.selection.start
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
        baseField = nextSnap.base
        proxiesField = nextSnap.proxies
        rulesField = nextSnap.rules
        val diff = findChangedSectionHighlight(current, nextSnap, ++highlightSeq)
        if (diff != null) {
            undoRedoHighlight = diff
            lastActiveSection = diff.section
            lastCursorOffset = diff.range.start
        } else {
            lastActiveSection = nextSnap.activeSection
            lastCursorOffset = when (nextSnap.activeSection) {
                0 -> nextSnap.base.selection.start
                1 -> nextSnap.proxies.selection.start
                else -> nextSnap.rules.selection.start
            }
        }
    }

    val anySectionDirty =
        baseField.text != savedParts.base ||
            proxiesField.text != savedParts.proxies ||
            rulesField.text != savedParts.rules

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

    LaunchedEffect(tab, coreState.routingMode) {
        if ((tab == 1 || coreState.routingMode == RoutingMode.APPS_ONLY) && appsLoading && cachedApps.isEmpty()) {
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
            .onGloballyPositioned { coords -> appRootCoords = coords }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val currentBanner = CoreState.errorBanner.value
                        if (event.type == PointerEventType.Press && tab in 0..2 && currentBanner != null && errorBannerReadyToDismiss) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(
                    start = 10.dp,
                    end = 10.dp,
                    top = 6.dp,
                    bottom = contentBottomPaddingDp + 4.dp
                ),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val currentErrorBanner = activeErrorBanner
            if (tab in 0..2 && currentErrorBanner != null) {
                ProxyErrorBanner(
                    banner = currentErrorBanner,
                    palette = palette,
                    onOpenLogs = {
                        tab = 3
                    },
                    onDismiss = {
                        CoreState.clearErrorBanner(currentErrorBanner.seq)
                    },
                    onBoundsChanged = { rect ->
                        errorBannerBoundsInRoot = rect
                    }
                )
            }
            fun reloadFieldsFromDisk() {
                val loadedParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                baseField = TextFieldValue(loadedParts.base)
                proxiesField = TextFieldValue(loadedParts.proxies)
                rulesField = TextFieldValue(loadedParts.rules)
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

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (tab) {
                0 -> DashboardTab(
                    palette = palette,
                    scroll = dashboardScroll,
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
                        tab = 4
                    },
                    onOpenSettingsUpdate = {
                        settingsSubTab = 2
                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_SETTINGS_SUB_TAB, 2)
                        tab = 4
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
                    onSelectRoutingMode = { mode ->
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
                            onRestartVpn()
                        }
                    },
                    onSelectGlobalProxyGroup = { entry ->
                        if (!entry.enabled) {
                            mutateProxyGroupEnabled(entry, enable = true, markRestart = false)
                        }
                        CoreState.setGlobalProxyGroup(context, entry.name)
                        if (CoreState.state.value.running && CoreState.state.value.routingMode == RoutingMode.GLOBAL) {
                            onRestartVpn()
                        }
                    },
                    onToggleGlobalSelectedAppsOnly = { enabled ->
                        CoreState.setGlobalSelectedAppsOnly(context, enabled)
                        if (CoreState.state.value.running && CoreState.state.value.routingMode == RoutingMode.GLOBAL) {
                            onRestartVpn()
                        }
                    },
                    onAddProxyAndGroup = { proxyName, groupName, proxyYamlBlock, logNote ->
                        val updatedProxies = ProxyLinkParser.upsertProxyInProxiesYaml(
                            proxiesField.text,
                            proxyName,
                            proxyYamlBlock
                        )
                        val updatedRules = ProxyLinkParser.upsertProxyGroupInRulesYaml(
                            rulesField.text,
                            groupName,
                            proxyName
                        )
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
                    onToggleProxyEnabled = { proxyName, enable ->
                        val updatedProxies = ProxyLinkParser.toggleProxyEnabledInYaml(
                            proxiesField.text,
                            proxyName,
                            enable
                        )
                        val updatedRules = ProxyLinkParser.syncProxyGroupsForProxyToggle(
                            rulesField.text,
                            proxyName,
                            enable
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
                            val remaining = extractProxyGroupEntriesFromParts(
                                updatedParts.base,
                                updatedParts.proxies,
                                updatedParts.rules
                            )
                            val curGlobal = CoreState.state.value.globalProxyGroup
                            if (curGlobal.isNotEmpty() && remaining.none { it.enabled && it.name == curGlobal }) {
                                CoreState.setGlobalProxyGroup(
                                    context,
                                    remaining.firstOrNull { it.enabled }?.name.orEmpty()
                                )
                            }
                            val note = if (enable) "Прокси вкл: $proxyName" else "Прокси выкл: $proxyName"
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
                    onToggleProxyGroupByName = { groupName, enable, redirectTarget, rememberBackup, restoreBackup ->
                        var updatedRules = ProxyLinkParser.toggleProxyGroupBlockInRulesYaml(
                            rulesField.text,
                            groupName,
                            enable
                        )
                        var extraLog = ""
                        if (!enable && !redirectTarget.isNullOrBlank()) {
                            val (redirectedYaml, prefixes) = ProxyLinkParser.redirectActiveRulesForGroup(
                                updatedRules,
                                groupName,
                                redirectTarget
                            )
                            updatedRules = redirectedYaml
                            if (prefixes.isNotEmpty()) {
                                if (rememberBackup) {
                                    ProxyGroupRuleBackupPrefs.saveBackup(
                                        context,
                                        RuleRedirectBackup(
                                            disabledGroup = groupName,
                                            redirectedTo = redirectTarget,
                                            rulePrefixes = prefixes
                                        )
                                    )
                                }
                                extraLog = " · переведено правил: ${prefixes.size} → $redirectTarget"
                            }
                        } else if (enable && restoreBackup != null) {
                            val (restoredYaml, restoredCount) = ProxyLinkParser.restoreRedirectedRulesForGroup(
                                updatedRules,
                                restoreBackup
                            )
                            updatedRules = restoredYaml
                            ProxyGroupRuleBackupPrefs.clearBackup(context, groupName)
                            if (restoredCount > 0) {
                                extraLog = " · возвращено правил: $restoredCount"
                            }
                        }
                        if (updatedRules != rulesField.text) {
                            val updatedParts = ConfigParts(
                                base = baseField.text,
                                proxies = proxiesField.text,
                                rules = updatedRules
                            )
                            pushUndoSnapshot(currentSnapshot())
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
                        CoreState.setGlobalProxyChain(context, hops)
                        if (CoreState.state.value.running && CoreState.state.value.routingMode == RoutingMode.GLOBAL) {
                            onRestartVpn()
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
                1 -> AppsTab(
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
                2 -> ConfigTab(
                    palette = palette,
                    savedParts = savedParts,
                    baseField = baseField,
                    proxiesField = proxiesField,
                    rulesField = rulesField,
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
                        }
                    },
                    onSaveNow = {
                        val parts = currentDraftParts()
                        savedParts = parts
                        migrationWarning = false
                        configVersions = onSaveParts(parts, true, "Сохранено", false)
                    },
                    onLoadVersionToDraft = { version ->
                        val parts = ConfigHistoryManager.readVersionParts(version)
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(parts.base)
                        proxiesField = TextFieldValue(parts.proxies)
                        rulesField = TextFieldValue(parts.rules)
                    },
                    onApplyVersionNow = { version ->
                        val parts = ConfigHistoryManager.readVersionParts(version)
                        pushUndoSnapshot(currentSnapshot())
                        baseField = TextFieldValue(parts.base)
                        proxiesField = TextFieldValue(parts.proxies)
                        rulesField = TextFieldValue(parts.rules)
                        savedParts = parts
                        migrationWarning = false
                        configVersions = onSaveParts(parts, true, "Откат: ${version.note}", false)
                    },
                    onRenameVersion = { version, newTitle ->
                        configVersions = onRenameVersion(version, newTitle)
                    },
                    onDeleteVersion = { version ->
                        configVersions = onDeleteVersion(version)
                    },
                    onResetAllToDefault = {
                        configVersions = onBackupBeforeReset(savedParts)
                        pushUndoSnapshot(currentSnapshot())
                        val def = ConfigParts(
                            base = CoreState.defaultBaseConfigYaml,
                            proxies = CoreState.defaultProxiesConfigYaml,
                            rules = CoreState.defaultRulesConfigYaml
                        )
                        baseField = TextFieldValue(def.base)
                        proxiesField = TextFieldValue(def.proxies)
                        rulesField = TextFieldValue(def.rules)
                        savedParts = def
                        migrationWarning = false
                        configVersions = onSaveParts(def, true, "Сброс всех", false)
                    },
                    onResetSectionToDefault = { section ->
                        configVersions = onBackupBeforeReset(savedParts)
                        pushUndoSnapshot(currentSnapshot())
                        when (section) {
                            0 -> baseField = TextFieldValue(CoreState.defaultBaseConfigYaml)
                            1 -> proxiesField = TextFieldValue(CoreState.defaultProxiesConfigYaml)
                            else -> rulesField = TextFieldValue(CoreState.defaultRulesConfigYaml)
                        }
                        val next = currentDraftParts()
                        savedParts = next
                        migrationWarning = false
                        configVersions = onSaveParts(next, true, "Сброс раздела", false)
                    },
                    onDismissMigration = {
                        migrationWarning = false
                        onDismissMigration()
                    }
                )
                3 -> LogsTab(
                    palette = palette,
                    logsSubTab = logsSubTab,
                    onLogsSubTabChange = { next ->
                        logsSubTab = next
                        UiPersistPrefs.setInt(context, UiPersistPrefs.KEY_LOGS_SUB_TAB, next)
                    },
                    listState = logsListState,
                    topologyListState = topologyListState,
                    usageScrollState = usageScrollState,
                    topologyGraphExpanded = topologyGraphExpanded,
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
                        reloadFieldsFromDisk()
                        if (CoreState.state.value.running) {
                            onRestartVpn()
                        }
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

        // Сбалансированная 5-вкладочная нижняя панель навигации (~56dp), всегда прижата к низу ПОД клавиатурой
        Surface(
            color = palette.navBg,
            tonalElevation = 2.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { navBarHeightPx = it.height }
        ) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = palette.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactNavItem(
                        selected = tab == 0,
                        content = {
                            HomeRouteShieldIcon(selected = tab == 0, palette = palette)
                        },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { tab = 0 }
                    )
                    CompactNavItem(
                        selected = tab == 1,
                        content = {
                            StylizedNavBadge(
                                label = "Apps",
                                prefixGlyph = "⊞",
                                selected = tab == 1,
                                palette = palette
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { tab = 1 }
                    )
                    CompactNavItem(
                        selected = tab == 2,
                        content = {
                            StylizedNavBadge(
                                label = "YAML",
                                prefixGlyph = "{ }",
                                selected = tab == 2,
                                palette = palette,
                                showDirtyDot = anySectionDirty
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { tab = 2 }
                    )
                    CompactNavItem(
                        selected = tab == 3,
                        content = {
                            StylizedNavBadge(
                                label = "Log",
                                prefixGlyph = ">_",
                                selected = tab == 3,
                                palette = palette,
                                subtitle = { fg -> LogsNavCountNumber(fg) }
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { tab = 3 }
                    )
                    CompactNavItem(
                        selected = tab == 4,
                        content = {
                            StylizedNavBadge(
                                label = "Настр.",
                                prefixGlyph = "⚙",
                                selected = tab == 4,
                                palette = palette,
                                showDirtyDot = updateInfo?.isNewer == true
                            )
                        },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { tab = 4 }
                    )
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

private fun normalizeByeDpiArgs(raw: String): String =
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
                .fillMaxWidth(0.96f)
                .fillMaxHeight(fillHeightFraction)
                .padding(vertical = 6.dp)
        } else {
            Modifier
                .fillMaxWidth(0.94f)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (headerAction != null) {
                        headerAction()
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
private fun DashboardTab(
    palette: MwPalette,
    scroll: ScrollState,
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
    onSelectRoutingMode: (RoutingMode) -> Unit,
    onSelectGlobalProxyGroup: (ProxyGroupEntry) -> Unit,
    onToggleGlobalSelectedAppsOnly: (Boolean) -> Unit,
    onAddProxyAndGroup: (proxyName: String, groupName: String, proxyYamlBlock: String, logNote: String) -> Unit,
    onToggleProxyEnabled: (proxyName: String, enable: Boolean) -> Unit,
    onSaveEditedProxy: (oldProxyName: String?, newBlockYaml: String, enabled: Boolean, autoCreateGroup: Boolean, logNote: String) -> Unit,
    onDeleteProxyAndGroup: (proxyName: String, groupName: String, logNote: String) -> Unit,
    onToggleProxyGroupByName: (groupName: String, enable: Boolean, redirectTarget: String?, rememberBackup: Boolean, restoreBackup: RuleRedirectBackup?) -> Unit,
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

    // Блок «Прокси и подключения» можно свернуть целиком, а форму «+ Добавить» и ByeDPI раскрывать отдельно
    var proxiesSectionCollapsed by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_SECTION_COLLAPSED, false))
    }
    var proxiesBlockExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_BLOCK_EXPANDED, false))
    }
    var proxiesGroupsExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_GROUPS_EXPANDED, true))
    }
    var proxiesStandaloneExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_PROXIES_STANDALONE_EXPANDED, false))
    }
    var byeDpiBlockExpanded by remember {
        mutableStateOf(UiPersistPrefs.getBool(context, UiPersistPrefs.KEY_BYEDPI_BLOCK_EXPANDED, false))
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
    var editPwdttHashes by remember { mutableStateOf("") }
    var editPwdttObfs by remember { mutableStateOf("audio") }
    var editPwdttTurnTcp by remember { mutableStateOf(false) }
    var editPwdttWorkers by remember { mutableStateOf("18") }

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

    // Диалоги переназначения правил при отключении прокси-группы и возврата при повторном включении
    var pendingDisableGroupName by remember { mutableStateOf<String?>(null) }
    var disableGroupRuleCount by remember { mutableIntStateOf(0) }
    var disableGroupSelectedTarget by remember { mutableStateOf("DIRECT") }
    var disableGroupRememberBackup by remember { mutableStateOf(true) }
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
            if (activeRulesCount > 0) {
                val defaultReplacement = detailedProxyGroups
                    .firstOrNull { it.enabled && it.name != groupName }
                    ?.name ?: "DIRECT"
                pendingDisableGroupName = groupName
                disableGroupRuleCount = activeRulesCount
                disableGroupSelectedTarget = defaultReplacement
                disableGroupRememberBackup = true
            } else {
                onToggleProxyGroupByName(groupName, false, null, false, null)
                unifiedProxyHint = "Группа $groupName закомментирована"
            }
        } else {
            val backup = ProxyGroupRuleBackupPrefs.loadBackup(context, groupName)
            val restorable = if (backup != null) ProxyLinkParser.countRestorableRules(rulesYaml, backup) else 0
            onToggleProxyGroupByName(groupName, true, null, false, null)
            unifiedProxyHint = "Группа $groupName включена"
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
        val groupName = if (isFirstStandard) {
            PwdttPrefs.DEFAULT_FIRST_GROUP_NAME
        } else {
            "Proxy-$cleanName"
        }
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
            workers = parsed.workers,
            obfsMode = if (existingIdx >= 0) pwdttProfiles[existingIdx].obfsMode else "audio",
            turnTcp = if (existingIdx >= 0) pwdttProfiles[existingIdx].turnTcp else false,
            enabled = true,
            rawLink = rawLink
        )
        val nextList = if (existingIdx >= 0) {
            pwdttProfiles.toMutableList().apply { set(existingIdx, profile) }
        } else {
            pwdttProfiles + profile
        }
        pwdttProfiles = nextList
        PwdttPrefs.saveProfiles(context, nextList)

        val proxyYaml = ProxyLinkParser.buildSocks5ProxyYaml(cleanName, localPort, "127.0.0.1", true)
        onAddProxyAndGroup(cleanName, groupName, proxyYaml, "PWDTT: $cleanName (:$localPort)")
        notifyServiceRestartPwdtt()
        unifiedLinkInput = ""
        unifiedProxyHint = if (state.running) {
            "Добавлен $cleanName (127.0.0.1:$localPort → $groupName) — перезапустите VPN для применения"
        } else {
            "Добавлен $cleanName (127.0.0.1:$localPort → $groupName)"
        }
    }

    fun handleUnifiedLinkSubmit(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        if (trimmed.startsWith("wdtt://", ignoreCase = true) || trimmed.startsWith("qwdtt://", ignoreCase = true)) {
            val parsed = PwdttPrefs.parseWdttLink(trimmed)
            if (parsed == null) {
                unifiedProxyHint = "Неверный формат wdtt://. Ожидается wdtt://IP:DTLS:WG:PROXY:PASS:HASH или qwdtt://config?..."
                return
            }
            val isFirst = pwdttProfiles.isEmpty()
            if (isFirst && parsed.hashes.isNotEmpty()) {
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
                        .ifEmpty { "PWDTT-${pwdttProfiles.size + 1}" }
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

    // Настройки, пресеты, список SNI, синхронизация с GitHub и тестер стратегий встроенного ByeDPI (libciadpi.so :10809)
    val initialByeDpi = remember { ByeDpiPrefs.load(context) }
    var byeDpiEnabled by remember { mutableStateOf(initialByeDpi.enabled) }
    var byeDpiArgs by remember { mutableStateOf(initialByeDpi.args) }
    var byeDpiSavedArgs by remember { mutableStateOf(initialByeDpi.args) }
    var byeDpiSni by remember { mutableStateOf(initialByeDpi.selectedSni) }
    var byeDpiHint by remember { mutableStateOf("") }

    var showByeDpiPresets by remember { mutableStateOf(false) }
    var customPresets by remember { mutableStateOf(ByeDpiPrefs.loadCustomPresets(context)) }
    var syncedPresets by remember { mutableStateOf(ByeDpiPrefs.loadSyncedPresets(context)) }
    var recentPresets by remember { mutableStateOf(ByeDpiPrefs.loadRecentPresets(context)) }
    var favoritePresetKeys by remember { mutableStateOf(ByeDpiPrefs.loadFavoritePresetKeys(context)) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetTitle by remember { mutableStateOf("") }

    var showSniModal by remember { mutableStateOf(false) }
    var sniList by remember { mutableStateOf(ByeDpiPrefs.loadSniList(context)) }
    var favoriteSniSet by remember { mutableStateOf(ByeDpiPrefs.loadFavoriteSniSet(context)) }
    var disabledSniSet by remember { mutableStateOf(ByeDpiPrefs.loadDisabledSniSet(context)) }
    var sniTestStatsMap by remember { mutableStateOf(ByeDpiPrefs.loadSniTestStats(context)) }
    var newSniInput by remember { mutableStateOf("") }

    var syncingGithub by remember { mutableStateOf(false) }

    // Состояние единого тестера стратегий и SNI ByeDPI (4 параллельных воркера :10819..:10822 + сохранение результатов на диск)
    val initialSavedTestCache = remember { ByeDpiPrefs.loadLastTestResults(context) }
    var testSites by remember { mutableStateOf(ByeDpiPrefs.loadTestSites(context)) }
    var newTestSiteInput by remember { mutableStateOf("") }
    var showStrategyTesterModal by remember { mutableStateOf(false) }
    var testerRunning by remember { mutableStateOf(false) }
    var testerSpeedPhase by remember { mutableStateOf(false) }
    var testerSpeedTestingKey by remember { mutableStateOf<String?>(null) }
    var testerScope by remember { mutableStateOf(ByeDpiTestScope.ALL) }
    var testerSniMode by remember { mutableStateOf(ByeDpiTestSniMode.ENABLED) }
    var testerSpeedTestEnabled by remember { mutableStateOf(ByeDpiPrefs.loadSpeedTestEnabled(context)) }
    var testerSpeedTestTopN by remember { mutableIntStateOf(ByeDpiPrefs.loadSpeedTestTopN(context)) }
    var testerResultTab by remember { mutableIntStateOf(0) }
    var testerResultSort by remember { mutableStateOf(ByeDpiResultSort.SCORE) }
    var testerRequiredSites by remember { mutableStateOf<Set<String>>(emptySet()) }
    var testerProgressDone by remember { mutableIntStateOf(0) }
    var testerProgressTotal by remember { mutableIntStateOf(0) }
    var testerCurrentLabel by remember {
        mutableStateOf(
            if (initialSavedTestCache.groupedResults.isNotEmpty()) {
                val best = initialSavedTestCache.groupedResults.first()
                "Загружены прошлые результаты (${initialSavedTestCache.groupedResults.size} стратегий · Лучшая: ${best.title} ${best.bestResult.scorePercent}%)"
            } else {
                "Выберите охват стратегий и режим SNI, затем нажмите «▶ Запустить»"
            }
        )
    }
    var testerGroupedResults by remember { mutableStateOf(initialSavedTestCache.groupedResults) }
    var testerSniSummaries by remember { mutableStateOf(initialSavedTestCache.sniSummaries) }
    var testerSavedAtMs by remember { mutableLongStateOf(initialSavedTestCache.savedAtMs) }
    var testerExpandedKey by remember { mutableStateOf<String?>(null) }
    var testerSelectedSniByStrategy by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var testerJob by remember { mutableStateOf<Job?>(null) }
    val testerCancelFlag = remember { AtomicBoolean(false) }

    fun persistCurrentTestCache(
        groups: List<ByeDpiStrategyGroupResult>,
        snis: List<ByeDpiSniSummaryItem>
    ) {
        if (groups.isEmpty() && snis.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        testerSavedAtMs = nowMs
        scope.launch(Dispatchers.IO) {
            ByeDpiPrefs.saveLastTestResults(context, groups, snis, nowMs)
        }
    }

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
            title = "★ Текущая стратегия",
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
                    resolvedKey in favoritePresetKeys ||
                        normResolved in favoritePresetKeys ||
                        ByeDpiSettings.normalizeStrategyTemplate(normResolved) in favoritePresetKeys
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

    fun speedRankScore(st: ByeDpiSpeedTestResult?): Int = when {
        st == null -> 0
        st.ok && !st.youtubeStalled && st.effectiveMbps > 0.0 -> (st.effectiveMbps * 10.0).roundToInt().coerceAtLeast(1)
        st.youtubeStalled || st.cdnStalled -> -100
        else -> -50
    }

    fun buildAggregatedResults(
        entries: List<Pair<ByeDpiTestPlanItem, ByeDpiStrategyTestResult>>
    ): Pair<List<ByeDpiStrategyGroupResult>, List<ByeDpiSniSummaryItem>> {
        val runComparator = compareByDescending<ByeDpiStrategyTestResult> { it.scorePercent }
            .thenByDescending { it.successCount }
            .thenByDescending { speedRankScore(it.speedTest) }
            .thenBy { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs }

        val grouped = entries
            .groupBy { it.first.strategyKey }
            .values
            .map { bucket ->
                val firstItem = bucket.first().first
                val sortedRuns = bucket.map { it.second }.sortedWith(runComparator)
                ByeDpiStrategyGroupResult(
                    strategyKey = firstItem.strategyKey,
                    title = firstItem.title,
                    templateArgs = firstItem.rawArgs,
                    usesSni = firstItem.usesSni,
                    bestResult = sortedRuns.first(),
                    sniResults = sortedRuns
                )
            }
            .sortedWith(
                compareByDescending<ByeDpiStrategyGroupResult> { it.bestResult.scorePercent }
                    .thenByDescending { it.bestResult.successCount }
                    .thenByDescending { speedRankScore(it.bestResult.speedTest) }
                    .thenBy { if (it.bestResult.avgLatencyMs <= 0L) Long.MAX_VALUE else it.bestResult.avgLatencyMs }
            )

        val sniSummaries = entries
            .filter { it.first.usesSni && it.second.sni.isNotBlank() }
            .groupBy { it.second.sni.lowercase() }
            .map { (_, list) ->
                val displaySni = list.first().second.sni
                val scores = list.map { it.second.scorePercent }
                val latencies = list.map { it.second.avgLatencyMs }.filter { it > 0L }
                val speeds = list.mapNotNull { it.second.speedTest?.effectiveMbps?.takeIf { sp -> sp > 0.0 } }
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

        return grouped to sniSummaries
    }

    fun stopStrategyTester() {
        testerCancelFlag.set(true)
        testerJob?.cancel()
        testerJob = null
        testerSpeedPhase = false
        testerSpeedTestingKey = null
        if (testerRunning) {
            testerRunning = false
            if (testerGroupedResults.isNotEmpty() || testerSniSummaries.isNotEmpty()) {
                persistCurrentTestCache(testerGroupedResults, testerSniSummaries)
            }
            testerCurrentLabel = "Остановлено пользователем ($testerProgressDone/$testerProgressTotal)"
        }
    }

    fun runSingleStrategySpeedTest(group: ByeDpiStrategyGroupResult, targetRun: ByeDpiStrategyTestResult) {
        if (testerRunning || testerSpeedTestingKey != null) return
        val key = group.strategyKey
        val runSni = targetRun.sni.ifBlank { byeDpiSni }
        val sniNote = if (group.usesSni && targetRun.sni.isNotBlank()) " · SNI: ${targetRun.sni}" else ""
        testerCancelFlag.set(false)
        testerSpeedTestingKey = key
        testerCurrentLabel = "Замер скорости (YT + CDN): ${group.title}$sniNote..."

        testerJob = scope.launch {
            val speedRes = withContext(Dispatchers.IO) {
                ByeDpiTester.testStrategySpeed(
                    context = context,
                    rawArgs = targetRun.resolvedArgs,
                    sni = runSni,
                    cancelFlag = testerCancelFlag
                )
            }
            if (!testerCancelFlag.get()) {
                val runComp = compareByDescending<ByeDpiStrategyTestResult> { it.scorePercent }
                    .thenByDescending { it.successCount }
                    .thenByDescending { speedRankScore(it.speedTest) }
                    .thenBy { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs }

                val updatedGroups = testerGroupedResults.map { g ->
                    if (g.strategyKey != key) {
                        g
                    } else {
                        val updatedRuns = g.sniResults.map { r ->
                            if (r.sni.equals(targetRun.sni, ignoreCase = true) && r.resolvedArgs == targetRun.resolvedArgs) {
                                r.copy(speedTest = speedRes)
                            } else r
                        }.sortedWith(runComp)
                        g.copy(bestResult = updatedRuns.first(), sniResults = updatedRuns)
                    }
                }.sortedWith(
                    compareByDescending<ByeDpiStrategyGroupResult> { it.bestResult.scorePercent }
                        .thenByDescending { it.bestResult.successCount }
                        .thenByDescending { speedRankScore(it.bestResult.speedTest) }
                        .thenBy { if (it.bestResult.avgLatencyMs <= 0L) Long.MAX_VALUE else it.bestResult.avgLatencyMs }
                )
                testerGroupedResults = updatedGroups
                persistCurrentTestCache(updatedGroups, testerSniSummaries)
                testerCurrentLabel = "Скорость «${group.title}»$sniNote → ${speedRes.summaryLabel}"
            }
            testerSpeedTestingKey = null
        }
    }

    fun startConfiguredStrategyTest() {
        stopStrategyTester()
        val plan = buildTestPlan(testerScope, testerSniMode)
        if (plan.isEmpty()) {
            testerCurrentLabel = if (testerScope == ByeDpiTestScope.FAVORITES) {
                "Нет избранных стратегий — отметьте ★ в списке стратегий"
            } else {
                "Нет стратегий или SNI для проверки"
            }
            return
        }

        val scopeAtStart = testerScope
        val speedEnabledAtStart = testerSpeedTestEnabled
        val speedTopNAtStart = if (testerSpeedTestTopN <= 0) 0 else testerSpeedTestTopN.coerceIn(1, 100)

        testerCancelFlag.set(false)
        testerRunning = true
        testerSpeedPhase = false
        testerSpeedTestingKey = null
        testerProgressDone = 0
        testerProgressTotal = plan.size
        testerGroupedResults = emptyList()
        testerSniSummaries = emptyList()
        testerRequiredSites = emptySet()
        testerResultTab = if (scopeAtStart == ByeDpiTestScope.SNI_ONLY) 1 else 0
        testerSelectedSniByStrategy = emptyMap()
        testerExpandedKey = if (scopeAtStart == ByeDpiTestScope.CURRENT || scopeAtStart == ByeDpiTestScope.SNI_ONLY) {
            plan.firstOrNull()?.strategyKey
        } else null
        byeDpiTesterExpanded = true
        UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TESTER_EXPANDED, true)
        byeDpiTestResultsExpanded = true
        UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_BYEDPI_TEST_RESULTS_EXPANDED, true)
        val stagePrefix = if (speedEnabledAtStart) "Этап 1/2 · " else ""
        testerCurrentLabel = "${stagePrefix}Запуск проверки: ${plan.size} тестов в ${ByeDpiSettings.TEST_PARALLEL_WORKERS} потока..."

        testerJob = scope.launch {
            val targetSites = testSites.distinct().take(18).ifEmpty { ByeDpiSettings.DEFAULT_TEST_SITES }
            val resultLock = Any()
            val collected = mutableListOf<Pair<ByeDpiTestPlanItem, ByeDpiStrategyTestResult>>()

            withContext(Dispatchers.IO) {
                ByeDpiTester.runParallelPlan(
                    context = context,
                    plan = plan,
                    sites = targetSites,
                    cancelFlag = testerCancelFlag,
                    workerCount = ByeDpiSettings.TEST_PARALLEL_WORKERS
                ) { done, total, item, res ->
                    val snapshot = synchronized(resultLock) {
                        collected.add(item to res)
                        buildAggregatedResults(collected.toList())
                    }
                    val sniLabel = if (item.usesSni && res.sni.isNotBlank()) " · SNI: ${res.sni}" else ""
                    scope.launch(Dispatchers.Main) {
                        if (!testerCancelFlag.get()) {
                            testerProgressDone = done
                            testerProgressTotal = total
                            testerGroupedResults = snapshot.first
                            testerSniSummaries = snapshot.second
                            if (snapshot.second.isNotEmpty()) {
                                sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(context, snapshot.second)
                            }
                            testerCurrentLabel = "${stagePrefix}[$done/$total] ${item.title}$sniLabel → ${res.scorePercent}% (${res.avgLatencyMs} мс)"
                        }
                    }
                }
            }

            if (!testerCancelFlag.get()) {
                val stage1Snapshot = synchronized(resultLock) {
                    buildAggregatedResults(collected.toList())
                }
                testerGroupedResults = stage1Snapshot.first
                testerSniSummaries = stage1Snapshot.second
                if (stage1Snapshot.second.isNotEmpty()) {
                    sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(context, stage1Snapshot.second)
                }

                // Финальный последовательный этап (1 поток): тест скорости YouTube + CDN
                if (speedEnabledAtStart && !testerCancelFlag.get()) {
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
                        testerSpeedPhase = true
                        testerProgressDone = 0
                        testerProgressTotal = speedTargets.size
                        val speedScopeTag = when {
                            isSingleStrategySniSweep && speedTopNAtStart <= 0 -> "Скорость всех SNI"
                            isSingleStrategySniSweep -> "Скорость Топ-${speedTargets.size} SNI"
                            speedTopNAtStart <= 0 -> "Скорость всех"
                            else -> "Скорость Топ-${speedTargets.size}"
                        }

                        for ((idx, targetPair) in speedTargets.withIndex()) {
                            if (testerCancelFlag.get()) break
                            val (grp, targetRun) = targetPair
                            val runSni = targetRun.sni.ifBlank { byeDpiSni }
                            val sniTag = if (grp.usesSni && targetRun.sni.isNotBlank()) " · SNI: ${targetRun.sni}" else ""
                            testerSpeedTestingKey = grp.strategyKey
                            testerCurrentLabel = "Этап 2/2 · $speedScopeTag [${idx + 1}/${speedTargets.size}]: ${grp.title}$sniTag..."

                            val speedRes = withContext(Dispatchers.IO) {
                                ByeDpiTester.testStrategySpeed(
                                    context = context,
                                    rawArgs = targetRun.resolvedArgs,
                                    sni = runSni,
                                    cancelFlag = testerCancelFlag
                                )
                            }
                            if (testerCancelFlag.get()) break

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
                                buildAggregatedResults(collected.toList())
                            }
                            testerGroupedResults = updatedSnapshot.first
                            testerSniSummaries = updatedSnapshot.second
                            if (updatedSnapshot.second.isNotEmpty()) {
                                sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(context, updatedSnapshot.second)
                            }
                            testerProgressDone = idx + 1
                            testerCurrentLabel = "Этап 2/2 [${idx + 1}/${speedTargets.size}] ${grp.title}$sniTag → ${speedRes.summaryLabel}"
                        }
                        testerSpeedTestingKey = null
                        testerSpeedPhase = false
                    }
                }

                if (!testerCancelFlag.get()) {
                    val finalSnapshot = synchronized(resultLock) {
                        buildAggregatedResults(collected.toList())
                    }
                    testerGroupedResults = finalSnapshot.first
                    testerSniSummaries = finalSnapshot.second
                    if (finalSnapshot.second.isNotEmpty()) {
                        sniTestStatsMap = ByeDpiPrefs.saveSniTestStats(context, finalSnapshot.second)
                    }
                    persistCurrentTestCache(finalSnapshot.first, finalSnapshot.second)
                    testerProgressDone = testerProgressTotal.coerceAtLeast(1)
                    testerRunning = false
                    val bestGroup = finalSnapshot.first.firstOrNull()
                    val bestSni = finalSnapshot.second.firstOrNull()
                    testerCurrentLabel = when {
                        scopeAtStart == ByeDpiTestScope.SNI_ONLY && bestSni != null ->
                            "Тест SNI завершён (${finalSnapshot.second.size} SNI) · Лучший: ${bestSni.sni} (${bestSni.avgScorePercent}% · ${bestSni.avgLatencyMs} мс)"
                        bestGroup != null -> {
                            val best = bestGroup.bestResult
                            val bestSniNote = if (bestGroup.usesSni && best.sni.isNotBlank()) " · SNI: ${best.sni}" else ""
                            val bestSpeedNote = best.speedTest?.let { " · ${it.summaryLabel}" } ?: ""
                            "Готово (${collected.size}/${plan.size}) · Лучшая: ${bestGroup.title} (${best.scorePercent}% · ${best.avgLatencyMs} мс$bestSpeedNote$bestSniNote)"
                        }
                        else -> "Проверка завершена без результатов"
                    }
                }
            }
        }
    }

    // Список стандартных прокси из YAML (исключая ByeDPI и прокси, управляемые через PWDTT-профили)
    val pwdttNamesLower = remember(pwdttProfiles) {
        pwdttProfiles.map { it.proxyName.lowercase() }.toSet()
    }
    val nonPwdttYamlProxies = remember(yamlProxies, pwdttNamesLower) {
        yamlProxies.filterNot { entry ->
            entry.name.equals("ByeDPI", ignoreCase = true) ||
                entry.name.equals(TgWsSettings.PROXY_NAME, ignoreCase = true) ||
                entry.name.lowercase() in pwdttNamesLower ||
                (entry.name.equals("PWDTT", ignoreCase = true) && pwdttProfiles.isEmpty() && entry.serverSummary == "127.0.0.1:10808")
        }
    }

    var tgWsSettings by remember { mutableStateOf(TgWsPrefs.load(context)) }
    var tgWsExpanded by remember { mutableStateOf(false) }
    var tgWsCheckingUpdate by remember { mutableStateOf(false) }
    var tgWsUpdateCheck by remember { mutableStateOf<TgWsReleaseCheck?>(null) }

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
            onToggleProxyEnabled(TgWsSettings.PROXY_NAME, next.enabled)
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

    fun pingSingleProxy(proxyName: String) {
        if (!CoreState.state.value.running) {
            unifiedProxyHint = "Запустите VPN, чтобы замерить пинг через mihomo"
            return
        }
        if (proxyName in pingingProxies) return
        scope.launch {
            pingingProxies = pingingProxies + proxyName
            val ms = withContext(Dispatchers.IO) { CoreBridge.testProxyDelay(proxyName) }
            proxyDelays = proxyDelays + (proxyName to ms)
            pingingProxies = pingingProxies - proxyName
        }
    }

    fun pingAllActiveProxies() {
        if (!CoreState.state.value.running) {
            unifiedProxyHint = "Запустите VPN, чтобы замерить пинг всех прокси"
            return
        }
        if (pingingAll) return
        val targets = buildList {
            if (byeDpiEnabled) add("ByeDPI")
            if (tgWsSettings.enabled) add(TgWsSettings.PROXY_NAME)
            pwdttProfiles.filter { it.enabled }.forEach { add(it.proxyName) }
            nonPwdttYamlProxies.filter { it.enabled }.forEach { add(it.name) }
        }.distinct()
        if (targets.isEmpty()) {
            unifiedProxyHint = "Нет включённых прокси для замера"
            return
        }
        scope.launch {
            pingingAll = true
            pingingProxies = pingingProxies + targets
            unifiedProxyHint = "Замер пинга (${targets.size} узлов)..."
            val results = withContext(Dispatchers.IO) {
                coroutineScope {
                    targets.chunked(4).flatMap { batch ->
                        batch.map { name ->
                            async { name to CoreBridge.testProxyDelay(name) }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Компактная плашка активного профиля, устройства, сети и индикатора обновления
        ActiveProfileTopBar(
            palette = palette,
            collection = profileCollection,
            syncConfig = syncConfig,
            activeNetworkLabel = state.activeNetworkLabel,
            updateInfo = updateInfo,
            onSelectProfile = onSelectProfile,
            onOpenSettingsProfiles = onOpenSettingsProfiles,
            onOpenSettingsUpdate = onOpenSettingsUpdate
        )

        // Быстрая кнопка обновления на Главной (появляется только при наличии новой версии; полный блок остаётся в Настройках)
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

        // Карточка VPN-статуса, перезапуска и режима маршрутизации (Rules / Global / Direct)
        val activeGlobalGroup = state.globalProxyGroup.takeIf { chosen ->
            chosen.isNotBlank() && proxyGroupEntries.any { it.enabled && it.name == chosen }
        } ?: proxyGroupEntries.firstOrNull { it.enabled }?.name.orEmpty()

        DashboardVpnRoutingCard(
            state = state,
            palette = palette,
            activeGlobalGroup = activeGlobalGroup,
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
            onSelectRoutingMode = onSelectRoutingMode,
            onSelectGlobalProxyGroup = onSelectGlobalProxyGroup,
            onSetGlobalProxyChain = onSetGlobalProxyChain,
            onToggleGlobalSelectedAppsOnly = onToggleGlobalSelectedAppsOnly,
            onRequestToggleProxyGroup = { gName, checked -> requestToggleProxyGroup(gName, checked) },
            onMutateRulesYaml = onMutateRulesYaml
        )

        // Живое переключение узлов в select-группах на лету (только при активном VPN)
        if (state.running && liveProxies.groups.isNotEmpty()) {
            LiveProxyGroupsCard(
                palette = palette,
                groups = liveProxies.groups,
                delays = proxyDelays,
                expanded = liveGroupsExpanded,
                onToggleExpanded = onToggleLiveGroupsExpanded,
                onSelectNode = { grpName, nodeName ->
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
                onRefreshGroups = { refreshLiveProxies() }
            )
        }

        // ЕДИНЫЙ ПОЛНОСТЬЮ СВОРАЧИВАЕМЫЙ БЛОК: «Прокси и подключения» (Группы прокси + ByeDPI + TG-WS + PWDTT + отдельные прокси)
        val totalProxyItems = 2 + pwdttProfiles.size + nonPwdttYamlProxies.size
        val enabledProxyItems = (if (byeDpiEnabled) 1 else 0) + (if (tgWsSettings.enabled) 1 else 0) + pwdttProfiles.count { it.enabled } + nonPwdttYamlProxies.count { it.enabled }
        val liveGroupsByName = remember(liveProxies.groups) {
            liveProxies.groups.associateBy { it.name }
        }
        val activeProxyGroupPreview = remember(detailedProxyGroups, liveGroupsByName) {
            detailedProxyGroups.filter { it.enabled }.map { grp ->
                val nowNode = liveGroupsByName[grp.name]?.now?.takeIf { it.isNotBlank() }
                if (nowNode != null) "${grp.name}→$nowNode" else grp.name
            }
        }
        val activeConnectionsPreview = remember(byeDpiEnabled, byeDpiSni, tgWsSettings, pwdttProfiles, nonPwdttYamlProxies) {
            buildList {
                if (byeDpiEnabled) add("ByeDPI ($byeDpiSni)")
                if (tgWsSettings.enabled) add("TG-WS (:${tgWsSettings.port})")
                pwdttProfiles.filter { it.enabled }.forEach { add(it.proxyName) }
                nonPwdttYamlProxies.filter { it.enabled }.forEach { add("${it.name} (${it.type})") }
            }
        }
        val allStrategyCountForInline = remember(byeDpiArgs, customPresets, syncedPresets) {
            buildStrategyCandidates(ByeDpiTestScope.ALL).size
        }
        val favoriteStrategyCountForInline = remember(byeDpiArgs, byeDpiSni, customPresets, syncedPresets, favoritePresetKeys) {
            buildStrategyCandidates(ByeDpiTestScope.FAVORITES).size
        }
        val enabledSniCountForInline = remember(sniList, disabledSniSet) {
            sniList.count { it.lowercase() !in disabledSniSet }
        }
        val plannedRunsCountForInline = remember(testerScope, testerSniMode, byeDpiArgs, byeDpiSni, customPresets, syncedPresets, sniList, disabledSniSet, favoritePresetKeys) {
            buildTestPlan(testerScope, testerSniMode).size
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        val next = !proxiesSectionCollapsed
                        proxiesSectionCollapsed = next
                        UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_SECTION_COLLAPSED, next)
                    }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Прокси и подключения",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Активно: $enabledProxyItems/$totalProxyItems · Групп: ${activeProxyGroupPreview.size}/${detailedProxyGroups.size}",
                        fontSize = 11.sp,
                        color = if (enabledProxyItems > 0) palette.primary else palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (proxiesSectionCollapsed) {
                        Text(
                            text = if (activeConnectionsPreview.isEmpty()) {
                                "Подключения: нет активных"
                            } else {
                                "Подключения: ${activeConnectionsPreview.joinToString(" · ")}"
                            },
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (activeProxyGroupPreview.isEmpty()) {
                                "Группы: нет активных"
                            } else {
                                "Группы: ${activeProxyGroupPreview.joinToString(", ")}"
                            },
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!proxiesSectionCollapsed) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (pingingAll) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (pingingAll) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable(enabled = !pingingAll) { pingAllActiveProxies() }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (pingingAll) "…" else "⚡ Пинг",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.running) palette.primary else palette.textMuted
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (proxiesBlockExpanded) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (proxiesBlockExpanded) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    val next = !proxiesBlockExpanded
                                    proxiesBlockExpanded = next
                                    UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_BLOCK_EXPANDED, next)
                                }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (proxiesBlockExpanded) "Скрыть ▴" else "+ Доб.",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (proxiesBlockExpanded) palette.primary else palette.textPrimary
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (proxiesSectionCollapsed) palette.primarySoftBg else palette.editorBg)
                            .border(1.dp, if (proxiesSectionCollapsed) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                val next = !proxiesSectionCollapsed
                                proxiesSectionCollapsed = next
                                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_SECTION_COLLAPSED, next)
                            }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (proxiesSectionCollapsed) "Развернуть ▾" else "Свернуть ▴",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (proxiesSectionCollapsed) palette.primary else palette.textSecondary
                        )
                    }
                }
            }

            if (!proxiesSectionCollapsed) {
            // Панель добавления (ссылка + вручную + менеджер групп)
            if (proxiesBlockExpanded) {
                HorizontalDivider(color = palette.divider)
                OutlinedTextField(
                    value = unifiedLinkInput,
                    onValueChange = { unifiedLinkInput = it },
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
                        onClick = {
                            val clip = readClipboardText()
                            if (clip.isNotEmpty()) {
                                unifiedLinkInput = clip
                                unifiedProxyHint = ""
                            } else {
                                unifiedProxyHint = "Буфер обмена пуст"
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text("Из буфера", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                    }
                    Button(
                        enabled = unifiedLinkInput.isNotBlank(),
                        onClick = { handleUnifiedLinkSubmit(unifiedLinkInput) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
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
                        onClick = {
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
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text("+ Прокси вручную", fontSize = 11.sp, color = palette.primary, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showGroupsManagerModal = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text("Группы (${detailedProxyGroups.size})", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                    }
                }
            }

            // Встроенные подключения (ByeDPI + TG-WS + PWDTT) + сворачиваемые Группы прокси и Отдельные прокси
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // 0. Сворачиваемый блок «Группы прокси (proxy-groups)» прямо внутри «Прокси и подключения» (идентично ПК)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !proxiesGroupsExpanded
                                proxiesGroupsExpanded = next
                                UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_GROUPS_EXPANDED, next)
                            },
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
                            if (!proxiesGroupsExpanded) {
                                Text(
                                    text = if (activeProxyGroupPreview.isEmpty()) {
                                        "Нет активных групп — раскройте для настройки"
                                    } else {
                                        activeProxyGroupPreview.joinToString(" · ")
                                    },
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textSecondary,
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
                                    .clickable { openNewGroupEditorForProxy("") }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("+ Группа", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                            }
                            Text(
                                text = if (proxiesGroupsExpanded) "Свернуть ▴" else "Развернуть ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                    }

                    if (proxiesGroupsExpanded) {
                        HorizontalDivider(color = palette.divider)
                        if (detailedProxyGroups.isEmpty()) {
                            Text(
                                text = "Группы (proxy-groups) не найдены в конфиге.",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        } else {
                            detailedProxyGroups.forEach { grp ->
                                val liveGrp = liveGroupsByName[grp.name]
                                val grpRulesCount = remember(rulesYaml, grp.name) {
                                    ProxyLinkParser.extractRulesForConnection(rulesYaml, grp.name, emptyList()).size
                                }
                                val isRulesExpanded = expandedRulesGroupName == grp.name
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(7.dp))
                                        .border(
                                            1.dp,
                                            if (isRulesExpanded) palette.primary.copy(alpha = 0.7f) else palette.border.copy(alpha = 0.7f),
                                            RoundedCornerShape(7.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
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
                                                    color = if (grp.enabled) palette.textPrimary else palette.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = grp.type.ifBlank { "select" },
                                                    fontSize = 9.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = palette.primary,
                                                    modifier = Modifier
                                                        .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                            Text(
                                                text = buildString {
                                                    if (liveGrp != null && liveGrp.now.isNotBlank()) {
                                                        append("Сейчас: ${liveGrp.now} · ")
                                                    }
                                                    append("Узлы (${grp.members.size}): ${grp.members.take(4).joinToString(", ")}")
                                                    if (grp.members.size > 4) append("…")
                                                },
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = if (liveGrp != null && liveGrp.now.isNotBlank()) palette.success else palette.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (isRulesExpanded) palette.primary else palette.editorBg)
                                                .border(1.dp, if (isRulesExpanded) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                                .clickable {
                                                    expandedRulesGroupName = if (isRulesExpanded) null else grp.name
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "Правила ($grpRulesCount)",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isRulesExpanded) palette.primaryContent else palette.textPrimary
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                .clickable { openGroupEditorFor(grp) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("✎", fontSize = 11.sp, color = palette.textPrimary)
                                        }
                                        Switch(
                                            checked = grp.enabled,
                                            onCheckedChange = { checked -> requestToggleProxyGroup(grp.name, checked) }
                                        )
                                    }

                                    // Живое переключение узла внутри группы (при запущенном VPN)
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
                                                val dMs = proxyDelays[node]
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(5.dp))
                                                        .background(if (isActiveNode) palette.primary else palette.editorBg)
                                                        .border(
                                                            1.dp,
                                                            if (isActiveNode) palette.primary else palette.border,
                                                            RoundedCornerShape(5.dp)
                                                        )
                                                        .clickable(enabled = !isActiveNode) {
                                                            scope.launch {
                                                                val err = withContext(Dispatchers.IO) { CoreBridge.selectProxy(grp.name, node) }
                                                                if (err.isBlank()) {
                                                                    CoreState.appendLog("INFO", "Proxy", "Группа ${grp.name} → $node (без перезапуска)")
                                                                    refreshLiveProxies()
                                                                } else {
                                                                    unifiedProxyHint = "Ошибка выбора ${grp.name}: $err"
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
                                                        fontWeight = if (isActiveNode) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isActiveNode) palette.primaryContent else palette.textPrimary,
                                                        maxLines = 1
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

                // 1. Встроенный ByeDPI (ciadpi :10809) — все списки стратегий, SNI, целевых сайтов и результатов тестов встроены без внутренних скроллов
                DashboardByeDpiConnectionCard(
                    state = state,
                    palette = palette,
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
                    favoritePresetKeys = favoritePresetKeys,
                    sniList = sniList,
                    favoriteSniSet = favoriteSniSet,
                    disabledSniSet = disabledSniSet,
                    sniTestStatsMap = sniTestStatsMap,
                    newSniInput = newSniInput,
                    testSites = testSites,
                    newTestSiteInput = newTestSiteInput,
                    allStrategyCount = allStrategyCountForInline,
                    favoriteStrategyCount = favoriteStrategyCountForInline,
                    enabledSniCount = enabledSniCountForInline,
                    plannedRunsCount = plannedRunsCountForInline,
                    testerRunning = testerRunning,
                    testerSpeedPhase = testerSpeedPhase,
                    testerSpeedTestingKey = testerSpeedTestingKey,
                    testerScope = testerScope,
                    testerSniMode = testerSniMode,
                    testerSpeedTestEnabled = testerSpeedTestEnabled,
                    testerSpeedTestTopN = testerSpeedTestTopN,
                    testerResultTab = testerResultTab,
                    testerResultSort = testerResultSort,
                    testerRequiredSites = testerRequiredSites,
                    testerProgressDone = testerProgressDone,
                    testerProgressTotal = testerProgressTotal,
                    testerCurrentLabel = testerCurrentLabel,
                    testerGroupedResults = testerGroupedResults,
                    testerSniSummaries = testerSniSummaries,
                    testerSavedAtMs = testerSavedAtMs,
                    testerExpandedKey = testerExpandedKey,
                    testerSelectedSniByStrategy = testerSelectedSniByStrategy,
                    syncingGithub = syncingGithub,
                    byeDpiDelayMs = proxyDelays["ByeDPI"],
                    isPingingByeDpi = "ByeDPI" in pingingProxies,
                    detailedProxyGroups = detailedProxyGroups,
                    rulesYaml = rulesYaml,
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
                    onToggleFavoritePreset = { resolvedArgs ->
                        favoritePresetKeys = ByeDpiPrefs.toggleFavoritePreset(context, resolvedArgs)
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
                    onToggleFavoriteSni = { domain ->
                        favoriteSniSet = ByeDpiPrefs.toggleFavoriteSni(context, domain)
                    },
                    onDeleteCustomSni = { domain, wasSelected ->
                        sniList = ByeDpiPrefs.removeSni(context, domain)
                        favoriteSniSet = ByeDpiPrefs.loadFavoriteSniSet(context)
                        disabledSniSet = ByeDpiPrefs.loadDisabledSniSet(context)
                        if (wasSelected) {
                            byeDpiSni = sniList.firstOrNull() ?: ByeDpiSettings.DEFAULT_FAKE_SNI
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
                    onChangeScope = { testerScope = it },
                    onChangeSniMode = { testerSniMode = it },
                    onToggleSpeedTestEnabled = { enabled ->
                        testerSpeedTestEnabled = enabled
                        ByeDpiPrefs.saveSpeedTestEnabled(context, enabled)
                    },
                    onChangeSpeedTestTopN = { topN ->
                        testerSpeedTestTopN = topN
                        ByeDpiPrefs.saveSpeedTestTopN(context, topN)
                    },
                    onChangeResultTab = { testerResultTab = it },
                    onChangeResultSort = { testerResultSort = it },
                    onToggleRequiredSite = { domain ->
                        testerRequiredSites = if (domain in testerRequiredSites) testerRequiredSites - domain else testerRequiredSites + domain
                    },
                    onClearRequiredSites = { testerRequiredSites = emptySet() },
                    onToggleExpandedResultKey = { key ->
                        testerExpandedKey = if (testerExpandedKey == key) null else key
                    },
                    onSelectSniForStrategy = { strategyKey, sni ->
                        testerSelectedSniByStrategy = testerSelectedSniByStrategy + (strategyKey to sni)
                    },
                    onRunSingleSpeedTest = { grp, run ->
                        runSingleStrategySpeedTest(grp, run)
                    },
                    onStartTest = { startConfiguredStrategyTest() },
                    onStopTest = { stopStrategyTester() },
                    onClearTestResults = {
                        testerGroupedResults = emptyList()
                        testerSniSummaries = emptyList()
                        testerSavedAtMs = 0L
                        testerRequiredSites = emptySet()
                        testerCurrentLabel = "Результаты очищены"
                        ByeDpiPrefs.clearLastTestResults(context)
                    },
                    onApplyStrategyRun = { groupTitle, resolvedArgs, targetSni, message ->
                        if (testerRunning || testerSpeedTestingKey != null) stopStrategyTester()
                        recentPresets = ByeDpiPrefs.recordRecentPreset(context, groupTitle, resolvedArgs)
                        applyByeDpiSettings(true, resolvedArgs, targetSni, message)
                    },
                    onPingByeDpi = { pingSingleProxy("ByeDPI") },
                    onOpenSavePresetDialog = {
                        newPresetTitle = ""
                        showSavePresetDialog = true
                    },
                    onTriggerGithubSync = { triggerGithubSync() },
                    onToggleGroup = { gName, en -> requestToggleProxyGroup(gName, en) },
                    onEditGroup = { grp -> openGroupEditorFor(grp) },
                    onCreateGroupForByeDpi = { openNewGroupEditorForProxy("ByeDPI") },
                    onMutateRulesYaml = onMutateRulesYaml
                )

                // 1б. Встроенный TG-WS-Proxy (Telegram MTProto over WSS, база v1.12.0)
                DashboardTgWsRow(
                    settings = tgWsSettings,
                    coreState = state,
                    palette = palette,
                    expanded = tgWsExpanded,
                    delayMs = proxyDelays[TgWsSettings.PROXY_NAME],
                    isTestingDelay = TgWsSettings.PROXY_NAME in pingingProxies,
                    checkingUpdate = tgWsCheckingUpdate,
                    updateCheck = tgWsUpdateCheck,
                    detailedProxyGroups = detailedProxyGroups,
                    rulesYaml = rulesYaml,
                    onToggleExpanded = { tgWsExpanded = !tgWsExpanded },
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

                // 2. Профили PWDTT (VK TURN)
                pwdttProfiles.forEach { profile ->
                    DashboardPwdttProfileRow(
                        profile = profile,
                        palette = palette,
                        proxiesBlockExpanded = proxiesBlockExpanded,
                        delayMs = proxyDelays[profile.proxyName],
                        isTestingDelay = profile.proxyName in pingingProxies,
                        onPing = { pingSingleProxy(profile.proxyName) },
                        onEdit = {
                            editingPwdttProfile = profile
                            editPwdttHashes = profile.hashes.joinToString(", ")
                            editPwdttObfs = profile.obfsMode
                            editPwdttTurnTcp = profile.turnTcp
                            editPwdttWorkers = profile.workers.toString()
                        },
                        onDelete = {
                            val updated = pwdttProfiles.filterNot { it.id == profile.id }
                            pwdttProfiles = updated
                            PwdttPrefs.saveProfiles(context, updated)
                            notifyServiceRestartPwdtt()
                            onDeleteProxyAndGroup(
                                profile.proxyName,
                                profile.groupName,
                                "Удалён PWDTT: ${profile.proxyName}"
                            )
                            unifiedProxyHint = "Профиль ${profile.proxyName} удалён"
                        },
                        onToggleEnabled = { checked ->
                            val updated = pwdttProfiles.map {
                                if (it.id == profile.id) it.copy(enabled = checked) else it
                            }
                            pwdttProfiles = updated
                            PwdttPrefs.saveProfiles(context, updated)
                            notifyServiceRestartPwdtt()
                            onToggleProxyEnabled(profile.proxyName, checked)
                            unifiedProxyHint = if (checked) {
                                "PWDTT ${profile.proxyName} включён (прокси и группа раскомментированы)"
                            } else {
                                "PWDTT ${profile.proxyName} отключён (прокси и группа закомментированы)"
                            }
                        }
                    )
                }

                // 3. Сворачиваемый блок «Отдельные прокси из конфига (proxies)»
                if (nonPwdttYamlProxies.isNotEmpty()) {
                    val activeStandalone = remember(nonPwdttYamlProxies) {
                        nonPwdttYamlProxies.filter { it.enabled }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = !proxiesStandaloneExpanded
                                    proxiesStandaloneExpanded = next
                                    UiPersistPrefs.setBool(context, UiPersistPrefs.KEY_PROXIES_STANDALONE_EXPANDED, next)
                                },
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
                                if (!proxiesStandaloneExpanded) {
                                    Text(
                                        text = if (activeStandalone.isEmpty()) {
                                            "Нет активных отдельных прокси"
                                        } else {
                                            activeStandalone.joinToString(" · ") { "${it.name} (${it.type})" }
                                        },
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = if (proxiesStandaloneExpanded) "Свернуть ▴" else "Развернуть ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                        if (proxiesStandaloneExpanded) {
                            HorizontalDivider(color = palette.divider)
                            nonPwdttYamlProxies.forEach { entry ->
                                DashboardYamlProxyRow(
                                    entry = entry,
                                    palette = palette,
                                    proxiesBlockExpanded = proxiesBlockExpanded,
                                    delayMs = proxyDelays[entry.name],
                                    isTestingDelay = entry.name in pingingProxies,
                                    onPing = { pingSingleProxy(entry.name) },
                                    onEdit = {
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
                                    onDelete = {
                                        onDeleteProxyAndGroup(
                                            entry.name,
                                            "Proxy-${entry.name}",
                                            "Удалён прокси: ${entry.name}"
                                        )
                                        unifiedProxyHint = "Прокси ${entry.name} удалён из конфига"
                                    },
                                    onToggleEnabled = { checked ->
                                        onToggleProxyEnabled(entry.name, checked)
                                        unifiedProxyHint = if (checked) {
                                            "Прокси ${entry.name} и его группа раскомментированы в конфиге"
                                        } else {
                                            "Прокси ${entry.name} и его группа закомментированы в конфиге"
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (unifiedProxyHint.isNotEmpty()) {
                Text(unifiedProxyHint, fontSize = 11.sp, color = palette.primarySoftText)
            }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }

    if (showByeDpiPresets) {
        DashboardByeDpiPresetsModal(
            palette = palette,
            byeDpiArgs = byeDpiArgs,
            byeDpiSni = byeDpiSni,
            customPresets = customPresets,
            syncedPresets = syncedPresets,
            recentPresets = recentPresets,
            favoritePresetKeys = favoritePresetKeys,
            syncingGithub = syncingGithub,
            onDismiss = { showByeDpiPresets = false },
            onTriggerGithubSync = { triggerGithubSync() },
            onSelectPreset = { preset ->
                val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                recentPresets = ByeDpiPrefs.recordRecentPreset(context, preset.title, resolved)
                showByeDpiPresets = false
                applyByeDpiSettings(true, resolved, byeDpiSni, "Пресет «${preset.title}»")
            },
            onToggleFavoritePreset = { resolvedArgs ->
                favoritePresetKeys = ByeDpiPrefs.toggleFavoritePreset(context, resolvedArgs)
            },
            onDeleteCustomPreset = { title ->
                customPresets = ByeDpiPrefs.deleteCustomPreset(context, title)
            }
        )
    }

    if (showSniModal) {
        DashboardSniModal(
            palette = palette,
            byeDpiEnabled = byeDpiEnabled,
            byeDpiArgs = byeDpiArgs,
            byeDpiSni = byeDpiSni,
            sniList = sniList,
            favoriteSniSet = favoriteSniSet,
            disabledSniSet = disabledSniSet,
            sniTestStatsMap = sniTestStatsMap,
            newSniInput = newSniInput,
            onNewSniInputChange = { newSniInput = it },
            onDismiss = { showSniModal = false },
            onResetDefaultSniList = {
                sniList = ByeDpiPrefs.resetDefaultSniList(context)
            },
            onInjectDashN = {
                val withDashN = ByeDpiSettings.applySniToArgs(byeDpiArgs, byeDpiSni, injectIfMissing = true)
                showSniModal = false
                applyByeDpiSettings(byeDpiEnabled, withDashN, byeDpiSni, "Вставлен -n $byeDpiSni")
            },
            onAddCustomSni = { candidate ->
                sniList = ByeDpiPrefs.addCustomSni(context, candidate)
                disabledSniSet = ByeDpiPrefs.loadDisabledSniSet(context)
                val cleanAdded = candidate.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":").trim().lowercase()
                newSniInput = ""
                if (cleanAdded.isNotEmpty()) {
                    applyByeDpiSettings(byeDpiEnabled, byeDpiArgs, cleanAdded, "SNI: $cleanAdded")
                }
            },
            onSelectSni = { domain ->
                showSniModal = false
                applyByeDpiSettings(byeDpiEnabled, byeDpiArgs, domain, "Выбран SNI: $domain")
            },
            onToggleSniEnabled = { domain ->
                disabledSniSet = ByeDpiPrefs.toggleSniEnabled(context, domain)
            },
            onToggleFavoriteSni = { domain ->
                favoriteSniSet = ByeDpiPrefs.toggleFavoriteSni(context, domain)
            },
            onDeleteCustomSni = { domain, wasSelected ->
                sniList = ByeDpiPrefs.removeSni(context, domain)
                favoriteSniSet = ByeDpiPrefs.loadFavoriteSniSet(context)
                disabledSniSet = ByeDpiPrefs.loadDisabledSniSet(context)
                if (wasSelected) {
                    byeDpiSni = sniList.firstOrNull() ?: ByeDpiSettings.DEFAULT_FAKE_SNI
                }
            },
            onOpenStrategyTester = {
                showSniModal = false
                showStrategyTesterModal = true
            }
        )
    }

    if (showStrategyTesterModal) {
        val allStrategyCount = remember(byeDpiArgs, customPresets, syncedPresets) {
            buildStrategyCandidates(ByeDpiTestScope.ALL).size
        }
        val enabledSniCount = remember(sniList, disabledSniSet) {
            sniList.count { it.lowercase() !in disabledSniSet }
        }
        val plannedRunsCount = remember(testerScope, testerSniMode, byeDpiArgs, byeDpiSni, customPresets, syncedPresets, sniList, disabledSniSet) {
            buildTestPlan(testerScope, testerSniMode).size
        }
        val testSitesCount = remember(showStrategyTesterModal, syncedPresets) {
            ByeDpiPrefs.loadTestSites(context).distinct().take(18).size
        }
        DashboardStrategyTesterModal(
            palette = palette,
            byeDpiArgs = byeDpiArgs,
            byeDpiSni = byeDpiSni,
            sniListSize = sniList.size,
            enabledSniCount = enabledSniCount,
            allStrategyCount = allStrategyCount,
            plannedRunsCount = plannedRunsCount,
            testSitesCount = testSitesCount,
            disabledSniSet = disabledSniSet,
            testerRunning = testerRunning,
            testerSpeedPhase = testerSpeedPhase,
            testerSpeedTestingKey = testerSpeedTestingKey,
            testerScope = testerScope,
            testerSniMode = testerSniMode,
            testerSpeedTestEnabled = testerSpeedTestEnabled,
            testerSpeedTestTopN = testerSpeedTestTopN,
            testerResultTab = testerResultTab,
            testerProgressDone = testerProgressDone,
            testerProgressTotal = testerProgressTotal,
            testerCurrentLabel = testerCurrentLabel,
            testerGroupedResults = testerGroupedResults,
            testerSniSummaries = testerSniSummaries,
            testerExpandedKey = testerExpandedKey,
            testerSelectedSniByStrategy = testerSelectedSniByStrategy,
            onChangeScope = { testerScope = it },
            onChangeSniMode = { testerSniMode = it },
            onToggleSpeedTestEnabled = { enabled ->
                testerSpeedTestEnabled = enabled
                ByeDpiPrefs.saveSpeedTestEnabled(context, enabled)
            },
            onChangeSpeedTestTopN = { topN ->
                testerSpeedTestTopN = topN
                ByeDpiPrefs.saveSpeedTestTopN(context, topN)
            },
            onChangeResultTab = { testerResultTab = it },
            onToggleExpandedKey = { key ->
                testerExpandedKey = if (testerExpandedKey == key) null else key
            },
            onSelectSniForStrategy = { strategyKey, sni ->
                testerSelectedSniByStrategy = testerSelectedSniByStrategy + (strategyKey to sni)
            },
            onToggleSniEnabled = { domain ->
                disabledSniSet = ByeDpiPrefs.toggleSniEnabled(context, domain)
            },
            onRunSingleSpeedTest = { grp, run ->
                runSingleStrategySpeedTest(grp, run)
            },
            onStartTest = { startConfiguredStrategyTest() },
            onStopTest = { stopStrategyTester() },
            onOpenSniList = { showSniModal = true },
            onDismiss = {
                if (testerRunning || testerSpeedTestingKey != null) stopStrategyTester()
                showStrategyTesterModal = false
            },
            onApplyStrategyRun = { groupTitle, resolvedArgs, targetSni, message ->
                if (testerRunning || testerSpeedTestingKey != null) stopStrategyTester()
                recentPresets = ByeDpiPrefs.recordRecentPreset(context, groupTitle, resolvedArgs)
                showStrategyTesterModal = false
                applyByeDpiSettings(
                    enabled = true,
                    args = resolvedArgs,
                    sni = targetSni,
                    message = message
                )
            }
        )
    }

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
        DashboardEditPwdttModal(
            palette = palette,
            editingProfile = editingProfile,
            editPwdttHashes = editPwdttHashes,
            editPwdttObfs = editPwdttObfs,
            editPwdttTurnTcp = editPwdttTurnTcp,
            editPwdttWorkers = editPwdttWorkers,
            detailedProxyGroups = detailedProxyGroups,
            rulesYaml = rulesYaml,
            onHashesChange = { editPwdttHashes = it },
            onObfsChange = { editPwdttObfs = it },
            onTurnTcpChange = { editPwdttTurnTcp = it },
            onWorkersChange = { editPwdttWorkers = it },
            onToggleGroup = { gName, en -> requestToggleProxyGroup(gName, en) },
            onEditGroup = { grp -> openGroupEditorFor(grp) },
            onCreateGroup = { openNewGroupEditorForProxy(editingProfile.proxyName) },
            onMutateRulesYaml = onMutateRulesYaml,
            onDismiss = { editingPwdttProfile = null },
            onSave = { nextHashes, workersNum ->
                val updated = pwdttProfiles.map { p ->
                    if (p.id == editingProfile.id) {
                        p.copy(
                            hashes = nextHashes,
                            obfsMode = editPwdttObfs,
                            turnTcp = editPwdttTurnTcp,
                            workers = workersNum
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
            onNameChange = { groupEditorName = it },
            onTypeChange = { groupEditorType = it },
            onMembersChange = { groupEditorSelectedMembers = it },
            onYamlChange = { groupEditorYaml = it },
            onEnabledChange = { groupEditorEnabled = it },
            onRawModeChange = { nextRaw, syncedYaml ->
                groupEditorYaml = syncedYaml
                groupEditorRawMode = nextRaw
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
            disableGroupRuleCount = disableGroupRuleCount,
            disableGroupSelectedTarget = disableGroupSelectedTarget,
            disableGroupRememberBackup = disableGroupRememberBackup,
            detailedProxyGroups = detailedProxyGroups,
            onSelectTarget = { disableGroupSelectedTarget = it },
            onRememberBackupChange = { disableGroupRememberBackup = it },
            onDismiss = { pendingDisableGroupName = null },
            onConfirm = { chosen ->
                onToggleProxyGroupByName(
                    disablingGroup,
                    false,
                    chosen,
                    disableGroupRememberBackup,
                    null
                )
                unifiedProxyHint = if (chosen != null) {
                    "Группа $disablingGroup выкл · $disableGroupRuleCount правил переведено на $chosen"
                } else {
                    "Группа $disablingGroup закомментирована (правила не изменены)"
                }
                pendingDisableGroupName = null
            }
        )
    }

    val restoreBackup = pendingRestoreBackup
    if (restoreBackup != null) {
        CompactModalDialog(
            title = "Вернуть правила на ${restoreBackup.disabledGroup}?",
            palette = palette,
            onDismiss = {
                ProxyGroupRuleBackupPrefs.clearBackup(context, restoreBackup.disabledGroup)
                pendingRestoreBackup = null
            },
            footer = {
                TextButton(
                    onClick = {
                        ProxyGroupRuleBackupPrefs.clearBackup(context, restoreBackup.disabledGroup)
                        pendingRestoreBackup = null
                    }
                ) {
                    Text("Оставить как есть")
                }
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        onToggleProxyGroupByName(
                            restoreBackup.disabledGroup,
                            true,
                            null,
                            false,
                            restoreBackup
                        )
                        unifiedProxyHint = "Возвращено правил на ${restoreBackup.disabledGroup}: $restoreBackupRuleCount"
                        pendingRestoreBackup = null
                    }
                ) {
                    Text("Вернуть ($restoreBackupRuleCount)", color = Color.White)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "При отключении группы ${restoreBackup.disabledGroup} правила были временно переведены на ${restoreBackup.redirectedTo}.",
                    fontSize = 12.sp,
                    color = palette.textPrimary
                )
                Text(
                    text = "Найдено правил для возврата: $restoreBackupRuleCount. Вернуть их обратно на ${restoreBackup.disabledGroup}?",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardByeDpiConnectionCard(
    state: CoreUiState,
    palette: MwPalette,
    byeDpiEnabled: Boolean,
    byeDpiArgs: String,
    byeDpiSavedArgs: String,
    byeDpiSni: String,
    byeDpiHint: String,
    byeDpiBlockExpanded: Boolean,
    byeDpiStrategiesExpanded: Boolean,
    byeDpiSniExpanded: Boolean,
    byeDpiTesterExpanded: Boolean,
    byeDpiTestSitesExpanded: Boolean,
    byeDpiTestResultsExpanded: Boolean,
    byeDpiArgsExpanded: Boolean,
    byeDpiRoutingExpanded: Boolean,
    customPresets: List<ByeDpiPreset>,
    syncedPresets: List<ByeDpiPreset>,
    recentPresets: List<ByeDpiPreset>,
    favoritePresetKeys: Set<String>,
    sniList: List<String>,
    favoriteSniSet: Set<String>,
    disabledSniSet: Set<String>,
    sniTestStatsMap: Map<String, ByeDpiSniSummaryItem>,
    newSniInput: String,
    testSites: List<String>,
    newTestSiteInput: String,
    allStrategyCount: Int,
    favoriteStrategyCount: Int,
    enabledSniCount: Int,
    plannedRunsCount: Int,
    testerRunning: Boolean,
    testerSpeedPhase: Boolean,
    testerSpeedTestingKey: String?,
    testerScope: ByeDpiTestScope,
    testerSniMode: ByeDpiTestSniMode,
    testerSpeedTestEnabled: Boolean,
    testerSpeedTestTopN: Int,
    testerResultTab: Int,
    testerResultSort: ByeDpiResultSort,
    testerRequiredSites: Set<String>,
    testerProgressDone: Int,
    testerProgressTotal: Int,
    testerCurrentLabel: String,
    testerGroupedResults: List<ByeDpiStrategyGroupResult>,
    testerSniSummaries: List<ByeDpiSniSummaryItem>,
    testerSavedAtMs: Long,
    testerExpandedKey: String?,
    testerSelectedSniByStrategy: Map<String, String>,
    syncingGithub: Boolean,
    byeDpiDelayMs: Int?,
    isPingingByeDpi: Boolean,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onToggleBlockExpanded: (Boolean) -> Unit,
    onToggleStrategiesExpanded: (Boolean) -> Unit,
    onToggleSniExpanded: (Boolean) -> Unit,
    onToggleTesterExpanded: (Boolean) -> Unit,
    onToggleTestSitesExpanded: (Boolean) -> Unit,
    onToggleTestResultsExpanded: (Boolean) -> Unit,
    onToggleArgsExpanded: (Boolean) -> Unit,
    onToggleRoutingExpanded: (Boolean) -> Unit,
    onArgsChange: (String) -> Unit,
    onApplySettings: (enabled: Boolean, args: String, sni: String, message: String) -> Unit,
    onSelectPreset: (ByeDpiPreset) -> Unit,
    onToggleFavoritePreset: (resolvedArgs: String) -> Unit,
    onDeleteCustomPreset: (title: String) -> Unit,
    onNewSniInputChange: (String) -> Unit,
    onAddCustomSni: (String) -> Unit,
    onResetDefaultSniList: () -> Unit,
    onInjectDashN: () -> Unit,
    onToggleSniEnabled: (String) -> Unit,
    onToggleFavoriteSni: (String) -> Unit,
    onDeleteCustomSni: (domain: String, wasSelected: Boolean) -> Unit,
    onNewTestSiteInputChange: (String) -> Unit,
    onAddTestSite: (String) -> Unit,
    onRemoveTestSite: (String) -> Unit,
    onResetTestSites: () -> Unit,
    onChangeScope: (ByeDpiTestScope) -> Unit,
    onChangeSniMode: (ByeDpiTestSniMode) -> Unit,
    onToggleSpeedTestEnabled: (Boolean) -> Unit,
    onChangeSpeedTestTopN: (Int) -> Unit,
    onChangeResultTab: (Int) -> Unit,
    onChangeResultSort: (ByeDpiResultSort) -> Unit,
    onToggleRequiredSite: (String) -> Unit,
    onClearRequiredSites: () -> Unit,
    onToggleExpandedResultKey: (String) -> Unit,
    onSelectSniForStrategy: (strategyKey: String, sni: String) -> Unit,
    onRunSingleSpeedTest: (ByeDpiStrategyGroupResult, ByeDpiStrategyTestResult) -> Unit,
    onStartTest: () -> Unit,
    onStopTest: () -> Unit,
    onClearTestResults: () -> Unit,
    onApplyStrategyRun: (groupTitle: String, resolvedArgs: String, targetSni: String, message: String) -> Unit,
    onPingByeDpi: () -> Unit,
    onOpenSavePresetDialog: () -> Unit,
    onTriggerGithubSync: () -> Unit,
    onToggleGroup: (String, Boolean) -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onCreateGroupForByeDpi: () -> Unit,
    onMutateRulesYaml: (String, String) -> Unit
) {
    val activeByeDpiPresetTitle = remember(byeDpiSavedArgs, byeDpiSni, customPresets, syncedPresets) {
        val normSaved = normalizeByeDpiArgs(byeDpiSavedArgs)
        val allPresets = customPresets + syncedPresets + ByeDpiSettings.PRESETS
        allPresets.firstOrNull { p ->
            normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, byeDpiSni, false)) == normSaved ||
                ByeDpiSettings.normalizeStrategyTemplate(p.args) == ByeDpiSettings.normalizeStrategyTemplate(byeDpiSavedArgs)
        }?.title ?: "Своя стратегия"
    }
    val hasUnsavedByeDpiArgs = normalizeByeDpiArgs(byeDpiArgs) != normalizeByeDpiArgs(byeDpiSavedArgs)
    val totalPresetsList = remember(customPresets, syncedPresets) {
        (customPresets + ByeDpiSettings.PRESETS + syncedPresets)
            .distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
    }
    val customPresetTitles = remember(customPresets) { customPresets.map { it.title }.toSet() }
    var strategyFilterTab by remember { mutableIntStateOf(0) } // 0=Все, 1=Избранные, 2=Недавние, 3=Свои
    var strategySearchQuery by remember { mutableStateOf("") }

    val sortedSniList = remember(sniList, favoriteSniSet, disabledSniSet, sniTestStatsMap) {
        val fav = sortSniDomainsByTestsOrAlphabet(
            sniList.filter { it.lowercase() in favoriteSniSet },
            sniTestStatsMap
        )
        val enabledRest = sortSniDomainsByTestsOrAlphabet(
            sniList.filter { it.lowercase() !in favoriteSniSet && it.lowercase() !in disabledSniSet },
            sniTestStatsMap
        )
        val disabledRest = sortSniDomainsByTestsOrAlphabet(
            sniList.filter { it.lowercase() !in favoriteSniSet && it.lowercase() in disabledSniSet },
            sniTestStatsMap
        )
        fav + enabledRest + disabledRest
    }
    val bestTestedSni = remember(sniTestStatsMap) {
        sniTestStatsMap.values
            .filter { it.avgScorePercent > 0 }
            .maxWithOrNull(compareBy<ByeDpiSniSummaryItem> { it.avgScorePercent }.thenBy { it.bestScorePercent }.thenByDescending { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs })
    }
    val savedAtLabel = remember(testerSavedAtMs) {
        if (testerSavedAtMs <= 0L) ""
        else runCatching { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(testerSavedAtMs)) }.getOrDefault("")
    }
    val isAnyTesterBusy = testerRunning || testerSpeedTestingKey != null
    val currentUsesSni = remember(byeDpiArgs) { ByeDpiSettings.usesFakeSni(byeDpiArgs) }

    // Фильтрация и сортировка детальных результатов тестирования
    val activeRunForGroup: (ByeDpiStrategyGroupResult) -> ByeDpiStrategyTestResult = { grp ->
        val chosenSni = testerSelectedSniByStrategy[grp.strategyKey]
        if (chosenSni != null) {
            grp.sniResults.firstOrNull { it.sni.equals(chosenSni, ignoreCase = true) } ?: grp.bestResult
        } else {
            grp.bestResult
        }
    }
    val allTestedDomains = remember(testerGroupedResults, testerSelectedSniByStrategy) {
        testerGroupedResults
            .flatMap { grp -> activeRunForGroup(grp).siteResults.map { it.domain } }
            .distinct()
    }
    val filteredSortedResults = remember(testerGroupedResults, testerSelectedSniByStrategy, testerRequiredSites, testerResultSort) {
        val filtered = if (testerRequiredSites.isEmpty()) {
            testerGroupedResults
        } else {
            testerGroupedResults.filter { grp ->
                val run = activeRunForGroup(grp)
                val okSet = run.siteResults.filter { it.ok }.map { it.domain }.toSet()
                testerRequiredSites.all { it in okSet }
            }
        }
        when (testerResultSort) {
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
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(
                1.dp,
                if (byeDpiBlockExpanded) palette.primary.copy(alpha = 0.7f) else palette.border.copy(alpha = 0.7f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Заголовок карточки ByeDPI с превью активной стратегии, SNI и статуса
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleBlockExpanded(!byeDpiBlockExpanded) },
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
                        color = if (byeDpiEnabled) palette.textPrimary else palette.textMuted,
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
                    if (byeDpiEnabled) {
                        val badgeText = when {
                            isPingingByeDpi -> "…"
                            byeDpiDelayMs == null -> "⚡"
                            byeDpiDelayMs < 0 -> "✕"
                            else -> "${byeDpiDelayMs}ms"
                        }
                        val badgeColor = when {
                            isPingingByeDpi -> palette.primary
                            byeDpiDelayMs == null -> palette.textMuted
                            byeDpiDelayMs < 0 -> palette.danger
                            byeDpiDelayMs < 180 -> palette.success
                            byeDpiDelayMs < 450 -> palette.warning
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
                                .clickable { onPingByeDpi() }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = if (byeDpiBlockExpanded) "▴" else "▾",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
                Text(
                    text = buildString {
                        append(
                            when {
                                state.byeDpiRunning -> "Активен"
                                !byeDpiEnabled -> "Выкл"
                                else -> state.byeDpiStatus
                            }
                        )
                        append(" · $activeByeDpiPresetTitle · SNI: $byeDpiSni")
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
                    .background(if (byeDpiBlockExpanded) palette.primarySoftBg else palette.surface)
                    .border(1.dp, if (byeDpiBlockExpanded) palette.primary else palette.border, RoundedCornerShape(6.dp))
                    .clickable { onToggleBlockExpanded(!byeDpiBlockExpanded) },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", fontSize = 13.sp, color = palette.primary)
            }
            Switch(
                checked = byeDpiEnabled,
                onCheckedChange = { enabled ->
                    onApplySettings(
                        enabled,
                        byeDpiSavedArgs,
                        byeDpiSni,
                        if (enabled) "ByeDPI включён" else "ByeDPI отключён"
                    )
                }
            )
        }

        if (byeDpiBlockExpanded) {
            HorizontalDivider(color = palette.divider)

            if (byeDpiHint.isNotEmpty()) {
                Text(byeDpiHint, fontSize = 11.sp, color = palette.primarySoftText)
            }

            // 1) СВОРАЧИВАЕМЫЙ БЛОК: Список стратегий / пресетов (БЕЗ внутреннего скролла!)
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
                        .clickable { onToggleStrategiesExpanded(!byeDpiStrategiesExpanded) },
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
                        if (!byeDpiStrategiesExpanded) {
                            Text(
                                text = "Активна: $activeByeDpiPresetTitle · ★ Избранных: $favoriteStrategyCount · Своих: ${customPresets.size}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = if (byeDpiStrategiesExpanded) "Свернуть ▴" else "Развернуть ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }

                if (byeDpiStrategiesExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            enabled = !syncingGithub,
                            onClick = onTriggerGithubSync,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) {
                            Text(
                                text = if (syncingGithub) "Синхр..." else "↻ С GitHub",
                                fontSize = 10.sp,
                                color = palette.textPrimary,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            enabled = byeDpiArgs.isNotBlank(),
                            onClick = onOpenSavePresetDialog,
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
                            1 to "★ Избранные ($favoriteStrategyCount)",
                            2 to "Недавние (${recentPresets.size})",
                            3 to "Свои (${customPresets.size})"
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

                    val visiblePresets = remember(strategyFilterTab, strategySearchQuery, totalPresetsList, recentPresets, customPresets, favoritePresetKeys, byeDpiSni) {
                        val base = when (strategyFilterTab) {
                            1 -> totalPresetsList.filter { p ->
                                val k = ByeDpiSettings.normalizeStrategyTemplate(p.args)
                                val r = normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, byeDpiSni, false))
                                k in favoritePresetKeys || r in favoritePresetKeys || ByeDpiSettings.normalizeStrategyTemplate(r) in favoritePresetKeys
                            }
                            2 -> recentPresets
                            3 -> customPresets
                            else -> totalPresetsList
                        }
                        val q = strategySearchQuery.trim()
                        if (q.isEmpty()) base
                        else base.filter { it.title.contains(q, ignoreCase = true) || it.args.contains(q, ignoreCase = true) || it.description.contains(q, ignoreCase = true) }
                    }

                    if (visiblePresets.isEmpty()) {
                        Text(
                            text = "Стратегии по фильтру не найдены.",
                            fontSize = 11.sp,
                            color = palette.textMuted
                        )
                    } else {
                        val normCurrent = normalizeByeDpiArgs(byeDpiSavedArgs)
                        val normCurrentTpl = ByeDpiSettings.normalizeStrategyTemplate(byeDpiSavedArgs)
                        visiblePresets.forEach { preset ->
                            val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                            val tplKey = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
                            val isSelected = normalizeByeDpiArgs(resolved) == normCurrent || tplKey == normCurrentTpl
                            val isFav = tplKey in favoritePresetKeys ||
                                normalizeByeDpiArgs(resolved) in favoritePresetKeys ||
                                ByeDpiSettings.normalizeStrategyTemplate(resolved) in favoritePresetKeys
                            val isCustom = preset.title in customPresetTitles
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                                    .border(1.dp, if (isSelected) palette.primary else palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                    .clickable { onSelectPreset(preset) }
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
                                        .clickable { onToggleFavoritePreset(tplKey) }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                                if (isCustom) {
                                    Text(
                                        text = "✕",
                                        fontSize = 12.sp,
                                        color = palette.danger,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .clickable { onDeleteCustomPreset(preset.title) }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2) СВОРАЧИВАЕМЫЙ БЛОК: Список Fake SNI (БЕЗ внутреннего скролла и БЕЗ отдельной кнопки «Тест SNI»!)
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
                        .clickable { onToggleSniExpanded(!byeDpiSniExpanded) },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Список Fake SNI ($enabledSniCount/${sniList.size} вкл)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        if (!byeDpiSniExpanded) {
                            Text(
                                text = buildString {
                                    append("Выбран: $byeDpiSni")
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
                        text = if (byeDpiSniExpanded) "Свернуть ▴" else "Развернуть ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }

                if (byeDpiSniExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newSniInput,
                            onValueChange = onNewSniInputChange,
                            singleLine = true,
                            placeholder = { Text("Добавить домен SNI (напр. max.ru)", fontSize = 10.sp) },
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = newSniInput.trim().contains("."),
                            onClick = { onAddCustomSni(newSniInput) },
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
                            onClick = onResetDefaultSniList,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Сбросить список", fontSize = 10.sp, color = palette.textPrimary)
                        }
                        if (!currentUsesSni) {
                            OutlinedButton(
                                onClick = onInjectDashN,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("+ Вставить -n $byeDpiSni", fontSize = 10.sp, color = palette.primary)
                            }
                        }
                    }

                    val defaultSnisLower = remember { ByeDpiSettings.DEFAULT_SNI_LIST.map { it.lowercase() }.toSet() }
                    sortedSniList.forEach { domain ->
                        val lower = domain.lowercase()
                        val isSelected = domain.equals(byeDpiSni, ignoreCase = true)
                        val isEnabled = lower !in disabledSniSet
                        val isFav = lower in favoriteSniSet
                        val stat = sniTestStatsMap[lower]
                        val isCustomSni = lower !in defaultSnisLower
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (isSelected) palette.primary else palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                .clickable {
                                    if (!isSelected) {
                                        onApplySettings(byeDpiEnabled, byeDpiArgs, domain, "Выбран SNI: $domain")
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
                                    .clickable { onToggleSniEnabled(domain) }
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
                                    .clickable { onToggleFavoriteSni(domain) }
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                            if (isCustomSni) {
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    color = palette.danger,
                                    modifier = Modifier
                                        .clickable { onDeleteCustomSni(domain, isSelected) }
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 3) СВОРАЧИВАЕМЫЙ БЛОК: Единый интерфейс тестирования (Стратегии + SNI + Целевые сайты + Детальные результаты)
            val bestSavedGroup = testerGroupedResults.firstOrNull()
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
                        .clickable { onToggleTesterExpanded(!byeDpiTesterExpanded) },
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
                        if (!byeDpiTesterExpanded) {
                            Text(
                                text = when {
                                    isAnyTesterBusy -> testerCurrentLabel
                                    bestSavedGroup != null -> {
                                        val b = bestSavedGroup.bestResult
                                        val ts = if (savedAtLabel.isNotBlank()) " ($savedAtLabel)" else ""
                                        "Лидер$ts: ${bestSavedGroup.title} · ${b.scorePercent}% · ${b.avgLatencyMs} мс (${testerGroupedResults.size} рез.)"
                                    }
                                    else -> "Тест стратегий и SNI · Сайтов: ${testSites.size}"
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
                        text = if (byeDpiTesterExpanded) "Свернуть ▴" else "Развернуть ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }

                if (byeDpiTesterExpanded) {
                    HorizontalDivider(color = palette.divider)

                    // 3а) Сворачиваемый подблок: Целевые сайты тестирования (БЕЗ внутреннего скролла!)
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
                                .clickable { onToggleTestSitesExpanded(!byeDpiTestSitesExpanded) },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "Целевые сайты тестирования (${testSites.size})",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                if (!byeDpiTestSitesExpanded) {
                                    Text(
                                        text = testSites.take(4).joinToString(", ") + if (testSites.size > 4) "…" else "",
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = if (byeDpiTestSitesExpanded) "Свернуть ▴" else "Настроить ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }

                        if (byeDpiTestSitesExpanded) {
                            HorizontalDivider(color = palette.divider)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newTestSiteInput,
                                    onValueChange = onNewTestSiteInputChange,
                                    singleLine = true,
                                    placeholder = { Text("Добавить домен (напр. youtube.com)", fontSize = 10.sp) },
                                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    enabled = newTestSiteInput.trim().contains("."),
                                    onClick = { onAddTestSite(newTestSiteInput) },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.primaryContent),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("+", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.primaryContent)
                                }
                                OutlinedButton(
                                    onClick = onResetTestSites,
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
                                testSites.forEach { domain ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 6.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = domain,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = palette.textPrimary
                                        )
                                        if (testSites.size > 1) {
                                            Text(
                                                text = "✕",
                                                fontSize = 10.sp,
                                                color = palette.danger,
                                                modifier = Modifier.clickable { onRemoveTestSite(domain) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3б) Параметры запуска тестирования (Охват + Режим SNI + Тест скорости)
                    Text("Что тестировать:", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf(
                            ByeDpiTestScope.ALL to "Все ($allStrategyCount)",
                            ByeDpiTestScope.FAVORITES to "★ Избранные ($favoriteStrategyCount)",
                            ByeDpiTestScope.CURRENT to "Текущая",
                            ByeDpiTestScope.SNI_ONLY to "Только SNI (${sniList.size})"
                        ).forEach { (mode, label) ->
                            val active = testerScope == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) palette.primary else palette.editorBg)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable(enabled = !isAnyTesterBusy) { onChangeScope(mode) }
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
                            if (testerScope != ByeDpiTestScope.SNI_ONLY) {
                                add(ByeDpiTestSniMode.CURRENT to "Текущий")
                            }
                            add(ByeDpiTestSniMode.ENABLED to "Включённые ($enabledSniCount)")
                            add(ByeDpiTestSniMode.ALL to "Все (${sniList.size})")
                        }
                        sniModes.forEach { (mode, label) ->
                            val effectiveMode = if (testerScope == ByeDpiTestScope.SNI_ONLY && testerSniMode == ByeDpiTestSniMode.CURRENT) {
                                ByeDpiTestSniMode.ENABLED
                            } else testerSniMode
                            val active = effectiveMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) palette.primary else palette.editorBg)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable(enabled = !isAnyTesterBusy) { onChangeSniMode(mode) }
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
                        val speedOptions = listOf(
                            -1 to "Выкл",
                            3 to "Топ-3",
                            5 to "Топ-5",
                            10 to "Топ-10",
                            0 to "Все рабочие"
                        )
                        speedOptions.forEach { (optVal, label) ->
                            val active = if (optVal == -1) !testerSpeedTestEnabled else (testerSpeedTestEnabled && testerSpeedTestTopN == optVal)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) palette.primary else palette.editorBg)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable(enabled = !isAnyTesterBusy) {
                                        if (optVal == -1) {
                                            onToggleSpeedTestEnabled(false)
                                        } else {
                                            onToggleSpeedTestEnabled(true)
                                            onChangeSpeedTestTopN(optVal)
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { if (isAnyTesterBusy) onStopTest() else onStartTest() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isAnyTesterBusy) palette.danger else palette.primary,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Text(
                                text = when {
                                    isAnyTesterBusy -> "⏹ Остановить ($testerProgressDone/$testerProgressTotal)"
                                    testerScope == ByeDpiTestScope.SNI_ONLY -> "▶ Запустить тест SNI ($plannedRunsCount)"
                                    else -> "▶ Запустить тестирование ($plannedRunsCount)"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isAnyTesterBusy && testerProgressTotal > 0) {
                        LinearProgressIndicator(
                            progress = { (testerProgressDone.toFloat() / testerProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = if (testerSpeedPhase) palette.warning else palette.primary,
                            trackColor = palette.border
                        )
                    }

                    Text(
                        text = testerCurrentLabel,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (isAnyTesterBusy) palette.primary else palette.textSecondary
                    )

                    // 3в) СВОРАЧИВАЕМЫЙ ПОДБЛОК: Детальные результаты тестирования (сохраняются на диск, сортировка + фильтр по сайтам, БЕЗ внутреннего скролла!)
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
                                .clickable { onToggleTestResultsExpanded(!byeDpiTestResultsExpanded) },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = buildString {
                                        append("Детальные результаты (${testerGroupedResults.size} стр. · ${testerSniSummaries.size} SNI)")
                                        if (savedAtLabel.isNotBlank()) append(" · $savedAtLabel")
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                if (!byeDpiTestResultsExpanded) {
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
                                text = if (byeDpiTestResultsExpanded) "Свернуть ▴" else "Развернуть ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }

                        if (byeDpiTestResultsExpanded) {
                            HorizontalDivider(color = palette.divider)
                            if (testerGroupedResults.isEmpty() && testerSniSummaries.isEmpty()) {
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
                                        0 to "Стратегии (${filteredSortedResults.size}/${testerGroupedResults.size})",
                                        1 to "Рейтинг SNI (${testerSniSummaries.size})"
                                    ).forEach { (idx, label) ->
                                        val active = testerResultTab == idx
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (active) palette.primary else palette.surface)
                                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                .clickable { onChangeResultTab(idx) }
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
                                                .clickable { onClearTestResults() }
                                                .padding(horizontal = 7.dp, vertical = 4.dp)
                                        ) {
                                            Text("Очистить", fontSize = 10.sp, color = palette.danger)
                                        }
                                    }
                                }

                                if (testerResultTab == 0) {
                                    // Сортировка результатов
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        ByeDpiResultSort.entries.forEach { sortMode ->
                                            val active = testerResultSort == sortMode
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (active) palette.primarySoftBg else palette.surface)
                                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                                    .clickable { onChangeResultSort(sortMode) }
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

                                    // Фильтр по успешности достижения конкретных сайтов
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
                                                if (testerRequiredSites.isNotEmpty()) {
                                                    Text(
                                                        text = "Сбросить ✕",
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.danger,
                                                        modifier = Modifier.clickable { onClearRequiredSites() }
                                                    )
                                                }
                                            }
                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                allTestedDomains.forEach { domain ->
                                                    val isReq = domain in testerRequiredSites
                                                    val passCount = testerGroupedResults.count { grp ->
                                                        activeRunForGroup(grp).siteResults.any { it.domain == domain && it.ok }
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(if (isReq) palette.success else palette.surface)
                                                            .border(
                                                                1.dp,
                                                                if (isReq) palette.success else palette.border,
                                                                RoundedCornerShape(5.dp)
                                                            )
                                                            .clickable { onToggleRequiredSite(domain) }
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = "${if (isReq) "✓ " else ""}$domain ($passCount/${testerGroupedResults.size})",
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
                                        Text(
                                            text = "Нет стратегий, прошедших все выбранные сайты.",
                                            fontSize = 10.sp,
                                            color = palette.textMuted
                                        )
                                    } else {
                                        filteredSortedResults.forEachIndexed { idx, group ->
                                            val run = activeRunForGroup(group)
                                            val isExpanded = testerExpandedKey == group.strategyKey
                                            val scoreColor = when {
                                                run.scorePercent >= 75 -> palette.success
                                                run.scorePercent >= 40 -> palette.warning
                                                else -> palette.danger
                                            }
                                            val isSpeedBusy = testerSpeedTestingKey == group.strategyKey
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
                                                        .clickable { onToggleExpandedResultKey(group.strategyKey) },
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
                                                            .clickable(enabled = !isAnyTesterBusy) { onRunSingleSpeedTest(group, run) }
                                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                                    ) {
                                                        Text(
                                                            text = if (isSpeedBusy) "…" else "⚡",
                                                            fontSize = 10.sp,
                                                            color = palette.primary
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.primary)
                                                            .clickable {
                                                                val targetSni = if (group.usesSni && run.sni.isNotBlank()) run.sni else byeDpiSni
                                                                onApplyStrategyRun(group.title, run.resolvedArgs, targetSni, "Выбрана стратегия: ${group.title}")
                                                            }
                                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                                    ) {
                                                        Text(
                                                            text = "Выбрать",
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = palette.primaryContent
                                                        )
                                                    }
                                                }

                                                if (isExpanded) {
                                                    HorizontalDivider(color = palette.divider)
                                                    Text(
                                                        text = run.resolvedArgs,
                                                        fontSize = 9.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = palette.textMuted
                                                    )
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
                                                                        .clickable { onSelectSniForStrategy(group.strategyKey, sRun.sni) }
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
                                                                val isReq = site.domain in testerRequiredSites
                                                                val bg = when {
                                                                    site.ok -> palette.success.copy(alpha = 0.14f)
                                                                    else -> palette.danger.copy(alpha = 0.12f)
                                                                }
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
                                                                        .clickable { onToggleRequiredSite(site.domain) }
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
                                    // Вкладка «Рейтинг SNI» (без внутреннего скролла!)
                                    if (testerSniSummaries.isEmpty()) {
                                        Text(
                                            text = "Нет данных по SNI (протестируйте стратегии с -n или режим «Только SNI»).",
                                            fontSize = 10.sp,
                                            color = palette.textMuted
                                        )
                                    } else {
                                        testerSniSummaries.forEachIndexed { idx, item ->
                                            val isSelectedSni = item.sni.equals(byeDpiSni, ignoreCase = true)
                                            val isEnabledSni = item.sni.lowercase() !in disabledSniSet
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
                                                        .clickable { onToggleSniEnabled(item.sni) }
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
                                                            onApplySettings(byeDpiEnabled, byeDpiArgs, item.sni, "Выбран SNI: ${item.sni}")
                                                        }
                                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                                ) {
                                                    Text(
                                                        text = "Выбрать",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.primaryContent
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

            // 4) Сворачиваемый подблок ручного редактирования аргументов ciadpi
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
                        .clickable { onToggleArgsExpanded(!byeDpiArgsExpanded) },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Аргументы ciadpi (ручная настройка)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            if (hasUnsavedByeDpiArgs) {
                                Text(
                                    text = "изменено",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.warning
                                )
                            }
                        }
                        if (!byeDpiArgsExpanded) {
                            Text(
                                text = byeDpiArgs,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = if (byeDpiArgsExpanded) "Скрыть ▴" else "Изменить ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }

                if (byeDpiArgsExpanded || hasUnsavedByeDpiArgs) {
                    OutlinedTextField(
                        value = byeDpiArgs,
                        onValueChange = onArgsChange,
                        label = { Text("Флаги ciadpi (:10809, {sni} или -n подставляет выбранный SNI)", fontSize = 10.sp) },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = palette.textPrimary
                        ),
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
                            onClick = onOpenSavePresetDialog,
                            enabled = byeDpiArgs.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("+ Сохранить как пресет", fontSize = 10.sp, color = palette.textPrimary, maxLines = 1)
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        if (hasUnsavedByeDpiArgs) {
                            TextButton(
                                onClick = { onArgsChange(byeDpiSavedArgs) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Отмена", fontSize = 10.sp, color = palette.textMuted)
                            }
                            Button(
                                onClick = {
                                    onApplySettings(byeDpiEnabled, byeDpiArgs, byeDpiSni, "Аргументы ciadpi применены")
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.primary,
                                    contentColor = palette.primaryContent
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text(
                                    text = "Применить",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.primaryContent,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 5) Сворачиваемый подблок привязки к группам и индивидуальных правил ByeDPI
            val linkedGroups = remember(detailedProxyGroups) {
                detailedProxyGroups.filter { grp ->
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
                        .clickable { onToggleRoutingExpanded(!byeDpiRoutingExpanded) },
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
                        if (!byeDpiRoutingExpanded) {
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
                        text = if (byeDpiRoutingExpanded) "▴" else "▾",
                        fontSize = 11.sp,
                        color = palette.primary
                    )
                }
                if (byeDpiRoutingExpanded) {
                    HorizontalDivider(color = palette.divider)
                    LinkedProxyGroupsPanel(
                        proxyName = "ByeDPI",
                        detailedProxyGroups = detailedProxyGroups,
                        rulesYaml = rulesYaml,
                        palette = palette,
                        onToggleGroup = onToggleGroup,
                        onEditGroup = onEditGroup,
                        onCreateGroup = onCreateGroupForByeDpi
                    )
                    ConnectionRulesPanel(
                        proxyName = "ByeDPI",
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(
                width = 1.dp,
                color = if (settings.enabled) palette.primary.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.7f),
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
                        color = if (settings.enabled) palette.textPrimary else palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${TgWsSettings.RECOMMENDED_VERSION} :${settings.port}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (settings.enabled) palette.primary else palette.textMuted,
                        modifier = Modifier
                            .background(if (settings.enabled) palette.primarySoftBg else palette.surface, RoundedCornerShape(4.dp))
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
    delayMs: Int?,
    isTestingDelay: Boolean,
    onPing: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = profile.proxyName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (profile.enabled) palette.textPrimary else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "PWDTT :${profile.localPort}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (profile.enabled) palette.primary else palette.textMuted,
                    modifier = Modifier
                        .background(if (profile.enabled) palette.primarySoftBg else palette.surface, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                if (profile.enabled) {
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
                text = (if (profile.enabled) "Вкл" else "Выкл (#)") +
                    " · ${profile.groupName} · ${profile.peerAddr} · ${profile.hashes.size} хеш.",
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
                .clickable(onClick = onEdit),
            contentAlignment = Alignment.Center
        ) {
            Text("⚙", fontSize = 13.sp, color = palette.primary)
        }
        if (proxiesBlockExpanded) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Text("✕", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.danger)
            }
        }
        Switch(
            checked = profile.enabled,
            onCheckedChange = onToggleEnabled
        )
    }
}

@Composable
private fun DashboardYamlProxyRow(
    entry: ProxyYamlEntry,
    palette: MwPalette,
    proxiesBlockExpanded: Boolean,
    delayMs: Int?,
    isTestingDelay: Boolean,
    onPing: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = entry.name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.enabled) palette.textPrimary else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.type.uppercase(),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (entry.enabled) palette.primary else palette.textMuted,
                    modifier = Modifier
                        .background(
                            if (entry.enabled) palette.primarySoftBg else palette.surface,
                            RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                if (entry.enabled) {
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
                text = buildString {
                    append(if (entry.enabled) "Вкл" else "Выкл (# в конфиге)")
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
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                .clickable(onClick = onEdit),
            contentAlignment = Alignment.Center
        ) {
            Text("⚙", fontSize = 13.sp, color = palette.primary)
        }
        if (proxiesBlockExpanded) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Text("✕", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.danger)
            }
        }
        Switch(
            checked = entry.enabled,
            onCheckedChange = onToggleEnabled
        )
    }
}

@Composable
private fun DashboardVpnRoutingCard(
    state: CoreUiState,
    palette: MwPalette,
    activeGlobalGroup: String,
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
    onSelectRoutingMode: (RoutingMode) -> Unit,
    onSelectGlobalProxyGroup: (ProxyGroupEntry) -> Unit,
    onSetGlobalProxyChain: (List<String>) -> Unit,
    onToggleGlobalSelectedAppsOnly: (Boolean) -> Unit,
    onRequestToggleProxyGroup: (String, Boolean) -> Unit,
    onMutateRulesYaml: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.running) palette.success else palette.textMuted)
                    )
                    Text(
                        text = if (state.running) "VPN активен" else "VPN остановлен",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.running) palette.success else palette.textPrimary
                    )
                }
                Text(
                    text = state.statusText,
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted,
                modifier = Modifier
                    .background(palette.editorBg, RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        if (state.running && state.configNeedsRestart) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.warningSoftBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.warning, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "⚠ В конфиг внесены изменения — нажмите «Перезапустить».",
                    fontSize = 11.sp,
                    color = palette.textPrimary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { onToggleVpn(state.running) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.running) palette.danger else palette.primary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
            ) {
                Text(
                    text = if (state.running) "Остановить" else "Запустить",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1
                )
            }

            OutlinedButton(
                enabled = state.running,
                onClick = { onRestartVpn() },
                border = BorderStroke(
                    width = if (state.running && state.configNeedsRestart) 1.5.dp else 1.dp,
                    color = when {
                        !state.running -> palette.border.copy(alpha = 0.45f)
                        state.configNeedsRestart -> palette.warning
                        else -> palette.border
                    }
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (state.running && state.configNeedsRestart) palette.warningSoftBg else Color.Transparent
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
            ) {
                Text(
                    text = "Перезапустить",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.running) palette.textPrimary else palette.textMuted,
                    maxLines = 1
                )
            }
        }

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
                            .background(if (selected) palette.primary else Color.Transparent)
                            .clickable {
                                if (state.routingMode != mode) {
                                    onSelectRoutingMode(mode)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.White else palette.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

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
                                .background(if (active) palette.primary else Color.Transparent)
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
                                color = if (active) Color.White else palette.textPrimary,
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
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                proxyGroupEntries.forEach { entry ->
                                    val isChosen = entry.enabled && entry.name == activeGlobalGroup
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isChosen) palette.primarySoftBg else palette.surface)
                                            .border(
                                                width = if (isChosen) 1.5.dp else 1.dp,
                                                color = if (isChosen) palette.primary else palette.border.copy(alpha = 0.6f),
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
                                                checkedColor = palette.primary,
                                                uncheckedColor = palette.textMuted,
                                                checkmarkColor = Color.White
                                            ),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = entry.name,
                                            fontSize = 12.sp,
                                            fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Normal,
                                            color = when {
                                                isChosen -> palette.primary
                                                entry.enabled -> palette.textPrimary
                                                else -> palette.textMuted
                                            },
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
                                                    .background(palette.primary, RoundedCornerShape(4.dp))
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
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            activeGlobalChain.forEachIndexed { hopIdx, hopName ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(6.dp))
                                        .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${hopIdx + 1}.",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.primary
                                    )
                                    Text(
                                        text = hopName,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (hopIdx < activeGlobalChain.lastIndex) {
                                        Text("↓", fontSize = 11.sp, color = palette.primary)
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
                                low.contains("byedpi") || low.contains("pwdtt")
                            }
                            if (hasLocalLaterHop) {
                                Text(
                                    text = "Локальные прокси (ByeDPI / PWDTT) работают только 1-м звеном цепочки.",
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
                            false to "Белый список",
                            true to "Чёрный список"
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
                                        placeholder = { Text("Поиск приложения или пакета...", fontSize = 11.sp) },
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
    onSetAccentButtonsStrength: (Int) -> Unit = {},
    onSetAccentSurfacesStrength: (Int) -> Unit = {},
    onSetAutoCheckUpdates: (Boolean) -> Unit,
    onShowFullReleaseNotes: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onRunUpdateCheck: () -> Unit,
    onDownloadOrInstall: () -> Unit
) {
    var showAccentPickerDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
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
                        .background(if (selected) palette.primary else Color.Transparent)
                        .clickable { onSetThemeMode(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.primaryContent else palette.textPrimary,
                        maxLines = 1
                    )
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
                    text = "Акцентный цвет",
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
                    .clickable { showAccentPickerDialog = true }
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
                        .clickable { showAccentPickerDialog = true },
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
                    .clickable { showAccentPickerDialog = true },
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
                                    .background(if (isPctSelected) palette.primary else palette.surface)
                                    .border(1.dp, if (isPctSelected) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { onSetAccentButtonsStrength(presetPct) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${presetPct}%",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPctSelected) palette.primaryContent else palette.textMuted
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
                                    .background(if (isPctSelected) palette.primary else palette.surface)
                                    .border(1.dp, if (isPctSelected) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { onSetAccentSurfacesStrength(presetPct) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${presetPct}%",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPctSelected) palette.primaryContent else palette.textMuted
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .background(palette.primarySoftBg, RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${state.accentSurfacesStrength}%",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = palette.primarySoftText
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
                        thumbColor = palette.primary,
                        activeTrackColor = palette.primary,
                        inactiveTrackColor = palette.border
                    )
                )
            }

            if (state.accentButtonsStrength != CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH ||
                state.accentSurfacesStrength != CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH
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
                                onSetAccentButtonsStrength(CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH)
                                onSetAccentSurfacesStrength(CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Сбросить баланс по умолчанию (${CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH}% / ${CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH}%)",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }
    }

    if (showAccentPickerDialog) {
        AccentColorPickerDialog(
            initialHex = state.accentColorHex,
            fallbackColor = palette.primary,
            palette = palette,
            onDismiss = { showAccentPickerDialog = false },
            onResetAuto = {
                onSetAccentColorHex("")
                showAccentPickerDialog = false
            },
            onApply = { selectedHex ->
                onSetAccentColorHex(selectedHex)
                showAccentPickerDialog = false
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
    }
}

@Composable
private fun AccentColorPickerDialog(
    initialHex: String,
    fallbackColor: Color,
    palette: MwPalette,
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
        title = "Выбор акцентного цвета",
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
                        text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Авто (ОС)" else "Авто (сброс)",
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
private fun DashboardByeDpiPresetsModal(
    palette: MwPalette,
    byeDpiArgs: String,
    byeDpiSni: String,
    customPresets: List<ByeDpiPreset>,
    syncedPresets: List<ByeDpiPreset>,
    recentPresets: List<ByeDpiPreset>,
    favoritePresetKeys: Set<String>,
    syncingGithub: Boolean,
    onDismiss: () -> Unit,
    onTriggerGithubSync: () -> Unit,
    onSelectPreset: (ByeDpiPreset) -> Unit,
    onToggleFavoritePreset: (String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit
) {
    val normalizedCurrentArgs = normalizeByeDpiArgs(byeDpiArgs)
    val currentTemplateKey = ByeDpiSettings.normalizeStrategyTemplate(byeDpiArgs)
    val allCatalogPresets = customPresets + syncedPresets + ByeDpiSettings.PRESETS
    val matchedActivePreset = allCatalogPresets.firstOrNull { p ->
        normalizeByeDpiArgs(ByeDpiSettings.applySniToArgs(p.args, byeDpiSni, false)) == normalizedCurrentArgs
    } ?: ByeDpiPreset(
        title = "Текущая стратегия",
        description = "Активные аргументы ciadpi",
        args = byeDpiArgs.ifBlank { ByeDpiSettings.DEFAULT_ARGS }
    )
    val recentTop3 = recentPresets
        .filterNot { ByeDpiSettings.normalizeStrategyTemplate(it.args) == currentTemplateKey }
        .distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
        .take(3)
    val starredNonCustom = (syncedPresets + ByeDpiSettings.PRESETS)
        .filter { ByeDpiSettings.normalizeStrategyTemplate(it.args) in favoritePresetKeys }
        .distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
    val favoriteDisplayList = buildList {
        addAll(customPresets)
        val customKeys = customPresets.map { ByeDpiSettings.normalizeStrategyTemplate(it.args) }.toSet()
        starredNonCustom.forEach { p ->
            if (ByeDpiSettings.normalizeStrategyTemplate(p.args) !in customKeys) {
                add(p)
            }
        }
    }
    val totalPresetsCount = customPresets.size + syncedPresets.size + ByeDpiSettings.PRESETS.size

    CompactModalDialog(
        title = "Пресеты ByeDPI ($totalPresetsCount)",
        palette = palette,
        onDismiss = onDismiss,
        headerAction = {
            OutlinedButton(
                enabled = !syncingGithub,
                onClick = onTriggerGithubSync,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text(
                    text = if (syncingGithub) "Синхр..." else "↻ С GitHub",
                    fontSize = 11.sp,
                    color = palette.primary
                )
            }
        },
        footer = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            item(key = "hdr_active") {
                Text(
                    "✓ Выбранный пресет",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
            }
            item(key = "active_current") {
                val activeResolved = ByeDpiSettings.applySniToArgs(matchedActivePreset.args, byeDpiSni, false)
                val activeNormKey = ByeDpiSettings.normalizeStrategyTemplate(activeResolved)
                PresetItemCard(
                    preset = matchedActivePreset.copy(args = activeResolved),
                    isSelected = true,
                    isFavorite = matchedActivePreset.isCustom || activeNormKey in favoritePresetKeys,
                    palette = palette,
                    onSelect = onDismiss,
                    onToggleFavorite = if (matchedActivePreset.isCustom) null else {
                        { onToggleFavoritePreset(activeResolved) }
                    },
                    onDelete = null
                )
            }

            if (recentTop3.isNotEmpty()) {
                item(key = "hdr_recent") {
                    Text(
                        "🕒 Недавно выбранные (${recentTop3.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary
                    )
                }
                items(recentTop3, key = { "recent_${ByeDpiSettings.normalizeStrategyTemplate(it.args)}" }) { preset ->
                    val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                    val normKey = ByeDpiSettings.normalizeStrategyTemplate(resolved)
                    PresetItemCard(
                        preset = preset.copy(args = resolved),
                        isSelected = normalizeByeDpiArgs(resolved) == normalizedCurrentArgs,
                        isFavorite = normKey in favoritePresetKeys || customPresets.any {
                            ByeDpiSettings.normalizeStrategyTemplate(it.args) == normKey
                        },
                        palette = palette,
                        onSelect = { onSelectPreset(preset) },
                        onToggleFavorite = { onToggleFavoritePreset(resolved) },
                        onDelete = null
                    )
                }
            }

            if (favoriteDisplayList.isNotEmpty()) {
                item(key = "hdr_favorites") {
                    Text(
                        "★ Избранные пресеты (${favoriteDisplayList.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.warning
                    )
                }
                items(favoriteDisplayList, key = { "fav_${it.isCustom}_${it.title}_${ByeDpiSettings.normalizeStrategyTemplate(it.args)}" }) { preset ->
                    val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                    PresetItemCard(
                        preset = preset.copy(args = resolved),
                        isSelected = normalizeByeDpiArgs(resolved) == normalizedCurrentArgs,
                        isFavorite = true,
                        palette = palette,
                        onSelect = { onSelectPreset(preset) },
                        onToggleFavorite = if (preset.isCustom) null else {
                            { onToggleFavoritePreset(resolved) }
                        },
                        onDelete = if (preset.isCustom) {
                            { onDeleteCustomPreset(preset.title) }
                        } else null
                    )
                }
            }

            if (syncedPresets.isNotEmpty()) {
                item(key = "hdr_synced") {
                    Text(
                        "Обновлённые с GitHub (${syncedPresets.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.success
                    )
                }
                items(syncedPresets, key = { "sync_${it.title}" }) { preset ->
                    val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                    val normKey = ByeDpiSettings.normalizeStrategyTemplate(resolved)
                    PresetItemCard(
                        preset = preset.copy(args = resolved),
                        isSelected = normalizeByeDpiArgs(resolved) == normalizedCurrentArgs,
                        isFavorite = normKey in favoritePresetKeys,
                        palette = palette,
                        onSelect = { onSelectPreset(preset) },
                        onToggleFavorite = { onToggleFavoritePreset(resolved) },
                        onDelete = null
                    )
                }
            }

            item(key = "hdr_builtin") {
                Text(
                    "Встроенные пресеты (${ByeDpiSettings.PRESETS.size})",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textMuted
                )
            }
            items(ByeDpiSettings.PRESETS, key = { "builtin_${it.title}" }) { preset ->
                val resolved = ByeDpiSettings.applySniToArgs(preset.args, byeDpiSni, false)
                val normKey = ByeDpiSettings.normalizeStrategyTemplate(resolved)
                PresetItemCard(
                    preset = preset.copy(args = resolved),
                    isSelected = normalizeByeDpiArgs(resolved) == normalizedCurrentArgs,
                    isFavorite = normKey in favoritePresetKeys,
                    palette = palette,
                    onSelect = { onSelectPreset(preset) },
                    onToggleFavorite = { onToggleFavoritePreset(resolved) },
                    onDelete = null
                )
            }
        }
    }
}

private fun sortSniDomainsByTestsOrAlphabet(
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
private fun DashboardSniModal(
    palette: MwPalette,
    byeDpiEnabled: Boolean,
    byeDpiArgs: String,
    byeDpiSni: String,
    sniList: List<String>,
    favoriteSniSet: Set<String>,
    disabledSniSet: Set<String>,
    sniTestStatsMap: Map<String, ByeDpiSniSummaryItem>,
    newSniInput: String,
    onNewSniInputChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onResetDefaultSniList: () -> Unit,
    onInjectDashN: () -> Unit,
    onAddCustomSni: (String) -> Unit,
    onSelectSni: (String) -> Unit,
    onToggleSniEnabled: (String) -> Unit,
    onToggleFavoriteSni: (String) -> Unit,
    onDeleteCustomSni: (String, Boolean) -> Unit,
    onOpenStrategyTester: () -> Unit
) {
    val hasTestStats = sniTestStatsMap.isNotEmpty()
    val favoriteSniDisplay = remember(sniList, favoriteSniSet, sniTestStatsMap) {
        sortSniDomainsByTestsOrAlphabet(
            sniList.filter { it.lowercase() in favoriteSniSet },
            sniTestStatsMap
        )
    }
    val allOtherSniDisplay = remember(sniList, favoriteSniSet, sniTestStatsMap) {
        sortSniDomainsByTestsOrAlphabet(
            sniList.filter { it.lowercase() !in favoriteSniSet },
            sniTestStatsMap
        )
    }
    val enabledSniCount = sniList.count { it.lowercase() !in disabledSniSet }
    val sniScrollState = rememberLazyListState()

    CompactModalDialog(
        title = "Fake SNI (вкл $enabledSniCount/${sniList.size})",
        palette = palette,
        fillHeightFraction = 0.88f,
        onDismiss = onDismiss,
        headerAction = {
            OutlinedButton(
                onClick = onResetDefaultSniList,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("+ Базовые", fontSize = 11.sp, color = palette.primary)
            }
        },
        footer = {
            TextButton(onClick = onInjectDashN) {
                Text("Вставить -n в аргументы", fontSize = 12.sp, color = palette.primary)
            }
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!hasTestStats) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.primarySoftBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.primary, RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Тесты SNI ещё не проводились — сейчас список отсортирован по алфавиту. Проведите тест стратегий и SNI, чтобы лучшие домены поднялись наверх и подписались результаты.",
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = palette.textPrimary
                    )
                    OutlinedButton(
                        onClick = onOpenStrategyTester,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                    ) {
                        Text(
                            text = "⚡ Тесты стратегий",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Сортировка по тестам: сверху лучшие SNI (${sniTestStatsMap.size} пров.)",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.success,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onOpenStrategyTester,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(
                            text = "⚡ Тесты стратегий",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary,
                            maxLines = 1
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
                    value = newSniInput,
                    onValueChange = onNewSniInputChange,
                    singleLine = true,
                    label = { Text("Добавить свой домен SNI", fontSize = 11.sp) },
                    placeholder = { Text("например: rutube.ru", fontSize = 11.sp) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newSniInput.trim().contains("."),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    onClick = { onAddCustomSni(newSniInput.trim()) },
                    modifier = Modifier.height(42.dp)
                ) {
                    Text("+", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            LazyColumn(
                state = sniScrollState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalLazyScrollbar(
                        state = sniScrollState,
                        thumbColor = palette.primary.copy(alpha = 0.55f),
                        trackColor = palette.divider.copy(alpha = 0.45f)
                    ),
                contentPadding = PaddingValues(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 1. Избранные SNI сверху
                if (favoriteSniDisplay.isNotEmpty()) {
                    item(key = "sni_hdr_fav") {
                        Text(
                            "★ Избранное (${favoriteSniDisplay.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.warning,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    items(favoriteSniDisplay, key = { "sni_fav_$it" }) { domain ->
                        val selected = domain.equals(byeDpiSni, ignoreCase = true)
                        val isEnabled = domain.lowercase() !in disabledSniSet
                        val canDelete = ByeDpiPrefs.isCustomSni(domain)
                        SniListRow(
                            domain = domain,
                            selected = selected,
                            enabled = isEnabled,
                            isFavorite = true,
                            canDelete = canDelete,
                            testSummary = sniTestStatsMap[domain.lowercase()],
                            palette = palette,
                            onSelect = { onSelectSni(domain) },
                            onToggleEnabled = { onToggleSniEnabled(domain) },
                            onToggleFavorite = { onToggleFavoriteSni(domain) },
                            onDelete = if (canDelete) {
                                { onDeleteCustomSni(domain, selected) }
                            } else null
                        )
                    }
                }

                // 2. Единый список SNI (отсортирован по результатам тестов от лучших к худшим, либо по алфавиту до тестов)
                if (allOtherSniDisplay.isNotEmpty()) {
                    item(key = "sni_hdr_all") {
                        Text(
                            text = if (hasTestStats) {
                                "Список SNI по результатам тестов (${allOtherSniDisplay.size})"
                            } else {
                                "Список SNI по алфавиту (${allOtherSniDisplay.size})"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(allOtherSniDisplay, key = { "sni_oth_$it" }) { domain ->
                        val selected = domain.equals(byeDpiSni, ignoreCase = true)
                        val isEnabled = domain.lowercase() !in disabledSniSet
                        val canDelete = ByeDpiPrefs.isCustomSni(domain)
                        SniListRow(
                            domain = domain,
                            selected = selected,
                            enabled = isEnabled,
                            isFavorite = false,
                            canDelete = canDelete,
                            testSummary = sniTestStatsMap[domain.lowercase()],
                            palette = palette,
                            onSelect = { onSelectSni(domain) },
                            onToggleEnabled = { onToggleSniEnabled(domain) },
                            onToggleFavorite = { onToggleFavoriteSni(domain) },
                            onDelete = if (canDelete) {
                                { onDeleteCustomSni(domain, selected) }
                            } else null
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardStrategyTesterModal(
    palette: MwPalette,
    byeDpiArgs: String,
    byeDpiSni: String,
    sniListSize: Int,
    enabledSniCount: Int,
    allStrategyCount: Int,
    plannedRunsCount: Int,
    testSitesCount: Int,
    disabledSniSet: Set<String>,
    testerRunning: Boolean,
    testerSpeedPhase: Boolean,
    testerSpeedTestingKey: String?,
    testerScope: ByeDpiTestScope,
    testerSniMode: ByeDpiTestSniMode,
    testerSpeedTestEnabled: Boolean,
    testerSpeedTestTopN: Int,
    testerResultTab: Int,
    testerProgressDone: Int,
    testerProgressTotal: Int,
    testerCurrentLabel: String,
    testerGroupedResults: List<ByeDpiStrategyGroupResult>,
    testerSniSummaries: List<ByeDpiSniSummaryItem>,
    testerExpandedKey: String?,
    testerSelectedSniByStrategy: Map<String, String>,
    onChangeScope: (ByeDpiTestScope) -> Unit,
    onChangeSniMode: (ByeDpiTestSniMode) -> Unit,
    onToggleSpeedTestEnabled: (Boolean) -> Unit,
    onChangeSpeedTestTopN: (Int) -> Unit,
    onChangeResultTab: (Int) -> Unit,
    onToggleExpandedKey: (String) -> Unit,
    onSelectSniForStrategy: (String, String) -> Unit,
    onToggleSniEnabled: (String) -> Unit,
    onRunSingleSpeedTest: (ByeDpiStrategyGroupResult, ByeDpiStrategyTestResult) -> Unit,
    onStartTest: () -> Unit,
    onStopTest: () -> Unit,
    onOpenSniList: () -> Unit,
    onDismiss: () -> Unit,
    onApplyStrategyRun: (groupTitle: String, resolvedArgs: String, targetSni: String, message: String) -> Unit
) {
    val currentUsesSni = ByeDpiSettings.usesFakeSni(byeDpiArgs.ifBlank { ByeDpiSettings.DEFAULT_ARGS })
    val resultsListState = rememberLazyListState()
    val sniRankListState = rememberLazyListState()
    val isAnyBusy = testerRunning || testerSpeedTestingKey != null

    CompactModalDialog(
        title = "Тест стратегий ByeDPI",
        palette = palette,
        fillHeightFraction = 0.93f,
        onDismiss = {
            if (!isAnyBusy) onDismiss()
        },
        headerAction = {
            if (isAnyBusy) {
                Button(
                    onClick = onStopTest,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("■ Стоп", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            } else {
                Button(
                    onClick = onStartTest,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.success, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("▶ Запустить", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        },
        footer = {
            TextButton(onClick = onOpenSniList) {
                Text("Список SNI", fontSize = 12.sp, color = palette.primary)
            }
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Стратегии:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                listOf(
                    ByeDpiTestScope.CURRENT to "Текущая",
                    ByeDpiTestScope.ALL to "Все ($allStrategyCount)"
                ).forEach { (mode, label) ->
                    val active = testerScope == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable(enabled = !isAnyBusy) { onChangeScope(mode) }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) Color.White else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SNI:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                listOf(
                    ByeDpiTestSniMode.CURRENT to "Текущий",
                    ByeDpiTestSniMode.ENABLED to "Вкл ($enabledSniCount)",
                    ByeDpiTestSniMode.ALL to "Все ($sniListSize)"
                ).forEach { (mode, label) ->
                    val active = testerSniMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primarySoftBg else palette.editorBg)
                            .border(
                                width = if (active) 1.5.dp else 1.dp,
                                color = if (active) palette.primary else palette.border,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable(enabled = !isAnyBusy) { onChangeSniMode(mode) }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primary else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Опциональный финальный этап: замер скорости (YouTube + CDN) в 1 поток для Топ-N стратегий
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (testerSpeedTestEnabled) palette.primarySoftBg.copy(alpha = 0.55f) else palette.editorBg)
                    .border(
                        width = 1.dp,
                        color = if (testerSpeedTestEnabled) palette.primary.copy(alpha = 0.55f) else palette.border,
                        shape = RoundedCornerShape(7.dp)
                    )
                    .clickable(enabled = !isAnyBusy) { onToggleSpeedTestEnabled(!testerSpeedTestEnabled) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Checkbox(
                    checked = testerSpeedTestEnabled,
                    onCheckedChange = { if (!isAnyBusy) onToggleSpeedTestEnabled(it) },
                    enabled = !isAnyBusy,
                    colors = CheckboxDefaults.colors(
                        checkedColor = palette.primary,
                        uncheckedColor = palette.textMuted,
                        checkmarkColor = Color.White
                    ),
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Финальный тест скорости (YT + CDN)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (testerSpeedTestEnabled) palette.textPrimary else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (testerSpeedTestEnabled) {
                            val targetDesc = when {
                                testerScope == ByeDpiTestScope.CURRENT && testerSpeedTestTopN <= 0 -> "всех рабочих SNI"
                                testerScope == ByeDpiTestScope.CURRENT -> "Топ-$testerSpeedTestTopN SNI"
                                testerSpeedTestTopN <= 0 -> "всех рабочих"
                                else -> "Топ-$testerSpeedTestTopN"
                            }
                            "В 1 поток для $targetDesc · ловит ТСПУ-троттлинг"
                        } else {
                            "Только проверка доступности и отклика (мс)"
                        },
                        fontSize = 9.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (testerSpeedTestEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(3, 5, 10, 0).forEach { topCount ->
                            val picked = if (topCount == 0) testerSpeedTestTopN <= 0 else testerSpeedTestTopN == topCount
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (picked) palette.primary else palette.surface)
                                    .border(1.dp, if (picked) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable(enabled = !isAnyBusy) { onChangeSpeedTestTopN(topCount) }
                                    .padding(horizontal = 5.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (topCount == 0) "Все" else "Т$topCount",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (picked) palette.primaryContent else palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = buildString {
                    append("Проверок: $plannedRunsCount · Доменов: $testSitesCount · Потоков: ${ByeDpiSettings.TEST_PARALLEL_WORKERS}")
                    if (testerSpeedTestEnabled) {
                        val speedLabel = if (testerSpeedTestTopN <= 0) "Все" else "Топ-$testerSpeedTestTopN"
                        val sniSuffix = if (testerScope == ByeDpiTestScope.CURRENT) " SNI" else ""
                        append(" · Скорость: $speedLabel$sniSuffix")
                    }
                },
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted
            )
            if (testerScope == ByeDpiTestScope.CURRENT && testerSniMode != ByeDpiTestSniMode.CURRENT && !currentUsesSni) {
                Text(
                    text = "Текущая стратегия не использует -n (Fake SNI), поэтому проверится 1 раз. Для перебора SNI выберите «Все» или добавьте -n.",
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = palette.warning
                )
            }
            Text(
                text = testerCurrentLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (testerSpeedPhase || testerSpeedTestingKey != null) palette.success else palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isAnyBusy || testerProgressTotal > 0) {
                if (testerSpeedTestingKey != null && !testerRunning) {
                    LinearProgressIndicator(
                        color = palette.success,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(
                        progress = {
                            (testerProgressDone.toFloat() / testerProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        },
                        color = if (testerSpeedPhase) palette.success else palette.primary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (testerSniSummaries.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    listOf(
                        0 to "Стратегии (${testerGroupedResults.size})",
                        1 to "Рейтинг SNI (${testerSniSummaries.size})"
                    ).forEach { (tabIdx, label) ->
                        val selected = testerResultTab == tabIdx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) palette.primarySoftBg else palette.surfaceAlt.copy(alpha = 0.6f))
                                .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { onChangeResultTab(tabIdx) }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) palette.primary else palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (testerResultTab == 1 && testerSniSummaries.size > 1) {
                LazyColumn(
                    state = sniRankListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalLazyScrollbar(
                            state = sniRankListState,
                            thumbColor = palette.primary.copy(alpha = 0.6f),
                            trackColor = palette.divider.copy(alpha = 0.45f)
                        ),
                    contentPadding = PaddingValues(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(testerSniSummaries, key = { "sni_rank_${it.sni}" }) { item ->
                        val isEnabled = item.sni.lowercase() !in disabledSniSet
                        val scoreColor = when {
                            item.avgScorePercent >= 70 -> palette.success
                            item.avgScorePercent >= 35 -> palette.warning
                            else -> palette.danger
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isEnabled) palette.editorBg else palette.surfaceAlt.copy(alpha = 0.45f))
                                .border(1.dp, scoreColor.copy(alpha = if (isEnabled) 0.6f else 0.3f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = item.sni,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = if (!isEnabled) TextDecoration.LineThrough else TextDecoration.None,
                                    color = if (isEnabled) palette.textPrimary else palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val speedSuffix = if (item.avgSpeedMbps > 0.0) {
                                    " · ${String.format(Locale.US, "%.1f", item.avgSpeedMbps)} Мбит/с"
                                } else ""
                                Text(
                                    text = "Средний: ${item.avgScorePercent}% · Лучший: ${item.bestScorePercent}% · ${item.avgLatencyMs} мс$speedSuffix (${item.runsCount} т.)",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = scoreColor
                                )
                            }
                            Text(
                                text = if (isEnabled) "Вкл" else "Выкл",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isEnabled) palette.success else palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isEnabled) palette.successSoftBg else palette.dangerSoftBg)
                                    .border(
                                        width = 1.dp,
                                        color = (if (isEnabled) palette.success else palette.danger).copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable { onToggleSniEnabled(item.sni) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            } else {
                var requiredFilterSites by remember { mutableStateOf(emptySet<String>()) }
                val allTestedDomains = remember(testerGroupedResults) {
                    testerGroupedResults
                        .flatMap { grp -> grp.sniResults.flatMap { r -> r.siteResults.map { it.domain } } }
                        .distinct()
                }
                val filteredGroupedResults = remember(testerGroupedResults, requiredFilterSites) {
                    if (requiredFilterSites.isEmpty()) {
                        testerGroupedResults
                    } else {
                        testerGroupedResults.filter { grp ->
                            grp.sniResults.any { run ->
                                requiredFilterSites.all { reqDomain ->
                                    run.siteResults.any { s -> s.domain.equals(reqDomain, ignoreCase = true) && s.ok }
                                }
                            }
                        }.sortedWith(
                            compareByDescending<ByeDpiStrategyGroupResult> { it.bestResult.speedTest?.effectiveMbps ?: -1.0 }
                                .thenByDescending { it.bestResult.scorePercent }
                                .thenBy { grp ->
                                    val matchingRun = grp.sniResults.firstOrNull { run ->
                                        requiredFilterSites.all { reqDomain ->
                                            run.siteResults.any { s -> s.domain.equals(reqDomain, ignoreCase = true) && s.ok }
                                        }
                                    } ?: grp.bestResult
                                    val latencies = matchingRun.siteResults.filter { s ->
                                        requiredFilterSites.any { req -> req.equals(s.domain, ignoreCase = true) } && s.ok
                                    }.map { it.latencyMs }
                                    if (latencies.isNotEmpty()) latencies.average().toInt() else matchingRun.avgLatencyMs
                                }
                        )
                    }
                }
                if (allTestedDomains.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (requiredFilterSites.isEmpty()) {
                                    "Фильтр по сайтам (нажмите на интересующие):"
                                } else {
                                    "Фильтр (${requiredFilterSites.size} сайта) · подходят ${filteredGroupedResults.size} из ${testerGroupedResults.size}:"
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (requiredFilterSites.isNotEmpty()) {
                                Text(
                                    text = "Сбросить",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { requiredFilterSites = emptySet() }
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            allTestedDomains.forEach { domain ->
                                val isReq = domain in requiredFilterSites
                                val passCount = testerGroupedResults.count { grp ->
                                    grp.sniResults.any { run ->
                                        run.siteResults.any { s -> s.domain.equals(domain, ignoreCase = true) && s.ok }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (isReq) palette.primary else palette.surface)
                                        .border(
                                            width = 1.dp,
                                            color = if (isReq) palette.primary else palette.border,
                                            shape = RoundedCornerShape(5.dp)
                                        )
                                        .clickable {
                                            requiredFilterSites = if (isReq) {
                                                requiredFilterSites - domain
                                            } else {
                                                requiredFilterSites + domain
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "$domain ($passCount)",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isReq) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isReq) palette.primaryContent else if (passCount > 0) palette.textPrimary else palette.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
                LazyColumn(
                    state = resultsListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalLazyScrollbar(
                            state = resultsListState,
                            thumbColor = palette.primary.copy(alpha = 0.6f),
                            trackColor = palette.divider.copy(alpha = 0.45f)
                        ),
                    contentPadding = PaddingValues(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (testerGroupedResults.isEmpty() && !testerRunning) {
                        item(key = "tester_empty_hint") {
                            val speedHintTarget = if (testerSpeedTestTopN <= 0) {
                                "все рабочие стратегии/SNI"
                            } else {
                                "Топ-$testerSpeedTestTopN лучших стратегий (или SNI для текущей стратегии)"
                            }
                            Text(
                                text = "Нажмите «▶ Запустить» выше, чтобы проверить стратегии по $testSitesCount реальным доменам в ${ByeDpiSettings.TEST_PARALLEL_WORKERS} параллельных потоках. Если включён финальный тест скорости, $speedHintTarget дополнительно проверятся в 1 поток на реальную скорость YouTube + CDN и отсутствие ТСПУ-троттлинга.",
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = palette.textMuted,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    } else if (filteredGroupedResults.isEmpty() && requiredFilterSites.isNotEmpty()) {
                        item(key = "tester_filtered_empty") {
                            Text(
                                text = "Ни одна протестированная стратегия не прошла все выбранные сайты (${requiredFilterSites.joinToString(", ")}) одновременно. Снимите часть сайтов в фильтре выше.",
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = palette.warning,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                    items(filteredGroupedResults, key = { it.strategyKey }) { group ->
                        val best = group.bestResult
                        val isExpanded = testerExpandedKey == group.strategyKey || (testerScope == ByeDpiTestScope.CURRENT && filteredGroupedResults.size == 1)
                        val inspectedSni = testerSelectedSniByStrategy[group.strategyKey]
                        val inspectedRun = group.sniResults.firstOrNull { it.sni.equals(inspectedSni, ignoreCase = true) } ?: best
                        val isSpeedTestingThis = testerSpeedTestingKey == group.strategyKey
                        val scoreColor = when {
                            best.scorePercent >= 70 -> palette.success
                            best.scorePercent >= 35 -> palette.warning
                            else -> palette.danger
                        }
                        val speedInfo = best.speedTest
                        val speedColor = when {
                            speedInfo == null -> palette.textMuted
                            speedInfo.youtubeStalled || speedInfo.cdnStalled || !speedInfo.ok -> palette.danger
                            speedInfo.effectiveMbps >= 8.0 -> palette.success
                            speedInfo.effectiveMbps >= 2.0 -> palette.warning
                            else -> palette.danger
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.editorBg)
                                .border(
                                    width = if (isSpeedTestingThis) 1.5.dp else 1.dp,
                                    color = if (isSpeedTestingThis) palette.primary else scoreColor.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onToggleExpandedKey(group.strategyKey) }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = group.title,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${best.successCount}/${best.totalCount} (${best.scorePercent}%) · ${best.avgLatencyMs} мс",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scoreColor
                                    )
                                    if (isSpeedTestingThis) {
                                        Text(
                                            text = "⏳ Замер скорости YouTube + CDN...",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.primary
                                        )
                                    } else if (speedInfo != null) {
                                        Text(
                                            text = (if (speedInfo.youtubeStalled || !speedInfo.ok) "⚠ " else "⚡ ") + speedInfo.summaryLabel,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = speedColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (group.usesSni && best.sni.isNotBlank()) {
                                        val multiNote = if (group.sniResults.size > 1) " (лучший из ${group.sniResults.size})" else ""
                                        Text(
                                            text = "SNI: ${best.sni}$multiNote",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.primary
                                        )
                                    } else {
                                        Text(
                                            text = "Без Fake SNI (-n не используется)",
                                            fontSize = 10.sp,
                                            color = palette.textMuted
                                        )
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val applySni = if (group.usesSni && best.sni.isNotBlank()) best.sni else byeDpiSni
                                            val sniTag = if (group.usesSni && best.sni.isNotBlank()) ", SNI: ${best.sni}" else ""
                                            onApplyStrategyRun(
                                                group.title,
                                                best.resolvedArgs,
                                                applySni,
                                                "Применена «${group.title}» (${best.scorePercent}%$sniTag)"
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.primary,
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(26.dp)
                                    ) {
                                        Text("Применить", fontSize = 11.sp, color = Color.White)
                                    }
                                    if (!isAnyBusy && best.scorePercent > 0) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.surface)
                                                .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                .clickable { onRunSingleSpeedTest(group, inspectedRun) }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (inspectedRun.speedTest == null) "⚡ Скорость" else "↻ Скорость",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.primary
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = inspectedRun.resolvedArgs,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = if (isExpanded) 3 else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isExpanded) {
                                val inspectedSpeed = inspectedRun.speedTest
                                if (inspectedSpeed != null) {
                                    HorizontalDivider(color = palette.divider)
                                    val ytKb = inspectedSpeed.youtubeBytes / 1024L
                                    val cdnKb = inspectedSpeed.cdnBytes / 1024L
                                    val ytStr = if (inspectedSpeed.youtubeStalled) {
                                        "троттлинг/обрыв (${ytKb} КБ)"
                                    } else if (inspectedSpeed.youtubeMbps > 0.0) {
                                        "${String.format(Locale.US, "%.1f", inspectedSpeed.youtubeMbps)} Мбит/с (${ytKb} КБ)"
                                    } else {
                                        "недоступно (${ytKb} КБ)"
                                    }
                                    val cdnStr = if (inspectedSpeed.cdnStalled) {
                                        "троттлинг/обрыв (${cdnKb} КБ)"
                                    } else if (inspectedSpeed.cdnMbps > 0.0) {
                                        "${String.format(Locale.US, "%.1f", inspectedSpeed.cdnMbps)} Мбит/с (${cdnKb} КБ)"
                                    } else {
                                        "недоступно (${cdnKb} КБ)"
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(0.75.dp, palette.divider, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 7.dp, vertical = 5.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Замер скорости (1 поток):",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textSecondary
                                        )
                                        Text(
                                            text = "YouTube (base.js): $ytStr",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (inspectedSpeed.youtubeMbps >= 5.0 && !inspectedSpeed.youtubeStalled) palette.success else if (inspectedSpeed.youtubeStalled) palette.danger else palette.textPrimary
                                        )
                                        Text(
                                            text = "CDN (2 МБ): $cdnStr",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (inspectedSpeed.cdnMbps >= 5.0 && !inspectedSpeed.cdnStalled) palette.success else if (inspectedSpeed.cdnStalled) palette.danger else palette.textPrimary
                                        )
                                    }
                                }
                                if (group.sniResults.size > 1) {
                                    HorizontalDivider(color = palette.divider)
                                    Text(
                                        text = "Результаты по SNI (${group.sniResults.size}) — нажмите на SNI для деталей сайтов:",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        group.sniResults.forEach { sniRun ->
                                            val sniScoreColor = when {
                                                sniRun.scorePercent >= 70 -> palette.success
                                                sniRun.scorePercent >= 35 -> palette.warning
                                                else -> palette.danger
                                            }
                                            val isPicked = sniRun.sni.equals(inspectedRun.sni, ignoreCase = true)
                                            val sniEnabled = sniRun.sni.lowercase() !in disabledSniSet
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (isPicked) palette.primarySoftBg else palette.surface)
                                                    .border(
                                                        width = if (isPicked) 1.dp else 0.75.dp,
                                                        color = if (isPicked) palette.primary else palette.divider,
                                                        shape = RoundedCornerShape(6.dp)
                                                    )
                                                    .clickable { onSelectSniForStrategy(group.strategyKey, sniRun.sni) }
                                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Text(
                                                    text = sniRun.sni,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Medium,
                                                    textDecoration = if (!sniEnabled) TextDecoration.LineThrough else TextDecoration.None,
                                                    color = if (sniEnabled) palette.textPrimary else palette.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                val sniSpeedShort = sniRun.speedTest?.let { sp ->
                                                    if (sp.youtubeStalled) " · ⚠трот."
                                                    else if (sp.effectiveMbps > 0.0) " · ${String.format(Locale.US, "%.1f", sp.effectiveMbps)}Мб/с"
                                                    else ""
                                                } ?: ""
                                                Text(
                                                    text = "${sniRun.scorePercent}% (${sniRun.successCount}/${sniRun.totalCount}) · ${sniRun.avgLatencyMs}мс$sniSpeedShort",
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = sniScoreColor
                                                )
                                                Text(
                                                    text = if (sniEnabled) "Вкл" else "Выкл",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (sniEnabled) palette.success else palette.danger,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .border(0.75.dp, (if (sniEnabled) palette.success else palette.danger).copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                                        .clickable { onToggleSniEnabled(sniRun.sni) }
                                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                                Text(
                                                    text = "✓",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(palette.primary)
                                                        .clickable {
                                                            onApplyStrategyRun(
                                                                group.title,
                                                                sniRun.resolvedArgs,
                                                                sniRun.sni,
                                                                "Применена «${group.title}» (${sniRun.scorePercent}%, SNI: ${sniRun.sni})"
                                                            )
                                                        }
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (inspectedRun.siteResults.isNotEmpty()) {
                                    HorizontalDivider(color = palette.divider)
                                    if (group.usesSni && inspectedRun.sni.isNotBlank()) {
                                        Text(
                                            text = "Сайты для SNI: ${inspectedRun.sni} (${inspectedRun.successCount}/${inspectedRun.totalCount})",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textSecondary
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        inspectedRun.siteResults.forEach { site ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = (if (site.ok) "✓ " else "✗ ") + site.domain,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = if (site.ok) palette.success else palette.danger,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "${site.statusLabel} · ${site.latencyMs} мс",
                                                    fontSize = 10.sp,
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
    val previewGroup = if (pendingWdttIsFirst) {
        PwdttPrefs.DEFAULT_FIRST_GROUP_NAME
    } else if (previewName.isNotEmpty()) {
        "Proxy-$previewName"
    } else {
        "Proxy-..."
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
        title = if (pendingWdttIsFirst) "Настройка PWDTT" else "Новое подключение PWDTT",
        palette = palette,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                enabled = previewName.isNotEmpty() && parsedHashesList.isNotEmpty(),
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
                    placeholder = { Text("Например: PWDTT-2", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                text = "Прокси: ${previewName.ifEmpty { "..." }} · Группа: $previewGroup · 127.0.0.1:$previewPort",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.primary
            )
            OutlinedTextField(
                value = pendingWdttHashes,
                onValueChange = onHashesChange,
                label = { Text("VK-хеши или ссылки звонков (через запятую)", fontSize = 11.sp) },
                placeholder = { Text("https://vk.com/call/join/...", fontSize = 11.sp) },
                minLines = 1,
                maxLines = 3,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )
            if (parsedHashesList.isEmpty()) {
                Text(
                    text = "Для подключения через VK TURN нужен хотя бы один хеш звонка.",
                    fontSize = 11.sp,
                    color = palette.danger
                )
            }
        }
    }
}

@Composable
private fun DashboardEditPwdttModal(
    palette: MwPalette,
    editingProfile: PwdttProfile,
    editPwdttHashes: String,
    editPwdttObfs: String,
    editPwdttTurnTcp: Boolean,
    editPwdttWorkers: String,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onHashesChange: (String) -> Unit,
    onObfsChange: (String) -> Unit,
    onTurnTcpChange: (Boolean) -> Unit,
    onWorkersChange: (String) -> Unit,
    onToggleGroup: (String, Boolean) -> Unit,
    onEditGroup: (ProxyGroupYamlEntry) -> Unit,
    onCreateGroup: () -> Unit,
    onMutateRulesYaml: (String, String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (nextHashes: List<String>, workersNum: Int) -> Unit
) {
    val nextHashes = PwdttPrefs.parseHashesInput(editPwdttHashes)
    CompactModalDialog(
        title = "PWDTT: ${editingProfile.proxyName}",
        palette = palette,
        fillHeightFraction = 0.86f,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                enabled = nextHashes.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = {
                    val workersNum = editPwdttWorkers.toIntOrNull()?.coerceIn(9, 108) ?: 18
                    onSave(nextHashes, workersNum)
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
            OutlinedTextField(
                value = editPwdttHashes,
                onValueChange = onHashesChange,
                label = { Text("VK-хеши звонков (1..4, через запятую)", fontSize = 11.sp) },
                minLines = 2,
                maxLines = 4,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("audio" to "Audio (DTLS)", "video" to "Video (DTLS)").forEach { (modeKey, modeLabel) ->
                    val selected = editPwdttObfs == modeKey
                    OutlinedButton(
                        onClick = { onObfsChange(modeKey) },
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(containerColor = palette.primarySoftBg)
                        } else {
                            ButtonDefaults.outlinedButtonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text(
                            modeLabel,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) palette.primary else palette.textPrimary
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onTurnTcpChange(!editPwdttTurnTcp) }
                ) {
                    Checkbox(
                        checked = editPwdttTurnTcp,
                        onCheckedChange = onTurnTcpChange,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("TURN TCP", fontSize = 12.sp, color = palette.textPrimary)
                }
                OutlinedTextField(
                    value = editPwdttWorkers,
                    onValueChange = { onWorkersChange(it.filter { ch -> ch.isDigit() }.take(3)) },
                    singleLine = true,
                    label = { Text("Воркеры", fontSize = 10.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(96.dp)
                )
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
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    rulesYaml: String,
    onYamlChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onAutoGroupChange: (Boolean) -> Unit,
    onQuickFieldsChange: (name: String, type: String, server: String, port: String, builtYaml: String) -> Unit,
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
    CompactModalDialog(
        title = if (isCreating) "Создать прокси вручную" else "Редактировать: $proxyEditorOldName",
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
                            Text("⚙", fontSize = 13.sp, color = palette.primary)
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .clickable { onDeleteGroup(grp.name) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("✕", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.danger)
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
    onNameChange: (String) -> Unit,
    onTypeChange: (String) -> Unit,
    onMembersChange: (List<String>) -> Unit,
    onYamlChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onRawModeChange: (nextRaw: Boolean, syncedYaml: String) -> Unit,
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
        }
    }
}

@Composable
private fun DashboardDisableGroupRedirectModal(
    palette: MwPalette,
    disablingGroup: String,
    disableGroupRuleCount: Int,
    disableGroupSelectedTarget: String,
    disableGroupRememberBackup: Boolean,
    detailedProxyGroups: List<ProxyGroupYamlEntry>,
    onSelectTarget: (String) -> Unit,
    onRememberBackupChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (chosenTarget: String?) -> Unit
) {
    val candidateTargets = remember(detailedProxyGroups, disablingGroup) {
        buildList {
            detailedProxyGroups
                .filter { it.enabled && it.name != disablingGroup }
                .forEach { add(it.name) }
            add("DIRECT")
            add("REJECT")
            add("")
        }
    }
    CompactModalDialog(
        title = "Отключение группы: $disablingGroup",
        palette = palette,
        onDismiss = onDismiss,
        footer = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                onClick = { onConfirm(disableGroupSelectedTarget.ifBlank { null }) }
            ) {
                Text("Применить", color = Color.White)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                text = "Найдено активных правил с группой $disablingGroup: $disableGroupRuleCount. Выберите, куда перевести эти правила:",
                fontSize = 12.sp,
                color = palette.textPrimary
            )
            candidateTargets.forEach { target ->
                val isSelected = disableGroupSelectedTarget == target
                val label = if (target.isEmpty()) "Не менять правила (только закомментировать группу)" else target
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
                        text = "Запомнить исходные правила и предложить вернуть их при включении группы",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkedProxyGroupsPanel(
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
private fun ConnectionRulesPanel(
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
    onStartVpn: () -> Unit,
    onRestartVpn: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onMutateRulesAndSave: (String, String) -> Unit
) {
    var bannerText by remember { mutableStateOf("") }
    var proxyPickerApp by remember { mutableStateOf<DeviceAppItem?>(null) }
    var pendingQuickAdd by remember { mutableStateOf<PendingQuickAdd?>(null) }

    // Как только пользователь начинает прокручивать список — мгновенно прячем кнопку быстрого добавления
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && pendingQuickAdd != null) {
            pendingQuickAdd = null
        }
    }

    val appRuleStatuses = remember(rulesYaml) { extractAppRuleStatuses(rulesYaml) }

    val sortLabel = when (sortMode) {
        0 -> "А→Я"
        1 -> "Я→А"
        2 -> "★ А→Я"
        else -> "★ Я→А"
    }

    val filtered = remember(apps, search, showSystem, sortMode, appRuleStatuses) {
        val q = search.trim().lowercase()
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
                text = "Приложения (${filtered.size})",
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
                OutlinedButton(
                    onClick = {
                        pendingQuickAdd = null
                        onSortModeChange((sortMode + 1) % 4)
                    },
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(sortLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        pendingQuickAdd = null
                        onShowSystemChange(!showSystem)
                    },
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        if (showSystem) "Сист.: да" else "Сист.: нет",
                        fontSize = 11.sp,
                        color = palette.textPrimary,
                        maxLines = 1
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
                Text("Поиск по названию, пакету или UID...", fontSize = 12.sp, color = palette.textMuted)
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

        // Кнопка быстрого добавления или обновления существующего правила в 3. Правила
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
                        bannerText = "Обновлено в 3. Правила: ${quickAdd.packageName} → ${quickAdd.target}"
                    } else {
                        onMutateRulesAndSave(updatedYaml, "+ ${quickAdd.packageName}")
                        bannerText = "Добавлено в 3. Правила: ${quickAdd.packageName} → ${quickAdd.target}"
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
                        "↻ Обновить запись в 3. Правила (${quickAdd.packageName} → ${quickAdd.target})"
                    } else {
                        "+ Добавить в 3. Правила (${quickAdd.packageName} → ${quickAdd.target})"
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

        if (loading) {
            Text("Загрузка списка приложений...", fontSize = 12.sp, color = palette.textMuted)
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val ruleStatus = appRuleStatuses[app.packageName]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                if (ruleStatus != null) palette.primary.copy(alpha = 0.55f) else palette.border,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                if (pendingQuickAdd != null) pendingQuickAdd = null
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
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
                                                    "Правило включено: ${app.packageName} (${ruleStatus.target})"
                                                } else {
                                                    "Правило закомментировано: ${app.packageName}"
                                                }
                                            }
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = palette.primary,
                                            uncheckedColor = palette.textMuted,
                                            checkmarkColor = Color.White
                                        ),
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                if (ruleStatus != null) {
                                    val formattedTarget = formatProxyChainDisplay(ruleStatus.target)
                                    Text(
                                        text = if (ruleStatus.enabled) formattedTarget else "# $formattedTarget",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (ruleStatus.enabled) palette.success else palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                pendingQuickAdd = null
                                                proxyPickerApp = app
                                            }
                                            .padding(horizontal = 2.dp)
                                    )
                                }
                                Text("UID ${app.uid}", fontSize = 10.sp, color = palette.textMuted)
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

    val pickedApp = proxyPickerApp
    if (pickedApp != null) {
        val currentRuleTarget = appRuleStatuses[pickedApp.packageName]?.target.orEmpty()
        val appPickerCandidates = remember(proxyGroups) {
            (proxyGroups + listOf("DIRECT", "REJECT")).distinct()
        }
        ProxyChainPickerDialog(
            title = pickedApp.label,
            subtitle = pickedApp.packageName,
            candidates = appPickerCandidates,
            initialTarget = currentRuleTarget,
            palette = palette,
            onDismiss = { proxyPickerApp = null },
            onConfirm = { selectedTarget ->
                val (updatedYaml, updatedExisting) = upsertAppRuleInYaml(
                    rulesYaml = rulesYaml,
                    packageName = pickedApp.packageName,
                    target = selectedTarget
                )
                val prettyTarget = formatProxyChainDisplay(selectedTarget)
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
    onApplyVersionNow: (ConfigVersion) -> Unit,
    onRenameVersion: (ConfigVersion, String) -> Unit,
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
    var showResetConfirm by remember { mutableStateOf(false) }
    var renamingVersion by remember { mutableStateOf<ConfigVersion?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var deletingVersion by remember { mutableStateOf<ConfigVersion?>(null) }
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
        ensureEffectiveSectionExpanded(section)
        for (attempt in 0 until 14) {
            delay(25)
            val vp = viewportCoords ?: continue
            val fc = blockFieldCoords[section] ?: continue
            if (!vp.isAttached || !fc.isAttached) continue
            val layout = blockLayouts[section] ?: continue
            val text = when (section) {
                0 -> effBaseField.text
                1 -> effProxiesField.text
                else -> effRulesField.text
            }
            val fieldTopInViewport = vp.localPositionOf(fc, Offset.Zero).y
            val desiredYInViewport = (editorViewportHeightPx * 0.30f).coerceAtLeast(16f)
            if (text.isEmpty()) {
                val delta = fieldTopInViewport - desiredYInViewport
                val target = (activeScroll.value + delta).toInt().coerceIn(0, activeScroll.maxValue)
                activeScroll.animateScrollTo(target)
                return
            }
            if (layout.layoutInput.text.length != text.length) continue
            val safePos = charOffset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
            val line = layout.getLineForOffset(safePos)
            val lineTop = layout.getLineTop(line)
            val matchYInViewport = fieldTopInViewport + lineTop
            val delta = matchYInViewport - desiredYInViewport
            val target = (activeScroll.value + delta).toInt().coerceIn(0, activeScroll.maxValue)
            activeScroll.animateScrollTo(target)
            return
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
    val anyDirty = !isViewingDefault && (baseField.text != savedParts.base || proxiesField.text != savedParts.proxies || rulesField.text != savedParts.rules)
    val canSave = !isViewingDefault && anyDirty
    val canUndo = !isViewingDefault && undoCount > 0
    val canRedo = !isViewingDefault && redoCount > 0

    fun isSectionSearchable(sec: Int): Boolean {
        if (!searchExpandedOnly) return true
        return when (sec) {
            0 -> effExpanded0
            1 -> effExpanded1
            else -> effExpanded2
        }
    }

    // Глобальный поиск по блокам (с учётом галочки «Только развёрн.» и режима просмотра шаблона)
    val globalMatches = remember(
        effBaseField.text,
        effProxiesField.text,
        effRulesField.text,
        searchQuery,
        searchExpandedOnly,
        effExpanded0,
        effExpanded1,
        effExpanded2
    ) {
        if (searchQuery.isBlank()) {
            emptyList()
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
            val nextMatches = buildList {
                if (isSectionSearchable(0)) findAllMatches(effBaseField.text, q).forEach { add(GlobalMatch(0, it)) }
                if (isSectionSearchable(1)) findAllMatches(effProxiesField.text, q).forEach { add(GlobalMatch(1, it)) }
                if (isSectionSearchable(2)) findAllMatches(effRulesField.text, q).forEach { add(GlobalMatch(2, it)) }
            }
            if (nextMatches.isNotEmpty()) {
                val idx = if (isViewingDefault) {
                    0
                } else {
                    nextMatches.indexOfFirst { m ->
                        m.section > lastActiveSection ||
                            (m.section == lastActiveSection && m.range.start >= lastCursorOffset)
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
            val sec = lastActiveSection.coerceIn(0, 2)
            onEnsureSectionExpanded(sec)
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
        val idx = globalMatches.indexOfFirst { m ->
            m.section > lastActiveSection ||
                (m.section == lastActiveSection && m.range.start >= lastCursorOffset)
        }
        return if (idx >= 0) idx else 0
    }

    fun replaceActiveAndMove(direction: Int) {
        if (isViewingDefault) return
        val m = activeMatch ?: return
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
        val b = if (isSectionSearchable(0)) regex.replace(baseField.text, Regex.escapeReplacement(replaceQuery)) else baseField.text
        val p = if (isSectionSearchable(1)) regex.replace(proxiesField.text, Regex.escapeReplacement(replaceQuery)) else proxiesField.text
        val r = if (isSectionSearchable(2)) regex.replace(rulesField.text, Regex.escapeReplacement(replaceQuery)) else rulesField.text
        onBatchReplaceParts(b, p, r, lastActiveSection, lastCursorOffset)
        onActiveMatchIndexChange(0)
        showStatusBanner("Заменено совпадений: $count")
    }

    // В горизонтальной ориентации поиск всегда отображается на верхней панели
    val searchHighlightsActive = isLandscape || searchVisible

    val vt0 = remember(searchQuery, activeMatch, searchHighlightsActive, searchExpandedOnly, effExpanded0, undoRedoHighlight, isViewingDefault, palette.isDark) {
        val searchEnabled = searchHighlightsActive && (!searchExpandedOnly || effExpanded0)
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchEnabled) searchQuery else "",
            activeMatchRange = if (searchEnabled && activeMatch?.section == 0) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 0) undoRedoHighlight.range else null,
            isDark = palette.isDark
        )
    }
    val vt1 = remember(searchQuery, activeMatch, searchHighlightsActive, searchExpandedOnly, effExpanded1, undoRedoHighlight, isViewingDefault, palette.isDark) {
        val searchEnabled = searchHighlightsActive && (!searchExpandedOnly || effExpanded1)
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchEnabled) searchQuery else "",
            activeMatchRange = if (searchEnabled && activeMatch?.section == 1) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 1) undoRedoHighlight.range else null,
            isDark = palette.isDark
        )
    }
    val vt2 = remember(searchQuery, activeMatch, searchHighlightsActive, searchExpandedOnly, effExpanded2, undoRedoHighlight, isViewingDefault, palette.isDark) {
        val searchEnabled = searchHighlightsActive && (!searchExpandedOnly || effExpanded2)
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchEnabled) searchQuery else "",
            activeMatchRange = if (searchEnabled && activeMatch?.section == 2) activeMatch.range else null,
            changeHighlightRange = if (!isViewingDefault && undoRedoHighlight?.section == 2) undoRedoHighlight.range else null,
            isDark = palette.isDark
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
        if (isLandscape) {
            // ГОРИЗОНТАЛЬНАЯ ВЕРСТКА: все кнопки + панель «Найти» всегда в ОДНОЙ компактной верхней строке
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactToolButton(
                    enabled = canSave,
                    filled = true,
                    onClick = {
                        onSaveNow()
                        showStatusBanner("Сохранено в config.yaml и историю версий")
                    },
                    palette = palette,
                    horizontalPadDp = 0,
                    modifier = Modifier.width(34.dp)
                ) {
                    SaveFloppyIcon(tint = if (canSave) Color.White else palette.textMuted, modifier = Modifier.size(15.dp))
                }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    onClick = { onToggleComment() },
                    palette = palette,
                    horizontalPadDp = 0,
                    modifier = Modifier.width(28.dp)
                ) {
                    Text("#", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (!isViewingDefault) palette.textPrimary else palette.textMuted)
                }

                CompactToolButton(
                    enabled = canUndo,
                    onClick = { onUndo() },
                    palette = palette,
                    horizontalPadDp = 5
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
                    horizontalPadDp = 5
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
                    modifier = Modifier.width(26.dp)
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
                    modifier = Modifier.width(26.dp)
                ) { Text("▼", fontSize = 10.sp, color = if (globalMatches.isNotEmpty()) palette.textPrimary else palette.textMuted) }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    active = !isViewingDefault && replaceVisible,
                    onClick = { onReplaceVisibleChange(!replaceVisible) },
                    palette = palette,
                    horizontalPadDp = 5
                ) {
                    Text(
                        text = "Зам.",
                        fontSize = 10.sp,
                        fontWeight = if (!isViewingDefault && replaceVisible) FontWeight.SemiBold else FontWeight.Normal,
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
                    horizontalPadDp = 5
                ) {
                    Text(
                        text = "Разв.",
                        fontSize = 10.sp,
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

                Box {
                    CompactToolButton(
                        onClick = { overflowMenuOpen = true },
                        palette = palette,
                        horizontalPadDp = 0,
                        modifier = Modifier.width(28.dp)
                    ) {
                        Text("⋮", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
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
                            DropdownMenuItem(
                                text = { Text("Посмотреть стандартный конфиг", fontSize = 13.sp) },
                                onClick = {
                                    overflowMenuOpen = false
                                    enterDefaultPreview()
                                }
                            )
                        }
                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Шрифт", fontSize = 13.sp, color = palette.textPrimary)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surfaceAlt)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .clickable(enabled = editorFontSizeSp > 8) {
                                            onEditorFontSizeChange((editorFontSizeSp - 1).coerceIn(8, 28))
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "−",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (editorFontSizeSp > 8) palette.textPrimary else palette.textMuted
                                    )
                                }
                                Text(
                                    text = "$editorFontSizeSp",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.primary
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surfaceAlt)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .clickable(enabled = editorFontSizeSp < 28) {
                                            onEditorFontSizeChange((editorFontSizeSp + 1).coerceIn(8, 28))
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "+",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (editorFontSizeSp < 28) palette.textPrimary else palette.textMuted
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "История версий (${versions.size})",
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
            // ВЕРТИКАЛЬНАЯ ВЕРСТКА: компактная панель инструментов (один ряд 34dp: Сохранить | # | Поиск | ↶ | ↷ | ⌨ | ⋮)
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
                    onClick = {
                        onSaveNow()
                        showStatusBanner("Сохранено в config.yaml и историю версий")
                    },
                    palette = palette,
                    modifier = Modifier.width(40.dp)
                ) {
                    SaveFloppyIcon(tint = if (canSave) Color.White else palette.textMuted)
                }

                CompactToolButton(
                    enabled = !isViewingDefault,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    onClick = { onToggleComment() },
                    palette = palette,
                    modifier = Modifier.width(34.dp)
                ) {
                    Text("#", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (!isViewingDefault) palette.textPrimary else palette.textMuted)
                }

                CompactToolButton(
                    active = searchVisible,
                    heightDp = 34,
                    horizontalPadDp = 0,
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
                    modifier = Modifier.width(34.dp)
                ) {
                    SearchLensIcon(tint = if (searchVisible) palette.primary else palette.textPrimary)
                }

                CompactToolButton(
                    enabled = canUndo,
                    heightDp = 34,
                    horizontalPadDp = 4,
                    onClick = { onUndo() },
                    palette = palette,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "↶$undoCount",
                        fontSize = 12.sp,
                        color = if (canUndo) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    enabled = canRedo,
                    heightDp = 34,
                    horizontalPadDp = 4,
                    onClick = { onRedo() },
                    palette = palette,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "↷$redoCount",
                        fontSize = 12.sp,
                        color = if (canRedo) palette.textPrimary else palette.textMuted,
                        maxLines = 1
                    )
                }

                CompactToolButton(
                    enabled = !isViewingDefault || isImeVisible,
                    active = isImeVisible,
                    heightDp = 34,
                    horizontalPadDp = 0,
                    onClick = { toggleKeyboard() },
                    palette = palette,
                    modifier = Modifier.width(34.dp)
                ) {
                    Text(
                        "⌨",
                        fontSize = 14.sp,
                        color = when {
                            isImeVisible -> palette.primary
                            isViewingDefault -> palette.textMuted
                            else -> palette.textPrimary
                        }
                    )
                }

                Box {
                    CompactToolButton(
                        heightDp = 34,
                        horizontalPadDp = 0,
                        onClick = { overflowMenuOpen = true },
                        palette = palette,
                        modifier = Modifier.width(32.dp)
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
                            DropdownMenuItem(
                                text = { Text("Посмотреть стандартный конфиг", fontSize = 13.sp) },
                                onClick = {
                                    overflowMenuOpen = false
                                    enterDefaultPreview()
                                }
                            )
                        }
                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Шрифт", fontSize = 13.sp, color = palette.textPrimary)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surfaceAlt)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .clickable(enabled = editorFontSizeSp > 8) {
                                            onEditorFontSizeChange((editorFontSizeSp - 1).coerceIn(8, 28))
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "−",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (editorFontSizeSp > 8) palette.textPrimary else palette.textMuted
                                    )
                                }
                                Text(
                                    text = "$editorFontSizeSp",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.primary
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.surfaceAlt)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .clickable(enabled = editorFontSizeSp < 28) {
                                            onEditorFontSizeChange((editorFontSizeSp + 1).coerceIn(8, 28))
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "+",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (editorFontSizeSp < 28) palette.textPrimary else palette.textMuted
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "История версий (${versions.size})",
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(palette.editorBg, RoundedCornerShape(8.dp))
                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                .onGloballyPositioned { viewportCoords = it }
                .onSizeChanged { editorViewportHeightPx = it.height }
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides noBringIntoViewSpec) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(activeScroll)
                ) {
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

                    Spacer(modifier = Modifier.height(28.dp))
                }
            }

            // Инлайн-подсказка вариантов для 1-го и 3-го аргументов правил в секции «3. Группы и правила»
            val activeRuleArg = remember(isViewingDefault, rulesFieldFocused, effExpanded2, rulesField) {
                if (isViewingDefault || !rulesFieldFocused || !effExpanded2 || !rulesField.selection.collapsed) {
                    null
                } else {
                    detectRuleArgumentContext(rulesField.text, rulesField.selection.start)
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
                "${rulesField.selection.start}:${it.lineStart}:${it.argIndex}:${it.currentToken}"
            }
            val rulesCoords = rulesFieldCoordsState
            val rulesLayout = rulesTextLayoutState
            val vpCoords = viewportCoords
            val scrollVal = activeScroll.value

            val cursorWindowMetrics = remember(
                activeRuleArg,
                rulesField.selection.start,
                rulesField.text.length,
                rulesCoords,
                rulesLayout,
                vpCoords,
                scrollVal
            ) {
                if (activeRuleArg == null || rulesCoords == null || !rulesCoords.isAttached || rulesLayout == null) {
                    null
                } else if (rulesLayout.layoutInput.text.length != rulesField.text.length) {
                    null
                } else {
                    val safeCursor = rulesField.selection.start.coerceIn(0, rulesField.text.length)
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
                            val src = rulesField.text
                            if (activeRuleArg.tokenStart in 0..src.length &&
                                activeRuleArg.tokenEnd in activeRuleArg.tokenStart..src.length
                            ) {
                                val nextText = src.substring(0, activeRuleArg.tokenStart) +
                                    replacement +
                                    src.substring(activeRuleArg.tokenEnd)
                                val nextCursor = activeRuleArg.tokenStart + replacement.length
                                dismissedRuleAnchorKey = "$nextCursor:${activeRuleArg.lineStart}:${activeRuleArg.argIndex}:$replacement"
                                onFieldChange(
                                    2,
                                    TextFieldValue(nextText, TextRange(nextCursor)),
                                    true
                                )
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
                val src = rulesField.text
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
                        onFieldChange(2, TextFieldValue(updated, TextRange(newCursor)), true)
                        showStatusBanner("Правило обновлено: ${formatProxyChainDisplay(selectedTarget)}")
                    }
                } else {
                    val safeCursor = rulesField.selection.start.coerceIn(0, src.length)
                    val nextText = src.substring(0, safeCursor) + selectedTarget + src.substring(safeCursor)
                    val nextCursor = safeCursor + selectedTarget.length
                    onFieldChange(2, TextFieldValue(nextText, TextRange(nextCursor)), true)
                    showStatusBanner("Вставлено: ${formatProxyChainDisplay(selectedTarget)}")
                }
            }
        )
    }

    // Обновлённый диалог «История версий» (Именованные: без лимита, Авто: до 20 новых)
    if (showHistoryDialog) {
        var historyFilter by remember { mutableIntStateOf(0) } // 0: Все, 1: ★ Именованные, 2: Авто
        val namedCount = versions.count { it.isNamed }
        val unnamedCount = versions.size - namedCount
        val shownVersions = when (historyFilter) {
            1 -> versions.filter { it.isNamed }
            2 -> versions.filter { !it.isNamed }
            else -> versions
        }

        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("История версий", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Именованные — без лимита · Авто — до ${ConfigHistoryManager.MAX_UNNAMED_VERSIONS}",
                        fontSize = 11.sp,
                        color = palette.textMuted
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Вкладки фильтрации
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val tabs = listOf(
                            0 to "Все (${versions.size})",
                            1 to "★ Имя ($namedCount)",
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
                                .fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            shownVersions.forEach { version ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                                        .border(
                                            1.dp,
                                            if (version.isNamed) palette.primary.copy(alpha = 0.6f) else palette.border,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (version.isNamed) "★ ${version.note}" else version.formattedTime,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (version.isNamed) palette.primary else palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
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

                                    Text(
                                        text = if (version.isNamed) {
                                            "${version.formattedTime} · ${version.lineCount} стр. · ${version.sizeBytes / 1024} КБ"
                                        } else {
                                            "${version.note} · ${version.lineCount} стр. · ${version.sizeBytes / 1024} КБ"
                                        },
                                        fontSize = 11.sp,
                                        color = palette.textMuted
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                renamingVersion = version
                                                renameDraft = if (version.isNamed) version.note else ""
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) { Text("✎ Имя", fontSize = 11.sp, color = palette.textPrimary) }

                                        OutlinedButton(
                                            onClick = {
                                                onLoadVersionToDraft(version)
                                                showHistoryDialog = false
                                                showStatusBanner("Загружено в редактор: ${version.note}")
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) { Text("В редактор", fontSize = 11.sp, color = palette.textPrimary) }

                                        Button(
                                            onClick = {
                                                onApplyVersionNow(version)
                                                showHistoryDialog = false
                                                showStatusBanner("Применена версия: ${version.note}")
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.primary,
                                                contentColor = Color.White
                                            ),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(30.dp)
                                        ) { Text("Применить", fontSize = 11.sp, color = Color.White, maxLines = 1) }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("Закрыть") }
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
    var selectedHops by remember(anchorKey) {
        mutableStateOf(if (isChainMode) parseProxyChainHops(activeRuleArg.currentToken) else emptyList())
    }
    val allOptions = remember(suggestions, activeRuleArg.currentToken, isChainMode) {
        if (!isChainMode) suggestions
        else (suggestions + parseProxyChainHops(activeRuleArg.currentToken)).filter { it.isNotBlank() }.distinct()
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.6f)),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .width(if (isChainMode) 226.dp else 184.dp)
                .heightIn(max = if (isChainMode) 280.dp else 216.dp)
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
                    text = if (isChainMode) "Прокси / Цепочка" else "Тип правила",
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
            if (isChainMode && selectedHops.isNotEmpty()) {
                Text(
                    text = selectedHops.mapIndexed { idx, h -> "${idx + 1}.$h" }.joinToString(" → "),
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
                                onApplyReplacement(selectedHops.joinToString(","))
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
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = (if (expanded) "▼ " else "▶ ") + title + (if (isDirty) " *" else ""),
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
    onLogsSubTabChange: (Int) -> Unit,
    listState: LazyListState,
    topologyListState: LazyListState,
    usageScrollState: ScrollState,
    topologyGraphExpanded: Boolean,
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

    // Живой опрос mihomo (1с) работает только когда открыты «Топология» или «Использование» и VPN запущен
    LaunchedEffect(state.running, logsSubTab, monitorPaused) {
        if (logsSubTab == 0) return@LaunchedEffect
        if (!state.running) {
            MihomoMonitor.onVpnStopped()
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) { MihomoMonitor.pollOnce() }
        while (!monitorPaused && state.running) {
            delay(1_000L)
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
                .background(palette.surface, RoundedCornerShape(9.dp))
                .border(1.dp, palette.border, RoundedCornerShape(9.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val tabItems = listOf(
                0 to "Журнал (${state.logs.size})",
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
                        .background(if (selected) palette.primary else Color.Transparent)
                        .clickable { onLogsSubTabChange(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.primaryContent else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (logsSubTab) {
            0 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Журнал (${state.logs.size}/${state.maxLogs})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val raw = state.logs.joinToString("\n") { "${it.time} [${it.level}] [${it.tag}] ${it.message}" }
                                onCopyLogs(raw)
                                banner = "Логи скопированы (${state.logs.size} строк)"
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) { Text("Копировать", fontSize = 12.sp, color = palette.textPrimary) }

                        OutlinedButton(
                            onClick = {
                                CoreState.clearLogs()
                                banner = "Журнал очищен"
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) { Text("Очистить", fontSize = 12.sp, color = palette.textPrimary) }

                        Box {
                            OutlinedButton(
                                onClick = { menuOpen = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("⋮", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) }

                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false }
                            ) {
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
                }

                if (banner.isNotEmpty()) {
                    Text(banner, fontSize = 11.sp, color = palette.success)
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(state.logs) { item ->
                        Text(
                            text = "${item.time} [${item.level}] [${item.tag}] ${item.message}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = when (item.level) {
                                "ERROR" -> palette.danger
                                "WARN" -> palette.warning
                                else -> palette.textSecondary
                            }
                        )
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
