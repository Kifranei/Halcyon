package com.ella.music.ui.poster.lyric.core

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.ella.music.ui.player.LyricWordFocusScrollSpec

internal fun computePosterEdgeMargin(canvasWidth: Float): Float =
    maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f)

/**
 * Computes the horizontal camera draw-start X offset within `[0, viewportWidth]` for a
 * single-line lyric of width [totalWidth].
 *
 * - When `totalWidth <= viewportWidth`: returns the static aligned offset
 *   `(viewportWidth - totalWidth) * anchorAlignment` (0.5f = centered, 0f = left-anchored).
 * - When `totalWidth > viewportWidth`: holds at 0f while `focusX <= viewportWidth * holdFraction`,
 *   smoothly tracks `focusX` pinned at `viewportWidth * holdFraction`, and clamps at
 *   `viewportWidth - totalWidth` once the line's trailing edge enters view.
 */
internal fun posterHorizontalCameraOffset(
    totalWidth: Float,
    viewportWidth: Float,
    focusX: Float,
    anchorAlignment: Float = 0.5f,
    holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
): Float {
    if (!(viewportWidth > 0f) || !(totalWidth > 0f)) return 0f
    val overflow = totalWidth - viewportWidth
    if (overflow <= 0f) {
        return (viewportWidth - totalWidth) * anchorAlignment.coerceIn(0f, 1f)
    }
    val holdPx = viewportWidth * holdFraction.coerceIn(0f, 0.9f)
    val scrollX = (focusX - holdPx).coerceIn(0f, overflow)
    return -scrollX
}

internal fun posterHorizontalCameraOffset(
    line: PosterWordLine,
    positionMs: Long,
    viewportWidth: Float,
    anchorAlignment: Float = 0.5f,
    holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
): Float {
    val clampedHold = holdFraction.coerceIn(0f, 0.9f)
    val focusX = line.readingTimeline.focusXAt(
        positionMs = positionMs,
        viewportWidth = viewportWidth,
        holdFraction = clampedHold
    )
    return posterHorizontalCameraOffset(
        totalWidth = line.totalWidthPx,
        viewportWidth = viewportWidth,
        focusX = focusX,
        anchorAlignment = anchorAlignment,
        holdFraction = clampedHold
    )
}

/**
 * Computes scale-compensated horizontal edge fades (~2.0 screen glyphs, capped at
 * `viewportWidthPx * 0.22f` and actual overflow on each side) so scaled-down rim or
 * overlapping lines fade gently instead of looking hard-cut.
 */
internal fun computeEdgeFadePx(
    viewportWidthPx: Float,
    overflowLeftPx: Float,
    overflowRightPx: Float,
    fontPx: Float,
    screenScale: Float = 1f
): Pair<Float, Float> {
    if (viewportWidthPx <= 0f || fontPx <= 0f) return 0f to 0f
    val safeScale = screenScale.coerceIn(0.25f, 1.5f)
    val maxFade = minOf(viewportWidthPx * 0.22f, (fontPx * 2.0f) / safeScale)
    val fadeLeft = if (overflowLeftPx > 1f) minOf(maxFade, overflowLeftPx) else 0f
    val fadeRight = if (overflowRightPx > 1f) minOf(maxFade, overflowRightPx) else 0f
    return fadeLeft to fadeRight
}

internal inline fun drawHorizontalViewportWithEdgeFade(
    canvas: Canvas,
    paint: Paint,
    viewportLeft: Float,
    viewportRight: Float,
    viewportTop: Float,
    viewportBottom: Float,
    fadeLeftPx: Float,
    fadeRightPx: Float,
    block: () -> Unit
) {
    val leftFade = fadeLeftPx.coerceAtLeast(0f)
    val rightFade = fadeRightPx.coerceAtLeast(0f)
    val span = (viewportRight - viewportLeft).coerceAtLeast(1f)
    if (leftFade <= 0.5f && rightFade <= 0.5f) {
        block()
        return
    }
    canvas.saveLayer(viewportLeft, viewportTop, viewportRight, viewportBottom, null)
    canvas.clipRect(viewportLeft, viewportTop, viewportRight, viewportBottom)
    block()
    val positions = floatArrayOf(
        0f,
        (leftFade / span).coerceAtMost(0.48f),
        (1f - rightFade / span).coerceAtLeast(0.52f),
        1f
    )
    val colors = intArrayOf(
        if (leftFade > 0.5f) AndroidColor.TRANSPARENT else AndroidColor.WHITE,
        AndroidColor.WHITE,
        AndroidColor.WHITE,
        if (rightFade > 0.5f) AndroidColor.TRANSPARENT else AndroidColor.WHITE
    )
    val savedShader = paint.shader
    val savedXfermode = paint.xfermode
    val savedStyle = paint.style
    val savedColor = paint.color
    paint.clearShadowLayer()
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.WHITE
    paint.shader = LinearGradient(
        viewportLeft,
        0f,
        viewportRight,
        0f,
        colors,
        positions,
        Shader.TileMode.CLAMP
    )
    paint.xfermode = POSTER_DST_IN_XFERMODE
    canvas.drawRect(viewportLeft, viewportTop, viewportRight, viewportBottom, paint)
    paint.xfermode = savedXfermode
    paint.shader = savedShader
    paint.style = savedStyle
    paint.color = savedColor
    canvas.restore()
}
