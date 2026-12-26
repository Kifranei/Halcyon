package com.ella.music.ui.player

import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.lyrics.timeline.TimelineFrame
import com.ella.music.data.model.earliestStartMs

/**
 * Scroll delta to keep a tall active lyric's currently-sung visual row inside the viewport.
 * Returns 0f when the active row is already fully visible; scrolls minimally otherwise.
 */
internal fun lyricActiveRowViewportDelta(
    itemOffsetPx: Float,
    activeRowBounds: Pair<Float, Float>,
    viewportStart: Float,
    viewportEnd: Float
): Float {
    if (viewportEnd <= viewportStart) return 0f
    val rowTop = itemOffsetPx + activeRowBounds.first
    val rowBottom = itemOffsetPx + activeRowBounds.second
    val rowHeight = rowBottom - rowTop
    val viewportHeight = viewportEnd - viewportStart
    if (rowHeight >= viewportHeight) {
        return rowTop - viewportStart
    }
    return when {
        rowTop < viewportStart -> rowTop - viewportStart
        rowBottom > viewportEnd -> rowBottom - viewportEnd
        else -> 0f
    }
}

/**
 * Whether a single active lyric item is taller than the viewport and must use per-row tracking
 * instead of snapping the whole item to the user's focus anchor.
 */
internal fun shouldUseTallLineRowTracking(
    itemHeightPx: Int,
    viewportHeightPx: Int
): Boolean = viewportHeightPx > 0 && itemHeightPx > viewportHeightPx

/**
 * Computes the minimal scroll delta to keep the active visual row of a tall focus item inside the
 * viewport, or returns `null` when normal focus-anchor scrolling should run instead.
 */
internal fun resolveTallLineRowScrollDelta(
    hasPositionedScroll: Boolean,
    isInterlude: Boolean,
    focusItemOffsetPx: Int?,
    focusItemHeightPx: Int?,
    activeRowBounds: Pair<Float, Float>?,
    viewportStartPx: Int,
    viewportEndPx: Int
): Float? {
    val viewportHeightPx = viewportEndPx - viewportStartPx
    if (
        !hasPositionedScroll ||
        isInterlude ||
        focusItemOffsetPx == null ||
        focusItemHeightPx == null ||
        activeRowBounds == null ||
        !shouldUseTallLineRowTracking(focusItemHeightPx, viewportHeightPx)
    ) {
        return null
    }
    return lyricActiveRowViewportDelta(
        itemOffsetPx = focusItemOffsetPx.toFloat(),
        activeRowBounds = activeRowBounds,
        viewportStart = viewportStartPx.toFloat(),
        viewportEnd = viewportEndPx.toFloat()
    )
}

internal data class LyricScrollTarget(val lineIndex: Int, val itemIndex: Int, val interlude: AppleMusicInterlude?)

/** A lyric index and a LazyColumn item index differ whenever an interlude occupies a slot. */
internal fun lyricScrollTarget(focusLine: Int, interlude: AppleMusicInterlude?, interludes: List<AppleMusicInterlude>, lineCount: Int): LyricScrollTarget {
    require(lineCount > 0)
    val line = (interlude?.nextLineIndex ?: focusLine).coerceIn(0, lineCount - 1)
    val item = line + interludes.count { if (interlude == null) it.nextLineIndex <= line else it.nextLineIndex < line }
    return LyricScrollTarget(line, item, interlude)
}

/**
 * Resolves the scroll target line for [AppleMusicLyricsView]: prefers the visual focus line, but
 * holds scroll focus on any earlier group's still-singing trailing background until it finishes,
 * while keeping same-group simultaneous primary + background focused on the primary.
 */
internal fun resolveAppleMusicScrollFocusLine(
    timeline: LyricTimeline,
    frame: TimelineFrame,
    activeIndex: Int
): Int {
    val candidate = timeline.selectFocus(frame.visual).takeIf { it >= 0 } ?: activeIndex
    val lines = timeline.lines
    if (candidate !in lines.indices) return candidate
    val candidateLine = lines[candidate]
    val candidateStartMs = candidateLine.earliestStartMs()
    val earlierSingingBgs = frame.singing.filter { bg ->
        bg in lines.indices &&
            timeline.isBackground(bg) &&
            bg != candidate &&
            (lines[bg].groupId.isBlank() || candidateLine.groupId != lines[bg].groupId) &&
            lines[bg].earliestStartMs() < candidateStartMs
    }
    return if (earlierSingingBgs.isNotEmpty()) {
        timeline.selectFocus(earlierSingingBgs)
    } else {
        candidate
    }
}
