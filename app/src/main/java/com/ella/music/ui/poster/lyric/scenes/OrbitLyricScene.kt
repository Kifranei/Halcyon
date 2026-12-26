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
    bottomFraction = 0.11f,
    horizontalFraction = 0.08f
)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/**
 * Smoothly blends unsung glyph opacity from `1f` at orbit handoff (`focusWeight -> 0f`) down to
 * upstream's `0.45f` at full focus (`focusWeight == 1f`) so crossing the plain-orbit threshold
 * never causes an abrupt single-frame brightness drop.
 */
internal fun computeOrbitSlotUnlit(focusWeight: Float): Float {
    val w = focusWeight.coerceIn(0f, 1f)
    return 1f + (0.45f - 1f) * w
}

internal fun computeOrbitRadii(canvasWidth: Float, canvasHeight: Float): Pair<Float, Float> {
    val rx = canvasWidth * 0.42f
    val ry = minOf(canvasHeight * 0.30f, rx * 0.42f)
    return rx to ry
}

/**
 * Computes continuous, deterministic, jump-free `-24°` tilted elliptical placement for Orbit slots.
 * Background slots ride directly along the tilted ellipse with depth scaling/fading (no clamping
 * or vertical collision pushing), while the singing focus slot smoothly centers horizontally
 * (`focusWeight -> 1f`) inside `focusViewportW` so long lines pan cleanly without clipping.
 */
internal fun computeOrbitLayout(
    slots: List<Pair<PosterTrackSlot, PosterWordLine>>,
    animatedFocusPos: Float,
    overlappingPrimaryIndices: Set<Int> = emptySet(),
    overlapPush: Float = 0f,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    lineProgress: Float = 0f
): List<OrbitSlotPlacement> {
    if (slots.isEmpty() || canvasWidth <= 0f || canvasHeight <= 0f) return emptyList()

    val centerX = canvasWidth * 0.5f
    val centerY = canvasHeight * 0.50f
    val (rx, ry) = computeOrbitRadii(canvasWidth, canvasHeight)
    val tilt = -24f * PI.toFloat() / 180f
    val cosTilt = cos(tilt)
    val sinTilt = sin(tilt)
    val slotStep = 0.62f
    val clampedProgress = lineProgress.coerceIn(0f, 1f)

    val edgeMargin = canvasWidth * 0.04f
    val maxOnScreenW = (canvasWidth - edgeMargin * 2f).coerceAtLeast(1f)
    val focusViewportW = minOf(canvasWidth * 0.86f, maxOnScreenW)

    val placed = slots.mapNotNull { (slot, wordLine) ->
        val slotDelta = slot.slotIndex - animatedFocusPos
        val theta = slotDelta * slotStep - clampedProgress * slotStep * 0.28f
        val depth = ((cos(theta) + 1f) * 0.5f).coerceIn(0f, 1f)
        val focusWeight = smoothStep((1f - abs(slotDelta)).coerceIn(0f, 1f))
        val depthFade = smoothStep(((depth - 0.02f) / 0.08f).coerceIn(0f, 1f))
        if (depthFade <= 0.001f && focusWeight <= 0.001f) {
            return@mapNotNull null
        }

        val ex = sin(theta) * rx
        val ey = -cos(theta) * ry
        val rawX = centerX + ex * cosTilt - ey * sinTilt
        val rawY = centerY + ex * sinTilt + ey * cosTilt + ry * 0.52f

        val baseScale = 0.40f + depth * 0.44f
        val rawScale = baseScale * (1f + 0.22f * focusWeight)
        val rawFocusFit = if (wordLine.totalWidthPx > 0f) {
            (focusViewportW / (wordLine.totalWidthPx * rawScale).coerceAtLeast(1f)).coerceIn(0.80f, 1f)
        } else {
            1f
        }
        val fitScale = lerpFloat(1f, rawFocusFit, focusWeight)
        val effectiveScale = rawScale * fitScale

        val x = rawX + (centerX - rawX) * focusWeight
        val y = rawY

        val isFocusViewport = focusWeight > 0.02f
        val viewportWidthPx = if (isFocusViewport) {
            focusViewportW
        } else {
            (wordLine.totalWidthPx * effectiveScale).coerceAtLeast(1f)
        }
        val visualW = if (isFocusViewport) {
            minOf(wordLine.totalWidthPx * effectiveScale, focusViewportW)
        } else {
            wordLine.totalWidthPx * effectiveScale
        }
        val halfW = (visualW * 0.5f).coerceAtLeast(1f)

        val baseline = -(wordLine.bodyAscentPx + wordLine.bodyDescentPx) * 0.5f
        val topLocal = baseline + wordLine.bodyAscentPx - wordLine.maxTopAnnotationHeightPx * focusWeight
        val bottomLocal = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx * focusWeight
        val halfUp = (-topLocal * effectiveScale).coerceAtLeast(1f)
        val halfDown = (bottomLocal * effectiveScale).coerceAtLeast(1f)

        val focusFactor = (1f - abs(theta) / (slotStep * 1.4f)).coerceIn(0f, 1f)
        val bgAlpha = (0.10f + depth * 0.55f) * (0.5f + focusFactor * 0.5f) * depthFade
        val alpha = (bgAlpha + (1f - bgAlpha) * focusWeight).coerceIn(0f, 1f)

        OrbitSlotPlacement(
            slot = slot,
            wordLine = wordLine,
            x = x,
            y = y,
            scale = rawScale,
            effectiveScale = effectiveScale,
            alpha = alpha,
            depth = depth,
            viewportWidthPx = viewportWidthPx,
            focusWeight = focusWeight,
            overlapWeight = 0f,
            rect = RectF(
                x - halfW,
                y - halfUp,
                x + halfW,
                y + halfDown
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

    val trackSlots = remember(state.trackQueue, previewSlotIndex, previewFocusIndex) {
        buildPosterTrackWindow(
            trackQueue = state.trackQueue,
            focusSlotIndex = previewSlotIndex,
            focusLineIndex = previewFocusIndex,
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

    val bgTextWidths = remember(windowWordLines, paint) {
        windowWordLines.associate { (slot, wordLine) ->
            slot.slotIndex to paint.measureText(wordLine.source.text.trim())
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
            val (rx, ry) = computeOrbitRadii(w, h)
            val trackCenter = Offset(w * 0.5f, h * 0.50f + ry * 0.52f)
            rotate(-24f, trackCenter) {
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
                val positionMs = state.position.value
                val activeFocusLine = if (state.safeFocusIndex >= 0) {
                    focusEntry?.second
                } else {
                    null
                }
                val lineProgress = activeFocusLine?.readingTimeline
                    ?.readingFractionAt(positionMs)
                    ?.coerceIn(0f, 1f)
                    ?: 0f
                val placements = computeOrbitLayout(
                    slots = windowWordLines,
                    animatedFocusPos = animatedFocusPos.value,
                    canvasWidth = w,
                    canvasHeight = h,
                    fontPx = fontPx,
                    lineProgress = lineProgress
                )
                placements.forEach { placement ->
                    val wordLine = placement.wordLine
                    if (wordLine.totalWidthPx <= 0f) return@forEach
                    val baseline = -(wordLine.bodyAscentPx + wordLine.bodyDescentPx) * 0.5f
                    val effectiveScale = placement.effectiveScale.coerceAtLeast(0.05f)
                    val baseOpacity = placement.alpha
                    val slotOpacity = baseOpacity +
                        (posterEffectiveOpacity(baseOpacity, illumination) - baseOpacity) * placement.focusWeight

                    if (placement.focusWeight <= 0.02f) {
                        val trimmed = wordLine.source.text.trim()
                        val bgWidth = bgTextWidths[placement.slot.slotIndex] ?: wordLine.totalWidthPx
                        paint.clearShadowLayer()
                        paint.style = Paint.Style.FILL
                        paint.color = Color.White.copy(alpha = slotOpacity.coerceIn(0f, 1f)).toArgb()
                        native.save()
                        native.translate(placement.x, placement.y)
                        native.scale(effectiveScale, effectiveScale)
                        native.drawText(trimmed, -bgWidth * 0.5f, baseline, paint)
                        native.restore()
                    } else {
                        val localViewportW = (placement.viewportWidthPx / effectiveScale).coerceAtLeast(1f)
                        val cameraX = posterHorizontalCameraOffset(
                            line = wordLine,
                            positionMs = positionMs,
                            viewportWidth = localViewportW,
                            anchorAlignment = 0.5f
                        )
                        val focusDrawStartX = -localViewportW * 0.5f + cameraX
                        val rawDrawStartX = -wordLine.totalWidthPx * 0.5f
                        val drawStartX = lerpFloat(rawDrawStartX, focusDrawStartX, placement.focusWeight)
                        val overflowLeft = (-localViewportW * 0.5f - drawStartX).coerceAtLeast(0f)
                        val overflowRight = (drawStartX + wordLine.totalWidthPx - localViewportW * 0.5f).coerceAtLeast(0f)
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
                        val glowPx = posterEffectiveGlow(fontPx * 0.10f * placement.focusWeight, illumination)
                        val unlit = computeOrbitSlotUnlit(placement.focusWeight)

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
                                    drawAnnotations = true,
                                    annotationAlpha = 0.78f * placement.focusWeight
                                )
                            }
                        }
                        native.restore()
                    }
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

        if (state.lyrics.isNotEmpty()) {
            val activeLine = state.lyrics.getOrNull(state.safeFocusIndex)
            PosterBottomCompanionHud(
                focusIndex = state.safeFocusIndex,
                wordLine = if (state.safeFocusIndex >= 0) focusEntry?.second else null,
                translation = activeLine?.translation,
                showTranslation = config.showTranslation,
                stageInsets = ORBIT_STAGE_INSETS,
                position = state.position,
                companionAlpha = state.companionAlpha,
                fontFamily = config.fontFamily,
                translationFontFamily = config.translationFontFamily,
                fontScale = config.fontScale,
                isVisible = state.isCompanionVisible && state.safeFocusIndex >= 0
            )
        }
    }
}
