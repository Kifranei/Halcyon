package com.ella.music.ui.player

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

class AppleMusicCombinedLineTest {

    @Test
    fun backgroundClickTargetSeeksToBackgroundStartAndPrimaryKeepsLeadStart() {
        val combined = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "ただ抱きしめていたくて",
            words = listOf(LyricWord("ただ抱きしめていたくて", 129_880L, 132_646L)),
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

        assertEquals(129_880L, combined.timeMs)
        assertEquals(128_603L, backgroundClickTarget(combined).timeMs)

        val plainLine = LyricLine(timeMs = 5_000L, text = "Plain")
        assertEquals(5_000L, backgroundClickTarget(plainLine).timeMs)
    }

    @Test
    fun combinedRowDimsInactiveVocalAuxiliaryTracksExceptWhenPausedOrRowInactive() {
        // Worlds Pain 129.000s: background active, primary inactive -> primary aux dimmed, bg bright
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

        // Falls back to DefaultKaraokeDimAlphaFactor when unsungAlpha is null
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

        // Paused reveal keeps all auxiliary tracks readable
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

        // Inactive row already dims via lineAlpha, so auxiliary factor stays 1f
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

        // Non-combined row is unaffected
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
}
