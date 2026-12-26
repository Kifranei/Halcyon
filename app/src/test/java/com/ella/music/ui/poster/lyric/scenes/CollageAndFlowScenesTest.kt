package com.ella.music.ui.poster.lyric.scenes

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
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
import com.ella.music.ui.poster.lyric.core.PosterCollagePage
import com.ella.music.ui.poster.lyric.core.PosterOutlineMode
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PreparedColorFieldShot
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.posterCollagePages
import com.ella.music.ui.poster.lyric.core.posterTypeLayout
import com.ella.music.ui.poster.lyric.core.prepareSonnetBackdropCache
import com.ella.music.ui.poster.lyric.hud.ClockCompanionHudLayout
import com.ella.music.ui.poster.lyric.hud.ClockTranslationFitCache
import com.ella.music.ui.poster.lyric.hud.drawClockScreenCompanionHud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun testPaint(sizePx: Float = 64f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }

    private class CountingPaint(sizePx: Float) : Paint(ANTI_ALIAS_FLAG) {
        var measureTextCalls = 0

        init {
            textSize = sizePx
            textAlign = Align.LEFT
        }

        override fun measureText(text: String?): Float {
            measureTextCalls++
            return super.measureText(text)
        }

        override fun measureText(text: String?, start: Int, end: Int): Float {
            measureTextCalls++
            return super.measureText(text, start, end)
        }

        override fun measureText(text: CharArray?, index: Int, count: Int): Float {
            measureTextCalls++
            return super.measureText(text, index, count)
        }

        override fun measureText(text: CharSequence?, start: Int, end: Int): Float {
            measureTextCalls++
            return super.measureText(text, start, end)
        }
    }

    @Test
    fun flowLineEndHoldDimmingKeepsScaleAndZeroBlur() {
        val dimmedFocus = computePosterFlowRowVisualState(
            index = 3,
            safeFocusIndex = 3,
            isIlluminated = false,
            focusIllumination = 0f,
            blurAvailable = true
        )
        assertEquals(POSTER_DIMMED_OPACITY_MULTIPLIER, dimmedFocus.alpha, 1e-4f)
        assertEquals(1f, dimmedFocus.scale, 1e-4f)
        assertEquals(0f, dimmedFocus.blurDp, 1e-4f)

        val litFocus = computePosterFlowRowVisualState(
            index = 3,
            safeFocusIndex = 3,
            isIlluminated = true,
            focusIllumination = 1f,
            blurAvailable = true
        )
        assertEquals(1f, litFocus.alpha, 1e-4f)
        assertEquals(1f, litFocus.scale, 1e-4f)
        assertEquals(0f, litFocus.blurDp, 1e-4f)

        val neighbour = computePosterFlowRowVisualState(
            index = 5,
            safeFocusIndex = 3,
            isIlluminated = false,
            focusIllumination = 0f,
            blurAvailable = true
        )
        assertTrue(neighbour.scale < 1f)
        assertTrue(neighbour.blurDp > 0f)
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
                    outlineWidthPx = 3f,
                    outlineMode = PosterOutlineMode.Custom(Color.Black)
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
        val paint = CountingPaint(64f)
        val auxPaint = CountingPaint(26f)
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
            width = 1000f,
            height = 1200f * 0.65f,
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

        val bitmap = Bitmap.createBitmap(1000, 1200, Bitmap.Config.ARGB_8888)
        val composeCanvas = ComposeCanvas(AndroidCanvas(bitmap))
        val drawScope = CanvasDrawScope()

        // Draw Sonnet foreground 10 times with advancing clock/position: zero measureText calls
        paint.measureTextCalls = 0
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
        assertEquals(0, paint.measureTextCalls)

        // Draw Clock companion HUD 10 times at a steady safe-band width: translation cache hits after first draw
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
        val steadyLayout = ClockCompanionHudLayout(
            anchorX = 32f,
            availableWidth = 936f,
            topY = 640f,
            centerX = 500f
        )
        // Warm cache on frame 0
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
                layout = steadyLayout,
                positionMs = 1_500L,
                fontPx = paint.textSize,
                focusScale = 0.92f,
                tint = Color(0xFFB9CDEB),
                companionAlpha = 1f,
                translationFitCache = translationCache
            )
        }
        paint.measureTextCalls = 0
        auxPaint.measureTextCalls = 0
        repeat(10) { frame ->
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
                    layout = steadyLayout.copy(centerX = 500f - frame * 20f),
                    positionMs = 1_800L + frame * 300L,
                    fontPx = paint.textSize,
                    focusScale = 0.92f,
                    tint = Color(0xFFB9CDEB),
                    companionAlpha = 1f,
                    translationFitCache = translationCache
                )
            }
        }
        assertEquals(0, paint.measureTextCalls)
        assertEquals(0, auxPaint.measureTextCalls)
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
            assertTrue(portraitTops.getValue(idx) > portraitTops.getValue(idx - 1))
        }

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
            assertTrue(landscapeTops.getValue(idx) < portraitTops.getValue(idx))
            assertTrue(landscapeTops.getValue(idx) > landscapeTops.getValue(idx - 1))
        }
    }

    @Test
    fun colorFieldDarkInkPassReceivesLightAutoOutlineCustomOutlineAndLightShadow() {
        val paint = testPaint(80f)
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 4_000L,
            text = "Left Right",
            parts = listOf(
                TimedTextPart(0, 5, "Left ", startMs = 1_000L, endMs = 2_000L),
                TimedTextPart(5, 10, "Right", startMs = 2_000L, endMs = 4_000L)
            )
        )
        val wordLine = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.COLLAGE)
        val w = 600
        val h = 360
        // Seed = 3 puts the dark-ink region (pass == 1) on the right half: x >= 0.58 * w (348).
        val shots = listOf(
            PreparedColorFieldShot(
                blocks = wordLine.blocks,
                boxes = posterTypeLayout(wordLine.blocks, w.toFloat(), h * 0.65f, seed = 3, sonnet = false),
                seed = 3,
                displayStartMs = 1_000L,
                displayEndMs = 4_000L
            )
        )

        fun renderOverlay(outlineMode: PosterOutlineMode, outlineWidthPx: Float, withText: Boolean = true): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(bmp)
            canvas.drawColor(AndroidColor.BLACK)
            val mode = PosterSurfaceMode.DesktopOverlay(
                showBackdrop = true,
                outlineWidthPx = outlineWidthPx,
                outlineMode = outlineMode
            )
            CanvasDrawScope().draw(
                density = Density(1f, 1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = ComposeCanvas(canvas),
                size = Size(w.toFloat(), h.toFloat())
            ) {
                if (withText) {
                    drawColorFieldForeground(
                        shots = shots,
                        positionMs = 4_000L,
                        ambientSeconds = 0f,
                        paint = paint,
                        accent = Color(0xFF4285F4),
                        surfaceMode = mode,
                        illumination = 1f
                    )
                } else {
                    drawColorFieldBackdrop(
                        seed = 3,
                        accent = Color(0xFF4285F4),
                        ambientSeconds = 0f,
                        surfaceMode = mode
                    )
                }
            }
            return bmp
        }

        val autoBmp = renderOverlay(PosterOutlineMode.Auto, outlineWidthPx = 4f)
        val customRedBmp = renderOverlay(PosterOutlineMode.Custom(Color.Red), outlineWidthPx = 4f)
        val noneBmp = renderOverlay(PosterOutlineMode.None, outlineWidthPx = 0f)
        val bareBackdropBmp = renderOverlay(PosterOutlineMode.None, outlineWidthPx = 0f, withText = false)

        var brightAutoOutlinePixels = 0
        var redCustomOutlinePixels = 0
        var lightShadowLiftPixels = 0
        for (y in 20 until h - 20) {
            for (x in 356 until w - 20) {
                val pAuto = autoBmp.getPixel(x, y)
                if (AndroidColor.red(pAuto) > 150 && AndroidColor.green(pAuto) > 150 && AndroidColor.blue(pAuto) > 150) {
                    brightAutoOutlinePixels++
                }
                val pRed = customRedBmp.getPixel(x, y)
                if (AndroidColor.red(pRed) > 150 && AndroidColor.red(pRed) - AndroidColor.green(pRed) > 80) {
                    redCustomOutlinePixels++
                }
                val pNone = noneBmp.getPixel(x, y)
                val pBare = bareBackdropBmp.getPixel(x, y)
                val noneLuma = (AndroidColor.red(pNone) + AndroidColor.green(pNone) + AndroidColor.blue(pNone)) / 3
                val bareLuma = (AndroidColor.red(pBare) + AndroidColor.green(pBare) + AndroidColor.blue(pBare)) / 3
                if (noneLuma - bareLuma > 12) {
                    lightShadowLiftPixels++
                }
            }
        }
        autoBmp.recycle()
        customRedBmp.recycle()
        noneBmp.recycle()
        bareBackdropBmp.recycle()

        assertTrue("Expected bright white auto-outline on ColorField dark-ink pass, got $brightAutoOutlinePixels", brightAutoOutlinePixels > 30)
        assertTrue("Expected red custom outline on ColorField dark-ink pass, got $redCustomOutlinePixels", redCustomOutlinePixels > 30)
        assertTrue("Expected soft white shadow lift on ColorField dark-ink pass when outline=None, got $lightShadowLiftPixels", lightShadowLiftPixels > 30)
    }

    @Test
    fun glowFullScreenDrawsLargeHollowBackgroundWordsWithZeroMeasureTextAndOverlaySkipsThem() {
        val countingPaint = CountingPaint(64f)

        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 5_000L,
            text = "Shining Starlight Horizon Forever",
            parts = listOf(
                TimedTextPart(0, 7, "Shining", startMs = 1_000L, endMs = 2_000L),
                TimedTextPart(8, 17, "Starlight", startMs = 2_000L, endMs = 3_000L),
                TimedTextPart(18, 25, "Horizon", startMs = 3_000L, endMs = 4_000L),
                TimedTextPart(26, 33, "Forever", startMs = 4_000L, endMs = 5_000L)
            )
        )
        val wordLine = buildPosterWordLine(line, paint = countingPaint, grouping = PosterWordGrouping.COLLAGE)
        val emptyPages = listOf(PosterCollagePage(emptyList(), emptyList(), seed = 0, displayStartMs = 1_000L, displayEndMs = 5_000L))

        fun countLitPixels(mode: PosterSurfaceMode): Int {
            val bmp = Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(bmp)
            canvas.drawColor(AndroidColor.BLACK)
            CanvasDrawScope().draw(
                density = Density(1f, 1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = ComposeCanvas(canvas),
                size = Size(640f, 400f)
            ) {
                drawGlowForeground(
                    echoWindow = emptyList(),
                    active = wordLine,
                    pages = emptyPages,
                    positionMs = 2_500L,
                    ambientSeconds = 1.0f,
                    paint = countingPaint,
                    surfaceMode = mode,
                    illumination = 1f
                )
            }
            var lit = 0
            for (y in 0 until bmp.height step 2) {
                for (x in 0 until bmp.width step 2) {
                    val p = bmp.getPixel(x, y)
                    if (AndroidColor.red(p) > 4 || AndroidColor.green(p) > 4 || AndroidColor.blue(p) > 4) {
                        lit++
                    }
                }
            }
            bmp.recycle()
            return lit
        }

        countingPaint.measureTextCalls = 0
        val fullScreenBgPixels = countLitPixels(PosterSurfaceMode.FullScreen)
        assertTrue("Glow FullScreen must draw large hollow background words (lit=$fullScreenBgPixels)", fullScreenBgPixels > 80)
        assertEquals("Glow FullScreen background words must make zero measureText calls", 0, countingPaint.measureTextCalls)

        val overlayBgPixels = countLitPixels(PosterSurfaceMode.DesktopOverlay(showBackdrop = false))
        assertEquals("Glow DesktopOverlay must NOT draw full-screen background words", 0, overlayBgPixels)
        assertEquals(0, countingPaint.measureTextCalls)
    }
}
