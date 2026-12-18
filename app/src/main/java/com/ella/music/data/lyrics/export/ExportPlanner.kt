package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.isIgnorableLyricText

internal sealed interface ExportIntent {
    data object SaveOriginal : ExportIntent
    data class ExportCopy(val format: ExportFormat) : ExportIntent
}

internal enum class TargetState {
    OriginalUnchanged,
    OriginalReadOnly,
    OriginalModifiedExternally,
    OriginalAmbiguous,
    NewCopyTarget,
    CopyTargetMatchesOriginal,
    Unknown
}

internal enum class TargetScope {
    ORIGINAL_ONLY,
    NEW_COPY_ONLY
}

internal data class PreparedOutput(
    val format: ExportFormat,
    val text: String,
    val revision: Long,
    val targetScope: TargetScope
)

internal enum class CopyReason {
    SOURCE_READ_ONLY,
    SOURCE_MODIFIED_EXTERNALLY,
    SOURCE_AMBIGUOUS,
    COPY_TARGET_MATCHES_ORIGINAL,
    READ_FINDINGS_BLOCK_OVERWRITE,
    FORMAT_NOT_WRITABLE_IN_PLACE,
    FORMAT_LOSS_ON_ORIGINAL,
    REQUESTED_FORMAT_EMPTY,
    FORMAT_HAS_LOSS
}

/**
 * UI-safe readable location reference. Contains only a timestamp or a 1-based editor line number;
 * never carries internal IDs, XML paths, hashes, file paths, or exception messages.
 */
internal sealed interface ReadablePosition {
    data class Timestamp(val timeMs: Long) : ReadablePosition
    data class LineNumber(val oneBasedLineNumber: Int) : ReadablePosition
}

internal data class ImpactItem(
    val category: ExportLossCategory,
    val detail: ExportLossDetail,
    val affectedLineCount: Int?,
    val samplePositions: List<ReadablePosition>
)

/**
 * UI-safe summary of export/save impacts. Strictly free of technical identifiers, paths, digests,
 * or raw exception text.
 */
internal data class ImpactSummary(
    val items: List<ImpactItem>,
    val primaryCategories: List<ExportLossCategory>,
    val remainingCategoryCount: Int,
    val isMinorPrecisionOnly: Boolean,
    val hasSourceRisk: Boolean,
    val requiresConfirmation: Boolean
) {
    fun isEmpty(): Boolean = items.isEmpty()

    companion object {
        val EMPTY = ImpactSummary(
            items = emptyList(),
            primaryCategories = emptyList(),
            remainingCategoryCount = 0,
            isMinorPrecisionOnly = false,
            hasSourceRisk = false,
            requiresConfirmation = false
        )
    }
}

internal enum class EditProblemReason {
    NO_SINGABLE_CONTENT,
    MISSING_REQUIRED_TIMING,
    INVALID_TIME_RANGE
}

internal data class EditProblem(
    val reason: EditProblemReason,
    val position: ReadablePosition?
)

internal data class ExportRequest(
    val lyrics: LoadedLyrics,
    val revision: Long,
    val original: LyricDocument?,
    val intent: ExportIntent,
    val destination: TargetState,
    val preferredTranslationLanguage: String? = null
)

internal sealed interface ExportPlan {
    data object Unchanged : ExportPlan
    data class Ready(val output: PreparedOutput) : ExportPlan
    data class OfferCopy(
        val output: PreparedOutput,
        val reason: CopyReason,
        val secondaryReasons: List<CopyReason> = emptyList(),
        val impact: ImpactSummary,
        val canForceOverwriteOriginal: Boolean = false,
        val forceOverwriteOutput: PreparedOutput? = null,
        val forceOverwriteImpact: ImpactSummary? = null
    ) : ExportPlan
    data class NeedsEdit(val problem: EditProblem) : ExportPlan
    data object GenerationFailed : ExportPlan
}

internal data class VerifiedFormatOutput(
    val format: ExportFormat,
    val text: String,
    val reparsedDocument: LyricDocument?,
    val impact: ImpactSummary,
    val losses: List<ExportLossEvent>,
    val emittedLineCount: Int
)

internal object ExportPlanner {

    private const val MAX_SAMPLE_POSITIONS = 2
    private const val MAX_PRIMARY_CATEGORIES = 2

    private data class VerifiedWrite(
        val result: FormatWriteResult,
        val reparsed: LyricDocument?
    )

    fun planExport(
        request: ExportRequest,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult = { doc, fmt, lang ->
            DocumentFormatWriters.write(doc, fmt, lang)
        }
    ): ExportPlan {
        val document = request.lyrics.document

        // Step 1: SaveOriginal with no semantic change -> Unchanged (even if revision != 0 after undo).
        if (request.intent is ExportIntent.SaveOriginal &&
            request.original != null &&
            LyricDocumentSemantics.areSemanticallyEqual(request.original, document)
        ) {
            return ExportPlan.Unchanged
        }

        // Step 2: Validate document for fixable user edit problems.
        validateDocument(document)?.let { problem ->
            return ExportPlan.NeedsEdit(problem)
        }

        val blockingFindings = request.lyrics.findings.filter { it.blocksInPlaceOverwrite }

        return when (val intent = request.intent) {
            ExportIntent.SaveOriginal -> planSaveOriginal(request, blockingFindings, writer)
            is ExportIntent.ExportCopy -> planExportCopy(request, intent.format, blockingFindings, writer)
        }
    }

    /**
     * Single-step generation, parseability check, and loss summary.
     *
     * Filters companion tracks according to [options] before writing so user-disabled tracks
     * are not misreported as format capability losses. Returns `null` if generation fails,
     * produces no playable lines when the filtered document is playable, or cannot be parsed.
     */
    fun generateAndVerify(
        document: LyricDocument,
        format: ExportFormat,
        options: DocumentWriteOptions = DocumentWriteOptions(),
        blockingFindings: List<ReadFinding> = emptyList(),
        writer: (LyricDocument, ExportFormat, DocumentWriteOptions) -> FormatWriteResult = { doc, fmt, opts ->
            DocumentFormatWriters.write(doc, fmt, opts)
        }
    ): VerifiedFormatOutput? {
        val filteredDoc = DocumentFormatWriters.filterDocumentCompanions(
            document = document,
            includeTranslation = options.includeTranslation,
            includeRomanization = options.includeRomanization
        )
        val verified = safeWriteAndVerifyWithOptions(
            document = filteredDoc,
            format = format,
            options = options,
            writer = writer
        ) ?: return null
        val result = verified.result
        val lostAllPlayable = filteredDoc.isPlayable() && verified.reparsed?.isPlayable() != true
        if (result.emittedLineCount <= 0 || result.text.isBlank() || lostAllPlayable) {
            return null
        }
        val impact = buildImpactSummary(
            losses = result.losses,
            blockingFindings = blockingFindings,
            hasSourceRisk = blockingFindings.isNotEmpty()
        )
        return VerifiedFormatOutput(
            format = result.format,
            text = result.text,
            reparsedDocument = verified.reparsed,
            impact = impact,
            losses = result.losses,
            emittedLineCount = result.emittedLineCount
        )
    }

    private fun planSaveOriginal(
        request: ExportRequest,
        blockingFindings: List<ReadFinding>,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): ExportPlan {
        val document = request.lyrics.document
        val sourceReasons = collectSourceBlockers(request.lyrics.source, request.destination, blockingFindings)
        val canWriteOriginalTarget = !request.lyrics.source.isReadOnly &&
            request.destination == TargetState.OriginalUnchanged
        val originalFormat = toWritableExportFormat(document.sourceFormat)

        if (originalFormat == null) {
            val ttmlVerified = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            val allReasons = mergeReasons(sourceReasons, CopyReason.FORMAT_NOT_WRITABLE_IN_PLACE)
            val impact = buildImpactSummary(ttmlVerified.result.losses, blockingFindings, hasSourceRisk = sourceReasons.isNotEmpty())
            val allowForce = canWriteOriginalTarget && ttmlVerified.result.emittedLineCount > 0
            return ExportPlan.OfferCopy(
                output = PreparedOutput(
                    format = ExportFormat.TTML,
                    text = ttmlVerified.result.text,
                    revision = request.revision,
                    targetScope = TargetScope.NEW_COPY_ONLY
                ),
                reason = allReasons.first(),
                secondaryReasons = allReasons.drop(1),
                impact = impact,
                canForceOverwriteOriginal = allowForce,
                forceOverwriteOutput = if (allowForce) {
                    PreparedOutput(
                        format = ExportFormat.TTML,
                        text = ttmlVerified.result.text,
                        revision = request.revision,
                        targetScope = TargetScope.ORIGINAL_ONLY
                    )
                } else {
                    null
                },
                forceOverwriteImpact = if (allowForce) impact else null
            )
        }

        val originalVerified = safeWriteAndVerify(document, originalFormat, request.preferredTranslationLanguage, writer)
            ?: return ExportPlan.GenerationFailed
        val originalResult = originalVerified.result
        val lostAllPlayable = document.isPlayable() && originalVerified.reparsed?.isPlayable() != true

        // If original format would lose anything, emit 0 lines, or drop all playable vocals,
        // switch SaveOriginal to evaluate a verified TTML copy and recompute the impact summary.
        if (originalResult.losses.isNotEmpty() || originalResult.emittedLineCount == 0 || lostAllPlayable) {
            val ttmlVerified = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            if (ttmlVerified.result.emittedLineCount == 0) return ExportPlan.GenerationFailed
            val lossReason = if (originalResult.emittedLineCount == 0 || lostAllPlayable) {
                CopyReason.REQUESTED_FORMAT_EMPTY
            } else {
                CopyReason.FORMAT_LOSS_ON_ORIGINAL
            }
            val allReasons = mergeReasons(sourceReasons, lossReason)
            val impact = buildImpactSummary(ttmlVerified.result.losses, blockingFindings, hasSourceRisk = sourceReasons.isNotEmpty())
            val allowForce = canWriteOriginalTarget && originalResult.emittedLineCount > 0 && !lostAllPlayable
            val forceImpact = if (allowForce) {
                buildImpactSummary(originalResult.losses, blockingFindings, hasSourceRisk = blockingFindings.isNotEmpty())
            } else {
                null
            }
            return ExportPlan.OfferCopy(
                output = PreparedOutput(
                    format = ExportFormat.TTML,
                    text = ttmlVerified.result.text,
                    revision = request.revision,
                    targetScope = TargetScope.NEW_COPY_ONLY
                ),
                reason = allReasons.first(),
                secondaryReasons = allReasons.drop(1),
                impact = impact,
                canForceOverwriteOriginal = allowForce,
                forceOverwriteOutput = if (allowForce) {
                    PreparedOutput(
                        format = originalFormat,
                        text = originalResult.text,
                        revision = request.revision,
                        targetScope = TargetScope.ORIGINAL_ONLY
                    )
                } else {
                    null
                },
                forceOverwriteImpact = forceImpact
            )
        }

        // Lossless write in original format: Ready ONLY if destination is proven OriginalUnchanged and no blockers exist.
        if (sourceReasons.isEmpty() && request.destination == TargetState.OriginalUnchanged) {
            return ExportPlan.Ready(
                output = PreparedOutput(
                    format = originalFormat,
                    text = originalResult.text,
                    revision = request.revision,
                    targetScope = TargetScope.ORIGINAL_ONLY
                )
            )
        }

        val effectiveReasons = sourceReasons.ifEmpty { listOf(CopyReason.SOURCE_AMBIGUOUS) }
        val impact = buildImpactSummary(originalResult.losses, blockingFindings, hasSourceRisk = true)
        val allowForce = canWriteOriginalTarget && originalResult.emittedLineCount > 0
        return ExportPlan.OfferCopy(
            output = PreparedOutput(
                format = originalFormat,
                text = originalResult.text,
                revision = request.revision,
                targetScope = TargetScope.NEW_COPY_ONLY
            ),
            reason = effectiveReasons.first(),
            secondaryReasons = effectiveReasons.drop(1),
            impact = impact,
            canForceOverwriteOriginal = allowForce,
            forceOverwriteOutput = if (allowForce) {
                PreparedOutput(
                    format = originalFormat,
                    text = originalResult.text,
                    revision = request.revision,
                    targetScope = TargetScope.ORIGINAL_ONLY
                )
            } else {
                null
            },
            forceOverwriteImpact = if (allowForce) impact else null
        )
    }

    private fun planExportCopy(
        request: ExportRequest,
        requestedFormat: ExportFormat,
        blockingFindings: List<ReadFinding>,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): ExportPlan {
        val document = request.lyrics.document
        val copyReasons = mutableListOf<CopyReason>()
        if (request.destination == TargetState.CopyTargetMatchesOriginal) {
            copyReasons += CopyReason.COPY_TARGET_MATCHES_ORIGINAL
        }
        if (blockingFindings.isNotEmpty()) {
            copyReasons += CopyReason.READ_FINDINGS_BLOCK_OVERWRITE
        }

        val verified = safeWriteAndVerify(document, requestedFormat, request.preferredTranslationLanguage, writer)
            ?: return ExportPlan.GenerationFailed
        val writeResult = verified.result
        val lostAllPlayable = document.isPlayable() && verified.reparsed?.isPlayable() != true

        // If requested format produces an empty lyric file OR drops all playable vocals
        // (e.g., `♪` primary + `Hello` background exported to plain LRC), never return an
        // unplayable copy; offer a verified TTML copy instead.
        if (writeResult.emittedLineCount == 0 || lostAllPlayable) {
            if (requestedFormat == ExportFormat.TTML) {
                return ExportPlan.GenerationFailed
            }
            val ttmlVerified = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            if (ttmlVerified.result.emittedLineCount == 0) {
                return ExportPlan.GenerationFailed
            }
            val allReasons = mergeReasons(copyReasons, CopyReason.REQUESTED_FORMAT_EMPTY)
            val impact = buildImpactSummary(
                losses = ttmlVerified.result.losses,
                blockingFindings = blockingFindings,
                hasSourceRisk = copyReasons.isNotEmpty()
            )
            return ExportPlan.OfferCopy(
                output = PreparedOutput(
                    format = ExportFormat.TTML,
                    text = ttmlVerified.result.text,
                    revision = request.revision,
                    targetScope = TargetScope.NEW_COPY_ONLY
                ),
                reason = allReasons.first(),
                secondaryReasons = allReasons.drop(1),
                impact = impact
            )
        }

        val impact = buildImpactSummary(
            losses = writeResult.losses,
            blockingFindings = blockingFindings,
            hasSourceRisk = copyReasons.isNotEmpty()
        )

        // Active export to a new copy target with no losses and no target/source conflicts -> Ready.
        if (copyReasons.isEmpty() && impact.isEmpty()) {
            return ExportPlan.Ready(
                output = PreparedOutput(
                    format = requestedFormat,
                    text = writeResult.text,
                    revision = request.revision,
                    targetScope = TargetScope.NEW_COPY_ONLY
                )
            )
        }

        val allReasons = if (impact.items.isNotEmpty()) {
            mergeReasons(copyReasons, CopyReason.FORMAT_HAS_LOSS)
        } else {
            copyReasons
        }
        return ExportPlan.OfferCopy(
            output = PreparedOutput(
                format = requestedFormat,
                text = writeResult.text,
                revision = request.revision,
                targetScope = TargetScope.NEW_COPY_ONLY
            ),
            reason = allReasons.first(),
            secondaryReasons = allReasons.drop(1),
            impact = impact
        )
    }

    fun validateDocument(document: LyricDocument): EditProblem? {
        document.lines.forEachIndexed { index, line ->
            if (hasInvalidTimeRange(line)) {
                return EditProblem(
                    reason = EditProblemReason.INVALID_TIME_RANGE,
                    position = ReadablePosition.LineNumber(index + 1)
                )
            }
        }

        val firstSingableIdx = document.lines.indexOfFirst { it.hasSingableContent() }
        if (firstSingableIdx < 0) {
            return EditProblem(
                reason = EditProblemReason.NO_SINGABLE_CONTENT,
                position = null
            )
        }

        document.lines.forEachIndexed { index, line ->
            if (!line.hasSingableContent()) return@forEachIndexed
            val primary = line.primary
            val primaryText = primary?.fullText()?.normalizeKeepingSpaces().orEmpty()
            val hasEffectivePrimary = primary != null &&
                primaryText.isNotBlank() &&
                !primaryText.isIgnorableLyricText()
            val primaryStart = primary?.let { p ->
                p.startMs ?: line.startMs ?: p.units.mapNotNull { it.startMs }.minOrNull()
            }
            if (hasEffectivePrimary) {
                if (primaryStart == null || primary.isTimingEstimated) {
                    return EditProblem(
                        reason = EditProblemReason.MISSING_REQUIRED_TIMING,
                        position = ReadablePosition.LineNumber(index + 1)
                    )
                }
            } else {
                val isPurelyEstimated = primary?.isTimingEstimated == true ||
                    (primaryStart == null && line.backgrounds.isNotEmpty() && line.backgrounds.all { it.isTimingEstimated })
                if (line.effectiveStartMs() == null || isPurelyEstimated) {
                    return EditProblem(
                        reason = EditProblemReason.MISSING_REQUIRED_TIMING,
                        position = ReadablePosition.LineNumber(index + 1)
                    )
                }
            }
        }

        return null
    }

    private fun hasInvalidTimeRange(line: DocumentLine): Boolean {
        if (isInvalidSpan(line.startMs, line.endMs)) return true
        val vocals = buildList {
            line.primary?.let { add(it) }
            addAll(line.backgrounds)
        }
        for (vocal in vocals) {
            if (isInvalidSpan(vocal.startMs, vocal.endMs)) return true
            for (unit in vocal.units) {
                if (isInvalidSpan(unit.startMs, unit.endMs)) return true
                for (ruby in unit.rubies) {
                    if (isInvalidSpan(ruby.startMs, ruby.endMs)) return true
                }
            }
            for (track in vocal.translations) {
                for (part in track.parts) {
                    if (isInvalidSpan(part.startMs, part.endMs)) return true
                }
            }
            for (track in vocal.transliterations) {
                for (part in track.parts) {
                    if (isInvalidSpan(part.startMs, part.endMs)) return true
                }
            }
        }
        return false
    }

    private fun isInvalidSpan(startMs: Long?, endMs: Long?): Boolean {
        if (startMs != null && startMs < 0L) return true
        if (endMs != null && endMs < 0L) return true
        if (startMs != null && endMs != null && endMs < startMs) return true
        return false
    }

    private fun collectSourceBlockers(
        source: LyricSource,
        destination: TargetState,
        blockingFindings: List<ReadFinding>
    ): List<CopyReason> {
        val reasons = mutableListOf<CopyReason>()
        when (destination) {
            TargetState.OriginalReadOnly -> reasons += CopyReason.SOURCE_READ_ONLY
            TargetState.OriginalModifiedExternally -> reasons += CopyReason.SOURCE_MODIFIED_EXTERNALLY
            TargetState.OriginalAmbiguous -> reasons += CopyReason.SOURCE_AMBIGUOUS
            TargetState.CopyTargetMatchesOriginal -> reasons += CopyReason.COPY_TARGET_MATCHES_ORIGINAL
            TargetState.Unknown -> {
                if (source.isReadOnly) {
                    reasons += CopyReason.SOURCE_READ_ONLY
                } else {
                    reasons += CopyReason.SOURCE_AMBIGUOUS
                }
            }
            TargetState.OriginalUnchanged, TargetState.NewCopyTarget -> Unit
        }

        if (source is LyricSource.EmbeddedTag && source.isAmbiguousMergedValue) {
            if (CopyReason.SOURCE_AMBIGUOUS !in reasons) reasons += CopyReason.SOURCE_AMBIGUOUS
        } else if (source.isReadOnly) {
            if (CopyReason.SOURCE_READ_ONLY !in reasons) reasons += CopyReason.SOURCE_READ_ONLY
        }

        if (blockingFindings.isNotEmpty()) {
            reasons += CopyReason.READ_FINDINGS_BLOCK_OVERWRITE
        }
        return reasons
    }

    private fun mergeReasons(existing: List<CopyReason>, additional: CopyReason): List<CopyReason> =
        if (additional in existing) existing else existing + additional

    private fun toWritableExportFormat(format: LyricFormat): ExportFormat? = when (format) {
        LyricFormat.TTML -> ExportFormat.TTML
        LyricFormat.LRC -> ExportFormat.LRC
        LyricFormat.ELRC -> ExportFormat.ELRC
        else -> null
    }

    /** Catch writer failures and parse the generated output once for preview and playability. */
    private fun safeWriteAndVerify(
        document: LyricDocument,
        format: ExportFormat,
        preferredTranslationLanguage: String?,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): VerifiedWrite? = safeWriteAndVerifyWithOptions(
        document = document,
        format = format,
        options = DocumentWriteOptions(preferredTranslationLanguage = preferredTranslationLanguage),
        writer = { doc, fmt, opts -> writer(doc, fmt, opts.preferredTranslationLanguage) }
    )

    private fun safeWriteAndVerifyWithOptions(
        document: LyricDocument,
        format: ExportFormat,
        options: DocumentWriteOptions,
        writer: (LyricDocument, ExportFormat, DocumentWriteOptions) -> FormatWriteResult
    ): VerifiedWrite? {
        val result = runCatching {
            writer(document, format, options)
        }.getOrNull() ?: return null

        if (result.text.isBlank() || result.emittedLineCount <= 0) return null
        val reparsed = runCatching {
            when (format) {
                ExportFormat.TTML -> TtmlReader.read(result.text)?.document
                ExportFormat.LRC, ExportFormat.ELRC, ExportFormat.WORD_LRC -> {
                    val hint = if (format == ExportFormat.LRC) LyricFormat.LRC else LyricFormat.ELRC
                    (LrcDocumentReader.read(result.text, formatHint = hint) as? LrcReadOutcome.Parsed)
                        ?.loaded?.document
                }
            }
        }.getOrNull() ?: return null
        if (format == ExportFormat.TTML && document.isPlayable() && !reparsed.isPlayable()) return null
        return VerifiedWrite(result, reparsed)
    }

    /** Normalize only outer whitespace for edit validation; retain internal spacing. */
    private fun String.normalizeKeepingSpaces(): String =
        replace("\r", "").replace("\n", " ").trim()

    private fun buildImpactSummary(
        losses: List<ExportLossEvent>,
        blockingFindings: List<ReadFinding>,
        hasSourceRisk: Boolean
    ): ImpactSummary {
        val allEvents = mutableListOf<ExportLossEvent>()
        allEvents += losses
        blockingFindings.forEach { finding ->
            allEvents += ExportLossEvent(
                category = ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED,
                detail = ExportLossDetail.UNREPRESENTED_SOURCE_INFO,
                lineId = finding.lineId,
                lineIndex = finding.lineIndex,
                timeMs = finding.timeMs
            )
        }

        if (allEvents.isEmpty()) {
            return ImpactSummary(
                items = emptyList(),
                primaryCategories = emptyList(),
                remainingCategoryCount = 0,
                isMinorPrecisionOnly = false,
                hasSourceRisk = hasSourceRisk,
                requiresConfirmation = hasSourceRisk
            )
        }

        val grouped = allEvents.groupBy { it.category to it.detail }
        val items = grouped.entries
            .sortedWith(compareBy<Map.Entry<Pair<ExportLossCategory, ExportLossDetail>, List<ExportLossEvent>>> { it.key.first.ordinal }
                .thenBy { it.key.second.ordinal })
            .map { (key, events) ->
                val (category, detail) = key
                val lineKeys = LinkedHashSet<String>()
                val positions = LinkedHashSet<ReadablePosition>()
                var hasUnlocatedEvent = false

                for (ev in events) {
                    val lineKey = ev.lineId ?: ev.lineIndex?.let { "idx:$it" }
                    if (lineKey != null) {
                        lineKeys += lineKey
                    } else {
                        hasUnlocatedEvent = true
                    }
                    if (positions.size < MAX_SAMPLE_POSITIONS) {
                        val pos = when {
                            ev.timeMs != null && ev.timeMs >= 0L -> ReadablePosition.Timestamp(ev.timeMs)
                            ev.lineIndex != null && ev.lineIndex >= 0 -> ReadablePosition.LineNumber(ev.lineIndex + 1)
                            else -> null
                        }
                        if (pos != null) {
                            positions += pos
                        }
                    }
                }

                val affectedCount = if (lineKeys.isEmpty() || (hasUnlocatedEvent && lineKeys.isEmpty())) {
                    null
                } else {
                    lineKeys.size
                }

                ImpactItem(
                    category = category,
                    detail = detail,
                    affectedLineCount = affectedCount,
                    samplePositions = positions.toList()
                )
            }

        val distinctCategories = items.map { it.category }.distinct()
        val primaryCategories = distinctCategories.take(MAX_PRIMARY_CATEGORIES)
        val remainingCount = (distinctCategories.size - MAX_PRIMARY_CATEGORIES).coerceAtLeast(0)
        val isMinorPrecisionOnly = items.isNotEmpty() &&
            items.all { it.category == ExportLossCategory.TIMING_PRECISION_ROUNDED }

        return ImpactSummary(
            items = items,
            primaryCategories = primaryCategories,
            remainingCategoryCount = remainingCount,
            isMinorPrecisionOnly = isMinorPrecisionOnly,
            hasSourceRisk = hasSourceRisk,
            requiresConfirmation = hasSourceRisk || !isMinorPrecisionOnly
        )
    }

}
