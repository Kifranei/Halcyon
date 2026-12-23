package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.*
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.model.GroupBackgroundMode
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

        // 5. Explicit vocal start 224615..232300 with first word at 224655..228130 and transliteration to 232300.
        val hikaruVocal = Vocal(
            id = "h51",
            startMs = 224_615,
            endMs = 228_130,
            units = listOf(TextUnit("光るなら", 224_655, 228_130)),
            transliterations = listOf(
                CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.HEADER,
                    parts = listOf(TrackPart("hikaru nara", 224_655, 232_300))
                )
            )
        )
        val hikaruDoc = LyricDocument(
            LyricFormat.TTML,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(DocumentLine("l51", startMs = 224_615, endMs = 228_130, primary = hikaruVocal))
        )
        val hikaruPrepared = preparePlaybackLyrics(LoadedLyrics(hikaruDoc, LyricSource.InMemory))
        val hLine = hikaruPrepared.lines.single()
        assertEquals(224_615L, hLine.timeMs)
        assertEquals(232_300L, hLine.endMs)
        assertEquals(228_130L, hLine.parts.mapNotNull { it.endMs }.maxOrNull())
        assertEquals(setOf(0), hikaruPrepared.timeline.frameAt(230_000L).singing)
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
}
