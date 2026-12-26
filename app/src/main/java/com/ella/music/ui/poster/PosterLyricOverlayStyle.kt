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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.DesktopLyricSettings
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.LocalLyricTextOutline
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterOutlineMode
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.posterCollagePages
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.prepareColorFieldShots
import com.ella.music.ui.poster.lyric.core.prepareSonnetBackdropCache
import com.ella.music.ui.poster.lyric.hud.drawPosterSeparatePronunciationViewport
import com.ella.music.ui.poster.lyric.scenes.drawColorFieldForeground
import com.ella.music.ui.poster.lyric.scenes.drawGlowBackdrop
import com.ella.music.ui.poster.lyric.scenes.drawGlowForeground
import com.ella.music.ui.poster.lyric.scenes.drawSonnetForeground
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
 * overlay via the unified `lyric/scenes/` renderers and `lyric/hud/` viewport pronunciation pass.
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
    outlineColor: Color? = LocalLyricTextOutline.current,
    outlineMode: PosterOutlineMode? = null,
    outlineWidthPx: Float = with(LocalDensity.current) { 1.25.dp.toPx() },
    playing: Boolean = true,
    time: State<Float>? = null,
    modifier: Modifier = Modifier
) {
    val illumination by animateFloatAsState(
        targetValue = if (illuminated) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterOverlayIllumination"
    )
    val ambientSeconds = time ?: rememberPosterSceneTime(playing)
    val effectiveOutlineMode = outlineMode ?: if (outlineColor != null) {
        PosterOutlineMode.Custom(outlineColor)
    } else {
        PosterOutlineMode.None
    }
    val resolvedOutlineColor = if (outlineMode != null) {
        outlineMode.resolveFor(Color.White)
    } else {
        outlineColor
    }
    val surfaceMode = PosterSurfaceMode.DesktopOverlay(
        showBackdrop = showBackdrop,
        outlineColor = resolvedOutlineColor,
        outlineWidthPx = outlineWidthPx,
        contentAlpha = contentAlpha,
        outlineMode = effectiveOutlineMode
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
    val collageHeight = if (active.separatePronunciation != null) {
        viewport.height * 0.50f
    } else {
        viewport.height * 0.65f
    }
    val collagePages = remember(active, viewport, fontPx, style, paddingPx, collageHeight) {
        if (style == PosterOverlayStyle.ColorField) {
            emptyList()
        } else {
            val isSonnet = style == PosterOverlayStyle.Sonnet
            val availableW = (viewport.width - paddingPx).coerceAtLeast(1f)
            posterCollagePages(
                blocks = active.blocks,
                width = availableW,
                height = collageHeight.coerceAtLeast(1f),
                seed = seed,
                sonnet = isSonnet,
                lineStartMs = active.prepared.timeMs,
                lineEndMs = active.prepared.endMs
            )
        }
    }
    val colorFieldShots = remember(active, viewport, fontPx, style, paddingPx, collageHeight) {
        if (style != PosterOverlayStyle.ColorField || viewport.width <= 0 || viewport.height <= 0) {
            emptyList()
        } else {
            val availableW = (viewport.width - paddingPx).coerceAtLeast(1f)
            prepareColorFieldShots(
                blocks = active.blocks,
                width = availableW,
                height = collageHeight.coerceAtLeast(1f),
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
            val seconds = ambientSeconds.value
            when (style) {
                PosterOverlayStyle.ColorField -> {
                    drawColorFieldForeground(
                        shots = colorFieldShots,
                        positionMs = position.value,
                        ambientSeconds = seconds,
                        paint = paint,
                        accent = accent,
                        surfaceMode = surfaceMode,
                        illumination = illumination
                    )
                }
                PosterOverlayStyle.Glow -> {
                    drawGlowBackdrop(
                        ambientSeconds = seconds,
                        particles = particles,
                        surfaceMode = surfaceMode
                    )
                    drawGlowForeground(
                        echoWindow = listOf(active),
                        active = active,
                        pages = collagePages,
                        positionMs = position.value,
                        ambientSeconds = seconds,
                        paint = paint,
                        surfaceMode = surfaceMode,
                        illumination = illumination
                    )
                }
                PosterOverlayStyle.Sonnet -> {
                    drawSonnetForeground(
                        active = active,
                        pages = collagePages,
                        positionMs = position.value,
                        ambientSeconds = seconds,
                        seed = seed,
                        particles = particles,
                        paint = paint,
                        sonnetCache = sonnetBackdropCache,
                        surfaceMode = surfaceMode,
                        illumination = illumination
                    )
                }
            }

            active.separatePronunciation?.let { sepPron ->
                val baselineY = size.height - sepPron.descentPx - fontPx * 0.12f
                drawPosterSeparatePronunciationViewport(
                    canvas = drawContext.canvas.nativeCanvas,
                    paint = paint,
                    pronunciation = sepPron,
                    prepared = active.prepared,
                    viewportLeft = 0f,
                    baselineY = baselineY,
                    viewportWidthPx = size.width,
                    positionMs = position.value,
                    color = Color.White,
                    baseScale = 1f,
                    minFitScale = 0.82f,
                    anchorAlignment = 0.5f,
                    unlit = 0.42f,
                    opacity = posterEffectiveOpacity(1f, illumination),
                    litAlpha = 0.85f,
                    staticAlpha = 0.56f,
                    strokeOutlineColor = surfaceMode.resolveOutlineColor(Color.White),
                    strokeOutlineWidthPx = outlineWidthPx * 0.75f,
                    readabilityShadowColor = Color.Black.copy(alpha = 0.55f),
                    readabilityShadowRadiusPx = (sepPron.textSizePx * 0.16f).coerceAtLeast(2f)
                )
            }
        }
    }
}
