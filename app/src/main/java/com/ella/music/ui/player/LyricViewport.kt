package com.ella.music.ui.player

internal data class LyricVisibleBounds(val top: Float, val bottom: Float)

/** All active lines fit iff their permitted scroll-delta ranges intersect. Zero preserves position. */
internal fun lyricViewportDelta(bounds: List<LyricVisibleBounds>, viewportStart: Float, viewportEnd: Float): Float? {
    if (bounds.isEmpty() || viewportEnd <= viewportStart) return null
    val low = bounds.maxOf { it.bottom - viewportEnd }
    val high = bounds.minOf { it.top - viewportStart }
    return if (low <= high) 0f.coerceIn(low, high) else null
}
