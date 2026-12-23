package com.ella.music.viewmodel

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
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
            LyricLine(1_700L, "intro", endMs = 2_000L, role = VocalRole.BACKGROUND, groupId = "g2"),
            LyricLine(2_000L, "next", role = VocalRole.PRIMARY, groupId = "g2")
        )
        val boundaries = lyricFocusBoundaries(lyrics)
        for (ms in 2_100L downTo 0L) {
            assertEquals(
                "position $ms",
                currentLyricIndexAt(ms, lyrics, false).index,
                currentLyricIndexAt(boundaries.focusIntervalStart(ms), lyrics, false).index
            )
        }
    }

    @Test
    fun overlappingBackingVocalsUseActualStartInsteadOfParentRowOrder() {
        val lyrics = listOf(
            LyricLine(100L, "first", endMs = 500L, role = VocalRole.PRIMARY, isTtml = true),
            LyricLine(600L, "second", endMs = 900L, role = VocalRole.PRIMARY, isTtml = true),
            LyricLine(2_000L, "early", endMs = 5_000L, role = VocalRole.BACKGROUND, isTtml = true),
            LyricLine(3_000L, "late", endMs = 4_000L, role = VocalRole.BACKGROUND, isTtml = true)
        )
        assertEquals(2, compactLyricIndexAt(2_999L, lyrics).index)
        assertEquals(
            LyricIndexResult(3, false, CompactVocalRole.BACKGROUND),
            compactLyricIndexAt(3_000L, lyrics)
        )
        assertEquals(2, compactLyricIndexAt(4_000L, lyrics).index)
    }

    @Test
    fun crossLineBackgroundOverlapKeepsBothLinesActiveUntilBackgroundEnds() {
        val line1 = LyricLine(
            timeMs = 0L,
            text = "Main 1",
            parts = listOf(TimedTextPart(0, 6, "Main 1", 0L, 2_000L, 0L, 2_000L)),
            endMs = 2_000L,
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val bg1 = LyricLine(
            timeMs = 1_500L,
            text = "(Bg 1)",
            parts = listOf(TimedTextPart(0, 6, "(Bg 1)", 1_500L, 5_000L, 1_500L, 5_000L)),
            endMs = 5_000L,
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
        val line2 = LyricLine(
            timeMs = 3_000L,
            text = "Main 2",
            parts = listOf(TimedTextPart(0, 6, "Main 2", 3_000L, 4_500L, 3_000L, 4_500L)),
            endMs = 4_500L,
            role = VocalRole.PRIMARY,
            groupId = "g1",
            isTtml = true
        )
        val lyrics = listOf(line1, bg1, line2)

        // At 3500ms: bg1 is still active AND line2 primary is active.
        val activeAt3500 = activeVocalsAt(3_500L, lyrics)
        assertEquals(setOf(1, 2), activeAt3500.keys)
        assertTrue(activeAt3500.getValue(1).backgroundActive)
        assertTrue(activeAt3500.getValue(2).primaryActive)

        // Compact target prefers active primary (line 2 = index 2).
        assertEquals(2, compactLyricIndexAt(3_500L, lyrics).index)

        // At 4700ms: line2 primary has ended, bg1 is still singing.
        val activeAt4700 = activeVocalsAt(4_700L, lyrics)
        assertEquals(setOf(1), activeAt4700.keys)
        assertTrue(activeAt4700.getValue(1).backgroundActive)
        assertEquals(1, compactLyricIndexAt(4_700L, lyrics).index)

        // At 5000ms: both ended.
        assertTrue(activeVocalsAt(5_000L, lyrics).isEmpty())
    }

    @Test
    fun disjointPrimaryAndBackgroundLeaveMiddleGapInactive() {
        val bg = LyricLine(
            timeMs = 1_000L,
            text = "(Intro)",
            parts = listOf(TimedTextPart(0, 7, "(Intro)", 1_000L, 1_800L, 1_000L, 1_800L)),
            endMs = 1_800L,
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 3_000L,
            text = "Main",
            parts = listOf(TimedTextPart(0, 4, "Main", 3_000L, 4_000L, 3_000L, 4_000L)),
            endMs = 4_000L,
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val lyrics = listOf(bg, primary)

        assertEquals(0, currentLyricIndexAt(1_200L, lyrics, suppressLeadingZero = false).index)
        assertEquals(true, activeVocalsAt(1_200L, lyrics)[0]?.backgroundActive)

        // At 2400ms (gap between bg end 1800 and primary start 3000): neither active
        assertTrue(activeVocalsAt(2_400L, lyrics).isEmpty())

        assertEquals(true, activeVocalsAt(3_500L, lyrics)[1]?.primaryActive)
    }

    @Test
    fun compactTargetPrefersActivePrimaryOverActiveBackground() {
        val bgOnly = LyricLine(
            timeMs = 1_000L,
            text = "(Bg)",
            parts = listOf(TimedTextPart(0, 4, "(Bg)", 1_000L, 4_000L, 1_000L, 4_000L)),
            endMs = 4_000L,
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 2_000L,
            text = "Lead",
            parts = listOf(TimedTextPart(0, 4, "Lead", 2_000L, 3_000L, 2_000L, 3_000L)),
            endMs = 3_000L,
            role = VocalRole.PRIMARY,
            isTtml = true
        )
        val lyrics = listOf(bgOnly, primary)

        assertEquals(0, compactLyricIndexAt(1_500L, lyrics).index)
        assertEquals(1, compactLyricIndexAt(2_500L, lyrics).index)
        assertEquals(0, compactLyricIndexAt(3_500L, lyrics).index)
    }

    @Test
    fun scrollFocusPrioritizesActivePrimaryOverOverlappingIndependentBackgrounds() {
        val primary = LyricLine(
            timeMs = 1_000L,
            text = "Lead line",
            parts = listOf(TimedTextPart(0, 9, "Lead line", 1_000L, 6_000L, 1_000L, 6_000L)),
            endMs = 6_000L,
            role = VocalRole.PRIMARY,
            isTtml = true
        )
        val bgA = LyricLine(
            timeMs = 2_000L,
            text = "Echo A",
            parts = listOf(TimedTextPart(0, 6, "Echo A", 2_000L, 4_000L, 2_000L, 4_000L)),
            endMs = 4_000L,
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val bgB = LyricLine(
            timeMs = 3_000L,
            text = "Echo B",
            parts = listOf(TimedTextPart(0, 6, "Echo B", 3_000L, 5_000L, 3_000L, 5_000L)),
            endMs = 5_000L,
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val lyrics = listOf(primary, bgA, bgB)

        assertEquals(0, currentLyricIndexAt(3_500L, lyrics, suppressLeadingZero = false).index)
    }

    @Test
    fun compactTargetTracksDistinctVocalRoleForLeadingBackgroundThenPrimary() {
        val bg = LyricLine(
            timeMs = 1_000L,
            text = "Bg intro",
            parts = listOf(TimedTextPart(0, 8, "Bg intro", 1_000L, 2_500L, 1_000L, 2_500L)),
            endMs = 2_500L,
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 3_000L,
            text = "Lead vocal",
            parts = listOf(TimedTextPart(0, 10, "Lead vocal", 3_000L, 5_000L, 3_000L, 5_000L)),
            endMs = 5_000L,
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val lyrics = listOf(bg, primary)

        val duringBg = compactLyricIndexAt(1_500L, lyrics)
        assertEquals(0, duringBg.index)
        assertEquals(CompactVocalRole.BACKGROUND, duringBg.vocalRole)

        val duringGap = compactLyricIndexAt(2_750L, lyrics)
        assertEquals(0, duringGap.index)
        assertEquals(CompactVocalRole.BACKGROUND, duringGap.vocalRole)

        val duringPrimary = compactLyricIndexAt(3_500L, lyrics)
        assertEquals(1, duringPrimary.index)
        assertEquals(CompactVocalRole.PRIMARY, duringPrimary.vocalRole)
    }
}
