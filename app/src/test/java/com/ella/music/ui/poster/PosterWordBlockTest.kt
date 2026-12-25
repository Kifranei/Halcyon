package com.ella.music.ui.poster

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.drawPosterSeparatePronunciation
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.posterHorizontalCameraOffset
import com.ella.music.ui.poster.lyric.core.posterTimingProgress
import com.ella.music.ui.poster.lyric.core.posterTypeLayout
import com.ella.music.ui.poster.lyric.core.resolvePosterQueueAndOverlap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PosterWordBlockTest {

    private fun testPaint(sizePx: Float = 60f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }

    @Test
    fun overwideRubyExpandsSlotWidthCentersBodyAndLaysOutWithoutOverlap() {
        val paint = testPaint(60f)
        val line = LyricLine(
            timeMs = 1000L,
            text = "志の",
            endMs = 3000L,
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 1,
                    text = "志",
                    startMs = 1000L,
                    endMs = 2400L,
                    ruby = listOf(
                        LyricRubyPart("こ", 1000L, 1250L),
                        LyricRubyPart("こ", 1250L, 1500L),
                        LyricRubyPart("ろ", 1500L, 1750L),
                        LyricRubyPart("ざ", 1750L, 2100L),
                        LyricRubyPart("し", 2100L, 2400L)
                    )
                ),
                TimedTextPart(from = 1, until = 2, text = "の", startMs = 2400L, endMs = 3000L)
            )
        )

        val flow = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(showRuby = true, showPronunciation = false),
            grouping = PosterWordGrouping.FLOW
        )
        assertEquals(2, flow.blocks.size)
        val first = flow.blocks[0]
        val second = flow.blocks[1]
        val rubyTrack = first.rubyTrack
        assertNotNull(rubyTrack)
        requireNotNull(rubyTrack)
        assertTrue(rubyTrack.totalWidthPx > first.bodyWidthPx)
        assertEquals(rubyTrack.totalWidthPx, first.widthPx, 0.01f)
        assertEquals((first.widthPx - first.bodyWidthPx) / 2f, first.bodyOffsetX, 0.01f)
        assertTrue(first.bodyOffsetX > 0f)
        assertTrue(first.topAnnotationHeightPx > 0f)
        assertEquals(first.topAnnotationHeightPx + first.bodyHeightPx, first.totalHeightPx, 0.01f)
        assertEquals(first.widthPx, flow.blockOffsetsX[1], 0.01f)
        assertEquals(first.widthPx + second.widthPx, flow.totalWidthPx, 0.01f)

        val collage = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(showRuby = true, showPronunciation = false),
            grouping = PosterWordGrouping.COLLAGE
        )
        val boxes = posterTypeLayout(collage.blocks, width = 900f, height = 500f, seed = 0, sonnet = false)
        assertEquals(2, boxes.size)
        assertTrue(boxes[0].topAnnotationHeight > 0f)
        assertEquals(
            boxes[0].topAnnotationHeight + boxes[0].bodyHeight,
            boxes[0].height,
            0.05f
        )
        // Boxes on the same or adjacent rows must not overlap.
        val left0 = boxes[0].x - boxes[0].width / 2f
        val right0 = boxes[0].x + boxes[0].width / 2f
        val left1 = boxes[1].x - boxes[1].width / 2f
        val right1 = boxes[1].x + boxes[1].width / 2f
        val top0 = boxes[0].y - boxes[0].height / 2f
        val bottom0 = boxes[0].y + boxes[0].height / 2f
        val top1 = boxes[1].y - boxes[1].height / 2f
        val bottom1 = boxes[1].y + boxes[1].height / 2f
        val horizontalDisjoint = right0 <= left1 + 0.01f || right1 <= left0 + 0.01f
        val verticalDisjoint = bottom0 <= top1 + 0.01f || bottom1 <= top0 + 0.01f
        assertTrue(horizontalDisjoint || verticalDisjoint)
    }

    @Test
    fun rubyAndInlinePronunciationBothKeepIndependentTimedRunsWithoutMutualExclusion() {
        val paint = testPaint(60f)
        val line = LyricLine(
            timeMs = 1000L,
            text = "生命",
            endMs = 2000L,
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 2,
                    text = "生命",
                    sourceStartMs = 1000L,
                    sourceEndMs = 2000L,
                    startMs = 1000L,
                    endMs = 2000L,
                    ruby = listOf(
                        LyricRubyPart("い", 1000L, 1300L),
                        LyricRubyPart("の", 1300L, 1700L),
                        LyricRubyPart("ち", 1700L, 2000L)
                    )
                )
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "i no chi",
                parts = listOf(
                    TimedTextPart(0, 1, "i", startMs = 1000L, endMs = 1300L),
                    TimedTextPart(2, 4, "no", startMs = 1300L, endMs = 1700L),
                    TimedTextPart(5, 8, "chi", startMs = 1700L, endMs = 2000L)
                )
            )
        )

        val inlineModel = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = false,
                showRuby = true,
                showPronunciation = true,
                alignPronunciation = true
            ),
            grouping = PosterWordGrouping.FLOW
        )
        val block = inlineModel.blocks.single()
        val inlineRuby = requireNotNull(block.rubyTrack)
        val inlinePron = requireNotNull(block.inlinePronTrack)
        assertNull(inlineModel.separatePronunciation)
        assertEquals(listOf("い", "の", "ち"), inlineRuby.runs.map { it.text })
        assertEquals(
            listOf(
                SegmentTiming.Timed(1000L, 1300L),
                SegmentTiming.Timed(1300L, 1700L),
                SegmentTiming.Timed(1700L, 2000L)
            ),
            inlineRuby.runs.map { it.timing }
        )
        assertEquals(listOf("i", "no", "chi"), inlinePron.runs.map { it.text })
        assertEquals(
            listOf(
                SegmentTiming.Timed(1000L, 1300L),
                SegmentTiming.Timed(1300L, 1700L),
                SegmentTiming.Timed(1700L, 2000L)
            ),
            inlinePron.runs.map { it.timing }
        )

        val rubyOnly = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(showRuby = true, showPronunciation = false),
            grouping = PosterWordGrouping.FLOW
        )
        assertTrue(block.topAnnotationHeightPx > rubyOnly.blocks.single().topAnnotationHeightPx)

        val separateModel = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = false,
                showRuby = true,
                showPronunciation = true,
                alignPronunciation = false
            ),
            grouping = PosterWordGrouping.FLOW
        )
        val separateBlock = separateModel.blocks.single()
        assertNotNull(separateBlock.rubyTrack)
        assertNull(separateBlock.inlinePronTrack)
        assertNotNull(separateModel.separatePronunciation)
        val timedSeparateRuns = separateModel.separatePronunciation!!.runs.filter { it.timing is SegmentTiming.Timed }
        assertEquals(listOf("i", "no", "chi"), timedSeparateRuns.map { it.text })
    }

    @Test
    fun pureKanaProducesNoRubyAndNoArtificialCjkSpacing() {
        val paint = testPaint(50f)
        val line = LyricLine(
            timeMs = 0L,
            text = "あいう",
            endMs = 1500L,
            parts = listOf(
                TimedTextPart(0, 1, "あ", startMs = 0L, endMs = 500L),
                TimedTextPart(1, 2, "い", startMs = 500L, endMs = 1000L),
                TimedTextPart(2, 3, "う", startMs = 1000L, endMs = 1500L)
            )
        )

        val flow = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(showRuby = true, showPronunciation = false),
            grouping = PosterWordGrouping.FLOW
        )
        assertEquals(listOf("あ", "い", "う"), flow.blocks.map { it.text })
        flow.blocks.forEach { block ->
            assertNull(block.rubyTrack)
            assertNull(block.inlinePronTrack)
            assertEquals(0f, block.topAnnotationHeightPx, 0.01f)
            assertEquals(block.bodyHeightPx, block.totalHeightPx, 0.01f)
        }
        val expectedWidth = flow.blocks.sumOf { it.bodyWidthPx.toDouble() }.toFloat()
        assertEquals(expectedWidth, flow.totalWidthPx, 0.01f)
    }

    @Test
    fun staticMiddleGapInMoreTtmlIsPreservedWithoutDroppingCharactersOrTiming() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <body><div>
            <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span></p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val line = preparePlaybackLyrics(loaded).lines.single()

        for (grouping in listOf(PosterWordGrouping.FLOW, PosterWordGrouping.COLLAGE)) {
            val wordLine = buildPosterWordLine(
                line = line,
                paint = testPaint(50f),
                config = VocalRenderConfig(fauxWordTimingEnabled = false),
                grouping = grouping
            )
            assertEquals(listOf("甲", "中", "乙"), wordLine.blocks.map { it.text })
            assertEquals(SegmentTiming.Timed(1_000L, 7_000L), wordLine.blocks[0].bodyRuns.single().timing)
            assertEquals(SegmentTiming.Static, wordLine.blocks[1].bodyRuns.single().timing)
            assertEquals(SegmentTiming.Timed(5_000L, 10_000L), wordLine.blocks[2].bodyRuns.single().timing)
        }
    }

    @Test
    fun untimedRubyRemainsStaticWhenFauxWordTimingIsOffAndSweepsWhenOn() {
        val paint = testPaint(60f)
        val line = LyricLine(
            timeMs = 1000L,
            text = "運命",
            endMs = 2000L,
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 2,
                    text = "運命",
                    startMs = 1000L,
                    endMs = 2000L,
                    ruby = listOf(LyricRubyPart("さだめ", null, null))
                )
            )
        )

        val staticRubyLine = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(fauxWordTimingEnabled = false, showRuby = true),
            grouping = PosterWordGrouping.FLOW
        )
        val staticRun = staticRubyLine.blocks.single().rubyTrack!!.runs.single()
        assertEquals(SegmentTiming.Static, staticRun.timing)
        assertNull(posterTimingProgress(staticRun.timing, 1200L))

        // Verify drawn Ruby pixels stay identical before, during, and after body timing when static.
        val block = staticRubyLine.blocks.single()
        val width = (block.widthPx + 40f).toInt().coerceAtLeast(100)
        val height = (block.totalHeightPx + 40f).toInt().coerceAtLeast(100)
        val baseline = 20f + block.topAnnotationHeightPx - block.bodyAscentPx
        val rubyBandBottom = (20f + block.topAnnotationHeightPx - 1f).toInt().coerceAtLeast(1)

        fun renderRubyBandAt(posMs: Long): IntArray {
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawPosterWordBlock(
                canvas = canvas,
                paint = testPaint(60f),
                block = block,
                x = 20f,
                baselineY = baseline,
                positionMs = posMs,
                color = Color.White,
                unlit = 0f,
                drawAnnotations = true
            )
            return IntArray(width * rubyBandBottom).also {
                bmp.getPixels(it, 0, width, 0, 0, width, rubyBandBottom)
            }
        }

        val beforeRuby = renderRubyBandAt(500L)
        val midRuby = renderRubyBandAt(1500L)
        assertTrue(beforeRuby.any { AndroidColor.alpha(it) > 0 })
        assertTrue(beforeRuby.contentEquals(midRuby))

        val fauxRubyLine = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(fauxWordTimingEnabled = true, showRuby = true),
            grouping = PosterWordGrouping.FLOW
        )
        assertEquals(
            SegmentTiming.Timed(1000L, 2000L),
            fauxRubyLine.blocks.single().rubyTrack!!.runs.single().timing
        )
    }

    @Test
    fun flowPreservesWhitespaceAndCollageGroupsEnglishSyllablesIntoVisualWords() {
        val line = LyricLine(
            timeMs = 500L,
            text = "Weave that prosaic poem",
            endMs = 1800L,
            parts = listOf(
                TimedTextPart(0, 11, "Weave that ", 500L, 850L, 500L, 850L),
                TimedTextPart(11, 14, "pro", 850L, 1000L, 850L, 1000L),
                TimedTextPart(14, 19, "saic ", 1000L, 1250L, 1000L, 1250L),
                TimedTextPart(19, 23, "poem", 1300L, 1800L, 1300L, 1800L)
            )
        )
        val paint = testPaint(48f)

        val flow = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.FLOW)
        assertEquals("Weave that prosaic poem", flow.blocks.joinToString("") { it.text })
        val flowProsaic = flow.blocks.first { it.text == "prosaic" }
        assertEquals(listOf("pro", "saic"), flowProsaic.bodyRuns.map { it.text })

        val collage = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.COLLAGE)
        assertEquals(listOf("Weave", "that", "prosaic", "poem"), collage.blocks.map { it.text })
        assertEquals(
            listOf(
                SegmentTiming.Timed(850L, 1000L),
                SegmentTiming.Timed(1000L, 1250L)
            ),
            collage.blocks[2].bodyRuns.map { it.timing }
        )
    }

    @Test
    fun horizontalCameraOffsetHandlesNonOverwideHoldFollowEndAndUntimedLineProgress() {
        // Non-overwide: static centered (0.5f) and static left-anchored (0f) regardless of focusX.
        assertEquals(100f, posterHorizontalCameraOffset(300f, 500f, focusX = 0f), 0.01f)
        assertEquals(100f, posterHorizontalCameraOffset(300f, 500f, focusX = 250f), 0.01f)
        assertEquals(0f, posterHorizontalCameraOffset(300f, 500f, focusX = 250f, anchorAlignment = 0f), 0.01f)

        // Overwide: holdFraction = 0.32 -> holdPx = 128f, overflow = 600f.
        assertEquals(0f, posterHorizontalCameraOffset(1000f, 400f, focusX = 0f), 0.01f)
        assertEquals(0f, posterHorizontalCameraOffset(1000f, 400f, focusX = 128f), 0.01f)
        assertEquals(-200f, posterHorizontalCameraOffset(1000f, 400f, focusX = 328f), 0.01f)
        assertEquals(-600f, posterHorizontalCameraOffset(1000f, 400f, focusX = 728f), 0.01f)
        assertEquals(-600f, posterHorizontalCameraOffset(1000f, 400f, focusX = 1000f), 0.01f)

        // Untimed overwide line advances smoothly by line progress after opening hold.
        val untimed = LyricLine(
            timeMs = 1000L,
            text = "A very long untimed lyric line that definitely overflows the horizontal viewport width",
            endMs = 5000L
        )
        val wordLine = buildPosterWordLine(
            line = untimed,
            paint = testPaint(64f),
            config = VocalRenderConfig(fauxWordTimingEnabled = false),
            grouping = PosterWordGrouping.FLOW
        )
        val viewport = (wordLine.totalWidthPx * 0.45f).coerceAtLeast(100f)
        val overflow = wordLine.totalWidthPx - viewport
        assertTrue(overflow > 50f)

        val atStart = posterHorizontalCameraOffset(wordLine, positionMs = 1000L, viewportWidth = viewport)
        val atEarly = posterHorizontalCameraOffset(wordLine, positionMs = 1200L, viewportWidth = viewport)
        val atMid = posterHorizontalCameraOffset(wordLine, positionMs = 3000L, viewportWidth = viewport)
        val atLate = posterHorizontalCameraOffset(wordLine, positionMs = 4200L, viewportWidth = viewport)
        val atEnd = posterHorizontalCameraOffset(wordLine, positionMs = 5000L, viewportWidth = viewport)

        assertEquals(0f, atStart, 0.01f)
        assertEquals(0f, atEarly, 0.01f)
        assertTrue(atMid < 0f && atMid > -overflow)
        assertTrue(atLate < atMid && atLate > -overflow)
        assertEquals(-overflow, atEnd, 0.01f)
    }

    @Test
    fun resolvePosterQueueAndOverlapPrioritizesPrimaryFiltersAttachedBgAndDetectsOverlappingPrimary() {
        val lines = listOf(
            LyricLine(
                timeMs = 1000L,
                text = "Primary One",
                endMs = 4000L,
                id = "p1",
                groupId = "g1",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 1200L,
                text = "(Attached Bg)",
                endMs = 3500L,
                id = "b1",
                groupId = "g1",
                role = VocalRole.BACKGROUND
            ),
            LyricLine(
                timeMs = 2500L,
                text = "Primary Two",
                endMs = 6000L,
                id = "p2",
                groupId = "g2",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 6500L,
                text = "(Standalone Bg)",
                endMs = 8000L,
                id = "b2",
                groupId = "g3",
                role = VocalRole.BACKGROUND
            )
        )

        // Primary beats attached background; attached background is excluded from queue and goes to secondaryTopIndex while singing.
        val at1500 = resolvePosterQueueAndOverlap(lines, positionMs = 1500L)
        assertEquals(0, at1500.focusIndex)
        assertEquals(listOf(0, 2), at1500.queueIndices)
        assertEquals(0, at1500.focusQueuePosition)
        assertTrue(at1500.overlappingPrimaryIndices.isEmpty())
        assertEquals(1, at1500.previousOverlappingPrimaryIndex)
        assertEquals(1, at1500.secondaryTopIndex)

        // Primary Two overlaps Primary One during [2500, 4000): latest primary takes focus, One stays in overlappingPrimaryIndices,
        // while Attached Bg (1200..3500) started later than Primary One (1000..4000) so secondaryTopIndex selects 1 until 3500ms.
        val at3000 = resolvePosterQueueAndOverlap(lines, positionMs = 3000L)
        assertEquals(2, at3000.focusIndex)
        assertEquals(1, at3000.focusQueuePosition)
        assertEquals(setOf(0), at3000.overlappingPrimaryIndices)
        assertEquals(1, at3000.previousOverlappingPrimaryIndex)
        assertEquals(1, at3000.secondaryTopIndex)

        // After Attached Bg ends at 3500ms while Primary One is still singing until 4000ms, secondaryTopIndex falls back to Primary One (0).
        val at3700 = resolvePosterQueueAndOverlap(lines, positionMs = 3700L)
        assertEquals(2, at3700.focusIndex)
        assertEquals(setOf(0), at3700.overlappingPrimaryIndices)
        assertEquals(0, at3700.previousOverlappingPrimaryIndex)
        assertEquals(0, at3700.secondaryTopIndex)

        // Once Primary One finishes singing at 4000ms, it leaves overlappingPrimaryIndices.
        val at4500 = resolvePosterQueueAndOverlap(lines, positionMs = 4500L)
        assertEquals(2, at4500.focusIndex)
        assertTrue(at4500.overlappingPrimaryIndices.isEmpty())
        assertNull(at4500.previousOverlappingPrimaryIndex)

        // Standalone background stays out of main track and routes to secondaryTopIndex while main focus remains on Primary Two.
        val at7000 = resolvePosterQueueAndOverlap(lines, positionMs = 7000L)
        assertEquals(2, at7000.focusIndex)
        assertEquals(1, at7000.focusQueuePosition)
        assertEquals(3, at7000.secondaryTopIndex)
    }

    @Test
    fun threeTrackFeatheredSweepInvertedInkAndSeparateRowNeverLightFutureSyllables() {
        val line = LyricLine(
            timeMs = 1000L,
            text = "命",
            endMs = 2000L,
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 1,
                    text = "命",
                    sourceStartMs = 1000L,
                    sourceEndMs = 2000L,
                    startMs = 1000L,
                    endMs = 2000L,
                    ruby = listOf(
                        LyricRubyPart("い", 1000L, 1400L),
                        LyricRubyPart("の", 1400L, 2000L)
                    )
                )
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "i no",
                parts = listOf(
                    TimedTextPart(0, 1, "i", startMs = 1000L, endMs = 1400L),
                    TimedTextPart(2, 4, "no", startMs = 1400L, endMs = 2000L)
                )
            )
        )

        val paint = testPaint(100f)
        val wordLine = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = false,
                showRuby = true,
                showPronunciation = true,
                alignPronunciation = true
            ),
            grouping = PosterWordGrouping.FLOW,
            annotationScale = 0.40f
        )
        val block = wordLine.blocks.single()
        val ruby = requireNotNull(block.rubyTrack)
        val pron = requireNotNull(block.inlinePronTrack)

        val pad = 30f
        val bmpW = (block.widthPx + pad * 2f).toInt().coerceAtLeast(160)
        val bmpH = (block.totalHeightPx + pad * 2f).toInt().coerceAtLeast(240)
        val baseline = pad + block.topAnnotationHeightPx - block.bodyAscentPx
        val bodyTop = baseline + block.bodyAscentPx
        val pronBaseline = bodyTop - block.annotationGapPx - pron.descentPx
        val rubyBaseline = pronBaseline + pron.ascentPx - block.annotationGapPx - ruby.descentPx

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawPosterWordBlock(
            canvas = canvas,
            paint = testPaint(100f),
            block = block,
            x = pad,
            baselineY = baseline,
            positionMs = 1350L,
            color = Color.White,
            unlit = 0f,
            drawAnnotations = true
        )

        fun bandMaxAlpha(left: Int, right: Int, top: Int, bottom: Int): Int {
            var maxA = 0
            for (y in top.coerceIn(0, bmpH - 1)..bottom.coerceIn(0, bmpH - 1)) {
                for (x in left.coerceIn(0, bmpW - 1)..right.coerceIn(0, bmpW - 1)) {
                    maxA = maxOf(maxA, AndroidColor.alpha(bitmap.getPixel(x, y)))
                }
            }
            return maxA
        }

        // Body at 1350ms (35% of 1000..2000) has a feathered sweep front with multiple alphas.
        val bodyLeft = (pad + block.bodyOffsetX).toInt()
        val bodyRight = (pad + block.bodyOffsetX + block.bodyWidthPx).toInt()
        val bodyBandTop = (baseline + block.bodyAscentPx).toInt().coerceIn(0, bmpH - 1)
        val bodyBandBottom = (baseline + block.bodyDescentPx).toInt().coerceIn(0, bmpH - 1)
        val bodyAlphas = buildList {
            for (y in bodyBandTop..bodyBandBottom) {
                for (x in bodyLeft..bodyRight) {
                    add(AndroidColor.alpha(bitmap.getPixel(x, y)))
                }
            }
        }
        assertTrue("Body sweep should have feathered intermediate alphas", bodyAlphas.distinct().size > 4)
        assertTrue(bodyAlphas.any { it == 255 } && bodyAlphas.any { it == 0 })

        // Ruby syllable 0 (1000..1400) is lit at 1350ms; future syllable 1 (1400..2000) is completely unlit.
        val rubyStartX = pad + (block.widthPx - ruby.totalWidthPx) / 2f
        val rubyTop = (rubyBaseline + ruby.ascentPx).toInt()
        val rubyBottom = (rubyBaseline + ruby.descentPx).toInt()
        assertTrue(
            bandMaxAlpha(
                (rubyStartX + ruby.runs[0].leftOffsetPx).toInt(),
                (rubyStartX + ruby.runs[0].leftOffsetPx + ruby.runs[0].widthPx - 2f).toInt(),
                rubyTop,
                rubyBottom
            ) > 0
        )
        assertEquals(
            0,
            bandMaxAlpha(
                (rubyStartX + ruby.runs[1].leftOffsetPx + 2f).toInt(),
                (rubyStartX + ruby.runs[1].leftOffsetPx + ruby.runs[1].widthPx).toInt(),
                rubyTop,
                rubyBottom
            )
        )

        // Inline pronunciation syllable 0 (1000..1400) is lit; future syllable 1 (1400..2000) is completely unlit.
        val pronStartX = pad + (block.widthPx - pron.totalWidthPx) / 2f
        val pronTop = (pronBaseline + pron.ascentPx).toInt()
        val pronBottom = (pronBaseline + pron.descentPx).toInt()
        assertTrue(
            bandMaxAlpha(
                (pronStartX + pron.runs[0].leftOffsetPx).toInt(),
                (pronStartX + pron.runs[0].leftOffsetPx + pron.runs[0].widthPx - 2f).toInt(),
                pronTop,
                pronBottom
            ) > 0
        )
        assertEquals(
            0,
            bandMaxAlpha(
                (pronStartX + pron.runs[1].leftOffsetPx + 2f).toInt(),
                (pronStartX + pron.runs[1].leftOffsetPx + pron.runs[1].widthPx).toInt(),
                pronTop,
                pronBottom
            )
        )

        // Inverted ink pass (ColorField pass == 1): dark ink renders across body, ruby, and inline pron.
        val paperBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        paperBmp.eraseColor(AndroidColor.rgb(200, 200, 200))
        val paperCanvas = Canvas(paperBmp)
        drawPosterWordBlock(
            canvas = paperCanvas,
            paint = testPaint(100f),
            block = block,
            x = pad,
            baselineY = baseline,
            positionMs = 2000L,
            color = Color(0xFF090909),
            unlit = 0.45f,
            drawAnnotations = true
        )
        fun hasDarkInkInBand(top: Int, bottom: Int): Boolean {
            for (y in top.coerceIn(0, bmpH - 1)..bottom.coerceIn(0, bmpH - 1)) {
                for (x in 0 until bmpW) {
                    val p = paperBmp.getPixel(x, y)
                    if (AndroidColor.red(p) < 80 && AndroidColor.green(p) < 80 && AndroidColor.blue(p) < 80) {
                        return true
                    }
                }
            }
            return false
        }
        assertTrue(hasDarkInkInBand(rubyTop, rubyBottom))
        assertTrue(hasDarkInkInBand(pronTop, pronBottom))
        assertTrue(hasDarkInkInBand(bodyBandTop, bodyBandBottom))

        // Separate pronunciation row also sweeps timed runs and never lights future words.
        val sepModel = buildPosterWordLine(
            line = line.copy(
                pronunciationTrack = SelectedCompanionTrack(
                    text = "ino chi",
                    parts = listOf(
                        TimedTextPart(0, 3, "ino", startMs = 1000L, endMs = 1400L),
                        TimedTextPart(4, 7, "chi", startMs = 1600L, endMs = 2000L)
                    )
                )
            ),
            paint = testPaint(100f),
            config = VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = false),
            separatePronScale = 0.50f
        )
        val sepPron = requireNotNull(sepModel.separatePronunciation)
        val sepBmp = Bitmap.createBitmap(260, 120, Bitmap.Config.ARGB_8888)
        drawPosterSeparatePronunciation(
            canvas = Canvas(sepBmp),
            paint = testPaint(100f),
            pronunciation = sepPron,
            prepared = sepModel.prepared,
            centerX = 130f,
            baselineY = 80f,
            maxWidthPx = 240f,
            positionMs = 1200L,
            color = Color.White,
            unlit = 0f
        )
        val sepStartX = 130f - sepPron.totalWidthPx / 2f
        val firstStartX = sepStartX.toInt().coerceIn(0, 259)
        val firstEndX = (sepStartX + sepPron.runs[0].widthPx - 2f).toInt().coerceIn(firstStartX, 259)
        val futureStartX = (sepStartX + sepPron.runs.last().leftOffsetPx + 2f).toInt().coerceIn(0, 259)
        val futureEndX = (sepStartX + sepPron.totalWidthPx).toInt().coerceIn(futureStartX, 259)
        assertTrue(
            (firstStartX..firstEndX).any { x ->
                (20..95).any { y -> AndroidColor.alpha(sepBmp.getPixel(x, y)) > 0 }
            }
        )
        assertFalse(
            (futureStartX..futureEndX).any { x ->
                (20..95).any { y -> AndroidColor.alpha(sepBmp.getPixel(x, y)) > 0 }
            }
        )
    }

    @Test
    fun equalTimestampTtmlAdvancesPosterLineFocusXAndHorizontalCameraSmoothlyWithoutMutatingWordTiming() {
        val fiftyChars = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午未申酉戌亥天地玄黄宇宙洪荒日月盈昃辰宿列张寒来"
        assertEquals(50, fiftyChars.length)
        val spans = fiftyChars.map { ch -> """<span begin="1s" end="9s">$ch</span>""" }.joinToString("")
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <body><div>
            <p begin="1s" end="9s" itunes:key="L1">$spans</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val line = preparePlaybackLyrics(loaded).lines.single()
        val wordLine = buildPosterWordLine(
            line = line,
            paint = testPaint(80f),
            config = VocalRenderConfig(fauxWordTimingEnabled = false),
            grouping = PosterWordGrouping.FLOW
        )

        // Authored word timing stays untouched on every block.
        assertEquals(50, wordLine.blocks.size)
        wordLine.blocks.forEach { block ->
            assertEquals(
                listOf(SegmentTiming.Timed(1000L, 9000L)),
                block.bodyRuns.map { it.timing }
            )
        }

        val viewportWidth = (wordLine.totalWidthPx * 0.35f).coerceAtLeast(120f)
        val overflow = wordLine.totalWidthPx - viewportWidth
        assertTrue("Expected overwide 50-char line (overflow=$overflow)", overflow > 200f)

        val sampleTimes = listOf(1000L, 2000L, 3500L, 5000L, 6500L, 8000L, 9000L)
        val focusPositions = sampleTimes.map { pos ->
            wordLine.readingTimeline.focusXAt(positionMs = pos, viewportWidth = viewportWidth)
        }
        assertEquals(0f, focusPositions.first(), 0.5f)
        assertEquals(wordLine.totalWidthPx, focusPositions.last(), 0.5f)
        for (i in 1 until focusPositions.size) {
            assertTrue(
                "posterLineFocusX must advance strictly (${focusPositions[i - 1]} -> ${focusPositions[i]})",
                focusPositions[i] > focusPositions[i - 1]
            )
        }

        // Camera must NOT lock at -overflow at 1050ms; it starts at 0f and sweeps smoothly to -overflow.
        val camEarly = posterHorizontalCameraOffset(wordLine, positionMs = 1050L, viewportWidth = viewportWidth)
        val camMid = posterHorizontalCameraOffset(wordLine, positionMs = 5000L, viewportWidth = viewportWidth)
        val camEnd = posterHorizontalCameraOffset(wordLine, positionMs = 9000L, viewportWidth = viewportWidth)
        assertEquals(0f, camEarly, 0.5f)
        assertTrue("Camera at mid ($camMid) must be strictly between 0 and -$overflow", camMid < -10f && camMid > -overflow + 10f)
        assertEquals(-overflow, camEnd, 0.5f)
    }
}
