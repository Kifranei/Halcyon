package com.ella.music.viewmodel

import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
}
