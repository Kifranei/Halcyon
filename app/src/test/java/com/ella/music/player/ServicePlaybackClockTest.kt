package com.ella.music.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.*
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ServicePlaybackClockTest {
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

    @Test fun serviceValidatesInstanceDeduplicatesRequestAndConfirmsPausedSeek() {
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
            assertEquals(SeekState.SETTLED, PlaybackClockSource.snapshot!!.seekState)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun playingSeekSettlesEvenWhenFirstTrustedReadExceedsTargetByMoreThan100MsAndNoNewGeneration() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        var output: Any = "out-1"
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 10_000L)
        var fallbackAction: Runnable? = null
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { probe },
            outputIdentity = { output },
            clockMs = { nowMs },
            onPublish = { published += it },
            scheduleFallback = { _, action -> fallbackAction = action },
            cancelFallback = { fallbackAction = null },
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            // Seek to 2000ms while playing
            assertTrue(clock.seek(1, instance, 1, 2_000L))
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)

            // AudioSink does NOT increment generation, and first trusted read lands 180ms past target (2180ms)
            nowMs += 40L
            player.setPosition(2_180L)
            probe.record(nowMs)
            clock.publish()

            // Next advancing trusted read settles immediately without deadlocking on +/-100ms or generation bump!
            nowMs += 20L
            player.setPosition(2_200L)
            probe.record(nowMs)
            clock.publish()

            assertEquals(SeekState.SETTLED, published.last().seekState)
            assertTrue(published.last().canExtrapolate)
            assertEquals(2_200L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun playingSeekFallbackRecheckSettlesWhenBufferingClearsOrTrackChanges() {
        var nowMs = 2_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val probe = AudioClockProbe()
        var output: Any = "out-1"
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_BUFFERING, initialPosMs = 10_000L)
        var fallbackAction: Runnable? = null
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { probe },
            outputIdentity = { output },
            clockMs = { nowMs },
            onPublish = { published += it },
            scheduleFallback = { _, action -> fallbackAction = action },
            cancelFallback = { fallbackAction = null },
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            assertTrue(clock.seek(1, instance, 1, 4_000L))
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertNotNull(fallbackAction)

            // Long buffering ends and playback advances without extra callback
            nowMs += 650L
            player.setPlaybackState(Player.STATE_READY)
            player.setPosition(4_080L)
            probe.record(nowMs)
            fallbackAction!!.run()

            assertEquals(SeekState.SETTLED, published.last().seekState)
            assertTrue(published.last().canExtrapolate)

            // Resetting instance cancels any pending seek and fallback timer
            assertTrue(clock.seek(1, instance, 2, 6_000L))
            assertNotNull(fallbackAction)
            output = "out-2"
            clock.publish()
            assertNull(fallbackAction)
            assertEquals(SeekState.IDLE, published.last().seekState)
            assertNotEquals(instance, published.last().instance)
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
        } finally { clock.release(); player.release() }
    }

    @Test fun probelessBackwardSeekSettlesOnFirstForwardAdvanceWithoutWaiting600Ms() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val player = TestPlayer(playWhenReady = true, playbackState = Player.STATE_READY, initialPosMs = 92_000L, durationUs = 100_000_000L)
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { null },
            outputIdentity = { player },
            clockMs = { nowMs },
            onPublish = { published += it },
            scheduleFallback = { _, _ -> },
            cancelFallback = {},
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            published.clear()

            assertTrue(clock.seek(1, instance, 1, 2_000L))
            // Pre-seek acceptance snapshot must be PENDING (not SETTLED) and must not capture 92000ms as confirmed position.
            assertTrue(published.size >= 2)
            assertEquals(SeekState.PENDING, published.first().seekState)
            assertFalse(published.first().canExtrapolate)
            assertEquals(SeekState.PENDING, published.last().seekState)

            // Advancing from 2000 -> 2100 at +100ms (well before 600ms timeout) settles immediately.
            nowMs += 100L
            player.setPosition(2_100L)
            clock.publish()
            assertEquals(SeekState.SETTLED, published.last().seekState)
            assertTrue(published.last().canExtrapolate)
            assertEquals(2_100L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun probelessSeekToSongEndDoesNotSettleBeforeSeekToOrBeforePositionLands() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val player = TestPlayer(
            playWhenReady = true,
            playbackState = Player.STATE_READY,
            initialPosMs = 2_600L,
            durationUs = 100_000_000L,
            deferSeekPositionUpdate = true
        )
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { null },
            outputIdentity = { player },
            clockMs = { nowMs },
            onPublish = { published += it },
            scheduleFallback = { _, _ -> },
            cancelFallback = {},
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            published.clear()

            assertTrue(clock.seek(1, instance, 1, 100_000L))
            // Neither the pre-seek nor the post-seek snapshot may settle while player is still at 2600ms / STATE_READY.
            assertTrue(published.all { it.seekState == SeekState.PENDING })
            assertTrue(published.all { !it.canExtrapolate })

            // Once playback actually lands at end (or STATE_ENDED), it transitions to SETTLED.
            nowMs += 80L
            player.setPosition(100_000L)
            player.setPlaybackState(Player.STATE_ENDED)
            clock.publish()
            assertEquals(SeekState.SETTLED, published.last().seekState)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun probelessAsyncBackwardSeekIgnoresOldTrackForwardAdvanceUntilTargetLands() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val player = TestPlayer(
            playWhenReady = true,
            playbackState = Player.STATE_READY,
            initialPosMs = 92_000L,
            durationUs = 100_000_000L,
            deferSeekPositionUpdate = true
        )
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { null },
            outputIdentity = { player },
            clockMs = { nowMs },
            onPublish = { published += it },
            scheduleFallback = { _, _ -> },
            cancelFallback = {},
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            published.clear()

            assertTrue(clock.seek(1, instance, 1, 2_000L))
            assertTrue(published.all { it.seekState == SeekState.PENDING && !it.canExtrapolate })

            // Old pre-seek position continues advancing forward (92000 -> 92100) before remote seek arrives.
            nowMs += 100L
            player.setPosition(92_100L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)

            // Remote seek lands at target (2000ms); anchors confirmation while staying PENDING until forward advance.
            nowMs += 50L
            player.setPosition(2_000L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)

            // First forward tick after landing (2000 -> 2080) settles immediately.
            nowMs += 80L
            player.setPosition(2_080L)
            clock.publish()
            assertEquals(SeekState.SETTLED, published.last().seekState)
            assertTrue(published.last().canExtrapolate)
            assertEquals(2_080L, published.last().positionMs)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun probelessAsyncSeekToSongEndIgnoresOldTrackForwardAdvanceUntilEndLands() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val player = TestPlayer(
            playWhenReady = true,
            playbackState = Player.STATE_READY,
            initialPosMs = 2_000L,
            durationUs = 100_000_000L,
            deferSeekPositionUpdate = true
        )
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { null },
            outputIdentity = { player },
            clockMs = { nowMs },
            onPublish = { published += it },
            scheduleFallback = { _, _ -> },
            cancelFallback = {},
            checkLooper = false
        )
        try {
            val instance = published.last().instance
            published.clear()

            assertTrue(clock.seek(1, instance, 1, 100_000L))
            assertTrue(published.all { it.seekState == SeekState.PENDING && !it.canExtrapolate })

            // Old position advances forward (2000 -> 2100) while player is still READY.
            nowMs += 100L
            player.setPosition(2_100L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)

            // Mid-flight jump not yet at song end (e.g. 99000ms, STATE_READY) still stays PENDING.
            nowMs += 50L
            player.setPosition(99_000L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            nowMs += 50L
            player.setPosition(99_100L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)

            // Actual landing at end (100000ms) settles cleanly.
            nowMs += 50L
            player.setPosition(100_000L)
            clock.publish()
            assertEquals(SeekState.SETTLED, published.last().seekState)
        } finally {
            clock.release()
            player.release()
        }
    }

    @Test fun probelessConsecutiveAsyncSeeksIgnorePriorSeekReadsUntilLatestTargetLands() {
        var nowMs = 1_000L
        val published = mutableListOf<PlaybackClockSnapshot>()
        val display = PlaybackClock()
        var instance = 0L
        val player = TestPlayer(
            playWhenReady = true,
            playbackState = Player.STATE_READY,
            initialPosMs = 92_000L,
            durationUs = 100_000_000L,
            deferSeekPositionUpdate = true
        )
        val clock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { null },
            outputIdentity = { player },
            clockMs = { nowMs },
            onPublish = { snapshot ->
                instance = snapshot.instance
                display.update(snapshot)
                published += snapshot
            },
            scheduleFallback = { _, _ -> },
            cancelFallback = {},
            checkLooper = false
        )
        try {
            display.request(instance, 1, 60_000L, nowMs)
            assertTrue(clock.seek(1, instance, 1, 60_000L))
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertEquals(60_000L, display.position(nowMs))

            nowMs += 50L
            display.request(instance, 2, 2_000L, nowMs)
            assertTrue(clock.seek(1, instance, 2, 2_000L))
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertEquals(2_000L, display.position(nowMs))

            // 92100: stale old track advance
            nowMs += 100L
            player.setPosition(92_100L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, display.position(nowMs))

            // 60000: delayed landing from seek 1
            nowMs += 100L
            player.setPosition(60_000L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, display.position(nowMs))

            // 60100: advance from seek 1 must NOT settle seek 2
            nowMs += 100L
            player.setPosition(60_100L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, display.position(nowMs))

            // 2000: landing at latest target anchors confirmation while staying PENDING
            nowMs += 100L
            player.setPosition(2_000L)
            clock.publish()
            assertEquals(SeekState.PENDING, published.last().seekState)
            assertFalse(published.last().canExtrapolate)
            assertEquals(2_000L, display.position(nowMs))

            // 2100: first forward tick after latest landing settles and tracks display position
            nowMs += 100L
            player.setPosition(2_100L)
            clock.publish()
            assertEquals(SeekState.SETTLED, published.last().seekState)
            assertTrue(published.last().canExtrapolate)
            assertEquals(2_100L, published.last().positionMs)
            assertEquals(2_100L, display.position(nowMs))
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
        private val deferSeekPositionUpdate: Boolean = false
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

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            seeks++
            if (!deferSeekPositionUpdate) {
                state = state.buildUpon().setContentPositionMs(positionMs).build()
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
