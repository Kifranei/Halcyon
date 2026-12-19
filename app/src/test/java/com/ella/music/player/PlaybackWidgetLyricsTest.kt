package com.ella.music.player

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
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
    private fun worldsPainCombinedLine(): LyricLine {
        val leadWords = listOf(
            LyricWord("誰が", 129_880L, 130_900L),
            LyricWord("望んでた", 130_900L, 132_646L)
        )
        val bgWords = listOf(
            LyricWord("君", 128_603L, 129_020L),
            LyricWord("を", 129_020L, 129_400L)
        )
        return LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            words = leadWords,
            translation = "是谁曾期望的",
            backgroundText = "君を",
            backgroundWords = bgWords,
            backgroundTranslation = "((对你))",
            backgroundStartMs = 128_603L,
            backgroundEndMs = 129_400L,
            backgroundBeforePrimary = true,
            backgroundVocal = LyricBackgroundVocal(
                text = "君を",
                words = bgWords,
                translation = "((对你))",
                startMs = 128_603L,
                endMs = 129_400L
            ),
            isTtml = true
        )
    }

    private fun hanabiStandaloneBackgroundLine(): LyricLine {
        val bgWords = listOf(
            LyricWord("あ", 235_842L, 236_400L),
            LyricWord("の", 236_400L, 236_950L),
            LyricWord("日", 236_950L, 237_600L),
            LyricWord("見", 237_600L, 238_200L),
            LyricWord("た", 238_200L, 238_800L),
            LyricWord("花", 238_800L, 239_500L),
            LyricWord("火", 239_500L, 240_200L),
            LyricWord("の", 240_200L, 240_950L),
            LyricWord("光", 240_950L, 241_820L)
        )
        return LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "",
            backgroundText = "あの日見た花火の光",
            backgroundWords = bgWords,
            backgroundTranslation = "那天见到的烟火光芒",
            backgroundStartMs = 235_842L,
            backgroundEndMs = 241_820L,
            backgroundVocal = LyricBackgroundVocal(
                text = "あの日見た花火の光",
                words = bgWords,
                translation = "那天见到的烟火光芒",
                startMs = 235_842L,
                endMs = 241_820L
            ),
            isTtml = true
        )
    }

    @Test
    fun activeWordFollowsWordTiming() {
        val line = LyricLine(
            timeMs = 0L,
            text = "hello world",
            words = listOf(
                LyricWord("hello", 0L, 500L),
                LyricWord("world", 500L, 1_000L)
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
        val lyrics = listOf(worldsPainCombinedLine())

        // 1. Pre-lead background vocal active at 129_000L
        val bgLine = compactLyricLineAt(129_000L, lyrics)
        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "君を",
                translation = "((对你))",
                wordIndex = 0
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(bgLine, 129_000L)
        )

        // 2. Switches to lead vocal at 129_880L
        val leadLine = compactLyricLineAt(129_880L, lyrics)
        assertEquals(
            PlaybackWidgetUpdater.WidgetLyricSnapshot(
                text = "誰が望んでた",
                translation = "是谁曾期望的",
                wordIndex = 0
            ),
            PlaybackWidgetUpdater.resolveWidgetLyricSnapshot(leadLine, 129_880L)
        )

        // 3. Seeking backward from 129_880L to 129_000L returns to background vocal and its word index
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
        val overlapping = LyricLine(
            timeMs = 10_000L,
            endMs = 12_000L,
            text = "Lead line",
            words = listOf(
                LyricWord("Lead", 10_000L, 11_000L),
                LyricWord("line", 11_000L, 12_000L)
            ),
            translation = "主唱翻译",
            backgroundText = "Background harmony",
            backgroundWords = listOf(
                LyricWord("Background", 9_500L, 10_500L),
                LyricWord("harmony", 10_500L, 12_500L)
            ),
            backgroundTranslation = "伴唱翻译",
            backgroundStartMs = 9_500L,
            backgroundEndMs = 12_500L,
            backgroundBeforePrimary = true,
            backgroundVocal = LyricBackgroundVocal(
                text = "Background harmony",
                words = listOf(
                    LyricWord("Background", 9_500L, 10_500L),
                    LyricWord("harmony", 10_500L, 12_500L)
                ),
                translation = "伴唱翻译",
                startMs = 9_500L,
                endMs = 12_500L
            ),
            isTtml = true
        )
        val lyrics = listOf(overlapping)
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
