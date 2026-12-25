package com.ella.music.ui.poster

import android.graphics.Paint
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
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.resolveLineHoldPolicy
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.LyricDisplayIndex
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.hasMiniLyric
import com.ella.music.ui.player.interludes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Original clockwork scene following the pendolo layout: a gear train hugs the left edge,
 * lyric lines ride the wheel's right rim, and a needle points at the line in focus.
 * Glyphs use the shared [PosterWordBlock] sung-progress renderer; gears use a stepped escapement tick.
 */
@Composable
internal fun PosterPendoloScene(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    position: State<Long>,
    seconds: State<Float>,
    fallbackTitle: String,
    showTranslation: Boolean,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily?,
    fontWeight: FontWeight,
    fontScale: Float,
    showRuby: Boolean,
    showPronunciation: Boolean,
    pronunciationAligned: Boolean = false,
    pronunciationBelow: Boolean = false,
    fauxWordTimingEnabled: Boolean = false,
    lineEndHoldMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS,
    modifier: Modifier = Modifier
) {
    val resolvedTypeface by LocalFontFamilyResolver.current.resolve(fontFamily, fontWeight)
    val resolvedTranslationTypeface by LocalFontFamilyResolver.current.resolve(
        translationFontFamily ?: fontFamily,
        FontWeight.SemiBold
    )
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val fontPx = with(density) {
        (minOf(viewport.width * 0.052f, viewport.height * 0.115f).coerceAtLeast(1f) / density.density).sp.toPx()
    } * fontScale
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

    val interludes = remember(lyrics) { lyrics.interludes() }
    val holdPolicy = remember(interludes, lineEndHoldMs) {
        resolveLineHoldPolicy(holdMs = lineEndHoldMs, interludes = interludes)
    }
    val timeline = remember(lyrics, holdPolicy) {
        LyricTimelines.get(lyrics, holdPolicy = holdPolicy)
    }
    val displayIndex = remember(lyrics, interludes) {
        LyricDisplayIndex.from(lyrics, interludes = interludes)
    }
    val trackQueue = remember(lyrics, displayIndex) {
        PosterTrackQueue.from(lyrics, displayIndex)
    }
    val queueState by remember(lyrics, trackQueue, displayIndex, timeline, position) {
        derivedStateOf {
            resolvePosterQueueAndOverlap(
                lines = lyrics,
                trackQueue = trackQueue,
                displayIndex = displayIndex,
                timeline = timeline,
                positionMs = position.value
            )
        }
    }

    val safeFocusIndex = queueState.focusIndex.takeIf { it in lyrics.indices }
        ?: currentIndex.takeIf { it in lyrics.indices }
        ?: lyrics.indexOfFirst { it.hasMiniLyric() }
    val focusSlotIndex = if (safeFocusIndex == queueState.focusIndex) {
        queueState.focusQueuePosition
    } else {
        trackQueue.slotFor(safeFocusIndex)
    }
    val focusIllumination by animateFloatAsState(
        targetValue = if (queueState.isFocusIlluminated) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterPendoloIllumination"
    )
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
    val cameraHolder = remember { PendoloCameraHolder() }

    val trackSlots = remember(trackQueue, focusSlotIndex, safeFocusIndex) {
        buildPosterTrackWindow(
            trackQueue = trackQueue,
            focusSlotIndex = focusSlotIndex,
            focusLineIndex = safeFocusIndex,
            backCount = 5,
            aheadCount = 2
        )
    }

    val windowWordLines = remember(
        lyrics,
        trackSlots,
        paint,
        showRuby,
        showPronunciation,
        pronunciationAligned,
        pronunciationBelow,
        fauxWordTimingEnabled
    ) {
        trackSlots.mapNotNull { slot ->
            val line = lyrics.getOrNull(slot.displayLineIndex) ?: return@mapNotNull null
            val nextLine = lyrics.getOrNull(slot.displayLineIndex + 1)
            val wordLine = buildPosterWordLine(
                line = line,
                nextLine = nextLine,
                paint = paint,
                config = VocalRenderConfig(
                    fauxWordTimingEnabled = fauxWordTimingEnabled,
                    showRuby = slot.isFocus && showRuby,
                    showPronunciation = slot.isFocus && showPronunciation,
                    alignPronunciation = slot.isFocus && pronunciationAligned
                ),
                grouping = PosterWordGrouping.FLOW,
                pronunciationBelow = pronunciationBelow
            )
            slot to wordLine
        }
    }

    val window = remember(
        windowWordLines,
        focusSlotIndex,
        paint,
        viewport.width,
        viewport.height,
        fontPx
    ) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val wheelX = w * 0.30f
        val radius = minOf(h * 0.62f, w * 0.42f)
        val arc = radius * 0.96f
        windowWordLines.map { (slot, wordLine) ->
            val fittedRimText = if (slot.isFocus) {
                PosterFittedText(
                    text = wordLine.source.text,
                    scale = 1f,
                    widthPx = wordLine.totalWidthPx
                )
            } else {
                val maxLocalRimWidth = if (w > 0f && h > 0f) {
                    val delta = (slot.slotIndex - focusSlotIndex).toFloat()
                    val angleDeg = (delta * 24f).coerceIn(-120f, 120f)
                    val angle = angleDeg * PI.toFloat() / 180f
                    val atX = wheelX + cos(angle) * arc
                    val depth = (1f - abs(delta) / 6.5f).coerceIn(0.08f, 1f)
                    val rimScale = 0.30f + depth * 0.30f
                    val edgeMargin = maxOf(w * 0.03f, 24f).coerceAtMost(w * 0.2f)
                    val maxRimVisualWidth = (w - atX - edgeMargin).coerceAtLeast(fontPx * 2.5f)
                    maxRimVisualWidth / rimScale.coerceAtLeast(0.1f)
                } else {
                    0f
                }
                fitPosterTextMeasured(
                    text = wordLine.source.text,
                    paint = paint,
                    maxWidthPx = maxLocalRimWidth,
                    minFitScale = 0.78f
                )
            }
            PendoloWindowEntry(slot = slot, wordLine = wordLine, fittedRimText = fittedRimText)
        }
    }

    val fittedFallbackTitle = remember(fallbackTitle, paint, viewport.width) {
        fitPosterTextMeasured(
            text = fallbackTitle,
            paint = paint,
            maxWidthPx = viewport.width * 0.7f,
            minFitScale = 0.25f
        )
    }

    val activeEntry = window.firstOrNull { it.slot.isFocus }
    LaunchedEffect(focusSlotIndex) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val newRawWorldCameraX = if (activeEntry != null && w > 0f && h > 0f) {
            computePendoloWorldCameraX(
                wordLine = activeEntry.wordLine,
                canvasWidth = w,
                canvasHeight = h,
                fontPx = fontPx,
                positionMs = position.value
            )
        } else {
            0f
        }
        val prevSlot = cameraHolder.lastSlotIndex
        cameraHolder.lastSlotIndex = focusSlotIndex
        cameraHolder.currentRawCameraX = newRawWorldCameraX
        if (prevSlot == Int.MIN_VALUE || abs(focusSlotIndex - prevSlot) > 4) {
            cameraBiasX.snapTo(0f)
        } else {
            val delta = cameraHolder.currentWorldCameraX - newRawWorldCameraX
            cameraBiasX.snapTo(delta)
            cameraBiasX.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 450)
            )
        }
    }
    val focusTranslation = activeEntry?.wordLine?.source?.translation?.trim()
        ?.takeIf { showTranslation && it.isNotBlank() }
    val hasSecondaryBelow = activeEntry?.wordLine?.separatePronunciation != null || focusTranslation != null
    val belowPushFactor by animateFloatAsState(
        targetValue = if (hasSecondaryBelow) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "posterPendoloBelowPush"
    )
    val fittedFocusTranslation = remember(
        focusTranslation,
        activeEntry,
        auxPaint,
        viewport.width,
        viewport.height,
        fontPx
    ) {
        focusTranslation?.let { trans ->
            val w = viewport.width.toFloat()
            val h = viewport.height.toFloat()
            val maxLocalFocusW = if (w > 0f && h > 0f && activeEntry != null) {
                val edgeMargin = maxOf(w * 0.03f, 24f).coerceAtMost(w * 0.2f)
                val wheelX = w * 0.30f
                val radius = minOf(h * 0.62f, w * 0.42f)
                val needleTipX = wheelX + radius * 0.88f
                val focusZoneLeft = needleTipX + maxOf(radius * 0.04f, w * 0.015f)
                val focusZoneRight = (w - edgeMargin).coerceAtLeast(focusZoneLeft + 1f)
                val availableFocusWidth = (focusZoneRight - focusZoneLeft).coerceAtLeast(fontPx * 3f)
                val fitScale = (availableFocusWidth / activeEntry.wordLine.totalWidthPx.coerceAtLeast(1f))
                    .coerceIn(0.82f, 1f)
                (availableFocusWidth / fitScale.coerceAtLeast(0.1f)).coerceAtLeast(1f)
            } else {
                0f
            }
            fitPosterTextMeasured(
                text = trans,
                paint = auxPaint,
                maxWidthPx = maxLocalFocusW,
                minFitScale = 0.82f
            )
        }
    }

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val t = seconds.value
            val w = size.width
            val h = size.height
            val tint = Color(0xFFB9CDEB)
            drawRect(Color(0xFF0A0E1A))
            val active = activeEntry
            val rawWorldCameraX = if (active == null) {
                0f
            } else {
                computePendoloWorldCameraX(
                    wordLine = active.wordLine,
                    canvasWidth = w,
                    canvasHeight = h,
                    fontPx = fontPx,
                    positionMs = position.value
                )
            }
            val effectiveBiasX = if (cameraHolder.lastSlotIndex != focusSlotIndex) {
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
            cameraHolder.currentWorldCameraX = worldCameraX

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
            // Escapement: the train creeps, then lands a short visible tick each beat.
            val beat = (t % 1.7f) / 1.7f
            val wheelDeg = t * 1.1f + beat * beat * (3f - 2f * beat) * 0.45f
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
            // The needle always holds at three o'clock pointing toward the focused line's left edge.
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
            if (active == null) {
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL
                paint.color = Color.White.copy(alpha = posterEffectiveOpacity(0.8f, focusIllumination)).toArgb()
                native.save()
                native.translate(w / 2f, h / 2f)
                native.scale(fittedFallbackTitle.scale, fittedFallbackTitle.scale)
                native.drawText(fittedFallbackTitle.text, -fittedFallbackTitle.widthPx / 2f, 0f, paint)
                native.restore()
            } else {
                val activeWordLine = active.wordLine
                val baseline = -(activeWordLine.bodyAscentPx + activeWordLine.bodyDescentPx) / 2f
                val currentFocusPos = animatedFocusPos.value

                window.forEach { entry ->
                    val qPos = entry.slot.slotIndex
                    val lineIndex = entry.slot.displayLineIndex
                    val wordLine = entry.wordLine
                    val offset = qPos - currentFocusPos
                    val focusBlend = smooth((1f - abs(offset)).coerceIn(0f, 1f))
                    val arc = radius * 0.96f
                    val belowPushDeg = if (offset > 0f) 9f * belowPushFactor * minOf(offset, 1f) else 0f
                    val angleDeg = (offset * 24f + belowPushDeg).coerceIn(-120f, 120f)
                    val rimFade = smooth(((105f - abs(angleDeg)) / 25f).coerceIn(0f, 1f))
                    if (rimFade <= 0.001f && !entry.slot.isFocus) return@forEach

                    val angle = angleDeg * PI.toFloat() / 180f
                    val at = wheel + Offset(cos(angle) * arc, sin(angle) * arc)
                    val depth = (1f - abs(offset) / 6.5f).coerceIn(0.08f, 1f)
                    val rimScale = 0.30f + depth * 0.30f
                    val drawX = at.x + (focusZoneLeft - at.x) * focusBlend
                    val drawY = at.y + (wheel.y - at.y) * focusBlend
                    val rotDeg = angleDeg * 0.85f * (1f - focusBlend)
                    val targetFocusFit = (availableFocusWidth / wordLine.totalWidthPx.coerceAtLeast(1f))
                        .coerceIn(0.82f, 1f)
                    val scale = rimScale + (targetFocusFit - rimScale) * focusBlend

                    if (entry.slot.isFocus) {
                        val rimBaseAlpha = (0.16f + depth * 0.44f) * (if (offset < 0f) 1f else 0.8f) * rimFade
                        val targetFocusOpacity = posterEffectiveOpacity(1f, focusIllumination)
                        val focusOpacity = rimBaseAlpha + (targetFocusOpacity - rimBaseAlpha) * focusBlend
                        val focusGlow = posterEffectiveGlow(fontPx * 0.06f * focusBlend, focusIllumination)

                        val clipTop = baseline + wordLine.bodyAscentPx - wordLine.maxTopAnnotationHeightPx - fontPx * 0.25f
                        val clipBottom = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx + fontPx * 0.25f
                        val localScreenLeft = (edgeMargin - drawX) / scale.coerceAtLeast(0.1f)
                        val localScreenRight = (w - edgeMargin - drawX) / scale.coerceAtLeast(0.1f)
                        val localSpan = (localScreenRight - localScreenLeft).coerceAtLeast(1f)
                        val maxFade = minOf(localSpan * 0.12f, fontPx * 1.1f)
                        val fadeLeft = if (localScreenLeft > 1f) minOf(maxFade, localScreenLeft) else 0f
                        val fadeRight = if (wordLine.totalWidthPx - localScreenRight > 1f) {
                            minOf(maxFade, wordLine.totalWidthPx - localScreenRight)
                        } else {
                            0f
                        }

                        native.save()
                        native.translate(drawX, drawY)
                        native.rotate(rotDeg)
                        native.scale(scale, scale)

                        if (fadeLeft > 0.5f || fadeRight > 0.5f) {
                            drawHorizontalViewportWithEdgeFade(
                                canvas = native,
                                paint = paint,
                                viewportLeft = localScreenLeft,
                                viewportRight = localScreenRight,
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
                                        x = wordLine.blockOffsetsX[idx],
                                        baselineY = baseline,
                                        positionMs = position.value,
                                        color = Color.White,
                                        unlit = 0.38f,
                                        opacity = focusOpacity,
                                        glow = focusGlow,
                                        drawAnnotations = true
                                    )
                                }
                            }
                        } else {
                            wordLine.blocks.forEachIndexed { idx, block ->
                                drawPosterWordBlock(
                                    canvas = native,
                                    paint = paint,
                                    block = block,
                                    x = wordLine.blockOffsetsX[idx],
                                    baselineY = baseline,
                                    positionMs = position.value,
                                    color = Color.White,
                                    unlit = 0.38f,
                                    opacity = focusOpacity,
                                    glow = focusGlow,
                                    drawAnnotations = true
                                )
                            }
                        }

                        val bodyBottom = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx
                        val sepPron = wordLine.separatePronunciation
                        val sepBaselineY = if (sepPron != null) {
                            val maxSepLocalW = (availableFocusWidth / scale.coerceAtLeast(0.1f)).coerceAtLeast(1f)
                            val sepCenterX = minOf(
                                maxOf(minOf(wordLine.totalWidthPx, maxSepLocalW), minOf(sepPron.totalWidthPx, maxSepLocalW)),
                                maxSepLocalW
                            ) / 2f
                            val sepY = bodyBottom + fontPx * 0.36f - sepPron.ascentPx
                            drawPosterSeparatePronunciation(
                                canvas = native,
                                paint = paint,
                                pronunciation = sepPron,
                                prepared = wordLine.prepared,
                                centerX = sepCenterX,
                                baselineY = sepY,
                                maxWidthPx = maxSepLocalW,
                                positionMs = position.value,
                                color = tint,
                                unlit = 0.42f,
                                opacity = posterEffectiveOpacity(focusBlend, focusIllumination),
                                litAlpha = 0.88f,
                                staticAlpha = 0.62f
                            )
                            sepY + sepPron.descentPx
                        } else {
                            bodyBottom
                        }

                        if (fittedFocusTranslation != null) {
                            auxPaint.clearShadowLayer()
                            auxPaint.style = Paint.Style.FILL
                            auxPaint.textSize = (fontPx * 0.42f).coerceAtLeast(1f)
                            val transY = if (sepPron != null) {
                                sepBaselineY + fontPx * 0.44f
                            } else {
                                bodyBottom + fontPx * 0.62f
                            }
                            auxPaint.color = tint.copy(alpha = posterEffectiveOpacity(0.66f * focusBlend, focusIllumination)).toArgb()
                            native.save()
                            native.translate(0f, transY)
                            if (fittedFocusTranslation.scale < 1f) {
                                native.scale(fittedFocusTranslation.scale, fittedFocusTranslation.scale)
                            }
                            native.drawText(fittedFocusTranslation.text, 0f, 0f, auxPaint)
                            native.restore()
                        }

                        native.restore()
                    } else {
                        val baseAlpha = (0.16f + depth * 0.44f) * (if (offset < 0f) 1f else 0.8f) * rimFade
                        val isOverlappingPrimary = lineIndex in queueState.overlappingPrimaryIndices
                        val alpha = if (isOverlappingPrimary) {
                            (maxOf(baseAlpha, 0.86f) * rimFade).coerceIn(0f, 1f)
                        } else {
                            (baseAlpha + (0.9f - baseAlpha) * focusBlend).coerceIn(0f, 1f)
                        }

                        if (isOverlappingPrimary && wordLine.totalWidthPx > 0f) {
                            val vp = computePendoloLineViewport(
                                wordLine = wordLine,
                                anchorScreenX = drawX,
                                baseScale = scale,
                                canvasWidth = w,
                                fontPx = fontPx,
                                positionMs = position.value
                            )
                            val effectiveScale = scale * vp.fitScale
                            val clipTop = baseline + wordLine.bodyAscentPx - fontPx * 0.2f
                            val clipBottom = baseline + wordLine.bodyDescentPx + fontPx * 0.2f
                            native.save()
                            native.translate(vp.screenLeft, drawY)
                            native.rotate(rotDeg)
                            native.scale(effectiveScale, effectiveScale)
                            drawHorizontalViewportWithEdgeFade(
                                canvas = native,
                                paint = paint,
                                viewportLeft = 0f,
                                viewportRight = vp.localViewportWidth,
                                viewportTop = clipTop,
                                viewportBottom = clipBottom,
                                fadeLeftPx = vp.fadeLeftPx,
                                fadeRightPx = vp.fadeRightPx
                            ) {
                                wordLine.blocks.forEachIndexed { idx, block ->
                                    drawPosterWordBlock(
                                        canvas = native,
                                        paint = paint,
                                        block = block,
                                        x = vp.cameraOffsetX + wordLine.blockOffsetsX[idx],
                                        baselineY = baseline,
                                        positionMs = position.value,
                                        color = Color.White,
                                        unlit = 0.42f,
                                        opacity = alpha,
                                        glow = fontPx * 0.05f,
                                        drawAnnotations = false
                                    )
                                }
                            }
                            native.restore()
                        } else {
                            native.save()
                            native.translate(drawX, drawY)
                            native.rotate(rotDeg)
                            native.scale(scale, scale)

                            if (focusBlend > 0.02f) {
                                // Leaving focus line stays left-aligned and fades/clips at screen edges rather than snapping to ellipsized rim text.
                                val localScreenLeft = (edgeMargin - drawX) / scale.coerceAtLeast(0.1f)
                                val localScreenRight = (w - edgeMargin - drawX) / scale.coerceAtLeast(0.1f)
                                val localSpan = (localScreenRight - localScreenLeft).coerceAtLeast(1f)
                                val maxFade = minOf(localSpan * 0.12f, fontPx * 1.1f)
                                val fadeLeft = if (localScreenLeft > 1f) minOf(maxFade, localScreenLeft) else 0f
                                val fadeRight = if (wordLine.totalWidthPx - localScreenRight > 1f) {
                                    minOf(maxFade, wordLine.totalWidthPx - localScreenRight)
                                } else {
                                    0f
                                }
                                val clipTop = baseline + wordLine.bodyAscentPx - fontPx * 0.2f
                                val clipBottom = baseline + wordLine.bodyDescentPx + fontPx * 0.2f
                                val blockColor = lerp(tint, Color.White, focusBlend)
                                val renderBlocks = {
                                    wordLine.blocks.forEachIndexed { idx, block ->
                                        drawPosterWordBlock(
                                            canvas = native,
                                            paint = paint,
                                            block = block,
                                            x = wordLine.blockOffsetsX[idx],
                                            baselineY = baseline,
                                            positionMs = position.value,
                                            color = blockColor,
                                            unlit = 0.42f,
                                            opacity = alpha,
                                            glow = 0f,
                                            drawAnnotations = false
                                        )
                                    }
                                }
                                if (fadeLeft > 0.5f || fadeRight > 0.5f) {
                                    drawHorizontalViewportWithEdgeFade(
                                        canvas = native,
                                        paint = paint,
                                        viewportLeft = localScreenLeft,
                                        viewportRight = localScreenRight,
                                        viewportTop = clipTop,
                                        viewportBottom = clipBottom,
                                        fadeLeftPx = fadeLeft,
                                        fadeRightPx = fadeRight,
                                        block = renderBlocks
                                    )
                                } else {
                                    renderBlocks()
                                }
                            } else {
                                paint.clearShadowLayer()
                                paint.style = Paint.Style.FILL
                                paint.color = lerp(tint, Color.White, focusBlend).copy(alpha = alpha).toArgb()
                                native.save()
                                if (entry.fittedRimText.scale < 1f) {
                                    native.scale(entry.fittedRimText.scale, entry.fittedRimText.scale)
                                }
                                native.drawText(
                                    entry.fittedRimText.text,
                                    0f,
                                    baseline,
                                    paint
                                )
                                native.restore()
                            }
                            native.restore()
                        }
                    }
                }
            }
        }
    }
}

internal data class PendoloLineViewport(
    val screenLeft: Float,
    val screenRight: Float,
    val viewportWidth: Float,
    val fitScale: Float,
    val localViewportWidth: Float,
    val cameraOffsetX: Float,
    val fadeLeftPx: Float,
    val fadeRightPx: Float
)

internal fun computePendoloWorldCameraX(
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
    val focusX = posterLineFocusX(
        line = wordLine,
        positionMs = positionMs,
        viewportWidth = availableFocusWidth / fitScale,
        holdFraction = holdFraction
    )
    val frontierScreenX = focusZoneBaseLeft + focusX * fitScale
    val maxPan = -((focusZoneBaseLeft + scaledWidth) - (canvasWidth - edgeMargin)).coerceAtLeast(0f)
    return (followThresholdX - frontierScreenX).coerceIn(maxPan, 0f)
}

internal fun computePendoloLineViewport(
    wordLine: PosterWordLine,
    anchorScreenX: Float,
    baseScale: Float,
    canvasWidth: Float,
    fontPx: Float,
    positionMs: Long,
    minFitScale: Float = 0.78f
): PendoloLineViewport {
    if (canvasWidth <= 0f) {
        return PendoloLineViewport(0f, 0f, 0f, 1f, 1f, 0f, 0f, 0f)
    }
    val edgeMargin = maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f)
    val screenRight = (canvasWidth - edgeMargin).coerceAtLeast(edgeMargin + 1f)
    val minViewportW = minOf(screenRight - edgeMargin, maxOf(fontPx * 4f, canvasWidth * 0.28f))
    val maxScreenLeft = (screenRight - minViewportW).coerceAtLeast(edgeMargin)
    val screenLeft = anchorScreenX.coerceIn(edgeMargin, maxScreenLeft)
    val viewportWidth = (screenRight - screenLeft).coerceAtLeast(1f)
    val safeBaseScale = baseScale.coerceAtLeast(0.1f)
    val availableLocalW = viewportWidth / safeBaseScale
    val fitScale = if (wordLine.totalWidthPx > 0f) {
        (availableLocalW / wordLine.totalWidthPx).coerceIn(minFitScale.coerceIn(0.1f, 1f), 1f)
    } else {
        1f
    }
    val localViewportWidth = (availableLocalW / fitScale.coerceAtLeast(0.1f)).coerceAtLeast(1f)
    val cameraOffsetX = posterHorizontalCameraOffset(
        line = wordLine,
        positionMs = positionMs,
        viewportWidth = localViewportWidth,
        anchorAlignment = 0f
    )
    val overflow = (wordLine.totalWidthPx - localViewportWidth).coerceAtLeast(0f)
    val maxFade = minOf(localViewportWidth * 0.12f, fontPx * 1.1f)
    val fadeLeftPx = if (overflow > 0f && cameraOffsetX < -1f) minOf(maxFade, -cameraOffsetX) else 0f
    val fadeRightPx = if (overflow > 0f && overflow + cameraOffsetX > 1f) {
        minOf(maxFade, overflow + cameraOffsetX)
    } else {
        0f
    }
    return PendoloLineViewport(
        screenLeft = screenLeft,
        screenRight = screenRight,
        viewportWidth = viewportWidth,
        fitScale = fitScale,
        localViewportWidth = localViewportWidth,
        cameraOffsetX = cameraOffsetX,
        fadeLeftPx = fadeLeftPx,
        fadeRightPx = fadeRightPx
    )
}

private class PendoloCameraHolder {
    var lastSlotIndex: Int = Int.MIN_VALUE
    var drawnSlotIndex: Int = Int.MIN_VALUE
    var currentRawCameraX: Float = 0f
    var currentWorldCameraX: Float = 0f
}

private data class PendoloWindowEntry(
    val slot: PosterTrackSlot,
    val wordLine: PosterWordLine,
    val fittedRimText: PosterFittedText
)
