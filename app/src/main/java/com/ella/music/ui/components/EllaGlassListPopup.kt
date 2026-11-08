package com.ella.music.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.utils.WindowNavigationEventScope

/**
 * OS4 glass dropdown popup. Hosts the public [GlassPopup] panel inside a platform [Popup]
 * positioned at the window origin; the parent layout's bounds are captured by the
 * position provider, matching the anchor semantics [WindowListPopup] had.
 *
 * Stays composed while the exit animation runs: a mirrored morph spring tracks the panel's
 * own animation, and the window is removed exactly when the spring settles, with
 * [onDismissFinished] reported at the same moment.
 */
@Composable
internal fun EllaGlassListPopup(
    show: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchorBoundsOverride: Rect? = null,
    maxHeight: Dp = GlassPopupDefaults.MaxHeight,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var capturedAnchor by remember { mutableStateOf(Rect.Zero) }
    val anchorBounds = anchorBoundsOverride ?: capturedAnchor
    val latestOnDismissFinished by rememberUpdatedState(onDismissFinished)
    LaunchedEffect(show) { if (show) open = true }
    if (!open) return
    Popup(
        popupPositionProvider = remember {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchor: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize
                ): IntOffset {
                    capturedAnchor = Rect(
                        anchor.left.toFloat(), anchor.top.toFloat(),
                        anchor.right.toFloat(), anchor.bottom.toFloat()
                    )
                    return IntOffset(-anchor.left, -anchor.top)
                }
            }
        },
        properties = PopupProperties(focusable = true),
        onDismissRequest = onDismissRequest,
    ) {
        // The popup window owns its own back-event dispatcher; re-resolve it so predictive
        // back inside the panel tracks the system gesture instead of the host composition's.
        WindowNavigationEventScope {
            Box(Modifier.fillMaxSize()) {
                GlassPopup(
                    show = show,
                    onDismissRequest = onDismissRequest,
                    anchorBounds = anchorBounds,
                    backdrop = LocalBackdrop.current,
                    sizing = GlassPopupSizing(maxHeight = maxHeight),
                    modifier = modifier,
                    content = content,
                )
                // The panel morphs out on GlassMotion.popupMorph(); mirroring the same spring
                // here pins the window teardown to the animation's actual end instead of a
                // fixed timeout. Springs snap to the exact target once inside their visibility
                // threshold, so zero is reached rather than asymptotically approached.
                val mirrorProgress by animateFloatAsState(
                    targetValue = if (show) 1f else 0f,
                    animationSpec = GlassMotion.popupMorph(),
                    label = "ellaGlassPopupMirror",
                )
                LaunchedEffect(show, mirrorProgress) {
                    if (!show && mirrorProgress == 0f) {
                        open = false
                        latestOnDismissFinished?.invoke()
                    }
                }
            }
        }
    }
}
