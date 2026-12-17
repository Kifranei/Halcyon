package com.ella.music.ui.player

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.viewmodel.activeVocalWindowForLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun pausedIndexChangeKeepsActualSeekTimeForPreLeadBackgroundGapAndBackwardScrub() {
        val combined = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            words = listOf(LyricWord("誰が望んでた", 129_880L, 132_646L)),
            translation = "是谁曾期盼着",
            pronunciation = "dare ga nozondeta",
            backgroundText = "君を",
            backgroundWords = listOf(LyricWord("君を", 128_603L, 129_400L)),
            backgroundTranslation = "将你",
            backgroundStartMs = 128_603L,
            backgroundEndMs = 129_400L,
            backgroundBeforePrimary = true,
            backgroundVocal = LyricBackgroundVocal(
                text = "君を",
                words = listOf(LyricWord("君を", 128_603L, 129_400L)),
                pronunciation = "kimi wo",
                translation = "将你",
                startMs = 128_603L,
                endMs = 129_400L
            ),
            isTtml = true
        )

        // Paused seek from previous line (125000ms) into pre-lead background (129000ms)
        val pausedBgPos = resolveLyricIndexChangePositionMs(
            line = combined,
            nextLine = null,
            sampledMs = 129_000L,
            currentSmoothMs = 125_000L,
            playing = false
        )
        assertEquals(129_000L, pausedBgPos)
        val bgWindow = activeVocalWindowForLine(1, combined, null, pausedBgPos)!!
        assertFalse(bgWindow.primaryActive)
        assertTrue(bgWindow.backgroundActive)
        assertEquals(
            0.36f,
            combinedVocalAuxiliaryAlphaFactor(true, true, bgWindow.primaryActive, paused = false, unsungAlpha = 0.36f),
            0.0001f
        )
        assertEquals(
            1f,
            combinedVocalAuxiliaryAlphaFactor(true, true, bgWindow.backgroundActive, paused = false, unsungAlpha = 0.36f),
            0.0001f
        )

        // Paused seek into the gap between background end (129400ms) and lead start (129880ms)
        val pausedGapPos = resolveLyricIndexChangePositionMs(
            line = combined,
            nextLine = null,
            sampledMs = 129_600L,
            currentSmoothMs = 125_000L,
            playing = false
        )
        assertEquals(129_600L, pausedGapPos)
        assertNull(activeVocalWindowForLine(1, combined, null, pausedGapPos))

        // Paused backward seek from lead vocal (131000ms) back to pre-lead background (129000ms)
        val backwardBgPos = resolveLyricIndexChangePositionMs(
            line = combined,
            nextLine = null,
            sampledMs = 129_000L,
            currentSmoothMs = 131_000L,
            playing = false
        )
        assertEquals(129_000L, backwardBgPos)
        val backwardWindow = activeVocalWindowForLine(1, combined, null, backwardBgPos)!!
        assertFalse(backwardWindow.primaryActive)
        assertTrue(backwardWindow.backgroundActive)

        // Paused seek to lead vocal start (129880ms): primary bright, background dimmed
        val pausedLeadPos = resolveLyricIndexChangePositionMs(
            line = combined,
            nextLine = null,
            sampledMs = 129_880L,
            currentSmoothMs = 129_000L,
            playing = false
        )
        assertEquals(129_880L, pausedLeadPos)
        val leadWindow = activeVocalWindowForLine(1, combined, null, pausedLeadPos)!!
        assertTrue(leadWindow.primaryActive)
        assertFalse(leadWindow.backgroundActive)
        assertEquals(
            1f,
            combinedVocalAuxiliaryAlphaFactor(true, true, leadWindow.primaryActive, paused = false, unsungAlpha = 0.36f),
            0.0001f
        )
        assertEquals(
            0.36f,
            combinedVocalAuxiliaryAlphaFactor(true, true, leadWindow.backgroundActive, paused = false, unsungAlpha = 0.36f),
            0.0001f
        )
    }

    @Test
    fun playingIndexChangeAllowsPreLeadBackgroundIntervalInsteadOfClampingToLeadStart() {
        val combined = LyricLine(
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

        assertEquals(
            129_000L,
            resolveLyricIndexChangePositionMs(combined, null, sampledMs = 129_000L, currentSmoothMs = 128_500L, playing = true)
        )
        assertEquals(
            129_600L,
            resolveLyricIndexChangePositionMs(combined, null, sampledMs = 129_600L, currentSmoothMs = 129_000L, playing = true)
        )
        assertEquals(
            128_603L,
            resolveLyricIndexChangePositionMs(combined, null, sampledMs = 128_500L, currentSmoothMs = 128_500L, playing = true)
        )

        val trailingCombined = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            words = listOf(LyricWord("誰が望んでた", 129_880L, 132_646L)),
            backgroundText = "君を",
            backgroundWords = listOf(LyricWord("君を", 132_000L, 136_000L)),
            backgroundStartMs = 132_000L,
            backgroundEndMs = 136_000L,
            backgroundBeforePrimary = false,
            backgroundVocal = LyricBackgroundVocal(
                text = "君を",
                words = listOf(LyricWord("君を", 132_000L, 136_000L)),
                startMs = 132_000L,
                endMs = 136_000L
            ),
            isTtml = true
        )
        assertEquals(
            134_500L,
            resolveLyricIndexChangePositionMs(trailingCombined, null, sampledMs = 134_500L, currentSmoothMs = 129_000L, playing = true)
        )
    }
}
