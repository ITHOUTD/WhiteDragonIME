package com.whale.ime.ui.deepseek

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ratex.DisplayList
import io.ratex.RaTeXEngine
import io.ratex.RaTeXFontLoader
import io.ratex.RaTeXRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val layoutsCache = android.util.LruCache<Pair<ChatFormula, Int>, DisplayList>(64)

internal class MessageMath(
    val source: ChatMath,
    val layouts: Map<Int, DisplayList>,
)

@Composable
internal fun rememberMessageMath(source: ChatMath): MessageMath {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val context = LocalContext.current.applicationContext
    val layouts by produceState(emptyMap<Int, DisplayList>(), source, color) {
        value = emptyMap()
        if (source.formulas.isEmpty()) return@produceState
        try {
            withContext(Dispatchers.IO) { RaTeXFontLoader.ensureLoaded(context) }
            value = buildMap {
                source.formulas.forEachIndexed { index, formula ->
                    val cacheKey = formula to color
                    val layout = try {
                        layoutsCache[cacheKey] ?: RaTeXEngine.parse(formula.latex, formula.display, color)
                            .also { layoutsCache.put(cacheKey, it) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    if (layout != null && layout.width > 0 && layout.width.isFinite() &&
                        (layout.height + layout.depth).let { it > 0 && it.isFinite() }) put(index, layout)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: LinkageError) {
            // Text fallback also allows devices without the matching native ABI to read the reply.
        } catch (_: Exception) {
            // Keep the source readable if font initialization fails.
        }
    }
    return MessageMath(source, layouts)
}

@Composable
internal fun MathText(
    text: AnnotatedString,
    math: MessageMath,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
) {
    val color = MaterialTheme.colorScheme.onSurface
    val effectiveStyle = LocalTextStyle.current.merge(style)
    val fontSize = effectiveStyle.fontSize.takeUnless { it == TextUnit.Unspecified } ?: 16.sp
    val density = LocalDensity.current
    val fontPx = with(density) { fontSize.toPx() }
    val matches = remember(text, math.source) { math.source.markers.findAll(text.text).toList() }
    if (matches.isEmpty()) {
        Text(text, modifier, color = color, style = effectiveStyle)
        return
    }
    Column(modifier) {
        val inline = mutableMapOf<String, InlineTextContent>()
        var builder = AnnotatedString.Builder()
        var cursor = 0
        val flushLine: @Composable () -> Unit = {
            val content = builder.toAnnotatedString()
            if (content.isNotBlank()) Text(content, color = color, style = effectiveStyle, inlineContent = inline.toMap())
            builder = AnnotatedString.Builder()
            inline.clear()
        }
        for (match in matches) {
            val index = match.groupValues[1].toIntOrNull() ?: continue
            val formula = math.source.formulas.getOrNull(index) ?: continue
            val layout = math.layouts[index]
            builder.append(text, cursor, match.range.first)
            cursor = match.range.last + 1
            if (layout == null) {
                builder.append(formula.source)
            } else {
                val renderer = remember(layout, fontPx) { RaTeXRenderer(layout, fontPx, RaTeXFontLoader::getTypeface) }
                val width = renderer.widthPx + 2f
                val height = renderer.totalHeightPx
                if (formula.display || layout.width > 18) {
                    flushLine()
                    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                        DrawFormula(renderer, formula.source,
                            Modifier.size(with(density) { width.toDp() }, with(density) { height.toDp() }))
                    }
                } else {
                    val key = index.toString()
                    builder.appendInlineContent(key, formula.source)
                    inline[key] = InlineTextContent(
                        Placeholder(with(density) { width.toSp() }, with(density) { height.toSp() },
                            PlaceholderVerticalAlign.TextCenter),
                    ) { DrawFormula(renderer, formula.source, Modifier.fillMaxSize()) }
                }
            }
        }
        builder.append(text, cursor, text.length)
        flushLine()
    }
}

@Composable
private fun DrawFormula(renderer: RaTeXRenderer, source: String, modifier: Modifier) {
    Canvas(modifier.semantics { contentDescription = source }) {
        drawIntoCanvas { renderer.draw(it.nativeCanvas) }
    }
}

@Composable
internal fun FencedMath(latex: String) {
    val marked = remember(latex) {
        ChatMath("m0", listOf(ChatFormula(latex.trimEnd(), latex.trim(), display = true)), Regex("m(0)"))
    }
    if (latex.length in 1..4096) MathText(buildAnnotatedString { append(marked.markdown) }, rememberMessageMath(marked))
    else Text(latex, color = MaterialTheme.colorScheme.onSurface)
}
