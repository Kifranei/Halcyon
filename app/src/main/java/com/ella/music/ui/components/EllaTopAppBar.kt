@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.ella.music.ui.components
import androidx.compose.runtime.getValue

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.ella.music.R
import androidx.compose.ui.graphics.RectangleShape
import com.ella.music.data.SettingsManager
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import kotlin.math.pow
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassShadow
import top.yukonga.miuix.kmp.material.GlassStyle
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Settings pages are hosted by the main navigation graph, so the close action is supplied by
 * the graph instead of being threaded through every individual settings screen. A null value
 * keeps ordinary (non-settings) top bars unchanged.
 */
val LocalSettingsCloseAction = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Measured-free height of the small top bar (status-bar inset + fixed 52.dp title row),
 * excluding any bottomContent. Scroll indicators use it to stay clear of the bar (#784). */
@Composable
internal fun ellaSmallTopBarHeight(): androidx.compose.ui.unit.Dp = with(LocalDensity.current) {
    WindowInsets.statusBarsIgnoringVisibility.only(WindowInsetsSides.Top).getTop(this).toDp()
} + 52.dp

val LocalTopBarBlurStyle = staticCompositionLocalOf { SettingsManager.TOP_BAR_BLUR_OFF }
val LocalBackdrop = staticCompositionLocalOf<top.yukonga.miuix.kmp.blur.LayerBackdrop?> { null }

/**
 * Backdrop for overlay surfaces (popups, dialogs, bottom sheets). Unlike [LocalBackdrop], which
 * only carries the shared wallpaper/flow layer, this records the page content itself, so glass
 * surfaces frost whatever sits behind them even with no shared background enabled.
 */
val LocalOverlayBackdrop = staticCompositionLocalOf<top.yukonga.miuix.kmp.blur.Backdrop?> { null }

@Composable
fun EllaSmallTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.surface,
    surfaceAlpha: Float = 1f,
    backdrop: Backdrop? = LocalBackdrop.current,
    enableProgressiveBlur: Boolean = true,
    titleColor: Color = MiuixTheme.colorScheme.onSurface,
    subtitle: String = "",
    subtitleColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: ScrollBehavior? = null,
    defaultWindowInsetsPadding: Boolean = true,
    titlePadding: Dp = TopAppBarDefaults.TitlePadding,
    navigationIconPadding: Dp = TopAppBarDefaults.NavigationIconPadding,
    actionIconPadding: Dp = TopAppBarDefaults.ActionIconPadding,
    centeredTitle: Boolean = false,
    titleStartPadding: Dp = 64.dp,
    titleEndPadding: Dp = 128.dp,
    titleWindowInsetsPadding: Boolean = defaultWindowInsetsPadding,
    onDoubleTapTitle: (() -> Unit)? = null,
    onTitleLongClick: (() -> Unit)? = null,
    titleOverlay: @Composable () -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val settingsCloseAction = LocalSettingsCloseAction.current
    val wallpaperBackdrop = LocalBackdrop.current
    val effectiveBackdrop = remember(backdrop, wallpaperBackdrop) {
        if (backdrop != null && wallpaperBackdrop != null && backdrop !== wallpaperBackdrop)
            com.ella.music.ui.components.liquid.CombinedBackdrop(wallpaperBackdrop, backdrop)
        else backdrop ?: wallpaperBackdrop
    }
    val canvas = ellaPageCanvasColor()
    val preservesSharedBackground = color.alpha < 0.5f && wallpaperBackdrop != null
    // Three-way top-bar style (#784): OFF renders a flat opaque bar with plain buttons;
    // GAUSSIAN a uniform frosted band; PROGRESSIVE the default liquid-glass progressive band.
    val blurStyle = LocalTopBarBlurStyle.current
    val blurActive = blurStyle != SettingsManager.TOP_BAR_BLUR_OFF
    // Progressive mode mirrors the Miuix demo's BlurredBar: one variable-radius blur whose tint
    // rides the blur's own colour pipeline, so blur and tint ease out together along the same
    // smoothstep^curve ramp. The layer spills [ProgressiveOverhang] below the bar so the ramp
    // finishes over content instead of on the bar's bottom edge. null = opaque `color` bar.
    val shaderSupported = remember { isRuntimeShaderSupported() }
    // Like the demo's `rememberLayerBackdrop { drawRect(surface); drawContent() }`: a content
    // layer recorded over transparency blurs into opaque halos (the shaders renormalise alpha),
    // so without a wallpaper give it the bar's opaque page colour underneath.
    val blurBackdrop = remember(effectiveBackdrop, wallpaperBackdrop, color) {
        if (effectiveBackdrop != null && wallpaperBackdrop == null && color.alpha >= 1f)
            OpaqueBaseBackdrop(color, effectiveBackdrop)
        else effectiveBackdrop
    }
    // Liquid-glass mode follows the Miuix GlassTopAppBar recipe: the band itself is a strong
    // progressive texture blur, and each bar button sits on its own glass circle.
    // The circle backdrop records the page behind the band once. Re-drawing the progressive
    // blur inside that record nests GraphicsLayer.record, and the blur's sharp overlay then
    // keeps a stale frame of whatever scrolled under the bar.
    // The Miuix demo's top bar is bare at rest: plain icons, no blur band. The band and the
    // glass circles behind the buttons only fade in once content has scrolled under the bar.
    // Pages report their scroll through Modifier.ellaLayerBackdrop, keyed by the backdrop
    // instance both sides share; a wired scrollBehavior contributes its own overlap too.
    val scrolledFraction = maxOf(
        rememberTopBarScrolledFraction(backdrop),
        scrollBehavior?.state?.overlappedFraction ?: 0f,
    )
    val glassButtonsActive = enableProgressiveBlur && blurActive &&
        blurBackdrop != null && shaderSupported
    var bandCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Gate on attached coordinates: recording before the band is positioned samples the
    // backdrop at the origin, and the cached frame then leaves displaced content inside
    // every glass circle (#back-button sampling artifact).
    val bandBackdrop = if (glassButtonsActive && bandCoordinates?.isAttached == true) {
        val raw = blurBackdrop
        rememberLayerBackdrop {
            val coordinates = bandCoordinates?.takeIf { it.isAttached }
            with(raw) { drawBackdrop(this@rememberLayerBackdrop, coordinates) }
        }
    } else {
        null
    }
    // Same contract upstream GlassTopAppBar gives its buttons: children wrapped in
    // GlassIconButton (or our per-child circle) inherit the recorded band backdrop,
    // the pured-thin material, bloom stroke, shadow and 44dp circle geometry.
    val glassBarContext = if (bandBackdrop != null) {
        EllaGlassBarContext(
            buttonBackdrop = bandBackdrop,
            material = GlassTopAppBarDefaults.buttonMaterial(),
            style = GlassDefaults.Style,
            size = GlassTopAppBarDefaults.ButtonSize,
            // SmallLight's counter-light draws a dark lower rim that reads as a dirty
            // outline on the grayish sampled fill; dark theme keeps the bloom edge.
            stroke = GlassTopAppBarDefaults.buttonStroke()
                .takeIf { MiuixTheme.colorScheme.background.luminance() < 0.5f },
            shadow = GlassShadows.Regular,
            scrollAlpha = scrolledFraction,
        )
    } else {
        null
    }
    val progressiveLayer: Modifier? = if (enableProgressiveBlur && blurActive) {
        if (blurBackdrop != null && shaderSupported) {
            // Without a content backdrop the progressive blur only samples the wallpaper, whose
            // sharp clear end would still cover the list; fade the layer's alpha on the same
            // curve instead. A uniform gaussian band has no clear end, so it needs no fade.
            val hasContentBackdrop = backdrop != null && backdrop !== wallpaperBackdrop
            val tintAlpha = if (preservesSharedBackground) TransparentLiquidBandTintAlpha else LiquidBandTintAlpha
            val tint = BlurDefaults.blurColors(
                blendColors = listOf(BlendColorEntry(color = canvas.copy(alpha = tintAlpha)))
            )
            val gaussian = blurStyle == SettingsManager.TOP_BAR_BLUR_GAUSSIAN
            val band = if (gaussian) {
                Modifier.textureBlur(
                    backdrop = blurBackdrop,
                    shape = RectangleShape,
                    blurRadius = GaussianBandBlurRadius,
                    colors = tint
                )
            } else {
                Modifier.progressiveTextureBlur(
                    backdrop = blurBackdrop,
                    shape = RectangleShape,
                    blurRadius = LiquidBandBlurRadius,
                    gradient = LiquidBandGradient,
                    colors = tint
                )
            }
            Modifier
                .onGloballyPositioned { bandCoordinates = it }
                .then(if (bandBackdrop != null) Modifier.layerBackdrop(bandBackdrop) else Modifier)
                .then(if (!hasContentBackdrop && !gaussian) Modifier.easedAlphaFade().then(band) else band)
        } else {
            // No backdrop, or no RuntimeShader (API < 33, where drawBackdrop is a no-op anyway):
            // tint-only, on the same eased curve.
            val fallbackTintAlpha = if (preservesSharedBackground) TransparentFallbackTintAlpha else FallbackTintAlpha
            val fallbackTint = remember(canvas, fallbackTintAlpha) { easedFadeBrush(canvas, fallbackTintAlpha) }
            Modifier.background(fallbackTint)
        }
    } else null
    // OFF mode (or a page opting out) is a flat bar: on transparent pages it must still be
    // opaque, since content keeps scrolling underneath and a see-through bar would be unreadable.
    val clippedSurfaceAlpha = surfaceAlpha.coerceIn(0f, 1f)
    val flatBarColor = (if (color.alpha < 0.5f) canvas else color).copy(
        alpha = (if (color.alpha < 0.5f) canvas else color).alpha * clippedSurfaceAlpha
    )
    val barBackground = if (progressiveLayer == null) Modifier.background(flatBarColor) else Modifier
    val surfacedProgressiveLayer = progressiveLayer?.let { layer ->
        Modifier.graphicsLayer { alpha = clippedSurfaceAlpha * scrolledFraction }.then(layer)
    }

    val glassButtonTint = canvas.copy(alpha = GlassButtonTintAlpha)
    val effectiveActions: @Composable RowScope.() -> Unit = {
        if (LocalEllaGlassBarContext.current != null) {
            GlassCircledButtons(glassButtonTint) {
                with(TopBarRowScope) { actions() }
                settingsCloseAction?.let { close ->
                    IconButton(onClick = close) {
                        Icon(
                            imageVector = EllaIcons.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = titleColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        } else {
            actions()
            settingsCloseAction?.let { close ->
                IconButton(onClick = close) {
                    Icon(
                        imageVector = EllaIcons.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = titleColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
    // Double-tap-to-top convention: with a visible title only the title area reacts,
    // so the gesture never competes with navigation/action buttons; a title-less bar
    // listens on its whole surface (buttons still win because they consume the tap).
    fun Modifier.doubleTapTitle(): Modifier =
        if (onDoubleTapTitle != null || onTitleLongClick != null) {
            pointerInput(onDoubleTapTitle, onTitleLongClick) {
                detectTapGestures(
                    onDoubleTap = { onDoubleTapTitle?.invoke() },
                    onLongPress = { onTitleLongClick?.invoke() }
                )
            }
        } else {
            this
        }

    val topInset = if (defaultWindowInsetsPadding) {
        WindowInsets.statusBarsIgnoringVisibility.only(WindowInsetsSides.Top)
    } else {
        WindowInsets(0, 0, 0, 0)
    }

    if (centeredTitle) {
        TopBarSurface(modifier, barBackground, surfacedProgressiveLayer) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(topInset)
            ) {
                CompositionLocalProvider(LocalEllaGlassBarContext provides glassBarContext) {
                    SmallTopAppBar(
                        title = title,
                        color = Color.Transparent,
                        titleColor = titleColor,
                        subtitle = subtitle,
                        subtitleColor = subtitleColor,
                        navigationIcon = {
                            GlassCircledButtons(glassButtonTint) { navigationIcon() }
                        },
                        actions = effectiveActions,
                        scrollBehavior = scrollBehavior,
                        defaultWindowInsetsPadding = false,
                        titlePadding = titlePadding,
                        navigationIconPadding = navigationIconPadding,
                        actionIconPadding = actionIconPadding,
                        bottomContent = bottomContent
                    )
                }
                if (onDoubleTapTitle != null || onTitleLongClick != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .width(220.dp)
                            .height(56.dp)
                            .doubleTapTitle()
                    )
                }
                // Overlay scope = the centered title strip, so hosted popups anchor to it.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .width(220.dp)
                        .height(56.dp)
                ) { titleOverlay() }
            }
        }
        return
    }

    TopBarSurface(modifier, barBackground, surfacedProgressiveLayer) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(topInset)
                .then(
                    if (title.isBlank()) Modifier.doubleTapTitle() else Modifier
                )
        ) {
            // The title is an overlay, so the action row's real width isn't known when it is
            // laid out. Measure it instead of trusting each caller's hand-written reserve:
            // pages used to over-estimate it, leaving a dead gap between title and buttons
            // (#544). The caller's titleEndPadding is only a first-frame fallback.
            var actionsWidthPx by remember { mutableIntStateOf(0) }
            val measuredTitleEndPadding = with(androidx.compose.ui.platform.LocalDensity.current) {
                if (actionsWidthPx > 0) actionsWidthPx.toDp() + actionIconPadding + 8.dp else null
            }
            val availableTitleWidth =
                (maxWidth - titleStartPadding - (measuredTitleEndPadding ?: titleEndPadding)).coerceAtLeast(0.dp)
            CompositionLocalProvider(LocalEllaGlassBarContext provides glassBarContext) {
                SmallTopAppBar(
                    title = "",
                    color = Color.Transparent,
                    titleColor = titleColor,
                    subtitle = subtitle,
                    subtitleColor = subtitleColor,
                    navigationIcon = {
                        GlassCircledButtons(glassButtonTint) { navigationIcon() }
                    },
                    actions = {
                        Row(
                            modifier = Modifier.onSizeChanged { actionsWidthPx = it.width },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            effectiveActions()
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    defaultWindowInsetsPadding = false,
                    titlePadding = titlePadding,
                    navigationIconPadding = navigationIconPadding,
                    actionIconPadding = actionIconPadding,
                    bottomContent = bottomContent
                )
            }
            Text(
                text = title,
                color = titleColor,
                maxLines = 1,
                fontSize = MiuixTheme.textStyles.title3.fontSize,
                fontWeight = FontWeight.Medium,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = titleStartPadding, top = 12.dp)
                    .width(availableTitleWidth)
                    .then(if (title.isNotBlank()) Modifier.doubleTapTitle() else Modifier)
            )
            // Overlay scope = the title strip, so hosted popups morph out of the title
            // instead of the whole bar (the popup samples the parent layout's bounds).
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = titleStartPadding)
                    .width(availableTitleWidth)
                    .height(52.dp)
            ) { titleOverlay() }
        }
    }
}

/** Easing exponent the tint-only fallback shares with the progressive band's ramp. */
private val ProgressiveGradient = ProgressiveBlur.Top.copy(curve = 2.2f)

/** Tint-only fallback is heavier since there is no blur to separate the title from content. */
private const val FallbackTintAlpha = 0.86f
private const val TransparentFallbackTintAlpha = 0.24f

/**
 * Liquid-glass top bar (Miuix GlassTopAppBar recipe): a strong progressive blur band plus a
 * glass circle behind every button. The band fades out on a soft curve so its blurred region
 * melts into the page instead of ending on the bar's bottom edge.
 */
private const val LiquidBandBlurRadius = 56f

/** Uniform frost for the gaussian band: strong enough to read as glass, shy of the liquid peak. */
private const val GaussianBandBlurRadius = 32f
private const val LiquidBandTintAlpha = 0.3f
private const val TransparentLiquidBandTintAlpha = 0.12f
private val LiquidBandGradient = ProgressiveBlur.Top.copy(curve = 0.6f)
private const val GlassButtonTintAlpha = 0.34f
private val GlassButtonSpacing = 6.dp

/** How far the progressive band stretches below the bar (upstream GlassTopAppBar BandOverhang). */
private val ProgressiveOverhang = 10.dp

private const val EasedFadeStops = 12

/**
 * Hosts the bar with its background. The progressive layer is a separate matchParentSize child
 * whose drawn height is stretched by [ProgressiveOverhang] without changing the bar's measured
 * height, so padding/scroll math of every caller stays the same.
 */
@Composable
private fun TopBarSurface(
    modifier: Modifier,
    barBackground: Modifier,
    progressiveLayer: Modifier?,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth().then(barBackground)) {
        if (progressiveLayer != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        // Same trick upstream uses for the band: stretch the drawn layer below
                        // the bar so the blur's ramp ends over content. Scaling does not change
                        // the measured height, so callers' padding math stays bar-only.
                        val overhang = ProgressiveOverhang.toPx()
                        if (size.height > 0f && overhang > 0f) {
                            scaleY = (size.height + overhang) / size.height
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                    }
                    .then(progressiveLayer)
            )
        }
        content()
    }
}

/**
 * Same weight the Miuix progressive shaders use for the tint ramp (`rampWeight`):
 * smoothstep(1 − smoothstep(t)^curve). Zero slope at both ends, so no Mach band where it ends.
 */
private fun easedFadeWeight(t: Float): Float {
    val s = t * t * (3f - 2f * t)
    val w = 1f - s.pow(ProgressiveGradient.curve)
    return w * w * (3f - 2f * w)
}

private fun easedFadeBrush(color: Color, maxAlpha: Float): Brush = Brush.verticalGradient(
    *Array(EasedFadeStops + 1) { i ->
        val t = i / EasedFadeStops.toFloat()
        t to color.copy(alpha = color.alpha * maxAlpha * easedFadeWeight(t))
    }
)

private val EasedAlphaMask: Brush = easedFadeBrush(Color.Black, 1f)

/**
 * Draws [color] under [content] (whose offset residuals it forwards, so downscaled sampling stays
 * aligned). The rect is oversized to also cover the blur's padding ring, recorded under a translate.
 */
@Stable
private class OpaqueBaseBackdrop(
    val color: Color,
    val content: Backdrop,
) : Backdrop {

    override val isCoordinatesDependent: Boolean get() = content.isCoordinatesDependent

    override val offsetResidualX: Float get() = content.offsetResidualX
    override val offsetResidualY: Float get() = content.offsetResidualY

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        drawRect(
            color = color,
            topLeft = Offset(-size.width, -size.height),
            size = Size(size.width * 3f, size.height * 3f)
        )
        with(content) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
    }
}

/** Masks the following layers' alpha with the eased ramp (offscreen + DstIn). */
private fun Modifier.easedAlphaFade(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(brush = EasedAlphaMask, blendMode = BlendMode.DstIn)
    }

/**
 * No-op [RowScope] used to evaluate `actions`/`navigationIcon` slot lambdas outside a real Row
 * so each emitted child can be measured and wrapped individually.
 */
private object TopBarRowScope : RowScope {
    override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = this
    override fun Modifier.align(alignment: Alignment.Vertical): Modifier = this
    override fun Modifier.alignBy(alignmentLine: HorizontalAlignmentLine): Modifier = this
    override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier = this
    override fun Modifier.alignByBaseline(): Modifier = this
}

/**
 * Geometry and material a liquid-glass top bar hands to its circled buttons. Mirrors what
 * upstream's internal header context carries, but scoped to Ella: the buttons here are painted
 * by [GlassCircledButtons] rather than the library's GlassIconButton, so only the fields the
 * circles read are kept.
 */
private data class EllaGlassBarContext(
    val buttonBackdrop: Backdrop?,
    val material: GlassMaterial,
    val style: GlassStyle,
    val size: Dp,
    val stroke: EdgeStroke?,
    val shadow: GlassShadow?,
    val scrollAlpha: Float,
)

private val LocalEllaGlassBarContext = staticCompositionLocalOf<EllaGlassBarContext?> { null }

/**
 * Lays out each direct child emitted by [content] in a row and paints a glass circle behind
 * every one — the liquid-glass top bar's per-button pill. Material, stroke, shadow, style and
 * circle geometry come from [LocalEllaGlassBarContext], mirroring what a Miuix [GlassIconButton]
 * inside a `GlassTopAppBar`: a pured-thin material circle over the recorded band, `shading`
 * off (the band already supplies the body), so every button renders as the same 44dp pill the
 * demo shows. Without a bar context the children draw as-is.
 */
@Composable
private fun GlassCircledButtons(
    tint: Color,
    content: @Composable () -> Unit,
) {
    val context = LocalEllaGlassBarContext.current
    val backdrop = context?.buttonBackdrop
    if (context == null || backdrop == null) {
        content()
        return
    }
    SubcomposeLayout { constraints ->
        val spacingPx = GlassButtonSpacing.roundToPx()
        val minCirclePx = context.size.roundToPx()
        val itemConstraints = Constraints(
            minWidth = 0,
            minHeight = 0,
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else 384.dp.roundToPx(),
            maxHeight = 56.dp.roundToPx(),
        )
        val items = subcompose("glass-top-bar-buttons", content)
            .map { it.measure(itemConstraints) }
        if (items.isEmpty()) return@SubcomposeLayout layout(0, 0) {}
        val width = items.sumOf { it.width } + spacingPx * (items.size - 1)
        val height = items.maxOf { it.height }
        val xs = IntArray(items.size)
        val circleSizes = IntArray(items.size)
        var x = 0
        items.forEachIndexed { i, p ->
            xs[i] = x
            // The demo's button pill is a fixed diameter; a child only grows its circle.
            circleSizes[i] = maxOf(minOf(p.width, p.height), minCirclePx)
            x += p.width + spacingPx
        }
        val circles = subcompose("glass-top-bar-circles") {
            circleSizes.forEach { dPx ->
                val circleRadius = with(this@SubcomposeLayout) { (dPx / 2f).toDp() }
                Box(
                    modifier = Modifier
                        .graphicsLayer { alpha = context.scrollAlpha }
                        .glassPanel(
                            backdrop = backdrop,
                            shape = GlassShape(circleRadius),
                            style = context.style,
                            material = context.material,
                            stroke = context.stroke,
                            shadow = context.shadow,
                            shading = false,
                            fallback = Modifier.clip(CircleShape).background(tint),
                        )
                )
            }
        }.mapIndexed { i, measurable ->
            measurable.measure(Constraints.fixed(circleSizes[i], circleSizes[i]))
        }
        layout(width, height) {
            circles.forEachIndexed { i, circle ->
                circle.placeRelative(
                    xs[i] + (items[i].width - circleSizes[i]) / 2,
                    (height - circleSizes[i]) / 2,
                )
            }
            items.forEachIndexed { i, placeable ->
                placeable.placeRelative(xs[i], (height - placeable.height) / 2)
            }
        }
    }
}
