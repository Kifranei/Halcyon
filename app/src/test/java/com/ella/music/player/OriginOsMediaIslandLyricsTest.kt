package com.ella.music.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.viewmodel.compactLyricLineAt
import com.ella.music.viewmodel.currentLyricIndexAt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class OriginOsMediaIslandLyricsTest {
    private val song = Song(1, "Title", "Artist", "Album", 1, 180_000, "/music/song.flac", "song.flac")

    @After
    fun clear() = OriginOsMediaIslandLyrics.clear()

    @Test
    fun publishesWholeOriginalLineWithoutWordOrTranslationUpdates() {
        val line = LyricLine(1000, "  第一行\n歌词\u00a0 ", translationTrack = SelectedCompanionTrack(text = "Translation"))
        OriginOsMediaIslandLyrics.update(song, line)
        val first = OriginOsMediaIslandLyrics.current.value!!
        assertEquals(song.playbackStackKey(), first.songKey)
        assertEquals("第一行 歌词", first.text)
        OriginOsMediaIslandLyrics.update(
            song,
            line.copy(
                translationTrack = SelectedCompanionTrack(text = "Another translation"),
                parts = listOf(TimedTextPart(0, 3, "第一行", 1000, 2000, 1000, 2000))
            )
        )
        assertSame(first, OriginOsMediaIslandLyrics.current.value)
    }

    @Test
    fun acceptsInstrumentalTextAndFallsBackToBackgroundVocal() {
        OriginOsMediaIslandLyrics.update(song, LyricLine(0, "纯音乐，请欣赏"))
        assertEquals("纯音乐，请欣赏", OriginOsMediaIslandLyrics.current.value!!.text)
        OriginOsMediaIslandLyrics.update(song, LyricLine(1000, "伴唱\n歌词", role = VocalRole.BACKGROUND))
        assertEquals("伴唱 歌词", OriginOsMediaIslandLyrics.current.value!!.text)
    }

    @Test
    fun emptyMissingAndSyntheticMetadataLinesClearTheLyric() {
        for (line in listOf(null, LyricLine(0, " \n\t"), LyricLine(0, "Title - Artist", role = VocalRole.OPENING_METADATA))) {
            OriginOsMediaIslandLyrics.update(song, LyricLine(0, "Previous lyric"))
            OriginOsMediaIslandLyrics.update(song, line)
            assertNull(OriginOsMediaIslandLyrics.current.value)
        }
        OriginOsMediaIslandLyrics.update(null, LyricLine(0, "No song"))
        assertNull(OriginOsMediaIslandLyrics.current.value)
    }

    @Test
    fun identicalTextOnAnotherSongCarriesTheNewIdentity() {
        OriginOsMediaIslandLyrics.update(song, LyricLine(0, "Same lyric"))
        val first = OriginOsMediaIslandLyrics.current.value!!
        val nextSong = song.copy(id = 2, path = "/music/next.flac")
        OriginOsMediaIslandLyrics.update(nextSong, LyricLine(0, "Same lyric"))
        assertNotEquals(first, OriginOsMediaIslandLyrics.current.value)
        assertEquals(nextSong.playbackStackKey(), OriginOsMediaIslandLyrics.current.value!!.songKey)
    }

    @Test
    fun seekAndPlaybackShareCompactVocalSelectionOnPreLeadBackground() {
        val lyrics = listOf(
            LyricLine(timeMs = 124_000L, endMs = 128_680L, text = "Previous line", isTtml = true),
            LyricLine(
                timeMs = 128_603L,
                endMs = 129_400L,
                text = "君を",
                parts = listOf(TimedTextPart(0, 2, "君を", 128_603L, 129_400L, 128_603L, 129_400L)),
                role = VocalRole.BACKGROUND,
                groupId = "g1",
                isTtml = true
            ),
            LyricLine(
                timeMs = 129_880L,
                endMs = 132_646L,
                text = "誰が望んでた",
                parts = listOf(TimedTextPart(0, 6, "誰が望んでた", 129_880L, 132_646L, 129_880L, 132_646L)),
                role = VocalRole.PRIMARY,
                groupId = "g1",
                isTtml = true
            )
        )

        assertEquals(1, currentLyricIndexAt(129_000L, lyrics, suppressLeadingZero = false).index)
        val bgResolved = compactLyricLineAt(129_000L, lyrics)!!
        assertEquals("君を", bgResolved.text)
        assertEquals(128_603L, bgResolved.parts.first().startMs)
        assertEquals(129_400L, bgResolved.parts.last().endMs)
        OriginOsMediaIslandLyrics.update(song, bgResolved)
        assertEquals("君を", OriginOsMediaIslandLyrics.current.value!!.text)

        assertEquals(2, currentLyricIndexAt(129_880L, lyrics, suppressLeadingZero = false).index)
        val leadResolved = compactLyricLineAt(129_880L, lyrics)!!
        assertEquals("誰が望んでた", leadResolved.text)
        assertEquals(129_880L, leadResolved.parts.first().startMs)
        assertEquals(132_646L, leadResolved.parts.last().endMs)
        OriginOsMediaIslandLyrics.update(song, leadResolved)
        assertEquals("誰が望んでた", OriginOsMediaIslandLyrics.current.value!!.text)
    }

    @Test
    fun switchesFromSecondIndependentBackgroundBackToLeadVocal() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 169_900L,
                endMs = 173_100L,
                text = "伴唱A",
                parts = listOf(TimedTextPart(0, 3, "伴唱A", 169_900L, 173_100L, 169_900L, 173_100L)),
                role = VocalRole.BACKGROUND,
                isTtml = true
            ),
            LyricLine(
                timeMs = 170_791L,
                endMs = 173_400L,
                text = "伴唱B",
                parts = listOf(TimedTextPart(0, 3, "伴唱B", 170_791L, 173_400L, 170_791L, 173_400L)),
                role = VocalRole.BACKGROUND,
                isTtml = true
            ),
            LyricLine(
                timeMs = 171_640L,
                endMs = 176_861L,
                text = "主唱旋律",
                parts = listOf(TimedTextPart(0, 4, "主唱旋律", 171_640L, 176_861L, 171_640L, 176_861L)),
                role = VocalRole.PRIMARY,
                isTtml = true
            )
        )

        val bgBResolved = compactLyricLineAt(171_000L, lyrics)!!
        assertEquals("伴唱B", bgBResolved.text)
        assertEquals(170_791L, bgBResolved.parts.first().startMs)
        OriginOsMediaIslandLyrics.update(song, bgBResolved)
        assertEquals("伴唱B", OriginOsMediaIslandLyrics.current.value!!.text)

        val leadResolved = compactLyricLineAt(172_000L, lyrics)!!
        assertEquals("主唱旋律", leadResolved.text)
        assertEquals(171_640L, leadResolved.parts.first().startMs)
        OriginOsMediaIslandLyrics.update(song, leadResolved)
        assertEquals("主唱旋律", OriginOsMediaIslandLyrics.current.value!!.text)
    }
}
