package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.lyrics.export.DocumentWriteOptions
import com.ella.music.data.lyrics.export.EditProblem
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ImpactSummary
import com.ella.music.data.lyrics.export.VerifiedFormatOutput
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.toExportFormat

internal sealed interface PluginWriteTarget {
    data object EmbeddedTtmlTag : PluginWriteTarget
    data object EmbeddedLyricsTag : PluginWriteTarget
    data class Sidecar(val format: LyricsSidecarFormat, val fileName: String) : PluginWriteTarget
}

/**
 * Immutable candidate document snapshot held by the match sheet session.
 *
 * Passthrough to raw plugin text is only allowed when [confirmedDocument] is semantically
 * equal to [originalDocument] (verified via [LyricDocumentSemantics]) and no companion
 * filtering or format conversion is required.
 */
internal data class PluginCandidateDocument(
    val candidateKey: String,
    val rawResult: PluginLyricsResult?,
    val originalDocument: LyricDocument,
    val confirmedDocument: LyricDocument = originalDocument,
    val version: Long = 0L
) {
    val isSemanticallyEdited: Boolean
        get() = !LyricDocumentSemantics.areSemanticallyEqual(originalDocument, confirmedDocument)
}

internal data class PluginWritePlan(
    val sessionId: String,
    val songId: Long,
    val songPath: String,
    val candidateKey: String,
    val documentVersion: Long,
    val options: PluginLyricsRenderOptions,
    val target: PluginWriteTarget,
    val actualFormat: ExportFormat,
    val content: String,
    val contentDigest: String,
    val reparsedDocument: LyricDocument?,
    val targetSnapshot: WriteTargetSnapshot,
    val impactSummary: ImpactSummary,
    val isCrossFormatPreview: Boolean
) {
    val initialTargetInspection: TargetInspectionResult
        get() = targetSnapshot.inspection

    val targetHasExistingContent: Boolean
        get() = targetSnapshot.inspection is TargetInspectionResult.Occupied

    val targetMultiValueConflict: Boolean
        get() = (targetSnapshot.inspection as? TargetInspectionResult.Occupied)?.keyValueCount?.let { it > 1 } == true

    val requiresConfirmation: Boolean
        get() = targetHasExistingContent || !impactSummary.isEmpty() || isCrossFormatPreview
}

internal sealed interface PluginWritePrepareOutcome {
    data class Planned(val plan: PluginWritePlan) : PluginWritePrepareOutcome
    data class TargetUnreadable(val reason: String? = null) : PluginWritePrepareOutcome
    data class NeedsEdit(val problem: EditProblem) : PluginWritePrepareOutcome
    data object EmptyOrConvertFailed : PluginWritePrepareOutcome
}

internal sealed interface PluginTagApplyOutcome {
    data class Ready(
        val format: ExportFormat,
        val text: String,
        val isTtml: Boolean,
        val reparsedDocument: LyricDocument?,
        val impactSummary: ImpactSummary
    ) : PluginTagApplyOutcome
    data class NeedsEdit(val problem: EditProblem) : PluginTagApplyOutcome
    data object EmptyOrConvertFailed : PluginTagApplyOutcome
}

/**
 * Pure-Kotlin single-step generation, round-trip verification, and write guard for
 * [com.ella.music.ui.player.PluginLyricsMatchSheet].
 *
 * The exact same [ExportPlanner.generateAndVerify] result produces the preview document,
 * loss summary, and written text — eliminating any divergence between what is previewed,
 * what is confirmed, and what is written to disk/tags.
 */
internal object PluginLyricsWriteGuard {

    fun digestOf(text: String?): String {
        val normalized = text?.takeIf { it.isNotBlank() } ?: return ""
        return LyricDocumentLoader.sha256Hex(normalized)
    }

    /**
     * Generates and verifies the output for the currently selected preview options.
     * Used both to render the readable preview (from `reparsedDocument`) and to check losses.
     */
    fun generatePreview(
        candidate: PluginCandidateDocument,
        options: PluginLyricsRenderOptions
    ): VerifiedFormatOutput? {
        val format = options.format.toExportFormat(candidate.confirmedDocument)
        return generateSingleStep(candidate, format, options)
    }

    /**
     * Validates and generates the final text to apply into the metadata tag editor form.
     */
    fun prepareApplyForTagEditor(
        candidate: PluginCandidateDocument,
        options: PluginLyricsRenderOptions
    ): PluginTagApplyOutcome {
        ExportPlanner.validateDocument(candidate.confirmedDocument)?.let { problem ->
            return PluginTagApplyOutcome.NeedsEdit(problem)
        }
        val format = options.format.toExportFormat(candidate.confirmedDocument)
        val verified = generateSingleStep(candidate, format, options)
            ?: return PluginTagApplyOutcome.EmptyOrConvertFailed
        return PluginTagApplyOutcome.Ready(
            format = verified.format,
            text = verified.text,
            isTtml = verified.format == ExportFormat.TTML,
            reparsedDocument = verified.reparsedDocument,
            impactSummary = verified.impact
        )
    }

    fun prepareWritePlan(
        sessionId: String,
        songId: Long,
        songPath: String,
        candidate: PluginCandidateDocument,
        target: PluginWriteTarget,
        options: PluginLyricsRenderOptions,
        targetSnapshot: WriteTargetSnapshot
    ): PluginWritePrepareOutcome {
        val inspection = targetSnapshot.inspection
        if (inspection is TargetInspectionResult.Unreadable) {
            return PluginWritePrepareOutcome.TargetUnreadable(inspection.reason)
        }
        ExportPlanner.validateDocument(candidate.confirmedDocument)?.let { problem ->
            return PluginWritePrepareOutcome.NeedsEdit(problem)
        }

        val previewFormat = options.format.toExportFormat(candidate.confirmedDocument)
        val targetFormat = resolveTargetExportFormat(
            target = target,
            options = options,
            document = candidate.confirmedDocument
        )
        val verified = generateSingleStep(candidate, targetFormat, options)
            ?: return PluginWritePrepareOutcome.EmptyOrConvertFailed

        return PluginWritePrepareOutcome.Planned(
            PluginWritePlan(
                sessionId = sessionId,
                songId = songId,
                songPath = songPath,
                candidateKey = candidate.candidateKey,
                documentVersion = candidate.version,
                options = options,
                target = target,
                actualFormat = verified.format,
                content = verified.text,
                contentDigest = LyricDocumentLoader.sha256Hex(verified.text),
                reparsedDocument = verified.reparsedDocument,
                targetSnapshot = targetSnapshot,
                impactSummary = verified.impact,
                isCrossFormatPreview = verified.format != previewFormat
            )
        )
    }

    /**
     * Verifies right before committing (including after returning from a system write-permission
     * prompt) that the active session, song, candidate, document version, render options,
     * content digest, and target snapshot all still match.
     * Unreadable targets are always rejected as [TargetVerificationOutcome.UNVERIFIABLE].
     */
    fun verifyBeforeCommit(
        plan: PluginWritePlan,
        currentSessionId: String,
        currentSongId: Long,
        currentSongPath: String,
        currentCandidateKey: String,
        currentDocumentVersion: Long,
        currentOptions: PluginLyricsRenderOptions,
        currentTargetSnapshot: WriteTargetSnapshot?,
        currentContentDigest: String = plan.contentDigest
    ): TargetVerificationOutcome {
        if (plan.sessionId != currentSessionId ||
            plan.songId != currentSongId ||
            plan.songPath != currentSongPath ||
            plan.candidateKey != currentCandidateKey ||
            plan.documentVersion != currentDocumentVersion ||
            plan.options != currentOptions ||
            plan.contentDigest != currentContentDigest
        ) {
            return TargetVerificationOutcome.CONFLICT
        }
        return verifyTargetSnapshot(plan.targetSnapshot, currentTargetSnapshot)
    }

    internal fun resolveTargetExportFormat(
        target: PluginWriteTarget,
        options: PluginLyricsRenderOptions,
        document: LyricDocument
    ): ExportFormat = when (target) {
        PluginWriteTarget.EmbeddedTtmlTag -> ExportFormat.TTML
        is PluginWriteTarget.Sidecar -> when (target.format) {
            LyricsSidecarFormat.TTML -> ExportFormat.TTML
            LyricsSidecarFormat.LRC -> when (options.format) {
                PluginLyricsRenderFormat.PLAIN_LRC -> ExportFormat.LRC
                PluginLyricsRenderFormat.WORD_LRC -> ExportFormat.WORD_LRC
                PluginLyricsRenderFormat.ENHANCED_LRC -> ExportFormat.ELRC
                PluginLyricsRenderFormat.TTML,
                PluginLyricsRenderFormat.AUTO -> {
                    val hasWordTiming = document.lines.any { line ->
                        line.primary?.hasExplicitWordTiming() == true ||
                            line.backgrounds.any { it.hasExplicitWordTiming() }
                    }
                    if (hasWordTiming) ExportFormat.ELRC else ExportFormat.LRC
                }
            }
        }
        PluginWriteTarget.EmbeddedLyricsTag -> options.format.toExportFormat(document)
    }

    private fun generateSingleStep(
        candidate: PluginCandidateDocument,
        targetFormat: ExportFormat,
        options: PluginLyricsRenderOptions
    ): VerifiedFormatOutput? {
        // Passthrough is ONLY allowed when:
        // 1. User has not made any semantic edit compared to originalDocument,
        // 2. Target format matches the raw TTML source format (same format, no conversion), and
        // 3. No companion filtering is requested (both translation & romanization included).
        if (!candidate.isSemanticallyEdited &&
            targetFormat == ExportFormat.TTML &&
            options.includeTranslation &&
            options.includeRomanization
        ) {
            val rawTtml = candidate.rawResult?.rawTtml?.trim().orEmpty()
            if (rawTtml.isNotEmpty() && LyricsSidecarConverter.looksLikeTtml(rawTtml)) {
                val reparsed = LyricDocumentLoader.load(
                    rawContent = rawTtml,
                    source = LyricSource.Online(provider = "plugin")
                )?.document
                if (reparsed != null && reparsed.lines.isNotEmpty()) {
                    return VerifiedFormatOutput(
                        format = ExportFormat.TTML,
                        text = rawTtml,
                        reparsedDocument = reparsed,
                        impact = ImpactSummary.EMPTY,
                        losses = emptyList(),
                        emittedLineCount = reparsed.lines.size
                    )
                }
            }
        }

        val docForWrite = if (targetFormat == ExportFormat.TTML) {
            candidate.confirmedDocument.copy(xmlSpacePreserve = true)
        } else {
            candidate.confirmedDocument
        }

        return ExportPlanner.generateAndVerify(
            document = docForWrite,
            format = targetFormat,
            options = DocumentWriteOptions(
                includeTranslation = options.includeTranslation,
                includeRomanization = options.includeRomanization,
                stripCreditHeaders = true,
                emitSameTimestampRomanization = options.includeRomanization
            )
        )?.let { verified ->
            verified.copy(text = verified.text.trim())
        }
    }
}
