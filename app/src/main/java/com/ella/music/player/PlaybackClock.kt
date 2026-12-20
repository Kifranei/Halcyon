package com.ella.music.player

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
    val requestId: Long = 0,
    val seekStage: SeekStage = SeekStage.NONE,
    val sinkSequence: Long = 0,
    val sinkAgeMs: Long? = null,
    val pairingRetries: Int = 0,
    val readDurationMs: Long = 0,
    val canExtrapolate: Boolean = true
)

internal enum class SeekStage { NONE, ACCEPTED, POSITIONED, ADVANCING }

/** One instance is shared by all lyric windows. A seek is never inferred from a position delta. */
internal class PlaybackClock {
    private var snapshot: PlaybackClockSnapshot? = null
    private var display = 0.0
    private var renderedAt = Long.MIN_VALUE
    private var pending: Pending? = null
    private var wasStale = false
    private data class Pending(val instance: Long, val id: Long, val target: Long, val issuedAt: Long)

    fun request(instance: Long, id: Long, target: Long, nowMs: Long) {
        pending = Pending(instance, id, target.coerceAtLeast(0), nowMs)
        display = target.coerceAtLeast(0).toDouble()
        renderedAt = nowMs
    }

    fun cancelRequest() {
        if (pending != null) {
            display = snapshot?.positionMs?.toDouble() ?: 0.0
            renderedAt = snapshot?.sampledAtMs ?: Long.MIN_VALUE
            wasStale = false
        }
        pending = null
    }

    fun update(next: PlaybackClockSnapshot) {
        val old = snapshot
        if (old != null && (next.instance < old.instance ||
                next.instance == old.instance && next.segment < old.segment ||
                next.instance == old.instance && next.segment == old.segment && next.sampledAtMs < old.sampledAtMs)) return
        val waiting = pending
        if (waiting != null && waiting.instance != next.instance) pending = null
        if (old == null || old.instance != next.instance || old.segment != next.segment) {
            if (pending == null) {
                display = next.positionMs.toDouble()
                renderedAt = next.sampledAtMs
            }
        }
        snapshot = next
    }

    fun position(nowMs: Long): Long? {
        val sample = snapshot ?: return pending?.target
        val waiting = pending
        if (waiting != null) {
            val matching = sample.instance == waiting.instance && sample.requestId == waiting.id
            val ready = matching && (sample.seekStage == SeekStage.ADVANCING ||
                sample.seekStage == SeekStage.POSITIONED && !sample.playing && !sample.buffering)
            if (!ready && (nowMs - waiting.issuedAt < SEEK_TIMEOUT_MS || sample.buffering)) {
                renderedAt = nowMs
                return waiting.target
            }
            pending = null
            display = sample.positionMs.toDouble()
            renderedAt = sample.sampledAtMs
        }
        val age = (nowMs - sample.sampledAtMs).coerceAtLeast(0)
        val advancing = sample.playing && !sample.buffering && sample.canExtrapolate
        val extrapolationWindow = MAX_EXTRAPOLATION_MS
        val target = sample.positionMs + if (advancing) minOf(age, extrapolationWindow) * sample.speed.toDouble() else 0.0
        val dt = if (renderedAt == Long.MIN_VALUE) 0L else (nowMs - renderedAt).coerceAtLeast(0)
        if (wasStale && advancing && age <= extrapolationWindow) {
            display = maxOf(display, target)
        } else if (!advancing) {
            display = maxOf(display, sample.positionMs.toDouble())
        } else if (dt > MAX_EXTRAPOLATION_MS && age <= extrapolationWindow) {
            display = maxOf(display, target)
        } else if (age <= extrapolationWindow) {
            val step = minOf(dt, extrapolationWindow - age + dt).coerceAtLeast(0)
            val predicted = display + step * sample.speed.toDouble()
            // Correct at <=10% of playback rate. Late samples cannot turn a normal sweep backwards.
            val correction = (target - predicted).coerceIn(-dt * sample.speed * .1, dt * sample.speed * .1)
            display = maxOf(display, predicted + correction)
        }
        wasStale = !advancing || age > extrapolationWindow
        renderedAt = nowMs
        display = display.coerceIn(0.0, sample.durationMs.coerceAtLeast(0).toDouble())
        return display.toLong()
    }

    companion object {
        const val MAX_EXTRAPOLATION_MS = 350L
        const val SEEK_TIMEOUT_MS = 600L
    }
}
