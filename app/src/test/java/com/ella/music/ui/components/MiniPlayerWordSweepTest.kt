package com.ella.music.ui.components

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.TimedTextPart
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.prepareVocalForRender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerWordSweepTest {

    @Test
    fun hanabiWordGapKeepsHighlightAnchoredWithoutBleedingIntoNextWord() {
        // 花火: word 0 ends at 00:25.337, word 1 starts at 00:25.637
        val words = listOf(
            LyricWord("打ち上げ", 24_800L, 25_337L),
            LyricWord("花火", 25_637L, 26_200L)
        )
        val lefts = floatArrayOf(0f, 80f)
        val rights = floatArrayOf(76f, 140f)

        // Inside gap [25337, 25637)
        val gapState = miniPlayerWordSweepState(
            words = words,
            wordLefts = lefts,
            wordRights = rights,
            textWidth = 140f,
            positionMs = 25_500L
        )
        assertTrue(gapState.inGap)
        assertNull(gapState.activeWordIndex)
        assertFalse(gapState.allComplete)
        assertEquals(76f, gapState.highlightedRightPx, 0.001f)

        // Midway through word 1
        val activeState = miniPlayerWordSweepState(
            words = words,
            wordLefts = lefts,
            wordRights = rights,
            textWidth = 140f,
            positionMs = 25_918L
        )
        assertFalse(activeState.inGap)
        assertEquals(1, activeState.activeWordIndex)
        assertTrue(activeState.highlightedRightPx > 80f && activeState.highlightedRightPx < 140f)
    }

    @Test
    fun ichimanNoKisekiLongGapStaysCrispAtPreviousWordBoundary() {
        // 一万の軌跡: word 0 ends at 01:30.830 (90830ms), word 1 starts at 01:32.209 (92209ms)
        val words = listOf(
            LyricWord("一万の", 89_500L, 90_830L),
            LyricWord("軌跡", 92_209L, 93_500L)
        )
        val lefts = floatArrayOf(0f, 90f)
        val rights = floatArrayOf(84f, 150f)

        val gapStart = miniPlayerWordSweepState(words, lefts, rights, 150f, 90_830L)
        val gapMid = miniPlayerWordSweepState(words, lefts, rights, 150f, 91_500L)
        val gapEnd = miniPlayerWordSweepState(words, lefts, rights, 150f, 92_208L)

        listOf(gapStart, gapMid, gapEnd).forEach { state ->
            assertTrue(state.inGap)
            assertNull(state.activeWordIndex)
            assertEquals(84f, state.highlightedRightPx, 0.001f)
        }

        // Complete at 93500ms
        val done = miniPlayerWordSweepState(words, lefts, rights, 150f, 93_500L)
        assertTrue(done.allComplete)
        assertFalse(done.inGap)
        assertEquals(1f, done.marqueeProgress, 0.001f)
    }

    @Test
    fun explicitRubyWordIsNeverSplitByFauxTiming() {
        val ruby = listOf(LyricRubyPart("はなび", 0L, 2_000L))
        val line = LyricLine(
            timeMs = 0L,
            endMs = 2_000L,
            text = "花火",
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 2,
                    text = "花火",
                    sourceStartMs = 0L,
                    sourceEndMs = 2_000L,
                    startMs = 0L,
                    endMs = 2_000L,
                    ruby = ruby
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(fauxWordTimingEnabled = true, showRuby = true)
        )
        assertEquals(1, prepared.segments.size)
        assertEquals("花火", prepared.segments.single().text)
        assertEquals(listOf("はなび"), prepared.segments.single().rubyRuns.map { it.text })
    }

    @Test
    fun rtlWordSweepHandlesReversedCharBoundsAndSweepsRightToLeft() {
        // Two Arabic words laid out right-to-left in a 200px wide line:
        // Word 0 ("مرحبا"): visual x in [110f, 200f], sung 1000..2000ms
        // Gap: 2000..2500ms
        // Word 1 ("بالعالم"): visual x in [0f, 100f], sung 2500..3500ms
        val words = listOf(
            LyricWord("مرحبا", 1_000L, 2_000L),
            LyricWord("بالعالم", 2_500L, 3_500L)
        )
        // Deliberately pass swapped (left > right) bounds as getBoundingBox(start).left / (end-1).right would on RTL
        val lefts = floatArrayOf(200f, 100f)
        val rights = floatArrayOf(110f, 0f)

        // Midpoint of first word (1500ms): halfway from 200f -> 110f = 155f
        val midFirst = miniPlayerWordSweepState(words, lefts, rights, 200f, 1_500L, isRtl = true)
        assertEquals(0, midFirst.activeWordIndex)
        assertFalse(midFirst.inGap)
        assertEquals(155f, midFirst.highlightedLeftPx, 0.01f)
        assertEquals(200f, midFirst.activeWordRightPx, 0.01f)

        // Inter-word gap (2250ms): anchored at 110f, does not bleed into word 1
        val gap = miniPlayerWordSweepState(words, lefts, rights, 200f, 2_250L, isRtl = true)
        assertEquals(null, gap.activeWordIndex)
        assertTrue(gap.inGap)
        assertEquals(110f, gap.highlightedLeftPx, 0.01f)

        // Midpoint of second word (3000ms): halfway from 100f -> 0f = 50f
        val midSecond = miniPlayerWordSweepState(words, lefts, rights, 200f, 3_000L, isRtl = true)
        assertEquals(1, midSecond.activeWordIndex)
        assertFalse(midSecond.inGap)
        assertEquals(50f, midSecond.highlightedLeftPx, 0.01f)

        // Complete at 3500ms
        val done = miniPlayerWordSweepState(words, lefts, rights, 200f, 3_500L, isRtl = true)
        assertTrue(done.allComplete)
        assertEquals(0f, done.highlightedLeftPx, 0.01f)
        assertEquals(1f, done.marqueeProgress, 0.001f)
    }
}
