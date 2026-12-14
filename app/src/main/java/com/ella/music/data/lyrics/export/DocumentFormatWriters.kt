package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.ttml.TtmlWriter
import java.util.Locale

internal enum class ExportFormat {
    TTML,
    LRC,
    ELRC
}

internal enum class LrcTimestampPrecision {
    /** Automatically uses millisecond precision `[mm:ss.SSS]` whenever any timestamp has non-zero ms % 10. */
    AUTO,
    /** Forces 2-digit centisecond precision `[mm:ss.cc]` and reports precision/collision losses. */
    CENTISECONDS
}

/**
 * Loss categories ordered strictly by user-facing priority:
 * 1. Main or background vocal omitted
 * 2. Timing structure changed (word timing lost, rounding collision, etc.)
 * 3. Translation, Ruby, or transliteration omitted
 * 4. Singer role or language metadata omitted
 * 5. Minor timing precision rounding (ms -> centiseconds)
 */
internal enum class ExportLossCategory {
    MAIN_OR_BACKGROUND_OMITTED,
    TIMING_STRUCTURE_CHANGED,
    TRANSLATION_OR_READING_OMITTED,
    ROLE_OR_LANGUAGE_OMITTED,
    TIMING_PRECISION_ROUNDED
}

internal enum class ExportLossDetail {
    BACKGROUND_VOCALS,
    EXTRA_BACKGROUNDS,
    WORD_TIMING,
    WORD_GAPS_OR_OVERLAPS,
    ROUNDING_COLLISION,
    RUBY,
    TRANSLITERATION,
    EXTRA_TRANSLATIONS,
    AGENT_ROLE,
    COMPANION_ROLE_AMBIGUOUS,
    LANGUAGE_TAG,
    CENTISECOND_ROUNDING,
    UNREPRESENTED_SOURCE_INFO
}

internal data class ExportLossEvent(
    val category: ExportLossCategory,
    val detail: ExportLossDetail,
    val lineId: String? = null,
    val lineIndex: Int? = null,
    val timeMs: Long? = null
)

internal data class FormatWriteResult(
    val format: ExportFormat,
    val text: String,
    val losses: List<ExportLossEvent>,
    val emittedLineCount: Int
)

/**
 * Pure-Kotlin document writers for TTML, LRC, and ELRC.
 *
 * Each writer computes its exact emitted content AND its actual loss events in a single pass,
 * guaranteeing that the loss report matches the emitted text 1-to-1. Never invents playback
 * duration estimates or drops placeholder/duplicate lines.
 */
internal object DocumentFormatWriters {

    fun write(
        document: LyricDocument,
        format: ExportFormat,
        preferredTranslationLanguage: String? = null,
        timestampPrecision: LrcTimestampPrecision = LrcTimestampPrecision.AUTO
    ): FormatWriteResult = when (format) {
        ExportFormat.TTML -> writeTtml(document)
        ExportFormat.LRC -> writeLrc(document, preferredTranslationLanguage, timestampPrecision)
        ExportFormat.ELRC -> writeElrc(document, preferredTranslationLanguage, timestampPrecision)
    }

    private fun writeTtml(document: LyricDocument): FormatWriteResult {
        val text = TtmlWriter.write(document)
        return FormatWriteResult(
            format = ExportFormat.TTML,
            text = text,
            losses = emptyList(),
            emittedLineCount = document.lines.count { it.hasSingableContent() && it.effectiveStartMs() != null }
        )
    }

    private fun writeLrc(
        document: LyricDocument,
        preferredTranslationLanguage: String?,
        timestampPrecision: LrcTimestampPrecision
    ): FormatWriteResult {
        val losses = mutableListOf<ExportLossEvent>()
        val outputLines = mutableListOf<String>()
        appendLrcMetadataHeaders(document, outputLines)

        val useMillis = shouldUseMillis(document, timestampPrecision)
        val ordered = orderLinesForFormat(document)

        var emittedCount = 0
        var prevEmittedCenti: Long? = null
        var prevOriginalMs: Long? = null

        ordered.forEachIndexed { pos, (origIdx, line) ->
            val startMs = line.effectiveStartMs()!!
            val primary = line.primary
            val primaryText = primary?.fullText()?.replace("\r", "")?.replace("\n", " ")?.trim().orEmpty()

            if (line.backgrounds.isNotEmpty()) {
                // Dropping background vocals: report once per paragraph, suppress sub-losses inside bg.
                losses += ExportLossEvent(
                    category = ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED,
                    detail = ExportLossDetail.BACKGROUND_VOCALS,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }

            if (primary == null || primaryText.isEmpty()) {
                return@forEachIndexed
            }

            if (!useMillis) {
                val centi = startMs / 10L
                val isDistinctRoundingCollision = prevEmittedCenti != null &&
                    centi == prevEmittedCenti &&
                    prevOriginalMs != null &&
                    startMs != prevOriginalMs
                if (isDistinctRoundingCollision) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.ROUNDING_COLLISION,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                } else if (startMs % 10L != 0L) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                        detail = ExportLossDetail.CENTISECOND_ROUNDING,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
                prevEmittedCenti = centi
                prevOriginalMs = startMs
            }

            if (primary.hasExplicitWordTiming()) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                    detail = ExportLossDetail.WORD_TIMING,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }
            if (primary.hasRuby()) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                    detail = ExportLossDetail.RUBY,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }
            if (primary.transliterations.isNotEmpty()) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                    detail = ExportLossDetail.TRANSLITERATION,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }

            val agentPrefix = resolveLrcAgentPrefix(primary, line.id, origIdx, startMs, losses)

            val selectedTranslation = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
            if (primary.translations.size > 1) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                    detail = ExportLossDetail.EXTRA_TRANSLATIONS,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }
            if (selectedTranslation?.language != null) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                    detail = ExportLossDetail.LANGUAGE_TAG,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }

            val tag = formatLrcTimestamp(startMs, useMillis)
            outputLines += "$tag$agentPrefix$primaryText"

            selectedTranslation?.fullText()?.replace("\r", "")?.replace("\n", " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { tr ->
                if (selectedTranslation.origin == CompanionOrigin.MERGED_LINE) {
                    // Untimed LRC companion line stays explicitly untimed below its owner line.
                    outputLines += tr
                } else {
                    outputLines += "$tag$tr"
                    losses += ExportLossEvent(
                        category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                        detail = ExportLossDetail.COMPANION_ROLE_AMBIGUOUS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
            }

            val explicitEndMs = line.effectiveEndMs()
            if (explicitEndMs != null && explicitEndMs > startMs) {
                val nextStartMs = ordered.getOrNull(pos + 1)?.value?.effectiveStartMs()
                if (nextStartMs == null || explicitEndMs < nextStartMs) {
                    if (!useMillis && explicitEndMs % 10L != 0L) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                            detail = ExportLossDetail.CENTISECOND_ROUNDING,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = explicitEndMs
                        )
                    }
                    outputLines += formatLrcTimestamp(explicitEndMs, useMillis)
                } else if (explicitEndMs > nextStartMs) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = explicitEndMs
                    )
                }
            }
            emittedCount++
        }

        return FormatWriteResult(
            format = ExportFormat.LRC,
            text = if (emittedCount == 0) "" else outputLines.joinToString("\n"),
            losses = losses,
            emittedLineCount = emittedCount
        )
    }

    private fun writeElrc(
        document: LyricDocument,
        preferredTranslationLanguage: String?,
        timestampPrecision: LrcTimestampPrecision
    ): FormatWriteResult {
        val losses = mutableListOf<ExportLossEvent>()
        val outputLines = mutableListOf<String>()
        appendLrcMetadataHeaders(document, outputLines)

        val useMillis = shouldUseMillis(document, timestampPrecision)
        val ordered = orderLinesForFormat(document)

        var emittedCount = 0
        var prevEmittedCenti: Long? = null
        var prevOriginalMs: Long? = null

        ordered.forEachIndexed { pos, (origIdx, line) ->
            val startMs = line.effectiveStartMs()!!
            val tag = formatLrcTimestamp(startMs, useMillis)

            if (!useMillis) {
                val centi = startMs / 10L
                val isDistinctRoundingCollision = prevEmittedCenti != null &&
                    centi == prevEmittedCenti &&
                    prevOriginalMs != null &&
                    startMs != prevOriginalMs
                if (isDistinctRoundingCollision) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.ROUNDING_COLLISION,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                } else if (startMs % 10L != 0L) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                        detail = ExportLossDetail.CENTISECOND_ROUNDING,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
                prevEmittedCenti = centi
                prevOriginalMs = startMs
            }

            val primary = line.primary
            val primaryText = primary?.fullText()?.replace("\r", "")?.replace("\n", " ")?.trim().orEmpty()
            var emittedPrimary = false
            if (primary != null && primaryText.isNotEmpty()) {
                val agentPrefix = resolveLrcAgentPrefix(primary, line.id, origIdx, startMs, losses)
                val body = if (primary.hasExplicitWordTiming()) {
                    formatElrcTokens(primary, startMs, line.id, origIdx, useMillis, losses)
                } else {
                    primaryText
                }
                outputLines += "$tag$agentPrefix$body"

                if (primary.hasRuby()) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                        detail = ExportLossDetail.RUBY,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
                if (primary.transliterations.isNotEmpty()) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                        detail = ExportLossDetail.TRANSLITERATION,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
                val selectedTr = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
                if (primary.translations.size > 1) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                        detail = ExportLossDetail.EXTRA_TRANSLATIONS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
                if (selectedTr?.language != null) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                        detail = ExportLossDetail.LANGUAGE_TAG,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = startMs
                    )
                }
                selectedTr?.fullText()?.replace("\r", "")?.replace("\n", " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { tr ->
                    if (selectedTr.origin == CompanionOrigin.MERGED_LINE) {
                        outputLines += tr
                    } else {
                        outputLines += "$tag$tr"
                        losses += ExportLossEvent(
                            category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                            detail = ExportLossDetail.COMPANION_ROLE_AMBIGUOUS,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = startMs
                        )
                    }
                }
                emittedPrimary = true
                emittedCount++
            }

            if (line.backgrounds.size > 1) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED,
                    detail = ExportLossDetail.EXTRA_BACKGROUNDS,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }

            line.backgrounds.firstOrNull()?.let { bg ->
                val bgText = bg.fullText().replace("\r", "").replace("\n", " ").trim()
                if (bgText.isNotEmpty()) {
                    val bgStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: startMs
                    val bgAgentPrefix = resolveLrcAgentPrefix(bg, line.id, origIdx, bgStart, losses)
                    val bgBody = if (bg.hasExplicitWordTiming()) {
                        formatElrcTokens(bg, bgStart, line.id, origIdx, useMillis, losses)
                    } else {
                        bgText
                    }
                    outputLines += "$tag[bg:$bgAgentPrefix$bgBody]"
                    if (bg.hasRuby()) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                            detail = ExportLossDetail.RUBY,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = bgStart
                        )
                    }
                    if (bg.transliterations.isNotEmpty()) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                            detail = ExportLossDetail.TRANSLITERATION,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = bgStart
                        )
                    }
                    val bgTr = selectDefaultTranslation(bg.translations, preferredTranslationLanguage)
                    bgTr?.fullText()?.replace("\r", "")?.replace("\n", " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { tr ->
                        outputLines += "$tag[bg:$tr]"
                    }
                    emittedCount++
                }
            }

            // Preserve explicit line end marker for non-word-timed lines without inventing playback estimates.
            if (emittedPrimary && primary != null && !primary.hasExplicitWordTiming()) {
                val explicitEndMs = line.effectiveEndMs()
                if (explicitEndMs != null && explicitEndMs > startMs) {
                    val nextStartMs = ordered.getOrNull(pos + 1)?.value?.effectiveStartMs()
                    if (nextStartMs == null || explicitEndMs < nextStartMs) {
                        outputLines += formatLrcTimestamp(explicitEndMs, useMillis)
                    } else if (explicitEndMs > nextStartMs) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                            detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = explicitEndMs
                        )
                    }
                }
            }
        }

        return FormatWriteResult(
            format = ExportFormat.ELRC,
            text = if (emittedCount == 0) "" else outputLines.joinToString("\n"),
            losses = losses,
            emittedLineCount = emittedCount
        )
    }

    private fun resolveLrcAgentPrefix(
        vocal: Vocal,
        lineId: String,
        lineIndex: Int,
        timeMs: Long,
        losses: MutableList<ExportLossEvent>
    ): String {
        val singleAgent = vocal.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
        return when {
            singleAgent == "v1" || singleAgent == "v2" -> "$singleAgent: "
            vocal.agentIds.isNotEmpty() -> {
                losses += ExportLossEvent(
                    category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                    detail = ExportLossDetail.AGENT_ROLE,
                    lineId = lineId,
                    lineIndex = lineIndex,
                    timeMs = timeMs
                )
                ""
            }
            else -> ""
        }
    }

    private fun formatElrcTokens(
        vocal: Vocal,
        fallbackStart: Long,
        lineId: String,
        lineIndex: Int,
        useMillis: Boolean,
        losses: MutableList<ExportLossEvent>
    ): String {
        val units = vocal.units.filter { !it.isLineBreak && it.text.isNotEmpty() }
        if (units.isEmpty()) {
            return vocal.fullText().replace("\r", "").replace("\n", " ").trim()
        }

        var hasOverlapOrZeroCollapse = false
        var hasRounding = false
        val sb = StringBuilder()
        var pendingCloseMs: Long? = null
        var lastKnownEndMs: Long? = null

        units.forEach { unit ->
            if (unit.hasExplicitTiming && unit.startMs != null) {
                val uStart = unit.startMs
                val uEnd = unit.endMs
                if (lastKnownEndMs != null && uStart < lastKnownEndMs!!) {
                    hasOverlapOrZeroCollapse = true
                }
                if (!useMillis) {
                    if (uStart % 10L != 0L || (uEnd != null && uEnd % 10L != 0L)) {
                        hasRounding = true
                    }
                    if (uEnd != null && uEnd > uStart && (uEnd / 10L) == (uStart / 10L)) {
                        hasOverlapOrZeroCollapse = true
                    }
                }
                if (pendingCloseMs != null && uStart > pendingCloseMs!!) {
                    sb.append("<${formatElrcTimestamp(pendingCloseMs!!, useMillis)}>")
                }
                sb.append("<${formatElrcTimestamp(uStart, useMillis)}>${unit.text}")
                pendingCloseMs = uEnd
                lastKnownEndMs = uEnd ?: uStart
            } else {
                // Untimed separator (such as explicit space between timed gaps)
                if (pendingCloseMs != null) {
                    sb.append("<${formatElrcTimestamp(pendingCloseMs!!, useMillis)}>")
                    pendingCloseMs = null
                }
                sb.append(unit.text)
            }
        }

        if (pendingCloseMs != null) {
            sb.append("<${formatElrcTimestamp(pendingCloseMs!!, useMillis)}>")
        }

        if (hasOverlapOrZeroCollapse) {
            losses += ExportLossEvent(
                category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = fallbackStart
            )
        }
        if (hasRounding) {
            losses += ExportLossEvent(
                category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                detail = ExportLossDetail.CENTISECOND_ROUNDING,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = fallbackStart
            )
        }
        return sb.toString()
    }

    private fun orderLinesForFormat(document: LyricDocument): List<IndexedValue<DocumentLine>> {
        val eligible = document.lines.withIndex()
            .filter { it.value.hasSingableContent() && it.value.effectiveStartMs() != null }
        return if (document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) {
            // Preserve exact source file order (including out-of-order multi-timestamp expansions).
            eligible
        } else {
            eligible.sortedBy { it.value.effectiveStartMs()!! }
        }
    }

    private fun shouldUseMillis(document: LyricDocument, precision: LrcTimestampPrecision): Boolean {
        if (precision == LrcTimestampPrecision.CENTISECONDS) return false
        return document.lines.any { line ->
            hasSubCentisecond(line.startMs) ||
                hasSubCentisecond(line.endMs) ||
                vocalHasSubCentisecond(line.primary) ||
                line.backgrounds.any { vocalHasSubCentisecond(it) }
        }
    }

    private fun vocalHasSubCentisecond(vocal: Vocal?): Boolean {
        if (vocal == null) return false
        if (hasSubCentisecond(vocal.startMs) || hasSubCentisecond(vocal.endMs)) return true
        return vocal.units.any { hasSubCentisecond(it.startMs) || hasSubCentisecond(it.endMs) }
    }

    private fun hasSubCentisecond(ms: Long?): Boolean = ms != null && ms % 10L != 0L

    private fun selectDefaultTranslation(
        tracks: List<CompanionTrack>,
        preferredLanguage: String?
    ): CompanionTrack? {
        if (tracks.isEmpty()) return null
        if (!preferredLanguage.isNullOrBlank()) {
            tracks.firstOrNull { it.language.equals(preferredLanguage, ignoreCase = true) }?.let { return it }
        }
        return tracks.first()
    }

    private fun appendLrcMetadataHeaders(document: LyricDocument, out: MutableList<String>) {
        document.metadata.title?.takeIf { it.isNotBlank() }?.let { out += "[ti:$it]" }
        document.metadata.artist?.takeIf { it.isNotBlank() }?.let { out += "[ar:$it]" }
        document.metadata.album?.takeIf { it.isNotBlank() }?.let { out += "[al:$it]" }
        document.metadata.customEntries.forEach { (key, value) ->
            val lower = key.lowercase(Locale.ROOT)
            if (lower !in setOf("ti", "ar", "al", "offset", "artists", "musicname") &&
                key.isNotBlank() &&
                value.isNotBlank()
            ) {
                out += "[$key:$value]"
            }
        }
        if (document.fileOffsetMs != 0L) {
            out += "[offset:${document.fileOffsetMs}]"
        }
    }

    private fun formatLrcTimestamp(ms: Long, useMillis: Boolean): String {
        val safe = ms.coerceAtLeast(0L)
        return if (useMillis) {
            val minutes = safe / 60_000L
            val seconds = (safe % 60_000L) / 1_000L
            val millis = safe % 1_000L
            String.format(Locale.ROOT, "[%02d:%02d.%03d]", minutes, seconds, millis)
        } else {
            val centis = safe / 10L
            val minutes = centis / 6_000L
            val seconds = (centis % 6_000L) / 100L
            val fraction = centis % 100L
            String.format(Locale.ROOT, "[%02d:%02d.%02d]", minutes, seconds, fraction)
        }
    }

    private fun formatElrcTimestamp(ms: Long, useMillis: Boolean): String =
        formatLrcTimestamp(ms, useMillis).removePrefix("[").removeSuffix("]")
}
