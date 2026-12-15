package com.ella.music.data.lyrics.lrc

import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFindingCode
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
}
