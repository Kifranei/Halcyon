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
    val expectedTargetSnapshot: WriteTargetSnapshot? = null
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
        val expectedTargetSnapshot: WriteTargetSnapshot? = null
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
 * - Uses shared [verifyTargetSnapshot] across initial submit, force-overwrite confirmation,
 *   and post-permission retry.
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
                    forceDestination = PendingWriteDestination.Original(state.source),
                    expectedTargetSnapshot = openedSnapshot?.toWriteTargetSnapshot()
                )
            } else {
                executePendingWrite(
                    PendingWriteOperation(
                        output = plan.output,
                        destination = PendingWriteDestination.Original(state.source),
                        expectedOriginalSnapshot = openedSnapshot,
                        expectedTargetSnapshot = openedSnapshot?.toWriteTargetSnapshot()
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
                        forceDestination = PendingWriteDestination.Original(state.source),
                        expectedTargetSnapshot = openedSnapshot?.toWriteTargetSnapshot()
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
        expectedTargetSnapshot: WriteTargetSnapshot? = null
    ): SaveDecision {
        val destination = forceDestination ?: PendingWriteDestination.Original(source)
        if (destination is PendingWriteDestination.NewAudioTag) {
            val tagKey = tagKeyForExportFormat(forceOutput.format)
            val currentSnapshot = inspectAudioTagSnapshot(destination.songPath, tagKey)
            val verification = verifyTargetSnapshot(expectedTargetSnapshot, currentSnapshot)
            when (verification) {
                TargetVerificationOutcome.ALLOW_CREATE,
                TargetVerificationOutcome.ALLOW_OVERWRITE -> Unit
                TargetVerificationOutcome.CONFLICT -> {
                    return SaveDecision.ConflictExternallyModified(recommendedCopy = recommendedCopy)
                }
                TargetVerificationOutcome.UNVERIFIABLE -> {
                    return SaveDecision.ReadOnlyMustChooseTarget(
                        recommendedCopy = recommendedCopy,
                        reason = CopyReason.SOURCE_AMBIGUOUS,
                        canWriteAudioTag = false
                    )
                }
            }
            return executePendingWrite(
                PendingWriteOperation(
                    output = forceOutput,
                    destination = destination,
                    expectedTargetSnapshot = currentSnapshot
                ),
                songPath = songPath
            )
        }
        val targetSource = (destination as PendingWriteDestination.Original).source
        if (targetSource.isReadOnly) {
            return SaveDecision.Failed("Read-only source cannot be overwritten")
        }
        val expectedSnapshot = expectedTargetSnapshot ?: expectedOriginalSnapshot?.toWriteTargetSnapshot()
        if (expectedSnapshot != null || expectedOriginalSnapshot != null) {
            when (verifyOriginalSnapshot(targetSource, expectedSnapshot)) {
                TargetVerificationOutcome.ALLOW_CREATE,
                TargetVerificationOutcome.ALLOW_OVERWRITE -> Unit
                TargetVerificationOutcome.CONFLICT -> {
                    return SaveDecision.ConflictExternallyModified(recommendedCopy = recommendedCopy)
                }
                TargetVerificationOutcome.UNVERIFIABLE -> {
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
                expectedOriginalSnapshot = expectedOriginalSnapshot,
                expectedTargetSnapshot = expectedSnapshot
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
        val tagKey = tagKeyForExportFormat(output.format)
        val snapshot = inspectAudioTagSnapshot(songPath, tagKey)
        return when (val inspection = snapshot.inspection) {
            is TargetInspectionResult.Unreadable,
            TargetInspectionResult.NotFound -> SaveDecision.ReadOnlyMustChooseTarget(
                recommendedCopy = output.copy(targetScope = TargetScope.NEW_COPY_ONLY),
                reason = CopyReason.SOURCE_AMBIGUOUS,
                canWriteAudioTag = false
            )
            is TargetInspectionResult.Occupied -> SaveDecision.ConfirmLossyOverwrite(
                recommendedCopy = output,
                forceOutput = output,
                lossImpact = (plan as? ExportPlan.OfferCopy)?.impact?.takeIf { !it.isEmpty() },
                reason = CopyReason.FORMAT_HAS_LOSS,
                overwriteRisks = buildSet {
                    add(OverwriteRisk.TARGET_TAG_OCCUPIED)
                    if (inspection.keyValueCount > 1) add(OverwriteRisk.MULTI_VALUE_SAME_KEY)
                },
                forceDestination = PendingWriteDestination.NewAudioTag(songPath),
                expectedTargetSnapshot = snapshot
            )
            TargetInspectionResult.Empty -> executePendingWrite(
                PendingWriteOperation(
                    output = output,
                    destination = PendingWriteDestination.NewAudioTag(songPath),
                    expectedTargetSnapshot = snapshot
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
                is PendingWriteDestination.Original -> {
                    val expected = pendingOp.expectedTargetSnapshot
                        ?: pendingOp.expectedOriginalSnapshot?.toWriteTargetSnapshot()
                    if (expected != null || pendingOp.expectedOriginalSnapshot != null) {
                        when (verifyOriginalSnapshot(dest.source, expected)) {
                            TargetVerificationOutcome.ALLOW_CREATE,
                            TargetVerificationOutcome.ALLOW_OVERWRITE -> Unit
                            TargetVerificationOutcome.CONFLICT -> {
                                return SaveDecision.ConflictExternallyModified(recommendedCopy = copyOutput)
                            }
                            TargetVerificationOutcome.UNVERIFIABLE -> {
                                return SaveDecision.ReadOnlyMustChooseTarget(
                                    recommendedCopy = copyOutput,
                                    reason = CopyReason.SOURCE_AMBIGUOUS,
                                    canWriteAudioTag = !songPath.isNullOrBlank()
                                )
                            }
                        }
                    }
                }
                is PendingWriteDestination.NewAudioTag -> {
                    val tagKey = tagKeyForExportFormat(pendingOp.output.format)
                    val fresh = inspectAudioTagSnapshot(dest.songPath, tagKey)
                    when (verifyTargetSnapshot(pendingOp.expectedTargetSnapshot, fresh)) {
                        TargetVerificationOutcome.ALLOW_CREATE,
                        TargetVerificationOutcome.ALLOW_OVERWRITE -> Unit
                        TargetVerificationOutcome.CONFLICT -> {
                            return SaveDecision.ConflictExternallyModified(recommendedCopy = copyOutput)
                        }
                        TargetVerificationOutcome.UNVERIFIABLE -> {
                            return SaveDecision.ReadOnlyMustChooseTarget(
                                recommendedCopy = copyOutput,
                                reason = CopyReason.SOURCE_AMBIGUOUS,
                                canWriteAudioTag = false
                            )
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
                val newKeyCount = (result.updatedSource as? LyricSource.EmbeddedTag)?.keyValueCount ?: 1
                SaveDecision.Saved(
                    updatedSource = result.updatedSource,
                    newSnapshot = OriginalSnapshot(
                        source = result.updatedSource,
                        contentDigest = result.newContentDigest,
                        keyValueCount = newKeyCount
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

    private suspend fun inspectAudioTagSnapshot(
        songPath: String,
        tagKey: String
    ): WriteTargetSnapshot {
        val inspection = storage.inspectAudioTagTarget(songPath, tagKey)
        return WriteTargetSnapshot(
            target = WriteTargetIdentity.AudioTag(songPath = songPath, tagKey = tagKey),
            intent = WriteIntent.OVERWRITE,
            inspection = inspection
        )
    }

    private suspend fun readOriginalAsSnapshot(
        source: LyricSource
    ): Pair<WriteTargetSnapshot?, Int> {
        val target = source.toWriteTargetIdentity() ?: return null to 1
        return when (val fresh = storage.readOriginalBypassingCache(source)) {
            is OriginalReadResult.Content -> WriteTargetSnapshot(
                target = target,
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.Occupied(
                    digest = fresh.contentDigest,
                    keyValueCount = fresh.keyValueCount
                )
            ) to fresh.keyValueCount
            OriginalReadResult.Missing -> WriteTargetSnapshot(
                target = target,
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.NotFound
            ) to 1
            OriginalReadResult.Unreadable -> WriteTargetSnapshot(
                target = target,
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.Unreadable()
            ) to 1
        }
    }

    private suspend fun verifyOriginalSnapshot(
        source: LyricSource,
        expected: WriteTargetSnapshot?
    ): TargetVerificationOutcome {
        val (fresh, _) = readOriginalAsSnapshot(source)
        return verifyTargetSnapshot(expected, fresh)
    }

    private suspend fun inspectOriginal(
        source: LyricSource,
        openedSnapshot: OriginalSnapshot?
    ): Pair<TargetState, Int> {
        val expected = openedSnapshot?.toWriteTargetSnapshot() ?: return TargetState.OriginalAmbiguous to 1
        val (fresh, keyCount) = readOriginalAsSnapshot(source)
        val state = when (verifyTargetSnapshot(expected, fresh)) {
            TargetVerificationOutcome.ALLOW_CREATE,
            TargetVerificationOutcome.ALLOW_OVERWRITE -> TargetState.OriginalUnchanged
            TargetVerificationOutcome.CONFLICT -> TargetState.OriginalModifiedExternally
            TargetVerificationOutcome.UNVERIFIABLE -> TargetState.OriginalAmbiguous
        }
        return state to keyCount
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
