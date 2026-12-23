package com.ella.music.data.parser

import androidx.compose.ui.geometry.Rect
import com.ella.music.data.lyrics.loadAndProjectLyrics
import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.isSingingAt
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.SweepSegment
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.activeBackingVocalIndex
import com.ella.music.ui.player.backingVocalSpans
import com.ella.music.ui.player.prepareVocalForRender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuppliedSongLyricsRegressionTest {
    private fun kissLines() = loadAndProjectLyrics(
        javaClass.getResource("/lyrics/kiss-overlapping-bg.ttml")!!.readText()
    ).lyrics

    @Test
    fun backingVocalContinuesAfterTheNextLeadStarts() {
        val lyrics = kissLines()
        val bg = lyrics.first { it.role == VocalRole.BACKGROUND && it.text == "你吻得太逼真" }
        val bgIndex = lyrics.indexOf(bg)
        val nextLine = lyrics.getOrNull(bgIndex + 1)
        assertEquals(170889L, bg.endMs)
        assertEquals(170889L, bg.primaryEndMs(nextLine = nextLine))
        assertTrue(bg.isSingingAt(170500L, nextLine))
        assertEquals(170889L, bg.parts.last().endMs)
    }

    @Test
    fun focusWaitsForTheActualBackingEndAndReleasesExactlyOnTime() {
        val lyrics = kissLines()
        val spans = backingVocalSpans(lyrics)
        val bgIndices = lyrics.indices.filter { lyrics[it].role == VocalRole.BACKGROUND }
        assertTrue(bgIndices.size >= 2)
        val bg0 = bgIndices[0]
        val bg1 = bgIndices[1]
        assertEquals(bg0, activeBackingVocalIndex(spans, bg0 + 1, 169000L))
        assertEquals(bg1, activeBackingVocalIndex(spans, bg1 + 1, 170500L))
        assertNull(activeBackingVocalIndex(spans, bg1 + 1, 170889L))
        assertNull(activeBackingVocalIndex(spans, 0, 166000L))
        // Seeking straight into this overlap behaves like continuous playback.
        assertEquals(bg1, activeBackingVocalIndex(spans, bg1 + 1, 170000L))
    }

    private fun syllableTtml(background: Boolean): String {
        val span = "<span begin=\"1s\" end=\"2s\">Me-</span><span begin=\"2s\" end=\"3s\">e-</span><span begin=\"3s\" end=\"4s\">e</span>"
        val text = if (background) "<span begin=\"1s\" end=\"4s\">Main</span><span ttm:role=\"x-bg\" begin=\"1s\" end=\"4s\">$span</span>" else span
        return "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"><body><div><p begin=\"1s\" end=\"4s\">$text</p></div></body></tt>"
    }

    @Test
    fun ttmlHyphensJoinSyllablesWithoutChangingTheirTimings() {
        for (background in listOf(false, true)) {
            val lines = loadAndProjectLyrics(syllableTtml(background)).lyrics
            val line = if (background) {
                lines.single { it.role == VocalRole.BACKGROUND }
            } else {
                lines.single()
            }
            assertEquals("Me-e-e", line.text)
            assertEquals(listOf(1000L, 2000L, 3000L), line.parts.map { it.startMs })
            assertEquals(listOf(2000L, 3000L, 4000L), line.parts.map { it.endMs })
        }
        val bgLine = loadAndProjectLyrics(
            syllableTtml(true).replace("Me-", "Eeh-").replace(">e-<", ">eeh-<").replace(">e<", ">eeh<")
        ).lyrics.single { it.role == VocalRole.BACKGROUND }
        assertEquals("Eeh-eeh-eeh", bgLine.text)
    }

    @Test
    fun elrcSyllablesStayJoinedWhileIndependentWordsStaySeparated() {
        val line = loadAndProjectLyrics("[00:01.000]<00:01.000>Me-<00:02.000>e-<00:03.000>e<00:04.000>").lyrics.single()
        assertEquals("Me-e-e", line.text)
        assertEquals(listOf(1000L, 2000L, 3000L), line.parts.map { it.startMs })
        val separate = loadAndProjectLyrics("[00:01.000]<00:01.000>Hello <00:02.000>world<00:03.000>").lyrics.single()
        assertEquals("Hello world", separate.text)
    }

    @Test
    fun zeroDurationCreditPunctuationFromRamWireStaysVisibleInKaraoke() {
        val lines = loadAndProjectLyrics("""
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
              <body><div>
                <p begin="0:06.575" end="0:07.166"><span begin="0:06.575" end="0:06.767">词</span><span begin="0:06.767" end="0:06.767">：</span><span begin="0:06.767" end="0:06.866">ユ</span><span begin="0:06.866" end="0:06.966">ー</span><span begin="0:06.966" end="0:07.166">ズ</span></p>
                <p begin="0:07.166" end="0:08.686"><span begin="0:07.166" end="0:07.566">曲</span><span begin="0:07.566" end="0:07.566">：</span><span begin="0:07.566" end="0:07.667">ユ</span><span begin="0:07.667" end="0:07.767">ー</span><span begin="0:07.767" end="0:07.959">ズ</span><span begin="0:07.959" end="0:07.959"> </span><span begin="0:07.959" end="0:08.222">Monch</span><span begin="0:08.222" end="0:08.222">/</span><span begin="0:08.222" end="0:08.686">RYLL</span></p>
              </div></body>
            </tt>
        """.trimIndent()).lyrics
        assertEquals(listOf("词：ユーズ", "曲：ユーズ Monch/RYLL"), lines.map { it.text })
        for (line in lines) {
            val prepared = prepareVocalForRender(line, VocalRenderConfig())
            assertEquals(line.text, prepared.segments.joinToString("") { it.text })
            val colon = prepared.segments.single { it.text == "：" }
            val timing = colon.timing as SegmentTiming.Timed
            assertEquals(timing.startMs, timing.endMs)
            val sweepSeg = SweepSegment(Rect.Zero, false, timing.startMs.toDouble(), timing.endMs.toDouble())
            assertEquals(0f, sweepSeg.fraction(timing.startMs - 1L), 0f)
            assertEquals(1f, sweepSeg.fraction(timing.startMs), 0f)
        }
    }
}
