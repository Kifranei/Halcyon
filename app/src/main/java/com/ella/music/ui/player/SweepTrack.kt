package com.ella.music.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection

/** One shaped visual run. Time is apportioned by reading distance, including unequal wrap rows. */
internal data class SweepSegment(
    val bounds: Rect,
    val rtl: Boolean,
    val fromMs: Double,
    val untilMs: Double,
    val blockIndex: Int = -1,
    val rowIndex: Int = 0,
    val runIndex: Int = -1
) {
    fun fraction(nowMs: Long): Float = if (untilMs <= fromMs) {
        if (nowMs >= untilMs) 1f else 0f
    } else {
        ((nowMs - fromMs) / (untilMs - fromMs)).toFloat().coerceIn(0f, 1f)
    }
}

internal data class SweepTrack(
    val segments: List<SweepSegment>,
    val staticBounds: List<Rect>
)

/**
 * Three-track sweep plan derived purely from [VocalLayoutPlan] geometry and part/annotation timings
 * (plus the faux-word-timing flag). Never depends on [com.ella.music.data.lyrics.timeline.LyricTimeline].
 */
internal data class VocalSweepPlan(
    val body: SweepTrack,
    val ruby: SweepTrack? = null,
    val pronunciation: SweepTrack? = null
)

internal fun buildSweepTrack(layout: TextLayoutResult, spans: List<ReadingSpan>): SweepTrack {
    com.ella.music.player.LyricRenderMetrics.trajectoryBuilt()
    val text = layout.layoutInput.text.text
    val ranges = Regex("\\X").findAll(text).map { it.range }.toList()
    val claimed = BooleanArray(text.length)
    val segments = mutableListOf<SweepSegment>()
    for (span in spans) {
        if (span.start < 0 || span.end > text.length || span.end <= span.start) continue
        val pieces = ranges.filter { it.first >= span.start && it.last < span.end }.map { range ->
            for (offset in range) claimed[offset] = true
            val boxes = range.map { layout.getBoundingBox(it) }
            val bounds = Rect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
            bounds to (layout.getBidiRunDirection(range.first) == ResolvedTextDirection.Rtl)
        }
        val distance = pieces.sumOf { it.first.width.coerceAtLeast(0f).toDouble() }.coerceAtLeast(1.0)
        var traversed = 0.0
        val duration = (span.untilMs - span.fromMs).coerceAtLeast(0).toDouble()
        for ((bounds, rtl) in pieces) {
            val begin = span.fromMs + duration * traversed / distance
            traversed += bounds.width.coerceAtLeast(0f)
            segments += SweepSegment(bounds, rtl, begin, span.fromMs + duration * traversed / distance)
        }
    }
    val static = ranges.filter { !claimed[it.first] }.map { range -> layout.getBoundingBox(range.first) }
    return SweepTrack(segments, static)
}
