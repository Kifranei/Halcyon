package com.ella.music.ui.poster

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.poster.lyric.core.drawLitTextRun
import com.ella.music.ui.poster.lyric.core.posterGlowEchoPose
import com.ella.music.ui.poster.lyric.core.posterTimingProgress
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PosterCinematicRenderingTest {
    @Test fun glowWordEchoesUseBothSidesOfTheBeamAndExpireInsteadOfAccumulating() {
        val poses = (0..80).map { posterGlowEchoPose(1000, 3500, it * 193) }
        assertTrue(poses.any { it.x < 0.5f } && poses.any { it.x > 0.5f })
        assertTrue(poses.all { it.alpha in 0f..0.13f && it.x in 0.1f..0.9f })
        assertEquals(0f, posterGlowEchoPose(1000, 999, 17).alpha, 0f)
        assertEquals(0f, posterGlowEchoPose(1000, 8000, 17).alpha, 0f)
        assertEquals(0f, posterGlowEchoPose(1000, 60000, 17).alpha, 0f)
        assertTrue(posterGlowEchoPose(1000, 6000, 17).y > posterGlowEchoPose(1000, 2500, 17).y)
    }

    @Test fun timedSweepHasAFeatheredFrontAndNeverLightsFutureGlyphs() {
        val bitmap = Bitmap.createBitmap(160, 140, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 100f }
        val text = "■"
        val timing = SegmentTiming.Timed(1000L, 2000L)
        val width = paint.measureText(text)
        drawLitTextRun(
            canvas = canvas,
            paint = paint,
            text = text,
            x = 20f,
            baselineY = 105f,
            widthPx = width,
            progress = posterTimingProgress(timing, 1500L),
            color = Color.White,
            unlit = 0f
        )
        val alphas = (20..(20 + width.toInt())).map { android.graphics.Color.alpha(bitmap.getPixel(it, 75)) }
        assertTrue("A sweep needs multiple intermediate alpha values", alphas.distinct().size > 10)
        assertTrue(alphas.any { it == 255 } && alphas.any { it == 0 })
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        drawLitTextRun(
            canvas = canvas,
            paint = paint,
            text = text,
            x = 20f,
            baselineY = 105f,
            widthPx = width,
            progress = posterTimingProgress(timing, 999L),
            color = Color.White,
            unlit = 0f
        )
        assertTrue((20..120).all { android.graphics.Color.alpha(bitmap.getPixel(it, 75)) == 0 })
    }
}
