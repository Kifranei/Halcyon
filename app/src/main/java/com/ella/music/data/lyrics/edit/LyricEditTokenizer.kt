package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import java.util.Locale

internal object LyricEditTokenizer {

    /**
     * Splits lyric text into word/character cells while keeping trailing spaces attached to
     * non-CJK tokens so concatenating all cells reproduces the original text verbatim.
     */
    fun tokenize(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val tokens = mutableListOf<String>()
        val buffer = StringBuilder()

        fun flush() {
            if (buffer.isNotEmpty()) {
                tokens += buffer.toString()
                buffer.clear()
            }
        }

        for (char in text) {
            when {
                char.isWhitespace() -> {
                    buffer.append(char)
                    flush()
                }
                isCjkScript(char) -> {
                    flush()
                    tokens += char.toString()
                }
                else -> buffer.append(char)
            }
        }
        flush()
        return tokens
    }

    fun generateTimedUnits(text: String, startMs: Long, endMs: Long): List<TextUnit> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return emptyList()
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + tokens.size)
        val span = (safeEnd - safeStart).toDouble() / tokens.size
        return tokens.mapIndexed { index, token ->
            val wordStart = (safeStart + span * index).toLong()
            val wordEnd = if (index == tokens.lastIndex) {
                safeEnd
            } else {
                (safeStart + span * (index + 1)).toLong()
            }.coerceAtLeast(wordStart + 1L)
            TextUnit(
                text = token,
                startMs = wordStart,
                endMs = wordEnd,
                hasExplicitTiming = true
            )
        }
    }

    /**
     * Strips synthetic 3-second estimated timestamps from plain-text fallback documents before
     * entering an edit session. This ensures timing a line at 0ms / 3000ms is treated as a real
     * edit rather than falsely matching the synthetic baseline in [LyricDocumentSemantics].
     */
    fun prepareForEditing(loaded: LoadedLyrics): LoadedLyrics {
        val hasEstimated = loaded.document.lines.any { line ->
            line.primary?.isTimingEstimated == true || line.backgrounds.any { it.isTimingEstimated }
        }
        if (!hasEstimated) return loaded

        val cleanedLines = loaded.document.lines.map { line ->
            val primary = line.primary?.let { vocal ->
                if (!vocal.isTimingEstimated) vocal else clearEstimatedTiming(vocal)
            }
            val backgrounds = line.backgrounds.map { bg ->
                if (!bg.isTimingEstimated) bg else clearEstimatedTiming(bg)
            }
            val primaryWasEstimated = line.primary?.isTimingEstimated == true
            val allBgEstimated = line.backgrounds.isEmpty() || line.backgrounds.all { it.isTimingEstimated }
            if (primaryWasEstimated && allBgEstimated) {
                line.copy(
                    startMs = null,
                    endMs = null,
                    primary = primary,
                    backgrounds = backgrounds
                )
            } else {
                line.copy(primary = primary, backgrounds = backgrounds)
            }
        }
        val cleanedDoc = loaded.document.copy(
            timingKind = if (cleanedLines.all { it.effectiveStartMs() == null }) {
                LyricTimingKind.NONE
            } else {
                loaded.document.timingKind
            },
            lines = cleanedLines
        )
        return loaded.copy(document = cleanedDoc)
    }

    private fun clearEstimatedTiming(vocal: Vocal): Vocal = vocal.copy(
        startMs = null,
        endMs = null,
        isTimingEstimated = false,
        units = vocal.units.map { unit ->
            unit.copy(startMs = null, endMs = null, hasExplicitTiming = false)
        }
    )

    fun formatTimingDisplay(ms: Long): String {
        val milliseconds = ms.coerceAtLeast(0L)
        val minutes = milliseconds / 60_000L
        val seconds = (milliseconds % 60_000L) / 1_000L
        val fraction = (milliseconds % 1_000L) / 10L
        return String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, fraction)
    }

    private fun isCjkScript(char: Char): Boolean {
        val script = Character.UnicodeScript.of(char.code)
        return script == Character.UnicodeScript.HAN ||
            script == Character.UnicodeScript.HIRAGANA ||
            script == Character.UnicodeScript.KATAKANA ||
            script == Character.UnicodeScript.HANGUL
    }
}
