package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.viewmodel.CompactVocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalLyricProjectionTest {

    @Test
    fun standaloneBackgroundLinePromotesToPrimaryWithNullSecondary() {
        val bgWords = listOf(
            LyricWord("あの日", 235_842L, 238_000L),
            LyricWord("見た花火", 238_000L, 241_820L)
        )
        val pronWords = listOf(
            LyricWord("ano hi", 235_842L, 238_000L),
            LyricWord("mita hanabi", 238_000L, 241_820L)
        )
        val standalone = LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "",
            backgroundText = "あの日見た花火",
            backgroundWords = bgWords,
            backgroundTranslation = "那天见到的烟火",
            backgroundStartMs = 235_842L,
            backgroundEndMs = 241_820L,
            backgroundVocal = LyricBackgroundVocal(
                text = "あの日見た花火",
                words = bgWords,
                pronunciation = "ano hi mita hanabi",
                pronunciationWords = pronWords,
                translation = "那天见到的烟火",
                startMs = 235_842L,
                endMs = 241_820L
            ),
            isTtml = true
        )

        val projected = standalone.toExternalLyricLine()
        assertNotNull(projected)
        projected!!
        assertNull(projected.secondary)
        assertEquals("あの日見た花火", projected.primary.text)
        assertEquals(bgWords, projected.primary.words)
        assertEquals(235_842L, projected.primary.startMs)
        assertEquals(241_820L, projected.primary.endMs)
        assertEquals(241_820L - 235_842L, projected.primary.durationMs)
        assertEquals("那天见到的烟火", projected.primary.translation)
        assertEquals("ano hi mita hanabi", projected.primary.pronunciation)
        assertEquals(pronWords, projected.primary.pronunciationWords)
    }

    @Test
    fun combinedLineSeparatesPrimaryAndSecondaryWithoutTranslationLeakOrSharedTiming() {
        val leadWords = listOf(
            LyricWord("誰が", 129_880L, 130_900L),
            LyricWord("望んでた", 130_900L, 132_646L)
        )
        val bgWords = listOf(
            LyricWord("君", 128_603L, 129_020L),
            LyricWord("を", 129_020L, 129_400L)
        )
        val combined = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            words = leadWords,
            translation = null,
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

        val projected = combined.toExternalLyricLine()!!
        assertEquals("誰が望んでた", projected.primary.text)
        assertEquals(129_880L, projected.primary.startMs)
        assertEquals(132_646L, projected.primary.endMs)
        assertNull(projected.primary.translation)
        assertEquals("dare ga nozondeta", projected.primary.pronunciation)

        val secondary = projected.secondary!!
        assertEquals("君を", secondary.text)
        assertEquals(128_603L, secondary.startMs)
        assertEquals(129_400L, secondary.endMs)
        assertEquals(bgWords, secondary.words)
        assertEquals("((对你))", secondary.translation)
        assertEquals("kimi wo", secondary.pronunciation)

        val primaryTrack = combined.toExternalVocalTrack(CompactVocalRole.PRIMARY)!!
        assertEquals("誰が望んでた", primaryTrack.text)
        assertEquals(129_880L, primaryTrack.startMs)
        assertEquals(132_646L, primaryTrack.endMs)
        assertNull(primaryTrack.translation)
        assertEquals("dare ga nozondeta", primaryTrack.pronunciation)

        val bgTrack = combined.toExternalVocalTrack(CompactVocalRole.BACKGROUND)!!
        assertEquals("君を", bgTrack.text)
        assertEquals(128_603L, bgTrack.startMs)
        assertEquals(129_400L, bgTrack.endMs)
        assertEquals("((对你))", bgTrack.translation)
        assertEquals("kimi wo", bgTrack.pronunciation)
    }

    @Test
    fun wordsWithLineSpacingPreservesSpacesBetweenAndAfterWords() {
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 3_000L,
            text = "Hello   world!",
            words = listOf(
                LyricWord("Hello", 1_000L, 1_500L),
                LyricWord("world", 1_500L, 2_500L)
            )
        )

        val spaced = line.toExternalLyricLine()!!.primary.wordsWithLineSpacing()
        assertEquals(listOf("Hello   ", "world!"), spaced.map { it.text })
    }
}
