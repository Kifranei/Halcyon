package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.RubyPart
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricEditSessionTest {

    @Test
    fun issue850Regression_independentBackgroundPreservesSubsequentLineTimestamp() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Line">
              <body>
                <div>
                  <p begin="00:01.000" end="00:02.000" itunes:key="L1">甲</p>
                  <p begin="00:01.200" end="00:02.200" itunes:key="L2"><span ttm:role="x-bg">独立背景</span></p>
                  <p begin="00:03.000" end="00:04.000" itunes:key="L3">乙</p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val loaded = LoadedLyrics(
            document = requireNotNull(TtmlReader.read(ttml)).document,
            source = LyricSource.ExternalFile("/tmp/song.ttml", "song.ttml", LyricFormat.TTML)
        )
        val session = LyricEditSession(loaded)
        assertEquals(3, session.state.document.lines.size)
        val line1Id = session.state.document.lines[0].id
        val line2 = session.state.document.lines[1]
        assertNull(line2.primary)
        assertEquals(1, line2.backgrounds.size)

        // Modify line 1, undo, redo, export, re-read
        assertEquals(EditResult.Applied, session.shiftLine(line1Id, 200L))
        assertEquals(1200L, session.state.document.lines[0].effectiveStartMs())
        assertTrue(session.undo())
        assertFalse(session.state.hasUnsavedChanges)
        assertTrue(session.redo())
        assertEquals(1200L, session.state.document.lines[0].effectiveStartMs())

        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = session.state.loaded,
                revision = session.state.revision,
                original = session.state.baselineDocument,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue("Expected Ready plan, got $plan", plan is ExportPlan.Ready)
        val outputText = (plan as ExportPlan.Ready).output.text
        val reparsed = requireNotNull(TtmlReader.read(outputText)).document

        assertEquals(3, reparsed.lines.size)
        assertEquals(1200L, reparsed.lines[0].effectiveStartMs())
        assertNull(reparsed.lines[1].primary)
        assertEquals("独立背景", reparsed.lines[1].backgrounds.first().fullText())
        assertEquals(1200L, reparsed.lines[1].effectiveStartMs())
        assertEquals(3000L, reparsed.lines[2].effectiveStartMs())
        assertEquals("乙", reparsed.lines[2].primary?.fullText())
    }

    @Test
    fun hanabiStyleEndToEnd_shiftUndoZeroWriteRedoSaveRereadPreservesRubyTransliterationAndSongwriters() {
        val rubyUnit = TextUnit(
            text = "運命",
            startMs = 10_000L,
            endMs = 11_000L,
            rubies = listOf(
                RubyPart("う", 10_000L, 10_300L),
                RubyPart("ん", 10_300L, 10_600L),
                RubyPart("めい", 10_600L, 11_000L)
            ),
            hasExplicitTiming = true
        )
        val romajiParts = (0 until 12).map { i ->
            TrackPart(
                text = "s$i ",
                startMs = 10_000L + i * 100L,
                endMs = 10_100L + i * 100L
            )
        }
        val doc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            language = "ja",
            timingKind = LyricTimingKind.WORD,
            metadata = LyricMetadata(songwriters = listOf("Kenshi Yonezu")),
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 10_000L,
                    endMs = 12_000L,
                    primary = Vocal(
                        id = "V1",
                        startMs = 10_000L,
                        endMs = 12_000L,
                        units = listOf(rubyUnit),
                        transliterations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                language = "ja-Latn",
                                origin = CompanionOrigin.HEADER,
                                parts = romajiParts
                            )
                        )
                    )
                ),
                DocumentLine(
                    id = "L2",
                    startMs = 20_000L,
                    endMs = 22_000L,
                    primary = Vocal(
                        id = "V2",
                        startMs = 20_000L,
                        endMs = 22_000L,
                        units = listOf(TextUnit("花火", 20_000L, 22_000L, hasExplicitTiming = true))
                    )
                )
            )
        )
        val loaded = LoadedLyrics(
            document = doc,
            source = LyricSource.ExternalFile("/tmp/hanabi.ttml", "hanabi.ttml", LyricFormat.TTML)
        )
        val session = LyricEditSession(loaded)

        // Ruby line cannot have primary text edited or retokenized
        assertEquals(
            EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY),
            session.updatePrimaryLineText("L1", "changed")
        )
        assertEquals(
            EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY),
            session.retokenizePrimaryLine("L1", "changed")
        )
        assertEquals(
            EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY),
            session.updateTransliteration("L1", "changed")
        )

        // Shift L1 by +100ms
        assertEquals(EditResult.Applied, session.shiftLine("L1", 100L))
        assertTrue(session.state.hasUnsavedChanges)

        // Undo -> ExportPlanner must return Unchanged (zero write)
        assertTrue(session.undo())
        assertFalse(session.state.hasUnsavedChanges)
        val unchangedPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = session.state.loaded,
                revision = session.state.revision,
                original = session.state.baselineDocument,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertEquals(ExportPlan.Unchanged, unchangedPlan)

        // Redo -> ExportPlanner returns Ready -> re-read verifies everything
        assertTrue(session.redo())
        val readyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = session.state.loaded,
                revision = session.state.revision,
                original = session.state.baselineDocument,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue("Expected Ready, got $readyPlan", readyPlan is ExportPlan.Ready)
        val reparsed = requireNotNull(TtmlReader.read((readyPlan as ExportPlan.Ready).output.text)).document

        val l1 = reparsed.lines[0]
        assertEquals(10_100L, l1.startMs)
        assertEquals(12_100L, l1.endMs)
        val reparsedUnit = l1.primary!!.units.single()
        assertEquals("運命", reparsedUnit.text)
        assertEquals(3, reparsedUnit.rubies.size)
        assertEquals(10_100L, reparsedUnit.rubies[0].startMs)
        assertEquals(11_100L, reparsedUnit.rubies[2].endMs)

        val reparsedRomaji = l1.primary!!.transliterations.single()
        assertEquals(12, reparsedRomaji.parts.size)
        assertEquals(10_100L, reparsedRomaji.parts.first().startMs)
        assertEquals(11_300L, reparsedRomaji.parts.last().endMs)

        // L2 and songwriters untouched
        assertEquals(20_000L, reparsed.lines[1].startMs)
        assertEquals(listOf("Kenshi Yonezu"), reparsed.metadata.songwriters)
    }

    @Test
    fun wordModeEdits_andNullExplicitLineEndPreserved() {
        val doc = LyricDocument(
            sourceFormat = LyricFormat.ELRC,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 1000L,
                    endMs = null,
                    primary = Vocal(
                        id = "V1",
                        startMs = 1000L,
                        endMs = null,
                        units = listOf(
                            TextUnit("Hello ", 1000L, 1500L, hasExplicitTiming = true),
                            TextUnit("world", 1500L, 2000L, hasExplicitTiming = true)
                        )
                    )
                )
            )
        )
        val session = LyricEditSession(LoadedLyrics(doc, LyricSource.InMemory))
        assertTrue(session.state.isWordMode)

        // In word mode, full line text edit is rejected (eliminating B1 dual-write mismatch)
        assertEquals(
            EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY),
            session.updatePrimaryLineText("L1", "Different")
        )

        // Word-level edit works and keeps fullText consistent
        assertEquals(EditResult.Applied, session.updateWordText("L1", 1, "Halcyon"))
        assertEquals("Hello Halcyon", session.state.document.lines[0].primary?.fullText())

        // Stamping word end does NOT fabricate explicit line.endMs when it was null
        assertEquals(EditResult.Applied, session.stampWordEnd("L1", 1, 2400L))
        assertNull(session.state.document.lines[0].endMs)
        assertEquals(2400L, session.state.document.lines[0].primary?.units?.get(1)?.endMs)

        // Retokenize works cleanly
        assertEquals(EditResult.Applied, session.retokenizePrimaryLine("L1", "你好世界"))
        assertEquals(4, session.state.document.lines[0].primary?.units?.size)
        assertEquals("你好世界", session.state.document.lines[0].primary?.fullText())
    }

    @Test
    fun negativeShiftIsRejectedAtomicallyWithoutPartialClamping() {
        val doc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 500L,
                    primary = Vocal(
                        id = "V1",
                        startMs = 500L,
                        units = listOf(TextUnit("First", 500L, 1000L, hasExplicitTiming = true))
                    )
                )
            )
        )
        val session = LyricEditSession(LoadedLyrics(doc, LyricSource.InMemory))
        assertEquals(
            EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME),
            session.shiftLine("L1", -600L)
        )
        assertEquals(500L, session.state.document.lines[0].startMs)
        assertEquals(0L, session.state.revision)
    }

    @Test
    fun halfTimedLine_canFillStartAndSave() {
        val doc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 1000L,
                    primary = Vocal("V1", startMs = 1000L, units = listOf(TextUnit("Timed")))
                ),
                DocumentLine(
                    id = "L2",
                    startMs = null,
                    primary = Vocal("V2", startMs = null, units = listOf(TextUnit("Untimed")))
                )
            )
        )
        val loaded = LoadedLyrics(doc, LyricSource.ExternalFile("/tmp/a.ttml", "a.ttml", LyricFormat.TTML))
        val session = LyricEditSession(loaded)

        // Unchanged -> Unchanged
        assertEquals(
            ExportPlan.Unchanged,
            ExportPlanner.planExport(
                ExportRequest(session.state.loaded, session.state.revision, session.state.baselineDocument, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
            )
        )

        // Edit L1 while L2 still lacks start -> NeedsEdit(MISSING_REQUIRED_TIMING, LineNumber(2))
        session.shiftLine("L1", 100L)
        val needsEdit = ExportPlanner.planExport(
            ExportRequest(session.state.loaded, session.state.revision, session.state.baselineDocument, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
        )
        assertTrue(needsEdit is ExportPlan.NeedsEdit)
        assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, (needsEdit as ExportPlan.NeedsEdit).problem.reason)

        // Fill start on L2 -> Ready
        assertEquals(EditResult.Applied, session.setLineStart("L2", 2500L))
        val ready = ExportPlanner.planExport(
            ExportRequest(session.state.loaded, session.state.revision, session.state.baselineDocument, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
        )
        assertTrue("Expected Ready, got $ready", ready is ExportPlan.Ready)
    }

    @Test
    fun estimatedPlainTextTimestampsAreStrippedOnSessionInit() {
        val estimatedDoc = LyricDocument(
            sourceFormat = LyricFormat.PLAIN_TEXT,
            timingKind = LyricTimingKind.LINE,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 0L,
                    primary = Vocal("V1", startMs = 0L, units = listOf(TextUnit("Line 1")), isTimingEstimated = true)
                ),
                DocumentLine(
                    id = "L2",
                    startMs = 3000L,
                    primary = Vocal("V2", startMs = 3000L, units = listOf(TextUnit("Line 2")), isTimingEstimated = true)
                )
            )
        )
        val session = LyricEditSession(LoadedLyrics(estimatedDoc, LyricSource.InMemory))
        assertNull(session.state.document.lines[0].effectiveStartMs())
        assertNull(session.state.document.lines[1].effectiveStartMs())

        // Stamping 0ms and 3000ms must register as real edits, NOT Unchanged
        session.setLineStart("L1", 0L)
        session.setLineStart("L2", 3000L)
        assertTrue(session.state.hasUnsavedChanges)
    }

    @Test
    fun lrcSameStartLines_defaultSingleAndOptionalGroupShift() {
        val lrc = """
            [00:10.00]Original line
            [00:10.00]Translation line
            [00:20.00]Next line
        """.trimIndent()
        val outcome = LrcDocumentReader.read(lrc) as LrcReadOutcome.Parsed
        val session = LyricEditSession(outcome.loaded)
        assertTrue(session.state.document.lines.size >= 2)
        val firstId = session.state.document.lines[0].id
        val secondId = session.state.document.lines[1].id

        // If reader kept them as two same-start lines, test grouping behavior
        if (session.hasSameStartPeers(firstId)) {
            assertFalse(session.state.syncSameStartLines)
            session.shiftLine(firstId, 500L)
            assertEquals(10_500L, session.state.document.lines[0].effectiveStartMs())
            assertEquals(10_000L, session.state.document.lines[1].effectiveStartMs())

            session.undo()
            session.setSyncSameStartLines(true)
            session.shiftLine(firstId, 500L)
            assertEquals(10_500L, session.state.document.lines[0].effectiveStartMs())
            assertEquals(10_500L, session.state.document.lines[1].effectiveStartMs())
            assertEquals(20_000L, session.state.document.lines[2].effectiveStartMs())

            // Text edit never affects peer
            session.updatePrimaryLineText(firstId, "Edited")
            assertEquals("Edited", session.state.document.lines[0].primary?.fullText())
            assertNotNull(session.state.document.lines.firstOrNull { it.id == secondId })
        }
    }

    @Test
    fun blankDraftMode_staysOpenUntilConfirmed() {
        val emptyLoaded = LoadedLyrics(
            document = LyricDocument(sourceFormat = LyricFormat.PLAIN_TEXT, timingKind = LyricTimingKind.NONE),
            source = LyricSource.InMemory
        )
        val session = LyricEditSession(emptyLoaded, startInBlankDraftMode = true)
        assertTrue(session.state.isBlankDraftMode)

        // Typing first character does NOT exit blank draft mode (fixes B7)
        session.updateDraftRawText("A")
        assertTrue(session.state.isBlankDraftMode)
        assertTrue(session.state.document.lines.isEmpty())

        session.updateDraftRawText("Line one\nLine two")
        assertEquals(EditResult.Applied, session.confirmBlankDraft())
        assertFalse(session.state.isBlankDraftMode)
        assertEquals(2, session.state.document.lines.size)
        assertEquals("Line one", session.state.document.lines[0].primary?.fullText())
        assertEquals("Line two", session.state.document.lines[1].primary?.fullText())
    }

    @Test
    fun exportPlanner_catchesInvalidCompanionPartRange_andDistinguishesForceOverwrite() {
        val badCompanionDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 1000L,
                    endMs = 3000L,
                    primary = Vocal(
                        id = "V1",
                        startMs = 1000L,
                        endMs = 3000L,
                        units = listOf(TextUnit("Hello", 1000L, 3000L)),
                        transliterations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                origin = CompanionOrigin.HEADER,
                                parts = listOf(TrackPart("he", startMs = 2000L, endMs = 1500L))
                            )
                        )
                    )
                )
            )
        )
        val invalidPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(badCompanionDoc, LyricSource.ExternalFile("/tmp/a.ttml", "a.ttml", LyricFormat.TTML)),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(invalidPlan is ExportPlan.NeedsEdit)
        assertEquals(EditProblemReason.INVALID_TIME_RANGE, (invalidPlan as ExportPlan.NeedsEdit).problem.reason)

        // Writable-but-lossy (TTML with blocking ReadFinding) -> canForceOverwriteOriginal = true
        val validDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 1000L,
                    endMs = 2000L,
                    primary = Vocal("V1", startMs = 1000L, endMs = 2000L, units = listOf(TextUnit("Hi")))
                )
            )
        )
        val writableLossyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(
                    document = validDoc,
                    source = LyricSource.ExternalFile("/tmp/a.ttml", "a.ttml", LyricFormat.TTML),
                    findings = listOf(ReadFinding(ReadFindingCode.UNREPRESENTED_STRUCTURE, blocksInPlaceOverwrite = true))
                ),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(writableLossyPlan is ExportPlan.OfferCopy)
        val offer = writableLossyPlan as ExportPlan.OfferCopy
        assertTrue(offer.canForceOverwriteOriginal)
        assertNotNull(offer.forceOverwriteOutput)
        assertEquals(ExportFormat.TTML, offer.forceOverwriteOutput?.format)

        // Read-only source (STPP) -> canForceOverwriteOriginal = false
        val readOnlyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(validDoc, LyricSource.EmbeddedStpp("/tmp/song.m4a")),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalReadOnly
            )
        )
        assertTrue(readOnlyPlan is ExportPlan.OfferCopy)
        val roOffer = readOnlyPlan as ExportPlan.OfferCopy
        assertFalse(roOffer.canForceOverwriteOriginal)
        assertNull(roOffer.forceOverwriteOutput)
        assertEquals(CopyReason.SOURCE_READ_ONLY, roOffer.reason)
    }

    @Test
    fun exportPlanner_offscreenMissingTimingLine_reportsExactLineNumber() {
        val lines = (1..20).map { idx ->
            val time = if (idx == 15) null else idx * 1_000L
            DocumentLine(
                id = "L$idx",
                startMs = time,
                primary = Vocal("V$idx", startMs = time, units = listOf(TextUnit("Line $idx")))
            )
        }
        val doc = LyricDocument(sourceFormat = LyricFormat.LRC, lines = lines)
        val session = LyricEditSession(
            LoadedLyrics(doc, LyricSource.ExternalFile("/tmp/long.lrc", "long.lrc", LyricFormat.LRC))
        )
        session.shiftLine("L1", 100L)

        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = session.state.loaded,
                revision = session.state.revision,
                original = session.state.baselineDocument,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(plan is ExportPlan.NeedsEdit)
        val problem = (plan as ExportPlan.NeedsEdit).problem
        assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, problem.reason)
        assertEquals(
            com.ella.music.data.lyrics.export.ReadablePosition.LineNumber(15),
            problem.position
        )
    }
}
