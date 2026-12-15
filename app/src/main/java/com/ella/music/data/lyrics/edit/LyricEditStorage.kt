package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.PreparedOutput

internal data class OriginalSnapshot(
    val source: LyricSource,
    val contentDigest: String?
)

internal sealed interface OriginalReadResult {
    data class Content(val contentDigest: String, val rawText: String) : OriginalReadResult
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
    suspend fun readOriginalBypassingCache(source: LyricSource): OriginalReadResult
    suspend fun writeToOriginal(source: LyricSource, output: PreparedOutput): WriteTargetResult
    suspend fun writeToNewAudioTag(songPath: String, output: PreparedOutput): WriteTargetResult
    suspend fun writeToExportUri(uri: String, output: PreparedOutput): WriteTargetResult
    suspend fun invalidateCaches(songPath: String)
}
