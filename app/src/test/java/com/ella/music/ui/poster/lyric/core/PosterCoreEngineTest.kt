package com.ella.music.ui.poster.lyric.core

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.ui.player.LyricDisplayIndex
import com.ella.music.ui.player.interludes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PosterCoreEngineTest {

    @Before
    fun setUp() {
        PosterCoreCounters.reset()
    }

    private fun testPaint(sizePx: Float = 60f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }

    private fun makeTiedLine(
        wordCount: Int,
        startMs: Long = 15_000L,
        wordEndMs: Long = 33_000L,
        lineEndMs: Long = 35_000L
    ): LyricLine {
        val parts = (0 until wordCount).map { idx ->
            val token = if (idx == wordCount - 1) "w" else "w "
            TimedTextPart(
                from = idx * 2,
                until = idx * 2 + token.length,
                text = token,
                startMs = startMs,
                endMs = wordEndMs
            )
        }
        return LyricLine(
            timeMs = startMs,
            endMs = lineEndMs,
            text = parts.joinToString("") { it.text },
            parts = parts
        )
    }

    @Test
    fun readingTimelineTiedStartProgressesSmoothlyNeverStuck() {
        val entries = (0 until 50).map { idx ->
            ReadingSpanEntry(
                leftPx = idx * 20f,
                widthPx = 20f,
                charWeight = 1,
                startMs = 15_000L,
                endMs = 33_000L
            )
        }
        val timeline = buildPosterReadingTimeline(
            entries = entries,
            lineStartMs = 15_000L,
            lineEndMs = 35_000L,
            totalWidthPx = 1000f,
            totalCharWeight = 50
        )

        assertEquals(1, timeline.segments.size)
        assertTrue(timeline.segments.first().isTiedRun)
        assertEquals(0f, timeline.readingFractionAt(15_000L), 1e-4f)
        assertEquals(0.25f, timeline.readingFractionAt(19_500L), 1e-3f)
        assertEquals(0.50f, timeline.readingFractionAt(24_000L), 1e-3f)
        assertEquals(0.75f, timeline.readingFractionAt(28_500L), 1e-3f)
        assertEquals(1.00f, timeline.readingFractionAt(33_000L), 1e-4f)

        assertEquals(0f, timeline.focusXAt(15_000L), 1e-3f)
        assertEquals(250f, timeline.focusXAt(19_500L), 1f)
        assertEquals(500f, timeline.focusXAt(24_000L), 1f)
        assertEquals(750f, timeline.focusXAt(28_500L), 1f)
        assertEquals(1000f, timeline.focusXAt(33_000L), 1e-3f)

        // Also verify buildLineReadingTimeline on 50 tied parts inside 15s..35s
        val line = makeTiedLine(wordCount = 50, startMs = 15_000L, wordEndMs = 33_000L, lineEndMs = 35_000L)
        val lineTimeline = buildLineReadingTimeline(line, nextLine = null)
        assertEquals(1, lineTimeline.segments.size)
        assertTrue(lineTimeline.segments.first().isTiedRun)
        assertEquals(0.50f, lineTimeline.readingFractionAt(24_000L), 1e-2f)
        assertTrue(lineTimeline.readingFractionAt(20_000L) > 0.20f)
    }

    @Test
    fun readingTimelineMixedTimedAndGapsAndUntimedHoldThenPan() {
        val mixed = buildPosterReadingTimeline(
            entries = listOf(
                ReadingSpanEntry(leftPx = 0f, widthPx = 100f, charWeight = 4, startMs = 1_000L, endMs = 2_000L),
                ReadingSpanEntry(leftPx = 120f, widthPx = 80f, charWeight = 4, startMs = 3_000L, endMs = 4_000L)
            ),
            lineStartMs = 1_000L,
            lineEndMs = 5_000L,
            totalWidthPx = 200f,
            totalCharWeight = 8
        )
        assertEquals(0f, mixed.focusXAt(500L), 1e-3f)
        assertEquals(50f, mixed.focusXAt(1_500L), 1e-3f)
        // Gap [2000, 3000] interpolates [100, 120]
        assertEquals(110f, mixed.focusXAt(2_500L), 1e-3f)
        assertEquals(160f, mixed.focusXAt(3_500L), 1e-3f)
        assertEquals(200f, mixed.focusXAt(4_500L), 1e-3f)

        assertEquals(0f, mixed.readingFractionAt(1_000L), 1e-4f)
        assertEquals(0.25f, mixed.readingFractionAt(1_500L), 1e-3f)
        assertEquals(0.50f, mixed.readingFractionAt(2_500L), 1e-3f)
        assertEquals(0.75f, mixed.readingFractionAt(3_500L), 1e-3f)
        assertEquals(1f, mixed.readingFractionAt(4_000L), 1e-4f)

        // Untimed hold-then-pan
        val untimed = buildPosterReadingTimeline(
            entries = emptyList(),
            lineStartMs = 1_000L,
            lineEndMs = 6_000L,
            totalWidthPx = 1_000f,
            totalCharWeight = 20
        )
        assertEquals(0f, untimed.focusXAt(1_200L, viewportWidth = 400f, holdFraction = 0.32f), 1e-3f)
        val endFocusX = untimed.focusXAt(6_000L, viewportWidth = 400f, holdFraction = 0.32f)
        assertEquals(728f, endFocusX, 1e-3f)
        assertEquals(
            -600f,
            posterHorizontalCameraOffset(
                totalWidth = 1_000f,
                viewportWidth = 400f,
                focusX = endFocusX,
                holdFraction = 0.32f
            ),
            1e-3f
        )
        assertEquals(0.5f, untimed.readingFractionAt(3_500L), 1e-3f)
    }

    @Test
    fun collageScheduleDistributesTiedStartWithTrailingGapAndSeekMatches() {
        val paint = testPaint(50f)
        val parts = (0 until 24).map { idx ->
            val word = "word%02d".format(idx)
            val prefix = if (idx == 0) "" else " "
            val text = "$prefix$word"
            TimedTextPart(
                from = idx * 7,
                until = idx * 7 + text.length,
                text = text,
                startMs = 15_000L,
                endMs = 33_000L
            )
        }
        val line = LyricLine(
            timeMs = 15_000L,
            endMs = 35_000L,
            text = parts.joinToString("") { it.text },
            parts = parts
        )
        val wordLine = buildPosterWordLine(
            line = line,
            paint = paint,
            grouping = PosterWordGrouping.COLLAGE
        )
        val rawGroups = wordLine.blocks.chunked(2)
        assertEquals(12, rawGroups.size)

        val scheduled = schedulePosterBlockSegments(
            rawGroups = rawGroups,
            lineStartMs = 15_000L,
            lineEndMs = 35_000L
        )
        assertEquals(12, scheduled.size)
        // Shot 0 must NOT swallow [15s, 33s]; it should end around 16.5s
        assertEquals(15_000L, scheduled.first().displayStartMs)
        assertTrue(
            "Expected shot 0 to end well before 20s, got ${scheduled.first().displayEndMs}",
            scheduled.first().displayEndMs < 20_000L
        )
        // Shot 11 starts before 33s and extends across the trailing gap to 35s
        assertTrue(scheduled.last().displayStartMs < 33_000L)
        assertEquals(35_000L, scheduled.last().displayEndMs)
        // Strictly monotonic non-overlapping
        for (i in 1 until scheduled.size) {
            assertTrue(scheduled[i].displayStartMs > scheduled[i - 1].displayStartMs)
            assertEquals(scheduled[i - 1].displayEndMs, scheduled[i].displayStartMs)
        }

        // Forward and backward seek select identical shots
        val shots = scheduled.mapIndexed { idx, seg ->
            PreparedColorFieldShot(
                blocks = seg.blocks,
                boxes = emptyList(),
                seed = idx,
                displayStartMs = seg.displayStartMs,
                displayEndMs = seg.displayEndMs
            )
        }
        val sampleTimes = (15_000L..35_000L step 500L).toList()
        val forward = sampleTimes.map { selectColorFieldShot(shots, it)?.seed }
        val backward = sampleTimes.reversed().map { selectColorFieldShot(shots, it)?.seed }.reversed()
        assertEquals(forward, backward)
        assertEquals(12, forward.distinct().size)
    }

    @Test
    fun collageScheduleUntimedSuffixPureUntimedAndZeroBudgetMerge() {
        val paint = testPaint(50f)

        // 1) Truly untimed static suffix after a timed anchor (1s..3s timed + untimed tail to 9s)
        val mixedLine = LyricLine(
            timeMs = 1_000L,
            endMs = 9_000L,
            text = "one two three",
            parts = listOf(
                TimedTextPart(0, 3, "one", startMs = 1_000L, endMs = 3_000L),
                TimedTextPart(3, 13, " two three", startMs = null, endMs = null)
            )
        )
        val mixedBlocks = buildPosterWordLine(mixedLine, paint = paint, grouping = PosterWordGrouping.COLLAGE).blocks
        val mixedScheduled = schedulePosterBlockSegments(
            rawGroups = mixedBlocks.map { listOf(it) },
            lineStartMs = 1_000L,
            lineEndMs = 9_000L
        )
        assertEquals(3, mixedScheduled.size)
        assertEquals(1_000L, mixedScheduled[0].displayStartMs)
        assertEquals(3_000L, mixedScheduled[0].displayEndMs)
        assertEquals(3_000L, mixedScheduled[1].displayStartMs)
        assertTrue(mixedScheduled[1].displayEndMs in 3_001L..8_999L)
        assertEquals(9_000L, mixedScheduled[2].displayEndMs)

        // 2) Pure untimed line
        val untimedLine = LyricLine(timeMs = 2_000L, endMs = 8_000L, text = "alpha beta gamma")
        val untimedBlocks = buildPosterWordLine(untimedLine, paint = paint, grouping = PosterWordGrouping.COLLAGE).blocks
        val untimedScheduled = schedulePosterBlockSegments(
            rawGroups = untimedBlocks.map { listOf(it) },
            lineStartMs = 2_000L,
            lineEndMs = 8_000L
        )
        assertEquals(3, untimedScheduled.size)
        assertEquals(2_000L, untimedScheduled.first().displayStartMs)
        assertEquals(8_000L, untimedScheduled.last().displayEndMs)

        // 3) Zero-budget merge on tied zero-duration line
        val zeroLine = makeTiedLine(wordCount = 6, startMs = 5_000L, wordEndMs = 5_000L, lineEndMs = 5_000L)
        val zeroBlocks = buildPosterWordLine(zeroLine, paint = paint, grouping = PosterWordGrouping.COLLAGE).blocks
        val zeroScheduled = schedulePosterBlockSegments(
            rawGroups = zeroBlocks.map { listOf(it) },
            lineStartMs = 5_000L,
            lineEndMs = 5_000L
        )
        assertEquals(1, zeroScheduled.size)
        assertEquals(zeroBlocks.size, zeroScheduled.first().blocks.size)
    }

    @Test
    fun rotatedViewportStaysStrictlyWithinAllMarginsInLandscapeAndPortrait() {
        val paint = testPaint(64f)
        val longLine = LyricLine(
            timeMs = 1_000L,
            endMs = 12_000L,
            text = "A very long lyric line stretching far across the landscape and portrait viewports without ever clipping off the top"
        )
        val wordLine = buildPosterWordLine(longLine, paint = paint, grouping = PosterWordGrouping.FLOW)

        // Landscape 2400x1080 with negative tilt near upper rim
        val canvasW = 2400f
        val canvasH = 1080f
        val rotationDeg = -20.4f
        val anchorY = 278f
        val anchorX = 680f
        val baseScale = 0.56f
        val edgeMargin = maxOf(canvasW * 0.03f, 24f).coerceAtMost(canvasW * 0.2f)
        val topMargin = maxOf(canvasH * 0.06f, 36f)
        val bottomMargin = maxOf(canvasH * 0.06f, 36f)

        val vp = compute2DRotatedLineViewport(
            wordLine = wordLine,
            anchorScreenX = anchorX,
            anchorScreenY = anchorY,
            rotationDeg = rotationDeg,
            baseScale = baseScale,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            fontPx = paint.textSize,
            positionMs = 6_000L,
            edgeMargin = edgeMargin,
            topMargin = topMargin,
            bottomMargin = bottomMargin
        )

        val effectiveScale = baseScale * vp.fitScale
        val chord = vp.localViewportWidth * effectiveScale
        val theta = rotationDeg * PI.toFloat() / 180f
        val cosT = cos(theta)
        val sinT = sin(theta)
        val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * effectiveScale
        val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * effectiveScale

        val corners = listOf(
            0f to -upExtent,
            0f to downExtent,
            chord to -upExtent,
            chord to downExtent
        )
        for ((u, v) in corners) {
            val sx = vp.screenLeft + u * cosT - v * sinT
            val sy = anchorY + u * sinT + v * cosT
            assertTrue("corner x=$sx < edgeMargin=$edgeMargin", sx >= edgeMargin - 0.01f)
            assertTrue("corner x=$sx > right=${canvasW - edgeMargin}", sx <= canvasW - edgeMargin + 0.01f)
            assertTrue("corner y=$sy < topMargin=$topMargin", sy >= topMargin - 0.01f)
            assertTrue("corner y=$sy > bottom=${canvasH - bottomMargin}", sy <= canvasH - bottomMargin + 0.01f)
        }

        // Portrait 1080x2400: focus frontier visible & scale-compensated edge fade
        val pW = 1080f
        val pH = 2400f
        val midPos = 6_500L
        val pVp = compute2DRotatedLineViewport(
            wordLine = wordLine,
            anchorScreenX = 120f,
            anchorScreenY = 1200f,
            rotationDeg = 12f,
            baseScale = 0.72f,
            canvasWidth = pW,
            canvasHeight = pH,
            fontPx = paint.textSize,
            positionMs = midPos
        )
        val focusX = wordLine.readingTimeline.focusXAt(midPos, pVp.localViewportWidth)
        val visibleFocusX = focusX + pVp.cameraOffsetX
        assertTrue(
            "focus frontier $visibleFocusX should stay inside [0, ${pVp.localViewportWidth}]",
            visibleFocusX >= -0.5f && visibleFocusX <= pVp.localViewportWidth + 0.5f
        )
        assertTrue(pVp.fadeLeftPx <= pVp.localViewportWidth * 0.22f + 0.01f)
        assertTrue(pVp.fadeRightPx <= pVp.localViewportWidth * 0.22f + 0.01f)

        val (_, fadeFull) = computeEdgeFadePx(1000f, 0f, 500f, fontPx = 60f, screenScale = 1f)
        val (_, fadeHalf) = computeEdgeFadePx(1000f, 0f, 500f, fontPx = 60f, screenScale = 0.5f)
        assertTrue("Expected scale-compensated fade to widen at 0.5x scale", fadeHalf > fadeFull)
    }

    @Test
    fun wordLineCacheHitsAndEvictsLru() {
        val paint = testPaint(54f)
        val cache = PosterWordLineCache(maxEntries = 2)
        val lines = (0 until 3).map { idx ->
            LyricLine(timeMs = idx * 2_000L, endMs = (idx + 1) * 2_000L, text = "Line $idx")
        }

        // Repeated lookups hit cache
        val first = cache.getOrBuild("k0") { buildPosterWordLine(lines[0], paint = paint) }
        val second = cache.getOrBuild("k0") { buildPosterWordLine(lines[0], paint = paint) }
        assertEquals(first, second)
        assertEquals(1, PosterCoreCounters.wordLineBuildCalls)

        // Fill capacity (2) and touch k0 so k1 becomes LRU
        cache.getOrBuild("k1") { buildPosterWordLine(lines[1], paint = paint) }
        cache.getOrBuild("k0") { buildPosterWordLine(lines[0], paint = paint) }
        assertEquals(2, PosterCoreCounters.wordLineBuildCalls)

        // Insert k2 -> evicts k1, keeps k0
        cache.getOrBuild("k2") { buildPosterWordLine(lines[2], paint = paint) }
        assertEquals(3, PosterCoreCounters.wordLineBuildCalls)

        // k0 is still cached
        cache.getOrBuild("k0") { buildPosterWordLine(lines[0], paint = paint) }
        assertEquals(3, PosterCoreCounters.wordLineBuildCalls)

        // k1 was evicted, so rebuilding increments counter
        cache.getOrBuild("k1") { buildPosterWordLine(lines[1], paint = paint) }
        assertEquals(4, PosterCoreCounters.wordLineBuildCalls)
    }

    @Test
    fun drawLitTextRunWithOutlineAndReadabilityShadowRendersCleanly() {
        val paint = testPaint(48f)
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 3_000L,
            text = "Hello",
            parts = listOf(TimedTextPart(0, 5, "Hello", startMs = 1_000L, endMs = 3_000L))
        )
        val wordLine = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.COLLAGE)
        val bitmap = Bitmap.createBitmap(256, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        drawPosterWordBlock(
            canvas = canvas,
            paint = paint,
            block = wordLine.blocks.first(),
            x = 20f,
            baselineY = 80f,
            positionMs = 2_000L,
            color = Color.White,
            unlit = 0.45f,
            strokeOutlineColor = Color.Black,
            strokeOutlineWidthPx = 4f,
            readabilityShadowColor = Color.Black.copy(alpha = 0.5f),
            readabilityShadowRadiusPx = 6f
        )

        var nonTransparentPixels = 0
        for (px in 0 until bitmap.width step 2) {
            for (py in 0 until bitmap.height step 2) {
                if ((bitmap.getPixel(px, py) ushr 24) > 0) nonTransparentPixels++
            }
        }
        assertTrue(nonTransparentPixels > 20)
        bitmap.recycle()
    }

    @Test
    fun monotoneSingleTrackPrimaryFocusNeverRollsBackward() {
        val lines = listOf(
            LyricLine(1_000L, "Primary A long span", endMs = 12_000L, id = "pA", groupId = "gA", role = VocalRole.PRIMARY),
            LyricLine(7_000L, "Primary B short", endMs = 10_000L, id = "pB", groupId = "gB", role = VocalRole.PRIMARY),
            LyricLine(14_000L, "Primary C", endMs = 18_000L, id = "pC", groupId = "gC", role = VocalRole.PRIMARY)
        )

        val at5s = resolvePosterQueueAndOverlap(lines, positionMs = 5_000L)
        assertEquals(0, at5s.focusIndex)
        assertNull(at5s.secondaryTopIndex)

        val at8s = resolvePosterQueueAndOverlap(lines, positionMs = 8_000L)
        assertEquals(1, at8s.focusIndex)
        assertEquals(0, at8s.secondaryTopIndex)

        // At 11s: B finished at 10s while A is still singing until 12s; focus must stay on B and never roll back to A.
        val at11s = resolvePosterQueueAndOverlap(lines, positionMs = 11_000L)
        assertEquals(1, at11s.focusIndex)
        assertEquals(0, at11s.secondaryTopIndex)

        val at13s = resolvePosterQueueAndOverlap(lines, positionMs = 13_000L)
        assertEquals(1, at13s.focusIndex)
        assertNull(at13s.secondaryTopIndex)

        val at15s = resolvePosterQueueAndOverlap(lines, positionMs = 15_000L)
        assertEquals(2, at15s.focusIndex)
        assertNull(at15s.secondaryTopIndex)

        // Direct seek to 11s produces the exact same result as linear playback.
        val seekTo11s = resolvePosterQueueAndOverlap(lines, positionMs = 11_000L)
        assertEquals(at11s.focusIndex, seekTo11s.focusIndex)
        assertEquals(at11s.focusQueuePosition, seekTo11s.focusQueuePosition)
        assertEquals(at11s.secondaryTopIndex, seekTo11s.secondaryTopIndex)
    }

    @Test
    fun backgroundVocalStaysOutOfMainTrackAndGoesToSecondaryTopIndex() {
        val lines = listOf(
            LyricLine(500L, "(Pre-primary bg)", endMs = 1_500L, id = "b0", groupId = "g1", role = VocalRole.BACKGROUND),
            LyricLine(2_000L, "Primary one", endMs = 5_000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(2_500L, "(Simultaneous bg)", endMs = 4_000L, id = "b1", groupId = "g1", role = VocalRole.BACKGROUND),
            LyricLine(5_500L, "(Post-primary bg)", endMs = 7_500L, id = "b2", groupId = "g2", role = VocalRole.BACKGROUND),
            LyricLine(8_000L, "Primary two", endMs = 11_000L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY)
        )

        val queue = PosterTrackQueue.from(lines, LyricDisplayIndex.from(lines, interludes = lines.interludes()))
        assertEquals(listOf(1, 4), queue.queueIndices)

        val atPreBg = resolvePosterQueueAndOverlap(lines, positionMs = 1_000L)
        assertEquals(-1, atPreBg.focusIndex)
        assertEquals(0, atPreBg.secondaryTopIndex)
        assertTrue(atPreBg.overlappingPrimaryIndices.isEmpty())
        assertEquals(listOf(1, 4), atPreBg.queueIndices)

        val atSimultaneousBg = resolvePosterQueueAndOverlap(lines, positionMs = 3_000L)
        assertEquals(1, atSimultaneousBg.focusIndex)
        assertEquals(0, atSimultaneousBg.focusQueuePosition)
        assertEquals(2, atSimultaneousBg.secondaryTopIndex)
        assertTrue(atSimultaneousBg.overlappingPrimaryIndices.isEmpty())

        val atPostBg = resolvePosterQueueAndOverlap(lines, positionMs = 6_200L)
        assertEquals(1, atPostBg.focusIndex)
        assertEquals(3, atPostBg.secondaryTopIndex)
        assertTrue(atPostBg.overlappingPrimaryIndices.isEmpty())

        val atPrimary2 = resolvePosterQueueAndOverlap(lines, positionMs = 9_000L)
        assertEquals(4, atPrimary2.focusIndex)
        assertEquals(1, atPrimary2.focusQueuePosition)
        assertNull(atPrimary2.secondaryTopIndex)

        // Zero-primary fallback: only when a song has zero primaries does the queue fall back to all non-opening lines.
        val bgOnlyLines = listOf(
            LyricLine(1_000L, "(Solo bg 1)", endMs = 3_000L, id = "sb1", groupId = "sg1", role = VocalRole.BACKGROUND),
            LyricLine(4_000L, "(Solo bg 2)", endMs = 6_000L, id = "sb2", groupId = "sg2", role = VocalRole.BACKGROUND)
        )
        val bgOnlyQueue = PosterTrackQueue.from(bgOnlyLines, LyricDisplayIndex.from(bgOnlyLines))
        assertEquals(listOf(0, 1), bgOnlyQueue.queueIndices)
    }

    @Test
    fun companionVisibilityAndOutroTrackIntroSingingHoldInterludeAndPlainFallback() {
        val lines = listOf(
            LyricLine(3_000L, "First verse", endMs = 5_000L, id = "p0", groupId = "g0", role = VocalRole.PRIMARY),
            LyricLine(7_000L, "Second verse", endMs = 9_000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(19_000L, "Final verse", endMs = 21_000L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY)
        )

        // Intro (before line 0 starts and before 400ms visual advance)
        val intro = resolvePosterQueueAndOverlap(lines, positionMs = 1_000L, holdMs = 800)
        assertFalse(intro.isCompanionVisible)
        assertFalse(intro.isInOutro)

        // Singing line 0
        val singing = resolvePosterQueueAndOverlap(lines, positionMs = 4_000L, holdMs = 800)
        assertTrue(singing.isCompanionVisible)
        assertFalse(singing.isInOutro)

        // Line-end hold (5_000L + 400ms < 5_800L; 2s gap to line 1 is not an interlude)
        val hold = resolvePosterQueueAndOverlap(lines, positionMs = 5_400L, holdMs = 800)
        assertTrue(hold.isFocusIlluminated)
        assertTrue(hold.isCompanionVisible)
        assertFalse(hold.isInOutro)

        // Real interlude (9_000L..19_000L is 10s >= 7s)
        val interlude = resolvePosterQueueAndOverlap(lines, positionMs = 13_000L, holdMs = 800)
        assertTrue(interlude.displayState.activeInterlude != null)
        assertFalse(interlude.isCompanionVisible)
        assertFalse(interlude.isInOutro)

        // Singing final line 2
        val finalSing = resolvePosterQueueAndOverlap(lines, positionMs = 20_000L, holdMs = 800)
        assertTrue(finalSing.isCompanionVisible)
        assertFalse(finalSing.isInOutro)

        // Outro after final line's hold expires (21_000L + 800L = 21_800L)
        val outro = resolvePosterQueueAndOverlap(lines, positionMs = 22_500L, holdMs = 800)
        assertFalse(outro.isFocusIlluminated)
        assertFalse(outro.isCompanionVisible)
        assertTrue(outro.isInOutro)

        // Plain-text fallback lyrics (no timestamps)
        val plainLines = listOf(
            LyricLine(timeMs = 0L, text = "Plain lyric one", hasTiming = false),
            LyricLine(timeMs = 0L, text = "Plain lyric two", hasTiming = false)
        )
        val plain = resolvePosterQueueAndOverlap(plainLines, positionMs = 0L, holdMs = 800)
        assertTrue(plain.isCompanionVisible)
        assertFalse(plain.isInOutro)
    }

    @Test
    fun collageScheduleSandwichedUntimedStaticBetweenAnchoredAndTiedMemberHasNoCollapsedSegments() {
        val paint = testPaint(50f)
        val line = LyricLine(
            timeMs = 15_000L,
            endMs = 35_000L,
            text = "alpha static beta",
            parts = listOf(
                TimedTextPart(0, 5, "alpha", startMs = 15_000L, endMs = 33_000L),
                TimedTextPart(5, 13, " static ", startMs = null, endMs = null),
                TimedTextPart(13, 17, "beta", startMs = 15_000L, endMs = 33_000L)
            )
        )
        val blocks = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.COLLAGE).blocks
        assertEquals(3, blocks.size)
        val rawGroups = blocks.map { listOf(it) }

        val scheduled = schedulePosterBlockSegments(
            rawGroups = rawGroups,
            lineStartMs = 15_000L,
            lineEndMs = 35_000L
        )
        assertEquals(3, scheduled.size)
        assertEquals(15_000L, scheduled.first().displayStartMs)
        assertEquals(35_000L, scheduled.last().displayEndMs)
        for (i in scheduled.indices) {
            val seg = scheduled[i]
            assertTrue(
                "Segment $i must have strictly positive duration, got ${seg.displayStartMs}..${seg.displayEndMs}",
                seg.displayEndMs > seg.displayStartMs
            )
            if (i > 0) {
                assertTrue(
                    "Segment $i displayStartMs (${seg.displayStartMs}) must exceed previous (${scheduled[i - 1].displayStartMs})",
                    seg.displayStartMs > scheduled[i - 1].displayStartMs
                )
                assertEquals(scheduled[i - 1].displayEndMs, seg.displayStartMs)
            }
        }
    }

    @Test
    fun resolvePosterSceneTargetsOpeningBgOnlyNeverDuplicatesToMainTrackAcrossSeeks() {
        val lines = listOf(
            LyricLine(1_000L, "(Opening bg only)", endMs = 9_000L, id = "b0", groupId = "g0", role = VocalRole.BACKGROUND),
            LyricLine(10_000L, "First primary", endMs = 15_000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(16_000L, "Second primary", endMs = 20_000L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY)
        )

        // At 1.5s during opening bg-only segment (both with fallbackIndex = -1 and fallbackIndex = 0)
        for (fallback in listOf(-1, 0)) {
            val atOpening = resolvePosterSceneTargets(lines, positionMs = 1_500L, fallbackIndex = fallback)
            assertEquals(-1, atOpening.safeFocusIndex)
            assertEquals(0, atOpening.secondaryTopIndex)
            assertEquals(1, atOpening.trackPreviewFocusIndex)
            assertEquals(0, atOpening.trackPreviewSlotIndex)
            assertFalse(atOpening.isFocusIlluminated)
            assertFalse(atOpening.isCompanionVisible)
        }

        // Advance into primary 1 then seek back to 1.5s -> identical state
        val atPrimary = resolvePosterSceneTargets(lines, positionMs = 12_000L)
        assertEquals(1, atPrimary.safeFocusIndex)
        assertNull(atPrimary.secondaryTopIndex)
        assertEquals(1, atPrimary.trackPreviewFocusIndex)
        assertEquals(0, atPrimary.trackPreviewSlotIndex)

        val seekBack = resolvePosterSceneTargets(lines, positionMs = 1_500L)
        assertEquals(-1, seekBack.safeFocusIndex)
        assertEquals(0, seekBack.secondaryTopIndex)
        assertEquals(1, seekBack.trackPreviewFocusIndex)
        assertEquals(0, seekBack.trackPreviewSlotIndex)

        // Invariant across all timestamps: secondaryTopIndex never equals safeFocusIndex or trackPreviewFocusIndex
        for (pos in 0L..22_000L step 250L) {
            val targets = resolvePosterSceneTargets(lines, positionMs = pos)
            val sec = targets.secondaryTopIndex
            if (sec != null) {
                assertTrue(
                    "safeFocusIndex (${targets.safeFocusIndex}) must never equal secondaryTopIndex ($sec) at $pos",
                    targets.safeFocusIndex != sec
                )
                assertTrue(
                    "trackPreviewFocusIndex (${targets.trackPreviewFocusIndex}) must never equal secondaryTopIndex ($sec) at $pos",
                    targets.trackPreviewFocusIndex != sec
                )
            }
        }
    }

    @Test
    fun resolvePosterSceneTargetsPureBgPlainTextAndOpeningMetadata() {
        // 1) Pure-bg-only song (zero primary lines)
        val pureBg = listOf(
            LyricLine(1_000L, "(Solo bg one)", endMs = 4_000L, id = "b0", groupId = "g0", role = VocalRole.BACKGROUND),
            LyricLine(5_000L, "(Solo bg two)", endMs = 8_000L, id = "b1", groupId = "g1", role = VocalRole.BACKGROUND)
        )
        val bgAt2s = resolvePosterSceneTargets(pureBg, positionMs = 2_000L)
        assertEquals(0, bgAt2s.safeFocusIndex)
        assertNull(bgAt2s.secondaryTopIndex)
        assertEquals(0, bgAt2s.trackPreviewFocusIndex)
        assertEquals(0, bgAt2s.trackPreviewSlotIndex)

        // 2) Plain text fallback (untimed lines)
        val plain = listOf(
            LyricLine(timeMs = 0L, text = "Plain one", hasTiming = false),
            LyricLine(timeMs = 0L, text = "Plain two", hasTiming = false)
        )
        val plainTargets = resolvePosterSceneTargets(plain, positionMs = 0L)
        assertTrue(plainTargets.safeFocusIndex >= 0)
        assertNull(plainTargets.secondaryTopIndex)
        assertTrue(plainTargets.isCompanionVisible)

        // 3) Opening metadata before first primary
        val withOpeningMeta = listOf(
            LyricLine(0L, "Song Title - Artist", endMs = 4_000L, role = VocalRole.OPENING_METADATA),
            LyricLine(5_000L, "First verse", endMs = 9_000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY)
        )
        val metaTargets = resolvePosterSceneTargets(withOpeningMeta, positionMs = 2_000L)
        assertTrue(metaTargets.safeFocusIndex >= 0)
        assertEquals(0, metaTargets.safeFocusIndex)
        assertNull(metaTargets.secondaryTopIndex)
    }

    @Test
    fun resolvePosterSceneTargetsThreePartOverlapPrioritizesPrimaryOverBgStatelessly() {
        val lines = listOf(
            LyricLine(10_000L, "Primary 1 long", endMs = 25_000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(12_000L, "Primary 2 mid", endMs = 18_000L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY),
            LyricLine(13_000L, "(Background short)", endMs = 17_000L, id = "b1", groupId = "g2", role = VocalRole.BACKGROUND)
        )

        // At 15s: Primary 2 is focus, overlapping Primary 1 beats Bg in secondaryTopIndex
        val at15s = resolvePosterSceneTargets(lines, positionMs = 15_000L)
        assertEquals(1, at15s.safeFocusIndex)
        assertEquals(0, at15s.secondaryTopIndex)
        assertTrue(at15s.safeFocusIndex != at15s.secondaryTopIndex)

        // Stateless under direct seek from 22s back to 15s
        val at22s = resolvePosterSceneTargets(lines, positionMs = 22_000L)
        assertEquals(1, at22s.safeFocusIndex)
        assertEquals(0, at22s.secondaryTopIndex)
        val seekTo15s = resolvePosterSceneTargets(lines, positionMs = 15_000L)
        assertEquals(at15s, seekTo15s)
    }

    @Test
    fun posterOutlineModeResolvesPerInkColorForAutoCustomAndNone() {
        val darkInk = Color(0xFF090909)
        assertEquals(Color.Black.copy(alpha = 0.9f), PosterOutlineMode.Auto.resolveFor(Color.White))
        assertEquals(Color.White.copy(alpha = 0.9f), PosterOutlineMode.Auto.resolveFor(darkInk))

        assertEquals(Color.Red.copy(alpha = 1f), PosterOutlineMode.Custom(Color.Red).resolveFor(Color.White))
        assertEquals(Color.Red.copy(alpha = 1f), PosterOutlineMode.Custom(Color.Red).resolveFor(darkInk))

        assertNull(PosterOutlineMode.None.resolveFor(Color.White))
        assertNull(PosterOutlineMode.None.resolveFor(darkInk))

        val autoOverlay = PosterSurfaceMode.DesktopOverlay(
            showBackdrop = true,
            outlineWidthPx = 3f,
            outlineMode = PosterOutlineMode.Auto
        )
        assertEquals(Color.Black.copy(alpha = 0.9f), autoOverlay.resolveOutlineColor(Color.White))
        assertEquals(Color.White.copy(alpha = 0.9f), autoOverlay.resolveOutlineColor(darkInk))
    }
}
