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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import com.ella.music.ui.poster.lyric.core.PosterCollagePage
import com.ella.music.ui.poster.lyric.core.PosterLyricConfig
import com.ella.music.ui.poster.lyric.core.PosterLyricState
import com.ella.music.ui.poster.lyric.core.PosterStageInsets
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PosterWordLine
import com.ella.music.ui.poster.lyric.core.PosterWordLineCache
import com.ella.music.ui.poster.lyric.core.buildPosterTrackWindow
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.fitPosterTextMeasured
import com.ella.music.ui.poster.lyric.core.posterCollagePages
import com.ella.music.ui.poster.lyric.core.posterEffectiveGlow
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.posterGlowEchoPose
import com.ella.music.ui.poster.lyric.core.selectCollagePage
import com.ella.music.ui.poster.lyric.core.smoothStep
import com.ella.music.ui.poster.lyric.hud.PosterBottomCompanionHud
import com.ella.music.ui.poster.lyric.hud.PosterTopOverlapHud
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val GLOW_STAGE_INSETS = PosterStageInsets(
    topFraction = 0.08f,
    bottomFraction = 0.11f,
    horizontalFraction = 0.10f
)

private data class GlowWordLineKey(
    val lineIndex: Int,
    val isFocus: Boolean,
    val line: LyricLine,
    val nextLine: LyricLine?
)

internal fun posterCollageCameraBias(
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

internal fun DrawScope.cinematicSpark(at: Offset, radius: Float, color: Color, alpha: Float) {
    if (radius <= 0f || alpha <= 0.001f) return
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = clampedAlpha * 0.45f), Color.Transparent), at, radius * 4f),
        radius * 4f,
        at
    )
    drawLine(color.copy(alpha = clampedAlpha * 0.6f), at - Offset(radius * 2f, 0f), at + Offset(radius * 2f, 0f), 0.8f)
    drawLine(color.copy(alpha = clampedAlpha), at - Offset(0f, radius), at + Offset(0f, radius), 0.8f)
    drawCircle(color.copy(alpha = clampedAlpha), radius * 0.1f, at)
}

/**
 * Draws the warm swaying Glow stage for both [PosterSurfaceMode.FullScreen] and
 * [PosterSurfaceMode.DesktopOverlay] (skipping dark base, horizontal beam, center spark,
 * and corner brackets in overlay mode, or returning immediately if `showBackdrop` is false).
 */
internal fun DrawScope.drawGlowBackdrop(
    ambientSeconds: Float,
    particles: List<Triple<Float, Float, Float>>,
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

    val warm = Color(0xFFFFE5AB)
    val light = Offset(w * (0.51f + sin(ambientSeconds * 0.13f) * 0.045f), h * 0.39f)
    if (isOverlay) {
        drawCircle(
            Brush.radialGradient(
                listOf(warm.copy(alpha = 0.22f), warm.copy(alpha = 0.04f), Color.Transparent),
                light,
                h * 0.6f
            ),
            h * 0.6f,
            light
        )
    } else {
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
    }

    rotate(-17f + sin(ambientSeconds * 0.15f) * 5f, light) {
        repeat(7) { i ->
            val rx = w * (0.1f + i * 0.037f)
            val ry = h * (0.035f + i * 0.012f)
            drawOval(warm.copy(alpha = 0.075f), light - Offset(rx, ry), Size(rx * 2, ry * 2), style = Stroke(0.7f))
        }
        drawLine(warm.copy(alpha = 0.065f), light - Offset(w * 0.65f, 0f), light + Offset(w * 0.65f, 0f), h * 0.02f)
    }

    particles.forEachIndexed { i, p ->
        val at = Offset(p.first * w, ((p.second + ambientSeconds * (0.005f + p.third * 0.006f)) % 1f) * h)
        val alpha = 0.12f + (sin(ambientSeconds * 1.1f + i) + 1f) * 0.20f
        if (i % 4 == 0) {
            val sparkRadius = if (isOverlay) {
                h * (0.004f + p.third * 0.010f)
            } else {
                h * (0.0015f + p.third * 0.004f)
            }
            cinematicSpark(at, sparkRadius, warm, alpha)
        } else {
            drawCircle(warm.copy(alpha = alpha), 0.7f + p.third * 0.7f, at)
        }
    }

    if (!isOverlay) {
        cinematicSpark(light, h * 0.024f, Color(0xFFFFF8DE), 0.88f)
        for (x in listOf(w * 0.1f, w * 0.9f)) {
            for (y in listOf(h * 0.12f, h * 0.86f)) {
                val sx = if (x < w / 2f) 1 else -1
                val sy = if (y < h / 2f) 1 else -1
                drawLine(warm.copy(alpha = 0.26f), Offset(x, y), Offset(x + sx * h * 0.045f, y), 0.8f)
                drawLine(warm.copy(alpha = 0.26f), Offset(x, y), Offset(x, y + sy * h * 0.045f), 0.8f)
            }
        }
    }
}

/**
 * Draws Glow's body-only drifting word echoes, comet trails, spark flashes, and outlined active
 * collage page with desktop overlay readability strokes and shadows.
 */
internal fun DrawScope.drawGlowForeground(
    echoWindow: List<PosterWordLine>,
    active: PosterWordLine,
    pages: List<PosterCollagePage>,
    positionMs: Long,
    ambientSeconds: Float,
    paint: Paint,
    surfaceMode: PosterSurfaceMode,
    illumination: Float = 1f
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val canvas = drawContext.canvas.nativeCanvas
    val warm = Color(0xFFFFF4D8)
    val fontPx = paint.textSize.coerceAtLeast(1f)
    val echoBaseline = -(active.bodyAscentPx + active.bodyDescentPx) / 2f

    if (surfaceMode is PosterSurfaceMode.FullScreen) {
        val savedStyle = paint.style
        val savedStrokeWidth = paint.strokeWidth
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = fontPx * 0.009f / 2.5f
        paint.color = Color.White.copy(alpha = 0.09f).toArgb()
        var bgWordIdx = 0
        for (block in active.blocks) {
            if (block.isWhitespace || block.text.isBlank()) continue
            canvas.save()
            canvas.translate(w * (0.25f + bgWordIdx * 0.2f), h * (0.3f + bgWordIdx * 0.22f))
            canvas.rotate(-18f + bgWordIdx * 12f)
            canvas.scale(2.5f, 2.5f)
            canvas.drawText(block.text, -block.bodyWidthPx / 2f, 0f, paint)
            canvas.restore()
            bgWordIdx++
            if (bgWordIdx >= 3) break
        }
        paint.style = savedStyle
        paint.strokeWidth = savedStrokeWidth
    }

    echoWindow.forEach { wordLine ->
        wordLine.blocks.forEachIndexed { index, block ->
            if (block.isWhitespace) return@forEachIndexed
            val birthMs = block.firstStartMs ?: wordLine.prepared.timeMs
            val pose = posterGlowEchoPose(
                birthMs,
                positionMs,
                block.text.hashCode() xor wordLine.prepared.timeMs.hashCode() xor index * 131
            )
            if (pose.alpha <= 0.001f) return@forEachIndexed
            canvas.save()
            canvas.translate(w * pose.x, h * pose.y)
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

    val overlayMode = surfaceMode as? PosterSurfaceMode.DesktopOverlay
    val outlineColor: Color?
    val outlineWidth: Float
    if (overlayMode != null) {
        outlineColor = overlayMode.resolveOutlineColor(warm)
        outlineWidth = if (outlineColor != null) overlayMode.outlineWidthPx else 0f
    } else {
        outlineColor = null
        outlineWidth = 0f
    }
    val shadowColor = if (overlayMode != null) Color.Black.copy(alpha = 0.60f) else null
    val shadowRadius = if (overlayMode != null) (fontPx * 0.16f).coerceAtLeast(2.5f) else 0f

    val page = selectCollagePage(pages, positionMs)
    val bias = posterCollageCameraBias(page, positionMs, maxBiasX = w * 0.04f, maxBiasY = h * 0.03f)

    page.blocks.forEachIndexed { i, block ->
        val box = page.boxes.getOrNull(i) ?: return@forEachIndexed
        val blockStartMs = block.firstStartMs ?: page.displayStartMs
        val blockEndMs = (block.lastEndMs ?: page.displayEndMs).coerceAtLeast(blockStartMs + 1L)
        val x0 = w / 2f + box.x + bias.x
        val y0 = h * 0.51f + box.y + bias.y
        val seed = (block.text.hashCode() xor blockStartMs.hashCode()).toFloat()
        val entrance = smoothStep(((positionMs - blockStartMs + 650f) / 650f).coerceIn(0f, 1f))
        val opacity = posterEffectiveOpacity(1f, illumination)
        val glow = posterEffectiveGlow(fontPx * 0.22f, illumination)
        val incoming = 1f - entrance
        val drift = incoming * 0.7f
        val dx = sin(seed) * w * 0.10f * drift
        val dy = -h * (0.06f + abs(cos(seed)) * 0.16f) * drift
        val x = x0 + dx + sin(ambientSeconds * 0.7f + i) * fontPx * 0.018f
        val y = y0 + dy + cos(ambientSeconds * 0.6f + i) * fontPx * 0.014f
        val blockProgress = when {
            positionMs < blockStartMs -> 0f
            positionMs >= blockEndMs -> 1f
            else -> ((positionMs - blockStartMs).toFloat() / (blockEndMs - blockStartMs)).coerceIn(0f, 1f)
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
            val flash = (1f - (positionMs - blockStartMs).coerceAtLeast(0) / 230f).coerceIn(0f, 1f)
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
            positionMs = positionMs,
            color = warm,
            unlit = 0.18f,
            opacity = opacity,
            glow = glow,
            outline = true,
            drawAnnotations = true,
            strokeOutlineColor = outlineColor,
            strokeOutlineWidthPx = outlineWidth,
            readabilityShadowColor = shadowColor,
            readabilityShadowRadiusPx = shadowRadius
        )
        canvas.restore()
    }
}

@Composable
internal fun GlowLyricScene(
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

    val focusSlotIndex = state.focusSlotIndex
    val safeFocusIndex = state.safeFocusIndex
    val trackSlots = remember(state.trackQueue, focusSlotIndex, safeFocusIndex) {
        buildPosterTrackWindow(
            trackQueue = state.trackQueue,
            focusSlotIndex = focusSlotIndex,
            focusLineIndex = safeFocusIndex,
            backCount = 5,
            aheadCount = 1
        )
    }

    val echoWindowLines = remember(trackSlots, wordLineCache, state.lyrics) {
        trackSlots.mapNotNull { slot ->
            val line = state.lyrics.getOrNull(slot.displayLineIndex) ?: return@mapNotNull null
            val nextLine = state.lyrics.getOrNull(slot.displayLineIndex + 1)
            val wordLine = wordLineCache.getOrBuild(
                GlowWordLineKey(slot.displayLineIndex, slot.isFocus, line, nextLine)
            ) {
                buildPosterWordLine(
                    line = line,
                    nextLine = nextLine,
                    paint = paint,
                    config = if (slot.isFocus) {
                        VocalRenderConfig(
                            fauxWordTimingEnabled = config.fauxWordTimingEnabled,
                            showRuby = config.showRuby,
                            showPronunciation = config.showPronunciation,
                            alignPronunciation = config.pronunciationAligned
                        )
                    } else {
                        VocalRenderConfig(
                            fauxWordTimingEnabled = config.fauxWordTimingEnabled,
                            showRuby = false,
                            showPronunciation = false,
                            alignPronunciation = false
                        )
                    },
                    grouping = PosterWordGrouping.COLLAGE,
                    pronunciationBelow = config.pronunciationBelow
                )
            }
            slot to wordLine
        }
    }

    val activeWordLine = echoWindowLines.firstOrNull { it.first.isFocus }?.second
    val echoWordLines = remember(echoWindowLines) { echoWindowLines.map { it.second } }

    val collagePages = remember(activeWordLine, viewport.width, viewport.height, fontPx) {
        if (activeWordLine == null || viewport.width <= 0 || viewport.height <= 0) {
            emptyList()
        } else {
            posterCollagePages(
                blocks = activeWordLine.blocks,
                width = viewport.width.toFloat(),
                height = viewport.height * 0.65f,
                seed = activeWordLine.source.text.hashCode(),
                sonnet = false,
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

    val queueState by state.queueState

    Box(modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        Canvas(Modifier.fillMaxSize().testTag("theater-current-lyric")) {
            val ambientSec = state.ambientSeconds.value
            val illumination = state.focusIllumination.value
            drawGlowBackdrop(
                ambientSeconds = ambientSec,
                particles = particles,
                surfaceMode = PosterSurfaceMode.FullScreen
            )
            when {
                state.lyrics.isEmpty() -> {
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
                activeWordLine != null -> {
                    drawGlowForeground(
                        echoWindow = echoWordLines,
                        active = activeWordLine,
                        pages = collagePages,
                        positionMs = state.position.value,
                        ambientSeconds = ambientSec,
                        paint = paint,
                        surfaceMode = PosterSurfaceMode.FullScreen,
                        illumination = illumination
                    )
                }
            }
        }

        if (state.lyrics.isNotEmpty()) {
            val activeLine = state.lyrics.getOrNull(safeFocusIndex)
            PosterTopOverlapHud(
                lyrics = state.lyrics,
                secondaryIndex = queueState.secondaryTopIndex,
                stageInsets = GLOW_STAGE_INSETS,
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
                stageInsets = GLOW_STAGE_INSETS,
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
