package com.ella.music.data.lyrics.timeline

import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.display.withVocalPlaybackIntervals
import com.ella.music.data.lyrics.document.*
import com.ella.music.data.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LyricTimelineTest {
    private fun lines() = projectDocumentToVocals(
        LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine(
                    "p",
                    primary = Vocal(
                        "a",
                        startMs = 1_000,
                        endMs = 4_000,
                        units = listOf(TextUnit("main", 1_000, 4_000))
                    ),
                    backgrounds = listOf(
                        Vocal(
                            "bg",
                            startMs = 2_000,
                            endMs = 3_000,
                            units = listOf(TextUnit("bg", 2_000, 3_000))
                        )
                    )
                )
            )
        )
    ).lines

    @Test fun acceptanceMatrixAndHalfOpenBoundariesKeepBothVocals() {
        val timeline = LyricTimeline(lines())
        assertEquals(
            listOf(setOf(0), setOf(0, 1), setOf(0), emptySet<Int>()),
            listOf(1_500L, 2_500, 3_500, 4_500).map { timeline.frameAt(it).singing }
        )
        assertEquals(setOf(0, 1), timeline.frameAt(2_000).singing)
        assertEquals(setOf(0), timeline.frameAt(3_000).singing)
        assertTrue(timeline.frameAt(4_000).instrumental)
        assertEquals(0, timeline.frameAt(5_000).contentFocus)
        assertTrue(1 in timeline.frameAt(1_700).visual)
        assertEquals(2_000L, timeline.lines[1].timeMs)
    }

    @Test fun indexedEventsAgreeWithIndependentScanAcrossSeeksAndShortOverlaps() {
        val random = Random(41)
        val lines = (0..100).map { i ->
            LyricLine(
                (i * 500).toLong(),
                "line$i",
                isTtml = true,
                endMs = i * 500L + random.nextLong(80, 5_000)
            )
        }
        val timeline = LyricTimeline(lines)
        val positions = (0..1_000).map { random.nextLong(0, 60_000) } + (0..60_000 step 37).map { it.toLong() }
        for (position in positions) {
            val expected = lines.indices.filter { position >= lines[it].timeMs && position < lines[it].endMs }.toSet()
            assertEquals("$position", expected, timeline.frameAt(position).singing)
        }
    }

    @Test fun equalStartsPreferStableLaterPrimaryAndAnEightyMillisecondOverlapIsReal() {
        val timeline = LyricTimeline(
            listOf(
                LyricLine(1_000, "a", isTtml = true, endMs = 2_080),
                LyricLine(2_000, "b", isTtml = true, endMs = 3_000),
                LyricLine(2_000, "c", isTtml = true, endMs = 2_500)
            )
        )
        assertEquals(setOf(0, 1, 2), timeline.frameAt(2_040).singing)
        assertEquals(2, timeline.frameAt(2_040).contentFocus)
        assertEquals(setOf(1, 2), timeline.frameAt(2_080).singing)
    }

    @Test fun sameStartUnendedPrimariesShareNextStrictlyLaterPrimaryEnd() {
        val doc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(
                DocumentLine("p1", startMs = 1_000, primary = Vocal("v1", startMs = 1_000, units = listOf(TextUnit("A")))),
                DocumentLine("p2", startMs = 1_000, primary = Vocal("v2", startMs = 1_000, units = listOf(TextUnit("B")))),
                DocumentLine("p3", startMs = 5_000, primary = Vocal("v3", startMs = 5_000, units = listOf(TextUnit("C"))))
            )
        )
        val projected = projectDocumentToVocals(doc).lines.withVocalPlaybackIntervals()
        assertEquals(5_000L, projected[0].endMs)
        assertEquals(5_000L, projected[1].endMs)

        val timeline = LyricTimeline(projected)
        val frameAt1500 = timeline.frameAt(1_500L)
        assertEquals(setOf(0, 1), frameAt1500.singing)
        assertEquals(1, frameAt1500.contentFocus)

        val frameAt5000 = timeline.frameAt(5_000L)
        assertEquals(setOf(2), frameAt5000.singing)
        assertEquals(2, frameAt5000.contentFocus)
    }
}
