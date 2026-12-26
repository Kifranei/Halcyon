package com.ella.music.ui.components

import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerVocalPresentationTest {
    @Test
    fun secondVocalAlignsRight() {
        val line = LyricLine(
            timeMs = 0,
            text = "Lead",
            translationTrack = SelectedCompanionTrack(text = "Translation"),
            agent = "v2"
        )
        assertTrue(miniPlayerAlignEnd(line.agent))
        assertFalse(miniPlayerAlignEnd("v1"))
        assertFalse(miniPlayerAlignEnd(null))
    }

    @Test
    fun standaloneBackgroundVocalStaysPrimaryWithoutDuplicatingOrSweepingSecondary() {
        val bgWords = listOf(
            LyricWord("君を", 235_842L, 238_000L),
            LyricWord("想う", 238_000L, 241_820L)
        )
        val bgParts = listOf(
            TimedTextPart(0, 2, "君を", 235_842L, 238_000L, 235_842L, 238_000L),
            TimedTextPart(2, 4, "想う", 238_000L, 241_820L, 238_000L, 241_820L)
        )
        val lyrics = listOf(
            LyricLine(
                timeMs = 230_000L,
                endMs = 234_782L,
                text = "Lead before",
                translationTrack = SelectedCompanionTrack(text = "主唱译文"),
                isTtml = true
            ),
            LyricLine(
                timeMs = 235_842L,
                endMs = 241_820L,
                text = "君を想う",
                parts = bgParts,
                translationTrack = SelectedCompanionTrack(text = "思念着你"),
                pronunciationTrack = SelectedCompanionTrack(text = "kimi wo omou"),
                role = VocalRole.BACKGROUND,
                isTtml = true
            )
        )

        val off = resolveMiniPlayerLyricPresentation(lyrics, 236_300L, SettingsManager.LYRIC_SECONDARY_OFF)
        assertEquals("君を想う", off.primaryText)
        assertNull(off.secondaryText)
        assertEquals(235_842L, off.timing?.lineStartMs)
        assertEquals(241_820L, off.timing?.lineEndMs)
        assertEquals(bgWords, off.timing?.words)

        val translation = resolveMiniPlayerLyricPresentation(lyrics, 236_300L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("君を想う", translation.primaryText)
        assertEquals("思念着你", translation.secondaryText)

        val pronunciation = resolveMiniPlayerLyricPresentation(lyrics, 236_300L, SettingsManager.LYRIC_SECONDARY_PRONUNCIATION)
        assertEquals("君を想う", pronunciation.primaryText)
        assertEquals("kimi wo omou", pronunciation.secondaryText)
    }

    @Test
    fun preLeadBackgroundTransitionsCleanlyToPrimaryVocal() {
        val bgWords = listOf(LyricWord("君を", 128_603L, 129_400L))
        val leadWords = listOf(LyricWord("ただ抱きしめていたくて", 129_880L, 132_646L))
        val lyrics = listOf(
            LyricLine(
                timeMs = 128_603L,
                endMs = 129_400L,
                text = "君を",
                parts = listOf(TimedTextPart(0, 2, "君を", 128_603L, 129_400L, 128_603L, 129_400L)),
                translationTrack = SelectedCompanionTrack(text = "将你"),
                pronunciationTrack = SelectedCompanionTrack(text = "kimi wo"),
                role = VocalRole.BACKGROUND,
                groupId = "g0",
                isTtml = true
            ),
            LyricLine(
                timeMs = 129_880L,
                endMs = 132_646L,
                text = "ただ抱きしめていたくて",
                parts = listOf(TimedTextPart(0, 11, "ただ抱きしめていたくて", 129_880L, 132_646L, 129_880L, 132_646L)),
                translationTrack = SelectedCompanionTrack(text = "只是想紧抱着你"),
                pronunciationTrack = SelectedCompanionTrack(text = "tada dakishimete itakute"),
                role = VocalRole.PRIMARY,
                groupId = "g0",
                isTtml = true
            )
        )

        val duringBg = resolveMiniPlayerLyricPresentation(lyrics, 129_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("君を", duringBg.primaryText)
        assertEquals("将你", duringBg.secondaryText)
        assertEquals(128_603L, duringBg.timing?.lineStartMs)
        assertEquals(129_400L, duringBg.timing?.lineEndMs)
        assertEquals(bgWords, duringBg.timing?.words)

        val duringLead = resolveMiniPlayerLyricPresentation(lyrics, 130_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("ただ抱きしめていたくて", duringLead.primaryText)
        assertEquals("只是想紧抱着你", duringLead.secondaryText)
        assertEquals(129_880L, duringLead.timing?.lineStartMs)
        assertEquals(132_646L, duringLead.timing?.lineEndMs)
        assertEquals(leadWords, duringLead.timing?.words)
    }

    @Test
    fun splitMultiBackgroundPicksSingleCompactPrimaryThenSwitchesToLead() {
        val bgA = LyricLine(
            timeMs = 169_900L,
            endMs = 173_000L,
            text = "Bg A",
            translationTrack = SelectedCompanionTrack(text = "背景A译文"),
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val bgB = LyricLine(
            timeMs = 170_791L,
            endMs = 173_400L,
            text = "Bg B",
            translationTrack = SelectedCompanionTrack(text = "背景B译文"),
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val lead = LyricLine(
            timeMs = 171_640L,
            endMs = 176_861L,
            text = "Lead vocal",
            translationTrack = SelectedCompanionTrack(text = "主唱译文"),
            role = VocalRole.PRIMARY,
            isTtml = true
        )
        val lyrics = listOf(bgA, bgB, lead)

        val at171 = resolveMiniPlayerLyricPresentation(lyrics, 171_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("Bg B", at171.primaryText)
        assertEquals("背景B译文", at171.secondaryText)

        val at172 = resolveMiniPlayerLyricPresentation(lyrics, 172_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("Lead vocal", at172.primaryText)
        assertEquals("主唱译文", at172.secondaryText)
    }
}
