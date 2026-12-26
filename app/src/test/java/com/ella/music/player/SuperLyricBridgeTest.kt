package com.ella.music.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.viewmodel.CompactVocalRole
import com.ella.music.viewmodel.compactLyricIndexAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SuperLyricBridgeTest {

    private fun song() = Song(
        id = 77L,
        title = "Worlds Pain",
        artist = "Artist",
        album = "Album",
        albumId = 9L,
        duration = 240_000L,
        path = "/music/worlds_pain.m4a",
        fileName = "worlds_pain.m4a"
    )

    private fun worldsPainLeadLine(leadTranslation: String? = "是谁曾期盼着"): LyricLine {
        val leadParts = listOf(
            TimedTextPart(0, 2, "誰が", 129_880L, 130_900L, 129_880L, 130_900L),
            TimedTextPart(2, 6, "望んでた", 130_900L, 132_646L, 130_900L, 132_646L)
        )
        return LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            parts = leadParts,
            translationTrack = leadTranslation?.let { SelectedCompanionTrack(text = it) },
            pronunciationTrack = SelectedCompanionTrack(text = "dare ga nozondeta"),
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
    }

    private fun worldsPainBgLine(): LyricLine {
        val bgParts = listOf(
            TimedTextPart(0, 1, "君", 128_603L, 129_020L, 128_603L, 129_020L),
            TimedTextPart(1, 2, "を", 129_020L, 129_400L, 129_020L, 129_400L)
        )
        return LyricLine(
            timeMs = 128_603L,
            endMs = 129_400L,
            text = "君を",
            parts = bgParts,
            translationTrack = SelectedCompanionTrack(text = "((对你))"),
            pronunciationTrack = SelectedCompanionTrack(text = "kimi wo"),
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
    }

    @Test
    fun primaryLineUsesLeadTimingAndTranslation() {
        val data = SuperLyricBridge().dataForLine(
            song = song(),
            line = worldsPainLeadLine(),
            positionMs = 129_880L,
            showTranslation = true
        )

        val lyric = data.lyric!!
        assertEquals("誰が望んでた", lyric.text)
        assertEquals(129_880L, lyric.startTime)
        assertEquals(132_646L, lyric.endTime)
        val lyricWords = lyric.words!!
        assertEquals(2, lyricWords.size)
        assertEquals(129_880L, lyricWords[0].startTime)
        assertEquals(132_646L, lyricWords[1].endTime)
        assertEquals("是谁曾期盼着", data.translation?.text)
    }

    @Test
    fun leadLineWithNullTranslationEmitsNoTranslation() {
        val data = SuperLyricBridge().dataForLine(
            song = song(),
            line = worldsPainLeadLine(leadTranslation = null),
            positionMs = 130_000L,
            showTranslation = true
        )

        assertFalse(data.hasTranslation())
        assertNull(data.translation)
        assertEquals("誰が望んでた", data.lyric?.text)
    }

    @Test
    fun standaloneBackgroundLineEmitsRealTimingAndTranslationWithoutSecondary() {
        val bg = worldsPainBgLine()
        val lead = worldsPainLeadLine(leadTranslation = null)
        val lines = listOf(bg, lead)
        val target = compactLyricIndexAt(129_000L, lines, suppressLeadingZero = false)
        assertEquals(0, target.index)
        assertEquals(CompactVocalRole.BACKGROUND, target.vocalRole)

        val compactData = SuperLyricBridge().dataForLine(
            song = song(),
            line = lines[target.index],
            positionMs = 129_000L,
            showTranslation = true
        )
        assertEquals("君を", compactData.lyric?.text)
        assertEquals(128_603L, compactData.lyric?.startTime)
        assertEquals(129_400L, compactData.lyric?.endTime)
        assertEquals("((对你))", compactData.translation?.text)
        assertFalse(compactData.hasSecondary())
        assertNull(compactData.secondary)
    }

    @Test
    fun dedupKeyReflectsIntermediateWordTimingChanges() {
        val bridge = SuperLyricBridge()
        val currentSong = song()
        val base = worldsPainLeadLine()
        val baseKey = bridge.dedupKeyFor(currentSong, base, showTranslation = true)
        val identicalKey = bridge.dedupKeyFor(currentSong, worldsPainLeadLine(), showTranslation = true)
        assertEquals(baseKey, identicalKey)

        val shiftedLeadParts = listOf(
            TimedTextPart(0, 2, "誰が", 129_880L, 131_200L, 129_880L, 131_200L),
            TimedTextPart(2, 6, "望んでた", 131_200L, 132_646L, 131_200L, 132_646L)
        )
        val modifiedLeadLine = base.copy(parts = shiftedLeadParts)
        assertNotEquals(baseKey, bridge.dedupKeyFor(currentSong, modifiedLeadLine, showTranslation = true))
    }
}
