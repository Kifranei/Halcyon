package com.ella.music.ui.player

import androidx.compose.ui.text.style.TextAlign
import com.ella.music.data.lyrics.display.preparePlaybackLyricsFromLines
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import org.junit.Assert.*
import org.junit.Test

class LyricDisplayResolverAndLayoutTest {
    private val fixedWidthMeasurer = object : LyricTextMeasurer {
        override fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun {
            val charWidth = style.fontSizeSp
            val width = text.length * charWidth
            return MeasuredRun(
                widthPx = width,
                heightPx = style.lineHeightSp,
                baselinePx = style.fontSizeSp,
                isRtl = text.any { ch ->
                    val dir = Character.getDirectionality(ch)
                    dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
                        dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
                }
            )
        }
    }

    @Test fun openingMetadataIsFocusedAndIlluminatedForFirst10SecondsWithoutPollutingTimelineSinging() {
        val song = Song(
            id = 1L,
            title = "花火",
            artist = "Test Artist",
            album = "Album",
            duration = 240_000L,
            path = "/music/hanabi.flac",
            fileName = "hanabi.flac",
            albumId = 1L
        )
        val raw = listOf(
            LyricLine(timeMs = 10_000L, endMs = 15_000L, text = "第一句", id = "v0", groupId = "g0"),
            LyricLine(timeMs = 15_000L, endMs = 20_000L, text = "第二句", id = "v1", groupId = "g1")
        )
        val prepared = preparePlaybackLyricsFromLines(
            rawLines = raw,
            song = song,
            openingTemplate = "<Title> - <Artist>",
            openingAsFallback = false
        )
        assertEquals(3, prepared.lines.size)
        assertTrue(prepared.lines[0].isOpeningMetadata)

        // At 5000ms (during 10s intro): opening metadata is focused & illuminated,
        // while timelineFrame.singing remains empty (no real vocal singing yet).
        val at5s = LyricDisplayResolver.resolve(prepared, 5_000L)
        assertEquals(0, at5s.displayFocusIndex)
        assertEquals(0, at5s.desktopPrimaryIndex)
        assertTrue(0 in at5s.illuminatedIndices)
        assertTrue(at5s.timelineFrame.singing.isEmpty())
        assertEquals(-1, at5s.timelineFrame.contentFocus)
        assertNull(at5s.activeInterlude)

        // At 12000ms: real vocal 1 is singing, opening metadata is no longer illuminated
        val at12s = LyricDisplayResolver.resolve(prepared, 12_000L)
        assertEquals(1, at12s.displayFocusIndex)
        assertEquals(1, at12s.desktopPrimaryIndex)
        assertFalse(0 in at12s.illuminatedIndices)
        assertTrue(1 in at12s.timelineFrame.singing)
    }

    @Test fun fallbackOnlyOpeningMetadataStaysFocusedAndIlluminatedAcrossPlayback() {
        val song = Song(
            id = 2L,
            title = "Instrumental",
            artist = "Composer",
            album = "OST",
            duration = 180_000L,
            path = "/music/inst.flac",
            fileName = "inst.flac",
            albumId = 2L
        )
        val prepared = preparePlaybackLyricsFromLines(
            rawLines = emptyList(),
            song = song,
            openingTemplate = "<Title> - <Artist>",
            openingAsFallback = true
        )
        assertEquals(1, prepared.lines.size)
        assertTrue(prepared.lines.single().isOpeningMetadata)

        val state = LyricDisplayResolver.resolve(prepared, 45_000L)
        assertEquals(0, state.displayFocusIndex)
        assertEquals(0, state.desktopPrimaryIndex)
        assertTrue(0 in state.illuminatedIndices)
        assertTrue(state.timelineFrame.singing.isEmpty())
    }

    @Test fun plainTextFallbackResolvesFirstVisibleLineForMainAndDesktop() {
        val raw = listOf(
            LyricLine(timeMs = 0L, endMs = 0L, text = "Plain line one", hasTiming = false),
            LyricLine(timeMs = 0L, endMs = 0L, text = "Plain line two", hasTiming = false)
        )
        val prepared = preparePlaybackLyricsFromLines(rawLines = raw).copy(isPlainTextFallback = true)
        val state = LyricDisplayResolver.resolve(prepared, 12_000L)
        assertEquals(0, state.displayFocusIndex)
        assertEquals(0, state.desktopPrimaryIndex)
        assertNull(state.desktopCompanionIndex)
        assertTrue(state.timelineFrame.singing.isEmpty())
    }

    @Test fun backgroundSizeOn800x400LandscapeMatchesCompactProfileNotWide() {
        val profile = resolvePlayerLyricLayoutProfile(
            screenWidthDp = 800,
            screenHeightDp = 400,
            smallestScreenWidthDp = 400
        )
        assertEquals(PlayerLyricLayoutProfile.Compact, profile)
        val resolved = resolveBackgroundTextSizeSp(
            screenWidthDp = 800,
            screenHeightDp = 400,
            smallestScreenWidthDp = 400,
            compactBackgroundSizeSp = 15,
            wideBackgroundSizeSp = 22,
            fontScale = 1.2f
        )
        assertEquals(18f, resolved, 0.01f)
    }

    @Test fun staticMultiLineLayoutWrapsCjkAndRtlIntoWholeShapedRows() {
        val style = MeasuredTextStyle(fontSizeSp = 10f, lineHeightSp = 12f)
        val cjkRows = LyricLayoutEngine.layoutStaticRows(
            text = "夜空に咲いた花火が静かに消える",
            maxWidthPx = 60f,
            style = style,
            measurer = fixedWidthMeasurer
        )
        assertTrue("Expected multiple balanced CJK rows, got $cjkRows", cjkRows.size >= 3)
        assertEquals("夜空に咲いた花火が静かに消える", cjkRows.joinToString(""))

        val arabicText = "مرحبا بالعالم في هذا اليوم الجميل"
        val arabicRows = LyricLayoutEngine.layoutStaticRows(
            text = arabicText,
            maxWidthPx = 120f,
            style = style,
            measurer = fixedWidthMeasurer
        )
        assertTrue("Expected multiple balanced Arabic rows, got $arabicRows", arabicRows.size >= 2)
        // Rejoining rows preserves exact word order and full text
        assertEquals(arabicText, arabicRows.joinToString(""))
    }

    @Test fun tallFourRowLineInTwoRowViewportTracksActiveRowAcrossFirstLastAndBackwardSeek() {
        val parts = listOf(
            TimedTextPart(0, 6, "Alpha ", 1_000L, 2_000L, 1_000L, 2_000L),
            TimedTextPart(6, 12, "Bravo ", 2_000L, 3_000L, 2_000L, 3_000L),
            TimedTextPart(12, 20, "Charlie ", 3_000L, 4_000L, 3_000L, 4_000L),
            TimedTextPart(20, 26, "Delta ", 4_000L, 5_000L, 4_000L, 5_000L),
            TimedTextPart(26, 31, "Echo ", 5_000L, 6_000L, 5_000L, 6_000L),
            TimedTextPart(31, 39, "Foxtrot ", 6_000L, 7_000L, 6_000L, 7_000L),
            TimedTextPart(39, 44, "Golf ", 7_000L, 8_000L, 7_000L, 8_000L),
            TimedTextPart(44, 49, "Hotel", 8_000L, 9_000L, 8_000L, 9_000L)
        )
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 9_000L,
            text = parts.joinToString("") { it.text },
            parts = parts
        )
        val renderStyle = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f)
        val plan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(line, VocalRenderConfig()),
            maxWidthPx = 140f,
            style = renderStyle,
            measurer = fixedWidthMeasurer,
            textAlign = TextAlign.Start
        )
        assertTrue("Expected >= 4 visual rows, got ${plan.rows.size}", plan.rows.size >= 4)

        val rowHeight = plan.rows.first().let { it.bottomPx - it.topPx }
        val twoRowViewportEnd = rowHeight * 2f

        // First word (row 0) at itemOffset = 0: already visible -> delta == 0f
        val firstBounds = plan.activeRowVerticalBounds(1_200L)!!
        assertEquals(0f, lyricActiveRowViewportDelta(0f, firstBounds, 0f, twoRowViewportEnd), 0.01f)

        // Last word (last row) at itemOffset = 0: below viewport -> positive scroll delta
        val lastBounds = plan.activeRowVerticalBounds(8_500L)!!
        val scrollDownDelta = lyricActiveRowViewportDelta(0f, lastBounds, 0f, twoRowViewportEnd)
        assertTrue("Expected positive delta to scroll down to last row, got $scrollDownDelta", scrollDownDelta > 0f)

        // After scrolling down by scrollDownDelta (itemOffset = -scrollDownDelta), backward seek to first word -> negative scroll delta
        val scrollBackUpDelta = lyricActiveRowViewportDelta(-scrollDownDelta, firstBounds, 0f, twoRowViewportEnd)
        assertTrue("Expected negative delta to scroll back up to first row, got $scrollBackUpDelta", scrollBackUpDelta < 0f)
    }

    @Test fun vocalSweepPlanBuildsIndependentBodyAndRubyTracksWithoutTimelineDependency() {
        val part = TimedTextPart(
            from = 0,
            until = 2,
            text = "生命",
            sourceStartMs = 1_000L,
            sourceEndMs = 3_000L,
            startMs = 1_000L,
            endMs = 3_000L,
            ruby = listOf(
                LyricRubyPart("い", 1_000L, 1_500L),
                LyricRubyPart("の", 1_500L, 2_200L),
                LyricRubyPart("ち", 2_200L, 3_000L)
            )
        )
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 3_000L,
            text = "生命",
            parts = listOf(part)
        )
        val style = LyricRenderStyle(primarySizeSp = 20f, fontScale = 1f, showRuby = true)
        val prepared = prepareVocalForRender(line, VocalRenderConfig(showRuby = true))
        val layout = LyricLayoutEngine.layoutVocal(prepared, maxWidthPx = 400f, style = style, measurer = fixedWidthMeasurer)
        val sweep = LyricLayoutEngine.buildSweepPlan(layout)

        assertEquals(1, sweep.body.segments.size)
        assertEquals(3, sweep.ruby!!.segments.size)
        assertEquals(0.5f, sweep.body.segments.single().fraction(2_000L), 0.01f)
        // At 2000ms: first ruby syllable finished (1.0), second partially swept, third not started (0.0)
        assertEquals(1f, sweep.ruby!!.segments[0].fraction(2_000L), 0.01f)
        assertTrue(sweep.ruby!!.segments[1].fraction(2_000L) in 0.5f..0.9f)
        assertEquals(0f, sweep.ruby!!.segments[2].fraction(2_000L), 0.01f)
        assertEquals(1, layout.wordTargets.size)
        assertEquals(1_000L, layout.wordTargets.single().startMs)
    }

    @Test fun dualLayerExplicitRubyAndAlignedInlinePronunciationCoexistWithoutOverlap() {
        val parts = listOf(
            TimedTextPart(from = 0, until = 2, text = "この", sourceStartMs = 1_000L, sourceEndMs = 1_500L, startMs = 1_000L, endMs = 1_500L),
            TimedTextPart(
                from = 2,
                until = 3,
                text = "歌",
                sourceStartMs = 1_500L,
                sourceEndMs = 2_000L,
                startMs = 1_500L,
                endMs = 2_000L,
                ruby = listOf(LyricRubyPart("うた", 1_500L, 2_000L))
            )
        )
        val pronTrack = com.ella.music.data.model.SelectedCompanionTrack(
            text = "kono uta",
            parts = listOf(
                TimedTextPart(from = 0, until = 4, text = "kono", sourceStartMs = 1_000L, sourceEndMs = 1_500L, startMs = 1_000L, endMs = 1_500L),
                TimedTextPart(from = 5, until = 8, text = "uta", sourceStartMs = 1_500L, sourceEndMs = 2_000L, startMs = 1_500L, endMs = 2_000L)
            )
        )
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 2_000L,
            text = "この歌",
            parts = parts,
            pronunciationTrack = pronTrack
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = true)
        )
        val aboveStyle = LyricRenderStyle(
            primarySizeSp = 20f,
            fontScale = 1f,
            showRuby = true,
            showPronunciation = true,
            pronunciationAligned = true,
            pronunciationBelow = false
        )
        val aboveLayout = LyricLayoutEngine.layoutVocal(prepared, 400f, aboveStyle, fixedWidthMeasurer)
        val utaBlock = aboveLayout.blocks[1]
        assertTrue(aboveLayout.pronunciationInlineAligned)
        assertEquals(1, utaBlock.rubyRuns.size)
        assertEquals(1, utaBlock.inlinePronunciationRuns.size)
        // Explicit Ruby sits above inline transliteration, which sits above the primary body.
        assertTrue(utaBlock.rubyRuns.single().bounds.bottom <= utaBlock.inlinePronunciationRuns.single().bounds.top + 0.01f)
        assertTrue(utaBlock.inlinePronunciationRuns.single().bounds.bottom <= utaBlock.bounds.top + 0.01f)

        val belowStyle = aboveStyle.copy(pronunciationBelow = true)
        val belowLayout = LyricLayoutEngine.layoutVocal(prepared, 400f, belowStyle, fixedWidthMeasurer)
        val utaBelow = belowLayout.blocks[1]
        assertTrue(utaBelow.rubyRuns.single().bounds.bottom <= utaBelow.bounds.top + 0.01f)
        assertTrue(utaBelow.inlinePronunciationRuns.single().bounds.top >= utaBelow.bounds.bottom - 0.01f)

        val sweep = LyricLayoutEngine.buildSweepPlan(aboveLayout)
        assertEquals(1, sweep.ruby!!.segments.size)
        assertEquals(2, sweep.pronunciation!!.segments.size)
    }

    @Test fun lyricTimelineSupportsPluggableLineHoldPolicyAndCachesSeparately() {
        val lines = listOf(
            LyricLine(timeMs = 1_000L, endMs = 2_000L, text = "First", id = "v0", groupId = "g0"),
            LyricLine(timeMs = 5_000L, endMs = 6_000L, text = "Second", id = "v1", groupId = "g1")
        )
        val zeroHold = object : com.ella.music.data.lyrics.timeline.LineHoldPolicy {
            override fun holdUntilMs(
                lineIndex: Int,
                line: LyricLine,
                lineEndMs: Long,
                lines: List<LyricLine>,
                visualStarts: List<Long>
            ): Long = lineEndMs
        }
        val defaultTl = com.ella.music.data.lyrics.timeline.LyricTimelines.get(lines)
        val zeroHoldTl = com.ella.music.data.lyrics.timeline.LyricTimelines.get(lines, holdPolicy = zeroHold)
        assertNotSame(defaultTl, zeroHoldTl)
        assertTrue(0 in defaultTl.frameAt(2_500L).held)
        assertTrue(zeroHoldTl.frameAt(2_500L).held.isEmpty())
    }

    @Test fun expandedGroupIdsBridgesGapBetweenPrimaryAndTrailingBackgroundAndTracksOverlap() {
        val raw = listOf(
            LyricLine(
                timeMs = 1_000L,
                endMs = 3_000L,
                sourceStartMs = 1_000L,
                sourceEndMs = 3_000L,
                text = "Lead 1",
                id = "g1:v:0",
                groupId = "g1",
                role = VocalRole.PRIMARY
            ),
            // Gap after Lead 1 hold ends (3800ms) before Echo 1 visual entry (4100ms).
            LyricLine(
                timeMs = 4_500L,
                endMs = 6_500L,
                sourceStartMs = 4_500L,
                sourceEndMs = 6_500L,
                text = "(Echo 1)",
                id = "g1:v:1",
                groupId = "g1",
                role = VocalRole.BACKGROUND
            ),
            // Next primary overlaps Echo 1 starting at 5500ms (visual at 5100ms).
            LyricLine(
                timeMs = 5_500L,
                endMs = 8_000L,
                sourceStartMs = 5_500L,
                sourceEndMs = 8_000L,
                text = "Lead 2",
                id = "g2:v:0",
                groupId = "g2",
                role = VocalRole.PRIMARY
            )
        )
        val prepared = preparePlaybackLyricsFromLines(rawLines = raw)

        // Before g1 visual entry (600ms): not expanded.
        assertFalse("g1" in LyricDisplayResolver.resolve(prepared, 500L).expandedGroupIds)

        // Visual pre-entry of Lead 1 (600ms): expanded.
        assertTrue("g1" in LyricDisplayResolver.resolve(prepared, 700L).expandedGroupIds)

        // During the brief gap between Lead 1 hold (3800ms) and Echo 1 visual entry (4100ms):
        // neither line is illuminated, yet g1 stays expanded so the row never flicker-folds.
        val atGap = LyricDisplayResolver.resolve(prepared, 3_950L)
        assertFalse(0 in atGap.illuminatedIndices)
        assertFalse(1 in atGap.illuminatedIndices)
        assertTrue("g1" in atGap.expandedGroupIds)

        // Throughout Echo 1 overlap with Lead 2 (5800ms): g1 stays expanded.
        assertTrue("g1" in LyricDisplayResolver.resolve(prepared, 5_800L).expandedGroupIds)

        // After Echo 1 ends at 6500ms: g1 folds.
        assertFalse("g1" in LyricDisplayResolver.resolve(prepared, 6_500L).expandedGroupIds)
    }

    @Test fun expandedGroupIdsExpandsOnPreLeadBackgroundBeforePrimaryStarts() {
        val raw = listOf(
            LyricLine(
                timeMs = 2_000L,
                endMs = 4_000L,
                sourceStartMs = 2_000L,
                sourceEndMs = 4_000L,
                text = "Main",
                id = "g1:v:0",
                groupId = "g1",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 1_000L,
                endMs = 1_800L,
                sourceStartMs = 1_000L,
                sourceEndMs = 1_800L,
                text = "(Pre)",
                id = "g1:v:1",
                groupId = "g1",
                role = VocalRole.BACKGROUND
            )
        )
        val prepared = preparePlaybackLyricsFromLines(rawLines = raw)
        assertEquals(listOf("(Pre)", "Main"), prepared.lines.map { it.text })

        assertFalse("g1" in LyricDisplayResolver.resolve(prepared, 500L).expandedGroupIds)
        assertTrue("g1" in LyricDisplayResolver.resolve(prepared, 700L).expandedGroupIds)
        assertTrue("g1" in LyricDisplayResolver.resolve(prepared, 1_900L).expandedGroupIds)
        assertTrue("g1" in LyricDisplayResolver.resolve(prepared, 3_000L).expandedGroupIds)
        assertFalse("g1" in LyricDisplayResolver.resolve(prepared, 4_800L).expandedGroupIds)
    }
}
