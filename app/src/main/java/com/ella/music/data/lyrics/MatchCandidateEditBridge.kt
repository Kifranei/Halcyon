package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.model.Song
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class MatchCandidateEditRequest(
    val token: String = UUID.randomUUID().toString(),
    val matchSessionId: String,
    val songIdentity: String,
    val candidateKey: String,
    val documentVersion: Long,
    val song: Song,
    val loadedLyrics: LoadedLyrics
)

internal data class MatchCandidateEditResult(
    val token: String,
    val matchSessionId: String,
    val songIdentity: String,
    val candidateKey: String,
    val baseDocumentVersion: Long,
    val updatedDocument: LyricDocument
)

/**
 * In-memory bridge passing full [LoadedLyrics] / [LyricDocument] between the match sheet
 * and [com.ella.music.LyricTimingEditorActivity] without stuffing large TTML payloads into
 * Activity Intents.
 *
 * If the OS kills the process while the editor is in the background, [getRequest] returns null
 * so the editor Activity can safely `finish()` instead of falling back to local song lyrics.
 */
internal object MatchCandidateEditBridge {
    private val requests = ConcurrentHashMap<String, MatchCandidateEditRequest>()
    private val pendingResults = ConcurrentHashMap<String, MutableList<MatchCandidateEditResult>>()

    private val _results = MutableSharedFlow<MatchCandidateEditResult>(
        replay = 0,
        extraBufferCapacity = 16
    )
    val results: SharedFlow<MatchCandidateEditResult> = _results.asSharedFlow()

    fun registerRequest(request: MatchCandidateEditRequest) {
        requests[request.token] = request
    }

    fun getRequest(token: String): MatchCandidateEditRequest? = requests[token]

    fun removeRequest(token: String) {
        requests.remove(token)
    }

    fun publishResult(result: MatchCandidateEditResult) {
        requests.remove(result.token)
        synchronized(pendingResults) {
            pendingResults.getOrPut(result.matchSessionId) { mutableListOf() }.add(result)
        }
        _results.tryEmit(result)
    }

    fun consumePendingResults(matchSessionId: String): List<MatchCandidateEditResult> {
        synchronized(pendingResults) {
            return pendingResults.remove(matchSessionId)?.toList().orEmpty()
        }
    }

    fun clearSession(matchSessionId: String) {
        requests.entries.removeIf { it.value.matchSessionId == matchSessionId }
        synchronized(pendingResults) {
            pendingResults.remove(matchSessionId)
        }
    }

    internal fun clearAllForTest() {
        requests.clear()
        synchronized(pendingResults) {
            pendingResults.clear()
        }
    }
}
