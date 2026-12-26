package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlReaderTest {

    @Test
    fun readsIssue850SampleWithRubyTransliterationAndTranslationIntact() {
        val loaded = TtmlReader.read(TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE)
        assertNotNull(loaded)
        val doc = loaded!!.document
        assertEquals("ja", doc.language)
        assertTrue(doc.xmlSpacePreserve)
        assertEquals(0L, doc.fileOffsetMs)
        assertTrue(loaded.findings.isEmpty())

        val line = doc.lines.single()
        assertEquals("line-2", line.sourceKey)
        assertEquals(3_543L, line.startMs)
        assertEquals(8_843L, line.endMs)

        val primary = line.primary!!
        assertEquals(listOf("v1"), primary.agentIds)
        assertEquals(listOf("運命", "な", "ら"), primary.units.map { it.text })
        assertEquals("運命なら", primary.fullText())

        val rubies = primary.units[0].rubies
        assertEquals(listOf("さ", "だ", "め"), rubies.map { it.text })
        assertEquals(listOf(5_063L, 5_503L, 5_903L), rubies.map { it.startMs })
        assertEquals(listOf(5_503L, 5_903L, 6_243L), rubies.map { it.endMs })

        assertEquals(1, primary.transliterations.size)
        val translit = primary.transliterations.single()
        assertEquals("ja-Latn", translit.language)
        assertEquals(CompanionOrigin.HEADER, translit.origin)
        assertEquals(listOf("sa ", "da ", "me ", "na ", "ra"), translit.parts.map { it.text })

        assertEquals(1, primary.translations.size)
        val translation = primary.translations.single()
        assertEquals("zh-Hans", translation.language)
        assertEquals("终归是消散的命运的话", translation.fullText())
    }

    @Test
    fun readsIssue850VariantsWithoutTransliterationAndWithoutRubyTiming() {
        val noTranslitXml = TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE.replace(
            Regex("""<transliterations>[\s\S]*?</transliterations>"""),
            ""
        )
        val full = TtmlReader.read(TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE)!!.document
        val noTranslit = TtmlReader.read(noTranslitXml)!!.document
        assertEquals(full.lines.single().primary!!.units, noTranslit.lines.single().primary!!.units)
        assertTrue(noTranslit.lines.single().primary!!.transliterations.isEmpty())

        val untimedRubyXml = com.ella.music.data.lyrics.export.LyricExportRoundTripVerifier.mutateXml(
            TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE
        ) { xml ->
            com.ella.music.data.lyrics.export.LyricExportRoundTripVerifier.elements(xml, "span")
                .filter { it.getAttributeNS("http://www.w3.org/ns/ttml#styling", "ruby") == "text" }
                .forEach { it.removeAttribute("begin"); it.removeAttribute("end") }
        }
        val untimedRuby = TtmlReader.read(untimedRubyXml)!!.document
        val rubies = untimedRuby.lines.single().primary!!.units[0].rubies
        assertEquals(listOf("さ", "だ", "め"), rubies.map { it.text })
        assertTrue(rubies.all { it.startMs == null && it.endMs == null })
    }

    @Test
    fun readsMultiBackgroundWithTwoLevelHeaderAssociationWithoutCrossTalk() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head>
                <metadata>
                  <ttm:agent type="person" xml:id="v1"/>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="p1">主唱翻译</text>
                        <text for="p1"><span ttm:role="x-bg" for="bg-a">(背景一翻译)</span></text>
                        <text for="p1"><span ttm:role="x-bg" for="bg-b">(背景二翻译)</span></text>
                      </translation>
                    </translations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p itunes:key="p1" begin="00:10.000" end="00:15.000" ttm:agent="v1">
                    <span begin="00:10.000" end="00:15.000">Main</span>
                    <span ttm:role="x-bg" xml:id="bg-a" begin="00:09.000" end="00:12.000"><span begin="00:09.000" end="00:12.000">(bg1)</span></span>
                    <span ttm:role="x-bg" xml:id="bg-b" begin="00:13.000" end="00:16.000"><span begin="00:13.000" end="00:16.000">(bg2)</span></span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val loaded = TtmlReader.read(xml)!!
        assertTrue(loaded.findings.isEmpty())
        val line = loaded.document.lines.single()
        assertEquals("主唱翻译", line.primary!!.translations.single().fullText())
        assertEquals(2, line.backgrounds.size)
        assertEquals("bg-a", line.backgrounds[0].sourceXmlId)
        assertEquals("(背景一翻译)", line.backgrounds[0].translations.single().fullText())
        assertEquals(9_000L, line.backgrounds[0].startMs)
        assertEquals("bg-b", line.backgrounds[1].sourceXmlId)
        assertEquals("(背景二翻译)", line.backgrounds[1].translations.single().fullText())
        assertEquals(13_000L, line.backgrounds[1].startMs)
    }

    @Test
    fun readsIndependentBackgroundOnlyParagraphAndFlagsDuplicateKeyOrAmbiguousBg() {
        val bgOnly = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <body><div>
                <p itunes:key="bg-only" begin="1s" end="4s"><span ttm:role="x-bg">(ah)</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedBg = TtmlReader.read(bgOnly)!!
        val line = loadedBg.document.lines.single()
        assertNull(line.primary)
        assertEquals(1, line.backgrounds.size)
        assertEquals("(ah)", line.backgrounds.single().fullText())
        assertEquals(1_000L, line.startMs)
        assertEquals(4_000L, line.endMs)

        val ambiguousBg = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                <translations><translation xml:lang="zh-Hans">
                  <text for="p1"><span ttm:role="x-bg">(which bg?)</span></text>
                </translation></translations>
              </iTunesMetadata></metadata></head>
              <body><div>
                <p itunes:key="p1" begin="1s" end="5s">Main
                  <span ttm:role="x-bg" begin="1s" end="2s">(a)</span>
                  <span ttm:role="x-bg" begin="3s" end="4s">(b)</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedAmbig = TtmlReader.read(ambiguousBg)!!
        assertTrue(loadedAmbig.findings.any { it.code == ReadFindingCode.AMBIGUOUS_BACKGROUND_REFERENCE && it.blocksInPlaceOverwrite })
    }

    @Test
    fun outerTimedSpanPreservesInnerRubyAndRecordsFindingForMultiRubyWrapper() {
        val singleRubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
              <body><div>
                <p begin="00:01.000" end="00:03.000">
                  <span begin="00:01.000" end="00:02.000"><span tts:ruby="container"><span tts:ruby="base">運命</span><span tts:ruby="text">さだめ</span></span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(singleRubyXml)!!
        val unit = loaded.document.lines.single().primary!!.units.single()
        assertEquals("運命", unit.text)
        assertEquals(1000L, unit.startMs)
        assertEquals(2000L, unit.endMs)
        assertEquals(listOf("さだめ"), unit.rubies.map { it.text })

        val multiRubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
              <body><div>
                <p begin="00:01.000" end="00:03.000">
                  <span begin="00:01.000" end="00:03.000"><span tts:ruby="container"><span tts:ruby="base">運</span><span tts:ruby="text">うん</span></span><span tts:ruby="container"><span tts:ruby="base">命</span><span tts:ruby="text">めい</span></span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val multiLoaded = TtmlReader.read(multiRubyXml)!!
        val units = multiLoaded.document.lines.single().primary!!.units
        assertEquals(2, units.size)
        assertEquals("うん", units[0].rubies.single().text)
        assertEquals("めい", units[1].rubies.single().text)
        assertTrue(multiLoaded.findings.any { it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite })
    }

    @Test
    fun directAndNestedParagraphsKeepDocumentOrder() {
        val mixedBodyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <p begin="00:01.000" end="00:02.000">Direct P</p>
                <div><p begin="00:02.000" end="00:03.000">Div P</p></div>
              </body>
            </tt>
        """.trimIndent()
        val mixedDoc = TtmlReader.read(mixedBodyXml)!!.document
        assertEquals(listOf("Direct P", "Div P"), mixedDoc.lines.map { it.primary!!.fullText() })
    }

    @Test
    fun endOnlySpanTimingSurvivesRoundTrip() {
        val endOnlyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:01.000" end="00:03.000"><span end="00:02.000">A</span>B</p>
              </div></body>
            </tt>
        """.trimIndent()
        val endOnlyDoc = TtmlReader.read(endOnlyXml)!!.document
        assertEquals(2000L, endOnlyDoc.lines.single().primary!!.units.first().endMs)
        val rewrittenEndOnly = TtmlWriter.write(endOnlyDoc)
        val xml = com.ella.music.data.lyrics.export.LyricExportRoundTripVerifier.xml(rewrittenEndOnly)
        val span = com.ella.music.data.lyrics.export.LyricExportRoundTripVerifier.elements(xml, "span").single { it.textContent == "A" }
        assertEquals("00:02.000", span.getAttribute("end"))
        assertFalse(span.hasAttribute("begin"))
    }

    @Test
    fun outerBeginAndInnerEndMergeOnSingleUnitAndFlagMultiUnitConstraint() {
        val plainXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1s" end="5s"><span begin="2s" end="3s"><span end="2.5s">One</span></span>Two</p>
              </div></body>
            </tt>
        """.trimIndent()
        val plainLoaded = TtmlReader.read(plainXml)!!
        val firstUnit = plainLoaded.document.lines.single().primary!!.units.first()
        assertEquals("One", firstUnit.text)
        assertEquals(2000L, firstUnit.startMs)
        assertEquals(2500L, firstUnit.endMs)
        assertTrue(TtmlWriter.write(plainLoaded.document).contains("<span begin=\"00:02.000\" end=\"00:02.500\">One</span>Two"))

        val rubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
              <body><div>
                <p begin="1s" end="5s"><span begin="2s"><span tts:ruby="container" end="2.5s"><span tts:ruby="base">運命</span><span tts:ruby="text">さだめ</span></span></span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val rubyLoaded = TtmlReader.read(rubyXml)!!
        val rubyUnit = rubyLoaded.document.lines.single().primary!!.units.single()
        assertEquals(2000L, rubyUnit.startMs)
        assertEquals(2500L, rubyUnit.endMs)
        assertEquals(listOf("さだめ"), rubyUnit.rubies.map { it.text })

        val multiMixedXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1s" end="5s"><span begin="2s" end="4s"><span end="2.5s">One</span>Two</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val multiLoaded = TtmlReader.read(multiMixedXml)!!
        assertTrue(multiLoaded.findings.any { it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite })
    }

    @Test
    fun backgroundEndpointResolutionFollowsPureVsMixedParagraphRules() {
        fun readBg(lead: String, bgInner: String) = TtmlReader.read(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="4s">$lead<span ttm:role="x-bg">$bgInner</span></p>
                <p begin="7s">Next</p>
              </div></body>
            </tt>
            """.trimIndent()
        )!!.document.lines.first().backgrounds.single()

        // Pure background, untimed text -> inherits paragraph 1s..4s
        val pureUntimed = readBg("", "(ah)")
        assertEquals(1_000L, pureUntimed.startMs)
        assertEquals(4_000L, pureUntimed.endMs)

        // Pure background, timed words 2s..3s -> keeps paragraph 1s..4s while preserving word times
        val pureTimed = readBg("", "<span begin=\"2s\" end=\"3s\">ah</span>")
        assertEquals(1_000L, pureTimed.startMs)
        assertEquals(4_000L, pureTimed.endMs)
        assertEquals(2_000L, pureTimed.units.single().startMs)
        assertEquals(3_000L, pureTimed.units.single().endMs)

        // Mixed paragraph, untimed background -> keeps null/null
        val mixedUntimed = readBg("Lead", "(ah)")
        assertNull(mixedUntimed.startMs)
        assertNull(mixedUntimed.endMs)

        // Mixed paragraph, timed background words 2s..3s -> uses word times 2s..3s (does not inherit <p>)
        val mixedTimed = readBg("Lead", "<span begin=\"2s\" end=\"3s\">ah</span>")
        assertEquals(2_000L, mixedTimed.startMs)
        assertEquals(3_000L, mixedTimed.endMs)

        // Pure background with explicit begin on x-bg keeps own begin and inherits missing end
        val purePartial = TtmlReader.read(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="4s"><span ttm:role="x-bg" begin="1.5s"><span begin="2s" end="3s">ah</span></span></p>
              </div></body>
            </tt>
            """.trimIndent()
        )!!.document.lines.single().backgrounds.single()
        assertEquals(1_500L, purePartial.startMs)
        assertEquals(4_000L, purePartial.endMs)
    }
}
