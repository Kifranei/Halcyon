package com.ella.music.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The probe carries no media position: sink microseconds are not necessarily item time. */
internal class AudioClockProbe {
    data class Sample(val sequence: Long, val elapsedMs: Long, val generation: Long = 0)
    private val sequence = AtomicLong()
    private val generation = AtomicLong()
    @Volatile var sample = Sample(0, 0); private set
    fun record(nowMs: Long) { sample = Sample(sequence.incrementAndGet(), nowMs, generation.get()) }
    fun invalidate() { sample = Sample(sequence.get(), 0, generation.incrementAndGet()) }
}

@UnstableApi
internal class ClockAudioSink(sink: AudioSink, private val probe: AudioClockProbe) : ForwardingAudioSink(sink) {
    override fun flush() { super.flush(); probe.invalidate() }
    override fun reset() { super.reset(); probe.invalidate() }
    override fun handleDiscontinuity() { super.handleDiscontinuity(); probe.invalidate() }
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = super.getCurrentPositionUs(sourceEnded).also {
        if (it != AudioSink.CURRENT_POSITION_NOT_SET && it != C.TIME_UNSET) probe.record(SystemClock.elapsedRealtime())
    }
}

/**
 * Demand comes from lyric windows. A draw reads only published state and schedules a service read.
 * Reads from several windows in a frame coalesce; hidden windows cause no polling wakeups.
 */
internal object PlaybackClockSource : LyricClockBus {
    private val handler: Handler? by lazy {
        runCatching { Looper.getMainLooper()?.let { Handler(it) } }.getOrNull()
    }
    private val clock = PlaybackClock()
    private var owner: ServicePlaybackClock? = null
    private var queued = false
    private var lastRead = Long.MIN_VALUE
    private var nextRequest = 0L
    private val mutableSnapshots = MutableStateFlow<PlaybackClockSnapshot?>(null)
    private val mutablePreview = MutableStateFlow<SeekPreview?>(null)

    override val snapshots: StateFlow<PlaybackClockSnapshot?> = mutableSnapshots.asStateFlow()
    override val preview: StateFlow<SeekPreview?> = mutablePreview.asStateFlow()
    val snapshot: PlaybackClockSnapshot? get() = mutableSnapshots.value

    fun attach(source: ServicePlaybackClock) {
        owner = source
        source.publish()
    }

    fun detach(source: ServicePlaybackClock) {
        if (owner !== source) return
        owner = null
        mutableSnapshots.value = null
        mutablePreview.value = null
        clock.cancelRequest()
    }

    fun publish(source: ServicePlaybackClock, value: PlaybackClockSnapshot) {
        if (owner !== source) return
        clock.update(value)
        mutablePreview.value = clock.activePreview
        mutableSnapshots.value = value
        LyricRenderMetrics.published()
    }

    override fun currentDisplayPositionMs(nowMs: Long): Long? {
        val mainHandler = handler
        if (mainHandler != null && !queued && (lastRead == Long.MIN_VALUE || nowMs - lastRead >= 50)) {
            queued = true
            mainHandler.post {
                queued = false
                lastRead = SystemClock.elapsedRealtime()
                owner?.publish()
            }
        }
        val result = if (snapshot != null || preview.value != null) clock.position(nowMs) else null
        if (mutablePreview.value != clock.activePreview) {
            mutablePreview.value = clock.activePreview
        }
        return result
    }

    fun position(): Long? = currentDisplayPositionMs(SystemClock.elapsedRealtime())

    override fun beginSeekPreview(targetMs: Long): SeekPreview? {
        val current = snapshot ?: return null
        val id = ++nextRequest
        val created = clock.request(current.instance, id, targetMs, SystemClock.elapsedRealtime())
        mutablePreview.value = created
        return created
    }

    override fun cancelSeekPreview(instance: Long, requestId: Long) {
        if (clock.cancelRequest(instance = instance, requestId = requestId)) {
            mutablePreview.value = clock.activePreview
        }
    }

    fun request(targetMs: Long): Pair<Long, Long>? =
        beginSeekPreview(targetMs)?.let { it.instance to it.requestId }

    fun cancelRequest() {
        if (clock.cancelRequest()) {
            mutablePreview.value = null
        }
    }
}

/** Accessed only on the player's application looper. Listener events publish even without a UI. */
@UnstableApi
internal class ServicePlaybackClock(
    private val sessionPlayer: Player,
    private val probe: () -> AudioClockProbe?,
    private val outputIdentity: () -> Any,
    private val currentPlayer: () -> Player = { sessionPlayer },
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val onPublish: ((PlaybackClockSnapshot) -> Unit)? = null,
    private val scheduleFallback: ((Long, Runnable) -> Unit)? = null,
    private val cancelFallback: ((Runnable) -> Unit)? = null,
    private val checkLooper: Boolean = true
) : Player.Listener {
    private val player: Player get() = currentPlayer()
    private var observedPlayer: Player = player
    private val fallbackHandler: Handler? by lazy {
        if (scheduleFallback != null) null
        else runCatching { player.applicationLooper?.let { Handler(it) } }.getOrNull()
    }
    private val seekFallbackRunnable = Runnable { onSeekFallbackTimeout() }
    private val sessionEvents = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { publish() }
    }

    fun currentMediaItem() = player.currentMediaItem

    private enum class SeekPhase {
        NONE,
        AWAITING_LANDING,
        AWAITING_ADVANCE
    }

    private var instance = identities.incrementAndGet()
    private var segment = 0L
    private var mediaId: String? = player.currentMediaItem?.mediaId
    private var output = outputIdentity()
    private var minimumSequence = 0L
    private var minimumGeneration = 0L
    private var allowStationary = false
    private var requestId = 0L
    private var seekState = SeekState.IDLE
    private var seekPhase = SeekPhase.NONE
    private var seekTarget: Long? = null
    private var seekIssuedAtMs = 0L
    private var seekDiscontinuitySeen = false
    private var seekLandedPosition: Long? = null
    private var seekLandedSequence = 0L
    private var lastPosition: Long? = null
    private var trustedPosition: Long? = null
    private var trustedAt = 0L
    private var anchorAt = clockMs()
    private var lastState: Triple<Boolean, Boolean, Float>? = null
    private val handledRequests = mutableMapOf<Int, Long>()

    init {
        observedPlayer.addListener(this)
        if (sessionPlayer !== observedPlayer) sessionPlayer.addListener(sessionEvents)
        if (onPublish == null) {
            PlaybackClockSource.attach(this)
        } else {
            publish()
        }
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        if (mediaItem?.mediaId != player.currentMediaItem?.mediaId) return
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) resetSegment()
        publish()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) {
        if (newPosition.mediaItem?.mediaId != player.currentMediaItem?.mediaId) return
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        else if (reason == Player.DISCONTINUITY_REASON_SEEK && seekState == SeekState.PENDING) {
            val target = seekTarget
            val elapsed = (clockMs() - seekIssuedAtMs).coerceAtLeast(0L)
            if (target == null || isWithinSeekTargetWindow(
                    positionMs = newPosition.positionMs.coerceAtLeast(0L),
                    targetMs = target,
                    elapsedSinceSeekMs = elapsed,
                    speed = player.playbackParameters.speed
                )
            ) {
                seekDiscontinuitySeen = true
            }
        } else if (reason != Player.DISCONTINUITY_REASON_INTERNAL &&
            reason != Player.DISCONTINUITY_REASON_REMOVE &&
            seekState != SeekState.PENDING
        ) {
            resetSegment()
        }
        publish()
    }

    override fun onEvents(player: Player, events: Player.Events) { publish() }

    private fun cancelSeekFallbackTimer() {
        cancelFallback?.invoke(seekFallbackRunnable)
            ?: fallbackHandler?.removeCallbacks(seekFallbackRunnable)
    }

    private fun scheduleSeekFallbackTimer() {
        cancelSeekFallbackTimer()
        scheduleFallback?.invoke(PlaybackClock.SEEK_TIMEOUT_MS, seekFallbackRunnable)
            ?: fallbackHandler?.postDelayed(seekFallbackRunnable, PlaybackClock.SEEK_TIMEOUT_MS)
    }

    private fun onSeekFallbackTimeout() {
        if (seekState != SeekState.PENDING) return
        publish()
    }

    private fun clearSeekState() {
        cancelSeekFallbackTimer()
        requestId = 0L
        seekTarget = null
        seekState = SeekState.IDLE
        seekPhase = SeekPhase.NONE
        seekDiscontinuitySeen = false
        seekLandedPosition = null
        seekLandedSequence = 0L
        allowStationary = false
    }

    private fun settleSeek() {
        seekState = SeekState.SETTLED
        seekPhase = SeekPhase.NONE
        seekDiscontinuitySeen = false
        cancelSeekFallbackTimer()
    }

    private fun resetInstance() {
        mediaId = player.currentMediaItem?.mediaId
        instance = identities.incrementAndGet()
        clearSeekState()
        resetSegment()
    }

    private fun resetSegment() {
        segment++
        minimumSequence = probe()?.sample?.sequence ?: 0L
        minimumGeneration = probe()?.sample?.generation ?: 0L
        lastPosition = null
        trustedPosition = null
    }

    fun externalSeek() {
        clearSeekState()
        if (onPublish == null) PlaybackClockSource.cancelRequest()
        resetSegment()
    }

    fun seek(caller: Int, expectedInstance: Long, id: Long, positionMs: Long): Boolean {
        if (expectedInstance != instance || id <= 0L) return false
        val previous = handledRequests[caller] ?: 0L
        if (id <= previous) return id == previous
        handledRequests[caller] = id
        requestId = id
        val clampedTarget = positionMs.coerceIn(0L, player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE)
        val originPos = player.currentPosition.coerceAtLeast(0L)
        seekTarget = clampedTarget
        allowStationary = abs(originPos - clampedTarget) <= 1L
        seekState = SeekState.PENDING
        seekPhase = SeekPhase.AWAITING_LANDING
        seekDiscontinuitySeen = false
        seekIssuedAtMs = clockMs()
        seekLandedPosition = null
        seekLandedSequence = 0L
        resetSegment()
        scheduleSeekFallbackTimer()
        // Publish PENDING acceptance state BEFORE player.seekTo without feeding the stale pre-seek
        // position into seekLandedPosition or atEnd settlement checks.
        publish(evaluatePendingSeek = false)
        player.seekTo(clampedTarget)
        publish(evaluatePendingSeek = true)
        return true
    }

    fun publish(evaluatePendingSeek: Boolean = true) {
        if (checkLooper) {
            check(Looper.myLooper() == player.applicationLooper)
        }
        if (observedPlayer !== player) {
            observedPlayer.removeListener(this)
            observedPlayer = player
            observedPlayer.addListener(this)
        }
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        val currentOutput = outputIdentity()
        if (output !== currentOutput) {
            output = currentOutput
            resetInstance()
        }

        val currentProbe = probe()
        var retries = 0
        var before = currentProbe?.sample
        val readStart = clockMs()
        var position = player.currentPosition.coerceAtLeast(0L)
        var after = currentProbe?.sample
        while (before?.sequence != after?.sequence && retries < 2) {
            before = after
            position = player.currentPosition.coerceAtLeast(0L)
            after = currentProbe?.sample
            retries++
        }
        val now = clockMs()
        val paired = before?.sequence == after?.sequence
        val freshSample = after?.takeIf {
            paired && (it.sequence > minimumSequence || it.generation > minimumGeneration)
        }
        val sinkAge = freshSample?.let { (now - it.elapsedMs).coerceAtLeast(0L) }
        val state = Triple(player.isPlaying, player.playbackState == Player.STATE_BUFFERING, player.playbackParameters.speed)
        if (lastPosition != position || lastState != state) {
            lastPosition = position
            val sinkTime = freshSample?.elapsedMs
            anchorAt = maxOf(anchorAt, if (lastState == state && state.first) sinkTime ?: now else now)
            lastState = state
        }

        val trusted = currentProbe == null || (sinkAge != null && sinkAge <= PlaybackClock.MAX_EXTRAPOLATION_MS)

        if (evaluatePendingSeek && seekState == SeekState.PENDING) {
            val targetMs = seekTarget ?: position
            val buffering = state.second
            val speed = state.third.coerceAtLeast(0f)
            val elapsedSinceSeek = (now - seekIssuedAtMs).coerceAtLeast(0L)
            val timedOut = elapsedSinceSeek >= PlaybackClock.SEEK_TIMEOUT_MS
            val isSeekToEnd = player.duration > 0L && targetMs >= player.duration
            val atEnd = player.playbackState == Player.STATE_ENDED ||
                (isSeekToEnd && abs(position - targetMs) <= 250L)
            val inTargetWindow = isWithinSeekTargetWindow(position, targetMs, elapsedSinceSeek, speed)
            val probeFlushed = freshSample != null && freshSample.generation > minimumGeneration
            if (atEnd) {
                settleSeek()
            } else if (!player.playWhenReady) {
                if (!buffering && (abs(position - targetMs) <= 250L || probeFlushed || seekDiscontinuitySeen || timedOut)) {
                    settleSeek()
                }
            } else if (!buffering) {
                if (trusted) {
                    val seq = after?.sequence ?: 0L
                    when (seekPhase) {
                        SeekPhase.AWAITING_LANDING -> {
                            val landed = if (currentProbe != null) {
                                probeFlushed || seekDiscontinuitySeen
                            } else {
                                inTargetWindow
                            }
                            if (landed) {
                                seekPhase = SeekPhase.AWAITING_ADVANCE
                                seekLandedPosition = position
                                seekLandedSequence = seq
                                if ((!isSeekToEnd && allowStationary) || timedOut) {
                                    settleSeek()
                                }
                            } else if (timedOut) {
                                settleSeek()
                            }
                        }
                        SeekPhase.AWAITING_ADVANCE -> {
                            val landedPos = seekLandedPosition
                            val acceptForTarget = currentProbe != null || inTargetWindow
                            if (landedPos == null) {
                                if (acceptForTarget) {
                                    seekLandedPosition = position
                                    seekLandedSequence = seq
                                }
                                if (timedOut) settleSeek()
                            } else if (acceptForTarget && position < landedPos && abs(position - targetMs) < abs(landedPos - targetMs)) {
                                seekLandedPosition = position
                                seekLandedSequence = seq
                                if (timedOut) settleSeek()
                            } else if (!isSeekToEnd && acceptForTarget && position > landedPos && (currentProbe == null || seq > seekLandedSequence)) {
                                settleSeek()
                            } else if (timedOut) {
                                settleSeek()
                            }
                        }
                        SeekPhase.NONE -> if (timedOut) settleSeek()
                    }
                } else if (timedOut) {
                    settleSeek()
                }
            }
        }

        if (trusted || !player.playWhenReady) {
            trustedPosition = position
            trustedAt = anchorAt
        }
        val publishedPosition = if (!trusted && player.isPlaying) trustedPosition ?: position else position
        val publishedAt = if (!trusted && player.isPlaying && trustedPosition != null) trustedAt else anchorAt
        val snapshot = PlaybackClockSnapshot(
            instance = instance,
            segment = segment,
            mediaId = mediaId,
            positionMs = publishedPosition,
            sampledAtMs = publishedAt,
            speed = state.third,
            playing = state.first,
            buffering = state.second,
            durationMs = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE,
            probeTrusted = trusted,
            canExtrapolate = trusted && seekState != SeekState.PENDING,
            seekRequestId = requestId,
            seekTargetMs = seekTarget,
            seekState = seekState,
            sinkSequence = after?.sequence ?: 0L,
            sinkAgeMs = sinkAge,
            pairingRetries = retries,
            readDurationMs = (now - readStart).coerceAtLeast(0L)
        )
        if (onPublish != null) {
            onPublish.invoke(snapshot)
        } else {
            PlaybackClockSource.publish(this, snapshot)
        }
    }

    fun release() {
        cancelSeekFallbackTimer()
        observedPlayer.removeListener(this)
        sessionPlayer.removeListener(sessionEvents)
        if (onPublish == null) {
            PlaybackClockSource.detach(this)
        }
    }

    companion object {
        private val identities = AtomicLong()
        private const val SEEK_TARGET_WINDOW_BEFORE_MS = 1_000L
        private const val SEEK_TARGET_WINDOW_AFTER_MS = 1_000L
        private const val SEEK_TARGET_WINDOW_DRIFT_MS = 500L

        private fun isWithinSeekTargetWindow(
            positionMs: Long,
            targetMs: Long,
            elapsedSinceSeekMs: Long,
            speed: Float
        ): Boolean {
            val lower = (targetMs - SEEK_TARGET_WINDOW_BEFORE_MS).coerceAtLeast(0L)
            val upperDelta = maxOf(
                SEEK_TARGET_WINDOW_AFTER_MS,
                (elapsedSinceSeekMs.coerceAtLeast(0L) * speed.coerceAtLeast(0f)).toLong() + SEEK_TARGET_WINDOW_DRIFT_MS
            )
            val upper = if (targetMs > Long.MAX_VALUE - upperDelta) Long.MAX_VALUE else targetMs + upperDelta
            return positionMs in lower..upper
        }
    }
}
