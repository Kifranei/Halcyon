package com.ella.music.ui.poster.lyric.scenes

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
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
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PosterWordLineCache
import com.ella.music.ui.poster.lyric.core.PreparedColorFieldShot
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.fitPosterTextMeasured
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.posterHalftonePoint
import com.ella.music.ui.poster.lyric.core.prepareColorFieldShots
import com.ella.music.ui.poster.lyric.core.selectColorFieldShot
import com.ella.music.ui.poster.lyric.core.smoothStep
import com.ella.music.ui.poster.lyric.hud.PosterBottomCompanionHud
import com.ella.music.ui.poster.lyric.hud.PosterTopOverlapHud
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.sin

private val COLOR_FIELD_STAGE_INSETS = PosterStageInsets(
    topFraction = 0.08f,
    bottomFraction = 0.11f,
    horizontalFraction = 0.10f
)

private data class ColorFieldWordLineKey(
    val lineIndex: Int,
    val line: LyricLine,
    val nextLine: LyricLine?
)

private data class NormalizedHalftoneDot(
    val nx: Float,
    val ny: Float,
    val bright: Boolean
)

private val FULL_SCREEN_HALFTONE_DOTS: List<NormalizedHalftoneDot> by lazy(LazyThreadSafetyMode.NONE) {
    buildList(24 * 48) {
        for (row in 0 until 24) {
            for (column in 0 until 48) {
                val p = posterHalftonePoint(row, column)
                add(NormalizedHalftoneDot((column + p) / 48f, (row + p) / 24f, p >= 0.5f))
            }
        }
    }
}

private val OVERLAY_HALFTONE_DOTS: List<NormalizedHalftoneDot> by lazy(LazyThreadSafetyMode.NONE) {
    buildList(12 * 24) {
        for (row in 0 until 12) {
            for (column in 0 until 24) {
                val p = posterHalftonePoint(row, column)
                add(NormalizedHalftoneDot((column + p) / 24f, (row + p) / 12f, p >= 0.5f))
            }
        }
    }
}

private class ColorFieldHalftonePointsCache {
    private data class Entry(
        val width: Float,
        val height: Float,
        val isOverlay: Boolean,
        val dimPoints: List<Offset>,
        val brightPoints: List<Offset>
    )

    private val entries = ArrayDeque<Entry>(2)

    @Synchronized
    fun getOrBuild(width: Float, height: Float, isOverlay: Boolean): Pair<List<Offset>, List<Offset>> {
        for (i in entries.indices) {
            val entry = entries[i]
            if (entry.width == width && entry.height == height && entry.isOverlay == isOverlay) {
                if (i != 0) {
                    entries.removeAt(i)
                    entries.addFirst(entry)
                }
                return entry.dimPoints to entry.brightPoints
            }
        }
        val dots = if (isOverlay) OVERLAY_HALFTONE_DOTS else FULL_SCREEN_HALFTONE_DOTS
        val dimPoints = ArrayList<Offset>(dots.size / 2 + 1)
        val brightPoints = ArrayList<Offset>(dots.size / 2 + 1)
        for (dot in dots) {
            val pt = Offset(dot.nx * width, dot.ny * height)
            if (dot.bright) brightPoints.add(pt) else dimPoints.add(pt)
        }
        if (entries.size >= 2) entries.removeLast()
        entries.addFirst(Entry(width, height, isOverlay, dimPoints, brightPoints))
        return dimPoints to brightPoints
    }
}

private val COLOR_FIELD_HALFTONE_CACHE = ColorFieldHalftonePointsCache()

/**
 * Mirrors [drawColorFieldBackdrop]'s light paper regions so the inverted dark-ink pass only
 * covers areas that are actually bright, ensuring dark ink never lands on a dark field.
 */
internal fun cinematicInkRegion(
    size: Size,
    seconds: Float,
    seed: Int,
    accentLuminance: Float = 0f
): Path {
    val w = size.width
    val h = size.height
    val travel = sin(seconds * 0.17f) * h * 0.035f
    fun band(degrees: Float, left: Float, y: Float, width: Float, height: Float): Path =
        Path().apply {
            addRect(left, y, left + width, y + height, Path.Direction.CW)
            transform(Matrix().apply { setRotate(degrees, w / 2f, h * 0.48f) })
        }
    return when (Math.floorMod(seed, 6)) {
        0 -> band(23f, -w * 0.4f, h * 0.35f + travel, w * 1.8f, h * 0.24f).apply {
            op(
                band(-23f, -w * 0.4f, h * 0.35f - travel, w * 1.8f, h * 0.24f),
                Path.Op.INTERSECT
            )
        }
        1 -> Path().apply {
            addRect(0f, h * 0.47f + travel, w, h * 1.47f + travel, Path.Direction.CW)
            if (accentLuminance > 0.45f) {
                addRect(w * 0.72f, 0f, w, h * 0.47f, Path.Direction.CW)
            }
        }
        2 -> band(-17f, -w * 0.2f, h * 0.68f + travel, w * 1.4f, h * 0.18f).apply {
            if (accentLuminance > 0.45f) {
                op(
                    band(-17f, -w * 0.2f, h * 0.40f + travel, w * 1.4f, h * 0.18f),
                    Path.Op.UNION
                )
            }
        }
        3 -> Path().apply {
            addRect(w * 0.58f, 0f, w, h, Path.Direction.CW)
        }
        4 -> Path().apply {
            addRect(0f, h * 0.32f, w * 0.44f, h * 0.51f, Path.Direction.CW)
            if (accentLuminance > 0.45f) {
                val disc = Path().apply {
                    addCircle(w * 0.63f, h * 0.48f, h * 0.45f, Path.Direction.CW)
                }
                val core = Path().apply {
                    addCircle(w * 0.63f, h * 0.48f, h * 0.28f, Path.Direction.CW)
                }
                disc.op(core, Path.Op.DIFFERENCE)
                op(disc, Path.Op.UNION)
            }
        }
        else -> if (accentLuminance > 0.45f) {
            Path().apply {
                addRect(0f, h * 0.42f, w, h * 0.59f, Path.Direction.CW)
            }
        } else {
            Path()
        }
    }
}

/**
 * Draws the ColorField geometric stage for both [PosterSurfaceMode.FullScreen] (dark base +
 * opaque paper slabs + batched 24x48 halftone) and [PosterSurfaceMode.DesktopOverlay]
 * (translucent slabs with no dark base, or skipped entirely when `showBackdrop` is false).
 */
internal fun DrawScope.drawColorFieldBackdrop(
    seed: Int,
    accent: Color,
    ambientSeconds: Float,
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

    val center = Offset(w * 0.5f, h * 0.48f)
    val travel = sin(ambientSeconds * 0.17f) * h * 0.035f
    val paper = Color(0xFFB5B5B5)

    when (Math.floorMod(seed, 6)) {
        0 -> {
            rotate(23f, center) {
                drawRect(
                    paper.copy(alpha = if (isOverlay) 0.16f else 0.52f),
                    Offset(-w * 0.4f, h * 0.35f + travel),
                    Size(w * 1.8f, h * 0.24f)
                )
            }
            rotate(-23f, center) {
                drawRect(
                    accent.copy(alpha = if (isOverlay) 0.14f else 0.30f),
                    Offset(-w * 0.4f, h * 0.35f - travel),
                    Size(w * 1.8f, h * 0.24f)
                )
            }
        }
        1 -> {
            drawRect(
                if (isOverlay) paper.copy(alpha = 0.14f) else paper,
                Offset(0f, h * 0.47f + travel),
                Size(w, h)
            )
            drawRect(
                accent.copy(alpha = if (isOverlay) 0.22f else 0.85f),
                Offset(w * 0.72f, 0f),
                Size(w * 0.28f, h * 0.47f)
            )
        }
        2 -> rotate(-17f, center) {
            repeat(3) { i ->
                val slabColor = if (i == 1) {
                    accent.copy(alpha = if (isOverlay) 0.12f else 0.24f)
                } else {
                    paper.copy(alpha = if (isOverlay) 0.07f + i * 0.05f else 0.22f + i * 0.18f)
                }
                drawRect(
                    slabColor,
                    Offset(-w * 0.2f, h * (0.12f + i * 0.28f) + travel),
                    Size(w * 1.4f, h * 0.18f)
                )
            }
        }
        3 -> {
            drawRect(
                if (isOverlay) paper.copy(alpha = 0.12f) else paper,
                Offset(w * 0.58f, 0f),
                Size(w * 0.42f, h)
            )
            drawRect(
                if (isOverlay) Color(0xFF1A1A1A).copy(alpha = 0.16f) else Color(0xFF1A1A1A),
                Offset(0f, 0f),
                Size(w * 0.58f, h)
            )
            drawRect(
                accent.copy(alpha = if (isOverlay) 0.45f else 0.8f),
                Offset(w * 0.565f, 0f),
                Size(w * 0.015f, h)
            )
        }
        4 -> {
            drawCircle(
                accent.copy(alpha = if (isOverlay) 0.22f else 0.55f),
                h * 0.45f,
                center + Offset(w * 0.13f, 0f)
            )
            drawCircle(
                if (isOverlay) Color(0xFF141414).copy(alpha = 0.22f) else Color(0xFF141414),
                h * 0.28f,
                center + Offset(w * 0.13f, 0f)
            )
            drawRect(
                paper.copy(alpha = if (isOverlay) 0.10f else 0.36f),
                Offset(0f, h * 0.32f),
                Size(w * 0.44f, h * 0.19f)
            )
        }
        else -> {
            drawRect(
                accent.copy(alpha = if (isOverlay) 0.16f else 0.42f),
                Offset(0f, h * 0.42f),
                Size(w, h * 0.17f)
            )
            drawRect(
                paper.copy(alpha = if (isOverlay) 0.06f else 0.10f),
                Offset(0f, h * 0.59f),
                Size(w, h * 0.015f)
            )
        }
    }

    val (dimPoints, brightPoints) = COLOR_FIELD_HALFTONE_CACHE.getOrBuild(w, h, isOverlay)
    if (dimPoints.isNotEmpty()) {
        drawPoints(
            points = dimPoints,
            pointMode = PointMode.Points,
            color = Color.White.copy(alpha = if (isOverlay) 0.058f else 0.029f),
            strokeWidth = 1.4f,
            cap = StrokeCap.Round
        )
    }
    if (brightPoints.isNotEmpty()) {
        drawPoints(
            points = brightPoints,
            pointMode = PointMode.Points,
            color = Color.White.copy(alpha = if (isOverlay) 0.072f else 0.036f),
            strokeWidth = 1.4f,
            cap = StrokeCap.Round
        )
    }

    rotate(7f, center) {
        val guideAlpha = if (isOverlay) 0.10f else 0.16f
        drawLine(Color.White.copy(alpha = guideAlpha), Offset(w * 0.81f, -h), Offset(w * 0.81f, h * 2), 0.8f)
        drawLine(Color.White.copy(alpha = guideAlpha), Offset(-w, h * 0.38f), Offset(w * 2, h * 0.38f), 0.8f)
        if (!isOverlay) {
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
}

/**
 * Draws the active ColorField shot backdrop and foreground words with inverted ink passes
 * over bright paper slabs and readability strokes/shadows in desktop overlay mode.
 */
internal fun DrawScope.drawColorFieldForeground(
    shots: List<PreparedColorFieldShot>,
    positionMs: Long,
    ambientSeconds: Float,
    paint: Paint,
    accent: Color,
    surfaceMode: PosterSurfaceMode,
    illumination: Float = 1f
) {
    val shot = selectColorFieldShot(shots, positionMs) ?: return
    drawColorFieldBackdrop(
        seed = shot.seed,
        accent = accent,
        ambientSeconds = ambientSeconds,
        surfaceMode = surfaceMode
    )

    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val invertOnPaper = when (surfaceMode) {
        is PosterSurfaceMode.FullScreen -> true
        is PosterSurfaceMode.DesktopOverlay -> surfaceMode.showBackdrop
    }
    val overlayMode = surfaceMode as? PosterSurfaceMode.DesktopOverlay
    val shotIndex = shots.indexOf(shot).coerceAtLeast(0)
    val fontPx = paint.textSize.coerceAtLeast(1f)
    val inkRegion = if (invertOnPaper) {
        cinematicInkRegion(size, ambientSeconds, shot.seed, accent.luminance())
    } else {
        null
    }
    val canvas = drawContext.canvas.nativeCanvas
    val zoom = 1.02f + sin(ambientSeconds * 0.23f + shotIndex) * 0.025f
    val passCount = if (invertOnPaper) 2 else 1

    repeat(passCount) { pass ->
        canvas.save()
        if (invertOnPaper && inkRegion != null) {
            if (pass == 1) canvas.clipPath(inkRegion) else canvas.clipOutPath(inkRegion)
        }
        canvas.translate(w / 2f, h * 0.51f)
        canvas.scale(zoom, zoom)

        val isDarkInkPass = pass == 1
        val inkColor = if (isDarkInkPass) Color(0xFF090909) else Color.White
        val strokeOutlineColor: Color?
        val strokeOutlineWidthPx: Float
        if (overlayMode != null) {
            strokeOutlineColor = overlayMode.resolveOutlineColor(inkColor)
            strokeOutlineWidthPx = if (strokeOutlineColor != null) overlayMode.outlineWidthPx else 0f
        } else {
            strokeOutlineColor = null
            strokeOutlineWidthPx = 0f
        }
        val shadowColor = when {
            overlayMode == null -> null
            !isDarkInkPass -> Color.Black.copy(alpha = 0.55f)
            strokeOutlineColor == null -> Color.White.copy(alpha = 0.42f)
            else -> null
        }
        val shadowRadiusPx = when {
            overlayMode == null -> 0f
            !isDarkInkPass -> (fontPx * 0.14f).coerceAtLeast(2f)
            strokeOutlineColor == null -> (fontPx * 0.12f).coerceAtLeast(1.8f)
            else -> 0f
        }

        shot.blocks.forEachIndexed { i, block ->
            val box = shot.boxes.getOrNull(i) ?: return@forEachIndexed
            val blockStartMs = block.firstStartMs ?: shot.displayStartMs
            val entrance = smoothStep(((positionMs - blockStartMs + 450f) / 450f).coerceIn(0f, 1f))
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
            canvas.translate(box.x, box.y)
            canvas.rotate(box.rotation)
            canvas.scale(box.scale, box.scale)
            drawPosterWordBlock(
                canvas = canvas,
                paint = paint,
                block = block,
                x = -block.widthPx / 2f + dx,
                baselineY = block.collageBaselineOffsetPx + dy,
                positionMs = positionMs,
                color = inkColor,
                unlit = 0.45f,
                opacity = opacity,
                drawAnnotations = true,
                strokeOutlineColor = strokeOutlineColor,
                strokeOutlineWidthPx = strokeOutlineWidthPx,
                readabilityShadowColor = shadowColor,
                readabilityShadowRadiusPx = shadowRadiusPx
            )
            canvas.restore()
        }
        canvas.restore()
    }
}

@Composable
internal fun ColorFieldLyricScene(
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
                ColorFieldWordLineKey(safeFocusIndex, activeLine, nextLine)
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

    val colorFieldShots = remember(activeWordLine, viewport.width, viewport.height, fontPx) {
        if (activeWordLine == null || viewport.width <= 0 || viewport.height <= 0) {
            emptyList()
        } else {
            prepareColorFieldShots(
                blocks = activeWordLine.blocks,
                width = viewport.width.toFloat(),
                height = viewport.height * 0.65f,
                seed = activeWordLine.source.text.hashCode(),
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

    val accent = MiuixTheme.colorScheme.primary
    val queueState by state.queueState

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val ambientSec = state.ambientSeconds.value
            val illumination = state.focusIllumination.value
            when {
                state.lyrics.isEmpty() -> {
                    drawColorFieldBackdrop(
                        seed = resolvedFallback.hashCode(),
                        accent = accent,
                        ambientSeconds = ambientSec,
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
                activeWordLine == null || colorFieldShots.isEmpty() -> {
                    drawColorFieldBackdrop(
                        seed = activeLine?.text?.hashCode() ?: resolvedFallback.hashCode(),
                        accent = accent,
                        ambientSeconds = ambientSec,
                        surfaceMode = PosterSurfaceMode.FullScreen
                    )
                }
                else -> {
                    drawColorFieldForeground(
                        shots = colorFieldShots,
                        positionMs = state.position.value,
                        ambientSeconds = ambientSec,
                        paint = paint,
                        accent = accent,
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
                stageInsets = COLOR_FIELD_STAGE_INSETS,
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
                stageInsets = COLOR_FIELD_STAGE_INSETS,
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
