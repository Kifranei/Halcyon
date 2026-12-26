package com.ella.music.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackClockTest {
    private fun sample(
        position: Long = 1_000,
        at: Long = 0,
        segment: Long = 0,
        playing: Boolean = true,
        buffering: Boolean = false,
        request: Long = 0,
        instance: Long = 1,
        speed: Float = 1f,
        canExtrapolate: Boolean = playing && !buffering,
        directFollow: Boolean = false
    ) = PlaybackClockSnapshot(
        instance = instance,
        segment = segment,
        mediaId = "song",
        positionMs = position,
        sampledAtMs = at,
        speed = speed,
        playing = playing,
        buffering = buffering,
        canExtrapolate = canExtrapolate,
        directFollow = directFollow,
        probeTrusted = true,
        seekRequestId = request
    )

    @Test fun seekPreviewEndsOnMatchingSnapshotAndStaysHeldUntilExtrapolationOpens() {
        val clock = PlaybackClock()
        clock.update(sample(92_000))
        clock.position(0)
        clock.request(1, 1, 2_000, 10)
        assertEquals(2_000L, clock.position(16))
        // Matching request snapshot ends SeekPreview immediately; canExtrapolate=false keeps position stationary.
        clock.update(sample(2_000, 20, 1, request = 1, canExtrapolate = false))
        assertNull(clock.activePreview)
        assertEquals(2_000L, clock.position(900))
        // Once paired start gate opens, extrapolation resumes from the sampled anchor.
        clock.update(sample(2_020, 920, 1, request = 1, canExtrapolate = true))
        assertEquals(2_024L, clock.position(924))
    }

    @Test fun seekPreviewStaysActiveUntilSettledOrCancelled() {
        val clock = PlaybackClock()
        clock.update(sample(1_000, 0))
        clock.request(1, 1, 5_000, 10)
        assertEquals(5_000L, clock.position(700))
        assertNotNull(clock.activePreview)
        assertEquals(5_000L, clock.position(2_000))
        assertNotNull(clock.activePreview)
        clock.cancelRequest(instance = 1, requestId = 1)
        assertNull(clock.activePreview)
        assertEquals(1_000L, clock.position(2_016))
    }

    @Test fun lateConfirmationCannotReleaseTheNewRequest() {
        val clock = PlaybackClock()
        clock.update(sample())
        clock.request(1, 1, 2_000, 10)
        clock.request(1, 2, 5_000, 20)
        clock.update(sample(2_100, 100, 1, request = 1, canExtrapolate = false))
        assertNotNull(clock.activePreview)
        assertEquals(5_000L, clock.position(116))
        clock.update(sample(5_010, 120, 2, request = 2, canExtrapolate = true))
        assertNull(clock.activePreview)
        assertEquals(5_026L, clock.position(136))
        clock.update(sample(2_500, 500, 1, request = 1, canExtrapolate = true))
        assertTrue(clock.position(150)!! > 5_026)
    }

    @Test fun pausedSeekEndsAtPublishedPositionWithoutAdvancement() {
        val clock = PlaybackClock()
        clock.update(sample(playing = false))
        clock.request(1, 1, 5_000, 10)
        clock.update(sample(5_000, 20, 1, playing = false, request = 1))
        assertNull(clock.activePreview)
        assertEquals(5_000L, clock.position(32))
        assertEquals(5_000L, clock.position(10_000))
    }

    @Test fun directFollowDoesNotExtrapolateAndImmediatelyAppliesBackwardCorrection() {
        val clock = PlaybackClock()
        clock.update(sample(2_200, 0, segment = 0, playing = true, canExtrapolate = false, directFollow = true))
        assertEquals(2_200L, clock.position(0))
        // Does not extrapolate between updates
        assertEquals(2_200L, clock.position(200))
        // Remote seek sends a target position
        clock.request(1, 1, 5_000, 210)
        assertEquals(5_000L, clock.position(220))
        clock.update(sample(5_000, 230, segment = 1, playing = true, canExtrapolate = false, directFollow = true, request = 1))
        assertNull(clock.activePreview)
        assertEquals(5_000L, clock.position(400))
        // Remote seek fails and player reports actual earlier position within the same segment
        clock.update(sample(2_200, 500, segment = 1, playing = true, canExtrapolate = false, directFollow = true, request = 1))
        assertEquals(2_200L, clock.position(516))
        assertEquals(2_200L, clock.position(800))
    }

    @Test fun loopingAndNewPlaybackInstanceImmediatelyResetTheClock() {
        val clock = PlaybackClock()
        clock.update(sample(92_000))
        clock.position(0)
        clock.update(sample(2_000, 16, 1))
        assertEquals(2_000L, clock.position(16))
        clock.request(1, 1, 5_000, 20)
        clock.update(sample(100, 32, instance = 2))
        assertNull(clock.activePreview)
        assertEquals(100L, clock.position(32))
        clock.update(sample(80_000, 40, instance = 1))
        assertTrue(clock.position(48)!! < 200)
    }

    @Test fun pairingErrorsAndSmallRetreatsNeverReverseNormalPlaybackAtAnySpeed() {
        for (speed in listOf(.5f, 1f, 2f)) for (error in listOf(12L, 17L, 50L)) {
            val clock = PlaybackClock()
            clock.update(sample(speed = speed))
            var previous = clock.position(0)!!
            for (frame in 1..300) {
                val now = frame * 16L
                if (frame % 3 == 0) clock.update(sample(1_000 + (now * speed).toLong() - error, now, speed = speed))
                val position = clock.position(now)!!
                assertTrue("$speed / $error at $now", position >= previous)
                assertTrue(kotlin.math.abs(position - (1_000 + now * speed)) < 80)
                previous = position
            }
        }
    }

    @Test fun cancellingAnUnconfirmedSeekReturnsToTheActualServicePositionAndStaleFailureDoesNotCancelNewPreview() {
        val clock = PlaybackClock()
        clock.update(sample(1_000, playing = false))
        clock.request(1, 1, 5_000, 10)
        assertEquals(5_000L, clock.position(16))
        // Stale request failure (requestId=99) must not cancel active request 1
        clock.cancelRequest(instance = 1, requestId = 99)
        assertEquals(5_000L, clock.position(20))
        // Matching request failure immediately cancels preview and returns to 1_000ms
        clock.cancelRequest(instance = 1, requestId = 1)
        assertEquals(1_000L, clock.position(32))
    }

    @Test fun staleSampleStopsExtrapolatingAndSharedReadersDoNotAdvanceTwice() {
        val clock = PlaybackClock()
        clock.update(sample())
        var previous = clock.position(0)
        var frozenAt: Long? = null
        for (now in 16L..2_000L step 16) {
            val value = clock.position(now)!!
            assertEquals(value, clock.position(now))
            if (now >= 500L) {
                if (frozenAt == null) frozenAt = value
                assertEquals(frozenAt, value)
            }
            previous = value
        }
        assertTrue("Expected stale extrapolation to stay bounded, got $previous", previous!! < 1_500L)
    }
}
