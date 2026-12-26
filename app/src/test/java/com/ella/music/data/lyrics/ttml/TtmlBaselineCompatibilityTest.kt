package com.ella.music.data.lyrics.ttml
import com.ella.music.data.lyrics.loadAndProjectLyrics
import com.ella.music.data.lyrics.loadAndProjectTtml
import com.ella.music.data.metadata.TtmlContentValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlBaselineCompatibilityTest {

    @Test
    fun openTtmlDocumentAcceptsPrefixedRootAndBomAndRejectsMalformedOrDtd() {
        val prefixed = "\uFEFF<tt:tt xmlns:tt=\"http://www.w3.org/ns/ttml\"><tt:body><tt:div><tt:p begin=\"1s\" end=\"2s\">Hello</tt:p></tt:div></tt:body></tt:tt>"
        assertNotNull(openTtmlDocument(prefixed))
        assertTrue(TtmlContentValidator.isValidTtmlLyrics(prefixed))

        val truncated = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><p begin=\"1s\">Unclosed"
        assertNull(openTtmlDocument(truncated))
        assertFalse(TtmlContentValidator.isValidTtmlLyrics(truncated))

        val withDtd = "<!DOCTYPE tt><tt xmlns=\"http://www.w3.org/ns/ttml\"><body><p begin=\"1s\">Hello</p></body></tt>"
        assertNull(openTtmlDocument(withDtd))
        assertFalse(TtmlContentValidator.isValidTtmlLyrics(withDtd))
    }

    @Test
    fun independentBackgroundOnlyParagraphIsValidAndPlayable() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <body>
                <div>
                  <p itunes:key="bg-2" begin="1s" end="4s"><span ttm:role="x-bg">(ah)</span></p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        assertTrue(TtmlContentValidator.isValidTtmlLyrics(xml))
        val parsed = loadAndProjectTtml(xml)
        assertNotNull(parsed)
        val line = parsed!!.lyrics.single()
        assertTrue(line.isBackground)
        assertEquals("ah", line.text)
        assertEquals(1_000L, line.timeMs)
        assertEquals(4_000L, line.endMs)
        assertEquals(4_000L, line.sourceEndMs)

        // With explicit 250s song duration, pure background paragraph still ends at 4000ms.
        val withDuration = com.ella.music.data.lyrics.display.preparePlaybackLyrics(
            com.ella.music.data.lyrics.LyricDocumentLoader.load(xml, com.ella.music.data.lyrics.document.LyricSource.InMemory)!!,
            song = com.ella.music.data.model.Song(
                id = 1L,
                title = "Pure Bg",
                artist = "Artist",
                album = "Album",
                duration = 250_000L,
                path = "/music/bg.flac",
                fileName = "bg.flac",
                albumId = 1L
            )
        ).lines.single()
        assertEquals(4_000L, withDuration.endMs)
        assertEquals(4_000L, withDuration.sourceEndMs)

        // When followed by another lyric, pure background paragraph still ends at 4000ms.
        val withNextXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <body>
                <div>
                  <p itunes:key="bg-2" begin="1s" end="4s"><span ttm:role="x-bg">(ah)</span></p>
                  <p itunes:key="L2" begin="10s" end="14s">Next line</p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val withNext = com.ella.music.data.lyrics.display.preparePlaybackLyrics(
            com.ella.music.data.lyrics.LyricDocumentLoader.load(withNextXml, com.ella.music.data.lyrics.document.LyricSource.InMemory)!!,
            song = com.ella.music.data.model.Song(
                id = 2L,
                title = "Pure Bg Next",
                artist = "Artist",
                album = "Album",
                duration = 250_000L,
                path = "/music/bg2.flac",
                fileName = "bg2.flac",
                albumId = 1L
            )
        ).lines
        assertEquals(4_000L, withNext.first().endMs)
        assertEquals(4_000L, withNext.first().sourceEndMs)

        // Pure background with timed words (2s..3s) still preserves paragraph bounds 1s..4s.
        val pureTimedXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <body>
                <div>
                  <p itunes:key="bg-3" begin="1s" end="4s"><span ttm:role="x-bg"><span begin="2s" end="3s">ah</span></span></p>
                  <p itunes:key="L2" begin="7s">Next</p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val pureTimed = loadAndProjectTtml(pureTimedXml)!!.lyrics.first()
        assertEquals(1_000L, pureTimed.sourceStartMs)
        assertEquals(4_000L, pureTimed.sourceEndMs)
        assertEquals(1_000L, pureTimed.timeMs)
        assertEquals(4_000L, pureTimed.endMs)
        assertEquals(2_000L, pureTimed.parts.single().startMs)
        assertEquals(3_000L, pureTimed.parts.single().endMs)
    }

    @Test
    fun playbackProjectionKeepsSinglePronunciationSlotForIssue850Sample() {
        val parsed = loadAndProjectTtml(ISSUE_850_SAMPLE)
        assertNotNull(parsed)
        val line = parsed!!.lyrics.single()
        assertTrue(line.text.replace(" ", "") == "運命なら")
        assertEquals("终归是消散的命运的话", line.translation)
        assertTrue(line.pronunciationTrack?.parts.orEmpty().isNotEmpty())
    }

    @Test
    fun unplayableTtmlWithoutSingableLinesIsRejected() {
        val unplayable = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div><p>Untimed only</p></div></body>
            </tt>
        """.trimIndent()

        assertFalse(TtmlContentValidator.isValidTtmlLyrics(unplayable))
        assertNull(loadAndProjectTtml(unplayable))
        assertTrue(loadAndProjectLyrics(unplayable).lyrics.isEmpty())
    }

    companion object {
        val ISSUE_850_SAMPLE = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                xml:space="preserve" xml:lang="ja">
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <transliterations>
                      <transliteration xml:lang="ja-Latn">
                        <text for="line-2">
                          <span begin="00:05.063" end="00:05.503">sa </span><span begin="00:05.503" end="00:05.903">da </span><span begin="00:05.903" end="00:06.243">me </span><span begin="00:06.243" end="00:06.683">na </span><span begin="00:06.683" end="00:08.843">ra</span>
                        </text>
                      </transliteration>
                    </transliterations>
                    <translations>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="line-2">终归是消散的命运的话</text>
                      </translation>
                    </translations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p itunes:key="line-2" begin="00:03.543" end="00:08.843" ttm:agent="v1">
                    <span begin="00:05.063" end="00:06.243" tts:ruby="container">
                      <span tts:ruby="base">運命</span>
                      <span tts:ruby="textContainer">
                        <span tts:ruby="text" begin="00:05.063" end="00:05.503">さ</span>
                        <span tts:ruby="text" begin="00:05.503" end="00:05.903">だ</span>
                        <span tts:ruby="text" begin="00:05.903" end="00:06.243">め</span>
                      </span>
                    </span>
                    <span begin="00:06.243" end="00:06.683">な</span>
                    <span begin="00:06.683" end="00:08.843">ら</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
    }
}
