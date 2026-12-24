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
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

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

internal fun readingSpans(
    text: String,
    segments: List<PreparedPronSegment>
): List<ReadingSpan> {
    var cursor = 0
    var previousStart = Long.MIN_VALUE
    val result = mutableListOf<ReadingSpan>()
    for (segment in segments) {
        val token = segment.text.trim()
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        if (token.isEmpty()) continue
        val timed = segment.timing as? SegmentTiming.Timed
        val validTimed = timed != null && timed.endMs >= timed.startMs
        if (!text.regionMatches(cursor, token, 0, token.length) ||
            (validTimed && timed.startMs < previousStart)
        ) {
            return emptyList()
        }
        val start = cursor
        cursor += token.length
        if (validTimed) {
            previousStart = timed.startMs
            result += ReadingSpan(start, cursor, timed.startMs, timed.endMs)
        }
    }
    return result
}

internal fun readingSpansFromParts(
    text: String,
    parts: List<com.ella.music.data.model.TimedTextPart>
): List<ReadingSpan> {
    var cursor = 0
    var previousStart = Long.MIN_VALUE
    val result = mutableListOf<ReadingSpan>()
    for (part in parts) {
        val token = part.text.trim()
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        if (token.isEmpty()) continue
        val pStart = part.startMs
        val pEnd = part.endMs
        val validTimed = pStart != null && pEnd != null && pEnd >= pStart
        if (!text.regionMatches(cursor, token, 0, token.length) ||
            (validTimed && pStart < previousStart)
        ) {
            return emptyList()
        }
        val start = cursor
        cursor += token.length
        if (validTimed) {
            previousStart = pStart
            result += ReadingSpan(start, cursor, pStart, pEnd)
        }
    }
    return result
}

private fun ContentDrawScope.drawHighlightedReadingContent(
    result: TextLayoutResult,
    useRainbow: Boolean,
    rainbowAlpha: Float
) {
    if (useRainbow) {
        drawRainbowTextLayout(result, rainbowAlpha)
    } else {
        drawContent()
    }
}

private fun DrawScope.drawRainbowTextLayout(
    result: TextLayoutResult,
    alpha: Float
) {
    if (result.lineCount <= 0) return
    val resolvedAlpha = alpha.coerceIn(0f, 1f)
    for (lineIdx in 0 until result.lineCount) {
        val lineLeft = result.getLineLeft(lineIdx)
        val lineRight = result.getLineRight(lineIdx)
        val lineTop = result.getLineTop(lineIdx)
        val lineBottom = result.getLineBottom(lineIdx)
        val lineWidth = (lineRight - lineLeft).coerceAtLeast(1f)
        val isLineRtl = result.getParagraphDirection(result.getLineStart(lineIdx)) == ResolvedTextDirection.Rtl
        val brush = karaokeRainbowLineBrush(
            alpha = resolvedAlpha,
            lineWidth = lineWidth,
            lineOffsetX = -lineLeft,
            isRtl = isLineRtl
        )
        if (result.lineCount == 1) {
            drawText(textLayoutResult = result, brush = brush, alpha = 1f)
        } else {
            clipRect(
                left = 0f,
                top = lineTop,
                right = size.width,
                bottom = lineBottom
            ) {
                drawText(textLayoutResult = result, brush = brush, alpha = 1f)
            }
        }
    }
}

/** Preserve the original shaping and wrapping; only the draw mask follows the clock. */
@Composable
internal fun TimedReadingText(
    text: String,
    segments: List<PreparedPronSegment> = emptyList(),
    position: State<Long>,
    active: Boolean,
    style: TextStyle,
    unsungAlpha: Float,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    progressProvider: ((Long) -> Float)? = null,
    rainbowEnabled: Boolean = false
) {
    val spans = remember(text, segments) {
        readingSpans(text, segments)
    }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    var track by remember(text, spans) { mutableStateOf<SweepTrack?>(null) }
    val clampedUnsung = unsungAlpha.coerceIn(0f, 1f)
    val hasDynamicProgress = spans.isNotEmpty() || progressProvider != null
    val useRainbow = (LocalKaraokeRainbowOverride.current ?: rainbowEnabled) && active
    // When timed reading spans exist and the row is inactive, keep the dimmed color instead of
    // dropping the sweep mask and flashing full-bright style.color during exit transitions.
    val effectiveStyle = if (!active && hasDynamicProgress) {
        style.copy(color = style.color.copy(alpha = style.color.alpha * clampedUnsung))
    } else {
        style
    }
    val rainbowAlpha = if (effectiveStyle.color != Color.Unspecified) effectiveStyle.color.alpha else 1f
    val sweep = if (!active || (!hasDynamicProgress && !useRainbow)) Modifier else Modifier.drawWithCache {
        val path = Path()
        onDrawWithContent {
            val result = layout
            val trajectory = track
            val now = position.value
            if (result == null) {
                drawContent()
                return@onDrawWithContent
            }
            if (!hasDynamicProgress) {
                drawRainbowTextLayout(result, rainbowAlpha)
                return@onDrawWithContent
            }
            if (now == Long.MIN_VALUE) {
                drawText(result, alpha = clampedUnsung)
                return@onDrawWithContent
            }
            path.reset()
            if (spans.isNotEmpty() && trajectory != null) {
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
            } else if (progressProvider != null) {
                val frac = progressProvider(now).coerceIn(0f, 1f)
                if (frac >= 1f) {
                    drawHighlightedReadingContent(result, useRainbow, rainbowAlpha)
                    return@onDrawWithContent
                }
                if (frac > 0f) {
                    var totalWidth = 0f
                    for (lineIdx in 0 until result.lineCount) {
                        totalWidth += (result.getLineRight(lineIdx) - result.getLineLeft(lineIdx)).coerceAtLeast(0f)
                    }
                    var remaining = totalWidth * frac
                    for (lineIdx in 0 until result.lineCount) {
                        if (remaining <= 0f) break
                        val left = result.getLineLeft(lineIdx)
                        val right = result.getLineRight(lineIdx)
                        val top = result.getLineTop(lineIdx)
                        val bottom = result.getLineBottom(lineIdx)
                        val lineW = (right - left).coerceAtLeast(0f)
                        val fillW = remaining.coerceAtMost(lineW)
                        val isLineRtl = result.getParagraphDirection(result.getLineStart(lineIdx)) == ResolvedTextDirection.Rtl
                        if (isLineRtl) {
                            path.addRect(Rect(right - fillW, top, right, bottom))
                        } else {
                            path.addRect(Rect(left, top, left + fillW, bottom))
                        }
                        remaining -= fillW
                    }
                }
            } else {
                drawHighlightedReadingContent(result, useRainbow, rainbowAlpha)
                return@onDrawWithContent
            }
            clipPath(path) {
                this@onDrawWithContent.drawHighlightedReadingContent(result, useRainbow, rainbowAlpha)
            }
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
