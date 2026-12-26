package com.ella.music.ui.poster.lyric.scenes

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.ella.music.ui.poster.lyric.core.PosterCollagePage
import com.ella.music.ui.poster.lyric.core.PosterLyricConfig
import com.ella.music.ui.poster.lyric.core.PosterLyricState
import com.ella.music.ui.poster.lyric.core.PosterStageInsets
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PosterWordLine
import com.ella.music.ui.poster.lyric.core.PosterWordLineCache
import com.ella.music.ui.poster.lyric.core.SonnetBackdropCache
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.fitPosterTextMeasured
import com.ella.music.ui.poster.lyric.core.posterCollagePages
import com.ella.music.ui.poster.lyric.core.posterEffectiveGlow
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.posterHalftonePoint
import com.ella.music.ui.poster.lyric.core.prepareSonnetBackdropCache
import com.ella.music.ui.poster.lyric.core.selectCollagePage
import com.ella.music.ui.poster.lyric.core.smoothStep
import com.ella.music.ui.poster.lyric.hud.PosterBottomCompanionHud
import com.ella.music.ui.poster.lyric.hud.PosterTopOverlapHud
import kotlin.math.sin
import kotlin.random.Random

/**
 * Keeps the top overlapping line above the `0.13h` editorial frame and restores upstream's
 * `0.11h` bottom clearance for companion rows.
 */
internal val SONNET_STAGE_INSETS = PosterStageInsets(
    topFraction = 0.045f,
    bottomFraction = 0.11f,
    horizontalFraction = 0.10f
)

private data class SonnetWordLineKey(
    val lineIndex: Int,
    val line: LyricLine,
    val nextLine: LyricLine?
)

private class SonnetHalftoneGridCache {
    private data class Entry(
        val width: Float,
        val height: Float,
        val seed: Int,
        val isOverlay: Boolean,
        val smallDots: List<Offset>,
        val largeDots: List<Offset>
    )

    private val entries = ArrayDeque<Entry>(2)

    @Synchronized
    fun getOrBuild(
        width: Float,
        height: Float,
        seed: Int,
        isOverlay: Boolean,
        fx: Float,
        fy: Float,
        fh: Float
    ): Pair<List<Offset>, List<Offset>> {
        for (i in entries.indices) {
            val entry = entries[i]
            if (entry.width == width &&
                entry.height == height &&
                entry.seed == seed &&
                entry.isOverlay == isOverlay
            ) {
                if (i != 0) {
                    entries.removeAt(i)
                    entries.addFirst(entry)
                }
                return entry.smallDots to entry.largeDots
            }
        }
        val rows = if (isOverlay) 6 else 9
        val cols = if (isOverlay) 10 else 14
        val dotStep = if (isOverlay) minOf(width, height) * 0.014f else width * 0.014f
        val dotTopFrac = if (isOverlay) 0.74f else 0.72f
        val smallDots = ArrayList<Offset>(rows * cols / 2 + 1)
        val largeDots = ArrayList<Offset>(rows * cols / 2 + 1)
        for (row in 0 until rows) {
            for (column in 0 until cols) {
                val dot = posterHalftonePoint(row + seed, column)
                val pt = Offset(fx + width * 0.02f + column * dotStep, fy + fh * dotTopFrac + row * dotStep)
                if (dot >= 0.5f) largeDots.add(pt) else smallDots.add(pt)
            }
        }
        if (entries.size >= 2) entries.removeLast()
        entries.addFirst(Entry(width, height, seed, isOverlay, smallDots, largeDots))
        return smallDots to largeDots
    }
}

private val SONNET_HALFTONE_CACHE = SonnetHalftoneGridCache()

/**
 * Draws Sonnet's editorial print stage for both [PosterSurfaceMode.FullScreen] and
 * [PosterSurfaceMode.DesktopOverlay] (using cached initial/slug metrics with zero per-frame
 * `measureText` calls and batched `drawPoints` grain/halftone).
 */
internal fun DrawScope.drawSonnetBackdrop(
    seed: Int,
    ambientSeconds: Float,
    particles: List<Triple<Float, Float, Float>>,
    paint: Paint,
    cache: SonnetBackdropCache,
    surfaceMode: PosterSurfaceMode
) {
    val isOverlay = when (surfaceMode) {
        PosterSurfaceMode.FullScreen -> false
        is PosterSurfaceMode.DesktopOverlay -> {
            if (!surfaceMode.showBackdrop) return
            true
        }
    }
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    if (!isOverlay) {
        drawRect(Color(0xFF060709))
    }

    val canvas = drawContext.canvas.nativeCanvas
    val originalTextSize = paint.textSize

    val fx: Float
    val fy: Float
    val fw: Float
    val fh: Float
    if (isOverlay) {
        fx = w * 0.03f
        fy = h * 0.06f
        fw = w * 0.94f
        fh = h * 0.88f
        drawRect(Color.White.copy(alpha = 0.22f), Offset(fx, fy), Size(fw, fh), style = Stroke(0.9f))
    } else {
        val rule = Color.White.copy(alpha = 0.30f)
        fx = w * 0.07f
        fy = h * 0.13f
        fw = w * 0.86f
        fh = h * 0.72f
        drawRect(rule, Offset(fx, fy), Size(fw, fh), style = Stroke(1.1f))
        drawRect(
            rule.copy(alpha = 0.16f),
            Offset(fx + w * 0.012f, fy + w * 0.012f),
            Size(fw - w * 0.024f, fh - w * 0.024f),
            style = Stroke(0.6f)
        )
        listOf(
            Offset(fx, fy),
            Offset(fx + fw, fy),
            Offset(fx, fy + fh),
            Offset(fx + fw, fy + fh)
        ).forEach { corner ->
            val sx = if (corner.x < w / 2f) 1f else -1f
            val sy = if (corner.y < h / 2f) 1f else -1f
            drawLine(rule, corner, corner + Offset(sx * h * 0.028f, 0f), 1.2f)
            drawLine(rule, corner, corner + Offset(0f, sy * h * 0.028f), 1.2f)
        }
        val random = Random(seed)
        repeat(5) { i ->
            val y = fy + fh * (0.12f + i * 0.19f)
            drawLine(
                rule.copy(alpha = 0.24f),
                Offset(fx, y),
                Offset(fx + h * (0.018f + random.nextFloat() * 0.03f), y),
                1f
            )
            drawLine(
                rule.copy(alpha = 0.24f),
                Offset(fx + fw, y),
                Offset(fx + fw - h * (0.018f + random.nextFloat() * 0.03f), y),
                1f
            )
        }
        drawLine(rule.copy(alpha = 0.20f), Offset(fx, h * 0.335f), Offset(fx + fw, h * 0.335f), 0.7f)
        drawLine(rule.copy(alpha = 0.20f), Offset(fx, h * 0.685f), Offset(fx + fw, h * 0.685f), 0.7f)
    }

    val initial = cache.initial
    if (initial != null) {
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = originalTextSize * 0.014f
        paint.color = Color.White.copy(alpha = if (isOverlay) 0.12f else 0.10f).toArgb()
        paint.textSize = if (isOverlay) h * 0.9f else h * 0.62f
        val xFrac = (if (isOverlay) 0.78f else 0.72f) + sin(ambientSeconds * 0.07f) * 0.015f
        val yFrac = if (isOverlay) 0.72f else 0.62f
        canvas.save()
        canvas.translate(w * xFrac, h * yFrac)
        canvas.rotate(-6f + sin(ambientSeconds * 0.11f) * 2f)
        canvas.drawText(initial, -cache.initialWidthPx / 2f, 0f, paint)
        canvas.restore()
    }

    if (!isOverlay) {
        paint.clearShadowLayer()
        paint.style = Paint.Style.FILL
        paint.textSize = originalTextSize * 0.24f
        paint.color = Color.White.copy(alpha = 0.5f).toArgb()
        canvas.save()
        canvas.translate(fx + h * 0.012f, fy + fh * 0.6f)
        canvas.rotate(-90f)
        canvas.drawText(cache.slug, 0f, 0f, paint)
        canvas.restore()
    }

    paint.textSize = originalTextSize
    paint.style = Paint.Style.FILL

    val grainCount = minOf(particles.size, if (isOverlay) 80 else 160)
    if (grainCount > 0) {
        val grainDim = ArrayList<Offset>(grainCount / 2 + 1)
        val grainBright = ArrayList<Offset>(grainCount / 2 + 1)
        val frameTick = (ambientSeconds * 24f).toInt()
        for (i in 0 until grainCount) {
            var mixed = (i * 31 + frameTick) * -0x61c88647
            mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
            mixed = mixed xor (mixed ushr 16)
            val gx = (mixed and 0xffff).toFloat() / 65535f * w
            val gy = ((mixed ushr 16) and 0xffff).toFloat() / 65535f * h
            val pt = Offset(gx, gy)
            if (particles[i].third >= 0.5f) grainBright.add(pt) else grainDim.add(pt)
        }
        if (grainDim.isNotEmpty()) {
            drawPoints(
                points = grainDim,
                pointMode = PointMode.Points,
                color = Color.White.copy(alpha = 0.015f),
                strokeWidth = 1.2f,
                cap = StrokeCap.Round
            )
        }
        if (grainBright.isNotEmpty()) {
            drawPoints(
                points = grainBright,
                pointMode = PointMode.Points,
                color = Color.White.copy(alpha = 0.038f),
                strokeWidth = 1.2f,
                cap = StrokeCap.Round
            )
        }
    }

    val (smallDots, largeDots) = SONNET_HALFTONE_CACHE.getOrBuild(
        width = w,
        height = h,
        seed = seed,
        isOverlay = isOverlay,
        fx = fx,
        fy = fy,
        fh = fh
    )
    if (smallDots.isNotEmpty()) {
        drawPoints(
            points = smallDots,
            pointMode = PointMode.Points,
            color = Color.White.copy(alpha = 0.065f),
            strokeWidth = 1.4f,
            cap = StrokeCap.Round
        )
    }
    if (largeDots.isNotEmpty()) {
        drawPoints(
            points = largeDots,
            pointMode = PointMode.Points,
            color = Color.White.copy(alpha = 0.095f),
            strokeWidth = 2.4f,
            cap = StrokeCap.Round
        )
    }

    if (!isOverlay) {
        drawRect(
            Brush.radialGradient(
                listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)),
                Offset(w / 2f, h * 0.5f),
                h * 0.78f
            )
        )
    }
}

/**
 * Draws Sonnet's editorial backdrop (using [sonnetCache] without per-frame `measureText`) and
 * chromatic-ghost lyric collage with desktop overlay readability outlines and shadows.
 */
internal fun DrawScope.drawSonnetForeground(
    active: PosterWordLine,
    pages: List<PosterCollagePage>,
    positionMs: Long,
    ambientSeconds: Float,
    seed: Int,
    particles: List<Triple<Float, Float, Float>>,
    paint: Paint,
    sonnetCache: SonnetBackdropCache?,
    surfaceMode: PosterSurfaceMode,
    illumination: Float = 1f
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val needsBackdrop = when (surfaceMode) {
        PosterSurfaceMode.FullScreen -> true
        is PosterSurfaceMode.DesktopOverlay -> surfaceMode.showBackdrop
    }
    if (needsBackdrop) {
        val initialSize = if (surfaceMode is PosterSurfaceMode.DesktopOverlay) h * 0.9f else h * 0.62f
        val resolvedCache = sonnetCache ?: prepareSonnetBackdropCache(
            text = active.source.text,
            seed = seed,
            paint = paint,
            initialTextSizePx = initialSize
        )
        drawSonnetBackdrop(
            seed = seed,
            ambientSeconds = ambientSeconds,
            particles = particles,
            paint = paint,
            cache = resolvedCache,
            surfaceMode = surfaceMode
        )
    }

    val canvas = drawContext.canvas.nativeCanvas
    val fontPx = paint.textSize.coerceAtLeast(1f)
    val lineElapsed = ((positionMs - active.prepared.timeMs) / 1000f).coerceAtLeast(0f)
    val sceneIn = smoothStep((lineElapsed / 0.55f).coerceIn(0f, 1f))
    val zoom = 0.97f + sceneIn * 0.03f + sin(ambientSeconds * 0.19f) * 0.010f
    val page = selectCollagePage(pages, positionMs)
    val bias = posterCollageCameraBias(page, positionMs, maxBiasX = w * 0.03f, maxBiasY = 0f)
    val glow = posterEffectiveGlow(fontPx * 0.12f, illumination)

    val overlayMode = surfaceMode as? PosterSurfaceMode.DesktopOverlay
    val outlineColor: Color?
    val outlineWidth: Float
    if (overlayMode != null) {
        outlineColor = overlayMode.resolveOutlineColor(Color.White)
        outlineWidth = if (outlineColor != null) overlayMode.outlineWidthPx else 0f
    } else {
        outlineColor = null
        outlineWidth = 0f
    }
    val shadowColor = if (overlayMode != null) Color.Black.copy(alpha = 0.60f) else null
    val shadowRadius = if (overlayMode != null) (fontPx * 0.16f).coerceAtLeast(2.5f) else 0f

    canvas.save()
    canvas.translate(w / 2f + bias.x, h * 0.51f)
    canvas.scale(zoom, zoom)
    page.blocks.forEachIndexed { i, block ->
        val box = page.boxes.getOrNull(i) ?: return@forEachIndexed
        val blockStartMs = block.firstStartMs ?: page.displayStartMs
        val entrance = smoothStep(((positionMs - blockStartMs + 450f) / 450f).coerceIn(0f, 1f)) * sceneIn
        val opacity = posterEffectiveOpacity(entrance, illumination)
        val motion = (1f - entrance) * fontPx * 0.9f
        val direction = i % 4
        val dx = when (direction) {
            0 -> -motion
            1 -> motion
            else -> 0f
        }
        val dy = when (direction) {
            2 -> motion
            3 -> -motion
            else -> 0f
        }
        canvas.save()
        canvas.translate(box.x + dx, box.y + dy)
        canvas.rotate(box.rotation + (1f - entrance) * if (i % 2 == 0) 14f else -14f)
        canvas.scale(box.scale, box.scale)
        drawPosterWordBlock(
            canvas = canvas,
            paint = paint,
            block = block,
            x = -block.widthPx / 2f,
            baselineY = block.collageBaselineOffsetPx,
            positionMs = positionMs,
            color = Color.White,
            unlit = 0.27f,
            opacity = opacity,
            glow = glow,
            drawAnnotations = true,
            chromaticSplitPx = fontPx * 0.045f,
            strokeOutlineColor = outlineColor,
            strokeOutlineWidthPx = outlineWidth,
            readabilityShadowColor = shadowColor,
            readabilityShadowRadiusPx = shadowRadius
        )
        canvas.restore()
    }
    canvas.restore()
}

@Composable
internal fun SonnetLyricScene(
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

    val particles = remember {
        Random(615).let { r -> List(100) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }
    }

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

    val safeFocusIndex = state.safeFocusIndex
    val activeLine = state.lyrics.getOrNull(safeFocusIndex)
    val nextLine = state.lyrics.getOrNull(safeFocusIndex + 1)
    val activeWordLine = remember(activeLine, nextLine, safeFocusIndex, wordLineCache) {
        if (activeLine == null) {
            null
        } else {
            wordLineCache.getOrBuild(
                SonnetWordLineKey(safeFocusIndex, activeLine, nextLine)
            ) {
                buildPosterWordLine(
                    line = activeLine,
                    nextLine = nextLine,
                    paint = paint,
                    config = VocalRenderConfig(
                        fauxWordTimingEnabled = config.fauxWordTimingEnabled,
                        showRuby = config.showRuby,
                        showPronunciation = config.showPronunciation,
                        alignPronunciation = config.pronunciationAligned
                    ),
                    grouping = PosterWordGrouping.COLLAGE,
                    pronunciationBelow = config.pronunciationBelow
                )
            }
        }
    }

    val collagePages = remember(activeWordLine, viewport.width, viewport.height, fontPx) {
        if (activeWordLine == null || viewport.width <= 0 || viewport.height <= 0) {
            emptyList()
        } else {
            posterCollagePages(
                blocks = activeWordLine.blocks,
                width = viewport.width.toFloat(),
                height = viewport.height * 0.65f,
                seed = activeWordLine.source.text.hashCode(),
                sonnet = true,
                lineStartMs = activeWordLine.prepared.timeMs,
                lineEndMs = activeWordLine.prepared.endMs
            )
        }
    }

    val resolvedFallback = fallbackTitle.ifBlank { stringResource(R.string.player_no_lyrics) }
    val fittedFallbackTitle = remember(resolvedFallback, paint, viewport.width) {
        fitPosterTextMeasured(
            text = resolvedFallback,
            paint = paint,
            maxWidthPx = viewport.width * 0.74f,
            minFitScale = 0.25f
        )
    }

    val sonnetSeed = activeLine?.text?.hashCode() ?: resolvedFallback.hashCode()
    val backdropText = activeLine?.text ?: if (state.lyrics.isEmpty()) resolvedFallback else ""
    val sonnetBackdropCache = remember(backdropText, sonnetSeed, paint, viewport.height) {
        if (viewport.height > 0) {
            prepareSonnetBackdropCache(
                text = backdropText,
                seed = sonnetSeed,
                paint = paint,
                initialTextSizePx = viewport.height * 0.62f
            )
        } else {
            null
        }
    }

    val queueState by state.queueState

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val ambientSec = state.ambientSeconds.value
            val illumination = state.focusIllumination.value
            when {
                state.lyrics.isEmpty() -> {
                    val resolvedCache = sonnetBackdropCache ?: prepareSonnetBackdropCache(
                        text = resolvedFallback,
                        seed = sonnetSeed,
                        paint = paint,
                        initialTextSizePx = size.height * 0.62f
                    )
                    drawSonnetBackdrop(
                        seed = sonnetSeed,
                        ambientSeconds = ambientSec,
                        particles = particles,
                        paint = paint,
                        cache = resolvedCache,
                        surfaceMode = PosterSurfaceMode.FullScreen
                    )
                    val native = drawContext.canvas.nativeCanvas
                    paint.clearShadowLayer()
                    paint.style = Paint.Style.FILL
                    paint.color = Color.White.copy(alpha = posterEffectiveOpacity(0.8f, illumination)).toArgb()
                    native.save()
                    native.translate(size.width / 2f, size.height / 2f)
                    native.scale(fittedFallbackTitle.scale, fittedFallbackTitle.scale)
                    native.drawText(fittedFallbackTitle.text, -fittedFallbackTitle.widthPx / 2f, 0f, paint)
                    native.restore()
                }
                activeWordLine == null -> {
                    val resolvedCache = sonnetBackdropCache ?: prepareSonnetBackdropCache(
                        text = "",
                        seed = sonnetSeed,
                        paint = paint,
                        initialTextSizePx = size.height * 0.62f
                    )
                    drawSonnetBackdrop(
                        seed = sonnetSeed,
                        ambientSeconds = ambientSec,
                        particles = particles,
                        paint = paint,
                        cache = resolvedCache,
                        surfaceMode = PosterSurfaceMode.FullScreen
                    )
                }
                else -> {
                    drawSonnetForeground(
                        active = activeWordLine,
                        pages = collagePages,
                        positionMs = state.position.value,
                        ambientSeconds = ambientSec,
                        seed = sonnetSeed,
                        particles = particles,
                        paint = paint,
                        sonnetCache = sonnetBackdropCache,
                        surfaceMode = PosterSurfaceMode.FullScreen,
                        illumination = illumination
                    )
                }
            }
        }

        if (state.lyrics.isNotEmpty()) {
            PosterTopOverlapHud(
                lyrics = state.lyrics,
                secondaryIndex = queueState.secondaryTopIndex,
                stageInsets = SONNET_STAGE_INSETS,
                position = state.position,
                fontFamily = config.fontFamily,
                fontScale = config.fontScale,
                fauxWordTimingEnabled = config.fauxWordTimingEnabled
            )
            PosterBottomCompanionHud(
                focusIndex = safeFocusIndex,
                wordLine = activeWordLine,
                translation = activeLine?.translation,
                showTranslation = config.showTranslation,
                stageInsets = SONNET_STAGE_INSETS,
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
