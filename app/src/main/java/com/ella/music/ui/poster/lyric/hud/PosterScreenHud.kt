package com.ella.music.ui.poster.lyric.hud

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.LyricWordFocusScrollSpec
import com.ella.music.ui.player.PreparedVocalRenderModel
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterSeparatePronunciation
import com.ella.music.ui.poster.lyric.core.PosterStageInsets
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PosterWordLine
import com.ella.music.ui.poster.lyric.core.PosterWordLineCache
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.computeEdgeFadePx
import com.ella.music.ui.poster.lyric.core.drawHorizontalViewportWithEdgeFade
import com.ella.music.ui.poster.lyric.core.drawLitTextRun
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.posterHorizontalCameraOffset
import com.ella.music.ui.poster.lyric.core.posterTimingProgress
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.abs

private class RetainedTopOverlapHolder {
    var wordLine: PosterWordLine? = null
}

private data class TopOverlapCacheKey(
    val lineIndex: Int,
    val line: LyricLine,
    val nextLine: LyricLine?
)

private data class BottomCompanionPayload(
    val focusIndex: Int,
    val wordLine: PosterWordLine?,
    val translation: String?
)

internal data class ClockCompanionHudLayout(
    val anchorX: Float,
    val availableWidth: Float,
    val topY: Float
)

/**
 * Computes the screen-space anchor and full available width for the Clock scene's
 * separate pronunciation and translation rows below the focused lyric.
 */
internal fun computeClockCompanionHudLayout(
    focusZoneScreenLeft: Float,
    wheelCenterY: Float,
    focusBodyBottomLocal: Float,
    focusScale: Float,
    canvasWidth: Float,
    fontPx: Float
): ClockCompanionHudLayout {
    if (canvasWidth <= 0f) {
        return ClockCompanionHudLayout(anchorX = 0f, availableWidth = 0f, topY = wheelCenterY)
    }
    val edgeMargin = maxOf(canvasWidth * 0.03f, 24f).coerceAtMost(canvasWidth * 0.2f)
    val minWidth = (fontPx * 3f).coerceAtLeast(1f)
    val maxAnchor = (canvasWidth - edgeMargin - minWidth).coerceAtLeast(edgeMargin)
    val anchorX = maxOf(focusZoneScreenLeft, edgeMargin).coerceAtMost(maxAnchor)
    val availableWidth = (canvasWidth - edgeMargin - anchorX).coerceAtLeast(minWidth)
    val topY = wheelCenterY + focusBodyBottomLocal * focusScale
    return ClockCompanionHudLayout(
        anchorX = anchorX,
        availableWidth = availableWidth,
        topY = topY
    )
}

/**
 * Draws the previous overlapping primary line inside the top safe band declared by [stageInsets].
 */
internal fun DrawScope.drawPosterTopOverlapHud(
    wordLine: PosterWordLine?,
    paint: Paint,
    stageInsets: PosterStageInsets,
    positionMs: Long,
    alpha: Float
) {
    if (wordLine == null || alpha <= 0.001f || wordLine.totalWidthPx <= 0f) return
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val fontPx = paint.textSize.coerceAtLeast(1f)
    val horizontalFrac = stageInsets.horizontalFraction.coerceIn(0.04f, 0.25f)
    val maxPrevWidth = (w * (1f - horizontalFrac * 2f)).coerceAtLeast(fontPx * 3f)
    val prevFit = (maxPrevWidth / wordLine.totalWidthPx.coerceAtLeast(1f)).coerceIn(0.78f, 1f)
    val prevViewport = maxPrevWidth / prevFit
    val prevCamX = posterHorizontalCameraOffset(
        line = wordLine,
        positionMs = positionMs,
        viewportWidth = prevViewport,
        anchorAlignment = 0.5f
    )
    val overflowLeft = (-prevCamX).coerceAtLeast(0f)
    val overflowRight = (wordLine.totalWidthPx - prevViewport + prevCamX).coerceAtLeast(0f)
    val (fadeLeft, fadeRight) = computeEdgeFadePx(
        viewportWidthPx = prevViewport,
        overflowLeftPx = overflowLeft,
        overflowRightPx = overflowRight,
        fontPx = fontPx,
        screenScale = prevFit
    )

    val topEdgeY = h * stageInsets.topFraction.coerceIn(0.02f, 0.25f)
    val baselineY = topEdgeY - wordLine.bodyAscentPx * prevFit
    val prevStartX = -prevViewport / 2f + prevCamX
    val native = drawContext.canvas.nativeCanvas

    native.save()
    native.translate(w / 2f, baselineY)
    if (prevFit < 1f) native.scale(prevFit, prevFit)
    drawHorizontalViewportWithEdgeFade(
        canvas = native,
        paint = paint,
        viewportLeft = -prevViewport / 2f,
        viewportRight = prevViewport / 2f,
        viewportTop = wordLine.bodyAscentPx - fontPx * 0.2f,
        viewportBottom = wordLine.bodyDescentPx + fontPx * 0.2f,
        fadeLeftPx = fadeLeft,
        fadeRightPx = fadeRight
    ) {
        wordLine.blocks.forEachIndexed { idx, block ->
            drawPosterWordBlock(
                canvas = native,
                paint = paint,
                block = block,
                x = prevStartX + wordLine.blockOffsetsX[idx],
                baselineY = 0f,
                positionMs = positionMs,
                color = Color.White,
                unlit = 0.45f,
                opacity = (0.90f * alpha).coerceIn(0f, 1f),
                glow = fontPx * 0.06f,
                drawAnnotations = false
            )
        }
    }
    native.restore()
}

/**
 * Canvas overlay displaying the previous overlapping primary line inside [stageInsets]'s top band
 * with a 250ms fade-in/out while retaining the last non-null line in a non-state holder during fade-out.
 */
@Composable
internal fun PosterTopOverlapHud(
    lyrics: List<LyricLine>,
    overlappingPrevIndex: Int?,
    stageInsets: PosterStageInsets,
    position: State<Long>,
    fontFamily: FontFamily?,
    fontScale: Float,
    fauxWordTimingEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val resolvedTypeface by LocalFontFamilyResolver.current.resolve(fontFamily, FontWeight.SemiBold)
    val density = LocalDensity.current
    val prevFontPx = with(density) { (15.sp * fontScale).toPx() }.coerceAtLeast(1f)
    val prevPaint = remember(resolvedTypeface, prevFontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = prevFontPx
            textAlign = Paint.Align.LEFT
        }
    }
    val cache = remember(lyrics, prevPaint, fauxWordTimingEnabled) {
        PosterWordLineCache(maxEntries = 12)
    }
    val currentWordLine = remember(lyrics, overlappingPrevIndex, cache, prevPaint, fauxWordTimingEnabled) {
        val idx = overlappingPrevIndex ?: return@remember null
        val line = lyrics.getOrNull(idx) ?: return@remember null
        val nextLine = lyrics.getOrNull(idx + 1)
        cache.getOrBuild(TopOverlapCacheKey(idx, line, nextLine)) {
            buildPosterWordLine(
                line = line,
                nextLine = nextLine,
                paint = prevPaint,
                config = VocalRenderConfig(
                    fauxWordTimingEnabled = fauxWordTimingEnabled,
                    showRuby = false,
                    showPronunciation = false,
                    alignPronunciation = false
                ),
                grouping = PosterWordGrouping.FLOW
            )
        }
    }
    val retainedHolder = remember(lyrics) { RetainedTopOverlapHolder() }
    if (currentWordLine != null) {
        retainedHolder.wordLine = currentWordLine
    }
    val overlapAlpha by animateFloatAsState(
        targetValue = if (overlappingPrevIndex != null) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "posterTopOverlapHudAlpha"
    )
    val activeWordLine = currentWordLine
        ?: if (overlapAlpha > 0.001f) retainedHolder.wordLine else null

    Canvas(modifier.fillMaxSize()) {
        drawPosterTopOverlapHud(
            wordLine = activeWordLine,
            paint = prevPaint,
            stageInsets = stageInsets,
            positionMs = position.value,
            alpha = overlapAlpha
        )
    }
}

/**
 * Shared screen-space bottom companion HUD for Orbit, ColorField, Glow, and Sonnet.
 * Renders optional separate pronunciation (with horizontal camera pan and soft edge fade)
 * and translation with smooth 180ms crossfading across focus line switches.
 */
@Composable
internal fun PosterBottomCompanionHud(
    focusIndex: Int,
    wordLine: PosterWordLine?,
    translation: String?,
    showTranslation: Boolean,
    stageInsets: PosterStageInsets,
    position: State<Long>,
    illumination: Float,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily?,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val resolvedSepTypeface by LocalFontFamilyResolver.current.resolve(
        translationFontFamily ?: fontFamily,
        FontWeight.Normal
    )
    val density = LocalDensity.current
    val sepPronFontPx = with(density) { (13.sp * fontScale).toPx() }.coerceAtLeast(1f)
    val sepPronPaint = remember(resolvedSepTypeface, sepPronFontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedSepTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = sepPronFontPx
            textAlign = Paint.Align.LEFT
        }
    }
    val normalizedTranslation = translation?.trim()?.takeIf { showTranslation && it.isNotBlank() }
    val payload = BottomCompanionPayload(
        focusIndex = focusIndex,
        wordLine = wordLine,
        translation = normalizedTranslation
    )

    BoxWithConstraints(modifier.fillMaxSize()) {
        val bottomPaddingDp = with(density) {
            (constraints.maxHeight * stageInsets.bottomFraction.coerceIn(0f, 0.35f)).toDp()
        }
        val widthFraction = (1f - stageInsets.horizontalFraction.coerceIn(0.04f, 0.25f) * 2f)
            .coerceIn(0.4f, 0.92f)

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(widthFraction)
                .padding(bottom = bottomPaddingDp),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedContent(
                targetState = payload,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                },
                contentKey = { it.focusIndex },
                label = "posterBottomCompanionCrossfade"
            ) { target ->
                val activeWordLine = target.wordLine
                val sepPron = activeWordLine?.separatePronunciation
                val activeTrans = target.translation
                if (sepPron == null && activeTrans == null) {
                    Spacer(Modifier.height(0.dp))
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (sepPron != null) {
                            val sepRowHeightDp = with(density) { (sepPronFontPx * 1.38f).toDp() }
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(sepRowHeightDp)
                            ) {
                                val baseScale = (sepPronFontPx / sepPron.textSizePx.coerceAtLeast(1f))
                                    .coerceAtLeast(0.05f)
                                val maxFitScale = if (sepPron.totalWidthPx * baseScale > size.width && size.width > 0f) {
                                    (size.width / (sepPron.totalWidthPx * baseScale)).coerceIn(0.82f, 1f)
                                } else {
                                    1f
                                }
                                val approxHeight = sepPron.heightPx * baseScale * maxFitScale
                                val baselineY = (size.height - approxHeight) / 2f - sepPron.ascentPx * baseScale * maxFitScale
                                drawPosterSeparatePronunciationViewport(
                                    canvas = drawContext.canvas.nativeCanvas,
                                    paint = sepPronPaint,
                                    pronunciation = sepPron,
                                    prepared = activeWordLine.prepared,
                                    viewportLeft = 0f,
                                    baselineY = baselineY,
                                    viewportWidthPx = size.width,
                                    positionMs = position.value,
                                    color = Color.White,
                                    baseScale = baseScale,
                                    minFitScale = 0.82f,
                                    anchorAlignment = 0.5f,
                                    unlit = 0.42f,
                                    opacity = posterEffectiveOpacity(1f, illumination),
                                    litAlpha = 0.80f,
                                    staticAlpha = 0.52f
                                )
                            }
                        }
                        if (activeTrans != null) {
                            Text(
                                text = activeTrans,
                                color = Color.White.copy(alpha = posterEffectiveOpacity(0.58f, illumination)),
                                fontFamily = translationFontFamily ?: fontFamily,
                                fontSize = 16.sp * fontScale,
                                maxLines = 2,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

internal class ClockTranslationFitCache {
    internal data class Metrics(
        val text: String,
        val textSizePx: Float,
        val rawWidthPx: Float,
        val ascentPx: Float,
        val descentPx: Float
    )

    private var primary: Metrics? = null
    private var secondary: Metrics? = null

    fun measureOrGet(text: String, paint: Paint): Metrics {
        val size = paint.textSize
        primary?.let {
            if (it.text == text && abs(it.textSizePx - size) < 0.01f) {
                return it
            }
        }
        secondary?.let {
            if (it.text == text && abs(it.textSizePx - size) < 0.01f) {
                secondary = primary
                primary = it
                return it
            }
        }
        val fm = paint.fontMetrics
        val created = Metrics(
            text = text,
            textSizePx = size,
            rawWidthPx = paint.measureText(text),
            ascentPx = fm.ascent,
            descentPx = fm.descent
        )
        secondary = primary
        primary = created
        return created
    }

    fun clear() {
        primary = null
        secondary = null
    }
}

/**
 * Draws the Clock scene's screen-space companion rows (separate pronunciation + translation)
 * anchored inside `[layout.anchorX, layout.anchorX + layout.availableWidth]`.
 */
internal fun DrawScope.drawClockScreenCompanionHud(
    paint: Paint,
    auxPaint: Paint,
    wordLine: PosterWordLine?,
    translation: String?,
    layout: ClockCompanionHudLayout,
    positionMs: Long,
    fontPx: Float,
    focusScale: Float,
    tint: Color,
    companionAlpha: Float,
    illumination: Float,
    translationFitCache: ClockTranslationFitCache? = null
) {
    if (wordLine == null || companionAlpha <= 0.001f || layout.availableWidth <= 0f) return
    val effectiveAlpha = posterEffectiveOpacity(companionAlpha, illumination)
    if (effectiveAlpha <= 0.001f) return

    val native = drawContext.canvas.nativeCanvas
    val sepPron = wordLine.separatePronunciation
    var cursorY = layout.topY

    if (sepPron != null && sepPron.totalWidthPx > 0f) {
        val sepBaseScale = focusScale.coerceIn(0.82f, 1f)
        val sepTopGap = fontPx * 0.36f * sepBaseScale
        val rawScreenW = sepPron.totalWidthPx * sepBaseScale
        val previewFit = if (rawScreenW > layout.availableWidth) {
            (layout.availableWidth / rawScreenW).coerceIn(0.82f, 1f)
        } else {
            1f
        }
        val effectiveSepScale = sepBaseScale * previewFit
        val sepBaselineY = cursorY + sepTopGap - sepPron.ascentPx * effectiveSepScale
        val usedScale = drawPosterSeparatePronunciationViewport(
            canvas = native,
            paint = paint,
            pronunciation = sepPron,
            prepared = wordLine.prepared,
            viewportLeft = layout.anchorX,
            baselineY = sepBaselineY,
            viewportWidthPx = layout.availableWidth,
            positionMs = positionMs,
            color = tint,
            baseScale = sepBaseScale,
            minFitScale = 0.82f,
            anchorAlignment = 0f,
            unlit = 0.42f,
            opacity = effectiveAlpha,
            litAlpha = 0.88f,
            staticAlpha = 0.62f
        )
        cursorY = sepBaselineY + sepPron.descentPx * usedScale
    }

    val cleanTrans = translation?.trim()?.takeIf { it.isNotBlank() } ?: return
    auxPaint.clearShadowLayer()
    auxPaint.style = Paint.Style.FILL
    val transFontPx = (fontPx * 0.42f).coerceAtLeast(1f)
    auxPaint.textSize = transFontPx
    val metrics = if (translationFitCache != null) {
        translationFitCache.measureOrGet(cleanTrans, auxPaint)
    } else {
        val fm = auxPaint.fontMetrics
        ClockTranslationFitCache.Metrics(
            text = cleanTrans,
            textSizePx = transFontPx,
            rawWidthPx = auxPaint.measureText(cleanTrans),
            ascentPx = fm.ascent,
            descentPx = fm.descent
        )
    }
    val rawWidth = metrics.rawWidthPx
    if (rawWidth <= 0f) return
    val minFitScale = 0.82f
    val scale = if (rawWidth > layout.availableWidth) {
        (layout.availableWidth / rawWidth).coerceIn(minFitScale, 1f)
    } else {
        1f
    }

    val transGap = if (sepPron != null) fontPx * 0.16f else fontPx * 0.24f
    val transBaselineY = cursorY + transGap - metrics.ascentPx * scale
    auxPaint.color = tint.copy(alpha = (0.66f * effectiveAlpha).coerceIn(0f, 1f)).toArgb()

    val scaledWidth = rawWidth * scale
    native.save()
    native.translate(layout.anchorX, transBaselineY)
    if (scale < 1f) {
        native.scale(scale, scale)
    }
    if (scaledWidth > layout.availableWidth + 0.5f) {
        val localViewportW = (layout.availableWidth / scale).coerceAtLeast(1f)
        val overflowRight = (rawWidth - localViewportW).coerceAtLeast(0f)
        val (_, fadeRight) = computeEdgeFadePx(
            viewportWidthPx = localViewportW,
            overflowLeftPx = 0f,
            overflowRightPx = overflowRight,
            fontPx = transFontPx,
            screenScale = scale
        )
        drawHorizontalViewportWithEdgeFade(
            canvas = native,
            paint = auxPaint,
            viewportLeft = 0f,
            viewportRight = localViewportW,
            viewportTop = metrics.ascentPx - transFontPx * 0.2f,
            viewportBottom = metrics.descentPx + transFontPx * 0.2f,
            fadeLeftPx = 0f,
            fadeRightPx = fadeRight
        ) {
            native.drawText(cleanTrans, 0f, 0f, auxPaint)
        }
    } else {
        native.drawText(cleanTrans, 0f, 0f, auxPaint)
    }
    native.restore()
}

internal fun drawPosterSeparatePronunciationViewport(
    canvas: Canvas,
    paint: Paint,
    pronunciation: PosterSeparatePronunciation,
    prepared: PreparedVocalRenderModel,
    viewportLeft: Float,
    baselineY: Float,
    viewportWidthPx: Float,
    positionMs: Long,
    color: Color,
    baseScale: Float = 1f,
    minFitScale: Float = 0.82f,
    anchorAlignment: Float = 0.5f,
    unlit: Float = 0.42f,
    opacity: Float = 1f,
    litAlpha: Float = 0.80f,
    staticAlpha: Float = 0.52f,
    glow: Float = 0f,
    strokeOutlineColor: Color? = null,
    strokeOutlineWidthPx: Float = 0f,
    readabilityShadowColor: Color? = null,
    readabilityShadowRadiusPx: Float = 0f
): Float {
    val safeBase = baseScale.coerceAtLeast(0.05f)
    if (opacity <= 0.001f || pronunciation.totalWidthPx <= 0f || viewportWidthPx <= 0f) return safeBase

    val rawScreenWidth = pronunciation.totalWidthPx * safeBase
    val fitScale = if (rawScreenWidth > viewportWidthPx) {
        (viewportWidthPx / rawScreenWidth.coerceAtLeast(1f)).coerceIn(minFitScale.coerceIn(0.1f, 1f), 1f)
    } else {
        1f
    }
    val effectiveScale = safeBase * fitScale
    val localViewportW = (viewportWidthPx / effectiveScale.coerceAtLeast(0.05f)).coerceAtLeast(1f)
    val focusX = computeSeparatePronunciationFocusX(
        pronunciation = pronunciation,
        prepared = prepared,
        positionMs = positionMs,
        viewportWidth = localViewportW
    )
    val cameraOffsetX = posterHorizontalCameraOffset(
        totalWidth = pronunciation.totalWidthPx,
        viewportWidth = localViewportW,
        focusX = focusX,
        anchorAlignment = anchorAlignment
    )
    val overflowLeft = (-cameraOffsetX).coerceAtLeast(0f)
    val overflowRight = (pronunciation.totalWidthPx - localViewportW + cameraOffsetX).coerceAtLeast(0f)
    val (fadeLeft, fadeRight) = computeEdgeFadePx(
        viewportWidthPx = localViewportW,
        overflowLeftPx = overflowLeft,
        overflowRightPx = overflowRight,
        fontPx = pronunciation.textSizePx,
        screenScale = effectiveScale
    )

    val savedSize = paint.textSize
    paint.textSize = pronunciation.textSizePx
    canvas.save()
    canvas.translate(viewportLeft, baselineY)
    canvas.scale(effectiveScale, effectiveScale)
    val clipTop = pronunciation.ascentPx - pronunciation.textSizePx * 0.25f
    val clipBottom = pronunciation.descentPx + pronunciation.textSizePx * 0.25f
    drawHorizontalViewportWithEdgeFade(
        canvas = canvas,
        paint = paint,
        viewportLeft = 0f,
        viewportRight = localViewportW,
        viewportTop = clipTop,
        viewportBottom = clipBottom,
        fadeLeftPx = fadeLeft,
        fadeRightPx = fadeRight
    ) {
        val hasTimedRuns = pronunciation.runs.any { it.timing is SegmentTiming.Timed }
        if (hasTimedRuns) {
            for (run in pronunciation.runs) {
                val progress = posterTimingProgress(run.timing, positionMs)
                drawLitTextRun(
                    canvas = canvas,
                    paint = paint,
                    text = run.text,
                    x = cameraOffsetX + run.leftOffsetPx,
                    baselineY = 0f,
                    widthPx = run.widthPx,
                    progress = progress,
                    color = color,
                    unlit = unlit * litAlpha,
                    opacity = opacity,
                    litAlpha = litAlpha,
                    staticAlpha = staticAlpha,
                    glow = glow,
                    outline = false,
                    isRtl = pronunciation.isRtl,
                    strokeOutlineColor = strokeOutlineColor,
                    strokeOutlineWidthPx = strokeOutlineWidthPx,
                    readabilityShadowColor = readabilityShadowColor,
                    readabilityShadowRadiusPx = readabilityShadowRadiusPx
                )
            }
        } else {
            val progress = if (pronunciation.followBodyProgress) {
                prepared.bodySungFractionAt(positionMs)
            } else {
                null
            }
            drawLitTextRun(
                canvas = canvas,
                paint = paint,
                text = pronunciation.text,
                x = cameraOffsetX,
                baselineY = 0f,
                widthPx = pronunciation.totalWidthPx,
                progress = progress,
                color = color,
                unlit = unlit * litAlpha,
                opacity = opacity,
                litAlpha = litAlpha,
                staticAlpha = staticAlpha,
                glow = glow,
                outline = false,
                isRtl = pronunciation.isRtl,
                strokeOutlineColor = strokeOutlineColor,
                strokeOutlineWidthPx = strokeOutlineWidthPx,
                readabilityShadowColor = readabilityShadowColor,
                readabilityShadowRadiusPx = readabilityShadowRadiusPx
            )
        }
    }
    canvas.restore()
    paint.textSize = savedSize
    return effectiveScale
}

internal fun computeSeparatePronunciationFocusX(
    pronunciation: PosterSeparatePronunciation,
    prepared: PreparedVocalRenderModel,
    positionMs: Long,
    viewportWidth: Float,
    holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
): Float {
    if (pronunciation.totalWidthPx <= 0f) return 0f
    pronunciation.readingTimeline?.let { timeline ->
        return timeline.focusXAt(
            positionMs = positionMs,
            viewportWidth = viewportWidth,
            holdFraction = holdFraction
        )
    }
    return if (pronunciation.followBodyProgress) {
        pronunciation.totalWidthPx * prepared.bodySungFractionAt(positionMs).coerceIn(0f, 1f)
    } else {
        0f
    }
}
