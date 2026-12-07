package ru.mwar.extendedroutes.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import java.util.Locale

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
        textPrimary = if (isDark) Color(0xFFF4F4F5) else Color(0xFF18181B),
        textSecondary = if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B),
        textMuted = if (isDark) Color(0xFF71717A) else Color(0xFF71717A),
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
