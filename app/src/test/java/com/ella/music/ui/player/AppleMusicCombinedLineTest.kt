package com.ella.music.ui.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.toTimedTextParts
import com.ella.music.viewmodel.activeVocalWindowForLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicCombinedLineTest {

    @Test
    fun independentBackgroundAndPrimaryKeepDistinctSeekTimes() {
        val bg = LyricLine(
            timeMs = 128_603L,
            endMs = 129_400L,
            text = "君を",
            parts = listOf(LyricWord("君を", 128_603L, 129_400L)).toTimedTextParts(),
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "ただ抱きしめていたくて",
            parts = listOf(LyricWord("ただ抱きしめていたくて", 129_880L, 132_646L)).toTimedTextParts(),
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )

        assertEquals(128_603L, bg.timeMs)
        assertEquals(129_880L, primary.timeMs)
    }

    @Test
    fun combinedRowDimsInactiveVocalAuxiliaryTracksExceptWhenPausedOrRowInactive() {
        assertEquals(
            1f,
            combinedVocalAuxiliaryAlphaFactor(
                isCombinedRow = true,
                lineActive = true,
                vocalActive = true,
                paused = false,
                unsungAlpha = 0.36f
            ),
            0.0001f
        )
        assertEquals(
            0.36f,
            combinedVocalAuxiliaryAlphaFactor(
                isCombinedRow = true,
                lineActive = true,
                vocalActive = false,
                paused = false,
                unsungAlpha = 0.36f
            ),
            0.0001f
        )
        assertEquals(
            DefaultKaraokeDimAlphaFactor,
            combinedVocalAuxiliaryAlphaFactor(
                isCombinedRow = true,
                lineActive = true,
                vocalActive = false,
                paused = false,
                unsungAlpha = null
            ),
            0.0001f
        )
        assertEquals(
            1f,
            combinedVocalAuxiliaryAlphaFactor(
                isCombinedRow = true,
                lineActive = true,
                vocalActive = false,
                paused = true,
                unsungAlpha = 0.36f
            ),
            0.0001f
        )
        assertEquals(
            1f,
            combinedVocalAuxiliaryAlphaFactor(
                isCombinedRow = true,
                lineActive = false,
                vocalActive = false,
                paused = false,
                unsungAlpha = 0.36f
            ),
            0.0001f
        )
        assertEquals(
            1f,
            combinedVocalAuxiliaryAlphaFactor(
                isCombinedRow = false,
                lineActive = true,
                vocalActive = false,
                paused = false,
                unsungAlpha = 0.36f
            ),
            0.0001f
        )
    }

    @Test
    fun activeVocalWindowTracksIndependentBackgroundAndPrimaryAcrossGap() {
        val bg = LyricLine(
            timeMs = 128_603L,
            endMs = 129_400L,
            text = "君を",
            parts = listOf(LyricWord("君を", 128_603L, 129_400L)).toTimedTextParts(),
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            parts = listOf(LyricWord("誰が望んでた", 129_880L, 132_646L)).toTimedTextParts(),
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )

        val bgWindow = activeVocalWindowForLine(0, bg, primary, 129_000L)!!
        assertFalse(bgWindow.primaryActive)
        assertTrue(bgWindow.backgroundActive)

        assertNull(activeVocalWindowForLine(0, bg, primary, 129_600L))
        assertNull(activeVocalWindowForLine(1, primary, null, 129_600L))

        val leadWindow = activeVocalWindowForLine(1, primary, null, 129_880L)!!
        assertTrue(leadWindow.primaryActive)
        assertFalse(leadWindow.backgroundActive)
    }
}
