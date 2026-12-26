package com.ella.music.ui.poster.lyric.core

import android.graphics.Paint
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.ella.music.data.SettingsManager
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unified user-facing configuration passed into all poster lyric scenes and overlays.
 */
@Immutable
internal data class PosterLyricConfig(
    val showTranslation: Boolean = false,
    val showPronunciation: Boolean = false,
    val showRuby: Boolean = true,
    val pronunciationAligned: Boolean = false,
    val pronunciationBelow: Boolean = false,
    val fauxWordTimingEnabled: Boolean = false,
    val wordLiftEnabled: Boolean = true,
    val lineEndHoldMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS,
    val fontFamily: FontFamily? = null,
    val translationFontFamily: FontFamily? = fontFamily,
    val fontWeight: FontWeight = FontWeight.ExtraBold,
    val fontScale: Float = 1f
)

/**
 * Fractional stage padding used by poster lyric scenes to keep text clear of chrome and edges.
 */
internal data class PosterStageInsets(
    val topFraction: Float,
    val bottomFraction: Float,
    val horizontalFraction: Float
)

/**
 * Text stroke outline resolution strategy for desktop overlay poster scenes.
 */
internal sealed interface PosterOutlineMode {
    data object None : PosterOutlineMode
    data object Auto : PosterOutlineMode
    data class Custom(val color: Color) : PosterOutlineMode

    fun resolveFor(textColor: Color): Color? = when (this) {
        None -> null
        Auto -> (if (textColor.luminance() > 0.18f) Color.Black else Color.White).copy(alpha = 0.9f)
        is Custom -> color.copy(alpha = 1f)
    }
}

/**
 * Surface presentation mode distinguishing full-screen theater scenes from desktop overlays.
 */
internal sealed interface PosterSurfaceMode {
    data object FullScreen : PosterSurfaceMode

    data class DesktopOverlay(
        val showBackdrop: Boolean,
        val outlineColor: Color? = null,
        val outlineWidthPx: Float = 0f,
        val contentAlpha: Float = 1f,
        val outlineMode: PosterOutlineMode = if (outlineColor != null) {
            PosterOutlineMode.Custom(outlineColor)
        } else {
            PosterOutlineMode.None
        }
    ) : PosterSurfaceMode {
        fun resolveOutlineColor(textColor: Color): Color? = outlineMode.resolveFor(textColor)
    }
}

/**
 * Lightweight diagnostic counters for verifying cache hits and avoiding redundant per-frame work.
 */
internal object PosterCoreCounters {
    var wordLineBuildCalls: Int = 0
    var layoutCalls: Int = 0
    var colorFieldShotBuildCalls: Int = 0
    var fitTextCalls: Int = 0
    var backdropMeasureCalls: Int = 0

    fun reset() {
        wordLineBuildCalls = 0
        layoutCalls = 0
        colorFieldShotBuildCalls = 0
        fitTextCalls = 0
        backdropMeasureCalls = 0
    }
}

internal enum class PosterWordGrouping {
    /** Streaming single-line mode (Clock / Orbit): keeps original spacing and real spaces. */
    FLOW,

    /** Collage / cut mode (ColorField / Glow / Sonnet / Desktop overlay): visual word blocks. */
    COLLAGE
}

internal const val POSTER_DIMMED_OPACITY_MULTIPLIER = 0.38f

internal fun posterEffectiveOpacity(baseOpacity: Float, illumination: Float): Float {
    val clamped = illumination.coerceIn(0f, 1f)
    return baseOpacity * (POSTER_DIMMED_OPACITY_MULTIPLIER + (1f - POSTER_DIMMED_OPACITY_MULTIPLIER) * clamped)
}

internal fun posterEffectiveGlow(baseGlow: Float, illumination: Float): Float =
    baseGlow * illumination.coerceIn(0f, 1f)

internal fun smoothStep(value: Float): Float {
    val v = value.coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}

internal fun posterGearPath(center: Offset, radius: Float, teeth: Int): Path = Path().apply {
    val totalSteps = (teeth.coerceAtLeast(1)) * 4
    repeat(totalSteps) { step ->
        val angle = step * PI.toFloat() * 2f / totalSteps
        val r = radius * if (step % 4 < 2) 1f else 0.94f
        val x = center.x + cos(angle) * r
        val y = center.y + sin(angle) * r
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

internal fun posterHalftonePoint(row: Int, column: Int): Float {
    var mixed = row * 73856093 xor column * 19349663
    mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
    return ((mixed xor (mixed ushr 16)) and 0xffff).toFloat() / 65535f
}

internal data class SonnetBackdropCache(
    val initial: String?,
    val initialWidthPx: Float,
    val slug: String
)

internal fun prepareSonnetBackdropCache(
    text: String,
    seed: Int,
    paint: Paint,
    initialTextSizePx: Float
): SonnetBackdropCache {
    PosterCoreCounters.backdropMeasureCalls++
    val initial = text.firstOrNull { !it.isWhitespace() }?.uppercase()
    val initialWidthPx = if (initial != null && initialTextSizePx > 0f) {
        val measurePaint = Paint(paint).apply { textSize = initialTextSizePx }
        measurePaint.measureText(initial)
    } else {
        0f
    }
    val slug = "NO.%02d".format(Math.floorMod(seed, 42) + 1)
    return SonnetBackdropCache(
        initial = initial,
        initialWidthPx = initialWidthPx,
        slug = slug
    )
}
