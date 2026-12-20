package com.ella.music.ui.player

import com.ella.music.player.PlaybackClock
import com.ella.music.player.PlaybackClockSnapshot
import org.junit.Assert.*
import org.junit.Test

/** Visible behavior from the former frame interpolator, exercised through the service clock. */
class KaraokePositionInterpolatorTest {
    private fun sample(position: Long, at: Long = 0, segment: Long = 0, playing: Boolean = true, buffering: Boolean = false) =
        PlaybackClockSnapshot(1,segment,"song",position,at,1f,playing,buffering)

    @Test fun backwardSeekLandsInOneFrameEvenWhenSampleAlreadyMatchesController() {
        val clock=PlaybackClock();clock.update(sample(92_000));clock.position(0)
        clock.request(1,1,2_000,16)
        assertEquals(2_000L,clock.position(16))
    }
    @Test fun playingKeepsFrameClockInsteadOfSnappingToASlightlyLateSample() {
        val clock=PlaybackClock();clock.update(sample(10_000));clock.position(0)
        clock.update(sample(9_950,16))
        assertTrue(clock.position(16)!!>=10_000)
    }
    @Test fun pausedFollowsTheSampledPosition() {
        val clock=PlaybackClock();clock.update(sample(4_200,playing=false))
        assertEquals(4_200L,clock.position(16))
    }
    @Test fun largeSeekSnapsToTheSample() {
        val clock=PlaybackClock();clock.update(sample(1_000));clock.position(0)
        clock.update(sample(80_000,16,1));assertEquals(80_000L,clock.position(16))
    }
    @Test fun aStaleSampleDoesNotRewindTheKaraokeFill() {
        val clock=PlaybackClock();clock.update(sample(1_000));var last=clock.position(0)!!
        for(ms in 16L..1000L step 16) {val now=clock.position(ms)!!;assertTrue(now>=last);last=now}
        assertTrue(last<=1_350)
    }
    @Test fun aStalledPlayerCannotRevealTheNextSustainedWord() {
        val clock=PlaybackClock();clock.update(sample(1_000,playing=false,buffering=true))
        val word=AppleMusicRenderWord(com.ella.music.data.model.LyricWord("again",1_200,3_000),3_000)
        for(ms in 16L..3000L step 16) assertEquals(0f,word.karaokeProgress(clock.position(ms)!!,true),0f)
    }
    @Test fun interpolationRecoversWhenSamplesResumeAndStillHandlesBackwardSeeks() {
        val clock=PlaybackClock();clock.update(sample(1_000));clock.position(0);clock.position(600)
        clock.update(sample(1_600,600));assertTrue(clock.position(616)!!>=1_600)
        clock.update(sample(500,632,1));assertEquals(500L,clock.position(632))
    }
    @Test fun liveClockKeepsTheSweepMovingBetweenThrottledUiUpdates() {
        for(hz in listOf(60,90,120)) {
            val clock=PlaybackClock();clock.update(sample(1_000));var last=clock.position(0)!!
            for(frame in 1..hz) {
                val ms=frame*1000L/hz
                if(frame%3==0)clock.update(sample(1_000+ms,ms))
                val next=clock.position(ms)!!;assertTrue("$hz Hz frame $frame",next>last);last=next
            }
        }
    }
    @Test fun liveClockDoesNotPredictPastABufferingPlayerOrIgnoreASeek() {
        val clock=PlaybackClock();clock.update(sample(1_000,playing=false,buffering=true))
        assertEquals(1_000L,clock.position(3_000))
        clock.update(sample(500,3_016,1,playing=false));assertEquals(500L,clock.position(3_016))
    }
}
