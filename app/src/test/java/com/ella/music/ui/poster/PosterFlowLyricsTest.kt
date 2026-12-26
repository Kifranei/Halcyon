package com.ella.music.ui.poster

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.ui.poster.lyric.core.PosterLyricConfig
import com.ella.music.ui.poster.lyric.core.rememberPosterLyricState
import com.ella.music.ui.poster.lyric.scenes.FlowLyricScene
import com.ella.music.ui.poster.lyric.scenes.PosterFlowRowRect
import com.ella.music.ui.poster.lyric.scenes.computePosterFlowLineProgress
import com.ella.music.ui.poster.lyric.scenes.computePosterFlowRowTops
import com.ella.music.ui.poster.lyric.scenes.computePosterFlowScrollTargetY
import com.ella.music.ui.poster.lyric.scenes.computePosterFlowVisibleRowRects
import com.ella.music.ui.poster.lyric.scenes.resolvePosterFlowStablePrimarySp
import com.ella.music.ui.poster.lyric.scenes.resolvePosterFlowTextSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w840dp-h480dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PosterFlowLyricsTest {

    @get:Rule
    val compose = createComposeRule()

    private fun assertStrictlySeparated(
        rects: List<PosterFlowRowRect>,
        minGapPx: Float,
        context: String
    ) {
        assertTrue("Expected at least 2 rects for $context", rects.size >= 2)
        for (i in 0 until rects.lastIndex) {
            val upper = rects[i]
            val lower = rects[i + 1]
            assertTrue(
                "$context: row ${upper.index} bottom (${upper.bottom}) must be < row ${lower.index} top (${lower.top})",
                upper.bottom < lower.top
            )
            val actualGap = lower.top - upper.bottom
            assertTrue(
                "$context: gap between row ${upper.index} and ${lower.index} ($actualGap) must be >= $minGapPx",
                actualGap >= minGapPx - 0.01f
            )
        }
    }

    @Test
    fun longBeforeShortAndShortBeforeLongNeverOverlapAndPreserveGap() {
        val gapPx = 90f
        val estimatedPx = 174f
        val indices = (0..5).toList()
        // Mix tall multi-line rows (540px) directly before short 1-line rows (96px) and vice versa.
        val heights = mapOf(
            0 to 540,
            1 to 96,
            2 to 96,
            3 to 620,
            4 to 110,
            5 to 480
        )
        val rowTops = computePosterFlowRowTops(
            heights = heights,
            indices = indices,
            gapPx = gapPx,
            estimatedPx = estimatedPx
        )

        for (viewportHeightPx in listOf(2400f, 1080f)) {
            for (focusIndex in indices) {
                val focusTop = rowTops.getValue(focusIndex)
                val focusHeight = heights.getValue(focusIndex).toFloat()
                val scrollY = computePosterFlowScrollTargetY(
                    focusTop = focusTop,
                    focusHeight = focusHeight,
                    viewportHeightPx = viewportHeightPx,
                    lineProgress = 0.25f
                )
                val rects = computePosterFlowVisibleRowRects(
                    rowTops = rowTops,
                    heights = heights,
                    visibleIndices = indices,
                    scrollY = scrollY,
                    estimatedPx = estimatedPx
                )
                assertStrictlySeparated(
                    rects = rects,
                    minGapPx = gapPx,
                    context = "vh=$viewportHeightPx focus=$focusIndex"
                )
            }
        }
    }

    @Test
    fun dualOverlappingPrimariesStaySeparatedAcrossPortraitLandscapeAndFontScales() {
        // Viewports: portrait (1080x2400) and landscape (2400x1080) at xxhdpi (density = 3.0)
        val viewports = listOf(
            Triple("portrait", 1080f, 2400f),
            Triple("landscape", 2400f, 1080f)
        )
        val fontScales = listOf(0.8f, 1.0f, 1.5f)
        val density = 3f
        val gapPx = 30f * density
        val estimatedPx = 58f * density

        for ((label, widthPx, heightPx) in viewports) {
            val widthDp = widthPx / density
            val heightDp = heightPx / density
            for (fontScale in fontScales) {
                val sizes = resolvePosterFlowTextSizes(viewportHeightDp = heightDp, fontScale = fontScale)
                val stableSp = resolvePosterFlowStablePrimarySp(viewportWidthDp = widthDp, textSizes = sizes)
                assertTrue(
                    "$label scale=$fontScale: stablePrimarySp ($stableSp) must never exceed basePrimarySp (${sizes.basePrimarySp})",
                    stableSp <= sizes.basePrimarySp + 0.001f
                )
                assertTrue(
                    "$label scale=$fontScale: stablePrimarySp ($stableSp) must be >= baseNeighbourSp * 1.15f",
                    stableSp >= sizes.baseNeighbourSp * 1.15f - 0.001f
                )

                // Simulate dual overlapping primary rows (tall primary #1 followed by primary #2)
                val indices = listOf(0, 1, 2, 3, 4)
                val heights = mapOf(
                    0 to (140 * fontScale).toInt(),
                    1 to (420 * fontScale).toInt(), // Primary A (multi-line + translation)
                    2 to (260 * fontScale).toInt(), // Primary B (simultaneously active duet)
                    3 to (120 * fontScale).toInt(),
                    4 to (340 * fontScale).toInt()
                )
                val rowTops = computePosterFlowRowTops(heights, indices, gapPx, estimatedPx)

                // Focus on Primary B (index 2) while Primary A (index 1) is also active, and vice versa.
                for (focusIndex in listOf(1, 2)) {
                    val scrollY = computePosterFlowScrollTargetY(
                        focusTop = rowTops.getValue(focusIndex),
                        focusHeight = heights.getValue(focusIndex).toFloat(),
                        viewportHeightPx = heightPx,
                        lineProgress = 0.5f
                    )
                    val rects = computePosterFlowVisibleRowRects(
                        rowTops = rowTops,
                        heights = heights,
                        visibleIndices = indices,
                        scrollY = scrollY,
                        estimatedPx = estimatedPx
                    )
                    assertStrictlySeparated(
                        rects = rects,
                        minGapPx = gapPx,
                        context = "$label fontScale=$fontScale focus=$focusIndex"
                    )
                }
            }
        }
    }

    @Test
    fun tallSingleLineStartsNearUpperMarginAndScrollsBottomIntoView() {
        for (viewportHeightPx in listOf(1080f, 2400f)) {
            val focusTop = 320f
            val focusHeight = viewportHeightPx * 1.45f // Exceeds viewport height

            val startScrollY = computePosterFlowScrollTargetY(
                focusTop = focusTop,
                focusHeight = focusHeight,
                viewportHeightPx = viewportHeightPx,
                lineProgress = 0f
            )
            val startScreenTop = focusTop - startScrollY
            assertEquals(
                "Tall line at progress=0 should start near topMargin (14% of viewport)",
                viewportHeightPx * 0.14f,
                startScreenTop,
                0.5f
            )
            assertTrue(
                "Tall line at progress=0 must not start mid-screen or off-top",
                startScreenTop in (viewportHeightPx * 0.10f)..(viewportHeightPx * 0.20f)
            )

            val midScrollY = computePosterFlowScrollTargetY(
                focusTop = focusTop,
                focusHeight = focusHeight,
                viewportHeightPx = viewportHeightPx,
                lineProgress = 0.5f
            )
            assertTrue(
                "Tall line scroll must increase monotonically with progress",
                midScrollY > startScrollY
            )

            val endScrollY = computePosterFlowScrollTargetY(
                focusTop = focusTop,
                focusHeight = focusHeight,
                viewportHeightPx = viewportHeightPx,
                lineProgress = 1f
            )
            assertTrue(
                "Tall line scroll at progress=1 must exceed progress=0.5",
                endScrollY > midScrollY
            )
            val endScreenBottom = (focusTop + focusHeight) - endScrollY
            assertEquals(
                "Tall line at progress=1 should place bottom at viewportHeight - 18% margin",
                viewportHeightPx * 0.82f,
                endScreenBottom,
                0.5f
            )
            assertTrue(
                "Tall line bottom at progress=1 must be cleanly visible inside viewport",
                endScreenBottom <= viewportHeightPx * 0.85f && endScreenBottom >= viewportHeightPx * 0.75f
            )
        }
    }

    @Test
    fun lineProgressFollowsWordTimingWithStaticGapsAndLineFallback() {
        val wordTimed = LyricLine(
            timeMs = 1000L,
            text = "甲中乙",
            endMs = 9000L,
            parts = listOf(
                TimedTextPart(0, 1, "甲", startMs = 1000L, endMs = 4000L),
                TimedTextPart(1, 2, "中", startMs = null, endMs = null),
                TimedTextPart(2, 3, "乙", startMs = 5000L, endMs = 9000L)
            )
        )
        assertEquals(0f, computePosterFlowLineProgress(wordTimed, null, 900L), 0.001f)
        assertEquals(1f / 6f, computePosterFlowLineProgress(wordTimed, null, 2500L), 0.001f)
        assertEquals(0.5f, computePosterFlowLineProgress(wordTimed, null, 4500L), 0.001f)
        assertEquals(5f / 6f, computePosterFlowLineProgress(wordTimed, null, 7000L), 0.001f)
        assertEquals(1f, computePosterFlowLineProgress(wordTimed, null, 9000L), 0.001f)

        val lineTimed = LyricLine(timeMs = 2000L, text = "Plain timed", endMs = 6000L)
        assertEquals(0f, computePosterFlowLineProgress(lineTimed, null, 1900L), 0.001f)
        assertEquals(0.5f, computePosterFlowLineProgress(lineTimed, null, 4000L), 0.001f)
        assertEquals(1f, computePosterFlowLineProgress(lineTimed, null, 6500L), 0.001f)

        val untimed = LyricLine(timeMs = 0L, text = "Untimed", endMs = 0L, hasTiming = false)
        assertEquals(0f, computePosterFlowLineProgress(untimed, null, 5000L), 0.001f)
    }

    private fun rowScreenSpanPx(tag: String): Pair<Float, Float> {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        val top = node.positionInRoot.y
        val bottom = top + node.size.height.toFloat()
        return top to bottom
    }

    @Test
    fun dualOverlappingPrimariesRenderWithoutOverlappingBoundsAndWindowSlidePreservesKeys() {
        val lines = listOf(
            LyricLine(
                timeMs = 500L,
                text = "Opening context line before duet",
                endMs = 2500L,
                id = "p0",
                groupId = "g0",
                role = VocalRole.PRIMARY
            ),
            LyricLine(
                timeMs = 3000L,
                text = "Primary one with a much longer lyric phrase that wraps across several visual lines in portrait and landscape",
                endMs = 8000L,
                id = "p1",
                groupId = "g1",
                role = VocalRole.PRIMARY,
                translationTrack = SelectedCompanionTrack(text = "First overlapping translation with extra detail")
            ),
            LyricLine(
                timeMs = 3400L,
                text = "Primary two overlapping",
                endMs = 7500L,
                id = "p2",
                groupId = "g2",
                role = VocalRole.PRIMARY,
                translationTrack = SelectedCompanionTrack(text = "Second overlapping translation")
            ),
            LyricLine(
                timeMs = 8500L,
                text = "Short line after dual primaries",
                endMs = 11000L,
                id = "p3",
                groupId = "g3",
                role = VocalRole.PRIMARY
            )
        ) + (4..15).map { idx ->
            LyricLine(
                timeMs = 12000L + (idx - 4) * 2000L,
                text = "Sliding window line number $idx",
                endMs = 13800L + (idx - 4) * 2000L,
                id = "p$idx",
                groupId = "g$idx",
                role = VocalRole.PRIMARY
            )
        }

        val pos = mutableLongStateOf(4500L)
        val time = mutableStateOf(4.5f)
        val widthDp = mutableStateOf(360.dp)
        val heightDp = mutableStateOf(800.dp)

        compose.setContent {
            val state = rememberPosterLyricState(
                lyrics = lines,
                fallbackIndex = 1,
                position = pos,
                ambientSeconds = time,
                lineEndHoldMs = 0
            )
            val config = PosterLyricConfig(
                showTranslation = true,
                showPronunciation = true,
                fontFamily = null,
                translationFontFamily = null,
                fontWeight = FontWeight.Bold,
                fontScale = 1.2f,
                wordLiftEnabled = true,
                lineEndHoldMs = 0
            )
            Box(Modifier.size(widthDp.value, heightDp.value)) {
                FlowLyricScene(
                    state = state,
                    config = config,
                    fallbackTitle = "Test"
                )
            }
        }

        for ((vpWidth, vpHeight) in listOf(360.dp to 800.dp, 800.dp to 360.dp)) {
            widthDp.value = vpWidth
            heightDp.value = vpHeight
            pos.longValue = 4500L
            compose.waitForIdle()

            val (top0, bottom0) = rowScreenSpanPx("poster-flow-row-0")
            val (top1, bottom1) = rowScreenSpanPx("poster-flow-row-1")
            val (top2, bottom2) = rowScreenSpanPx("poster-flow-row-2")
            val (top3, _) = rowScreenSpanPx("poster-flow-row-3")

            assertTrue("${vpWidth}x${vpHeight}: row 0 bottom ($bottom0) < row 1 top ($top1)", bottom0 < top1)
            assertTrue("${vpWidth}x${vpHeight}: row 1 bottom ($bottom1) < row 2 top ($top2)", bottom1 < top2)
            assertTrue("${vpWidth}x${vpHeight}: row 2 bottom ($bottom2) < row 3 top ($top3)", bottom2 < top3)

            // Also verify clipped Compose semantics bounds for the two simultaneously illuminated primaries.
            val b1 = compose.onNodeWithTag("poster-flow-row-1").getBoundsInRoot()
            val b2 = compose.onNodeWithTag("poster-flow-row-2").getBoundsInRoot()
            assertTrue("${vpWidth}x${vpHeight}: semantics bounds row 1 bottom (${b1.bottom}) < row 2 top (${b2.top})", b1.bottom < b2.top)
        }

        // Slide the visible window forward past line 12 and back to verify key(index) stability.
        for (targetPos in listOf(13000L, 21000L, 33000L, 4500L)) {
            pos.longValue = targetPos
            time.value = targetPos / 1000f
            compose.waitForIdle()
        }
        val (_, bottom1After) = rowScreenSpanPx("poster-flow-row-1")
        val (top2After, _) = rowScreenSpanPx("poster-flow-row-2")
        assertTrue("After window slide back, row 1 bottom ($bottom1After) < row 2 top ($top2After)", bottom1After < top2After)
    }

    @Test
    fun tallSingleLineInComposeMeasuresUnboundedHeightAndScrollsBottomIntoView() {
        val longText = List(18) { "Wrapped tall lyric segment $it" }.joinToString(" ")
        val longTranslation = List(12) { "Long accompanying translation sentence $it" }.joinToString(" ")
        val lines = listOf(
            LyricLine(
                timeMs = 1000L,
                text = longText,
                endMs = 11000L,
                id = "tall",
                groupId = "g0",
                role = VocalRole.PRIMARY,
                translationTrack = SelectedCompanionTrack(text = longTranslation),
                pronunciationTrack = SelectedCompanionTrack(text = longText)
            ),
            LyricLine(
                timeMs = 12000L,
                text = "Next short line",
                endMs = 15000L,
                id = "next",
                groupId = "g1",
                role = VocalRole.PRIMARY
            )
        )

        val viewportHeight = 280.dp
        val pos = mutableLongStateOf(1000L)
        val time = mutableStateOf(1.0f)

        compose.setContent {
            val state = rememberPosterLyricState(
                lyrics = lines,
                fallbackIndex = 0,
                position = pos,
                ambientSeconds = time,
                lineEndHoldMs = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS
            )
            val config = PosterLyricConfig(
                showTranslation = true,
                showPronunciation = true,
                fontFamily = null,
                translationFontFamily = null,
                fontWeight = FontWeight.Bold,
                fontScale = 1.3f,
                wordLiftEnabled = false
            )
            Box(Modifier.size(320.dp, viewportHeight)) {
                FlowLyricScene(
                    state = state,
                    config = config,
                    fallbackTitle = "Tall"
                )
            }
        }

        compose.waitForIdle()
        val viewportHeightPx = with(compose.density) { viewportHeight.toPx() }
        val (startTopPx, startBottomPx) = rowScreenSpanPx("poster-flow-row-0")
        val measuredHeightPx = startBottomPx - startTopPx
        assertTrue(
            "Tall row height (${measuredHeightPx}px) must exceed viewport height (${viewportHeightPx}px) without clipping",
            measuredHeightPx > viewportHeightPx
        )
        assertTrue(
            "At start (progress=0), tall row top (${startTopPx}px) should be near topMargin (<= ${viewportHeightPx * 0.25f}px, >= 0)",
            startTopPx >= 0f && startTopPx <= viewportHeightPx * 0.25f
        )

        pos.longValue = 11000L
        time.value = 11.0f
        compose.waitForIdle()
        val (_, endBottomPx) = rowScreenSpanPx("poster-flow-row-0")
        val (nextTopPx, _) = rowScreenSpanPx("poster-flow-row-1")
        assertTrue(
            "At end (progress=1), tall row bottom (${endBottomPx}px) must scroll into view (<= ${viewportHeightPx * 0.90f}px)",
            endBottomPx <= viewportHeightPx * 0.90f
        )
        assertTrue(
            "Tall row bottom (${endBottomPx}px) must never overlap next row top (${nextTopPx}px)",
            endBottomPx < nextTopPx
        )
    }

    @Test
    fun flowTextSizesMatchPhase5LandscapeAndPortraitSpec() {
        // Landscape (H=400, W=880): F=1 -> primary 38.4, neighbour 18.0, bg 18.0; F=1.5 -> bg 27.0; F=2.0 -> bg 36.0
        val land1 = resolvePosterFlowTextSizes(viewportHeightDp = 400f, fontScale = 1.0f, viewportWidthDp = 880f)
        assertEquals(38.4f, land1.basePrimarySp, 0.01f)
        assertEquals(18.0f, land1.baseNeighbourSp, 0.01f)
        assertEquals(18.0f, land1.backgroundTextSizeSp, 0.01f)

        val land15 = resolvePosterFlowTextSizes(viewportHeightDp = 400f, fontScale = 1.5f, viewportWidthDp = 880f)
        assertEquals(38.4f, land15.basePrimarySp, 0.01f)
        assertEquals(18.0f, land15.baseNeighbourSp, 0.01f)
        assertEquals(27.0f, land15.backgroundTextSizeSp, 0.01f)

        val land2 = resolvePosterFlowTextSizes(viewportHeightDp = 400f, fontScale = 2.0f, viewportWidthDp = 880f)
        assertEquals(36.0f, land2.backgroundTextSizeSp, 0.01f)

        // Portrait (H=880, W=412): primary capped at 45.32 (W * 0.11), neighbour & bg capped at 22.66 (primary * 0.50)
        val port1 = resolvePosterFlowTextSizes(viewportHeightDp = 880f, fontScale = 1.0f, viewportWidthDp = 412f)
        assertEquals(45.32f, port1.basePrimarySp, 0.01f)
        assertEquals(22.66f, port1.baseNeighbourSp, 0.01f)
        assertEquals(22.66f, port1.backgroundTextSizeSp, 0.01f)

        val port15 = resolvePosterFlowTextSizes(viewportHeightDp = 880f, fontScale = 1.5f, viewportWidthDp = 412f)
        assertEquals(45.32f, port15.basePrimarySp, 0.01f)
        assertEquals(22.66f, port15.baseNeighbourSp, 0.01f)
        assertEquals(33.99f, port15.backgroundTextSizeSp, 0.01f)
    }
}
