package com.ella.music.player

import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OPlusLyricPayloadTest {
    @Test
    fun systemPayloadOnlyContainsPlainOriginalLyric() {
        val song = song()
        val payload = OPlusLyricPayload.build(
            song = song,
            mode = SettingsManager.OPLUS_LYRIC_MODE_SYSTEM,
            lyrics = listOf(
                LyricLine(
                    timeMs = 1_000L,
                    text = "Hello world",
                    parts = listOf(
                        TimedTextPart(0, 5, "Hello", 1_000L, 1_500L, 1_000L, 1_500L),
                        TimedTextPart(6, 11, "world", 1_500L, 2_200L, 1_500L, 2_200L)
                    ),
                    translationTrack = SelectedCompanionTrack(text = "你好世界"),
                    endMs = 2_200L
                )
            )
        )

        val json = payload ?: error("payload is null")
        assertEquals("[00:01.00]Hello world", OPlusLyricPayload.stringField(json, "lyric"))
        assertEquals(null, OPlusLyricPayload.stringField(json, "rawLyric"))
        assertEquals(null, OPlusLyricPayload.stringField(json, "translationLyric"))
        assertTrue(OPlusLyricPayload.matchesSong(json, song))
    }

    @Test
    fun modulePayloadSplitsNativeLyricWordTimedRawLyricAndTranslation() {
        val song = song()
        val payload = OPlusLyricPayload.build(
            song = song,
            mode = SettingsManager.OPLUS_LYRIC_MODE_MODULE,
            lyrics = listOf(
                LyricLine(
                    timeMs = 1_000L,
                    text = "Hello world",
                    parts = listOf(
                        TimedTextPart(0, 5, "Hello", 1_000L, 1_500L, 1_000L, 1_500L),
                        TimedTextPart(6, 11, "world", 1_500L, 2_200L, 1_500L, 2_200L)
                    ),
                    translationTrack = SelectedCompanionTrack(text = "你好世界"),
                    endMs = 2_200L
                )
            )
        )

        val json = payload ?: error("payload is null")
        assertEquals("[00:01.000]Hello world", OPlusLyricPayload.stringField(json, "lyric"))
        assertEquals(
            "[00:01.000]<00:01.000>Hello <00:01.500>world<00:02.200>",
            OPlusLyricPayload.stringField(json, "rawLyric")
        )
        assertEquals("[00:01.000]你好世界", OPlusLyricPayload.stringField(json, "translationLyric"))
        assertTrue(OPlusLyricPayload.matchesSong(json, song))
    }

    @Test
    fun moduleRawLyricFallsBackToPlainTimedLineWhenWordsAreMissing() {
        val payload = OPlusLyricPayload.build(
            song = song(),
            mode = SettingsManager.OPLUS_LYRIC_MODE_MODULE,
            lyrics = listOf(LyricLine(timeMs = 2_345L, text = "Plain line"))
        )

        val json = payload ?: error("payload is null")
        assertEquals("[00:02.345]Plain line", OPlusLyricPayload.stringField(json, "lyric"))
        assertEquals("[00:02.345]Plain line", OPlusLyricPayload.stringField(json, "rawLyric"))
        assertEquals(null, OPlusLyricPayload.stringField(json, "translationLyric"))
    }

    @Test
    fun modulePayloadOmitsPreambleCreditsWithoutMovingFirstSungLine() {
        val song = song().copy(title = "dorothea", artist = "Taylor Swift")
        val payload = OPlusLyricPayload.build(
            song = song,
            mode = SettingsManager.OPLUS_LYRIC_MODE_MODULE,
            lyrics = listOf(
                LyricLine(
                    timeMs = 0L,
                    text = "dorothea - Taylor Swift (泰勒·斯威夫特)",
                    parts = listOf(TimedTextPart(0, 38, "dorothea - Taylor Swift (泰勒·斯威夫特)", 0L, 2_120L, 0L, 2_120L)),
                    translationTrack = SelectedCompanionTrack(text = "TME享有本翻译作品的著作权"),
                    endMs = 2_120L
                ),
                LyricLine(
                    timeMs = 2_120L,
                    text = "Lyrics by: Aaron Dessner/Taylor Swift",
                    parts = listOf(TimedTextPart(0, 36, "Lyrics by: Aaron Dessner/Taylor Swift", 2_120L, 4_250L, 2_120L, 4_250L)),
                    endMs = 4_250L
                ),
                LyricLine(
                    timeMs = 4_250L,
                    text = "Composed by: Aaron Dessner/Taylor Swift",
                    parts = listOf(TimedTextPart(0, 38, "Composed by: Aaron Dessner/Taylor Swift", 4_250L, 6_380L, 4_250L, 6_380L)),
                    endMs = 6_380L
                ),
                LyricLine(
                    timeMs = 6_380L,
                    text = "Produced by: Aaron Dessner",
                    parts = listOf(TimedTextPart(0, 26, "Produced by: Aaron Dessner", 6_380L, 8_500L, 6_380L, 8_500L)),
                    endMs = 8_500L
                ),
                LyricLine(
                    timeMs = 8_509L,
                    text = "Hey Dorothea do you ever stop and think about me",
                    parts = listOf(
                        TimedTextPart(0, 4, "Hey ", 8_509L, 8_756L, 8_509L, 8_756L),
                        TimedTextPart(4, 13, "Dorothea ", 8_756L, 9_790L, 8_756L, 9_790L),
                        TimedTextPart(13, 49, "do you ever stop and think about me", 9_790L, 13_335L, 9_790L, 13_335L)
                    ),
                    translationTrack = SelectedCompanionTrack(text = "嘿 多萝西娅 你是否停下过脚步 思念起我"),
                    endMs = 13_335L
                )
            )
        )

        val json = payload ?: error("payload is null")
        assertEquals(
            "[00:08.509]Hey Dorothea do you ever stop and think about me",
            OPlusLyricPayload.stringField(json, "lyric")
        )
        val rawLyric = OPlusLyricPayload.stringField(json, "rawLyric")!!
        assertTrue(rawLyric.startsWith("[00:08.509]<00:08.509>Hey "))
        assertFalse(rawLyric.contains("嘿 多萝西娅"))
        assertEquals(
            "[00:08.509]嘿 多萝西娅 你是否停下过脚步 思念起我",
            OPlusLyricPayload.stringField(json, "translationLyric")
        )
        assertFalse(json.contains("Produced by"))
        assertFalse(json.contains("著作权"))
    }

    @Test
    fun modulePayloadOmitsStandaloneEnglishCreditLabels() {
        val payload = OPlusLyricPayload.build(
            song = song(),
            mode = SettingsManager.OPLUS_LYRIC_MODE_MODULE,
            lyrics = listOf(
                LyricLine(timeMs = 1_000L, text = "Lyricist: Taylor Swift"),
                LyricLine(timeMs = 2_000L, text = "Arranger: Aaron Dessner"),
                LyricLine(timeMs = 3_000L, text = "Performer: Taylor Swift"),
                LyricLine(timeMs = 4_000L, text = "Actual lyric")
            )
        )

        val json = payload ?: error("payload is null")
        assertEquals("[00:04.000]Actual lyric", OPlusLyricPayload.stringField(json, "lyric"))
        assertFalse(json.contains("Lyricist"))
        assertFalse(json.contains("Arranger"))
        assertFalse(json.contains("Performer"))
    }

    @Test
    fun modulePayloadKeepsLineTranslationAlignedWhenFirstWordStartsLater() {
        val json = OPlusLyricPayload.buildModulePayload(
            song(),
            listOf(
                LyricLine(
                    timeMs = 1_235L,
                    text = "Hello",
                    parts = listOf(TimedTextPart(0, 5, "Hello", 1_500L, 2_000L, 1_500L, 2_000L)),
                    translationTrack = SelectedCompanionTrack(text = "你好"),
                    endMs = 2_100L
                )
            )
        ) ?: error("payload is null")

        assertEquals("[00:01.235]Hello", OPlusLyricPayload.stringField(json, "lyric"))
        assertEquals("[00:01.235]<00:01.500>Hello<00:02.100>", OPlusLyricPayload.rawLyric(json))
        assertEquals("[00:01.235]你好", OPlusLyricPayload.stringField(json, "translationLyric"))
    }

    @Test
    fun modulePayloadOrdersMixedTimedLinesAndKeepsTranslationOutOfRawLane() {
        val json = OPlusLyricPayload.buildModulePayload(
            song(),
            listOf(
                LyricLine(timeMs = 2_000L, text = "Second", translationTrack = SelectedCompanionTrack(text = "第二句")),
                LyricLine(
                    timeMs = 1_000L,
                    text = "First",
                    parts = listOf(TimedTextPart(0, 5, "First", 1_000L, 1_800L, 1_000L, 1_800L)),
                    translationTrack = SelectedCompanionTrack(text = "第一句")
                )
            )
        ) ?: error("payload is null")

        assertEquals(
            "[00:01.000]<00:01.000>First<00:01.800>\n[00:02.000]Second",
            OPlusLyricPayload.rawLyric(json)
        )
        assertEquals(
            "[00:01.000]第一句\n[00:02.000]第二句",
            OPlusLyricPayload.stringField(json, "translationLyric")
        )
    }

    @Test
    fun modulePayloadDoesNotTreatPronunciationAsTranslation() {
        val json = OPlusLyricPayload.buildModulePayload(
            song(),
            listOf(LyricLine(timeMs = 1_000L, text = "ふたり", pronunciationTrack = SelectedCompanionTrack(text = "futari")))
        ) ?: error("payload is null")

        assertFalse(OPlusLyricPayload.hasTranslation(json))
        assertFalse(json.contains("futari"))
        assertEquals("[00:01.000]ふたり", OPlusLyricPayload.rawLyric(json))
    }

    @Test
    fun exportsStandaloneBackgroundVocalAndKeepsPrimaryTranslation() {
        val standaloneBg = LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "あの日見た花火",
            parts = listOf(
                TimedTextPart(0, 3, "あの日", 235_842L, 238_000L, 235_842L, 238_000L),
                TimedTextPart(3, 7, "見た花火", 238_000L, 241_820L, 238_000L, 241_820L)
            ),
            translationTrack = SelectedCompanionTrack(text = "那天见到的烟火"),
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            parts = listOf(TimedTextPart(0, 6, "誰が望んでた", 129_880L, 132_646L, 129_880L, 132_646L)),
            translationTrack = SelectedCompanionTrack(text = "是谁曾期盼着"),
            role = VocalRole.PRIMARY,
            isTtml = true
        )

        val systemJson = OPlusLyricPayload.build(
            song = song(),
            mode = SettingsManager.OPLUS_LYRIC_MODE_SYSTEM,
            lyrics = listOf(primary, standaloneBg)
        ) ?: error("system payload is null")
        val systemLyric = OPlusLyricPayload.stringField(systemJson, "lyric")!!
        assertTrue(systemLyric.contains("[02:09.88]誰が望んでた"))
        assertTrue(systemLyric.contains("[03:55.84]あの日見た花火"))

        val moduleJson = OPlusLyricPayload.build(
            song = song(),
            mode = SettingsManager.OPLUS_LYRIC_MODE_MODULE,
            lyrics = listOf(primary, standaloneBg)
        ) ?: error("module payload is null")
        val moduleLyric = OPlusLyricPayload.stringField(moduleJson, "lyric")!!
        val moduleRaw = OPlusLyricPayload.stringField(moduleJson, "rawLyric")!!
        val moduleTrans = OPlusLyricPayload.stringField(moduleJson, "translationLyric")!!
        assertTrue(moduleLyric.contains("[02:09.880]誰が望んでた"))
        assertTrue(moduleLyric.contains("[03:55.842]あの日見た花火"))
        assertTrue(moduleRaw.contains("[03:55.842]<03:55.842>あの日<03:58.000>見た花火<04:01.820>"))
        assertTrue(moduleTrans.contains("[02:09.880]是谁曾期盼着"))
        assertTrue(moduleTrans.contains("[03:55.842]那天见到的烟火"))
    }

    @Test
    fun modulePayloadFallsBackToWholeLineWhenStaticGapExistsInMoreTtml() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:tts="http://www.w3.org/ns/ttml#styling" itunes:timing="Word" xml:lang="zh">
            <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><transliterations><transliteration xml:lang="zh-Latn"><text for="L1"><span begin="1s" end="7s">jia</span><span begin="5s" end="10s">yi</span></text>
            <text for="L2"><span begin="11s" end="11s">chun</span><span begin="15s" end="20s">feng</span></text>
            </transliteration></transliterations></iTunesMetadata></metadata></head>
            <body><div>
            <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span></p>
            <p begin="11s" end="20s" itunes:key="L2"><span begin="11s" end="11s">春</span><span begin="15s" end="20s">风</span></p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)

        val singleLineJson = OPlusLyricPayload.buildModulePayload(song(), prepared.lines.take(1))!!
        assertEquals("[00:01.000]甲中乙", OPlusLyricPayload.stringField(singleLineJson, "lyric"))
        assertEquals("[00:01.000]甲中乙", OPlusLyricPayload.rawLyric(singleLineJson))

        val fullJson = OPlusLyricPayload.buildModulePayload(song(), prepared.lines)!!
        val lyricLines = OPlusLyricPayload.stringField(fullJson, "lyric")!!.lines()
        val rawLines = OPlusLyricPayload.rawLyric(fullJson)!!.lines()
        assertEquals("[00:01.000]甲中乙", lyricLines[0])
        assertEquals("[00:01.000]甲中乙", rawLines[0])
        assertFalse(rawLines[0].contains("<00:01.000>甲"))
        assertEquals("[00:11.000]<00:11.000>春<00:15.000>风<00:20.000>", rawLines[1])
    }

    @Test
    fun modulePayloadKeepsWordTimedRawLyricForRepeatedWordsAndSpacedEnglish() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
            <body><div>
            <p begin="1s" end="4s"><span begin="1s" end="2s">la</span> <span begin="2s" end="3s">la</span> <span begin="3s" end="4s">la</span></p>
            <p begin="5s" end="8s"><span begin="5s" end="6s">Hello</span> <span begin="6s" end="8s">world</span></p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        val json = OPlusLyricPayload.buildModulePayload(song(), prepared.lines)!!

        assertEquals(
            "[00:01.000]la la la\n[00:05.000]Hello world",
            OPlusLyricPayload.stringField(json, "lyric")
        )
        assertEquals(
            "[00:01.000]<00:01.000>la <00:02.000>la <00:03.000>la<00:04.000>\n" +
                "[00:05.000]<00:05.000>Hello <00:06.000>world<00:08.000>",
            OPlusLyricPayload.rawLyric(json)
        )
    }

    private fun song(): Song = Song(
        id = 42L,
        title = "Test Song",
        artist = "Test Artist",
        album = "Test Album",
        albumId = 7L,
        duration = 180_000L,
        path = "/music/test.flac",
        fileName = "test.flac"
    )
}
