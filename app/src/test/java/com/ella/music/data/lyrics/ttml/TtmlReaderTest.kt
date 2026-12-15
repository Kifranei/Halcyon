package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.ReadFindingCode
import org.junit.Assert.assertEquals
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

        val untimedRubyXml = TtmlBaselineCompatibilityTest.ISSUE_850_SAMPLE
            .replace("""<span tts:ruby="text" begin="00:05.063" end="00:05.503">さ</span>""", """<span tts:ruby="text">さ</span>""")
            .replace("""<span tts:ruby="text" begin="00:05.503" end="00:05.903">だ</span>""", """<span tts:ruby="text">だ</span>""")
            .replace("""<span tts:ruby="text" begin="00:05.903" end="00:06.243">め</span>""", """<span tts:ruby="text">め</span>""")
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
}
