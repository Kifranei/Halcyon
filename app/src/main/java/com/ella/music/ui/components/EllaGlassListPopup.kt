package com.ella.music.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassPopupVisuals

/**
 * OS4 glass dropdown popup, hosted in the app root Box (see `LocalEllaDropdownPopupHost`).
 *
 * `GlassDropdownPopup` samples the recorded backdrop layer, which only works inside the same
 * window as that layer — a platform `Popup` window cannot draw it, which is why the old
 * implementation always fell back to an opaque panel. Call sites therefore register a spec here;
 * the root `Box` renders the actual `GlassDropdownPopup` as a sibling of the rail, outside the
 * recorded layer, matching the miuix demo layout.
 */
internal class EllaDropdownPopupSpec(
    val show: Boolean,
    val anchorBounds: Rect,
    val maxHeight: Dp,
    val modifier: Modifier,
    val anchor: GlassPopupAnchor?,
    val onDismissRequest: () -> Unit,
    val content: (@Composable ColumnScope.() -> Unit)?,
    val anchorContent: (@Composable () -> Unit)? = null,
    val entries: List<DropdownEntry>? = null,
    val collapseOnSelection: Boolean = true,
)

internal class EllaDropdownPopupHost {
    private val _specs = mutableStateMapOf<Any, EllaDropdownPopupSpec>()
    val specs: Map<Any, EllaDropdownPopupSpec> get() = _specs
    fun register(key: Any, spec: EllaDropdownPopupSpec) {
        _specs[key] = spec
    }
    fun unregister(key: Any) {
        _specs.remove(key)
    }
}

internal val LocalEllaDropdownPopupHost = staticCompositionLocalOf<EllaDropdownPopupHost?> { null }

@Composable
internal fun EllaGlassListPopup(
    show: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchorBoundsOverride: Rect? = null,
    maxHeight: Dp = GlassPopupDefaults.MaxHeight,
    anchor: GlassPopupAnchor? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Sentinel replicating Popup anchor semantics: the anchor is the parent layout's bounds.
    var capturedAnchor by remember { mutableStateOf(Rect.Zero) }
    Box(Modifier.onGloballyPositioned { coords ->
        capturedAnchor = coords.parentLayoutCoordinates?.boundsInWindow() ?: coords.boundsInWindow()
    })
    val anchorBounds = anchorBoundsOverride ?: capturedAnchor
    val host = LocalEllaDropdownPopupHost.current ?: return
    val latestContent by rememberUpdatedState(content)
    val latestOnDismissFinished by rememberUpdatedState(onDismissFinished)
    val key = remember { Any() }
    SideEffect {
        host.register(key, EllaDropdownPopupSpec(show, anchorBounds, maxHeight, modifier, anchor, onDismissRequest, latestContent))
    }
    DisposableEffect(key) { onDispose { host.unregister(key) } }
    // The spec must outlive `show = false` so the exit morph can run; the panel stays registered
    // a beat past dismissal (matching the old window teardown that waited for the spring), then
    // reports completion through onDismissFinished like the previous implementation did.
    LaunchedEffect(show) {
        if (!show) {
            delay(600)
            host.unregister(key)
            latestOnDismissFinished?.invoke()
        }
    }
}

/**
 * Icon-button anchored glass menu — the host renders miuix `GlassIconDropdownMenu`, which
 * morphs the trigger button (marked `glassPopupAnchor`/`glassPopupAnchorContent` at the call
 * site) into the panel, like the miuix demo's top-bar menus.
 */
@Composable
internal fun EllaIconDropdownMenu(
    show: Boolean,
    onDismissRequest: () -> Unit,
    anchor: GlassPopupAnchor,
    anchorContent: @Composable () -> Unit,
    entries: List<DropdownEntry>,
    modifier: Modifier = Modifier,
    maxHeight: Dp = GlassPopupDefaults.MaxHeight,
    collapseOnSelection: Boolean = true,
    onDismissFinished: (() -> Unit)? = null,
) {
    val host = LocalEllaDropdownPopupHost.current ?: return
    val latestAnchorContent by rememberUpdatedState(anchorContent)
    val latestEntries by rememberUpdatedState(entries)
    val latestOnDismissFinished by rememberUpdatedState(onDismissFinished)
    val key = remember { Any() }
    SideEffect {
        host.register(
            key,
            EllaDropdownPopupSpec(
                show = show,
                anchorBounds = Rect.Zero,
                maxHeight = maxHeight,
                modifier = modifier,
                anchor = anchor,
                onDismissRequest = onDismissRequest,
                content = null,
                anchorContent = latestAnchorContent,
                entries = latestEntries,
                collapseOnSelection = collapseOnSelection,
            )
        )
    }
    DisposableEffect(key) { onDispose { host.unregister(key) } }
    LaunchedEffect(show) {
        if (!show) {
            delay(600)
            host.unregister(key)
            latestOnDismissFinished?.invoke()
        }
    }
}

/**
 * Renders every spec registered into [host]. Called in the app root Box and again inside each
 * overlay surface (sheets/dialogs host their own popups — specs registered in page content
 * render under a Scaffold-hosted overlay and would be invisible).
 */
@Composable
internal fun BoxScope.EllaDropdownPopupSpecs(
    host: EllaDropdownPopupHost,
    backdrop: Backdrop?,
    visuals: GlassPopupVisuals = GlassPopupDefaults.visuals(),
) {
    host.specs.values.forEach { spec ->
        if (spec.entries != null && spec.anchor != null && spec.anchorContent != null) {
            GlassIconDropdownMenu(
                show = spec.show,
                onDismissRequest = spec.onDismissRequest,
                anchor = spec.anchor,
                anchorContent = spec.anchorContent,
                entries = spec.entries,
                backdrop = backdrop,
                sizing = GlassPopupSizing(maxHeight = spec.maxHeight),
                modifier = spec.modifier,
                visuals = visuals,
                collapseOnSelection = spec.collapseOnSelection,
            )
        } else if (spec.content != null) {
            GlassDropdownPopup(
                show = spec.show,
                onDismissRequest = spec.onDismissRequest,
                anchorBounds = spec.anchorBounds,
                backdrop = backdrop,
                sizing = GlassPopupSizing(maxHeight = spec.maxHeight),
                modifier = spec.modifier,
                anchor = spec.anchor,
                visuals = visuals,
                content = spec.content,
            )
        }
    }
}
