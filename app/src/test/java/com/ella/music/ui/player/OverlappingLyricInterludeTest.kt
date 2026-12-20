package com.ella.music.ui.player

import com.ella.music.data.model.toTimedTextParts

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.*
import org.junit.Test

class OverlappingLyricInterludeTest {
    @Test fun shorterVocalDoesNotProduceFalseInterlude() {
        val lyrics = listOf(
            LyricLine(0, "long", endMs = 14000, parts = listOf(LyricWord("long", 0, 14000)).toTimedTextParts()),
            LyricLine(1000, "short", endMs = 2000, parts = listOf(LyricWord("short", 1000, 2000)).toTimedTextParts()),
            LyricLine(13000, "next", endMs = 15000, parts = listOf(LyricWord("next", 13000, 15000)).toTimedTextParts())
        )
        assertTrue(lyrics.interludes().isEmpty())
    }
    @Test fun realGapStartsAfterAllOverlappingVocalsEnd() {
        val lyrics = listOf(
            LyricLine(0, "long", endMs = 10000, parts = listOf(LyricWord("long", 0, 10000)).toTimedTextParts()),
            LyricLine(1000, "short", endMs = 2000, parts = listOf(LyricWord("short", 1000, 2000)).toTimedTextParts()),
            LyricLine(18000, "next", endMs = 19000, parts = listOf(LyricWord("next", 18000, 19000)).toTimedTextParts())
        )
        val gap = lyrics.interludes().single()
        assertEquals(10000L, gap.startMs)
        assertEquals(18000L, gap.endMs)
    }
}
