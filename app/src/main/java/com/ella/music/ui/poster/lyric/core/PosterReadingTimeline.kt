package com.ella.music.ui.poster.lyric.core

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.LyricWordFocusScrollSpec

/**
 * Raw timed span before tied-start normalization, carrying both horizontal geometry (px)
 * and character weight for unified reading progress across Flow, Orbit, Clock, and Collage.
 */
internal data class ReadingSpanEntry(
    val leftPx: Float,
    val widthPx: Float,
    val charWeight: Int,
    val startMs: Long,
    val endMs: Long
)

/**
 * Normalized reading segment where consecutive entries sharing the same (or non-advancing)
 * start timestamp have been collapsed into one continuous progression span.
 */
internal data class NormalizedReadingSegment(
    val startMs: Long,
    val effectiveEndMs: Long,
    val leftPx: Float,
    val rightPx: Float,
    val startWeight: Int,
    val endWeight: Int,
    val isTiedRun: Boolean
)

/**
 * Pure Kotlin single source of truth for reading progression along a lyric line.
 *
 * Unifies:
 * - Orbit / Clock horizontal camera focus (`focusXAt`)
 * - Flow tall-line reading progression (`readingFractionAt`)
 * - Tied-start normalization when multiple words share identical authored timestamps
 */
internal data class PosterReadingTimeline(
    val lineStartMs: Long,
    val lineEndMs: Long,
    val totalWidthPx: Float,
    val totalCharWeight: Int,
    val segments: List<NormalizedReadingSegment>
) {
    fun focusXAt(
        positionMs: Long,
        viewportWidth: Float = 0f,
        holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
    ): Float {
        if (totalWidthPx <= 0f) return 0f
        if (segments.isEmpty()) {
            val endMs = lineEndMs.coerceAtLeast(lineStartMs + 1L)
            val t = ((positionMs - lineStartMs).toFloat() / (endMs - lineStartMs)).coerceIn(0f, 1f)
            if (viewportWidth <= 0f || totalWidthPx <= viewportWidth) {
                return totalWidthPx * t
            }
            val overflow = totalWidthPx - viewportWidth
            val holdPx = viewportWidth * holdFraction.coerceIn(0f, 0.9f)
            val holdT = (holdPx / totalWidthPx).coerceIn(0f, 0.85f)
            if (t <= holdT) return 0f
            val after = ((t - holdT) / (1f - holdT).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
            return holdPx + overflow * smoothStep(after)
        }

        val first = segments.first()
        if (positionMs <= first.startMs) return first.leftPx

        for (i in segments.indices) {
            val seg = segments[i]
            if (positionMs <= seg.effectiveEndMs) {
                val span = (seg.effectiveEndMs - seg.startMs).coerceAtLeast(1L)
                val frac = ((positionMs - seg.startMs).toFloat() / span).coerceIn(0f, 1f)
                return seg.leftPx + (seg.rightPx - seg.leftPx) * frac
            }
            if (i + 1 < segments.size) {
                val next = segments[i + 1]
                if (positionMs < next.startMs) {
                    val gap = (next.startMs - seg.effectiveEndMs).coerceAtLeast(1L)
                    val frac = ((positionMs - seg.effectiveEndMs).toFloat() / gap).coerceIn(0f, 1f)
                    return seg.rightPx + (next.leftPx - seg.rightPx) * frac
                }
            }
        }
        return segments.last().rightPx
    }

    fun readingFractionAt(positionMs: Long): Float {
        if (segments.isEmpty()) {
            val endMs = lineEndMs.coerceAtLeast(lineStartMs + 1L)
            return ((positionMs - lineStartMs).toFloat() / (endMs - lineStartMs)).coerceIn(0f, 1f)
        }

        val denom = totalCharWeight.coerceAtLeast(1).toFloat()
        val first = segments.first()
        if (positionMs <= first.startMs) return 0f
        val last = segments.last()
        if (positionMs >= last.effectiveEndMs) return 1f

        for (i in segments.indices) {
            val seg = segments[i]
            if (positionMs <= seg.effectiveEndMs) {
                val span = (seg.effectiveEndMs - seg.startMs).coerceAtLeast(1L)
                val frac = ((positionMs - seg.startMs).toFloat() / span).coerceIn(0f, 1f)
                val weightPos = seg.startWeight + (seg.endWeight - seg.startWeight) * frac
                return (weightPos / denom).coerceIn(0f, 1f)
            }
            if (i + 1 < segments.size) {
                val next = segments[i + 1]
                if (positionMs < next.startMs) {
                    val gap = (next.startMs - seg.effectiveEndMs).coerceAtLeast(1L)
                    val frac = ((positionMs - seg.effectiveEndMs).toFloat() / gap).coerceIn(0f, 1f)
                    val weightPos = seg.endWeight + (next.startWeight - seg.endWeight) * frac
                    return (weightPos / denom).coerceIn(0f, 1f)
                }
            }
        }
        return 1f
    }
}

private inline fun <T> buildNormalizedSegments(
    items: List<T>,
    startMsOf: (T) -> Long,
    endMsOf: (T) -> Long,
    buildSegment: (
        firstIndex: Int,
        lastIndex: Int,
        runStartMs: Long,
        effectiveEndMs: Long
    ) -> NormalizedReadingSegment
): List<NormalizedReadingSegment> {
    val segments = ArrayList<NormalizedReadingSegment>(items.size)
    var i = 0
    while (i < items.size) {
        val runStartMs = startMsOf(items[i])
        var j = i
        while (j + 1 < items.size && startMsOf(items[j + 1]) <= runStartMs) {
            j++
        }
        var maxRunEnd = endMsOf(items[i])
        for (k in (i + 1)..j) {
            val end = endMsOf(items[k])
            if (end > maxRunEnd) maxRunEnd = end
        }
        val nextStart = if (j + 1 < items.size) startMsOf(items[j + 1]) else null
        val boundedEnd = if (nextStart != null && nextStart > runStartMs) {
            minOf(maxRunEnd, nextStart)
        } else {
            maxRunEnd
        }
        val effectiveEndMs = boundedEnd.coerceAtLeast(runStartMs + 1L)
        segments += buildSegment(i, j, runStartMs, effectiveEndMs)
        i = j + 1
    }
    return segments
}

/**
 * Normalizes raw [entries] by grouping consecutive entries with `entry.startMs <= runStartMs`
 * into a single [NormalizedReadingSegment] bounded by the next strictly advancing entry.
 */
internal fun buildPosterReadingTimeline(
    entries: List<ReadingSpanEntry>,
    lineStartMs: Long,
    lineEndMs: Long,
    totalWidthPx: Float,
    totalCharWeight: Int
): PosterReadingTimeline {
    val safeEnd = maxOf(lineEndMs, lineStartMs)
    if (entries.isEmpty()) {
        return PosterReadingTimeline(
            lineStartMs = lineStartMs,
            lineEndMs = safeEnd,
            totalWidthPx = totalWidthPx.coerceAtLeast(0f),
            totalCharWeight = totalCharWeight.coerceAtLeast(0),
            segments = emptyList()
        )
    }

    var cumWeight = 0
    val segments = buildNormalizedSegments(
        items = entries,
        startMsOf = { it.startMs },
        endMsOf = { it.endMs }
    ) { first, last, runStartMs, effectiveEndMs ->
        var minLeft = entries[first].leftPx
        var maxRight = entries[first].leftPx + entries[first].widthPx
        var runWeight = 0
        for (k in first..last) {
            val e = entries[k]
            if (e.leftPx < minLeft) minLeft = e.leftPx
            val right = e.leftPx + e.widthPx
            if (right > maxRight) maxRight = right
            runWeight += e.charWeight.coerceAtLeast(1)
        }
        val startWeight = cumWeight
        val endWeight = startWeight + runWeight
        cumWeight = endWeight
        NormalizedReadingSegment(
            startMs = runStartMs,
            effectiveEndMs = effectiveEndMs,
            leftPx = minLeft,
            rightPx = maxRight,
            startWeight = startWeight,
            endWeight = endWeight,
            isTiedRun = last > first
        )
    }

    val resolvedTotalWeight = if (totalCharWeight > 0) maxOf(totalCharWeight, cumWeight) else cumWeight.coerceAtLeast(1)
    return PosterReadingTimeline(
        lineStartMs = lineStartMs,
        lineEndMs = safeEnd,
        totalWidthPx = totalWidthPx.coerceAtLeast(0f),
        totalCharWeight = resolvedTotalWeight,
        segments = segments
    )
}

/**
 * Builds a lightweight character-weighted [PosterReadingTimeline] directly from [line.parts]
 * without requiring a `Paint` instance (for vertical flow / non-canvas callers).
 */
internal fun buildLineReadingTimeline(
    line: LyricLine,
    nextLine: LyricLine?
): PosterReadingTimeline {
    val lineEnd = line.primaryEndMs(nextLine).coerceAtLeast(line.timeMs)
    if (!line.hasTiming || line.parts.isEmpty()) {
        val charCount = line.text.length.coerceAtLeast(1)
        return PosterReadingTimeline(
            lineStartMs = line.timeMs,
            lineEndMs = lineEnd,
            totalWidthPx = charCount.toFloat(),
            totalCharWeight = charCount,
            segments = emptyList()
        )
    }

    data class TimedPartSpan(
        val startChar: Int,
        val endChar: Int,
        val startMs: Long,
        val endMs: Long
    )

    var charCursor = 0
    val timedParts = ArrayList<TimedPartSpan>(line.parts.size)
    for (part in line.parts) {
        val len = part.text.length
        val startChar = charCursor
        val endChar = charCursor + len
        charCursor = endChar
        val s = part.startMs
        val e = part.endMs
        if (s != null && e != null) {
            timedParts += TimedPartSpan(
                startChar = startChar,
                endChar = endChar,
                startMs = s,
                endMs = e.coerceAtLeast(s)
            )
        }
    }

    val totalChars = charCursor.coerceAtLeast(1)
    if (timedParts.isEmpty()) {
        return PosterReadingTimeline(
            lineStartMs = line.timeMs,
            lineEndMs = lineEnd,
            totalWidthPx = totalChars.toFloat(),
            totalCharWeight = totalChars,
            segments = emptyList()
        )
    }

    val segments = buildNormalizedSegments(
        items = timedParts,
        startMsOf = { it.startMs },
        endMsOf = { it.endMs }
    ) { first, last, runStartMs, effectiveEndMs ->
        val startWeight = timedParts[first].startChar
        val endWeight = timedParts[last].endChar
        NormalizedReadingSegment(
            startMs = runStartMs,
            effectiveEndMs = effectiveEndMs,
            leftPx = startWeight.toFloat(),
            rightPx = endWeight.toFloat(),
            startWeight = startWeight,
            endWeight = endWeight,
            isTiedRun = last > first
        )
    }

    return PosterReadingTimeline(
        lineStartMs = line.timeMs,
        lineEndMs = lineEnd,
        totalWidthPx = totalChars.toFloat(),
        totalCharWeight = totalChars,
        segments = segments
    )
}
