package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.lyrics.export.LrcTimestampPrecision
import com.ella.music.data.lyrics.export.LyricExportRoundTripVerifier
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricExportIntegrityTest {
    private val testSource = LyricSource.Online("test")

    private fun brillianceSection4Ttml(): String = """
        <tt xmlns="http://www.w3.org/ns/ttml"
            xmlns:tts="http://www.w3.org/ns/ttml#styling"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
            xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            itunes:timing="Word" xml:lang="ja">
          <head>
            <metadata>
              <ttm:agent type="person" xml:id="v1"/>
              <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                <translations>
                  <translation type="subtitle" xml:lang="zh-Hans">
                    <text for="L1">前进</text>
                    <text for="L1"><span ttm:role="x-bg" for="bg1">(前进)</span></text>
                    <text for="L2">哪怕仅存一丝光亮</text>
                    <text for="L2"><span ttm:role="x-bg" for="bg2">(哪怕仅存一丝光亮)</span></text>
                  </translation>
                </translations>
                <transliterations>
                  <transliteration xml:lang="ja-Latn">
                    <text for="L2"><span begin="01:11.476" end="01:14.231">tatoe wazuka na hikari demo</span></text>
                    <text for="L2"><span ttm:role="x-bg" for="bg2">(<span begin="01:11.476" end="01:14.231">tatoe wazuka na hikari demo</span>)</span></text>
                  </transliteration>
                </transliterations>
              </iTunesMetadata>
            </metadata>
          </head>
          <body>
            <div>
              <p itunes:key="L1" begin="01:08.500" end="01:10.055">
                <span begin="01:08.500" end="01:08.651">Ri</span><span begin="01:08.651" end="01:10.055">de on</span>
                <span ttm:role="x-bg" xml:id="bg1" begin="01:07.811" end="01:08.580"><span begin="01:07.811" end="01:07.987">(Ri</span><span begin="01:07.987" end="01:08.580">de on)</span></span>
              </p>
              <p itunes:key="L2" begin="01:11.476" end="01:14.231">
                <span begin="01:11.476" end="01:12.034" tts:ruby="container"><span tts:ruby="base">例</span><span tts:ruby="text">たと</span></span><span begin="01:12.034" end="01:14.231">え僅かな光でも</span>
                <span ttm:role="x-bg" xml:id="bg2" begin="01:11.476" end="01:14.231"><span begin="01:11.476" end="01:12.034" tts:ruby="container"><span tts:ruby="base">(例</span><span tts:ruby="text">たと</span></span><span begin="01:12.034" end="01:14.231">え僅かな光でも)</span></span>
              </p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    @Test
    fun brillianceSection4TtmlToElrcPreservesBgOwnershipBareSyntaxAndOmitsBgTrans() {
        val loaded = TtmlReader.read(
            brillianceSection4Ttml(),
            LyricSource.ExternalFile("/music/brilliance.ttml", "brilliance.ttml")
        )!!

        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy

        assertEquals(ExportFormat.ELRC, plan.output.format)
        assertEquals(CopyReason.FORMAT_HAS_LOSS, plan.reason)
        assertFalse(plan.impact.items.any { it.category == ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED })

        val lines = plan.output.text.lines()
        assertEquals(
            listOf(
                "[01:08.500]<01:08.500>Ri<01:08.651>de on<01:10.055>",
                "[bg:<01:07.811>(Ri<01:07.987>de on)<01:08.580>]",
                "[01:08.500]前进",
                "[01:11.476]<01:11.476>例<01:12.034>え僅かな光でも<01:14.231>",
                "[bg:<01:11.476>(例<01:12.034>え僅かな光でも)<01:14.231>]",
                "[01:11.476]哪怕仅存一丝光亮"
            ),
            lines
        )
        assertFalse(plan.output.text.contains("[bg:(前进)]"))
        assertFalse(plan.output.text.contains("[bg:(哪怕仅存一丝光亮)]"))

        val reread = (LrcDocumentReader.read(plan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(4, reread.lines.size)
        assertEquals("Ride on", reread.lines[0].primary?.fullText())
        assertEquals(67_811L, reread.lines[0].backgrounds.single().startMs)
        assertEquals(68_580L, reread.lines[0].backgrounds.single().endMs)
        assertEquals("(Ride on)", reread.lines[0].backgrounds.single().fullText())
        assertTrue(reread.lines[1].backgrounds.isEmpty())
        assertEquals("前进", reread.lines[1].primary?.fullText())

        val projected = projectDocumentForTest(reread)!!
        assertEquals(4, projected.lyrics.size)
        val primaries = projected.lyrics.filter { !it.isBackground }
        val bgs = projected.lyrics.filter { it.isBackground }
        assertEquals(2, primaries.size)
        assertEquals(2, bgs.size)
        assertEquals("Ride on", primaries[0].text)
        assertEquals("前进", primaries[0].translation)
        assertEquals("(Ride on)", bgs[0].text)
        assertEquals(67_811L, bgs[0].timeMs)
        assertEquals(68_580L, bgs[0].endMs)
        assertEquals("例え僅かな光でも", primaries[1].text)
        assertEquals("哪怕仅存一丝光亮", primaries[1].translation)
        assertEquals("(例え僅かな光でも)", bgs[1].text)
    }

    @Test
    fun brillianceSection4TtmlToLrcPromotesTimedBgsWithStableOrderAndRoleOnlyNotice() {
        val loaded = TtmlReader.read(
            brillianceSection4Ttml(),
            LyricSource.ExternalFile("/music/brilliance.ttml", "brilliance.ttml")
        )!!

        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy

        assertEquals(ExportFormat.LRC, plan.output.format)
        assertEquals(CopyReason.FORMAT_HAS_LOSS, plan.reason)
        assertTrue(plan.impact.items.any { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN })
        assertFalse(plan.impact.items.any { it.category == ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED })
        assertEquals(
            1,
            plan.impact.items.count { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN }
        )

        val expectedLines = listOf(
            "[01:07.811](Ride on)",
            "[01:08.500]Ride on",
            "[01:10.055]",
            "[01:08.500]前进",
            "[01:11.476]例え僅かな光でも",
            "[01:14.231]",
            "[01:11.476]哪怕仅存一丝光亮",
            "[01:11.476](例え僅かな光でも)",
            "[01:14.231]"
        )
        assertEquals(expectedLines, plan.output.text.lines())

        val reread = (LrcDocumentReader.read(plan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(
            listOf(
                "(Ride on)",
                "Ride on",
                "前进",
                "例え僅かな光でも",
                "哪怕仅存一丝光亮",
                "(例え僅かな光でも)"
            ),
            reread.lines.map { it.primary?.fullText() }
        )
        assertEquals(
            listOf(67_811L, 68_500L, 68_500L, 71_476L, 71_476L, 71_476L),
            reread.lines.map { it.startMs }
        )
    }

    @Test
    fun multipleConsecutiveBackgroundsAndStandaloneBackgroundPreserveOrderAndBoundaries() {
        // Pattern combining 《花火》(2 bgs after main), 《一万の軌跡》(2 bgs before main),
        // and an independent background-only <p> following a primary line.
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:10.000" end="00:14.000">MainAfter<span ttm:role="x-bg" begin="00:14.500" end="00:15.500"><span begin="00:14.500" end="00:15.500">(First)</span></span><span ttm:role="x-bg" begin="00:16.000" end="00:17.000"><span begin="00:16.000" end="00:17.000">(Second)</span></span></p>
                <p begin="00:22.000" end="00:25.000">MainBefore<span ttm:role="x-bg" begin="00:18.000" end="00:19.000"><span begin="00:18.000" end="00:19.000">(Early1)</span></span><span ttm:role="x-bg" begin="00:20.000" end="00:21.000"><span begin="00:20.000" end="00:21.000">(Early2)</span></span></p>
                <p begin="00:26.000" end="00:28.000"><span ttm:role="x-bg"><span begin="00:26.000" end="00:28.000">(Standalone)</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(ttml, LyricSource.ExternalFile("/music/multi.ttml", "multi.ttml"))!!

        val elrcPlan = ExportPlanner.planExport(
            ExportRequest(loaded, 1L, null, ExportIntent.ExportCopy(ExportFormat.ELRC), TargetState.NewCopyTarget)
        )
        assertTrue("Expected Ready for word-timed multi-bg ELRC, got $elrcPlan", elrcPlan is ExportPlan.Ready)
        val elrcText = (elrcPlan as ExportPlan.Ready).output.text
        val rereadElrc = (LrcDocumentReader.read(elrcText) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(3, rereadElrc.lines.size)
        assertEquals(listOf("(First)", "(Second)"), rereadElrc.lines[0].backgrounds.map { it.fullText() })
        assertEquals(listOf("(Early1)", "(Early2)"), rereadElrc.lines[1].backgrounds.map { it.fullText() })
        assertNull(rereadElrc.lines[2].primary)
        assertEquals("(Standalone)", rereadElrc.lines[2].backgrounds.single().fullText())
        assertEquals(26_000L, rereadElrc.lines[2].backgrounds.single().startMs)

        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(loaded, 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget)
        ) as ExportPlan.OfferCopy
        val rereadLrc = (LrcDocumentReader.read(lrcPlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(
            listOf("MainAfter", "(First)", "(Second)", "(Early1)", "(Early2)", "MainBefore", "(Standalone)"),
            rereadLrc.lines.map { it.primary?.fullText() }
        )
        assertEquals(
            listOf(10_000L, 14_500L, 16_000L, 18_000L, 20_000L, 22_000L, 26_000L),
            rereadLrc.lines.map { it.startMs }
        )
    }

    @Test
    fun untimedAndLegacyBackgroundSemanticsPreservedInElrcWhileUnanchoredStandaloneOmitted() {
        // Untimed attached bg keeps startMs = null; legacy [time][bg:Echo] emits bare [bg:<time>Echo]
        val elrcDoc = LyricDocument(
            sourceFormat = LyricFormat.ELRC,
            lines = listOf(
                DocumentLine(
                    id = "l1",
                    startMs = 1_000L,
                    primary = Vocal("v1", startMs = 1_000L, units = listOf(TextUnit("Main"))),
                    backgrounds = listOf(Vocal("b1", startMs = null, units = listOf(TextUnit("Echo"))))
                ),
                DocumentLine(
                    id = "l2",
                    startMs = 5_000L,
                    primary = null,
                    backgrounds = listOf(Vocal("b2", startMs = 5_000L, units = listOf(TextUnit("Legacy"))))
                )
            )
        )
        val elrcRes = DocumentFormatWriters.write(elrcDoc, ExportFormat.ELRC)
        assertTrue(elrcRes.text.contains("[bg:Echo]"))
        assertTrue(elrcRes.text.contains("[bg:<00:05.00>Legacy]"))
        val reread = (LrcDocumentReader.read(elrcRes.text) as LrcReadOutcome.Parsed).loaded.document
        assertNull(reread.lines[0].backgrounds.single().startMs)
        assertNull(reread.lines[1].primary)
        assertEquals(5_000L, reread.lines[1].backgrounds.single().startMs)

        // Unanchored standalone background is omitted and reports MAIN_OR_BACKGROUND_OMITTED
        val unanchoredStandalone = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1_000L, primary = Vocal("v1", startMs = 1_000L, units = listOf(TextUnit("Hi")))),
                DocumentLine("l2", startMs = null, primary = null, backgrounds = listOf(Vocal("b-no-time", startMs = null, units = listOf(TextUnit("Lost")))))
            )
        )
        val res = DocumentFormatWriters.write(unanchoredStandalone, ExportFormat.ELRC)
        assertTrue(res.losses.any { it.category == ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED && it.detail == ExportLossDetail.BACKGROUND_VOCALS })
        assertFalse(res.text.contains("Lost"))
    }

    @Test
    fun pureTimedBackgroundToLrcIsPlayableAndReportsRoleChangeOnly() {
        val bgOnlyTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:02.000" end="00:04.000"><span ttm:role="x-bg">(Ooh yeah)</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(bgOnlyTtml, LyricSource.ExternalFile("/music/bgonly.ttml", "bgonly.ttml"))!!

        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(loaded, 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget)
        ) as ExportPlan.OfferCopy
        assertEquals(ExportFormat.LRC, lrcPlan.output.format)
        assertEquals(CopyReason.FORMAT_HAS_LOSS, lrcPlan.reason)
        assertTrue(lrcPlan.impact.items.any { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN })
        assertFalse(lrcPlan.impact.items.any { it.category == ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED })

        val reread = (LrcDocumentReader.read(lrcPlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertTrue(reread.isPlayable())
        assertEquals("(Ooh yeah)", projectDocumentForTest(reread)!!.lyrics.single().text)
    }

    @Test
    fun explicitLineEndsAndUnclosedTrailingWordAndNoBgEndLeakage() {
        // 1. Unclosed trailing word leaves endMs null; standalone end later than last word end preserved;
        //    main without end + bg with end leaves main endMs null!
        val elrcInput = """
            [00:01.00]<00:01.00>One<00:02.00>Two
            [00:03.00]<00:03.00>Three<00:04.00>
            [bg:<00:03.20>Echo<00:06.00>]
            [00:05.00]
            [00:07.00]TouchNext
            [00:09.00]
            [00:09.00]NextLine
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(elrcInput, LyricSource.ExternalFile("/music/ends.lrc", "ends.lrc"))!!

        val savePlan = ExportPlanner.planExport(
            ExportRequest(loaded, 1L, null, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
        ) as ExportPlan.Ready
        val out = savePlan.output.text
        val reread = (LrcDocumentReader.read(out) as LrcReadOutcome.Parsed).loaded.document

        // Line 1: unclosed trailing word -> no closing tag, endMs == null
        assertEquals(2000L, reread.lines[0].primary?.units?.get(0)?.endMs)
        assertNull(reread.lines[0].primary?.units?.get(1)?.endMs)
        assertNull(reread.lines[0].endMs)

        // Line 2: standalone end 5000ms after bg 6000ms -> primary endMs == 5000ms (NOT 6000ms!), bg endMs == 6000ms
        assertEquals(5000L, reread.lines[1].endMs)
        assertEquals(5000L, reread.lines[1].primary?.endMs)
        assertEquals(6000L, reread.lines[1].backgrounds.single().endMs)

        // Line 3: explicitEndMs == nextStartMs (9000 == 9000) -> preserved!
        assertEquals(9000L, reread.lines[2].endMs)
        assertEquals(9000L, reread.lines[3].startMs)

        // 2. Main without end + bg with end in ELRC: NEVER use effectiveEndMs() to write bg end as main end!
        val mainNoEndWithBgEnd = LyricDocument(
            sourceFormat = LyricFormat.ELRC,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(
                DocumentLine(
                    id = "l-main",
                    startMs = 1_000L,
                    endMs = null,
                    primary = Vocal("v1", startMs = 1_000L, endMs = null, units = listOf(TextUnit("Main"))),
                    backgrounds = listOf(
                        Vocal(
                            id = "bg1",
                            startMs = 1_500L,
                            endMs = 2_500L,
                            units = listOf(TextUnit("Echo", startMs = 1_500L, endMs = 2_500L, hasExplicitTiming = true))
                        )
                    )
                )
            )
        )
        val mainNoEndPlan = ExportPlanner.planExport(
            ExportRequest(
                LoadedLyrics(mainNoEndWithBgEnd, LyricSource.ExternalFile("/music/noend.lrc", "noend.lrc")),
                1L,
                null,
                ExportIntent.SaveOriginal,
                TargetState.OriginalUnchanged
            )
        ) as ExportPlan.Ready
        val rereadNoEnd = (LrcDocumentReader.read(mainNoEndPlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertNull("Main endMs must stay null even when bg has endMs", rereadNoEnd.lines.single().endMs)
        assertNull(rereadNoEnd.lines.single().primary?.endMs)
        assertEquals(2_500L, rereadNoEnd.lines.single().backgrounds.single().endMs)
    }

    @Test
    fun nativeSameStartDoesNotReportRoundingCollisionWhileDistinctRoundingDoes() {
        val centiWriter: (LyricDocument, ExportFormat, String?) -> FormatWriteResult =
            { d, f, l -> DocumentFormatWriters.write(d, f, l, LrcTimestampPrecision.CENTISECONDS) }

        val nativeSameStart = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1_001L, primary = Vocal("v1", startMs = 1_001L, units = listOf(TextUnit("One")))),
                DocumentLine("l2", startMs = 1_001L, primary = Vocal("v2", startMs = 1_001L, units = listOf(TextUnit("Two"))))
            )
        )
        val nativePlan = ExportPlanner.planExport(
            ExportRequest(
                LoadedLyrics(nativeSameStart, LyricSource.ExternalFile("/music/s.ttml", "s.ttml")),
                1L,
                null,
                ExportIntent.ExportCopy(ExportFormat.LRC),
                TargetState.NewCopyTarget
            ),
            writer = centiWriter
        ) as ExportPlan.OfferCopy
        assertFalse(nativePlan.impact.items.any { it.detail == ExportLossDetail.ROUNDING_COLLISION })
        assertTrue(nativePlan.impact.isMinorPrecisionOnly)

        val distinctColliding = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1_001L, primary = Vocal("v1", startMs = 1_001L, units = listOf(TextUnit("One")))),
                DocumentLine("l2", startMs = 1_008L, primary = Vocal("v2", startMs = 1_008L, units = listOf(TextUnit("Two"))))
            )
        )
        val collisionPlan = ExportPlanner.planExport(
            ExportRequest(
                LoadedLyrics(distinctColliding, LyricSource.ExternalFile("/music/c.ttml", "c.ttml")),
                1L,
                null,
                ExportIntent.ExportCopy(ExportFormat.LRC),
                TargetState.NewCopyTarget
            ),
            writer = centiWriter
        ) as ExportPlan.OfferCopy
        assertTrue(collisionPlan.impact.items.any { it.detail == ExportLossDetail.ROUNDING_COLLISION })
        assertTrue(collisionPlan.impact.requiresConfirmation)
    }

    @Test
    fun editShiftUnchangedSameFormatCopyAndBlockedSourceSummary() {
        val raw = """
            [ti:Track]
            [ar:Singer]
            [offset:250]
            [00:01.00]Same
            [00:02.00]Target
            [00:04.00]Same
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(raw, LyricSource.ExternalFile("/music/shift.lrc", "shift.lrc"))!!

        // 1. Undone edit -> Unchanged
        val unchangedPlan = ExportPlanner.planExport(
            ExportRequest(loaded, revision = 3L, original = loaded.document, intent = ExportIntent.SaveOriginal, destination = TargetState.OriginalUnchanged)
        )
        assertEquals(ExportPlan.Unchanged, unchangedPlan)

        // 2. Shift line 2 by +100ms -> other records, duplicates, metadata, and offset remain untouched
        val shiftedLines = loaded.document.lines.mapIndexed { idx, line ->
            if (idx == 1) line.copy(startMs = line.startMs!! + 100L, primary = line.primary?.let { p -> p.copy(startMs = p.startMs!! + 100L) })
            else line
        }
        val shiftedDoc = loaded.document.copy(lines = shiftedLines)
        val savePlan = ExportPlanner.planExport(
            ExportRequest(loaded.copy(document = shiftedDoc), 1L, loaded.document, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
        ) as ExportPlan.Ready
        val reread = (LrcDocumentReader.read(savePlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(250L, reread.fileOffsetMs)
        assertEquals("Track", reread.metadata.title)
        assertEquals("Singer", reread.metadata.artist)
        assertEquals(listOf("Same", "Target", "Same"), reread.lines.map { it.primary?.fullText() })
        assertEquals(listOf(1000L, 2100L, 4000L), reread.lines.map { it.startMs })

        // 3. Same-format copy goes through writer + re-read verification
        var writerInvoked = false
        val sameFormatCopy = ExportPlanner.planExport(
            ExportRequest(loaded, 0L, loaded.document, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { doc, fmt, lang ->
                writerInvoked = true
                DocumentFormatWriters.write(doc, fmt, lang)
            }
        )
        assertTrue(writerInvoked)
        assertTrue(sameFormatCopy is ExportPlan.Ready)

        // 4. Unrepresented content (orphan untimed text, HTML wrapper, ambiguous multi-start) blocks overwrite and explains risk
        val riskyInputs = listOf(
            "OrphanIntro\n[00:01.00]Hello",
            "<html><body>[00:01.00]A<br>[00:02.00]B</body></html>",
            "[00:01.00][00:01.50]A[00:02.00]B[00:02.50]"
        )
        riskyInputs.forEach { risky ->
            val riskyLoaded = LyricDocumentLoader.load(risky, LyricSource.ExternalFile("/music/risk.lrc", "risk.lrc"))!!
            val riskyPlan = ExportPlanner.planExport(
                ExportRequest(riskyLoaded, 1L, null, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
            ) as ExportPlan.OfferCopy
            assertEquals(CopyReason.READ_FINDINGS_BLOCK_OVERWRITE, riskyPlan.reason)
            assertEquals(TargetScope.NEW_COPY_ONLY, riskyPlan.output.targetScope)
            assertTrue(riskyPlan.impact.items.any { it.detail == ExportLossDetail.UNREPRESENTED_SOURCE_INFO })
            assertTrue(riskyPlan.impact.requiresConfirmation)
        }
    }

    @Test
    fun generateAndVerifyRejectsWriterFailureEmptyMalformedAndUnplayableOutput() {
        val doc = LyricDocumentLoader.load("[00:01.00]Hello", testSource)!!.document
        val badOutputs = listOf(
            "", "<tt><body>",
            "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\">♪</p></div></body></tt>"
        )
        assertNull(ExportPlanner.generateAndVerify(doc, ExportFormat.TTML, writer = { _, _, _ -> error("writer failed") }))
        badOutputs.forEach { text ->
            assertNull(text, ExportPlanner.generateAndVerify(doc, ExportFormat.TTML, writer = { _, fmt, _ ->
                FormatWriteResult(fmt, text, emptyList(), 1)
            }))
        }
        assertNull(ExportPlanner.generateAndVerify(doc, ExportFormat.LRC, writer = { _, fmt, _ ->
            FormatWriteResult(fmt, "[00:01.00]Hello", emptyList(), 0)
        }))
    }
    @Test
    fun lrcAndWordFormatsRetainExplicitExpectedTextTimesBackgroundsAndMetadata() {
        val plain = "[ti:Song]\n[ar:Artist]\n[al:Album]\n[offset:123]\n[00:01.001]Alpha  beta\n[00:02.002]Same\n[00:03.003]Same\n[00:04.004]♪"
        val words = "[ti:Song]\n[ar:Artist]\n[al:Album]\n[offset:123]\n[00:01.001]<00:01.001>Alpha <00:01.501>beta<00:02.002>\n[bg:<00:01.201>Echo<00:01.801>]\n[bg:<00:01.301>Other<00:01.901>]\n[00:03.003]<00:03.003>Sa<00:03.503>me<00:04.004>\n[00:05.005]<00:05.005>Sa<00:05.505>me<00:06.006>"
        for (format in listOf(ExportFormat.LRC, ExportFormat.ELRC, ExportFormat.WORD_LRC)) {
            val input = if (format == ExportFormat.LRC) plain else words
            val expected = (LrcDocumentReader.read(input) as LrcReadOutcome.Parsed).loaded.document
            // Independent expectations ensure the reader has not silently dropped fixture content.
            assertEquals((if (format == ExportFormat.LRC) listOf("Alpha  beta", "Same", "Same", "♪") else listOf("Alpha beta", "Same", "Same")),
                expected.lines.map { it.primary!!.fullText() })
            if (format != ExportFormat.LRC) {
                assertEquals(listOf("Echo", "Other"), expected.lines.first().backgrounds.map { it.fullText() })
                assertEquals(1501L, expected.lines.first().primary!!.units[0].endMs)
            }
            val output = DocumentFormatWriters.write(expected, format)
            LyricExportRoundTripVerifier.assertMatches(expected, output)
            val corruptions = listOf(
                output.text.lineSequence().filterNot { it.contains("Alpha") || it.contains("♪") }.joinToString("\n"),
                output.text.replace("00:01.001", "00:01.101"),
                output.text.replace("Alpha", "Different")
            )
            corruptions.forEach { text ->
                org.junit.Assert.assertThrows(AssertionError::class.java) {
                    LyricExportRoundTripVerifier.assertMatches(expected, output.copy(text = text))
                }
            }
        }
    }

    @Test
    fun richTtmlRetainsRubyMultipleBackgroundsCompanionsAgentsAndMetadata() {
        val doc = TtmlReader.read(brillianceSection4Ttml())!!.document
        val first = doc.lines.first()
        val rich = doc.copy(
            metadata = LyricMetadata(title = "Song", artist = "Artist", album = "Album", songwriters = listOf("Writer")),
            fileOffsetMs = 123L,
            lines = listOf(first.copy(backgrounds = first.backgrounds + doc.lines[1].backgrounds), doc.lines[1], doc.lines[1].copy(id = "duplicate", sourceKey = "L3")).map { line ->
                line.copy(primary = line.primary?.copy(agentIds = listOf("v1")),
                    backgrounds = line.backgrounds.map { it.copy(agentIds = listOf("v1")) })
            }
        )
        assertEquals(listOf("v1"), rich.lines.first().primary!!.agentIds)
        assertEquals(2, rich.lines.first().backgrounds.size)
        assertEquals("たと", rich.lines[1].primary!!.units.first().rubies.single().text)
        assertEquals("前进", rich.lines.first().primary!!.translations.single().fullText())
        LyricExportRoundTripVerifier.assertMatches(rich, DocumentFormatWriters.write(rich, ExportFormat.TTML))
    }

    @Test
    fun roundTripVerifierRejectsDroppedLineChangedTimeMisboundBackgroundAndLostCompanion() {
        val doc = TtmlReader.read(brillianceSection4Ttml())!!.document
        val valid = DocumentFormatWriters.write(doc, ExportFormat.TTML)
        LyricExportRoundTripVerifier.assertMatches(doc, valid)
        val corruptions: List<(org.w3c.dom.Document) -> Unit> = listOf(
            { xml -> LyricExportRoundTripVerifier.elements(xml, "p").last().let { it.parentNode.removeChild(it) }; Unit },
            { xml -> LyricExportRoundTripVerifier.elements(xml, "p").first().setAttribute("end", "01:10.999") },
            { xml ->
                val paragraphs = LyricExportRoundTripVerifier.elements(xml, "p")
                val bg = LyricExportRoundTripVerifier.elements(xml, "span").first {
                    it.getAttributeNS("http://www.w3.org/ns/ttml#metadata", "role") == "x-bg" &&
                        it.parentNode == paragraphs.first()
                }
                paragraphs.last().appendChild(bg)
                Unit
            },
            { xml ->
                val text = xml.getElementsByTagNameNS("http://music.apple.com/lyric-ttml-internal", "text").item(0)
                text.textContent = "Wrong translation"
            }
        )
        corruptions.forEach { mutate ->
            val broken = valid.copy(text = LyricExportRoundTripVerifier.mutateXml(valid.text, mutate))
            org.junit.Assert.assertThrows(AssertionError::class.java) {
                LyricExportRoundTripVerifier.assertMatches(doc, broken)
            }
        }
    }
    @Test
    fun nativeWordFormatsConvertToTtmlWithoutLosingTextOrAbsoluteWordTimes() {
        val samples = mapOf(
            LyricFormat.QRC to "[1000,2000]Hel(1000,1000)lo(2000,1000)",
            LyricFormat.KRC to "[1000,2000]<0,1000,0>Hel<1000,1000,0>lo",
            LyricFormat.YRC to "[1000,2000](1000,1000,0)Hel(2000,1000,0)lo",
            LyricFormat.LYRICIFY to "[1]Hel(1000,1000)lo(2000,1000)"
        )
        samples.forEach { (format, input) ->
            val document = LyricDocumentLoader.load(input, LyricSource.InMemory)!!.document
            assertEquals(format, document.sourceFormat)
            val primary = document.lines.single().primary!!
            assertEquals("Hello", primary.fullText())
            assertEquals(listOf(1000L, 2000L), primary.units.map { it.startMs })
            assertEquals(listOf(2000L, 3000L), primary.units.map { it.endMs })
            LyricExportRoundTripVerifier.assertMatches(document, DocumentFormatWriters.write(document, ExportFormat.TTML))
        }
    }
}
