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
 *   DIRECT (зелёный), REJECT (красный), PWDTT/ByeDPI/Zapret (оранжевый), TG-WS (фирменный синий Telegram #2AABEE).
 * - Соседние цвета в пуле из 30 оттенков максимально контрастны.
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

    private val DARK_POOL = listOf(
        Color(0xFFA78BFA), // 0: Violet
        Color(0xFF2DD4BF), // 1: Teal
        Color(0xFFF472B6), // 2: Hot Pink
        Color(0xFF818CF8), // 3: Indigo
        Color(0xFFE879F9), // 4: Fuchsia
        Color(0xFF5EEAD4), // 5: Aquamarine
        Color(0xFFFB7185), // 6: Rose
        Color(0xFF93C5FD), // 7: Periwinkle (distinct from TG #2AABEE)
        Color(0xFFC084FC), // 8: Orchid
        Color(0xFF67E8F9), // 9: Ice Cyan
        Color(0xFFF9A8D4), // 10: Flamingo Pink
        Color(0xFF6366F1), // 11: Cobalt Indigo
        Color(0xFF14B8A6), // 12: Deep Teal
        Color(0xFFD946EF), // 13: Magenta
        Color(0xFFA5B4FC), // 14: Lavender Blue
        Color(0xFFFDA4AF), // 15: Coral Rose
        Color(0xFF7C3AED), // 16: Amethyst
        Color(0xFF22D3EE), // 17: Turquoise
        Color(0xFFEC4899), // 18: Cerise
        Color(0xFF60A5FA), // 19: Royal Blue
        Color(0xFFD8B4FE), // 20: Lilac
        Color(0xFF06B6D4), // 21: Sea Cyan
        Color(0xFFE11D48), // 22: Berry Crimson
        Color(0xFF8B5CF6), // 23: Iris Purple
        Color(0xFF99F6E4), // 24: Mint Aqua
        Color(0xFFF0ABFC), // 25: Heliotrope
        Color(0xFF4F46E5), // 26: Ultramarine
        Color(0xFFBE185D), // 27: Plum Berry
        Color(0xFF0D9488), // 28: Pine Teal
        Color(0xFFC4B5FD)  // 29: Soft Violet
    )

    private val LIGHT_POOL = listOf(
        Color(0xFF6D28D9), // 0: Violet
        Color(0xFF0F766E), // 1: Teal
        Color(0xFFDB2777), // 2: Hot Pink
        Color(0xFF4338CA), // 3: Indigo
        Color(0xFFA21CAF), // 4: Fuchsia
        Color(0xFF0D9488), // 5: Aquamarine
        Color(0xFFE11D48), // 6: Rose
        Color(0xFF1D4ED8), // 7: Royal Cobalt
        Color(0xFF7E22CE), // 8: Orchid
        Color(0xFF0E7490), // 9: Deep Cyan
        Color(0xFFBE185D), // 10: Flamingo Berry
        Color(0xFF3730A3), // 11: Cobalt Indigo
        Color(0xFF115E59), // 12: Deep Teal
        Color(0xFF86198F), // 13: Magenta
        Color(0xFF4F46E5), // 14: Lavender Indigo
        Color(0xFFBE123C), // 15: Coral Rose
        Color(0xFF5B21B6), // 16: Amethyst
        Color(0xFF0891B2), // 17: Turquoise
        Color(0xFF9D174D), // 18: Cerise
        Color(0xFF1E40AF), // 19: Royal Blue
        Color(0xFF9333EA), // 20: Lilac
        Color(0xFF155E75), // 21: Sea Cyan
        Color(0xFF9F1239), // 22: Berry Crimson
        Color(0xFF6B21A8), // 23: Iris Purple
        Color(0xFF047857), // 24: Mint Teal
        Color(0xFFC026D3), // 25: Heliotrope
        Color(0xFF312E81), // 26: Ultramarine
        Color(0xFF831843), // 27: Plum Berry
        Color(0xFF134E4A), // 28: Pine Teal
        Color(0xFF7C3AED)  // 29: Soft Violet
    )

    fun reservedColorOrNull(name: String, isDark: Boolean): Color? {
        val norm = name.trim().uppercase(Locale.US)
        if (norm.isEmpty()) return null
        return when {
            norm == "DIRECT" -> if (isDark) DARK_DIRECT else LIGHT_DIRECT
            norm == "REJECT" || norm == "REJECT-DROP" || norm == "PASS" -> if (isDark) DARK_REJECT else LIGHT_REJECT
            norm == "PWDTT" || norm == "BYEDPI" || norm == "PROXY-BYEDPI" || norm == "ZAPRET" || norm == "PROXY-ZAPRET" ->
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
        val slotByLower = LinkedHashMap<String, Int>()
        val colorByLower = LinkedHashMap<String, Color>()
        val result = LinkedHashMap<String, Color>()

        fun allocateSlot(seedName: String): Int {
            if (usedSlots.all { it }) usedSlots.fill(false)
            val base = fnv1aSlot(seedName, pool.size)
            for (step in 0 until pool.size) {
                val idx = (base + step) % pool.size
                if (!usedSlots[idx]) {
                    usedSlots[idx] = true
                    return idx
                }
            }
            return base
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
    private val proxyColors: Map<String, Color> = emptyMap()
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
