package com.ella.music.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricLineTimingTest {
    @Test
    fun primaryEndPreservesExplicitVocalEndWhenWordsFinishEarlier() {
        val line = LyricLine(
            timeMs = 0L,
            text = "main",
            parts = listOf(TimedTextPart(0, 4, "main", 0L, 2_000L, 0L, 2_000L)),
            endMs = 3_000L,
            sourceStartMs = 0L,
            sourceEndMs = 3_000L,
            isTtml = true
        )

        assertEquals(3_000L, line.primaryEndMs(nextLineStartMs = 3_000L))
        assertEquals(2_000L, line.parts.single().endMs)
    }

    @Test
    fun independentBackgroundLineUsesItsOwnWordEndMs() {
        val primary = LyricLine(
            timeMs = 0L,
            text = "main",
            parts = listOf(TimedTextPart(0, 4, "main", 0L, 2_000L, 0L, 2_000L)),
            endMs = 2_000L,
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val background = LyricLine(
            timeMs = 1_500L,
            text = "ah",
            parts = listOf(TimedTextPart(0, 2, "ah", 1_500L, 2_800L, 1_500L, 2_800L)),
            endMs = 2_800L,
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )

        assertEquals(2_000L, primary.primaryEndMs(nextLine = background))
        assertEquals(2_800L, background.primaryEndMs(nextLineStartMs = 3_000L))
    }

    /**
     * Explicit-end TTML background lines (e.g. split multi-background vocals
     * that span across the start of the next line) must retain their explicit end timestamp rather
     * than being truncated at `nextLineStartMs`.
     */
    @Test
    fun primaryEndPreservesExplicitEndForBackgroundTtmlLineWhenItOverlapsNextLine() {
        val line = LyricLine(
            timeMs = 0L,
            text = "ah",
            endMs = 5_000L,
            role = VocalRole.BACKGROUND,
            isTtml = true
        )

        assertEquals(5_000L, line.primaryEndMs(nextLineStartMs = 3_000L))
    }

    @Test
    fun primaryEndPreservesSequentialDifferentTtmlVocals() {
        val current = LyricLine(
            timeMs = 1_000L,
            text = "hello there",
            parts = listOf(TimedTextPart(0, 11, "hello there", 1_000L, 2_400L, 1_000L, 2_400L)),
            agent = "v1",
            isTtml = true
        )
        val next = LyricLine(
            timeMs = 2_000L,
            text = "answer back",
            parts = listOf(TimedTextPart(0, 11, "answer back", 2_000L, 2_900L, 2_000L, 2_900L)),
            agent = "v2",
            isTtml = true
        )

        assertEquals(2_400L, current.primaryEndMs(nextLine = next))
    }

    @Test
    fun primaryEndPreservesOverlapForMatchingDuetLines() {
        val current = LyricLine(
            timeMs = 1_000L,
            text = "same line",
            parts = listOf(TimedTextPart(0, 9, "same line", 1_000L, 2_400L, 1_000L, 2_400L)),
            agent = "v1"
        )
        val next = LyricLine(
            timeMs = 2_000L,
            text = "same line",
            parts = listOf(TimedTextPart(0, 9, "same line", 2_000L, 2_900L, 2_000L, 2_900L)),
            agent = "v2"
        )

        assertEquals(2_400L, current.primaryEndMs(nextLine = next))
    }
}
