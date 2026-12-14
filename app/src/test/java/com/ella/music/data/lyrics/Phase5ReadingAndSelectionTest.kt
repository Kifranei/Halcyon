package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.EllaLyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5ReadingAndSelectionTest {

    @Test
    fun earlyBackgroundWithBareAndLegacySyntaxPreservesAbsoluteStartAndZeroFalseFindings() {
        val bareInput = """
            [01:08.500]<01:08.500>Ri<01:08.651>de on<01:10.055>
            [bg:<01:07.811>(Ri<01:07.987>de on)<01:08.580>]
            [01:08.500]前进
        """.trimIndent()
        val legacyInput = """
            [01:08.500]<01:08.500>Ri<01:08.651>de on<01:10.055>
            [01:08.500][bg:<01:07.811>(Ri<01:07.987>de on)<01:08.580>]
            [01:08.500]前进
        """.trimIndent()

        listOf(bareInput, legacyInput).forEach { input ->
            val parsed = LrcDocumentReader.read(input) as LrcReadOutcome.Parsed
            assertTrue("Expected zero findings, got ${parsed.loaded.findings}", parsed.loaded.findings.isEmpty())

            val doc = parsed.loaded.document
            assertEquals(2, doc.lines.size)
            val mainLine = doc.lines[0]
            assertEquals("Ride on", mainLine.primary?.fullText())
            assertEquals(1, mainLine.backgrounds.size)
            val bg = mainLine.backgrounds.single()
            assertEquals(67_811L, bg.startMs)
            assertEquals(67_811L, bg.units.first().startMs)
            assertEquals(68_580L, bg.endMs)
            assertTrue(doc.lines[1].backgrounds.isEmpty())

            val projected = LegacyLyricsProjection.toLegacyResult(doc)!!
            val line = projected.lyrics.single()
            assertEquals("Ride on", line.text)
            assertEquals("前进", line.translation)
            assertEquals("(Ride on)", line.backgroundText)
            assertEquals(67_811L, line.backgroundStartMs)
            assertEquals(68_580L, line.backgroundEndMs)
            assertEquals(67_811L, line.backgroundWords.first().startMs)
        }
    }

    @Test
    fun earlyBackgroundOverTwoSecondsBeforePrimaryDoesNotTriggerRelativeTimingShift() {
        val bareInput = """
            [01:00.690]<01:00.690>Main<01:02.000>
            [bg:<00:58.632>Ear<00:59.500>ly<01:00.751>]
        """.trimIndent()
        val legacyInput = """
            [01:00.690]<01:00.690>Main<01:02.000>
            [01:00.690][bg:<00:58.632>Ear<00:59.500>ly<01:00.751>]
        """.trimIndent()

        listOf(bareInput, legacyInput).forEach { input ->
            val parsed = LrcDocumentReader.read(input) as LrcReadOutcome.Parsed
            assertTrue(parsed.loaded.findings.isEmpty())

            val doc = parsed.loaded.document
            assertEquals(1, doc.lines.size)
            val bg = doc.lines.single().backgrounds.single()
            assertEquals(58_632L, bg.startMs)
            assertEquals(58_632L, bg.units.first().startMs)
            assertEquals(60_751L, bg.endMs)

            val projected = LegacyLyricsProjection.toLegacyResult(doc)!!.lyrics.single()
            assertEquals(58_632L, projected.backgroundStartMs)
            assertEquals(60_751L, projected.backgroundEndMs)
            assertEquals(58_632L, projected.backgroundWords.first().startMs)
        }
    }

    @Test
    fun backgroundAttachmentOrderConsecutiveMultipleStandaloneUntimedAndLegacyOuterTime() {
        val multiBgBeforeTrans = """
            [00:10.000]Main
            [bg:<00:08.000>First<00:09.000>]
            [bg:<00:12.000>Second<00:13.000>]
            [00:10.000]主唱译文
        """.trimIndent()
        val docMulti = (LrcDocumentReader.read(multiBgBeforeTrans) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(2, docMulti.lines.size)
        assertEquals(listOf("First", "Second"), docMulti.lines[0].backgrounds.map { it.fullText() })
        assertNull("Primary endMs must not be extended by backgrounds", docMulti.lines[0].endMs)
        assertTrue(docMulti.lines[1].backgrounds.isEmpty())

        val projMulti = LegacyLyricsProjection.toLegacyResult(docMulti)!!.lyrics.single()
        assertEquals("Main", projMulti.text)
        assertEquals("主唱译文", projMulti.translation)
        assertEquals("First", projMulti.backgroundText)
        assertNull("Projected primary endMs must not be extended by background end", projMulti.endMs)

        // Same-timestamp translation before [bg:...] shifts target to the translation line
        val bgAfterTrans = """
            [00:10.000]Main
            [00:10.000]主唱译文
            [bg:<00:11.000>Tail<00:12.000>]
        """.trimIndent()
        val docAfterTrans = (LrcDocumentReader.read(bgAfterTrans) as LrcReadOutcome.Parsed).loaded.document
        assertTrue(docAfterTrans.lines[0].backgrounds.isEmpty())
        assertEquals(listOf("Tail"), docAfterTrans.lines[1].backgrounds.map { it.fullText() })

        // Untimed [bg:Echo] keeps null document times; playback borrows parent interval without mutating doc
        val untimedBg = """
            [00:10.000]Main
            [bg:Echo]
            [00:15.000]
        """.trimIndent()
        val docUntimed = (LrcDocumentReader.read(untimedBg) as LrcReadOutcome.Parsed).loaded.document
        val bgUntimed = docUntimed.lines.single().backgrounds.single()
        assertNull(bgUntimed.startMs)
        assertNull(bgUntimed.endMs)
        val projUntimed = LegacyLyricsProjection.toLegacyResult(docUntimed)!!.lyrics.single()
        assertEquals(10_000L, projUntimed.backgroundStartMs)
        assertEquals(15_000L, projUntimed.backgroundEndMs)
        assertNull(docUntimed.lines.single().backgrounds.single().startMs)

        // Legacy [time][bg:Echo] with no internal timing uses outer ts for bgStart
        val legacyUntimedBg = """
            [00:10.000]Main
            [00:10.000][bg:Echo]
        """.trimIndent()
        val docLegacyUntimed = (LrcDocumentReader.read(legacyUntimedBg) as LrcReadOutcome.Parsed).loaded.document
        val legacyBgVocal = docLegacyUntimed.lines.single().backgrounds.single()
        assertEquals(10_000L, legacyBgVocal.startMs)
        assertNull(legacyBgVocal.endMs)

        // Standalone backgrounds at start and after blank line stay separate standalone lines
        // and are NOT re-attached by proximity in LegacyLyricsProjection
        val standalone = """
            [bg:<00:01.000>StartA<00:01.500>]
            [bg:<00:01.600>StartB<00:02.000>]
            [00:10.000]Main

            [bg:<00:10.200>AfterBlank<00:11.000>]
        """.trimIndent()
        val docStandalone = (LrcDocumentReader.read(standalone) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(4, docStandalone.lines.size)
        assertNull(docStandalone.lines[0].primary)
        assertEquals("StartA", docStandalone.lines[0].backgrounds.single().fullText())
        assertNull(docStandalone.lines[1].primary)
        assertEquals("StartB", docStandalone.lines[1].backgrounds.single().fullText())
        assertEquals("Main", docStandalone.lines[2].primary?.fullText())
        assertTrue(docStandalone.lines[2].backgrounds.isEmpty())
        assertNull(docStandalone.lines[3].primary)
        assertEquals("AfterBlank", docStandalone.lines[3].backgrounds.single().fullText())

        val projStandalone = LegacyLyricsProjection.toLegacyResult(docStandalone)!!.lyrics
        assertEquals(4, projStandalone.size)
        val mainProjected = projStandalone.single { it.text == "Main" }
        assertNull(mainProjected.backgroundText)
    }

    @Test
    fun multiStartFollowedByBareBackgroundKeepsOnceAsStandaloneAndRecordsAmbiguity() {
        val lrc = """
            [00:01.00][00:03.00]A
            [bg:<00:01.20>Echo<00:01.80>]
        """.trimIndent()
        val parsed = LrcDocumentReader.read(lrc) as LrcReadOutcome.Parsed
        val doc = parsed.loaded.document
        assertEquals(3, doc.lines.size)
        assertTrue(doc.lines[0].backgrounds.isEmpty())
        assertTrue(doc.lines[1].backgrounds.isEmpty())
        assertNull(doc.lines[2].primary)
        assertEquals("Echo", doc.lines[2].backgrounds.single().fullText())
        assertTrue(
            parsed.loaded.findings.any {
                it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE &&
                    it.blocksInPlaceOverwrite &&
                    it.detail?.contains("Ambiguous background attachment") == true
            }
        )

        // Legacy [time][bg:...] matching a unique expanded parent attaches cleanly
        val uniqueLegacy = """
            [00:01.00][00:03.00]A
            [00:03.00][bg:<00:03.20>Echo<00:03.80>]
        """.trimIndent()
        val uniqueParsed = LrcDocumentReader.read(uniqueLegacy) as LrcReadOutcome.Parsed
        assertTrue(uniqueParsed.loaded.findings.isEmpty())
        assertEquals(2, uniqueParsed.loaded.document.lines.size)
        assertTrue(uniqueParsed.loaded.document.lines[0].backgrounds.isEmpty())
        assertEquals("Echo", uniqueParsed.loaded.document.lines[1].backgrounds.single().fullText())
    }

    @Test
    fun mixedMultiStartAndInlineTimingDoesNotDuplicateAndBlocksOverwrite() {
        val pureMultiStart = (LrcDocumentReader.read("[00:01.00][00:03.00]A") as LrcReadOutcome.Parsed).loaded
        assertEquals(2, pureMultiStart.document.lines.size)
        assertTrue(pureMultiStart.findings.isEmpty())

        val mixed = "[00:01.00][00:01.50]A[00:02.00]B[00:02.50]"
        val parsed = LrcDocumentReader.read(mixed) as LrcReadOutcome.Parsed
        assertEquals(1, parsed.loaded.document.lines.size)
        assertEquals(1000L, parsed.loaded.document.lines.single().startMs)
        assertTrue(
            parsed.loaded.findings.any {
                it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE &&
                    it.blocksInPlaceOverwrite &&
                    it.detail == "Ambiguous mixed multi-start and inline timing"
            }
        )
    }

    @Test
    fun orphanUntimedTextRecordsBlockingFindingWhileValidUntimedCompanionStillAttaches() {
        val lrc = """
            Intro
            [00:01.00]Z
            Valid translation

            Other
            [00:02.00]B
        """.trimIndent()
        val parsed = LrcDocumentReader.read(
            lrc,
            source = LyricSource.ExternalFile("/music/orphan.lrc", "orphan.lrc")
        ) as LrcReadOutcome.Parsed
        val doc = parsed.loaded.document
        assertEquals(listOf("Z", "B"), doc.lines.map { it.primary?.fullText() })
        assertEquals("Valid translation", doc.lines[0].primary?.translations?.single()?.fullText())

        val orphanFindings = parsed.loaded.findings.filter {
            it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite
        }
        assertEquals(2, orphanFindings.size)
        assertEquals(listOf(0, 4), orphanFindings.map { it.lineIndex })

        val savePlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = parsed.loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertFalse("Orphan untimed text must block silent in-place overwrite", savePlan is ExportPlan.Ready)
    }

    @Test
    fun unclosedTrailingWordLeavesExplicitEndNullAndStandaloneEndAppliesLaterBound() {
        val openTailOnly = "[00:01.00]<00:01.00>One<00:02.00>Two"
        val openDoc = (LrcDocumentReader.read(openTailOnly) as LrcReadOutcome.Parsed).loaded.document
        val openLine = openDoc.lines.single()
        assertNull(openLine.endMs)
        assertNull(openLine.primary?.endMs)
        assertEquals(2000L, openLine.primary?.units?.get(0)?.endMs)
        assertNull(openLine.primary?.units?.get(1)?.endMs)

        val openTailWithStandaloneEnd = """
            [00:01.00]<00:01.00>One<00:02.00>Two
            [00:04.00]
        """.trimIndent()
        val closedByStandalone = (LrcDocumentReader.read(openTailWithStandaloneEnd) as LrcReadOutcome.Parsed).loaded.document
        val closedLine = closedByStandalone.lines.single()
        assertEquals(4000L, closedLine.endMs)
        assertEquals(4000L, closedLine.primary?.endMs)
        assertEquals(4000L, LegacyLyricsProjection.toLegacyResult(closedByStandalone)!!.lyrics.single().endMs)

        val closedWordFollowedByLaterStandaloneEnd = """
            [00:01.00]<00:01.00>One<00:02.00>
            [00:04.00]
        """.trimIndent()
        val extendedLine = (LrcDocumentReader.read(closedWordFollowedByLaterStandaloneEnd) as LrcReadOutcome.Parsed).loaded.document.lines.single()
        assertEquals(4000L, extendedLine.endMs)
        assertEquals(4000L, extendedLine.primary?.endMs)
        assertEquals(2000L, extendedLine.primary?.units?.single()?.endMs)
    }

    @Test
    fun backgroundFilteringAndIgnoreHeaderTagsAgreeBetweenIsPlayableAndProjection() {
        val lrcWithSecondValidBg = """
            [00:01.00]♪
            [bg:♪]
            [bg:Echo]
        """.trimIndent()
        val loadedLrc = LyricDocumentLoader.load(lrcWithSecondValidBg, LyricSource.InMemory)!!
        assertTrue(loadedLrc.document.isPlayable())
        val projectedLrc = LegacyLyricsProjection.toLegacyResult(loadedLrc.document)!!
        assertEquals("Echo", projectedLrc.lyrics.single().backgroundText)

        val ttmlWithSecondValidBg = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="3s">♪<span ttm:role="x-bg">(♪)</span><span ttm:role="x-bg">(Echo)</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedTtml = TtmlReader.read(ttmlWithSecondValidBg, LyricSource.InMemory)!!
        assertTrue(loadedTtml.document.isPlayable())
        assertEquals("Echo", LegacyLyricsProjection.toLegacyResult(loadedTtml.document)!!.lyrics.single().backgroundText)

        val allUnplayableLrc = """
            [00:01.00]♪
            [bg:♪]
            [bg:(♪)]
        """.trimIndent()
        val loadedUnplayable = LyricDocumentLoader.load(allUnplayableLrc, LyricSource.InMemory)!!
        assertFalse(loadedUnplayable.document.isPlayable())
        assertNull(LegacyLyricsProjection.toLegacyResult(loadedUnplayable.document))

        val headerTagOnly = "[00:01.00][kana:foo] bar"
        val loadedHeader = LyricDocumentLoader.load(headerTagOnly, LyricSource.InMemory)!!
        assertTrue(loadedHeader.document.isPlayable(ignoreHeaderTags = false))
        assertNotNull(LegacyLyricsProjection.toLegacyResult(loadedHeader.document, ignoreHeaderTags = false))
        assertFalse(loadedHeader.document.isPlayable(ignoreHeaderTags = true))
        assertNull(LegacyLyricsProjection.toLegacyResult(loadedHeader.document, ignoreHeaderTags = true))
        assertNull(
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = headerTagOnly,
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("netease", "1"),
                ignoreHeaderTags = true
            )
        )
    }

    @Test
    fun htmlWrappedLrcMatchesLegacyFacadeBlocksInPlaceOverwriteAndLeavesNormalElrcUntouched() {
        val fullHtmlLrc = "<html><body>[00:01.00]A<br>[00:02.00]B</body></html>"
        val brOnlyLrc = "[00:01.00]A<br>[00:02.00]B"

        listOf(fullHtmlLrc, brOnlyLrc).forEach { input ->
            assertEquals(LyricFormat.LRC, LyricFormatDispatcher.detect(input))

            val loaded = LyricDocumentLoader.load(
                input,
                LyricSource.ExternalFile("/music/wrapped.lrc", "wrapped.lrc")
            )!!
            assertEquals(listOf("A", "B"), loaded.document.lines.map { it.primary?.fullText() })
            assertTrue(
                loaded.findings.any {
                    it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE &&
                        it.blocksInPlaceOverwrite &&
                        it.detail?.contains("HTML wrapper") == true
                }
            )

            val onlineLoaded = LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = input,
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("netease", "42")
            )!!
            assertEquals(listOf("A", "B"), onlineLoaded.document.lines.map { it.primary?.fullText() })

            val legacyParsed = EllaLyricsParser.parse(input)
            assertEquals(listOf("A", "B"), legacyParsed.lyrics.map { it.text })

            val savePlan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = loaded,
                    revision = 1L,
                    original = null,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalUnchanged
                )
            )
            assertFalse("HTML-wrapped LRC must block in-place overwrite", savePlan is ExportPlan.Ready)
        }

        // Counter-example: normal ELRC with <00:01.00> word tags and <brilliant> is never touched
        val normalElrc = "[00:01.00]<00:01.00>Hello<00:01.50> <00:01.80><brilliant><00:02.50>"
        val loadedElrc = LyricDocumentLoader.load(normalElrc, LyricSource.InMemory)!!
        assertEquals(LyricFormat.ELRC, loadedElrc.document.sourceFormat)
        assertTrue(loadedElrc.findings.isEmpty())
        assertEquals("Hello <brilliant>", loadedElrc.document.lines.single().primary?.fullText())
    }
}
