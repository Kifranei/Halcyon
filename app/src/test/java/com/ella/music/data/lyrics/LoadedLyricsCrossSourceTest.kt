package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.metadata.TtmlContentValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadedLyricsCrossSourceTest {

    private val issue850Ttml = """
        <tt xmlns="http://www.w3.org/ns/ttml"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
            xmlns:tts="http://www.w3.org/ns/ttml#styling"
            xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            xmlns:amll="http://www.example.com/ns/amll"
            itunes:timing="Word" xml:lang="ja">
          <head>
            <metadata>
              <ttm:agent type="person" xml:id="v1"/>
              <amll:meta key="offset" value="200"/>
              <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                <translations>
                  <translation type="subtitle" xml:lang="zh-Hans">
                    <text for="L1">在夏日夜空绽放的花火</text>
                    <text for="L1"><span ttm:role="x-bg" for="bg-1">（第一和声译文）</span></text>
                    <text for="L1"><span ttm:role="x-bg" for="bg-2">（第二和声译文）</span></text>
                  </translation>
                </translations>
                <transliterations>
                  <transliteration xml:lang="ja-Latn">
                    <text for="L1">
                      <span begin="00:01.000" end="00:01.400">natsu</span>
                      <span begin="00:01.400" end="00:01.800">no</span>
                      <span begin="00:01.800" end="00:02.200">yozora</span>
                      <span begin="00:02.200" end="00:02.600">ni</span>
                      <span begin="00:02.600" end="00:03.200">hanabi</span>
                    </text>
                  </transliteration>
                </transliterations>
              </iTunesMetadata>
            </metadata>
          </head>
          <body>
            <div>
              <p begin="00:01.000" end="00:04.500" ttm:agent="v1" itunes:key="L1">
                <span begin="00:01.000" end="00:01.400" tts:ruby="container"><span tts:ruby="base">夏</span><span tts:ruby="text">なつ</span></span><span begin="00:01.400" end="00:01.800">の</span><span begin="00:01.800" end="00:02.200" tts:ruby="container"><span tts:ruby="base">夜空</span><span tts:ruby="text">よぞら</span></span><span begin="00:02.200" end="00:02.600">に</span><span begin="00:02.600" end="00:03.200" tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                <span ttm:role="x-bg" xml:id="bg-1" begin="00:03.300" end="00:03.800"><span begin="00:03.300" end="00:03.800">(la la)</span></span>
                <span ttm:role="x-bg" xml:id="bg-2" begin="00:03.900" end="00:04.400"><span begin="00:03.900" end="00:04.400">(ah ah)</span></span>
              </p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    @Test
    fun sameTtmlFromFourSourcesYieldsIdenticalDocumentAndDistinctProvenance() {
        val digest = LyricDocumentLoader.sha256Hex(issue850Ttml)
        val sources = listOf(
            LyricSource.ExternalFile("/music/hanabi.ttml", "hanabi.ttml", contentDigest = digest),
            LyricSource.EmbeddedTag("/music/hanabi.flac", "TTMLLYRICS", 0, isDedicatedTtmlKey = true, contentDigest = digest),
            LyricSource.EmbeddedTag("/music/hanabi.flac", "LYRICS", 0, isDedicatedTtmlKey = false, contentDigest = digest),
            LyricSource.EmbeddedStpp("/music/hanabi.m4a", contentDigest = digest)
        )

        val loadedList = sources.map { source ->
            val loaded = LyricDocumentLoader.load(issue850Ttml, source)
            assertNotNull("Expected valid LoadedLyrics for $source", loaded)
            loaded!!
        }

        // Distinct provenance & read-only flags
        assertEquals(4, loadedList.map { it.source }.distinct().size)
        assertFalse(loadedList[0].source.isReadOnly)
        assertFalse(loadedList[1].source.isReadOnly)
        assertFalse(loadedList[2].source.isReadOnly)
        assertTrue(loadedList[3].source.isReadOnly)

        // Semantically identical documents across all 4 sources
        val reference = loadedList.first().document
        loadedList.drop(1).forEach { other ->
            assertTrue(LyricDocumentSemantics.areSemanticallyEqual(reference, other.document))
        }

        // Unified projection applies offset (-200ms) and splits multi-background vocals WITHOUT mutating the document
        val xmlBeforeProjection = TtmlWriter.write(reference)
        val projectedResult = projectDocumentForTest(reference)
        assertNotNull(projectedResult)
        val projectedLines = projectedResult!!.lyrics
        assertEquals(3, projectedLines.size)
        val primaryLine = projectedLines.first { it.text.isNotBlank() }
        val firstBgLine = projectedLines.first { it.backgroundText == "la la" }
        assertEquals(800L, primaryLine.timeMs) // 1000ms - 200ms offset
        assertEquals("在夏日夜空绽放的花火", primaryLine.translation)
        assertEquals("（第一和声译文）", firstBgLine.backgroundTranslation)
        assertTrue(primaryLine.isTtml)

        // Document remains completely unmutated on file timeline with both backgrounds preserved
        assertEquals(1000L, reference.lines.single().startMs)
        assertEquals(2, reference.lines.single().backgrounds.size)
        assertEquals(xmlBeforeProjection, TtmlWriter.write(reference))
        val reread = TtmlReader.read(xmlBeforeProjection)!!.document
        assertTrue(LyricDocumentSemantics.areSemanticallyEqual(reference, reread))
    }

    @Test
    fun validatorAndLoaderAcceptStandaloneBgTtmlAndRejectMalformedXml() {
        val standaloneBgTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:02.000" end="00:03.000"><span ttm:role="x-bg">(ooh)</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        assertTrue(TtmlContentValidator.isValidTtmlLyrics(standaloneBgTtml))
        val parsed = loadAndProjectTtml(standaloneBgTtml)
        assertNotNull(parsed)
        assertEquals("ooh", parsed!!.lyrics.single().backgroundText)

        val brokenXml = "<tt><body><div><p begin=\"00:01.000\">unclosed"
        assertFalse(TtmlContentValidator.isValidTtmlLyrics(brokenXml))
        assertNull(LyricDocumentLoader.load(brokenXml, LyricSource.InMemory))
        assertNull(LyricDocumentLoader.loadPlainTextFallback(brokenXml, LyricSource.InMemory))
        assertNotEquals(true, loadAndProjectTtml(brokenXml)?.lyrics?.isNotEmpty())
    }
}
