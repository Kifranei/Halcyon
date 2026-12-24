package com.ella.music.ui.player

import org.junit.Assert.*
import org.junit.Test

class LyricViewportTest {
    @Test fun interludesUseSeparateItemCoordinatesEvenAtTheEndOfALongSong() {
        val interludes=listOf(AppleMusicInterlude(4_000,12_000,2),AppleMusicInterlude(200_000,240_000,51))
        val target=lyricScrollTarget(51,interludes.last(),interludes,52)
        assertEquals(51,target.lineIndex)
        assertEquals(52,target.itemIndex)
        val singing=lyricScrollTarget(51,null,interludes,52)
        assertEquals(51,singing.lineIndex)
        assertEquals(53,singing.itemIndex)
    }
    @Test fun alreadyVisibleVoicesDoNotMoveAndPartiallyHiddenVoiceGetsMinimumScroll() {
        assertEquals(0f, lyricViewportDelta(listOf(LyricVisibleBounds(10f,100f),LyricVisibleBounds(110f,190f)),0f,200f))
        assertEquals(30f, lyricViewportDelta(listOf(LyricVisibleBounds(60f,150f),LyricVisibleBounds(160f,230f)),0f,200f))
        assertNull(lyricViewportDelta(listOf(LyricVisibleBounds(10f,150f),LyricVisibleBounds(160f,300f)),0f,200f))
    }

    @Test fun shouldUseTallLineRowTrackingRequiresItemStrictlyTallerThanPositiveViewport() {
        assertFalse(shouldUseTallLineRowTracking(itemHeightPx = 120, viewportHeightPx = 200))
        assertFalse(shouldUseTallLineRowTracking(itemHeightPx = 200, viewportHeightPx = 200))
        assertFalse(shouldUseTallLineRowTracking(itemHeightPx = 200, viewportHeightPx = 0))
        assertTrue(shouldUseTallLineRowTracking(itemHeightPx = 201, viewportHeightPx = 200))
    }

    @Test fun normalHeightLineAlwaysFallsThroughToFocusAnchorEvenWhenVisibleInViewport() {
        val delta = resolveTallLineRowScrollDelta(
            hasPositionedScroll = true,
            isInterlude = false,
            focusItemOffsetPx = 40,
            focusItemHeightPx = 120,
            activeRowBounds = 0f to 60f,
            viewportStartPx = 0,
            viewportEndPx = 200
        )
        assertNull(delta)
    }

    @Test fun tallLineUsesMinimalRowTrackingOnlyWhenPositionedVisibleAndNotInterlude() {
        // Initial positioning must still snap to the focus anchor first.
        assertNull(
            resolveTallLineRowScrollDelta(
                hasPositionedScroll = false,
                isInterlude = false,
                focusItemOffsetPx = 0,
                focusItemHeightPx = 320,
                activeRowBounds = 220f to 270f,
                viewportStartPx = 0,
                viewportEndPx = 200
            )
        )
        // Interlude slots do not track a lyric line's visual rows.
        assertNull(
            resolveTallLineRowScrollDelta(
                hasPositionedScroll = true,
                isInterlude = true,
                focusItemOffsetPx = 0,
                focusItemHeightPx = 320,
                activeRowBounds = 220f to 270f,
                viewportStartPx = 0,
                viewportEndPx = 200
            )
        )
        // Off-screen tall line falls back to focus-anchor scrollToItem.
        assertNull(
            resolveTallLineRowScrollDelta(
                hasPositionedScroll = true,
                isInterlude = false,
                focusItemOffsetPx = null,
                focusItemHeightPx = null,
                activeRowBounds = 220f to 270f,
                viewportStartPx = 0,
                viewportEndPx = 200
            )
        )
        // Active visual row already inside viewport preserves position (0f, skips focus-anchor snap).
        assertEquals(
            0f,
            resolveTallLineRowScrollDelta(
                hasPositionedScroll = true,
                isInterlude = false,
                focusItemOffsetPx = 0,
                focusItemHeightPx = 320,
                activeRowBounds = 60f to 120f,
                viewportStartPx = 0,
                viewportEndPx = 200
            )!!,
            0.01f
        )
        // Active visual row below viewport scrolls minimally to bring it into view.
        assertEquals(
            70f,
            resolveTallLineRowScrollDelta(
                hasPositionedScroll = true,
                isInterlude = false,
                focusItemOffsetPx = 0,
                focusItemHeightPx = 320,
                activeRowBounds = 220f to 270f,
                viewportStartPx = 0,
                viewportEndPx = 200
            )!!,
            0.01f
        )
        // Active visual row above viewport scrolls minimally upward.
        assertEquals(
            -40f,
            resolveTallLineRowScrollDelta(
                hasPositionedScroll = true,
                isInterlude = false,
                focusItemOffsetPx = -100,
                focusItemHeightPx = 320,
                activeRowBounds = 60f to 120f,
                viewportStartPx = 0,
                viewportEndPx = 200
            )!!,
            0.01f
        )
    }
}
