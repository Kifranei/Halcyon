package com.ella.music.ui.poster.lyric.scenes

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.POSTER_DIMMED_OPACITY_MULTIPLIER
import com.ella.music.ui.poster.lyric.core.PosterCoreCounters
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.posterCollagePages
import com.ella.music.ui.poster.lyric.core.prepareSonnetBackdropCache
import com.ella.music.ui.poster.lyric.hud.ClockCompanionHudLayout
import com.ella.music.ui.poster.lyric.hud.ClockTranslationFitCache
import com.ella.music.ui.poster.lyric.hud.drawClockScreenCompanionHud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollageAndFlowScenesTest {

    @Before
    fun setUp() {
        PosterCoreCounters.reset()
    }

    private fun testPaint(sizePx: Float = 64f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }

    @Test
    fun flowTallTiedStartLineProgressesSmoothly() {
        val wordCount = 54
        val startMs = 15_000L
        val wordEndMs = 33_000L
        val lineEndMs = 35_000L
        val parts = (0 until wordCount).map { idx ->
            val token = if (idx == wordCount - 1) "word" else "word "
            TimedTextPart(
                from = idx * 5,
                until = idx * 5 + token.length,
                text = token,
                startMs = startMs,
                endMs = wordEndMs
            )
        }
        val line = LyricLine(
            timeMs = startMs,
            endMs = lineEndMs,
            text = parts.joinToString("") { it.text },
            parts = parts
        )

        val pAtStart = computePosterFlowLineProgress(line, nextLine = null, positionMs = 15_000L)
        val pAtQuarter = computePosterFlowLineProgress(line, nextLine = null, positionMs = 19_500L)
        val pAtMid = computePosterFlowLineProgress(line, nextLine = null, positionMs = 24_000L)
        val pAtThreeQuarter = computePosterFlowLineProgress(line, nextLine = null, positionMs = 28_500L)
        val pAtEnd = computePosterFlowLineProgress(line, nextLine = null, positionMs = 33_000L)

        assertEquals(0f, pAtStart, 1e-3f)
        assertEquals(0.25f, pAtQuarter, 0.02f)
        assertEquals(0.50f, pAtMid, 0.02f)
        assertEquals(0.75f, pAtThreeQuarter, 0.02f)
        assertEquals(1.00f, pAtEnd, 1e-3f)
        assertTrue("Progress must never stick near 1/54", pAtMid > 0.45f)
    }

    @Test
    fun flowLineEndHoldDimmingKeepsScaleAndZeroBlur() {
        val dimmedFocus = computePosterFlowRowVisualState(
            index = 3,
            safeFocusIndex = 3,
            isIlluminated = false,
            isFocusIlluminated = false,
            focusIllumination = 0f,
            blurAvailable = true
        )
        assertEquals(POSTER_DIMMED_OPACITY_MULTIPLIER, dimmedFocus.alpha, 1e-4f)
        assertEquals(1f, dimmedFocus.scale, 1e-4f)
        assertEquals(0f, dimmedFocus.blurPx, 1e-4f)

        val litFocus = computePosterFlowRowVisualState(
            index = 3,
            safeFocusIndex = 3,
            isIlluminated = true,
            isFocusIlluminated = true,
            focusIllumination = 1f,
            blurAvailable = true
        )
        assertEquals(1f, litFocus.alpha, 1e-4f)
        assertEquals(1f, litFocus.scale, 1e-4f)
        assertEquals(0f, litFocus.blurPx, 1e-4f)

        val neighbour = computePosterFlowRowVisualState(
            index = 5,
            safeFocusIndex = 3,
            isIlluminated = false,
            isFocusIlluminated = false,
            focusIllumination = 0f,
            blurAvailable = true
        )
        assertTrue(neighbour.scale < 1f)
        assertTrue(neighbour.blurPx > 0f)
        assertTrue(neighbour.alpha < dimmedFocus.alpha)
    }

    @Test
    fun desktopOverlayOutlineVisibleOnWhiteBackground() {
        val paint = testPaint(56f)
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 4_000L,
            text = "Bright",
            parts = listOf(TimedTextPart(0, 6, "Bright", startMs = 1_000L, endMs = 4_000L))
        )
        val wordLine = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.COLLAGE)

        fun renderAndCountDarkPixels(outlineColor: Color?, outlineWidthPx: Float): Int {
            val bitmap = Bitmap.createBitmap(320, 140, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(bitmap)
            canvas.drawColor(Color.White.toArgb())
            drawPosterWordBlock(
                canvas = canvas,
                paint = paint,
                block = wordLine.blocks.first(),
                x = 40f,
                baselineY = 95f,
                positionMs = 2_500L,
                color = Color.White,
                unlit = 0.45f,
                strokeOutlineColor = outlineColor,
                strokeOutlineWidthPx = outlineWidthPx
            )
            var darkCount = 0
            for (px in 0 until bitmap.width) {
                for (py in 0 until bitmap.height) {
                    val argb = bitmap.getPixel(px, py)
                    val r = (argb ushr 16) and 0xFF
                    val g = (argb ushr 8) and 0xFF
                    val b = argb and 0xFF
                    if (r < 80 && g < 80 && b < 80) darkCount++
                }
            }
            bitmap.recycle()
            return darkCount
        }

        val noOutlineDark = renderAndCountDarkPixels(outlineColor = null, outlineWidthPx = 0f)
        val withOutlineDark = renderAndCountDarkPixels(outlineColor = Color.Black, outlineWidthPx = 3f)

        assertEquals(0, noOutlineDark)
        assertTrue("Expected black outline pixels on white background, got $withOutlineDark", withOutlineDark > 40)

        // Also verify full DesktopOverlay foreground scenes render dark outline pixels on white
        val pages = posterCollagePages(
            blocks = wordLine.blocks,
            width = 480f,
            height = 240f,
            seed = 42,
            sonnet = true,
            lineStartMs = 1_000L,
            lineEndMs = 4_000L
        )
        val overlayBitmap = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888)
        val overlayAndroidCanvas = AndroidCanvas(overlayBitmap)
        overlayAndroidCanvas.drawColor(Color.White.toArgb())
        val drawScope = CanvasDrawScope()
        drawScope.draw(
            density = Density(1f, 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = ComposeCanvas(overlayAndroidCanvas),
            size = Size(480f, 240f)
        ) {
            drawSonnetForeground(
                active = wordLine,
                pages = pages,
                positionMs = 2_500L,
                ambientSeconds = 1.5f,
                seed = 42,
                particles = emptyList(),
                paint = paint,
                sonnetCache = null,
                surfaceMode = PosterSurfaceMode.DesktopOverlay(
                    showBackdrop = false,
                    outlineColor = Color.Black,
                    outlineWidthPx = 3f
                ),
                illumination = 1f
            )
        }
        var overlayDarkCount = 0
        for (px in 0 until overlayBitmap.width step 2) {
            for (py in 0 until overlayBitmap.height step 2) {
                val argb = overlayBitmap.getPixel(px, py)
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                if (r < 80 && g < 80 && b < 80) overlayDarkCount++
            }
        }
        overlayBitmap.recycle()
        assertTrue("Expected Sonnet DesktopOverlay outline pixels on white, got $overlayDarkCount", overlayDarkCount > 20)
    }

    @Test
    fun sonnetAndClockZeroMeasureOnRepeatedDraws() {
        val paint = testPaint(64f)
        val auxPaint = testPaint(26f)
        val sepText = "ed i tor i al print com po si tion line"
        val sonnetLine = LyricLine(
            timeMs = 1_000L,
            endMs = 6_000L,
            text = "Editorial print composition line",
            parts = listOf(
                TimedTextPart(0, 32, "Editorial print composition line", startMs = 1_000L, endMs = 6_000L)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = sepText,
                parts = listOf(
                    TimedTextPart(0, 14, sepText.substring(0, 14), startMs = 1_000L, endMs = 3_500L),
                    TimedTextPart(14, sepText.length, sepText.substring(14), startMs = 3_500L, endMs = 6_000L)
                )
            ),
            translationTrack = SelectedCompanionTrack(
                text = "Translation subtitle that stays steady and pans cleanly across the viewport"
            )
        )
        val sonnetWordLine = buildPosterWordLine(
            line = sonnetLine,
            paint = paint,
            grouping = PosterWordGrouping.COLLAGE
        )
        val pages = posterCollagePages(
            blocks = sonnetWordLine.blocks,
            width = 810f,
            height = 360f,
            seed = sonnetLine.text.hashCode(),
            sonnet = true,
            lineStartMs = 1_000L,
            lineEndMs = 6_000L
        )
        val particles = Random(615).let { r -> List(100) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }
        val sonnetCache = prepareSonnetBackdropCache(
            text = sonnetLine.text,
            seed = sonnetLine.text.hashCode(),
            paint = paint,
            initialTextSizePx = 1200f * 0.62f
        )
        assertEquals(1, PosterCoreCounters.backdropMeasureCalls)

        val bitmap = Bitmap.createBitmap(1000, 1200, Bitmap.Config.ARGB_8888)
        val composeCanvas = ComposeCanvas(AndroidCanvas(bitmap))
        val drawScope = CanvasDrawScope()

        // Draw Sonnet foreground 10 times with advancing clock/position
        repeat(10) { frame ->
            drawScope.draw(
                density = Density(1f, 1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = composeCanvas,
                size = Size(1000f, 1200f)
            ) {
                drawSonnetForeground(
                    active = sonnetWordLine,
                    pages = pages,
                    positionMs = 1_500L + frame * 300L,
                    ambientSeconds = frame * 0.25f,
                    seed = sonnetLine.text.hashCode(),
                    particles = particles,
                    paint = paint,
                    sonnetCache = sonnetCache,
                    surfaceMode = PosterSurfaceMode.FullScreen,
                    illumination = 1f
                )
            }
        }
        assertEquals(1, PosterCoreCounters.backdropMeasureCalls)

        // Draw Clock companion HUD 10 times across both steady frames and pan frames
        val clockWordLine = buildPosterWordLine(
            line = sonnetLine,
            paint = paint,
            config = VocalRenderConfig(showPronunciation = true),
            grouping = PosterWordGrouping.FLOW
        )
        assertTrue(
            "Expected cached readingTimeline on PosterSeparatePronunciation",
            clockWordLine.separatePronunciation?.readingTimeline != null
        )
        val translationCache = ClockTranslationFitCache()
        val fitCallsBefore = PosterCoreCounters.fitTextCalls
        repeat(10) { frame ->
            val pannedAnchorX = (540f - frame * 40f).coerceAtLeast(32f)
            val availableW = 1000f - 32f - pannedAnchorX
            drawScope.draw(
                density = Density(1f, 1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = composeCanvas,
                size = Size(1000f, 1200f)
            ) {
                drawClockScreenCompanionHud(
                    paint = paint,
                    auxPaint = auxPaint,
                    wordLine = clockWordLine,
                    translation = sonnetLine.translation,
                    layout = ClockCompanionHudLayout(
                        anchorX = pannedAnchorX,
                        availableWidth = availableW,
                        topY = 640f
                    ),
                    positionMs = 1_500L + frame * 300L,
                    fontPx = paint.textSize,
                    focusScale = 0.92f,
                    tint = Color(0xFFB9CDEB),
                    companionAlpha = 1f,
                    translationFitCache = translationCache
                )
            }
        }
        assertEquals(0, PosterCoreCounters.fitTextCalls - fitCallsBefore)
        bitmap.recycle()
    }

    @Test
    fun flowRowTopsCover30LinesStrictlyIncreasingAndUpdateOnHeightChanges() {
        val indices = (0 until 30).toList()
        val gapPx = 90f
        val estimatedPx = 174f

        val portraitHeights = indices.associateWith { idx ->
            when {
                idx % 3 == 0 -> 320
                idx % 2 == 0 -> 210
                else -> 130
            }
        }
        val portraitTops = computePosterFlowRowTops(
            heights = portraitHeights,
            indices = indices,
            gapPx = gapPx,
            estimatedPx = estimatedPx
        )
        assertEquals(30, portraitTops.size)
        for (idx in 13..29) {
            val prevTop = portraitTops.getValue(idx - 1)
            val currTop = portraitTops.getValue(idx)
            assertTrue("Expected positive top at index $idx, got $currTop", currTop > 0f)
            assertTrue("Expected strictly increasing top at index $idx ($prevTop -> $currTop)", currTop > prevTop)
            assertEquals(prevTop + portraitHeights.getValue(idx - 1) + gapPx, currTop, 0.01f)
        }

        // Simulate orientation change / rotation replacing measured heights
        val landscapeHeights = indices.associateWith { idx ->
            (portraitHeights.getValue(idx) * 0.6f).toInt()
        }
        val landscapeTops = computePosterFlowRowTops(
            heights = landscapeHeights,
            indices = indices,
            gapPx = gapPx,
            estimatedPx = estimatedPx
        )
        for (idx in 13..29) {
            val prevTop = landscapeTops.getValue(idx - 1)
            val currTop = landscapeTops.getValue(idx)
            assertTrue("Landscape top at $idx ($currTop) must be strictly less than portrait (${portraitTops.getValue(idx)})", currTop < portraitTops.getValue(idx))
            assertTrue("Landscape top at $idx must strictly increase ($prevTop -> $currTop)", currTop > prevTop)
            assertEquals(prevTop + landscapeHeights.getValue(idx - 1) + gapPx, currTop, 0.01f)
        }
    }
}
