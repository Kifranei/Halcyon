package com.ella.music.viewmodel

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerLyricPayloadTest {

    @Test
    fun backgroundOnlyLineFallsBackToBackgroundText() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "",
                backgroundText = "Echo harmony",
                backgroundTranslation = "和声翻译",
                backgroundVocal = LyricBackgroundVocal(
                    text = "Echo harmony",
                    translation = "和声翻译",
                    pronunciation = "eko",
                    startMs = 1_000L,
                    endMs = 3_000L
                ),
                isTtml = true
            )
        )

        val transPayload = lines.lyricPayloadAt(0, includeTranslation = true, includePronunciation = false)
        assertEquals("Echo harmony" to "和声翻译", transPayload)

        val pronPayload = lines.lyricPayloadAt(0, includeTranslation = false, includePronunciation = true)
        assertEquals("Echo harmony" to "eko", pronPayload)
    }

    @Test
    fun explicitTtmlDoesNotSwapCjkPrimaryWithEnglishTranslation() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "この歌だけ",
                translation = "Only this song",
                isTtml = true
            )
        )

        val payload = lines.lyricPayloadAt(0, includeTranslation = true, includePronunciation = false)
        assertNotNull(payload)
        assertEquals("この歌だけ", payload?.first)
        assertEquals("Only this song", payload?.second)
    }

    @Test
    fun explicitRubyIsNeverMixedIntoCompactSecondaryPayload() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "花火",
                words = listOf(
                    LyricWord("花火", 1_000L, 2_000L, ruby = listOf(LyricRubyPart("はなび", 1_000L, 2_000L)))
                ),
                hasExplicitRuby = true,
                pronunciation = null,
                translation = "烟花",
                isTtml = true
            )
        )

        assertEquals("花火" to null, lines.lyricPayloadAt(0, includeTranslation = false, includePronunciation = true))
        assertEquals("花火" to "烟花", lines.lyricPayloadAt(0, includeTranslation = true, includePronunciation = false))
    }

    @Test
    fun compactPayloadEmitsBackgroundFirstThenPrimaryWhenLeadingBackgroundTransitionsToPrimary() {
        val bgVocal = LyricBackgroundVocal(
            text = "Bg intro",
            words = listOf(LyricWord("Bg intro", 1_000L, 2_500L)),
            pronunciation = "bg-pron",
            translation = "背景译文",
            startMs = 1_000L,
            endMs = 2_500L
        )
        val combined = LyricLine(
            timeMs = 3_000L,
            text = "Lead vocal",
            words = listOf(LyricWord("Lead vocal", 3_000L, 5_000L)),
            pronunciation = "lead-pron",
            translation = "主唱译文",
            backgroundText = bgVocal.text,
            backgroundWords = bgVocal.words,
            backgroundTranslation = bgVocal.translation,
            backgroundStartMs = bgVocal.startMs,
            backgroundEndMs = bgVocal.endMs,
            backgroundBeforePrimary = true,
            backgroundVocal = bgVocal,
            endMs = 5_000L,
            isTtml = true
        )
        val lines = listOf(combined)

        val bgTarget = compactLyricIndexAt(1_500L, lines)
        assertEquals(CompactVocalRole.BACKGROUND, bgTarget.vocalRole)
        assertEquals(
            "Bg intro" to "背景译文",
            lines.bluetoothPayloadAt(bgTarget.index, includeTranslation = true, includePronunciation = false, vocalRole = bgTarget.vocalRole)
        )
        assertEquals(
            "Bg intro" to "bg-pron",
            lines.bluetoothPayloadAt(bgTarget.index, includeTranslation = false, includePronunciation = true, vocalRole = bgTarget.vocalRole)
        )
        val projectedBg = combined.resolveForCompactVocalRole(bgTarget.vocalRole)
        assertEquals("Bg intro", projectedBg.text)
        assertEquals("背景译文", projectedBg.translation)
        assertEquals(1_000L, projectedBg.timeMs)
        assertEquals(2_500L, projectedBg.endMs)

        val primaryTarget = compactLyricIndexAt(3_500L, lines)
        assertEquals(CompactVocalRole.PRIMARY, primaryTarget.vocalRole)
        assertEquals(
            "Lead vocal" to "主唱译文",
            lines.bluetoothPayloadAt(primaryTarget.index, includeTranslation = true, includePronunciation = false, vocalRole = primaryTarget.vocalRole)
        )
        assertEquals(
            "Lead vocal" to "lead-pron",
            lines.bluetoothPayloadAt(primaryTarget.index, includeTranslation = false, includePronunciation = true, vocalRole = primaryTarget.vocalRole)
        )
        val projectedPrimary = combined.resolveForCompactVocalRole(primaryTarget.vocalRole)
        assertEquals("Lead vocal", projectedPrimary.text)
        assertEquals("主唱译文", projectedPrimary.translation)
        assertEquals(3_000L, projectedPrimary.timeMs)
        assertEquals(5_000L, projectedPrimary.endMs)
    }

    @Test
    fun primaryBranchDoesNotLeakBackgroundTranslationAndFallsBackOnlyForStandaloneBackground() {
        val combinedWithoutLeadTranslation = LyricLine(
            timeMs = 3_000L,
            text = "Lead vocal",
            translation = null,
            backgroundText = "Bg vocal",
            backgroundTranslation = "伴唱译文",
            backgroundVocal = LyricBackgroundVocal(
                text = "Bg vocal",
                translation = "伴唱译文",
                startMs = 2_000L,
                endMs = 2_800L
            ),
            isTtml = true
        )
        assertEquals(
            "Lead vocal" to null,
            listOf(combinedWithoutLeadTranslation).lyricPayloadAt(
                index = 0,
                includeTranslation = true,
                includePronunciation = false,
                vocalRole = CompactVocalRole.PRIMARY
            )
        )

        val standaloneBackgroundLegacyFieldOnly = LyricLine(
            timeMs = 4_000L,
            text = "",
            translation = null,
            backgroundText = "Solo bg",
            backgroundTranslation = "独立伴唱译文",
            backgroundVocal = null,
            isTtml = true
        )
        assertEquals(
            "Solo bg" to "独立伴唱译文",
            listOf(standaloneBackgroundLegacyFieldOnly).lyricPayloadAt(
                index = 0,
                includeTranslation = true,
                includePronunciation = false,
                vocalRole = CompactVocalRole.PRIMARY
            )
        )
    }

    @Test
    fun resolveForCompactVocalRolePreservesNullEndMsWhenBackgroundHasNoExplicitEnd() {
        val noExplicitEnd = LyricLine(
            timeMs = 4_000L,
            text = "",
            backgroundText = "Solo bg",
            backgroundTranslation = "独立伴唱译文",
            endMs = null,
            isTtml = true
        )
        val resolved = noExplicitEnd.resolveForCompactVocalRole(CompactVocalRole.BACKGROUND)
        assertEquals("Solo bg", resolved.text)
        assertEquals("独立伴唱译文", resolved.translation)
        assertNull(resolved.endMs)
    }
}
