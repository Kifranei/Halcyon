package com.ella.music.data.lyrics.export

import java.util.Locale

import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.ttml.TtmlWriter

internal enum class ExportFormat {
    TTML,
    LRC,
    ELRC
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
 * guaranteeing that the loss report matches the emitted text 1-to-1.
 */
internal object DocumentFormatWriters {

    fun write(
        document: LyricDocument,
        format: ExportFormat,
        preferredTranslationLanguage: String? = null
    ): FormatWriteResult = when (format) {
        ExportFormat.TTML -> writeTtml(document)
        ExportFormat.LRC -> writeLrc(document, preferredTranslationLanguage)
        ExportFormat.ELRC -> writeElrc(document, preferredTranslationLanguage)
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
        preferredTranslationLanguage: String?
    ): FormatWriteResult {
        val losses = mutableListOf<ExportLossEvent>()
        val outputLines = mutableListOf<String>()
        appendLrcMetadataHeaders(document, outputLines)

        val sorted = document.lines.withIndex()
            .filter { it.value.hasSingableContent() && it.value.effectiveStartMs() != null }
            .sortedBy { it.value.effectiveStartMs()!! }

        var emittedCount = 0
        var prevEmittedCenti: Long? = null
        var prevOriginalMs: Long? = null

        sorted.forEachIndexed { sortedPos, (origIdx, line) ->
            val startMs = line.effectiveStartMs()!!
            val primary = line.primary
            val primaryText = primary?.fullText()?.replace("\n", " ")?.trim().orEmpty()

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

            val centi = startMs / 10L
            val causesCollision = prevEmittedCenti != null && centi == prevEmittedCenti
            if (causesCollision) {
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
            if (primary.agentIds.isNotEmpty()) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                    detail = ExportLossDetail.AGENT_ROLE,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }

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

            val tag = formatLrcTimestamp(startMs)
            outputLines += "$tag$primaryText"
            selectedTranslation?.fullText()?.replace("\n", " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { tr ->
                outputLines += "$tag$tr"
            }
            val explicitEndMs = line.effectiveEndMs()
            if (explicitEndMs != null && explicitEndMs > startMs) {
                val nextStartMs = sorted.getOrNull(sortedPos + 1)?.value?.effectiveStartMs()
                if (nextStartMs == null || explicitEndMs < nextStartMs) {
                    if (explicitEndMs % 10L != 0L) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                            detail = ExportLossDetail.CENTISECOND_ROUNDING,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = explicitEndMs
                        )
                    }
                    outputLines += formatLrcTimestamp(explicitEndMs)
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
        preferredTranslationLanguage: String?
    ): FormatWriteResult {
        val losses = mutableListOf<ExportLossEvent>()
        val outputLines = mutableListOf<String>()
        appendLrcMetadataHeaders(document, outputLines)

        val sorted = document.lines.withIndex()
            .filter { it.value.hasSingableContent() && it.value.effectiveStartMs() != null }
            .sortedBy { it.value.effectiveStartMs()!! }

        var emittedCount = 0

        sorted.forEachIndexed { sortedPos, (origIdx, line) ->
            val startMs = line.effectiveStartMs()!!
            val nextStart = sorted.getOrNull(sortedPos + 1)?.value?.effectiveStartMs()
            val endMs = line.effectiveEndMs() ?: nextStart ?: (startMs + 4_000L)
            val tag = formatLrcTimestamp(startMs)

            if (startMs % 10L != 0L) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                    detail = ExportLossDetail.CENTISECOND_ROUNDING,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = startMs
                )
            }

            val primary = line.primary
            val primaryText = primary?.fullText()?.replace("\n", " ")?.trim().orEmpty()
            if (primary != null && primaryText.isNotEmpty()) {
                val singleAgent = primary.agentIds.singleOrNull()?.lowercase()
                val agentPrefix = when {
                    singleAgent == "v1" || singleAgent == "v2" -> "$singleAgent: "
                    primary.agentIds.isNotEmpty() -> {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                            detail = ExportLossDetail.AGENT_ROLE,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = startMs
                        )
                        ""
                    }
                    else -> ""
                }

                val tokens = formatElrcTokens(primary, startMs, endMs, line.id, origIdx, losses)
                outputLines += "$tag$agentPrefix$tokens"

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
                selectedTr?.fullText()?.replace("\n", " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { tr ->
                    outputLines += "$tag$tr"
                }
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
                val bgText = bg.fullText().replace("\n", " ").trim()
                if (bgText.isNotEmpty()) {
                    val bgStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: startMs
                    val bgEnd = bg.endMs ?: bg.units.mapNotNull { it.endMs }.maxOrNull() ?: endMs
                    val bgTokens = formatElrcTokens(bg, bgStart, bgEnd, line.id, origIdx, losses)
                    outputLines += "$tag[bg:$bgTokens]"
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
                    bgTr?.fullText()?.replace("\n", " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { tr ->
                        outputLines += "$tag[bg:<${formatElrcTimestamp(bgStart)}>$tr<${formatElrcTimestamp(bgEnd)}>]"
                    }
                    emittedCount++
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

    private fun formatElrcTokens(
        vocal: Vocal,
        fallbackStart: Long,
        fallbackEnd: Long,
        lineId: String,
        lineIndex: Int,
        losses: MutableList<ExportLossEvent>
    ): String {
        val timedUnits = vocal.units.filter { !it.isLineBreak && it.text.isNotEmpty() }
        val hasExplicit = timedUnits.any { it.hasExplicitTiming && it.startMs != null }
        if (!hasExplicit || timedUnits.isEmpty()) {
            val plain = vocal.fullText().replace("\n", " ").trim()
            return "<${formatElrcTimestamp(fallbackStart)}>$plain<${formatElrcTimestamp(fallbackEnd)}>"
        }

        var hasGapOrOverlap = false
        var hasRounding = false
        val sb = StringBuilder()
        var lastEnd = fallbackStart
        timedUnits.forEachIndexed { idx, unit ->
            val uStart = unit.startMs ?: lastEnd
            val uEnd = unit.endMs ?: timedUnits.getOrNull(idx + 1)?.startMs ?: fallbackEnd
            if (idx > 0 && kotlin.math.abs(uStart - lastEnd) > 20L) {
                hasGapOrOverlap = true
            }
            if (uStart % 10L != 0L || uEnd % 10L != 0L) {
                hasRounding = true
            }
            sb.append("<${formatElrcTimestamp(uStart)}>${unit.text}")
            lastEnd = maxOf(lastEnd, uEnd)
        }
        sb.append("<${formatElrcTimestamp(lastEnd)}>")

        if (hasGapOrOverlap) {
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
        if (document.fileOffsetMs != 0L) {
            out += "[offset:${document.fileOffsetMs}]"
        }
    }

    private fun formatLrcTimestamp(ms: Long): String {
        val centis = ms.coerceAtLeast(0L) / 10L
        val minutes = centis / 6_000L
        val seconds = (centis % 6_000L) / 100L
        val fraction = centis % 100L
        return String.format(Locale.ROOT, "[%02d:%02d.%02d]", minutes, seconds, fraction)
    }

    private fun formatElrcTimestamp(ms: Long): String =
        formatLrcTimestamp(ms).removePrefix("[").removeSuffix("]")
}
