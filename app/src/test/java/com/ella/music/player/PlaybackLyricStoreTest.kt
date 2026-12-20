package com.ella.music.player

import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.*
import com.ella.music.data.model.LyricRubyPart
import org.junit.Assert.*
import org.junit.Test

class PlaybackLyricStoreTest {
    @Test fun oldAsyncLyricsCannotOverwriteNewSongOrNewerLyricVersion() {
        val a=PlaybackLyricStore.begin(100,"a")
        val b=PlaybackLyricStore.begin(101,"b")
        val empty=com.ella.music.data.lyrics.display.PreparedPlaybackLyrics.EMPTY
        assertFalse(PlaybackLyricStore.publish(100,"a",empty,a))
        assertTrue(PlaybackLyricStore.publish(101,"b",empty,b))
        assertFalse(PlaybackLyricStore.publish(101,"b",empty,b))
    }
    @Test fun desktopProjectionRetainsIndividualSyllableTimesForAssociatedBackground() {
        val background=Vocal("bg",startMs=2_000,endMs=3_000,units=listOf(TextUnit("命",2_000,3_000,
            listOf(RubyPart("い",2_000,2_300),RubyPart("の",2_300,2_700),RubyPart("ち",2_700,3_000)))))
        val doc=LyricDocument(LyricFormat.TTML,timingKind=LyricTimingKind.WORD,lines=listOf(DocumentLine("p",primary=Vocal("main",startMs=1_000,endMs=4_000,
            units=listOf(TextUnit("main",1_000,4_000))),backgrounds=listOf(background))))
        val loaded=LoadedLyrics(doc,LyricSource.InMemory)
        val prepared=preparePlaybackLyrics(loaded,independentVocals=true)
        val source=VersionedPlaybackLyrics(1,1,"song",prepared)
        val selected=source.desktopLine(0,true,true)!!
        assertEquals(listOf(LyricRubyPart("い",2_000,2_300),LyricRubyPart("の",2_300,2_700),LyricRubyPart("ち",2_700,3_000)),
            selected.backgroundWords.single().ruby)
        assertEquals(4_000L,selected.endMs)
        assertEquals(3_000L,selected.backgroundEndMs)
    }
}
