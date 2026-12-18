package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricFormatDispatcherTest {

    @Test
    fun qrcIsNotHijackedByYrcAndPreservesWordTimings() {
        val qrc = "[ti:Sample]\n[offset:25]\n[500,400]中(500,100)文(600,200)"
        assertEquals(LyricFormat.QRC, LyricFormatDispatcher.detect(qrc))

        val parsed = loadAndProjectLyrics(qrc)
        val line = parsed.lyrics.single()
        assertEquals("中文", line.text)
        assertEquals(listOf("中", "文"), line.words.map { it.text })
        assertEquals(listOf(475L, 575L), line.words.map { it.startMs })
        assertEquals(listOf(575L, 775L), line.words.map { it.endMs })
        assertEquals(875L, line.endMs)
    }

    @Test
    fun krcIsNotHijackedByYrcEvenWithLiteralNumericParentheses() {
        val krc = "[1000,2000]<0,500,0>Hel<500,500,0>lo"
        assertEquals(LyricFormat.KRC, LyricFormatDispatcher.detect(krc))

        val parsed = loadAndProjectLyrics(krc)
        val line = parsed.lyrics.single()
        assertEquals("Hello", line.text)
        assertEquals(listOf("Hel", "lo"), line.words.map { it.text })
        assertEquals(listOf(1_000L, 1_500L), line.words.map { it.startMs })
        assertEquals(listOf(1_500L, 2_000L), line.words.map { it.endMs })

        val krcWithParen = "[1000,500]<0,100,0>值(100,20)<100,400,0>末"
        assertEquals(LyricFormat.KRC, LyricFormatDispatcher.detect(krcWithParen))
        val parenLine = loadAndProjectLyrics(krcWithParen).lyrics.single()
        assertEquals("值(100,20)末", parenLine.text)
        assertEquals(listOf(1_000L, 1_100L), parenLine.words.map { it.startMs })
    }

    @Test
    fun leadingLineLevelHeaderDoesNotSwallowSubsequentQrcOrKrcOrYrcLines() {
        val qrcWithIntro = "[0,500]Intro\n[500,400]中(500,100)文(600,200)"
        assertEquals(LyricFormat.QRC, LyricFormatDispatcher.detect(qrcWithIntro))
        assertEquals(listOf("中", "文"), loadAndProjectLyrics(qrcWithIntro).lyrics.last().words.map { it.text })

        val krcWithIntro = "[0,500]Intro\n[1000,1000]<0,400,0>A<400,600,0>B"
        assertEquals(LyricFormat.KRC, LyricFormatDispatcher.detect(krcWithIntro))
        assertEquals(listOf("A", "B"), loadAndProjectLyrics(krcWithIntro).lyrics.last().words.map { it.text })

        val yrcMixed = "[0,500]Intro\n[500,400](500,100,0)中(600,200,0)文"
        assertEquals(LyricFormat.YRC, LyricFormatDispatcher.detect(yrcMixed))
        val yrcLines = loadAndProjectLyrics(yrcMixed).lyrics
        assertEquals(2, yrcLines.size)
        assertEquals("Intro", yrcLines[0].text)
        assertEquals(listOf("中", "文"), yrcLines[1].words.map { it.text })
    }

    @Test
    fun detectsLrcElrcLyricifyAndTtmlDistinctly() {
        assertEquals(LyricFormat.LRC, LyricFormatDispatcher.detect("[00:01.00]Hello"))
        assertEquals(LyricFormat.ELRC, LyricFormatDispatcher.detect("[00:01.00]<00:01.00>Hel<00:01.50>lo<00:02.00>"))
        assertEquals(LyricFormat.LYRICIFY, LyricFormatDispatcher.detect("[1]Hel(1000,500)lo(1500,500)"))
        assertEquals(LyricFormat.TTML, LyricFormatDispatcher.detect("<tt><body><p begin=\"1s\">Hi</p></body></tt>"))
    }

    @Test
    fun documentKeepsFileTimelineWhilePlaybackAppliesOffset() {
        val rawLrc = "[offset:200]\n[00:02.00]Line one\n[00:05.00]Line two"
        val parsed = loadAndProjectLyrics(rawLrc)
        // Playback result is shifted by -200ms
        assertEquals(listOf(1_800L, 4_800L), parsed.lyrics.map { it.timeMs })

        val loaded = LyricDocumentLoader.load(rawLrc, com.ella.music.data.lyrics.document.LyricSource.InMemory)!!
        assertEquals(200L, loaded.document.fileOffsetMs)
        // Document stores file-timeline timestamps without double-applying offset
        assertEquals(listOf(2_000L, 5_000L), loaded.document.lines.map { it.startMs })
        assertTrue(loaded.document.isPlayable())
        assertFalse(loaded.findings.any { it.blocksInPlaceOverwrite })
    }
}
