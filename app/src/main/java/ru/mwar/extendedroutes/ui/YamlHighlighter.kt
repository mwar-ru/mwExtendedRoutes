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
    private val changeHighlightRange: TextRange? = null
) : VisualTransformation {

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
        color = if (isDark) Color(0xFF34D399) else Color(0xFF047857),
        fontWeight = FontWeight.SemiBold
    )
    private val rejectStyle = SpanStyle(
        color = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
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

        // Пропускаем начальные пробелы
        var i = start
        while (i < end && (raw[i] == ' ' || raw[i] == '\t')) i++
        if (i >= end) return

        // Целая строка-комментарий
        if (raw[i] == '#') {
            addStyle(commentStyle, i, end)
            return
        }

        // Ищем inline-комментарий вне кавычек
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

        // Элемент списка "- ..."
        var contentStart = i
        var isListItem = false
        if (raw[i] == '-' && (i + 1 == codeEnd || raw[i + 1] == ' ')) {
            addStyle(dashStyle, i, i + 1)
            isListItem = true
            contentStart = i + 1
            while (contentStart < codeEnd && raw[contentStart] == ' ') contentStart++
        }

        // Проверка на YAML-ключ "key:" (до двоеточия, за которым пробел или конец строки)
        val colonIdx = findYamlKeyColon(raw, contentStart, codeEnd)
        if (colonIdx > contentStart) {
            val isTopLevel = (i == start) && !isListItem
            addStyle(if (isTopLevel) sectionKeyStyle else keyStyle, contentStart, colonIdx + 1)
            highlightValue(raw, colonIdx + 1, codeEnd)
            return
        }

        // Проверка на правило mihomo в списке: "- RULE-TYPE,arg,TARGET"
        if (isListItem && contentStart < codeEnd) {
            val firstComma = raw.indexOf(',', contentStart)
            if (firstComma in (contentStart + 1) until codeEnd) {
                val token = raw.substring(contentStart, firstComma).trim()
                if (token in ruleTypes) {
                    addStyle(ruleTypeStyle, contentStart, firstComma)
                    highlightRuleTail(raw, firstComma + 1, codeEnd)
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

    private fun AnnotatedString.Builder.highlightRuleTail(raw: String, start: Int, end: Int) {
        var segStart = start
        while (segStart < end) {
            val comma = raw.indexOf(',', segStart)
            val segEnd = if (comma == -1 || comma > end) end else comma
            val word = raw.substring(segStart, segEnd).trim()
            when (word) {
                "DIRECT" -> addStyle(directStyle, segStart, segEnd)
                "REJECT", "REJECT-DROP" -> addStyle(rejectStyle, segStart, segEnd)
                "no-resolve" -> addStyle(numberBoolStyle, segStart, segEnd)
            }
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

        // Подсветка строк в кавычках внутри массивов/объектов
        var idx = s
        while (idx < e) {
            val q = raw[idx]
            if (q == '"' || q == '\'') {
                val close = raw.indexOf(q, idx + 1)
                if (close in (idx + 1) until e) {
                    addStyle(stringStyle, idx, close + 1)
                    idx = close + 1
                    continue
                }
            }
            idx++
        }
    }
}
