package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.EllaLyricsParser
import com.ella.music.data.parser.LrcParser
import java.security.MessageDigest

/**
 * Pure-Kotlin unified loader converting raw lyric text + provenance into [LoadedLyrics].
 *
 * - TTML candidates are read exclusively by [TtmlReader] and never fall back to HTML/plain text.
 * - Non-TTML formats dispatch via [LyricFormatDispatcher] -> [LrcParser.parse] -> [LegacyLyricsAdapter].
 */
internal object LyricDocumentLoader {

    fun load(
        rawContent: String,
        source: LyricSource,
        ignoreHeaderTags: Boolean = false
    ): LoadedLyrics? {
        if (rawContent.isBlank()) return null
        val format = LyricFormatDispatcher.detect(rawContent)
        if (format == LyricFormat.TTML) {
            return TtmlReader.read(rawContent, source)
        }
        val parsed = LrcParser.parse(rawContent, ignoreHeaderTags)
        if (parsed.lyrics.isEmpty()) return null
        return LegacyLyricsAdapter.fromLegacyResult(
            result = parsed,
            format = format,
            source = source
        )
    }

    /**
     * Fallback for untimed plain-text lyrics (e.g., plain embedded USLT/UNSYNCEDLYRICS or online
     * plain lyrics) when timed parsing yields no lines. Never invoked for XML/TTML candidates.
     */
    fun loadPlainTextFallback(
        rawContent: String,
        source: LyricSource,
        ignoreHeaderTags: Boolean = false
    ): LoadedLyrics? {
        if (rawContent.isBlank()) return null
        if (LyricFormatDispatcher.detect(rawContent) == LyricFormat.TTML) return null
        val lines = mutableListOf<DocumentLine>()
        var timeOffset = 0L
        rawContent.lines().forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty() && (!ignoreHeaderTags || !EllaLyricsParser.isIgnorableRawLyricLine(trimmed))) {
                lines += DocumentLine(
                    id = "plain-$idx",
                    startMs = timeOffset,
                    primary = Vocal(
                        id = "plain-v-$idx",
                        startMs = timeOffset,
                        units = listOf(TextUnit(text = trimmed, hasExplicitTiming = false)),
                        isTimingEstimated = true
                    )
                )
                timeOffset += 3000L
            }
        }
        if (lines.isEmpty()) return null
        return LoadedLyrics(
            document = LyricDocument(
                sourceFormat = LyricFormat.PLAIN_TEXT,
                timingKind = LyricTimingKind.NONE,
                lines = lines,
                isSynthesizedFromAdapter = true
            ),
            source = source,
            findings = listOf(
                ReadFinding(
                    code = ReadFindingCode.ESTIMATED_TIMING,
                    detail = "Plain text fallback with estimated 3s line intervals",
                    blocksInPlaceOverwrite = true
                )
            )
        )
    }

    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
