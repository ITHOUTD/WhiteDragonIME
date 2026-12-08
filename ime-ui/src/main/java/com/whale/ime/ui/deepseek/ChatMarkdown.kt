package com.whale.ime.ui.deepseek

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser
import org.commonmark.renderer.text.TextContentRenderer
import com.whale.ime.ui.browser.explicitBrowserLink

private val extensions by lazy {
    listOf(TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create())
}
private val parser by lazy { Parser.builder().extensions(extensions).build() }
private val plainRenderer by lazy { TextContentRenderer.builder().extensions(extensions).build() }

internal fun markdownPlainText(raw: String): String =
    runCatching {
        val math = protectChatMath(raw)
        math.markers.replace(plainRenderer.render(parser.parse(math.markdown))) { marker ->
            math.formulas[marker.groupValues[1].toInt()].source
        }
    }.getOrDefault(raw)

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

@Composable
internal fun MarkdownMessage(source: String, onCopy: (String) -> Unit, onLink: (String) -> Unit) {
    val parsed = remember(source) {
        runCatching { protectChatMath(source).let { parser.parse(it.markdown) to it } }.getOrNull()
    }
    if (parsed == null) {
        Text(source, color = MaterialTheme.colorScheme.onSurface)
        return
    }
    val (document, math) = parsed
    val messageMath = rememberMessageMath(math)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        MarkdownBlocks(document, messageMath, onCopy, onLink)
    }
}

@Composable
private fun MarkdownBlocks(parent: Node, math: MessageMath, onCopy: (String) -> Unit, onLink: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var listNumber = (parent as? OrderedList)?.markerStartNumber ?: 1
    parent.children().forEach { child ->
        when (child) {
            is Heading -> MathText(
                RichText(child, onLink), math,
                style = (when (child.level) {
                    1 -> MaterialTheme.typography.titleLarge
                    2 -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.titleSmall
                }).copy(fontWeight = FontWeight.Bold),
            )
            is Paragraph -> MathText(RichText(child, onLink), math)
            is FencedCodeBlock -> when (child.info.substringBefore(' ').lowercase()) {
                "math", "latex", "tex" -> FencedMath(child.literal)
                else -> MarkdownCode(child.literal, child.info, onCopy)
            }
            is IndentedCodeBlock -> MarkdownCode(child.literal, "", onCopy)
            is ThematicBreak -> HorizontalDivider()
            is BlockQuote -> Column(
                Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(6.dp)).padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) { MarkdownBlocks(child, math, onCopy, onLink) }
            is BulletList, is OrderedList -> MarkdownBlocks(child, math, onCopy, onLink)
            is ListItem -> {
                val task = child.firstChild as? TaskListItemMarker
                val marker = when {
                    task != null -> if (task.isChecked) "☑" else "☐"
                    parent is OrderedList -> (listNumber++).toString() + "."
                    else -> "•"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(marker, color = colors.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MarkdownBlocks(child, math, onCopy, onLink)
                    }
                }
            }
            is TableBlock -> Column(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(6.dp)).padding(5.dp),
            ) {
                child.children().forEach { section ->
                    section.children().forEach { row ->
                        Row {
                            row.children().forEach { cell ->
                                MathText(RichText(cell, onLink), math,
                                    Modifier.widthIn(min = 86.dp, max = 240.dp).padding(5.dp))
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
            is HtmlBlock -> Text(child.literal, color = colors.onSurface)
        }
    }
}

@Composable
private fun MarkdownCode(code: String, info: String, onCopy: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp)).padding(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(info.substringBefore(' ').ifBlank { "代码" }, style = MaterialTheme.typography.labelMedium)
            PanelAction("复制代码") { onCopy(code.trimEnd('\n')) }
        }
        Text(code.trimEnd('\n'), Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            fontFamily = FontFamily.Monospace, color = colors.onSurface, softWrap = false)
    }
}

@Composable
private fun RichText(node: Node, onLink: (String) -> Unit): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return buildAnnotatedString {
        fun add(parent: Node) {
            parent.children().forEach { child ->
                when (child) {
                    is org.commonmark.node.Text -> append(child.literal)
                    is SoftLineBreak, is HardLineBreak -> append('\n')
                    is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { add(child) }
                    is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { add(child) }
                    is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { add(child) }
                    is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceContainerHigh)) {
                        append(child.literal)
                    }
                    is Link -> {
                        val uri = explicitBrowserLink(child.destination)
                        if (uri == null) add(child) else withLink(LinkAnnotation.Clickable(
                            tag = uri, styles = TextLinkStyles(style = SpanStyle(color = colors.primary,
                                textDecoration = TextDecoration.Underline)),
                            linkInteractionListener = { onLink(uri) },
                        )) { add(child) }
                    }
                    is HtmlInline -> append(child.literal)
                    else -> add(child)
                }
            }
        }
        add(node)
    }
}
