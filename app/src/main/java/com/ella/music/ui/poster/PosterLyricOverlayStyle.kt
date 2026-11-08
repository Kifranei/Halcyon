package com.ella.music.ui.poster

import android.graphics.Paint
import android.graphics.Typeface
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
import kotlin.math.sin
import kotlin.random.Random

/** Which poster-wall full-screen lyric scene the desktop overlay reproduces (#815 ⑥-③). */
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
 * overlay (#815 ⑥-③).
 *
 * The glyph timing, type collage and lit-glyph passes come from exactly the functions the
 * poster wall uses ([posterCinematicLine], [posterTypeLayout], [drawColorFieldShots],
 * [drawCinematicGlow], [drawSonnetComposition]), so the text effect is the same code. Only
 * the stage differs: the poster wall repaints the whole display per shot and sits on a blurred
 * album backdrop, which an overlay window cannot do. Here the stage is confined to the
 * window's bounds, drawn translucent (the app underneath stays visible) and scaled from the
 * full-screen geometry by the same fractions.
 *
 * Layout facts (glyph grid, collage boxes) are cached in `remember`; the per-frame work reads
 * only [position] and allocates nothing beyond what the shared poster passes already do.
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
    modifier: Modifier = Modifier
) {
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
    // Re-measure the glyph grid only when the line, font or size changes — never per frame.
    val active = remember(line, nextLine, paint, style) { posterCinematicLine(line, nextLine, paint) }
    val seed = line.text.hashCode()
    val paddingPx = with(density) { (horizontalPadding * 2).toPx() }
    // The poster wall lays its collage out over a full-screen width and 65% of its height; use
    // the padded window so the same word scales and rotations come out of [posterTypeLayout].
    val collage = remember(active, viewport, fontPx, style, paddingPx) {
        posterTypeLayout(
            active.words.map { it.width }, fontPx * 1.12f,
            (viewport.width - paddingPx).coerceAtLeast(1f),
            (viewport.height * 0.65f).coerceAtLeast(1f), seed,
            sonnet = style == PosterOverlayStyle.Sonnet
        )
    }
    val particles = remember {
        Random(615).let { r -> List(100) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }
    }
    val text = line.text.ifBlank { line.backgroundText.orEmpty() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { viewport = it }
            .graphicsLayer { alpha = contentAlpha.coerceIn(0f, 1f) }
            .padding(horizontal = horizontalPadding)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val seconds = position.value / 1000f
            when (style) {
                PosterOverlayStyle.ColorField -> {
                    // The poster wall repaints the whole stage per shot with opaque paper; the
                    // overlay paints the same per-seed composition translucently instead, then
                    // the shared shot pass draws the glyphs (including the inverted ink pass).
                    overlayColorFieldBackdrop(seed, accent, seconds, showBackdrop)
                    drawColorFieldShots(
                        active, position.value, seconds, seed, paint, showPronunciation, accent,
                        drawBackdrop = false,
                        collageWidth = (viewport.width - paddingPx).coerceAtLeast(1f)
                    )
                }
                PosterOverlayStyle.Glow -> {
                    if (showBackdrop) overlayGlowBackdrop(seconds, particles)
                    // Only the current line is on the overlay, so the echo pass is fed just it.
                    drawCinematicGlow(listOf(active), active, collage, position.value, seconds, paint, showPronunciation)
                }
                PosterOverlayStyle.Sonnet -> {
                    // The full-screen page frame, registration marks and vignette belong to the
                    // poster wall's stage; on a narrow overlay the frame would collide with the
                    // text, so a slim frame, the oversized initial and grain are kept instead.
                    if (showBackdrop) overlaySonnetBackdrop(seed, seconds, particles, paint, text)
                    drawSonnetComposition(
                        active, collage, position.value, seconds, seed, particles, paint, showPronunciation,
                        drawBackdrop = false
                    )
                }
            }
        }
    }
}

/**
 * Translucent stand-in for [colorFieldBackdrop]'s opaque paper slabs. Uses the same per-seed
 * variant and geometry so each shot still "cuts" to the same composition, but every fill is
 * drawn at low alpha and no dark base is painted, so the overlay never blanks the app below.
 */
private fun DrawScope.overlayColorFieldBackdrop(seed: Int, accent: Color, seconds: Float, show: Boolean) {
    if (!show) return
    val w = size.width; val h = size.height
    val center = Offset(w * 0.5f, h * 0.48f)
    val travel = sin(seconds * 0.17f) * h * 0.035f
    val paper = Color(0xFFB5B5B5)
    // Same variants as colorFieldBackdrop (seed % 6), with alphas scaled down for an overlay.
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
            repeat(3) { i -> drawRect(if (i == 1) accent.copy(alpha = 0.12f) else paper.copy(alpha = 0.07f + i * 0.05f),
                Offset(-w * 0.2f, h * (0.12f + i * 0.28f) + travel), Size(w * 1.4f, h * 0.18f)) }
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
    // Screen-print halftone and the frame guides, at overlay alpha.
    for (row in 0 until 12) for (column in 0 until 24) {
        val p = posterHalftonePoint(row, column)
        drawCircle(Color.White.copy(alpha = 0.05f + p * 0.03f), 0.7f,
            Offset((column + p) * w / 24, (row + p) * h / 12))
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
        h * 0.6f, light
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
    seed: Int, seconds: Float, particles: List<Triple<Float, Float, Float>>, paint: Paint, text: String
) {
    val w = size.width; val h = size.height
    val canvas = drawContext.canvas.nativeCanvas
    val rule = Color.White.copy(alpha = 0.22f)
    val fx = w * 0.03f; val fy = h * 0.06f; val fw = w * 0.94f; val fh = h * 0.88f
    drawRect(rule, Offset(fx, fy), Size(fw, fh), style = Stroke(0.9f))
    val initial = text.firstOrNull { !it.isWhitespace() }?.uppercase()
    if (initial != null) {
        val original = paint.textSize
        paint.clearShadowLayer(); paint.style = Paint.Style.STROKE
        paint.strokeWidth = original * 0.014f; paint.color = Color.White.copy(alpha = 0.12f).toArgb()
        paint.textSize = h * 0.9f
        canvas.save()
        canvas.translate(w * (0.78f + sin(seconds * 0.07f) * 0.015f), h * 0.72f)
        canvas.rotate(-6f + sin(seconds * 0.11f) * 2f)
        canvas.drawText(initial, -paint.measureText(initial) / 2f, 0f, paint)
        canvas.restore()
        paint.textSize = original; paint.style = Paint.Style.FILL
    }
    // Film grain, reseeded per frame slice like the poster wall.
    particles.take(80).forEachIndexed { i, p ->
        var mixed = (i * 31 + (seconds * 24).toInt()) * -0x61c88647
        mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
        mixed = mixed xor (mixed ushr 16)
        val gx = (mixed and 0xffff).toFloat() / 65535f * w
        val gy = ((mixed ushr 16) and 0xffff).toFloat() / 65535f * h
        drawCircle(Color.White.copy(alpha = 0.05f * p.third), 0.6f, Offset(gx, gy))
    }
    // Halftone patch in the lower-left quadrant.
    val dotScale = minOf(w, h) * 0.014f
    for (row in 0 until 6) for (column in 0 until 10) {
        val dot = posterHalftonePoint(row + seed, column)
        drawCircle(Color.White.copy(alpha = 0.06f + dot * 0.06f), 0.5f + dot * 0.9f,
            Offset(fx + w * 0.02f + column * dotScale, fy + fh * 0.74f + row * dotScale))
    }
}
