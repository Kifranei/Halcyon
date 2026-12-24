package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.primaryVocalEndMs
import com.ella.music.ui.player.PreparedPronunciation
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.prepareVocalForRender
import com.ella.music.viewmodel.activeVocalsAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        val rubyWord = line.parts.first { it.text == "歌" }
        assertEquals("うた", rubyWord.ruby.joinToString("") { it.text })

        // When inline transliteration is enabled and word-level binding is reliable, allow dual-layer
        // display alongside explicit Ruby; when inline is disabled, keep transliteration as a separate row.
        val inlinePrepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(inlinePrepared.pronunciation is PreparedPronunciation.Inline)
        val rubySeg = inlinePrepared.segments.first { it.text == "歌" }
        assertEquals(listOf("うた"), rubySeg.rubyRuns.map { it.text })
        assertEquals(listOf("uta"), rubySeg.inlinePronRuns.map { it.text })

        val separatePrepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = false)
        )
        assertTrue(separatePrepared.pronunciation is PreparedPronunciation.SeparateRow)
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
        assertEquals("はなび", prepared.lines.single().parts.single().ruby.joinToString("") { it.text })
    }

    @Test
    fun singleBackgroundBeforePrimaryEmitsTwoGroupedLinesSortedByStartTime() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <body>
                <div>
                  <p begin="00:02.000" end="00:04.000" itunes:key="L1">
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
        assertEquals(2, prepared.lines.size)
        val bg = prepared.lines[0]
        val primary = prepared.lines[1]
        assertEquals(VocalRole.BACKGROUND, bg.role)
        assertEquals("Ooh", bg.text)
        assertEquals(1_000L, bg.timeMs)
        assertEquals(VocalRole.PRIMARY, primary.role)
        assertEquals("Main line", primary.text)
        assertEquals(2_000L, primary.timeMs)
        assertEquals(bg.groupId, primary.groupId)
        assertEquals(GroupBackgroundMode.EXPANDABLE_SINGLE, prepared.groups.single().backgroundMode)
    }

    @Test
    fun singleBackgroundAtSameOrAfterPrimaryRendersAfterPrimaryInSameGroup() {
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
        assertEquals(2, prepared.lines.size)
        val primary = prepared.lines[0]
        val bg = prepared.lines[1]
        assertEquals(VocalRole.PRIMARY, primary.role)
        assertEquals("Main line", primary.text)
        assertEquals(VocalRole.BACKGROUND, bg.role)
        assertEquals("Echo", bg.text)
        assertEquals(primary.groupId, bg.groupId)
        assertEquals(GroupBackgroundMode.EXPANDABLE_SINGLE, prepared.groups.single().backgroundMode)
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
                  <p begin="00:02.000" end="00:04.000" itunes:key="L1">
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

        assertEquals(VocalRole.BACKGROUND, prepared.lines[0].role)
        assertEquals("Before", prepared.lines[0].text)
        assertEquals(1_000L, prepared.lines[0].timeMs)

        assertEquals(VocalRole.PRIMARY, prepared.lines[1].role)
        assertEquals("Primary", prepared.lines[1].text)
        assertEquals(2_000L, prepared.lines[1].timeMs)

        assertEquals(VocalRole.BACKGROUND, prepared.lines[2].role)
        assertEquals("After", prepared.lines[2].text)
        assertEquals(4_500L, prepared.lines[2].timeMs)
        assertEquals(GroupBackgroundMode.INDEPENDENT_MULTI, prepared.groups.single().backgroundMode)
    }

    @Test
    fun primaryKeepsParagraphBeginWhenFirstWordStartsLater() {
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
        val primary = prepared.lines.single { it.role == VocalRole.PRIMARY }
        val bg = prepared.lines.single { it.role == VocalRole.BACKGROUND }
        assertEquals(1_000L, primary.timeMs)
        assertEquals(1_000L, bg.timeMs)
        assertEquals(2_000L, primary.parts.first().startMs)
        assertEquals(4_000L, primary.endMs)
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
        assertEquals(VocalRole.BACKGROUND, openingBg.role)
        assertEquals("(开场独立背景，无主唱)", openingBg.text)
        assertEquals(1_250L, openingBg.timeMs)
        assertEquals(3_750L, openingBg.endMs)

        val primary = lines[1]
        assertEquals(VocalRole.PRIMARY, primary.role)
        assertEquals("Hello world", primary.text)
        assertEquals("你好世界（带显式词间停顿与双背景）", primary.translation)
        assertEquals(5_250L, primary.timeMs)

        val bg1 = lines[2]
        assertEquals(VocalRole.BACKGROUND, bg1.role)
        assertEquals("(第一条伴唱)", bg1.text)
        assertEquals(5_450L, bg1.timeMs)
        assertEquals(6_250L, bg1.endMs)

        val bg2 = lines[3]
        assertEquals(VocalRole.BACKGROUND, bg2.role)
        assertEquals("(第二条伴唱，触发多背景只读)", bg2.text)
        assertEquals(6_450L, bg2.timeMs)
        assertEquals(7_350L, bg2.endMs)

        // Independent bg1 starting at 5450ms must not truncate primary's 7125ms end time
        assertEquals(7_125L, primary.primaryVocalEndMs(nextLine = bg1))

        // At 6800ms: primary and bg2 are active, bg1 has already ended at 6250ms
        val activeAt6800 = activeVocalsAt(6_800L, lines)
        assertEquals(true, activeAt6800[1]?.primaryActive)
        assertEquals(null, activeAt6800[2])
        assertEquals(true, activeAt6800[3]?.backgroundActive)
    }

    @Test
    fun ttmlBackgroundMatrixPreservesPureBoundsAndNullMixedSourceStart() {
        fun prepare(lead: String, bgInner: String) = preparePlaybackLyrics(
            loadTtml(
                """
                <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                  <body><div>
                    <p begin="1s" end="4s">$lead<span ttm:role="x-bg">$bgInner</span></p>
                    <p begin="7s">Next</p>
                  </div></body>
                </tt>
                """.trimIndent()
            ),
            song = com.ella.music.data.model.Song(
                id = 10L,
                title = "Matrix",
                artist = "Artist",
                album = "Album",
                duration = 250_000L,
                path = "/music/matrix.flac",
                fileName = "matrix.flac",
                albumId = 1L
            )
        )

        // 1. Pure bg, untimed text
        val p1 = prepare("", "(ah)")
        val bg1 = p1.lines.first()
        assertEquals(1_000L, bg1.sourceStartMs)
        assertEquals(4_000L, bg1.sourceEndMs)
        assertEquals(1_000L, bg1.timeMs)
        assertEquals(4_000L, bg1.endMs)
        assertEquals(setOf(0), p1.timeline.frameAt(1_500L).singing)

        // 2. Pure bg, timed words 2s..3s -> vocal spans 1s..4s, word stays 2s..3s
        val p2 = prepare("", "<span begin=\"2s\" end=\"3s\">ah</span>")
        val bg2 = p2.lines.first()
        assertEquals(1_000L, bg2.sourceStartMs)
        assertEquals(4_000L, bg2.sourceEndMs)
        assertEquals(1_000L, bg2.timeMs)
        assertEquals(4_000L, bg2.endMs)
        assertEquals(2_000L, bg2.parts.single().sourceStartMs)
        assertEquals(3_000L, bg2.parts.single().sourceEndMs)
        assertEquals(setOf(0), p2.timeline.frameAt(1_500L).singing)

        // 3. Mixed paragraph, untimed background -> sourceStart/End are null, playback estimates 1s..4s
        val p3 = prepare("Lead", "(ah)")
        val bg3 = p3.lines.single { it.role == VocalRole.BACKGROUND }
        assertEquals(null, bg3.sourceStartMs)
        assertEquals(null, bg3.sourceEndMs)
        assertEquals(1_000L, bg3.timeMs)
        assertEquals(4_000L, bg3.endMs)
        assertTrue(bg3.inferredEnd)
        assertEquals(setOf(0, 1), p3.timeline.frameAt(1_500L).singing)

        // 4. Mixed paragraph, timed background words 2s..3s -> keeps 2s..3s
        val p4 = prepare("Lead", "<span begin=\"2s\" end=\"3s\">ah</span>")
        val bg4 = p4.lines.single { it.role == VocalRole.BACKGROUND }
        assertEquals(2_000L, bg4.sourceStartMs)
        assertEquals(3_000L, bg4.sourceEndMs)
        assertEquals(2_000L, bg4.timeMs)
        assertEquals(3_000L, bg4.endMs)
        assertEquals(setOf(0), p4.timeline.frameAt(1_500L).singing)
        assertEquals(setOf(0, 1), p4.timeline.frameAt(2_500L).singing)
    }

    @Test
    fun mixedParagraphWithUntimedLeadStillKeepsTimedBackgroundVocals() {
        val song = com.ella.music.data.model.Song(
            id = 11L,
            title = "UntimedLead",
            artist = "Artist",
            album = "Album",
            duration = 250_000L,
            path = "/music/untimed-lead.flac",
            fileName = "untimed-lead.flac",
            albumId = 1L
        )
        fun prepare(bgTag: String) = preparePlaybackLyrics(
            loaded = loadTtml(
                """
                <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                  <body><div>
                    <p>Lead$bgTag</p>
                    <p begin="7s">Next</p>
                  </div></body>
                </tt>
                """.trimIndent()
            ),
            song = song
        )

        // Case 1: x-bg carries its own begin/end 2s..3s
        val p1 = prepare("""<span ttm:role="x-bg" begin="2s" end="3s">ah</span>""")
        assertEquals(listOf("ah", "Next"), p1.lines.map { it.text })
        val bg1 = p1.lines[0]
        assertEquals(VocalRole.BACKGROUND, bg1.role)
        assertEquals(2_000L, bg1.sourceStartMs)
        assertEquals(3_000L, bg1.sourceEndMs)
        assertEquals(2_000L, bg1.timeMs)
        assertEquals(3_000L, bg1.endMs)
        assertEquals(setOf(0), p1.timeline.frameAt(2_500L).singing)
        assertTrue(p1.timeline.frameAt(3_000L).singing.isEmpty())

        // Case 2: only child word inside x-bg carries begin/end 2s..3s
        val p2 = prepare("""<span ttm:role="x-bg"><span begin="2s" end="3s">ah</span></span>""")
        assertEquals(listOf("ah", "Next"), p2.lines.map { it.text })
        val bg2 = p2.lines[0]
        assertEquals(VocalRole.BACKGROUND, bg2.role)
        assertEquals(2_000L, bg2.sourceStartMs)
        assertEquals(2_000L, bg2.timeMs)
        assertEquals(3_000L, bg2.endMs)
        assertEquals(2_000L, bg2.parts.single().sourceStartMs)
        assertEquals(3_000L, bg2.parts.single().sourceEndMs)
        assertEquals(setOf(0), p2.timeline.frameAt(2_500L).singing)
        assertTrue(p2.timeline.frameAt(3_000L).singing.isEmpty())
    }
}
