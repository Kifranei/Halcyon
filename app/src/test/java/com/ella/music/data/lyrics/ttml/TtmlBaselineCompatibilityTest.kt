package com.ella.music.data.lyrics.ttml
import com.ella.music.data.lyrics.loadAndProjectTtml
import com.ella.music.data.lyrics.loadAndProjectLyrics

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
        assertEquals("", line.text)
        assertEquals("ah", line.backgroundText)
        assertEquals(1_000L, line.timeMs)
        assertEquals(4_000L, line.endMs)
    }

    @Test
    fun playbackProjectionKeepsSinglePronunciationSlotForIssue850Sample() {
        val parsed = loadAndProjectTtml(ISSUE_850_SAMPLE)
        assertNotNull(parsed)
        val line = parsed!!.lyrics.single()
        assertTrue(line.text.replace(" ", "") == "運命なら")
        assertEquals("终归是消散的命运的话", line.translation)
        assertTrue(line.pronunciationWords.isNotEmpty())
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
