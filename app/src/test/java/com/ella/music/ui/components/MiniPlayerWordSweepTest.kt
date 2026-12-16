package com.ella.music.ui.components

import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import com.ella.music.ui.player.shouldSplitForAppleMusicCharacters
import com.ella.music.ui.player.splitForAppleMusicRuby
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
    fun explicitRubyWordIsNeverSplitByCharacterOrRubyHelpers() {
        val rubyWord = LyricWord(
            text = "花火",
            startMs = 0L,
            endMs = 2_000L,
            ruby = listOf(LyricRubyPart("はなび", 0L, 2_000L))
        )
        assertFalse(rubyWord.shouldSplitForAppleMusicCharacters(sustainThresholdMs = 500))
        assertEquals(listOf(rubyWord), listOf(rubyWord).splitForAppleMusicRuby())
    }
}
