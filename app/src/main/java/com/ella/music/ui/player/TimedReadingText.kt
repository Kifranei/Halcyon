package com.ella.music.ui.player

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ella.music.data.model.LyricWord

internal val LocalLyricTextOutline = compositionLocalOf<Color?> { null }

@Composable
internal fun LyricAuxiliaryText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    softWrap: Boolean = true,
    overflow: TextOverflow = TextOverflow.Clip,
    fillModifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    val color = LocalLyricTextOutline.current
    if (color == null) {
        BasicText(
            text = text, style = style, maxLines = maxLines, softWrap = softWrap, overflow = overflow,
            onTextLayout = onTextLayout, modifier = modifier.then(fillModifier)
        )
        return
    }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        text = text, style = style, maxLines = maxLines, softWrap = softWrap, overflow = overflow,
        onTextLayout = { layout = it; onTextLayout?.invoke(it) },
        modifier = modifier.drawBehind {
            layout?.let { drawText(it, color = color, drawStyle = Stroke(1.dp.toPx())) }
        }.then(fillModifier)
    )
}

internal data class ReadingSpan(val start: Int, val end: Int, val fromMs: Long, val untilMs: Long)

internal fun readingSpans(text: String, words: List<LyricWord>): List<ReadingSpan> {
    var cursor = 0
    var previousEnd = Long.MIN_VALUE
    return words.map { word ->
        val token = word.text.trim()
        val start = text.indexOf(token, cursor)
        if (token.isEmpty() || start < 0 || word.startMs < previousEnd || word.endMs <= word.startMs) {
            return emptyList()
        }
        cursor = start + token.length
        previousEnd = word.endMs
        ReadingSpan(start, cursor, word.startMs, word.endMs)
    }
}

/** Preserve the original shaping and wrapping; only the draw mask follows the clock. */
@Composable
internal fun TimedReadingText(
    text: String,
    words: List<LyricWord>,
    position: State<Long>,
    active: Boolean,
    style: TextStyle,
    unsungAlpha: Float,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true
) {
    val spans = remember(text, words) { readingSpans(text, words) }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val sweep = if (!active || spans.isEmpty()) Modifier else Modifier.drawWithCache {
        val path = Path()
        onDrawWithContent {
            val result = layout
            val now = position.value
            if (result == null || now >= spans.last().untilMs || now == Long.MIN_VALUE) {
                drawContent()
                return@onDrawWithContent
            }
            val span = spans.first { now < it.untilMs }
            val progress = ((now - span.fromMs).toFloat() / (span.untilMs - span.fromMs)).coerceIn(0f, 1f)
            val first = result.getLineForOffset(span.start)
            val last = result.getLineForOffset(span.end - 1)
            val line = first + ((last - first + 1) * progress).toInt().coerceAtMost(last - first)
            val localProgress = progress * (last - first + 1) - (line - first)
            val start = maxOf(span.start, result.getLineStart(line))
            val end = minOf(span.end, result.getLineEnd(line)) - 1
            val rtl = result.getBidiRunDirection(start) == ResolvedTextDirection.Rtl
            val a = result.getBoundingBox(start)
            val b = result.getBoundingBox(end.coerceAtLeast(start))
            val x = if (rtl) a.right + (b.left - a.right) * localProgress
                else a.left + (b.right - a.left) * localProgress
            val top = result.getLineTop(line)
            path.reset()
            if (line > 0) path.addRect(Rect(0f, 0f, size.width, top))
            path.addRect(Rect(if (rtl) x else 0f, top, if (rtl) size.width else x, result.getLineBottom(line)))
            clipPath(path) { this@onDrawWithContent.drawContent() }
            clipPath(path, ClipOp.Difference) { drawText(result, alpha = unsungAlpha) }
        }
    }
    LyricAuxiliaryText(
        text = text,
        style = style,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        softWrap = !singleLine,
        overflow = TextOverflow.Clip,
        onTextLayout = { layout = it },
        modifier = modifier,
        fillModifier = sweep
    )
}
