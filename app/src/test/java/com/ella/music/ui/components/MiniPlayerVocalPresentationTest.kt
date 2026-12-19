package com.ella.music.ui.components

import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerVocalPresentationTest {
    @Test
    fun secondVocalAlignsRightAndBackingTextReplacesTranslation() {
        val line = LyricLine(0, "Lead", translation = "Translation", agent = "v2", backgroundText = "Harmony")
        assertTrue(miniPlayerAlignEnd(line.agent))
        assertEquals("Harmony", miniPlayerBackingText(line) ?: line.translation)
        assertFalse(miniPlayerAlignEnd("v1"))
        assertFalse(miniPlayerAlignEnd(null))
    }

    @Test
    fun emptyOrMusicalBackingLayerKeepsOrdinarySecondaryText() {
        assertNull(miniPlayerBackingText(LyricLine(0, "Lead", backgroundText = "♪ …")))
        assertNull(miniPlayerBackingText(null))
    }

    @Test
    fun standaloneBackgroundVocalStaysPrimaryWithoutDuplicatingOrSweepingSecondary() {
        val bgWords = listOf(
            LyricWord("君を", 235_842L, 238_000L),
            LyricWord("想う", 238_000L, 241_820L)
        )
        val lyrics = listOf(
            LyricLine(
                timeMs = 230_000L,
                endMs = 234_782L,
                text = "Lead before",
                translation = "主唱译文",
                isTtml = true
            ),
            LyricLine(
                timeMs = 235_842L,
                endMs = 241_820L,
                text = "",
                backgroundText = "君を想う",
                backgroundWords = bgWords,
                backgroundStartMs = 235_842L,
                backgroundEndMs = 241_820L,
                backgroundTranslation = "思念着你",
                pronunciation = "kimi wo omou",
                backgroundVocal = LyricBackgroundVocal(
                    text = "君を想う",
                    words = bgWords,
                    pronunciation = "kimi wo omou",
                    translation = "思念着你",
                    startMs = 235_842L,
                    endMs = 241_820L
                ),
                isTtml = true
            )
        )

        val off = resolveMiniPlayerLyricPresentation(lyrics, 236_300L, SettingsManager.LYRIC_SECONDARY_OFF)
        assertEquals("君を想う", off.primaryText)
        assertNull(off.secondaryText)
        assertEquals(235_842L, off.timing?.lineStartMs)
        assertEquals(241_820L, off.timing?.lineEndMs)
        assertEquals(bgWords, off.timing?.words)
        assertNull(off.timing?.backgroundText)
        assertTrue(off.timing?.backgroundWords.orEmpty().isEmpty())

        val translation = resolveMiniPlayerLyricPresentation(lyrics, 236_300L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("君を想う", translation.primaryText)
        assertEquals("思念着你", translation.secondaryText)
        assertNull(translation.timing?.backgroundText)
        assertTrue(translation.timing?.backgroundWords.orEmpty().isEmpty())

        val pronunciation = resolveMiniPlayerLyricPresentation(lyrics, 236_300L, SettingsManager.LYRIC_SECONDARY_PRONUNCIATION)
        assertEquals("君を想う", pronunciation.primaryText)
        assertEquals("kimi wo omou", pronunciation.secondaryText)
        assertNull(pronunciation.timing?.backgroundText)
        assertTrue(pronunciation.timing?.backgroundWords.orEmpty().isEmpty())
    }

    @Test
    fun preLeadBackgroundTransitionsCleanlyToPrimaryVocal() {
        val bgWords = listOf(LyricWord("君を", 128_603L, 129_400L))
        val leadWords = listOf(LyricWord("ただ抱きしめていたくて", 129_880L, 132_646L))
        val combined = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "ただ抱きしめていたくて",
            words = leadWords,
            translation = "只是想紧抱着你",
            pronunciation = "tada dakishimete itakute",
            backgroundText = "君を",
            backgroundWords = bgWords,
            backgroundStartMs = 128_603L,
            backgroundEndMs = 129_400L,
            backgroundTranslation = "将你",
            backgroundBeforePrimary = true,
            backgroundVocal = LyricBackgroundVocal(
                text = "君を",
                words = bgWords,
                pronunciation = "kimi wo",
                translation = "将你",
                startMs = 128_603L,
                endMs = 129_400L
            ),
            isTtml = true
        )
        val lyrics = listOf(combined)

        val duringBg = resolveMiniPlayerLyricPresentation(lyrics, 129_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("君を", duringBg.primaryText)
        assertEquals("将你", duringBg.secondaryText)
        assertEquals(128_603L, duringBg.timing?.lineStartMs)
        assertEquals(129_400L, duringBg.timing?.lineEndMs)
        assertEquals(bgWords, duringBg.timing?.words)
        assertNull(duringBg.timing?.backgroundText)
        assertTrue(duringBg.timing?.backgroundWords.orEmpty().isEmpty())

        val duringLead = resolveMiniPlayerLyricPresentation(lyrics, 130_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("ただ抱きしめていたくて", duringLead.primaryText)
        assertEquals("只是想紧抱着你", duringLead.secondaryText)
        assertEquals(129_880L, duringLead.timing?.lineStartMs)
        assertEquals(132_646L, duringLead.timing?.lineEndMs)
        assertEquals(leadWords, duringLead.timing?.words)
        assertNull(duringLead.timing?.backgroundText)
        assertTrue(duringLead.timing?.backgroundWords.orEmpty().isEmpty())
    }

    @Test
    fun overlappingAndTrailingBackgroundFollowsUpstreamMiniPlayerRule() {
        val leadWords = listOf(LyricWord("Lead line", 10_000L, 14_000L))
        val bgWords = listOf(LyricWord("Echo", 11_500L, 15_500L))
        val combined = LyricLine(
            timeMs = 10_000L,
            endMs = 14_000L,
            text = "Lead line",
            words = leadWords,
            translation = "主唱翻译",
            pronunciation = "lead romaji",
            backgroundText = "Echo",
            backgroundWords = bgWords,
            backgroundStartMs = 11_500L,
            backgroundEndMs = 15_500L,
            backgroundTranslation = "伴唱翻译",
            backgroundVocal = LyricBackgroundVocal(
                text = "Echo",
                words = bgWords,
                pronunciation = "echo romaji",
                translation = "伴唱翻译",
                startMs = 11_500L,
                endMs = 15_500L
            ),
            isTtml = true
        )
        val lyrics = listOf(combined)

        // Before backing vocal starts: normal secondary preference, no background sweep
        val beforeBg = resolveMiniPlayerLyricPresentation(lyrics, 10_500L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("Lead line", beforeBg.primaryText)
        assertEquals("主唱翻译", beforeBg.secondaryText)
        assertNull(beforeBg.timing?.backgroundText)
        assertTrue(beforeBg.timing?.backgroundWords.orEmpty().isEmpty())

        // During overlap: backing vocal overrides OFF / TRANSLATION / PRONUNCIATION with independent word timing
        for (mode in listOf(
            SettingsManager.LYRIC_SECONDARY_OFF,
            SettingsManager.LYRIC_SECONDARY_TRANSLATION,
            SettingsManager.LYRIC_SECONDARY_PRONUNCIATION
        )) {
            val overlap = resolveMiniPlayerLyricPresentation(lyrics, 12_000L, mode)
            assertEquals("Lead line", overlap.primaryText)
            assertEquals("Echo", overlap.secondaryText)
            assertEquals("Echo", overlap.timing?.backgroundText)
            assertEquals(bgWords, overlap.timing?.backgroundWords)
        }

        // Trailing tail after lead finishes: backing vocal takes primary row and clears backgroundText
        val tail = resolveMiniPlayerLyricPresentation(lyrics, 14_500L, SettingsManager.LYRIC_SECONDARY_PRONUNCIATION)
        assertEquals("Echo", tail.primaryText)
        assertEquals("echo romaji", tail.secondaryText)
        assertEquals(11_500L, tail.timing?.lineStartMs)
        assertEquals(15_500L, tail.timing?.lineEndMs)
        assertEquals(bgWords, tail.timing?.words)
        assertNull(tail.timing?.backgroundText)
        assertTrue(tail.timing?.backgroundWords.orEmpty().isEmpty())
    }

    @Test
    fun overlappingBackgroundStopsAfterEndingWhileLeadContinues() {
        val leadWords = listOf(LyricWord("Long lead", 10_000L, 16_000L))
        val bgWords = listOf(LyricWord("Short bg", 11_000L, 13_000L))
        val combined = LyricLine(
            timeMs = 10_000L,
            endMs = 16_000L,
            text = "Long lead",
            words = leadWords,
            translation = "长主唱译文",
            backgroundText = "Short bg",
            backgroundWords = bgWords,
            backgroundStartMs = 11_000L,
            backgroundEndMs = 13_000L,
            isTtml = true
        )
        val afterBg = resolveMiniPlayerLyricPresentation(
            listOf(combined),
            14_000L,
            SettingsManager.LYRIC_SECONDARY_TRANSLATION
        )
        assertEquals("Long lead", afterBg.primaryText)
        assertEquals("长主唱译文", afterBg.secondaryText)
        assertNull(afterBg.timing?.backgroundText)
        assertTrue(afterBg.timing?.backgroundWords.orEmpty().isEmpty())
    }

    @Test
    fun splitMultiBackgroundPicksSingleCompactPrimaryThenSwitchesToLead() {
        val bgA = LyricLine(
            timeMs = 169_900L,
            endMs = 173_000L,
            text = "",
            backgroundText = "Bg A",
            backgroundStartMs = 169_900L,
            backgroundEndMs = 173_000L,
            backgroundTranslation = "背景A译文",
            isTtml = true
        )
        val bgB = LyricLine(
            timeMs = 170_791L,
            endMs = 173_400L,
            text = "",
            backgroundText = "Bg B",
            backgroundStartMs = 170_791L,
            backgroundEndMs = 173_400L,
            backgroundTranslation = "背景B译文",
            isTtml = true
        )
        val lead = LyricLine(
            timeMs = 171_640L,
            endMs = 176_861L,
            text = "Lead vocal",
            translation = "主唱译文",
            isTtml = true
        )
        val lyrics = listOf(bgA, bgB, lead)

        // 171.0s: both bgA and bgB active -> picks latest started bgB as compact primary
        val at171 = resolveMiniPlayerLyricPresentation(lyrics, 171_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("Bg B", at171.primaryText)
        assertEquals("背景B译文", at171.secondaryText)
        assertNull(at171.timing?.backgroundText)

        // 172.0s: lead joins -> lead takes primary, split bg lines are NOT re-attached as secondary
        val at172 = resolveMiniPlayerLyricPresentation(lyrics, 172_000L, SettingsManager.LYRIC_SECONDARY_TRANSLATION)
        assertEquals("Lead vocal", at172.primaryText)
        assertEquals("主唱译文", at172.secondaryText)
        assertNull(at172.timing?.backgroundText)
    }
}
