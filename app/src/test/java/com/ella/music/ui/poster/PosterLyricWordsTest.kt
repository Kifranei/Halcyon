package com.ella.music.ui.poster

import android.app.Application
import android.graphics.Paint
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.posterTimingProgress
import com.ella.music.ui.poster.lyric.core.posterTypeLayout
import com.ella.music.ui.poster.lyric.core.posterWordRanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PosterLyricWordsTest {
    private fun testPaint(sizePx: Float = 50f): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizePx
        textAlign = Paint.Align.LEFT
    }

    @Test
    fun wordRangesKeepPunctuationClustersAndGraphemesIntact() {
        val ranges = posterWordRanges("so? e\u0301🙂")
        assertEquals(listOf("so?", "e\u0301", "🙂"), ranges.map { "so? e\u0301🙂".substring(it) })

        val line = LyricLine(
            100,
            "so? e\u0301🙂",
            parts = listOf(
                TimedTextPart(0, 4, "so? ", 100, 500, 100, 500),
                TimedTextPart(4, 8, "e\u0301🙂", 800, 1200, 800, 1200)
            )
        )
        val wordLine = buildPosterWordLine(line, paint = testPaint(), grouping = PosterWordGrouping.FLOW)
        assertEquals("so? e\u0301🙂", wordLine.blocks.joinToString("") { it.text })
        val accentedBlock = wordLine.blocks.first { it.text == "e\u0301" }.bodyRuns.single()
        val emojiBlock = wordLine.blocks.last().bodyRuns.single()
        assertEquals(0f, posterTimingProgress(accentedBlock.timing, 700L) ?: -1f, 0f)
        assertEquals(0.5f, posterTimingProgress(accentedBlock.timing, 900L) ?: -1f, 0.001f)
        assertEquals(0.5f, posterTimingProgress(emojiBlock.timing, 1100L) ?: -1f, 0.001f)
        assertEquals(1f, posterTimingProgress(emojiBlock.timing, 1200L) ?: -1f, 0f)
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
        val wordLine = buildPosterWordLine(line, paint = testPaint(), grouping = PosterWordGrouping.COLLAGE)
        assertEquals(listOf("Weave", "that", "prosaic", "poem"), wordLine.blocks.map { it.text })
        assertEquals(listOf("pro", "saic"), wordLine.blocks[2].bodyRuns.map { it.text })
        assertEquals(
            listOf(SegmentTiming.Timed(850L, 1000L), SegmentTiming.Timed(1000L, 1250L)),
            wordLine.blocks[2].bodyRuns.map { it.timing }
        )
        assertEquals(1800L, wordLine.blocks.last().lastEndMs)
    }

    @Test
    fun lineTimedWordsKeepGraphemesIntactAndFauxTimingIsMonotonic() {
        val text = "星光🙂 don't e\u0301vanish"
        val ranges = posterWordRanges(text)
        assertEquals(listOf("星", "光", "🙂", "don't", "e\u0301vanish"), ranges.map { text.substring(it) })

        val line = LyricLine(1000, text, endMs = 5000)
        val wordLine = buildPosterWordLine(
            line = line,
            paint = testPaint(),
            config = VocalRenderConfig(fauxWordTimingEnabled = true),
            grouping = PosterWordGrouping.COLLAGE
        )
        assertEquals(listOf("星", "光", "🙂", "don't", "e\u0301vanish"), wordLine.blocks.map { it.text })
        assertTrue(wordLine.blocks.zipWithNext().all { (a, b) -> a.lastEndMs!! <= b.firstStartMs!! })
        assertEquals(1000L, wordLine.blocks.first().firstStartMs)
        assertEquals(5000L, wordLine.blocks.last().lastEndMs)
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
        val wordLine = buildPosterWordLine(
            line = line,
            paint = testPaint(),
            config = VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = true),
            grouping = PosterWordGrouping.COLLAGE
        )
        assertEquals(listOf("運命", "の", "扉"), wordLine.blocks.map { it.text })
        val firstRuby = wordLine.blocks[0].rubyTrack
        assertNotNull(firstRuby)
        assertEquals("さだめ", firstRuby!!.runs.joinToString("") { it.text })
        assertNull(wordLine.blocks[1].rubyTrack)
        assertNull(wordLine.blocks[2].rubyTrack)
        assertEquals(
            listOf("sadame", "no", "tobira"),
            wordLine.blocks.map { it.inlinePronTrack!!.runs.joinToString("") { r -> r.text } }
        )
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
        val wordLine = buildPosterWordLine(
            line = line,
            paint = testPaint(),
            config = VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = true),
            grouping = PosterWordGrouping.COLLAGE
        )
        assertEquals(listOf("星", "光"), wordLine.blocks.map { it.text })
        assertEquals(
            listOf("xing", "guang"),
            wordLine.blocks.map { it.inlinePronTrack!!.runs.joinToString("") { r -> r.text } }
        )
    }

    @Test
    fun staticNonBlankGapFallsBackCleanlyAndRepeatedWordsKeepTiming() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><transliterations><transliteration xml:lang="zh-Latn"><text for="L1"><span begin="1s" end="7s">jia</span><span begin="5s" end="10s">yi</span></text></transliteration></transliterations></iTunesMetadata></metadata></head>
            <body><div>
            <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span></p>
            <p begin="11s" end="14s"><span begin="11s" end="12s">la</span> <span begin="12s" end="13s">la</span> <span begin="13s" end="14s">la</span></p>
            <p begin="15s" end="18s"><span begin="15s" end="16s">Hello</span> <span begin="16s" end="18s">world</span></p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)

        val gapLine = buildPosterWordLine(prepared.lines[0], paint = testPaint(), grouping = PosterWordGrouping.COLLAGE)
        assertEquals(listOf("甲", "中", "乙"), gapLine.blocks.map { it.text })
        assertEquals(1_000L, gapLine.blocks.first().firstStartMs)
        assertEquals(SegmentTiming.Static, gapLine.blocks[1].bodyRuns.single().timing)
        assertEquals(10_000L, gapLine.blocks.last().lastEndMs)

        val laLine = buildPosterWordLine(prepared.lines[1], paint = testPaint(), grouping = PosterWordGrouping.COLLAGE)
        assertEquals(listOf("la", "la", "la"), laLine.blocks.map { it.text })
        assertEquals(listOf(11_000L, 12_000L, 13_000L), laLine.blocks.map { it.firstStartMs })

        val enLine = buildPosterWordLine(prepared.lines[2], paint = testPaint(), grouping = PosterWordGrouping.COLLAGE)
        assertEquals(listOf("Hello", "world"), enLine.blocks.map { it.text })
        assertEquals(listOf(15_000L, 16_000L), enLine.blocks.map { it.firstStartMs })
    }
}
