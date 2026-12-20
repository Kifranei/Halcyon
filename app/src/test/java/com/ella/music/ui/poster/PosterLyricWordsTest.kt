package com.ella.music.ui.poster

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.toTimedTextParts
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
                    LyricWord("throu", 100, 400),
                    LyricWord("gh", 400, 500),
                    LyricWord("the", 600, 900),
                    LyricWord("storm", 1000, 1500)
                ).toTimedTextParts()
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
            parts = listOf(LyricWord("so? ", 100, 500), LyricWord("e\u0301🙂", 800, 1200)).toTimedTextParts()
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
                LyricWord("Weave that ", 500, 850),
                LyricWord("pro", 850, 1000),
                LyricWord("saic ", 1000, 1250),
                LyricWord("poem", 1300, 1800)
            ).toTimedTextParts()
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("Weave", "that", "prosaic", "poem"), tokens.map { it.text })
        assertEquals(listOf("pro", "saic"), tokens[2].words.map { it.text })
        assertEquals(850, tokens[2].words.first().startMs)
        assertEquals(1000, tokens[2].words[1].startMs)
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
            parts = listOf(LyricWord("星", 0, 500), LyricWord("光", 500, 1000)).toTimedTextParts(),
            pronunciationTrack = SelectedCompanionTrack(
                text = "xing guang",
                parts = listOf(LyricWord("xing", 0, 500), LyricWord("guang", 500, 1000)).toTimedTextParts()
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
            parts = listOf(LyricWord("運命", 0, 1000)).toTimedTextParts(),
            pronunciationTrack = SelectedCompanionTrack(
                text = "sadame",
                parts = listOf(LyricWord("sadame", 0, 1000)).toTimedTextParts()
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
                LyricWord("運命", 100, 900, ruby = rubyParts),
                LyricWord("の", 900, 1100),
                LyricWord("扉", 1100, 1500)
            ).toTimedTextParts(),
            pronunciationTrack = SelectedCompanionTrack(
                text = "sadame no tobira",
                parts = listOf(
                    LyricWord("sadame", 100, 900),
                    LyricWord("no", 900, 1100),
                    LyricWord("tobira", 1100, 1500)
                ).toTimedTextParts()
            ),
            hasExplicitRuby = true
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("運命", "の", "扉"), tokens.map { it.text })
        assertTrue(tokens[0].hasExplicitRuby)
        assertEquals(rubyParts, tokens[0].words.single().ruby)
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
            parts = listOf(LyricWord("星", 2000, 2500), LyricWord("光", 2500, 3000)).toTimedTextParts(),
            pronunciationTrack = SelectedCompanionTrack(
                text = "xing guang",
                parts = listOf(LyricWord("xing", 2000, 2500), LyricWord("guang", 2500, 3000)).toTimedTextParts()
            ),
            role = VocalRole.BACKGROUND
        )
        val tokens = posterLyricWords(line)
        assertEquals(listOf("星", "光"), tokens.map { it.text })
        assertEquals(listOf("xing", "guang"), tokens.map { it.pronunciation })
    }
}
