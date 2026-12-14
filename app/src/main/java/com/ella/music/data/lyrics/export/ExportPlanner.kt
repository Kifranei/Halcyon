package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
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

    private fun planSaveOriginal(
        request: ExportRequest,
        blockingFindings: List<ReadFinding>,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): ExportPlan {
        val document = request.lyrics.document
        val sourceReasons = collectSourceBlockers(request.lyrics.source, request.destination, blockingFindings)
        val originalFormat = toWritableExportFormat(document.sourceFormat)

        if (originalFormat == null) {
            val ttmlVerified = safeWriteAndVerify(document, ExportFormat.TTML, request.preferredTranslationLanguage, writer)
                ?: return ExportPlan.GenerationFailed
            val allReasons = mergeReasons(sourceReasons, CopyReason.FORMAT_NOT_WRITABLE_IN_PLACE)
            val impact = buildImpactSummary(ttmlVerified.result.losses, blockingFindings, hasSourceRisk = sourceReasons.isNotEmpty())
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

    private fun validateDocument(document: LyricDocument): EditProblem? {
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
     * Never relies on playback heuristics (`LrcParser.parse`), never skips `♪` placeholders,
     * never collapses meaningful spaces, and never recovers dropped primary lines from translations.
     */
    private fun safeWriteAndVerify(
        document: LyricDocument,
        format: ExportFormat,
        preferredTranslationLanguage: String?,
        writer: (LyricDocument, ExportFormat, String?) -> FormatWriteResult
    ): VerifiedWrite? {
        val result = runCatching {
            writer(document, format, preferredTranslationLanguage)
        }.getOrNull() ?: return null

        return when (format) {
            ExportFormat.TTML -> verifyTtmlWrite(document, result)
            ExportFormat.LRC, ExportFormat.ELRC -> verifyLrcOrElrcWrite(
                document = document,
                result = result,
                format = format,
                preferredTranslationLanguage = preferredTranslationLanguage
            )
        }
    }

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

        val expectedPrimaryTexts = expectedLines.mapNotNull { line ->
            line.primary?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
        }
        val actualPrimaryTexts = actualLines.mapNotNull { line ->
            line.primary?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
        }
        if (actualPrimaryTexts != expectedPrimaryTexts) return null

        // Verify background counts & texts per line
        val expectedBgLists = expectedLines.map { line ->
            line.backgrounds.map { it.fullText().normalizeKeepingSpaces() }.filter { it.isNotEmpty() }
        }
        val actualBgLists = actualLines.map { line ->
            line.backgrounds.map { it.fullText().normalizeKeepingSpaces() }.filter { it.isNotEmpty() }
        }
        if (actualBgLists != expectedBgLists) return null

        // Verify transliteration & translation track counts per primary vocal (catches merged tracks!)
        val expectedPrimaryTrackCounts = expectedLines.mapNotNull { line ->
            line.primary?.let { p ->
                val trCount = p.translations.count { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
                val tlCount = p.transliterations.count { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
                trCount to tlCount
            }
        }
        val actualPrimaryTrackCounts = actualLines.mapNotNull { line ->
            line.primary?.let { p ->
                val trCount = p.translations.count { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
                val tlCount = p.transliterations.count { it.fullText().normalizeKeepingSpaces().isNotEmpty() }
                trCount to tlCount
            }
        }
        if (actualPrimaryTrackCounts != expectedPrimaryTrackCounts) return null

        // Verify core metadata
        if (document.fileOffsetMs != reparsed.fileOffsetMs) return null
        if (document.metadata.title?.trim().orEmpty() != reparsed.metadata.title?.trim().orEmpty()) return null
        if (document.metadata.artist?.trim().orEmpty() != reparsed.metadata.artist?.trim().orEmpty()) return null
        if (document.metadata.album?.trim().orEmpty() != reparsed.metadata.album?.trim().orEmpty()) return null

        return VerifiedWrite(result, reparsed)
    }

    private data class ExpectedLrcRecord(
        val text: String,
        val agent: String?,
        val untimedTranslations: List<String>,
        val backgroundTexts: List<String>
    )

    private fun verifyLrcOrElrcWrite(
        document: LyricDocument,
        result: FormatWriteResult,
        format: ExportFormat,
        preferredTranslationLanguage: String?
    ): VerifiedWrite? {
        val eligible = document.lines
            .filter { it.hasSingableContent() && it.effectiveStartMs() != null }
            .let { lines ->
                if (document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) {
                    lines
                } else {
                    lines.sortedBy { it.effectiveStartMs()!! }
                }
            }

        val expectedRecords = mutableListOf<ExpectedLrcRecord>()
        val expectedStandaloneBgs = mutableListOf<String>()

        eligible.forEach { line ->
            val primary = line.primary
            val primaryText = primary?.fullText()?.normalizeKeepingSpaces().orEmpty()
            val firstBgText = if (format == ExportFormat.ELRC) {
                line.backgrounds.firstOrNull()?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val bgTrText = if (format == ExportFormat.ELRC && firstBgText != null) {
                selectDefaultTranslation(line.backgrounds.first().translations, preferredTranslationLanguage)
                    ?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }

            if (primary != null && primaryText.isNotEmpty()) {
                val singleAgent = primary.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                    ?.takeIf { it == "v1" || it == "v2" }
                val selectedTr = selectDefaultTranslation(primary.translations, preferredTranslationLanguage)
                val trText = selectedTr?.fullText()?.normalizeKeepingSpaces()?.takeIf { it.isNotEmpty() }
                val untimedTrs = if (trText != null && selectedTr.origin == CompanionOrigin.MERGED_LINE) {
                    listOf(trText)
                } else {
                    emptyList()
                }
                val attachedBgs = buildList {
                    if (firstBgText != null && trText == null) {
                        add(firstBgText)
                        if (bgTrText != null) add(bgTrText)
                    }
                }
                expectedRecords += ExpectedLrcRecord(
                    text = primaryText,
                    agent = singleAgent,
                    untimedTranslations = untimedTrs,
                    backgroundTexts = attachedBgs
                )
                if (trText != null && selectedTr.origin != CompanionOrigin.MERGED_LINE) {
                    // When a same-timestamp translation line sits between primary and [bg:...],
                    // LrcDocumentReader attaches [bg:...] to that same-timestamp line.
                    val bgsOnTr = buildList {
                        if (firstBgText != null) {
                            add(firstBgText)
                            if (bgTrText != null) add(bgTrText)
                        }
                    }
                    expectedRecords += ExpectedLrcRecord(
                        text = trText,
                        agent = null,
                        untimedTranslations = emptyList(),
                        backgroundTexts = bgsOnTr
                    )
                } else if (trText != null && firstBgText != null) {
                    // Untimed translation line followed by same-timestamp [bg:...] attaches to primary.
                    val last = expectedRecords.removeAt(expectedRecords.lastIndex)
                    expectedRecords += last.copy(
                        backgroundTexts = buildList {
                            add(firstBgText)
                            if (bgTrText != null) add(bgTrText)
                        }
                    )
                }
            } else if (firstBgText != null) {
                expectedStandaloneBgs += firstBgText
                if (bgTrText != null) expectedStandaloneBgs += bgTrText
            }
        }

        // If target format has NO expected retained records (e.g. background-only doc exported to LRC),
        // an empty output is expected and will be handled by the REQUESTED_FORMAT_EMPTY path.
        if (expectedRecords.isEmpty() && expectedStandaloneBgs.isEmpty()) {
            return VerifiedWrite(result, null)
        }

        if (result.emittedLineCount <= 0 || result.text.isBlank()) return null

        val formatHint = if (format == ExportFormat.ELRC) LyricFormat.ELRC else LyricFormat.LRC
        val outcome = LrcDocumentReader.read(result.text, formatHint = formatHint)
        val reparsed = (outcome as? LrcReadOutcome.Parsed)?.loaded?.document ?: return null

        val actualRecords = mutableListOf<ExpectedLrcRecord>()
        val actualStandaloneBgs = mutableListOf<String>()

        reparsed.lines.forEach { line ->
            val primary = line.primary
            if (primary != null) {
                actualRecords += ExpectedLrcRecord(
                    text = primary.fullText().normalizeKeepingSpaces(),
                    agent = primary.agentIds.singleOrNull()?.lowercase(Locale.ROOT)
                        ?.takeIf { it == "v1" || it == "v2" },
                    untimedTranslations = primary.translations
                        .map { it.fullText().normalizeKeepingSpaces() }
                        .filter { it.isNotEmpty() },
                    backgroundTexts = line.backgrounds
                        .map { it.fullText().normalizeKeepingSpaces() }
                        .filter { it.isNotEmpty() }
                )
            } else {
                line.backgrounds.forEach { bg ->
                    val t = bg.fullText().normalizeKeepingSpaces()
                    if (t.isNotEmpty()) actualStandaloneBgs += t
                }
            }
        }

        if (actualRecords != expectedRecords) return null
        if (actualStandaloneBgs != expectedStandaloneBgs) return null

        // Verify metadata preservation
        if (document.fileOffsetMs != reparsed.fileOffsetMs) return null
        if (document.metadata.title?.trim().orEmpty() != reparsed.metadata.title?.trim().orEmpty()) return null
        if (document.metadata.artist?.trim().orEmpty() != reparsed.metadata.artist?.trim().orEmpty()) return null
        if (document.metadata.album?.trim().orEmpty() != reparsed.metadata.album?.trim().orEmpty()) return null

        return VerifiedWrite(result, reparsed)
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
