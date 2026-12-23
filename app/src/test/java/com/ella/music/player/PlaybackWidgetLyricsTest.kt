package com.ella.music.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.viewmodel.compactLyricLineAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackWidgetLyricsTest {
    private fun worldsPainLines(): List<LyricLine> {
        val bgParts = listOf(
            TimedTextPart(0, 1, "君", 128_603L, 129_020L, 128_603L, 129_020L),
            TimedTextPart(1, 2, "を", 129_020L, 129_400L, 129_020L, 129_400L)
        )
        val leadParts = listOf(
            TimedTextPart(0, 2, "誰が", 129_880L, 130_900L, 129_880L, 130_900L),
            TimedTextPart(2, 6, "望んでた", 130_900L, 132_646L, 130_900L, 132_646L)
        )
        return listOf(
            LyricLine(
                timeMs = 128_603L,
                endMs = 129_400L,
                text = "君を",
                parts = bgParts,
                translationTrack = SelectedCompanionTrack(text = "((对你))"),
                role = VocalRole.BACKGROUND,
                groupId = "g0",
                isTtml = true
            ),
            LyricLine(
                timeMs = 129_880L,
                endMs = 132_646L,
                text = "誰が望んでた",
                parts = leadParts,
                translationTrack = SelectedCompanionTrack(text = "是谁曾期望的"),
                role = VocalRole.PRIMARY,
                groupId = "g0",
                isTtml = true
            )
        )
    }

    private fun hanabiStandaloneBackgroundLine(): LyricLine {
        val bgParts = listOf(
            TimedTextPart(0, 1, "あ", 235_842L, 236_400L, 235_842L, 236_400L),
            TimedTextPart(1, 2, "の", 236_400L, 236_950L, 236_400L, 236_950L),
            TimedTextPart(2, 3, "日", 236_950L, 237_600L, 236_950L, 237_600L),
            TimedTextPart(3, 4, "見", 237_600L, 238_200L, 237_600L, 238_200L),
            TimedTextPart(4, 5, "た", 238_200L, 238_800L, 238_200L, 238_800L),
            TimedTextPart(5, 6, "花", 238_800L, 239_500L, 238_800L, 239_500L),
            TimedTextPart(6, 7, "火", 239_500L, 240_200L, 239_500L, 240_200L),
            TimedTextPart(7, 8, "の", 240_200L, 240_950L, 240_200L, 240_950L),
            TimedTextPart(8, 9, "光", 240_950L, 241_820L, 240_950L, 241_820L)
        )
        return LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "あの日見た花火の光",
            parts = bgParts,
            translationTrack = SelectedCompanionTrack(text = "那天见到的烟火光芒"),
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
    }

    @Test
    fun activeWordFollowsWordTiming() {
        val line = LyricLine(
            timeMs = 0L,
            text = "hello world",
            parts = listOf(
                TimedTextPart(0, 5, "hello", 0L, 500L, 0L, 500L),
                TimedTextPart(6, 11, "world", 500L, 1_000L, 500L, 1_000L)
            )
        )

        assertEquals(0, PlaybackWidgetUpdater.activeLyricWordIndex(line, 0L))
        assertEquals(0, PlaybackWidgetUpdater.activeLyricWordIndex(line, 499L))
        assertEquals(1, PlaybackWidgetUpdater.activeLyricWordIndex(line, 500L))
        assertEquals(-1, PlaybackWidgetUpdater.activeLyricWordIndex(line, 1_000L))
    }

    @Test
    fun wordRangeMatchesRepeatedWordsFromTheCurrentCursor() {
        val text = "go go"
        val first = PlaybackWidgetUpdater.wordRange(text, LyricWord("go", 0L, 100L), 0)
        val second = PlaybackWidgetUpdater.wordRange(text, LyricWord("go", 100L, 200L), 2)

        assertEquals(0..1, first)
        assertEquals(3..4, second)
    }

    @Test
    fun compactSelectionSwitchesBetweenPreLeadBackgroundAndLeadAndSupportsBackwardSeek() {
        val lyrics = worldsPainLines()

        val bgLine = compactLyricLineAt(129_000L, lyrics)
        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "君を",
                translation = "((对你))",
                wordIndex = 0
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(bgLine, 129_000L)
        )

        val leadLine = compactLyricLineAt(129_880L, lyrics)
        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "誰が望んでた",
                translation = "是谁曾期望的",
                wordIndex = 0
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(leadLine, 129_880L)
        )

        val seekBackLine = compactLyricLineAt(129_000L, lyrics)
        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "君を",
                translation = "((对你))",
                wordIndex = 0
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(seekBackLine, 129_000L)
        )
    }

    @Test
    fun standaloneBackgroundLineRendersBackgroundTextTranslationAndWordIndex() {
        val lyrics = listOf(hanabiStandaloneBackgroundLine())
        val resolved = compactLyricLineAt(235_842L, lyrics)

        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "あの日見た花火の光",
                translation = "那天见到的烟火光芒",
                wordIndex = 0
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(resolved, 235_842L)
        )
    }

    @Test
    fun overlappingLeadAndBackgroundPrioritizesLeadVocal() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 9_500L,
                endMs = 12_500L,
                text = "Background harmony",
                parts = listOf(
                    TimedTextPart(0, 10, "Background", 9_500L, 10_500L, 9_500L, 10_500L),
                    TimedTextPart(11, 18, "harmony", 10_500L, 12_500L, 10_500L, 12_500L)
                ),
                translationTrack = SelectedCompanionTrack(text = "伴唱翻译"),
                role = VocalRole.BACKGROUND,
                groupId = "g0",
                isTtml = true
            ),
            LyricLine(
                timeMs = 10_000L,
                endMs = 12_000L,
                text = "Lead line",
                parts = listOf(
                    TimedTextPart(0, 4, "Lead", 10_000L, 11_000L, 10_000L, 11_000L),
                    TimedTextPart(5, 9, "line", 11_000L, 12_000L, 11_000L, 12_000L)
                ),
                translationTrack = SelectedCompanionTrack(text = "主唱翻译"),
                role = VocalRole.PRIMARY,
                groupId = "g0",
                isTtml = true
            )
        )
        val resolved = compactLyricLineAt(11_200L, lyrics)

        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "Lead line",
                translation = "主唱翻译",
                wordIndex = 1
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(resolved, 11_200L)
        )
    }

    @Test
    fun emptyLyricsOrSuppressedTargetClearsWidgetSnapshot() {
        assertNull(
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(
                compactLyricLineAt(1_000L, emptyList()),
                1_000L
            )
        )
        val zeroLine = listOf(LyricLine(timeMs = 0L, endMs = 3_000L, text = "Intro"))
        assertNull(
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(
                compactLyricLineAt(0L, zeroLine, suppressLeadingZero = true),
                0L
            )
        )
        assertNull(PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(null, 0L))
    }
}
