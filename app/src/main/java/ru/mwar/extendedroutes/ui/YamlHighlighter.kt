package ru.mwar.extendedroutes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import java.util.Locale

data class ConfigDiffLine(
    val kind: Char, // '+', '-', ' '
    val text: String
)

data class ConfigDiffResult(
    val lines: List<ConfigDiffLine>,
    val addedCount: Int,
    val removedCount: Int
) {
    val hasChanges: Boolean get() = addedCount > 0 || removedCount > 0
}

fun computeConfigLineDiff(oldText: String, newText: String, contextLines: Int = 2): ConfigDiffResult {
    val a = oldText.replace("\r\n", "\n").split('\n')
    val b = newText.replace("\r\n", "\n").split('\n')
    if (a == b) return ConfigDiffResult(emptyList(), 0, 0)

    // Ограничение длины для быстрого LCS на больших конфигах
    val rawOps = mutableListOf<ConfigDiffLine>()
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
                a[i] == b[j] -> { rawOps.add(ConfigDiffLine(' ', a[i])); i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> { rawOps.add(ConfigDiffLine('-', a[i])); i++ }
                else -> { rawOps.add(ConfigDiffLine('+', b[j])); j++ }
            }
        }
        while (i < m) { rawOps.add(ConfigDiffLine('-', a[i])); i++ }
        while (j < n) { rawOps.add(ConfigDiffLine('+', b[j])); j++ }
    } else {
        // Быстрый построчный fallback для очень больших файлов
        val bSet = b.toHashSet()
        val aSet = a.toHashSet()
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            when {
                i < a.size && j < b.size && a[i] == b[j] -> {
                    rawOps.add(ConfigDiffLine(' ', a[i])); i++; j++
                }
                i < a.size && a[i] !in bSet -> {
                    rawOps.add(ConfigDiffLine('-', a[i])); i++
                }
                j < b.size && b[j] !in aSet -> {
                    rawOps.add(ConfigDiffLine('+', b[j])); j++
                }
                i < a.size -> { rawOps.add(ConfigDiffLine('-', a[i])); i++ }
                else -> { rawOps.add(ConfigDiffLine('+', b[j])); j++ }
            }
        }
    }

    val added = rawOps.count { it.kind == '+' }
    val removed = rawOps.count { it.kind == '-' }
    if (added == 0 && removed == 0) return ConfigDiffResult(emptyList(), 0, 0)

    // Оставляем только изменённые блоки + contextLines строк вокруг (как git diff)
    val keep = BooleanArray(rawOps.size)
    for (idx in rawOps.indices) {
        if (rawOps[idx].kind != ' ') {
            val lo = (idx - contextLines).coerceAtLeast(0)
            val hi = (idx + contextLines).coerceAtMost(rawOps.lastIndex)
            for (k in lo..hi) keep[k] = true
        }
    }
    val compacted = mutableListOf<ConfigDiffLine>()
    var skipping = false
    for (idx in rawOps.indices) {
        if (keep[idx]) {
            if (skipping && compacted.isNotEmpty()) {
                compacted.add(ConfigDiffLine(' ', "···"))
            }
            skipping = false
            compacted.add(rawOps[idx])
        } else {
            skipping = true
        }
    }
    return ConfigDiffResult(compacted.take(350), added, removed)
}

/**
 * Детерминированная псевдорандомная палитра цветов для прокси и прокси-групп.
 * - Исключены зарезервированные встроенные цвета:
 *   DIRECT (зелёный), REJECT (красный), PWDTT/ByeDPI/Zapret (оранжевый), TG-WS (фирменный синий Telegram #2AABEE),
 *   а также чисто белый #FFFFFF (зарезервирован для изменяющихся связей топологии).
 * - Пул организован в 4 группы по 7 максимально отличных семейств (тон + яркость):
 *   каждые 7 подключений подряд гарантированно получают ощутимо разные цвета.
 * - Прокси-группа и её ПЕРВЫЙ прокси получают один и тот же цвет; остальные прокси в группе получают независимые цвета.
 */
object ProxyColorPalette {
    val DARK_DIRECT = Color(0xFF22C55E)
    val LIGHT_DIRECT = Color(0xFF16A34A)
    val DARK_REJECT = Color(0xFFEF4444)
    val LIGHT_REJECT = Color(0xFFDC2626)
    val DARK_DPI_ORANGE = Color(0xFFF59E0B)
    val LIGHT_DPI_ORANGE = Color(0xFFD97706)
    val DARK_TG_BLUE = Color(0xFF2AABEE)
    val LIGHT_TG_BLUE = Color(0xFF0088CC)

    private const val CYCLE_GROUP_SIZE = 7

    // 4 цикла × 7 контрастных семейств (Violet, Cyan, Hot Pink, Lemon/Gold, Indigo, Mint Teal, Slate/Sand)
    private val DARK_POOL = listOf(
        // Цикл 1 (0..6) — основные яркие, максимально разнесённые по тону и светлоте
        Color(0xFFA855F7), // 0: Vivid Violet
        Color(0xFF22D3EE), // 1: Electric Cyan
        Color(0xFFF472B6), // 2: Hot Pink
        Color(0xFFFDE047), // 3: Lemon Yellow
        Color(0xFF6366F1), // 4: Royal Indigo
        Color(0xFF2DD4BF), // 5: Mint Teal
        Color(0xFFCBD5E1), // 6: Cool Silver-Slate (не чисто белый)
        // Цикл 2 (7..13) — средний регистр / насыщенные оттенки
        Color(0xFFC084FC), // 7: Soft Orchid
        Color(0xFF06B6D4), // 8: Deep Turquoise
        Color(0xFFEC4899), // 9: Vivid Cerise
        Color(0xFFEAB308), // 10: Warm Gold
        Color(0xFF818CF8), // 11: Periwinkle Indigo
        Color(0xFF14B8A6), // 12: Jade Teal
        Color(0xFFD6A68E), // 13: Warm Terracotta Sand
        // Цикл 3 (14..20) — глубокий / светлый контрастный сдвиг
        Color(0xFF7C3AED), // 14: Deep Amethyst
        Color(0xFF67E8F9), // 15: Ice Cyan
        Color(0xFFF9A8D4), // 16: Pastel Flamingo
        Color(0xFFD9F99D), // 17: Pale Chartreuse
        Color(0xFF4F46E5), // 18: Deep Ultramarine
        Color(0xFF5EEAD4), // 19: Aquamarine
        Color(0xFF94A3B8), // 20: Steel Slate
        // Цикл 4 (21..27) — дополнительный резервный цикл
        Color(0xFFDDD6FE), // 21: Pale Lilac
        Color(0xFF0891B2), // 22: Petrol Cyan
        Color(0xFFDB2777), // 23: Berry Magenta
        Color(0xFFFACC15), // 24: Sunburst Yellow
        Color(0xFFA5B4FC), // 25: Lavender Cobalt
        Color(0xFF0D9488), // 26: Pine Teal
        Color(0xFFB8C5D6)  // 27: Frost Steel
    )

    // 4 цикла × 7 контрастных семейств для светлой темы (включая глубокий графит/обсидиан)
    private val LIGHT_POOL = listOf(
        // Цикл 1 (0..6)
        Color(0xFF7C3AED), // 0: Rich Violet
        Color(0xFF0891B2), // 1: Deep Cyan
        Color(0xFFDB2777), // 2: Hot Pink
        Color(0xFFA16207), // 3: Antique Gold
        Color(0xFF4338CA), // 4: Royal Indigo
        Color(0xFF0F766E), // 5: Pine Teal
        Color(0xFF1E293B), // 6: Obsidian Charcoal (тёмный, отлично читается на светлом)
        // Цикл 2 (7..13)
        Color(0xFF5B21B6), // 7: Deep Amethyst
        Color(0xFF0E7490), // 8: Petrol Cyan
        Color(0xFFBE185D), // 9: Deep Berry
        Color(0xFF854D0E), // 10: Deep Ochre
        Color(0xFF312E81), // 11: Dark Navy-Indigo
        Color(0xFF115E59), // 12: Deep Forest Teal
        Color(0xFF57534E), // 13: Warm Graphite
        // Цикл 3 (14..20)
        Color(0xFF9333EA), // 14: Bright Purple
        Color(0xFF06B6D4), // 15: Turquoise
        Color(0xFFEC4899), // 16: Vivid Cerise
        Color(0xFFCA8A04), // 17: Mustard Gold
        Color(0xFF4F46E5), // 18: Bright Indigo
        Color(0xFF0D9488), // 19: Bright Teal
        Color(0xFF475569), // 20: Cool Slate
        // Цикл 4 (21..27)
        Color(0xFF4C1D95), // 21: Dark Eggplant
        Color(0xFF155E75), // 22: Dark Sea Cyan
        Color(0xFF9D174D), // 23: Dark Raspberry
        Color(0xFF65A30D), // 24: Olive Chartreuse
        Color(0xFF1E3A8A), // 25: Deep Cobalt
        Color(0xFF134E4A), // 26: Dark Jade
        Color(0xFF7C2D12)  // 27: Espresso Mahogany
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

        // 1. Сначала группы и их ПЕРВЫЙ значимый прокси получают один и тот же цвет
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

        // 2. Затем все отдельные прокси (2-й, 3-й... в группе и самостоятельные)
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
            if (!g.isNullOrBlank() && m != null) {
                groups.add(g to m)
            }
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

    /**
     * Форматирует краткий список прокси/групп (для заголовков и свёрнутых карточек) с цветной подсветкой каждого узла.
     * Поддерживает форматы: "Proxy-One→ProxyOne", "TG-WS (:10810)", "ProxyOne (vless)", "Group: Node", "ProxyOne".
     */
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

            // Подсветка ключевых слов уровня в тексте сообщения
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

            // Подсветка имён прокси и прокси-групп их назначенным цветом (вкл. Proxy-One[ProxyOne], DIRECT, TG-WS и т.д.)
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

fun findAllMatches(text: String, query: String): List<TextRange> {
    if (query.isBlank() || text.isEmpty()) return emptyList()
    val matches = mutableListOf<TextRange>()
    var idx = text.indexOf(query, startIndex = 0, ignoreCase = true)
    while (idx >= 0) {
        matches.add(TextRange(idx, idx + query.length))
        idx = text.indexOf(query, startIndex = idx + query.length.coerceAtLeast(1), ignoreCase = true)
    }
    return matches
}

class YamlSyntaxVisualTransformation(
    private val searchQuery: String,
    private val activeMatchRange: TextRange?,
    private val isDark: Boolean = true,
    private val changeHighlightRange: TextRange? = null,
    private val proxyColors: Map<String, Color> = emptyMap(),
    private val issueHighlightRange: TextRange? = null,
    private val issueHighlightIsError: Boolean = false
) : VisualTransformation {

    private val proxyColorsLower: Map<String, Color> =
        proxyColors.entries.associate { it.key.trim().lowercase(Locale.US) to it.value }

    private val commentStyle = SpanStyle(
        color = if (isDark) Color(0xFF64748B) else Color(0xFF64748B),
        fontStyle = FontStyle.Italic
    )
    private val sectionKeyStyle = SpanStyle(
        color = if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1),
        fontWeight = FontWeight.Bold
    )
    private val keyStyle = SpanStyle(
        color = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8),
        fontWeight = FontWeight.Medium
    )
    private val stringStyle = SpanStyle(
        color = if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D)
    )
    private val numberBoolStyle = SpanStyle(
        color = if (isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
    )
    private val ruleTypeStyle = SpanStyle(
        color = if (isDark) Color(0xFFC084FC) else Color(0xFF7E22CE),
        fontWeight = FontWeight.SemiBold
    )
    private val directStyle = SpanStyle(
        color = if (isDark) ProxyColorPalette.DARK_DIRECT else ProxyColorPalette.LIGHT_DIRECT,
        fontWeight = FontWeight.SemiBold
    )
    private val rejectStyle = SpanStyle(
        color = if (isDark) ProxyColorPalette.DARK_REJECT else ProxyColorPalette.LIGHT_REJECT,
        fontWeight = FontWeight.SemiBold
    )
    private val dashStyle = SpanStyle(
        color = if (isDark) Color(0xFF94A3B8) else Color(0xFF475569),
        fontWeight = FontWeight.Bold
    )
    private val matchBgStyle = SpanStyle(
        background = if (isDark) Color(0x55F59E0B) else Color(0x66F59E0B),
        color = if (isDark) Color(0xFFFEF3C7) else Color(0xFF1E293B)
    )
    private val activeMatchBgStyle = SpanStyle(
        background = Color(0xE6EA580C),
        color = Color(0xFFFFFFFF),
        fontWeight = FontWeight.Bold
    )
    private val changeHighlightStyle = SpanStyle(
        background = if (isDark) Color(0x6610B981) else Color(0x5510B981),
        color = if (isDark) Color(0xFFECFDF5) else Color(0xFF064E3B),
        fontWeight = FontWeight.SemiBold
    )
    private val issueWarnHighlightStyle = SpanStyle(
        background = if (isDark) Color(0x7AF59E0B) else Color(0x66F59E0B),
        color = if (isDark) Color(0xFFFFFBEB) else Color(0xFF1E293B),
        fontWeight = FontWeight.SemiBold
    )
    private val issueErrorHighlightStyle = SpanStyle(
        background = if (isDark) Color(0x88EF4444) else Color(0x66EF4444),
        color = if (isDark) Color(0xFFFEF2F2) else Color(0xFF1E293B),
        fontWeight = FontWeight.SemiBold
    )

    private val ruleTypes = setOf(
        "PROCESS-NAME", "PROCESS-PATH", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD",
        "DOMAIN", "DOMAIN-REGEX", "IP-CIDR", "IP-CIDR6", "SRC-IP-CIDR",
        "GEOIP", "GEOSITE", "DST-PORT", "SRC-PORT", "IN-PORT", "NETWORK",
        "RULE-SET", "MATCH", "AND", "OR", "NOT"
    )

    private fun resolveTargetStyle(token: String): SpanStyle? {
        val clean = token.trim().trim('"', '\'').trim()
        if (clean.isEmpty()) return null
        ProxyColorPalette.reservedColorOrNull(clean, isDark)?.let {
            return SpanStyle(color = it, fontWeight = FontWeight.SemiBold)
        }
        proxyColorsLower[clean.lowercase(Locale.US)]?.let {
            return SpanStyle(color = it, fontWeight = FontWeight.SemiBold)
        }
        return null
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val highlighted = buildAnnotatedString {
            append(raw)

            var lineStart = 0
            val len = raw.length
            while (lineStart < len) {
                val nl = raw.indexOf('\n', lineStart)
                val lineEnd = if (nl == -1) len else nl
                highlightLine(raw, lineStart, lineEnd)
                lineStart = if (nl == -1) len else nl + 1
            }

            val changeRange = changeHighlightRange
            if (changeRange != null && raw.isNotEmpty()) {
                val s = changeRange.start.coerceIn(0, raw.length)
                val e = changeRange.end.coerceIn(s, raw.length)
                if (e > s) {
                    addStyle(changeHighlightStyle, s, e)
                }
            }

            val issueRange = issueHighlightRange
            if (issueRange != null && raw.isNotEmpty()) {
                val s = issueRange.start.coerceIn(0, raw.length)
                val e = issueRange.end.coerceIn(s, raw.length)
                if (e > s) {
                    addStyle(if (issueHighlightIsError) issueErrorHighlightStyle else issueWarnHighlightStyle, s, e)
                }
            }

            if (searchQuery.isNotBlank()) {
                val matches = findAllMatches(raw, searchQuery)
                for (m in matches) {
                    val isActive = activeMatchRange != null &&
                        m.start == activeMatchRange.start &&
                        m.end == activeMatchRange.end
                    addStyle(if (isActive) activeMatchBgStyle else matchBgStyle, m.start, m.end)
                }
            }
        }
        return TransformedText(highlighted, OffsetMapping.Identity)
    }

    private fun AnnotatedString.Builder.highlightLine(raw: String, start: Int, end: Int) {
        if (start >= end) return

        var i = start
        while (i < end && (raw[i] == ' ' || raw[i] == '\t')) i++
        if (i >= end) return

        if (raw[i] == '#') {
            addStyle(commentStyle, i, end)
            return
        }

        var codeEnd = end
        var inSingle = false
        var inDouble = false
        var cIdx = i
        while (cIdx < end) {
            val ch = raw[cIdx]
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '"' && !inSingle) inDouble = !inDouble
            else if (ch == '#' && !inSingle && !inDouble && cIdx > start && raw[cIdx - 1] == ' ') {
                codeEnd = cIdx
                addStyle(commentStyle, cIdx, end)
                break
            }
            cIdx++
        }

        var contentStart = i
        var isListItem = false
        if (raw[i] == '-' && (i + 1 == codeEnd || raw[i + 1] == ' ')) {
            addStyle(dashStyle, i, i + 1)
            isListItem = true
            contentStart = i + 1
            while (contentStart < codeEnd && raw[contentStart] == ' ') contentStart++
        }

        val colonIdx = findYamlKeyColon(raw, contentStart, codeEnd)
        if (colonIdx > contentStart) {
            val isTopLevel = (i == start) && !isListItem
            val keyName = raw.substring(contentStart, colonIdx).trim().lowercase(Locale.US)
            addStyle(if (isTopLevel) sectionKeyStyle else keyStyle, contentStart, colonIdx + 1)
            if (keyName == "name" || keyName == "dialer-proxy") {
                val valStyle = resolveTargetStyle(raw.substring(colonIdx + 1, codeEnd))
                if (valStyle != null) {
                    var vs = colonIdx + 1
                    while (vs < codeEnd && raw[vs] == ' ') vs++
                    var ve = codeEnd
                    while (ve > vs && raw[ve - 1] == ' ') ve--
                    if (vs < ve) {
                        addStyle(valStyle, vs, ve)
                        return
                    }
                }
            }
            highlightValue(raw, colonIdx + 1, codeEnd)
            return
        }

        if (isListItem && contentStart < codeEnd) {
            val firstComma = raw.indexOf(',', contentStart)
            if (firstComma in (contentStart + 1) until codeEnd) {
                val token = raw.substring(contentStart, firstComma).trim()
                if (token in ruleTypes) {
                    addStyle(ruleTypeStyle, contentStart, firstComma)
                    highlightRuleTail(raw, firstComma + 1, codeEnd, isMatchRule = token.equals("MATCH", ignoreCase = true))
                    return
                }
            } else {
                // Элемент списка в proxy-groups (например: "      - Proxy-1")
                val listItemStyle = resolveTargetStyle(raw.substring(contentStart, codeEnd))
                if (listItemStyle != null) {
                    var ve = codeEnd
                    while (ve > contentStart && raw[ve - 1] == ' ') ve--
                    addStyle(listItemStyle, contentStart, ve)
                    return
                }
            }
        }

        highlightValue(raw, contentStart, codeEnd)
    }

    private fun findYamlKeyColon(raw: String, start: Int, end: Int): Int {
        var inSingle = false
        var inDouble = false
        var idx = start
        while (idx < end) {
            val ch = raw[idx]
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '"' && !inSingle) inDouble = !inDouble
            else if (ch == ':' && !inSingle && !inDouble) {
                if (idx + 1 == end || raw[idx + 1] == ' ' || raw[idx + 1] == '\t') {
                    return idx
                }
            }
            idx++
        }
        return -1
    }

    private fun AnnotatedString.Builder.highlightRuleTail(raw: String, start: Int, end: Int, isMatchRule: Boolean) {
        var segStart = start
        var segIdx = 0
        while (segStart < end) {
            val comma = raw.indexOf(',', segStart)
            val segEnd = if (comma == -1 || comma > end) end else comma
            val word = raw.substring(segStart, segEnd).trim()
            val isTargetSegment = isMatchRule || segIdx >= 1
            if (isTargetSegment) {
                when {
                    word == "no-resolve" || word == "src" -> addStyle(numberBoolStyle, segStart, segEnd)
                    else -> {
                        val st = resolveTargetStyle(word)
                        if (st != null) addStyle(st, segStart, segEnd)
                    }
                }
            }
            segIdx++
            segStart = if (comma == -1 || comma >= end) end else comma + 1
        }
    }

    private fun AnnotatedString.Builder.highlightValue(raw: String, start: Int, end: Int) {
        var s = start
        while (s < end && raw[s] == ' ') s++
        var e = end
        while (e > s && raw[e - 1] == ' ') e--
        if (s >= e) return

        val trimmed = raw.substring(s, e)
        resolveTargetStyle(trimmed)?.let {
            addStyle(it, s, e)
            return
        }

        if ((trimmed.startsWith('"') && trimmed.endsWith('"') && trimmed.length >= 2) ||
            (trimmed.startsWith('\'') && trimmed.endsWith('\'') && trimmed.length >= 2)
        ) {
            addStyle(stringStyle, s, e)
            return
        }

        when (trimmed) {
            "true", "false", "null", "~" -> {
                addStyle(numberBoolStyle, s, e)
                return
            }
            "DIRECT" -> {
                addStyle(directStyle, s, e)
                return
            }
            "REJECT" -> {
                addStyle(rejectStyle, s, e)
                return
            }
        }

        if (trimmed.all { it.isDigit() || it == '.' || it == '-' } && trimmed.any { it.isDigit() }) {
            addStyle(numberBoolStyle, s, e)
            return
        }

        var idx = s
        while (idx < e) {
            val q = raw[idx]
            if (q == '"' || q == '\'') {
                val close = raw.indexOf(q, idx + 1)
                if (close in (idx + 1) until e) {
                    val inner = raw.substring(idx + 1, close)
                    addStyle(resolveTargetStyle(inner) ?: stringStyle, idx, close + 1)
                    idx = close + 1
                    continue
                }
            }
            idx++
        }
    }
}

enum class YamlIssueSeverity { ERROR, WARNING }

data class YamlValidationIssue(
    val line: Int,
    val severity: YamlIssueSeverity,
    val message: String,
    val subject: String = ""
)

data class SimulatedRouteResult(
    val address: String,
    val ruleText: String,
    val targetProxy: String,
    val resolvedChain: List<String>
)

data class MihomoConfigErrorDiagnosis(
    val userMessage: String,
    val primaryLine: Int? = null,
    val detail: String = ""
)

object YamlValidatorAndSimulator {
    fun extractStructuralCoreFingerprint(baseYaml: String): String {
        val out = StringBuilder()
        var section = ""
        for (line in baseYaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val isTop = line[0] != ' ' && line[0] != '\t'
            if (isTop) {
                val key = t.substringBefore(":").trim().lowercase(java.util.Locale.US)
                section = key
                if (key in setOf("mixed-port", "port", "socks-port", "redir-port", "tproxy-port", "allow-lan", "bind-address", "external-controller")) {
                    out.append(t).append('\n')
                }
            } else if (section == "tun") {
                out.append("tun:").append(t).append('\n')
            } else if (section == "dns") {
                val subKey = t.substringBefore(":").trim().lowercase(java.util.Locale.US)
                if (subKey in setOf("enable", "listen", "enhanced-mode", "fake-ip-range", "ipv6")) {
                    out.append("dns:").append(t).append('\n')
                }
            }
        }
        return out.toString()
    }

    fun validateYaml(
        yaml: String,
        globalPriorityMode: Boolean = false
    ): List<YamlValidationIssue> =
        runCatching { validateYamlInternal(yaml, globalPriorityMode) }.getOrDefault(emptyList())

    private fun validateYamlInternal(
        yaml: String,
        globalPriorityMode: Boolean = false
    ): List<YamlValidationIssue> {
        val issues = mutableListOf<YamlValidationIssue>()
        val lines = yaml.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val definedProxies = LinkedHashSet<String>()
        val definedGroups = LinkedHashSet<String>()
        val seenNames = HashMap<String, String>() // lowerName -> section ("proxies" / "proxy-groups")
        val builtins = setOf(
            "DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE", "GLOBAL",
            "ByeDPI", "Zapret", "TG-WS", "TG-WS-Proxy", "TG_WS", "WDTT", "PWDTT"
        )
        val localOnlyNames = setOf("byedpi", "wdtt", "pwdtt", "tg-ws", "tg-ws-proxy", "tg_ws", "zapret")
        val trailingMods = setOf("no-resolve", "src", "raw")
        val modeTokens = setOf("DEFAULT", "CHAIN", "PRIO", "PRIORITY", "FALLBACK")

        var section = ""
        var matchSeen = false
        val ruleRefs = mutableListOf<Triple<Int, String, String>>() // lineNo, ruleLabel, target

        fun stripQuotes(v: String): String =
            v.trim().removeSurrounding("\"").removeSurrounding("'").trim()

        fun formatRuleLabel(rType: String, rValue: String): String {
            val shortVal = if (rValue.length > 36) rValue.take(35) + "…" else rValue
            return when (rType) {
                "MATCH" -> "MATCH"
                "DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN-REGEX",
                "PROCESS-NAME", "PROCESS-PATH", "IP-CIDR", "IP-CIDR6",
                "SRC-IP-CIDR", "GEOIP", "GEOSITE", "DST-PORT", "SRC-PORT",
                "RULE-SET", "UID" -> shortVal.ifBlank { rType }
                else -> if (shortVal.isNotBlank()) "$rType,$shortVal" else rType
            }
        }

        val proxyNameRegexInline = Regex("""^-\s*(?:\{\s*)?name\s*:\s*("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|[^,}]+)""")
        val proxyNameRegexLine = Regex("""^name\s*:\s*("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|[^,}]+)""")

        for (idx in lines.indices) {
            val lineNo = idx + 1
            val raw = lines[idx]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            val leading = raw.takeWhile { it == ' ' || it == '\t' }
            if (leading.contains('\t')) {
                issues.add(
                    YamlValidationIssue(
                        lineNo,
                        YamlIssueSeverity.ERROR,
                        "Отступ сделан табуляцией (Tab) — YAML требует обычные пробелы",
                        trimmed.take(40)
                    )
                )
            }

            var inS = false
            var inD = false
            var escaped = false
            var openBr = 0
            var openCur = 0
            var cut = raw.length
            for (i in raw.indices) {
                val c = raw[i]
                if (inD) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inD = false
                    }
                    continue
                }
                if (inS) {
                    if (c == '\'') inS = false
                    continue
                }
                when (c) {
                    '\'' -> inS = true
                    '"' -> inD = true
                    '#' -> if (i == 0 || raw[i - 1].isWhitespace()) {
                        cut = i
                        break
                    }
                    '[' -> openBr++
                    ']' -> openBr--
                    '{' -> openCur++
                    '}' -> openCur--
                }
            }
            val codePart = raw.substring(0, cut).trim()
            if (codePart.isNotEmpty()) {
                val snippet = codePart.take(40)
                if (inD) {
                    issues.add(
                        YamlValidationIssue(
                            lineNo,
                            YamlIssueSeverity.ERROR,
                            "Незакрытая двойная кавычка \" — добавьте закрывающую кавычку в конце значения",
                            snippet
                        )
                    )
                }
                if (openBr != 0) {
                    issues.add(
                        YamlValidationIssue(
                            lineNo,
                            YamlIssueSeverity.ERROR,
                            "Несбалансированные квадратные скобки [ ] — проверьте открытие и закрытие списка",
                            snippet
                        )
                    )
                }
                if (openCur != 0) {
                    issues.add(
                        YamlValidationIssue(
                            lineNo,
                            YamlIssueSeverity.ERROR,
                            "Несбалансированные фигурные скобки { } — проверьте открытие и закрытие блока",
                            snippet
                        )
                    )
                }
            }

            val isTop = raw[0] != ' ' && raw[0] != '\t'
            if (isTop) {
                if (codePart == "---" || codePart == "...") continue
                if (!codePart.contains(":")) {
                    issues.add(
                        YamlValidationIssue(
                            lineNo,
                            YamlIssueSeverity.ERROR,
                            "На верхнем уровне ожидается ключ вида «key: value» (или добавьте отступ пробелами)",
                            codePart.take(40)
                        )
                    )
                } else {
                    section = codePart.substringBefore(":").trim().lowercase(java.util.Locale.US)
                }
                continue
            }

            if (section == "proxies" || section == "proxy-groups") {
                val m = proxyNameRegexInline.find(codePart) ?: proxyNameRegexLine.find(codePart)
                if (m != null) {
                    val name = stripQuotes(m.groupValues[1])
                    if (name.isNotBlank()) {
                        val key = name.lowercase(java.util.Locale.US)
                        val prevSec = seenNames[key]
                        if (prevSec != null) {
                            val msg = if (prevSec == section) {
                                val kind = if (section == "proxies") "прокси" else "группа"
                                "Имя «$name» уже используется выше — каждый $kind должен иметь уникальное имя"
                            } else {
                                val otherSec = if (prevSec == "proxies") "2. Прокси" else "3. Группы и правила"
                                "Имя «$name» уже занято в разделе «$otherSec» — mihomo не допускает одинаковые имена прокси и групп"
                            }
                            issues.add(
                                YamlValidationIssue(
                                    lineNo,
                                    YamlIssueSeverity.ERROR,
                                    msg,
                                    if (section == "proxies") "Прокси «$name»" else "Группа «$name»"
                                )
                            )
                        } else {
                            seenNames[key] = section
                        }
                        if (section == "proxies") definedProxies.add(name) else definedGroups.add(name)
                    }
                }
            } else if (section == "rules") {
                if (codePart.startsWith("-")) {
                    val body = stripQuotes(codePart.removePrefix("-").trim())
                    if (body.isEmpty()) {
                        issues.add(
                            YamlValidationIssue(
                                lineNo,
                                YamlIssueSeverity.ERROR,
                                "Пустая строка правила после «-» — удалите её или допишите правило",
                                "-"
                            )
                        )
                        continue
                    }
                    val parts = body.split(",").map { it.trim() }
                    val rType = parts.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
                    val ruleLabel = formatRuleLabel(rType, parts.getOrNull(1).orEmpty())
                    if (matchSeen) {
                        val afterMatchMsg = if (rType == "MATCH") {
                            "Дубликат правила MATCH — первое правило MATCH выше уже перехватывает весь остальной трафик"
                        } else {
                            "Правило стоит ниже «MATCH» и никогда не сработает — перенесите его выше «MATCH»"
                        }
                        issues.add(
                            YamlValidationIssue(
                                lineNo,
                                YamlIssueSeverity.WARNING,
                                afterMatchMsg,
                                ruleLabel
                            )
                        )
                    }
                    if (rType == "AND" || rType == "OR" || rType == "NOT" || rType == "SUB-RULE") continue

                    fun checkMultiHopSemantics(modeTok: String, rawHops: List<String>) {
                        if (rawHops.any { it.isBlank() }) {
                            issues.add(
                                YamlValidationIssue(
                                    lineNo,
                                    YamlIssueSeverity.WARNING,
                                    "Лишняя запятая в списке узлов — уберите пустой элемент между запятыми",
                                    ruleLabel
                                )
                            )
                        }
                        val seenHops = HashSet<String>()
                        val dupHop = rawHops.firstOrNull { it.isNotBlank() && !seenHops.add(it.lowercase(java.util.Locale.US)) }
                        if (dupHop != null) {
                            issues.add(
                                YamlValidationIssue(
                                    lineNo,
                                    YamlIssueSeverity.WARNING,
                                    "Узел «$dupHop» указан в правиле больше одного раза — уберите дубликат",
                                    "$ruleLabel · ${rawHops.filter { it.isNotBlank() }.joinToString(", ")}"
                                )
                            )
                        }
                        val hops = ArrayList<String>()
                        for (h in rawHops) {
                            if (h.isBlank() || h.uppercase(java.util.Locale.US) in modeTokens) continue
                            if (hops.none { it.equals(h, ignoreCase = true) }) hops.add(h)
                        }
                        if (hops.size < 2) return
                        val explicitPrio = modeTok in setOf("PRIO", "PRIORITY", "FALLBACK")
                        val explicitChain = modeTok == "CHAIN"
                        val effectivePrio = when {
                            explicitPrio -> true
                            explicitChain -> false
                            else -> globalPriorityMode
                        }
                        val sep = if (effectivePrio) " > " else " → "
                        val modeTag = when {
                            explicitPrio -> "PRIO"
                            explicitChain -> "Цепочка"
                            effectivePrio -> "Приоритет (глоб.)"
                            else -> "Цепочка (глоб.)"
                        }
                        val hopSummary = "$ruleLabel · $modeTag: ${hops.joinToString(sep)}"

                        if (effectivePrio) {
                            val rejectHop = hops.firstOrNull { it.equals("REJECT", true) || it.equals("REJECT-DROP", true) }
                            if (rejectHop != null) {
                                issues.add(
                                    YamlValidationIssue(
                                        lineNo,
                                        YamlIssueSeverity.WARNING,
                                        "«$rejectHop» не работает как шаг в режиме «Приоритет» — уберите его из списка или задайте «$rejectHop» единственной целью",
                                        hopSummary
                                    )
                                )
                            }
                            val isDomainRule = rType == "DOMAIN" || rType == "DOMAIN-SUFFIX"
                            if (hops.first().equals("DIRECT", ignoreCase = true) && !isDomainRule) {
                                val nextHop = hops.getOrNull(1).orEmpty()
                                val swapHint = if (nextHop.isNotBlank()) " (например, PRIO,$nextHop,DIRECT)" else ""
                                issues.add(
                                    YamlValidationIssue(
                                        lineNo,
                                        YamlIssueSeverity.WARNING,
                                        "«DIRECT» стоит первым для правила не по домену: mihomo проверяет доступность по gstatic.com и почти всегда останется на DIRECT, даже если приложение/IP не работает напрямую. Поставьте прокси первым$swapHint или используйте доменное правило",
                                        hopSummary
                                    )
                                )
                            }
                        } else {
                            val hasDirect = hops.any { it.equals("DIRECT", ignoreCase = true) }
                            val rejectHop = hops.firstOrNull { it.equals("REJECT", true) || it.equals("REJECT-DROP", true) }
                            if (rejectHop != null) {
                                issues.add(
                                    YamlValidationIssue(
                                        lineNo,
                                        YamlIssueSeverity.WARNING,
                                        "«$rejectHop» нельзя использовать внутри цепочки — оставьте «$rejectHop» единственной целью или уберите его из списка узлов",
                                        hopSummary
                                    )
                                )
                            } else if (hasDirect) {
                                val otherHops = hops.filterNot { it.equals("DIRECT", true) }
                                val cleanHint = if (otherHops.isNotEmpty()) otherHops.joinToString(",") else "прокси"
                                val prioHint = "PRIO,${hops.joinToString(",")}"
                                issues.add(
                                    YamlValidationIssue(
                                        lineNo,
                                        YamlIssueSeverity.WARNING,
                                        "В режиме «Цепочка» узел «DIRECT» лишний (прокси и так подключается напрямую). Оставьте «$cleanHint» или переключите правило в «Приоритет» ($prioHint)",
                                        hopSummary
                                    )
                                )
                            }
                            for (hIdx in 1 until hops.size) {
                                val h = hops[hIdx]
                                if (h.lowercase(java.util.Locale.US) in localOnlyNames) {
                                    issues.add(
                                        YamlValidationIssue(
                                            lineNo,
                                            YamlIssueSeverity.WARNING,
                                            "Локальный прокси «$h» (127.0.0.1) стоит ${hIdx + 1}-м в цепочке: удалённый узел «${hops[hIdx - 1]}» не достучится до вашего 127.0.0.1. Поставьте «$h» первым или переключите правило в «Приоритет» (PRIO,${hops.joinToString(",")})",
                                            hopSummary
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (rType == "MATCH") {
                        matchSeen = true
                        val tailRaw = parts.drop(1).filterNot { it.lowercase(java.util.Locale.US) in trailingMods }
                        val firstToken = tailRaw.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
                        val hasMode = firstToken in modeTokens
                        val rawHops = if (hasMode) tailRaw.drop(1) else tailRaw
                        val nonBlankHops = rawHops.filter { it.isNotBlank() && it.uppercase(java.util.Locale.US) !in modeTokens }
                        if (nonBlankHops.isEmpty()) {
                            issues.add(
                                YamlValidationIssue(
                                    lineNo,
                                    YamlIssueSeverity.ERROR,
                                    "Не указана цель после MATCH (например, MATCH,DIRECT)",
                                    "MATCH"
                                )
                            )
                        } else {
                            checkMultiHopSemantics(if (hasMode) firstToken else "", rawHops)
                            nonBlankHops.forEach { hop -> ruleRefs.add(Triple(lineNo, ruleLabel, hop)) }
                        }
                    } else {
                        if (parts.size < 3 || parts[1].isBlank() || parts[2].isBlank()) {
                            issues.add(
                                YamlValidationIssue(
                                    lineNo,
                                    YamlIssueSeverity.ERROR,
                                    "Неполный формат правила — ожидается ТИП,ЗНАЧЕНИЕ,ЦЕЛЬ (например, DOMAIN-SUFFIX,example.com,DIRECT)",
                                    body.take(44)
                                )
                            )
                        } else {
                            val tailRaw = parts.drop(2).filterNot { it.lowercase(java.util.Locale.US) in trailingMods }
                            val firstToken = tailRaw.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
                            val hasMode = firstToken in modeTokens
                            val rawHops = if (hasMode) tailRaw.drop(1) else tailRaw
                            val nonBlankHops = rawHops.filter { it.isNotBlank() && it.uppercase(java.util.Locale.US) !in modeTokens }
                            if (nonBlankHops.isEmpty()) {
                                issues.add(
                                    YamlValidationIssue(
                                        lineNo,
                                        YamlIssueSeverity.ERROR,
                                        "После режима маршрута не указан прокси (например, ...,PRIO,DIRECT,Proxy1)",
                                        ruleLabel
                                    )
                                )
                            } else {
                                checkMultiHopSemantics(if (hasMode) firstToken else "", rawHops)
                                nonBlankHops.forEach { hop -> ruleRefs.add(Triple(lineNo, ruleLabel, hop)) }
                            }
                        }
                    }
                } else if (!codePart.startsWith("#")) {
                    issues.add(
                        YamlValidationIssue(
                            lineNo,
                            YamlIssueSeverity.ERROR,
                            "В разделе «rules» каждая строка правила должна начинаться с «- »",
                            codePart.take(40)
                        )
                    )
                }
            }
        }

        val knownLower = (definedProxies + definedGroups + builtins).map { it.lowercase(java.util.Locale.US) }.toSet()
        for ((lineNo, ruleLabel, target) in ruleRefs) {
            if (target.lowercase(java.util.Locale.US) !in knownLower) {
                issues.add(
                    YamlValidationIssue(
                        lineNo,
                        YamlIssueSeverity.WARNING,
                        "Прокси или группа «$target» не найдены в разделах «2. Прокси» и «3. Группы» — при запуске пойдёт через DIRECT",
                        ruleLabel
                    )
                )
            }
        }
        return issues.sortedWith(compareBy<YamlValidationIssue> { it.severity.ordinal }.thenBy { it.line })
    }

    /**
     * Преобразует техническую ошибку парсинга/перезагрузки mihomo в понятное описание
     * с указанием раздела и точного номера строки в пользовательском config.yaml.
     */
    fun explainMihomoConfigError(
        rawError: String,
        userYaml: String,
        runtimeYaml: String = userYaml
    ): MihomoConfigErrorDiagnosis {
        val cleanRaw = rawError.replace("\r\n", "\n").trim()
        if (cleanRaw.isEmpty()) {
            return MihomoConfigErrorDiagnosis("Неизвестная ошибка конфигурации ядра mihomo")
        }
        val stripped = cleanRaw
            .replace(Regex("""^(?:reload\s+)?(?:parse\s+config\.yaml\s*:\s*)+""", RegexOption.IGNORE_CASE), "")
            .trim()
        val userLines = userYaml.replace("\r\n", "\n").split("\n")
        val runtimeLines = runtimeYaml.replace("\r\n", "\n").split("\n")

        fun sectionTitleForLine(lines: List<String>, oneBasedLine: Int): String {
            var sec = "1. База"
            val limit = oneBasedLine.coerceAtMost(lines.size)
            for (i in 0 until limit) {
                val l = lines[i]
                val t = l.trim()
                if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                    val key = t.substringBefore(":").trim().lowercase(java.util.Locale.US)
                    sec = when (key) {
                        "proxies", "proxy-providers" -> "2. Прокси"
                        "proxy-groups", "rules", "rule-providers" -> "3. Группы и правила"
                        else -> if (sec == "1. База") "1. База" else sec
                    }
                }
            }
            return sec
        }

        fun snippetAt(lines: List<String>, oneBasedLine: Int): String =
            lines.getOrNull(oneBasedLine - 1)?.trim()?.take(72).orEmpty()

        fun stripQuotes(v: String): String =
            v.trim().removeSurrounding("\"").removeSurrounding("'").trim()

        data class NamedDecl(val name: String, val line: Int, val section: String, val isGroup: Boolean)

        fun collectNamedDecls(lines: List<String>): List<NamedDecl> {
            val out = mutableListOf<NamedDecl>()
            var sec = ""
            for (idx in lines.indices) {
                val raw = lines[idx]
                val t = raw.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                    sec = t.substringBefore(":").trim().lowercase(java.util.Locale.US)
                    continue
                }
                if (sec == "proxies" || sec == "proxy-groups") {
                    val m = Regex("""^-\s*(?:\{\s*)?name\s*:\s*([^,}#]+)""").find(t)
                        ?: Regex("""^name\s*:\s*([^,}#]+)""").find(t)
                    if (m != null) {
                        val nm = stripQuotes(m.groupValues[1])
                        if (nm.isNotBlank()) {
                            out.add(
                                NamedDecl(
                                    name = nm,
                                    line = idx + 1,
                                    section = if (sec == "proxies") "2. Прокси" else "3. Группы и правила",
                                    isGroup = sec == "proxy-groups"
                                )
                            )
                        }
                    }
                }
            }
            return out
        }

        fun extractRuleHopsLower(rawRuleLine: String): List<String> {
            val body = stripQuotes(rawRuleLine.trim().removePrefix("-").trim())
            val parts = body.split(",").map { it.trim() }
            val rType = parts.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
            val targetStart = if (rType == "MATCH") 1 else 2
            if (parts.size <= targetStart) return emptyList()
            val tail = parts.drop(targetStart).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
            val firstTok = tail.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
            val hops = if (firstTok in setOf("DEFAULT", "CHAIN", "PRIO", "PRIORITY", "FALLBACK")) tail.drop(1) else tail
            return hops.map { it.trim().lowercase(java.util.Locale.US) }.filter { it.isNotEmpty() }
        }

        fun findRuleLinesMentioningHops(lines: List<String>, hops: List<String>): List<Int> {
            val expected = hops.map { it.trim().lowercase(java.util.Locale.US) }.filter { it.isNotEmpty() }
            if (expected.isEmpty()) return emptyList()
            val found = mutableListOf<Int>()
            var inRules = false
            for (idx in lines.indices) {
                val raw = lines[idx]
                val t = raw.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                    inRules = t.startsWith("rules:")
                    continue
                }
                if (!inRules || !t.startsWith("-")) continue
                val parsedHops = extractRuleHopsLower(t)
                if (parsedHops == expected ||
                    (parsedHops.size >= expected.size && parsedHops.take(expected.size) == expected)
                ) {
                    found.add(idx + 1)
                }
            }
            return found
        }

        fun findLinesReferencingTarget(lines: List<String>, targetName: String): List<Int> {
            val wantLower = targetName.trim().lowercase(java.util.Locale.US)
            if (wantLower.isEmpty()) return emptyList()
            val found = mutableListOf<Int>()
            var sec = ""
            for (idx in lines.indices) {
                val raw = lines[idx]
                val t = raw.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                    sec = t.substringBefore(":").trim().lowercase(java.util.Locale.US)
                    continue
                }
                if (sec == "rules" && t.startsWith("-")) {
                    if (extractRuleHopsLower(t).any { it == wantLower }) found.add(idx + 1)
                } else if (sec == "proxy-groups" && t.startsWith("-")) {
                    val item = stripQuotes(t.removePrefix("-").substringBefore("#").trim())
                    if (item.equals(wantLower, ignoreCase = true)) found.add(idx + 1)
                }
            }
            return found
        }

        val userDecls = collectNamedDecls(userLines)

        // 1. Дубликат имени прокси / группы
        val dupRx = Regex("""(?:proxy\s+group|proxy)\s+(.+?)\s+is\s+the\s+duplicate\s+name""", RegexOption.IGNORE_CASE)
        dupRx.find(stripped)?.let { m ->
            val dupName = stripQuotes(m.groupValues[1])
            val matches = userDecls.filter { it.name.equals(dupName, ignoreCase = true) }
            val isSynthetic = dupName.startsWith("Цепочка ·") || dupName.startsWith("Приоритет ·")
            val synthRuleLines = if (isSynthetic) {
                val hopsStr = dupName
                    .removePrefix("Цепочка ·")
                    .removePrefix("Приоритет ·")
                    .replace(Regex("""\s+#\d+$"""), "")
                    .trim()
                val hops = hopsStr.split(Regex("""\s*(?:»>|»|\|)\s*""")).map { it.trim() }.filter { it.isNotEmpty() }
                findRuleLinesMentioningHops(userLines, hops)
            } else emptyList()

            val primaryLine = when {
                matches.size >= 2 -> matches[1].line
                matches.size == 1 -> matches[0].line
                synthRuleLines.isNotEmpty() -> synthRuleLines.first()
                else -> null
            }
            val msg = when {
                matches.size >= 2 -> {
                    val locs = matches.take(4).joinToString(", ") { "стр. ${it.line} (${it.section})" }
                    "Дубликат имени «$dupName»: встречается в $locs — переименуйте или удалите лишнюю запись"
                }
                matches.size == 1 && synthRuleLines.isNotEmpty() -> {
                    val ruleLocs = synthRuleLines.take(3).joinToString(", ") { "стр. $it" }
                    "Конфликт имени «$dupName»: объявлено в стр. ${matches[0].line} (${matches[0].section}) и совпадает с автоцепочкой из правил ($ruleLocs)"
                }
                synthRuleLines.isNotEmpty() -> {
                    val ruleLocs = synthRuleLines.take(3).joinToString(", ") { "стр. $it" }
                    val preview = snippetAt(userLines, synthRuleLines.first())
                    val tail = if (preview.isNotEmpty()) " («$preview»)" else ""
                    "Дубликат автоцепочки «$dupName» из правил (3. Группы и правила, $ruleLocs$tail)"
                }
                matches.size == 1 -> {
                    "Дубликат имени «$dupName» (стр. ${matches[0].line}, ${matches[0].section})"
                }
                else -> {
                    "Дубликат имени прокси/группы «$dupName» — проверьте разделы «2. Прокси» и «3. Группы и правила»"
                }
            }
            return MihomoConfigErrorDiagnosis(msg, primaryLine, cleanRaw)
        }

        // 2. Ссылка на несуществующий прокси/группу (включая ошибки развёртывания цепочек)
        val notFoundRx = Regex("""(?:proxy|group)\s*(?:\[([^\]]+)\]|"([^"]+)"|'([^']+)'|([^\s:]+))\s+(?:not\s+found|does\s+not\s+exist)|«([^»]+)»\s+не\s+найден""", RegexOption.IGNORE_CASE)
        notFoundRx.find(stripped)?.let { m ->
            val missing = (1..5).firstNotNullOfOrNull { idx -> m.groupValues.getOrNull(idx)?.takeIf { it.isNotBlank() } }?.trim().orEmpty()
            if (missing.isNotEmpty()) {
                val refLines = findLinesReferencingTarget(userLines, missing)
                val firstLine = refLines.firstOrNull()
                val modHint = if (missing.lowercase(java.util.Locale.US) in setOf("wdtt", "byedpi", "tg-ws", "zapret")) {
                    " (возможно, модуль выключен на Главной)"
                } else ""
                val msg = if (firstLine != null) {
                    val locs = refLines.take(3).joinToString(", ") { "стр. $it" }
                    val sec = sectionTitleForLine(userLines, firstLine)
                    val preview = snippetAt(userLines, firstLine)
                    val tail = if (preview.isNotEmpty()) " («$preview»)" else ""
                    "Не найден прокси/группа «$missing»$modHint — используется в $sec ($locs$tail)"
                } else {
                    "Не найден прокси/группа «$missing»$modHint — проверьте разделы «2. Прокси» и «3. Группы и правила»"
                }
                return MihomoConfigErrorDiagnosis(msg, firstLine, cleanRaw)
            }
        }

        // 3. Ошибка прокси/группы по индексу (0-based): "proxy 3: REALITY requires TLS"
        val indexedRx = Regex("""^(proxy\s+group|proxy)\s+(\d+)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        indexedRx.find(stripped)?.let { m ->
            val isGroup = m.groupValues[1].contains("group", ignoreCase = true)
            val idx0 = m.groupValues[2].toIntOrNull()
            val reason = m.groupValues[3].trim()
            if (idx0 != null) {
                val rtDecls = collectNamedDecls(runtimeLines).filter { it.isGroup == isGroup }
                val rtMatch = rtDecls.getOrNull(idx0)
                val userMatch = rtMatch?.let { rt ->
                    userDecls.firstOrNull { it.isGroup == isGroup && it.name.equals(rt.name, ignoreCase = true) }
                } ?: userDecls.filter { it.isGroup == isGroup }.getOrNull(idx0)
                val kindLabel = if (isGroup) "Группа" else "Прокси"
                val secLabel = if (isGroup) "3. Группы и правила" else "2. Прокси"
                val resolvedName = userMatch?.name ?: rtMatch?.name
                val lineNo = userMatch?.line
                val msg = when {
                    resolvedName != null && lineNo != null -> "$kindLabel «$resolvedName» (стр. $lineNo, $secLabel): $reason"
                    resolvedName != null -> "$kindLabel «$resolvedName» ($secLabel): $reason"
                    else -> "$kindLabel #${idx0 + 1} ($secLabel): $reason"
                }
                return MihomoConfigErrorDiagnosis(msg, lineNo, cleanRaw)
            }
        }

        // 4. Синтаксическая ошибка YAML с номером строки
        val yamlLineRx = Regex("""(?:yaml:\s*)?line\s+(\d+)\s*:\s*(.+)""", RegexOption.IGNORE_CASE)
        yamlLineRx.find(stripped)?.let { m ->
            val rtLineNo = m.groupValues[1].toIntOrNull()
            val reason = m.groupValues[2].lines().firstOrNull()?.trim().orEmpty()
            if (rtLineNo != null && rtLineNo > 0) {
                val rtText = runtimeLines.getOrNull(rtLineNo - 1)?.trim().orEmpty()
                val mappedUserLine = if (rtText.isNotEmpty()) {
                    userLines.indexOfFirst { it.trim() == rtText }.takeIf { it >= 0 }?.plus(1)
                } else null
                val finalLine = mappedUserLine ?: rtLineNo.coerceAtMost(userLines.size.coerceAtLeast(1))
                val sec = sectionTitleForLine(userLines, finalLine)
                val preview = snippetAt(userLines, finalLine)
                val tail = if (preview.isNotEmpty()) " («$preview»)" else ""
                return MihomoConfigErrorDiagnosis("Ошибка YAML (стр. $finalLine, $sec): $reason$tail", finalLine, cleanRaw)
            }
        }

        // 5. Ошибка правила по индексу
        val ruleIdxRx = Regex("""rules?(?:\[(\d+)\]|\s+(\d+))\s*[:\-]\s*(.+)""", RegexOption.IGNORE_CASE)
        ruleIdxRx.find(stripped)?.let { m ->
            val rIdx = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull()
            val reason = m.groupValues[3].trim()
            if (rIdx != null) {
                val rtRules = mutableListOf<String>()
                var inR = false
                for (l in runtimeLines) {
                    val t = l.trim()
                    if (t.isEmpty() || t.startsWith("#")) continue
                    if (l[0] != ' ' && l[0] != '\t' && t.contains(":")) { inR = t.startsWith("rules:"); continue }
                    if (inR && t.startsWith("-")) rtRules.add(t)
                }
                val targetRuleText = rtRules.getOrNull(rIdx).orEmpty()
                val userRuleLine = if (targetRuleText.isNotEmpty()) {
                    userLines.indexOfFirst { it.trim() == targetRuleText }.takeIf { it >= 0 }?.plus(1)
                } else null
                val msg = if (userRuleLine != null) {
                    "Ошибка в правиле (стр. $userRuleLine, 3. Группы и правила): $reason («${targetRuleText.take(64)}»)"
                } else {
                    "Ошибка в правиле #${rIdx + 1} (3. Группы и правила): $reason"
                }
                return MihomoConfigErrorDiagnosis(msg, userRuleLine, cleanRaw)
            }
        }

        val firstErr = validateYaml(userYaml).firstOrNull { it.severity == YamlIssueSeverity.ERROR }
        return if (firstErr != null) {
            val sec = sectionTitleForLine(userLines, firstErr.line)
            val subj = if (firstErr.subject.isNotBlank()) "[${firstErr.subject}] " else ""
            MihomoConfigErrorDiagnosis(
                userMessage = "$stripped · вероятная причина: стр. ${firstErr.line} ($sec) — $subj${firstErr.message}",
                primaryLine = firstErr.line,
                detail = cleanRaw
            )
        } else {
            MihomoConfigErrorDiagnosis(stripped.ifEmpty { cleanRaw }, null, cleanRaw)
        }
    }

    private fun ipv4ToLong(ip: String): Long? {
        val parts = ip.trim().split(".")
        if (parts.size != 4) return null
        var acc = 0L
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            acc = (acc shl 8) or n.toLong()
        }
        return acc
    }

    private fun matchIpv4Cidr(ip: String, cidr: String): Boolean {
        val ipVal = ipv4ToLong(ip) ?: return false
        val parts = cidr.trim().split("/")
        val netVal = ipv4ToLong(parts.firstOrNull().orEmpty()) ?: return false
        val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 32
        if (prefix !in 0..32) return false
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return (ipVal and mask) == (netVal and mask)
    }

    fun simulateRoute(
        combinedYaml: String,
        rawAddress: String,
        routingModeKey: String,
        globalGroup: String,
        globalChain: List<String>,
        liveGroupNow: Map<String, String> = emptyMap(),
        priorityMode: Boolean = false
    ): SimulatedRouteResult = runCatching {
        simulateRouteInternal(combinedYaml, rawAddress, routingModeKey, globalGroup, globalChain, liveGroupNow, priorityMode)
    }.getOrElse {
        val safeHost = rawAddress.trim().take(80).ifBlank { "invalid" }
        SimulatedRouteResult(safeHost, "Ошибка разбора", "DIRECT", listOf("DIRECT"))
    }

    private fun simulateRouteInternal(
        combinedYaml: String,
        rawAddress: String,
        routingModeKey: String,
        globalGroup: String,
        globalChain: List<String>,
        liveGroupNow: Map<String, String> = emptyMap(),
        priorityMode: Boolean = false
    ): SimulatedRouteResult {
        val cleanInput = rawAddress.trim()
            .trim { it == '"' || it == '\'' || it == '{' || it == '}' || it == '[' || it == ']' || it == '(' || it == ')' || it == ',' || it == ';' }
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .trim()
        val hostOnly = if (cleanInput.contains(":") && !cleanInput.startsWith("[") && cleanInput.count { it == ':' } == 1) {
            cleanInput.substringBefore(":")
        } else {
            cleanInput.removePrefix("[").substringBefore("]")
        }
        val hostLower = hostOnly.lowercase(java.util.Locale.US)
        val isIpv4 = ipv4ToLong(hostOnly) != null

        val liveNowLower = liveGroupNow.entries.associate { (k, v) -> k.trim().lowercase(java.util.Locale.US) to v }
        val staticGroupFirst = linkedMapOf<String, String>()
        run {
            var inGroups = false
            var curGroup = ""
            var inMembers = false
            for (line in combinedYaml.replace("\r\n", "\n").lines()) {
                val t = line.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (line[0] != ' ' && line[0] != '\t') {
                    inGroups = t.startsWith("proxy-groups:")
                    curGroup = ""
                    inMembers = false
                    continue
                }
                if (!inGroups) continue
                val nm = Regex("""^-\s*(?:\{\s*)?name\s*:\s*([^,}]+)""").find(t)
                if (nm != null) {
                    curGroup = nm.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
                    inMembers = false
                    continue
                }
                if (t.startsWith("proxies:")) {
                    inMembers = true
                    val inline = t.substringAfter("[").substringBefore("]", "")
                    if (inline.isNotBlank() && curGroup.isNotBlank()) {
                        val first = inline.split(",").firstOrNull()?.trim()?.removeSurrounding("\"")?.removeSurrounding("'").orEmpty()
                        if (first.isNotBlank()) staticGroupFirst.putIfAbsent(curGroup, first)
                        inMembers = false
                    }
                    continue
                }
                if (inMembers && t.startsWith("-") && curGroup.isNotBlank()) {
                    val m = t.removePrefix("-").trim().removeSurrounding("\"").removeSurrounding("'")
                    if (m.isNotBlank()) {
                        staticGroupFirst.putIfAbsent(curGroup, m)
                        inMembers = false
                    }
                } else if (t.contains(":")) {
                    inMembers = false
                }
            }
        }

        fun expandChain(target: String): List<String> {
            val out = mutableListOf<String>()
            var cur = target.trim().ifBlank { "DIRECT" }
            val visited = HashSet<String>()
            while (cur.isNotBlank() && visited.add(cur)) {
                out.add(cur)
                val next = liveGroupNow[cur]?.takeIf { it.isNotBlank() }
                    ?: liveNowLower[cur.lowercase(java.util.Locale.US)]?.takeIf { it.isNotBlank() }
                    ?: staticGroupFirst[cur]
                if (next.isNullOrBlank() || next == cur) break
                cur = next
            }
            return out
        }

        fun normalizePrioProbeDomain(ruleType: String, rawValue: String): String? {
            val rt = ruleType.trim().uppercase(java.util.Locale.US)
            if (rt != "DOMAIN" && rt != "DOMAIN-SUFFIX") return null
            val d = rawValue.trim()
                .lowercase(java.util.Locale.US)
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .substringBefore(":")
                .removePrefix("*.")
                .trimStart('.')
                .trimEnd('.')
            if (d.length < 4 || !d.contains('.')) return null
            if (d.endsWith(".local") || d.endsWith(".lan") || d.endsWith(".arpa") || d == "localhost") return null
            if (Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$").matches(d)) return null
            if (!Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$").matches(d)) return null
            return d
        }

        fun resolveMultiHop(
            tailRaw: List<String>,
            ruleType: String = "",
            ruleValue: String = ""
        ): Pair<String, List<String>> {
            val firstTok = tailRaw.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
            val explicitPrio = firstTok in setOf("PRIO", "PRIORITY", "FALLBACK")
            val explicitChain = firstTok == "CHAIN"
            val explicitDefault = firstTok == "DEFAULT"
            val hops = (if (explicitPrio || explicitChain || explicitDefault) tailRaw.drop(1) else tailRaw)
                .filter { it.isNotBlank() }
            if (hops.isEmpty()) return "DIRECT" to listOf("DIRECT")
            if (hops.size == 1) {
                val single = hops.first()
                return single to expandChain(single)
            }
            val effectivePriority = when {
                explicitPrio -> true
                explicitChain -> false
                else -> priorityMode
            }
            return if (effectivePriority) {
                val probeDomain = normalizePrioProbeDomain(ruleType, ruleValue)
                val basePrioName = "Приоритет · " + hops.joinToString(" | ")
                val domainPrioName = if (probeDomain != null) "$basePrioName ($probeDomain)" else null
                val prioName = domainPrioName ?: basePrioName
                val liveSelected = (if (domainPrioName != null) {
                    liveGroupNow[domainPrioName]?.takeIf { it.isNotBlank() }
                        ?: liveNowLower[domainPrioName.lowercase(java.util.Locale.US)]?.takeIf { it.isNotBlank() }
                } else null)
                    ?: liveGroupNow[basePrioName]?.takeIf { it.isNotBlank() }
                    ?: liveNowLower[basePrioName.lowercase(java.util.Locale.US)]?.takeIf { it.isNotBlank() }
                    ?: hops.first()
                val branch = expandChain(liveSelected)
                prioName to (listOf(prioName) + branch)
            } else {
                hops.first() to hops
            }
        }

        if (routingModeKey.equals("direct", true)) {
            return SimulatedRouteResult(hostOnly, "Режим Direct", "DIRECT", listOf("DIRECT"))
        }
        if (routingModeKey.equals("global", true)) {
            val hops = globalChain.filter { it.isNotBlank() }
            val target = when {
                hops.isNotEmpty() -> hops.joinToString(" → ")
                globalGroup.isNotBlank() -> globalGroup
                else -> "GLOBAL"
            }
            val chain = if (hops.size >= 2) hops else expandChain(target)
            return SimulatedRouteResult(hostOnly, "Режим Global", chain.firstOrNull() ?: target, chain)
        }

        var inRules = false
        for (line in combinedYaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (line[0] != ' ' && line[0] != '\t') {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val body = t.removePrefix("-").trim().removeSurrounding("\"").removeSurrounding("'")
            val parts = body.split(",").map { it.trim() }
            val rType = parts.firstOrNull().orEmpty().uppercase(java.util.Locale.US)
            if (rType == "MATCH") {
                val tailRaw = parts.drop(1).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
                val (target, chain) = resolveMultiHop(tailRaw, rType, "")
                return SimulatedRouteResult(hostOnly, "MATCH", target, chain)
            }
            if (parts.size < 3) continue
            val rVal = parts[1]
            val rValLower = rVal.lowercase(java.util.Locale.US)
            val tailRaw = parts.drop(2).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
            val matched = when (rType) {
                "DOMAIN" -> hostLower == rValLower
                "DOMAIN-SUFFIX" -> hostLower == rValLower || hostLower.endsWith(".$rValLower")
                "DOMAIN-KEYWORD" -> rValLower.isNotEmpty() && hostLower.contains(rValLower)
                "DOMAIN-REGEX" -> runCatching { Regex(rVal, RegexOption.IGNORE_CASE).containsMatchIn(hostOnly) }.getOrDefault(false)
                "IP-CIDR" -> isIpv4 && matchIpv4Cidr(hostOnly, rVal)
                "IP-CIDR6" -> !isIpv4 && hostLower.contains(":") && hostLower.startsWith(rValLower.substringBefore("/").trimEnd(':'))
                "GEOIP" -> (rValLower == "private" || rValLower == "lan") && isIpv4 && (
                    matchIpv4Cidr(hostOnly, "10.0.0.0/8") ||
                        matchIpv4Cidr(hostOnly, "172.16.0.0/12") ||
                        matchIpv4Cidr(hostOnly, "192.168.0.0/16") ||
                        matchIpv4Cidr(hostOnly, "127.0.0.0/8")
                    )
                else -> false
            }
            if (matched) {
                val (target, chain) = resolveMultiHop(tailRaw, rType, rVal)
                return SimulatedRouteResult(hostOnly, "$rType,$rVal", target, chain)
            }
        }
        return SimulatedRouteResult(hostOnly, "По умолчанию (DIRECT)", "DIRECT", listOf("DIRECT"))
    }
}
