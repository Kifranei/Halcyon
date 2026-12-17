package com.ella.music.player

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.Song
import com.ella.music.viewmodel.CompactVocalRole
import com.ella.music.viewmodel.compactLyricIndexAt
import com.ella.music.viewmodel.resolveForCompactVocalRole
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

    private fun worldsPainCombinedLine(
        leadTranslation: String? = "是谁曾期盼着"
    ): LyricLine {
        val leadWords = listOf(
            LyricWord("誰が", 129_880L, 130_900L),
            LyricWord("望んでた", 130_900L, 132_646L)
        )
        val bgWords = listOf(
            LyricWord("君", 128_603L, 129_020L),
            LyricWord("を", 129_020L, 129_400L)
        )
        return LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            words = leadWords,
            translation = leadTranslation,
            pronunciation = "dare ga nozondeta",
            backgroundText = "君を",
            backgroundWords = bgWords,
            backgroundTranslation = "((对你))",
            backgroundStartMs = 128_603L,
            backgroundEndMs = 129_400L,
            backgroundBeforePrimary = true,
            backgroundVocal = LyricBackgroundVocal(
                text = "君を",
                words = bgWords,
                pronunciation = "kimi wo",
                translation = "((对你))",
                startMs = 128_603L,
                endMs = 129_400L
            ),
            isTtml = true
        )
    }

    @Test
    fun combinedLineUsesLeadAndIndependentBackgroundTimingForSecondary() {
        val data = SuperLyricBridge().dataForLine(
            song = song(),
            line = worldsPainCombinedLine(),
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

        val secondary = data.secondary!!
        assertEquals("君を", secondary.text)
        assertEquals(128_603L, secondary.startTime)
        assertEquals(129_400L, secondary.endTime)
        val secondaryWords = secondary.words!!
        assertEquals(2, secondaryWords.size)
        assertEquals(128_603L, secondaryWords[0].startTime)
        assertEquals(129_400L, secondaryWords[1].endTime)

        assertEquals("是谁曾期盼着", data.translation?.text)
    }

    @Test
    fun combinedLineWithNullLeadTranslationDoesNotLeakBackgroundTranslation() {
        val data = SuperLyricBridge().dataForLine(
            song = song(),
            line = worldsPainCombinedLine(leadTranslation = null),
            positionMs = 130_000L,
            showTranslation = true
        )

        assertFalse(data.hasTranslation())
        assertNull(data.translation)
        assertEquals("誰が望んでた", data.lyric?.text)
        assertEquals("君を", data.secondary?.text)
    }

    @Test
    fun standaloneOrCompactBackgroundLinePromotesBackgroundWithRealTimingAndNoSecondary() {
        val combined = worldsPainCombinedLine(leadTranslation = null)
        val target = compactLyricIndexAt(129_000L, listOf(combined), suppressLeadingZero = false)
        assertEquals(CompactVocalRole.BACKGROUND, target.vocalRole)

        val resolvedCompact = combined.resolveForCompactVocalRole(target.vocalRole)
        val compactData = SuperLyricBridge().dataForLine(
            song = song(),
            line = resolvedCompact,
            positionMs = 129_000L,
            showTranslation = true
        )
        assertEquals("君を", compactData.lyric?.text)
        assertEquals(128_603L, compactData.lyric?.startTime)
        assertEquals(129_400L, compactData.lyric?.endTime)
        assertEquals("((对你))", compactData.translation?.text)
        assertFalse(compactData.hasSecondary())
        assertNull(compactData.secondary)

        val standaloneBg = combined.copy(
            text = "",
            words = emptyList(),
            translation = null,
            pronunciation = null
        )
        val standaloneData = SuperLyricBridge().dataForLine(
            song = song(),
            line = standaloneBg,
            positionMs = 129_000L,
            showTranslation = true
        )
        assertEquals("君を", standaloneData.lyric?.text)
        assertEquals(128_603L, standaloneData.lyric?.startTime)
        assertEquals(129_400L, standaloneData.lyric?.endTime)
        assertEquals("((对你))", standaloneData.translation?.text)
        assertFalse(standaloneData.hasSecondary())
        assertNull(standaloneData.secondary)
    }

    @Test
    fun dedupKeyReflectsIntermediateWordTimingChangesOnPrimaryAndSecondaryTracks() {
        val bridge = SuperLyricBridge()
        val currentSong = song()
        val base = worldsPainCombinedLine()
        val baseKey = bridge.dedupKeyFor(currentSong, base, showTranslation = true)
        val identicalKey = bridge.dedupKeyFor(currentSong, worldsPainCombinedLine(), showTranslation = true)
        assertEquals(baseKey, identicalKey)

        // Modify only the intermediate split between primary words while keeping line text and line start/end identical.
        val shiftedLeadWords = listOf(
            LyricWord("誰が", 129_880L, 131_200L),
            LyricWord("望んでた", 131_200L, 132_646L)
        )
        val modifiedLeadLine = base.copy(words = shiftedLeadWords)
        assertNotEquals(baseKey, bridge.dedupKeyFor(currentSong, modifiedLeadLine, showTranslation = true))

        // Modify only the intermediate split between secondary background words while keeping line start/end identical.
        val shiftedBgWords = listOf(
            LyricWord("君", 128_603L, 129_150L),
            LyricWord("を", 129_150L, 129_400L)
        )
        val modifiedBgLine = base.copy(
            backgroundWords = shiftedBgWords,
            backgroundVocal = base.backgroundVocal?.copy(words = shiftedBgWords)
        )
        assertNotEquals(baseKey, bridge.dedupKeyFor(currentSong, modifiedBgLine, showTranslation = true))
    }
}
