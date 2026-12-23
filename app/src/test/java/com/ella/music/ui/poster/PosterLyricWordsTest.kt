package com.ella.music.ui.poster

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PosterLyricWordsTest {
    @Test
    fun sourceWhitespaceIsRecoveredWhenTimedWordsOmitIt() {
        val glyphs = posterTimedGlyphs(
            LyricLine(
                100,
                "through the storm",
                parts = listOf(
                    TimedTextPart(0, 5, "throu", 100, 400, 100, 400),
                    TimedTextPart(5, 7, "gh", 400, 500, 400, 500),
                    TimedTextPart(8, 11, "the", 600, 900, 600, 900),
                    TimedTextPart(12, 17, "storm", 1000, 1500, 1000, 1500)
                )
            )
        )
        assertEquals("through the storm", glyphs.joinToString("") { it.text })
        assertEquals(600L, glyphs.first { it.text == "t" && it.startMs >= 600 }.startMs)
        assertEquals(1500L, glyphs.last().endMs)
    }

    @Test
    fun cinematicGlyphsKeepPunctuationClustersAndDoNotHighlightFutureWords() {
        val line = LyricLine(
            100,
            "so? e\u0301🙂",
            parts = listOf(
                TimedTextPart(0, 4, "so? ", 100, 500, 100, 500),
                TimedTextPart(4, 8, "e\u0301🙂", 800, 1200, 800, 1200)
            )
        )
        val glyphs = posterTimedGlyphs(line)
        assertEquals(listOf("s", "o", "?", " ", "e\u0301", "🙂"), glyphs.map { it.text })
        assertEquals("so? e\u0301🙂", glyphs.joinToString("") { it.text })
        assertEquals(0f, posterGlyphProgress(glyphs[4], 700), 0f)
        assertEquals(0.5f, posterGlyphProgress(glyphs[4], 900), 0.001f)
        assertEquals(1f, posterGlyphProgress(glyphs.last(), 1200), 0f)
    }

    @Test
    fun cinematicCollageFitsLongLinesAndPreservesWordOrderAtDifferentAspectRatios() {
        for (sonnet in listOf(false, true)) for (seed in 0..9) for ((w, h) in listOf(840f to 340f, 412f to 640f)) {
            val widths = (0 until 20).map { 20f + it * 9f }
            val boxes = posterTypeLayout(widths, 50f, w, h, seed, sonnet)
            assertEquals(widths.size, boxes.size)
            assertEquals(boxes, posterTypeLayout(widths, 50f, w, h, seed, sonnet))
            boxes.forEach {
                assertTrue(abs(it.x) <= w / 2 && abs(it.y) <= h / 2)
                if (sonnet) {
                    assertFalse(it.vertical)
                    assertTrue(abs(it.rotation) <= 10f)
                }
            }
        }
    }

    @Test
    fun multiwordTimingSplitsButSyllablesStayInsideTheirVisualWord() {
        val line = LyricLine(
            500,
            "Weave that prosaic poem",
            parts = listOf(
                TimedTextPart(0, 11, "Weave that ", 500, 850, 500, 850),
                TimedTextPart(11, 14, "pro", 850, 1000, 850, 1000),
                TimedTextPart(14, 19, "saic ", 1000, 1250, 1000, 1250),
                TimedTextPart(19, 23, "poem", 1300, 1800, 1300, 1800)
            )
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("Weave", "that", "prosaic", "poem"), tokens.map { it.text })
        assertEquals(listOf("pro", "saic"), tokens[2].parts.map { it.text })
        assertEquals(850L, tokens[2].parts.first().startMs)
        assertEquals(1000L, tokens[2].parts[1].startMs)
        assertEquals(1800L, tokens.last().endMs)
    }

    @Test
    fun lineTimedWordsUseSuccessiveWindowsAndKeepGraphemesIntact() {
        val line = LyricLine(1000, "星光🙂 don't e\u0301vanish", endMs = 5000)
        val tokens = posterLyricWords(line)
        assertEquals(listOf("星", "光", "🙂", "don't", "e\u0301vanish"), tokens.map { it.text })
        assertTrue(tokens.zipWithNext().all { (a, b) -> a.endMs!! <= b.timeMs })
        assertEquals(1000, tokens.first().timeMs)
        assertEquals(5000L, tokens.last().endMs)
    }

    @Test
    fun readingsFollowTheCorrespondingTimedCharacterAndBackgroundLinesWork() {
        val line = LyricLine(
            0,
            "星光",
            parts = listOf(
                TimedTextPart(0, 1, "星", 0, 500, 0, 500),
                TimedTextPart(1, 2, "光", 500, 1000, 500, 1000)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "xing guang",
                parts = listOf(
                    TimedTextPart(0, 4, "xing", 0, 500, 0, 500),
                    TimedTextPart(5, 10, "guang", 500, 1000, 500, 1000)
                )
            )
        )
        assertEquals(listOf("xing", "guang"), posterLyricWords(line).map { it.pronunciation })
        assertEquals(
            listOf("Backing", "vocal"),
            posterLyricWords(LyricLine(0, "Backing vocal", role = VocalRole.BACKGROUND)).map { it.text }
        )
    }

    @Test
    fun singleReadingSpanningMultipleSlicedTokensIsNotDuplicated() {
        val line = LyricLine(
            timeMs = 0,
            text = "運命",
            parts = listOf(TimedTextPart(0, 2, "運命", 0, 1000, 0, 1000)),
            pronunciationTrack = SelectedCompanionTrack(
                text = "sadame",
                parts = listOf(TimedTextPart(0, 6, "sadame", 0, 1000, 0, 1000))
            )
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("運", "命"), tokens.map { it.text })
        assertEquals(listOf("sadame", null), tokens.map { it.pronunciation })
    }

    @Test
    fun explicitRubyWordStaysAtomicAndPreservesBindingWithoutDuplication() {
        val rubyParts = listOf(
            LyricRubyPart("さ", 100, 300),
            LyricRubyPart("だ", 300, 600),
            LyricRubyPart("め", 600, 900)
        )
        val line = LyricLine(
            timeMs = 100,
            text = "運命の扉",
            parts = listOf(
                TimedTextPart(0, 2, "運命", 100, 900, 100, 900, ruby = rubyParts),
                TimedTextPart(2, 3, "の", 900, 1100, 900, 1100),
                TimedTextPart(3, 4, "扉", 1100, 1500, 1100, 1500)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "sadame no tobira",
                parts = listOf(
                    TimedTextPart(0, 6, "sadame", 100, 900, 100, 900),
                    TimedTextPart(7, 9, "no", 900, 1100, 900, 1100),
                    TimedTextPart(10, 16, "tobira", 1100, 1500, 1100, 1500)
                )
            )
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("運命", "の", "扉"), tokens.map { it.text })
        assertTrue(tokens[0].hasExplicitRuby)
        assertEquals(rubyParts, tokens[0].parts.single().ruby)
        assertEquals(listOf("さだめ", "", ""), tokens.map(::posterTokenRuby))
        assertFalse(tokens[1].hasExplicitRuby)
        assertFalse(tokens[2].hasExplicitRuby)
        assertEquals(listOf("sadame", "no", "tobira"), tokens.map { it.pronunciation })
    }

    @Test
    fun backgroundLineSlicesCleanly() {
        val line = LyricLine(
            timeMs = 2000,
            text = "星光",
            endMs = 3000,
            parts = listOf(
                TimedTextPart(0, 1, "星", 2000, 2500, 2000, 2500),
                TimedTextPart(1, 2, "光", 2500, 3000, 2500, 3000)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "xing guang",
                parts = listOf(
                    TimedTextPart(0, 4, "xing", 2000, 2500, 2000, 2500),
                    TimedTextPart(5, 10, "guang", 2500, 3000, 2500, 3000)
                )
            ),
            role = VocalRole.BACKGROUND
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("星", "光"), tokens.map { it.text })
        assertEquals(listOf("xing", "guang"), tokens.map { it.pronunciation })
    }
}
