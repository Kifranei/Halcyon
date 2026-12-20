package com.ella.music.player

import android.os.SystemClock
import kotlinx.coroutines.flow.StateFlow

internal enum class SeekState {
    IDLE,
    PENDING,
    SETTLED,
    FAILED
}

/** Immutable service-owned media time. All timestamps use elapsedRealtime, never wall time. */
internal data class PlaybackClockSnapshot(
    val instance: Long,
    val segment: Long,
    val mediaId: String?,
    val positionMs: Long,
    val sampledAtMs: Long,
    val speed: Float,
    val playing: Boolean,
    val buffering: Boolean = false,
    val durationMs: Long = Long.MAX_VALUE,
    val probeTrusted: Boolean = true,
    val canExtrapolate: Boolean = true,
    val seekRequestId: Long = 0L,
    val seekTargetMs: Long? = null,
    val seekState: SeekState = SeekState.IDLE,
    val sinkSequence: Long = 0L,
    val sinkAgeMs: Long? = null,
    val pairingRetries: Int = 0,
    val readDurationMs: Long = 0L
) {
    /** Compatibility aliases for diagnostic readers and legacy tests. */
    val requestId: Long get() = seekRequestId
}

/** Local preview broadcast immediately when a client issues a seek; cleared on settle/reject/disconnect. */
internal data class SeekPreview(
    val instance: Long,
    val requestId: Long,
    val targetMs: Long,
    val issuedAtMs: Long
)

/** Process-local clock bus shared by all lyric surfaces (playing frame-loop and paused reactive updates). */
internal interface LyricClockBus {
    val snapshots: StateFlow<PlaybackClockSnapshot?>
    val preview: StateFlow<SeekPreview?>

    fun beginSeekPreview(targetMs: Long): SeekPreview?
    fun cancelSeekPreview(instance: Long, requestId: Long)
    fun currentDisplayPositionMs(nowMs: Long = SystemClock.elapsedRealtime()): Long?
}

/** One instance is shared by all lyric windows. A seek is never inferred from a position delta. */
internal class PlaybackClock {
    private var snapshot: PlaybackClockSnapshot? = null
    private var display = 0.0
    private var renderedAt = Long.MIN_VALUE
    private var pending: SeekPreview? = null
    private var wasStale = false

    val activePreview: SeekPreview? get() = pending

    fun request(instance: Long, id: Long, target: Long, nowMs: Long): SeekPreview {
        val clamped = target.coerceAtLeast(0L)
        val preview = SeekPreview(instance = instance, requestId = id, targetMs = clamped, issuedAtMs = nowMs)
        pending = preview
        display = clamped.toDouble()
        renderedAt = nowMs
        return preview
    }

    fun cancelRequest(instance: Long? = null, requestId: Long? = null): Boolean {
        val current = pending ?: return false
        if (instance != null && current.instance != instance) return false
        if (requestId != null && current.requestId != requestId) return false
        pending = null
        display = snapshot?.positionMs?.toDouble() ?: 0.0
        renderedAt = snapshot?.sampledAtMs ?: Long.MIN_VALUE
        wasStale = false
        return true
    }

    fun update(next: PlaybackClockSnapshot) {
        val old = snapshot
        if (old != null && (next.instance < old.instance ||
                next.instance == old.instance && next.segment < old.segment ||
                next.instance == old.instance && next.segment == old.segment && next.sampledAtMs < old.sampledAtMs)) {
            return
        }
        val waiting = pending
        if (waiting != null) {
            val instanceChanged = waiting.instance != next.instance
            val requestResolved = waiting.instance == next.instance &&
                next.seekRequestId == waiting.requestId &&
                (next.seekState == SeekState.SETTLED || next.seekState == SeekState.FAILED)
            if (instanceChanged || requestResolved) {
                pending = null
                display = next.positionMs.toDouble()
                renderedAt = next.sampledAtMs
                wasStale = false
            }
        }
        if (pending == null && (old == null || old.instance != next.instance || old.segment != next.segment || (!next.playing && !next.buffering))) {
            display = next.positionMs.toDouble()
            renderedAt = next.sampledAtMs
        }
        snapshot = next
    }

    fun position(nowMs: Long): Long? {
        val sample = snapshot ?: return pending?.targetMs
        val waiting = pending
        if (waiting != null) {
            val matching = sample.instance == waiting.instance && sample.seekRequestId == waiting.requestId
            val resolved = matching && (sample.seekState == SeekState.SETTLED || sample.seekState == SeekState.FAILED)
            if (!resolved && (nowMs - waiting.issuedAtMs < SEEK_TIMEOUT_MS || sample.buffering)) {
                renderedAt = nowMs
                return waiting.targetMs
            }
            pending = null
            display = sample.positionMs.toDouble()
            renderedAt = sample.sampledAtMs
        }
        val age = (nowMs - sample.sampledAtMs).coerceAtLeast(0L)
        val advancing = sample.playing && !sample.buffering && sample.canExtrapolate
        val extrapolationWindow = MAX_EXTRAPOLATION_MS
        val target = sample.positionMs + if (advancing) minOf(age, extrapolationWindow) * sample.speed.toDouble() else 0.0
        val dt = if (renderedAt == Long.MIN_VALUE) 0L else (nowMs - renderedAt).coerceAtLeast(0L)
        if (wasStale && advancing && age <= extrapolationWindow) {
            display = maxOf(display, target)
        } else if (!advancing) {
            display = if (!sample.playing && !sample.buffering) {
                sample.positionMs.toDouble()
            } else {
                maxOf(display, sample.positionMs.toDouble())
            }
        } else if (dt > MAX_EXTRAPOLATION_MS && age <= extrapolationWindow) {
            display = maxOf(display, target)
        } else if (age <= extrapolationWindow) {
            val step = minOf(dt, extrapolationWindow - age + dt).coerceAtLeast(0L)
            val predicted = display + step * sample.speed.toDouble()
            // Correct at <=10% of playback rate. Late samples cannot turn a normal sweep backwards.
            val correction = (target - predicted).coerceIn(-dt * sample.speed * .1, dt * sample.speed * .1)
            display = maxOf(display, predicted + correction)
        }
        wasStale = !advancing || age > extrapolationWindow
        renderedAt = nowMs
        display = display.coerceIn(0.0, sample.durationMs.coerceAtLeast(0L).toDouble())
        return display.toLong()
    }

    companion object {
        const val MAX_EXTRAPOLATION_MS = 350L
        const val SEEK_TIMEOUT_MS = 600L
    }
}
