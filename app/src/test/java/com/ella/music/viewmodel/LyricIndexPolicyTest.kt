package com.ella.music.viewmodel

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricIndexPolicyTest {

    @Test
    fun crossLineBackgroundOverlapKeepsBothLinesActiveUntilBackgroundEnds() {
        val line1 = LyricLine(
            timeMs = 0L,
            text = "Main 1",
            words = listOf(LyricWord("Main 1", 0L, 2_000L)),
            backgroundText = "(Bg 1)",
            backgroundWords = listOf(LyricWord("(Bg 1)", 1_500L, 5_000L)),
            backgroundStartMs = 1_500L,
            backgroundEndMs = 5_000L,
            backgroundVocal = LyricBackgroundVocal(
                text = "(Bg 1)",
                words = listOf(LyricWord("(Bg 1)", 1_500L, 5_000L)),
                startMs = 1_500L,
                endMs = 5_000L
            ),
            endMs = 5_000L,
            isTtml = true
        )
        val line2 = LyricLine(
            timeMs = 3_000L,
            text = "Main 2",
            words = listOf(LyricWord("Main 2", 3_000L, 4_500L)),
            endMs = 4_500L,
            isTtml = true
        )
        val lyrics = listOf(line1, line2)

        // At 3500ms: line1 background is still active AND line2 primary is active.
        val activeAt3500 = activeVocalsAt(3_500L, lyrics)
        assertEquals(setOf(0, 1), activeAt3500.keys)
        assertFalse(activeAt3500.getValue(0).primaryActive)
        assertTrue(activeAt3500.getValue(0).backgroundActive)
        assertTrue(activeAt3500.getValue(1).primaryActive)
        assertFalse(activeAt3500.getValue(1).backgroundActive)

        // Compact target prefers active primary (line 2 = index 1).
        assertEquals(1, compactLyricIndexAt(3_500L, lyrics).index)

        // At 4700ms: line2 primary has ended, line1 background is still singing.
        val activeAt4700 = activeVocalsAt(4_700L, lyrics)
        assertEquals(setOf(0), activeAt4700.keys)
        assertTrue(activeAt4700.getValue(0).backgroundActive)
        assertEquals(0, compactLyricIndexAt(4_700L, lyrics).index)

        // At 5000ms: both ended.
        val activeAt5000 = activeVocalsAt(5_000L, lyrics)
        assertTrue(activeAt5000.isEmpty())
    }

    @Test
    fun disjointPrimaryAndBackgroundLeaveMiddleGapInactive() {
        val line = LyricLine(
            timeMs = 3_000L,
            text = "Main",
            words = listOf(LyricWord("Main", 3_000L, 4_000L)),
            backgroundText = "(Intro)",
            backgroundWords = listOf(LyricWord("(Intro)", 1_000L, 1_800L)),
            backgroundStartMs = 1_000L,
            backgroundEndMs = 1_800L,
            backgroundBeforePrimary = true,
            backgroundVocal = LyricBackgroundVocal(
                text = "(Intro)",
                words = listOf(LyricWord("(Intro)", 1_000L, 1_800L)),
                startMs = 1_000L,
                endMs = 1_800L
            ),
            endMs = 4_000L,
            isTtml = true
        )
        val lyrics = listOf(line)

        // Scroll focus enters at earliestStartMs = 1000ms
        assertEquals(0, currentLyricIndexAt(1_200L, lyrics, suppressLeadingZero = false).index)

        // At 1200ms: background active, primary inactive
        val activeAt1200 = activeVocalsAt(1_200L, lyrics)[0]
        assertEquals(false, activeAt1200?.primaryActive)
        assertEquals(true, activeAt1200?.backgroundActive)

        // At 2400ms (gap between bg end 1800 and primary start 3000): neither active!
        assertNull(activeVocalsAt(2_400L, lyrics)[0])

        // At 3500ms: primary active, background inactive
        val activeAt3500 = activeVocalsAt(3_500L, lyrics)[0]
        assertEquals(true, activeAt3500?.primaryActive)
        assertEquals(false, activeAt3500?.backgroundActive)
    }

    @Test
    fun compactTargetPrefersActivePrimaryOverActiveBackground() {
        val bgOnly = LyricLine(
            timeMs = 1_000L,
            text = "",
            backgroundText = "(Bg)",
            backgroundWords = listOf(LyricWord("(Bg)", 1_000L, 4_000L)),
            backgroundStartMs = 1_000L,
            backgroundEndMs = 4_000L,
            endMs = 4_000L,
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 2_000L,
            text = "Lead",
            words = listOf(LyricWord("Lead", 2_000L, 3_000L)),
            endMs = 3_000L,
            isTtml = true
        )
        val lyrics = listOf(bgOnly, primary)

        // 1500ms: only bg active -> picks bgOnly (0)
        assertEquals(0, compactLyricIndexAt(1_500L, lyrics).index)
        // 2500ms: both active -> picks primary (1)
        assertEquals(1, compactLyricIndexAt(2_500L, lyrics).index)
        // 3500ms: primary ended, bg still active -> picks bgOnly (0)
        assertEquals(0, compactLyricIndexAt(3_500L, lyrics).index)
    }
}
