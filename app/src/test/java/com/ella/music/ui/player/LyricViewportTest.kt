package com.ella.music.ui.player

import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.VocalRole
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

    @Test fun scrollFocusHoldsOnEarlierTrailingBackgroundAcrossNextPrimaryEntryThenReleases() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                endMs = 4_000L,
                text = "Lead 1",
                id = "g1:v:0",
                groupId = "g1",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 3_500L,
                endMs = 6_000L,
                text = "(Echo 1)",
                id = "g1:v:1",
                groupId = "g1",
                role = VocalRole.BACKGROUND
            ),
            LyricLine(
                timeMs = 5_500L,
                endMs = 8_000L,
                text = "Lead 2",
                id = "g2:v:0",
                groupId = "g2",
                role = VocalRole.PRIMARY
            )
        )
        val timeline = LyricTimeline(lines)

        // Lead 2 enters visual at 5100ms (400ms early), while Echo 1 is still singing until 6000ms.
        val at5200 = timeline.frameAt(5_200L)
        assertEquals(
            1,
            resolveAppleMusicScrollFocusLine(timeline, at5200, activeIndex = 0)
        )

        // At 5700ms Lead 2 has started singing, but Echo 1 is still singing so focus stays on Echo 1.
        val at5700 = timeline.frameAt(5_700L)
        assertEquals(
            1,
            resolveAppleMusicScrollFocusLine(timeline, at5700, activeIndex = 2)
        )

        // At 6000ms Echo 1 finishes singing -> focus releases smoothly to Lead 2.
        val at6000 = timeline.frameAt(6_000L)
        assertEquals(
            2,
            resolveAppleMusicScrollFocusLine(timeline, at6000, activeIndex = 2)
        )
    }

    @Test fun scrollFocusKeepsPrimaryWhenSameGroupPrimaryAndBackgroundSingSimultaneously() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                endMs = 2_500L,
                text = "(Pre-lead)",
                id = "g1:v:1",
                groupId = "g1",
                role = VocalRole.BACKGROUND
            ),
            LyricLine(
                timeMs = 1_500L,
                endMs = 4_000L,
                text = "Lead 1",
                id = "g1:v:0",
                groupId = "g1",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 2_000L,
                endMs = 3_500L,
                text = "(Echo)",
                id = "g2:v:1",
                groupId = "g2",
                role = VocalRole.BACKGROUND
            )
        )
        // Only same-group simultaneous lines: Pre-lead (index 0) and Lead 1 (index 1) share g1.
        val sameGroupTimeline = LyricTimeline(lines.take(2))

        // Before Lead 1 enters visual (1100ms), focus is on Pre-lead.
        assertEquals(
            0,
            resolveAppleMusicScrollFocusLine(sameGroupTimeline, sameGroupTimeline.frameAt(1_050L), activeIndex = 0)
        )
        // Once Lead 1 is singing simultaneously with same-group Pre-lead, focus stays on Lead 1.
        assertEquals(
            1,
            resolveAppleMusicScrollFocusLine(sameGroupTimeline, sameGroupTimeline.frameAt(1_800L), activeIndex = 1)
        )
    }
}
