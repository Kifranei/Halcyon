package com.ella.music.ui.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicLyricSpacingTest {
    @Test
    fun stackedRomanizationAndTranslationShareTheSameGapFromTheOriginal() {
        val above = appleMusicLyricStackedSecondaryPadding(aboveOriginal = true)
        val below = appleMusicLyricStackedSecondaryPadding(aboveOriginal = false)
        assertEquals(AppleMusicLyricSecondaryRowSpacing, above.calculateBottomPadding())
        assertEquals(0.dp, above.calculateTopPadding())
        assertEquals(AppleMusicLyricSecondaryRowSpacing, below.calculateTopPadding())
        assertEquals(0.dp, below.calculateBottomPadding())
        assertEquals(above.calculateBottomPadding(), below.calculateTopPadding())
    }

    @Test
    fun miniLyricsDoNotReserveBlankRowsForInactiveXbg() {
        assertFalse(MINI_LYRICS_RESERVE_EXTRA_LYRIC_SPACE)
    }

    @Test
    fun lineDoubleTapOnlyOwnsTheGestureWhenWordSeekIsDisabled() {
        assertTrue(lyricLineDoubleTapEnabled(wordSeekEnabled = false))
        assertFalse(lyricLineDoubleTapEnabled(wordSeekEnabled = true))
    }

    @Test
    fun disablingWordLiftZeroesLiftButDoesNotDisableKaraokeProgress() {
        assertEquals(
            0f,
            appleMusicKaraokeLiftPx(wordLiftEnabled = false, textSizePx = 48f, progress = 1f)
        )
        assertTrue(
            appleMusicKaraokeLiftPx(wordLiftEnabled = true, textSizePx = 48f, progress = 1f) > 0f
        )
    }

    @Test
    fun untimedKanaPronunciationFallsBackToSeparateRowWithoutSplittingBody() {
        val line = LyricLine(
            timeMs = 0L,
            endMs = 1_400L,
            text = "OK! 風が 変わっても",
            parts = listOf(
                TimedTextPart(0, 4, "OK! ", 0L, 400L, 0L, 400L),
                TimedTextPart(4, 7, "風が ", 400L, 800L, 400L, 800L),
                TimedTextPart(7, 12, "変わっても", 800L, 1_400L, 800L, 1_400L)
            ),
            pronunciationTrack = SelectedCompanionTrack(text = "かぜがかわっても")
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(
                fauxWordTimingEnabled = false,
                showPronunciation = true,
                alignPronunciation = true
            )
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.SeparateRow)
        assertEquals(3, prepared.segments.size)
        assertTrue(prepared.segments.all { it.inlinePronRuns.isEmpty() })
        assertTrue(isInlineRubyPronunciation("かぜが"))
        assertFalse(isInlineRubyPronunciation("ka ku se i READY OK"))
    }

    @Test
    fun appleMusicTimedFuriganaStaysOnEachKanjiSpan() {
        val line = LyricLine(
            timeMs = 17_601L,
            endMs = 20_913L,
            text = "OK! 風が 変わっても",
            parts = listOf(
                TimedTextPart(0, 4, "OK! ", 17_601L, 18_114L, 17_601L, 18_114L),
                TimedTextPart(4, 5, "風", 18_718L, 19_254L, 18_718L, 19_254L),
                TimedTextPart(5, 7, "が ", 19_254L, 19_459L, 19_254L, 19_459L),
                TimedTextPart(7, 8, "変", 19_459L, 19_775L, 19_459L, 19_775L),
                TimedTextPart(8, 10, "わっ", 19_775L, 20_179L, 19_775L, 20_179L),
                TimedTextPart(10, 11, "て", 20_179L, 20_506L, 20_179L, 20_506L),
                TimedTextPart(11, 12, "も", 20_506L, 20_913L, 20_506L, 20_913L)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "かぜか",
                parts = listOf(
                    TimedTextPart(0, 2, "かぜ", 18_718L, 19_254L, 18_718L, 19_254L),
                    TimedTextPart(2, 3, "か", 19_459L, 19_775L, 19_459L, 19_775L)
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("", "かぜ", "", "か", "", "", ""),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
        )
    }

    @Test
    fun appleMusicTimedFuriganaDoesNotSwallowTheSecondKanji() {
        val line = LyricLine(
            timeMs = 59_292L,
            endMs = 63_362L,
            text = "みんなを 見守ってくれてるよ",
            parts = listOf(
                TimedTextPart(0, 2, "みん", 59_292L, 59_493L, 59_292L, 59_493L),
                TimedTextPart(2, 3, "な", 59_493L, 59_595L, 59_493L, 59_595L),
                TimedTextPart(3, 5, "を ", 59_595L, 59_806L, 59_595L, 59_806L),
                TimedTextPart(5, 6, "見", 59_806L, 59_907L, 59_806L, 59_907L),
                TimedTextPart(6, 7, "守", 59_907L, 60_444L, 59_907L, 60_444L),
                TimedTextPart(7, 8, "っ", 60_444L, 60_457L, 60_444L, 60_457L),
                TimedTextPart(8, 14, "てくれてるよ", 60_457L, 63_362L, 60_457L, 63_362L)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "みまも",
                parts = listOf(
                    TimedTextPart(0, 1, "み", 59_806L, 59_907L, 59_806L, 59_907L),
                    TimedTextPart(1, 3, "まも", 59_907L, 60_444L, 59_907L, 60_444L)
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("", "", "", "み", "まも", "", ""),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
        )
    }

    @Test
    fun timedPronunciationWordsStayOnMatchingMainWords() {
        val line = LyricLine(
            timeMs = 0L,
            endMs = 1_000L,
            text = "風が変わって",
            parts = listOf(
                TimedTextPart(0, 1, "風", 0L, 400L, 0L, 400L),
                TimedTextPart(1, 2, "が", 400L, 600L, 400L, 600L),
                TimedTextPart(2, 6, "変わって", 600L, 1_000L, 600L, 1_000L)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "かぜかわ",
                parts = listOf(
                    TimedTextPart(0, 2, "かぜ", 0L, 400L, 0L, 400L),
                    TimedTextPart(2, 4, "かわ", 600L, 1_000L, 600L, 1_000L)
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("かぜ", "", "かわ"),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
        )
    }

    @Test
    fun trailingPaddingLetsFinalLyricReachTheFocusOffset() {
        assertEquals(
            376.dp,
            resolveAppleMusicLyricsTrailingPadding(
                viewportHeight = 600.dp,
                focusOffsetRatio = 0.24f,
                trailingLineHeight = 80.dp,
                minimumBottomPadding = 132.dp
            )
        )
    }

    @Test
    fun trailingPaddingKeepsTheMinimumBottomInset() {
        assertEquals(
            132.dp,
            resolveAppleMusicLyricsTrailingPadding(
                viewportHeight = 200.dp,
                focusOffsetRatio = 0.24f,
                trailingLineHeight = 100.dp,
                minimumBottomPadding = 132.dp
            )
        )
    }

    @Test
    fun leadingPaddingReservesTheFocusOffsetForTheFirstLyric() {
        assertEquals(
            72.dp,
            resolveAppleMusicLyricsLeadingPadding(
                viewportHeight = 600.dp,
                focusOffsetRatio = 0.12f,
                minimumTopPadding = 8.dp
            )
        )
    }

    @Test
    fun leadingPaddingDoesNotShrinkAnExistingTopInset() {
        assertEquals(
            72.dp,
            resolveAppleMusicLyricsLeadingPadding(
                viewportHeight = 200.dp,
                focusOffsetRatio = 0.12f,
                minimumTopPadding = 72.dp
            )
        )
    }

    @Test
    fun leadingPaddingUsesFixedFocusOffsetWhenProvided() {
        assertEquals(
            110.dp,
            resolveAppleMusicLyricsLeadingPadding(
                viewportHeight = 800.dp,
                focusOffsetRatio = 0.22f,
                minimumTopPadding = 16.dp,
                fixedFocusOffset = 110.dp
            )
        )
    }

    @Test
    fun trailingPaddingUsesFixedFocusOffsetWhenProvided() {
        assertEquals(
            650.dp,
            resolveAppleMusicLyricsTrailingPadding(
                viewportHeight = 800.dp,
                focusOffsetRatio = 0.22f,
                trailingLineHeight = 40.dp,
                minimumBottomPadding = 56.dp,
                fixedFocusOffset = 110.dp
            )
        )
    }

    @Test
    fun initialScrollTargetStartsAtTheCurrentLyricInsteadOfTheFirstRow() {
        assertEquals(
            18,
            resolveAppleMusicLyricsScrollTargetIndex(
                activeLyricIndex = 18,
                activeInterlude = null,
                interludes = emptyList()
            )
        )
    }

    @Test
    fun scrollTargetAccountsForInsertedInterludeRows() {
        val interludes = listOf(
            AppleMusicInterlude(startMs = 0L, endMs = 8_000L, nextLineIndex = 0),
            AppleMusicInterlude(startMs = 40_000L, endMs = 50_000L, nextLineIndex = 5)
        )

        assertEquals(
            7,
            resolveAppleMusicLyricsScrollTargetIndex(
                activeLyricIndex = 5,
                activeInterlude = null,
                interludes = interludes
            )
        )
        assertEquals(
            6,
            resolveAppleMusicLyricsScrollTargetIndex(
                activeLyricIndex = 4,
                activeInterlude = interludes[1],
                interludes = interludes
            )
        )
    }

    @Test
    fun waitingDotsUseAppleGroupExitBeforeTheNextLyric() {
        val interlude = AppleMusicInterlude(startMs = 10_000L, endMs = 20_000L, nextLineIndex = 2)

        assertEquals(1f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 19_000L).scale)
        assertEquals(1.2f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 19_750L).scale)
        assertEquals(0.5f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 20_000L).scale)
        assertEquals(0f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 20_000L).alpha)
    }

    @Test
    fun waitingDotsBreatheAsOneAppleStyleGroup() {
        val interlude = AppleMusicInterlude(startMs = 10_000L, endMs = 20_000L, nextLineIndex = 2)

        assertEquals(1f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 10_000L).scale)
        assertEquals(1.2f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 12_000L).scale)
        assertEquals(1f, resolveAppleMusicInterludeGroupState(interlude, positionMs = 14_000L).scale)
    }

    @Test
    fun waitingDotsRetireSequentiallyFromPlaybackTime() {
        val interlude = AppleMusicInterlude(startMs = 0L, endMs = 9_000L, nextLineIndex = 0)

        assertEquals(1f, resolveAppleMusicInterludeDotAlpha(interlude, 0L, 0), 0.001f)
        assertEquals(0f, resolveAppleMusicInterludeDotAlpha(interlude, 3_250L, 0), 0.001f)
        assertEquals(1f, resolveAppleMusicInterludeDotAlpha(interlude, 3_250L, 1), 0.001f)
        assertEquals(0f, resolveAppleMusicInterludeDotAlpha(interlude, 6_500L, 1), 0.001f)
        assertEquals(1f, resolveAppleMusicInterludeDotAlpha(interlude, 6_500L, 2), 0.001f)
        assertEquals(0f, resolveAppleMusicInterludeDotAlpha(interlude, 9_000L, 2), 0.001f)
    }

    @Test
    fun waitingDotsRetireFromRightToLeftInVisualOrder() {
        assertEquals(2, resolveAppleMusicInterludeDotTimelineIndex(0))
        assertEquals(1, resolveAppleMusicInterludeDotTimelineIndex(1))
        assertEquals(0, resolveAppleMusicInterludeDotTimelineIndex(2))
    }

    @Test
    fun syllableTimedEnglishWrapsAsWholeWords() {
        val texts = listOf("但", "你", "是", "一", "个", "heart", "brea", "ker", " sun", "dow", "ner")
        val widths = intArrayOf(10, 10, 10, 10, 10, 25, 20, 15, 20, 15, 15)
        val rows = wrapLyricUnitRows(
            widths = widths,
            breakBefore = lyricUnitBreakAllowedBefore(texts),
            availableWidth = 80
        )
        assertEquals(listOf(0..4, 5..7, 8..10), rows)
    }

    @Test
    fun englishWordWiderThanTheLineStillBreaks() {
        val rows = wrapLyricUnitRows(
            widths = intArrayOf(50, 50),
            breakBefore = booleanArrayOf(true, false),
            availableWidth = 80
        )
        assertEquals(listOf(0..0, 1..1), rows)
    }

    @Test
    fun minorPlaybackRegressionIsIgnoredButSeekJumpIsAccepted() {
        assertTrue(
            shouldIgnoreMinorPlaybackRegression(
                currentUiPositionMs = 2_000L,
                nextPositionMs = 1_700L,
                isPlaying = true
            )
        )
        assertFalse(
            shouldIgnoreMinorPlaybackRegression(
                currentUiPositionMs = 2_000L,
                nextPositionMs = 800L,
                isPlaying = true
            )
        )
    }

    @Test
    fun timedWordsWithPronunciationWordsMapDirectly() {
        val line = LyricLine(
            timeMs = 0L,
            endMs = 2_000L,
            text = "なんで少しだけ夢をみた",
            parts = listOf(
                TimedTextPart(0, 3, "なんで", 0L, 500L, 0L, 500L),
                TimedTextPart(3, 7, "少しだけ", 500L, 1_000L, 500L, 1_000L),
                TimedTextPart(7, 11, "夢をみた", 1_000L, 2_000L, 1_000L, 2_000L)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "nante sukoshi dake yumeo mita",
                parts = listOf(
                    TimedTextPart(0, 5, "nante", 0L, 500L, 0L, 500L),
                    TimedTextPart(6, 18, "sukoshi dake", 500L, 1_000L, 500L, 1_000L),
                    TimedTextPart(19, 29, "yumeo mita", 1_000L, 2_000L, 1_000L, 2_000L)
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("nante", "sukoshi dake", "yumeo mita"),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString(" ") { it.text } }
        )
    }

    @Test
    fun lineRomanizationIsNotInlineRuby() {
        assertFalse(isInlineRubyPronunciation("mou bo ku wa o to na ni na 't te"))
        assertFalse(isInlineRubyPronunciation("ni hao wo de peng you"))
        assertFalse(isInlineRubyPronunciation("ka ku se i READY OK"))
        assertTrue(isInlineRubyPronunciation("かぜがかわっても"))
    }
}
