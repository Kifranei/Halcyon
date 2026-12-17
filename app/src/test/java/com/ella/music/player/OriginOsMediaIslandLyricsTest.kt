package com.ella.music.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.Song
import com.ella.music.viewmodel.compactLyricLineAt
import com.ella.music.viewmodel.currentLyricIndexAt
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class OriginOsMediaIslandLyricsTest {
    private val song = Song(1, "Title", "Artist", "Album", 1, 180_000, "/music/song.flac", "song.flac")

    @After fun clear() = OriginOsMediaIslandLyrics.clear()

    @Test fun publishesWholeOriginalLineWithoutWordOrTranslationUpdates() {
        val line = LyricLine(1000, "  第一行\n歌词\u00a0 ", translation = "Translation")
        OriginOsMediaIslandLyrics.update(song, line)
        val first = OriginOsMediaIslandLyrics.current.value!!
        assertEquals(song.playbackStackKey(), first.songKey)
        assertEquals("第一行 歌词", first.text)
        OriginOsMediaIslandLyrics.update(song, line.copy(
            translation = "Another translation", words = listOf(LyricWord("第一行", 1000, 2000))))
        assertSame(first, OriginOsMediaIslandLyrics.current.value)
    }

    @Test fun acceptsInstrumentalTextAndFallsBackToBackgroundVocal() {
        OriginOsMediaIslandLyrics.update(song, LyricLine(0, "纯音乐，请欣赏"))
        assertEquals("纯音乐，请欣赏", OriginOsMediaIslandLyrics.current.value!!.text)
        OriginOsMediaIslandLyrics.update(song, LyricLine(1000, "  ", backgroundText = "伴唱\n歌词"))
        assertEquals("伴唱 歌词", OriginOsMediaIslandLyrics.current.value!!.text)
    }

    @Test fun emptyMissingAndSyntheticMetadataLinesClearTheLyric() {
        for (line in listOf(null, LyricLine(0, " \n\t"), LyricLine(0, "Title - Artist", isOpeningMetadata = true))) {
            OriginOsMediaIslandLyrics.update(song, LyricLine(0, "Previous lyric"))
            OriginOsMediaIslandLyrics.update(song, line)
            assertNull(OriginOsMediaIslandLyrics.current.value)
        }
        OriginOsMediaIslandLyrics.update(null, LyricLine(0, "No song"))
        assertNull(OriginOsMediaIslandLyrics.current.value)
    }

    @Test fun identicalTextOnAnotherSongCarriesTheNewIdentity() {
        OriginOsMediaIslandLyrics.update(song, LyricLine(0, "Same lyric"))
        val first = OriginOsMediaIslandLyrics.current.value!!
        val nextSong = song.copy(id = 2, path = "/music/next.flac")
        OriginOsMediaIslandLyrics.update(nextSong, LyricLine(0, "Same lyric"))
        assertNotEquals(first, OriginOsMediaIslandLyrics.current.value)
        assertEquals(nextSong.playbackStackKey(), OriginOsMediaIslandLyrics.current.value!!.songKey)
    }

    @Test fun seekAndPlaybackShareCompactVocalSelectionOnPreLeadCombinedLine() {
        val lyrics = listOf(
            LyricLine(timeMs = 124_000L, endMs = 128_680L, text = "Previous line", isTtml = true),
            LyricLine(
                timeMs = 129_880L,
                endMs = 132_646L,
                text = "誰が望んでた",
                words = listOf(LyricWord("誰が望んでた", 129_880L, 132_646L)),
                backgroundText = "君を",
                backgroundWords = listOf(LyricWord("君を", 128_603L, 129_400L)),
                backgroundStartMs = 128_603L,
                backgroundEndMs = 129_400L,
                backgroundBeforePrimary = true,
                backgroundVocal = LyricBackgroundVocal(
                    text = "君を",
                    words = listOf(LyricWord("君を", 128_603L, 129_400L)),
                    startMs = 128_603L,
                    endMs = 129_400L
                ),
                isTtml = true
            )
        )

        // Scroll focus stays on the combined line, while OriginOS/SuperLyric resolve the active pre-lead background.
        assertEquals(1, currentLyricIndexAt(129_000L, lyrics, suppressLeadingZero = false).index)
        val bgResolved = compactLyricLineAt(129_000L, lyrics)!!
        assertEquals("君を", bgResolved.text)
        assertEquals(128_603L, bgResolved.words.first().startMs)
        assertEquals(129_400L, bgResolved.words.last().endMs)
        OriginOsMediaIslandLyrics.update(song, bgResolved)
        assertEquals("君を", OriginOsMediaIslandLyrics.current.value!!.text)

        // At lead vocal start, OriginOS/SuperLyric switch to the lead vocal and its word timings.
        assertEquals(1, currentLyricIndexAt(129_880L, lyrics, suppressLeadingZero = false).index)
        val leadResolved = compactLyricLineAt(129_880L, lyrics)!!
        assertEquals("誰が望んでた", leadResolved.text)
        assertEquals(129_880L, leadResolved.words.first().startMs)
        assertEquals(132_646L, leadResolved.words.last().endMs)
        OriginOsMediaIslandLyrics.update(song, leadResolved)
        assertEquals("誰が望んでた", OriginOsMediaIslandLyrics.current.value!!.text)
    }

    @Test fun switchesFromSecondIndependentBackgroundBackToLeadVocal() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 169_900L,
                endMs = 173_100L,
                text = "",
                backgroundText = "伴唱A",
                backgroundWords = listOf(LyricWord("伴唱A", 169_900L, 173_100L)),
                backgroundStartMs = 169_900L,
                backgroundEndMs = 173_100L,
                backgroundVocal = LyricBackgroundVocal("伴唱A", listOf(LyricWord("伴唱A", 169_900L, 173_100L)), startMs = 169_900L, endMs = 173_100L),
                isTtml = true
            ),
            LyricLine(
                timeMs = 170_791L,
                endMs = 173_400L,
                text = "",
                backgroundText = "伴唱B",
                backgroundWords = listOf(LyricWord("伴唱B", 170_791L, 173_400L)),
                backgroundStartMs = 170_791L,
                backgroundEndMs = 173_400L,
                backgroundVocal = LyricBackgroundVocal("伴唱B", listOf(LyricWord("伴唱B", 170_791L, 173_400L)), startMs = 170_791L, endMs = 173_400L),
                isTtml = true
            ),
            LyricLine(
                timeMs = 171_640L,
                endMs = 176_861L,
                text = "主唱旋律",
                words = listOf(LyricWord("主唱旋律", 171_640L, 176_861L)),
                isTtml = true
            )
        )

        val bgBResolved = compactLyricLineAt(171_000L, lyrics)!!
        assertEquals("伴唱B", bgBResolved.text)
        assertEquals(170_791L, bgBResolved.words.first().startMs)
        OriginOsMediaIslandLyrics.update(song, bgBResolved)
        assertEquals("伴唱B", OriginOsMediaIslandLyrics.current.value!!.text)

        val leadResolved = compactLyricLineAt(172_000L, lyrics)!!
        assertEquals("主唱旋律", leadResolved.text)
        assertEquals(171_640L, leadResolved.words.first().startMs)
        OriginOsMediaIslandLyrics.update(song, leadResolved)
        assertEquals("主唱旋律", OriginOsMediaIslandLyrics.current.value!!.text)
    }
}
