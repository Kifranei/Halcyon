package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.earliestStartMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLyricsDisplayPipelineTest {

    private fun loadTtml(xml: String) =
        requireNotNull(LyricDocumentLoader.load(xml, LyricSource.InMemory)) {
            "Expected TTML to load cleanly"
        }

    @Test
    fun issue850MinimalCaseExtractsExplicitRubyAndKeepsTransliterationAndTranslationSeparate() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                itunes:timing="Word" xml:lang="ja">
              <head>
                <metadata>
                  <ttm:agent type="person" xml:id="v1"/>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="L1">只有这句歌词想让它响彻</text>
                      </translation>
                    </translations>
                    <transliterations>
                      <transliteration xml:lang="ja-Latn">
                        <text for="L1"><span begin="00:01.000" end="00:01.500">kono</span> <span begin="00:01.500" end="00:02.000">uta</span></text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p begin="00:01.000" end="00:03.000" ttm:agent="v1" itunes:key="L1">
                    <span begin="00:01.000" end="00:01.500">この</span>
                    <span begin="00:01.500" end="00:02.000" tts:ruby="container"><span tts:ruby="base">歌</span><span tts:ruby="text">うた</span></span>
                    <span begin="00:02.000" end="00:03.000">だけ</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val prepared = preparePlaybackLyrics(loadTtml(ttml))
        assertTrue(prepared.songHasRuby)
        assertTrue(prepared.songHasPronunciation)
        assertTrue(prepared.songHasTranslation)
        assertEquals(1, prepared.lines.size)

        val line = prepared.lines.single()
        assertEquals("この歌だけ", line.text)
        assertTrue(line.hasExplicitRuby)
        assertEquals("kono uta", line.pronunciation)
        assertEquals("只有这句歌词想让它响彻", line.translation)

        val rubyWord = line.words.first { it.text == "歌" }
        assertEquals("うた", rubyWord.ruby.joinToString("") { it.text })

        // When explicit ruby exists, transliteration MUST remain a separate row (never inline above words)
        assertEquals(
            PronunciationPlacement.SEPARATE_ROW,
            resolvePronunciationPlacement(line, showPronunciation = true)
        )
    }

    @Test
    fun rubyOnlyWithoutTransliterationStillMarksSongHasRuby() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                itunes:timing="Word" xml:lang="ja">
              <body>
                <div>
                  <p begin="00:01.000" end="00:02.500" itunes:key="L1">
                    <span begin="00:01.000" end="00:02.500" tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val prepared = preparePlaybackLyrics(loadTtml(ttml))
        assertTrue(prepared.songHasRuby)
        assertFalse(prepared.songHasPronunciation)
        assertFalse(prepared.songHasTranslation)
        assertEquals("花火", prepared.lines.single().text)
        assertEquals("はなび", prepared.lines.single().words.single().ruby.joinToString("") { it.text })
    }

    @Test
    fun singleBackgroundBeforePrimarySetsBackgroundBeforePrimaryFlag() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <body>
                <div>
                  <p begin="00:01.000" end="00:04.000" itunes:key="L1">
                    <span ttm:role="x-bg" begin="00:01.000" end="00:02.000">
                      <span begin="00:01.000" end="00:02.000">(Ooh)</span>
                    </span>
                    <span begin="00:02.000" end="00:04.000">Main line</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val prepared = preparePlaybackLyrics(loadTtml(ttml))
        assertEquals(1, prepared.lines.size)
        val line = prepared.lines.single()
        assertEquals("Main line", line.text)
        assertEquals(2_000L, line.timeMs)
        assertEquals(1_000L, line.earliestStartMs())
        assertTrue(line.backgroundBeforePrimary)
        assertEquals("Ooh", line.backgroundText)
        assertNotNull(line.backgroundVocal)
        assertEquals(1_000L, line.backgroundVocal?.startMs)
    }

    @Test
    fun singleBackgroundAtSameOrAfterPrimaryRendersBelowPrimary() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <body>
                <div>
                  <p begin="00:01.000" end="00:04.000" itunes:key="L1">
                    <span begin="00:01.000" end="00:03.000">Main line</span>
                    <span ttm:role="x-bg" begin="00:01.000" end="00:04.000">
                      <span begin="00:01.000" end="00:04.000">(Echo)</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val prepared = preparePlaybackLyrics(loadTtml(ttml))
        assertEquals(1, prepared.lines.size)
        val line = prepared.lines.single()
        assertFalse(line.backgroundBeforePrimary)
        assertEquals("Main line", line.text)
        assertEquals("Echo", line.backgroundText)
    }

    @Test
    fun multipleBackgroundsInSameParagraphAreAllSplitAndSortedStablyByStartTime() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <body>
                <div>
                  <p begin="00:01.000" end="00:06.000" itunes:key="L1">
                    <span ttm:role="x-bg" begin="00:01.000" end="00:02.000">
                      <span begin="00:01.000" end="00:02.000">(Before)</span>
                    </span>
                    <span begin="00:02.000" end="00:04.000">Primary</span>
                    <span ttm:role="x-bg" begin="00:04.500" end="00:06.000">
                      <span begin="00:04.500" end="00:06.000">(After)</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val prepared = preparePlaybackLyrics(loadTtml(ttml))
        assertEquals(3, prepared.lines.size)

        // First: early bg (independent background-only line)
        assertEquals("", prepared.lines[0].text)
        assertEquals("Before", prepared.lines[0].backgroundText)
        assertEquals(1_000L, prepared.lines[0].timeMs)

        // Second: primary line (no background attached)
        assertEquals("Primary", prepared.lines[1].text)
        assertNull(prepared.lines[1].backgroundText)
        assertNull(prepared.lines[1].backgroundVocal)
        assertEquals(2_000L, prepared.lines[1].timeMs)

        // Third: late bg (independent background-only line)
        assertEquals("", prepared.lines[2].text)
        assertEquals("After", prepared.lines[2].backgroundText)
        assertEquals(4_500L, prepared.lines[2].timeMs)
    }

    @Test
    fun preferredTranslationLanguageSelectsMatchingTrackAndDropsOthers() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Line" xml:lang="ja">
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="en">
                        <text for="L1">English line</text>
                      </translation>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="L1">中文翻译</text>
                      </translation>
                    </translations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p begin="00:01.000" end="00:03.000" itunes:key="L1">日本語</p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val defaultPrepared = preparePlaybackLyrics(loadTtml(ttml))
        assertEquals("English line", defaultPrepared.lines.single().translation)

        val zhPrepared = preparePlaybackLyrics(
            loaded = loadTtml(ttml),
            preferences = PlaybackDisplayPreferences(preferredTranslationLanguage = "zh-Hans")
        )
        assertEquals("中文翻译", zhPrepared.lines.single().translation)
    }
}
