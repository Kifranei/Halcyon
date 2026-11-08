package com.ella.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ella.music.data.BottomBarStyle
import com.ella.music.ui.components.EllaIcons
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationRailState
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The visible rail's morph state, for page content that must clear the collapsed capsule. */
internal val LocalNavigationRailState = staticCompositionLocalOf<GlassNavigationRailState?> { null }

/**
 * Caps this element's width so its end edge stops short of the collapsed rail capsule's start
 * edge ([GlassNavigationRailState.collapsedStart]). Only binds while the rail is collapsed:
 * once the panel slides out the content is already offset by the caller's progress inset.
 */
internal fun Modifier.railCollapsedCapsuleAvoidance(): Modifier = composed {
    val state = LocalNavigationRailState.current ?: return@composed this
    layout { measurable, constraints ->
        val cap = (state.collapsedStart - RailCapsuleClearance).toPx().roundToInt()
        val maxWidth = if (state.progress < 0.5f && cap > 0) {
            minOf(constraints.maxWidth, cap)
        } else constraints.maxWidth
        val placeable = measurable.measure(
            constraints.copy(minWidth = 0, maxWidth = maxWidth.coerceAtLeast(0))
        )
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

/**
 * Pushes the element below the collapsed top capsule (`collapsedTop + collapsedHeight`) instead
 * of sharing its row — the miuix search-overlay clearance model. No-op once the panel expands
 * (page content is already inset by the progress offset).
 */
internal fun Modifier.railCollapsedCapsuleTopOffset(): Modifier = composed {
    val state = LocalNavigationRailState.current ?: return@composed this
    layout { measurable, constraints ->
        val top = if (state.progress < 0.5f) {
            (GlassNavigationRailDefaults.CollapsedTop +
                GlassNavigationRailDefaults.CollapsedHeight +
                RailCapsuleClearance).roundToPx()
        } else 0
        val placeable = measurable.measure(
            constraints.copy(minHeight = 0, maxHeight = (constraints.maxHeight - top).coerceAtLeast(0))
        )
        layout(placeable.width, (placeable.height + top).coerceAtMost(constraints.maxHeight)) {
            placeable.placeRelative(0, top)
        }
    }
}

/** Adapted from KnSQL's App.kt SectionRail and ui/Adaptive.kt wide-screen layout. */
internal fun useNavigationRail(
    style: BottomBarStyle,
    windowWidthDp: Float,
    windowHeightDp: Float,
    tablet: Boolean
): Boolean {
    if (windowWidthDp <= 0f || windowHeightDp <= 0f) return false
    // Landscape navigation follows the window, regardless of the portrait dock preference.
    if (windowWidthDp > windowHeightDp) return true
    return style == BottomBarStyle.Normal && windowWidthDp >= 600f &&
        (tablet || windowWidthDp >= 840f || windowHeightDp / windowWidthDp < 1.2f)
}

/**
 * The wide-screen side navigation, drawn as the floating glass rail of the Miuix library.
 *
 * The collapsed capsule renders labels only, so the search destination is not given a capsule
 * label: it moves to the rail's secondary items (a row under the divider while expanded) and
 * rides the collapsed capsule as a floating glass icon circle at its end edge — the separate
 * search-button pattern the Miuix demo uses beside its navigation bar.
 */
@Composable
internal fun MainNavigationRail(
    state: GlassNavigationRailState,
    tabs: List<BottomDockTab>,
    currentTabRoute: String?,
    currentRoute: String?,
    mergeSearch: Boolean,
    onNavigate: (String) -> Unit,
    onNavigateSearch: () -> Unit,
    searching: Boolean = currentRoute.isSearchRoute(),
    backdrop: Backdrop? = null,
    modifier: Modifier = Modifier
) {
    val searchLabel = stringResource(R.string.common_search)
    // Tab positions first, search destinations last: the rail addresses secondary items at
    // items.size + secondaryIndex, which matches the order allDestinations is assembled in.
    val destinations = remember(tabs, mergeSearch, searchLabel) {
        val primaries = tabs.filter { !it.route.isSearchRoute() }
            .map { RailDestination(it.route, it.icon, it.label) }
        val secondaries = tabs.filter { it.route.isSearchRoute() }
            .map { RailDestination(it.route, it.icon, it.label) }
            .ifEmpty {
                if (mergeSearch) emptyList()
                else listOf(RailDestination(SEARCH_KEY, EllaIcons.Search, searchLabel))
            }
        primaries to secondaries
    }
    val (primaryDestinations, searchDestinations) = destinations
    val allDestinations = primaryDestinations + searchDestinations
    val selectedIndex = allDestinations.indexOfFirst { destination ->
        val searchItem = destination.key == SEARCH_KEY || destination.key.isSearchRoute()
        if (searching) searchItem else !searchItem && currentTabRoute == destination.key
    }.coerceAtLeast(0)

    // The rail's internal inset padding stays off so the floating search circle shares the
    // capsule's inset area (collapsedStart/collapsedWidth are relative to it).
    Box(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.systemBars
                    .union(WindowInsets.captionBar)
                    .union(WindowInsets.displayCutout)
            )
    ) {
        GlassNavigationRail(
            items = primaryDestinations.map { GlassNavigationItem(icon = it.icon, label = it.label) },
            secondaryItems = searchDestinations.map { GlassNavigationItem(icon = it.icon, label = it.label) },
            selectedIndex = selectedIndex,
            onSelect = { index ->
                val destination = allDestinations.getOrNull(index) ?: return@GlassNavigationRail
                if (index == selectedIndex) return@GlassNavigationRail
                if (destination.key == SEARCH_KEY) onNavigateSearch() else onNavigate(destination.key)
            },
            backdrop = backdrop,
            state = state,
            defaultWindowInsetsPadding = false,
            expandContentDescription = stringResource(R.string.navigation_rail_expand),
            collapseContentDescription = stringResource(R.string.navigation_rail_collapse)
        )
        val searchDestination = searchDestinations.firstOrNull()
        if (searchDestination != null && state.progress < 0.5f && state.collapsedWidth > 0.dp) {
            GlassIconButton(
                onClick = {
                    if (searchDestination.key == SEARCH_KEY) onNavigateSearch()
                    else onNavigate(searchDestination.key)
                },
                backdrop = backdrop,
                modifier = Modifier
                    .graphicsLayer { alpha = 1f - state.progress * 2f }
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            val x = (
                                state.collapsedStart + state.collapsedWidth + RailSearchButtonGap
                                ).toPx().roundToInt()
                                .coerceAtMost((constraints.maxWidth - placeable.width).coerceAtLeast(0))
                            val y = (
                                GlassNavigationRailDefaults.CollapsedTop +
                                    (GlassNavigationRailDefaults.CollapsedHeight - placeable.height.toDp()) / 2
                                ).toPx().roundToInt()
                            placeable.place(x, y)
                        }
                    }
            ) {
                Icon(
                    imageVector = searchDestination.icon,
                    contentDescription = searchDestination.label,
                    tint = if (searching) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** One rail destination. [key] is the route to open, or [SEARCH_KEY] for the search destination. */
private class RailDestination(
    val key: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String
)

private const val SEARCH_KEY = "__search__"
private val RailSearchButtonGap = 8.dp
private val RailCapsuleClearance = 12.dp
