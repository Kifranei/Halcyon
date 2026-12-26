package com.ella.music.data.parser
import com.ella.music.data.lyrics.loadAndProjectLyrics

import android.app.Application
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.prepareVocalForRender
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TimedLyricsCompatibilityTest {
    @Test fun issue689ChineseWithFinalSpaceStillReachesTheWordRenderer() {
        val line = loadAndProjectLyrics("[00:00.000] <00:00.00>中<00:01.00>文 <00:02.00>").lyrics.single()
        assertEquals("中文", line.text)
        assertEquals(listOf("中", "文"), line.parts.map { it.text })
        assertEquals(listOf(0L, 1000L), line.parts.map { it.startMs })
        assertEquals(listOf(1000L, 2000L), line.parts.map { it.endMs })
        assertEquals(2000L, line.endMs)
        assertWordRendererAccepts(line)
    }

    @Test fun issue689MixedChineseAndEnglishKeepsTheInternalSpaceAndWordTimes() {
        val line = loadAndProjectLyrics("[00:00.000] <00:00.00>中<00:01.00>文 <00:02.00>english <00:03.00>").lyrics.single()
        assertEquals("中文 english", line.text)
        assertEquals(listOf("中", "文 ", "english"), line.parts.map { it.text })
        assertEquals(listOf(0L, 1000L, 2000L), line.parts.map { it.startMs })
        assertWordRendererAccepts(line)
    }

    @Test fun qrcUsesAbsoluteWordTimesAndNeverDisplaysTheTimingSyntax() {
        val line = loadAndProjectLyrics("[721,179]混(721,22)音(744,22)师(766,22) (789,22)Mixing (811,22)Engineer：(834,22)测(857,22)试(879,22)").lyrics.single()
        assertEquals(721L, line.timeMs)
        assertEquals("混音师 Mixing Engineer：测试", line.text)
        val nonBlankParts = line.parts.filter { it.text.isNotBlank() }
        assertEquals(listOf(721L,744L,766L,811L,834L,857L,879L), nonBlankParts.map { it.startMs })
        assertTrue(nonBlankParts.all { it.endMs!! - it.startMs!! == 22L })
        assertFalse(line.isTtml)
        assertWordRendererAccepts(line)
    }

    @Test fun qrcKeepsMetadataOffsetAndTheFullLineDuration() {
        val parsed = loadAndProjectLyrics("[ti:Sample]\n[ar:Artist]\n[al:Album]\n[offset:25]\n[500,400]中(500,100)文(600,200)")
        assertEquals("Sample", parsed.title)
        assertEquals("Artist", parsed.artist)
        assertEquals("Album", parsed.album)
        assertEquals(25L, parsed.offset)
        val line = parsed.lyrics.single()
        assertEquals(475L, line.timeMs)
        assertEquals(listOf(475L,575L), line.parts.map { it.startMs })
        assertEquals(875L, line.endMs)
    }

    @Test fun qrcPreservesLiteralParenthesesAndUntimedClosingPunctuation() {
        val line = loadAndProjectLyrics("[0,600]版(0,100) ((100,100)试(200,100))").lyrics.single()
        assertEquals("版 (试)", line.text)
        assertEquals(")", line.parts.last().text)
        assertNull(line.parts.last().sourceStartMs)
        assertEquals(300L, line.parts.last().startMs)
        assertEquals(200L, line.parts.first { it.text == "试" }.startMs)
        assertEquals(600L, line.endMs)
        assertWordRendererAccepts(line)
    }

    @Test fun krcWithLiteralNumericParenthesesKeepsItsOwnDecoderAndRelativeTimes() {
        val line = loadAndProjectLyrics("[1000,500]<0,100,0>值(100,20)<100,400,0>末").lyrics.single()
        assertEquals("值(100,20)末", line.text)
        assertEquals(listOf(1000L,1100L), line.parts.map { it.startMs })
    }

    @Test fun whitespaceOnlyBoundaryTokensDoNotDiscardTheActualTimedWords() {
        val line = loadAndProjectLyrics("[00:10.000]<00:10.000> <00:10.200>中<00:10.600>文<00:11.000> <00:11.200>").lyrics.single()
        assertEquals("中文", line.text)
        val nonBlankParts = line.parts.filter { it.text.isNotBlank() }
        assertEquals(listOf("中", "文"), nonBlankParts.map { it.text })
        assertEquals(listOf(10200L,10600L), nonBlankParts.map { it.startMs })
        assertEquals(11000L, nonBlankParts.last().endMs)
        assertEquals(11200L, line.endMs)
        assertWordRendererAccepts(line)
    }

    @Test fun androidPlainTextCleaningPreservesSpacesBeforeLatinWords() {
        val line = loadAndProjectLyrics("[00:12.000]<00:12.000>中<00:13.000>文<00:14.000> Day<00:15.000> by<00:16.000> day<00:17.000>").lyrics.single()
        assertEquals("中文 Day by day", line.text)
        assertEquals(listOf("中", "文", " Day", " by", " day"), line.parts.map { it.text })
        assertWordRendererAccepts(line)
    }

    @Test fun theAttachedLrcKeepsEveryTimedLineAndItsLastWord() {
        val path = System.getenv("HALCYON_LRC_FIXTURE")
        assumeTrue(!path.isNullOrBlank() && File(path).isFile)
        val content = File(checkNotNull(path)).readText(Charsets.UTF_8).removePrefix("\uFEFF")
        val expected = content.lineSequence().count { it.startsWith('[') && it.contains('<') }
        val lines = loadAndProjectLyrics(content).lyrics
        assertEquals(expected + 1, lines.size)
        assertEquals(expected, lines.count { it.hasAuthoredBodyTiming })
        lines.filter { it.hasAuthoredBodyTiming }.forEach(::assertWordRendererAccepts)
        val first = lines.first { it.timeMs == 27463L }
        assertEquals("眶", first.parts.last().text)
        assertEquals(32678L, first.parts.last().startMs)
        assertEquals(33400L, first.parts.last().endMs)
    }

    @Test fun theAttachedMp3UsltQrcProducesAll48SynchronizedLines() {
        val path = System.getenv("HALCYON_MP3_LYRICS_FIXTURE")
        assumeTrue(!path.isNullOrBlank() && File(path).isFile)
        val parsed = loadAndProjectLyrics(File(checkNotNull(path)).readText(Charsets.UTF_8))
        assertEquals("一笑江湖 (清水er版)", parsed.title)
        assertEquals(48, parsed.lyrics.size)
        assertEquals("混音师 Mixing Engineer：唐瑜", parsed.lyrics.first { it.timeMs == 721L }.text)
        assertTrue(parsed.lyrics.all { it.hasAuthoredBodyTiming && !it.isTtml })
        parsed.lyrics.forEach(::assertWordRendererAccepts)
    }

    private fun assertWordRendererAccepts(line: LyricLine) {
        assertEquals(line.text, line.parts.joinToString("") { it.text })
        val prepared = prepareVocalForRender(line, VocalRenderConfig())
        assertTrue("The player must accept timed words for ${line.timeMs}", prepared.isBodyKaraoke)
        val text = prepared.segments.joinToString("") { it.text }
        assertEquals("The rendered words must keep every visible character and separator", line.text, text)
    }
}
