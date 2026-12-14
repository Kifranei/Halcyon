package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.LrcParser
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
        val impact: ImpactSummary
    ) : ExportPlan
    data class NeedsEdit(val problem: EditProblem) : ExportPlan
    data object GenerationFailed : ExportPlan
}

internal object ExportPlanner {

    private const val MAX_SAMPLE_POSITIONS = 2
    private const val MAX_PRIMARY_CATEGORIES = 2

    fun planExport(
        request: ExportRequest,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult = DocumentFormatWriters::write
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

    private fun planSaveOriginal(
        request: ExportRequest,
        blockingFindings: List<ReadFinding>,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): ExportPlan {
        val document = request.lyrics.document
        val sourceReasons = collectSourceBlockers(request.lyrics.source, request.destination, blockingFindings)
        val originalFormat = toWritableExportFormat(document.sourceFormat)

        if (originalFormat == null) {
            val ttmlResult = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            val allReasons = mergeReasons(sourceReasons, CopyReason.FORMAT_NOT_WRITABLE_IN_PLACE)
            val impact = buildImpactSummary(ttmlResult.losses, blockingFindings, hasSourceRisk = sourceReasons.isNotEmpty())
            return ExportPlan.OfferCopy(
                output = PreparedOutput(
                    format = ExportFormat.TTML,
                    text = ttmlResult.text,
                    revision = request.revision,
                    targetScope = TargetScope.NEW_COPY_ONLY
                ),
                reason = allReasons.first(),
                secondaryReasons = allReasons.drop(1),
                impact = impact
            )
        }

        val originalResult = safeWriteAndVerify(document, originalFormat, request.preferredTranslationLanguage, writer)
            ?: return ExportPlan.GenerationFailed

        // If original format would lose anything or emit 0 lines, switch SaveOriginal to evaluate TTML copy
        // and recompute the impact summary against TTML so avoided losses are not reported.
        if (originalResult.losses.isNotEmpty() || originalResult.emittedLineCount == 0) {
            val ttmlResult = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            if (ttmlResult.emittedLineCount == 0) return ExportPlan.GenerationFailed
            val lossReason = if (originalResult.emittedLineCount == 0) {
                CopyReason.REQUESTED_FORMAT_EMPTY
            } else {
                CopyReason.FORMAT_LOSS_ON_ORIGINAL
            }
            val allReasons = mergeReasons(sourceReasons, lossReason)
            val impact = buildImpactSummary(ttmlResult.losses, blockingFindings, hasSourceRisk = sourceReasons.isNotEmpty())
            return ExportPlan.OfferCopy(
                output = PreparedOutput(
                    format = ExportFormat.TTML,
                    text = ttmlResult.text,
                    revision = request.revision,
                    targetScope = TargetScope.NEW_COPY_ONLY
                ),
                reason = allReasons.first(),
                secondaryReasons = allReasons.drop(1),
                impact = impact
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
        return ExportPlan.OfferCopy(
            output = PreparedOutput(
                format = originalFormat,
                text = originalResult.text,
                revision = request.revision,
                targetScope = TargetScope.NEW_COPY_ONLY
            ),
            reason = effectiveReasons.first(),
            secondaryReasons = effectiveReasons.drop(1),
            impact = impact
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

        val writeResult = safeWriteAndVerify(document, requestedFormat, request.preferredTranslationLanguage, writer)
            ?: return ExportPlan.GenerationFailed

        // If requested format produces an empty lyric file (e.g., background-only exported to LRC),
        // never return an empty file; offer a clearly labeled TTML copy instead.
        if (writeResult.emittedLineCount == 0) {
            if (requestedFormat == ExportFormat.TTML) {
                return ExportPlan.GenerationFailed
            }
            val ttmlResult = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            if (ttmlResult.emittedLineCount == 0) {
                return ExportPlan.GenerationFailed
            }
            val allReasons = mergeReasons(copyReasons, CopyReason.REQUESTED_FORMAT_EMPTY)
            val impact = buildImpactSummary(
                losses = ttmlResult.losses,
                blockingFindings = blockingFindings,
                hasSourceRisk = copyReasons.isNotEmpty()
            )
            return ExportPlan.OfferCopy(
                output = PreparedOutput(
                    format = ExportFormat.TTML,
                    text = ttmlResult.text,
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

    private fun validateDocument(document: LyricDocument): EditProblem? {
        // Check invalid time ranges first so the user is pointed directly to the broken line.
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
            val isPurelyEstimated = line.primary?.isTimingEstimated == true ||
                (line.primary == null && line.backgrounds.isNotEmpty() && line.backgrounds.all { it.isTimingEstimated })
            if (line.effectiveStartMs() == null || isPurelyEstimated) {
                return EditProblem(
                    reason = EditProblemReason.MISSING_REQUIRED_TIMING,
                    position = ReadablePosition.LineNumber(index + 1)
                )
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

    private fun mergeReasons(existing: List<CopyReason>, additional: CopyReason): List<CopyReason> {
        return if (additional in existing) existing else existing + additional
    }

    private fun toWritableExportFormat(format: LyricFormat): ExportFormat? = when (format) {
        LyricFormat.TTML -> ExportFormat.TTML
        LyricFormat.LRC -> ExportFormat.LRC
        LyricFormat.ELRC -> ExportFormat.ELRC
        else -> null
    }

    private fun safeWriteAndVerify(
        document: LyricDocument,
        format: ExportFormat,
        preferredTranslationLanguage: String?,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): FormatWriteResult? {
        val result = runCatching {
            writer(document, format, preferredTranslationLanguage)
        }.getOrNull() ?: return null

        // Structural integrity check: re-parse the generated output and verify every expected
        // primary vocal's text is present per paragraph and in emission order (never fooled by
        // Ruby readings, translations, or duplicated lines).
        val expectedTimedPrimaryLines = document.lines
            .filter { it.effectiveStartMs() != null }
            .let { lines ->
                if (format == ExportFormat.TTML) lines else lines.sortedBy { it.effectiveStartMs()!! }
            }
            .mapNotNull { line ->
                val rawText = line.primary?.fullText().orEmpty()
                if (format != ExportFormat.TTML && rawText.trim().isIgnorableLyricText()) {
                    return@mapNotNull null
                }
                rawText.normalizeForIntegrity().takeIf { it.isNotEmpty() }
            }

        if (expectedTimedPrimaryLines.isNotEmpty()) {
            if (result.emittedLineCount <= 0 || result.text.isBlank()) {
                return null
            }
            if (!verifyEmittedPrimaryLines(result, expectedTimedPrimaryLines, format)) {
                return null
            }
        }

        return result
    }

    private fun verifyEmittedPrimaryLines(
        result: FormatWriteResult,
        expectedPrimaryLines: List<String>,
        format: ExportFormat
    ): Boolean {
        return when (format) {
            ExportFormat.TTML -> {
                val reparsed = TtmlReader.read(result.text)?.document ?: return false
                val actualPrimaryLines = reparsed.lines
                    .filter { it.effectiveStartMs() != null }
                    .mapNotNull { line ->
                        line.primary?.fullText()?.normalizeForIntegrity()?.takeIf { it.isNotEmpty() }
                    }
                actualPrimaryLines == expectedPrimaryLines
            }
            ExportFormat.LRC, ExportFormat.ELRC -> {
                val reparsed = LrcParser.parse(result.text)
                val collidedCentis = result.losses
                    .filter { it.detail == ExportLossDetail.ROUNDING_COLLISION }
                    .mapNotNull { it.timeMs?.div(10L) }
                    .toSet()
                val actualPrimaryLines = buildList {
                    reparsed.lyrics.forEach { line ->
                        val text = line.text.normalizeForIntegrity()
                        if (text.isNotEmpty()) add(text)
                        val centi = (line.timeMs + reparsed.offset).coerceAtLeast(0L) / 10L
                        if (centi in collidedCentis) {
                            val merged = line.translation?.normalizeForIntegrity().orEmpty()
                            if (merged.isNotEmpty()) add(merged)
                        }
                    }
                }
                actualPrimaryLines == expectedPrimaryLines
            }
        }
    }

    private fun String.normalizeForIntegrity(): String =
        replace("\r", "")
            .replace("\n", " ")
            .replace(Regex("\\s+"), "")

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
