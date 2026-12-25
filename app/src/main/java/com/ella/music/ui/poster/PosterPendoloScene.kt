package com.ella.music.ui.poster

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
                    val maxRimVisualWidth = (w - atX - maxOf(w * 0.03f, 24f))
                        .coerceAtLeast(fontPx * 2.5f)
                        .coerceAtMost(w * 0.44f)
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
    val focusTranslation = activeEntry?.wordLine?.source?.translation?.trim()
        ?.takeIf { showTranslation && it.isNotBlank() }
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
                val wheelX = w * 0.30f
                val radius = minOf(h * 0.62f, w * 0.42f)
                val needleTipX = wheelX + radius * 0.88f
                val focusZoneLeft = needleTipX + maxOf(radius * 0.04f, w * 0.015f)
                val focusZoneRight = w - maxOf(w * 0.03f, 24f)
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
            stars.forEachIndexed { i, s ->
                val twinkle = (sin(t * (0.35f + s.third * 0.7f) + i * 1.3f) + 1f) / 2f
                drawCircle(
                    tint.copy(alpha = 0.05f + 0.14f * twinkle),
                    0.8f + s.third * 1.6f,
                    Offset(s.first * w, s.second * h)
                )
            }
            val wheel = Offset(w * 0.30f, h * 0.50f)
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

            val focusZoneLeft = needleTipX + maxOf(radius * 0.04f, w * 0.015f)
            val focusZoneRight = w - maxOf(w * 0.03f, 24f)
            val availableFocusWidth = (focusZoneRight - focusZoneLeft).coerceAtLeast(fontPx * 3f)

            val native = drawContext.canvas.nativeCanvas
            val active = activeEntry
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
                val settle = smooth(((position.value - activeWordLine.prepared.timeMs) / 650f).coerceIn(0f, 1f))
                val animatedFocusPos = focusSlotIndex - (1f - settle)
                val hasSecondaryBelow = activeWordLine.separatePronunciation != null || focusTranslation != null

                window.forEach { entry ->
                    val qPos = entry.slot.slotIndex
                    val lineIndex = entry.slot.displayLineIndex
                    val wordLine = entry.wordLine
                    val offset = qPos - animatedFocusPos
                    val arc = radius * 0.96f
                    val belowPushDeg = if (offset > 0f && hasSecondaryBelow) 9f * minOf(offset, 1f) else 0f
                    val angleDeg = (offset * 24f + belowPushDeg).coerceIn(-120f, 120f)
                    val angle = angleDeg * PI.toFloat() / 180f
                    val at = wheel + Offset(cos(angle) * arc, sin(angle) * arc)
                    val depth = (1f - abs(offset) / 6.5f).coerceIn(0.08f, 1f)
                    val rimScale = 0.30f + depth * 0.30f

                    if (entry.slot.isFocus) {
                        val k = (1f - offset).coerceIn(0f, 1f)
                        val fitScale = (availableFocusWidth / wordLine.totalWidthPx.coerceAtLeast(1f))
                            .coerceIn(0.82f, 1f)
                        val scale = rimScale + (fitScale - rimScale) * k
                        val localViewportWidth = (availableFocusWidth / scale.coerceAtLeast(0.1f)).coerceAtLeast(1f)
                        val cameraX = posterHorizontalCameraOffset(
                            line = wordLine,
                            positionMs = position.value,
                            viewportWidth = localViewportWidth,
                            anchorAlignment = 0f
                        )
                        val overflow = (wordLine.totalWidthPx - localViewportWidth).coerceAtLeast(0f)

                        native.save()
                        native.translate(
                            at.x + (focusZoneLeft - at.x) * k,
                            at.y + (wheel.y - at.y) * k
                        )
                        native.rotate(angleDeg * 0.85f * offset)
                        native.scale(scale, scale)

                        val maxFade = minOf(localViewportWidth * 0.10f, fontPx * 1.1f)
                        val fadeLeft = if (overflow > 0f && cameraX < -1f) minOf(maxFade, -cameraX) else 0f
                        val fadeRight = if (overflow > 0f && overflow + cameraX > 1f) {
                            minOf(maxFade, overflow + cameraX)
                        } else {
                            0f
                        }
                        val clipTop = baseline + wordLine.bodyAscentPx - wordLine.maxTopAnnotationHeightPx - fontPx * 0.25f
                        val clipBottom = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx + fontPx * 0.25f
                        val focusOpacity = posterEffectiveOpacity(1f, focusIllumination)
                        val focusGlow = posterEffectiveGlow(fontPx * 0.06f, focusIllumination)

                        drawHorizontalViewportWithEdgeFade(
                            canvas = native,
                            paint = paint,
                            viewportLeft = 0f,
                            viewportRight = localViewportWidth,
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
                                    x = cameraX + wordLine.blockOffsetsX[idx],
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
                            val sepCenterX = minOf(
                                maxOf(minOf(wordLine.totalWidthPx, localViewportWidth) / 2f, minOf(sepPron.totalWidthPx, localViewportWidth) / 2f),
                                localViewportWidth / 2f
                            )
                            val sepY = bodyBottom + fontPx * 0.36f - sepPron.ascentPx
                            drawPosterSeparatePronunciation(
                                canvas = native,
                                paint = paint,
                                pronunciation = sepPron,
                                prepared = wordLine.prepared,
                                centerX = sepCenterX,
                                baselineY = sepY,
                                maxWidthPx = localViewportWidth,
                                positionMs = position.value,
                                color = tint,
                                unlit = 0.42f,
                                opacity = posterEffectiveOpacity(k, focusIllumination),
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
                            auxPaint.color = tint.copy(alpha = posterEffectiveOpacity(0.66f * k, focusIllumination)).toArgb()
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
                        val kOut = if (offset < 0f) (offset + 1f).coerceIn(0f, 1f) else 0f
                        val baseAlpha = (0.16f + depth * 0.44f) * if (offset < 0) 1f else 0.8f
                        val isOverlappingPrimary = lineIndex in queueState.overlappingPrimaryIndices
                        val alpha = if (isOverlappingPrimary) {
                            maxOf(baseAlpha, 0.86f)
                        } else {
                            (baseAlpha + (0.9f - baseAlpha) * kOut).coerceIn(0f, 1f)
                        }
                        val scale = rimScale + (1f - rimScale) * kOut
                        val maxRimVisualWidth = (w - at.x - maxOf(w * 0.03f, 24f))
                            .coerceAtLeast(fontPx * 2.5f)
                            .coerceAtMost(w * 0.44f)
                        val maxLocalRimWidth = maxRimVisualWidth / scale.coerceAtLeast(0.1f)

                        native.save()
                        native.translate(
                            at.x + (focusZoneLeft - at.x) * kOut,
                            at.y + (wheel.y - at.y) * kOut
                        )
                        native.rotate(angleDeg * 0.85f * (1f - kOut))
                        native.scale(scale, scale)

                        if (isOverlappingPrimary && wordLine.totalWidthPx > 0f) {
                            val rimFit = (maxLocalRimWidth / wordLine.totalWidthPx).coerceIn(0.65f, 1f)
                            native.save()
                            if (rimFit < 1f) native.scale(rimFit, rimFit)
                            val startX = -wordLine.totalWidthPx / 2f
                            wordLine.blocks.forEachIndexed { idx, block ->
                                drawPosterWordBlock(
                                    canvas = native,
                                    paint = paint,
                                    block = block,
                                    x = startX + wordLine.blockOffsetsX[idx],
                                    baselineY = baseline,
                                    positionMs = position.value,
                                    color = Color.White,
                                    unlit = 0.42f,
                                    opacity = alpha,
                                    glow = fontPx * 0.05f,
                                    drawAnnotations = false
                                )
                            }
                            native.restore()
                        } else {
                            paint.clearShadowLayer()
                            paint.style = Paint.Style.FILL
                            paint.color = lerp(tint, Color.White, kOut).copy(alpha = alpha).toArgb()
                            native.save()
                            if (entry.fittedRimText.scale < 1f) {
                                native.scale(entry.fittedRimText.scale, entry.fittedRimText.scale)
                            }
                            native.drawText(
                                entry.fittedRimText.text,
                                -entry.fittedRimText.widthPx / 2f,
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

private data class PendoloWindowEntry(
    val slot: PosterTrackSlot,
    val wordLine: PosterWordLine,
    val fittedRimText: PosterFittedText
)
