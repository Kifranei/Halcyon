package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ExportLossDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricRoundTripTest {

    @Test
    fun ttmlReadWriteReadPreservesIssue850SampleSemantically() {
        val loaded1 = TtmlReader.read(TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE)!!
        val written = TtmlWriter.write(loaded1.document)
        val loaded2 = TtmlReader.read(written)!!

        assertTrue(LyricDocumentSemantics.areSemanticallyEqual(loaded1.document, loaded2.document))
        val p2 = loaded2.document.lines.single().primary!!
        assertEquals(listOf("運命", "な", "ら"), p2.units.map { it.text })
        assertEquals(listOf("さ", "だ", "め"), p2.units[0].rubies.map { it.text })
        assertEquals(listOf(5_063L, 5_503L, 5_903L), p2.units[0].rubies.map { it.startMs })
        assertEquals(5, p2.transliterations.single().parts.size)
        assertEquals("终归是消散的命运的话", p2.translations.single().fullText())
    }

    @Test
    fun shiftingSecondLineBy100MsLeavesFirstLineUntouchedAndPreservesUntimedRuby() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                xml:lang="ja">
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="L1">第一行翻译</text>
                        <text for="L2">第二行翻译</text>
                      </translation>
                    </translations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p itunes:key="L1" begin="00:01.000" end="00:03.000"><span begin="00:01.000" end="00:02.000" tts:ruby="container"><span tts:ruby="base">明日</span><span tts:ruby="text">あした</span></span></p>
                  <p itunes:key="L2" begin="00:04.000" end="00:06.000"><span begin="00:04.000" end="00:05.000">光</span></p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val original = TtmlReader.read(xml)!!.document
        val line2 = original.lines[1]
        val shiftedLine2 = line2.copy(
            startMs = line2.startMs!! + 100L,
            endMs = line2.endMs!! + 100L,
            primary = line2.primary!!.copy(
                startMs = line2.primary!!.startMs!! + 100L,
                endMs = line2.primary!!.endMs!! + 100L,
                units = line2.primary!!.units.map { u ->
                    u.copy(startMs = u.startMs?.plus(100L), endMs = u.endMs?.plus(100L))
                }
            )
        )
        val edited = original.copy(lines = listOf(original.lines[0], shiftedLine2))
        val reread = TtmlReader.read(TtmlWriter.write(edited))!!.document

        // Line 1 is completely unchanged, including untimed ruby (startMs == null)
        assertTrue(LyricDocumentSemantics.areLinesEqual(original.lines[0], reread.lines[0]))
        assertNull(reread.lines[0].primary!!.units[0].rubies.single().startMs)

        // Line 2 is shifted by exactly +100ms, single explicit timed word preserved
        assertEquals(4_100L, reread.lines[1].startMs)
        assertEquals(6_100L, reread.lines[1].endMs)
        assertEquals(4_100L, reread.lines[1].primary!!.units.single().startMs)
        assertTrue(reread.lines[1].primary!!.units.single().hasExplicitTiming)
        assertEquals("第二行翻译", reread.lines[1].primary!!.translations.single().fullText())
    }

    @Test
    fun independentBackgroundParagraphOmitsEmptyPrimaryAndMultiBgRoundTrips() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="p1">主唱</text>
                        <text for="p1"><span ttm:role="x-bg" for="bg1">(一)</span></text>
                        <text for="p1"><span ttm:role="x-bg" for="bg2">(二)</span></text>
                      </translation>
                    </translations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p itunes:key="bg-only" begin="00:01.000" end="00:04.000"><span ttm:role="x-bg">(ah &amp; oh)</span></p>
                  <p itunes:key="p1" begin="00:05.000" end="00:10.000"><span begin="00:05.000" end="00:08.000">Main</span><span ttm:role="x-bg" xml:id="bg1" begin="00:06.000" end="00:07.000">(one)</span><span ttm:role="x-bg" xml:id="bg2" begin="00:08.500" end="00:09.500">(two)</span></p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val loaded = TtmlReader.read(xml)!!
        val written = TtmlWriter.write(loaded.document)
        assertTrue(written.contains("&amp;"))
        val reread = TtmlReader.read(written)!!

        assertTrue(LyricDocumentSemantics.areSemanticallyEqual(loaded.document, reread.document))
        assertNull(reread.document.lines[0].primary)
        assertEquals("(ah & oh)", reread.document.lines[0].backgrounds.single().fullText())
        assertEquals(2, reread.document.lines[1].backgrounds.size)
        assertEquals("(一)", reread.document.lines[1].backgrounds[0].translations.single().fullText())
        assertEquals("(二)", reread.document.lines[1].backgrounds[1].translations.single().fullText())
    }

    @Test
    fun lrcAndElrcWritersReportActualDocumentLosses() {
        val loaded = TtmlReader.read(TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE)!!
        val lrcMsResult = DocumentFormatWriters.write(loaded.document, ExportFormat.LRC)
        assertTrue(lrcMsResult.text.contains("運命なら"))
        assertTrue(lrcMsResult.text.contains("终归是消散的命运的话"))
        assertTrue(lrcMsResult.losses.any { it.detail == ExportLossDetail.WORD_TIMING })
        assertTrue(lrcMsResult.losses.any { it.detail == ExportLossDetail.RUBY })
        assertTrue(lrcMsResult.losses.any { it.detail == ExportLossDetail.TRANSLITERATION })

        val lrcCentiResult = DocumentFormatWriters.write(
            loaded.document,
            ExportFormat.LRC,
            timestampPrecision = com.ella.music.data.lyrics.export.LrcTimestampPrecision.CENTISECONDS
        )
        assertTrue(lrcCentiResult.text.contains("[00:03.54]v1: 運命なら"))
        assertTrue(lrcCentiResult.text.contains("[00:03.54]终归是消散的命运的话"))
        assertTrue(lrcCentiResult.losses.any { it.detail == ExportLossDetail.CENTISECOND_ROUNDING })

        val elrcResult = DocumentFormatWriters.write(loaded.document, ExportFormat.ELRC)
        assertTrue(elrcResult.text.contains("v1: "))
        assertTrue(elrcResult.text.contains("<00:05.063>運命"))
        assertFalse(elrcResult.losses.any { it.category == ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED })
        assertTrue(elrcResult.losses.any { it.detail == ExportLossDetail.RUBY })
    }
}
