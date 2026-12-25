package com.ella.music.ui.poster.lyric.scenes

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterFittedText
import com.ella.music.ui.poster.lyric.core.PosterLyricConfig
import com.ella.music.ui.poster.lyric.core.PosterLyricState
import com.ella.music.ui.poster.lyric.core.PosterStageInsets
import com.ella.music.ui.poster.lyric.core.PosterTrackSlot
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PosterWordLine
import com.ella.music.ui.poster.lyric.core.PosterWordLineCache
import com.ella.music.ui.poster.lyric.core.buildPosterTrackWindow
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.computeEdgeFadePx
import com.ella.music.ui.poster.lyric.core.drawHorizontalViewportWithEdgeFade
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.fitPosterTextMeasured
import com.ella.music.ui.poster.lyric.core.posterEffectiveGlow
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.posterGearPath
import com.ella.music.ui.poster.lyric.core.smoothStep
import com.ella.music.ui.poster.lyric.hud.ClockTranslationFitCache
import com.ella.music.ui.poster.lyric.hud.PosterTopOverlapHud
import com.ella.music.ui.poster.lyric.hud.computeClockCompanionHudLayout
import com.ella.music.ui.poster.lyric.hud.drawClockScreenCompanionHud
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

internal data class ClockSlotRenderSpec(
    val screenLeft: Float,
    val screenY: Float,
    val rotationDeg: Float,
    val effectiveScale: Float,
    val localViewportWidth: Float,
    val cameraOffsetX: Float,
    val fadeLeftPx: Float,
    val fadeRightPx: Float,
    val alpha: Float,
    val glowPx: Float,
    val focusWeight: Float,
    val annotationAlpha: Float,
    val isRimPlainText: Boolean
)

private data class ClockWordLineKey(
    val lineIndex: Int,
    val line: LyricLine,
    val nextLine: LyricLine?
)

private val CLOCK_STAGE_INSETS = PosterStageInsets(
    topFraction = 0.055f,
    bottomFraction = 0.08f,
    horizontalFraction = 0.08f
)

private class ClockCameraHolder {
    var lastSlotIndex: Int = Int.MIN_VALUE
    var drawnSlotIndex: Int = Int.MIN_VALUE
    var lastInCameraReturn: Boolean = false
    var drawnInCameraReturn: Boolean = false
    var currentRawCameraX: Float = 0f
    var currentWorldCameraX: Float = 0f
}

private class ClockCompanionRetainedHolder {
    var currentFocusIndex: Int = Int.MIN_VALUE
    var currentWordLine: PosterWordLine? = null
    var currentTranslation: String? = null
    var outgoingWordLine: PosterWordLine? = null
    var outgoingTranslation: String? = null
}

/**
 * Computes the horizontal world camera pan (`<= 0f`) for the Clock scene so the sung frontier
 * on long focus lines tracks smoothly past the follow threshold using [PosterReadingTimeline].
 */
internal fun computeClockWorldCameraX(
    wordLine: PosterWordLine,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    positionMs: Long
): Float {
    if (canvasWidth <= 0f || canvasHeight <= 0f || wordLine.totalWidthPx <= 0f) return 0f
    val edgeMargin = maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f)
    val wheelBaseX = canvasWidth * 0.30f
    val radius = minOf(canvasHeight * 0.62f, canvasWidth * 0.42f)
    val needleTipBaseX = wheelBaseX + radius * 0.88f
    val focusZoneBaseLeft = needleTipBaseX + maxOf(radius * 0.04f, canvasWidth * 0.015f)
    val focusZoneRight = (canvasWidth - edgeMargin).coerceAtLeast(focusZoneBaseLeft + 1f)
    val availableFocusWidth = (focusZoneRight - focusZoneBaseLeft).coerceAtLeast(fontPx * 3f)
    val fitScale = (availableFocusWidth / wordLine.totalWidthPx.coerceAtLeast(1f)).coerceIn(0.82f, 1f)
    val scaledWidth = wordLine.totalWidthPx * fitScale
    if (scaledWidth <= availableFocusWidth) return 0f

    val followThresholdX = maxOf(
        canvasWidth * 0.62f,
        focusZoneBaseLeft + availableFocusWidth * 0.15f
    ).coerceAtMost(focusZoneRight - availableFocusWidth * 0.10f)
    val holdFraction = ((followThresholdX - focusZoneBaseLeft) / availableFocusWidth).coerceIn(0f, 0.85f)
    val focusX = wordLine.readingTimeline.focusXAt(
        positionMs = positionMs,
        viewportWidth = availableFocusWidth / fitScale,
        holdFraction = holdFraction
    )
    val frontierScreenX = focusZoneBaseLeft + focusX * fitScale
    val maxPan = -((focusZoneBaseLeft + scaledWidth) - (canvasWidth - edgeMargin)).coerceAtLeast(0f)
    return (followThresholdX - frontierScreenX).coerceIn(maxPan, 0f)
}

/**
 * Computes the maximum rotated chord length in px from `(screenLeft, screenY)` along `rotRad`
 * so the glyph vertical bounds `[-upExtent, downExtent]` stay within horizontal and vertical margins.
 */
private fun computeClockRotatedMaxChordPx(
    screenLeft: Float,
    screenY: Float,
    cosT: Float,
    sinT: Float,
    upExtent: Float,
    downExtent: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    edgeMargin: Float,
    topMargin: Float,
    bottomMargin: Float
): Float {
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
        bound = minOf(bound, ((topMargin - screenY - minVContribY) / sinT).coerceAtLeast(0f))
    } else if (sinT > 1e-4f) {
        val maxVContribY = maxOf(-upExtent * cosT, downExtent * cosT)
        bound = minOf(bound, ((canvasHeight - bottomMargin - screenY - maxVContribY) / sinT).coerceAtLeast(0f))
    }
    return if (bound.isFinite()) bound else (canvasWidth - edgeMargin - screenLeft).coerceAtLeast(0f)
}

/**
 * Computes continuous per-slot Clock render geometry driven solely by
 * `offset = slotIndex - animatedFocusPos` and `focusWeight = smoothStep(1 - |offset|)`.
 * All slots follow one continuous formula with zero frame-0 or overlap discontinuity.
 */
internal fun computeClockSlotRenderSpec(
    slotIndex: Int,
    wordLine: PosterWordLine,
    animatedFocusPos: Float,
    isOverlappingPrimary: Boolean = false,
    wheelX: Float,
    wheelY: Float,
    radius: Float,
    focusZoneLeft: Float,
    availableFocusWidth: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    positionMs: Long,
    illumination: Float,
    belowPushFactor: Float = 0f
): ClockSlotRenderSpec {
    val offset = slotIndex - animatedFocusPos
    val focusWeight = smoothStep((1f - abs(offset)).coerceIn(0f, 1f))
    val arc = radius * 0.96f
    val belowPushDeg = if (offset > 0f) 9f * belowPushFactor * minOf(offset, 1f) else 0f
    val angleDeg = (offset * 24f + belowPushDeg).coerceIn(-120f, 120f)
    val rimFade = smoothStep(((105f - abs(angleDeg)) / 25f).coerceIn(0f, 1f))
    val angle = angleDeg * PI.toFloat() / 180f
    val rimAtX = wheelX + cos(angle) * arc
    val rimAtY = wheelY + sin(angle) * arc
    val depth = (1f - abs(offset) / 6.5f).coerceIn(0.08f, 1f)
    val rimScale = 0.30f + depth * 0.30f

    val edgeMargin = maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f)
    val topMargin = maxOf(canvasHeight * 0.06f, 36f)
    val bottomMargin = maxOf(canvasHeight * 0.06f, 36f)

    val targetFocusFit = (availableFocusWidth / wordLine.totalWidthPx.coerceAtLeast(1f)).coerceIn(0.82f, 1f)
    val effectiveScale = rimScale + (targetFocusFit - rimScale) * focusWeight
    val rotDeg = angleDeg * 0.85f * (1f - focusWeight)
    val rotRad = rotDeg * PI.toFloat() / 180f
    val cosT = cos(rotRad)
    val sinT = sin(rotRad)

    val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * effectiveScale
    val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * effectiveScale
    val safeRimMinY = topMargin + upExtent
    val safeRimMaxY = (canvasHeight - bottomMargin - downExtent).coerceAtLeast(safeRimMinY)
    val safeRimY = rimAtY.coerceIn(safeRimMinY, safeRimMaxY)

    val drawX = rimAtX + (focusZoneLeft - rimAtX) * focusWeight
    val drawY = safeRimY + (wheelY - safeRimY) * focusWeight
    val isRimPlainText = focusWeight <= 0.02f
    val leftOverhang = maxOf(-upExtent * sinT, downExtent * sinT, 0f) * (1f - focusWeight)
    val screenLeft = if (isRimPlainText) drawX else maxOf(edgeMargin + leftOverhang, drawX)
    val maxChordPx = computeClockRotatedMaxChordPx(
        screenLeft = screenLeft,
        screenY = drawY,
        cosT = cosT,
        sinT = sinT,
        upExtent = upExtent,
        downExtent = downExtent,
        canvasWidth = canvasWidth,
        canvasHeight = canvasHeight,
        edgeMargin = edgeMargin,
        topMargin = topMargin,
        bottomMargin = bottomMargin
    )
    val localViewportWidth = (maxChordPx / effectiveScale.coerceAtLeast(0.1f)).coerceAtLeast(0f)
    val cameraOffsetX = (drawX - screenLeft) / effectiveScale.coerceAtLeast(0.1f)
    val overflowLeft = (-cameraOffsetX).coerceAtLeast(0f)
    val overflowRight = (wordLine.totalWidthPx - localViewportWidth + cameraOffsetX).coerceAtLeast(0f)
    val (fadeLeftPx, fadeRightPx) = computeEdgeFadePx(
        viewportWidthPx = localViewportWidth,
        overflowLeftPx = overflowLeft,
        overflowRightPx = overflowRight,
        fontPx = fontPx,
        screenScale = effectiveScale
    )

    val rimBaseAlpha = (0.16f + depth * 0.44f) * (if (offset < 0f) 1f else 0.8f) * rimFade
    val focusOpacity = posterEffectiveOpacity(1f, illumination)
    val alpha = (rimBaseAlpha + (focusOpacity - rimBaseAlpha) * focusWeight).coerceIn(0f, 1f)
    val glowPx = posterEffectiveGlow(fontPx * 0.06f * focusWeight, illumination)
    val annotationAlpha = 0.78f * focusWeight

    return ClockSlotRenderSpec(
        screenLeft = screenLeft,
        screenY = drawY,
        rotationDeg = rotDeg,
        effectiveScale = effectiveScale,
        localViewportWidth = localViewportWidth,
        cameraOffsetX = cameraOffsetX,
        fadeLeftPx = fadeLeftPx,
        fadeRightPx = fadeRightPx,
        alpha = alpha,
        glowPx = glowPx,
        focusWeight = focusWeight,
        annotationAlpha = annotationAlpha,
        isRimPlainText = isRimPlainText
    )
}

@Composable
internal fun ClockLyricScene(
    state: PosterLyricState,
    config: PosterLyricConfig,
    fallbackTitle: String,
    modifier: Modifier = Modifier
) {
    val resolvedTypeface by LocalFontFamilyResolver.current.resolve(config.fontFamily, config.fontWeight)
    val resolvedTranslationTypeface by LocalFontFamilyResolver.current.resolve(
        config.translationFontFamily ?: config.fontFamily,
        FontWeight.SemiBold
    )
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val fontPx = with(density) {
        (minOf(viewport.width * 0.052f, viewport.height * 0.115f).coerceAtLeast(1f) / this.density).sp.toPx()
    } * config.fontScale
    val paint = remember(resolvedTypeface, fontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = fontPx
            textAlign = Paint.Align.LEFT
        }
    }
    val auxPaint = remember(resolvedTranslationTypeface, fontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTranslationTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = (fontPx * 0.42f).coerceAtLeast(1f)
            textAlign = Paint.Align.LEFT
        }
    }
    val stars = remember { Random(88).let { r -> List(80) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } } }

    val focusSlotIndex = state.focusSlotIndex
    val animatedFocusPos = remember { Animatable(focusSlotIndex.toFloat()) }
    LaunchedEffect(focusSlotIndex) {
        val target = focusSlotIndex.toFloat()
        if (abs(target - animatedFocusPos.value) > 4f) {
            animatedFocusPos.snapTo(target)
        } else {
            animatedFocusPos.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val cameraBiasX = remember { Animatable(0f) }
    val cameraHolder = remember(state.lyrics) { ClockCameraHolder() }
    val wordLineCache = remember(
        state.lyrics,
        paint,
        config.showRuby,
        config.showPronunciation,
        config.pronunciationAligned,
        config.pronunciationBelow,
        config.fauxWordTimingEnabled
    ) {
        PosterWordLineCache(maxEntries = 32)
    }

    val trackSlots = remember(state.trackQueue, focusSlotIndex, state.safeFocusIndex) {
        buildPosterTrackWindow(
            trackQueue = state.trackQueue,
            focusSlotIndex = focusSlotIndex,
            focusLineIndex = state.safeFocusIndex,
            backCount = 5,
            aheadCount = 2
        )
    }

    val windowWordLines = remember(trackSlots, wordLineCache, state.lyrics) {
        trackSlots.mapNotNull { slot ->
            val line = state.lyrics.getOrNull(slot.displayLineIndex) ?: return@mapNotNull null
            val nextLine = state.lyrics.getOrNull(slot.displayLineIndex + 1)
            val wordLine = wordLineCache.getOrBuild(
                ClockWordLineKey(slot.displayLineIndex, line, nextLine)
            ) {
                buildPosterWordLine(
                    line = line,
                    nextLine = nextLine,
                    paint = paint,
                    config = VocalRenderConfig(
                        fauxWordTimingEnabled = config.fauxWordTimingEnabled,
                        showRuby = config.showRuby,
                        showPronunciation = config.showPronunciation,
                        alignPronunciation = config.pronunciationAligned
                    ),
                    grouping = PosterWordGrouping.FLOW,
                    pronunciationBelow = config.pronunciationBelow
                )
            }
            slot to wordLine
        }
    }

    val queueState by state.queueState
    val inCameraReturn = queueState.displayState.activeInterlude != null || queueState.isInOutro
    val activeEntry = windowWordLines.firstOrNull { it.first.isFocus }
    val focusTranslation = activeEntry?.second?.source?.translation?.trim()
        ?.takeIf { config.showTranslation && it.isNotBlank() }
    val hasSecondaryBelow = activeEntry?.second?.separatePronunciation != null || focusTranslation != null

    val fittedRimCache = remember(
        windowWordLines,
        focusSlotIndex,
        hasSecondaryBelow,
        paint,
        viewport.width,
        viewport.height,
        fontPx
    ) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val wheelX = w * 0.30f
        val wheelY = h * 0.50f
        val radius = minOf(h * 0.62f, w * 0.42f)
        val arc = radius * 0.96f
        val edgeMargin = maxOf(w * 0.03f, 24f).coerceAtMost(w * 0.2f)
        val topMargin = maxOf(h * 0.06f, 36f)
        val bottomMargin = maxOf(h * 0.06f, 36f)
        windowWordLines.associate { (slot, wordLine) ->
            val fitted = if (w > 0f && h > 0f) {
                val delta = (slot.slotIndex - focusSlotIndex).toFloat()
                val belowPushDeg = if (delta > 0f && hasSecondaryBelow) 9f * minOf(delta, 1f) else 0f
                val angleDeg = (delta * 24f + belowPushDeg).coerceIn(-120f, 120f)
                val angle = angleDeg * PI.toFloat() / 180f
                val atX = wheelX + cos(angle) * arc
                val atY = wheelY + sin(angle) * arc
                val depth = (1f - abs(delta) / 6.5f).coerceIn(0.08f, 1f)
                val rimScale = 0.30f + depth * 0.30f
                val rotRad = (angleDeg * 0.85f) * PI.toFloat() / 180f
                val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * rimScale
                val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * rimScale
                val safeRimMinY = topMargin + upExtent
                val safeRimMaxY = (h - bottomMargin - downExtent).coerceAtLeast(safeRimMinY)
                val safeAtY = atY.coerceIn(safeRimMinY, safeRimMaxY)
                val maxRimVisualWidth = computeClockRotatedMaxChordPx(
                    screenLeft = atX,
                    screenY = safeAtY,
                    cosT = cos(rotRad),
                    sinT = sin(rotRad),
                    upExtent = upExtent,
                    downExtent = downExtent,
                    canvasWidth = w,
                    canvasHeight = h,
                    edgeMargin = edgeMargin,
                    topMargin = topMargin,
                    bottomMargin = bottomMargin
                ).coerceAtLeast(1f)
                fitPosterTextMeasured(
                    text = wordLine.source.text,
                    paint = paint,
                    maxWidthPx = maxRimVisualWidth / rimScale.coerceAtLeast(0.1f),
                    minFitScale = 0.78f
                )
            } else {
                PosterFittedText(wordLine.source.text, 1f, wordLine.totalWidthPx)
            }
            slot.slotIndex to fitted
        }
    }

    LaunchedEffect(focusSlotIndex, inCameraReturn) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val newRawWorldCameraX = if (!inCameraReturn && activeEntry != null && w > 0f && h > 0f) {
            computeClockWorldCameraX(
                wordLine = activeEntry.second,
                canvasWidth = w,
                canvasHeight = h,
                fontPx = fontPx,
                positionMs = state.position.value
            )
        } else {
            0f
        }
        val prevSlot = cameraHolder.lastSlotIndex
        val prevInReturn = cameraHolder.lastInCameraReturn
        cameraHolder.lastSlotIndex = focusSlotIndex
        cameraHolder.lastInCameraReturn = inCameraReturn
        cameraHolder.currentRawCameraX = newRawWorldCameraX
        if (prevSlot == Int.MIN_VALUE || abs(focusSlotIndex - prevSlot) > 4) {
            cameraBiasX.snapTo(0f)
        } else {
            val delta = cameraHolder.currentWorldCameraX - newRawWorldCameraX
            cameraBiasX.snapTo(delta)
            val durationMs = if (inCameraReturn != prevInReturn) 800 else 450
            cameraBiasX.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
            )
        }
    }

    val belowPushFactor by animateFloatAsState(
        targetValue = if (hasSecondaryBelow) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "clockBelowPush"
    )

    val companionHolder = remember(state.lyrics) { ClockCompanionRetainedHolder() }
    val translationFitCache = remember(state.lyrics) { ClockTranslationFitCache() }
    val companionCrossfade = remember(state.lyrics) { Animatable(1f) }
    val safeFocusIndex = state.safeFocusIndex
    if (companionHolder.currentFocusIndex == Int.MIN_VALUE) {
        companionHolder.currentFocusIndex = safeFocusIndex
        companionHolder.currentWordLine = activeEntry?.second
        companionHolder.currentTranslation = focusTranslation
    }
    LaunchedEffect(safeFocusIndex) {
        if (companionHolder.currentFocusIndex != safeFocusIndex) {
            companionHolder.outgoingWordLine = companionHolder.currentWordLine
            companionHolder.outgoingTranslation = companionHolder.currentTranslation
            companionHolder.currentFocusIndex = safeFocusIndex
            companionHolder.currentWordLine = activeEntry?.second
            companionHolder.currentTranslation = focusTranslation
            companionCrossfade.snapTo(0f)
            companionCrossfade.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180)
            )
            companionHolder.outgoingWordLine = null
            companionHolder.outgoingTranslation = null
        } else {
            companionHolder.currentWordLine = activeEntry?.second
            companionHolder.currentTranslation = focusTranslation
        }
    }
    if (companionHolder.currentFocusIndex == safeFocusIndex) {
        companionHolder.currentWordLine = activeEntry?.second
        companionHolder.currentTranslation = focusTranslation
    }

    val resolvedFallback = fallbackTitle.ifBlank { stringResource(R.string.player_no_lyrics) }
    val fittedFallbackTitle = remember(resolvedFallback, paint, viewport.width) {
        fitPosterTextMeasured(
            text = resolvedFallback,
            paint = paint,
            maxWidthPx = viewport.width * 0.7f,
            minFitScale = 0.25f
        )
    }

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val t = state.ambientSeconds.value
            val w = size.width
            val h = size.height
            val tint = Color(0xFFB9CDEB)
            val illumination = state.focusIllumination.value
            val companionAlpha = state.companionAlpha.value
            drawRect(Color(0xFF0A0E1A))

            val positionMs = state.position.value
            val activeWordLine = activeEntry?.second
            val rawWorldCameraX = if (activeWordLine == null || inCameraReturn) {
                0f
            } else {
                computeClockWorldCameraX(
                    wordLine = activeWordLine,
                    canvasWidth = w,
                    canvasHeight = h,
                    fontPx = fontPx,
                    positionMs = positionMs
                )
            }
            val effectiveBiasX = if (
                cameraHolder.lastSlotIndex != focusSlotIndex ||
                cameraHolder.lastInCameraReturn != inCameraReturn
            ) {
                if (cameraHolder.drawnSlotIndex == Int.MIN_VALUE || abs(focusSlotIndex - cameraHolder.drawnSlotIndex) > 4) {
                    0f
                } else {
                    cameraHolder.currentWorldCameraX - rawWorldCameraX
                }
            } else {
                cameraBiasX.value
            }
            val worldCameraX = rawWorldCameraX + effectiveBiasX
            cameraHolder.drawnSlotIndex = focusSlotIndex
            cameraHolder.drawnInCameraReturn = inCameraReturn
            cameraHolder.currentWorldCameraX = worldCameraX

            // World Layer: stars (0.25x parallax)
            val starShift = worldCameraX * 0.25f
            stars.forEachIndexed { i, s ->
                val twinkle = (sin(t * (0.35f + s.third * 0.7f) + i * 1.3f) + 1f) / 2f
                val starX = if (w > 0f) {
                    val rawX = s.first * w + starShift
                    ((rawX % w) + w) % w
                } else {
                    0f
                }
                drawCircle(
                    tint.copy(alpha = 0.05f + 0.14f * twinkle),
                    0.8f + s.third * 1.6f,
                    Offset(starX, s.second * h)
                )
            }

            // World Layer: gear train + 3 o'clock needle
            val wheel = Offset(w * 0.30f + worldCameraX, h * 0.50f)
            val radius = minOf(h * 0.62f, w * 0.42f)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFFA9C4E8).copy(alpha = 0.15f), Color(0xFF152238).copy(alpha = 0.10f), Color.Transparent),
                    wheel,
                    radius * 0.88f
                ),
                radius * 0.88f,
                wheel
            )
            val cycle = floor(t / 1.7f)
            val beat = (t - cycle * 1.7f) / 1.7f
            val wheelDeg = t * 1.1f + (cycle + smoothStep(beat)) * 0.45f
            rotate(wheelDeg, wheel) {
                drawPath(posterGearPath(wheel, radius, 64), tint.copy(alpha = 0.28f), style = Stroke(1.6f))
                drawCircle(tint.copy(alpha = 0.22f), radius * 0.80f, wheel, style = Stroke(1.1f))
                drawCircle(tint.copy(alpha = 0.15f), radius * 0.62f, wheel, style = Stroke(0.8f))
                repeat(6) { i ->
                    val a = i * PI.toFloat() / 3f
                    drawLine(
                        tint.copy(alpha = 0.13f),
                        wheel + Offset(cos(a) * radius * 0.16f, sin(a) * radius * 0.16f),
                        wheel + Offset(cos(a) * radius * 0.80f, sin(a) * radius * 0.80f),
                        1.4f
                    )
                }
                repeat(6) { i ->
                    val a = i * PI.toFloat() / 3f + PI.toFloat() / 6f
                    drawCircle(
                        tint.copy(alpha = 0.20f),
                        radius * 0.15f,
                        wheel + Offset(cos(a) * radius * 0.55f, sin(a) * radius * 0.55f),
                        style = Stroke(1f)
                    )
                }
                drawPath(posterGearPath(wheel, radius * 0.34f, 22), tint.copy(alpha = 0.26f), style = Stroke(1.2f))
                drawCircle(tint.copy(alpha = 0.20f), radius * 0.10f, wheel, style = Stroke(1f))
            }
            listOf(
                wheel + Offset(radius * 0.42f, radius * 0.62f) to radius * 0.20f,
                wheel + Offset(radius * 0.16f, -radius * 0.55f) to radius * 0.30f
            ).forEach { (gear, r) ->
                rotate(-wheelDeg * 2.4f + 11f, gear) {
                    drawPath(posterGearPath(gear, r, 20), tint.copy(alpha = 0.34f), style = Stroke(1.2f))
                    drawCircle(tint.copy(alpha = 0.20f), r * 0.5f, gear, style = Stroke(0.8f))
                    drawCircle(tint.copy(alpha = 0.16f), r * 0.16f, gear, style = Stroke(0.8f))
                }
            }

            val needleTipX = wheel.x + radius * 0.88f
            drawLine(
                tint.copy(alpha = 0.5f),
                wheel + Offset(radius * 0.28f, 0f),
                Offset(needleTipX - radius * 0.02f, wheel.y),
                1.1f
            )
            drawCircle(tint.copy(alpha = 0.75f), 3.2f, Offset(needleTipX, wheel.y))

            val edgeMargin = maxOf(w * 0.03f, 24f).coerceAtMost(w * 0.2f)
            val focusZoneLeft = needleTipX + maxOf(radius * 0.04f, w * 0.015f)
            val focusZoneBaseLeft = w * 0.30f + radius * 0.88f + maxOf(radius * 0.04f, w * 0.015f)
            val focusZoneBaseRight = (w - edgeMargin).coerceAtLeast(focusZoneBaseLeft + 1f)
            val availableFocusWidth = (focusZoneBaseRight - focusZoneBaseLeft).coerceAtLeast(fontPx * 3f)

            val native = drawContext.canvas.nativeCanvas
            if (activeWordLine == null || state.lyrics.isEmpty()) {
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL
                paint.color = Color.White.copy(alpha = posterEffectiveOpacity(0.8f, illumination)).toArgb()
                native.save()
                native.translate(w / 2f, h / 2f)
                native.scale(fittedFallbackTitle.scale, fittedFallbackTitle.scale)
                native.drawText(fittedFallbackTitle.text, -fittedFallbackTitle.widthPx / 2f, 0f, paint)
                native.restore()
            } else {
                val currentFocusPos = animatedFocusPos.value
                windowWordLines.forEach { (slot, wordLine) ->
                    val spec = computeClockSlotRenderSpec(
                        slotIndex = slot.slotIndex,
                        wordLine = wordLine,
                        animatedFocusPos = currentFocusPos,
                        wheelX = wheel.x,
                        wheelY = wheel.y,
                        radius = radius,
                        focusZoneLeft = focusZoneLeft,
                        availableFocusWidth = availableFocusWidth,
                        canvasWidth = w,
                        canvasHeight = h,
                        fontPx = fontPx,
                        positionMs = positionMs,
                        illumination = illumination,
                        belowPushFactor = belowPushFactor
                    )
                    if (spec.alpha <= 0.001f) return@forEach

                    val baseline = -(wordLine.bodyAscentPx + wordLine.bodyDescentPx) * 0.5f
                    if (spec.isRimPlainText) {
                        val fittedRim = fittedRimCache[slot.slotIndex]
                            ?: PosterFittedText(wordLine.source.text, 1f, wordLine.totalWidthPx)
                        native.save()
                        native.translate(spec.screenLeft, spec.screenY)
                        native.rotate(spec.rotationDeg)
                        native.scale(spec.effectiveScale, spec.effectiveScale)
                        paint.clearShadowLayer()
                        paint.style = Paint.Style.FILL
                        paint.color = lerp(tint, Color.White, spec.focusWeight)
                            .copy(alpha = spec.alpha)
                            .toArgb()
                        native.save()
                        if (fittedRim.scale < 1f) {
                            native.scale(fittedRim.scale, fittedRim.scale)
                        }
                        native.drawText(fittedRim.text, 0f, baseline, paint)
                        native.restore()
                        native.restore()
                    } else {
                        val blockColor = lerp(tint, Color.White, spec.focusWeight)
                        val unlit = if (spec.focusWeight > 0.5f) 0.38f else 0.42f
                        val clipTop = baseline + wordLine.bodyAscentPx -
                            wordLine.maxTopAnnotationHeightPx * spec.focusWeight - fontPx * 0.25f
                        val clipBottom = baseline + wordLine.bodyDescentPx +
                            wordLine.maxBottomAnnotationHeightPx * spec.focusWeight + fontPx * 0.25f

                        native.save()
                        native.translate(spec.screenLeft, spec.screenY)
                        native.rotate(spec.rotationDeg)
                        native.scale(spec.effectiveScale, spec.effectiveScale)
                        drawHorizontalViewportWithEdgeFade(
                            canvas = native,
                            paint = paint,
                            viewportLeft = 0f,
                            viewportRight = spec.localViewportWidth,
                            viewportTop = clipTop,
                            viewportBottom = clipBottom,
                            fadeLeftPx = spec.fadeLeftPx,
                            fadeRightPx = spec.fadeRightPx
                        ) {
                            wordLine.blocks.forEachIndexed { idx, block ->
                                drawPosterWordBlock(
                                    canvas = native,
                                    paint = paint,
                                    block = block,
                                    x = spec.cameraOffsetX + wordLine.blockOffsetsX[idx],
                                    baselineY = baseline,
                                    positionMs = positionMs,
                                    color = blockColor,
                                    unlit = unlit,
                                    opacity = spec.alpha,
                                    glow = spec.glowPx,
                                    drawAnnotations = spec.annotationAlpha > 0.01f,
                                    annotationAlpha = spec.annotationAlpha
                                )
                            }
                        }
                        native.restore()
                    }
                }

                // Screen Layer: companion separate pronunciation + translation anchored outside world camera
                val focusBaseline = -(activeWordLine.bodyAscentPx + activeWordLine.bodyDescentPx) * 0.5f
                val focusBodyBottomLocal = focusBaseline + activeWordLine.bodyDescentPx +
                    activeWordLine.maxBottomAnnotationHeightPx
                val targetFocusFit = (availableFocusWidth / activeWordLine.totalWidthPx.coerceAtLeast(1f))
                    .coerceIn(0.82f, 1f)
                val companionLayout = computeClockCompanionHudLayout(
                    focusZoneScreenLeft = focusZoneLeft,
                    wheelCenterY = wheel.y,
                    focusBodyBottomLocal = focusBodyBottomLocal,
                    focusScale = targetFocusFit,
                    canvasWidth = w,
                    fontPx = fontPx
                )

                val progress = companionCrossfade.value.coerceIn(0f, 1f)
                val outgoingWordLine = companionHolder.outgoingWordLine
                if (outgoingWordLine != null && progress < 0.999f) {
                    val outBaseline = -(outgoingWordLine.bodyAscentPx + outgoingWordLine.bodyDescentPx) * 0.5f
                    val outBottomLocal = outBaseline + outgoingWordLine.bodyDescentPx +
                        outgoingWordLine.maxBottomAnnotationHeightPx
                    val outFit = (availableFocusWidth / outgoingWordLine.totalWidthPx.coerceAtLeast(1f))
                        .coerceIn(0.82f, 1f)
                    val outLayout = computeClockCompanionHudLayout(
                        focusZoneScreenLeft = focusZoneLeft,
                        wheelCenterY = wheel.y,
                        focusBodyBottomLocal = outBottomLocal,
                        focusScale = outFit,
                        canvasWidth = w,
                        fontPx = fontPx
                    )
                    drawClockScreenCompanionHud(
                        paint = paint,
                        auxPaint = auxPaint,
                        wordLine = outgoingWordLine,
                        translation = companionHolder.outgoingTranslation,
                        layout = outLayout,
                        positionMs = positionMs,
                        fontPx = fontPx,
                        focusScale = outFit,
                        tint = tint,
                        companionAlpha = companionAlpha * (1f - progress),
                        translationFitCache = translationFitCache
                    )
                }

                drawClockScreenCompanionHud(
                    paint = paint,
                    auxPaint = auxPaint,
                    wordLine = activeWordLine,
                    translation = focusTranslation,
                    layout = companionLayout,
                    positionMs = positionMs,
                    fontPx = fontPx,
                    focusScale = targetFocusFit,
                    tint = tint,
                    companionAlpha = companionAlpha * progress,
                    translationFitCache = translationFitCache
                )
            }
        }

        PosterTopOverlapHud(
            lyrics = state.lyrics,
            secondaryIndex = queueState.secondaryTopIndex,
            stageInsets = CLOCK_STAGE_INSETS,
            position = state.position,
            fontFamily = config.fontFamily,
            fontScale = config.fontScale,
            fauxWordTimingEnabled = config.fauxWordTimingEnabled
        )
    }
}
