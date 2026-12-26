package ru.mwar.extendedroutes.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ButtonColors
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
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.font.FontStyle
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
            // Windows native Segoe UI: Normal и Medium используют чёткий segoeui.ttf (400) с 1-пиксельным хинтингом,
            // SemiBold — seguisb.ttf (600), Bold и ExtraBold — segoeuib.ttf (700) без синтетического размытия
            listOf(
                "$winFonts/segoeui.ttf" to FontWeight.Normal,
                "$winFonts/segoeui.ttf" to FontWeight.Medium,
                "$winFonts/seguisb.ttf" to FontWeight.SemiBold,
                "$winFonts/segoeuib.ttf" to FontWeight.Bold,
                "$winFonts/segoeuib.ttf" to FontWeight.ExtraBold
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
            // Consolas даёт максимально чёткий целочисленный GDI/ClearType хинтинг на Windows 10/11
            listOf(
                "$winFonts/consola.ttf" to FontWeight.Normal,
                "$winFonts/consola.ttf" to FontWeight.Medium,
                "$winFonts/consolab.ttf" to FontWeight.SemiBold,
                "$winFonts/consolab.ttf" to FontWeight.Bold
            ),
            listOf(
                "$winFonts/CascadiaMono.ttf" to FontWeight.Normal,
                "$winFonts/CascadiaMono.ttf" to FontWeight.Medium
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
        bodyLarge = base.bodyLarge.withSans().copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodyMedium = base.bodyMedium.withSans().copy(fontSize = 13.sp, lineHeight = 18.sp),
        bodySmall = base.bodySmall.withSans().copy(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = base.labelLarge.withSans().copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.withSans().copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.withSans().copy(fontSize = 10.sp, fontWeight = FontWeight.Medium)
    )
}

data class DesktopPalette(
    val isDark: Boolean,
    val bg: Color,
    val bgSecondary: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val surfaceElevated: Color,
    val surfaceElevatedSecondary: Color,
    val border: Color,
    val borderSecondary: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primary: Color,
    val primaryContent: Color,
    val primarySoftBg: Color,
    val primarySoftText: Color,
    val secondary: Color,
    val secondaryContent: Color,
    val secondarySoftBg: Color,
    val secondarySoftText: Color,
    val gradientEnabled: Boolean,
    val resolvedAccent2Hex: String,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val editorBg: Color
) {
    val surfaceAlt: Color get() = surfaceElevated
    val successSoftBg: Color get() = success.copy(alpha = if (isDark) 0.16f else 0.11f)
    val warningSoftBg: Color get() = warning.copy(alpha = if (isDark) 0.16f else 0.11f)
    val dangerSoftBg: Color get() = danger.copy(alpha = if (isDark) 0.16f else 0.11f)

    // Уровень 1 (основные кнопки, активные вкладки навигации): снизу-слева -> вверх-вправо (Цвет 1 -> Цвет 2)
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

    // Уровень 2 (подвкладки, переключатели режимов, вторичные бейджи): сверху-слева -> вниз-вправо (Цвет 2 -> Цвет 1)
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
        get() = if (gradientEnabled) {
            val mid = lerp(primary, secondary, 0.5f)
            if (mid.luminance() > 0.52f) Color(0xFF09090B) else Color.White
        } else {
            secondaryContent
        }

    val primaryActionBorderBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(primary.copy(alpha = 0.92f), secondary.copy(alpha = 0.92f)),
                start = Offset(0f, Float.POSITIVE_INFINITY),
                end = Offset(Float.POSITIVE_INFINITY, 0f)
            )
        } else {
            SolidColor(primary.copy(alpha = 0.88f))
        }

    val secondaryActionBorderBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(secondary.copy(alpha = 0.92f), primary.copy(alpha = 0.92f)),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(secondary.copy(alpha = 0.88f))
        }

    // Карточки контента (Уровень 1 поверхностей): снизу-слева -> вверх-вправо (surface -> surfaceSecondary)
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

    // Шапки, сайдбар и навигационные панели (Уровень 2 поверхностей): сверху-слева -> вниз-вправо (surfaceSecondary -> surface)
    val headerSurfaceBrush: Brush
        get() = if (gradientEnabled) {
            Brush.linearGradient(
                colors = listOf(surfaceSecondary, surface),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            SolidColor(surfaceSecondary)
        }

    // Основной фон окна: мягкий перелив сверху-слева -> вниз-вправо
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

    // Рамки карточек: встречный градиент borderSecondary -> border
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

    // Мягкие акцентные баннеры и бейджи: сверху-слева -> вниз-вправо (secondarySoftBg -> primarySoftBg)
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

    // Горизонтальный градиент для переключателей, чекбоксов и полос прогресса
    val horizontalAccentBrush: Brush
        get() = if (gradientEnabled) {
            Brush.horizontalGradient(colors = listOf(primary, secondary))
        } else {
            SolidColor(primary)
        }
}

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
    val hue = ((h % 360f) + 360f) % 360f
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

/**
 * Автоматически подбирает близкий, но различимый гармоничный второй акцентный цвет по первому
 * (например, красный -> тёплый оранжевый, синий -> индиго-фиолетовый, фиолетовый -> орхидея-фуксия).
 */
fun deriveCompanionAccentHex(primaryHex: String): String {
    val (h, s, v) = hexToHsv(primaryHex)
    if (s < 10f) {
        return if (v > 55f) "#64748B" else "#71717A"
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
    val nextS = s.coerceIn(48f, 92f)
    val nextV = v.coerceIn(58f, 92f)
    return hsvToHex(nextH, nextS, nextV)
}

fun buildDesktopPalette(
    isDark: Boolean,
    accentHex: String,
    buttonsStrength: Int,
    surfacesStrength: Int,
    accentHex2: String = "",
    gradientEnabled: Boolean = true
): DesktopPalette {
    val seed1 = parseHexColor(accentHex)
    val effAccent2Hex = accentHex2.trim().takeIf { it.matches(Regex("^#?[0-9A-Fa-f]{3}([0-9A-Fa-f]{3})?$")) }
        ?.let { "#" + it.removePrefix("#").uppercase(Locale.US) }
        ?: deriveCompanionAccentHex(accentHex)
    val seed2 = parseHexColor(effAccent2Hex)
    val bFrac = (buttonsStrength.coerceIn(0, 100)) / 100f
    val sFrac = (surfacesStrength.coerceIn(0, 100)) / 100f

    val neutralBtn = if (isDark) Color(0xFFD4D4D8) else Color(0xFF27272A)
    val primary = lerp(neutralBtn, seed1, bFrac)
    val secondary = lerp(neutralBtn, seed2, bFrac)
    val primaryContent = if (primary.luminance() > 0.52f) Color(0xFF09090B) else Color.White
    val secondaryContent = if (secondary.luminance() > 0.52f) Color(0xFF09090B) else Color.White

    val baseBg = if (isDark) Color(0xFF0A0A0D) else Color(0xFFF3F4F6)
    val baseSurface = if (isDark) Color(0xFF131317) else Color(0xFFFFFFFF)
    val baseElevated = if (isDark) Color(0xFF1B1B21) else Color(0xFFF8FAFC)
    val baseEditor = if (isDark) Color(0xFF0E0E12) else Color(0xFFF1F5F9)
    val baseBorder = if (isDark) Color(0xFF27272E) else Color(0xFFD1D5DB)
    val baseDivider = if (isDark) Color(0xFF1F1F26) else Color(0xFFE5E7EB)

    val bg = lerp(baseBg, seed1, sFrac * (if (isDark) 0.14f else 0.08f))
    val bgSecondary = lerp(baseBg, seed2, sFrac * (if (isDark) 0.16f else 0.09f))
    val surface = lerp(baseSurface, seed1, sFrac * (if (isDark) 0.20f else 0.10f))
    val surfaceSecondary = lerp(baseSurface, seed2, sFrac * (if (isDark) 0.22f else 0.11f))
    val surfaceElevated = lerp(baseElevated, seed1, sFrac * (if (isDark) 0.25f else 0.14f))
    val surfaceElevatedSecondary = lerp(baseElevated, seed2, sFrac * (if (isDark) 0.26f else 0.15f))
    val editorBg = lerp(baseEditor, seed1, sFrac * (if (isDark) 0.16f else 0.07f))
    val border = lerp(baseBorder, seed1, sFrac * 0.50f)
    val borderSecondary = lerp(baseBorder, seed2, sFrac * 0.52f)
    val divider = lerp(baseDivider, lerp(seed1, seed2, 0.45f), sFrac * 0.34f)

    val softBg = lerp(surface, primary, if (isDark) 0.20f else 0.13f)
    val softText = if (isDark) lerp(Color.White, primary, 0.45f) else lerp(Color(0xFF111827), primary, 0.72f)
    val softBg2 = lerp(surfaceSecondary, secondary, if (isDark) 0.22f else 0.14f)
    val softText2 = if (isDark) lerp(Color.White, secondary, 0.45f) else lerp(Color(0xFF111827), secondary, 0.72f)

    return DesktopPalette(
        isDark = isDark,
        bg = bg,
        bgSecondary = bgSecondary,
        surface = surface,
        surfaceSecondary = surfaceSecondary,
        surfaceElevated = surfaceElevated,
        surfaceElevatedSecondary = surfaceElevatedSecondary,
        border = border,
        borderSecondary = borderSecondary,
        divider = divider,
        textPrimary = if (isDark) Color(0xFFF4F4F5) else Color(0xFF111827),
        textSecondary = if (isDark) Color(0xFFB4B4BD) else Color(0xFF374151),
        textMuted = if (isDark) Color(0xFF82828E) else Color(0xFF6B7280),
        primary = primary,
        primaryContent = primaryContent,
        primarySoftBg = softBg,
        primarySoftText = softText,
        secondary = secondary,
        secondaryContent = secondaryContent,
        secondarySoftBg = softBg2,
        secondarySoftText = softText2,
        gradientEnabled = gradientEnabled,
        resolvedAccent2Hex = effAccent2Hex,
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
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalDesktopPalette.current
    val bgBrush = when {
        !enabled -> SolidColor(colors?.disabledContainerColor?.takeIf { it != Color.Unspecified } ?: palette.surfaceElevated)
        colors != null && colors.containerColor != Color.Unspecified -> SolidColor(colors.containerColor)
        else -> palette.primaryActionBrush
    }
    val fg = if (enabled) {
        colors?.contentColor?.takeIf { it != Color.Unspecified } ?: palette.primaryContent
    } else {
        colors?.disabledContentColor?.takeIf { it != Color.Unspecified } ?: palette.textMuted
    }
    val borderMod = if (border != null && enabled) {
        Modifier.border(border, shape)
    } else {
        val borderBrush = when {
            !enabled -> SolidColor(palette.border)
            colors != null && colors.containerColor != Color.Unspecified -> SolidColor(colors.containerColor.copy(alpha = 0.85f))
            else -> palette.primaryActionBorderBrush
        }
        Modifier.border(1.dp, borderBrush, shape)
    }
    Box(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(bgBrush, shape)
            .then(borderMod)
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
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalDesktopPalette.current
    val bgBrush = when {
        !enabled -> SolidColor(colors?.disabledContainerColor?.takeIf { it != Color.Unspecified && it != Color.Transparent } ?: palette.surface.copy(alpha = 0.6f))
        colors != null && colors.containerColor != Color.Unspecified && colors.containerColor != Color.Transparent -> SolidColor(colors.containerColor)
        palette.gradientEnabled -> Brush.linearGradient(
            colors = listOf(palette.surfaceElevatedSecondary, palette.surfaceElevated),
            start = Offset.Zero,
            end = Offset.Infinite
        )
        else -> SolidColor(palette.surfaceElevated)
    }
    val fg = if (enabled) {
        colors?.contentColor?.takeIf { it != Color.Unspecified } ?: palette.textPrimary
    } else {
        colors?.disabledContentColor?.takeIf { it != Color.Unspecified } ?: palette.textMuted
    }
    val borderMod = if (border != null && enabled) {
        Modifier.border(border, shape)
    } else {
        val borderBrush = if (enabled) palette.cardBorderBrush else SolidColor(palette.divider)
        Modifier.border(1.dp, borderBrush, shape)
    }
    Box(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(bgBrush, shape)
            .then(borderMod)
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
    val bgBrush = when {
        !enabled -> SolidColor(palette.editorBg)
        checked -> palette.horizontalAccentBrush
        else -> SolidColor(palette.editorBg)
    }
    val borderCol = when {
        !enabled -> palette.divider
        checked -> palette.secondary
        else -> palette.border
    }
    Box(
        modifier = modifier
            .padding(end = 6.dp)
            .size(16.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(bgBrush, RoundedCornerShape(4.dp))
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
    val trackBrush = when {
        !enabled -> SolidColor(palette.editorBg)
        checked -> palette.horizontalAccentBrush
        else -> SolidColor(palette.editorBg)
    }
    val borderColor = when {
        !enabled -> palette.divider
        checked -> palette.secondary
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
            .background(trackBrush, RoundedCornerShape(10.dp))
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
            fontSize = if (textStyle.fontSize == TextUnit.Unspecified) 12.sp else textStyle.fontSize,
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
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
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

data class DesktopConfigDiffLine(
    val kind: Char, // '+', '-', ' '
    val text: String
)

data class DesktopConfigDiffResult(
    val lines: List<DesktopConfigDiffLine>,
    val addedCount: Int,
    val removedCount: Int
) {
    val hasChanges: Boolean get() = addedCount > 0 || removedCount > 0
}

fun computeDesktopConfigDiff(oldText: String, newText: String, contextLines: Int = 2): DesktopConfigDiffResult {
    val a = oldText.replace("\r\n", "\n").split('\n')
    val b = newText.replace("\r\n", "\n").split('\n')
    if (a == b) return DesktopConfigDiffResult(emptyList(), 0, 0)

    val rawOps = mutableListOf<DesktopConfigDiffLine>()
    if (a.size * b.size <= 350_000) {
        val m = a.size
        val n = b.size
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        var i = 0
        var j = 0
        while (i < m && j < n) {
            when {
                a[i] == b[j] -> { rawOps.add(DesktopConfigDiffLine(' ', a[i])); i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> { rawOps.add(DesktopConfigDiffLine('-', a[i])); i++ }
                else -> { rawOps.add(DesktopConfigDiffLine('+', b[j])); j++ }
            }
        }
        while (i < m) { rawOps.add(DesktopConfigDiffLine('-', a[i])); i++ }
        while (j < n) { rawOps.add(DesktopConfigDiffLine('+', b[j])); j++ }
    } else {
        val bSet = b.toHashSet()
        val aSet = a.toHashSet()
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            when {
                i < a.size && j < b.size && a[i] == b[j] -> { rawOps.add(DesktopConfigDiffLine(' ', a[i])); i++; j++ }
                i < a.size && a[i] !in bSet -> { rawOps.add(DesktopConfigDiffLine('-', a[i])); i++ }
                j < b.size && b[j] !in aSet -> { rawOps.add(DesktopConfigDiffLine('+', b[j])); j++ }
                i < a.size -> { rawOps.add(DesktopConfigDiffLine('-', a[i])); i++ }
                else -> { rawOps.add(DesktopConfigDiffLine('+', b[j])); j++ }
            }
        }
    }

    val added = rawOps.count { it.kind == '+' }
    val removed = rawOps.count { it.kind == '-' }
    if (added == 0 && removed == 0) return DesktopConfigDiffResult(emptyList(), 0, 0)

    val keep = BooleanArray(rawOps.size)
    for (idx in rawOps.indices) {
        if (rawOps[idx].kind != ' ') {
            val lo = (idx - contextLines).coerceAtLeast(0)
            val hi = (idx + contextLines).coerceAtMost(rawOps.lastIndex)
            for (k in lo..hi) keep[k] = true
        }
    }
    val compacted = mutableListOf<DesktopConfigDiffLine>()
    var skipping = false
    for (idx in rawOps.indices) {
        if (keep[idx]) {
            if (skipping && compacted.isNotEmpty()) compacted.add(DesktopConfigDiffLine(' ', "···"))
            skipping = false
            compacted.add(rawOps[idx])
        } else {
            skipping = true
        }
    }
    return DesktopConfigDiffResult(compacted.take(350), added, removed)
}

/**
 * Детерминированная псевдорандомная палитра цветов для прокси и прокси-групп (идентична Android-версии).
 */
object DesktopProxyColorPalette {
    val DARK_DIRECT = Color(0xFF22C55E)
    val LIGHT_DIRECT = Color(0xFF16A34A)
    val DARK_REJECT = Color(0xFFEF4444)
    val LIGHT_REJECT = Color(0xFFDC2626)
    val DARK_DPI_ORANGE = Color(0xFFF59E0B)
    val LIGHT_DPI_ORANGE = Color(0xFFD97706)
    val DARK_TG_BLUE = Color(0xFF2AABEE)
    val LIGHT_TG_BLUE = Color(0xFF0088CC)

    private const val CYCLE_GROUP_SIZE = 7

    // 4 цикла × 7 контрастных семейств (Violet, Cyan, Hot Pink, Lemon/Gold, Indigo, Mint Teal, Slate/Sand; без чисто белого #FFFFFF)
    private val DARK_POOL = listOf(
        // Цикл 1 (0..6)
        Color(0xFFA855F7), Color(0xFF22D3EE), Color(0xFFF472B6), Color(0xFFFDE047), Color(0xFF6366F1), Color(0xFF2DD4BF), Color(0xFFCBD5E1),
        // Цикл 2 (7..13)
        Color(0xFFC084FC), Color(0xFF06B6D4), Color(0xFFEC4899), Color(0xFFEAB308), Color(0xFF818CF8), Color(0xFF14B8A6), Color(0xFFD6A68E),
        // Цикл 3 (14..20)
        Color(0xFF7C3AED), Color(0xFF67E8F9), Color(0xFFF9A8D4), Color(0xFFD9F99D), Color(0xFF4F46E5), Color(0xFF5EEAD4), Color(0xFF94A3B8),
        // Цикл 4 (21..27)
        Color(0xFFDDD6FE), Color(0xFF0891B2), Color(0xFFDB2777), Color(0xFFFACC15), Color(0xFFA5B4FC), Color(0xFF0D9488), Color(0xFFB8C5D6)
    )

    // 4 цикла × 7 контрастных семейств для светлой темы (включая глубокий обсидиан/графит)
    private val LIGHT_POOL = listOf(
        // Цикл 1 (0..6)
        Color(0xFF7C3AED), Color(0xFF0891B2), Color(0xFFDB2777), Color(0xFFA16207), Color(0xFF4338CA), Color(0xFF0F766E), Color(0xFF1E293B),
        // Цикл 2 (7..13)
        Color(0xFF5B21B6), Color(0xFF0E7490), Color(0xFFBE185D), Color(0xFF854D0E), Color(0xFF312E81), Color(0xFF115E59), Color(0xFF57534E),
        // Цикл 3 (14..20)
        Color(0xFF9333EA), Color(0xFF06B6D4), Color(0xFFEC4899), Color(0xFFCA8A04), Color(0xFF4F46E5), Color(0xFF0D9488), Color(0xFF475569),
        // Цикл 4 (21..27)
        Color(0xFF4C1D95), Color(0xFF155E75), Color(0xFF9D174D), Color(0xFF65A30D), Color(0xFF1E3A8A), Color(0xFF134E4A), Color(0xFF7C2D12)
    )

    fun reservedColorOrNull(name: String, isDark: Boolean): Color? {
        val norm = name.trim().uppercase(Locale.US)
        if (norm.isEmpty()) return null
        return when {
            norm == "DIRECT" -> if (isDark) DARK_DIRECT else LIGHT_DIRECT
            norm == "REJECT" || norm == "REJECT-DROP" || norm == "PASS" -> if (isDark) DARK_REJECT else LIGHT_REJECT
            norm == "WDTT" || norm == "PWDTT" || norm == "BYEDPI" || norm == "PROXY-BYEDPI" || norm == "ZAPRET" || norm == "PROXY-ZAPRET" ->
                if (isDark) DARK_DPI_ORANGE else LIGHT_DPI_ORANGE
            norm == "TG-WS" || norm == "TG-WS-PROXY" || norm == "PROXY-TG-WS" ->
                if (isDark) DARK_TG_BLUE else LIGHT_TG_BLUE
            else -> null
        }
    }

    private fun fnv1aSlot(name: String, poolSize: Int): Int {
        var h = 0x811C9DC5.toInt()
        val lower = name.trim().lowercase(Locale.US)
        for (i in lower.indices) {
            h = h xor lower[i].code
            h *= 0x01000193
        }
        return ((h.toLong() and 0xFFFFFFFFL) % poolSize.toLong()).toInt()
    }

    fun buildColorMap(
        groups: List<Pair<String, List<String>>>,
        proxies: List<String>,
        isDark: Boolean
    ): Map<String, Color> {
        val pool = if (isDark) DARK_POOL else LIGHT_POOL
        val usedSlots = BooleanArray(pool.size)
        var allocatedCount = 0
        val slotByLower = LinkedHashMap<String, Int>()
        val colorByLower = LinkedHashMap<String, Color>()
        val result = LinkedHashMap<String, Color>()

        fun allocateSlot(seedName: String): Int {
            val bands = (pool.size / CYCLE_GROUP_SIZE).coerceAtLeast(1)
            val bandIdx = (allocatedCount / CYCLE_GROUP_SIZE) % bands
            val bandStart = bandIdx * CYCLE_GROUP_SIZE
            val bandEnd = (bandStart + CYCLE_GROUP_SIZE).coerceAtMost(pool.size)
            var hasFreeInBand = false
            for (i in bandStart until bandEnd) {
                if (!usedSlots[i]) {
                    hasFreeInBand = true
                    break
                }
            }
            if (!hasFreeInBand) {
                for (i in bandStart until bandEnd) usedSlots[i] = false
            }
            val span = (bandEnd - bandStart).coerceAtLeast(1)
            val offset = fnv1aSlot(seedName, span)
            for (step in 0 until span) {
                val idx = bandStart + ((offset + step) % span)
                if (!usedSlots[idx]) {
                    usedSlots[idx] = true
                    allocatedCount++
                    return idx
                }
            }
            allocatedCount++
            return bandStart + offset
        }

        for ((groupName, members) in groups) {
            val gTrim = groupName.trim()
            val gLower = gTrim.lowercase(Locale.US)
            if (gTrim.isEmpty()) continue
            val directReserved = reservedColorOrNull(gTrim, isDark)
            if (directReserved != null) {
                colorByLower[gLower] = directReserved
                result[gTrim] = directReserved
                continue
            }
            val firstMember = members.map { it.trim() }.firstOrNull { m ->
                m.isNotEmpty() && !m.equals("DIRECT", true) && !m.equals("REJECT", true) && !m.equals("REJECT-DROP", true)
            } ?: members.firstOrNull()?.trim()

            if (!firstMember.isNullOrEmpty()) {
                val fmLower = firstMember.lowercase(Locale.US)
                val fmReserved = reservedColorOrNull(firstMember, isDark)
                if (fmReserved != null) {
                    colorByLower[gLower] = fmReserved
                    result[gTrim] = fmReserved
                    colorByLower.putIfAbsent(fmLower, fmReserved)
                    result.putIfAbsent(firstMember, fmReserved)
                    continue
                }
                val existingSlot = slotByLower[fmLower]
                if (existingSlot != null) {
                    slotByLower[gLower] = existingSlot
                    val c = pool[existingSlot]
                    colorByLower[gLower] = c
                    result[gTrim] = c
                    continue
                }
                val slot = allocateSlot(gTrim)
                val c = pool[slot]
                slotByLower[gLower] = slot
                slotByLower[fmLower] = slot
                colorByLower[gLower] = c
                colorByLower[fmLower] = c
                result[gTrim] = c
                result[firstMember] = c
            } else {
                val slot = allocateSlot(gTrim)
                val c = pool[slot]
                slotByLower[gLower] = slot
                colorByLower[gLower] = c
                result[gTrim] = c
            }
        }

        fun ensureItem(rawName: String) {
            val n = rawName.trim()
            if (n.isEmpty()) return
            val lower = n.lowercase(Locale.US)
            val existing = colorByLower[lower]
            if (existing != null) {
                result.putIfAbsent(n, existing)
                return
            }
            val res = reservedColorOrNull(n, isDark)
            if (res != null) {
                colorByLower[lower] = res
                result[n] = res
                return
            }
            val slot = allocateSlot(n)
            val c = pool[slot]
            slotByLower[lower] = slot
            colorByLower[lower] = c
            result[n] = c
        }

        proxies.forEach { ensureItem(it) }
        groups.forEach { (_, members) -> members.forEach { ensureItem(it) } }
        return result
    }

    fun buildColorMapFromYaml(yaml: String, isDark: Boolean): Map<String, Color> {
        val groups = mutableListOf<Pair<String, MutableList<String>>>()
        val proxies = mutableListOf<String>()
        val lines = yaml.replace("\r\n", "\n").split('\n')
        var section = ""
        var curGroupName: String? = null
        var curGroupMembers: MutableList<String>? = null
        var inGroupProxies = false

        fun flushGroup() {
            val g = curGroupName
            val m = curGroupMembers
            if (!g.isNullOrBlank() && m != null) groups.add(g to m)
            curGroupName = null
            curGroupMembers = null
            inGroupProxies = false
        }

        fun stripQuotes(s: String): String = s.trim().trim('"', '\'').trim()

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = rawLine.takeWhile { it == ' ' || it == '\t' }.length
            if (indent == 0 && trimmed.contains(":")) {
                flushGroup()
                section = trimmed.substringBefore(":").trim().lowercase(Locale.US)
                continue
            }
            if (section == "proxies") {
                if (trimmed.startsWith("-")) {
                    val afterDash = trimmed.removePrefix("-").trim()
                    if (afterDash.startsWith("{")) {
                        val m = Regex("\\bname\\s*:\\s*([^,}]+)").find(afterDash)
                        val name = m?.groupValues?.getOrNull(1)?.let(::stripQuotes).orEmpty()
                        if (name.isNotEmpty()) proxies.add(name)
                    } else if (afterDash.startsWith("name:")) {
                        val name = stripQuotes(afterDash.substringAfter("name:").substringBefore("#"))
                        if (name.isNotEmpty()) proxies.add(name)
                    }
                } else if (trimmed.startsWith("name:")) {
                    val name = stripQuotes(trimmed.substringAfter("name:").substringBefore("#"))
                    if (name.isNotEmpty()) proxies.add(name)
                }
            } else if (section == "proxy-groups") {
                if (trimmed.startsWith("-") && indent <= 2) {
                    val afterDash = trimmed.removePrefix("-").trim()
                    if (afterDash.startsWith("name:")) {
                        flushGroup()
                        curGroupName = stripQuotes(afterDash.substringAfter("name:").substringBefore("#"))
                        curGroupMembers = mutableListOf()
                        inGroupProxies = false
                    } else if (afterDash.startsWith("{")) {
                        flushGroup()
                        val nm = Regex("\\bname\\s*:\\s*([^,}]+)").find(afterDash)?.groupValues?.getOrNull(1)?.let(::stripQuotes).orEmpty()
                        val prxMatch = Regex("\\bproxies\\s*:\\s*\\[([^\\]]*)\\]").find(afterDash)
                        val members = prxMatch?.groupValues?.getOrNull(1)
                            ?.split(',')
                            ?.map(::stripQuotes)
                            ?.filter { it.isNotEmpty() }
                            ?.toMutableList() ?: mutableListOf()
                        if (nm.isNotEmpty()) groups.add(nm to members)
                    }
                } else if (curGroupName != null) {
                    if (trimmed.startsWith("proxies:")) {
                        val rest = trimmed.substringAfter("proxies:").trim()
                        if (rest.startsWith("[") && rest.endsWith("]")) {
                            rest.removePrefix("[").removeSuffix("]")
                                .split(',')
                                .map(::stripQuotes)
                                .filter { it.isNotEmpty() }
                                .forEach { curGroupMembers?.add(it) }
                            inGroupProxies = false
                        } else {
                            inGroupProxies = true
                        }
                    } else if (inGroupProxies && trimmed.startsWith("-")) {
                        val item = stripQuotes(trimmed.removePrefix("-").substringBefore("#"))
                        if (item.isNotEmpty()) curGroupMembers?.add(item)
                    } else if (!trimmed.startsWith("-") && trimmed.contains(":")) {
                        inGroupProxies = false
                    }
                }
            }
        }
        flushGroup()
        return buildColorMap(groups, proxies, isDark)
    }

    fun colorFor(name: String, colorMap: Map<String, Color>, isDark: Boolean): Color {
        val clean = name.trim()
        if (clean.isEmpty()) return if (isDark) Color(0xFF94A3B8) else Color(0xFF475569)
        colorMap[clean]?.let { return it }
        val lower = clean.lowercase(Locale.US)
        colorMap.entries.firstOrNull { it.key.lowercase(Locale.US) == lower }?.value?.let { return it }
        reservedColorOrNull(clean, isDark)?.let { return it }
        val pool = if (isDark) DARK_POOL else LIGHT_POOL
        return pool[fnv1aSlot(clean, pool.size)]
    }

    fun buildColoredSummary(
        prefix: String = "",
        entries: List<String>,
        colorMap: Map<String, Color>,
        isDark: Boolean,
        prefixColor: Color,
        sepColor: Color,
        separator: String = ", ",
        suffix: String = "",
        emptyText: String = ""
    ): AnnotatedString = buildAnnotatedString {
        if (prefix.isNotEmpty()) {
            pushStyle(SpanStyle(color = prefixColor))
            append(prefix)
            pop()
        }
        if (entries.isEmpty()) {
            if (emptyText.isNotEmpty()) {
                pushStyle(SpanStyle(color = sepColor))
                append(emptyText)
                pop()
            }
            return@buildAnnotatedString
        }
        fun appendToken(raw: String) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return
            val parenIdx = trimmed.indexOf(" (")
            if (parenIdx > 0) {
                val head = trimmed.substring(0, parenIdx)
                val tail = trimmed.substring(parenIdx)
                pushStyle(SpanStyle(color = colorFor(head, colorMap, isDark), fontWeight = FontWeight.SemiBold))
                append(head)
                pop()
                pushStyle(SpanStyle(color = sepColor))
                append(tail)
                pop()
            } else {
                pushStyle(SpanStyle(color = colorFor(trimmed, colorMap, isDark), fontWeight = FontWeight.SemiBold))
                append(trimmed)
                pop()
            }
        }
        entries.forEachIndexed { idx, item ->
            if (idx > 0) {
                pushStyle(SpanStyle(color = sepColor))
                append(separator)
                pop()
            }
            val arrowIdx = item.indexOf('→')
            val colonIdx = item.indexOf(": ")
            when {
                arrowIdx > 0 -> {
                    val left = item.substring(0, arrowIdx).trim()
                    val right = item.substring(arrowIdx + 1).trim()
                    appendToken(left)
                    pushStyle(SpanStyle(color = sepColor))
                    append("→")
                    pop()
                    appendToken(right)
                }
                colonIdx > 0 -> {
                    val left = item.substring(0, colonIdx).trim()
                    val right = item.substring(colonIdx + 2).trim()
                    if (left.equals("Сейчас", ignoreCase = true) || left.equals("Узлы", ignoreCase = true)) {
                        pushStyle(SpanStyle(color = prefixColor))
                        append(left)
                        pop()
                    } else {
                        appendToken(left)
                    }
                    pushStyle(SpanStyle(color = sepColor))
                    append(": ")
                    pop()
                    if (right == "—") {
                        pushStyle(SpanStyle(color = sepColor))
                        append(right)
                        pop()
                    } else {
                        appendToken(right)
                    }
                }
                else -> appendToken(item)
            }
        }
        if (suffix.isNotEmpty()) {
            pushStyle(SpanStyle(color = sepColor))
            append(suffix)
            pop()
        }
    }

    fun normalizeLogLevel(rawLevel: String, message: String = ""): String {
        val lvl = rawLevel.trim().uppercase(Locale.US)
        when (lvl) {
            "ERROR", "ERR", "FATAL", "PANIC", "CRITICAL" -> return "ERROR"
            "WARN", "WARNING" -> return "WARN"
            "DEBUG", "DBG", "TRACE" -> return "DEBUG"
        }
        if (message.isNotEmpty()) {
            val m = message.lowercase(Locale.US)
            if (m.contains("level=error") || m.contains("level=fatal") || m.contains("[error]") || m.contains("[err]")) return "ERROR"
            if (m.contains("level=warning") || m.contains("level=warn") || m.contains("[warn]") || m.contains("[warning]")) return "WARN"
            if (m.contains("level=debug") || m.contains("[debug]")) return "DEBUG"
        }
        return "INFO"
    }

    private fun isTokenChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_' || ch == '-'

    fun buildColoredLogLine(
        time: String,
        rawLevel: String,
        tag: String,
        message: String,
        colorMap: Map<String, Color>,
        isDark: Boolean,
        baseColor: Color,
        mutedColor: Color,
        infoColor: Color,
        warnColor: Color,
        errorColor: Color,
        debugColor: Color
    ): AnnotatedString {
        val normLevel = normalizeLogLevel(rawLevel, message)
        val levelColor = when (normLevel) {
            "ERROR" -> errorColor
            "WARN" -> warnColor
            "DEBUG" -> debugColor
            else -> infoColor
        }
        val lineBaseColor = when (normLevel) {
            "ERROR" -> errorColor.copy(alpha = 0.90f)
            "WARN" -> warnColor.copy(alpha = 0.90f)
            else -> baseColor
        }
        val builtinNames = listOf(
            "DIRECT", "REJECT-DROP", "REJECT", "Proxy-ByeDPI", "Proxy-Zapret", "Proxy-TG-WS",
            "TG-WS-Proxy", "TG-WS", "ByeDPI", "Zapret", "WDTT"
        )
        val candidateNames = (colorMap.keys + builtinNames)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase(Locale.US) }
            .sortedByDescending { it.length }

        return buildAnnotatedString {
            if (time.isNotEmpty()) {
                pushStyle(SpanStyle(color = mutedColor))
                append("[$time] ")
                pop()
            }
            pushStyle(SpanStyle(color = levelColor, fontWeight = FontWeight.Bold))
            append("[$normLevel]")
            pop()
            if (tag.isNotEmpty()) {
                val tagCol = reservedColorOrNull(tag, isDark)
                    ?: colorMap.entries.firstOrNull { it.key.equals(tag, ignoreCase = true) }?.value
                    ?: mutedColor
                pushStyle(SpanStyle(color = tagCol, fontWeight = if (tagCol != mutedColor) FontWeight.SemiBold else FontWeight.Normal))
                append(" [$tag]")
                pop()
            }
            append(" ")

            val msgStart = length
            pushStyle(SpanStyle(color = lineBaseColor))
            append(message)
            pop()

            val kwPatterns = listOf(
                "ERROR" to errorColor,
                "FATAL" to errorColor,
                "WARNING" to warnColor,
                "WARN" to warnColor,
                "DEBUG" to debugColor,
                "INFO" to infoColor
            )
            for ((kw, col) in kwPatterns) {
                var idx = message.indexOf(kw, startIndex = 0, ignoreCase = true)
                while (idx >= 0) {
                    val end = idx + kw.length
                    val prevOk = idx == 0 || !isTokenChar(message[idx - 1])
                    val nextOk = end >= message.length || !isTokenChar(message[end])
                    if (prevOk && nextOk) {
                        addStyle(SpanStyle(color = col, fontWeight = FontWeight.Bold), msgStart + idx, msgStart + end)
                    }
                    idx = message.indexOf(kw, startIndex = end, ignoreCase = true)
                }
            }

            val claimed = BooleanArray(message.length)
            for (name in candidateNames) {
                val col = colorFor(name, colorMap, isDark)
                var idx = message.indexOf(name, startIndex = 0, ignoreCase = true)
                while (idx >= 0) {
                    val end = idx + name.length
                    val prevOk = idx == 0 || !isTokenChar(message[idx - 1])
                    val nextOk = end >= message.length || !isTokenChar(message[end])
                    if (prevOk && nextOk) {
                        var overlaps = false
                        for (k in idx until end) {
                            if (claimed[k]) {
                                overlaps = true
                                break
                            }
                        }
                        if (!overlaps) {
                            for (k in idx until end) claimed[k] = true
                            addStyle(
                                SpanStyle(color = col, fontWeight = FontWeight.SemiBold),
                                msgStart + idx,
                                msgStart + end
                            )
                        }
                    }
                    idx = message.indexOf(name, startIndex = end, ignoreCase = true)
                }
            }
        }
    }
}

class DesktopYamlVisualTransformation(
    private val palette: DesktopPalette,
    private val searchQuery: String = "",
    private val activeMatchRange: IntRange? = null,
    private val knownTargets: Set<String> = emptySet(),
    private val ghostOffset: Int? = null,
    private val ghostText: String = "",
    private val proxyColors: Map<String, Color> = emptyMap(),
    private val issueHighlightRange: IntRange? = null,
    private val issueHighlightIsError: Boolean = false
) : VisualTransformation {
    private val proxyColorsLower: Map<String, Color> =
        proxyColors.entries.associate { it.key.trim().lowercase(Locale.US) to it.value }
    private val topSectionKeys = setOf(
        "proxies", "proxy-groups", "rules", "dns", "tun", "sniffer",
        "mixed-port", "port", "socks-port", "mode", "log-level", "ipv6",
        "allow-lan", "bind-address", "external-controller", "unified-delay", "tcp-concurrent"
    )
    private val ruleKeywords = setOf(
        "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN", "PROCESS-NAME", "PROCESS-PATH",
        "IP-CIDR", "IP-CIDR6", "GEOIP", "GEOSITE", "DST-PORT", "SRC-PORT", "MATCH",
        "RULE-SET", "AND", "OR", "NOT", "NETWORK", "UID"
    )
    private val builtinTargetKeywords = setOf(
        "DIRECT", "REJECT", "REJECT-DROP", "PASS", "GLOBAL", "PROXY",
        "ByeDPI", "Proxy-ByeDPI", "TG-WS", "TG-WS-Proxy", "Proxy-TG-WS", "WDTT", "Zapret"
    )
    private val trailingRuleModifiers = setOf("no-resolve", "src")
    private val numberRx = Regex("(?<![A-Za-z0-9_.-])-?[0-9]+(?:\\.[0-9]+)?(?![A-Za-z0-9_.-])")
    private val boolRx = Regex("\\b(true|false|yes|no|null)\\b", RegexOption.IGNORE_CASE)
    private val quotedRx = Regex("\"[^\"\\n]*\"|'[^'\\n]*'")

    private fun resolveTargetColor(tok: String): Color? {
        val clean = tok.trim().trim('"', '\'').trim()
        if (clean.isEmpty()) return null
        DesktopProxyColorPalette.reservedColorOrNull(clean, palette.isDark)?.let { return it }
        proxyColorsLower[clean.lowercase(Locale.US)]?.let { return it }
        return null
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val validGhostOffset = ghostOffset?.takeIf { ghostText.isNotEmpty() && it in 0..raw.length }
        if (raw.isEmpty() && validGhostOffset == null) return TransformedText(text, OffsetMapping.Identity)

        val ghostLen = if (validGhostOffset != null) ghostText.length else 0
        fun mapPos(orig: Int): Int = if (validGhostOffset != null && orig > validGhostOffset) orig + ghostLen else orig

        val allTargetsLower = if (knownTargets.isEmpty()) {
            (builtinTargetKeywords + proxyColors.keys).map { it.lowercase(Locale.US) }.toSet()
        } else {
            (builtinTargetKeywords + knownTargets + proxyColors.keys).map { it.lowercase(Locale.US) }.toSet()
        }

        val styled = buildAnnotatedString {
            if (validGhostOffset != null) {
                append(raw.substring(0, validGhostOffset))
                val gStart = length
                append(ghostText)
                addStyle(
                    SpanStyle(
                        color = palette.textMuted.copy(alpha = 0.72f),
                        fontStyle = FontStyle.Italic
                    ),
                    gStart,
                    length
                )
                append(raw.substring(validGhostOffset))
            } else {
                append(raw)
            }

            fun addOrigStyle(style: SpanStyle, start: Int, end: Int) {
                if (start >= end || start < 0 || end > raw.length) return
                if (validGhostOffset != null && validGhostOffset in (start + 1) until end) {
                    addStyle(style, start, validGhostOffset)
                    addStyle(style, validGhostOffset + ghostLen, end + ghostLen)
                } else {
                    addStyle(style, mapPos(start), mapPos(end))
                }
            }

            var offset = 0
            val lines = raw.split("\n")
            for (line in lines) {
                val lineLen = line.length
                val trimmed = line.trimStart()
                val leadingSpaces = lineLen - trimmed.length
                if (trimmed.startsWith("#")) {
                    addOrigStyle(SpanStyle(color = palette.textMuted), offset, offset + lineLen)
                } else {
                    val hashIdx = findInlineCommentIndex(line)
                    val codeEnd = if (hashIdx >= 0) hashIdx else lineLen
                    if (hashIdx >= 0) {
                        addOrigStyle(SpanStyle(color = palette.textMuted), offset + hashIdx, offset + lineLen)
                    }
                    val codePart = line.substring(0, codeEnd)
                    val colonIdx = codePart.indexOf(':')
                    val isRuleListItem = trimmed.startsWith("- ") && (
                        codePart.contains(',') ||
                            ruleKeywords.any { rk ->
                                val afterDash = trimmed.removePrefix("-").trimStart()
                                afterDash.equals(rk, ignoreCase = true) ||
                                    afterDash.startsWith("$rk,", ignoreCase = true)
                            }
                        )
                    if (colonIdx > 0 && !isRuleListItem) {
                        val keyStart = offset + leadingSpaces
                        val keyEnd = offset + colonIdx + 1
                        val rawKey = codePart.substring(leadingSpaces, colonIdx).removePrefix("-").trim()
                        if (leadingSpaces == 0 && rawKey in topSectionKeys) {
                            addOrigStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.Bold), keyStart, keyEnd)
                        } else {
                            addOrigStyle(SpanStyle(color = palette.primary), keyStart, keyEnd)
                        }
                        val valueRegion = codePart.substring(colonIdx + 1)
                        val valBase = offset + colonIdx + 1
                        val keyLower = rawKey.lowercase(Locale.US)
                        val targetColor = if (keyLower == "name" || keyLower == "dialer-proxy") resolveTargetColor(valueRegion) else null
                        if (targetColor != null) {
                            var vs = 0
                            while (vs < valueRegion.length && valueRegion[vs] == ' ') vs++
                            var ve = valueRegion.length
                            while (ve > vs && valueRegion[ve - 1] == ' ') ve--
                            if (vs < ve) {
                                addOrigStyle(SpanStyle(color = targetColor, fontWeight = FontWeight.SemiBold), valBase + vs, valBase + ve)
                            }
                        } else {
                            boolRx.findAll(valueRegion).forEach { m ->
                                addOrigStyle(SpanStyle(color = palette.warning, fontWeight = FontWeight.SemiBold), valBase + m.range.first, valBase + m.range.last + 1)
                            }
                            numberRx.findAll(valueRegion).forEach { m ->
                                addOrigStyle(SpanStyle(color = palette.warning), valBase + m.range.first, valBase + m.range.last + 1)
                            }
                            quotedRx.findAll(valueRegion).forEach { m ->
                                val inner = valueRegion.substring(m.range.first + 1, m.range.last)
                                val c = resolveTargetColor(inner) ?: palette.success
                                val fw = if (resolveTargetColor(inner) != null) FontWeight.SemiBold else FontWeight.Normal
                                addOrigStyle(SpanStyle(color = c, fontWeight = fw), valBase + m.range.first, valBase + m.range.last + 1)
                            }
                        }
                    } else if (trimmed.startsWith("-")) {
                        val dashPos = offset + leadingSpaces
                        addOrigStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.Bold), dashPos, dashPos + 1)

                        var payloadStart = leadingSpaces + 1
                        while (payloadStart < codePart.length && (codePart[payloadStart] == ' ' || codePart[payloadStart] == '\t')) {
                            payloadStart++
                        }
                        val segStarts = mutableListOf<Int>()
                        val segEnds = mutableListOf<Int>()
                        var curStart = payloadStart
                        for (i in payloadStart until codePart.length) {
                            if (codePart[i] == ',') {
                                segStarts.add(curStart)
                                segEnds.add(i)
                                curStart = i + 1
                            }
                        }
                        if (payloadStart < codePart.length) {
                            segStarts.add(curStart)
                            segEnds.add(codePart.length)
                        }

                        var firstSegText = ""
                        if (segStarts.isNotEmpty()) {
                            var s0 = segStarts[0]
                            var e0 = segEnds[0]
                            while (s0 < e0 && (codePart[s0] == ' ' || codePart[s0] == '\t' || codePart[s0] == '"' || codePart[s0] == '\'')) s0++
                            while (e0 > s0 && (codePart[e0 - 1] == ' ' || codePart[e0 - 1] == '\t' || codePart[e0 - 1] == '"' || codePart[e0 - 1] == '\'')) e0--
                            firstSegText = codePart.substring(s0, e0)
                            if (firstSegText.uppercase(Locale.US) in ruleKeywords) {
                                addOrigStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.SemiBold), offset + s0, offset + e0)
                            } else if (segStarts.size == 1 && firstSegText.lowercase(Locale.US) in allTargetsLower) {
                                val c = resolveTargetColor(firstSegText) ?: palette.warning
                                addOrigStyle(SpanStyle(color = c, fontWeight = FontWeight.SemiBold), offset + s0, offset + e0)
                            }
                        }

                        if (segStarts.size >= 2) {
                            val targetStartSeg = if (firstSegText.equals("MATCH", ignoreCase = true)) 1 else 2
                            var targetEndSeg = segStarts.lastIndex
                            while (targetEndSeg > targetStartSeg &&
                                codePart.substring(segStarts[targetEndSeg], segEnds[targetEndSeg]).trim().lowercase(Locale.US) in trailingRuleModifiers
                            ) {
                                targetEndSeg--
                            }
                            if (targetStartSeg <= targetEndSeg) {
                                for (segIdx in targetStartSeg..targetEndSeg) {
                                    var ts = segStarts[segIdx]
                                    var te = segEnds[segIdx]
                                    while (ts < te && (codePart[ts] == ' ' || codePart[ts] == '\t' || codePart[ts] == '"' || codePart[ts] == '\'')) ts++
                                    while (te > ts && (codePart[te - 1] == ' ' || codePart[te - 1] == '\t' || codePart[te - 1] == '"' || codePart[te - 1] == '\'')) te--
                                    if (ts < te) {
                                        val tok = codePart.substring(ts, te)
                                        if (tok.lowercase(Locale.US) in allTargetsLower) {
                                            val c = resolveTargetColor(tok) ?: palette.warning
                                            addOrigStyle(SpanStyle(color = c, fontWeight = FontWeight.SemiBold), offset + ts, offset + te)
                                        }
                                    }
                                }
                            }
                        }

                        quotedRx.findAll(codePart).forEach { m ->
                            val inner = codePart.substring(m.range.first + 1, m.range.last)
                            val c = resolveTargetColor(inner) ?: palette.success
                            val fw = if (resolveTargetColor(inner) != null) FontWeight.SemiBold else FontWeight.Normal
                            addOrigStyle(SpanStyle(color = c, fontWeight = fw), offset + m.range.first, offset + m.range.last + 1)
                        }
                    }
                }
                offset += lineLen + 1
            }
            if (issueHighlightRange != null && issueHighlightRange.first >= 0 && issueHighlightRange.first <= issueHighlightRange.last && issueHighlightRange.first < raw.length) {
                addOrigStyle(
                    SpanStyle(
                        background = if (issueHighlightIsError) Color(0x88EF4444) else Color(0x7AF59E0B),
                        color = if (palette.isDark) Color(0xFFFFFBEB) else Color(0xFF1E293B),
                        fontWeight = FontWeight.SemiBold
                    ),
                    issueHighlightRange.first,
                    (issueHighlightRange.last + 1).coerceAtMost(raw.length)
                )
            }
            if (searchQuery.isNotBlank()) {
                var pos = raw.indexOf(searchQuery, ignoreCase = true)
                while (pos >= 0) {
                    val end = (pos + searchQuery.length).coerceAtMost(raw.length)
                    addOrigStyle(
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
                addOrigStyle(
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

        val mapping = if (validGhostOffset == null) {
            OffsetMapping.Identity
        } else {
            val gOff = validGhostOffset
            val gLen = ghostLen
            val rawLen = raw.length
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int {
                    val safe = offset.coerceIn(0, rawLen)
                    return if (safe <= gOff) safe else safe + gLen
                }

                override fun transformedToOriginal(offset: Int): Int {
                    val safe = offset.coerceIn(0, rawLen + gLen)
                    return when {
                        safe <= gOff -> safe
                        safe <= gOff + gLen -> gOff
                        else -> (safe - gLen).coerceIn(0, rawLen)
                    }
                }
            }
        }
        return TransformedText(styled, mapping)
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

                    javax.swing.SwingUtilities.invokeLater {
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
