package com.ella.music.ui.poster

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PosterLyricWordsTest {
    @Test fun sourceWhitespaceIsRecoveredWhenTimedWordsOmitIt() {
        val glyphs = posterTimedGlyphs(LyricLine(100, "through the storm", words = listOf(
            LyricWord("throu", 100, 400), LyricWord("gh", 400, 500),
            LyricWord("the", 600, 900), LyricWord("storm", 1000, 1500))))
        assertEquals("through the storm", glyphs.joinToString("") { it.text })
        assertEquals(600L, glyphs.first { it.text == "t" && it.startMs >= 600 }.startMs)
        assertEquals(1500L, glyphs.last().endMs)
    }
    @Test fun cinematicGlyphsKeepPunctuationClustersAndDoNotHighlightFutureWords() {
        val line = LyricLine(100, "so? é🙂", words = listOf(LyricWord("so? ", 100, 500), LyricWord("é🙂", 800, 1200)))
        val glyphs = posterTimedGlyphs(line)
        assertEquals(listOf("s", "o", "?", " ", "é", "🙂"), glyphs.map { it.text })
        assertEquals("so? é🙂", glyphs.joinToString("") { it.text })
        assertEquals(0f, posterGlyphProgress(glyphs[4], 700), 0f)
        assertEquals(0.5f, posterGlyphProgress(glyphs[4], 900), 0.001f)
        assertEquals(1f, posterGlyphProgress(glyphs.last(), 1200), 0f)
    }
    @Test fun cinematicCollageFitsLongLinesAndPreservesWordOrderAtDifferentAspectRatios() {
        for (sonnet in listOf(false, true)) for (seed in 0..9) for ((w, h) in listOf(840f to 340f, 412f to 640f)) {
            val widths = (0 until 20).map { 20f + it * 9f }
            val boxes = posterTypeLayout(widths, 50f, w, h, seed, sonnet)
            assertEquals(widths.size, boxes.size)
            assertEquals(boxes, posterTypeLayout(widths, 50f, w, h, seed, sonnet))
            boxes.forEach {
                assertTrue(abs(it.x) <= w / 2 && abs(it.y) <= h / 2)
                if (sonnet) { assertFalse(it.vertical); assertTrue(abs(it.rotation) <= 10f) }
            }
        }
    }
    @Test fun multiwordTimingSplitsButSyllablesStayInsideTheirVisualWord() {
        val line = LyricLine(500, "Weave that prosaic poem", words = listOf(
            LyricWord("Weave that ", 500, 850), LyricWord("pro", 850, 1000),
            LyricWord("saic ", 1000, 1250), LyricWord("poem", 1300, 1800)))
        val tokens = posterLyricWords(line)
        assertEquals(listOf("Weave", "that", "prosaic", "poem"), tokens.map { it.text })
        assertEquals(listOf("pro", "saic"), tokens[2].words.map { it.text })
        assertEquals(850, tokens[2].words.first().startMs)
        assertEquals(1000, tokens[2].words[1].startMs)
        assertEquals(1800L, tokens.last().endMs)
    }

    @Test fun lineTimedWordsUseSuccessiveWindowsAndKeepGraphemesIntact() {
        val line = LyricLine(1000, "星光🙂 don't e\u0301vanish", endMs = 5000)
        val tokens = posterLyricWords(line)
        assertEquals(listOf("星", "光", "🙂", "don't", "e\u0301vanish"), tokens.map { it.text })
        assertTrue(tokens.zipWithNext().all { (a, b) -> a.endMs!! <= b.timeMs })
        assertEquals(1000, tokens.first().timeMs)
        assertEquals(5000L, tokens.last().endMs)
    }

    @Test fun readingsFollowTheCorrespondingTimedCharacterAndBackgroundOnlyLinesWork() {
        val line = LyricLine(0, "星光", words = listOf(LyricWord("星", 0, 500), LyricWord("光", 500, 1000)),
            pronunciationWords = listOf(LyricWord("xing", 0, 500), LyricWord("guang", 500, 1000)))
        assertEquals(listOf("xing", "guang"), posterLyricWords(line).map { it.pronunciation })
        assertEquals(listOf("Backing", "vocal"), posterLyricWords(LyricLine(0, "", backgroundText = "Backing vocal")).map { it.text })
    }


}
