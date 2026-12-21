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
    var previousStart = Long.MIN_VALUE
    val result = mutableListOf<ReadingSpan>()
    for (word in words) {
        val token = word.text.trim()
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        if (token.isEmpty()) continue
        if (!text.regionMatches(cursor, token, 0, token.length) || word.startMs < previousStart && word.endMs > word.startMs) return emptyList()
        val start = cursor
        cursor += token.length
        if (word.endMs > word.startMs) {
            previousStart = word.startMs
            result += ReadingSpan(start, cursor, word.startMs, word.endMs)
        }
    }
    return result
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
    var track by remember(text, spans) { mutableStateOf<SweepTrack?>(null) }
    val clampedUnsung = unsungAlpha.coerceIn(0f, 1f)
    // When timed reading spans exist and the row is inactive, keep the dimmed color instead of
    // dropping the sweep mask and flashing full-bright style.color during exit transitions.
    val effectiveStyle = if (!active && spans.isNotEmpty()) {
        style.copy(color = style.color.copy(alpha = style.color.alpha * clampedUnsung))
    } else {
        style
    }
    val sweep = if (!active || spans.isEmpty()) Modifier else Modifier.drawWithCache {
        val path = Path()
        onDrawWithContent {
            val result = layout
            val trajectory = track
            val now = position.value
            if (result == null || trajectory == null) {
                drawContent()
                return@onDrawWithContent
            }
            if (now == Long.MIN_VALUE) {
                drawText(result, alpha = clampedUnsung)
                return@onDrawWithContent
            }
            path.reset()
            trajectory.staticBounds.forEach { path.addRect(it) }
            trajectory.segments.forEach { segment ->
                val fraction = segment.fraction(now)
                if (fraction > 0f) {
                    val rect = segment.bounds
                    val x = if (segment.rtl) rect.right - rect.width * fraction else rect.left + rect.width * fraction
                    path.addRect(Rect(if (segment.rtl) x else rect.left, rect.top,
                        if (segment.rtl) rect.right else x, rect.bottom))
                }
            }
            clipPath(path) { this@onDrawWithContent.drawContent() }
            clipPath(path, ClipOp.Difference) { drawText(result, alpha = clampedUnsung) }
        }
    }
    LyricAuxiliaryText(
        text = text,
        style = effectiveStyle,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        softWrap = !singleLine,
        overflow = TextOverflow.Clip,
        onTextLayout = { com.ella.music.player.LyricRenderMetrics.measured(); layout = it; track = buildSweepTrack(it, spans) },
        modifier = modifier,
        fillModifier = sweep
    )
}
