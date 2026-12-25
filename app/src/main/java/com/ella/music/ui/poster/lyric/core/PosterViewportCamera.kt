package com.ella.music.ui.poster.lyric.core

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.ella.music.ui.player.LyricWordFocusScrollSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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
    val focusX = line.readingTimeline.focusXAt(
        positionMs = positionMs,
        viewportWidth = viewportWidth,
        holdFraction = holdFraction
    )
    return posterHorizontalCameraOffset(
        totalWidth = line.totalWidthPx,
        viewportWidth = viewportWidth,
        focusX = focusX,
        anchorAlignment = anchorAlignment,
        holdFraction = holdFraction
    )
}

internal data class PosterRotatedViewport(
    val screenLeft: Float,
    val screenRight: Float,
    val maxChordPx: Float,
    val fitScale: Float,
    val localViewportWidth: Float,
    val cameraOffsetX: Float,
    val fadeLeftPx: Float,
    val fadeRightPx: Float
)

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
    if (!(viewportWidthPx > 0f) || !(fontPx > 0f)) return 0f to 0f
    val safeScale = screenScale.coerceIn(0.25f, 1.5f)
    val maxFade = minOf(viewportWidthPx * 0.22f, (fontPx * 2.0f) / safeScale)
    val fadeLeft = if (overflowLeftPx > 1f) minOf(maxFade, overflowLeftPx) else 0f
    val fadeRight = if (overflowRightPx > 1f) minOf(maxFade, overflowRightPx) else 0f
    return fadeLeft to fadeRight
}

/**
 * Computes a 2D-rotated single-line viewport anchored at `(screenLeft, anchorScreenY)` and
 * oriented along [rotationDeg], constrained simultaneously by:
 * - left/right margins `[edgeMargin, canvasWidth - edgeMargin]`
 * - top/bottom margins `[topMargin, canvasHeight - bottomMargin]`
 * accounting for glyph vertical extent (`abs(bodyAscentPx) * effectiveScale` and
 * `bodyDescentPx * effectiveScale`).
 *
 * Guarantees that all four corners of the rotated visible viewport `[0, localViewportWidth]`
 * stay strictly within `[edgeMargin, canvasWidth - edgeMargin] × [topMargin, canvasHeight - bottomMargin]`.
 */
internal fun compute2DRotatedLineViewport(
    wordLine: PosterWordLine,
    anchorScreenX: Float,
    anchorScreenY: Float,
    rotationDeg: Float,
    baseScale: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    positionMs: Long,
    minFitScale: Float = 0.78f,
    edgeMargin: Float = maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f),
    topMargin: Float = maxOf(canvasHeight * 0.06f, 36f),
    bottomMargin: Float = maxOf(canvasHeight * 0.06f, 36f)
): PosterRotatedViewport {
    if (canvasWidth <= 0f || canvasHeight <= 0f) {
        return PosterRotatedViewport(0f, 0f, 0f, 1f, 1f, 0f, 0f, 0f)
    }

    val safeBaseScale = baseScale.coerceAtLeast(0.1f)
    val theta = rotationDeg * PI.toFloat() / 180f
    val cosT = cos(theta)
    val sinT = sin(theta)

    val baseUp = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * safeBaseScale
    val baseDown = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * safeBaseScale
    val leftOverhang = maxOf(-baseUp * sinT, baseDown * sinT, 0f)
    val rightOverhang = maxOf(baseUp * sinT, -baseDown * sinT, 0f)

    val screenRightBound = (canvasWidth - edgeMargin - rightOverhang).coerceAtLeast(edgeMargin + leftOverhang + 1f)
    val minViewportW = minOf(screenRightBound - edgeMargin, maxOf(fontPx * 4f, canvasWidth * 0.28f))
    val minScreenLeft = edgeMargin + leftOverhang
    val maxScreenLeft = (screenRightBound - minViewportW).coerceAtLeast(minScreenLeft)
    val screenLeft = anchorScreenX.coerceIn(minScreenLeft, maxScreenLeft)

    fun maxChordForScale(effectiveScale: Float): Float {
        val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * effectiveScale
        val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * effectiveScale
        var bound = Float.POSITIVE_INFINITY

        if (cosT > 1e-4f) {
            val maxVContribX = maxOf(upExtent * sinT, -downExtent * sinT)
            bound = minOf(bound, ((canvasWidth - edgeMargin - screenLeft - maxVContribX) / cosT).coerceAtLeast(0f))
        } else if (cosT < -1e-4f) {
            val minVContribX = minOf(upExtent * sinT, -downExtent * sinT)
            bound = minOf(bound, ((edgeMargin - screenLeft - minVContribX) / cosT).coerceAtLeast(0f))
        }

        if (sinT < -1e-4f) {
            val minVContribY = minOf(-upExtent * cosT, downExtent * cosT)
            bound = minOf(bound, ((topMargin - anchorScreenY - minVContribY) / sinT).coerceAtLeast(0f))
        } else if (sinT > 1e-4f) {
            val maxVContribY = maxOf(-upExtent * cosT, downExtent * cosT)
            bound = minOf(bound, ((canvasHeight - bottomMargin - anchorScreenY - maxVContribY) / sinT).coerceAtLeast(0f))
        }

        return if (bound.isFinite()) bound else (canvasWidth - edgeMargin - screenLeft).coerceAtLeast(0f)
    }

    val maxChordAtBase = maxChordForScale(safeBaseScale)
    val availableLocalAtBase = (maxChordAtBase / safeBaseScale).coerceAtLeast(0f)
    val fitScale = if (wordLine.totalWidthPx > 0f && availableLocalAtBase > 0f) {
        (availableLocalAtBase / wordLine.totalWidthPx).coerceIn(minFitScale.coerceIn(0.1f, 1f), 1f)
    } else {
        1f
    }
    val effectiveScale = safeBaseScale * fitScale
    val maxChordPx = maxChordForScale(effectiveScale)
    val localViewportWidth = if (maxChordPx <= 0f) 0f else (maxChordPx / effectiveScale)
    val screenRight = screenLeft + maxChordPx * cosT

    val cameraOffsetX = posterHorizontalCameraOffset(
        line = wordLine,
        positionMs = positionMs,
        viewportWidth = localViewportWidth,
        anchorAlignment = 0f
    )
    val overflowLeftPx = (-cameraOffsetX).coerceAtLeast(0f)
    val overflowRightPx = (wordLine.totalWidthPx - localViewportWidth + cameraOffsetX).coerceAtLeast(0f)
    val (fadeLeftPx, fadeRightPx) = computeEdgeFadePx(
        viewportWidthPx = localViewportWidth,
        overflowLeftPx = overflowLeftPx,
        overflowRightPx = overflowRightPx,
        fontPx = fontPx,
        screenScale = effectiveScale
    )

    return PosterRotatedViewport(
        screenLeft = screenLeft,
        screenRight = screenRight,
        maxChordPx = maxChordPx,
        fitScale = fitScale,
        localViewportWidth = localViewportWidth,
        cameraOffsetX = cameraOffsetX,
        fadeLeftPx = fadeLeftPx,
        fadeRightPx = fadeRightPx
    )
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
        (leftFade / span).coerceIn(0f, 0.48f),
        (1f - rightFade / span).coerceIn(0.52f, 1f),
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
