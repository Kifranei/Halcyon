package com.ella.music.ui.poster

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.ella.music.data.DesktopLyricSettings
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.VocalRenderConfig
import kotlin.math.sin
import kotlin.random.Random

/** Which poster-wall full-screen lyric scene the desktop overlay reproduces. */
internal enum class PosterOverlayStyle {
    /** 凝彩: PV-style shot cuts, two-tone/grayscale/accent backdrops, inverted ink pass. */
    ColorField,
    /** 绘光: warm swaying light field, word echoes, outlined glyphs with a soft glow. */
    Glow,
    /** 商籁: editorial print page frame, chromatic ghosts resolving to white, film grain. */
    Sonnet;

    companion object {
        fun fromDesktopStyle(value: Int): PosterOverlayStyle? = when (value) {
            DesktopLyricSettings.STYLE_COLOR_FIELD -> ColorField
            DesktopLyricSettings.STYLE_GLOW -> Glow
            DesktopLyricSettings.STYLE_SONNET -> Sonnet
            else -> null
        }
    }
}

/**
 * Renders one lyric line with a poster-wall full-screen lyric effect on the floating desktop
 * overlay.
 *
 * Reuses the shared [PosterWordLine] / [PosterWordBlock] measurement and the same drawing
 * passes ([posterCollagePages], [drawColorFieldShots], [drawCinematicGlow],
 * [drawSonnetComposition], [drawPosterSeparatePronunciation]) as the full-screen poster wall.
 */
@Composable
internal fun PosterLyricOverlayLine(
    style: PosterOverlayStyle,
    line: LyricLine,
    nextLine: LyricLine?,
    position: State<Long>,
    fontFamily: FontFamily?,
    fontWeight: FontWeight,
    fontScale: Float,
    /** Base text size before [fontScale]; the overlay uses the same sp as the classic style. */
    textSizeSp: Float,
    contentAlpha: Float,
    accent: Color,
    /** True to paint each scene's translucent stage behind the glyphs. */
    showBackdrop: Boolean,
    showPronunciation: Boolean,
    horizontalPadding: Dp,
    showRuby: Boolean = true,
    pronunciationAligned: Boolean = false,
    fauxWordTimingEnabled: Boolean = false,
    pronunciationBelow: Boolean = false,
    illuminated: Boolean = true,
    modifier: Modifier = Modifier
) {
    val illumination by animateFloatAsState(
        targetValue = if (illuminated) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterOverlayIllumination"
    )
    val resolvedTypeface by LocalFontFamilyResolver.current.resolve(fontFamily, fontWeight)
    val density = LocalDensity.current
    val fontPx = with(density) { (textSizeSp * fontScale).sp.toPx() }
    val paint = remember(resolvedTypeface, fontPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolvedTypeface as? Typeface ?: Typeface.DEFAULT
            textSize = fontPx
            textAlign = Paint.Align.LEFT
        }
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val active = remember(
        line,
        nextLine,
        paint,
        showRuby,
        showPronunciation,
        pronunciationAligned,
        fauxWordTimingEnabled,
        pronunciationBelow
    ) {
        buildPosterWordLine(
            line = line,
            nextLine = nextLine,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = fauxWordTimingEnabled,
                showRuby = showRuby,
                showPronunciation = showPronunciation,
                alignPronunciation = pronunciationAligned
            ),
            grouping = PosterWordGrouping.COLLAGE,
            pronunciationBelow = pronunciationBelow
        )
    }
    val seed = line.text.hashCode()
    val paddingPx = with(density) { (horizontalPadding * 2).toPx() }
    val collagePages = remember(active, viewport, fontPx, style, paddingPx) {
        if (style == PosterOverlayStyle.ColorField) {
            emptyList()
        } else {
            val isSonnet = style == PosterOverlayStyle.Sonnet
            val availableW = (viewport.width - paddingPx).coerceAtLeast(1f)
            val layoutW = if (isSonnet) availableW * 0.92f else availableW
            val layoutH = if (isSonnet) (viewport.height * 0.56f).coerceAtLeast(1f) else (viewport.height * 0.65f).coerceAtLeast(1f)
            posterCollagePages(
                blocks = active.blocks,
                width = layoutW,
                height = layoutH,
                seed = seed,
                sonnet = isSonnet,
                lineStartMs = active.prepared.timeMs,
                lineEndMs = active.prepared.endMs
            )
        }
    }
    val colorFieldShots = remember(active, viewport, fontPx, style, paddingPx) {
        if (style != PosterOverlayStyle.ColorField || viewport.width <= 0 || viewport.height <= 0) {
            emptyList()
        } else {
            val availableW = (viewport.width - paddingPx).coerceAtLeast(1f)
            prepareColorFieldShots(
                blocks = active.blocks,
                width = availableW,
                height = (viewport.height * 0.65f).coerceAtLeast(1f),
                seed = seed,
                lineStartMs = active.prepared.timeMs,
                lineEndMs = active.prepared.endMs
            )
        }
    }
    val particles = remember {
        Random(615).let { r -> List(100) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }
    }
    val text = line.text
    val sonnetBackdropCache = remember(style, showBackdrop, text, seed, paint, viewport.height) {
        if (style == PosterOverlayStyle.Sonnet && showBackdrop && viewport.height > 0) {
            prepareSonnetBackdropCache(
                text = text,
                seed = seed,
                paint = paint,
                initialTextSizePx = viewport.height * 0.9f
            )
        } else {
            null
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { viewport = it }
            .graphicsLayer { alpha = contentAlpha.coerceIn(0f, 1f) }
            .padding(horizontal = horizontalPadding)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val seconds = position.value / 1000f
            val availableWidth = (viewport.width - paddingPx).coerceAtLeast(1f)
            when (style) {
                PosterOverlayStyle.ColorField -> {
                    val activeShot = selectColorFieldShot(colorFieldShots, position.value)
                    overlayColorFieldBackdrop(activeShot?.seed ?: seed, accent, seconds, showBackdrop)
                    drawColorFieldShots(
                        active = active,
                        shots = colorFieldShots,
                        position = position.value,
                        seconds = seconds,
                        paint = paint,
                        accent = accent,
                        drawBackdrop = false,
                        invertOnPaper = showBackdrop,
                        illumination = illumination
                    )
                }
                PosterOverlayStyle.Glow -> {
                    if (showBackdrop) overlayGlowBackdrop(seconds, particles)
                    drawCinematicGlow(
                        window = listOf(active),
                        active = active,
                        pages = collagePages,
                        position = position.value,
                        seconds = seconds,
                        paint = paint,
                        illumination = illumination
                    )
                }
                PosterOverlayStyle.Sonnet -> {
                    if (showBackdrop && sonnetBackdropCache != null) {
                        overlaySonnetBackdrop(seed, seconds, particles, paint, sonnetBackdropCache)
                    }
                    drawSonnetComposition(
                        active = active,
                        pages = collagePages,
                        position = position.value,
                        seconds = seconds,
                        seed = seed,
                        particles = particles,
                        paint = paint,
                        drawBackdrop = false,
                        illumination = illumination
                    )
                }
            }

            active.separatePronunciation?.let { sepPron ->
                val baselineY = size.height - sepPron.descentPx - fontPx * 0.12f
                drawPosterSeparatePronunciation(
                    canvas = drawContext.canvas.nativeCanvas,
                    paint = paint,
                    pronunciation = sepPron,
                    prepared = active.prepared,
                    centerX = size.width / 2f,
                    baselineY = baselineY,
                    maxWidthPx = availableWidth,
                    positionMs = position.value,
                    color = Color.White,
                    unlit = 0.42f,
                    opacity = posterEffectiveOpacity(1f, illumination),
                    litAlpha = 0.85f,
                    staticAlpha = 0.56f
                )
            }
        }
    }
}

/**
 * Translucent stand-in for [colorFieldBackdrop]'s opaque paper slabs. Uses the same per-seed
 * variant and geometry so each shot still "cuts" to the same composition, but every fill is
 * drawn at low alpha and no dark base is painted, so the overlay never blanks the app below.
 */
internal fun DrawScope.overlayColorFieldBackdrop(seed: Int, accent: Color, seconds: Float, show: Boolean) {
    if (!show) return
    val w = size.width; val h = size.height
    val center = Offset(w * 0.5f, h * 0.48f)
    val travel = sin(seconds * 0.17f) * h * 0.035f
    val paper = Color(0xFFB5B5B5)
    when (Math.floorMod(seed, 6)) {
        0 -> {
            rotate(23f, center) { drawRect(paper.copy(alpha = 0.16f), Offset(-w * 0.4f, h * 0.35f + travel), Size(w * 1.8f, h * 0.24f)) }
            rotate(-23f, center) { drawRect(accent.copy(alpha = 0.14f), Offset(-w * 0.4f, h * 0.35f - travel), Size(w * 1.8f, h * 0.24f)) }
        }
        1 -> {
            drawRect(paper.copy(alpha = 0.14f), Offset(0f, h * 0.47f + travel), Size(w, h))
            drawRect(accent.copy(alpha = 0.22f), Offset(w * 0.72f, 0f), Size(w * 0.28f, h * 0.47f))
        }
        2 -> rotate(-17f, center) {
            repeat(3) { i ->
                drawRect(
                    if (i == 1) accent.copy(alpha = 0.12f) else paper.copy(alpha = 0.07f + i * 0.05f),
                    Offset(-w * 0.2f, h * (0.12f + i * 0.28f) + travel),
                    Size(w * 1.4f, h * 0.18f)
                )
            }
        }
        3 -> {
            drawRect(paper.copy(alpha = 0.12f), Offset(w * 0.58f, 0f), Size(w * 0.42f, h))
            drawRect(Color(0xFF1A1A1A).copy(alpha = 0.16f), Offset(0f, 0f), Size(w * 0.58f, h))
            drawRect(accent.copy(alpha = 0.45f), Offset(w * 0.565f, 0f), Size(w * 0.015f, h))
        }
        4 -> {
            drawCircle(accent.copy(alpha = 0.22f), h * 0.45f, center + Offset(w * 0.13f, 0f))
            drawCircle(Color(0xFF141414).copy(alpha = 0.22f), h * 0.28f, center + Offset(w * 0.13f, 0f))
            drawRect(paper.copy(alpha = 0.10f), Offset(0f, h * 0.32f), Size(w * 0.44f, h * 0.19f))
        }
        else -> {
            drawRect(accent.copy(alpha = 0.16f), Offset(0f, h * 0.42f), Size(w, h * 0.17f))
            drawRect(paper.copy(alpha = 0.06f), Offset(0f, h * 0.59f), Size(w, h * 0.015f))
        }
    }
    for (row in 0 until 12) for (column in 0 until 24) {
        val p = posterHalftonePoint(row, column)
        drawCircle(
            Color.White.copy(alpha = 0.05f + p * 0.03f),
            0.7f,
            Offset((column + p) * w / 24, (row + p) * h / 12)
        )
    }
    rotate(7f, center) {
        drawLine(Color.White.copy(alpha = 0.10f), Offset(w * 0.81f, -h), Offset(w * 0.81f, h * 2), 0.8f)
        drawLine(Color.White.copy(alpha = 0.10f), Offset(-w, h * 0.38f), Offset(w * 2, h * 0.38f), 0.8f)
    }
}

/** Translucent version of the 绘光 stage: warm bloom, swaying light rings and drifting sparks. */
private fun DrawScope.overlayGlowBackdrop(seconds: Float, particles: List<Triple<Float, Float, Float>>) {
    val w = size.width; val h = size.height
    val warm = Color(0xFFFFE5AB)
    val light = Offset(w * (0.51f + sin(seconds * 0.13f) * 0.045f), h * 0.39f)
    drawCircle(
        Brush.radialGradient(listOf(warm.copy(alpha = 0.22f), warm.copy(alpha = 0.04f), Color.Transparent), light, h * 0.6f),
        h * 0.6f,
        light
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
        if (i % 4 == 0) cinematicSpark(at, h * (0.004f + p.third * 0.010f), warm, alpha)
        else drawCircle(warm.copy(alpha = alpha), 0.7f + p.third * 0.7f, at)
    }
}

/** Translucent version of the 商籁 stage: slim page frame, drifting outlined initial, film grain. */
private fun DrawScope.overlaySonnetBackdrop(
    seed: Int,
    seconds: Float,
    particles: List<Triple<Float, Float, Float>>,
    paint: Paint,
    cache: SonnetBackdropCache
) {
    val w = size.width; val h = size.height
    val canvas = drawContext.canvas.nativeCanvas
    val rule = Color.White.copy(alpha = 0.22f)
    val fx = w * 0.03f; val fy = h * 0.06f; val fw = w * 0.94f; val fh = h * 0.88f
    drawRect(rule, Offset(fx, fy), Size(fw, fh), style = Stroke(0.9f))
    val initial = cache.initial
    if (initial != null) {
        val original = paint.textSize
        paint.clearShadowLayer(); paint.style = Paint.Style.STROKE
        paint.strokeWidth = original * 0.014f; paint.color = Color.White.copy(alpha = 0.12f).toArgb()
        paint.textSize = h * 0.9f
        canvas.save()
        canvas.translate(w * (0.78f + sin(seconds * 0.07f) * 0.015f), h * 0.72f)
        canvas.rotate(-6f + sin(seconds * 0.11f) * 2f)
        canvas.drawText(initial, -cache.initialWidthPx / 2f, 0f, paint)
        canvas.restore()
        paint.textSize = original; paint.style = Paint.Style.FILL
    }
    particles.take(80).forEachIndexed { i, p ->
        var mixed = (i * 31 + (seconds * 24).toInt()) * -0x61c88647
        mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
        mixed = mixed xor (mixed ushr 16)
        val gx = (mixed and 0xffff).toFloat() / 65535f * w
        val gy = ((mixed ushr 16) and 0xffff).toFloat() / 65535f * h
        drawCircle(Color.White.copy(alpha = 0.05f * p.third), 0.6f, Offset(gx, gy))
    }
    val dotScale = minOf(w, h) * 0.014f
    for (row in 0 until 6) for (column in 0 until 10) {
        val dot = posterHalftonePoint(row + seed, column)
        drawCircle(
            Color.White.copy(alpha = 0.06f + dot * 0.06f),
            0.5f + dot * 0.9f,
            Offset(fx + w * 0.02f + column * dotScale, fy + fh * 0.74f + row * dotScale)
        )
    }
}
