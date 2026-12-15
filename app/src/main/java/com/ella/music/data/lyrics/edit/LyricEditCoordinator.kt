package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.EditProblem
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.ImpactSummary
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState

internal sealed interface PendingWriteDestination {
    data class Original(val source: LyricSource) : PendingWriteDestination
    data class NewAudioTag(val songPath: String) : PendingWriteDestination
    data class ExportUri(val uri: String) : PendingWriteDestination
}

internal data class PendingWriteOperation(
    val output: PreparedOutput,
    val destination: PendingWriteDestination,
    val expectedOriginalSnapshot: OriginalSnapshot? = null
)

internal sealed interface SaveDecision {
    data object Unchanged : SaveDecision
    data class NeedsEdit(val problem: EditProblem) : SaveDecision
    data object GenerationFailed : SaveDecision
    data class Saved(
        val updatedSource: LyricSource,
        val newSnapshot: OriginalSnapshot,
        val format: ExportFormat
    ) : SaveDecision

    data class NeedPermission(
        val targetPath: String,
        val pendingOp: PendingWriteOperation,
        val permissionPayload: Any? = null
    ) : SaveDecision

    data class ConflictExternallyModified(
        val recommendedCopy: PreparedOutput
    ) : SaveDecision

    data class ConfirmLossyOverwrite(
        val recommendedCopy: PreparedOutput,
        val forceOutput: PreparedOutput,
        val lossImpact: ImpactSummary?,
        val reason: CopyReason,
        val expectedOriginalSnapshot: OriginalSnapshot? = null
    ) : SaveDecision

    data class ReadOnlyMustChooseTarget(
        val recommendedCopy: PreparedOutput,
        val reason: CopyReason,
        val canWriteAudioTag: Boolean
    ) : SaveDecision

    data class ExportReadyForPicker(
        val output: PreparedOutput,
        val lossImpact: ImpactSummary?
    ) : SaveDecision

    data class Failed(val message: String? = null) : SaveDecision
}

/**
 * Pure Kotlin save/export coordinator.
 *
 * Enforces all write-protection invariants:
 * - Semantic unchanged check avoids any disk/tag IO on SaveOriginal.
 * - Re-reads the original bypassing cache before writing to detect external modifications.
 * - Runs [ExportPlanner.planExport] before requesting any permission or opening any write stream.
 * - Strictly blocks in-place overwrite for read-only/ambiguous/externally-modified sources.
 * - Surfaces writable-but-lossy saves as [SaveDecision.ConfirmLossyOverwrite] for 3s confirmation.
 * - Invalidates caches after successful writes.
 */
internal class LyricEditCoordinator(
    private val storage: LyricEditStorage
) {

    suspend fun requestSaveOriginal(
        state: LyricEditState,
        openedSnapshot: OriginalSnapshot?,
        songPath: String?,
        allowWriteAudioTag: Boolean = true
    ): SaveDecision {
        // Fast path: semantic equality -> zero IO.
        if (LyricDocumentSemantics.areSemanticallyEqual(state.baselineDocument, state.document)) {
            return SaveDecision.Unchanged
        }

        if (state.source.isReadOnly) {
            val plan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = state.loaded,
                    revision = state.revision,
                    original = state.baselineDocument,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalReadOnly
                )
            )
            return when (plan) {
                ExportPlan.Unchanged -> SaveDecision.Unchanged
                is ExportPlan.NeedsEdit -> SaveDecision.NeedsEdit(plan.problem)
                ExportPlan.GenerationFailed -> SaveDecision.GenerationFailed
                is ExportPlan.Ready -> SaveDecision.ReadOnlyMustChooseTarget(
                    recommendedCopy = plan.output,
                    reason = CopyReason.SOURCE_READ_ONLY,
                    canWriteAudioTag = allowWriteAudioTag && !songPath.isNullOrBlank()
                )
                is ExportPlan.OfferCopy -> SaveDecision.ReadOnlyMustChooseTarget(
                    recommendedCopy = plan.output,
                    reason = plan.reason,
                    canWriteAudioTag = allowWriteAudioTag && !songPath.isNullOrBlank()
                )
            }
        }

        val targetState = verifyOriginalUnchanged(state.source, openedSnapshot)
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = state.loaded,
                revision = state.revision,
                original = state.baselineDocument,
                intent = ExportIntent.SaveOriginal,
                destination = targetState
            )
        )

        return when (plan) {
            ExportPlan.Unchanged -> SaveDecision.Unchanged
            is ExportPlan.NeedsEdit -> SaveDecision.NeedsEdit(plan.problem)
            ExportPlan.GenerationFailed -> SaveDecision.GenerationFailed
            is ExportPlan.Ready -> executePendingWrite(
                PendingWriteOperation(
                    output = plan.output,
                    destination = PendingWriteDestination.Original(state.source),
                    expectedOriginalSnapshot = openedSnapshot
                ),
                songPath = songPath
            )
            is ExportPlan.OfferCopy -> {
                if (plan.reason == CopyReason.SOURCE_MODIFIED_EXTERNALLY ||
                    CopyReason.SOURCE_MODIFIED_EXTERNALLY in plan.secondaryReasons
                ) {
                    SaveDecision.ConflictExternallyModified(recommendedCopy = plan.output)
                } else if (plan.canForceOverwriteOriginal && plan.forceOverwriteOutput != null) {
                    SaveDecision.ConfirmLossyOverwrite(
                        recommendedCopy = plan.output,
                        forceOutput = plan.forceOverwriteOutput,
                        lossImpact = plan.forceOverwriteImpact ?: plan.impact,
                        reason = plan.reason,
                        expectedOriginalSnapshot = openedSnapshot
                    )
                } else {
                    SaveDecision.ReadOnlyMustChooseTarget(
                        recommendedCopy = plan.output,
                        reason = plan.reason,
                        canWriteAudioTag = allowWriteAudioTag && !songPath.isNullOrBlank()
                    )
                }
            }
        }
    }

    suspend fun executeForceOverwrite(
        source: LyricSource,
        forceOutput: PreparedOutput,
        songPath: String?,
        expectedOriginalSnapshot: OriginalSnapshot? = null,
        recommendedCopy: PreparedOutput = forceOutput.copy(targetScope = TargetScope.NEW_COPY_ONLY)
    ): SaveDecision {
        if (source.isReadOnly) {
            return SaveDecision.Failed("Read-only source cannot be overwritten")
        }
        if (expectedOriginalSnapshot != null) {
            when (verifyOriginalUnchanged(source, expectedOriginalSnapshot)) {
                TargetState.OriginalUnchanged -> Unit
                TargetState.OriginalModifiedExternally -> {
                    return SaveDecision.ConflictExternallyModified(recommendedCopy = recommendedCopy)
                }
                else -> {
                    return SaveDecision.ReadOnlyMustChooseTarget(
                        recommendedCopy = recommendedCopy,
                        reason = CopyReason.SOURCE_AMBIGUOUS,
                        canWriteAudioTag = !songPath.isNullOrBlank()
                    )
                }
            }
        }
        return executePendingWrite(
            PendingWriteOperation(
                output = forceOutput,
                destination = PendingWriteDestination.Original(source),
                expectedOriginalSnapshot = expectedOriginalSnapshot
            ),
            songPath = songPath
        )
    }

    suspend fun requestWriteToNewAudioTag(
        state: LyricEditState,
        format: ExportFormat,
        songPath: String
    ): SaveDecision {
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = state.loaded,
                revision = state.revision,
                original = state.baselineDocument,
                intent = ExportIntent.ExportCopy(format),
                destination = TargetState.NewCopyTarget
            )
        )
        val output = when (plan) {
            ExportPlan.Unchanged -> return SaveDecision.Unchanged
            is ExportPlan.NeedsEdit -> return SaveDecision.NeedsEdit(plan.problem)
            ExportPlan.GenerationFailed -> return SaveDecision.GenerationFailed
            is ExportPlan.Ready -> plan.output
            is ExportPlan.OfferCopy -> plan.output
        }
        return executePendingWrite(
            PendingWriteOperation(
                output = output,
                destination = PendingWriteDestination.NewAudioTag(songPath)
            ),
            songPath = songPath
        )
    }

    fun prepareExportCopy(
        state: LyricEditState,
        format: ExportFormat
    ): SaveDecision {
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = state.loaded,
                revision = state.revision,
                original = state.baselineDocument,
                intent = ExportIntent.ExportCopy(format),
                destination = TargetState.NewCopyTarget
            )
        )
        return when (plan) {
            ExportPlan.Unchanged -> SaveDecision.Unchanged
            is ExportPlan.NeedsEdit -> SaveDecision.NeedsEdit(plan.problem)
            ExportPlan.GenerationFailed -> SaveDecision.GenerationFailed
            is ExportPlan.Ready -> SaveDecision.ExportReadyForPicker(plan.output, lossImpact = null)
            is ExportPlan.OfferCopy -> SaveDecision.ExportReadyForPicker(
                output = plan.output,
                lossImpact = plan.impact.takeIf { !it.isEmpty() }
            )
        }
    }

    suspend fun writeExportToUri(
        uri: String,
        output: PreparedOutput,
        songPath: String?
    ): SaveDecision = executePendingWrite(
        PendingWriteOperation(
            output = output,
            destination = PendingWriteDestination.ExportUri(uri)
        ),
        songPath = songPath
    )

    suspend fun executePendingWrite(
        pendingOp: PendingWriteOperation,
        songPath: String?,
        reverifyOriginal: Boolean = false
    ): SaveDecision {
        if (reverifyOriginal &&
            pendingOp.destination is PendingWriteDestination.Original &&
            pendingOp.expectedOriginalSnapshot != null
        ) {
            val copyOutput = pendingOp.output.copy(targetScope = TargetScope.NEW_COPY_ONLY)
            when (verifyOriginalUnchanged(pendingOp.destination.source, pendingOp.expectedOriginalSnapshot)) {
                TargetState.OriginalUnchanged -> Unit
                TargetState.OriginalModifiedExternally -> {
                    return SaveDecision.ConflictExternallyModified(recommendedCopy = copyOutput)
                }
                else -> {
                    return SaveDecision.ReadOnlyMustChooseTarget(
                        recommendedCopy = copyOutput,
                        reason = CopyReason.SOURCE_AMBIGUOUS,
                        canWriteAudioTag = !songPath.isNullOrBlank()
                    )
                }
            }
        }
        val result = when (val dest = pendingOp.destination) {
            is PendingWriteDestination.Original -> storage.writeToOriginal(dest.source, pendingOp.output)
            is PendingWriteDestination.NewAudioTag -> storage.writeToNewAudioTag(dest.songPath, pendingOp.output)
            is PendingWriteDestination.ExportUri -> storage.writeToExportUri(dest.uri, pendingOp.output)
        }
        return when (result) {
            is WriteTargetResult.Success -> {
                if (!songPath.isNullOrBlank()) {
                    storage.invalidateCaches(songPath)
                }
                SaveDecision.Saved(
                    updatedSource = result.updatedSource,
                    newSnapshot = OriginalSnapshot(
                        source = result.updatedSource,
                        contentDigest = result.newContentDigest
                    ),
                    format = pendingOp.output.format
                )
            }
            is WriteTargetResult.PermissionRequired -> SaveDecision.NeedPermission(
                targetPath = result.targetPath,
                pendingOp = pendingOp,
                permissionPayload = result.permissionPayload
            )
            is WriteTargetResult.Failure -> SaveDecision.Failed(result.message)
        }
    }

    private suspend fun verifyOriginalUnchanged(
        source: LyricSource,
        openedSnapshot: OriginalSnapshot?
    ): TargetState {
        val expectedDigest = openedSnapshot?.contentDigest ?: return TargetState.OriginalAmbiguous
        return when (val fresh = storage.readOriginalBypassingCache(source)) {
            is OriginalReadResult.Content -> {
                if (fresh.contentDigest == expectedDigest) {
                    TargetState.OriginalUnchanged
                } else {
                    TargetState.OriginalModifiedExternally
                }
            }
            OriginalReadResult.Missing -> TargetState.OriginalModifiedExternally
            OriginalReadResult.Unreadable -> TargetState.OriginalAmbiguous
        }
    }
}
