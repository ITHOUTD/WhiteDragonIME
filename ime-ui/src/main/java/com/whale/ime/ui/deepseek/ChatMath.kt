package com.whale.ime.ui.deepseek

import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

internal data class ChatFormula(val source: String, val latex: String, val display: Boolean)

internal data class ChatMath(val markdown: String, val formulas: List<ChatFormula>, val markers: Regex)

private val mathOpen = Regex("""\\\(|\\\[|\$\$?""")
private val spanParser by lazy { Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build() }
private const val MAX_FORMULA_LENGTH = 4096

/** Reserve formula source before Markdown consumes TeX backslashes, underscores, or table pipes. */
internal fun protectChatMath(source: String): ChatMath {
    val formulas = mutableListOf<ChatFormula>()
    var prefix = "\uE000"
    while (prefix in source) prefix += "\uE002"
    val markers = Regex(Regex.escape(prefix) + """([0-9]+)\uE001""")
    if (!mathOpen.containsMatchIn(source)) return ChatMath(source, emptyList(), markers)

    val excluded = mutableListOf<IntRange>()
    fun collect(node: Node) {
        if (node is Code || node is FencedCodeBlock || node is IndentedCodeBlock ||
            node is Link || node is HtmlBlock || node is HtmlInline) {
            val spans = node.sourceSpans
            val first = spans.firstOrNull() ?: return
            val last = spans.last()
            excluded += first.inputIndex until last.inputIndex + last.length
        } else {
            generateSequence(node.firstChild) { it.next }.forEach(::collect)
        }
    }
    collect(spanParser.parse(source))
    excluded.sortBy { it.first }

    var consumed = 0
    var cursor = 0
    var excludedAt = 0
    val rewritten = buildString {
        while (formulas.size < 120) {
            val match = mathOpen.find(source, cursor) ?: break
            val start = match.range.first
            cursor = match.range.last + 1
            while (excludedAt < excluded.size && excluded[excludedAt].last < start) excludedAt++
            val nextExcluded = excluded.getOrNull(excludedAt)
            if (nextExcluded != null && start in nextExcluded) {
                cursor = nextExcluded.last + 1
                continue
            }
            if (source.escapedAt(start)) continue
            val opening = match.value
            val closing = when (opening) {
                """\(""" -> """\)"""
                """\[""" -> """\]"""
                else -> opening
            }
            val display = opening == "$$" || opening == """\["""
            val singleDollar = opening == "$"
            if (singleDollar && source.getOrNull(cursor)?.isWhitespace() != false) continue
            val limit = minOf(source.length, cursor + MAX_FORMULA_LENGTH, nextExcluded?.first ?: source.length)
            var end = source.indexOf(closing, cursor)
            while (end in cursor until limit && (
                    source.escapedAt(end) || singleDollar && (
                        source.getOrNull(end + 1)?.isDigit() == true ||
                            source.getOrNull(end + 1) == '$' || source.getOrNull(end - 1) == '$' ||
                            source.getOrNull(end - 1)?.isWhitespace() == true
                        ))) {
                end = source.indexOf(closing, end + closing.length)
            }
            if (end !in cursor until limit || end + closing.length > (nextExcluded?.first ?: source.length)) continue
            val latex = source.substring(cursor, end)
            if (latex.isBlank() || !display && '\n' in latex) continue
            val stop = end + closing.length
            append(source, consumed, start)
            append(prefix).append(formulas.size).append('\uE001')
            formulas += ChatFormula(source.substring(start, stop), latex.trim(), display)
            consumed = stop
            cursor = stop
        }
        append(source, consumed, source.length)
    }
    return ChatMath(rewritten, formulas, markers)
}

private fun String.escapedAt(index: Int): Boolean {
    var previous = index - 1
    while (previous >= 0 && this[previous] == '\\') previous--
    return (index - 1 - previous) % 2 != 0
}
