package com.ella.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ella.music.R
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * How far the button keeps from the three-dot menu of the song row behind it.
 *
 * The button is anchored to the bottom-end corner by its callers, on the same 22 dp from the
 * trailing edge as each song row's "more" button, so whenever the two line up vertically the
 * floating button covered that row's menu and it could not be tapped. Shifting the button inward
 * by this amount moves it clear of the whole 32 dp wide "more" target, leaving a small gap.
 */
private val LocateButtonEndAvoidance = 36.dp

@Composable
fun LocateCurrentSongFloatingButton(
    listState: LazyListState,
    currentItemIndex: Int,
    locateRequest: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    additionalTopClearance: Dp = 0.dp,
    topClearanceReady: Boolean = true
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val additionalTopClearancePx = with(density) { additionalTopClearance.toPx() }.toInt()
    fun locateScrollOffset(): Int =
        -(listState.layoutInfo.beforeContentPadding + additionalTopClearancePx)
    var handledLocateRequest by remember {
        // A locate request can be emitted by the previous screen before this destination has
        // resolved its list.  Treat that request as already handled on first composition;
        // otherwise album/artist pages jump to the current song as soon as their list appears.
        mutableIntStateOf(locateRequest)
    }
    val visible by remember(currentItemIndex, enabled) {
        derivedStateOf {
            if (!enabled || currentItemIndex < 0) return@derivedStateOf false
            val visibleIndexes = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (visibleIndexes.isEmpty()) return@derivedStateOf false
            visibleIndexes.none { kotlin.math.abs(it - currentItemIndex) <= 2 }
        }
    }

    LaunchedEffect(locateRequest, currentItemIndex, topClearanceReady) {
        if (!topClearanceReady || !shouldHonorLocateCurrentSongRequest(locateRequest, handledLocateRequest, currentItemIndex)) {
            return@LaunchedEffect
        }
        handledLocateRequest = locateRequest
        listState.animateScrollToItem(currentItemIndex, scrollOffset = locateScrollOffset())
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier
            // Applied after the caller's alignment so it shifts the button away from the trailing
            // edge without disturbing the alignment itself.
            .padding(end = LocateButtonEndAvoidance)
    ) {
        FloatingActionButton(
            onClick = {
                if (currentItemIndex >= 0) {
                    scope.launch { listState.animateScrollToItem(currentItemIndex, scrollOffset = locateScrollOffset()) }
                }
            },
            minWidth = 46.dp,
            minHeight = 46.dp,
            containerColor = MiuixTheme.colorScheme.primary
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_my_location),
                contentDescription = stringResource(R.string.player_locate_current_song),
                tint = MiuixTheme.colorScheme.onPrimary,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

internal fun shouldHonorLocateCurrentSongRequest(
    locateRequest: Int,
    handledRequest: Int,
    currentItemIndex: Int
): Boolean = locateRequest > 0 && locateRequest != handledRequest && currentItemIndex >= 0
