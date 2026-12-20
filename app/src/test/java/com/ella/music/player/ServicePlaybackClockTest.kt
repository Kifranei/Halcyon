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
@Config(sdk=[35],application=Application::class)
class ServicePlaybackClockTest {
    @Test fun sinkProbeRejectsInvalidSamplesAndPrebufferPlayerCannotReplaceActiveSample() {
        var position=42_000L
        val sink=Proxy.newProxyInstance(AudioSink::class.java.classLoader,arrayOf(AudioSink::class.java)) { _,method,_ ->
            if (method.name=="getCurrentPositionUs") position else null
        } as AudioSink
        val a=AudioClockProbe(); val b=AudioClockProbe()
        val wrapped=ClockAudioSink(sink,a)
        assertEquals(42_000L,wrapped.getCurrentPositionUs(false))
        val sequence=a.sample.sequence
        ClockAudioSink(sink,b).getCurrentPositionUs(false)
        assertEquals(sequence,a.sample.sequence)
        position=AudioSink.CURRENT_POSITION_NOT_SET
        wrapped.getCurrentPositionUs(false)
        assertEquals(sequence,a.sample.sequence)
    }
    @Test fun serviceValidatesInstanceDeduplicatesRequestAndConfirmsPausedSeek() {
        val player=TestPlayer()
        val clock=ServicePlaybackClock(player,{null},{player})
        try {
            val instance=PlaybackClockSource.snapshot!!.instance
            assertFalse(clock.seek(1,instance-1,1,2_000))
            assertEquals(0,player.seeks)
            assertTrue(clock.seek(1,instance,1,2_000))
            assertEquals(1,player.seeks)
            assertTrue(clock.seek(1,instance,1,2_000))
            assertEquals(1,player.seeks)
            assertEquals(SeekStage.POSITIONED,PlaybackClockSource.snapshot!!.seekStage)
        } finally { clock.release(); player.release() }
    }
    private class TestPlayer: SimpleBasePlayer(Looper.getMainLooper()) {
        var seeks=0
        private var state=State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(MediaItemData.Builder("song").setMediaItem(MediaItem.fromUri("file:///song.mp3")).setDurationUs(10_000_000).build()))
            .setCurrentMediaItemIndex(0).setContentPositionMs(1_000).setPlaybackState(Player.STATE_READY).build()
        override fun getState()=state
        override fun handleSeek(mediaItemIndex:Int,positionMs:Long,seekCommand:Int):ListenableFuture<*> {
            seeks++
            state=state.buildUpon().setContentPositionMs(positionMs).build()
            return Futures.immediateVoidFuture()
        }
        override fun handleRelease():ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
