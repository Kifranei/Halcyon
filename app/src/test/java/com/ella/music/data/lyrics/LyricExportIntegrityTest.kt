package com.ella.music.data.lyrics

import com.ella.music.R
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
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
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
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsLine
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginLyricsWord
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.plugin.source.toLyricDocument
import com.ella.music.ui.components.LyricExportLossFormatter
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertEquals(2, projected.lyrics.size)
        assertEquals("Ride on", projected.lyrics[0].text)
        assertEquals("前进", projected.lyrics[0].translation)
        assertEquals("(Ride on)", projected.lyrics[0].backgroundText)
        assertEquals(67_811L, projected.lyrics[0].backgroundStartMs)
        assertEquals(68_580L, projected.lyrics[0].backgroundEndMs)
        assertEquals("例え僅かな光でも", projected.lyrics[1].text)
        assertEquals("哪怕仅存一丝光亮", projected.lyrics[1].translation)
        assertEquals("(例え僅かな光でも)", projected.lyrics[1].backgroundText)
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
            plan.impact.notices.count { it == "背景人声将作为普通歌词保留，同一时间的歌词可能合并显示" }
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
    fun faultyWritersMutatingOnlyTimestampsSwappingBgDroppingDupStrippingSpacesOrDemotingMainFailAcrossAllFormats() {
        // Fixture for LRC & ELRC & TTML
        val richElrc = LyricDocument(
            sourceFormat = LyricFormat.ELRC,
            timingKind = LyricTimingKind.WORD,
            metadata = LyricMetadata(title = "Song", artist = "Artist", album = "Album"),
            fileOffsetMs = 100L,
            lines = listOf(
                DocumentLine(
                    id = "l1",
                    startMs = 1_000L,
                    endMs = 3_000L,
                    primary = Vocal(
                        id = "v1",
                        startMs = 1_000L,
                        endMs = 3_000L,
                        units = listOf(
                            TextUnit("Hello", 1_000L, 1_500L, hasExplicitTiming = true),
                            TextUnit(" ", hasExplicitTiming = false),
                            TextUnit("world", 1_800L, 2_500L, hasExplicitTiming = true)
                        )
                    ),
                    backgrounds = listOf(
                        Vocal(
                            id = "bg1",
                            startMs = 1_200L,
                            endMs = 2_000L,
                            units = listOf(TextUnit("Echo", 1_200L, 2_000L, hasExplicitTiming = true))
                        )
                    )
                ),
                DocumentLine(
                    id = "l2",
                    startMs = 4_000L,
                    endMs = 6_000L,
                    primary = Vocal(
                        id = "v2",
                        startMs = 4_000L,
                        endMs = 6_000L,
                        units = listOf(TextUnit("Hello  world", 4_000L, 6_000L, hasExplicitTiming = true))
                    )
                ),
                DocumentLine(
                    id = "l3",
                    startMs = 7_000L,
                    endMs = 9_000L,
                    primary = Vocal(
                        id = "v3",
                        startMs = 7_000L,
                        endMs = 9_000L,
                        units = listOf(TextUnit("Hello  world", 7_000L, 9_000L, hasExplicitTiming = true))
                    )
                )
            )
        )

        val validElrc = DocumentFormatWriters.write(richElrc, ExportFormat.ELRC)
        val validTtml = TtmlWriter.write(richElrc)

        // 1a. ELRC faulty writer: only mutate word timestamp (text unchanged)
        val elrcBadTime = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.ELRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validElrc.copy(format = fmt, text = validElrc.text.replace("<00:01.80>", "<00:01.90>")) }
        )
        assertEquals(ExportPlan.GenerationFailed, elrcBadTime)

        // 1b. ELRC faulty writer: mutate standalone endMs (3000 -> 3500)
        val elrcBadEnd = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.ELRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validElrc.copy(format = fmt, text = validElrc.text.replace("[00:03.00]", "[00:03.50]")) }
        )
        assertEquals(ExportPlan.GenerationFailed, elrcBadEnd)

        // 1c. ELRC faulty writer: swap background onto line 2 instead of line 1
        val elrcSwappedBg = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.ELRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ ->
                val swapped = validElrc.text
                    .replace("[bg:<00:01.20>Echo<00:02.00>]\n", "")
                    .replace("[00:04.00]<00:04.00>Hello  world<00:06.00>", "[00:04.00]<00:04.00>Hello  world<00:06.00>\n[bg:<00:01.20>Echo<00:02.00>]")
                validElrc.copy(format = fmt, text = swapped)
            }
        )
        assertEquals(ExportPlan.GenerationFailed, elrcSwappedBg)

        // 1d. ELRC faulty writer: strip significant double space
        val elrcStripSpace = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.ELRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validElrc.copy(format = fmt, text = validElrc.text.replace("Hello  world", "Hello world")) }
        )
        assertEquals(ExportPlan.GenerationFailed, elrcStripSpace)

        // 2a. LRC faulty writer: only mutate line timestamp (text unchanged)
        val plainLrcDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine("l1", startMs = 1_000L, endMs = 2_000L, primary = Vocal("v1", startMs = 1_000L, endMs = 2_000L, units = listOf(TextUnit("Alpha  beta")))),
                DocumentLine("l2", startMs = 2_000L, primary = Vocal("v2", startMs = 2_000L, units = listOf(TextUnit("Gamma")))),
                DocumentLine("l3", startMs = 3_000L, primary = Vocal("v3", startMs = 3_000L, units = listOf(TextUnit("Gamma"))))
            )
        )
        val validLrc = DocumentFormatWriters.write(plainLrcDoc, ExportFormat.LRC)
        val lrcMutatedStart = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(plainLrcDoc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validLrc.copy(format = fmt, text = validLrc.text.replace("[00:01.00]Alpha  beta", "[00:01.50]Alpha  beta")) }
        )
        assertEquals(ExportPlan.GenerationFailed, lrcMutatedStart)

        // 2b. LRC faulty writer: drop explicit endMs == nextStartMs
        val lrcDroppedEnd = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(plainLrcDoc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validLrc.copy(format = fmt, text = "[00:01.00]Alpha  beta\n[00:02.00]Gamma\n[00:03.00]Gamma") }
        )
        assertEquals(ExportPlan.GenerationFailed, lrcDroppedEnd)

        // 2c. LRC faulty writer: drop 2nd duplicate, strip whitespace, or demote main to untimed translation
        val lrcDropDup = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(plainLrcDoc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validLrc.copy(format = fmt, text = "[00:01.00]Alpha  beta\n[00:02.00]\n[00:02.00]Gamma") }
        )
        assertEquals(ExportPlan.GenerationFailed, lrcDropDup)

        val lrcDemote = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(plainLrcDoc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> validLrc.copy(format = fmt, text = "[00:01.00]Alpha  beta\nGamma\n[00:03.00]Gamma") }
        )
        assertEquals(ExportPlan.GenerationFailed, lrcDemote)

        // 3a. TTML faulty writer: only mutate paragraph/word/bg timestamps (text unchanged)
        val ttmlBadLineEnd = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.TTML), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> FormatWriteResult(fmt, validTtml.replace("""end="00:03.000"""", """end="00:03.500""""), emptyList(), 3) }
        )
        assertEquals(ExportPlan.GenerationFailed, ttmlBadLineEnd)

        val ttmlBadWordTime = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.TTML), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> FormatWriteResult(fmt, validTtml.replace("""begin="00:01.800"""", """begin="00:01.900""""), emptyList(), 3) }
        )
        assertEquals(ExportPlan.GenerationFailed, ttmlBadWordTime)

        val ttmlBadBgTime = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.TTML), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> FormatWriteResult(fmt, validTtml.replace("""begin="00:01.200"""", """begin="00:01.300""""), emptyList(), 3) }
        )
        assertEquals(ExportPlan.GenerationFailed, ttmlBadBgTime)

        // 3b. TTML faulty writer: swap bg between lines, strip significant double space, drop duplicate, or demote main to translation
        val ttmlStripSpace = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.TTML), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> FormatWriteResult(fmt, validTtml.replace("Hello  world", "Hello world"), emptyList(), 3) }
        )
        assertEquals(ExportPlan.GenerationFailed, ttmlStripSpace)

        val ttmlSwappedBg = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.TTML), TargetState.NewCopyTarget),
            writer = { _, fmt, _ ->
                val bgSpan = """<span ttm:role="x-bg" begin="00:01.200" end="00:02.000"><span begin="00:01.200" end="00:02.000">Echo</span></span>"""
                val moved = validTtml
                    .replace(bgSpan, "")
                    .replace("""<span begin="00:04.000" end="00:06.000">Hello  world</span>""", """<span begin="00:04.000" end="00:06.000">Hello  world</span>$bgSpan""")
                FormatWriteResult(fmt, moved, emptyList(), 3)
            }
        )
        assertEquals(ExportPlan.GenerationFailed, ttmlSwappedBg)

        val ttmlDemoteMainToTrans = ExportPlanner.planExport(
            ExportRequest(LoadedLyrics(richElrc, LyricSource.InMemory), 1L, null, ExportIntent.ExportCopy(ExportFormat.TTML), TargetState.NewCopyTarget),
            writer = { _, fmt, _ ->
                val demoted = validTtml.replace(
                    """<p begin="00:07.000" end="00:09.000"><span begin="00:07.000" end="00:09.000">Hello  world</span></p>""",
                    """<p begin="00:07.000" end="00:09.000"><span begin="00:07.000" end="00:09.000">Wrong</span><span ttm:role="x-translation">Hello  world</span></p>"""
                )
                FormatWriteResult(fmt, demoted, emptyList(), 3)
            }
        )
        assertEquals(ExportPlan.GenerationFailed, ttmlDemoteMainToTrans)
    }

    @Test
    fun editShiftUnchangedSameFormatCopyAndBlockedSourceSummaryNotices() {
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

        val sameFormatFaulty = ExportPlanner.planExport(
            ExportRequest(loaded, 0L, loaded.document, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, fmt, _ -> FormatWriteResult(fmt, "[00:01.00]Same", emptyList(), 1) }
        )
        assertEquals(ExportPlan.GenerationFailed, sameFormatFaulty)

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
            assertTrue(riskyPlan.impact.notices.any { it.contains("遗漏") || it.contains("未建模") })
        }
    }

    @Test
    fun exportPlannerGenerateAndVerifyRejectsCorruptedWriters() {
        val doc = LyricDocumentLoader.load(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:00:01.000" end="00:00:03.000">
                  <span begin="00:00:01.000" end="00:00:02.000">Hello </span>
                  <span begin="00:00:02.000" end="00:00:03.000">world</span>
                  <span ttm:role="x-bg" begin="00:00:02.500" end="00:00:03.000">(yeah)</span>
                </p>
                <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
              </div></body>
            </tt>
            """.trimIndent(),
            testSource
        )!!.document

        // Dropped line
        val droppedLine = ExportPlanner.generateAndVerify(
            document = doc,
            format = ExportFormat.TTML,
            writer = { _, _, _ ->
                FormatWriteResult(
                    format = ExportFormat.TTML,
                    text = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:00:01.000" end="00:00:03.000">Hello world</p></div></body></tt>""",
                    losses = emptyList(),
                    emittedLineCount = 1
                )
            }
        )
        assertNull(droppedLine)

        // Altered word timing
        val alteredTiming = ExportPlanner.generateAndVerify(
            document = doc,
            format = ExportFormat.TTML,
            writer = { _, _, _ ->
                FormatWriteResult(
                    format = ExportFormat.TTML,
                    text = """
                    <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                      <body><div>
                        <p begin="00:00:01.000" end="00:00:03.000">
                          <span begin="00:00:01.000" end="00:00:01.200">Hello </span>
                          <span begin="00:00:01.200" end="00:00:03.000">world</span>
                          <span ttm:role="x-bg" begin="00:00:02.500" end="00:00:03.000">(yeah)</span>
                        </p>
                        <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
                      </div></body>
                    </tt>
                    """.trimIndent(),
                    losses = emptyList(),
                    emittedLineCount = 2
                )
            }
        )
        assertNull(alteredTiming)

        // Misbound background (background dropped)
        val missingBg = ExportPlanner.generateAndVerify(
            document = doc,
            format = ExportFormat.TTML,
            writer = { _, _, _ ->
                FormatWriteResult(
                    format = ExportFormat.TTML,
                    text = """
                    <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                      <body><div>
                        <p begin="00:00:01.000" end="00:00:03.000">
                          <span begin="00:00:01.000" end="00:00:02.000">Hello </span>
                          <span begin="00:00:02.000" end="00:00:03.000">world</span>
                        </p>
                        <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
                      </div></body>
                    </tt>
                    """.trimIndent(),
                    losses = emptyList(),
                    emittedLineCount = 2
                )
            }
        )
        assertNull(missingBg)
    }
}
