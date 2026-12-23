package com.ella.music.data.lyrics.display

import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.player.LyriconBridge
import com.ella.music.player.buildLiveLyricNotificationText
import com.ella.music.player.buildLyriconRichLines
import com.ella.music.viewmodel.CompactVocalRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLyricProjectionTest {

    @Test
    fun standaloneBackgroundLinePromotesToPrimaryWithNullSecondary() {
        val bgWords = listOf(
            LyricWord("あの日", 235_842L, 238_000L),
            LyricWord("見た花火", 238_000L, 241_820L)
        )
        val bgParts = listOf(
            TimedTextPart(0, 3, "あの日", 235_842L, 238_000L, 235_842L, 238_000L),
            TimedTextPart(3, 7, "見た花火", 238_000L, 241_820L, 238_000L, 241_820L)
        )
        val pronWords = listOf(
            LyricWord("ano hi", 235_842L, 238_000L),
            LyricWord("mita hanabi", 238_000L, 241_820L)
        )
        val pronParts = listOf(
            TimedTextPart(0, 6, "ano hi", 235_842L, 238_000L, 235_842L, 238_000L),
            TimedTextPart(7, 18, "mita hanabi", 238_000L, 241_820L, 238_000L, 241_820L)
        )
        val standalone = LyricLine(
            timeMs = 235_842L,
            endMs = 241_820L,
            text = "あの日見た花火",
            parts = bgParts,
            translationTrack = SelectedCompanionTrack(text = "那天见到的烟火"),
            pronunciationTrack = SelectedCompanionTrack(text = "ano hi mita hanabi", parts = pronParts),
            role = VocalRole.BACKGROUND,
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
    fun companionBackgroundSeparatesPrimaryAndSecondaryWithoutTranslationLeakOrSharedTiming() {
        val leadParts = listOf(
            TimedTextPart(0, 2, "誰が", 129_880L, 130_900L, 129_880L, 130_900L),
            TimedTextPart(2, 6, "望んでた", 130_900L, 132_646L, 130_900L, 132_646L)
        )
        val bgWords = listOf(
            LyricWord("君", 128_603L, 129_020L),
            LyricWord("を", 129_020L, 129_400L)
        )
        val bgParts = listOf(
            TimedTextPart(0, 1, "君", 128_603L, 129_020L, 128_603L, 129_020L),
            TimedTextPart(1, 2, "を", 129_020L, 129_400L, 129_020L, 129_400L)
        )
        val primary = LyricLine(
            timeMs = 129_880L,
            endMs = 132_646L,
            text = "誰が望んでた",
            parts = leadParts,
            translationTrack = null,
            pronunciationTrack = SelectedCompanionTrack(text = "dare ga nozondeta"),
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val background = LyricLine(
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

        val projected = primary.toExternalLyricLine(companionBackground = background)!!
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

        val primaryTrack = primary.toExternalVocalTrack(CompactVocalRole.PRIMARY)!!
        assertEquals("誰が望んでた", primaryTrack.text)
        assertEquals(129_880L, primaryTrack.startMs)
        assertEquals(132_646L, primaryTrack.endMs)
        assertNull(primaryTrack.translation)
        assertEquals("dare ga nozondeta", primaryTrack.pronunciation)

        val bgTrack = background.toExternalVocalTrack(CompactVocalRole.BACKGROUND)!!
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
            parts = listOf(
                TimedTextPart(0, 5, "Hello", 1_000L, 1_500L, 1_000L, 1_500L),
                TimedTextPart(8, 13, "world", 1_500L, 2_500L, 1_500L, 2_500L)
            )
        )

        val spaced = line.toExternalLyricLine()!!.primary.wordsWithLineSpacing()
        assertEquals(listOf("Hello   ", "world!"), spaced.map { it.text })
    }

    @Test
    fun staticNonBlankGapFallsBackToWholeLineAcrossExternalOutlets() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <body><div>
            <p begin="1s" end="10s"><span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span></p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        val line = prepared.lines.single()

        val track = line.toExternalVocalTrack()!!
        assertEquals("甲中乙", track.text)
        assertTrue(track.words.isEmpty())

        val richLines = buildLyriconRichLines(prepared.lines, LyriconBridge.SecondaryMode.Off)
        assertEquals(1, richLines.size)
        assertEquals("甲中乙", richLines.single().text)
        assertNull(richLines.single().words)

        val liveText = buildLiveLyricNotificationText(
            line = line,
            mode = SettingsManager.LIVE_UPDATE_LYRIC_MODE_ORIGINAL,
            positionMs = 5_500L
        )!!
        assertEquals("甲中乙", liveText.lyric)
        assertEquals("甲中乙", liveText.fullLyric)
        assertEquals("甲中乙", liveText.compactLyric)

        // Even if partial words were manually supplied for a non-whitespace gap, withLineSpacing rejects them.
        val partialWords = listOf(
            LyricWord("甲", 1_000L, 7_000L),
            LyricWord("乙", 5_000L, 10_000L)
        )
        assertTrue(partialWords.withLineSpacing("甲中乙").isEmpty())
    }

    @Test
    fun repeatedWordsAndSpacedEnglishPreserveExactSpacingAndTiming() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
            <body><div>
            <p begin="1s" end="4s"><span begin="1s" end="2s">la</span> <span begin="2s" end="3s">la</span> <span begin="3s" end="4s">la</span></p>
            <p begin="5s" end="8s"><span begin="5s" end="6s">甲</span> <span begin="6s" end="7s">甲</span> <span begin="7s" end="8s">甲</span></p>
            <p begin="9s" end="12s"><span begin="9s" end="10s">Hello</span> <span begin="10s" end="12s">world</span></p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        assertEquals(3, prepared.lines.size)

        val laWords = prepared.lines[0].toExternalVocalTrack()!!.wordsWithLineSpacing()
        assertEquals(listOf("la ", "la ", "la"), laWords.map { it.text })
        assertEquals(listOf(1_000L, 2_000L, 3_000L), laWords.map { it.startMs })
        assertEquals(listOf(2_000L, 3_000L, 4_000L), laWords.map { it.endMs })

        val cjkRepeated = prepared.lines[1].toExternalVocalTrack()!!.wordsWithLineSpacing()
        assertEquals(listOf("甲 ", "甲 ", "甲"), cjkRepeated.map { it.text })
        assertEquals(listOf(5_000L, 6_000L, 7_000L), cjkRepeated.map { it.startMs })
        assertEquals(listOf(6_000L, 7_000L, 8_000L), cjkRepeated.map { it.endMs })

        val spacedEnglish = prepared.lines[2].toExternalVocalTrack()!!.wordsWithLineSpacing()
        assertEquals(listOf("Hello ", "world"), spacedEnglish.map { it.text })
        assertEquals(listOf(9_000L, 10_000L), spacedEnglish.map { it.startMs })
        assertEquals(listOf(10_000L, 12_000L), spacedEnglish.map { it.endMs })
    }
}
