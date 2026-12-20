package com.ella.music.player

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PlaybackClockReplayTest {
    @Test fun replaysDynamicAudioSinkSamplesIncludingTwelveAndSeventeenMillisecondPairingRaces() {
        val rows=javaClass.getResourceAsStream("/lyrics/playback-clock-sampling.csv")!!.bufferedReader().use { reader ->
            reader.readLines().drop(1).filter { it.isNotBlank() }.map { it.split(',') }
        }
        val clock=PlaybackClock()
        var anchorPosition=Long.MIN_VALUE
        var anchorTime=0L
        var last=Long.MIN_VALUE
        var maxError=0L
        var maxBack=0L
        var maxForward=0L
        var finalDrift=0L
        for(row in rows) {
            val now=row[0].toLong();val media=row[1].toLong();val reference=row[2].toLong();val sink=row[3].toLong()
            if(media!=anchorPosition) { anchorPosition=media;anchorTime=sink }
            clock.update(PlaybackClockSnapshot(1,0,"fixture",media,anchorTime,row[6].toFloat(),row[5].toBoolean()))
            val display=clock.position(now)!!
            if(last!=Long.MIN_VALUE) { maxBack=maxOf(maxBack,last-display);maxForward=maxOf(maxForward,display-last) }
            finalDrift=display-(media+now-reference)
            maxError=maxOf(maxError,abs(finalDrift));last=display
        }
        assertEquals(0L,maxBack)
        assertTrue("maximum pairing/correction error: $maxError",maxError<=200)
        assertTrue(rows.any { it[0]=="183733" && it[2]=="183721" })
        assertTrue(rows.any { it[0]=="200236" && it[2]=="200219" })
        println("clock replay: samples=${rows.size}, maxBackwardMs=$maxBack, maxForwardStepMs=$maxForward, maxErrorMs=$maxError, finalDriftMs=$finalDrift")
    }
}
