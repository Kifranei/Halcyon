package com.ella.music.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import com.ella.music.player.LyricClockBus
import com.ella.music.player.LyricRenderMetrics
import com.ella.music.player.PlaybackClockSource
import kotlinx.coroutines.flow.combine

/**
 * Unified lyric clock reader for all surfaces (player page, desktop overlay, mini lyrics, poster).
 * - While playing & active: advances smoothly on vsync via [withFrameNanos].
 * - While paused: subscribes to [clockBus.snapshots] and [clockBus.preview] so seeks and track
 *   transitions update immediately without relying on parent recomposition / SideEffect.
 * - Both paths apply [offsetMs] identically.
 */
@Composable
internal fun rememberLyricClockPosition(
    clockBus: LyricClockBus = PlaybackClockSource,
    active: Boolean = true,
    offsetMs: Long = 0L,
    fallbackMs: Long = 0L,
    provider: (() -> Long?)? = null
): State<Long> {
    val initial = remember(clockBus, offsetMs) {
        val raw = provider?.invoke() ?: clockBus.currentDisplayPositionMs()
        if (raw != null) (raw - offsetMs).coerceAtLeast(0L) else fallbackMs.coerceAtLeast(0L)
    }
    val position = remember { mutableLongStateOf(initial) }
    val latestFallback by rememberUpdatedState(fallbackMs)
    val latestProvider by rememberUpdatedState(provider)
    val latestOffset by rememberUpdatedState(offsetMs)

    fun readNow(): Long {
        val raw = latestProvider?.invoke() ?: clockBus.currentDisplayPositionMs()
        return if (raw != null) {
            (raw - latestOffset).coerceAtLeast(0L)
        } else {
            latestFallback.coerceAtLeast(0L)
        }
    }

    // Reactive updates whenever snapshot or local seek preview changes (critical while paused!).
    LaunchedEffect(clockBus, active, offsetMs) {
        combine(clockBus.snapshots, clockBus.preview) { snap, prev ->
            Triple(snap?.instance, snap?.segment to snap?.positionMs, prev?.requestId to prev?.targetMs)
        }.collect {
            position.longValue = readNow()
        }
    }

    // Continuous vsync extrapolation while playing and visible.
    LaunchedEffect(clockBus, active) {
        if (!active) return@LaunchedEffect
        clockBus.snapshots.collect { snap ->
            if (snap?.playing != true) {
                position.longValue = readNow()
                return@collect
            }
            while (true) {
                withFrameNanos { LyricRenderMetrics.frame(it) }
                position.longValue = readNow()
                if (clockBus.snapshots.value?.playing != true) break
            }
        }
    }

    return position
}

/** Compatibility wrapper delegating to [rememberLyricClockPosition]. */
@Composable
internal fun rememberLyricFramePosition(
    sampledMs: Long,
    playing: Boolean,
    active: Boolean = true,
    provider: (() -> Long?)? = LocalPlayerLyricPositionProvider.current,
    offsetMs: Long = 0L
): State<Long> {
    val clockState = rememberLyricClockPosition(
        clockBus = PlaybackClockSource,
        active = active,
        offsetMs = offsetMs,
        fallbackMs = sampledMs,
        provider = provider
    )
    // Also react when a pure fallback caller (without PlaybackClockSource attached) updates sampledMs while paused.
    LaunchedEffect(sampledMs, playing, active) {
        if (PlaybackClockSource.snapshot == null && PlaybackClockSource.preview.value == null) {
            (clockState as? androidx.compose.runtime.MutableLongState)?.longValue = sampledMs.coerceAtLeast(0L)
        }
    }
    return clockState
}
