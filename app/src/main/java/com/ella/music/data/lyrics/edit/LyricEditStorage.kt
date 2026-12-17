package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.ExportFormat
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

internal data class OriginalSnapshot(
    val source: LyricSource,
    val contentDigest: String?
)

internal sealed interface OriginalReadResult {
    data class Content(
        val contentDigest: String,
        val rawText: String,
        val keyValueCount: Int = 1
    ) : OriginalReadResult
    data object Missing : OriginalReadResult
    data object Unreadable : OriginalReadResult
}

internal sealed interface NewAudioTagInspection {
    data object Empty : NewAudioTagInspection
    data class Occupied(
        val existingDigest: String,
        val keyValueCount: Int = 1
    ) : NewAudioTagInspection
    data object Unreadable : NewAudioTagInspection
}

internal fun NewAudioTagInspection.toTargetInspectionResult(): TargetInspectionResult = when (this) {
    NewAudioTagInspection.Empty -> TargetInspectionResult.Empty
    is NewAudioTagInspection.Occupied -> TargetInspectionResult.Occupied(
        digest = existingDigest,
        keyValueCount = keyValueCount
    )
    NewAudioTagInspection.Unreadable -> TargetInspectionResult.Unreadable()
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
    suspend fun readOriginalBypassingCache(source: LyricSource): OriginalReadResult
    suspend fun inspectNewAudioTagTarget(songPath: String, format: ExportFormat): NewAudioTagInspection =
        NewAudioTagInspection.Empty
    suspend fun writeToOriginal(source: LyricSource, output: PreparedOutput): WriteTargetResult
    suspend fun writeToNewAudioTag(songPath: String, output: PreparedOutput): WriteTargetResult
    suspend fun writeToExportUri(uri: String, output: PreparedOutput): WriteTargetResult
    suspend fun invalidateCaches(songPath: String)
}
