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

internal enum class OverwriteRisk {
    MULTI_VALUE_SAME_KEY,
    TARGET_TAG_OCCUPIED,
    EXTERNAL_EXTENSION_MISMATCH
}

internal sealed interface PendingWriteDestination {
    data class Original(val source: LyricSource) : PendingWriteDestination
    data class NewAudioTag(val songPath: String) : PendingWriteDestination
    data class ExportUri(val uri: String) : PendingWriteDestination
}

internal data class PendingWriteOperation(
    val output: PreparedOutput,
    val destination: PendingWriteDestination,
    val expectedOriginalSnapshot: OriginalSnapshot? = null,
    val expectedNewAudioTagState: NewAudioTagInspection? = null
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
        val expectedOriginalSnapshot: OriginalSnapshot? = null,
        val overwriteRisks: Set<OverwriteRisk> = emptySet(),
        val forceDestination: PendingWriteDestination? = null,
        val expectedTargetOccupiedDigest: String? = null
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

        val (targetState, observedKeyValueCount) = inspectOriginal(state.source, openedSnapshot)
        val isMultiValueTag = (state.source as? LyricSource.EmbeddedTag)?.let {
            it.keyValueCount > 1 || observedKeyValueCount > 1
        } == true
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
            is ExportPlan.Ready -> if (isMultiValueTag) {
                SaveDecision.ConfirmLossyOverwrite(
                    recommendedCopy = plan.output.copy(targetScope = TargetScope.NEW_COPY_ONLY),
                    forceOutput = plan.output,
                    lossImpact = null,
                    reason = CopyReason.SOURCE_AMBIGUOUS,
                    expectedOriginalSnapshot = openedSnapshot,
                    overwriteRisks = setOf(OverwriteRisk.MULTI_VALUE_SAME_KEY),
                    forceDestination = PendingWriteDestination.Original(state.source)
                )
            } else {
                executePendingWrite(
                    PendingWriteOperation(
                        output = plan.output,
                        destination = PendingWriteDestination.Original(state.source),
                        expectedOriginalSnapshot = openedSnapshot
                    ),
                    songPath = songPath
                )
            }
            is ExportPlan.OfferCopy -> {
                if (plan.reason == CopyReason.SOURCE_MODIFIED_EXTERNALLY ||
                    CopyReason.SOURCE_MODIFIED_EXTERNALLY in plan.secondaryReasons
                ) {
                    SaveDecision.ConflictExternallyModified(recommendedCopy = plan.output)
                } else if (plan.canForceOverwriteOriginal && plan.forceOverwriteOutput != null) {
                    val risks = buildSet {
                        if (isMultiValueTag) add(OverwriteRisk.MULTI_VALUE_SAME_KEY)
                        if (hasExternalExtensionMismatch(state.source, plan.forceOverwriteOutput.format)) {
                            add(OverwriteRisk.EXTERNAL_EXTENSION_MISMATCH)
                        }
                    }
                    SaveDecision.ConfirmLossyOverwrite(
                        recommendedCopy = plan.output,
                        forceOutput = plan.forceOverwriteOutput,
                        lossImpact = plan.forceOverwriteImpact ?: plan.impact,
                        reason = plan.reason,
                        expectedOriginalSnapshot = openedSnapshot,
                        overwriteRisks = risks,
                        forceDestination = PendingWriteDestination.Original(state.source)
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
        recommendedCopy: PreparedOutput = forceOutput.copy(targetScope = TargetScope.NEW_COPY_ONLY),
        forceDestination: PendingWriteDestination? = null,
        expectedTargetOccupiedDigest: String? = null
    ): SaveDecision {
        val destination = forceDestination ?: PendingWriteDestination.Original(source)
        if (destination is PendingWriteDestination.NewAudioTag) {
            val current = storage.inspectNewAudioTagTarget(destination.songPath, forceOutput.format)
            when (current) {
                NewAudioTagInspection.Unreadable -> {
                    return SaveDecision.ReadOnlyMustChooseTarget(
                        recommendedCopy = recommendedCopy,
                        reason = CopyReason.SOURCE_AMBIGUOUS,
                        canWriteAudioTag = false
                    )
                }
                NewAudioTagInspection.Empty -> {
                    if (expectedTargetOccupiedDigest != null) {
                        return SaveDecision.ConflictExternallyModified(recommendedCopy = recommendedCopy)
                    }
                }
                is NewAudioTagInspection.Occupied -> {
                    if (expectedTargetOccupiedDigest != null && current.existingDigest != expectedTargetOccupiedDigest) {
                        return SaveDecision.ConflictExternallyModified(recommendedCopy = recommendedCopy)
                    }
                }
            }
            return executePendingWrite(
                PendingWriteOperation(
                    output = forceOutput,
                    destination = destination,
                    expectedNewAudioTagState = current
                ),
                songPath = songPath
            )
        }
        val targetSource = (destination as PendingWriteDestination.Original).source
        if (targetSource.isReadOnly) {
            return SaveDecision.Failed("Read-only source cannot be overwritten")
        }
        if (expectedOriginalSnapshot != null) {
            when (verifyOriginalUnchanged(targetSource, expectedOriginalSnapshot)) {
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
                destination = destination,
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
        val inspection = storage.inspectNewAudioTagTarget(songPath, output.format)
        return when (inspection) {
            NewAudioTagInspection.Unreadable -> SaveDecision.ReadOnlyMustChooseTarget(
                recommendedCopy = output.copy(targetScope = TargetScope.NEW_COPY_ONLY),
                reason = CopyReason.SOURCE_AMBIGUOUS,
                canWriteAudioTag = false
            )
            is NewAudioTagInspection.Occupied -> SaveDecision.ConfirmLossyOverwrite(
                recommendedCopy = output,
                forceOutput = output,
                lossImpact = (plan as? ExportPlan.OfferCopy)?.impact?.takeIf { !it.isEmpty() },
                reason = CopyReason.FORMAT_HAS_LOSS,
                overwriteRisks = setOf(OverwriteRisk.TARGET_TAG_OCCUPIED),
                forceDestination = PendingWriteDestination.NewAudioTag(songPath),
                expectedTargetOccupiedDigest = inspection.existingDigest
            )
            NewAudioTagInspection.Empty -> executePendingWrite(
                PendingWriteOperation(
                    output = output,
                    destination = PendingWriteDestination.NewAudioTag(songPath),
                    expectedNewAudioTagState = NewAudioTagInspection.Empty
                ),
                songPath = songPath
            )
        }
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
        if (reverifyOriginal) {
            val copyOutput = pendingOp.output.copy(targetScope = TargetScope.NEW_COPY_ONLY)
            when (val dest = pendingOp.destination) {
                is PendingWriteDestination.Original -> if (pendingOp.expectedOriginalSnapshot != null) {
                    when (verifyOriginalUnchanged(dest.source, pendingOp.expectedOriginalSnapshot)) {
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
                is PendingWriteDestination.NewAudioTag -> {
                    val expected = pendingOp.expectedNewAudioTagState
                    val fresh = storage.inspectNewAudioTagTarget(dest.songPath, pendingOp.output.format)
                    when (fresh) {
                        NewAudioTagInspection.Unreadable -> {
                            return SaveDecision.ReadOnlyMustChooseTarget(
                                recommendedCopy = copyOutput,
                                reason = CopyReason.SOURCE_AMBIGUOUS,
                                canWriteAudioTag = false
                            )
                        }
                        NewAudioTagInspection.Empty -> when (expected) {
                            NewAudioTagInspection.Empty -> Unit
                            is NewAudioTagInspection.Occupied -> {
                                return SaveDecision.ConflictExternallyModified(recommendedCopy = copyOutput)
                            }
                            null, NewAudioTagInspection.Unreadable -> {
                                return SaveDecision.ReadOnlyMustChooseTarget(
                                    recommendedCopy = copyOutput,
                                    reason = CopyReason.SOURCE_AMBIGUOUS,
                                    canWriteAudioTag = false
                                )
                            }
                        }
                        is NewAudioTagInspection.Occupied -> when (expected) {
                            NewAudioTagInspection.Empty -> {
                                return SaveDecision.ConflictExternallyModified(recommendedCopy = copyOutput)
                            }
                            is NewAudioTagInspection.Occupied -> {
                                if (expected.existingDigest != fresh.existingDigest) {
                                    return SaveDecision.ConflictExternallyModified(recommendedCopy = copyOutput)
                                }
                            }
                            null, NewAudioTagInspection.Unreadable -> {
                                return SaveDecision.ReadOnlyMustChooseTarget(
                                    recommendedCopy = copyOutput,
                                    reason = CopyReason.SOURCE_AMBIGUOUS,
                                    canWriteAudioTag = false
                                )
                            }
                        }
                    }
                }
                is PendingWriteDestination.ExportUri -> Unit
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
    ): TargetState = inspectOriginal(source, openedSnapshot).first

    private suspend fun inspectOriginal(
        source: LyricSource,
        openedSnapshot: OriginalSnapshot?
    ): Pair<TargetState, Int> {
        val expectedDigest = openedSnapshot?.contentDigest ?: return TargetState.OriginalAmbiguous to 1
        return when (val fresh = storage.readOriginalBypassingCache(source)) {
            is OriginalReadResult.Content -> {
                val targetState = if (fresh.contentDigest == expectedDigest) {
                    TargetState.OriginalUnchanged
                } else {
                    TargetState.OriginalModifiedExternally
                }
                targetState to fresh.keyValueCount
            }
            OriginalReadResult.Missing -> TargetState.OriginalModifiedExternally to 1
            OriginalReadResult.Unreadable -> TargetState.OriginalAmbiguous to 1
        }
    }
}

internal fun hasExternalExtensionMismatch(source: LyricSource, targetFormat: ExportFormat): Boolean {
    val name = when (source) {
        is LyricSource.ExternalFile -> source.displayName.ifBlank { source.path.substringAfterLast('/') }
        is LyricSource.ExternalDocumentUri -> source.displayName
        else -> return false
    }
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext.isBlank()) return false
    return when (targetFormat) {
        ExportFormat.TTML -> ext != "ttml" && ext != "xml"
        ExportFormat.LRC, ExportFormat.ELRC, ExportFormat.WORD_LRC -> ext == "ttml" || ext == "xml"
    }
}
