package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.TextUnit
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
    BACKGROUND_PROMOTED_TO_MAIN,
    WORD_TIMING,
    WORD_GAPS_OR_OVERLAPS,
    LINE_TIMING_TO_INLINE,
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

    private enum class LrcRecordRank {
        PRIMARY,
        TRANSLATION,
        BACKGROUND
    }

    private data class PlannedLrcRecord(
        val origLineIndex: Int,
        val lineId: String,
        val rank: LrcRecordRank,
        val startMs: Long,
        val explicitEndMs: Long?,
        val agentPrefix: String,
        val text: String,
        val untimedTranslation: String?
    )

    private sealed interface PlannedElrcLine {
        val origLineIndex: Int
        val lineId: String
        val anchorStartMs: Long

        data class Primary(
            override val origLineIndex: Int,
            override val lineId: String,
            override val anchorStartMs: Long,
            val primary: Vocal,
            val explicitEndMs: Long?,
            val backgrounds: List<Vocal>,
            val selectedTranslation: CompanionTrack?
        ) : PlannedElrcLine

        data class StandaloneBackground(
            override val origLineIndex: Int,
            override val lineId: String,
            override val anchorStartMs: Long,
            val items: List<StandaloneBgItem>
        ) : PlannedElrcLine
    }

    private data class StandaloneBgItem(
        val vocal: Vocal,
        val ownStartMs: Long,
        val ownEndMs: Long?
    )

    private data class FormattedElrcResult(
        val text: String,
        val lastUnitClosed: Boolean,
        val lastClosedEndMs: Long?
    )

    private fun writeLrc(
        document: LyricDocument,
        preferredTranslationLanguage: String?,
        timestampPrecision: LrcTimestampPrecision
    ): FormatWriteResult {
        val losses = mutableListOf<ExportLossEvent>()
        val outputLines = mutableListOf<String>()
        appendLrcMetadataHeaders(document, outputLines)

        val useMillis = shouldUseMillis(document, timestampPrecision)
        val planned = mutableListOf<PlannedLrcRecord>()
        var hasPromotedBackground = false

        document.lines.forEachIndexed { origIdx, line ->
            val primary = line.primary
            val primaryText = primary?.fullText()?.normalizeKeepingSpaces().orEmpty()
            val primaryStart = if (primary != null && primaryText.isNotEmpty()) {
                primary.startMs ?: line.startMs ?: primary.units.mapNotNull { it.startMs }.minOrNull()
            } else {
                null
            }

            if (primary != null && primaryText.isNotEmpty() && primaryStart != null) {
                if (primary.hasExplicitWordTiming()) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.WORD_TIMING,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = primaryStart
                    )
                }
                recordVocalReadingLosses(primary, line.id, origIdx, primaryStart, losses)

                val agentPrefix = resolveLrcAgentPrefix(primary, line.id, origIdx, primaryStart, losses)
                val selectedTranslation = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
                if (primary.translations.size > 1) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                        detail = ExportLossDetail.EXTRA_TRANSLATIONS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = primaryStart
                    )
                }
                if (selectedTranslation?.language != null) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                        detail = ExportLossDetail.LANGUAGE_TAG,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = primaryStart
                    )
                }

                val trText = selectedTranslation?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                val untimedTr = if (trText != null && selectedTranslation.origin == CompanionOrigin.MERGED_LINE) {
                    trText
                } else {
                    null
                }
                val explicitPrimaryEnd = (primary.endMs ?: line.endMs)?.takeIf { it > primaryStart }

                planned += PlannedLrcRecord(
                    origLineIndex = origIdx,
                    lineId = line.id,
                    rank = LrcRecordRank.PRIMARY,
                    startMs = primaryStart,
                    explicitEndMs = explicitPrimaryEnd,
                    agentPrefix = agentPrefix,
                    text = primaryText,
                    untimedTranslation = untimedTr
                )

                if (trText != null && selectedTranslation.origin != CompanionOrigin.MERGED_LINE) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                        detail = ExportLossDetail.COMPANION_ROLE_AMBIGUOUS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = primaryStart
                    )
                    planned += PlannedLrcRecord(
                        origLineIndex = origIdx,
                        lineId = line.id,
                        rank = LrcRecordRank.TRANSLATION,
                        startMs = primaryStart,
                        explicitEndMs = null,
                        agentPrefix = "",
                        text = trText,
                        untimedTranslation = null
                    )
                }
            }

            val isBgOnlyParagraph = primary == null || primaryText.isEmpty() || primaryStart == null
            line.backgrounds.forEach { bg ->
                val bgText = bg.fullText().normalizeKeepingSpaces()
                if (bgText.isEmpty()) return@forEach
                val bgOwnStart = bg.startMs
                    ?: bg.units.mapNotNull { it.startMs }.minOrNull()
                    ?: if (isBgOnlyParagraph) line.startMs else null
                if (bgOwnStart == null) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED,
                        detail = ExportLossDetail.BACKGROUND_VOCALS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = primaryStart ?: line.effectiveStartMs()
                    )
                    return@forEach
                }

                hasPromotedBackground = true
                losses += ExportLossEvent(
                    category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                    detail = ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN,
                    lineId = line.id,
                    lineIndex = origIdx,
                    timeMs = bgOwnStart
                )
                if (bg.hasExplicitWordTiming()) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.WORD_TIMING,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = bgOwnStart
                    )
                }
                recordVocalReadingLosses(bg, line.id, origIdx, bgOwnStart, losses)
                if (bg.translations.any { it.fullText().normalizeKeepingSpaces().isNotEmpty() }) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                        detail = ExportLossDetail.EXTRA_TRANSLATIONS,
                        lineId = line.id,
                        lineIndex = origIdx,
                        timeMs = bgOwnStart
                    )
                }
                val bgAgentPrefix = resolveLrcAgentPrefix(bg, line.id, origIdx, bgOwnStart, losses)
                val bgOwnEnd = (bg.endMs
                    ?: bg.units.mapNotNull { it.endMs }.maxOrNull()
                    ?: if (isBgOnlyParagraph && line.backgrounds.size == 1) line.endMs else null)
                    ?.takeIf { it > bgOwnStart }

                planned += PlannedLrcRecord(
                    origLineIndex = origIdx,
                    lineId = line.id,
                    rank = LrcRecordRank.BACKGROUND,
                    startMs = bgOwnStart,
                    explicitEndMs = bgOwnEnd,
                    agentPrefix = bgAgentPrefix,
                    text = bgText,
                    untimedTranslation = null
                )
            }
        }

        val ordered = if ((document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) && !hasPromotedBackground) {
            planned
        } else {
            planned.sortedWith(compareBy<PlannedLrcRecord> { it.startMs }.thenBy { it.rank.ordinal })
        }

        val firstOriginalStartByCenti = HashMap<Long, Long>()
        var emittedCount = 0

        ordered.forEachIndexed { pos, rec ->
            recordStartRoundingOrCollision(
                startMs = rec.startMs,
                useMillis = useMillis,
                lineId = rec.lineId,
                lineIndex = rec.origLineIndex,
                firstOriginalStartByCenti = firstOriginalStartByCenti,
                losses = losses
            )

            val tag = formatLrcTimestamp(rec.startMs, useMillis)
            outputLines += "$tag${rec.agentPrefix}${rec.text}"
            rec.untimedTranslation?.let { outputLines += it }

            val explicitEndMs = rec.explicitEndMs
            if (explicitEndMs != null && explicitEndMs > rec.startMs) {
                val nextLaterStartMs = ordered.drop(pos + 1).firstOrNull { it.startMs > rec.startMs }?.startMs
                emitStandaloneEndIfValid(
                    startMs = rec.startMs,
                    explicitEndMs = explicitEndMs,
                    nextLaterStartMs = nextLaterStartMs,
                    useMillis = useMillis,
                    lineId = rec.lineId,
                    lineIndex = rec.origLineIndex,
                    outputLines = outputLines,
                    losses = losses
                )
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
        val plannedLines = mutableListOf<PlannedElrcLine>()

        document.lines.forEachIndexed { origIdx, line ->
            val primary = line.primary
            val primaryText = primary?.fullText()?.normalizeKeepingSpaces().orEmpty()
            val primaryStart = if (primary != null && primaryText.isNotEmpty()) {
                primary.startMs ?: line.startMs ?: primary.units.mapNotNull { it.startMs }.minOrNull()
            } else {
                null
            }

            if (primary != null && primaryText.isNotEmpty() && primaryStart != null) {
                val selectedTr = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
                val explicitPrimaryEnd = (primary.endMs ?: line.endMs)?.takeIf { it > primaryStart }
                plannedLines += PlannedElrcLine.Primary(
                    origLineIndex = origIdx,
                    lineId = line.id,
                    anchorStartMs = primaryStart,
                    primary = primary,
                    explicitEndMs = explicitPrimaryEnd,
                    backgrounds = line.backgrounds,
                    selectedTranslation = selectedTr
                )
            } else if (line.backgrounds.isNotEmpty()) {
                val validItems = mutableListOf<StandaloneBgItem>()
                line.backgrounds.forEach { bg ->
                    val bgText = bg.fullText().normalizeKeepingSpaces()
                    if (bgText.isEmpty()) return@forEach
                    val bgOwnStart = bg.startMs
                        ?: bg.units.mapNotNull { it.startMs }.minOrNull()
                        ?: line.startMs
                    if (bgOwnStart == null) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED,
                            detail = ExportLossDetail.BACKGROUND_VOCALS,
                            lineId = line.id,
                            lineIndex = origIdx,
                            timeMs = line.effectiveStartMs()
                        )
                        return@forEach
                    }
                    val bgOwnEnd = (bg.endMs
                        ?: bg.units.mapNotNull { it.endMs }.maxOrNull()
                        ?: if (line.backgrounds.size == 1) line.endMs else null)
                        ?.takeIf { it >= bgOwnStart }
                    validItems += StandaloneBgItem(bg, bgOwnStart, bgOwnEnd)
                }
                if (validItems.isNotEmpty()) {
                    plannedLines += PlannedElrcLine.StandaloneBackground(
                        origLineIndex = origIdx,
                        lineId = line.id,
                        anchorStartMs = validItems.minOf { it.ownStartMs },
                        items = validItems
                    )
                }
            }
        }

        val ordered = if (document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) {
            plannedLines
        } else {
            plannedLines.sortedBy { it.anchorStartMs }
        }

        val firstOriginalStartByCenti = HashMap<Long, Long>()
        var emittedCount = 0
        var mayHaveActiveTarget = false

        ordered.forEachIndexed { pos, entry ->
            when (entry) {
                is PlannedElrcLine.Primary -> {
                    val primary = entry.primary
                    val startMs = entry.anchorStartMs
                    val tag = formatLrcTimestamp(startMs, useMillis)

                    recordStartRoundingOrCollision(
                        startMs = startMs,
                        useMillis = useMillis,
                        lineId = entry.lineId,
                        lineIndex = entry.origLineIndex,
                        firstOriginalStartByCenti = firstOriginalStartByCenti,
                        losses = losses
                    )

                    val agentPrefix = resolveLrcAgentPrefix(primary, entry.lineId, entry.origLineIndex, startMs, losses)
                    val formattedPrimary = if (primary.hasExplicitWordTiming()) {
                        formatElrcTokens(primary, startMs, entry.lineId, entry.origLineIndex, useMillis, losses)
                    } else {
                        FormattedElrcResult(
                            text = primary.fullText().normalizeKeepingSpaces(),
                            lastUnitClosed = false,
                            lastClosedEndMs = null
                        )
                    }
                    outputLines += "$tag$agentPrefix${formattedPrimary.text}"
                    mayHaveActiveTarget = true
                    emittedCount++

                    recordVocalReadingLosses(primary, entry.lineId, entry.origLineIndex, startMs, losses)
                    val selectedTr = entry.selectedTranslation
                    if (primary.translations.size > 1) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                            detail = ExportLossDetail.EXTRA_TRANSLATIONS,
                            lineId = entry.lineId,
                            lineIndex = entry.origLineIndex,
                            timeMs = startMs
                        )
                    }
                    if (selectedTr?.language != null) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                            detail = ExportLossDetail.LANGUAGE_TAG,
                            lineId = entry.lineId,
                            lineIndex = entry.origLineIndex,
                            timeMs = startMs
                        )
                    }

                    // Emit ALL attached backgrounds in order as bare [bg:...] BEFORE untimed translation,
                    // primary standalone [end], and same-timestamp translation.
                    entry.backgrounds.forEach { bg ->
                        val bgOwnStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull()
                        val bgOwnEnd = (bg.endMs ?: bg.units.mapNotNull { it.endMs }.maxOrNull())
                            ?.takeIf { bgOwnStart == null || it >= bgOwnStart }
                        val emittedBg = emitElrcBackground(
                            bg = bg,
                            bgOwnStart = bgOwnStart,
                            bgOwnEnd = bgOwnEnd,
                            fallbackTimeMs = startMs,
                            lineId = entry.lineId,
                            lineIndex = entry.origLineIndex,
                            useMillis = useMillis,
                            outputLines = outputLines,
                            losses = losses
                        )
                        if (emittedBg) emittedCount++
                    }

                    val trText = selectedTr?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                    if (trText != null && selectedTr.origin == CompanionOrigin.MERGED_LINE) {
                        outputLines += trText
                    }

                    val explicitEndMs = entry.explicitEndMs
                    if (explicitEndMs != null && explicitEndMs > startMs) {
                        val endExceedsLastClosedWord = formattedPrimary.lastClosedEndMs?.let { lastClosed ->
                            if (useMillis) explicitEndMs > lastClosed
                            else (explicitEndMs / 10L) > (lastClosed / 10L)
                        } ?: false
                        val needsStandaloneEnd = !primary.hasExplicitWordTiming() ||
                            !formattedPrimary.lastUnitClosed ||
                            endExceedsLastClosedWord
                        if (needsStandaloneEnd) {
                            val nextLaterStartMs = ordered.drop(pos + 1)
                                .firstOrNull { it.anchorStartMs > startMs }
                                ?.anchorStartMs
                            val emittedEnd = emitStandaloneEndIfValid(
                                startMs = startMs,
                                explicitEndMs = explicitEndMs,
                                nextLaterStartMs = nextLaterStartMs,
                                useMillis = useMillis,
                                lineId = entry.lineId,
                                lineIndex = entry.origLineIndex,
                                outputLines = outputLines,
                                losses = losses
                            )
                            if (emittedEnd) {
                                mayHaveActiveTarget = false
                            }
                        }
                    }

                    if (trText != null && selectedTr.origin != CompanionOrigin.MERGED_LINE) {
                        outputLines += "$tag$trText"
                        losses += ExportLossEvent(
                            category = ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED,
                            detail = ExportLossDetail.COMPANION_ROLE_AMBIGUOUS,
                            lineId = entry.lineId,
                            lineIndex = entry.origLineIndex,
                            timeMs = startMs
                        )
                        mayHaveActiveTarget = true
                    }
                }
                is PlannedElrcLine.StandaloneBackground -> {
                    entry.items.forEach { item ->
                        if (mayHaveActiveTarget) {
                            outputLines += ""
                            mayHaveActiveTarget = false
                        }
                        recordStartRoundingOrCollision(
                            startMs = item.ownStartMs,
                            useMillis = useMillis,
                            lineId = entry.lineId,
                            lineIndex = entry.origLineIndex,
                            firstOriginalStartByCenti = firstOriginalStartByCenti,
                            losses = losses
                        )
                        val emittedBg = emitElrcBackground(
                            bg = item.vocal,
                            bgOwnStart = item.ownStartMs,
                            bgOwnEnd = item.ownEndMs,
                            fallbackTimeMs = item.ownStartMs,
                            lineId = entry.lineId,
                            lineIndex = entry.origLineIndex,
                            useMillis = useMillis,
                            outputLines = outputLines,
                            losses = losses
                        )
                        if (emittedBg) {
                            emittedCount++
                            mayHaveActiveTarget = false
                        }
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

    private fun emitElrcBackground(
        bg: Vocal,
        bgOwnStart: Long?,
        bgOwnEnd: Long?,
        fallbackTimeMs: Long,
        lineId: String,
        lineIndex: Int,
        useMillis: Boolean,
        outputLines: MutableList<String>,
        losses: MutableList<ExportLossEvent>
    ): Boolean {
        val bgText = bg.fullText().normalizeKeepingSpaces()
        if (bgText.isEmpty()) return false

        val reportTime = bgOwnStart ?: fallbackTimeMs
        val bgAgentPrefix = resolveLrcAgentPrefix(bg, lineId, lineIndex, reportTime, losses)
        val bgBody = when {
            bg.hasExplicitWordTiming() -> {
                val formatted = formatElrcTokens(bg, reportTime, lineId, lineIndex, useMillis, losses)
                val firstTimedStart = bg.units.firstOrNull { !it.isLineBreak && it.text.isNotEmpty() && it.hasExplicitTiming && it.startMs != null }?.startMs
                val startTrimmed = bgOwnStart != null && firstTimedStart != null && bgOwnStart < firstTimedStart
                val endTrimmed = bgOwnEnd != null && (!formatted.lastUnitClosed || (formatted.lastClosedEndMs != null && bgOwnEnd > formatted.lastClosedEndMs))
                if (startTrimmed || endTrimmed) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                        lineId = lineId,
                        lineIndex = lineIndex,
                        timeMs = if (startTrimmed) bgOwnStart else bgOwnEnd
                    )
                }
                formatted.text
            }
            bgOwnStart != null -> {
                if (!useMillis) {
                    if (bgOwnStart % 10L != 0L || (bgOwnEnd != null && bgOwnEnd % 10L != 0L)) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                            detail = ExportLossDetail.CENTISECOND_ROUNDING,
                            lineId = lineId,
                            lineIndex = lineIndex,
                            timeMs = bgOwnStart
                        )
                    }
                    if (bgOwnEnd != null && bgOwnEnd > bgOwnStart && (bgOwnEnd / 10L) == (bgOwnStart / 10L)) {
                        losses += ExportLossEvent(
                            category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                            detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                            lineId = lineId,
                            lineIndex = lineIndex,
                            timeMs = bgOwnStart
                        )
                    }
                }
                losses += ExportLossEvent(
                    category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                    detail = ExportLossDetail.LINE_TIMING_TO_INLINE,
                    lineId = lineId,
                    lineIndex = lineIndex,
                    timeMs = bgOwnStart
                )
                val startTag = "<${formatElrcTimestamp(bgOwnStart, useMillis)}>"
                val endTag = if (bgOwnEnd != null && bgOwnEnd >= bgOwnStart) {
                    "<${formatElrcTimestamp(bgOwnEnd, useMillis)}>"
                } else {
                    ""
                }
                "$startTag$bgText$endTag"
            }
            else -> {
                if (bgOwnEnd != null) {
                    losses += ExportLossEvent(
                        category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                        detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                        lineId = lineId,
                        lineIndex = lineIndex,
                        timeMs = fallbackTimeMs
                    )
                }
                bgText
            }
        }

        outputLines += "[bg:$bgAgentPrefix$bgBody]"
        recordVocalReadingLosses(bg, lineId, lineIndex, reportTime, losses)
        if (bg.translations.any { it.fullText().normalizeKeepingSpaces().isNotEmpty() }) {
            losses += ExportLossEvent(
                category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                detail = ExportLossDetail.EXTRA_TRANSLATIONS,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = reportTime
            )
        }
        return true
    }

    private fun recordVocalReadingLosses(
        vocal: Vocal,
        lineId: String,
        lineIndex: Int,
        timeMs: Long,
        losses: MutableList<ExportLossEvent>
    ) {
        if (vocal.hasRuby()) {
            losses += ExportLossEvent(
                category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                detail = ExportLossDetail.RUBY,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = timeMs
            )
        }
        if (vocal.transliterations.isNotEmpty()) {
            losses += ExportLossEvent(
                category = ExportLossCategory.TRANSLATION_OR_READING_OMITTED,
                detail = ExportLossDetail.TRANSLITERATION,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = timeMs
            )
        }
    }

    private fun recordStartRoundingOrCollision(
        startMs: Long,
        useMillis: Boolean,
        lineId: String,
        lineIndex: Int,
        firstOriginalStartByCenti: MutableMap<Long, Long>,
        losses: MutableList<ExportLossEvent>
    ) {
        if (useMillis) return
        val centi = startMs / 10L
        val firstOriginal = firstOriginalStartByCenti[centi]
        if (firstOriginal != null && firstOriginal != startMs) {
            losses += ExportLossEvent(
                category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                detail = ExportLossDetail.ROUNDING_COLLISION,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = startMs
            )
        } else {
            if (firstOriginal == null) {
                firstOriginalStartByCenti[centi] = startMs
            }
            if (startMs % 10L != 0L) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                    detail = ExportLossDetail.CENTISECOND_ROUNDING,
                    lineId = lineId,
                    lineIndex = lineIndex,
                    timeMs = startMs
                )
            }
        }
    }

    private fun emitStandaloneEndIfValid(
        startMs: Long,
        explicitEndMs: Long,
        nextLaterStartMs: Long?,
        useMillis: Boolean,
        lineId: String,
        lineIndex: Int,
        outputLines: MutableList<String>,
        losses: MutableList<ExportLossEvent>
    ): Boolean {
        val withinNextBound = nextLaterStartMs == null || explicitEndMs <= nextLaterStartMs
        val distinctInPrecision = useMillis || (explicitEndMs / 10L) > (startMs / 10L)
        return if (withinNextBound && distinctInPrecision) {
            if (!useMillis && explicitEndMs % 10L != 0L) {
                losses += ExportLossEvent(
                    category = ExportLossCategory.TIMING_PRECISION_ROUNDED,
                    detail = ExportLossDetail.CENTISECOND_ROUNDING,
                    lineId = lineId,
                    lineIndex = lineIndex,
                    timeMs = explicitEndMs
                )
            }
            outputLines += formatLrcTimestamp(explicitEndMs, useMillis)
            true
        } else {
            losses += ExportLossEvent(
                category = ExportLossCategory.TIMING_STRUCTURE_CHANGED,
                detail = ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                lineId = lineId,
                lineIndex = lineIndex,
                timeMs = explicitEndMs
            )
            false
        }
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
    ): FormattedElrcResult {
        val rawUnits = vocal.units.mapNotNull { unit ->
            when {
                unit.isLineBreak -> TextUnit(text = " ", hasExplicitTiming = false)
                unit.text.isEmpty() -> null
                else -> {
                    val cleaned = unit.text.replace("\r", "").replace("\n", " ")
                    if (cleaned.isEmpty()) null else unit.copy(text = cleaned)
                }
            }
        }
        val units = rawUnits
            .dropWhile { !it.hasExplicitTiming && it.text.isBlank() }
            .dropLastWhile { !it.hasExplicitTiming && it.text.isBlank() }
        if (units.isEmpty()) {
            return FormattedElrcResult(
                text = vocal.fullText().normalizeKeepingSpaces(),
                lastUnitClosed = false,
                lastClosedEndMs = null
            )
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
                // Untimed separator or untimed text (preserves significant whitespace)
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

        val lastNonBlank = units.lastOrNull { it.text.isNotBlank() }
        val lastUnitClosed = lastNonBlank != null &&
            lastNonBlank.hasExplicitTiming &&
            lastNonBlank.startMs != null &&
            lastNonBlank.endMs != null
        return FormattedElrcResult(
            text = sb.toString(),
            lastUnitClosed = lastUnitClosed,
            lastClosedEndMs = if (lastUnitClosed) lastNonBlank?.endMs else null
        )
    }

    private fun String.normalizeKeepingSpaces(): String =
        replace("\r", "")
            .replace("\n", " ")
            .trim()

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
