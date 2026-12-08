package ru.mwar.extendedroutes.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.AWTEvent
import java.awt.Component
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

private fun loadDesktopFontFamily(
    candidates: List<List<Pair<String, FontWeight>>>,
    fallback: FontFamily
): FontFamily {
    for (group in candidates) {
        val loaded = group.mapNotNull { (path, weight) ->
            val f = File(path)
            if (f.exists() && f.isFile && f.canRead()) {
                runCatching { Font(file = f, weight = weight) }.getOrNull()
            } else null
        }
        if (loaded.isNotEmpty()) return FontFamily(loaded)
    }
    return fallback
}

val DesktopSansFont: FontFamily by lazy {
    val winFonts = System.getenv("WINDIR")?.takeIf { it.isNotBlank() }?.replace('\\', '/')
        ?.let { "$it/Fonts" } ?: "C:/Windows/Fonts"
    loadDesktopFontFamily(
        candidates = listOf(
            // Windows native Segoe UI (Regular + Semibold + Bold — чёткий хинтинг без синтетического мыла)
            listOf(
                "$winFonts/segoeui.ttf" to FontWeight.Normal,
                "$winFonts/seguisb.ttf" to FontWeight.Medium,
                "$winFonts/seguisb.ttf" to FontWeight.SemiBold,
                "$winFonts/segoeuib.ttf" to FontWeight.Bold
            ),
            // Linux Inter / Ubuntu / Noto Sans / DejaVu Sans
            listOf(
                "/usr/share/fonts/truetype/inter/Inter-Regular.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/inter/Inter-Medium.ttf" to FontWeight.Medium,
                "/usr/share/fonts/truetype/inter/Inter-SemiBold.ttf" to FontWeight.SemiBold,
                "/usr/share/fonts/truetype/inter/Inter-Bold.ttf" to FontWeight.Bold
            ),
            listOf(
                "/usr/share/fonts/truetype/ubuntu/Ubuntu-R.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/ubuntu/Ubuntu-M.ttf" to FontWeight.Medium,
                "/usr/share/fonts/truetype/ubuntu/Ubuntu-M.ttf" to FontWeight.SemiBold,
                "/usr/share/fonts/truetype/ubuntu/Ubuntu-B.ttf" to FontWeight.Bold
            ),
            listOf(
                "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/noto/NotoSans-Medium.ttf" to FontWeight.Medium,
                "/usr/share/fonts/truetype/noto/NotoSans-SemiBold.ttf" to FontWeight.SemiBold,
                "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf" to FontWeight.Bold
            ),
            listOf(
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" to FontWeight.SemiBold,
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" to FontWeight.Bold
            )
        ),
        fallback = FontFamily.SansSerif
    )
}

val DesktopMonoFont: FontFamily by lazy {
    val winFonts = System.getenv("WINDIR")?.takeIf { it.isNotBlank() }?.replace('\\', '/')
        ?.let { "$it/Fonts" } ?: "C:/Windows/Fonts"
    loadDesktopFontFamily(
        candidates = listOf(
            listOf(
                "$winFonts/CascadiaMono.ttf" to FontWeight.Normal,
                "$winFonts/CascadiaMono.ttf" to FontWeight.Medium
            ),
            listOf(
                "$winFonts/consola.ttf" to FontWeight.Normal,
                "$winFonts/consola.ttf" to FontWeight.Medium,
                "$winFonts/consolab.ttf" to FontWeight.SemiBold,
                "$winFonts/consolab.ttf" to FontWeight.Bold
            ),
            listOf(
                "/usr/share/fonts/truetype/jetbrains-mono/JetBrainsMono-Regular.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/jetbrains-mono/JetBrainsMono-Bold.ttf" to FontWeight.Bold
            ),
            listOf(
                "/usr/share/fonts/truetype/ubuntu/UbuntuMono-R.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/ubuntu/UbuntuMono-B.ttf" to FontWeight.Bold
            ),
            listOf(
                "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf" to FontWeight.Normal,
                "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf" to FontWeight.Bold
            )
        ),
        fallback = FontFamily.Monospace
    )
}

val DesktopTypography: Typography by lazy {
    val base = Typography()
    fun TextStyle.withSans(): TextStyle = copy(fontFamily = DesktopSansFont, letterSpacing = 0.sp)
    Typography(
        displayLarge = base.displayLarge.withSans(),
        displayMedium = base.displayMedium.withSans(),
        displaySmall = base.displaySmall.withSans(),
        headlineLarge = base.headlineLarge.withSans(),
        headlineMedium = base.headlineMedium.withSans(),
        headlineSmall = base.headlineSmall.withSans(),
        titleLarge = base.titleLarge.withSans(),
        titleMedium = base.titleMedium.withSans(),
        titleSmall = base.titleSmall.withSans(),
        bodyLarge = base.bodyLarge.withSans().copy(fontSize = 13.5.sp, lineHeight = 19.sp),
        bodyMedium = base.bodyMedium.withSans().copy(fontSize = 12.5.sp, lineHeight = 17.sp),
        bodySmall = base.bodySmall.withSans().copy(fontSize = 11.5.sp, lineHeight = 15.sp),
        labelLarge = base.labelLarge.withSans().copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.withSans().copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.withSans().copy(fontSize = 10.sp, fontWeight = FontWeight.Medium)
    )
}

data class DesktopPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primary: Color,
    val primaryContent: Color,
    val primarySoftBg: Color,
    val primarySoftText: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val editorBg: Color
)

data class DesktopAccentPreset(val label: String, val hex: String)

val DESKTOP_ACCENT_PRESETS = listOf(
    DesktopAccentPreset("Синий", "#2563EB"),
    DesktopAccentPreset("Изумруд", "#059669"),
    DesktopAccentPreset("Фиолет", "#7C3AED"),
    DesktopAccentPreset("Розовый", "#DB2777"),
    DesktopAccentPreset("Янтарь", "#D97706"),
    DesktopAccentPreset("Бирюза", "#0891B2"),
    DesktopAccentPreset("Красный", "#DC2626"),
    DesktopAccentPreset("Моно", "#52525B")
)

fun parseHexColor(hex: String, fallback: Color = Color(0xFF2563EB)): Color {
    val clean = hex.trim().removePrefix("#")
    val norm = when (clean.length) {
        3 -> buildString { clean.forEach { append(it); append(it) } }
        6 -> clean
        else -> return fallback
    }
    return runCatching {
        Color(0xFF000000L or norm.toLong(16))
    }.getOrDefault(fallback)
}

fun hexToHsv(hex: String): Triple<Float, Float, Float> {
    val c = parseHexColor(hex)
    val r = c.red
    val g = c.green
    val b = c.blue
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val h = when {
        delta < 0.0001f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val s = if (cMax < 0.0001f) 0f else (delta / cMax) * 100f
    val v = cMax * 100f
    return Triple(h.coerceIn(0f, 360f), s.coerceIn(0f, 100f), v.coerceIn(0f, 100f))
}

fun hsvToHex(h: Float, sPct: Float, vPct: Float): String {
    val hue = h.coerceIn(0f, 360f) % 360f
    val s = (sPct.coerceIn(0f, 100f)) / 100f
    val v = (vPct.coerceIn(0f, 100f)) / 100f
    val c = v * s
    val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
}

fun buildDesktopPalette(
    isDark: Boolean,
    accentHex: String,
    buttonsStrength: Int,
    surfacesStrength: Int
): DesktopPalette {
    val seed = parseHexColor(accentHex)
    val bFrac = (buttonsStrength.coerceIn(0, 100)) / 100f
    val sFrac = (surfacesStrength.coerceIn(0, 100)) / 100f

    val neutralBtn = if (isDark) Color(0xFFD4D4D8) else Color(0xFF27272A)
    val primary = lerp(neutralBtn, seed, bFrac)
    val primaryContent = if (primary.luminance() > 0.52f) Color(0xFF09090B) else Color.White

    val baseBg = if (isDark) Color(0xFF0A0A0D) else Color(0xFFF3F4F6)
    val baseSurface = if (isDark) Color(0xFF131317) else Color(0xFFFFFFFF)
    val baseElevated = if (isDark) Color(0xFF1B1B21) else Color(0xFFF8FAFC)
    val baseEditor = if (isDark) Color(0xFF0E0E12) else Color(0xFFF1F5F9)
    val baseBorder = if (isDark) Color(0xFF27272E) else Color(0xFFD1D5DB)
    val baseDivider = if (isDark) Color(0xFF1F1F26) else Color(0xFFE5E7EB)

    val bg = lerp(baseBg, seed, sFrac * (if (isDark) 0.14f else 0.08f))
    val surface = lerp(baseSurface, seed, sFrac * (if (isDark) 0.20f else 0.10f))
    val surfaceElevated = lerp(baseElevated, seed, sFrac * (if (isDark) 0.25f else 0.14f))
    val editorBg = lerp(baseEditor, seed, sFrac * (if (isDark) 0.16f else 0.07f))
    val border = lerp(baseBorder, seed, sFrac * 0.50f)
    val divider = lerp(baseDivider, seed, sFrac * 0.32f)

    val softBg = lerp(surface, primary, if (isDark) 0.20f else 0.13f)
    val softText = if (isDark) lerp(Color.White, primary, 0.45f) else lerp(Color(0xFF111827), primary, 0.72f)

    return DesktopPalette(
        isDark = isDark,
        bg = bg,
        surface = surface,
        surfaceElevated = surfaceElevated,
        border = border,
        divider = divider,
        textPrimary = if (isDark) Color(0xFFF4F4F5) else Color(0xFF111827),
        textSecondary = if (isDark) Color(0xFFB4B4BD) else Color(0xFF374151),
        textMuted = if (isDark) Color(0xFF82828E) else Color(0xFF6B7280),
        primary = primary,
        primaryContent = primaryContent,
        primarySoftBg = softBg,
        primarySoftText = softText,
        success = if (isDark) Color(0xFF34D399) else Color(0xFF059669),
        warning = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706),
        danger = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
        editorBg = editorBg
    )
}

val LocalDesktopPalette = compositionLocalOf {
    buildDesktopPalette(isDark = true, accentHex = "#2563EB", buttonsStrength = 85, surfacesStrength = 55)
}

// Компактные десктопные элементы управления (заменяют раздутые 40-48dp пилюли Material3)
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(7.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalDesktopPalette.current
    val bg = if (enabled) palette.primary else palette.surfaceElevated
    val fg = if (enabled) palette.primaryContent else palette.textMuted
    val borderCol = if (enabled) palette.primary.copy(alpha = 0.88f) else palette.border
    Box(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, borderCol, shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fg,
            LocalTextStyle provides DesktopTypography.labelMedium.copy(
                color = fg,
                fontWeight = FontWeight.SemiBold
            )
        ) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(7.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalDesktopPalette.current
    val bg = if (enabled) palette.surfaceElevated else palette.surface.copy(alpha = 0.6f)
    val fg = if (enabled) palette.textPrimary else palette.textMuted
    val borderCol = if (enabled) palette.border else palette.divider
    Box(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, borderCol, shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fg,
            LocalTextStyle provides DesktopTypography.labelMedium.copy(
                color = fg,
                fontWeight = FontWeight.Medium
            )
        ) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(6.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalDesktopPalette.current
    val fg = if (enabled) palette.primarySoftText else palette.textMuted
    Box(
        modifier = modifier
            .heightIn(min = 24.dp)
            .clip(shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fg,
            LocalTextStyle provides DesktopTypography.labelMedium.copy(
                color = fg,
                fontWeight = FontWeight.Medium
            )
        ) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalDesktopPalette.current
    val bg = when {
        !enabled -> palette.editorBg
        checked -> palette.primary
        else -> palette.editorBg
    }
    val borderCol = when {
        !enabled -> palette.divider
        checked -> palette.primary
        else -> palette.border
    }
    Box(
        modifier = modifier
            .padding(end = 6.dp)
            .size(16.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.dp, borderCol, RoundedCornerShape(4.dp))
            .then(
                if (enabled && onCheckedChange != null) {
                    Modifier.clickable { onCheckedChange(!checked) }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Text(
                text = "✓",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) palette.primaryContent else palette.textMuted
            )
        }
    }
}

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalDesktopPalette.current
    val trackColor = when {
        !enabled -> palette.editorBg
        checked -> palette.primary
        else -> palette.editorBg
    }
    val borderColor = when {
        !enabled -> palette.divider
        checked -> palette.primary
        else -> palette.border
    }
    val thumbColor = when {
        !enabled -> palette.textMuted
        checked -> palette.primaryContent
        else -> palette.textSecondary
    }
    Box(
        modifier = modifier
            .width(34.dp)
            .height(19.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(trackColor, RoundedCornerShape(10.dp))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .then(
                if (enabled && onCheckedChange != null) {
                    Modifier.clickable { onCheckedChange(!checked) }
                } else Modifier
            )
            .padding(horizontal = 2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(13.dp)
                .clip(CircleShape)
                .background(thumbColor, CircleShape)
        )
    }
}

@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val palette = LocalDesktopPalette.current
    val resolvedStyle = textStyle.merge(
        TextStyle(
            color = if (enabled) palette.textPrimary else palette.textMuted,
            fontSize = if (textStyle.fontSize == TextUnit.Unspecified) 11.5.sp else textStyle.fontSize,
            fontFamily = textStyle.fontFamily ?: DesktopSansFont
        )
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = resolvedStyle,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(palette.primary),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (singleLine && minLines <= 1) (if (label != null) 34.dp else 28.dp) else (minLines * 18 + 12).dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (enabled) palette.editorBg else palette.surface, RoundedCornerShape(7.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                    .padding(horizontal = 9.dp, vertical = if (label != null) 4.dp else 6.dp),
                contentAlignment = if (singleLine && minLines <= 1 && label == null) Alignment.CenterStart else Alignment.TopStart
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    if (label != null) {
                        CompositionLocalProvider(
                            LocalContentColor provides palette.textMuted,
                            LocalTextStyle provides DesktopTypography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                lineHeight = 11.sp,
                                color = palette.textMuted,
                                fontWeight = FontWeight.Medium
                            )
                        ) {
                            label()
                        }
                    }
                    Box {
                        if (value.isEmpty() && placeholder != null) {
                            CompositionLocalProvider(
                                LocalContentColor provides palette.textMuted,
                                LocalTextStyle provides resolvedStyle.copy(color = palette.textMuted)
                            ) {
                                placeholder()
                            }
                        }
                        innerTextField()
                    }
                }
            }
        }
    )
}

class DesktopYamlVisualTransformation(
    private val palette: DesktopPalette,
    private val searchQuery: String = "",
    private val activeMatchRange: IntRange? = null
) : VisualTransformation {
    private val topSectionKeys = setOf(
        "proxies", "proxy-groups", "rules", "dns", "tun", "sniffer",
        "mixed-port", "port", "socks-port", "mode", "log-level", "ipv6",
        "allow-lan", "bind-address", "external-controller", "unified-delay", "tcp-concurrent"
    )
    private val ruleKeywords = listOf(
        "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN", "PROCESS-NAME", "PROCESS-PATH",
        "IP-CIDR", "IP-CIDR6", "GEOIP", "GEOSITE", "DST-PORT", "SRC-PORT", "MATCH"
    )
    private val targetKeywords = setOf(
        "DIRECT", "REJECT", "GLOBAL", "PROXY", "ByeDPI", "Proxy-ByeDPI", "TG-WS-Proxy", "PWDTT", "Zapret"
    )
    private val numberRx = Regex("(?<![A-Za-z0-9_.-])-?[0-9]+(?:\\.[0-9]+)?(?![A-Za-z0-9_.-])")
    private val boolRx = Regex("\\b(true|false|yes|no|null)\\b", RegexOption.IGNORE_CASE)
    private val quotedRx = Regex("\"[^\"\\n]*\"|'[^'\\n]*'")

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(raw)
            var offset = 0
            val lines = raw.split("\n")
            for (line in lines) {
                val lineLen = line.length
                val trimmed = line.trimStart()
                val leadingSpaces = lineLen - trimmed.length
                if (trimmed.startsWith("#")) {
                    addStyle(SpanStyle(color = palette.textMuted), offset, offset + lineLen)
                } else {
                    // Комментарий в конце строки (после пробела)
                    val hashIdx = findInlineCommentIndex(line)
                    val codeEnd = if (hashIdx >= 0) hashIdx else lineLen
                    if (hashIdx >= 0) {
                        addStyle(SpanStyle(color = palette.textMuted), offset + hashIdx, offset + lineLen)
                    }
                    val codePart = line.substring(0, codeEnd)
                    val colonIdx = codePart.indexOf(':')
                    if (colonIdx > 0 && !trimmed.startsWith("- DOMAIN") && !trimmed.startsWith("- PROCESS") && !trimmed.startsWith("- IP-") && !trimmed.startsWith("- GEO") && !trimmed.startsWith("- MATCH")) {
                        val keyStart = offset + leadingSpaces
                        val keyEnd = offset + colonIdx + 1
                        val rawKey = codePart.substring(leadingSpaces, colonIdx).removePrefix("-").trim()
                        if (leadingSpaces == 0 && rawKey in topSectionKeys) {
                            addStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.Bold), keyStart, keyEnd)
                        } else {
                            addStyle(SpanStyle(color = palette.primary), keyStart, keyEnd)
                        }
                        val valueRegion = codePart.substring(colonIdx + 1)
                        val valBase = offset + colonIdx + 1
                        boolRx.findAll(valueRegion).forEach { m ->
                            addStyle(SpanStyle(color = palette.warning, fontWeight = FontWeight.SemiBold), valBase + m.range.first, valBase + m.range.last + 1)
                        }
                        numberRx.findAll(valueRegion).forEach { m ->
                            addStyle(SpanStyle(color = palette.warning), valBase + m.range.first, valBase + m.range.last + 1)
                        }
                        quotedRx.findAll(valueRegion).forEach { m ->
                            addStyle(SpanStyle(color = palette.success), valBase + m.range.first, valBase + m.range.last + 1)
                        }
                    } else if (trimmed.startsWith("-")) {
                        val dashPos = offset + leadingSpaces
                        addStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.Bold), dashPos, dashPos + 1)
                        for (rk in ruleKeywords) {
                            val idx = codePart.indexOf(rk)
                            if (idx >= 0) {
                                addStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.SemiBold), offset + idx, offset + idx + rk.length)
                                break
                            }
                        }
                        for (tk in targetKeywords) {
                            val idx = codePart.lastIndexOf(tk)
                            if (idx >= 0) {
                                val c = when (tk) {
                                    "DIRECT" -> palette.success
                                    "REJECT" -> palette.danger
                                    else -> palette.warning
                                }
                                addStyle(SpanStyle(color = c, fontWeight = FontWeight.SemiBold), offset + idx, offset + idx + tk.length)
                            }
                        }
                        quotedRx.findAll(codePart).forEach { m ->
                            addStyle(SpanStyle(color = palette.success), offset + m.range.first, offset + m.range.last + 1)
                        }
                    }
                }
                offset += lineLen + 1
            }
            if (searchQuery.isNotBlank()) {
                var pos = raw.indexOf(searchQuery, ignoreCase = true)
                while (pos >= 0) {
                    val end = (pos + searchQuery.length).coerceAtMost(raw.length)
                    addStyle(
                        SpanStyle(
                            background = palette.warning.copy(alpha = 0.30f),
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        ),
                        pos,
                        end
                    )
                    pos = raw.indexOf(searchQuery, startIndex = pos + searchQuery.length, ignoreCase = true)
                }
            }
            if (activeMatchRange != null && activeMatchRange.first >= 0 && activeMatchRange.first <= activeMatchRange.last && activeMatchRange.first < raw.length) {
                addStyle(
                    SpanStyle(
                        background = Color(0xFFFF6D00),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    ),
                    activeMatchRange.first,
                    (activeMatchRange.last + 1).coerceAtMost(raw.length)
                )
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    private fun findInlineCommentIndex(line: String): Int {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '"' && !inSingle) inDouble = !inDouble
            else if (ch == '#' && !inSingle && !inDouble && (i == 0 || line[i - 1].isWhitespace())) {
                return i
            }
        }
        return -1
    }
}

@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    containerColor: Color = LocalDesktopPalette.current.surface,
    titleContentColor: Color = LocalDesktopPalette.current.textPrimary,
    textContentColor: Color = LocalDesktopPalette.current.textSecondary
) {
    val palette = LocalDesktopPalette.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.border(1.dp, palette.border, shape),
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = 0.dp
    )
}

fun formatBytesDesktop(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatSpeedDesktop(bps: Long): String = "${formatBytesDesktop(bps)}/s"

/**
 * Универсальная браузерная прокрутка зажатой (или кликнутой) средней кнопкой мыши (колёсиком)
 * во всех разделах ПК-версии (3-секционный редактор YAML, список приложений, главная панель,
 * логи, топология, настройки и модальные окна).
 *
 * Поддерживает оба режима браузеров на ПК:
 * 1) Зажатие СКМ + смещение курсора -> плавный автоскролл до отпускания СКМ;
 * 2) Быстрый клик СКМ (< 210 мс) -> фиксация якоря автоскролла до повторного клика любой кнопкой или Esc.
 */
object DesktopMiddleMouseAutoScroller {
    private val installed = AtomicBoolean(false)

    @Volatile
    private var rootWindow: Window? = null
    @Volatile
    private var targetComponent: Component? = null
    @Volatile
    private var compAnchorX: Int = 0
    @Volatile
    private var compAnchorY: Int = 0
    @Volatile
    private var anchorScreenX: Int = 0
    @Volatile
    private var anchorScreenY: Int = 0
    @Volatile
    private var currScreenX: Int = 0
    @Volatile
    private var currScreenY: Int = 0
    @Volatile
    private var pressTimeMs: Long = 0L
    @Volatile
    private var maxDragDistPx: Double = 0.0

    var active by mutableStateOf(false)
        private set
    var anchorWinX by mutableFloatStateOf(0f)
        private set
    var anchorWinY by mutableFloatStateOf(0f)
        private set
    var cursorWinX by mutableFloatStateOf(0f)
        private set
    var cursorWinY by mutableFloatStateOf(0f)
        private set

    fun attachWindow(window: Window) {
        rootWindow = window
        if (!installed.compareAndSet(false, true)) return

        val listener = AWTEventListener { event ->
            when (event) {
                is KeyEvent -> {
                    if (active && event.id == KeyEvent.KEY_PRESSED && event.keyCode == KeyEvent.VK_ESCAPE) {
                        stop()
                    }
                }
                is MouseEvent -> {
                    val isMiddle = event.button == MouseEvent.BUTTON2 || SwingUtilities.isMiddleMouseButton(event)
                    when (event.id) {
                        MouseEvent.MOUSE_PRESSED -> {
                            if (active) {
                                stop()
                                event.consume()
                            } else if (isMiddle) {
                                val comp = event.component ?: rootWindow ?: return@AWTEventListener
                                targetComponent = comp
                                compAnchorX = event.x
                                compAnchorY = event.y
                                anchorScreenX = event.xOnScreen
                                anchorScreenY = event.yOnScreen
                                currScreenX = event.xOnScreen
                                currScreenY = event.yOnScreen
                                pressTimeMs = System.currentTimeMillis()
                                maxDragDistPx = 0.0
                                val winPt = toContentCoordinates(comp, Point(event.x, event.y))
                                anchorWinX = winPt.x.toFloat()
                                anchorWinY = winPt.y.toFloat()
                                cursorWinX = anchorWinX
                                cursorWinY = anchorWinY
                                active = true
                                event.consume()
                            }
                        }
                        MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED -> {
                            if (active) {
                                currScreenX = event.xOnScreen
                                currScreenY = event.yOnScreen
                                val dist = hypot(
                                    (currScreenX - anchorScreenX).toDouble(),
                                    (currScreenY - anchorScreenY).toDouble()
                                )
                                if (dist > maxDragDistPx) maxDragDistPx = dist
                                cursorWinX = anchorWinX + (currScreenX - anchorScreenX).toFloat()
                                cursorWinY = anchorWinY + (currScreenY - anchorScreenY).toFloat()
                            }
                        }
                        MouseEvent.MOUSE_RELEASED -> {
                            if (active && isMiddle) {
                                val heldMs = System.currentTimeMillis() - pressTimeMs
                                if (heldMs >= 210L || maxDragDistPx >= 9.0) {
                                    stop()
                                }
                                event.consume()
                            }
                        }
                    }
                }
            }
        }

        runCatching {
            Toolkit.getDefaultToolkit().addAWTEventListener(
                listener,
                AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.KEY_EVENT_MASK
            )
        }

        Thread({
            var accumY = 0.0
            var accumX = 0.0
            while (true) {
                if (!active) {
                    accumY = 0.0
                    accumX = 0.0
                    Thread.sleep(24L)
                    continue
                }
                runCatching {
                    val ptr = MouseInfo.getPointerInfo()?.location
                    if (ptr != null) {
                        currScreenX = ptr.x
                        currScreenY = ptr.y
                        val dist = hypot(
                            (currScreenX - anchorScreenX).toDouble(),
                            (currScreenY - anchorScreenY).toDouble()
                        )
                        if (dist > maxDragDistPx) maxDragDistPx = dist
                    }
                    val dy = (currScreenY - anchorScreenY).toDouble()
                    val dx = (currScreenX - anchorScreenX).toDouble()
                    val deadzone = 6.0

                    SwingUtilities.invokeLater {
                        if (!active) return@invokeLater
                        cursorWinX = anchorWinX + dx.toFloat()
                        cursorWinY = anchorWinY + dy.toFloat()
                        val comp = targetComponent
                        if (comp == null || !comp.isShowing) {
                            stop()
                            return@invokeLater
                        }

                        if (abs(dy) > deadzone) {
                            val effY = abs(dy) - deadzone
                            val wheelDeltaY = sign(dy) * ((effY / 24.0).pow(1.32)).coerceIn(0.05, 6.0)
                            accumY += wheelDeltaY
                            val intRotY = if (abs(accumY) >= 1.0) {
                                val r = accumY.toInt()
                                accumY -= r
                                r
                            } else {
                                if (wheelDeltaY > 0.0) 1 else -1
                            }
                            val evtY = MouseWheelEvent(
                                comp,
                                MouseEvent.MOUSE_WHEEL,
                                System.currentTimeMillis(),
                                0,
                                compAnchorX,
                                compAnchorY,
                                anchorScreenX,
                                anchorScreenY,
                                0,
                                false,
                                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                                1,
                                intRotY,
                                wheelDeltaY
                            )
                            comp.dispatchEvent(evtY)
                        }

                        if (abs(dx) > 14.0 && abs(dx) > abs(dy) * 1.35) {
                            val effX = abs(dx) - 14.0
                            val wheelDeltaX = sign(dx) * ((effX / 28.0).pow(1.25)).coerceIn(0.05, 4.5)
                            accumX += wheelDeltaX
                            val intRotX = if (abs(accumX) >= 1.0) {
                                val r = accumX.toInt()
                                accumX -= r
                                r
                            } else {
                                if (wheelDeltaX > 0.0) 1 else -1
                            }
                            val evtX = MouseWheelEvent(
                                comp,
                                MouseEvent.MOUSE_WHEEL,
                                System.currentTimeMillis(),
                                InputEvent.SHIFT_DOWN_MASK,
                                compAnchorX,
                                compAnchorY,
                                anchorScreenX,
                                anchorScreenY,
                                0,
                                false,
                                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                                1,
                                intRotX,
                                wheelDeltaX
                            )
                            comp.dispatchEvent(evtX)
                        }
                    }
                }
                Thread.sleep(16L)
            }
        }, "mw-middle-mouse-autoscroll").apply {
            isDaemon = true
            start()
        }
    }

    private fun toContentCoordinates(source: Component, pt: Point): Point {
        return runCatching {
            val win = SwingUtilities.getWindowAncestor(source) ?: rootWindow
            val contentPane = (win as? RootPaneContainer)?.contentPane ?: win ?: source
            SwingUtilities.convertPoint(source, pt, contentPane)
        }.getOrDefault(pt)
    }

    fun stop() {
        active = false
        targetComponent = null
    }
}

@Composable
fun DesktopMiddleMouseOverlay() {
    if (!DesktopMiddleMouseAutoScroller.active) return
    val palette = LocalDesktopPalette.current
    val density = LocalDensity.current.density
    val ax = DesktopMiddleMouseAutoScroller.anchorWinX * density
    val ay = DesktopMiddleMouseAutoScroller.anchorWinY * density
    val cx = DesktopMiddleMouseAutoScroller.cursorWinX * density
    val cy = DesktopMiddleMouseAutoScroller.cursorWinY * density

    Canvas(modifier = Modifier.fillMaxSize()) {
        val anchor = Offset(ax.coerceIn(0f, size.width), ay.coerceIn(0f, size.height))
        val cursor = Offset(cx.coerceIn(0f, size.width), cy.coerceIn(0f, size.height))
        val dist = hypot((cursor.x - anchor.x).toDouble(), (cursor.y - anchor.y).toDouble()).toFloat()

        // Пунктирный вектор от якоря к текущей позиции курсора
        if (dist > 8f * density) {
            drawLine(
                color = palette.primary.copy(alpha = 0.55f),
                start = anchor,
                end = cursor,
                strokeWidth = 1.6f * density,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density, 4f * density), 0f)
            )
            drawCircle(
                color = palette.primary.copy(alpha = 0.85f),
                radius = 3.5f * density,
                center = cursor
            )
        }

        // Круглый браузерный якорь автоскролла (⊕ с треугольными стрелками вверх/вниз)
        val r = 14f * density
        drawCircle(
            color = palette.surfaceElevated.copy(alpha = 0.92f),
            radius = r,
            center = anchor
        )
        drawCircle(
            color = palette.primary,
            radius = r,
            center = anchor,
            style = Stroke(width = 1.6f * density)
        )
        drawCircle(
            color = palette.primary,
            radius = 2.4f * density,
            center = anchor
        )

        // Верхняя стрелка ▲
        val upArrow = Path().apply {
            moveTo(anchor.x, anchor.y - 9.5f * density)
            lineTo(anchor.x - 3.6f * density, anchor.y - 5.2f * density)
            lineTo(anchor.x + 3.6f * density, anchor.y - 5.2f * density)
            close()
        }
        drawPath(path = upArrow, color = palette.textPrimary)

        // Нижняя стрелка ▼
        val downArrow = Path().apply {
            moveTo(anchor.x, anchor.y + 9.5f * density)
            lineTo(anchor.x - 3.6f * density, anchor.y + 5.2f * density)
            lineTo(anchor.x + 3.6f * density, anchor.y + 5.2f * density)
            close()
        }
        drawPath(path = downArrow, color = palette.textPrimary)
    }
}
