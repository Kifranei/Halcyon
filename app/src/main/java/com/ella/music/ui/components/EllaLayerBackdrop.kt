package com.ella.music.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop

/**
 * Observer-side state for the Miuix demo's top-bar reveal: the demo's top bar is bare at
 * rest — no blur band, no glass buttons — and both fade in once content scrolls underneath
 * the bar. Nested-scroll deltas dispatched by a page's scrolling container reach this
 * connection because it sits on the [layerBackdrop] node, an ancestor of the scroller.
 * The reporter consumes nothing; it only integrates the real applied scroll distance.
 */
internal class TopBarScrollReporter : NestedScrollConnection {
    var scrolledPx by mutableFloatStateOf(0f)
        private set

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // Nested-scroll deltas run negative when content scrolls forward (down a list), so the
        // accumulated distance is the negated sum clamped at the page's resting top.
        if (consumed.y != 0f) scrolledPx = (scrolledPx - consumed.y).coerceAtLeast(0f)
        return Offset.Zero
    }

    /**
     * Absolute-offset report from the page's own ScrollState/LazyListState. Deltas alone
     * cannot see a restored scroll position (rememberSaveable restores without dispatching
     * nested-scroll events), so a recreated page would sit scrolled with the bar blur hidden.
     * Pages wired through rememberSettingsScrollState/LazyListState report their real offset
     * every frame it changes; the delta path stays for pages without a wired state.
     */
    fun reportScrollPosition(px: Float) {
        scrolledPx = px.coerceAtLeast(0f)
    }
}

// Pages pass the same LayerBackdrop to EllaSmallTopAppBar(backdrop = ...) and to
// Modifier.ellaLayerBackdrop(backdrop) on their scrolling container, so the backdrop
// instance is the key that pairs a page's scrolling with its top bar. Weak keys keep a
// destroyed page from pinning its GraphicsLayer through this map.
private val topBarScrollReporters =
    Collections.synchronizedMap(WeakHashMap<Backdrop, TopBarScrollReporter>())

internal fun topBarScrollReporter(backdrop: Backdrop): TopBarScrollReporter =
    synchronized(topBarScrollReporters) {
        topBarScrollReporters.getOrPut(backdrop) { TopBarScrollReporter() }
    }

/**
 * Pixel density the page's backdrop layer records at. Every backdrop consumer samples it
 * underneath a blur, where the reduced source resolution is imperceptible, and recording at
 * half resolution cuts the per-frame layer rasterization to roughly a quarter of the
 * full-resolution miuix [layerBackdrop] node (~4ms -> ~1ms measured in issueGL during a
 * library fling on SD 7+ Gen 2).
 */
private const val BackdropRecordScale = 0.5f

/**
 * Drop-in for `Modifier.layerBackdrop` that additionally reports the decorated content's
 * nested-scroll deltas to the [TopBarScrollReporter] keyed by [backdrop]. Applied to the
 * page's scrolling container, exactly where `layerBackdrop` was.
 *
 * Unlike the miuix node, the content is drawn to the screen directly and the backdrop's
 * graphics layer records it at [BackdropRecordScale] resolution; the layer is then tagged
 * with the inverse scale so `drawBackdrop` still maps it across the full viewport for every
 * sampler — geometry is unchanged, only the sampled texture is smaller.
 *
 * Supports only the default `rememberLayerBackdrop()` contract (no backgroundColor fill,
 * underlay, or custom onDraw) which is what every call site uses.
 */
fun Modifier.ellaLayerBackdrop(backdrop: LayerBackdrop): Modifier =
    then(EllaLayerBackdropElement(backdrop))
        .nestedScroll(topBarScrollReporter(backdrop))

private class EllaLayerBackdropElement(
    val backdrop: LayerBackdrop,
) : ModifierNodeElement<EllaLayerBackdropNode>() {

    override fun create(): EllaLayerBackdropNode = EllaLayerBackdropNode(backdrop)

    override fun update(node: EllaLayerBackdropNode) {
        node.updateBackdrop(backdrop)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ellaLayerBackdrop"
        properties["backdrop"] = backdrop
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EllaLayerBackdropElement) return false
        return backdrop == other.backdrop
    }

    override fun hashCode(): Int = backdrop.hashCode()
}

private class EllaLayerBackdropNode(
    var backdrop: LayerBackdrop,
) : Modifier.Node(),
    DrawModifierNode,
    GlobalPositionAwareModifierNode {

    private var coordinates: LayoutCoordinates? = null

    fun updateBackdrop(backdrop: LayerBackdrop) {
        if (this.backdrop === backdrop) return
        setBackdropCoordinates(this.backdrop, null)
        this.backdrop = backdrop
        setBackdropCoordinates(backdrop, coordinates)
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val layer = backdrop.graphicsLayer
        val w = (size.width * BackdropRecordScale).roundToInt()
        val h = (size.height * BackdropRecordScale).roundToInt()
        if (w <= 0 || h <= 0) return
        // DrawScope.record is source-hidden; replicate it with public APIs: swap this
        // scope's canvas onto the layer's recording canvas for the block's duration,
        // so drawContent() rasterizes into the layer at the reduced texture size.
        val ctx = drawContext
        val prevCanvas = ctx.canvas
        val prevSize = ctx.size
        layer.record(this, layoutDirection, IntSize(w, h)) {
            ctx.canvas = drawContext.canvas
            ctx.size = drawContext.size
            // The scale transform must land on the OUTER context — the one drawContent()
            // rasterizes through — not on the record lambda's own DrawScope receiver.
            this@draw.scale(BackdropRecordScale, BackdropRecordScale, Offset.Zero) {
                this@draw.drawContent()
            }
        }
        ctx.canvas = prevCanvas
        ctx.size = prevSize
        // Samplers draw this layer stretched across the full viewport region it was
        // captured from, so scale the half-res record back up around its own top-left.
        layer.pivotOffset = Offset.Zero
        layer.scaleX = size.width / w
        layer.scaleY = size.height / h
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) {
            this.coordinates = coordinates
            setBackdropCoordinates(backdrop, coordinates)
        }
    }

    override fun onDetach() {
        coordinates = null
        setBackdropCoordinates(backdrop, null)
    }
}

// LayerBackdrop.layerCoordinates is internal to the miuix module; the backdrop contract
// needs it so samplers can map their window position into the recorded layer. The setter
// is public in bytecode under a module-mangled name — reflection keeps this node a pure
// drop-in for layerBackdrop without forking the library. If miuix renames it, samplers
// simply see no coordinates and degrade to their plain-tint fallback.
private val layerCoordinatesSetter: Method? = runCatching {
    LayerBackdrop::class.java.getDeclaredMethod(
        "setLayerCoordinates\$top_yukonga_miuix_kmp_miuix_blur",
        LayoutCoordinates::class.java,
    )
}.getOrNull()

private fun setBackdropCoordinates(backdrop: LayerBackdrop, coordinates: LayoutCoordinates?) {
    runCatching { layerCoordinatesSetter?.invoke(backdrop, coordinates) }
}

/** Scroll distance over which the blur band and glass buttons ramp in. */
private val TopBarScrollFadeDistance = 56.dp

/**
 * The top bar's reveal amount: 0 while the page rests at the top, ramping to 1 as content
 * scrolls [TopBarScrollFadeDistance] under the bar. Pages without their own [backdrop]
 * layer (wallpaper-backed or flat) have no scroll signal and keep the always-on look.
 */
@Composable
internal fun rememberTopBarScrolledFraction(backdrop: Backdrop?): Float {
    val wallpaperBackdrop = LocalBackdrop.current
    val reporter = backdrop
        ?.takeIf { it !== wallpaperBackdrop }
        ?.let { topBarScrollReporter(it) }
    val fadeDistancePx = with(LocalDensity.current) { TopBarScrollFadeDistance.toPx() }
    val target = if (reporter == null) 1f
        else (reporter.scrolledPx / fadeDistancePx).coerceIn(0f, 1f)
    val fraction by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "topBarScrolledFraction",
    )
    return fraction
}
