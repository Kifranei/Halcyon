package com.ella.music.data.lyrics.timeline

import com.ella.music.data.lyrics.display.preparePlaybackLyricsFromLines
import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.display.withVocalPlaybackIntervals
import com.ella.music.data.lyrics.document.*
import com.ella.music.data.model.*
import com.ella.music.ui.player.LyricDisplayResolver
import com.ella.music.ui.player.interludes
import com.ella.music.ui.player.resolveAppleMusicScrollFocusLine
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

    @Test fun holdPolicyZeroHoldDimsImmediatelyAtLineEnd() {
        val lines = listOf(
            LyricLine(1_000, "First", id = "g0:v:0", groupId = "g0", endMs = 2_000),
            LyricLine(5_000, "Second", id = "g1:v:0", groupId = "g1", endMs = 6_000)
        )
        val timeline = LyricTimeline(lines, holdPolicy = resolveLineHoldPolicy(0, lines.interludes()))
        assertEquals(setOf(0), timeline.frameAt(1_999).singing)
        assertTrue(timeline.frameAt(2_000).held.isEmpty())
        assertTrue(timeline.frameAt(2_000).illuminated.isEmpty())
    }

    @Test fun holdPolicyDefault800ClipsToNextDifferentGroupVisualStart() {
        val lines = listOf(
            // Line 0 ends at 2000ms; Line 1 starts at 2900ms -> visualStart = 2500ms (< 2000 + 800).
            LyricLine(1_000, "First", id = "g0:v:0", groupId = "g0", endMs = 2_000),
            LyricLine(2_900, "Second", id = "g1:v:0", groupId = "g1", endMs = 4_000)
        )
        val timeline = LyricTimeline(lines, holdPolicy = resolveLineHoldPolicy(800, lines.interludes()))
        assertEquals(setOf(0), timeline.frameAt(2_499).held)
        assertTrue(0 !in timeline.frameAt(2_500).held)
        assertEquals(setOf(1), timeline.frameAt(2_500).visual)
    }

    @Test fun holdPolicyInfiniteHoldsAcrossShortGapAndUntilEndOnFinalLine() {
        val lines = listOf(
            LyricLine(1_000, "First", id = "g0:v:0", groupId = "g0", endMs = 2_000),
            LyricLine(6_000, "Final", id = "g1:v:0", groupId = "g1", endMs = 8_000)
        )
        val timeline = LyricTimeline(lines, holdPolicy = resolveLineHoldPolicy(-1, lines.interludes()))
        // Gap is 4000ms (< 7000ms interlude threshold), so Line 0 holds until Line 1's visualStart (5600ms).
        assertEquals(setOf(0), timeline.frameAt(3_500).held)
        assertEquals(setOf(0), timeline.frameAt(5_599).held)
        assertTrue(0 !in timeline.frameAt(5_600).held)
        assertEquals(setOf(1), timeline.frameAt(5_600).visual)

        // Final line has no subsequent line or interlude, so it remains held to track end.
        assertEquals(setOf(1), timeline.frameAt(15_000).held)
        assertEquals(setOf(1), timeline.frameAt(180_000).held)
    }

    @Test fun holdPolicyClipsAtRealInterludeStartForBothFiniteAndInfiniteHold() {
        val lines = listOf(
            LyricLine(1_000, "Before interlude", id = "g0:v:0", groupId = "g0", endMs = 3_000),
            // Gap is 8000ms (>= 7000ms) -> real interlude [3000, 11000).
            LyricLine(11_000, "After interlude", id = "g1:v:0", groupId = "g1", endMs = 13_000)
        )
        val interludes = lines.interludes()
        assertEquals(1, interludes.size)
        assertEquals(3_000L, interludes.single().startMs)

        for (holdMs in listOf(800, -1)) {
            val timeline = LyricTimeline(lines, holdPolicy = resolveLineHoldPolicy(holdMs, interludes))
            val atInterludeStart = timeline.frameAt(3_000)
            assertTrue("holdMs=$holdMs should clip at interlude start", atInterludeStart.held.isEmpty())
            assertTrue("holdMs=$holdMs should be instrumental at interlude start", atInterludeStart.instrumental)
            assertTrue("holdMs=$holdMs should not illuminate line during interlude", atInterludeStart.illuminated.isEmpty())
        }
    }

    @Test fun holdPolicyInfiniteWithTrailingBackgroundGroupHandsOffSmoothly() {
        val raw = listOf(
            LyricLine(
                timeMs = 1_000L,
                endMs = 2_500L,
                sourceStartMs = 1_000L,
                sourceEndMs = 2_500L,
                text = "Lead 1",
                id = "g1:v:0",
                groupId = "g1",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 3_200L,
                endMs = 5_000L,
                sourceStartMs = 3_200L,
                sourceEndMs = 5_000L,
                text = "(Echo 1)",
                id = "g1:v:1",
                groupId = "g1",
                role = VocalRole.BACKGROUND
            ),
            LyricLine(
                timeMs = 7_500L,
                endMs = 9_500L,
                sourceStartMs = 7_500L,
                sourceEndMs = 9_500L,
                text = "Lead 2",
                id = "g2:v:0",
                groupId = "g2",
                role = VocalRole.PRIMARY
            )
        )
        val prepared = preparePlaybackLyricsFromLines(rawLines = raw, lineEndHoldMs = -1)
        val timeline = prepared.timeline

        // Lead 1 holds across same-group gap and while Echo 1 sings, until Lead 2 visualStart (7100ms).
        assertTrue(0 in timeline.frameAt(2_800L).held)
        assertTrue(0 in timeline.frameAt(4_000L).held)
        assertTrue(1 in timeline.frameAt(4_000L).singing)
        // Both g1 vocals stay held until Lead 2 visualStart (7100ms), then clear cleanly.
        assertEquals(setOf(0, 1), timeline.frameAt(6_500L).held)
        assertTrue(timeline.frameAt(7_100L).held.isEmpty())
        assertEquals(setOf(2), timeline.frameAt(7_100L).visual)

        val stateAt7100 = LyricDisplayResolver.resolve(prepared, 7_100L)
        assertEquals(2, resolveAppleMusicScrollFocusLine(timeline, stateAt7100.timelineFrame, stateAt7100.displayFocusIndex))
    }

    @Test fun lyricTimelinesCacheUsesValueEqualityOnHoldPolicyInterludeStarts() {
        val lines = listOf(
            LyricLine(1_000, "First", id = "g0:v:0", groupId = "g0", endMs = 2_000),
            LyricLine(12_000, "Second", id = "g1:v:0", groupId = "g1", endMs = 13_000)
        )
        val policyA = resolveLineHoldPolicy(holdMs = -1, interludes = lines.interludes())
        val policyB = resolveLineHoldPolicy(holdMs = -1, interludes = lines.interludes())
        val policyZero = resolveLineHoldPolicy(holdMs = 0, interludes = lines.interludes())
        assertEquals(policyA, policyB)

        val tlA = LyricTimelines.get(lines, holdPolicy = policyA)
        val tlB = LyricTimelines.get(lines, holdPolicy = policyB)
        val tlZero = LyricTimelines.get(lines, holdPolicy = policyZero)
        assertSame(tlA, tlB)
        assertNotSame(tlA, tlZero)
    }
}
