package com.ella.music.player

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyriconBridgeTest {

    private fun hanabiStandaloneBackgroundLine(): LyricLine {
        val bgWords = listOf(
            LyricWord("あ", 235_842L, 236_400L),
            LyricWord("の", 236_400L, 236_950L),
            LyricWord("日", 236_950L, 237_600L),
            LyricWord("見", 237_600L, 238_200L),
            LyricWord("た", 238_200L, 238_800L),
            LyricWord("花", 238_800L, 239_500L),
            LyricWord("火", 239_500L, 240_200L),
            LyricWord("の", 240_200L, 240_950L),
            LyricWord("光", 240_950L, 241_820L)
        )
        return LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "",
            backgroundText = "あの日見た花火の光",
            backgroundWords = bgWords,
            backgroundTranslation = "那天见到的烟火光芒",
            backgroundStartMs = 235_842L,
            backgroundEndMs = 241_820L,
            backgroundVocal = LyricBackgroundVocal(
                text = "あの日見た花火の光",
                words = bgWords,
                pronunciation = "ano hi mita hanabi no hikari",
                translation = "那天见到的烟火光芒",
                startMs = 235_842L,
                endMs = 241_820L
            ),
            isTtml = true
        )
    }

    private fun worldsPainCombinedLine(): LyricLine {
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
            translation = "是谁曾期盼着",
            pronunciation = "dare ga nozondeta",
            backgroundText = "君を",
            backgroundWords = bgWords,
            backgroundTranslation = "将你",
            backgroundStartMs = 128_603L,
            backgroundEndMs = 129_400L,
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
    }

    @Test
    fun standaloneBackgroundLinePromotesToPrimaryWithoutMutatingSourceList() {
        val raw = hanabiStandaloneBackgroundLine()
        val sharedLyrics = listOf(raw)

        val translationLines = buildLyriconRichLines(
            lyrics = sharedLyrics,
            secondaryMode = LyriconBridge.SecondaryMode.Translation
        )
        assertEquals(1, translationLines.size)
        val rich = translationLines.single()
        assertEquals(235_842L, rich.begin)
        assertEquals(241_820L, rich.end)
        assertEquals("あの日見た花火の光", rich.text)
        assertEquals(9, rich.words?.size)
        assertEquals(235_842L, rich.words?.first()?.begin)
        assertEquals(241_820L, rich.words?.last()?.end)
        assertEquals("那天见到的烟火光芒", rich.translation)
        assertNull(rich.roma)
        assertNull(rich.secondary)
        assertNull(rich.secondaryWords)

        val pronunciationRich = buildLyriconRichLines(
            lyrics = sharedLyrics,
            secondaryMode = LyriconBridge.SecondaryMode.Pronunciation
        ).single()
        assertEquals("ano hi mita hanabi no hikari", pronunciationRich.translation)
        assertEquals("ano hi mita hanabi no hikari", pronunciationRich.roma)
        assertNull(pronunciationRich.secondary)
        assertNull(pronunciationRich.secondaryWords)

        val offRich = buildLyriconRichLines(
            lyrics = sharedLyrics,
            secondaryMode = LyriconBridge.SecondaryMode.Off
        ).single()
        assertNull(offRich.translation)
        assertNull(offRich.roma)

        // Shared source list must remain untouched.
        assertEquals("", sharedLyrics.single().text)
        assertEquals("あの日見た花火の光", sharedLyrics.single().backgroundText)
        assertEquals(9, sharedLyrics.single().backgroundWords.size)
    }

    @Test
    fun combinedLineKeepsBothLeadAndPreLeadBackgroundTracks() {
        val combined = worldsPainCombinedLine()
        val rich = buildLyriconRichLines(
            lyrics = listOf(combined),
            secondaryMode = LyriconBridge.SecondaryMode.Translation
        ).single()

        assertEquals(129_880L, rich.begin)
        assertEquals(132_646L, rich.end)
        assertEquals("誰が望んでた", rich.text)
        assertEquals(2, rich.words?.size)
        assertEquals(129_880L, rich.words?.first()?.begin)
        assertEquals("君を", rich.secondary)
        assertEquals(2, rich.secondaryWords?.size)
        assertEquals(128_603L, rich.secondaryWords?.first()?.begin)
        assertEquals(129_400L, rich.secondaryWords?.last()?.end)
        assertEquals("是谁曾期盼着", rich.translation)
    }

    @Test
    fun combinedLineWithNullLeadTranslationDoesNotLeakBackgroundTranslation() {
        val combined = worldsPainCombinedLine().copy(
            translation = null,
            backgroundTranslation = "((对你))",
            backgroundVocal = worldsPainCombinedLine().backgroundVocal?.copy(translation = "((对你))")
        )
        val rich = buildLyriconRichLines(
            lyrics = listOf(combined),
            secondaryMode = LyriconBridge.SecondaryMode.Translation
        ).single()

        assertEquals("誰が望んでた", rich.text)
        assertEquals("君を", rich.secondary)
        assertNull(rich.translation)
    }

    @Test
    fun signatureChangesWhenStandaloneBackgroundPronunciationOrTimingChanges() {
        val song = Song(1L, "花火", "Artist", "Album", 1L, 300_000L, "/music/hanabi.m4a", "hanabi.m4a")
        val base = hanabiStandaloneBackgroundLine()
        val baseSig = buildLyriconSignature(song, listOf(base), LyriconBridge.SecondaryMode.Pronunciation)

        val changedPron = base.copy(
            backgroundVocal = base.backgroundVocal!!.copy(pronunciation = "ano hi mita hanabi updated")
        )
        assertNotEquals(
            baseSig,
            buildLyriconSignature(song, listOf(changedPron), LyriconBridge.SecondaryMode.Pronunciation)
        )

        val changedTiming = base.copy(
            backgroundStartMs = 235_900L,
            backgroundEndMs = 241_900L,
            backgroundVocal = base.backgroundVocal!!.copy(startMs = 235_900L, endMs = 241_900L)
        )
        assertNotEquals(
            baseSig,
            buildLyriconSignature(song, listOf(changedTiming), LyriconBridge.SecondaryMode.Pronunciation)
        )
    }
}
