package com.ella.music.viewmodel

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.toTimedTextParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerLyricPayloadTest {

    @Test
    fun backgroundLineEmitsItsOwnTextTranslationAndPronunciation() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                endMs = 3_000L,
                text = "Echo harmony",
                translationTrack = SelectedCompanionTrack(text = "和声翻译"),
                pronunciationTrack = SelectedCompanionTrack(text = "eko"),
                role = VocalRole.BACKGROUND,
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
                translationTrack = SelectedCompanionTrack(text = "Only this song"),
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
                parts = listOf(
                    LyricWord("花火", 1_000L, 2_000L, ruby = listOf(LyricRubyPart("はなび", 1_000L, 2_000L)))
                ).toTimedTextParts(),
                hasExplicitRuby = true,
                pronunciationTrack = null,
                translationTrack = SelectedCompanionTrack(text = "烟花"),
                isTtml = true
            )
        )

        assertEquals("花火" to null, lines.lyricPayloadAt(0, includeTranslation = false, includePronunciation = true))
        assertEquals("花火" to "烟花", lines.lyricPayloadAt(0, includeTranslation = true, includePronunciation = false))
    }

    @Test
    fun compactPayloadEmitsBackgroundFirstThenPrimaryWhenLeadingBackgroundTransitionsToPrimary() {
        val bg = LyricLine(
            timeMs = 1_000L,
            endMs = 2_500L,
            text = "Bg intro",
            parts = listOf(LyricWord("Bg intro", 1_000L, 2_500L)).toTimedTextParts(),
            pronunciationTrack = SelectedCompanionTrack(text = "bg-pron"),
            translationTrack = SelectedCompanionTrack(text = "背景译文"),
            role = VocalRole.BACKGROUND,
            groupId = "g0",
            isTtml = true
        )
        val primary = LyricLine(
            timeMs = 3_000L,
            endMs = 5_000L,
            text = "Lead vocal",
            parts = listOf(LyricWord("Lead vocal", 3_000L, 5_000L)).toTimedTextParts(),
            pronunciationTrack = SelectedCompanionTrack(text = "lead-pron"),
            translationTrack = SelectedCompanionTrack(text = "主唱译文"),
            role = VocalRole.PRIMARY,
            groupId = "g0",
            isTtml = true
        )
        val lines = listOf(bg, primary)

        val bgTarget = compactLyricIndexAt(1_500L, lines)
        assertEquals(0, bgTarget.index)
        assertEquals(CompactVocalRole.BACKGROUND, bgTarget.vocalRole)
        assertEquals(
            "Bg intro" to "背景译文",
            lines.bluetoothPayloadAt(bgTarget.index, includeTranslation = true, includePronunciation = false, vocalRole = bgTarget.vocalRole)
        )
        assertEquals(
            "Bg intro" to "bg-pron",
            lines.bluetoothPayloadAt(bgTarget.index, includeTranslation = false, includePronunciation = true, vocalRole = bgTarget.vocalRole)
        )

        val primaryTarget = compactLyricIndexAt(3_500L, lines)
        assertEquals(1, primaryTarget.index)
        assertEquals(CompactVocalRole.PRIMARY, primaryTarget.vocalRole)
        assertEquals(
            "Lead vocal" to "主唱译文",
            lines.bluetoothPayloadAt(primaryTarget.index, includeTranslation = true, includePronunciation = false, vocalRole = primaryTarget.vocalRole)
        )
        assertEquals(
            "Lead vocal" to "lead-pron",
            lines.bluetoothPayloadAt(primaryTarget.index, includeTranslation = false, includePronunciation = true, vocalRole = primaryTarget.vocalRole)
        )
    }

    @Test
    fun primaryWithoutTranslationDoesNotLeakAndBackgroundPreservesNullEndMs() {
        val leadWithoutTranslation = LyricLine(
            timeMs = 3_000L,
            text = "Lead vocal",
            translationTrack = null,
            role = VocalRole.PRIMARY,
            isTtml = true
        )
        assertEquals(
            "Lead vocal" to null,
            listOf(leadWithoutTranslation).lyricPayloadAt(
                index = 0,
                includeTranslation = true,
                includePronunciation = false,
                vocalRole = CompactVocalRole.PRIMARY
            )
        )

        val noExplicitEnd = LyricLine(
            timeMs = 4_000L,
            text = "Solo bg",
            translationTrack = SelectedCompanionTrack(text = "独立伴唱译文"),
            sourceEndMs = null,
            inferredEnd = true,
            role = VocalRole.BACKGROUND,
            isTtml = true
        )
        val resolved = noExplicitEnd.resolveForCompactVocalRole(CompactVocalRole.BACKGROUND)
        assertEquals("Solo bg", resolved.text)
        assertEquals("独立伴唱译文", resolved.translation)
        assertNull(resolved.sourceEndMs)
    }
}
