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
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.model.LyricLine
import com.ella.music.data.parser.EllaLyricsParser
import com.ella.music.data.parser.LrcParser
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.isIgnorableLyricText
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Pure-Kotlin unified loader converting raw lyric text + provenance into [LoadedLyrics].
 *
 * - TTML is read directly by [TtmlReader] and never falls back to HTML/plain text.
 * - LRC and ELRC are read directly by [LrcDocumentReader] on the file timeline (never via
 *   [LrcParser] / [LegacyLyricsAdapter]).
 * - Remaining legacy formats (YRC, QRC, KRC, Lyricify) still bridge via [LegacyLyricsAdapter]
 *   until PR 5.
 */
internal object LyricDocumentLoader {

    private fun htmlWrapperStrippedFinding(): ReadFinding = ReadFinding(
        code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
        detail = "HTML wrapper was stripped during read and cannot be restored in-place",
        blocksInPlaceOverwrite = true
    )

    fun load(
        rawContent: String,
        source: LyricSource,
        ignoreHeaderTags: Boolean = false
    ): LoadedLyrics? {
        if (rawContent.isBlank()) return null
        val unwrapped = LyricHtmlWrapper.unwrapIfPresent(rawContent)
        val effectiveContent = unwrapped.text
        val format = LyricFormatDispatcher.detect(effectiveContent)
        val loaded = when (format) {
            LyricFormat.TTML -> TtmlReader.read(effectiveContent, source)
            LyricFormat.LRC, LyricFormat.ELRC -> {
                when (val outcome = LrcDocumentReader.read(effectiveContent, source, formatHint = format)) {
                    is LrcReadOutcome.Parsed -> outcome.loaded
                    LrcReadOutcome.UnrecognizedPlainText -> null
                }
            }
            LyricFormat.YRC, LyricFormat.QRC, LyricFormat.KRC, LyricFormat.LYRICIFY -> {
                val parsed = LrcParser.parse(effectiveContent, ignoreHeaderTags)
                if (parsed.lyrics.isEmpty()) return null
                LegacyLyricsAdapter.fromLegacyResult(
                    result = parsed,
                    format = format,
                    source = source
                )
            }
            LyricFormat.PLAIN_TEXT, LyricFormat.UNKNOWN -> {
                when (val outcome = LrcDocumentReader.read(effectiveContent, source, formatHint = null)) {
                    is LrcReadOutcome.Parsed -> outcome.loaded
                    LrcReadOutcome.UnrecognizedPlainText -> null
                }
            }
        } ?: return null

        return if (unwrapped.strippedHtmlWrapper) {
            loaded.copy(findings = loaded.findings + htmlWrapperStrippedFinding())
        } else {
            loaded
        }
    }

    /**
     * Fallback for genuinely untimed plain-text lyrics (e.g., plain embedded USLT/UNSYNCEDLYRICS
     * or online plain lyrics) when timed parsing yields no lines.
     *
     * Never invoked for XML/TTML candidates or inputs with recognized LRC/ELRC timestamps
     * (such as `[00:01.00]♪` or empty `[00:01.00]` markers).
     */
    fun loadPlainTextFallback(
        rawContent: String,
        source: LyricSource,
        ignoreHeaderTags: Boolean = false
    ): LoadedLyrics? {
        if (rawContent.isBlank()) return null
        val unwrapped = LyricHtmlWrapper.unwrapIfPresent(rawContent)
        val effectiveContent = unwrapped.text
        if (LyricFormatDispatcher.detect(effectiveContent) == LyricFormat.TTML) return null
        if (LrcDocumentReader.read(effectiveContent, source) is LrcReadOutcome.Parsed) return null

        val lines = mutableListOf<DocumentLine>()
        var timeOffset = 0L
        effectiveContent.lines().forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty() &&
                !trimmed.isIgnorableLyricText() &&
                (!ignoreHeaderTags || (!EllaLyricsParser.isIgnorableRawLyricLine(trimmed) && !EllaLyricsParser.isHeaderTagLine(trimmed)))
            ) {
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
        val findings = buildList {
            add(
                ReadFinding(
                    code = ReadFindingCode.ESTIMATED_TIMING,
                    detail = "Plain text fallback with estimated 3s line intervals",
                    blocksInPlaceOverwrite = true
                )
            )
            if (unwrapped.strippedHtmlWrapper) {
                add(htmlWrapperStrippedFinding())
            }
        }
        return LoadedLyrics(
            document = LyricDocument(
                sourceFormat = LyricFormat.PLAIN_TEXT,
                timingKind = LyricTimingKind.NONE,
                lines = lines,
                isSynthesizedFromAdapter = true
            ),
            source = source,
            findings = findings
        )
    }

    /**
     * Loads inline online lyrics (e.g. `song.onlineLyrics`) directly through [load] so TTML,
     * LRC, and ELRC preserve full structure, metadata, and file-timeline offset, and malformed
     * XML/TTML or timestamped symbol-only LRC never fall back to fake 3-second plain text.
     *
     * Optional companion translation/pronunciation strings are parsed through [load] ->
     * [LegacyLyricsProjection], matched on the playback timeline, and mapped back to the main
     * document's file timeline.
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
        if (!baseLoaded.document.isPlayable(ignoreHeaderTags) ||
            LegacyLyricsProjection.toLegacyResult(baseLoaded.document, ignoreHeaderTags)?.lyrics.isNullOrEmpty()
        ) return null

        val extraTranslations = parseCompanionToPlaybackLines(onlineTranslation, source, ignoreHeaderTags)
        val extraPronunciations = parseCompanionToPlaybackLines(onlinePronunciation, source, ignoreHeaderTags)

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

            val newTransliterations = mergeOnlineTransliteration(
                existing = primary.transliterations,
                matchedText = matchedPronunciation,
                timedParts = pronParts
            )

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

    private fun parseCompanionToPlaybackLines(
        rawCompanion: String?,
        source: LyricSource,
        ignoreHeaderTags: Boolean
    ): List<LyricLine> {
        val text = rawCompanion?.takeIf { it.isNotBlank() } ?: return emptyList()
        val loaded = load(text, source, ignoreHeaderTags) ?: return emptyList()
        return LegacyLyricsProjection.toLegacyResult(loaded.document, ignoreHeaderTags)?.lyrics.orEmpty()
    }

    /**
     * Merges an online transliteration into [existing]:
     * - If an existing track has the exact same normalized text and lacks timed parts while
     *   [timedParts] carries timing, enrich that existing track in-place (preserving its original
     *   language and origin).
     * - If an existing track has the same text and already has timing (or online has none), keep it.
     * - Otherwise append a distinct [CompanionOrigin.ONLINE] track.
     */
    private fun mergeOnlineTransliteration(
        existing: List<CompanionTrack>,
        matchedText: String?,
        timedParts: List<TrackPart>
    ): List<CompanionTrack> {
        if (matchedText == null) return existing
        val normalizedIncoming = matchedText.cleanLyricText()
        val matchIdx = existing.indexOfFirst { it.fullText().cleanLyricText() == normalizedIncoming }
        if (matchIdx >= 0) {
            val current = existing[matchIdx]
            if (!current.hasTimedParts() && timedParts.any { it.startMs != null }) {
                val updated = existing.toMutableList()
                updated[matchIdx] = current.copy(
                    parts = timedParts,
                    rawText = current.rawText ?: matchedText
                )
                return updated
            }
            return existing
        }
        return existing + CompanionTrack(
            kind = CompanionKind.TRANSLITERATION,
            origin = CompanionOrigin.ONLINE,
            order = existing.size,
            parts = timedParts,
            rawText = matchedText
        )
    }

    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
