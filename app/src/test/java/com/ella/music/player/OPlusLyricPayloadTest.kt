package com.ella.music.player

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.Song
import com.ella.music.data.SettingsManager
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
                    words = listOf(
                        LyricWord("Hello", 1_000L, 1_500L),
                        LyricWord("world", 1_500L, 2_200L)
                    ),
                    translation = "你好世界",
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
                    words = listOf(
                        LyricWord("Hello", 1_000L, 1_500L),
                        LyricWord("world", 1_500L, 2_200L)
                    ),
                    translation = "你好世界",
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
                    words = listOf(LyricWord("dorothea - Taylor Swift (泰勒·斯威夫特)", 0L, 2_120L)),
                    translation = "TME享有本翻译作品的著作权",
                    endMs = 2_120L
                ),
                LyricLine(
                    timeMs = 2_120L,
                    text = "Lyrics by: Aaron Dessner/Taylor Swift",
                    words = listOf(LyricWord("Lyrics by: Aaron Dessner/Taylor Swift", 2_120L, 4_250L)),
                    endMs = 4_250L
                ),
                LyricLine(
                    timeMs = 4_250L,
                    text = "Composed by: Aaron Dessner/Taylor Swift",
                    words = listOf(LyricWord("Composed by: Aaron Dessner/Taylor Swift", 4_250L, 6_380L)),
                    endMs = 6_380L
                ),
                LyricLine(
                    timeMs = 6_380L,
                    text = "Produced by: Aaron Dessner",
                    words = listOf(LyricWord("Produced by: Aaron Dessner", 6_380L, 8_500L)),
                    endMs = 8_500L
                ),
                LyricLine(
                    timeMs = 8_509L,
                    text = "Hey Dorothea do you ever stop and think about me",
                    words = listOf(
                        LyricWord("Hey ", 8_509L, 8_756L),
                        LyricWord("Dorothea ", 8_756L, 9_790L),
                        LyricWord("do you ever stop and think about me", 9_790L, 13_335L)
                    ),
                    translation = "嘿 多萝西娅 你是否停下过脚步 思念起我",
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
                    words = listOf(LyricWord("Hello", 1_500L, 2_000L)),
                    translation = "你好",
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
                LyricLine(timeMs = 2_000L, text = "Second", translation = "第二句"),
                LyricLine(
                    timeMs = 1_000L,
                    text = "First",
                    words = listOf(LyricWord("First", 1_000L, 1_800L)),
                    translation = "第一句"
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
            listOf(LyricLine(timeMs = 1_000L, text = "ふたり", pronunciation = "futari"))
        ) ?: error("payload is null")

        assertFalse(OPlusLyricPayload.hasTranslation(json))
        assertFalse(json.contains("futari"))
        assertEquals("[00:01.000]ふたり", OPlusLyricPayload.rawLyric(json))
    }

    @Test
    fun exportsStandaloneBackgroundVocalAndKeepsCombinedLineLeadTranslation() {
        val standaloneBg = LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "",
            translation = "那天见到的烟火",
            backgroundText = "あの日見た花火",
            backgroundWords = listOf(
                LyricWord("あの日", 235_842L, 238_000L),
                LyricWord("見た花火", 238_000L, 241_820L)
            ),
            backgroundTranslation = "那天见到的烟火",
            backgroundStartMs = 235_842L,
            backgroundEndMs = 241_820L,
            backgroundVocal = LyricBackgroundVocal(
                text = "あの日見た花火",
                words = listOf(
                    LyricWord("あの日", 235_842L, 238_000L),
                    LyricWord("見た花火", 238_000L, 241_820L)
                ),
                translation = "那天见到的烟火",
                startMs = 235_842L,
                endMs = 241_820L
            ),
            isTtml = true
        )
        val combined = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            words = listOf(LyricWord("誰が望んでた", 129_880L, 132_646L)),
            translation = "是谁曾期盼着",
            backgroundText = "君を",
            backgroundWords = listOf(LyricWord("君を", 128_603L, 129_400L)),
            backgroundTranslation = "将你",
            backgroundStartMs = 128_603L,
            backgroundEndMs = 129_400L,
            backgroundBeforePrimary = true,
            isTtml = true
        )

        val systemJson = OPlusLyricPayload.build(
            song = song(),
            mode = SettingsManager.OPLUS_LYRIC_MODE_SYSTEM,
            lyrics = listOf(combined, standaloneBg)
        ) ?: error("system payload is null")
        val systemLyric = OPlusLyricPayload.stringField(systemJson, "lyric")!!
        assertTrue(systemLyric.contains("[02:09.88]誰が望んでた"))
        assertTrue(systemLyric.contains("[03:55.84]あの日見た花火"))

        val moduleJson = OPlusLyricPayload.build(
            song = song(),
            mode = SettingsManager.OPLUS_LYRIC_MODE_MODULE,
            lyrics = listOf(combined, standaloneBg)
        ) ?: error("module payload is null")
        val moduleLyric = OPlusLyricPayload.stringField(moduleJson, "lyric")!!
        val moduleRaw = OPlusLyricPayload.stringField(moduleJson, "rawLyric")!!
        val moduleTrans = OPlusLyricPayload.stringField(moduleJson, "translationLyric")!!
        assertTrue(moduleLyric.contains("[02:09.880]誰が望んでた"))
        assertTrue(moduleLyric.contains("[03:55.842]あの日見た花火"))
        assertTrue(moduleRaw.contains("[03:55.842]<03:55.842>あの日<03:58.000>見た花火<04:01.820>"))
        assertTrue(moduleTrans.contains("[02:09.880]是谁曾期盼着"))
        assertTrue(moduleTrans.contains("[03:55.842]那天见到的烟火"))
        assertFalse(moduleTrans.contains("将你"))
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
