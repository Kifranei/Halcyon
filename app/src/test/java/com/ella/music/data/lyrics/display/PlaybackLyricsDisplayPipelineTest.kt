package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryVocalEndMs
import com.ella.music.viewmodel.activeVocalsAt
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

    @Test
    fun elrcMultiBackgroundWithNegativeOffsetPreservesAllBackgroundsAndEndTimes() {
        val elrc = """
            [offset:-250]
            [bg:<00:01.000>(开场独立背景，无主唱)<00:03.500>]
            [00:05.000]<00:05.000>Hello <00:05.450><00:06.100>world<00:06.875>
            [bg:<00:05.200>(第一条伴唱)<00:06.000>]
            [bg:<00:06.200>(第二条伴唱，触发多背景只读)<00:07.100>]
            [00:05.000]你好世界（带显式词间停顿与双背景）
        """.trimIndent()

        val loaded = LyricDocumentLoader.load(elrc, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        val lines = prepared.lines

        // Opening independent bg + primary + 2 split independent bgs = 4 display lines
        assertEquals(4, lines.size)

        val openingBg = lines[0]
        assertEquals("", openingBg.text)
        assertEquals("(开场独立背景，无主唱)", openingBg.backgroundText)
        assertEquals(1_250L, openingBg.backgroundStartMs)
        assertEquals(3_750L, openingBg.backgroundEndMs)

        val primary = lines[1]
        assertEquals("Hello world", primary.text)
        assertEquals("你好世界（带显式词间停顿与双背景）", primary.translation)
        assertEquals(5_250L, primary.timeMs)
        assertEquals(null, primary.backgroundText)

        val bg1 = lines[2]
        assertEquals("", bg1.text)
        assertEquals("(第一条伴唱)", bg1.backgroundText)
        assertEquals(5_450L, bg1.backgroundStartMs)
        assertEquals(6_250L, bg1.backgroundEndMs)

        val bg2 = lines[3]
        assertEquals("", bg2.text)
        assertEquals("(第二条伴唱，触发多背景只读)", bg2.backgroundText)
        assertEquals(6_450L, bg2.backgroundStartMs)
        assertEquals(7_350L, bg2.backgroundEndMs)

        // Independent bg1 starting at 5450ms must not truncate primary's 7125ms end time
        assertEquals(7_125L, primary.primaryVocalEndMs(nextLine = bg1))

        // At 6800ms: primary and bg2 are active, bg1 has already ended at 6250ms
        val activeAt6800 = activeVocalsAt(6_800L, lines)
        assertEquals(true, activeAt6800[1]?.primaryActive)
        assertEquals(null, activeAt6800[2])
        assertEquals(true, activeAt6800[3]?.backgroundActive)
    }
}
