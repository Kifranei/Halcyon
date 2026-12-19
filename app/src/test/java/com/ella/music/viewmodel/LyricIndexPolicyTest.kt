package com.ella.music.viewmodel

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricIndexPolicyTest {
    @Test
    fun focusIntervalsMatchDirectLookupAcrossShortLinesGapsAndBackwardSeeks() {
        val lyrics = listOf(
            LyricLine(1_000L, "lead", endMs = 1_034L),
            LyricLine(1_034L, "echo", endMs = 1_065L),
            LyricLine(2_000L, "next", backgroundText = "intro", backgroundStartMs = 1_700L)
        )
        val boundaries = lyricFocusBoundaries(lyrics)
        for (ms in 2_100L downTo 0L) {
            assertEquals("position $ms", currentLyricIndexAt(ms, lyrics, false).index,
                currentLyricIndexAt(boundaries.focusIntervalStart(ms), lyrics, false).index)
        }
    }

    @Test
    fun overlappingBackingVocalsUseActualStartInsteadOfParentRowOrder() {
        val lyrics = listOf(
            LyricLine(100L, "first", endMs = 500L, backgroundText = "late",
                backgroundStartMs = 3_000L, backgroundEndMs = 4_000L, isTtml = true),
            LyricLine(600L, "second", endMs = 900L, backgroundText = "early",
                backgroundStartMs = 2_000L, backgroundEndMs = 5_000L, isTtml = true)
        )
        assertEquals(1, compactLyricIndexAt(2_999L, lyrics).index)
        assertEquals(LyricIndexResult(0, false, CompactVocalRole.BACKGROUND),
            compactLyricIndexAt(3_000L, lyrics))
        assertEquals(1, compactLyricIndexAt(4_000L, lyrics).index)
    }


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

    @Test
    fun combinedLineGapLeavesBothVocalsInactiveWhileScrollFocusRemains() {
        val combined = LyricLine(
            timeMs = 250_000L,
            text = "Main vocal",
            words = listOf(LyricWord("Main vocal", 250_000L, 255_000L)),
            endMs = 255_000L,
            backgroundText = "Leading bg",
            backgroundWords = listOf(LyricWord("Leading bg", 238_000L, 241_820L)),
            backgroundStartMs = 238_000L,
            backgroundEndMs = 241_820L,
            backgroundBeforePrimary = true,
            isTtml = true
        )
        val lyrics = listOf(combined)

        // During leading background
        val atBg = activeVocalWindowForLine(0, combined, null, 240_000L)
        assertNotNull(atBg)
        assertFalse(atBg!!.primaryActive)
        assertTrue(atBg.backgroundActive)

        // During silent gap between bg (241.820s) and primary (250s): neither vocal highlights,
        // while scroll focus still anchors on index 0.
        assertNull(activeVocalWindowForLine(0, combined, null, 244_000L))
        assertEquals(0, currentLyricIndexAt(244_000L, lyrics, suppressLeadingZero = false).index)

        // During primary vocal
        val atPrimary = activeVocalWindowForLine(0, combined, null, 251_000L)
        assertNotNull(atPrimary)
        assertTrue(atPrimary!!.primaryActive)
        assertFalse(atPrimary.backgroundActive)
    }

    @Test
    fun scrollFocusPrioritizesActivePrimaryOverOverlappingIndependentBackgrounds() {
        val primary = LyricLine(
            timeMs = 1_000L,
            text = "Lead line",
            words = listOf(LyricWord("Lead line", 1_000L, 6_000L)),
            endMs = 6_000L,
            isTtml = true
        )
        val bgA = LyricLine(
            timeMs = 2_000L,
            text = "",
            backgroundText = "Echo A",
            backgroundWords = listOf(LyricWord("Echo A", 2_000L, 4_000L)),
            backgroundStartMs = 2_000L,
            backgroundEndMs = 4_000L,
            endMs = 4_000L,
            isTtml = true
        )
        val bgB = LyricLine(
            timeMs = 3_000L,
            text = "",
            backgroundText = "Echo B",
            backgroundWords = listOf(LyricWord("Echo B", 3_000L, 5_000L)),
            backgroundStartMs = 3_000L,
            backgroundEndMs = 5_000L,
            endMs = 5_000L,
            isTtml = true
        )
        val lyrics = listOf(primary, bgA, bgB)

        // All three are active at 3500ms; scroll focus must keep primary (0) in view
        assertEquals(0, currentLyricIndexAt(3_500L, lyrics, suppressLeadingZero = false).index)
    }

    @Test
    fun compactTargetTracksDistinctVocalRoleForLeadingBackgroundThenPrimary() {
        val combined = LyricLine(
            timeMs = 3_000L,
            text = "Lead vocal",
            words = listOf(LyricWord("Lead vocal", 3_000L, 5_000L)),
            endMs = 5_000L,
            backgroundText = "Bg intro",
            backgroundWords = listOf(LyricWord("Bg intro", 1_000L, 2_500L)),
            backgroundStartMs = 1_000L,
            backgroundEndMs = 2_500L,
            backgroundBeforePrimary = true,
            isTtml = true
        )
        val lyrics = listOf(combined)

        val duringBg = compactLyricIndexAt(1_500L, lyrics)
        assertEquals(0, duringBg.index)
        assertEquals(CompactVocalRole.BACKGROUND, duringBg.vocalRole)

        // Gap before primary: keep BACKGROUND role so primary is not flashed prematurely
        val duringGap = compactLyricIndexAt(2_750L, lyrics)
        assertEquals(0, duringGap.index)
        assertEquals(CompactVocalRole.BACKGROUND, duringGap.vocalRole)

        // Primary starts: same index 0, but vocalRole flips to PRIMARY
        val duringPrimary = compactLyricIndexAt(3_500L, lyrics)
        assertEquals(0, duringPrimary.index)
        assertEquals(CompactVocalRole.PRIMARY, duringPrimary.vocalRole)
    }
}
