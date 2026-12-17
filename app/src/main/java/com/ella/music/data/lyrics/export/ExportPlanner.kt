package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.RubyPart
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.isIgnorableLyricText
import java.util.Locale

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
    val requiresConfirmation: Boolean,
    val notices: List<String> = emptyList()
) {
    fun isEmpty(): Boolean = items.isEmpty()

    companion object {
        val EMPTY = ImpactSummary(
            items = emptyList(),
            primaryCategories = emptyList(),
            remainingCategoryCount = 0,
            isMinorPrecisionOnly = false,
            hasSourceRisk = false,
            requiresConfirmation = false,
            notices = emptyList()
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
     * Single-step pure generation, round-trip verification, and loss summary.
     *
     * Filters companion tracks according to [options] before writing so user-disabled tracks
     * are not misreported as format capability losses. Returns `null` if generation fails,
     * produces no playable lines when the filtered document is playable, or fails round-trip
     * verification.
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

    /**
     * Writes [document] to [format] and verifies structural integrity by re-reading the generated
     * string with the target format's structured reader ([TtmlReader] or [LrcDocumentReader]).
     *
     * Never relies on playback heuristics, never skips `♪` placeholders,
     * never collapses meaningful spaces, and never recovers dropped primary lines from translations.
     */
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

        return when (format) {
            ExportFormat.TTML -> verifyTtmlWrite(document, result)
            ExportFormat.LRC, ExportFormat.ELRC, ExportFormat.WORD_LRC -> verifyLrcOrElrcWrite(
                document = document,
                result = result,
                format = format,
                options = options
            )
        }
    }

    private data class VerifiedWordTiming(
        val text: String,
        val startMs: Long?,
        val endMs: Long?
    )

    private data class VerifiedTtmlRubyUnit(
        val text: String,
        val rubies: List<RubyPart>
    )

    private data class VerifiedTtmlTrack(
        val kind: CompanionKind,
        val language: String?,
        val type: String?,
        val text: String,
        val timedParts: List<VerifiedWordTiming>
    )

    private data class VerifiedTtmlVocal(
        val text: String,
        val agentIds: List<String>,
        val startMs: Long?,
        val endMs: Long?,
        val timedUnits: List<VerifiedWordTiming>,
        val rubyUnits: List<VerifiedTtmlRubyUnit>,
        val translations: List<VerifiedTtmlTrack>,
        val transliterations: List<VerifiedTtmlTrack>
    )

    private fun verifyTtmlWrite(
        document: LyricDocument,
        result: FormatWriteResult
    ): VerifiedWrite? {
        val expectedLines = document.lines.filter { it.hasSingableContent() && it.effectiveStartMs() != null }
        if (expectedLines.isEmpty()) {
            return VerifiedWrite(result, null)
        }
        if (result.emittedLineCount <= 0 || result.text.isBlank()) return null

        val reparsed = TtmlReader.read(result.text)?.document ?: return null
        val actualLines = reparsed.lines.filter { it.hasSingableContent() && it.effectiveStartMs() != null }
        if (actualLines.size != expectedLines.size) return null

        for (i in expectedLines.indices) {
            val expLine = expectedLines[i]
            val actLine = actualLines[i]
            if (expLine.startMs != actLine.startMs) return null
            if (expLine.endMs != actLine.endMs) return null

            val expPrimary = expLine.primary?.takeIf { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
            val actPrimary = actLine.primary?.takeIf { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
            if ((expPrimary == null) != (actPrimary == null)) return null
            if (expPrimary != null && actPrimary != null) {
                val expectedPrimaryStart = expLine.startMs
                    ?: expPrimary.units.mapNotNull { it.startMs }.minOrNull()
                    ?: expPrimary.startMs
                val expectedPrimaryEnd = deriveTtmlVocalEndMs(expLine.endMs, expPrimary.units)
                if (toVerifiedTtmlVocal(expPrimary, expectedPrimaryStart, expectedPrimaryEnd, expPrimary.agentIds) !=
                    toVerifiedTtmlVocal(actPrimary, actPrimary.startMs, actPrimary.endMs, actPrimary.agentIds)
                ) {
                    return null
                }
            }

            val fallbackBgAgents = expLine.primary?.agentIds.orEmpty()
            val expBgs = expLine.backgrounds
                .filter { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
                .map { bg ->
                    val expectedBgStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull()
                    val expectedBgEnd = deriveTtmlVocalEndMs(bg.endMs, bg.units)
                    toVerifiedTtmlVocal(
                        vocal = bg,
                        expectedStartMs = expectedBgStart,
                        expectedEndMs = expectedBgEnd,
                        expectedAgentIds = bg.agentIds.ifEmpty { fallbackBgAgents }
                    )
                }
            val actBgs = actLine.backgrounds
                .filter { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
                .map { bg -> toVerifiedTtmlVocal(bg, bg.startMs, bg.endMs, bg.agentIds) }
            if (expBgs != actBgs) return null
        }

        // Verify core metadata
        if (document.fileOffsetMs != reparsed.fileOffsetMs) return null
        if (document.metadata.title?.trim().orEmpty() != reparsed.metadata.title?.trim().orEmpty()) return null
        if (document.metadata.artist?.trim().orEmpty() != reparsed.metadata.artist?.trim().orEmpty()) return null
        if (document.metadata.album?.trim().orEmpty() != reparsed.metadata.album?.trim().orEmpty()) return null
        if (document.metadata.songwriters != reparsed.metadata.songwriters) return null

        return VerifiedWrite(result, reparsed)
    }

    private fun deriveTtmlVocalEndMs(explicitEndMs: Long?, units: List<TextUnit>): Long? {
        if (explicitEndMs != null) return explicitEndMs
        val lastMeaningfulUnit = units.lastOrNull { !it.isLineBreak && it.text.isNotBlank() }
        if (lastMeaningfulUnit == null || lastMeaningfulUnit.endMs == null) return null
        return units.mapNotNull { it.endMs }.maxOrNull()
    }

    private fun toVerifiedTtmlVocal(
        vocal: Vocal,
        expectedStartMs: Long?,
        expectedEndMs: Long?,
        expectedAgentIds: List<String>
    ): VerifiedTtmlVocal = VerifiedTtmlVocal(
        text = vocal.fullText().normalizeKeepingSpaces(),
        agentIds = expectedAgentIds.map { it.trim().trimStart('#') }.filter { it.isNotEmpty() }.distinct(),
        startMs = expectedStartMs,
        endMs = expectedEndMs,
        timedUnits = vocal.units
            .filter { !it.isLineBreak && it.text.isNotBlank() && it.hasExplicitTiming && (it.startMs != null || it.endMs != null) }
            .map { u ->
                VerifiedWordTiming(
                    text = u.text.replace("\r", "").replace("\n", " "),
                    startMs = u.startMs,
                    endMs = u.endMs
                )
            },
        rubyUnits = vocal.units
            .filter { !it.isLineBreak && it.text.isNotBlank() && it.rubies.isNotEmpty() }
            .map { u ->
                VerifiedTtmlRubyUnit(
                    text = u.text.replace("\r", "").replace("\n", " "),
                    rubies = u.rubies.map { r ->
                        RubyPart(
                            text = r.text.replace("\r", "").replace("\n", " "),
                            startMs = r.startMs,
                            endMs = r.endMs
                        )
                    }
                )
            },
        translations = toVerifiedTtmlTracks(vocal.translations),
        transliterations = toVerifiedTtmlTracks(vocal.transliterations)
    )

    private fun toVerifiedTtmlTracks(tracks: List<CompanionTrack>): List<VerifiedTtmlTrack> =
        tracks
            .filter { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
            .map { track ->
                val timedParts = if (track.hasTimedParts()) {
                    track.parts
                        .filter { it.startMs != null || it.endMs != null }
                        .map { p ->
                            VerifiedWordTiming(
                                text = p.text.replace("\r", "").replace("\n", " "),
                                startMs = p.startMs,
                                endMs = p.endMs
                            )
                        }
                } else {
                    emptyList()
                }
                VerifiedTtmlTrack(
                    kind = track.kind,
                    language = track.language?.trim()?.takeIf { it.isNotEmpty() },
                    type = if (track.origin == CompanionOrigin.HEADER) {
                        track.type?.trim()?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    },
                    text = track.fullText().normalizeKeepingSpaces(),
                    timedParts = timedParts
                )
            }
            .sortedWith(
                compareBy<VerifiedTtmlTrack>(
                    { it.kind.ordinal },
                    { it.language.orEmpty() },
                    { it.type.orEmpty() },
                    { it.text },
                    { it.timedParts.size },
                    { it.timedParts.joinToString("|") { p -> "${p.startMs}:${p.endMs}:${p.text}" } }
                )
            )

    private data class VerifiedBgRecord(
        val text: String,
        val agent: String?,
        val startMs: Long?,
        val endMs: Long?,
        val wordTimings: List<VerifiedWordTiming>
    )

    private data class VerifiedLrcRecord(
        val text: String,
        val agent: String?,
        val startMs: Long,
        val endMs: Long?,
        val wordTimings: List<VerifiedWordTiming>,
        val untimedTranslations: List<String>,
        val backgrounds: List<VerifiedBgRecord>
    )

    private enum class ExpectedLrcRank {
        PRIMARY,
        TRANSLATION,
        BACKGROUND
    }

    private data class ExpectedLrcSeed(
        val rank: ExpectedLrcRank,
        val startMs: Long,
        val rawEndMs: Long?,
        val text: String,
        val agent: String?,
        val untimedTranslations: List<String>
    )

    private fun verifyLrcOrElrcWrite(
        document: LyricDocument,
        result: FormatWriteResult,
        format: ExportFormat,
        options: DocumentWriteOptions
    ): VerifiedWrite? {
        val preferredTranslationLanguage = options.preferredTranslationLanguage
        val useMillis = result.losses.none {
            it.detail == ExportLossDetail.CENTISECOND_ROUNDING || it.detail == ExportLossDetail.ROUNDING_COLLISION
        }
        fun quantize(ms: Long?): Long? = ms?.let { if (useMillis) it else (it / 10L) * 10L }

        val expectedRecords: List<VerifiedLrcRecord>
        val expectedStandaloneBgs: List<VerifiedBgRecord>

        if (format == ExportFormat.LRC) {
            val seeds = mutableListOf<ExpectedLrcSeed>()
            var hasPromotedBg = false

            document.lines.forEach { line ->
                val primary = line.primary
                val primaryText = primary?.fullText()?.normalizeKeepingSpaces().orEmpty()
                val primaryStart = if (primary != null && primaryText.isNotEmpty()) {
                    primary.startMs ?: line.startMs ?: primary.units.mapNotNull { it.startMs }.minOrNull()
                } else {
                    null
                }
                if (primary != null && primaryText.isNotEmpty() && primaryStart != null) {
                    val qStart = quantize(primaryStart)!!
                    val singleAgent = primary.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                        ?.takeIf { it == "v1" || it == "v2" }
                    val selectedTr = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
                    val trText = selectedTr?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                    val untimedTrs = if (trText != null && selectedTr.origin == CompanionOrigin.MERGED_LINE) {
                        listOf(trText)
                    } else {
                        emptyList()
                    }
                    val rawPrimaryEnd = (primary.endMs ?: line.endMs)?.takeIf { it > primaryStart }
                    seeds += ExpectedLrcSeed(
                        rank = ExpectedLrcRank.PRIMARY,
                        startMs = qStart,
                        rawEndMs = rawPrimaryEnd,
                        text = primaryText,
                        agent = singleAgent,
                        untimedTranslations = untimedTrs
                    )
                    if (options.emitSameTimestampRomanization) {
                        val romanText = primary.transliterations.firstOrNull()?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                        if (romanText != null) {
                            seeds += ExpectedLrcSeed(
                                rank = ExpectedLrcRank.TRANSLATION,
                                startMs = qStart,
                                rawEndMs = null,
                                text = romanText,
                                agent = null,
                                untimedTranslations = emptyList()
                            )
                        }
                    }
                    if (trText != null && selectedTr.origin != CompanionOrigin.MERGED_LINE) {
                        seeds += ExpectedLrcSeed(
                            rank = ExpectedLrcRank.TRANSLATION,
                            startMs = qStart,
                            rawEndMs = null,
                            text = trText,
                            agent = null,
                            untimedTranslations = emptyList()
                        )
                    }
                }

                val isBgOnly = primary == null || primaryText.isEmpty() || primaryStart == null
                line.backgrounds.forEach { bg ->
                    val bgText = bg.fullText().normalizeKeepingSpaces()
                    if (bgText.isEmpty()) return@forEach
                    val bgOwnStart = bg.startMs
                        ?: bg.units.mapNotNull { it.startMs }.minOrNull()
                        ?: if (isBgOnly) line.startMs else null
                    if (bgOwnStart == null) return@forEach

                    hasPromotedBg = true
                    val qBgStart = quantize(bgOwnStart)!!
                    val bgAgent = bg.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                        ?.takeIf { it == "v1" || it == "v2" }
                    val rawBgEnd = (bg.endMs
                        ?: bg.units.mapNotNull { it.endMs }.maxOrNull()
                        ?: if (isBgOnly && line.backgrounds.size == 1) line.endMs else null)
                        ?.takeIf { it > bgOwnStart }
                    seeds += ExpectedLrcSeed(
                        rank = ExpectedLrcRank.BACKGROUND,
                        startMs = qBgStart,
                        rawEndMs = rawBgEnd,
                        text = bgText,
                        agent = bgAgent,
                        untimedTranslations = emptyList()
                    )
                }
            }

            val orderedSeeds = if ((document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) && !hasPromotedBg) {
                seeds
            } else {
                seeds.sortedWith(compareBy<ExpectedLrcSeed> { it.startMs }.thenBy { it.rank.ordinal })
            }

            expectedRecords = orderedSeeds.mapIndexed { pos, seed ->
                val qEnd = quantize(seed.rawEndMs)
                val nextLaterStart = orderedSeeds.drop(pos + 1).firstOrNull { it.startMs > seed.startMs }?.startMs
                val expectedEnd = if (
                    qEnd != null &&
                    qEnd > seed.startMs &&
                    (nextLaterStart == null || qEnd <= nextLaterStart)
                ) {
                    qEnd
                } else {
                    null
                }
                VerifiedLrcRecord(
                    text = seed.text,
                    agent = seed.agent,
                    startMs = seed.startMs,
                    endMs = expectedEnd,
                    wordTimings = emptyList(),
                    untimedTranslations = seed.untimedTranslations,
                    backgrounds = emptyList()
                )
            }
            expectedStandaloneBgs = emptyList()
        } else {
            // ELRC verification
            data class ElrcLineAnchor(
                val line: DocumentLine,
                val anchorStartMs: Long,
                val isPrimary: Boolean
            )

            val anchors = mutableListOf<ElrcLineAnchor>()
            document.lines.forEach { line ->
                val primary = line.primary
                val primaryText = primary?.fullText()?.normalizeKeepingSpaces().orEmpty()
                val primaryStart = if (primary != null && primaryText.isNotEmpty()) {
                    primary.startMs ?: line.startMs ?: primary.units.mapNotNull { it.startMs }.minOrNull()
                } else {
                    null
                }
                if (primary != null && primaryText.isNotEmpty() && primaryStart != null) {
                    anchors += ElrcLineAnchor(line, primaryStart, isPrimary = true)
                } else if (line.backgrounds.isNotEmpty()) {
                    val minBgStart = line.backgrounds.mapNotNull { bg ->
                        val bgText = bg.fullText().normalizeKeepingSpaces()
                        if (bgText.isEmpty()) null
                        else bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: line.startMs
                    }.minOrNull()
                    if (minBgStart != null) {
                        anchors += ElrcLineAnchor(line, minBgStart, isPrimary = false)
                    }
                }
            }

            val orderedAnchors = if (document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) {
                anchors
            } else {
                anchors.sortedBy { it.anchorStartMs }
            }

            val records = mutableListOf<VerifiedLrcRecord>()
            val standaloneBgs = mutableListOf<VerifiedBgRecord>()

            orderedAnchors.forEachIndexed { pos, anchor ->
                val line = anchor.line
                if (anchor.isPrimary) {
                    val primary = line.primary!!
                    val primaryText = primary.fullText().normalizeKeepingSpaces()
                    val qStart = quantize(anchor.anchorStartMs)!!
                    val singleAgent = primary.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                        ?.takeIf { it == "v1" || it == "v2" }
                    val selectedTr = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
                    val trText = selectedTr?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                    val untimedTrs = if (trText != null && selectedTr.origin == CompanionOrigin.MERGED_LINE) {
                        listOf(trText)
                    } else {
                        emptyList()
                    }

                    val attachedBgs = line.backgrounds.mapNotNull { bg ->
                        toExpectedElrcBgRecord(
                            bg = bg,
                            fallbackStartMs = null,
                            fallbackEndMs = null,
                            quantize = ::quantize
                        )
                    }

                    val wordTimings = if (primary.hasExplicitWordTiming()) {
                        extractExpectedElrcWordTimings(primary, qStart, ::quantize)
                    } else {
                        emptyList()
                    }

                    val rawExplicitEnd = (primary.endMs ?: line.endMs)?.takeIf { it > anchor.anchorStartMs }
                    val qExplicitEnd = quantize(rawExplicitEnd)?.takeIf { it > qStart }
                    val nextLaterQStart = orderedAnchors.drop(pos + 1)
                        .mapNotNull { quantize(it.anchorStartMs) }
                        .firstOrNull { it > qStart }

                    val expectedEnd = if (!primary.hasExplicitWordTiming()) {
                        if (qExplicitEnd != null && (nextLaterQStart == null || qExplicitEnd <= nextLaterQStart)) {
                            qExplicitEnd
                        } else {
                            null
                        }
                    } else {
                        val (lastClosed, rawLastClosedEnd) = inspectLastElrcUnitClosure(primary)
                        val qLastClosedEnd = if (lastClosed) quantize(rawLastClosedEnd) else null
                        val needsStandaloneEnd = qExplicitEnd != null && (
                            !lastClosed || (qLastClosedEnd != null && qExplicitEnd > qLastClosedEnd)
                            )
                        if (needsStandaloneEnd && (nextLaterQStart == null || qExplicitEnd <= nextLaterQStart)) {
                            qExplicitEnd
                        } else {
                            qLastClosedEnd
                        }
                    }

                    records += VerifiedLrcRecord(
                        text = primaryText,
                        agent = singleAgent,
                        startMs = qStart,
                        endMs = expectedEnd,
                        wordTimings = wordTimings,
                        untimedTranslations = untimedTrs,
                        backgrounds = attachedBgs
                    )

                    if (options.emitSameTimestampRomanization) {
                        val romanText = primary.transliterations.firstOrNull()?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                        if (romanText != null) {
                            records += VerifiedLrcRecord(
                                text = romanText,
                                agent = null,
                                startMs = qStart,
                                endMs = null,
                                wordTimings = emptyList(),
                                untimedTranslations = emptyList(),
                                backgrounds = emptyList()
                            )
                        }
                    }
                    if (trText != null && selectedTr.origin != CompanionOrigin.MERGED_LINE) {
                        records += VerifiedLrcRecord(
                            text = trText,
                            agent = null,
                            startMs = qStart,
                            endMs = null,
                            wordTimings = emptyList(),
                            untimedTranslations = emptyList(),
                            backgrounds = emptyList()
                        )
                    }
                } else {
                    val isSingleBg = line.backgrounds.size == 1
                    line.backgrounds.forEach { bg ->
                        val fallbackEnd = if (isSingleBg) line.endMs else null
                        toExpectedElrcBgRecord(
                            bg = bg,
                            fallbackStartMs = line.startMs,
                            fallbackEndMs = fallbackEnd,
                            quantize = ::quantize
                        )?.let { standaloneBgs += it }
                    }
                }
            }

            expectedRecords = records
            expectedStandaloneBgs = standaloneBgs
        }

        // If target format has NO expected retained records (e.g. unanchored background-only doc),
        // an empty output is expected and will be handled by the REQUESTED_FORMAT_EMPTY path.
        if (expectedRecords.isEmpty() && expectedStandaloneBgs.isEmpty()) {
            return VerifiedWrite(result, null)
        }

        if (result.emittedLineCount <= 0 || result.text.isBlank()) return null

        val formatHint = if (format == ExportFormat.ELRC || format == ExportFormat.WORD_LRC) LyricFormat.ELRC else LyricFormat.LRC
        val outcome = LrcDocumentReader.read(result.text, formatHint = formatHint)
        val reparsed = (outcome as? LrcReadOutcome.Parsed)?.loaded?.document ?: return null

        val actualRecords = mutableListOf<VerifiedLrcRecord>()
        val actualStandaloneBgs = mutableListOf<VerifiedBgRecord>()

        reparsed.lines.forEach { line ->
            val primary = line.primary
            if (primary != null) {
                val lineStart = primary.startMs ?: line.startMs ?: return null
                actualRecords += VerifiedLrcRecord(
                    text = primary.fullText().normalizeKeepingSpaces(),
                    agent = primary.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                        ?.takeIf { it == "v1" || it == "v2" },
                    startMs = lineStart,
                    endMs = primary.endMs ?: line.endMs,
                    wordTimings = extractActualLrcWordTimings(primary),
                    untimedTranslations = primary.translations
                        .map { it.fullText().normalizeKeepingSpaces() }
                        .filter { it.isNotEmpty() },
                    backgrounds = line.backgrounds.mapNotNull { bg ->
                        val t = bg.fullText().normalizeKeepingSpaces()
                        if (t.isEmpty()) null else VerifiedBgRecord(
                            text = t,
                            agent = bg.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                                ?.takeIf { it == "v1" || it == "v2" },
                            startMs = bg.startMs,
                            endMs = bg.endMs,
                            wordTimings = extractActualLrcWordTimings(bg)
                        )
                    }
                )
            } else {
                line.backgrounds.forEach { bg ->
                    val t = bg.fullText().normalizeKeepingSpaces()
                    if (t.isNotEmpty()) {
                        actualStandaloneBgs += VerifiedBgRecord(
                            text = t,
                            agent = bg.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                                ?.takeIf { it == "v1" || it == "v2" },
                            startMs = bg.startMs,
                            endMs = bg.endMs,
                            wordTimings = extractActualLrcWordTimings(bg)
                        )
                    }
                }
            }
        }

        if (actualRecords != expectedRecords) return null
        if (actualStandaloneBgs != expectedStandaloneBgs) return null

        // Verify metadata preservation
        if (document.fileOffsetMs != reparsed.fileOffsetMs) return null
        if (!options.stripCreditHeaders) {
            if (document.metadata.title?.trim().orEmpty() != reparsed.metadata.title?.trim().orEmpty()) return null
            if (document.metadata.artist?.trim().orEmpty() != reparsed.metadata.artist?.trim().orEmpty()) return null
            if (document.metadata.album?.trim().orEmpty() != reparsed.metadata.album?.trim().orEmpty()) return null
        }

        return VerifiedWrite(result, reparsed)
    }

    private fun toExpectedElrcBgRecord(
        bg: Vocal,
        fallbackStartMs: Long?,
        fallbackEndMs: Long?,
        quantize: (Long?) -> Long?
    ): VerifiedBgRecord? {
        val bgText = bg.fullText().normalizeKeepingSpaces()
        if (bgText.isEmpty()) return null
        val bgAgent = bg.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
            ?.takeIf { it == "v1" || it == "v2" }
        val bgOwnStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: fallbackStartMs
        val bgOwnEnd = (bg.endMs ?: bg.units.mapNotNull { it.endMs }.maxOrNull() ?: fallbackEndMs)
            ?.takeIf { bgOwnStart == null || it >= bgOwnStart }

        return when {
            bg.hasExplicitWordTiming() -> {
                val wordTimings = extractExpectedElrcWordTimings(bg, null, quantize)
                val qStart = bg.units
                    .firstOrNull { !it.isLineBreak && it.text.isNotEmpty() && it.hasExplicitTiming && it.startMs != null }
                    ?.let { quantize(it.startMs) }
                    ?: wordTimings.firstOrNull()?.startMs
                val (lastClosed, rawLastClosedEnd) = inspectLastElrcUnitClosure(bg)
                val qEnd = if (lastClosed) quantize(rawLastClosedEnd) else null
                VerifiedBgRecord(
                    text = bgText,
                    agent = bgAgent,
                    startMs = qStart,
                    endMs = qEnd,
                    wordTimings = wordTimings
                )
            }
            bgOwnStart != null -> {
                val qStart = quantize(bgOwnStart)!!
                val qEnd = quantize(bgOwnEnd)?.takeIf { it >= qStart }
                VerifiedBgRecord(
                    text = bgText,
                    agent = bgAgent,
                    startMs = qStart,
                    endMs = qEnd,
                    wordTimings = listOf(VerifiedWordTiming(bgText, qStart, qEnd))
                )
            }
            else -> {
                VerifiedBgRecord(
                    text = bgText,
                    agent = bgAgent,
                    startMs = null,
                    endMs = null,
                    wordTimings = emptyList()
                )
            }
        }
    }

    private fun normalizeElrcUnits(vocal: Vocal): List<TextUnit> {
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
        return rawUnits
            .dropWhile { !it.hasExplicitTiming && it.text.isBlank() }
            .dropLastWhile { !it.hasExplicitTiming && it.text.isBlank() }
    }

    private fun inspectLastElrcUnitClosure(vocal: Vocal): Pair<Boolean, Long?> {
        val units = normalizeElrcUnits(vocal)
        val lastNonBlank = units.lastOrNull { it.text.isNotBlank() } ?: return false to null
        val closed = lastNonBlank.hasExplicitTiming && lastNonBlank.startMs != null && lastNonBlank.endMs != null
        return closed to if (closed) lastNonBlank.endMs else null
    }

    private fun extractExpectedElrcWordTimings(
        vocal: Vocal,
        explicitLineStartMs: Long?,
        quantize: (Long?) -> Long?
    ): List<VerifiedWordTiming> {
        if (!vocal.hasExplicitWordTiming()) return emptyList()
        val units = normalizeElrcUnits(vocal)
        val result = mutableListOf<VerifiedWordTiming>()
        var activeStart: Long? = explicitLineStartMs
        val pendingUntimed = StringBuilder()

        for (unit in units) {
            if (unit.hasExplicitTiming && unit.startMs != null) {
                val uStart = quantize(unit.startMs)
                val uEnd = quantize(unit.endMs)
                if (pendingUntimed.isNotEmpty()) {
                    val untimed = pendingUntimed.toString()
                    if (untimed.isNotBlank() && activeStart != null) {
                        result += VerifiedWordTiming(untimed, activeStart, uStart)
                    }
                    pendingUntimed.clear()
                }
                if (unit.text.isNotBlank()) {
                    result += VerifiedWordTiming(unit.text, uStart, uEnd)
                }
                activeStart = uEnd
            } else {
                pendingUntimed.append(unit.text)
            }
        }
        if (pendingUntimed.isNotEmpty()) {
            val untimed = pendingUntimed.toString()
            if (untimed.isNotBlank() && activeStart != null) {
                result += VerifiedWordTiming(untimed, activeStart, null)
            }
        }
        return result
    }

    private fun extractActualLrcWordTimings(vocal: Vocal): List<VerifiedWordTiming> {
        if (!vocal.hasExplicitWordTiming()) return emptyList()
        return vocal.units
            .filter { !it.isLineBreak && it.text.isNotBlank() && it.hasExplicitTiming }
            .map { u ->
                VerifiedWordTiming(
                    text = u.text.replace("\r", "").replace("\n", " "),
                    startMs = u.startMs,
                    endMs = u.endMs
                )
            }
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

    /**
     * Normalizes line endings and trims only outer edges — preserves all meaningful internal
     * whitespace and placeholder symbols (`♪`, `……`).
     */
    private fun String.normalizeKeepingSpaces(): String =
        replace("\r", "")
            .replace("\n", " ")
            .trim()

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
        val notices = LinkedHashSet<String>().apply {
            items.forEach { item ->
                noticeForLossDetail(item.detail)?.let { add(it) }
            }
        }.toList()

        return ImpactSummary(
            items = items,
            primaryCategories = primaryCategories,
            remainingCategoryCount = remainingCount,
            isMinorPrecisionOnly = isMinorPrecisionOnly,
            hasSourceRisk = hasSourceRisk,
            requiresConfirmation = hasSourceRisk || !isMinorPrecisionOnly,
            notices = notices
        )
    }

    private fun noticeForLossDetail(detail: ExportLossDetail): String? = when (detail) {
        ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN ->
            "背景人声将作为普通歌词保留，同一时间的歌词可能合并显示"
        ExportLossDetail.BACKGROUND_VOCALS, ExportLossDetail.EXTRA_BACKGROUNDS ->
            "部分无法定位的背景人声已省略"
        ExportLossDetail.UNREPRESENTED_SOURCE_INFO ->
            "原文件包含未建模或无法安全覆盖的内容，导出副本可能遗漏这些信息"
        ExportLossDetail.WORD_TIMING ->
            "逐字时间结构已省略或简化"
        ExportLossDetail.WORD_GAPS_OR_OVERLAPS ->
            "部分重叠或超界结束时间已调整"
        ExportLossDetail.LINE_TIMING_TO_INLINE ->
            "背景人声仅含行级时间，已转为行内时间标记"
        ExportLossDetail.ROUNDING_COLLISION ->
            "时间精度取整导致不同时间的歌词重合"
        ExportLossDetail.RUBY ->
            "Ruby 注音已省略，保留基字正文"
        ExportLossDetail.TRANSLITERATION ->
            "音译轨已省略"
        ExportLossDetail.EXTRA_TRANSLATIONS ->
            "多余译文轨已省略"
        ExportLossDetail.AGENT_ROLE ->
            "部分歌手角色标识已省略"
        ExportLossDetail.COMPANION_ROLE_AMBIGUOUS ->
            "同刻译文在目标格式中可能与正文混排"
        ExportLossDetail.LANGUAGE_TAG ->
            "语言标签已省略"
        ExportLossDetail.CENTISECOND_ROUNDING ->
            "毫秒时间已取整为厘秒精度"
    }
}
