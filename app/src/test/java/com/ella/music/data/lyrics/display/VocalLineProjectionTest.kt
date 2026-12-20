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
}
