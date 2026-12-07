package ru.mwar.extendedroutes.desktop

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import java.io.File
import java.util.Locale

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
        bodyLarge = base.bodyLarge.withSans().copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodyMedium = base.bodyMedium.withSans().copy(fontSize = 13.sp, lineHeight = 18.sp),
        bodySmall = base.bodySmall.withSans().copy(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = base.labelLarge.withSans().copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.withSans().copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.withSans().copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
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

    val baseBg = if (isDark) Color(0xFF0B0B0D) else Color(0xFFF4F4F5)
    val baseSurface = if (isDark) Color(0xFF141417) else Color(0xFFFFFFFF)
    val baseElevated = if (isDark) Color(0xFF1D1D22) else Color(0xFFF9F9FB)
    val baseEditor = if (isDark) Color(0xFF0F0F12) else Color(0xFFF1F1F4)
    val baseBorder = if (isDark) Color(0xFF2A2A30) else Color(0xFFD4D4D8)
    val baseDivider = if (isDark) Color(0xFF222228) else Color(0xFFE4E4E7)

    val bg = lerp(baseBg, seed, sFrac * (if (isDark) 0.16f else 0.10f))
    val surface = lerp(baseSurface, seed, sFrac * (if (isDark) 0.22f else 0.12f))
    val surfaceElevated = lerp(baseElevated, seed, sFrac * (if (isDark) 0.28f else 0.16f))
    val editorBg = lerp(baseEditor, seed, sFrac * (if (isDark) 0.18f else 0.08f))
    val border = lerp(baseBorder, seed, sFrac * 0.55f)
    val divider = lerp(baseDivider, seed, sFrac * 0.35f)

    val softBg = lerp(surface, primary, if (isDark) 0.22f else 0.14f)
    val softText = if (isDark) lerp(Color.White, primary, 0.45f) else lerp(Color(0xFF111827), primary, 0.72f)

    return DesktopPalette(
        isDark = isDark,
        bg = bg,
        surface = surface,
        surfaceElevated = surfaceElevated,
        border = border,
        divider = divider,
        textPrimary = if (isDark) Color(0xFFF4F4F5) else Color(0xFF141418),
        textSecondary = if (isDark) Color(0xFFB4B4BC) else Color(0xFF3F3F46),
        textMuted = if (isDark) Color(0xFF8E8E98) else Color(0xFF5A5A66),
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

fun formatBytesDesktop(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatSpeedDesktop(bps: Long): String = "${formatBytesDesktop(bps)}/s"
