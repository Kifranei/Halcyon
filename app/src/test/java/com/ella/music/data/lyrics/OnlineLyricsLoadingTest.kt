package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.lyrics.export.ReadablePosition
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.metadata.TtmlContentValidator
import java.io.File
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource

class OnlineLyricsLoadingTest {

    @Test
    fun noteOnlyTtmlIsNotPlayableAndDoesNotMaskValidCandidate() {
        val noteOnly = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s">♪</p></div></body></tt>"""
        val valid = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s">Hello world</p></div></body></tt>"""

        assertFalse(TtmlContentValidator.isValidTtmlLyrics(noteOnly))
        assertFalse(TtmlReader.read(noteOnly)!!.document.isPlayable())
        assertTrue(TtmlContentValidator.isValidTtmlLyrics(valid))

        val selected = listOf(noteOnly, valid).firstOrNull(TtmlContentValidator::isValidTtmlLyrics)
        assertEquals(valid, selected)
    }

    @Test
    fun onlineLyricsLoaderPreservesRichTtmlAndRejectsMalformedXml() {
        val richOnlineTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word" xml:lang="ja">
              <head><metadata>
                <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                  <transliterations><transliteration xml:lang="ja-Latn">
                    <text for="L1"><span begin="00:01.000" end="00:02.000">hanabi</span></text>
                  </transliteration></transliterations>
                </iTunesMetadata>
              </metadata></head>
              <body><div>
                <p begin="00:01.000" end="00:04.000" itunes:key="L1">
                  <span begin="00:01.000" end="00:02.000" tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                  <span ttm:role="x-bg" xml:id="b1" begin="00:02.000" end="00:03.000">(bg1)</span>
                  <span ttm:role="x-bg" xml:id="b2" begin="00:03.000" end="00:04.000">(bg2)</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = richOnlineTtml,
            onlineTranslation = "[00:01.00]烟花",
            onlinePronunciation = null,
            source = LyricSource.Online("netease", "12345")
        )
        assertNotNull(loaded)
        val line = loaded!!.document.lines.single()
        assertEquals(2, line.backgrounds.size)
        assertEquals("はなび", line.primary!!.units.first().rubies.single().text)
        assertEquals("hanabi", line.primary!!.transliterations.single().fullText())
        assertEquals("烟花", line.primary!!.translations.single().fullText())

        assertNull(
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = "<tt><body><p begin=\"1s\">broken",
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("netease", "12345")
            )
        )
    }

    @Test
    fun onlineCompanionsProjectIntoPlaybackWithTimedPronunciationWords() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line">
              <body><div>
                <p begin="00:01.000" end="00:03.000">花火</p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = ttml,
            onlineTranslation = "[00:01.00]烟花",
            onlinePronunciation = "[00:01.00]<00:01.00>ha<00:02.00>na<00:02.50>bi<00:03.00>",
            source = LyricSource.Online("netease", "999")
        )
        assertNotNull(loaded)
        val pronTrack = loaded!!.document.lines.single().primary!!.transliterations.single()
        assertTrue("Expected timed parts on ONLINE transliteration", pronTrack.parts.isNotEmpty())

        val projected = projectDocumentForTest(loaded.document)
        assertNotNull(projected)
        val line = projected!!.lyrics.single()
        assertEquals("烟花", line.translation)
        assertNotNull(line.pronunciation)
        assertTrue("Expected timed pronunciationWords in legacy projection", line.pronunciationWords.size >= 3)
        assertEquals(1000L, line.pronunciationWords[0].startMs)
        assertEquals(2000L, line.pronunciationWords[1].startMs)
        assertEquals(2500L, line.pronunciationWords[2].startMs)
    }

    @Test
    fun unplayableOnlineTtmlReturnsNullSoFallbackSourceCanBeTried() {
        val noteOnly = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\">♪</p></div></body></tt>"
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = noteOnly,
            onlineTranslation = null,
            onlinePronunciation = null,
            source = LyricSource.Online("netease", "1")
        )
        assertNull(loaded)
    }

    @Test
    fun backgroundFilteringAndIgnoreHeaderTagsAgreeBetweenIsPlayableAndProjection() {
        val lrcWithSecondValidBg = """
            [00:01.00]♪
            [bg:♪]
            [bg:Echo]
        """.trimIndent()
        val loadedLrc = LyricDocumentLoader.load(lrcWithSecondValidBg, LyricSource.InMemory)!!
        assertTrue(loadedLrc.document.isPlayable())
        val projectedLrc = projectDocumentForTest(loadedLrc.document)!!
        assertEquals("Echo", projectedLrc.lyrics.single().backgroundText)

        val ttmlWithSecondValidBg = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="3s">♪<span ttm:role="x-bg">(♪)</span><span ttm:role="x-bg">(Echo)</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedTtml = TtmlReader.read(ttmlWithSecondValidBg, LyricSource.InMemory)!!
        assertTrue(loadedTtml.document.isPlayable())
        assertEquals("Echo", projectDocumentForTest(loadedTtml.document)!!.lyrics.single().backgroundText)

        val allUnplayableLrc = """
            [00:01.00]♪
            [bg:♪]
            [bg:(♪)]
        """.trimIndent()
        val loadedUnplayable = LyricDocumentLoader.load(allUnplayableLrc, LyricSource.InMemory)!!
        assertFalse(loadedUnplayable.document.isPlayable())
        assertNull(projectDocumentForTest(loadedUnplayable.document))

        val headerTagOnly = "[00:01.00][kana:foo] bar"
        val loadedHeader = LyricDocumentLoader.load(headerTagOnly, LyricSource.InMemory)!!
        assertTrue(loadedHeader.document.isPlayable(ignoreHeaderTags = false))
        assertNotNull(projectDocumentForTest(loadedHeader.document, ignoreHeaderTags = false))
        assertFalse(loadedHeader.document.isPlayable(ignoreHeaderTags = true))
        assertNull(projectDocumentForTest(loadedHeader.document, ignoreHeaderTags = true))
        assertNull(
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = headerTagOnly,
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("netease", "1"),
                ignoreHeaderTags = true
            )
        )
    }

    @Test
    fun htmlWrappedLrcPreservesSourceContentBlocksInPlaceOverwriteAndLeavesNormalElrcUntouched() {
        val fullHtmlLrc = "<html><body>[00:01.00]A<br>[00:02.00]B</body></html>"
        val brOnlyLrc = "[00:01.00]A<br>[00:02.00]B"

        listOf(fullHtmlLrc, brOnlyLrc).forEach { input ->
            assertEquals(LyricFormat.LRC, LyricFormatDispatcher.detect(input))

            val loaded = LyricDocumentLoader.load(
                input,
                LyricSource.ExternalFile("/music/wrapped.lrc", "wrapped.lrc")
            )!!
            assertEquals(listOf("A", "B"), loaded.document.lines.map { it.primary?.fullText() })
            assertTrue(
                loaded.findings.any {
                    it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE &&
                        it.blocksInPlaceOverwrite &&
                        it.detail?.contains("HTML wrapper") == true
                }
            )

            val onlineLoaded = LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = input,
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("netease", "42")
            )!!
            assertEquals(listOf("A", "B"), onlineLoaded.document.lines.map { it.primary?.fullText() })

            val legacyParsed = loadAndProjectLyrics(input)
            assertEquals(listOf("A", "B"), legacyParsed.lyrics.map { it.text })

            val savePlan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = loaded,
                    revision = 1L,
                    original = null,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalUnchanged
                )
            )
            assertFalse("HTML-wrapped LRC must block in-place overwrite", savePlan is ExportPlan.Ready)
        }

        // Counter-example: normal ELRC with <00:01.00> word tags and <brilliant> is never touched
        val normalElrc = "[00:01.00]<00:01.00>Hello<00:01.50> <00:01.80><brilliant><00:02.50>"
        val loadedElrc = LyricDocumentLoader.load(normalElrc, LyricSource.InMemory)!!
        assertEquals(LyricFormat.ELRC, loadedElrc.document.sourceFormat)
        assertTrue(loadedElrc.findings.isEmpty())
        assertEquals("Hello <brilliant>", loadedElrc.document.lines.single().primary?.fullText())
    }
}
