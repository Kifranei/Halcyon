package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.RubyPart
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.ttml.TtmlReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.ella.music.data.lyrics.*
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.lyrics.export.ReadablePosition
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.metadata.TtmlContentValidator
import java.io.File
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

class ExportPlannerTest {

    private fun simpleLrcDoc(lineText: String = "Hello world", startMs: Long = 1000L): LyricDocument {
        return LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine(
                    id = "line-1",
                    startMs = startMs,
                    primary = Vocal(
                        id = "v-1",
                        startMs = startMs,
                        units = listOf(TextUnit(text = lineText))
                    )
                )
            )
        )
    }

    private fun richTtmlDoc(): LyricDocument {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word" xml:lang="ja">
              <head>
                <metadata>
                  <ttm:agent type="person" xml:id="v1"/>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="zh-Hans">
                        <text for="L1">翻译主唱</text>
                        <text for="L1"><span ttm:role="x-bg" for="bg1">翻译背景</span></text>
                      </translation>
                    </translations>
                    <transliterations>
                      <transliteration xml:lang="ja-Latn">
                        <text for="L1"><span begin="00:01.000" end="00:02.000">hanabi</span></text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p begin="00:01.000" end="00:03.000" ttm:agent="v1" itunes:key="L1">
                    <span begin="00:01.000" end="00:02.000" tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                    <span ttm:role="x-bg" xml:id="bg1" begin="00:02.000" end="00:03.000"><span begin="00:02.000" end="00:03.000">(ah)</span></span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        return TtmlReader.read(xml)!!.document
    }

    @Test
    fun unchangedAndUndoAfterEditReturnUnchangedWithoutPrompt() {
        val original = simpleLrcDoc()
        val source = LyricSource.ExternalFile("/music/song.lrc", "song.lrc")

        // 1. Original untouched
        val planUnchanged = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(original, source),
                revision = 0L,
                original = original,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertEquals(ExportPlan.Unchanged, planUnchanged)

        // 2. Edited and then undone (revision != 0, new session IDs, semantically equal)
        val undone = original.copy(
            lines = original.lines.map { it.copy(id = "new-session-id") }
        )
        val planUndone = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(undone, source),
                revision = 5L,
                original = original,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertEquals(ExportPlan.Unchanged, planUndone)
    }

    @Test
    fun normalLrcEditAndFullTtmlTimingEditAreReadyInPlace() {
        val origLrc = simpleLrcDoc("Old line", 1000L)
        val editedLrc = simpleLrcDoc("New line", 2000L)
        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(editedLrc, LyricSource.ExternalFile("/music/a.lrc", "a.lrc")),
                revision = 1L,
                original = origLrc,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(lrcPlan is ExportPlan.Ready)
        val lrcReady = lrcPlan as ExportPlan.Ready
        assertEquals(ExportFormat.LRC, lrcReady.output.format)
        assertEquals(TargetScope.ORIGINAL_ONLY, lrcReady.output.targetScope)
        assertTrue(lrcReady.output.text.contains("[00:02.00]New line"))

        val origTtml = richTtmlDoc()
        val shiftedTtml = origTtml.copy(
            lines = origTtml.lines.map { it.copy(startMs = (it.startMs ?: 0L) + 100L) }
        )
        val ttmlPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(shiftedTtml, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = origTtml,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(ttmlPlan is ExportPlan.Ready)
        val ttmlReady = ttmlPlan as ExportPlan.Ready
        assertEquals(ExportFormat.TTML, ttmlReady.output.format)
        assertEquals(TargetScope.ORIGINAL_ONLY, ttmlReady.output.targetScope)
    }

    @Test
    fun deduplicatesThirtyRubiesOnOneLineAndEnforcesPriorityAndSampleCap() {
        val thirtyRubies = (1..30).map { i ->
            TextUnit(
                text = "字$i",
                startMs = 1000L + i * 100L,
                endMs = 1050L + i * 100L,
                rubies = listOf(RubyPart(text = "じ$i"))
            )
        }
        val manyLines = (0 until 120).map { idx ->
            val t = 1000L + idx * 1000L + 5L // +5ms triggers centisecond rounding
            DocumentLine(
                id = "SENTINEL_LINE_ID_$idx",
                sourceKey = "SENTINEL_KEY_$idx",
                sourceXmlId = "SENTINEL_XML_ID_$idx",
                startMs = t,
                endMs = t + 900L,
                primary = Vocal(
                    id = "SENTINEL_VOCAL_$idx",
                    agentIds = listOf("v1"),
                    startMs = t,
                    endMs = t + 900L,
                    units = if (idx == 0) thirtyRubies else listOf(
                        TextUnit(
                            text = "詞$idx",
                            startMs = t,
                            endMs = t + 500L,
                            rubies = listOf(RubyPart(text = "し$idx"))
                        )
                    ),
                    translations = listOf(
                        CompanionTrack(CompanionKind.TRANSLATION, "zh-Hans", CompanionOrigin.HEADER, rawText = "译$idx"),
                        CompanionTrack(CompanionKind.TRANSLATION, "en", CompanionOrigin.HEADER, rawText = "tr$idx")
                    ),
                    transliterations = listOf(
                        CompanionTrack(CompanionKind.TRANSLITERATION, "ja-Latn", CompanionOrigin.HEADER, rawText = "romaji$idx")
                    )
                ),
                backgrounds = if (idx < 3) {
                    listOf(
                        Vocal(
                            id = "SENTINEL_BG_$idx",
                            startMs = t + 500L,
                            endMs = t + 850L,
                            units = listOf(
                                TextUnit("bg$idx", startMs = t + 500L, endMs = t + 850L, rubies = listOf(RubyPart("b")))
                            ),
                            translations = listOf(
                                CompanionTrack(CompanionKind.TRANSLATION, "zh-Hans", CompanionOrigin.HEADER, rawText = "背景译$idx")
                            )
                        )
                    )
                } else emptyList()
            )
        }

        val doc = LyricDocument(sourceFormat = LyricFormat.TTML, lines = manyLines)
        val source = LyricSource.ExternalFile(
            path = "/secret/SENTINEL_PATH/song.ttml",
            displayName = "song.ttml",
            contentDigest = "SENTINEL_DIGEST_SHA256"
        )
        val finding = ReadFinding(
            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
            lineId = "SENTINEL_FINDING_LINE_ID",
            lineIndex = 0,
            timeMs = 1005L,
            trackRef = "SENTINEL_TRACK_REF",
            detail = "SENTINEL_INTERNAL_DETAIL_EXCEPTION",
            blocksInPlaceOverwrite = false
        )

        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(doc, source, listOf(finding)),
                revision = 2L,
                original = doc,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            ),
            writer = { d, f, l -> DocumentFormatWriters.write(d, f, l, LrcTimestampPrecision.CENTISECONDS) }
        )
        assertTrue(plan is ExportPlan.OfferCopy)
        val offer = plan as ExportPlan.OfferCopy
        val summary = offer.impact

        // Verify strict priority ordering of categories
        val categoryOrdinals = summary.items.map { it.category.ordinal }
        assertEquals(categoryOrdinals.sorted(), categoryOrdinals)
        assertEquals(
            listOf(ExportLossCategory.TIMING_STRUCTURE_CHANGED, ExportLossCategory.TRANSLATION_OR_READING_OMITTED),
            summary.primaryCategories
        )
        assertEquals(2, summary.remainingCategoryCount) // 4 categories present - 2 primary = 2 remaining

        // Verify deduplication: 30 rubies on line 0 + 1 ruby on each of 119 lines = 120 lines (NOT 149)
        val rubyItem = summary.items.first { it.detail == ExportLossDetail.RUBY }
        assertEquals(120, rubyItem.affectedLineCount)
        assertTrue(rubyItem.samplePositions.size <= 2)

        // Transliteration counted separately (120 lines)
        val translitItem = summary.items.first { it.detail == ExportLossDetail.TRANSLITERATION }
        assertEquals(120, translitItem.affectedLineCount)

        // Timed background promoted to ordinary LRC line: role change counted once per affected paragraph (3 lines)
        val bgItem = summary.items.first { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN }
        assertEquals(3, bgItem.affectedLineCount)
        assertEquals(2, bgItem.samplePositions.size)
        assertFalse(summary.items.any { it.detail == ExportLossDetail.BACKGROUND_VOCALS })

        // Every item capped at <= 2 sample positions
        assertTrue(summary.items.all { it.samplePositions.size <= 2 })

        // Verify ZERO technical sentinel identifiers leak into ImpactSummary
        val summaryDump = summary.toString()
        assertFalse(summaryDump.contains("SENTINEL_"))
    }

    @Test
    fun readOnlyModifiedAmbiguousFindingsAndCopyToOriginalNeverGrantInPlaceWrite() {
        val doc = richTtmlDoc()
        val edited = doc.copy(lines = doc.lines.map { it.copy(startMs = (it.startMs ?: 0L) + 100L) })

        // 1. STPP source (read-only, lossless TTML copy -> empty impact)
        val stppPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(edited, LyricSource.EmbeddedStpp("/music/a.m4a", "SENTINEL_HASH")),
                revision = 1L,
                original = doc,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalReadOnly
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.SOURCE_READ_ONLY, stppPlan.reason)
        assertEquals(TargetScope.NEW_COPY_ONLY, stppPlan.output.targetScope)
        assertTrue(stppPlan.impact.isEmpty())

        // 2. Modified externally during authorization
        val modifiedPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(edited, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = doc,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalModifiedExternally
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.SOURCE_MODIFIED_EXTERNALLY, modifiedPlan.reason)
        assertEquals(TargetScope.NEW_COPY_ONLY, modifiedPlan.output.targetScope)

        // 3. Multi-value ambiguous embedded tag
        val ambiguousTagPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(
                    edited,
                    LyricSource.EmbeddedTag("/music/a.flac", "LYRICS", isAmbiguousMergedValue = true)
                ),
                revision = 1L,
                original = doc,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.SOURCE_AMBIGUOUS, ambiguousTagPlan.reason)
        assertEquals(TargetScope.NEW_COPY_ONLY, ambiguousTagPlan.output.targetScope)

        // 4. Blocking read finding
        val findingPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(
                    edited,
                    LyricSource.ExternalFile("/music/a.ttml", "a.ttml"),
                    findings = listOf(
                        ReadFinding(
                            code = ReadFindingCode.AMBIGUOUS_BACKGROUND_REFERENCE,
                            lineIndex = 0,
                            timeMs = 1000L,
                            detail = "SENTINEL_AMBIGUOUS_DETAIL",
                            blocksInPlaceOverwrite = true
                        )
                    )
                ),
                revision = 1L,
                original = doc,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.READ_FINDINGS_BLOCK_OVERWRITE, findingPlan.reason)
        assertEquals(TargetScope.NEW_COPY_ONLY, findingPlan.output.targetScope)
        assertFalse(findingPlan.impact.toString().contains("SENTINEL_"))

        // 5. Save-as copy choosing original file
        val copyToOriginalPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(edited, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = doc,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.CopyTargetMatchesOriginal
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.COPY_TARGET_MATCHES_ORIGINAL, copyToOriginalPlan.reason)
        assertEquals(TargetScope.NEW_COPY_ONLY, copyToOriginalPlan.output.targetScope)
    }

    @Test
    fun distinguishesMinorPrecisionFromRoundingCollisionAndEmptyLrcAndInvalidRange() {
        val centiWriter: (LyricDocument, ExportFormat, String?) -> FormatWriteResult =
            { d, f, l -> DocumentFormatWriters.write(d, f, l, LrcTimestampPrecision.CENTISECONDS) }

        // 1a. With default millisecond precision, 1009ms is lossless -> Ready
        val precisionDoc = simpleLrcDoc("Line A", startMs = 1009L)
        val msPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(precisionDoc, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = precisionDoc,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue(msPlan is ExportPlan.Ready)
        assertTrue((msPlan as ExportPlan.Ready).output.text.contains("[00:01.009]Line A"))

        // 1b. With centisecond-only target, minor rounding -> isMinorPrecisionOnly = true, requiresConfirmation = false
        val precisionPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(precisionDoc, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = precisionDoc,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            ),
            writer = centiWriter
        ) as ExportPlan.OfferCopy
        assertTrue(precisionPlan.impact.isMinorPrecisionOnly)
        assertFalse(precisionPlan.impact.requiresConfirmation)

        // 2. Rounding collision (1001ms and 1008ms both round to 00:01.00 under centisecond target) -> TIMING_STRUCTURE_CHANGED
        val collisionDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1001L, primary = Vocal("v1", startMs = 1001L, units = listOf(TextUnit("First")))),
                DocumentLine("l2", startMs = 1008L, primary = Vocal("v2", startMs = 1008L, units = listOf(TextUnit("Second"))))
            )
        )
        val collisionPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(collisionDoc, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = collisionDoc,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            ),
            writer = centiWriter
        ) as ExportPlan.OfferCopy
        assertFalse(collisionPlan.impact.isMinorPrecisionOnly)
        assertTrue(collisionPlan.impact.requiresConfirmation)
        assertTrue(collisionPlan.impact.items.any { it.detail == ExportLossDetail.ROUNDING_COLLISION })

        // 3a. Timed background-only exported to LRC -> promoted to playable ordinary LRC line (role change only)
        val bgOnlyDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    id = "l-bg",
                    startMs = 2000L,
                    endMs = 3000L,
                    primary = null,
                    backgrounds = listOf(Vocal("bg1", startMs = 2000L, endMs = 3000L, units = listOf(TextUnit("(ooh)"))))
                )
            )
        )
        val bgPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(bgOnlyDoc, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = bgOnlyDoc,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.FORMAT_HAS_LOSS, bgPlan.reason)
        assertEquals(ExportFormat.LRC, bgPlan.output.format)
        assertTrue(bgPlan.output.text.contains("[00:02.00](ooh)"))
        assertTrue(bgPlan.output.text.contains("[00:03.00]"))
        assertTrue(bgPlan.impact.items.any { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN })
        assertFalse(bgPlan.impact.items.any { it.detail == ExportLossDetail.BACKGROUND_VOCALS })

        // 3b. Unanchored untimed background with ♪ primary exported to LRC -> offers TTML copy with REQUESTED_FORMAT_EMPTY
        val unanchoredBgDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    id = "l-unanchored",
                    startMs = 2000L,
                    primary = Vocal("v-note", startMs = 2000L, units = listOf(TextUnit("♪"))),
                    backgrounds = listOf(Vocal("bg-untimed", startMs = null, units = listOf(TextUnit("(ooh)"))))
                )
            )
        )
        val unanchoredPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(unanchoredBgDoc, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = unanchoredBgDoc,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.REQUESTED_FORMAT_EMPTY, unanchoredPlan.reason)
        assertEquals(ExportFormat.TTML, unanchoredPlan.output.format)
        assertTrue(unanchoredPlan.output.text.contains("(ooh)"))

        // 4. Invalid time range (endMs < startMs) -> NeedsEdit pointing to line 2
        val invalidDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, endMs = 2000L, primary = Vocal("v1", startMs = 1000L, endMs = 2000L, units = listOf(TextUnit("OK")))),
                DocumentLine("l2", startMs = 5000L, endMs = 4000L, primary = Vocal("v2", startMs = 5000L, endMs = 4000L, units = listOf(TextUnit("Broken"))))
            )
        )
        val invalidPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(invalidDoc, LyricSource.ExternalFile("/music/a.ttml", "a.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        ) as ExportPlan.NeedsEdit
        assertEquals(EditProblemReason.INVALID_TIME_RANGE, invalidPlan.problem.reason)
        assertEquals(ReadablePosition.LineNumber(2), invalidPlan.problem.position)
    }

    @Test
    fun writerExceptionOrUnexpectedlyDroppedPrimaryTextReturnsGenerationFailed() {
        val doc = simpleLrcDoc("Important lyric text", 1000L)
        val req = ExportRequest(
            lyrics = LoadedLyrics(doc, LyricSource.ExternalFile("/music/a.lrc", "a.lrc")),
            revision = 1L,
            original = null,
            intent = ExportIntent.ExportCopy(ExportFormat.LRC),
            destination = TargetState.NewCopyTarget
        )

        val exceptionPlan = ExportPlanner.planExport(req) { _, _, _ ->
            error("SENTINEL_CRASH_MESSAGE")
        }
        assertEquals(ExportPlan.GenerationFailed, exceptionPlan)

        val droppedTextPlan = ExportPlanner.planExport(req) { _, fmt, _ ->
            FormatWriteResult(format = fmt, text = "[00:01.00]", losses = emptyList(), emittedLineCount = 1)
        }
        assertEquals(ExportPlan.GenerationFailed, droppedTextPlan)
    }

    @Test
    fun stackedRisksProduceSingleMergedOfferCopyAndSingleImpactSummary() {
        val doc = richTtmlDoc()
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(
                    document = doc,
                    source = LyricSource.EmbeddedStpp("/music/a.m4a", "SENTINEL_STPP_DIGEST"),
                    findings = listOf(
                        ReadFinding(
                            code = ReadFindingCode.DUPLICATE_LINE_KEY,
                            lineIndex = 0,
                            timeMs = 1000L,
                            detail = "SENTINEL_DUP_KEY",
                            blocksInPlaceOverwrite = true
                        )
                    )
                ),
                revision = 3L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.CopyTargetMatchesOriginal
            )
        ) as ExportPlan.OfferCopy

        assertEquals(CopyReason.COPY_TARGET_MATCHES_ORIGINAL, plan.reason)
        assertTrue(plan.secondaryReasons.contains(CopyReason.READ_FINDINGS_BLOCK_OVERWRITE))
        assertTrue(plan.secondaryReasons.contains(CopyReason.FORMAT_HAS_LOSS))
        assertEquals(TargetScope.NEW_COPY_ONLY, plan.output.targetScope)
        assertTrue(plan.impact.hasSourceRisk)
        assertTrue(plan.impact.items.any { it.detail == ExportLossDetail.UNREPRESENTED_SOURCE_INFO })
        assertTrue(plan.impact.items.any { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN })
        assertFalse(plan.impact.toString().contains("SENTINEL_"))
    }

    @Test
    fun untimedPrimaryMaskedByTimedBackgroundNeedsEditWhilePureBgAndPlaceholderSucceed() {
        val ttmlWithUntimedPrimary = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p>Main<span ttm:role="x-bg" begin="1s">Echo</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedUntimedPrimary = TtmlReader.read(
            ttmlWithUntimedPrimary,
            LyricSource.ExternalFile("/music/untimed-primary.ttml", "untimed-primary.ttml")
        )!!

        val intents = listOf(
            ExportIntent.SaveOriginal to TargetState.OriginalUnchanged,
            ExportIntent.ExportCopy(ExportFormat.LRC) to TargetState.NewCopyTarget,
            ExportIntent.ExportCopy(ExportFormat.ELRC) to TargetState.NewCopyTarget,
            ExportIntent.ExportCopy(ExportFormat.TTML) to TargetState.NewCopyTarget
        )
        intents.forEach { (intent, destination) ->
            val plan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = loadedUntimedPrimary,
                    revision = 1L,
                    original = null,
                    intent = intent,
                    destination = destination
                )
            )
            assertTrue("Expected NeedsEdit for $intent, got $plan", plan is ExportPlan.NeedsEdit)
            val needsEdit = plan as ExportPlan.NeedsEdit
            assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, needsEdit.problem.reason)
            assertEquals(ReadablePosition.LineNumber(1), needsEdit.problem.position)
        }

        // Pure background with timed bg succeeds for save and export (LRC, ELRC, TTML)
        val pureBgTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p><span ttm:role="x-bg" begin="1s">Echo</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedPureBg = TtmlReader.read(
            pureBgTtml,
            LyricSource.ExternalFile("/music/pure-bg.ttml", "pure-bg.ttml")
        )!!
        intents.forEach { (intent, destination) ->
            val plan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = loadedPureBg,
                    revision = 1L,
                    original = null,
                    intent = intent,
                    destination = destination
                )
            )
            assertTrue(
                "Expected Ready or OfferCopy for pure bg with $intent, got $plan",
                plan is ExportPlan.Ready || plan is ExportPlan.OfferCopy
            )
        }

        // Ignorable placeholder primary (♪) + timed background succeeds for save and export (LRC, ELRC, TTML)
        val placeholderWithTimedBgTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p>♪<span ttm:role="x-bg" begin="1s">Echo</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedPlaceholderBg = TtmlReader.read(
            placeholderWithTimedBgTtml,
            LyricSource.ExternalFile("/music/placeholder-bg.ttml", "placeholder-bg.ttml")
        )!!
        intents.forEach { (intent, destination) ->
            val plan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = loadedPlaceholderBg,
                    revision = 1L,
                    original = null,
                    intent = intent,
                    destination = destination
                )
            )
            assertTrue(
                "Expected Ready or OfferCopy for ♪ + timed bg with $intent, got $plan",
                plan is ExportPlan.Ready || plan is ExportPlan.OfferCopy
            )
        }
    }

    @Test
    fun ttmlUnclosedLastWordDoesNotDeriveBogusEndWhileExplicitParagraphEndPreserved() {
        val unclosedLastWordTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1s"><span begin="1s" end="2s">A</span><span begin="2s">B</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedUnclosed = TtmlReader.read(
            unclosedLastWordTtml,
            LyricSource.ExternalFile("/music/unclosed.ttml", "unclosed.ttml")
        )!!
        val unclosedLine = loadedUnclosed.document.lines.single()
        assertNull(unclosedLine.endMs)
        assertNull(unclosedLine.primary?.endMs)
        assertEquals(2_000L, unclosedLine.primary?.units?.get(0)?.endMs)
        assertNull(unclosedLine.primary?.units?.get(1)?.endMs)

        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedUnclosed,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertTrue(lrcPlan.output.text.contains("[00:01.00]AB"))
        assertFalse(lrcPlan.output.text.contains("[00:02.00]"))

        val ttmlPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedUnclosed,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Expected Ready for unclosed TTML round-trip, got $ttmlPlan", ttmlPlan is ExportPlan.Ready)

        // Control case: explicit paragraph end="4s" is preserved even when last word is unclosed
        val explicitEndTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1s" end="4s"><span begin="1s" end="2s">A</span><span begin="2s">B</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedExplicit = TtmlReader.read(
            explicitEndTtml,
            LyricSource.ExternalFile("/music/explicit-end.ttml", "explicit-end.ttml")
        )!!
        val explicitLine = loadedExplicit.document.lines.single()
        assertEquals(4_000L, explicitLine.endMs)
        assertEquals(4_000L, explicitLine.primary?.endMs)
        assertNull(explicitLine.primary?.units?.get(1)?.endMs)

        val explicitLrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedExplicit,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertTrue(explicitLrcPlan.output.text.contains("[00:01.00]AB"))
        assertTrue(explicitLrcPlan.output.text.contains("[00:04.00]"))
    }

    @Test
    fun ttmlRereadVerificationDetectsCorruptedCompanionTrack() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s">Main<span ttm:role="x-translation">Original</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(
            ttml,
            LyricSource.ExternalFile("/music/translation.ttml", "translation.ttml")
        )!!

        val corruptWriter: (LyricDocument, ExportFormat, String?) -> FormatWriteResult = { doc, fmt, lang ->
            val res = DocumentFormatWriters.write(doc, fmt, lang)
            res.copy(text = res.text.replace("Original", "Corrupt"))
        }

        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            ),
            writer = corruptWriter
        )
        assertEquals(ExportPlan.GenerationFailed, plan)
    }

    @Test
    fun exportPlannerAcceptsRubyTtmlAndRejectsDroppedDuplicateOrTranslationOnlyPrimary() {
        val rubyTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word" xml:lang="ja">
              <body><div>
                <p begin="00:01.000" end="00:03.000" itunes:key="L1">
                  <span begin="00:01.000" end="00:02.000" tts:ruby="container"><span tts:ruby="base">運命</span><span tts:ruby="text">さだめ</span></span><span begin="00:02.000" end="00:03.000">なら</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(rubyTtml, LyricSource.ExternalFile("/music/a.ttml", "a.ttml"))!!
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Expected Ready for Ruby TTML, got $plan", plan is ExportPlan.Ready)

        // Anti-case 1: Two identical lines, buggy writer drops the second one -> GenerationFailed
        val dupDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Same line")))),
                DocumentLine("l2", startMs = 3000L, primary = Vocal("v2", startMs = 3000L, units = listOf(TextUnit("Same line"))))
            )
        )
        val droppedDupPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(dupDoc, LyricSource.ExternalFile("/music/dup.lrc", "dup.lrc")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) { _, fmt, _ ->
            FormatWriteResult(fmt, "[00:01.00]Same line", emptyList(), emittedLineCount = 1)
        }
        assertEquals(ExportPlan.GenerationFailed, droppedDupPlan)

        // Anti-case 2: Primary text appears only inside a translation -> GenerationFailed
        val trOnlyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(
                    LyricDocument(
                        sourceFormat = LyricFormat.LRC,
                        lines = listOf(
                            DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Original"))))
                        )
                    ),
                    LyricSource.ExternalFile("/music/tr.lrc", "tr.lrc")
                ),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) { _, fmt, _ ->
            FormatWriteResult(fmt, "[00:01.00]WrongPrimary\n[00:01.00]Original", emptyList(), emittedLineCount = 1)
        }
        assertEquals(ExportPlan.GenerationFailed, trOnlyPlan)
    }

    @Test
    fun untimedLineAndEstimatedPlainTextFallbackRequireEditInsteadOfReady() {
        val partialDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("a")))),
                DocumentLine("l2", startMs = null, primary = Vocal("v2", startMs = null, units = listOf(TextUnit("b"))))
            )
        )
        val partialPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(partialDoc, LyricSource.ExternalFile("/music/p.lrc", "p.lrc")),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(partialPlan is ExportPlan.NeedsEdit)
        val partialEdit = partialPlan as ExportPlan.NeedsEdit
        assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, partialEdit.problem.reason)
        assertEquals(ReadablePosition.LineNumber(2), partialEdit.problem.position)

        val plainFallback = LyricDocumentLoader.loadPlainTextFallback(
            rawContent = "Line one\nLine two",
            source = LyricSource.EmbeddedTag("/music/p.mp3", "USLT")
        )!!
        val fallbackPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = plainFallback,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue(fallbackPlan is ExportPlan.NeedsEdit)
        assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, (fallbackPlan as ExportPlan.NeedsEdit).problem.reason)
        assertEquals(ReadablePosition.LineNumber(1), fallbackPlan.problem.position)
    }

    @Test
    fun writersEmitAsciiTimestampsUnderArabicLocale() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("ar"))
            val doc = LyricDocument(
                sourceFormat = LyricFormat.TTML,
                lines = listOf(
                    DocumentLine(
                        id = "l1",
                        startMs = 1234L,
                        endMs = 3456L,
                        primary = Vocal(
                            id = "v1",
                            startMs = 1234L,
                            endMs = 3456L,
                            units = listOf(TextUnit("Hello", startMs = 1234L, endMs = 3456L, hasExplicitTiming = true))
                        )
                    )
                )
            )
            val ttml = TtmlWriter.write(doc)
            assertTrue(ttml.contains("""begin="00:01.234""""))
            assertTrue(TtmlContentValidator.isValidTtmlLyrics(ttml))

            val lrc = DocumentFormatWriters.write(doc, ExportFormat.LRC).text
            assertTrue(lrc.contains("[00:01.234]Hello"))

            val elrc = DocumentFormatWriters.write(doc, ExportFormat.ELRC).text
            assertTrue(elrc.contains("[00:01.234]<00:01.234>Hello<00:03.456>"))
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun standaloneEndMarkerAndOverlappingEndReportTimingLoss() {
        val lrcWithEnd = "[00:01.00]Hello\n[00:04.00]\n[00:05.00]Next"
        val loadedLrc = LyricDocumentLoader.load(lrcWithEnd, LyricSource.InMemory)!!
        val writtenLrc = DocumentFormatWriters.write(loadedLrc.document, ExportFormat.LRC)
        assertTrue(writtenLrc.text.contains("[00:04.00]"))

        val overlappingDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, endMs = 5000L, primary = Vocal("v1", startMs = 1000L, endMs = 5000L, units = listOf(TextUnit("First")))),
                DocumentLine("l2", startMs = 3000L, endMs = 6000L, primary = Vocal("v2", startMs = 3000L, endMs = 6000L, units = listOf(TextUnit("Second"))))
            )
        )
        val overlapRes = DocumentFormatWriters.write(overlappingDoc, ExportFormat.LRC)
        assertTrue(overlapRes.losses.any { it.category == ExportLossCategory.TIMING_STRUCTURE_CHANGED })
    }

    @Test
    fun positiveOffsetClampsDisplayWithoutChangingSourceTimeline() {
        val clampedLrc = "[offset:200]\n[00:00.10]Hello"
        val loadedClamped = LyricDocumentLoader.load(clampedLrc, LyricSource.ExternalFile("/music/c.lrc", "c.lrc"))!!
        assertEquals(100L, loadedClamped.document.lines.single().startMs)
        assertEquals(200L, loadedClamped.document.fileOffsetMs)
        assertEquals(0L, projectDocumentForTest(loadedClamped.document)!!.lyrics.single().timeMs)
        assertTrue(loadedClamped.findings.none { it.blocksInPlaceOverwrite })
        val clampedPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedClamped,
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(clampedPlan is ExportPlan.Ready)
        assertTrue((clampedPlan as ExportPlan.Ready).output.text.contains("[offset:200]"))
        assertTrue(clampedPlan.output.text.contains("[00:00.10]Hello"))
    }

    @Test
    fun lrcCoreMetadataSurvivesTtmlExport() {
        val metaDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            metadata = LyricMetadata(title = "Song", artist = "Singer", album = "Album"),
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Line"))))
            )
        )
        val metaTtml = TtmlWriter.write(metaDoc)
        val rereadMeta = TtmlReader.read(metaTtml)!!.document
        assertEquals("Song", rereadMeta.metadata.title)
        assertEquals("Singer", rereadMeta.metadata.artist)
        assertEquals("Album", rereadMeta.metadata.album)
    }

    @Test
    fun endToEndTempFileAndStppProvenanceFlowThroughExportPlanner() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "halcyon_e2e_${System.nanoTime()}").apply { mkdirs() }
        try {
            val ttmlContent = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:01.000" end="00:02.000">Hello</p></div></body></tt>"""
            val sidecar = File(tmpDir, "track.ttml").apply { writeText(ttmlContent) }

            val fileLoaded = LyricDocumentLoader.load(
                rawContent = sidecar.readText(),
                source = LyricSource.ExternalFile(
                    path = sidecar.absolutePath,
                    displayName = sidecar.name,
                    contentDigest = LyricDocumentLoader.sha256Hex(ttmlContent)
                )
            )!!
            val shifted = fileLoaded.document.copy(
                lines = fileLoaded.document.lines.map { it.copy(startMs = 1100L) }
            )
            val saveFilePlan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = fileLoaded.copy(document = shifted),
                    revision = 1L,
                    original = fileLoaded.document,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalUnchanged
                )
            )
            assertTrue(saveFilePlan is ExportPlan.Ready)
            assertEquals(TargetScope.ORIGINAL_ONLY, (saveFilePlan as ExportPlan.Ready).output.targetScope)

            val stppLoaded = LyricDocumentLoader.load(
                rawContent = ttmlContent,
                source = LyricSource.EmbeddedStpp("/music/track.m4a", LyricDocumentLoader.sha256Hex(ttmlContent))
            )!!
            val saveStppPlan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = stppLoaded.copy(document = shifted),
                    revision = 1L,
                    original = stppLoaded.document,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalReadOnly
                )
            )
            assertTrue(saveStppPlan is ExportPlan.OfferCopy)
            val stppOffer = saveStppPlan as ExportPlan.OfferCopy
            assertEquals(CopyReason.SOURCE_READ_ONLY, stppOffer.reason)
            assertEquals(TargetScope.NEW_COPY_ONLY, stppOffer.output.targetScope)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun lrcWithOnlyArtistAndAlbumExportsNamespaceAwareValidTtml() {
        val lrc = "[ar:ABC]\n[al:DEF]\n[00:01.00]Hello"
        val loaded = LyricDocumentLoader.load(lrc, LyricSource.ExternalFile("/music/a.lrc", "a.lrc"))!!
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue(plan is ExportPlan.Ready)
        val xml = (plan as ExportPlan.Ready).output.text
        assertTrue(xml.contains("xmlns:amll="))

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val dom = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        assertEquals("tt", dom.documentElement.localName)
    }

    @Test
    fun lrcAndElrcExportHandleNotePlaceholderAndSimultaneousPrimaryLines() {
        val placeholderDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("♪")))),
                DocumentLine("l2", startMs = 2000L, primary = Vocal("v2", startMs = 2000L, units = listOf(TextUnit("Hello"))))
            )
        )
        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(placeholderDoc, LyricSource.ExternalFile("/music/n.ttml", "n.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertFalse("LRC with ♪ placeholder should not fail", lrcPlan is ExportPlan.GenerationFailed)

        val elrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(placeholderDoc, LyricSource.ExternalFile("/music/n.ttml", "n.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertFalse("ELRC with ♪ placeholder should not fail", elrcPlan is ExportPlan.GenerationFailed)

        val simultaneousDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("One")))),
                DocumentLine("l2", startMs = 1000L, primary = Vocal("v2", startMs = 1000L, units = listOf(TextUnit("Two"))))
            )
        )
        val simPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(simultaneousDoc, LyricSource.ExternalFile("/music/s.ttml", "s.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Simultaneous 1s lines without role loss should not fabricate rounding collision, got $simPlan", simPlan is ExportPlan.Ready)
    }
}
