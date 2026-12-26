package com.ella.music.player

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyriconBridgeTest {

    private fun hanabiStandaloneBackgroundLine(): LyricLine {
        val bgParts = listOf(
            TimedTextPart(0, 1, "あ", 235_842L, 236_400L, 235_842L, 236_400L),
            TimedTextPart(1, 2, "の", 236_400L, 236_950L, 236_400L, 236_950L),
            TimedTextPart(2, 3, "日", 236_950L, 237_600L, 236_950L, 237_600L),
            TimedTextPart(3, 4, "見", 237_600L, 238_200L, 237_600L, 238_200L),
            TimedTextPart(4, 5, "た", 238_200L, 238_800L, 238_200L, 238_800L),
            TimedTextPart(5, 6, "花", 238_800L, 239_500L, 238_800L, 239_500L),
            TimedTextPart(6, 7, "火", 239_500L, 240_200L, 239_500L, 240_200L),
            TimedTextPart(7, 8, "の", 240_200L, 240_950L, 240_200L, 240_950L),
            TimedTextPart(8, 9, "光", 240_950L, 241_820L, 240_950L, 241_820L)
        )
        return LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "あの日見た花火の光",
            parts = bgParts,
            translationTrack = SelectedCompanionTrack(text = "那天见到的烟火光芒"),
            pronunciationTrack = SelectedCompanionTrack(text = "ano hi mita hanabi no hikari"),
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
    }

    private fun worldsPainLeadLine(): LyricLine {
        val leadParts = listOf(
            TimedTextPart(0, 2, "誰が", 129_880L, 130_900L, 129_880L, 130_900L),
            TimedTextPart(2, 6, "望んでた", 130_900L, 132_646L, 130_900L, 132_646L)
        )
        return LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            parts = leadParts,
            translationTrack = SelectedCompanionTrack(text = "是谁曾期盼着"),
            pronunciationTrack = SelectedCompanionTrack(text = "dare ga nozondeta"),
            role = VocalRole.PRIMARY,
            groupId = "g0",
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
        assertEquals("あの日見た花火の光", sharedLyrics.single().text)
        assertEquals(9, sharedLyrics.single().parts.size)
    }

    @Test
    fun leadLineWithoutTranslationDoesNotEmitTranslation() {
        val lead = worldsPainLeadLine().copy(translationTrack = null)
        val rich = buildLyriconRichLines(
            lyrics = listOf(lead),
            secondaryMode = LyriconBridge.SecondaryMode.Translation
        ).single()

        assertEquals("誰が望んでた", rich.text)
        assertNull(rich.translation)
    }

    @Test
    fun signatureChangesWhenStandaloneBackgroundPronunciationOrTimingChanges() {
        val song = Song(1L, "花火", "Artist", "Album", 1L, 300_000L, "/music/hanabi.m4a", "hanabi.m4a")
        val base = hanabiStandaloneBackgroundLine()
        val baseSig = buildLyriconSignature(song, listOf(base), LyriconBridge.SecondaryMode.Pronunciation)

        val changedPron = base.copy(
            pronunciationTrack = SelectedCompanionTrack(text = "ano hi mita hanabi updated")
        )
        assertNotEquals(
            baseSig,
            buildLyriconSignature(song, listOf(changedPron), LyriconBridge.SecondaryMode.Pronunciation)
        )

        val changedTiming = base.copy(
            timeMs = 235_900L,
            endMs = 241_900L
        )
        assertNotEquals(
            baseSig,
            buildLyriconSignature(song, listOf(changedTiming), LyriconBridge.SecondaryMode.Pronunciation)
        )
    }
}
