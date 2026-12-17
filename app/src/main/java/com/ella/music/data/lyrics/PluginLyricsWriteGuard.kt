package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.ImpactSummary
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.toExportFormat
import com.ella.music.plugin.source.toLyricDocument

internal sealed interface PluginWriteTarget {
    data object EmbeddedTtmlTag : PluginWriteTarget
    data object EmbeddedLyricsTag : PluginWriteTarget
    data class Sidecar(val format: LyricsSidecarFormat, val fileName: String) : PluginWriteTarget
}

internal data class PluginWriteInspection(
    val targetHasExistingContent: Boolean,
    val targetDigest: String
)

internal data class PluginWritePlan(
    val songId: Long,
    val songPath: String,
    val target: PluginWriteTarget,
    val content: String,
    val contentDigest: String,
    val initialTargetDigest: String,
    val targetHasExistingContent: Boolean,
    val impactSummary: ImpactSummary
) {
    val requiresConfirmation: Boolean
        get() = targetHasExistingContent || !impactSummary.isEmpty()
}

internal sealed interface PluginWritePrepareOutcome {
    data class Planned(val plan: PluginWritePlan) : PluginWritePrepareOutcome
    data object EmptyOrConvertFailed : PluginWritePrepareOutcome
}

/**
 * Pure-Kotlin write guard for [PluginLyricsMatchSheet].
 *
 * Separates content selection, conversion-loss analysis (via [ExportPlanner]), and
 * target-state binding/re-verification so every write protection rule is unit-testable.
 */
internal object PluginLyricsWriteGuard {

    fun digestOf(text: String?): String {
        val normalized = text?.takeIf { it.isNotBlank() } ?: return ""
        return LyricDocumentLoader.sha256Hex(normalized)
    }

    fun prepareWritePlan(
        songId: Long,
        songPath: String,
        target: PluginWriteTarget,
        previewText: String,
        previewEdited: Boolean,
        result: PluginLyricsResult?,
        options: PluginLyricsRenderOptions,
        inspection: PluginWriteInspection
    ): PluginWritePrepareOutcome {
        val content = resolveContentForTarget(
            target = target,
            previewText = previewText,
            previewEdited = previewEdited,
            result = result,
            options = options
        )
        if (content.isBlank()) {
            return PluginWritePrepareOutcome.EmptyOrConvertFailed
        }

        val sourceDoc = resolveSourceDocument(
            previewText = previewText,
            previewEdited = previewEdited,
            result = result
        )
        val targetExportFormat = resolveTargetExportFormat(
            target = target,
            content = content,
            options = options,
            sourceDoc = sourceDoc
        )
        val impact = if (sourceDoc != null) {
            evaluateConversionImpact(sourceDoc, targetExportFormat, options)
        } else {
            ImpactSummary.EMPTY
        }

        return PluginWritePrepareOutcome.Planned(
            PluginWritePlan(
                songId = songId,
                songPath = songPath,
                target = target,
                content = content,
                contentDigest = LyricDocumentLoader.sha256Hex(content),
                initialTargetDigest = inspection.targetDigest,
                targetHasExistingContent = inspection.targetHasExistingContent,
                impactSummary = impact
            )
        )
    }

    /**
     * Verifies that the active song and target content digest still match the confirmed [plan]
     * right before committing (including after returning from a system write-permission prompt).
     */
    fun verifyBeforeCommit(
        plan: PluginWritePlan,
        currentSongId: Long,
        currentSongPath: String,
        currentTargetDigest: String
    ): Boolean {
        return plan.songId == currentSongId &&
            plan.songPath == currentSongPath &&
            plan.initialTargetDigest == currentTargetDigest
    }

    private fun resolveContentForTarget(
        target: PluginWriteTarget,
        previewText: String,
        previewEdited: Boolean,
        result: PluginLyricsResult?,
        options: PluginLyricsRenderOptions
    ): String {
        return when (target) {
            is PluginWriteTarget.Sidecar -> LyricsSidecarConverter.fromMatchedLyrics(
                target = target.format,
                previewText = previewText,
                result = result,
                options = options,
                previewEdited = previewEdited
            )
            PluginWriteTarget.EmbeddedTtmlTag -> {
                val trimmed = previewText.trim()
                if (previewEdited) {
                    if (trimmed.isEmpty()) ""
                    else if (LyricsSidecarConverter.looksLikeTtml(trimmed)) trimmed
                    else LyricsSidecarConverter.convert(trimmed, LyricsSidecarFormat.TTML, options)
                } else {
                    if (trimmed.isNotEmpty() && LyricsSidecarConverter.looksLikeTtml(trimmed)) trimmed
                    else LyricsSidecarConverter.fromMatchedLyrics(
                        target = LyricsSidecarFormat.TTML,
                        previewText = previewText,
                        result = result,
                        options = options,
                        previewEdited = false
                    )
                }
            }
            PluginWriteTarget.EmbeddedLyricsTag -> previewText.trim()
        }
    }

    private fun resolveSourceDocument(
        previewText: String,
        previewEdited: Boolean,
        result: PluginLyricsResult?
    ): LyricDocument? {
        val source = LyricSource.Online(provider = "plugin")
        if (previewEdited) {
            return previewText.trim().takeIf { it.isNotEmpty() }?.let {
                LyricDocumentLoader.load(it, source)?.document
            }
        }
        return result?.toLyricDocument()
            ?: previewText.trim().takeIf { it.isNotEmpty() }?.let {
                LyricDocumentLoader.load(it, source)?.document
            }
    }

    private fun resolveTargetExportFormat(
        target: PluginWriteTarget,
        content: String,
        options: PluginLyricsRenderOptions,
        sourceDoc: LyricDocument?
    ): ExportFormat {
        return when (target) {
            PluginWriteTarget.EmbeddedTtmlTag -> ExportFormat.TTML
            is PluginWriteTarget.Sidecar -> when (target.format) {
                LyricsSidecarFormat.TTML -> ExportFormat.TTML
                LyricsSidecarFormat.LRC -> {
                    val hasWordTiming = sourceDoc?.lines?.any { line ->
                        line.primary?.hasExplicitWordTiming() == true ||
                            line.backgrounds.any { it.hasExplicitWordTiming() }
                    } == true
                    if (hasWordTiming) ExportFormat.ELRC else ExportFormat.LRC
                }
            }
            PluginWriteTarget.EmbeddedLyricsTag -> {
                if (LyricsSidecarConverter.looksLikeTtml(content)) {
                    ExportFormat.TTML
                } else if (sourceDoc != null) {
                    options.format.toExportFormat(sourceDoc)
                } else {
                    when (options.format) {
                        PluginLyricsRenderFormat.TTML -> ExportFormat.TTML
                        PluginLyricsRenderFormat.WORD_LRC -> ExportFormat.WORD_LRC
                        PluginLyricsRenderFormat.ENHANCED_LRC -> ExportFormat.ELRC
                        PluginLyricsRenderFormat.PLAIN_LRC,
                        PluginLyricsRenderFormat.AUTO -> ExportFormat.LRC
                    }
                }
            }
        }
    }

    private fun evaluateConversionImpact(
        sourceDoc: LyricDocument,
        targetFormat: ExportFormat,
        options: PluginLyricsRenderOptions
    ): ImpactSummary {
        if (targetFormat == ExportFormat.TTML && options.includeTranslation && options.includeRomanization) {
            return ImpactSummary.EMPTY
        }
        val filteredDoc = DocumentFormatWriters.filterDocumentCompanions(
            document = sourceDoc,
            includeTranslation = options.includeTranslation,
            includeRomanization = options.includeRomanization
        )
        val request = ExportRequest(
            lyrics = LoadedLyrics(
                document = filteredDoc,
                source = LyricSource.Online(provider = "plugin")
            ),
            revision = 1L,
            original = null,
            intent = ExportIntent.ExportCopy(targetFormat),
            destination = TargetState.NewCopyTarget
        )
        return when (val plan = ExportPlanner.planExport(request)) {
            is ExportPlan.OfferCopy -> plan.impact
            else -> ImpactSummary.EMPTY
        }
    }
}
