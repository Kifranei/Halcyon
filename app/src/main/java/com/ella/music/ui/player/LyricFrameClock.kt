package com.ella.music.ui.player

import androidx.compose.runtime.*

/** All lyric windows read the same service clock across low-frequency content updates.
 * Consumers read this state during drawing, rather than remeasuring text every frame.
 */
@Composable
internal fun rememberLyricFramePosition(
    sampledMs: Long,
    playing: Boolean,
    active: Boolean = true,
    provider: (() -> Long?)? = LocalPlayerLyricPositionProvider.current,
    offsetMs: Long = 0L
): State<Long> {
    val position = remember { mutableLongStateOf(sampledMs) }
    val latestSample by rememberUpdatedState(sampledMs)
    val latestProvider by rememberUpdatedState(provider)
    val latestOffset by rememberUpdatedState(offsetMs)
    SideEffect { if (!playing || !active) position.longValue = (provider?.invoke() ?: sampledMs).coerceAtLeast(0L) }
    LaunchedEffect(playing, active) {
        if (!playing || !active) return@LaunchedEffect
        while (true) {
            withFrameNanos { com.ella.music.player.LyricRenderMetrics.frame(it) }
            position.longValue = latestProvider?.invoke()?.let { (it - latestOffset).coerceAtLeast(0L) }
                ?: latestSample.coerceAtLeast(0L)
        }
    }
    return position
}
