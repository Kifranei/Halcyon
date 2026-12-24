package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.*
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.primaryVocalEndMs
import org.junit.Assert.*
import org.junit.Test

class VocalLineProjectionTest {
    private fun vocal(id: String, start: Long? = 1_000, end: Long? = 4_000) =
        Vocal(id, startMs = start, endMs = end, units = listOf(TextUnit(id, start, end)))

    @Test fun plainTextFallbackKeepsSourceTimingUnknownAndDoesNotCreateSingingEvents() {
        val loaded = LyricDocumentLoader.loadPlainTextFallback("first line\nsecond line", LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        assertEquals(2, prepared.lines.size)
        assertTrue(prepared.isPlainTextFallback)
        assertTrue(prepared.lines.all { !it.hasTiming && it.sourceStartMs == null && it.sourceEndMs == null })
        val timeline = prepared.timeline
        assertTrue(timeline.frameAt(1_500).singing.isEmpty())
        assertEquals(0, com.ella.music.viewmodel.compactLyricIndexAt(1_500, prepared.lines).index)
    }

    @Test fun singleBackgroundIsIndependentAndKeepsItsSourceIdentityAfterSortingAndOffsets() {
        val document = LyricDocument(
            LyricFormat.TTML,
            fileOffsetMs = 100,
            lines = listOf(
                DocumentLine(
                    "duplicate",
                    primary = vocal("duplicate"),
                    backgrounds = listOf(vocal("duplicate", 2_000, 3_000))
                ),
                DocumentLine("duplicate", primary = vocal("duplicate", 1_000, 5_000))
            )
        )
        val projection = projectDocumentToVocals(document)
        val lines = projection.lines
        assertEquals(3, lines.size)
        assertEquals(3, lines.map { it.id }.distinct().size)
        val bg = lines.single { it.isBackground }
        assertEquals(1_900L, bg.timeMs)
        assertEquals(2_900L, bg.endMs)
        assertEquals(2_000L, bg.sourceStartMs)
        assertEquals(lines[0].groupId, bg.groupId)
        assertEquals(3_900L, lines[0].primaryVocalEndMs(nextLine = bg))
        assertEquals(listOf("duplicate"), bg.parts.map { bg.text.substring(it.from, it.until) })
        val group = projection.groups.first { it.groupId == lines[0].groupId }
        assertEquals(GroupBackgroundMode.EXPANDABLE_SINGLE, group.backgroundMode)
    }

    @Test fun implicitPrimaryEndSkipsInterveningBackgroundAndPreservesExplicitOverlaps() {
        val doc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "a",
                    primary = vocal("a", end = null).copy(units = listOf(TextUnit("a"))),
                    backgrounds = listOf(vocal("bg", 2_000, 3_000))
                ),
                DocumentLine("b", primary = vocal("b", 5_000, 7_000))
            )
        )
        val result = projectDocumentToVocals(doc).lines.withVocalPlaybackIntervals()
        assertEquals(5_000L, result.first().endMs)
        assertTrue(result.first().inferredEnd)
        assertEquals(3_000L, result[1].endMs)
    }

    @Test fun existingParentsExpandByTheirOwnRubyAndCompanionsAndNeverByBackgrounds() {
        val main = vocal("main").copy(
            units = listOf(
                TextUnit("命", 1_000, 2_000, rubies = listOf(RubyPart("い", 900, 2_100)))
            ),
            transliterations = listOf(
                CompanionTrack(
                    CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.HEADER,
                    parts = listOf(TrackPart("inochi", 800, 5_000))
                )
            )
        )
        val doc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "p",
                    startMs = 1_000,
                    endMs = 4_000,
                    primary = main,
                    backgrounds = listOf(vocal("bg", 200, 9_000))
                )
            )
        )
        val bounded = doc.expandedTimingBounds()
        val line = bounded.lines.single()
        assertEquals(800L, line.startMs)
        assertEquals(5_000L, line.endMs)
        assertEquals(900L, line.primary!!.units.single().startMs)
        assertEquals(2_100L, line.primary!!.units.single().endMs)
        assertEquals(9_000L, line.containerEndMs())
        assertEquals(bounded, bounded.expandedTimingBounds())
        assertEquals(4_000L, doc.lines.single().endMs)
    }

    @Test fun missingEndpointsStayMissingAndPartialLrcDoesNotSealAtPreviousWordEnd() {
        val doc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "p",
                    primary = vocal("main", null, null),
                    backgrounds = listOf(vocal("bg", null, null))
                )
            )
        )
        val bounded = doc.expandedTimingBounds().lines.single()
        assertNull(bounded.startMs)
        assertNull(bounded.endMs)
        assertNull(bounded.primary!!.startMs)
        assertNull(bounded.primary!!.endMs)
        val loaded = LyricDocumentLoader.load("[00:01.00]<00:01.00>One<00:02.00>Two", LyricSource.InMemory)!!
        assertNull(loaded.document.lines.single().effectiveEndMs())
        val projected = preparePlaybackLyrics(loaded).lines.single()
        assertTrue(projected.endMs > 2_000)
        assertNull(projected.sourceEndMs)
        assertTrue(projected.inferredEnd)
    }

    @Test fun wholeSongContainersCoverFinalBackgroundWithoutExtendingPrimaryAndRereadRetainsIt() {
        val doc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "p",
                    startMs = 1_000,
                    endMs = 234_782,
                    primary = vocal("main", 1_000, 234_782),
                    backgrounds = listOf(vocal("bg", 235_842, 254_540))
                )
            )
        )
        val xml = TtmlWriter.write(doc)
        assertTrue(xml.contains("<body dur=\"04:14.540\""))
        val read = TtmlReader.read(xml)!!.document.lines.single()
        assertEquals(234_782L, read.endMs)
        assertEquals(234_782L, read.primary!!.endMs)
        assertEquals(254_540L, read.backgrounds.single().endMs)
    }

    @Test fun ttmlImportKeepsMissingFinalUnitEndButCanDeriveKnownLastUnitEnd() {
        for (missing in 0..2) {
            val spans = (0..2).joinToString("") { i ->
                "<span begin=\"${i + 1}s\" ${if (i == missing) "" else "end=\"${i + 2}s\""}>word$i</span>"
            }
            val xml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p><span ttm:role="x-bg" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">$spans</span></p></div></body></tt>"""
            val read = TtmlReader.read(xml)!!.document.lines.single().backgrounds.single()
            if (missing == 2) assertNull(read.endMs) else assertEquals(4_000L, read.endMs)
        }
    }

    @Test fun unifiedEndRuleCoversLeadWithEchoElrcFinalWordSongDurationAndTimedTransliteration() {
        // 1. Lead 1s (no explicit end), Echo 2-3s, next Lead 5s -> Lead sings to 5s; 2.5s both sing; 4.5s Lead sings.
        val leadEchoDoc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "p1",
                    startMs = 1_000,
                    primary = Vocal("v1", startMs = 1_000, endMs = null, units = listOf(TextUnit("Lead", 1_000, null))),
                    backgrounds = listOf(Vocal("bg1", startMs = 2_000, endMs = 3_000, units = listOf(TextUnit("Echo", 2_000, 3_000))))
                ),
                DocumentLine(
                    "p2",
                    startMs = 5_000,
                    primary = Vocal("v2", startMs = 5_000, endMs = 7_000, units = listOf(TextUnit("Next", 5_000, 7_000)))
                )
            )
        )
        val leadEchoPrepared = preparePlaybackLyrics(LoadedLyrics(leadEchoDoc, LyricSource.InMemory))
        assertEquals(5_000L, leadEchoPrepared.lines[0].endMs)
        assertEquals(setOf(0, 1), leadEchoPrepared.timeline.frameAt(2_500L).singing)
        assertEquals(setOf(0), leadEchoPrepared.timeline.frameAt(4_500L).singing)

        // 2. ELRC [00:01.00]One<00:02.00>Two followed by [00:15.00]Three -> Two sweeps 2s..15s, sourceEndMs stays null.
        val elrcLoaded = LyricDocumentLoader.load("[00:01.00]One<00:02.00>Two\n[00:15.00]Three", LyricSource.InMemory)!!
        val elrcPrepared = preparePlaybackLyrics(elrcLoaded, songDurationMs = 30_000L)
        val firstElrc = elrcPrepared.lines[0]
        assertEquals(15_000L, firstElrc.endMs)
        assertNull(firstElrc.sourceEndMs)
        val twoPart = firstElrc.parts.last()
        assertEquals(2_000L, twoPart.startMs)
        assertEquals(15_000L, twoPart.endMs)
        assertNull(twoPart.sourceEndMs)

        // 3. Plain LRC last line at 180s with songDurationMs=215s -> extends to 215s, active at 184s.
        val plainLrcLoaded = LyricDocumentLoader.load("[03:00.00]Final line", LyricSource.InMemory)!!
        val plainLrcPrepared = preparePlaybackLyrics(plainLrcLoaded, songDurationMs = 215_000L)
        assertEquals(215_000L, plainLrcPrepared.lines.single().endMs)
        assertTrue(plainLrcPrepared.lines.single().inferredEnd)
        assertEquals(setOf(0), plainLrcPrepared.timeline.frameAt(184_000L).singing)

        // 4. Explicit end at 187s with songDurationMs=215s -> keeps 187s, leaves 28s outro.
        val explicitLastDoc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "last",
                    startMs = 180_000,
                    endMs = 187_000,
                    primary = Vocal("v", startMs = 180_000, endMs = 187_000, units = listOf(TextUnit("Final", 180_000, 187_000)))
                )
            )
        )
        val explicitLastPrepared = preparePlaybackLyrics(LoadedLyrics(explicitLastDoc, LyricSource.InMemory), songDurationMs = 215_000L)
        assertEquals(187_000L, explicitLastPrepared.lines.single().endMs)
        assertFalse(explicitLastPrepared.lines.single().inferredEnd)

        // 5. Explicit vocal with timed transliteration extending beyond the last body word expands vocal end.
        val extendedTranslitVocal = Vocal(
            id = "v51",
            startMs = 10_000,
            endMs = 13_500,
            units = listOf(TextUnit("星明かり", 10_040, 13_500)),
            transliterations = listOf(
                CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.HEADER,
                    parts = listOf(TrackPart("hoshi akari", 10_040, 17_600))
                )
            )
        )
        val extendedTranslitDoc = LyricDocument(
            LyricFormat.TTML,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(DocumentLine("l51", startMs = 10_000, endMs = 13_500, primary = extendedTranslitVocal))
        )
        val extendedPrepared = preparePlaybackLyrics(LoadedLyrics(extendedTranslitDoc, LyricSource.InMemory))
        val extendedLine = extendedPrepared.lines.single()
        assertEquals(10_000L, extendedLine.timeMs)
        assertEquals(17_600L, extendedLine.endMs)
        assertEquals(13_500L, extendedLine.parts.mapNotNull { it.endMs }.maxOrNull())
        assertEquals(setOf(0), extendedPrepared.timeline.frameAt(15_000L).singing)
    }

    @Test fun standaloneBackgroundMissingEndAndFileOffsetSourceConsistency() {
        val doc = LyricDocument(
            LyricFormat.TTML,
            timingKind = LyricTimingKind.WORD,
            fileOffsetMs = 200L,
            lines = listOf(
                DocumentLine("bgMid", backgrounds = listOf(Vocal("b1", startMs = 2_000, endMs = null, units = listOf(TextUnit("mid", 2_000, null))))),
                DocumentLine("pNext", startMs = 6_000, primary = Vocal("p1", startMs = 6_000, endMs = 8_000, units = listOf(TextUnit("lead", 6_000, 8_000)))),
                DocumentLine("bgLast", backgrounds = listOf(Vocal("b2", startMs = 10_000, endMs = null, units = listOf(TextUnit("tail", 10_000, null)))))
            )
        )
        val lines = projectDocumentToVocals(doc, songDurationMs = 20_000L).lines
        val midBg = lines[0]
        val lead = lines[1]
        val tailBg = lines[2]

        // Mid standalone background ends at next timed vocal start (6000 - 200 = 5800).
        assertEquals(1_800L, midBg.timeMs)
        assertEquals(5_800L, midBg.endMs)
        assertEquals(2_000L, midBg.sourceStartMs)
        assertNull(midBg.sourceEndMs)
        assertEquals(2_000L, midBg.parts.single().sourceStartMs)
        assertNull(midBg.parts.single().sourceEndMs)
        assertEquals(1_800L, midBg.parts.single().startMs)
        assertEquals(5_800L, midBg.parts.single().endMs)

        // Lead line and word source*Ms are both unshifted (6000..8000), while effective times are shifted (5800..7800).
        assertEquals(6_000L, lead.sourceStartMs)
        assertEquals(8_000L, lead.sourceEndMs)
        assertEquals(5_800L, lead.timeMs)
        assertEquals(7_800L, lead.endMs)
        assertEquals(6_000L, lead.parts.single().sourceStartMs)
        assertEquals(8_000L, lead.parts.single().sourceEndMs)
        assertEquals(5_800L, lead.parts.single().startMs)
        assertEquals(7_800L, lead.parts.single().endMs)

        // Final standalone background extends to songDurationMs (20000).
        assertEquals(9_800L, tailBg.timeMs)
        assertEquals(20_000L, tailBg.endMs)
        assertNull(tailBg.sourceEndMs)
    }

    @Test fun withAssociatedBackgroundOrderPlacesPreLeadBeforePrimaryAndTrailingAfterPrimary() {
        val preLeadBg = LyricLine(
            timeMs = 1_000L,
            endMs = 2_000L,
            text = "pre",
            id = "g1:v:1",
            groupId = "g1",
            role = VocalRole.BACKGROUND
        )
        val intervening = LyricLine(
            timeMs = 1_500L,
            endMs = 2_100L,
            text = "between",
            id = "g0:v:0",
            groupId = "g0",
            role = VocalRole.PRIMARY
        )
        val preLeadPrimary = LyricLine(
            timeMs = 2_200L,
            endMs = 4_000L,
            text = "main1",
            id = "g1:v:0",
            groupId = "g1",
            role = VocalRole.PRIMARY
        )
        val trailingPrimary = LyricLine(
            timeMs = 5_000L,
            endMs = 7_000L,
            text = "main2",
            id = "g2:v:0",
            groupId = "g2",
            role = VocalRole.PRIMARY
        )
        val simultaneousPrimary = LyricLine(
            timeMs = 8_000L,
            endMs = 10_000L,
            text = "main3",
            id = "g3:v:0",
            groupId = "g3",
            role = VocalRole.PRIMARY
        )
        val simultaneousBg = LyricLine(
            timeMs = 8_000L,
            endMs = 9_500L,
            text = "sim",
            id = "g3:v:1",
            groupId = "g3",
            role = VocalRole.BACKGROUND
        )
        val trailingBg = LyricLine(
            timeMs = 6_000L,
            endMs = 7_500L,
            text = "trail",
            id = "g2:v:1",
            groupId = "g2",
            role = VocalRole.BACKGROUND
        )

        val ordered = listOf(
            preLeadBg,
            intervening,
            preLeadPrimary,
            trailingPrimary,
            trailingBg,
            simultaneousPrimary,
            simultaneousBg
        ).withAssociatedBackgroundOrder()

        assertEquals(
            listOf("between", "pre", "main1", "main2", "trail", "main3", "sim"),
            ordered.map { it.text }
        )
    }

    @Test fun withAssociatedBackgroundOrderKeepsMultiAndStandaloneBackgroundsChronological() {
        val standalone = LyricLine(
            timeMs = 500L,
            endMs = 1_500L,
            text = "solo",
            id = "g0:v:1",
            groupId = "g0",
            role = VocalRole.BACKGROUND
        )
        val multiBg1 = LyricLine(
            timeMs = 2_000L,
            endMs = 2_800L,
            text = "bg1",
            id = "g1:v:1",
            groupId = "g1",
            role = VocalRole.BACKGROUND
        )
        val multiPrimary = LyricLine(
            timeMs = 3_000L,
            endMs = 5_000L,
            text = "lead",
            id = "g1:v:0",
            groupId = "g1",
            role = VocalRole.PRIMARY
        )
        val multiBg2 = LyricLine(
            timeMs = 4_000L,
            endMs = 5_500L,
            text = "bg2",
            id = "g1:v:2",
            groupId = "g1",
            role = VocalRole.BACKGROUND
        )

        val ordered = listOf(standalone, multiBg1, multiPrimary, multiBg2).withAssociatedBackgroundOrder()
        assertEquals(listOf("solo", "bg1", "lead", "bg2"), ordered.map { it.text })
    }
}
