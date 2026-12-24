package com.ella.music.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.*
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ServicePlaybackClockTest {
    @Before
    fun resetClockBusBefore() {
        PlaybackClockSource.cancelRequest()
    }

    @After
    fun resetClockBusAfter() {
        PlaybackClockSource.cancelRequest()
    }
    @Test fun sinkProbeRejectsInvalidSamplesAndPrebufferPlayerCannotReplaceActiveSample() {
        var position = 42_000L
        val sink = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, _ ->
            if (method.name == "getCurrentPositionUs") position else null
        } as AudioSink
        val a = AudioClockProbe(); val b = AudioClockProbe()
        val wrapped = ClockAudioSink(sink, a)
        assertEquals(42_000L, wrapped.getCurrentPositionUs(false))
        val sequence = a.sample.sequence
        ClockAudioSink(sink, b).getCurrentPositionUs(false)
        assertEquals(sequence, a.sample.sequence)
        position = AudioSink.CURRENT_POSITION_NOT_SET
        wrapped.getCurrentPositionUs(false)
        assertEquals(sequence, a.sample.sequence)
    }

    @Test fun serviceValidatesInstanceDeduplicatesRequestAndPublishesPausedSeek() {
        val player = TestPlayer()
        val clock = ServicePlaybackClock(player, { null }, { player })
        try {
            val instance = PlaybackClockSource.snapshot!!.instance
            assertFalse(clock.seek(1, instance - 1, 1, 2_000))
            assertEquals(0, player.seeks)
            assertTrue(clock.seek(1, instance, 1, 2_000))
            assertEquals(1, player.seeks)
            assertTrue(clock.seek(1, instance, 1, 2_000))
            assertEquals(1, player.seeks)
            val snap = PlaybackClockSource.snapshot!!
            assertEquals(1L, snap.seekRequestId)
            assertEquals(2_000L, snap.positionMs)
            assertTrue(snap.directFollow)
            assertFalse(snap.canExtrapolate)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun lyricClockBusCancelPreviewIsScopedToInstanceAndRequestId() {
        val player = TestPlayer()
        val clock = ServicePlaybackClock(player, { null }, { player })
        try {
            val first = PlaybackClockSource.beginSeekPreview(5_000L)
            assertNotNull(first)
            assertEquals(5_000L, PlaybackClockSource.preview.value?.targetMs)

            val second = PlaybackClockSource.beginSeekPreview(8_000L)
            assertNotNull(second)
            assertEquals(8_000L, PlaybackClockSource.preview.value?.targetMs)

            // Late failure of first request must NOT cancel second preview
            PlaybackClockSource.cancelSeekPreview(first!!.instance, first.requestId)
            assertEquals(8_000L, PlaybackClockSource.preview.value?.targetMs)

            // Failure of second request clears preview immediately
            PlaybackClockSource.cancelSeekPreview(second!!.instance, second.requestId)
            assertNull(PlaybackClockSource.preview.value)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun samePositionSeekStartsImmediatelyWithoutFlushAndReanchorsWhenFlushed() {
        // Case A: AudioSink is NOT flushed — first forward player tick opens the gate immediately.
        run {
            var nowMs = 1_000L
            val published = mutableListOf<PlaybackClockSnapshot>()
            val probe = AudioClockProbe()
            probe.record(nowMs)
            val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 5_000L)
            val clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
            try {
                val instance = published.last().instance
                published.clear()
                assertTrue(clock.seek(1, instance, 1, 5_000L))
                assertEquals(1, published.size)
                assertEquals(5_000L, published.last().positionMs)
                assertFalse(published.last().canExtrapolate)

                nowMs += 30L
                player.setPosition(5_040L)
                probe.record(nowMs)
                clock.publish()
                assertTrue(published.last().canExtrapolate)
                assertEquals(5_040L, published.last().positionMs)
                assertEquals(nowMs, published.last().sampledAtMs)
            } finally {
                clock.release()
                player.release()
            }
        }

        // Case B: AudioSink IS flushed — first new-generation read re-anchors without opening gate.
        run {
            var nowMs = 1_000L
            val published = mutableListOf<PlaybackClockSnapshot>()
            val probe = AudioClockProbe()
            probe.record(nowMs)
            val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 5_000L)
            val clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
            try {
                val instance = published.last().instance
                published.clear()
                assertTrue(clock.seek(1, instance, 1, 5_000L))
                assertEquals(1, published.size)
                assertFalse(published.last().canExtrapolate)

                probe.invalidate()
                nowMs += 40L
                player.setPosition(5_020L)
                probe.record(nowMs)
                clock.publish()
                assertFalse(published.last().canExtrapolate)
                assertEquals(5_000L, published.last().positionMs)

                nowMs += 30L
                player.setPosition(5_035L)
                probe.record(nowMs)
                clock.publish()
                assertTrue(published.last().canExtrapolate)
                assertEquals(5_035L, published.last().positionMs)
                assertEquals(nowMs, published.last().sampledAtMs)
            } finally {
                clock.release()
                player.release()
            }
        }
    }

    @Test fun longBufferingOver1000MsStaysHeldOnFirstReadyFrameUntilSameGenerationAdvance() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        probe.record(nowMs)
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 10_000L)
        val clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
        try {
            val instance = published.last().instance
            assertTrue(clock.seek(1, instance, 1, 4_000L))
            // Enters buffering right after seek while waiting to start — must NOT overwrite pre-seek gateGeneration.
            player.setPlaybackState(Player.STATE_BUFFERING)
            clock.publish()
            assertFalse(published.last().canExtrapolate)

            // Flush happens during long buffering (>1000ms)
            nowMs += 20L
            probe.invalidate()
            nowMs += 1_200L
            player.setPlaybackState(Player.STATE_READY)
            player.setPosition(4_020L) // decoder alignment offset
            probe.record(nowMs)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(4_000L, published.last().positionMs)

            // Repeating the same aligned position still holds
            nowMs += 40L
            probe.record(nowMs)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(4_000L, published.last().positionMs)

            // First strictly greater position in the new generation opens extrapolation with paired sink timestamp
            nowMs += 30L
            val sinkTime = nowMs - 5L
            player.setPosition(4_035L)
            probe.record(sinkTime)
            clock.publish()
            assertTrue(published.last().canExtrapolate)
            assertEquals(4_035L, published.last().positionMs)
            assertEquals(sinkTime, published.last().sampledAtMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun seekMasksSyncListenerCallbacksAndIgnoresStaleOldGenerationSample() {
        var nowMs = 3_538L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        probe.record(nowMs)
        lateinit var player: TestPlayer
        lateinit var clock: ServicePlaybackClock
        player = TestPlayer(
            playWhenReady = true,
            playbackState = Player.STATE_READY,
            initialPosMs = 93_919L,
            durationUs = 120_000_000L,
            onHandleSeek = { target ->
                // Simulate stale old-generation probe read and synchronous discontinuity callback during seekTo()
                nowMs = 3_539L
                probe.record(nowMs)
                val item = player.currentMediaItem
                val oldInfo = Player.PositionInfo(null, 0, item, null, 0, 93_919L, 93_919L, C.INDEX_UNSET, C.INDEX_UNSET)
                val newInfo = Player.PositionInfo(null, 0, item, null, 0, target, target, C.INDEX_UNSET, C.INDEX_UNSET)
                clock.onPositionDiscontinuity(oldInfo, newInfo, Player.DISCONTINUITY_REASON_SEEK)
            }
        )
        clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
        try {
            val instance = published.last().instance
            val initialSegment = published.last().segment
            published.clear()

            nowMs = 3_540L
            assertTrue(clock.seek(1, instance, 1, 2_000L))
            // Only one post-seek snapshot is published and segment increments exactly once.
            assertEquals(1, published.size)
            assertEquals(initialSegment + 1, published.single().segment)
            assertEquals(1L, published.single().seekRequestId)
            assertEquals(2_000L, published.single().positionMs)
            assertFalse(published.single().canExtrapolate)

            // No fresh sample after the stale 3539ms read — stays held even if player reports alignment offset 2020ms.
            nowMs = 3_550L
            player.setPosition(2_020L)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, published.last().positionMs)

            // Sink flushes and reports new generation at 2020ms (alignment offset) -> re-anchors, still held.
            probe.invalidate()
            nowMs = 3_580L
            probe.record(nowMs)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, published.last().positionMs)

            // New generation advances 2020 -> 2029 -> opens extrapolation.
            nowMs = 3_665L
            player.setPosition(2_029L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)
            assertEquals(2_029L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun localShortAndFarConsecutiveSeeksHoldLatestTargetUntilSameGenerationAdvance() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val display = PlaybackClock()
        val probe = AudioClockProbe()
        probe.record(nowMs)
        var instance = 0L
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 60_000L, durationUs = 100_000_000L)
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { probe },
            outputIdentity = { "out-1" },
            clockMs = { nowMs },
            onPublish = { snap ->
                instance = snap.instance
                display.update(snap)
                published += snap
            },
            checkLooper = false
        )
        try {
            // Far seek: 60000 -> 2700
            display.request(instance, 1, 2_700L, nowMs)
            assertTrue(clock.seek(1, instance, 1, 2_700L))
            assertEquals(2_700L, display.position(nowMs))
            assertFalse(published.last().canExtrapolate)

            // Short backward seek before audio advances: 2700 -> 2000
            nowMs += 30L
            display.request(instance, 2, 2_000L, nowMs)
            assertTrue(clock.seek(1, instance, 2, 2_000L))
            assertEquals(2_000L, display.position(nowMs))
            assertNull(display.activePreview)
            assertFalse(published.last().canExtrapolate)

            // Flush + alignment offset at 2015ms -> still held at 2000ms
            probe.invalidate()
            nowMs += 40L
            player.setPosition(2_015L)
            probe.record(nowMs)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, display.position(nowMs))

            // First advance 2015 -> 2040 -> opens extrapolation
            nowMs += 30L
            player.setPosition(2_040L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)
            assertEquals(2_040L, display.position(nowMs))
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun pauseOrRebufferDuringSteadyPlaybackResetsStartGateBeforeResuming() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        probe.record(nowMs)
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 1_000L)
        val clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
        try {
            // Reach steady moving playback
            nowMs += 40L
            player.setPosition(1_040L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)

            // Pause resets gate; resuming holds until position advances past paused anchor
            player.updatePlayWhenReady(false)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            player.setPosition(1_500L)
            clock.publish()
            assertEquals(1_500L, published.last().positionMs)

            nowMs += 40L
            player.updatePlayWhenReady(true)
            probe.record(nowMs)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(1_500L, published.last().positionMs)

            nowMs += 40L
            player.setPosition(1_540L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)

            // Rebuffer during steady playback also resets gate
            player.setPlaybackState(Player.STATE_BUFFERING)
            clock.publish()
            assertFalse(published.last().canExtrapolate)

            nowMs += 40L
            player.setPlaybackState(Player.STATE_READY)
            probe.record(nowMs)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(1_540L, published.last().positionMs)

            nowMs += 40L
            player.setPosition(1_580L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)
            assertEquals(1_580L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun missingProbeForOver1000MsDegradesToPlayerPositionWithoutExtrapolationAndRecovers() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 2_000L)
        val clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
        try {
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, published.last().positionMs)

            // At +900ms still waiting on gate (not degraded yet)
            nowMs += 900L
            player.setPosition(2_900L)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, published.last().positionMs)

            // At +1100ms (>1000ms) degrades to raw player position, still canExtrapolate=false
            nowMs += 200L
            player.setPosition(3_100L)
            clock.publish()
            assertFalse(published.last().canExtrapolate)
            assertEquals(3_100L, published.last().positionMs)

            // Probe returns: re-enters normal pairing (still needs forward tick in same gen before extrapolating)
            nowMs += 40L
            player.setPosition(3_140L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().probeTrusted)
            assertTrue(published.last().canExtrapolate)
            assertEquals(3_140L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun remoteProbelessClockUsesDirectFollowAndOutputSwitchResetsInstance() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val display = PlaybackClock()
        var output: Any = "cast-1"
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 2_200L, durationUs = 100_000_000L)
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { null },
            outputIdentity = { output },
            clockMs = { nowMs },
            onPublish = { snap ->
                display.update(snap)
                published += snap
            },
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            assertTrue(published.last().directFollow)
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_200L, display.position(nowMs + 200L))

            // Remote seek fails and player reports original 2200ms — display immediately falls back without clamping.
            display.request(instance, 1, 5_000L, nowMs)
            assertTrue(clock.seek(1, instance, 1, 5_000L))
            assertEquals(5_000L, display.position(nowMs))
            nowMs += 150L
            player.setPosition(2_200L)
            clock.publish()
            assertEquals(2_200L, display.position(nowMs))

            // Output identity switch creates a new playback instance.
            output = "local-1"
            clock.publish()
            assertNotEquals(instance, published.last().instance)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun externalSeekUsesSameStartGate() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        probe.record(nowMs)
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 1_000L)
        val clock = ServicePlaybackClock(player, { probe }, { "out-1" }, clockMs = { nowMs }, onPublish = { published += it }, checkLooper = false)
        try {
            nowMs += 40L
            player.setPosition(1_040L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)
            val prevSegment = published.last().segment

            player.setPosition(8_000L)
            clock.externalSeek()
            clock.publish()
            assertEquals(prevSegment + 1, published.last().segment)
            assertEquals(0L, published.last().seekRequestId)
            assertFalse(published.last().canExtrapolate)
            assertEquals(8_000L, published.last().positionMs)

            nowMs += 40L
            player.setPosition(8_040L)
            probe.record(nowMs)
            clock.publish()
            assertTrue(published.last().canExtrapolate)
            assertEquals(8_040L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    private class TestPlayer(
        playWhenReady: Boolean = false,
        playbackState: Int = Player.STATE_READY,
        initialPosMs: Long = 1_000L,
        durationUs: Long = 30_000_000L,
        private val onHandleSeek: ((Long) -> Unit)? = null
    ) : SimpleBasePlayer(Looper.getMainLooper()) {
        var seeks = 0
        private var state = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(
                listOf(
                    MediaItemData.Builder("song")
                        .setMediaItem(MediaItem.fromUri("file:///song.mp3"))
                        .setDurationUs(durationUs)
                        .build()
                )
            )
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(initialPosMs)
            .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .build()

        override fun getState() = state

        fun setPosition(positionMs: Long) {
            state = state.buildUpon().setContentPositionMs(positionMs).build()
            invalidateState()
        }

        fun setPlaybackState(playbackState: Int) {
            state = state.buildUpon().setPlaybackState(playbackState).build()
            invalidateState()
        }

        fun updatePlayWhenReady(playWhenReady: Boolean) {
            state = state.buildUpon().setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build()
            invalidateState()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            seeks++
            onHandleSeek?.invoke(positionMs)
            state = state.buildUpon().setContentPositionMs(positionMs).build()
            return Futures.immediateVoidFuture()
        }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
