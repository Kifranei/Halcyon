package com.ella.music.ui.player

internal data class WordFocusSpan(val startMs: Long, val endMs: Long)

/**
 * Horizontal scroll rule for a single-line lyric that is wider than its viewport, driven by the
 * currently sung word (#815 ⑥-②).
 *
 * For a line wider than the window:
 *  1. **Hold.** While the sung word's left edge is still inside the left hold region of the
 *     window (the first [holdEndFraction] of the viewport) nothing scrolls, so the start of the
 *     line stays fully visible and readable.
 *  2. **Follow.** Once the sung word passes the hold anchor the line scrolls left following the
 *     word, keeping the word's left edge pinned at that anchor. Inside a long held syllable the
 *     word's own progress still nudges the line forward a little, so a slow word never freezes.
 *  3. **Stop.** As soon as the trailing edge of the line has entered the viewport scrolling
 *     stops: the line's right end stays aligned with the window's right edge while the last
 *     words are sung.
 *
 * A line without word timing falls back to a duration-driven sweep with the same initial hold,
 * so its beginning is readable before anything moves.
 *
 * Pure arithmetic on px/ms. Callers smooth the returned target; nothing here allocates.
 */
internal data class LyricWordFocusScrollSpec(
    /** Width of the viewport (window) in px. */
    val viewportWidthPx: Float,
    /** Full width of the laid-out line in px. */
    val contentWidthPx: Float,
    /** Left edge of each timed word inside the line, in px (same order/length as [spans]). */
    val wordLeftsPx: FloatArray,
    /** Width of each timed word in px (same order/length as [spans]). */
    val wordWidthsPx: FloatArray,
    val spans: List<WordFocusSpan>,
    val lineStartMs: Long,
    val lineEndMs: Long,
    /**
     * Fraction of the viewport width that the sung word's left edge is held at. Nothing scrolls
     * until the sung word's left edge reaches this x; afterwards the word is pinned here.
     */
    val anchorFraction: Float = DEFAULT_ANCHOR_FRACTION,
    /**
     * How much of the sung word's own progress moves the focus point through the word's box:
     * 0 keeps the word's left edge as the focus for its whole duration, 1 tracks the reveal edge.
     */
    val focusTravelFraction: Float = DEFAULT_FOCUS_TRAVEL_FRACTION,
    val isRtl: Boolean = false
) {
    companion object {
        /** "Not the far left, roughly a third of the width": the sung word is pinned at 32%. */
        const val DEFAULT_ANCHOR_FRACTION = 0.32f
        /** The focus creeps through 35% of the word's width as it is sung. */
        const val DEFAULT_FOCUS_TRAVEL_FRACTION = 0.35f
    }
}

internal object LyricWordFocusScroll {
    /** Target leftward scroll in px (>= 0) for [positionMs]. Pure; the caller animates toward it. */
    fun targetOffsetPx(spec: LyricWordFocusScrollSpec, positionMs: Long): Float {
        val viewport = spec.viewportWidthPx
        val content = spec.contentWidthPx
        if (!(viewport > 0f) || !(content > 0f)) return 0f
        val overflow = (content - viewport).coerceAtLeast(0f)
        if (overflow <= 0f) return 0f

        val timed = spec.spans.isNotEmpty() &&
            spec.wordLeftsPx.size == spec.spans.size && spec.wordWidthsPx.size == spec.spans.size
        if (!timed) return untimedOffsetPx(spec, positionMs, overflow)

        // The word being sung: the last one whose start <= position. A short scan from the end
        // keeps this O(n) worst case and typically O(1) once playback is past the first words.
        var index = -1
        for (i in spec.spans.indices) {
            if (positionMs >= spec.spans[i].startMs) index = i else break
        }
        if (index < 0) return 0f
        val span = spec.spans[index]
        val wordLeft = spec.wordLeftsPx[index]
        val wordWidth = spec.wordWidthsPx[index]
        val duration = (span.endMs - span.startMs).coerceAtLeast(1L)
        val progress = ((positionMs - span.startMs).toFloat() / duration).coerceIn(0f, 1f)
        val focusTravel = spec.focusTravelFraction.coerceIn(0f, 1f)
        val anchorPx = viewport * spec.anchorFraction.coerceIn(0f, 0.9f)
        val wanted = if (spec.isRtl) {
            val wordStartFromRight = (content - (wordLeft + wordWidth)).coerceAtLeast(0f)
            val focusFromRight = wordStartFromRight + wordWidth * progress * focusTravel
            (focusFromRight - anchorPx).coerceAtLeast(0f)
        } else {
            val focusX = wordLeft + wordWidth * progress * focusTravel
            // Hold until the focus passes the anchor, then follow one-for-one.
            (focusX - anchorPx).coerceAtLeast(0f)
        }
        // Stop once the trailing edge is in view.
        return wanted.coerceAtMost(overflow)
    }

    /**
     * Line-timed fallback: nothing moves for the first part of the line, then the scroll eases in
     * proportionally to the remaining duration and reaches the right edge by the line's end.
     */
    private fun untimedOffsetPx(spec: LyricWordFocusScrollSpec, positionMs: Long, overflow: Float): Float {
        val span = (spec.lineEndMs - spec.lineStartMs).coerceAtLeast(1L)
        val t = ((positionMs - spec.lineStartMs).toFloat() / span).coerceIn(0f, 1f)
        // Hold for the same share of the line that the anchor covers of the viewport, so the
        // visible beginning is readable for a comparable time before any movement.
        val holdT = (spec.viewportWidthPx * spec.anchorFraction.coerceIn(0f, 0.9f) /
            spec.contentWidthPx).coerceIn(0f, 1f)
        if (t <= holdT) return 0f
        val after = ((t - holdT) / (1f - holdT).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        // Ease-in so the start of movement is smooth rather than a constant-velocity jerk.
        val eased = after * after * (3f - 2f * after)
        return (overflow * eased).coerceIn(0f, overflow)
    }
}
