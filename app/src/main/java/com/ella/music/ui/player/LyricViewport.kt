package com.ella.music.ui.player

internal data class LyricVisibleBounds(val top: Float, val bottom: Float)

/** All active lines fit iff their permitted scroll-delta ranges intersect. Zero preserves position. */
internal fun lyricViewportDelta(bounds: List<LyricVisibleBounds>, viewportStart: Float, viewportEnd: Float): Float? {
    if (bounds.isEmpty() || viewportEnd <= viewportStart) return null
    val low = bounds.maxOf { it.bottom - viewportEnd }
    val high = bounds.minOf { it.top - viewportStart }
    return if (low <= high) 0f.coerceIn(low, high) else null
}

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

internal data class LyricScrollTarget(val lineIndex: Int, val itemIndex: Int, val interlude: AppleMusicInterlude?)

/** A lyric index and a LazyColumn item index differ whenever an interlude occupies a slot. */
internal fun lyricScrollTarget(focusLine: Int, interlude: AppleMusicInterlude?, interludes: List<AppleMusicInterlude>, lineCount: Int): LyricScrollTarget {
    require(lineCount > 0)
    val line = (interlude?.nextLineIndex ?: focusLine).coerceIn(0, lineCount - 1)
    val item = line + interludes.count { if (interlude == null) it.nextLineIndex <= line else it.nextLineIndex < line }
    return LyricScrollTarget(line, item, interlude)
}
