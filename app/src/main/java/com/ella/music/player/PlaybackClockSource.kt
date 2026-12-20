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

/** Demand comes from lyric windows. A draw reads only published state and schedules a service read.
 * Reads from several windows in a frame coalesce; hidden windows cause no polling wakeups.
 */
internal object PlaybackClockSource {
    private val handler = Handler(Looper.getMainLooper())
    private val clock = PlaybackClock()
    private var owner: ServicePlaybackClock? = null
    private var queued = false
    private var lastRead = Long.MIN_VALUE
    private var nextRequest = 0L
    private val mutableSnapshots = kotlinx.coroutines.flow.MutableStateFlow<PlaybackClockSnapshot?>(null)
    val snapshots = mutableSnapshots.asStateFlow()
    val snapshot: PlaybackClockSnapshot? get() = mutableSnapshots.value

    fun attach(source: ServicePlaybackClock) { owner = source; source.publish() }
    fun detach(source: ServicePlaybackClock) {
        if (owner !== source) return
        owner = null
        mutableSnapshots.value = null
        clock.cancelRequest()
    }
    fun publish(source: ServicePlaybackClock, value: PlaybackClockSnapshot) {
        if (owner !== source) return
        mutableSnapshots.value = value
        LyricRenderMetrics.published()
        clock.update(value)
    }
    fun position(): Long? {
        val now = SystemClock.elapsedRealtime()
        if (!queued && (lastRead == Long.MIN_VALUE || now - lastRead >= 50)) {
            queued = true
            handler.post {
                queued = false
                lastRead = SystemClock.elapsedRealtime()
                owner?.publish()
            }
        }
        return if (snapshot != null) clock.position(now) else null
    }
    fun request(targetMs: Long): Pair<Long, Long>? {
        val current = snapshot ?: return null
        val id = ++nextRequest
        clock.request(current.instance, id, targetMs, SystemClock.elapsedRealtime())
        return current.instance to id
    }
    fun cancelRequest() = clock.cancelRequest()
}

/** Accessed only on the player's application looper. Listener events publish even without a UI. */
@UnstableApi
internal class ServicePlaybackClock(
    private val sessionPlayer: Player,
    private val probe: () -> AudioClockProbe?,
    private val outputIdentity: () -> Any,
    private val currentPlayer: () -> Player = { sessionPlayer }
) : Player.Listener {
    private val player: Player get() = currentPlayer()
    private var observedPlayer: Player = player
    private val sessionEvents = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { publish() }
    }
    fun currentMediaItem() = player.currentMediaItem
    private var instance = identities.incrementAndGet()
    private var segment = 0L
    private var mediaId: String? = player.currentMediaItem?.mediaId
    private var output = outputIdentity()
    private var minimumSequence = 0L
    private var minimumGeneration = 0L
    private var needsFreshOutput = false
    private var allowStationary = false
    private var requestId = 0L
    private var stage = SeekStage.NONE
    private var target = 0L
    private var positionedAt = 0L
    private var positionedSequence = 0L
    private var lastPosition: Long? = null
    private var trustedPosition: Long? = null
    private var trustedAt = 0L
    private var anchorAt = SystemClock.elapsedRealtime()
    private var lastState: Triple<Boolean, Boolean, Float>? = null
    private val handledRequests = mutableMapOf<Int, Long>()

    init {
        observedPlayer.addListener(this)
        if (sessionPlayer !== observedPlayer) sessionPlayer.addListener(sessionEvents)
        PlaybackClockSource.attach(this)
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        if (mediaItem?.mediaId != player.currentMediaItem?.mediaId) return
        // Repeating a queue occurrence creates a new continuous segment, not a stale callback.
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) resetSegment()
        publish()
    }
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (newPosition.mediaItem?.mediaId != player.currentMediaItem?.mediaId) return
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        else if (reason != Player.DISCONTINUITY_REASON_INTERNAL && reason != Player.DISCONTINUITY_REASON_REMOVE &&
            stage != SeekStage.ACCEPTED) resetSegment()
        publish()
    }
    override fun onEvents(player: Player, events: Player.Events) { publish() }

    private fun resetInstance() {
        mediaId = player.currentMediaItem?.mediaId
        instance = identities.incrementAndGet()
        requestId = 0
        stage = SeekStage.NONE
        resetSegment()
    }
    private fun resetSegment() {
        segment++
        minimumSequence = probe()?.sample?.sequence ?: 0
        minimumGeneration = probe()?.sample?.generation ?: 0
        lastPosition = null
        trustedPosition = null
    }

    fun externalSeek() {
        requestId = 0
        stage = SeekStage.NONE
        needsFreshOutput = false
        PlaybackClockSource.cancelRequest()
        resetSegment()
    }

    fun seek(caller: Int, expectedInstance: Long, id: Long, positionMs: Long): Boolean {
        if (expectedInstance != instance || id <= 0) return false
        val previous = handledRequests[caller] ?: 0
        if (id <= previous) return id == previous
        handledRequests[caller] = id
        requestId = id
        target = positionMs.coerceIn(0, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        allowStationary = abs(player.currentPosition - target) <= 1
        needsFreshOutput = !allowStationary && probe() != null
        stage = SeekStage.ACCEPTED
        resetSegment()
        publish()
        player.seekTo(target)
        publish()
        return true
    }

    fun publish() {
        check(Looper.myLooper() == player.applicationLooper)
        if (observedPlayer !== player) {
            observedPlayer.removeListener(this)
            observedPlayer = player
            observedPlayer.addListener(this)
        }
        if (mediaId != player.currentMediaItem?.mediaId) resetInstance()
        val currentOutput = outputIdentity()
        if (output !== currentOutput) { output = currentOutput; resetInstance() }
        val currentProbe = probe()
        var retries = 0
        var before = currentProbe?.sample
        val readStart = SystemClock.elapsedRealtime()
        var position = player.currentPosition.coerceAtLeast(0)
        var after = currentProbe?.sample
        while (before?.sequence != after?.sequence && retries < 2) {
            before = after
            position = player.currentPosition.coerceAtLeast(0)
            after = currentProbe?.sample
            retries++
        }
        val now = SystemClock.elapsedRealtime()
        val paired = before?.sequence == after?.sequence
        val sinkAge = after?.takeIf { paired && it.sequence > minimumSequence && (!needsFreshOutput || it.generation > minimumGeneration) }?.let { now - it.elapsedMs }
        val state = Triple(player.isPlaying, player.playbackState == Player.STATE_BUFFERING, player.playbackParameters.speed)
        if (lastPosition != position || lastState != state) {
            lastPosition = position
            val sinkTime = after?.takeIf { paired && it.sequence > minimumSequence && (!needsFreshOutput || it.generation > minimumGeneration) }?.elapsedMs
            anchorAt = maxOf(anchorAt, if (lastState == state && state.first) sinkTime ?: now else now)
            lastState = state
        }
        val trusted = currentProbe == null || sinkAge != null && sinkAge <= PlaybackClock.MAX_EXTRAPOLATION_MS
        if (stage == SeekStage.ACCEPTED && abs(position - target) <= 100 && (trusted || !player.playWhenReady)) {
            stage = SeekStage.POSITIONED
            positionedAt = position
            positionedSequence = after?.sequence ?: 0
        }
        if (stage == SeekStage.POSITIONED && (trusted && allowStationary || trusted && position > positionedAt &&
                (currentProbe == null || (after?.sequence ?: 0) > positionedSequence) ||
                player.playbackState == Player.STATE_ENDED || target >= player.duration && player.duration > 0)) {
            stage = SeekStage.ADVANCING
            needsFreshOutput = false
        }
        if (trusted || !player.playWhenReady) { trustedPosition = position; trustedAt = anchorAt }
        val publishedPosition = if (!trusted && player.isPlaying) trustedPosition ?: position else position
        val publishedAt = if (!trusted && player.isPlaying && trustedPosition != null) trustedAt else anchorAt
        PlaybackClockSource.publish(this, PlaybackClockSnapshot(
            instance, segment, mediaId, publishedPosition, publishedAt, state.third, state.first, state.second,
            player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE, requestId, stage,
            after?.sequence ?: 0, sinkAge, retries, now - readStart,
            canExtrapolate = trusted && stage != SeekStage.ACCEPTED && stage != SeekStage.POSITIONED
        ))
    }
    fun release() {
        observedPlayer.removeListener(this)
        sessionPlayer.removeListener(sessionEvents)
        PlaybackClockSource.detach(this)
    }
    companion object { private val identities = AtomicLong() }
}
