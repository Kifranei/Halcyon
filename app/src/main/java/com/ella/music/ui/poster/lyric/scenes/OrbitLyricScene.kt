package com.ella.music.ui.poster.lyric.scenes

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.ella.music.ui.poster.lyric.core.posterHorizontalCameraOffset
import com.ella.music.ui.poster.lyric.core.smoothStep
import com.ella.music.ui.poster.lyric.hud.PosterBottomCompanionHud
import com.ella.music.ui.poster.lyric.hud.PosterTopOverlapHud
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal data class OrbitSlotPlacement(
    val slot: PosterTrackSlot,
    val wordLine: PosterWordLine,
    val x: Float,
    val y: Float,
    val scale: Float,
    val effectiveScale: Float,
    val alpha: Float,
    val depth: Float,
    val viewportWidthPx: Float,
    val focusWeight: Float,
    val overlapWeight: Float,
    val rect: RectF
)

private data class OrbitWordLineKey(
    val lineIndex: Int,
    val line: LyricLine,
    val nextLine: LyricLine?
)

private val ORBIT_STAGE_INSETS = PosterStageInsets(
    topFraction = 0.06f,
    bottomFraction = 0.09f,
    horizontalFraction = 0.08f
)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/**
 * Computes continuous, deterministic, jump-free elliptical placement for Orbit slots.
 * Every geometric property is a continuous, strictly monotonic function of
 * `slotDelta = slotIndex - animatedFocusPos` so transitions across `0f -> 1f`
 * exhibit zero midpoint swap and zero position/scale jump.
 */
internal fun computeOrbitLayout(
    slots: List<Pair<PosterTrackSlot, PosterWordLine>>,
    animatedFocusPos: Float,
    overlappingPrimaryIndices: Set<Int> = emptySet(),
    overlapPush: Float = 0f,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float
): List<OrbitSlotPlacement> {
    if (slots.isEmpty() || canvasWidth <= 0f || canvasHeight <= 0f) return emptyList()

    val centerX = canvasWidth * 0.5f
    val rx = canvasWidth * 0.34f
    val slotStep = 0.82f

    val edgeMargin = canvasWidth * 0.04f
    val maxOnScreenW = (canvasWidth - edgeMargin * 2f).coerceAtLeast(1f)
    val focusViewportW = minOf(canvasWidth * 0.86f, maxOnScreenW)
    val decorViewportW = minOf(canvasWidth * 0.44f, maxOnScreenW)

    val safeTop = canvasHeight * 0.13f
    val safeBottom = canvasHeight * 0.85f
    val bandHeight = (safeBottom - safeTop).coerceAtLeast(1f)
    val bandCenterY = (safeTop + safeBottom) * 0.5f
    val padY = fontPx * 0.14f

    data class RawOrbitCandidate(
        val slot: PosterTrackSlot,
        val wordLine: PosterWordLine,
        val slotDelta: Float,
        val x: Float,
        val rawScale: Float,
        val effectiveScale: Float,
        val baseAlpha: Float,
        val depth: Float,
        val viewportWidthPx: Float,
        val focusWeight: Float,
        val halfW: Float,
        val halfUp: Float,
        val halfDown: Float
    )

    val candidates = slots.mapNotNull { (slot, wordLine) ->
        val slotDelta = slot.slotIndex - animatedFocusPos
        val theta = slotDelta * slotStep
        val depth = ((cos(theta) + 1f) * 0.5f).coerceIn(0f, 1f)
        val focusWeight = smoothStep((1f - abs(slotDelta)).coerceIn(0f, 1f))
        val depthFade = smoothStep(((depth - 0.08f) / 0.14f).coerceIn(0f, 1f))
        if (depthFade <= 0.001f && focusWeight <= 0.001f) {
            return@mapNotNull null
        }

        val rawX = centerX + sin(theta) * rx
        val targetViewportW = lerpFloat(decorViewportW, focusViewportW, focusWeight)

        val baseScale = 0.42f + depth * 0.40f
        val rawScale = baseScale * (1f + 0.22f * focusWeight)
        val minFit = lerpFloat(0.75f, 0.80f, focusWeight)
        val fitScale = if (wordLine.totalWidthPx > 0f) {
            (targetViewportW / (wordLine.totalWidthPx * rawScale).coerceAtLeast(1f)).coerceIn(minFit, 1f)
        } else {
            1f
        }
        val effectiveScale = rawScale * fitScale
        val visualW = minOf(wordLine.totalWidthPx * effectiveScale, targetViewportW)
        val halfW = (visualW * 0.5f).coerceAtLeast(1f)

        val desiredX = rawX + (centerX - rawX) * focusWeight
        val minX = edgeMargin + halfW
        val maxX = (canvasWidth - edgeMargin - halfW).coerceAtLeast(minX)
        val clampedX = desiredX.coerceIn(minX, maxX)

        val baseline = -(wordLine.bodyAscentPx + wordLine.bodyDescentPx) * 0.5f
        val topLocal = baseline + wordLine.bodyAscentPx - wordLine.maxTopAnnotationHeightPx * focusWeight
        val bottomLocal = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx * focusWeight
        val halfUp = (-topLocal * effectiveScale).coerceAtLeast(1f)
        val halfDown = (bottomLocal * effectiveScale).coerceAtLeast(1f)

        val focusFactor = (1f - abs(theta) / (slotStep * 1.4f)).coerceIn(0f, 1f)
        val baseAlpha = (0.12f + depth * 0.52f) * (0.5f + focusFactor * 0.5f) * depthFade

        RawOrbitCandidate(
            slot = slot,
            wordLine = wordLine,
            slotDelta = slotDelta,
            x = clampedX,
            rawScale = rawScale,
            effectiveScale = effectiveScale,
            baseAlpha = baseAlpha,
            depth = depth,
            viewportWidthPx = targetViewportW,
            focusWeight = focusWeight,
            halfW = halfW,
            halfUp = halfUp,
            halfDown = halfDown
        )
    }.sortedBy { it.slot.slotIndex }

    if (candidates.isEmpty()) return emptyList()

    var maxPairHalfSum = 0f
    for (i in 0 until candidates.lastIndex) {
        val a = candidates[i]
        val b = candidates[i + 1]
        val slotSpan = (b.slot.slotIndex - a.slot.slotIndex).coerceAtLeast(1)
        val requiredPerSlot = (a.halfDown + b.halfUp) / slotSpan.toFloat()
        if (requiredPerSlot > maxPairHalfSum) {
            maxPairHalfSum = requiredPerSlot
        }
    }
    val stepY = maxOf(bandHeight * 0.21f, maxPairHalfSum + padY)
    val bottomSafeSpan = (canvasHeight - safeBottom).coerceAtLeast(1f)

    val placed = candidates.mapNotNull { cand ->
        val y = bandCenterY + cand.slotDelta * stepY
        val top = y - cand.halfUp
        val bottom = y + cand.halfDown
        val isDecorative = abs(cand.slotDelta) > 1.05f
        if (isDecorative && (top < 0f || bottom > canvasHeight)) {
            return@mapNotNull null
        }

        val decorBlend = smoothStep(((abs(cand.slotDelta) - 1.05f) / 0.25f).coerceIn(0f, 1f))
        val topFade = smoothStep((top / safeTop.coerceAtLeast(1f)).coerceIn(0f, 1f))
        val bottomFade = smoothStep(((canvasHeight - bottom) / bottomSafeSpan).coerceIn(0f, 1f))
        val edgeFade = lerpFloat(1f, minOf(topFade, bottomFade), decorBlend)
        val dimmedBgAlpha = cand.baseAlpha * edgeFade
        val alpha = (dimmedBgAlpha + (1f - dimmedBgAlpha) * cand.focusWeight).coerceIn(0f, 1f)

        OrbitSlotPlacement(
            slot = cand.slot,
            wordLine = cand.wordLine,
            x = cand.x,
            y = y,
            scale = cand.rawScale,
            effectiveScale = cand.effectiveScale,
            alpha = alpha,
            depth = cand.depth,
            viewportWidthPx = cand.viewportWidthPx,
            focusWeight = cand.focusWeight,
            overlapWeight = 0f,
            rect = RectF(
                cand.x - cand.halfW,
                top,
                cand.x + cand.halfW,
                bottom
            )
        )
    }

    return placed.sortedBy { it.depth }
}

@Composable
internal fun OrbitLyricScene(
    state: PosterLyricState,
    config: PosterLyricConfig,
    fallbackTitle: String,
    modifier: Modifier = Modifier
) {
    val resolvedTypeface by LocalFontFamilyResolver.current.resolve(config.fontFamily, config.fontWeight)
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val fontPx = with(density) {
        (minOf(viewport.width * 0.065f, viewport.height * 0.155f).coerceAtLeast(1f) / this.density).sp.toPx()
    } * config.fontScale

    val paint = remember(resolvedTypeface, fontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = fontPx
            textAlign = Paint.Align.LEFT
        }
    }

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

    val queueState by state.queueState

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
            backCount = 2,
            aheadCount = 2
        )
    }

    val windowWordLines = remember(trackSlots, wordLineCache, state.lyrics) {
        trackSlots.mapNotNull { slot ->
            val line = state.lyrics.getOrNull(slot.displayLineIndex) ?: return@mapNotNull null
            val nextLine = state.lyrics.getOrNull(slot.displayLineIndex + 1)
            val wordLine = wordLineCache.getOrBuild(
                OrbitWordLineKey(slot.displayLineIndex, line, nextLine)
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

    val focusEntry = windowWordLines.firstOrNull { it.first.isFocus }
    val resolvedFallback = fallbackTitle.ifBlank { stringResource(R.string.player_no_lyrics) }
    val fittedFallbackTitle = remember(resolvedFallback, paint, viewport.width) {
        fitPosterTextMeasured(
            text = resolvedFallback,
            paint = paint,
            maxWidthPx = viewport.width * 0.74f,
            minFitScale = 0.25f
        )
    }

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val w = size.width
            val h = size.height
            val ambientSec = state.ambientSeconds.value
            val illumination = state.focusIllumination.value

            drawRect(Color(0xFF060709))
            val rx = w * 0.34f
            val ry = h * 0.28f
            val trackCenter = Offset(w * 0.5f, h * 0.50f + ry * 0.50f)
            rotate(-6f, trackCenter) {
                drawOval(
                    Color.White.copy(alpha = 0.10f),
                    trackCenter - Offset(rx, ry),
                    Size(rx * 2f, ry * 2f),
                    style = Stroke(1f)
                )
                drawOval(
                    Color.White.copy(alpha = 0.05f),
                    trackCenter - Offset(rx * 0.62f, ry * 0.62f),
                    Size(rx * 1.24f, ry * 1.24f),
                    style = Stroke(0.7f)
                )
                repeat(9) { i ->
                    val a = i * PI.toFloat() * 2f / 9f + ambientSec * 0.06f
                    val dot = trackCenter + Offset(cos(a) * rx, sin(a) * ry)
                    drawCircle(Color.White.copy(alpha = 0.14f), 1.4f, dot)
                }
            }
            drawLine(
                Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.30f), Color.Transparent),
                    Offset(w * 0.5f, h * 0.24f),
                    Offset(w * 0.5f, h * 0.76f)
                ),
                Offset(w * 0.5f, h * 0.24f),
                Offset(w * 0.5f, h * 0.76f),
                0.9f
            )

            val native = drawContext.canvas.nativeCanvas
            if (focusEntry == null || state.lyrics.isEmpty()) {
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL
                paint.color = Color.White.copy(alpha = posterEffectiveOpacity(0.8f, illumination)).toArgb()
                native.save()
                native.translate(w / 2f, h / 2f)
                native.scale(fittedFallbackTitle.scale, fittedFallbackTitle.scale)
                native.drawText(fittedFallbackTitle.text, -fittedFallbackTitle.widthPx / 2f, 0f, paint)
                native.restore()
            } else {
                val placements = computeOrbitLayout(
                    slots = windowWordLines,
                    animatedFocusPos = animatedFocusPos.value,
                    canvasWidth = w,
                    canvasHeight = h,
                    fontPx = fontPx
                )
                val positionMs = state.position.value
                placements.forEach { placement ->
                    val wordLine = placement.wordLine
                    if (wordLine.totalWidthPx <= 0f) return@forEach
                    val baseline = -(wordLine.bodyAscentPx + wordLine.bodyDescentPx) * 0.5f
                    val effectiveScale = placement.effectiveScale.coerceAtLeast(0.05f)
                    val localViewportW = (placement.viewportWidthPx / effectiveScale).coerceAtLeast(1f)
                    val cameraX = posterHorizontalCameraOffset(
                        line = wordLine,
                        positionMs = positionMs,
                        viewportWidth = localViewportW,
                        anchorAlignment = 0.5f
                    )
                    val overflowLeft = (-cameraX).coerceAtLeast(0f)
                    val overflowRight = (wordLine.totalWidthPx - localViewportW + cameraX).coerceAtLeast(0f)
                    val (fadeLeft, fadeRight) = computeEdgeFadePx(
                        viewportWidthPx = localViewportW,
                        overflowLeftPx = overflowLeft,
                        overflowRightPx = overflowRight,
                        fontPx = fontPx,
                        screenScale = effectiveScale
                    )

                    val clipTop = baseline + wordLine.bodyAscentPx -
                        wordLine.maxTopAnnotationHeightPx * placement.focusWeight - fontPx * 0.25f
                    val clipBottom = baseline + wordLine.bodyDescentPx +
                        wordLine.maxBottomAnnotationHeightPx * placement.focusWeight + fontPx * 0.25f
                    val baseOpacity = placement.alpha
                    val slotOpacity = baseOpacity +
                        (posterEffectiveOpacity(baseOpacity, illumination) - baseOpacity) * placement.focusWeight
                    val glowPx = posterEffectiveGlow(fontPx * 0.10f * placement.focusWeight, illumination)
                    val unlit = 0.42f + 0.03f * placement.focusWeight
                    val drawStartX = -localViewportW * 0.5f + cameraX

                    native.save()
                    native.translate(placement.x, placement.y)
                    native.scale(effectiveScale, effectiveScale)
                    drawHorizontalViewportWithEdgeFade(
                        canvas = native,
                        paint = paint,
                        viewportLeft = -localViewportW * 0.5f,
                        viewportRight = localViewportW * 0.5f,
                        viewportTop = clipTop,
                        viewportBottom = clipBottom,
                        fadeLeftPx = fadeLeft,
                        fadeRightPx = fadeRight
                    ) {
                        wordLine.blocks.forEachIndexed { idx, block ->
                            drawPosterWordBlock(
                                canvas = native,
                                paint = paint,
                                block = block,
                                x = drawStartX + wordLine.blockOffsetsX[idx],
                                baselineY = baseline,
                                positionMs = positionMs,
                                color = Color.White,
                                unlit = unlit,
                                opacity = slotOpacity,
                                glow = glowPx,
                                drawAnnotations = placement.focusWeight > 0.02f,
                                annotationAlpha = 0.78f * placement.focusWeight
                            )
                        }
                    }
                    native.restore()
                }
            }
        }

        PosterTopOverlapHud(
            lyrics = state.lyrics,
            secondaryIndex = queueState.secondaryTopIndex,
            stageInsets = ORBIT_STAGE_INSETS,
            position = state.position,
            fontFamily = config.fontFamily,
            fontScale = config.fontScale,
            fauxWordTimingEnabled = config.fauxWordTimingEnabled
        )

        if (state.lyrics.isNotEmpty() && focusEntry != null) {
            val activeLine = state.lyrics.getOrNull(state.safeFocusIndex)
            PosterBottomCompanionHud(
                focusIndex = state.safeFocusIndex,
                wordLine = focusEntry.second,
                translation = activeLine?.translation,
                showTranslation = config.showTranslation,
                stageInsets = ORBIT_STAGE_INSETS,
                position = state.position,
                companionAlpha = state.companionAlpha,
                fontFamily = config.fontFamily,
                translationFontFamily = config.translationFontFamily,
                fontScale = config.fontScale
            )
        }
    }
}
