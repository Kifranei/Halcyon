package com.ella.music.ui.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import org.junit.Assert.*
import org.junit.Test

class OverlappingLyricInterludeTest {
    @Test fun shorterVocalDoesNotProduceFalseInterlude() {
        val lyrics = listOf(
            LyricLine(0, "long", endMs = 14000, parts = listOf(TimedTextPart(0, 4, "long", 0, 14000, 0, 14000))),
            LyricLine(1000, "short", endMs = 2000, parts = listOf(TimedTextPart(0, 5, "short", 1000, 2000, 1000, 2000))),
            LyricLine(13000, "next", endMs = 15000, parts = listOf(TimedTextPart(0, 4, "next", 13000, 15000, 13000, 15000)))
        )
        assertTrue(lyrics.interludes().isEmpty())
    }
    @Test fun realGapStartsAfterAllOverlappingVocalsEnd() {
        val lyrics = listOf(
            LyricLine(0, "long", endMs = 10000, parts = listOf(TimedTextPart(0, 4, "long", 0, 10000, 0, 10000))),
            LyricLine(1000, "short", endMs = 2000, parts = listOf(TimedTextPart(0, 5, "short", 1000, 2000, 1000, 2000))),
            LyricLine(18000, "next", endMs = 19000, parts = listOf(TimedTextPart(0, 4, "next", 18000, 19000, 18000, 19000)))
        )
        val gap = lyrics.interludes().single()
        assertEquals(10000L, gap.startMs)
        assertEquals(18000L, gap.endMs)
    }
}
