package com.ella.music.ui.poster.lyric.scenes

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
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
    topFraction = 0.08f,
    bottomFraction = 0.09f,
    horizontalFraction = 0.08f
)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

private fun horizontalOverlapFactor(
    x1: Float,
    halfW1: Float,
    x2: Float,
    halfW2: Float,
    padX: Float
): Float {
    val gap = maxOf((x1 - halfW1) - (x2 + halfW2), (x2 - halfW2) - (x1 + halfW1))
    val ramp = (padX * 2f).coerceAtLeast(1f)
    return smoothStep(((ramp - gap) / ramp).coerceIn(0f, 1f))
}

/**
 * Computes continuous, deterministic, jump-free elliptical placement for Orbit slots.
 * Every geometric property is a continuous function of `slotDelta = slotIndex - animatedFocusPos`
 * (never branching on `slot.isFocus`) so frame-0 focus transitions exhibit zero position/scale jump.
 */
internal fun computeOrbitLayout(
    slots: List<Pair<PosterTrackSlot, PosterWordLine>>,
    animatedFocusPos: Float,
    overlappingPrimaryIndices: Set<Int>,
    overlapPush: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float
): List<OrbitSlotPlacement> {
    if (slots.isEmpty() || canvasWidth <= 0f || canvasHeight <= 0f) return emptyList()

    val centerX = canvasWidth * 0.5f
    val centerY = canvasHeight * 0.50f
    val rx = canvasWidth * 0.34f
    val ry = canvasHeight * 0.30f
    val tilt = -6f * PI.toFloat() / 180f
    val cosTilt = cos(tilt)
    val sinTilt = sin(tilt)
    val slotStep = 0.86f

    val edgeMargin = canvasWidth * 0.04f
    val maxOnScreenW = (canvasWidth - edgeMargin * 2f).coerceAtLeast(1f)
    val focusViewportW = minOf(canvasWidth * 0.86f, maxOnScreenW)
    val overlapViewportW = minOf(canvasWidth * 0.80f, maxOnScreenW)
    val decorViewportW = minOf(canvasWidth * 0.44f, maxOnScreenW)

    val safeTopMargin = canvasHeight * 0.08f
    val safeBottomMargin = canvasHeight * 0.86f
    val padX = fontPx * 0.18f
    val padY = fontPx * 0.14f
    val clampedOverlapPush = overlapPush.coerceIn(0f, 1f)

    data class RawOrbitCandidate(
        val slot: PosterTrackSlot,
        val wordLine: PosterWordLine,
        val slotDelta: Float,
        val x: Float,
        val rawY: Float,
        val rawScale: Float,
        val effectiveScale: Float,
        val alpha: Float,
        val depth: Float,
        val viewportWidthPx: Float,
        val focusWeight: Float,
        val overlapWeight: Float,
        val halfW: Float,
        val halfUp: Float,
        val halfDown: Float
    )

    val candidates = slots.mapNotNull { (slot, wordLine) ->
        val slotDelta = slot.slotIndex - animatedFocusPos
        val theta = slotDelta * slotStep
        val depth = ((cos(theta) + 1f) * 0.5f).coerceIn(0f, 1f)
        val focusWeight = smoothStep((1f - abs(slotDelta)).coerceIn(0f, 1f))
        val overlapWeight = if (slot.displayLineIndex in overlappingPrimaryIndices) 1f else 0f
        val depthFade = smoothStep(((depth - 0.08f) / 0.14f).coerceIn(0f, 1f))
        if (depthFade <= 0.001f && focusWeight <= 0.001f && overlapWeight <= 0.001f) {
            return@mapNotNull null
        }

        val ex = sin(theta) * rx
        val ey = -cos(theta) * ry
        val rawX = centerX + ex * cosTilt - ey * sinTilt
        val rawY = centerY + ex * sinTilt + ey * cosTilt + ry * 0.50f

        var targetViewportW = lerpFloat(decorViewportW, focusViewportW, focusWeight)
        if (overlapWeight > 0f) {
            targetViewportW = maxOf(targetViewportW, lerpFloat(decorViewportW, overlapViewportW, overlapWeight))
        }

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
        val bgAlpha = (0.12f + depth * 0.52f) * (0.5f + focusFactor * 0.5f) * depthFade
        val overlapAlpha = bgAlpha + (0.88f - bgAlpha) * overlapWeight
        val alpha = maxOf(overlapAlpha, bgAlpha + (1f - bgAlpha) * focusWeight).coerceIn(0f, 1f)

        RawOrbitCandidate(
            slot = slot,
            wordLine = wordLine,
            slotDelta = slotDelta,
            x = clampedX,
            rawY = rawY,
            rawScale = rawScale,
            effectiveScale = effectiveScale,
            alpha = alpha,
            depth = depth,
            viewportWidthPx = targetViewportW,
            focusWeight = focusWeight,
            overlapWeight = overlapWeight,
            halfW = halfW,
            halfUp = halfUp,
            halfDown = halfDown
        )
    }

    if (candidates.isEmpty()) return emptyList()

    val anchor = candidates.maxWithOrNull(
        compareBy<RawOrbitCandidate> { it.focusWeight }
            .thenByDescending { -abs(it.slotDelta) }
    ) ?: return emptyList()

    val placed = ArrayList<OrbitSlotPlacement>(candidates.size)

    fun placeCandidate(cand: RawOrbitCandidate, y: Float): OrbitSlotPlacement {
        val rect = RectF(
            cand.x - cand.halfW,
            y - cand.halfUp,
            cand.x + cand.halfW,
            y + cand.halfDown
        )
        return OrbitSlotPlacement(
            slot = cand.slot,
            wordLine = cand.wordLine,
            x = cand.x,
            y = y,
            scale = cand.rawScale,
            effectiveScale = cand.effectiveScale,
            alpha = cand.alpha,
            depth = cand.depth,
            viewportWidthPx = cand.viewportWidthPx,
            focusWeight = cand.focusWeight,
            overlapWeight = cand.overlapWeight,
            rect = rect
        )
    }

    val anchorMinY = safeTopMargin + anchor.halfUp
    val anchorMaxY = (safeBottomMargin - anchor.halfDown).coerceAtLeast(anchorMinY)
    val anchorY = anchor.rawY.coerceIn(anchorMinY, anchorMaxY)
    val anchorPlacement = placeCandidate(anchor, anchorY)
    placed += anchorPlacement

    // Deterministic ring ordering by distance from focus (closest neighbors first; -delta before +delta).
    val remaining = candidates
        .filter { it !== anchor }
        .sortedWith(
            compareBy<RawOrbitCandidate> { abs(it.slotDelta) }
                .thenBy { it.slotDelta }
        )

    for (cand in remaining) {
        val isActiveSlot = cand.focusWeight > 0.02f || cand.overlapWeight > 0.02f
        val minY = safeTopMargin + cand.halfUp
        val maxY = safeBottomMargin - cand.halfDown
        if (minY > maxY) {
            if (isActiveSlot) {
                val clampedCenterY = ((minY + maxY) * 0.5f).coerceIn(
                    cand.halfUp,
                    (canvasHeight - cand.halfDown).coerceAtLeast(cand.halfUp)
                )
                placed += placeCandidate(cand, clampedCenterY)
            }
            continue
        }

        var minClearY = maxOf(cand.rawY, minY)
        for (other in placed) {
            val otherHalfW = other.rect.width() * 0.5f
            val hOverlap = horizontalOverlapFactor(cand.x, cand.halfW, other.x, otherHalfW, padX)
            val isOverlapPushTarget =
                cand.slotDelta > 0f && other.overlapWeight > 0f && (other.slot.slotIndex - animatedFocusPos) < 0f
            val clearFactor = if (isOverlapPushTarget) {
                maxOf(hOverlap, other.overlapWeight * clampedOverlapPush)
            } else {
                hOverlap
            }
            if (clearFactor > 0.001f) {
                val reqY = other.rect.bottom + padY + cand.halfUp
                val blendedReqY = cand.rawY + (reqY - cand.rawY) * clearFactor
                minClearY = maxOf(minClearY, blendedReqY)
            }
        }

        if (minClearY > maxY + 0.5f && !isActiveSlot) {
            continue
        }
        val finalY = minClearY.coerceIn(minY, maxY)
        val candidatePlacement = placeCandidate(cand, finalY)
        val intersectsExisting = { p: OrbitSlotPlacement ->
            placed.any { RectF.intersects(p.rect, it.rect) }
        }
        if (!intersectsExisting(candidatePlacement)) {
            placed += candidatePlacement
        } else if (isActiveSlot) {
            val horizontalOverlaps = placed.filter {
                it.rect.left < cand.x + cand.halfW && cand.x - cand.halfW < it.rect.right
            }
            val paddedCandidates = buildList {
                add(finalY)
                add(minY)
                add(maxY)
                for (other in horizontalOverlaps) {
                    add(other.rect.bottom + padY + cand.halfUp)
                    add(other.rect.top - padY - cand.halfDown)
                }
            }
                .map { it.coerceIn(minY, maxY) }
                .distinct()
                .sortedBy { abs(it - finalY) }

            val tightCandidates = buildList {
                for (other in horizontalOverlaps) {
                    add(other.rect.bottom + cand.halfUp)
                    add(other.rect.top - cand.halfDown)
                }
            }
                .map { it.coerceIn(minY, maxY) }
                .distinct()
                .sortedBy { abs(it - finalY) }

            val nonOverlapping = (paddedCandidates.asSequence() + tightCandidates.asSequence())
                .map { placeCandidate(cand, it) }
                .firstOrNull { !intersectsExisting(it) }

            placed += nonOverlapping ?: candidatePlacement
        }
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
    val hasOverlappingPrimary = queueState.overlappingPrimaryIndices.isNotEmpty()
    val overlapPush by animateFloatAsState(
        targetValue = if (hasOverlappingPrimary) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "orbitOverlapPush"
    )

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

    val illumination = state.focusIllumination.value

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val w = size.width
            val h = size.height
            val ambientSec = state.ambientSeconds.value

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
                    overlappingPrimaryIndices = queueState.overlappingPrimaryIndices,
                    overlapPush = overlapPush,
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
                    val glowPx = maxOf(
                        posterEffectiveGlow(fontPx * 0.10f * placement.focusWeight, illumination),
                        fontPx * 0.06f * placement.overlapWeight
                    )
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

        if (state.lyrics.isNotEmpty() && focusEntry != null) {
            val activeLine = state.lyrics.getOrNull(state.safeFocusIndex)
            PosterBottomCompanionHud(
                focusIndex = state.safeFocusIndex,
                wordLine = focusEntry.second,
                translation = activeLine?.translation,
                showTranslation = config.showTranslation,
                stageInsets = ORBIT_STAGE_INSETS,
                position = state.position,
                illumination = illumination,
                fontFamily = config.fontFamily,
                translationFontFamily = config.translationFontFamily,
                fontScale = config.fontScale
            )
        }
    }
}
