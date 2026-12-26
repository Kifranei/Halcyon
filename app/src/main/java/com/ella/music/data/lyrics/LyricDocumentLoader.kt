package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.expandedTimingBounds

import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToLines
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
import com.ella.music.data.lyrics.formats.KrcDocumentReader
import com.ella.music.data.lyrics.formats.LyricifyDocumentReader
import com.ella.music.data.lyrics.formats.QrcDocumentReader
import com.ella.music.data.lyrics.formats.YrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.LyricTextFilters
import com.ella.music.data.parser.isIgnorableLyricText
import java.security.MessageDigest

/**
 * Pure-Kotlin unified loader converting raw lyric text + provenance into [LoadedLyrics].
 *
 * - TTML is read directly by [TtmlReader] and never falls back to HTML/plain text.
 * - LRC and ELRC are read directly by [LrcDocumentReader] on the file timeline.
 * - YRC, QRC, KRC, and Lyricify are read directly by their native [DocumentReader]s.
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
        val sanitizedRaw = rawContent.removePrefix("\uFEFF")
        if (sanitizedRaw.isBlank()) return null
        val unwrapped = LyricHtmlWrapper.unwrapIfPresent(sanitizedRaw)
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
            LyricFormat.YRC -> YrcDocumentReader.read(effectiveContent, source)
            LyricFormat.QRC -> QrcDocumentReader.read(effectiveContent, source)
            LyricFormat.KRC -> KrcDocumentReader.read(effectiveContent, source)
            LyricFormat.LYRICIFY -> LyricifyDocumentReader.read(effectiveContent, source)
            LyricFormat.PLAIN_TEXT, LyricFormat.UNKNOWN -> {
                when (val outcome = LrcDocumentReader.read(effectiveContent, source, formatHint = null)) {
                    is LrcReadOutcome.Parsed -> outcome.loaded
                    LrcReadOutcome.UnrecognizedPlainText -> null
                }
            }
        } ?: return null

        return if (unwrapped.strippedHtmlWrapper) {
            loaded.copy(document = loaded.document.expandedTimingBounds(), findings = loaded.findings + htmlWrapperStrippedFinding())
        } else {
            loaded.copy(document = loaded.document.expandedTimingBounds())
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
        val sanitizedRaw = rawContent.removePrefix("\uFEFF")
        if (sanitizedRaw.isBlank()) return null
        val unwrapped = LyricHtmlWrapper.unwrapIfPresent(sanitizedRaw)
        val effectiveContent = unwrapped.text
        if (LyricFormatDispatcher.detect(effectiveContent) == LyricFormat.TTML) return null
        if (LrcDocumentReader.read(effectiveContent, source) is LrcReadOutcome.Parsed) return null

        val lines = mutableListOf<DocumentLine>()
        var timeOffset = 0L
        effectiveContent.lines().forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty() &&
                !trimmed.isIgnorableLyricText() &&
                (!ignoreHeaderTags || (!LyricTextFilters.isIgnorableRawLyricLine(trimmed) && !LyricTextFilters.isHeaderTagLine(trimmed)))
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
                isPlainTextFallback = true
            ),
            source = source,
            findings = findings
        )
    }

    /**
     * Loads inline online lyrics (e.g. `song.onlineLyrics`) directly through [load] so TTML,
     * LRC, ELRC, YRC, QRC, KRC, and Lyricify preserve full structure, metadata, and file-timeline
     * offset, and malformed XML/TTML or timestamped symbol-only LRC never fall back to fake
     * 3-second plain text.
     *
     * Optional explicit split companion translation/pronunciation strings are parsed directly into
     * [LyricDocument]s and attached via [OnlineCompanionMatcher] on the shared offset-adjusted
     * timeline without going through any legacy projection facade.
     */
    fun loadOnlineWithCompanions(
        rawLyrics: String,
        onlineTranslation: String?,
        onlinePronunciation: String?,
        source: LyricSource,
        ignoreHeaderTags: Boolean = false,
        toleranceMs: Long = OnlineCompanionMatcher.DEFAULT_ONLINE_TOLERANCE_MS
    ): LoadedLyrics? {
        if (rawLyrics.isBlank()) return null
        val detected = LyricFormatDispatcher.detect(rawLyrics)
        val baseLoaded = load(rawLyrics, source, ignoreHeaderTags)
            ?: (if (detected != LyricFormat.TTML) loadPlainTextFallback(rawLyrics, source, ignoreHeaderTags) else null)
            ?: return null
        if (!baseLoaded.document.isPlayable(ignoreHeaderTags) ||
            projectDocumentToLines(
                document = baseLoaded.document,
                preferences = PlaybackDisplayPreferences(ignoreHeaderTags = ignoreHeaderTags)
            ).isEmpty()
        ) return null

        val translationDoc = onlineTranslation
            ?.takeIf { it.isNotBlank() }
            ?.let { load(it, source, ignoreHeaderTags)?.document }
        val pronunciationDoc = onlinePronunciation
            ?.takeIf { it.isNotBlank() }
            ?.let { load(it, source, ignoreHeaderTags)?.document }

        if (translationDoc == null && pronunciationDoc == null) {
            return baseLoaded
        }

        val attached = OnlineCompanionMatcher.attachCompanions(
            document = baseLoaded.document,
            translationDocument = translationDoc,
            pronunciationDocument = pronunciationDoc,
            toleranceMs = toleranceMs
        )
        return if (attached === baseLoaded.document) baseLoaded else baseLoaded.copy(document = attached)
    }

    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
