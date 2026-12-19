package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.PreparedOutput

/**
 * Unified target-inspection contract shared by [AndroidLyricEditStorage],
 * [com.ella.music.data.lyrics.LyricsSidecarStorage], and
 * [com.ella.music.data.lyrics.PluginLyricsWriteGuard].
 *
 * Explicitly distinguishes missing/empty targets from unreadable or unverifiable targets
 * so I/O failures, oversized files, or tag-read exceptions are never treated as empty.
 */
internal sealed interface TargetInspectionResult {
    data object NotFound : TargetInspectionResult
    data object Empty : TargetInspectionResult
    data class Occupied(
        val digest: String,
        val keyValueCount: Int = 1
    ) : TargetInspectionResult
    data class Unreadable(val reason: String? = null) : TargetInspectionResult
}

internal sealed interface WriteTargetIdentity {
    data class AudioTag(
        val songPath: String,
        val tagKey: String
    ) : WriteTargetIdentity {
        val normalizedTagKey: String get() = tagKey.trim().uppercase()

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is AudioTag) return false
            return songPath == other.songPath && normalizedTagKey == other.normalizedTagKey
        }

        override fun hashCode(): Int = 31 * songPath.hashCode() + normalizedTagKey.hashCode()
    }

    data class DirectFile(val filePath: String) : WriteTargetIdentity

    data class ExistingDocumentUri(val documentUri: String) : WriteTargetIdentity

    data class NewSafDocument(
        val treeUri: String,
        val parentDocumentId: String,
        val displayName: String
    ) : WriteTargetIdentity
}

internal enum class WriteIntent {
    CREATE,
    OVERWRITE
}

internal data class WriteTargetSnapshot(
    val target: WriteTargetIdentity,
    val intent: WriteIntent,
    val inspection: TargetInspectionResult
)

internal enum class TargetVerificationOutcome {
    ALLOW_CREATE,
    ALLOW_OVERWRITE,
    CONFLICT,
    UNVERIFIABLE
}

/**
 * Pure shared pre-write verification comparing the target snapshot captured at inspection /
 * confirmation time against the fresh snapshot captured immediately before writing.
 */
internal fun verifyTargetSnapshot(
    expected: WriteTargetSnapshot?,
    current: WriteTargetSnapshot?
): TargetVerificationOutcome {
    if (expected == null || current == null) return TargetVerificationOutcome.UNVERIFIABLE
    if (expected.inspection is TargetInspectionResult.Unreadable ||
        current.inspection is TargetInspectionResult.Unreadable
    ) {
        return TargetVerificationOutcome.UNVERIFIABLE
    }
    if (expected.target != current.target) {
        return TargetVerificationOutcome.CONFLICT
    }
    return when (expected.intent) {
        WriteIntent.CREATE -> when {
            expected.inspection is TargetInspectionResult.NotFound &&
                current.inspection is TargetInspectionResult.NotFound ->
                TargetVerificationOutcome.ALLOW_CREATE
            expected.inspection !is TargetInspectionResult.NotFound ->
                TargetVerificationOutcome.UNVERIFIABLE
            else -> TargetVerificationOutcome.CONFLICT
        }
        WriteIntent.OVERWRITE -> when {
            expected.inspection is TargetInspectionResult.Empty &&
                current.inspection is TargetInspectionResult.Empty ->
                TargetVerificationOutcome.ALLOW_OVERWRITE
            expected.inspection is TargetInspectionResult.Occupied &&
                current.inspection is TargetInspectionResult.Occupied &&
                expected.inspection.digest == current.inspection.digest &&
                expected.inspection.keyValueCount == current.inspection.keyValueCount ->
                TargetVerificationOutcome.ALLOW_OVERWRITE
            expected.inspection is TargetInspectionResult.NotFound ->
                TargetVerificationOutcome.UNVERIFIABLE
            else -> TargetVerificationOutcome.CONFLICT
        }
    }
}

internal data class OriginalSnapshot(
    val source: LyricSource,
    val contentDigest: String?,
    val keyValueCount: Int = 1
) {
    fun toWriteTargetSnapshot(): WriteTargetSnapshot? {
        val digest = contentDigest ?: return null
        val target = source.toWriteTargetIdentity() ?: return null
        return WriteTargetSnapshot(
            target = target,
            intent = WriteIntent.OVERWRITE,
            inspection = TargetInspectionResult.Occupied(
                digest = digest,
                keyValueCount = keyValueCount
            )
        )
    }
}

internal fun LyricSource.toWriteTargetIdentity(): WriteTargetIdentity? = when (this) {
    is LyricSource.ExternalFile -> WriteTargetIdentity.DirectFile(path)
    is LyricSource.ExternalDocumentUri -> WriteTargetIdentity.ExistingDocumentUri(uri)
    is LyricSource.EmbeddedTag -> WriteTargetIdentity.AudioTag(songPath = songPath, tagKey = tagKey)
    else -> null
}

internal sealed interface OriginalReadResult {
    data class Content(
        val contentDigest: String,
        val rawText: String,
        val keyValueCount: Int = 1
    ) : OriginalReadResult
    data object Missing : OriginalReadResult
    data object Unreadable : OriginalReadResult
}

internal sealed interface WriteTargetResult {
    data class Success(
        val updatedSource: LyricSource,
        val newContentDigest: String
    ) : WriteTargetResult

    data class PermissionRequired(val targetPath: String, val permissionPayload: Any? = null) : WriteTargetResult
    data class Failure(val message: String? = null) : WriteTargetResult
}

internal interface LyricEditStorage {
    suspend fun inspectOriginalBypassingCache(source: LyricSource): WriteTargetSnapshot?
    suspend fun inspectAudioTagTarget(songPath: String, tagKey: String): TargetInspectionResult
    suspend fun writeToOriginal(source: LyricSource, output: PreparedOutput): WriteTargetResult
    suspend fun writeToNewAudioTag(songPath: String, output: PreparedOutput): WriteTargetResult
    suspend fun writeToExportUri(uri: String, output: PreparedOutput): WriteTargetResult
    suspend fun invalidateCaches(songPath: String)
}
