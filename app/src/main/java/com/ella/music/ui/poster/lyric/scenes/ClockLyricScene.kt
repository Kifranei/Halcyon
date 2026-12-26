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
    val centerX: Float,
    val screenLeft: Float,
    val screenY: Float,
    val rotationDeg: Float,
    val effectiveScale: Float,
    val localViewportLeft: Float,
    val localViewportRight: Float,
    val fadeLeftPx: Float,
    val fadeRightPx: Float,
    val alpha: Float,
    val glowPx: Float,
    val focusWeight: Float,
    val annotationAlpha: Float,
    val isRimPlainText: Boolean
)

private data class ClockFocusMetrics(
    val edgeMargin: Float,
    val focusBaseAnchorX: Float,
    val focusFitScale: Float,
    val scaledWidth: Float,
    val lineBaseLeft: Float,
    val maxPan: Float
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

internal data class ClockCompanionDrawState(
    val outgoingWordLine: PosterWordLine?,
    val outgoingTranslation: String?,
    val outgoingAlpha: Float,
    val incomingWordLine: PosterWordLine?,
    val incomingTranslation: String?,
    val incomingAlpha: Float
)

internal class ClockCompanionRetainedHolder {
    var currentFocusIndex: Int = Int.MIN_VALUE
    var currentWordLine: PosterWordLine? = null
    var currentTranslation: String? = null
    var outgoingWordLine: PosterWordLine? = null
    var outgoingTranslation: String? = null
    var outgoingStartAlpha: Float = 0f

    fun syncInitial(
        focusIndex: Int,
        wordLine: PosterWordLine?,
        translation: String?
    ) {
        if (currentFocusIndex == Int.MIN_VALUE) {
            currentFocusIndex = focusIndex
            currentWordLine = wordLine
            currentTranslation = translation
        }
    }

    fun onFocusChanged(
        newFocusIndex: Int,
        newWordLine: PosterWordLine?,
        newTranslation: String?,
        exitAlpha: Float
    ): Boolean {
        if (currentFocusIndex == newFocusIndex) {
            currentWordLine = newWordLine
            currentTranslation = newTranslation
            return false
        }
        if (exitAlpha > 0.01f && currentFocusIndex >= 0) {
            outgoingWordLine = currentWordLine
            outgoingTranslation = currentTranslation
            outgoingStartAlpha = exitAlpha
        } else {
            clearOutgoing()
        }
        currentFocusIndex = newFocusIndex
        currentWordLine = newWordLine
        currentTranslation = newTranslation
        return true
    }

    fun clearOutgoing() {
        outgoingWordLine = null
        outgoingTranslation = null
        outgoingStartAlpha = 0f
    }

    /**
     * Resolves what outgoing and incoming companion rows should draw on the current frame.
     * On the very first draw frame after [safeFocusIndex] changes (before `LaunchedEffect` runs
     * [onFocusChanged] and snaps crossfade progress back to `0f`), holds incoming alpha at `0f`
     * and continues showing the previous visible line so the new line never flashes for a frame
     * before snapping back to the outgoing line.
     */
    fun resolveDrawState(
        safeFocusIndex: Int,
        focusWordLine: PosterWordLine?,
        focusTranslation: String?,
        companionAlpha: Float,
        crossfadeProgress: Float
    ): ClockCompanionDrawState {
        val clampedCompanion = companionAlpha.coerceIn(0f, 1f)
        if (currentFocusIndex != safeFocusIndex) {
            val keepOutgoing = currentFocusIndex >= 0 && currentWordLine != null && clampedCompanion > 0.01f
            return ClockCompanionDrawState(
                outgoingWordLine = if (keepOutgoing) currentWordLine else null,
                outgoingTranslation = if (keepOutgoing) currentTranslation else null,
                outgoingAlpha = if (keepOutgoing) clampedCompanion else 0f,
                incomingWordLine = null,
                incomingTranslation = null,
                incomingAlpha = 0f
            )
        }
        val progress = crossfadeProgress.coerceIn(0f, 1f)
        val hasOutgoing = outgoingWordLine != null && progress < 0.999f && outgoingStartAlpha > 0.001f
        val hasIncoming = safeFocusIndex >= 0 && focusWordLine != null && clampedCompanion * progress > 0.001f
        return ClockCompanionDrawState(
            outgoingWordLine = if (hasOutgoing) outgoingWordLine else null,
            outgoingTranslation = if (hasOutgoing) outgoingTranslation else null,
            outgoingAlpha = if (hasOutgoing) outgoingStartAlpha * (1f - progress) else 0f,
            incomingWordLine = if (hasIncoming) focusWordLine else null,
            incomingTranslation = if (hasIncoming) focusTranslation else null,
            incomingAlpha = if (hasIncoming) clampedCompanion * progress else 0f
        )
    }
}

/**
 * Smoothly blends unsung glyph opacity from `1f` at rim handoff (`focusWeight -> 0f`) down to
 * upstream's `0.38f` at full focus (`focusWeight == 1f`) so crossing the plain-rim threshold
 * never causes an abrupt single-frame brightness drop.
 */
internal fun computeClockSlotUnlit(focusWeight: Float): Float {
    val w = focusWeight.coerceIn(0f, 1f)
    return 1f + (0.38f - 1f) * w
}

private fun computeClockFocusMetrics(
    wordLine: PosterWordLine,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    radiusOverride: Float? = null
): ClockFocusMetrics {
    val edgeMargin = maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f)
    val wheelBaseX = canvasWidth * 0.30f
    val radius = radiusOverride ?: minOf(canvasHeight * 0.62f, canvasWidth * 0.42f)
    val focusBaseAnchorX = wheelBaseX + radius * 1.04f
    val availableScreenWidth = (canvasWidth - edgeMargin * 2f).coerceAtLeast(fontPx * 3f)
    val focusFitScale = (availableScreenWidth / wordLine.totalWidthPx.coerceAtLeast(1f)).coerceIn(0.82f, 1f)
    val scaledWidth = wordLine.totalWidthPx * focusFitScale
    val centeredLeft = focusBaseAnchorX - scaledWidth * 0.5f
    val lineBaseLeft = maxOf(centeredLeft, edgeMargin)
    val maxPan = -((lineBaseLeft + scaledWidth) - (canvasWidth - edgeMargin)).coerceAtLeast(0f)
    return ClockFocusMetrics(
        edgeMargin = edgeMargin,
        focusBaseAnchorX = focusBaseAnchorX,
        focusFitScale = focusFitScale,
        scaledWidth = scaledWidth,
        lineBaseLeft = lineBaseLeft,
        maxPan = maxPan
    )
}

/**
 * Computes the horizontal world camera pan (`<= 0f`) for the Clock scene (Scheme A: upstream
 * `1.04R` centered composition across the song). Normal lines that fit centered inside
 * `[edgeMargin, canvasWidth - edgeMargin]` keep `worldCameraX == 0f`; long lines start cleanly
 * at `maxOf(centeredLeft, edgeMargin)` and pan smoothly using [PosterReadingTimeline].
 */
internal fun computeClockWorldCameraX(
    wordLine: PosterWordLine,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    positionMs: Long
): Float {
    if (canvasWidth <= 0f || canvasHeight <= 0f || wordLine.totalWidthPx <= 0f) return 0f
    val metrics = computeClockFocusMetrics(
        wordLine = wordLine,
        canvasWidth = canvasWidth,
        canvasHeight = canvasHeight,
        fontPx = fontPx
    )
    if (metrics.maxPan >= 0f) return 0f

    val rightMarginX = canvasWidth - metrics.edgeMargin
    val visibleSpan = (rightMarginX - metrics.lineBaseLeft).coerceAtLeast(1f)
    val followThresholdX = maxOf(
        canvasWidth * 0.62f,
        metrics.lineBaseLeft + visibleSpan * 0.25f
    ).coerceAtMost(rightMarginX - visibleSpan * 0.15f)
    val holdFraction = ((followThresholdX - metrics.lineBaseLeft) / visibleSpan).coerceIn(0f, 0.85f)
    val focusX = wordLine.readingTimeline.focusXAt(
        positionMs = positionMs,
        viewportWidth = visibleSpan / metrics.focusFitScale,
        holdFraction = holdFraction
    )
    val frontierScreenX = metrics.lineBaseLeft + focusX * metrics.focusFitScale
    return (followThresholdX - frontierScreenX).coerceIn(metrics.maxPan, 0f)
}

/**
 * Computes continuous per-slot Clock render geometry driven solely by
 * `offset = slotIndex - animatedFocusPos` and `focusWeight = smoothStep(1 - |offset|)`.
 * Rim neighbors stay centered on the wheel rim without ellipsis or vertical clamping;
 * focused/transitioning slots interpolate continuously to Scheme A's centered/panned pose.
 */
internal fun computeClockSlotRenderSpec(
    slotIndex: Int,
    wordLine: PosterWordLine,
    animatedFocusPos: Float,
    wheelX: Float,
    wheelY: Float,
    radius: Float,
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

    val wheelBaseX = canvasWidth * 0.30f
    val worldCameraX = wheelX - wheelBaseX
    val metrics = computeClockFocusMetrics(
        wordLine = wordLine,
        canvasWidth = canvasWidth,
        canvasHeight = canvasHeight,
        fontPx = fontPx,
        radiusOverride = radius
    )

    val effectiveScale = rimScale + (metrics.focusFitScale - rimScale) * focusWeight
    val rotDeg = angleDeg * 0.85f * (1f - focusWeight)
    val rotRad = rotDeg * PI.toFloat() / 180f
    val cosT = cos(rotRad).coerceAtLeast(0.1f)
    val sinT = sin(rotRad)

    val focusLeft = metrics.lineBaseLeft + worldCameraX
    val focusCenterX = focusLeft + wordLine.totalWidthPx * metrics.focusFitScale * 0.5f
    val centerX = rimAtX + (focusCenterX - rimAtX) * focusWeight
    val drawY = rimAtY + (wheelY - rimAtY) * focusWeight
    val screenLeft = centerX - wordLine.totalWidthPx * effectiveScale * 0.5f
    val isRimPlainText = focusWeight <= 0.02f

    val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * effectiveScale
    val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * effectiveScale
    val leftOverhang = maxOf(-upExtent * sinT, downExtent * sinT, 0f)
    val rightOverhang = maxOf(upExtent * sinT, -downExtent * sinT, 0f)
    val denom = (effectiveScale * cosT).coerceAtLeast(0.05f)
    val localViewportLeft = (metrics.edgeMargin + leftOverhang - centerX) / denom
    val rawLocalViewportRight = (canvasWidth - metrics.edgeMargin - rightOverhang - centerX) / denom
    val localViewportRight = maxOf(rawLocalViewportRight, localViewportLeft)

    val halfLocalW = wordLine.totalWidthPx * 0.5f
    val overflowLeft = (localViewportLeft - (-halfLocalW)).coerceAtLeast(0f)
    val overflowRight = (halfLocalW - localViewportRight).coerceAtLeast(0f)
    val viewportWidth = (localViewportRight - localViewportLeft).coerceAtLeast(0f)
    val (fadeLeftPx, fadeRightPx) = if (isRimPlainText) {
        0f to 0f
    } else {
        computeEdgeFadePx(
            viewportWidthPx = viewportWidth,
            overflowLeftPx = overflowLeft,
            overflowRightPx = overflowRight,
            fontPx = fontPx,
            screenScale = effectiveScale
        )
    }

    val rimBaseAlpha = (0.16f + depth * 0.44f) * (if (offset < 0f) 1f else 0.8f) * rimFade
    val focusOpacity = posterEffectiveOpacity(1f, illumination)
    val alpha = (rimBaseAlpha + (focusOpacity - rimBaseAlpha) * focusWeight).coerceIn(0f, 1f)
    val glowPx = posterEffectiveGlow(fontPx * 0.06f * focusWeight, illumination)
    val annotationAlpha = 0.78f * focusWeight

    return ClockSlotRenderSpec(
        centerX = centerX,
        screenLeft = screenLeft,
        screenY = drawY,
        rotationDeg = rotDeg,
        effectiveScale = effectiveScale,
        localViewportLeft = localViewportLeft,
        localViewportRight = localViewportRight,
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

    val previewFocusIndex = state.trackPreviewFocusIndex
    val previewSlotIndex = state.trackPreviewSlotIndex
    val animatedFocusPos = remember {
        Animatable(if (previewFocusIndex >= 0) previewSlotIndex.toFloat() else 0f)
    }
    LaunchedEffect(previewSlotIndex, previewFocusIndex) {
        if (previewFocusIndex < 0) return@LaunchedEffect
        val target = previewSlotIndex.toFloat()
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

    val trackSlots = remember(state.trackQueue, previewSlotIndex, previewFocusIndex) {
        buildPosterTrackWindow(
            trackQueue = state.trackQueue,
            focusSlotIndex = previewSlotIndex,
            focusLineIndex = previewFocusIndex,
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

    val rimTextWidths = remember(windowWordLines, paint) {
        windowWordLines.associate { (slot, wordLine) ->
            slot.slotIndex to paint.measureText(wordLine.source.text.trim())
        }
    }

    val queueState by state.queueState
    val inCameraReturn = queueState.displayState.activeInterlude != null || queueState.isInOutro
    val safeFocusIndex = state.safeFocusIndex
    val activeEntry = windowWordLines.firstOrNull { it.first.isFocus }
    val focusCompanionWordLine = if (safeFocusIndex >= 0) activeEntry?.second else null
    val focusTranslation = focusCompanionWordLine?.source?.translation?.trim()
        ?.takeIf { config.showTranslation && it.isNotBlank() }
    val hasSecondaryBelow = focusCompanionWordLine?.separatePronunciation != null || focusTranslation != null

    LaunchedEffect(previewSlotIndex, safeFocusIndex, inCameraReturn) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val newRawWorldCameraX = if (!inCameraReturn && focusCompanionWordLine != null && w > 0f && h > 0f) {
            computeClockWorldCameraX(
                wordLine = focusCompanionWordLine,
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
        cameraHolder.lastSlotIndex = previewSlotIndex
        cameraHolder.lastInCameraReturn = inCameraReturn
        cameraHolder.currentRawCameraX = newRawWorldCameraX
        if (prevSlot == Int.MIN_VALUE || abs(previewSlotIndex - prevSlot) > 4) {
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
    companionHolder.syncInitial(safeFocusIndex, focusCompanionWordLine, focusTranslation)
    LaunchedEffect(safeFocusIndex) {
        if (companionHolder.onFocusChanged(
                newFocusIndex = safeFocusIndex,
                newWordLine = focusCompanionWordLine,
                newTranslation = focusTranslation,
                exitAlpha = state.companionAlpha.value
            )
        ) {
            companionCrossfade.snapTo(0f)
            companionCrossfade.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180)
            )
            companionHolder.clearOutgoing()
        }
    }
    if (companionHolder.currentFocusIndex == safeFocusIndex) {
        companionHolder.currentWordLine = focusCompanionWordLine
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
            val rawWorldCameraX = if (focusCompanionWordLine == null || inCameraReturn) {
                0f
            } else {
                computeClockWorldCameraX(
                    wordLine = focusCompanionWordLine,
                    canvasWidth = w,
                    canvasHeight = h,
                    fontPx = fontPx,
                    positionMs = positionMs
                )
            }
            val effectiveBiasX = if (
                cameraHolder.lastSlotIndex != previewSlotIndex ||
                cameraHolder.lastInCameraReturn != inCameraReturn
            ) {
                if (cameraHolder.drawnSlotIndex == Int.MIN_VALUE || abs(previewSlotIndex - cameraHolder.drawnSlotIndex) > 4) {
                    0f
                } else {
                    cameraHolder.currentWorldCameraX - rawWorldCameraX
                }
            } else {
                cameraBiasX.value
            }
            val worldCameraX = rawWorldCameraX + effectiveBiasX
            cameraHolder.drawnSlotIndex = previewSlotIndex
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

            val native = drawContext.canvas.nativeCanvas
            if (state.lyrics.isEmpty()) {
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL
                paint.color = Color.White.copy(alpha = posterEffectiveOpacity(0.8f, illumination)).toArgb()
                native.save()
                native.translate(w / 2f, h / 2f)
                native.scale(fittedFallbackTitle.scale, fittedFallbackTitle.scale)
                native.drawText(fittedFallbackTitle.text, -fittedFallbackTitle.widthPx / 2f, 0f, paint)
                native.restore()
            } else if (windowWordLines.isNotEmpty()) {
                val currentFocusPos = animatedFocusPos.value
                windowWordLines.forEach { (slot, wordLine) ->
                    val spec = computeClockSlotRenderSpec(
                        slotIndex = slot.slotIndex,
                        wordLine = wordLine,
                        animatedFocusPos = currentFocusPos,
                        wheelX = wheel.x,
                        wheelY = wheel.y,
                        radius = radius,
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
                        val trimmed = wordLine.source.text.trim()
                        val rimWidth = rimTextWidths[slot.slotIndex] ?: wordLine.totalWidthPx
                        native.save()
                        native.translate(spec.centerX, spec.screenY)
                        native.rotate(spec.rotationDeg)
                        native.scale(spec.effectiveScale, spec.effectiveScale)
                        paint.clearShadowLayer()
                        paint.style = Paint.Style.FILL
                        paint.color = lerp(tint, Color.White, spec.focusWeight)
                            .copy(alpha = spec.alpha)
                            .toArgb()
                        native.drawText(trimmed, -rimWidth * 0.5f, baseline, paint)
                        native.restore()
                    } else if (spec.localViewportRight > spec.localViewportLeft) {
                        val blockColor = lerp(tint, Color.White, spec.focusWeight)
                        val unlit = computeClockSlotUnlit(spec.focusWeight)
                        val clipTop = baseline + wordLine.bodyAscentPx -
                            wordLine.maxTopAnnotationHeightPx * spec.focusWeight - fontPx * 0.25f
                        val clipBottom = baseline + wordLine.bodyDescentPx +
                            wordLine.maxBottomAnnotationHeightPx * spec.focusWeight + fontPx * 0.25f
                        val startX = -wordLine.totalWidthPx * 0.5f

                        native.save()
                        native.translate(spec.centerX, spec.screenY)
                        native.rotate(spec.rotationDeg)
                        native.scale(spec.effectiveScale, spec.effectiveScale)
                        drawHorizontalViewportWithEdgeFade(
                            canvas = native,
                            paint = paint,
                            viewportLeft = spec.localViewportLeft,
                            viewportRight = spec.localViewportRight,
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
                                    x = startX + wordLine.blockOffsetsX[idx],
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

                // Screen Layer: companion separate pronunciation + translation aligned to focused line
                fun focusCenterScreenXFor(wordLine: PosterWordLine): Pair<Float, Float> {
                    val metrics = computeClockFocusMetrics(
                        wordLine = wordLine,
                        canvasWidth = w,
                        canvasHeight = h,
                        fontPx = fontPx,
                        radiusOverride = radius
                    )
                    val focusLeft = metrics.lineBaseLeft + worldCameraX
                    val visibleLeft = maxOf(focusLeft, metrics.edgeMargin)
                    val visibleRight = minOf(focusLeft + metrics.scaledWidth, w - metrics.edgeMargin)
                    val centerX = if (visibleRight > visibleLeft) {
                        (visibleLeft + visibleRight) * 0.5f
                    } else {
                        w * 0.5f
                    }
                    return centerX to metrics.focusFitScale
                }

                val companionDraw = companionHolder.resolveDrawState(
                    safeFocusIndex = safeFocusIndex,
                    focusWordLine = focusCompanionWordLine,
                    focusTranslation = focusTranslation,
                    companionAlpha = companionAlpha,
                    crossfadeProgress = companionCrossfade.value
                )
                val outgoingWordLine = companionDraw.outgoingWordLine
                if (outgoingWordLine != null && companionDraw.outgoingAlpha > 0.001f) {
                    val outBaseline = -(outgoingWordLine.bodyAscentPx + outgoingWordLine.bodyDescentPx) * 0.5f
                    val outBottomLocal = outBaseline + outgoingWordLine.bodyDescentPx +
                        outgoingWordLine.maxBottomAnnotationHeightPx
                    val (outCenterScreenX, outFit) = focusCenterScreenXFor(outgoingWordLine)
                    val outLayout = computeClockCompanionHudLayout(
                        focusCenterScreenX = outCenterScreenX,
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
                        translation = companionDraw.outgoingTranslation,
                        layout = outLayout,
                        positionMs = positionMs,
                        fontPx = fontPx,
                        focusScale = outFit,
                        tint = tint,
                        companionAlpha = companionDraw.outgoingAlpha,
                        translationFitCache = translationFitCache
                    )
                }

                val incomingWordLine = companionDraw.incomingWordLine
                if (incomingWordLine != null && companionDraw.incomingAlpha > 0.001f) {
                    val focusBaseline = -(incomingWordLine.bodyAscentPx + incomingWordLine.bodyDescentPx) * 0.5f
                    val focusBodyBottomLocal = focusBaseline + incomingWordLine.bodyDescentPx +
                        incomingWordLine.maxBottomAnnotationHeightPx
                    val (focusCenterScreenX, targetFocusFit) = focusCenterScreenXFor(incomingWordLine)
                    val companionLayout = computeClockCompanionHudLayout(
                        focusCenterScreenX = focusCenterScreenX,
                        wheelCenterY = wheel.y,
                        focusBodyBottomLocal = focusBodyBottomLocal,
                        focusScale = targetFocusFit,
                        canvasWidth = w,
                        fontPx = fontPx
                    )
                    drawClockScreenCompanionHud(
                        paint = paint,
                        auxPaint = auxPaint,
                        wordLine = incomingWordLine,
                        translation = companionDraw.incomingTranslation,
                        layout = companionLayout,
                        positionMs = positionMs,
                        fontPx = fontPx,
                        focusScale = targetFocusFit,
                        tint = tint,
                        companionAlpha = companionDraw.incomingAlpha,
                        translationFitCache = translationFitCache
                    )
                }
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
