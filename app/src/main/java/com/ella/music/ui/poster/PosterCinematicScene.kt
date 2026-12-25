package com.ella.music.ui.poster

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.resolveLineHoldPolicy
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.LyricDisplayIndex
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.hasMiniLyric
import com.ella.music.ui.player.interludes
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Native scene compositions informed by Folia's Tempera, Lumiere, Claddagh and Sonnet.
 * Layouts and glyph metrics are cached; only drawing reads the live playback clock. */
@Composable
internal fun PosterCinematicScene(
    style: PosterLyricStyle,
    lyrics: List<LyricLine>,
    currentIndex: Int,
    position: State<Long>,
    time: State<Float>,
    fallbackTitle: String,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily?,
    fontWeight: FontWeight,
    fontScale: Float,
    showRuby: Boolean,
    pronunciationAligned: Boolean = false,
    pronunciationBelow: Boolean = false,
    fauxWordTimingEnabled: Boolean = false,
    lineEndHoldMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS,
    modifier: Modifier = Modifier
) {
    val resolvedTypeface by LocalFontFamilyResolver.current.resolve(fontFamily, fontWeight)
    val resolvedPrevTypeface by LocalFontFamilyResolver.current.resolve(fontFamily, FontWeight.SemiBold)
    val resolvedTranslationTypeface by LocalFontFamilyResolver.current.resolve(
        translationFontFamily ?: fontFamily,
        FontWeight.Normal
    )
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val fontPx = with(density) {
        (minOf(viewport.width * 0.065f, viewport.height * 0.155f).coerceAtLeast(1f) / this.density).sp.toPx()
    } * fontScale
    val prevFontPx = with(density) { (15.sp * fontScale).toPx() }.coerceAtLeast(1f)
    val sepPronFontPx = with(density) { (13.sp * fontScale).toPx() }.coerceAtLeast(1f)
    val paint = remember(resolvedTypeface, fontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = fontPx
            textAlign = Paint.Align.LEFT
        }
    }
    val prevPaint = remember(resolvedPrevTypeface, prevFontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedPrevTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = prevFontPx
            textAlign = Paint.Align.LEFT
        }
    }
    val sepPronPaint = remember(resolvedTranslationTypeface, sepPronFontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTranslationTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = sepPronFontPx
            textAlign = Paint.Align.LEFT
        }
    }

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
    val queueIndices = queueState.queueIndices
    val focusSlotIndex = if (safeFocusIndex == queueState.focusIndex) {
        queueState.focusQueuePosition
    } else {
        trackQueue.slotFor(safeFocusIndex)
    }
    val focusIllumination by animateFloatAsState(
        targetValue = if (queueState.isFocusIlluminated) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterCinematicIllumination"
    )
    val animatedOrbitFocusPos = remember { Animatable(focusSlotIndex.toFloat()) }
    LaunchedEffect(style, focusSlotIndex) {
        val target = focusSlotIndex.toFloat()
        if (style != PosterLyricStyle.Orbit || abs(target - animatedOrbitFocusPos.value) > 4f) {
            animatedOrbitFocusPos.snapTo(target)
        } else {
            animatedOrbitFocusPos.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val active = lyrics.getOrNull(safeFocusIndex)
    val grouping = if (style == PosterLyricStyle.Orbit) {
        PosterWordGrouping.FLOW
    } else {
        PosterWordGrouping.COLLAGE
    }
    val primaryWordLine = remember(
        lyrics,
        safeFocusIndex,
        paint,
        grouping,
        showRuby,
        showPronunciation,
        pronunciationAligned,
        pronunciationBelow,
        fauxWordTimingEnabled
    ) {
        val line = lyrics.getOrNull(safeFocusIndex) ?: return@remember null
        buildPosterWordLine(
            line = line,
            nextLine = lyrics.getOrNull(safeFocusIndex + 1),
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = fauxWordTimingEnabled,
                showRuby = showRuby,
                showPronunciation = showPronunciation,
                alignPronunciation = pronunciationAligned
            ),
            grouping = grouping,
            pronunciationBelow = pronunciationBelow
        )
    }

    val backCount = when (style) {
        PosterLyricStyle.Glow -> 5
        PosterLyricStyle.Orbit -> 2
        else -> 1
    }
    val aheadCount = if (style == PosterLyricStyle.Orbit) 2 else 1
    val trackSlots = remember(trackQueue, focusSlotIndex, safeFocusIndex, backCount, aheadCount) {
        buildPosterTrackWindow(
            trackQueue = trackQueue,
            focusSlotIndex = focusSlotIndex,
            focusLineIndex = safeFocusIndex,
            backCount = backCount,
            aheadCount = aheadCount
        )
    }
    val windowWordLines = remember(
        lyrics,
        trackSlots,
        primaryWordLine,
        paint,
        grouping,
        fauxWordTimingEnabled
    ) {
        trackSlots.mapNotNull { slot ->
            val wordLine = if (slot.isFocus && primaryWordLine != null) {
                primaryWordLine
            } else {
                val line = lyrics.getOrNull(slot.displayLineIndex) ?: return@mapNotNull null
                buildPosterWordLine(
                    line = line,
                    nextLine = lyrics.getOrNull(slot.displayLineIndex + 1),
                    paint = paint,
                    config = VocalRenderConfig(
                        fauxWordTimingEnabled = fauxWordTimingEnabled,
                        showRuby = false,
                        showPronunciation = false,
                        alignPronunciation = false
                    ),
                    grouping = grouping
                )
            }
            slot to wordLine
        }
    }
    val window = remember(
        windowWordLines,
        focusSlotIndex,
        paint,
        style,
        viewport.width,
        viewport.height,
        fontPx
    ) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val rx = w * 0.34f
        val ry = h * 0.30f
        val tilt = -6f * PI.toFloat() / 180f
        val centerX = w * 0.5f
        val edgeMargin = w * 0.04f
        windowWordLines.map { (slot, wordLine) ->
            val fittedText = if (style == PosterLyricStyle.Orbit && !slot.isFocus) {
                val maxLocalBgWidth = if (w > 0f && h > 0f) {
                    val delta = (slot.slotIndex - focusSlotIndex).toFloat()
                    val theta = delta * 0.86f
                    val depth = ((cos(theta) + 1f) * 0.5f).coerceIn(0f, 1f)
                    val slotScale = 0.42f + 0.40f * depth
                    val ex = sin(theta) * rx
                    val ey = -cos(theta) * ry
                    val slotX = centerX + ex * cos(tilt) - ey * sin(tilt)
                    val availableHalf = minOf(slotX - edgeMargin, w - edgeMargin - slotX)
                        .coerceAtLeast(fontPx * 1.8f)
                    val maxBgVisualWidth = minOf(w * 0.42f, availableHalf * 2f)
                    maxBgVisualWidth / slotScale.coerceAtLeast(0.1f)
                } else {
                    0f
                }
                fitPosterTextMeasured(
                    text = wordLine.source.text,
                    paint = paint,
                    maxWidthPx = maxLocalBgWidth,
                    minFitScale = 0.78f
                )
            } else {
                PosterFittedText(
                    text = wordLine.source.text,
                    scale = 1f,
                    widthPx = wordLine.totalWidthPx
                )
            }
            OrbitSlotInput(slot = slot, wordLine = wordLine, fittedText = fittedText)
        }
    }

    val overlappingPrevIndex = if (style != PosterLyricStyle.Orbit) {
        queueState.previousOverlappingPrimaryIndex
    } else {
        null
    }
    val overlappingPrevWordLine = remember(lyrics, overlappingPrevIndex, prevPaint, fauxWordTimingEnabled) {
        val idx = overlappingPrevIndex ?: return@remember null
        val line = lyrics.getOrNull(idx) ?: return@remember null
        buildPosterWordLine(
            line = line,
            nextLine = lyrics.getOrNull(idx + 1),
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
    val retainedOverlappingPrevHolder = remember(lyrics, style) {
        object {
            var value: PosterWordLine? = null
        }
    }
    if (overlappingPrevWordLine != null) {
        retainedOverlappingPrevHolder.value = overlappingPrevWordLine
    }
    val prevOverlapAlpha by animateFloatAsState(
        targetValue = if (overlappingPrevIndex != null) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "posterPreviousOverlapAlpha"
    )
    val previousWordLine = overlappingPrevWordLine
        ?: if (prevOverlapAlpha > 0.001f) retainedOverlappingPrevHolder.value else null
    val fittedFallbackTitle = remember(fallbackTitle, paint, viewport.width) {
        fitPosterTextMeasured(
            text = fallbackTitle,
            paint = paint,
            maxWidthPx = viewport.width * 0.74f,
            minFitScale = 0.25f
        )
    }
    val sonnetSeed = active?.text?.hashCode() ?: fallbackTitle.hashCode()
    val sonnetBackdropCache = remember(style, active?.text, sonnetSeed, paint, viewport.height) {
        if (style == PosterLyricStyle.Sonnet && active != null && viewport.height > 0) {
            prepareSonnetBackdropCache(
                text = active.text,
                seed = sonnetSeed,
                paint = paint,
                initialTextSizePx = viewport.height * 0.62f
            )
        } else {
            null
        }
    }

    val accent = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary
    val collagePages = remember(primaryWordLine, viewport, fontPx, style) {
        if (primaryWordLine == null || style == PosterLyricStyle.Orbit || style == PosterLyricStyle.ColorField) {
            emptyList()
        } else {
            val isSonnet = style == PosterLyricStyle.Sonnet
            val layoutW = if (isSonnet) viewport.width * 0.81f else viewport.width.toFloat()
            val layoutH = if (isSonnet) viewport.height * 0.36f else viewport.height * 0.65f
            posterCollagePages(
                blocks = primaryWordLine.blocks,
                width = layoutW,
                height = layoutH,
                seed = primaryWordLine.source.text.hashCode(),
                sonnet = isSonnet,
                lineStartMs = primaryWordLine.prepared.timeMs,
                lineEndMs = primaryWordLine.prepared.endMs
            )
        }
    }
    val colorFieldShots = remember(primaryWordLine, viewport, fontPx, style) {
        if (style == PosterLyricStyle.ColorField &&
            primaryWordLine != null &&
            viewport.width > 0 &&
            viewport.height > 0
        ) {
            prepareColorFieldShots(
                blocks = primaryWordLine.blocks,
                width = viewport.width.toFloat(),
                height = viewport.height * 0.65f,
                seed = primaryWordLine.source.text.hashCode(),
                lineStartMs = primaryWordLine.prepared.timeMs,
                lineEndMs = primaryWordLine.prepared.endMs
            )
        } else {
            emptyList()
        }
    }
    val particles = remember { Random(615).let { r -> List(100) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } } }

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val seconds = position.value / 1000f
            val elapsed = if (active == null) seconds else (position.value - active.timeMs) / 1000f
            val seed = active?.text?.hashCode() ?: fallbackTitle.hashCode()
            cinematicBackdrop(style, seconds, seed, particles)
            val native = drawContext.canvas.nativeCanvas
            if (primaryWordLine == null) {
                paint.color = Color.White.copy(alpha = posterEffectiveOpacity(0.8f, focusIllumination)).toArgb()
                paint.style = Paint.Style.FILL
                paint.clearShadowLayer()
                native.save()
                native.translate(size.width / 2, size.height / 2)
                native.scale(fittedFallbackTitle.scale, fittedFallbackTitle.scale)
                native.drawText(fittedFallbackTitle.text, -fittedFallbackTitle.widthPx / 2f, 0f, paint)
                native.restore()
            } else when (style) {
                PosterLyricStyle.Orbit -> {
                    drawOrbitElliptical(
                        window = window,
                        focusSlotIndex = focusSlotIndex,
                        overlappingPrimaryIndices = queueState.overlappingPrimaryIndices,
                        position = position.value,
                        animatedFocusOffset = animatedOrbitFocusPos.value,
                        paint = paint,
                        illumination = focusIllumination
                    )
                }
                PosterLyricStyle.Glow -> drawCinematicGlow(
                    window = window.map { it.wordLine },
                    active = primaryWordLine,
                    pages = collagePages,
                    position = position.value,
                    seconds = seconds,
                    paint = paint,
                    illumination = focusIllumination
                )
                PosterLyricStyle.ColorField -> drawColorFieldShots(
                    active = primaryWordLine,
                    shots = colorFieldShots,
                    position = position.value,
                    seconds = seconds,
                    paint = paint,
                    accent = accent,
                    illumination = focusIllumination
                )
                PosterLyricStyle.Sonnet -> drawSonnetComposition(
                    active = primaryWordLine,
                    pages = collagePages,
                    position = position.value,
                    seconds = seconds,
                    seed = seed,
                    particles = particles,
                    paint = paint,
                    sonnetCache = sonnetBackdropCache,
                    illumination = focusIllumination
                )
                else -> {
                    val page = selectCollagePage(collagePages, position.value)
                    val zoom = 1.02f + sin(elapsed * 0.23f) * 0.025f
                    native.save()
                    native.translate(size.width / 2, size.height * 0.51f)
                    native.scale(zoom, zoom)
                    page.blocks.forEachIndexed { i, block ->
                        val box = page.boxes.getOrNull(i) ?: return@forEachIndexed
                        val blockStartMs = block.firstStartMs ?: page.displayStartMs
                        val entrance = smooth(((position.value - blockStartMs + 450f) / 450f).coerceIn(0f, 1f))
                        val opacity = posterEffectiveOpacity(entrance, focusIllumination)
                        val motion = (1f - entrance) * fontPx * 0.65f
                        val direction = i % 4
                        val dx = when (direction) { 0 -> -motion; 1 -> motion; else -> 0f }
                        val dy = when (direction) { 2 -> motion; 3 -> -motion; else -> 0f }
                        native.save()
                        native.translate(box.x, box.y)
                        native.rotate(box.rotation)
                        native.scale(box.scale, box.scale)
                        drawPosterWordBlock(
                            canvas = native,
                            paint = paint,
                            block = block,
                            x = -block.widthPx / 2f + dx,
                            baselineY = block.collageBaselineOffsetPx + dy,
                            positionMs = position.value,
                            color = Color.White,
                            unlit = 0.27f,
                            opacity = opacity,
                            drawAnnotations = true
                        )
                        native.restore()
                    }
                    native.restore()
                }
            }

            if (style != PosterLyricStyle.Orbit && previousWordLine != null && prevOverlapAlpha > 0.001f && previousWordLine.totalWidthPx > 0f) {
                val maxPrevWidth = size.width * 0.74f
                val prevBaselineY = size.height * 0.14f - previousWordLine.bodyAscentPx
                val prevFit = (maxPrevWidth / previousWordLine.totalWidthPx).coerceIn(0.75f, 1f)
                val prevViewport = maxPrevWidth / prevFit
                val prevCamX = posterHorizontalCameraOffset(
                    line = previousWordLine,
                    positionMs = position.value,
                    viewportWidth = prevViewport,
                    anchorAlignment = 0.5f
                )
                val prevOverflow = (previousWordLine.totalWidthPx - prevViewport).coerceAtLeast(0f)
                val prevStartX = -prevViewport / 2f + prevCamX
                val fadeCap = minOf(prevViewport * 0.10f, prevFontPx * 1.1f)
                val fadeLeft = if (prevOverflow > 0f && prevCamX < -1f) minOf(fadeCap, -prevCamX) else 0f
                val fadeRight = if (prevOverflow > 0f && prevOverflow + prevCamX > 1f) {
                    minOf(fadeCap, prevOverflow + prevCamX)
                } else {
                    0f
                }
                native.save()
                native.translate(size.width / 2f, prevBaselineY)
                if (prevFit < 1f) native.scale(prevFit, prevFit)
                drawHorizontalViewportWithEdgeFade(
                    canvas = native,
                    paint = prevPaint,
                    viewportLeft = -prevViewport / 2f,
                    viewportRight = prevViewport / 2f,
                    viewportTop = previousWordLine.bodyAscentPx - prevFontPx * 0.2f,
                    viewportBottom = previousWordLine.bodyDescentPx + prevFontPx * 0.2f,
                    fadeLeftPx = fadeLeft,
                    fadeRightPx = fadeRight
                ) {
                    previousWordLine.blocks.forEachIndexed { idx, block ->
                        drawPosterWordBlock(
                            canvas = native,
                            paint = prevPaint,
                            block = block,
                            x = prevStartX + previousWordLine.blockOffsetsX[idx],
                            baselineY = 0f,
                            positionMs = position.value,
                            color = Color.White,
                            unlit = 0.45f,
                            opacity = 0.90f * prevOverlapAlpha,
                            glow = prevFontPx * 0.06f,
                            drawAnnotations = false
                        )
                    }
                }
                native.restore()
            }
        }

        if (active != null && primaryWordLine != null) {
            val sepPron = if (style != PosterLyricStyle.Orbit) primaryWordLine.separatePronunciation else null
            val activeTrans = active.translation
            val showTransRow = showTranslation && !activeTrans.isNullOrBlank()
            if (sepPron != null || showTransRow) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(0.8f)
                        .padding(bottom = with(density) { (viewport.height * 0.11f).toDp() }),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (sepPron != null) {
                        val sepRowHeightDp = with(density) { (sepPronFontPx * 1.35f).toDp() }
                        Canvas(Modifier.fillMaxWidth().height(sepRowHeightDp)) {
                            val sepRatio = (sepPronFontPx / sepPron.textSizePx.coerceAtLeast(1f)).coerceAtLeast(0.1f)
                            val native = drawContext.canvas.nativeCanvas
                            native.save()
                            native.translate(size.width / 2f, size.height * 0.72f)
                            native.scale(sepRatio, sepRatio)
                            drawPosterSeparatePronunciation(
                                canvas = native,
                                paint = sepPronPaint,
                                pronunciation = sepPron,
                                prepared = primaryWordLine.prepared,
                                centerX = 0f,
                                baselineY = 0f,
                                maxWidthPx = size.width / sepRatio,
                                positionMs = position.value,
                                color = Color.White,
                                unlit = 0.42f,
                                opacity = posterEffectiveOpacity(1f, focusIllumination),
                                litAlpha = 0.80f,
                                staticAlpha = 0.52f
                            )
                            native.restore()
                        }
                    }
                    if (showTranslation && !activeTrans.isNullOrBlank()) {
                        Text(
                            activeTrans,
                            color = Color.White.copy(alpha = posterEffectiveOpacity(0.58f, focusIllumination)),
                            fontFamily = translationFontFamily,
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

internal fun smooth(value: Float) = value * value * (3f - 2f * value)

/** Same stage geometry as the paper artwork. Select the more distant ink/paper tone,
 * as Folia's backdrop filter does, rather than coloring a whole glyph from its center.
 * The variants mirror [colorFieldBackdrop] (seed % 6): the inverted pass only covers
 * regions that are actually light, so dark text never lands on a dark field (#781). */
internal fun cinematicInkRegion(
    size: Size,
    seconds: Float,
    seed: Int,
    accentLuminance: Float = 0f
): android.graphics.Path {
    val w = size.width; val h = size.height
    val travel = sin(seconds * 0.17f) * h * 0.035f
    fun band(degrees: Float, left: Float, y: Float, width: Float, height: Float): android.graphics.Path =
        android.graphics.Path().apply {
            addRect(left, y, left + width, y + height, android.graphics.Path.Direction.CW)
            transform(android.graphics.Matrix().apply { setRotate(degrees, w / 2f, h * 0.48f) })
        }
    return when (Math.floorMod(seed, 6)) {
        0 -> band(23f, -w * 0.4f, h * 0.35f + travel, w * 1.8f, h * 0.24f).apply {
            op(
                band(-23f, -w * 0.4f, h * 0.35f - travel, w * 1.8f, h * 0.24f),
                android.graphics.Path.Op.INTERSECT
            )
        }
        1 -> android.graphics.Path().apply {
            addRect(0f, h * 0.47f + travel, w, h * 1.47f + travel, android.graphics.Path.Direction.CW)
            if (accentLuminance > 0.45f) {
                addRect(w * 0.72f, 0f, w, h * 0.47f, android.graphics.Path.Direction.CW)
            }
        }
        2 -> band(-17f, -w * 0.2f, h * 0.68f + travel, w * 1.4f, h * 0.18f).apply {
            if (accentLuminance > 0.45f) {
                op(
                    band(-17f, -w * 0.2f, h * 0.40f + travel, w * 1.4f, h * 0.18f),
                    android.graphics.Path.Op.UNION
                )
            }
        }
        3 -> android.graphics.Path().apply {
            addRect(w * 0.58f, 0f, w, h, android.graphics.Path.Direction.CW)
        }
        4 -> android.graphics.Path().apply {
            addRect(0f, h * 0.32f, w * 0.44f, h * 0.51f, android.graphics.Path.Direction.CW)
            if (accentLuminance > 0.45f) {
                val disc = android.graphics.Path().apply {
                    addCircle(w * 0.63f, h * 0.48f, h * 0.45f, android.graphics.Path.Direction.CW)
                }
                val core = android.graphics.Path().apply {
                    addCircle(w * 0.63f, h * 0.48f, h * 0.28f, android.graphics.Path.Direction.CW)
                }
                disc.op(core, android.graphics.Path.Op.DIFFERENCE)
                op(disc, android.graphics.Path.Op.UNION)
            }
        }
        else -> if (accentLuminance > 0.45f) {
            android.graphics.Path().apply {
                addRect(0f, h * 0.42f, w, h * 0.59f, android.graphics.Path.Direction.CW)
            }
        } else {
            android.graphics.Path()
        }
    }
}

internal fun drawLitGlyph(
    canvas: android.graphics.Canvas,
    paint: Paint,
    glyph: PosterTimedGlyph,
    x: Float,
    baseline: Float,
    advance: Float,
    position: Long,
    color: Color,
    unlit: Float,
    opacity: Float = 1f,
    glow: Float = 0f,
    outline: Boolean = false
) {
    drawLitTextRun(
        canvas = canvas,
        paint = paint,
        text = glyph.text,
        x = x,
        baselineY = baseline,
        widthPx = advance,
        progress = posterGlyphProgress(glyph, position),
        color = color,
        unlit = unlit,
        opacity = opacity,
        glow = glow,
        outline = outline
    )
}

internal data class OrbitSlotInput(
    val slot: PosterTrackSlot,
    val wordLine: PosterWordLine,
    val fittedText: PosterFittedText
)

internal data class PlacedOrbitSlot(
    val slot: PosterTrackSlot,
    val wordLine: PosterWordLine,
    val fittedText: PosterFittedText,
    val x: Float,
    val y: Float,
    val scale: Float,
    val alpha: Float,
    val depth: Float,
    val viewportWidthPx: Float,
    val effectiveScale: Float,
    val rect: RectF,
    val focusBlend: Float = 0f
)

internal fun layoutOrbitSlots(
    window: List<OrbitSlotInput>,
    focusSlotIndex: Int,
    overlappingPrimaryIndices: Set<Int>,
    canvasWidth: Float,
    canvasHeight: Float,
    fontPx: Float,
    positionMs: Long,
    settle: Float = 1f,
    animatedFocusOffset: Float? = null
): List<PlacedOrbitSlot> {
    if (window.isEmpty() || canvasWidth <= 0f || canvasHeight <= 0f) return emptyList()
    val centerX = canvasWidth * 0.5f
    val centerY = canvasHeight * 0.50f
    val rx = canvasWidth * 0.34f
    val ry = canvasHeight * 0.30f
    val tilt = -6f * PI.toFloat() / 180f
    val slotStep = 0.86f
    val effectiveFocusSlot = animatedFocusOffset ?: (focusSlotIndex.toFloat() - (1f - settle))
    val activeWindowPos = window.indexOfFirst { it.slot.isFocus }.coerceAtLeast(0)
    val active = window[activeWindowPos].wordLine
    val baseline = -(active.bodyAscentPx + active.bodyDescentPx) / 2f

    data class RawSlot(
        val input: OrbitSlotInput,
        val x: Float,
        val y: Float,
        val scale: Float,
        val alpha: Float,
        val depth: Float,
        val focusBlend: Float
    )

    val rawSlots = window.mapIndexedNotNull { _, entry ->
        val slotDelta = entry.slot.slotIndex - effectiveFocusSlot
        val theta = slotDelta * slotStep
        val depth = ((cos(theta) + 1f) * 0.5f).coerceIn(0f, 1f)
        val isCurrent = entry.slot.isFocus
        if (depth <= 0.08f && !isCurrent) return@mapIndexedNotNull null
        val depthFade = if (isCurrent) 1f else smooth(((depth - 0.08f) / 0.14f).coerceIn(0f, 1f))
        val ex = sin(theta) * rx
        val ey = -cos(theta) * ry
        val x = centerX + ex * cos(tilt) - ey * sin(tilt)
        val y = centerY + ex * sin(tilt) + ey * cos(tilt) + ry * 0.50f
        val focusBlend = smooth((1f - abs(slotDelta)).coerceIn(0f, 1f))
        val focusFactor = (1f - abs(theta) / (slotStep * 1.4f)).coerceIn(0f, 1f)
        val baseScale = 0.42f + depth * 0.40f
        val scale = baseScale * (1f + 0.22f * focusBlend)
        val bgAlpha = (0.12f + depth * 0.52f) * (0.5f + focusFactor * 0.5f) * depthFade
        val alpha = bgAlpha + (1f - bgAlpha) * focusBlend
        RawSlot(entry, x, y, scale, alpha.coerceIn(0f, 1f), depth, focusBlend)
    }

    val occupiedRects = ArrayList<RectF>(rawSlots.size)
    val placed = ArrayList<PlacedOrbitSlot>(rawSlots.size)
    val edgeMargin = canvasWidth * 0.04f
    val maxOnScreenW = (canvasWidth - edgeMargin * 2f).coerceAtLeast(1f)
    val focusViewportW = minOf(canvasWidth * 0.86f, maxOnScreenW)

    // 1. Focus slot: placed unconditionally with its viewport strictly inside [edgeMargin, canvasWidth - edgeMargin].
    val focusRaw = rawSlots.firstOrNull { it.input.slot.isFocus }
    val focusY = focusRaw?.y ?: centerY
    if (focusRaw != null) {
        val wordLine = focusRaw.input.wordLine
        val fitScale = (focusViewportW / (wordLine.totalWidthPx * focusRaw.scale).coerceAtLeast(1f))
            .coerceIn(0.80f, 1f)
        val effectiveScale = focusRaw.scale * fitScale
        val visualBodyW = minOf(wordLine.totalWidthPx * effectiveScale, focusViewportW)
        val sepVisualW = wordLine.separatePronunciation?.let {
            minOf(it.totalWidthPx * effectiveScale, focusViewportW)
        } ?: 0f
        val visualW = maxOf(visualBodyW, sepVisualW)
        val minFocusCenterX = edgeMargin + focusViewportW / 2f
        val maxFocusCenterX = (canvasWidth - edgeMargin - focusViewportW / 2f).coerceAtLeast(minFocusCenterX)
        val settledCenterX = focusRaw.x + (centerX - focusRaw.x) * focusRaw.focusBlend
        val clampedFocusX = settledCenterX.coerceIn(minFocusCenterX, maxFocusCenterX)
        val topLocal = baseline + wordLine.bodyAscentPx - wordLine.maxTopAnnotationHeightPx
        var bottomLocal = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx
        wordLine.separatePronunciation?.let { sepPron ->
            val sepBottomLocal = bottomLocal + fontPx * 0.42f + sepPron.heightPx
            bottomLocal = maxOf(bottomLocal, sepBottomLocal)
        }
        val focusRect = RectF(
            clampedFocusX - visualW / 2f,
            focusRaw.y + topLocal * effectiveScale,
            clampedFocusX + visualW / 2f,
            focusRaw.y + bottomLocal * effectiveScale
        )
        val padX = fontPx * 0.25f
        val padY = fontPx * 0.22f
        occupiedRects += RectF(
            focusRect.left - padX,
            focusRect.top - padY,
            focusRect.right + padX,
            focusRect.bottom + padY
        )
        placed += PlacedOrbitSlot(
            slot = focusRaw.input.slot,
            wordLine = wordLine,
            fittedText = focusRaw.input.fittedText,
            x = clampedFocusX,
            y = focusRaw.y,
            scale = focusRaw.scale,
            alpha = focusRaw.alpha,
            depth = focusRaw.depth,
            viewportWidthPx = focusViewportW,
            effectiveScale = effectiveScale,
            rect = focusRect,
            focusBlend = focusRaw.focusBlend
        )
    }

    fun tryPlaceNonFocus(raw: RawSlot) {
        val entry = raw.input
        val wordLine = entry.wordLine
        val isOverlappingPrimary = entry.slot.displayLineIndex in overlappingPrimaryIndices &&
            wordLine.totalWidthPx > 0f
        val isLeavingFocus = !isOverlappingPrimary && raw.focusBlend > 0.05f && wordLine.totalWidthPx > 0f
        val overlapViewportW = minOf(maxOnScreenW, canvasWidth * 0.78f)
        val drawScale: Float
        val visualW: Float
        val slotViewportW: Float
        val targetX: Float
        if (isOverlappingPrimary) {
            val overlapFit = (overlapViewportW / (wordLine.totalWidthPx * raw.scale).coerceAtLeast(1f))
                .coerceIn(0.75f, 1f)
            drawScale = overlapFit * raw.scale
            visualW = minOf(wordLine.totalWidthPx * drawScale, overlapViewportW)
            slotViewportW = overlapViewportW
            targetX = raw.x
        } else if (isLeavingFocus) {
            val leavingFit = (focusViewportW / (wordLine.totalWidthPx * raw.scale).coerceAtLeast(1f))
                .coerceIn(0.80f, 1f)
            drawScale = raw.scale * leavingFit
            visualW = minOf(wordLine.totalWidthPx * drawScale, focusViewportW)
            slotViewportW = focusViewportW
            targetX = raw.x + (centerX - raw.x) * raw.focusBlend
        } else {
            drawScale = entry.fittedText.scale * raw.scale
            visualW = minOf(entry.fittedText.widthPx * drawScale, maxOnScreenW)
            slotViewportW = visualW
            targetX = raw.x
        }
        val topOffset = (baseline + wordLine.bodyAscentPx) * drawScale
        val bottomOffset = (baseline + wordLine.bodyDescentPx) * drawScale
        val halfW = visualW / 2f
        val halfH = ((bottomOffset - topOffset) / 2f).coerceAtLeast(1f)
        val minX = edgeMargin + halfW
        val maxX = (canvasWidth - edgeMargin - halfW).coerceAtLeast(minX)
        val clampedX = targetX.coerceIn(minX, maxX)
        val safeTop = canvasHeight * 0.10f + halfH
        val safeBottom = canvasHeight * 0.84f - halfH
        if (safeTop > safeBottom) return

        val padX = fontPx * 0.20f
        val padY = fontPx * 0.16f

        fun exclusionRectAt(candY: Float) = RectF(
            clampedX - halfW - padX,
            candY + topOffset - padY,
            clampedX + halfW + padX,
            candY + bottomOffset + padY
        )

        fun isFreeAt(candY: Float): Boolean {
            if (candY < safeTop - 0.5f || candY > safeBottom + 0.5f) return false
            val excl = exclusionRectAt(candY)
            return occupiedRects.none { RectF.intersects(excl, it) }
        }

        val initialY = raw.y.coerceIn(safeTop, safeBottom)
        val chosenY: Float? = if (isFreeAt(initialY)) {
            initialY
        } else {
            val candidates = ArrayList<Float>(occupiedRects.size * 2 + 2)
            candidates += safeTop
            candidates += safeBottom
            for (occ in occupiedRects) {
                candidates += occ.top - padY - bottomOffset - 1f
                candidates += occ.bottom + padY - topOffset + 1f
            }
            val naturalAbove = entry.slot.slotIndex < focusSlotIndex
            var bestY: Float? = null
            var bestScore = Float.MAX_VALUE
            for (cand in candidates) {
                val clampedCand = cand.coerceIn(safeTop, safeBottom)
                if (!isFreeAt(clampedCand)) continue
                val wrongSidePenalty = if ((clampedCand < focusY) != naturalAbove) fontPx * 0.8f else 0f
                val score = abs(clampedCand - raw.y) + wrongSidePenalty
                if (score < bestScore) {
                    bestScore = score
                    bestY = clampedCand
                }
            }
            bestY
        }

        if (chosenY != null) {
            val visualRect = RectF(
                clampedX - halfW,
                chosenY + topOffset,
                clampedX + halfW,
                chosenY + bottomOffset
            )
            occupiedRects += exclusionRectAt(chosenY)
            placed += PlacedOrbitSlot(
                slot = entry.slot,
                wordLine = wordLine,
                fittedText = entry.fittedText,
                x = clampedX,
                y = chosenY,
                scale = raw.scale,
                alpha = raw.alpha,
                depth = raw.depth,
                viewportWidthPx = slotViewportW,
                effectiveScale = drawScale,
                rect = visualRect,
                focusBlend = raw.focusBlend
            )
        }
    }

    // 2. Overlapping primary slots (higher priority than ordinary decorative neighbors).
    val nonFocus = rawSlots.filter { !it.input.slot.isFocus }
    val overlappingSlots = nonFocus
        .filter { it.input.slot.displayLineIndex in overlappingPrimaryIndices }
        .sortedBy { abs(it.input.slot.slotIndex - focusSlotIndex) }
    overlappingSlots.forEach { tryPlaceNonFocus(it) }

    // 3. Remaining decorative slots sorted by distance from focusSlotIndex ascending.
    val decorativeSlots = nonFocus
        .filter { it.input.slot.displayLineIndex !in overlappingPrimaryIndices }
        .sortedBy { abs(it.input.slot.slotIndex - focusSlotIndex) }
    decorativeSlots.forEach { tryPlaceNonFocus(it) }

    return placed.sortedBy { it.depth }
}

/** Whole lines ride a tilted elliptical track; the sung line holds the front focus while
 * the queue wraps behind it, shrinking and fading with depth. Original implementation. */
private fun DrawScope.drawOrbitElliptical(
    window: List<OrbitSlotInput>,
    focusSlotIndex: Int,
    overlappingPrimaryIndices: Set<Int>,
    position: Long,
    animatedFocusOffset: Float,
    paint: Paint,
    illumination: Float = 1f
) {
    val canvas = drawContext.canvas.nativeCanvas
    val fontPx = paint.textSize
    val slots = layoutOrbitSlots(
        window = window,
        focusSlotIndex = focusSlotIndex,
        overlappingPrimaryIndices = overlappingPrimaryIndices,
        canvasWidth = size.width,
        canvasHeight = size.height,
        fontPx = fontPx,
        positionMs = position,
        animatedFocusOffset = animatedFocusOffset
    )

    slots.forEach { slotEntry ->
        val wordLine = slotEntry.wordLine
        val baseline = -(wordLine.bodyAscentPx + wordLine.bodyDescentPx) / 2f
        if (slotEntry.slot.isFocus) {
            val effectiveScale = slotEntry.effectiveScale
            val localViewportWidth = (slotEntry.viewportWidthPx / effectiveScale.coerceAtLeast(0.1f)).coerceAtLeast(1f)
            val cameraX = posterHorizontalCameraOffset(
                line = wordLine,
                positionMs = position,
                viewportWidth = localViewportWidth,
                anchorAlignment = 0.5f
            )
            val overflow = (wordLine.totalWidthPx - localViewportWidth).coerceAtLeast(0f)
            val drawStartX = -localViewportWidth / 2f + cameraX
            val maxFade = minOf(localViewportWidth * 0.12f, fontPx * 1.2f)
            val fadeLeft = if (overflow > 0f && cameraX < -1f) minOf(maxFade, -cameraX) else 0f
            val fadeRight = if (overflow > 0f && overflow + cameraX > 1f) {
                minOf(maxFade, overflow + cameraX)
            } else {
                0f
            }
            val clipTop = baseline + wordLine.bodyAscentPx - wordLine.maxTopAnnotationHeightPx - fontPx * 0.25f
            val clipBottom = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx + fontPx * 0.25f
            val focusOpacity = posterEffectiveOpacity(slotEntry.alpha, illumination)
            val focusGlow = posterEffectiveGlow(fontPx * 0.10f, illumination)

            canvas.save()
            canvas.translate(slotEntry.x, slotEntry.y)
            canvas.scale(effectiveScale, effectiveScale)
            drawHorizontalViewportWithEdgeFade(
                canvas = canvas,
                paint = paint,
                viewportLeft = -localViewportWidth / 2f,
                viewportRight = localViewportWidth / 2f,
                viewportTop = clipTop,
                viewportBottom = clipBottom,
                fadeLeftPx = fadeLeft,
                fadeRightPx = fadeRight
            ) {
                wordLine.blocks.forEachIndexed { idx, block ->
                    drawPosterWordBlock(
                        canvas = canvas,
                        paint = paint,
                        block = block,
                        x = drawStartX + wordLine.blockOffsetsX[idx],
                        baselineY = baseline,
                        positionMs = position,
                        color = Color.White,
                        unlit = 0.45f,
                        opacity = focusOpacity,
                        glow = focusGlow,
                        drawAnnotations = true
                    )
                }
            }
            wordLine.separatePronunciation?.let { sepPron ->
                val bodyBottom = baseline + wordLine.bodyDescentPx + wordLine.maxBottomAnnotationHeightPx
                val sepBaselineY = bodyBottom + fontPx * 0.42f - sepPron.ascentPx
                drawPosterSeparatePronunciation(
                    canvas = canvas,
                    paint = paint,
                    pronunciation = sepPron,
                    prepared = wordLine.prepared,
                    centerX = 0f,
                    baselineY = sepBaselineY,
                    maxWidthPx = localViewportWidth,
                    positionMs = position,
                    color = Color.White,
                    unlit = 0.45f,
                    opacity = focusOpacity,
                    litAlpha = 0.85f,
                    staticAlpha = 0.58f
                )
            }
            canvas.restore()
        } else {
            val isOverlappingPrimary = slotEntry.slot.displayLineIndex in overlappingPrimaryIndices
            val isLeavingFocus = !isOverlappingPrimary && slotEntry.focusBlend > 0.05f
            if ((isOverlappingPrimary || isLeavingFocus) && wordLine.totalWidthPx > 0f) {
                val effectiveAlpha = if (isOverlappingPrimary) maxOf(slotEntry.alpha, 0.86f) else slotEntry.alpha
                val effectiveScale = slotEntry.effectiveScale
                val localViewportWidth = (slotEntry.viewportWidthPx / effectiveScale.coerceAtLeast(0.1f)).coerceAtLeast(1f)
                val cameraX = posterHorizontalCameraOffset(
                    line = wordLine,
                    positionMs = position,
                    viewportWidth = localViewportWidth,
                    anchorAlignment = 0.5f
                )
                val overflow = (wordLine.totalWidthPx - localViewportWidth).coerceAtLeast(0f)
                val drawStartX = -localViewportWidth / 2f + cameraX
                val maxFade = minOf(localViewportWidth * 0.12f, fontPx * 1.1f)
                val fadeLeft = if (overflow > 0f && cameraX < -1f) minOf(maxFade, -cameraX) else 0f
                val fadeRight = if (overflow > 0f && overflow + cameraX > 1f) {
                    minOf(maxFade, overflow + cameraX)
                } else {
                    0f
                }
                val clipTop = baseline + wordLine.bodyAscentPx - fontPx * 0.2f
                val clipBottom = baseline + wordLine.bodyDescentPx + fontPx * 0.2f
                val glowPx = if (isOverlappingPrimary) fontPx * 0.06f else fontPx * 0.10f * slotEntry.focusBlend

                canvas.save()
                canvas.translate(slotEntry.x, slotEntry.y)
                canvas.scale(effectiveScale, effectiveScale)
                drawHorizontalViewportWithEdgeFade(
                    canvas = canvas,
                    paint = paint,
                    viewportLeft = -localViewportWidth / 2f,
                    viewportRight = localViewportWidth / 2f,
                    viewportTop = clipTop,
                    viewportBottom = clipBottom,
                    fadeLeftPx = fadeLeft,
                    fadeRightPx = fadeRight
                ) {
                    wordLine.blocks.forEachIndexed { idx, block ->
                        drawPosterWordBlock(
                            canvas = canvas,
                            paint = paint,
                            block = block,
                            x = drawStartX + wordLine.blockOffsetsX[idx],
                            baselineY = baseline,
                            positionMs = position,
                            color = Color.White,
                            unlit = 0.42f,
                            opacity = effectiveAlpha,
                            glow = glowPx,
                            drawAnnotations = false
                        )
                    }
                }
                canvas.restore()
            } else {
                canvas.save()
                canvas.translate(slotEntry.x, slotEntry.y)
                canvas.scale(slotEntry.scale, slotEntry.scale)
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL
                paint.color = Color.White.copy(alpha = slotEntry.alpha).toArgb()
                canvas.save()
                if (slotEntry.fittedText.scale < 1f) {
                    canvas.scale(slotEntry.fittedText.scale, slotEntry.fittedText.scale)
                }
                canvas.drawText(
                    slotEntry.fittedText.text,
                    -slotEntry.fittedText.widthPx / 2f,
                    baseline,
                    paint
                )
                canvas.restore()
                canvas.restore()
            }
        }
    }
}

private fun collageCameraBias(
    page: PosterCollagePage,
    positionMs: Long,
    maxBiasX: Float,
    maxBiasY: Float
): Offset {
    if (page.blocks.size <= 3 || page.boxes.isEmpty()) return Offset.Zero
    var activeIdx = page.blocks.indexOfFirst { block ->
        val s = block.firstStartMs ?: return@indexOfFirst false
        val e = block.lastEndMs ?: s
        positionMs in s..e
    }
    if (activeIdx < 0) {
        activeIdx = page.blocks.indexOfLast { block ->
            val s = block.firstStartMs ?: Long.MAX_VALUE
            s <= positionMs
        }.coerceAtLeast(0)
    }
    val box = page.boxes.getOrNull(activeIdx) ?: return Offset.Zero
    return Offset(
        x = (-box.x * 0.14f).coerceIn(-maxBiasX, maxBiasX),
        y = (-box.y * 0.10f).coerceIn(-maxBiasY, maxBiasY)
    )
}

internal fun DrawScope.drawCinematicGlow(
    window: List<PosterWordLine>,
    active: PosterWordLine,
    pages: List<PosterCollagePage>,
    position: Long,
    seconds: Float,
    paint: Paint,
    illumination: Float = 1f
) {
    val canvas = drawContext.canvas.nativeCanvas
    val warm = Color(0xFFFFF4D8)
    val fontPx = paint.textSize
    val echoBaseline = -(active.bodyAscentPx + active.bodyDescentPx) / 2f

    // Finite, low-contrast body-only word echoes follow the swaying light field.
    window.forEach { wordLine ->
        wordLine.blocks.forEachIndexed { index, block ->
            if (block.isWhitespace) return@forEachIndexed
            val birthMs = block.firstStartMs ?: wordLine.prepared.timeMs
            val pose = posterGlowEchoPose(
                birthMs,
                position,
                block.text.hashCode() xor wordLine.prepared.timeMs.hashCode() xor index * 131
            )
            if (pose.alpha <= 0.001f) return@forEachIndexed
            canvas.save()
            canvas.translate(size.width * pose.x, size.height * pose.y)
            canvas.rotate(pose.rotation)
            canvas.scale(pose.scale, pose.scale)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = fontPx * 0.009f
            paint.clearShadowLayer()
            paint.color = warm.copy(alpha = pose.alpha).toArgb()
            val spreadDrift = fontPx * pose.spread
            val angle = index * 2.39996f
            canvas.save()
            canvas.translate(
                -block.bodyWidthPx / 2f + cos(angle) * spreadDrift,
                sin(angle) * spreadDrift
            )
            canvas.rotate(sin(angle) * pose.spread * 12f)
            canvas.drawText(block.text, 0f, echoBaseline, paint)
            canvas.restore()
            canvas.restore()
        }
    }

    val page = selectCollagePage(pages, position)
    val bias = collageCameraBias(page, position, maxBiasX = size.width * 0.04f, maxBiasY = size.height * 0.03f)

    page.blocks.forEachIndexed { i, block ->
        val box = page.boxes.getOrNull(i) ?: return@forEachIndexed
        val blockStartMs = block.firstStartMs ?: page.displayStartMs
        val blockEndMs = (block.lastEndMs ?: page.displayEndMs).coerceAtLeast(blockStartMs + 1L)
        val x0 = size.width / 2f + box.x + bias.x
        val y0 = size.height * 0.51f + box.y + bias.y
        val seed = (block.text.hashCode() xor blockStartMs.hashCode()).toFloat()
        val entrance = smooth(((position - blockStartMs + 650f) / 650f).coerceIn(0f, 1f))
        val opacity = posterEffectiveOpacity(entrance, illumination)
        val glow = posterEffectiveGlow(fontPx * 0.22f, illumination)
        val incoming = 1f - entrance
        val drift = incoming * 0.55f
        val dx = sin(seed) * size.width * 0.08f * drift
        val dy = -size.height * (0.04f + abs(cos(seed)) * 0.12f) * drift
        val x = x0 + dx + sin(seconds * 0.7f + i) * fontPx * 0.018f
        val y = y0 + dy + cos(seconds * 0.6f + i) * fontPx * 0.014f
        val blockProgress = when {
            position < blockStartMs -> 0f
            position >= blockEndMs -> 1f
            else -> ((position - blockStartMs).toFloat() / (blockEndMs - blockStartMs)).coerceIn(0f, 1f)
        }
        if (blockProgress > 0f) {
            val trail = Path().apply {
                moveTo(x + fontPx * 0.15f, y - fontPx * 0.3f)
                cubicTo(
                    x - fontPx * 0.1f, y + fontPx * 0.4f,
                    x0 + sin(seed) * fontPx * 0.5f, y0 + fontPx,
                    x0, y0 + fontPx * 1.8f
                )
            }
            drawPath(trail, warm.copy(alpha = 0.10f * incoming * illumination), style = Stroke(0.7f))
            val flash = (1f - (position - blockStartMs).coerceAtLeast(0) / 230f).coerceIn(0f, 1f)
            if (flash > 0f) {
                cinematicSpark(Offset(x + fontPx * 0.2f, y), fontPx * 0.20f * flash, warm, flash * illumination)
            }
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(box.rotation)
        canvas.scale(box.scale, box.scale)
        drawPosterWordBlock(
            canvas = canvas,
            paint = paint,
            block = block,
            x = -block.widthPx / 2f,
            baselineY = block.collageBaselineOffsetPx,
            positionMs = position,
            color = warm,
            unlit = 0.18f,
            opacity = opacity,
            glow = glow,
            outline = true,
            drawAnnotations = true
        )
        canvas.restore()
    }
}

internal fun DrawScope.cinematicSpark(at: Offset, radius: Float, color: Color, alpha: Float) {
    if (radius <= 0f) return
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha * 0.45f), Color.Transparent), at, radius * 4f), radius * 4f, at)
    drawLine(color.copy(alpha = alpha * 0.6f), at - Offset(radius * 2f, 0f), at + Offset(radius * 2f, 0f), 0.8f)
    drawLine(color.copy(alpha = alpha), at - Offset(0f, radius), at + Offset(0f, radius), 0.8f)
    drawCircle(color.copy(alpha = alpha), radius * 0.1f, at)
}

private fun DrawScope.cinematicBackdrop(
    style: PosterLyricStyle,
    seconds: Float,
    seed: Int,
    particles: List<Triple<Float, Float, Float>>
) {
    val w = size.width; val h = size.height
    drawRect(Color(0xFF060709))
    when (style) {
        PosterLyricStyle.Orbit -> {
            val rx = w * 0.34f; val ry = h * 0.28f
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
                    val a = i * PI.toFloat() * 2f / 9f + seconds * 0.06f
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
        }
        PosterLyricStyle.ColorField -> Unit
        PosterLyricStyle.Glow -> {
            val warm = Color(0xFFFFE5AB)
            val light = Offset(w * (0.51f + sin(seconds * 0.13f) * 0.045f), h * 0.39f)
            drawCircle(
                Brush.radialGradient(
                    listOf(warm.copy(alpha = 0.3f), warm.copy(alpha = 0.025f), Color.Transparent),
                    light,
                    h * 0.29f
                ),
                h * 0.29f,
                light
            )
            drawLine(
                Brush.linearGradient(
                    listOf(Color.Transparent, warm.copy(alpha = 0.5f), Color.Transparent),
                    Offset(0f, light.y),
                    Offset(w, light.y)
                ),
                Offset(0f, light.y),
                Offset(w, light.y),
                1.0f
            )
            rotate(-17f + sin(seconds * 0.15f) * 5f, light) {
                repeat(7) { i ->
                    val rx = w * (0.1f + i * 0.037f); val ry = h * (0.035f + i * 0.012f)
                    drawOval(warm.copy(alpha = 0.075f), light - Offset(rx, ry), Size(rx * 2, ry * 2), style = Stroke(0.7f))
                }
                drawLine(warm.copy(alpha = 0.065f), light - Offset(w * 0.65f, 0f), light + Offset(w * 0.65f, 0f), h * 0.02f)
            }
            particles.forEachIndexed { i, p ->
                val at = Offset(p.first * w, ((p.second + seconds * (0.005f + p.third * 0.006f)) % 1f) * h)
                val alpha = 0.12f + (sin(seconds * 1.1f + i) + 1f) * 0.20f
                if (i % 4 == 0) cinematicSpark(at, h * (0.0015f + p.third * 0.004f), warm, alpha)
                else drawCircle(warm.copy(alpha = alpha), 0.7f + p.third * 0.7f, at)
            }
            cinematicSpark(light, h * 0.024f, Color(0xFFFFF8DE), 0.88f)
            for (x in listOf(w * 0.1f, w * 0.9f)) for (y in listOf(h * 0.12f, h * 0.86f)) {
                val sx = if (x < w / 2) 1 else -1; val sy = if (y < h / 2) 1 else -1
                drawLine(warm.copy(alpha = 0.26f), Offset(x, y), Offset(x + sx * h * 0.045f, y), 0.8f)
                drawLine(warm.copy(alpha = 0.26f), Offset(x, y), Offset(x, y + sy * h * 0.045f), 0.8f)
            }
        }
        else -> Unit
    }
}

internal data class ColorFieldShot(val words: List<CinematicWord>, val seed: Int)

internal data class ColorFieldBlockShot(val blocks: List<PosterWordBlock>, val seed: Int)

/** Split a line into 2..4-word shots; every cut lands on a word boundary. */
internal fun posterColorFieldShots(words: List<CinematicWord>, seed: Int): List<ColorFieldShot> {
    if (words.isEmpty()) return emptyList()
    val random = Random(seed)
    val minChars = 4
    val groups = mutableListOf<MutableList<CinematicWord>>()
    var index = 0
    while (index < words.size) {
        var end = minOf(words.size, index + 2 + random.nextInt(3))
        while (end < words.size && end - index < 8 &&
            (index until end).sumOf { words[it].line.text.trim().length } < minChars
        ) {
            end++
        }
        groups += words.subList(index, end).toMutableList()
        index = end
    }
    if (groups.size > 1 && groups.last().sumOf { it.line.text.trim().length } < minChars) {
        groups[groups.lastIndex - 1].addAll(groups.removeAt(groups.lastIndex))
    }
    val shots = mutableListOf<ColorFieldShot>()
    var wordIndex = 0
    groups.forEach { group ->
        shots += ColorFieldShot(group, seed * 31 + wordIndex)
        wordIndex += group.size
    }
    return shots
}

internal fun posterColorFieldBlockShots(blocks: List<PosterWordBlock>, seed: Int): List<ColorFieldBlockShot> {
    if (blocks.isEmpty()) return emptyList()
    val random = Random(seed)
    val minChars = 4
    val groups = mutableListOf<MutableList<PosterWordBlock>>()
    var index = 0
    while (index < blocks.size) {
        var end = minOf(blocks.size, index + 2 + random.nextInt(3))
        while (end < blocks.size && end - index < 8 &&
            (index until end).sumOf { blocks[it].text.trim().length } < minChars
        ) {
            end++
        }
        groups += blocks.subList(index, end).toMutableList()
        index = end
    }
    if (groups.size > 1 && groups.last().sumOf { it.text.trim().length } < minChars) {
        groups[groups.lastIndex - 1].addAll(groups.removeAt(groups.lastIndex))
    }
    val shots = mutableListOf<ColorFieldBlockShot>()
    var wordIndex = 0
    groups.forEach { group ->
        shots += ColorFieldBlockShot(group, seed * 31 + wordIndex)
        wordIndex += group.size
    }
    return shots
}

/** PV-style cut composition: each shot repaints the stage (two-tone, grayscale or
 * accent-block variants), then its words enter with an inverted ink pass where paper
 * and ink regions overlap. Both passes draw body, Ruby, and inline pronunciation. */
internal fun DrawScope.drawColorFieldShots(
    active: PosterWordLine,
    shots: List<PreparedColorFieldShot>,
    position: Long,
    seconds: Float,
    paint: Paint,
    accent: Color,
    drawBackdrop: Boolean = true,
    illumination: Float = 1f,
    invertOnPaper: Boolean = true
) {
    val w = size.width; val h = size.height
    val shot = selectColorFieldShot(shots, position) ?: return
    val shotIndex = shots.indexOf(shot).coerceAtLeast(0)
    val fontPx = paint.textSize
    val inkRegion = if (invertOnPaper) cinematicInkRegion(size, seconds, shot.seed, accent.luminance()) else null
    if (drawBackdrop) colorFieldBackdrop(shot.seed, accent, seconds)
    val canvas = drawContext.canvas.nativeCanvas
    val zoom = 1.02f + sin(seconds * 0.23f + shotIndex) * 0.025f
    val passCount = if (invertOnPaper) 2 else 1
    repeat(passCount) { pass ->
        canvas.save()
        if (invertOnPaper && inkRegion != null) {
            if (pass == 1) canvas.clipPath(inkRegion) else canvas.clipOutPath(inkRegion)
        }
        canvas.translate(w / 2f, h * 0.51f)
        canvas.scale(zoom, zoom)
        val inkColor = if (pass == 1) Color(0xFF090909) else Color.White
        shot.blocks.forEachIndexed { i, block ->
            val box = shot.boxes.getOrNull(i) ?: return@forEachIndexed
            val blockStartMs = block.firstStartMs ?: shot.displayStartMs
            val entrance = smooth(((position - blockStartMs + 450f) / 450f).coerceIn(0f, 1f))
            val opacity = posterEffectiveOpacity(entrance, illumination)
            val motion = (1f - entrance) * fontPx * 0.65f
            val direction = i % 4
            val dx = when (direction) { 0 -> -motion; 1 -> motion; else -> 0f }
            val dy = when (direction) { 2 -> motion; 3 -> -motion; else -> 0f }
            canvas.save()
            canvas.translate(box.x, box.y)
            canvas.rotate(box.rotation)
            canvas.scale(box.scale, box.scale)
            drawPosterWordBlock(
                canvas = canvas,
                paint = paint,
                block = block,
                x = -block.widthPx / 2f + dx,
                baselineY = block.collageBaselineOffsetPx + dy,
                positionMs = position,
                color = inkColor,
                unlit = 0.45f,
                opacity = opacity,
                drawAnnotations = true
            )
            canvas.restore()
        }
        canvas.restore()
    }
}

internal fun DrawScope.drawColorFieldShots(
    active: PosterWordLine,
    position: Long,
    seconds: Float,
    seed: Int,
    paint: Paint,
    accent: Color,
    drawBackdrop: Boolean = true,
    collageWidth: Float = Float.NaN,
    illumination: Float = 1f,
    invertOnPaper: Boolean = true
) {
    val layoutWidth = if (collageWidth.isNaN()) size.width else collageWidth
    val shots = prepareColorFieldShots(
        blocks = active.blocks,
        width = layoutWidth,
        height = size.height * 0.65f,
        seed = seed,
        lineStartMs = active.prepared.timeMs,
        lineEndMs = active.prepared.endMs
    )
    drawColorFieldShots(
        active = active,
        shots = shots,
        position = position,
        seconds = seconds,
        paint = paint,
        accent = accent,
        drawBackdrop = drawBackdrop,
        illumination = illumination,
        invertOnPaper = invertOnPaper
    )
}

internal fun DrawScope.colorFieldBackdrop(seed: Int, accent: Color, seconds: Float) {
    val w = size.width; val h = size.height
    val center = Offset(w * 0.5f, h * 0.48f)
    val travel = sin(seconds * 0.17f) * h * 0.035f
    val paper = Color(0xFFB5B5B5)
    when (Math.floorMod(seed, 6)) {
        0 -> {
            rotate(23f, center) { drawRect(paper.copy(alpha = 0.52f), Offset(-w * 0.4f, h * 0.35f + travel), Size(w * 1.8f, h * 0.24f)) }
            rotate(-23f, center) { drawRect(accent.copy(alpha = 0.30f), Offset(-w * 0.4f, h * 0.35f - travel), Size(w * 1.8f, h * 0.24f)) }
        }
        1 -> {
            drawRect(paper, Offset(0f, h * 0.47f + travel), Size(w, h))
            drawRect(accent.copy(alpha = 0.85f), Offset(w * 0.72f, 0f), Size(w * 0.28f, h * 0.47f))
        }
        2 -> rotate(-17f, center) {
            repeat(3) { i ->
                drawRect(
                    if (i == 1) accent.copy(alpha = 0.24f) else paper.copy(alpha = 0.22f + i * 0.18f),
                    Offset(-w * 0.2f, h * (0.12f + i * 0.28f) + travel),
                    Size(w * 1.4f, h * 0.18f)
                )
            }
        }
        3 -> {
            drawRect(paper, Offset(w * 0.58f, 0f), Size(w * 0.42f, h))
            drawRect(Color(0xFF1A1A1A), Offset(0f, 0f), Size(w * 0.58f, h))
            drawRect(accent.copy(alpha = 0.8f), Offset(w * 0.565f, 0f), Size(w * 0.015f, h))
        }
        4 -> {
            drawCircle(accent.copy(alpha = 0.55f), h * 0.45f, center + Offset(w * 0.13f, 0f))
            drawCircle(Color(0xFF141414), h * 0.28f, center + Offset(w * 0.13f, 0f))
            drawRect(paper.copy(alpha = 0.36f), Offset(0f, h * 0.32f), Size(w * 0.44f, h * 0.19f))
        }
        else -> {
            drawRect(accent.copy(alpha = 0.42f), Offset(0f, h * 0.42f), Size(w, h * 0.17f))
            drawRect(paper.copy(alpha = 0.10f), Offset(0f, h * 0.59f), Size(w, h * 0.015f))
        }
    }
    for (row in 0 until 24) for (column in 0 until 48) {
        val p = posterHalftonePoint(row, column)
        drawCircle(
            Color.White.copy(alpha = 0.025f + p * 0.015f),
            0.7f,
            Offset((column + p) * w / 48, (row + p) * h / 24)
        )
    }
    rotate(7f, center) {
        drawLine(Color.White.copy(alpha = 0.16f), Offset(w * 0.81f, -h), Offset(w * 0.81f, h * 2), 0.8f)
        drawLine(Color.White.copy(alpha = 0.16f), Offset(-w, h * 0.38f), Offset(w * 2, h * 0.38f), 0.8f)
        repeat(25) { i ->
            drawLine(
                Color.White.copy(alpha = 0.055f),
                Offset(i * w * 0.02f, 0f),
                Offset(i * w * 0.02f + h * 0.3f, h * 0.3f),
                0.7f
            )
        }
    }
}

internal fun posterHalftonePoint(row: Int, column: Int): Float {
    var mixed = row * 73856093 xor column * 19349663
    mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
    return ((mixed xor (mixed ushr 16)) and 0xffff).toFloat() / 65535f
}

/** Editorial print composition: the sung line sits inside a ruled page frame constrained
 * between the upper/lower horizontal guides. Red/cyan chromatic ghosts converge on the
 * primary body glyphs only while Ruby and inline pronunciation stay crisp monochrome. */
internal fun DrawScope.drawSonnetComposition(
    active: PosterWordLine,
    pages: List<PosterCollagePage>,
    position: Long,
    seconds: Float,
    seed: Int,
    particles: List<Triple<Float, Float, Float>>,
    paint: Paint,
    drawBackdrop: Boolean = true,
    sonnetCache: SonnetBackdropCache? = null,
    illumination: Float = 1f
) {
    val w = size.width; val h = size.height
    if (drawBackdrop) {
        val cache = sonnetCache ?: prepareSonnetBackdropCache(active.source.text, seed, paint, h * 0.62f)
        sonnetBackdrop(seed, seconds, particles, paint, cache)
    }
    val canvas = drawContext.canvas.nativeCanvas
    val fontPx = paint.textSize
    val lineElapsed = ((position - active.prepared.timeMs) / 1000f).coerceAtLeast(0f)
    val sceneIn = smooth((lineElapsed / 0.55f).coerceIn(0f, 1f))
    val zoom = 0.97f + sceneIn * 0.03f + sin(seconds * 0.19f) * 0.010f
    val page = selectCollagePage(pages, position)
    val bias = collageCameraBias(page, position, maxBiasX = w * 0.03f, maxBiasY = 0f)
    val glow = posterEffectiveGlow(fontPx * 0.12f, illumination)

    canvas.save()
    canvas.translate(w / 2f + bias.x, h * 0.51f)
    canvas.scale(zoom, zoom)
    page.blocks.forEachIndexed { i, block ->
        val box = page.boxes.getOrNull(i) ?: return@forEachIndexed
        val blockStartMs = block.firstStartMs ?: page.displayStartMs
        val entrance = smooth(((position - blockStartMs + 450f) / 450f).coerceIn(0f, 1f)) * sceneIn
        val opacity = posterEffectiveOpacity(entrance, illumination)
        val motion = (1f - entrance) * fontPx * 0.55f
        val direction = i % 4
        val dx = when (direction) { 0 -> -motion; 1 -> motion; else -> 0f }
        val dy = when (direction) { 2 -> motion; 3 -> -motion; else -> 0f }
        canvas.save()
        canvas.translate(box.x + dx, box.y + dy)
        canvas.rotate(box.rotation + (1f - entrance) * if (i % 2 == 0) 12f else -12f)
        canvas.scale(box.scale, box.scale)
        drawPosterWordBlock(
            canvas = canvas,
            paint = paint,
            block = block,
            x = -block.widthPx / 2f,
            baselineY = block.collageBaselineOffsetPx,
            positionMs = position,
            color = Color.White,
            unlit = 0.27f,
            opacity = opacity,
            glow = glow,
            drawAnnotations = true,
            chromaticSplitPx = fontPx * 0.045f
        )
        canvas.restore()
    }
    canvas.restore()
}

internal fun DrawScope.sonnetBackdrop(
    seed: Int,
    seconds: Float,
    particles: List<Triple<Float, Float, Float>>,
    paint: Paint,
    cache: SonnetBackdropCache
) {
    val w = size.width; val h = size.height
    val random = Random(seed)
    val rule = Color.White.copy(alpha = 0.30f)
    val fx = w * 0.07f; val fy = h * 0.13f; val fw = w * 0.86f; val fh = h * 0.72f
    drawRect(rule, Offset(fx, fy), Size(fw, fh), style = Stroke(1.1f))
    drawRect(
        rule.copy(alpha = 0.16f),
        Offset(fx + w * 0.012f, fy + w * 0.012f),
        Size(fw - w * 0.024f, fh - w * 0.024f),
        style = Stroke(0.6f)
    )
    listOf(Offset(fx, fy), Offset(fx + fw, fy), Offset(fx, fy + fh), Offset(fx + fw, fy + fh)).forEach { corner ->
        val sx = if (corner.x < w / 2) 1f else -1f; val sy = if (corner.y < h / 2) 1f else -1f
        drawLine(rule, corner, corner + Offset(sx * h * 0.028f, 0f), 1.2f)
        drawLine(rule, corner, corner + Offset(0f, sy * h * 0.028f), 1.2f)
    }
    val initial = cache.initial ?: return
    val canvas = drawContext.canvas.nativeCanvas
    val original = paint.textSize
    paint.clearShadowLayer(); paint.style = Paint.Style.STROKE
    paint.strokeWidth = original * 0.014f; paint.color = Color.White.copy(alpha = 0.10f).toArgb()
    paint.textSize = h * 0.62f
    canvas.save()
    canvas.translate(w * (0.72f + sin(seconds * 0.07f) * 0.015f), h * 0.62f)
    canvas.rotate(-6f + sin(seconds * 0.11f) * 2f)
    canvas.drawText(initial, -cache.initialWidthPx / 2f, 0f, paint)
    canvas.restore()
    paint.textSize = original; paint.style = Paint.Style.FILL
    paint.textSize = original * 0.24f; paint.color = Color.White.copy(alpha = 0.5f).toArgb()
    canvas.save(); canvas.translate(fx + h * 0.012f, fy + fh * 0.6f); canvas.rotate(-90f)
    canvas.drawText(cache.slug, 0f, 0f, paint); canvas.restore()
    repeat(5) { i ->
        val y = fy + fh * (0.12f + i * 0.19f)
        drawLine(rule.copy(alpha = 0.24f), Offset(fx, y), Offset(fx + h * (0.018f + random.nextFloat() * 0.03f), y), 1f)
        drawLine(rule.copy(alpha = 0.24f), Offset(fx + fw, y), Offset(fx + fw - h * (0.018f + random.nextFloat() * 0.03f), y), 1f)
    }
    paint.textSize = original
    drawLine(rule.copy(alpha = 0.20f), Offset(fx, h * 0.335f), Offset(fx + fw, h * 0.335f), 0.7f)
    drawLine(rule.copy(alpha = 0.20f), Offset(fx, h * 0.685f), Offset(fx + fw, h * 0.685f), 0.7f)
    particles.take(160).forEachIndexed { i, p ->
        var mixed = (i * 31 + (seconds * 24).toInt()) * -0x61c88647
        mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
        mixed = mixed xor (mixed ushr 16)
        val gx = (mixed and 0xffff).toFloat() / 65535f * w
        val gy = ((mixed ushr 16) and 0xffff).toFloat() / 65535f * h
        drawCircle(Color.White.copy(alpha = 0.05f * p.third), 0.6f, Offset(gx, gy))
    }
    for (row in 0 until 9) for (column in 0 until 14) {
        val dot = posterHalftonePoint(row + seed, column)
        drawCircle(
            Color.White.copy(alpha = 0.05f + dot * 0.06f),
            0.5f + dot * 0.9f,
            Offset(fx + w * 0.02f + column * w * 0.014f, fy + fh * 0.72f + row * w * 0.014f)
        )
    }
    drawRect(
        Brush.radialGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)),
            Offset(w / 2f, h * 0.5f),
            h * 0.78f
        )
    )
}
