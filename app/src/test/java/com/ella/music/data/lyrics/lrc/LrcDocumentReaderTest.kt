package com.ella.music.data.lyrics.lrc

import com.ella.music.data.model.VocalRole

import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.projectDocumentForTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcDocumentReaderTest {

    @Test
    fun plainUntimedTextReturnsUnrecognizedPlainText() {
        val outcome = LrcDocumentReader.read("Line one\nLine two\nNo timestamps here")
        assertTrue(outcome is LrcReadOutcome.UnrecognizedPlainText)
    }

    @Test
    fun symbolOnlyTimestampedLrcIsParsedAsNonPlayableNotPlainText() {
        val outcome = LrcDocumentReader.read("[00:01.00]♪")
        assertTrue(outcome is LrcReadOutcome.Parsed)
        val doc = (outcome as LrcReadOutcome.Parsed).loaded.document
        assertEquals(LyricFormat.LRC, doc.sourceFormat)
        assertEquals(1, doc.lines.size)
        assertEquals(1000L, doc.lines[0].effectiveStartMs())
        assertEquals("♪", doc.lines[0].primary?.fullText())
        assertFalse(doc.isPlayable())
    }

    @Test
    fun emptyTimestampMarkersOnlyAreParsedWithZeroLinesAndNotPlayable() {
        val outcome = LrcDocumentReader.read("[00:01.00]\n[00:02.00]")
        assertTrue(outcome is LrcReadOutcome.Parsed)
        val doc = (outcome as LrcReadOutcome.Parsed).loaded.document
        assertEquals(0, doc.lines.size)
        assertFalse(doc.isPlayable())
    }

    @Test
    fun preservesMetadataOffsetFileTimelineAndMillisecondPrecision() {
        val lrc = """
            [ti:Song Title]
            [ar:Artist Name]
            [al:Album Name]
            [by:Creator]
            [offset:200]
            [00:00.10]Hello
            [00:01.005]World
        """.trimIndent()

        val doc = (LrcDocumentReader.read(lrc) as LrcReadOutcome.Parsed).loaded.document
        assertEquals("Song Title", doc.metadata.title)
        assertEquals("Artist Name", doc.metadata.artist)
        assertEquals("Album Name", doc.metadata.album)
        assertTrue(doc.metadata.customEntries.contains("by" to "Creator"))
        assertEquals(200L, doc.fileOffsetMs)
        assertEquals(2, doc.lines.size)
        // File timeline: NOT shifted by offset and NOT clamped to 0
        assertEquals(100L, doc.lines[0].startMs)
        assertEquals("Hello", doc.lines[0].primary?.fullText())
        assertEquals(1005L, doc.lines[1].startMs)
        assertEquals("World", doc.lines[1].primary?.fullText())
    }

    @Test
    fun expandsMultiTimestampInFileOrderAndPreservesDuplicatesAndSameTimestampOrder() {
        val lrc = """
            [00:01.00][00:03.00]A
            [00:02.00]Same
            [00:02.00]Same
            [00:02.00]Third
        """.trimIndent()

        val doc = (LrcDocumentReader.read(lrc) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(5, doc.lines.size)
        // Order is exact file order, NOT sorted by time
        assertEquals(listOf(1000L, 3000L, 2000L, 2000L, 2000L), doc.lines.map { it.startMs })
        assertEquals(listOf("A", "A", "Same", "Same", "Third"), doc.lines.map { it.primary?.fullText() })
        // Distinct editable IDs
        assertEquals(5, doc.lines.map { it.id }.distinct().size)
    }

    @Test
    fun preservesStandaloneEndMarkerWithoutCreatingNewLine() {
        val lrc = """
            [00:01.00]Hello
            [00:02.50]
            [00:03.00]World
        """.trimIndent()

        val doc = (LrcDocumentReader.read(lrc) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(2, doc.lines.size)
        assertEquals(1000L, doc.lines[0].startMs)
        assertEquals(2500L, doc.lines[0].endMs)
        assertEquals("Hello", doc.lines[0].primary?.fullText())
        assertEquals(3000L, doc.lines[1].startMs)
        assertNull(doc.lines[1].endMs)
        assertEquals("World", doc.lines[1].primary?.fullText())
    }

    @Test
    fun singleExplicitTimedWordStaysWordTimedWhileTrailingBracketIsLineEndOnly() {
        val singleTimed = (LrcDocumentReader.read("[00:01.00]<00:01.00>Hello<00:02.00>") as LrcReadOutcome.Parsed).loaded.document
        assertEquals(LyricFormat.ELRC, singleTimed.sourceFormat)
        assertEquals(LyricTimingKind.WORD, singleTimed.timingKind)
        val timedPrimary = singleTimed.lines.single().primary!!
        assertTrue(timedPrimary.hasExplicitWordTiming())
        assertEquals(1, timedPrimary.units.size)
        assertEquals(1000L, timedPrimary.units[0].startMs)
        assertEquals(2000L, timedPrimary.units[0].endMs)

        val trailingEndOnly = (LrcDocumentReader.read("[00:01.00]Hello[00:02.00]") as LrcReadOutcome.Parsed).loaded.document
        assertEquals(LyricFormat.LRC, trailingEndOnly.sourceFormat)
        assertEquals(LyricTimingKind.LINE, trailingEndOnly.timingKind)
        val lineEndLine = trailingEndOnly.lines.single()
        assertEquals(1000L, lineEndLine.startMs)
        assertEquals(2000L, lineEndLine.endMs)
        assertFalse(lineEndLine.primary!!.hasExplicitWordTiming())
    }

    @Test
    fun preservesExplicitSpacesGapsAndSquareAndAngleWordTimingWithoutEstimatingTail() {
        val angleElrc = "[00:01.00]<00:01.00>Hello<00:01.50> <00:01.80>world<00:02.50>"
        val angleDoc = (LrcDocumentReader.read(angleElrc) as LrcReadOutcome.Parsed).loaded.document
        val units = angleDoc.lines.single().primary!!.units
        assertEquals("Hello world", angleDoc.lines.single().primary!!.fullText())
        assertEquals(3, units.size)
        assertEquals("Hello", units[0].text)
        assertEquals(1000L, units[0].startMs)
        assertEquals(1500L, units[0].endMs)
        assertEquals(" ", units[1].text)
        assertEquals(1500L, units[1].startMs)
        assertEquals(1800L, units[1].endMs)
        assertFalse(units[1].hasExplicitTiming)
        assertEquals("world", units[2].text)
        assertEquals(1800L, units[2].startMs)
        assertEquals(2500L, units[2].endMs)

        val openTail = "[00:01.00]<00:01.00>A<00:01.50>B"
        val openDoc = (LrcDocumentReader.read(openTail) as LrcReadOutcome.Parsed).loaded.document
        val openUnits = openDoc.lines.single().primary!!.units
        assertEquals(2, openUnits.size)
        assertEquals(1500L, openUnits[1].startMs)
        // Must NOT invent an estimated endMs
        assertNull(openUnits[1].endMs)
    }

    @Test
    fun preservesAgentsBackgroundsAndUntimedCompanions() {
        val elrc = """
            [00:01.00]v1: <00:01.00>Main<00:02.00>
            [00:01.00][bg:<00:01.20>Echo<00:01.80>]
            Untimed translation
            [00:03.00]v2: Second
        """.trimIndent()

        val doc = (LrcDocumentReader.read(elrc) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(listOf("v1", "v2"), doc.agents.map { it.id })
        assertEquals(2, doc.lines.size)
        val first = doc.lines[0]
        assertEquals(listOf("v1"), first.primary?.agentIds)
        assertEquals("Main", first.primary?.fullText())
        assertEquals(1, first.backgrounds.size)
        assertEquals("Echo", first.backgrounds[0].fullText())
        assertEquals(1200L, first.backgrounds[0].units[0].startMs)
        assertEquals(1800L, first.backgrounds[0].units[0].endMs)
        assertEquals("Untimed translation", first.primary?.translations?.single()?.fullText())
        assertEquals(listOf("v2"), doc.lines[1].primary?.agentIds)
    }

    @Test
    fun overlappingWordTimestampRecordsBlockingFindingWhileKeepingText() {
        val broken = "[00:01.00]<00:01.00>One<00:02.00>Two<00:01.50>Three<00:03.00>"
        val parsed = LrcDocumentReader.read(broken) as LrcReadOutcome.Parsed
        assertTrue(parsed.loaded.findings.any {
            it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite
        })
        assertEquals("OneTwoThree", parsed.loaded.document.lines.single().primary?.fullText())
    }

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

            val projected = projectDocumentForTest(doc)!!
            assertEquals(2, projected.lyrics.size)
            val line = projected.lyrics.single { it.role == VocalRole.PRIMARY }
            val bgLine = projected.lyrics.single { it.role == VocalRole.BACKGROUND }
            assertEquals("Ride on", line.text)
            assertEquals("前进", line.translation)
            assertEquals("(Ride on)", bgLine.text)
            assertEquals(67_811L, bgLine.timeMs)
            assertEquals(68_580L, bgLine.endMs)
            assertEquals(67_811L, bgLine.parts.first().startMs)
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

            val projectedBg = projectDocumentForTest(doc)!!.lyrics.single { it.role == VocalRole.BACKGROUND }
            assertEquals(58_632L, projectedBg.timeMs)
            assertEquals(60_751L, projectedBg.endMs)
            assertEquals(58_632L, projectedBg.parts.first().startMs)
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

        val projMultiLines = projectDocumentForTest(docMulti)!!.lyrics
        assertEquals(3, projMultiLines.size)
        val projMulti = projMultiLines.first { it.text == "Main" }
        assertEquals("主唱译文", projMulti.translation)
        assertEquals(listOf("First", "Second"), projMultiLines.filter { it.role == VocalRole.BACKGROUND }.map { it.text })
        assertNull("Projected primary sourceEndMs must not be extended by background end", projMulti.sourceEndMs)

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
        val projUntimed = projectDocumentForTest(docUntimed)!!.lyrics.single { it.role == VocalRole.BACKGROUND }
        assertEquals(10_000L, projUntimed.timeMs)
        assertEquals(15_000L, projUntimed.endMs)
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
        // and are NOT re-attached by proximity in playback projection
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

        val projStandalone = projectDocumentForTest(docStandalone)!!.lyrics
        assertEquals(4, projStandalone.size)
        val mainProjected = projStandalone.single { it.text == "Main" }
        assertEquals(VocalRole.PRIMARY, mainProjected.role)
        assertEquals(3, projStandalone.count { it.role == VocalRole.BACKGROUND })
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
        assertEquals(4000L, projectDocumentForTest(closedByStandalone)!!.lyrics.single().endMs)

        val closedWordFollowedByLaterStandaloneEnd = """
            [00:01.00]<00:01.00>One<00:02.00>
            [00:04.00]
        """.trimIndent()
        val extendedLine = (LrcDocumentReader.read(closedWordFollowedByLaterStandaloneEnd) as LrcReadOutcome.Parsed).loaded.document.lines.single()
        assertEquals(4000L, extendedLine.endMs)
        assertEquals(4000L, extendedLine.primary?.endMs)
        assertEquals(2000L, extendedLine.primary?.units?.single()?.endMs)
    }
}
