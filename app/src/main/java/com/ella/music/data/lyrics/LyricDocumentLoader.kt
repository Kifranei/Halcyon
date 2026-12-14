package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.EllaLyricsParser
import com.ella.music.data.parser.LrcParser
import java.security.MessageDigest
import kotlin.math.abs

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


    /**
     * Loads inline online lyrics (e.g. `song.onlineLyrics`) directly through [load] so TTML
     * preserves dual backgrounds, Ruby, header transliterations, metadata, and offset, and
     * malformed XML/TTML never falls back to fake 3-second plain text. Optional companion
     * translation/pronunciation strings are attached onto matching document lines as ONLINE tracks.
     */
    fun loadOnlineWithCompanions(
        rawLyrics: String,
        onlineTranslation: String?,
        onlinePronunciation: String?,
        source: LyricSource,
        ignoreHeaderTags: Boolean = false
    ): LoadedLyrics? {
        if (rawLyrics.isBlank()) return null
        val detected = LyricFormatDispatcher.detect(rawLyrics)
        val baseLoaded = load(rawLyrics, source, ignoreHeaderTags)
            ?: (if (detected != LyricFormat.TTML) loadPlainTextFallback(rawLyrics, source, ignoreHeaderTags) else null)
            ?: return null
        if (!baseLoaded.document.isPlayable()) return null

        val extraTranslations = onlineTranslation
            ?.takeIf { it.isNotBlank() }
            ?.let { LrcParser.parse(it, ignoreHeaderTags).lyrics }
            .orEmpty()
        val extraPronunciations = onlinePronunciation
            ?.takeIf { it.isNotBlank() }
            ?.let { LrcParser.parse(it, ignoreHeaderTags).lyrics }
            .orEmpty()

        if (extraTranslations.isEmpty() && extraPronunciations.isEmpty()) {
            return baseLoaded
        }

        val doc = baseLoaded.document
        val offset = doc.fileOffsetMs
        val updatedLines = doc.lines.map { line ->
            val primary = line.primary ?: return@map line
            val lineStart = line.effectiveStartMs() ?: return@map line
            val displayTime = (lineStart - offset).coerceAtLeast(0L)

            val matchedTranslationLine = extraTranslations
                .minByOrNull { abs(it.timeMs - displayTime) }
                ?.takeIf { abs(it.timeMs - displayTime) <= 500L && it.text.isNotBlank() }
            val matchedPronunciationLine = extraPronunciations
                .minByOrNull { abs(it.timeMs - displayTime) }
                ?.takeIf { abs(it.timeMs - displayTime) <= 500L && (it.text.isNotBlank() || it.words.isNotEmpty() || it.pronunciationWords.isNotEmpty()) }

            val matchedTranslation = matchedTranslationLine?.text
            val newTranslations = if (matchedTranslation != null &&
                primary.translations.none { it.fullText().trim() == matchedTranslation.trim() }
            ) {
                primary.translations + CompanionTrack(
                    kind = CompanionKind.TRANSLATION,
                    origin = CompanionOrigin.ONLINE,
                    order = primary.translations.size,
                    rawText = matchedTranslation
                )
            } else {
                primary.translations
            }

            val pronWords = matchedPronunciationLine?.let { pl ->
                pl.pronunciationWords.ifEmpty { pl.words }
            }.orEmpty()
            val pronParts = pronWords.map { w ->
                TrackPart(
                    text = w.text,
                    startMs = (w.startMs + offset).coerceAtLeast(0L),
                    endMs = (w.endMs + offset).coerceAtLeast(0L)
                )
            }
            val matchedPronunciation = matchedPronunciationLine?.text?.takeIf { it.isNotBlank() }
                ?: pronParts.joinToString("") { it.text }.takeIf { it.isNotBlank() }

            val newTransliterations = if (matchedPronunciation != null &&
                primary.transliterations.none { it.fullText().trim() == matchedPronunciation.trim() }
            ) {
                primary.transliterations + CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.ONLINE,
                    order = primary.transliterations.size,
                    parts = pronParts,
                    rawText = matchedPronunciation
                )
            } else {
                primary.transliterations
            }

            if (newTranslations === primary.translations && newTransliterations === primary.transliterations) {
                line
            } else {
                line.copy(
                    primary = primary.copy(
                        translations = newTranslations,
                        transliterations = newTransliterations
                    )
                )
            }
        }

        return baseLoaded.copy(document = doc.copy(lines = updatedLines))
    }

    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
