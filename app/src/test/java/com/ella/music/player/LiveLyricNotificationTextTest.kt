package com.ella.music.player

import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLyricNotificationTextTest {
    @Test
    fun currentWordHandlesBoundariesGapsOverlapsAndSeek() {
        val words = listOf(
            LyricWord("one", 0L, 500L),
            LyricWord("two", 500L, 1_000L),
            LyricWord("three", 900L, 1_300L)
        )

        assertEquals(-1, currentLiveLyricWordIndex(words, -1L))
        assertEquals(0, currentLiveLyricWordIndex(words, 0L))
        assertEquals(0, currentLiveLyricWordIndex(words, 500L - 1L))
        assertEquals(1, currentLiveLyricWordIndex(words, 500L))
        assertEquals(2, currentLiveLyricWordIndex(words, 950L))
        assertEquals(2, currentLiveLyricWordIndex(words, 1_200L))
        assertEquals(-1, currentLiveLyricWordIndex(words, 1_300L))

        val gapWords = listOf(
            LyricWord("one", 0L, 500L),
            LyricWord("two", 700L, 1_000L)
        )
        assertEquals(-1, currentLiveLyricWordIndex(gapWords, 600L))
    }

    @Test
    fun windowMovesFromFirstToMiddleToLastWithoutClippingCurrentWord() {
        val words = listOf("one", "two", "three", "four", "five", "six")

        val first = buildLiveLyricWindow(words, currentWordIndex = 0, maxCodePoints = 14)
        val middle = buildLiveLyricWindow(words, currentWordIndex = 3, maxCodePoints = 14)
        val last = buildLiveLyricWindow(words, currentWordIndex = 5, maxCodePoints = 14)

        assertTrue(first.contains("one"))
        assertFalse(first.startsWith("…"))
        assertTrue(first.endsWith("…"))
        assertTrue(middle.contains("four"))
        assertTrue(middle.startsWith("…"))
        assertTrue(middle.endsWith("…"))
        assertTrue(last.contains("six"))
        assertTrue(last.startsWith("…"))
        assertFalse(last.endsWith("…"))
    }

    @Test
    fun originalWordsDriveCompactTextAndLongWordIsNotDropped() {
        val line = LyricLine(
            timeMs = 0L,
            text = "one supercalifragilistic word",
            parts = listOf(
                TimedTextPart(0, 3, "one", 0L, 500L, 0L, 500L),
                TimedTextPart(4, 24, "supercalifragilistic", 500L, 1_000L, 500L, 1_000L),
                TimedTextPart(25, 29, "word", 1_000L, 1_500L, 1_000L, 1_500L)
            )
        )

        val display = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_ORIGINAL,
            positionMs = 700L
        )

        assertEquals(1, display?.wordIndex)
        assertTrue(display?.lyric?.contains("supercalifragilistic") == true)
        assertEquals(line.text, display?.fullLyric)
        assertEquals("supercalifragilistic", display?.compactLyric)
        assertTrue(display?.allowLongCompactLyric == true)
    }

    @Test
    fun timedLineGapKeepsNearestWordWindowInsteadOfExpandingToWholeLine() {
        val words = (1..12).map { number ->
            val startMs = (number - 1) * 500L + if (number == 12) 500L else 0L
            LyricWord(
                text = "word$number",
                startMs = startMs,
                endMs = startMs + 500L
            )
        }
        val lineText = words.joinToString(" ") { it.text }
        var cursor = 0
        val parts = words.map { w ->
            val from = cursor
            val until = from + w.text.length
            cursor = until + 1
            TimedTextPart(from, until, w.text, w.startMs, w.endMs, w.startMs, w.endMs)
        }
        val line = LyricLine(
            timeMs = 0L,
            text = lineText,
            parts = parts
        )

        val display = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_ORIGINAL,
            positionMs = 5_750L
        )

        assertEquals(-1, display?.wordIndex)
        assertTrue(display?.lyric?.contains("word11") == true)
        assertTrue(display?.lyric != line.text)
        assertEquals("word11", display?.compactLyric)
    }

    @Test
    fun emptyWordsKeepWholeLineAndCompactTextIsCodePointSafe() {
        val line = LyricLine(
            timeMs = 0L,
            text = "😀这是没有逐字时间轴的长歌词",
            parts = emptyList()
        )

        val display = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_ORIGINAL,
            positionMs = 900L
        )

        assertEquals(line.text, display?.lyric)
        assertEquals(-1, display?.wordIndex)
        val compact = requireNotNull(display).compactLyric
        assertTrue(compact.codePointCount(0, compact.length) <= 7)
        assertFalse(compact.endsWith("\uD83D"))
    }

    @Test
    fun chineseWordsAreJoinedWithoutArtificialSpaces() {
        val line = LyricLine(
            timeMs = 0L,
            text = "我想和你看海",
            parts = listOf(
                TimedTextPart(0, 1, "我", 0L, 300L, 0L, 300L),
                TimedTextPart(1, 2, "想", 300L, 600L, 300L, 600L),
                TimedTextPart(2, 3, "和", 600L, 900L, 600L, 900L),
                TimedTextPart(3, 4, "你", 900L, 1_200L, 900L, 1_200L),
                TimedTextPart(4, 5, "看", 1_200L, 1_500L, 1_200L, 1_500L),
                TimedTextPart(5, 6, "海", 1_500L, 1_800L, 1_500L, 1_800L)
            )
        )

        val display = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_ORIGINAL,
            positionMs = 1_000L
        )

        assertEquals(3, display?.wordIndex)
        assertTrue(display?.lyric?.contains("你") == true)
        assertFalse(display?.lyric?.contains(' ') == true)
        assertEquals("你", display?.compactLyric)
    }

    @Test
    fun translationDoesNotFollowOriginalWordIndex() {
        val line = LyricLine(
            timeMs = 0L,
            text = "hello world",
            parts = listOf(
                TimedTextPart(0, 5, "hello", 0L, 500L, 0L, 500L),
                TimedTextPart(6, 11, "world", 500L, 1_000L, 500L, 1_000L)
            ),
            translationTrack = SelectedCompanionTrack(text = "你好，世界")
        )

        val display = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_TRANSLATION,
            positionMs = 700L
        )

        assertEquals("你好，世界", display?.lyric)
        assertEquals("你好，世界", display?.fullLyric)
        assertEquals(-1, display?.wordIndex)

        val missingTranslation = buildLiveLyricNotificationText(
            line = line.copy(translationTrack = null),
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_TRANSLATION,
            positionMs = 700L
        )
        assertEquals("hello world", missingTranslation?.lyric)
        assertEquals(-1, missingTranslation?.wordIndex)
    }

    @Test
    fun pronunciationUsesItsOwnWordTimelineAndFallsBackToWholeLine() {
        val line = LyricLine(
            timeMs = 0L,
            text = "你好",
            parts = listOf(TimedTextPart(0, 2, "你好", 0L, 1_000L, 0L, 1_000L)),
            pronunciationTrack = SelectedCompanionTrack(
                text = "ni hao",
                parts = listOf(
                    TimedTextPart(0, 2, "ni", 0L, 400L, 0L, 400L),
                    TimedTextPart(3, 6, "hao", 400L, 800L, 400L, 800L)
                )
            ),
            translationTrack = SelectedCompanionTrack(text = "你好")
        )
        val pronunciation = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_PRONUNCIATION,
            positionMs = 500L
        )

        assertEquals(1, pronunciation?.wordIndex)
        assertEquals("hao", pronunciation?.compactLyric)

        assertEquals(
            "你好",
            buildLiveLyricSecondaryText(
                line,
                SettingsManager.LIVE_UPDATE_LYRIC_SECONDARY_MODE_TRANSLATION
            )
        )
        assertEquals(
            "ni hao",
            buildLiveLyricSecondaryText(
                line,
                SettingsManager.LIVE_UPDATE_LYRIC_SECONDARY_MODE_PRONUNCIATION
            )
        )

        val fallback = buildLiveLyricNotificationText(
            line = line.copy(pronunciationTrack = null),
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_PRONUNCIATION,
            positionMs = 500L
        )
        assertEquals("你好", fallback?.lyric)
        assertEquals(-1, fallback?.wordIndex)
    }

    @Test
    fun primaryWithoutTranslationDoesNotLeakAndBackgroundUsesItsOwnTranslation() {
        val primary = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            parts = listOf(TimedTextPart(0, 6, "誰が望んでた", 129_880L, 132_646L, 129_880L, 132_646L)),
            translationTrack = null,
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val standaloneBg = LyricLine(
            timeMs = 128_603L,
            endMs = 129_400L,
            text = "君を",
            parts = listOf(TimedTextPart(0, 2, "君を", 128_603L, 129_400L, 128_603L, 129_400L)),
            translationTrack = SelectedCompanionTrack(text = "((对你))"),
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )

        assertNull(
            buildLiveLyricSecondaryText(
                primary,
                SettingsManager.LIVE_UPDATE_LYRIC_SECONDARY_MODE_TRANSLATION
            )
        )
        val primaryTranslationMode = buildLiveLyricNotificationText(
            line = primary,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_TRANSLATION,
            positionMs = 130_000L
        )
        assertEquals("誰が望んでた", primaryTranslationMode?.lyric)
        assertEquals("誰が望んでた", primaryTranslationMode?.fullLyric)

        assertEquals(
            "((对你))",
            buildLiveLyricSecondaryText(
                standaloneBg,
                SettingsManager.LIVE_UPDATE_LYRIC_SECONDARY_MODE_TRANSLATION
            )
        )
        val standaloneTranslationMode = buildLiveLyricNotificationText(
            line = standaloneBg,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_TRANSLATION,
            positionMs = 129_000L
        )
        assertEquals("((对你))", standaloneTranslationMode?.lyric)
    }
}
