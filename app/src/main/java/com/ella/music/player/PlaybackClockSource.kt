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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The probe carries no media position: sink microseconds are not necessarily item time. */
internal class AudioClockProbe {
    data class Sample(
        val sequence: Long,
        val elapsedMs: Long,
        val generation: Long = 0,
        val activePlayoutSpeed: Float? = null
    )
    private val sequence = AtomicLong()
    private val generation = AtomicLong()
    @Volatile var sample = Sample(0, 0); private set
    fun record(nowMs: Long, activePlayoutSpeed: Float? = null) {
        val validSpeed = activePlayoutSpeed?.takeIf { it > 0f && it.isFinite() }
        sample = Sample(sequence.incrementAndGet(), nowMs, generation.get(), validSpeed)
    }
    fun invalidate() { sample = Sample(sequence.get(), 0, generation.incrementAndGet()) }
}

@UnstableApi
internal class ClockAudioSink(
    private val delegate: AudioSink,
    private val probe: AudioClockProbe,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) : ForwardingAudioSink(delegate) {
    override fun flush() { super.flush(); probe.invalidate() }
    override fun reset() { super.reset(); probe.invalidate() }
    override fun handleDiscontinuity() { super.handleDiscontinuity(); probe.invalidate() }
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = super.getCurrentPositionUs(sourceEnded).also {
        if (it != AudioSink.CURRENT_POSITION_NOT_SET && it != C.TIME_UNSET) {
            val activeSpeed = (delegate as? OboeAudioSink)
                ?.activePlayoutSpeed()
                ?.takeIf { speed -> speed > 0f && speed.isFinite() }
            probe.record(clockMs(), activeSpeed)
        }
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
    private val checkLooper: Boolean = true
) : Player.Listener {
    private val player: Player get() = currentPlayer()
    private var observedPlayer: Player = player
    private val sessionEvents = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (inAppSeek) return
            publish()
        }
    }

    fun currentMediaItem() = player.currentMediaItem

    private var instance = identities.incrementAndGet()
    private var segment = 0L
    private var mediaId: String? = player.currentMediaItem?.mediaId
    private var output = outputIdentity()
    private var minimumSequence = 0L
    private var minimumGeneration = 0L
    private var requestId = 0L
    private var inAppSeek = false

    // Paired start gate (local probe path only): wait for player position to advance within the same sink generation.
    private var gateGeneration = -1L
    private var gateAnchor = 0L
    private var gateHeld = 0L
    private var gateMoving = false

    private var lastPosition: Long? = null
    private var trustedPosition: Long? = null
    private var trustedAt = 0L
    private var anchorAt = clockMs()
    private var lastState: Triple<Boolean, Boolean, Float>? = null
    private var probeMissingSinceMs: Long? = null
    private val handledRequests = mutableMapOf<Int, Long>()

    init {
        resetGate(probe()?.sample?.generation ?: -1L, player.currentPosition.coerceAtLeast(0L))
        observedPlayer.addListener(this)
        if (sessionPlayer !== observedPlayer) sessionPlayer.addListener(sessionEvents)
        if (onPublish == null) {
            PlaybackClockSource.attach(this)
        } else {
            publish()
        }
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        if (inAppSeek) return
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
        if (inAppSeek) return
        if (newPosition.mediaItem?.mediaId != player.currentMediaItem?.mediaId) return
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        else if (reason != Player.DISCONTINUITY_REASON_INTERNAL &&
            reason != Player.DISCONTINUITY_REASON_REMOVE
        ) {
            resetSegment()
        }
        publish()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (inAppSeek) return
        publish()
    }

    private fun resetGate(generation: Long, position: Long) {
        gateGeneration = generation
        gateAnchor = position
        gateHeld = position
        gateMoving = false
    }

    private fun resetInstance() {
        mediaId = player.currentMediaItem?.mediaId
        instance = identities.incrementAndGet()
        requestId = 0L
        resetSegment()
    }

    private fun resetSegment(gateGen: Long = probe()?.sample?.generation ?: -1L) {
        segment++
        val sample = probe()?.sample
        minimumSequence = sample?.sequence ?: 0L
        minimumGeneration = sample?.generation ?: 0L
        lastPosition = null
        trustedPosition = null
        probeMissingSinceMs = null
        anchorAt = clockMs()
        lastState = null
        resetGate(gateGen, player.currentPosition.coerceAtLeast(0L))
    }

    fun externalSeek() {
        requestId = 0L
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
        val preSeekGeneration = probe()?.sample?.generation ?: -1L
        inAppSeek = true
        try {
            player.seekTo(clampedTarget)
        } finally {
            inAppSeek = false
        }
        resetSegment(gateGen = preSeekGeneration)
        publish()
        return true
    }

    fun publish() {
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
        val directFollow = currentProbe == null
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
        val effectiveSpeed = freshSample?.activePlayoutSpeed
            ?.takeIf { it > 0f && it.isFinite() }
            ?: player.playbackParameters.speed
        val state = Triple(player.isPlaying, player.playbackState == Player.STATE_BUFFERING, effectiveSpeed)
        val playing = state.first
        val buffering = state.second
        val trusted = directFollow || (sinkAge != null && sinkAge <= PlaybackClock.MAX_EXTRAPOLATION_MS)

        val noValidProbe = !directFollow && playing && !buffering && !trusted
        val probeDegraded = if (noValidProbe) {
            val since = probeMissingSinceMs ?: now.also { probeMissingSinceMs = it }
            (now - since) > PROBE_MISSING_DEGRADE_MS
        } else {
            probeMissingSinceMs = null
            false
        }

        var gateJustOpened = false
        if (!directFollow) {
            if (!playing || buffering) {
                if (gateMoving) {
                    resetGate(after?.generation ?: -1L, position)
                } else {
                    gateHeld = position
                    if (!playing && !buffering) {
                        gateAnchor = position
                    }
                }
            } else if (freshSample != null && trusted && !gateMoving) {
                if (freshSample.generation != gateGeneration) {
                    gateGeneration = freshSample.generation
                    gateAnchor = position
                } else if (position > gateAnchor) {
                    gateMoving = true
                    gateJustOpened = true
                }
            }
        }

        val stateChanged = lastState != state
        val positionChanged = lastPosition != position
        if (positionChanged || stateChanged || gateJustOpened) {
            lastPosition = position
            val sinkTime = freshSample?.elapsedMs
            anchorAt = maxOf(
                anchorAt,
                if (!stateChanged && playing && trusted && sinkTime != null) sinkTime else now
            )
            lastState = state
        }

        if (trusted || !player.playWhenReady) {
            trustedPosition = position
            trustedAt = anchorAt
        }
        val publishedPosition = when {
            directFollow || probeDegraded || !playing -> position
            !gateMoving -> gateHeld
            !trusted -> trustedPosition ?: position
            else -> position
        }
        val publishedAt = when {
            directFollow -> now
            !trusted && playing && !probeDegraded && trustedPosition != null -> trustedAt
            else -> anchorAt
        }
        val canExtrapolate = !directFollow && !probeDegraded && playing && !buffering && trusted && gateMoving
        val snapshot = PlaybackClockSnapshot(
            instance = instance,
            segment = segment,
            mediaId = mediaId,
            positionMs = publishedPosition,
            sampledAtMs = publishedAt,
            speed = state.third,
            playing = playing,
            buffering = buffering,
            durationMs = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE,
            probeTrusted = trusted,
            canExtrapolate = canExtrapolate,
            directFollow = directFollow,
            seekRequestId = requestId,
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
        observedPlayer.removeListener(this)
        sessionPlayer.removeListener(sessionEvents)
        if (onPublish == null) {
            PlaybackClockSource.detach(this)
        }
    }

    companion object {
        private val identities = AtomicLong()
        const val PROBE_MISSING_DEGRADE_MS = 1_000L
    }
}
