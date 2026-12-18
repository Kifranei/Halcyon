package com.ella.music.viewmodel

import com.ella.music.data.lyrics.MatchCandidateEditBridge
import com.ella.music.data.lyrics.MatchCandidateEditRequest
import com.ella.music.data.lyrics.MatchCandidateEditResult
import com.ella.music.data.lyrics.PluginCandidateDocument
import com.ella.music.data.lyrics.PluginWritePlan
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.defaultRenderFormat
import com.ella.music.plugin.source.toLyricDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

internal data class SearchRequestToken(
    val sessionId: String,
    val seq: Long
)

internal data class CandidateRequestToken(
    val sessionId: String,
    val seq: Long,
    val candidateKey: String
)

internal data class PluginLyricsMatchSessionState(
    val sessionId: String,
    val boundSong: Song,
    val songIdentity: String,
    val query: String,
    val hasSearched: Boolean = false,
    val loading: Boolean = false,
    val message: String? = null,
    val results: List<PluginSearchHit> = emptyList(),
    val selectedHit: PluginSearchHit? = null,
    val fetchingHit: PluginSearchHit? = null,
    val candidates: Map<String, PluginCandidateDocument> = emptyMap(),
    val renderFormat: PluginLyricsRenderFormat = PluginLyricsRenderFormat.PLAIN_LRC,
    val includeTranslation: Boolean = true,
    val includeRomanization: Boolean = true,
    val fetchingLyrics: Boolean = false,
    val showPreviewSheet: Boolean = false,
    val pendingWritePlan: PluginWritePlan? = null,
    val showDiscardConfirm: Boolean = false,
    val resultListScrollIndex: Int = 0,
    val resultListScrollOffset: Int = 0,
    val searchRequestSeq: Long = 0L,
    val candidateRequestSeq: Long = 0L,
    val sheetRemountNonce: Int = 0
) {
    val selectedCandidateKey: String?
        get() = selectedHit?.let { PluginLyricsMatchSessionStore.candidateKeyFor(it) }

    val selectedCandidate: PluginCandidateDocument?
        get() = selectedCandidateKey?.let { candidates[it] }

    val hasEditedUnappliedCandidate: Boolean
        get() = candidates.values.any { it.isSemanticallyEdited }
}

/**
 * Activity/ViewModel-scoped session store for [com.ella.music.ui.player.PluginLyricsMatchSheet].
 *
 * Keeps search query, results, scroll position, per-candidate confirmed documents, and output
 * options alive across screen rotation, font/density changes, permission dialogs, and
 * [com.ella.music.LyricTimingEditorActivity] round-trips.
 */
internal class PluginLyricsMatchSessionStore(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob())
) {
    private val _state = MutableStateFlow<PluginLyricsMatchSessionState?>(null)
    val state: StateFlow<PluginLyricsMatchSessionState?> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var fetchLyricsJob: Job? = null

    private fun cancelActiveRequests() {
        searchJob?.cancel()
        searchJob = null
        fetchLyricsJob?.cancel()
        fetchLyricsJob = null
    }

    fun ensureSession(song: Song): PluginLyricsMatchSessionState {
        val identity = songIdentityFor(song)
        val existing = _state.value
        if (existing != null && existing.songIdentity == identity) {
            return existing
        }
        cancelActiveRequests()
        existing?.sessionId?.let(MatchCandidateEditBridge::clearSession)
        val initialQuery = listOf(song.title, song.artist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val fresh = PluginLyricsMatchSessionState(
            sessionId = UUID.randomUUID().toString(),
            boundSong = song,
            songIdentity = identity,
            query = initialQuery
        )
        _state.value = fresh
        return fresh
    }

    fun clearSession() {
        cancelActiveRequests()
        val current = _state.value
        if (current != null) {
            MatchCandidateEditBridge.clearSession(current.sessionId)
        }
        _state.value = null
    }

    fun requestDismiss(onCloseNow: () -> Unit) {
        val current = _state.value
        if (current != null && current.hasEditedUnappliedCandidate) {
            _state.value = current.copy(showDiscardConfirm = true)
        } else {
            clearSession()
            onCloseNow()
        }
    }

    fun cancelDiscardConfirm() {
        val current = _state.value ?: return
        _state.value = current.copy(
            showDiscardConfirm = false,
            sheetRemountNonce = current.sheetRemountNonce + 1
        )
    }

    fun confirmDiscardAndClose(onCloseNow: () -> Unit) {
        clearSession()
        onCloseNow()
    }

    fun updateQuery(query: String) {
        val current = _state.value ?: return
        _state.value = current.copy(query = query)
    }

    fun updateScrollPosition(index: Int, offset: Int) {
        val current = _state.value ?: return
        if (current.resultListScrollIndex == index && current.resultListScrollOffset == offset) return
        _state.value = current.copy(
            resultListScrollIndex = index,
            resultListScrollOffset = offset
        )
    }

    fun beginSearch(query: String? = null): SearchRequestToken? {
        val current = _state.value ?: return null
        cancelActiveRequests()
        val nextSearchSeq = current.searchRequestSeq + 1L
        val nextCandidateSeq = current.candidateRequestSeq + 1L
        _state.value = current.copy(
            query = query ?: current.query,
            hasSearched = true,
            loading = true,
            message = null,
            selectedHit = null,
            fetchingHit = null,
            fetchingLyrics = false,
            showPreviewSheet = false,
            pendingWritePlan = null,
            searchRequestSeq = nextSearchSeq,
            candidateRequestSeq = nextCandidateSeq
        )
        return SearchRequestToken(sessionId = current.sessionId, seq = nextSearchSeq)
    }

    fun completeSearch(
        token: SearchRequestToken,
        results: List<PluginSearchHit>,
        emptyMessage: String?
    ): Boolean {
        val current = _state.value ?: return false
        if (current.sessionId != token.sessionId || current.searchRequestSeq != token.seq) {
            return false
        }
        _state.value = current.copy(
            loading = false,
            results = results,
            message = if (results.isEmpty()) emptyMessage else null,
            resultListScrollIndex = 0,
            resultListScrollOffset = 0
        )
        return true
    }

    fun failSearch(token: SearchRequestToken, message: String?): Boolean {
        val current = _state.value ?: return false
        if (current.sessionId != token.sessionId || current.searchRequestSeq != token.seq) {
            return false
        }
        _state.value = current.copy(
            loading = false,
            message = message
        )
        return true
    }

    fun cancelSearch(token: SearchRequestToken): Boolean {
        val current = _state.value ?: return false
        if (current.sessionId != token.sessionId || current.searchRequestSeq != token.seq) {
            return false
        }
        if (!current.loading) return false
        _state.value = current.copy(loading = false)
        return true
    }

    fun launchSearch(
        query: String? = null,
        emptyMessage: String?,
        searchAction: suspend (String) -> List<PluginSearchHit>
    ): Job? {
        val token = beginSearch(query) ?: return null
        val current = _state.value ?: return null
        val effectiveQuery = current.query.ifBlank { current.boundSong.title }
        val job = scope.launch {
            try {
                val hits = searchAction(effectiveQuery)
                completeSearch(
                    token = token,
                    results = hits,
                    emptyMessage = emptyMessage
                )
            } catch (err: CancellationException) {
                cancelSearch(token)
                throw err
            } catch (_: Throwable) {
                failSearch(
                    token = token,
                    message = emptyMessage
                )
            }
        }
        searchJob = job
        return job
    }

    fun setMessage(message: String?) {
        val current = _state.value ?: return
        _state.value = current.copy(message = message)
    }

    fun beginCandidateFetch(hit: PluginSearchHit): CandidateRequestToken? {
        val current = _state.value ?: return null
        fetchLyricsJob?.cancel()
        fetchLyricsJob = null
        val nextSeq = current.candidateRequestSeq + 1L
        val key = candidateKeyFor(hit)
        _state.value = current.copy(
            fetchingHit = hit,
            fetchingLyrics = true,
            message = null,
            candidateRequestSeq = nextSeq
        )
        return CandidateRequestToken(
            sessionId = current.sessionId,
            seq = nextSeq,
            candidateKey = key
        )
    }

    fun openCachedCandidatePreview(hit: PluginSearchHit): Boolean {
        val current = _state.value ?: return false
        val key = candidateKeyFor(hit)
        if (current.candidates[key] == null) return false
        fetchLyricsJob?.cancel()
        fetchLyricsJob = null
        _state.value = current.copy(
            selectedHit = hit,
            fetchingHit = null,
            fetchingLyrics = false,
            message = null,
            showPreviewSheet = true,
            pendingWritePlan = null,
            candidateRequestSeq = current.candidateRequestSeq + 1L
        )
        return true
    }

    fun completeCandidateFetch(
        token: CandidateRequestToken,
        hit: PluginSearchHit,
        rawResult: PluginLyricsResult,
        document: LyricDocument,
        defaultFormat: PluginLyricsRenderFormat
    ): Boolean {
        val current = _state.value ?: return false
        val key = candidateKeyFor(hit)
        if (current.sessionId != token.sessionId ||
            current.candidateRequestSeq != token.seq ||
            key != token.candidateKey
        ) {
            return false
        }
        val existingCandidate = current.candidates[key]
        val candidate = existingCandidate ?: PluginCandidateDocument(
            candidateKey = key,
            rawResult = rawResult,
            originalDocument = document,
            confirmedDocument = document,
            version = 0L
        )
        _state.value = current.copy(
            selectedHit = hit,
            fetchingHit = null,
            candidates = current.candidates + (key to candidate),
            renderFormat = if (existingCandidate != null) current.renderFormat else defaultFormat,
            fetchingLyrics = false,
            showPreviewSheet = true,
            pendingWritePlan = null
        )
        return true
    }

    fun failCandidateFetch(token: CandidateRequestToken, message: String?): Boolean {
        val current = _state.value ?: return false
        if (current.sessionId != token.sessionId || current.candidateRequestSeq != token.seq) {
            return false
        }
        _state.value = current.copy(
            fetchingHit = null,
            fetchingLyrics = false,
            message = message
        )
        return true
    }

    fun cancelCandidateFetch(token: CandidateRequestToken): Boolean {
        val current = _state.value ?: return false
        if (current.sessionId != token.sessionId || current.candidateRequestSeq != token.seq) {
            return false
        }
        if (!current.fetchingLyrics && current.fetchingHit == null) return false
        _state.value = current.copy(
            fetchingHit = null,
            fetchingLyrics = false
        )
        return true
    }

    fun launchCandidateFetch(
        hit: PluginSearchHit,
        fetchFailedMessage: String?,
        fetchAction: suspend (PluginSearchHit) -> PluginLyricsResult?
    ): Job? {
        if (openCachedCandidatePreview(hit)) {
            return null
        }
        val token = beginCandidateFetch(hit) ?: return null
        val job = scope.launch {
            try {
                val result = fetchAction(hit)
                val doc = result?.toLyricDocument()
                if (result == null || doc == null || doc.lines.isEmpty()) {
                    failCandidateFetch(
                        token = token,
                        message = fetchFailedMessage
                    )
                } else {
                    completeCandidateFetch(
                        token = token,
                        hit = hit,
                        rawResult = result,
                        document = doc,
                        defaultFormat = result.defaultRenderFormat()
                    )
                }
            } catch (err: CancellationException) {
                cancelCandidateFetch(token)
                throw err
            } catch (_: Throwable) {
                failCandidateFetch(
                    token = token,
                    message = fetchFailedMessage
                )
            }
        }
        fetchLyricsJob = job
        return job
    }

    fun updateRenderFormat(format: PluginLyricsRenderFormat) {
        val current = _state.value ?: return
        _state.value = current.copy(renderFormat = format, pendingWritePlan = null)
    }

    fun updateIncludeTranslation(enabled: Boolean) {
        val current = _state.value ?: return
        _state.value = current.copy(includeTranslation = enabled, pendingWritePlan = null)
    }

    fun updateIncludeRomanization(enabled: Boolean) {
        val current = _state.value ?: return
        _state.value = current.copy(includeRomanization = enabled, pendingWritePlan = null)
    }

    fun setShowPreviewSheet(show: Boolean) {
        val current = _state.value ?: return
        _state.value = current.copy(
            showPreviewSheet = show,
            pendingWritePlan = if (show) current.pendingWritePlan else null
        )
    }

    fun setPendingWritePlan(plan: PluginWritePlan?) {
        val current = _state.value ?: return
        _state.value = current.copy(pendingWritePlan = plan)
    }

    fun createEditorRequestForSelectedCandidate(): MatchCandidateEditRequest? {
        val current = _state.value ?: return null
        val candidate = current.selectedCandidate ?: return null
        val request = MatchCandidateEditRequest(
            matchSessionId = current.sessionId,
            songIdentity = current.songIdentity,
            candidateKey = candidate.candidateKey,
            documentVersion = candidate.version,
            song = current.boundSong,
            loadedLyrics = LoadedLyrics(
                document = candidate.confirmedDocument,
                source = LyricSource.Online(provider = current.selectedHit?.sourceName?.ifBlank { "plugin" } ?: "plugin")
            )
        )
        MatchCandidateEditBridge.registerRequest(request)
        return request
    }

    fun consumePendingBridgeResults() {
        val current = _state.value ?: return
        MatchCandidateEditBridge.consumePendingResults(current.sessionId).forEach { result ->
            applyEditorResult(result)
        }
    }

    fun applyEditorResult(result: MatchCandidateEditResult): Boolean {
        val current = _state.value ?: return false
        if (result.matchSessionId != current.sessionId) return false
        if (result.songIdentity != current.songIdentity) return false
        val existing = current.candidates[result.candidateKey] ?: return false
        if (result.baseDocumentVersion != existing.version) return false

        val updatedCandidate = existing.copy(
            confirmedDocument = result.updatedDocument,
            version = existing.version + 1L
        )
        _state.value = current.copy(
            candidates = current.candidates + (result.candidateKey to updatedCandidate),
            pendingWritePlan = null
        )
        return true
    }

    companion object {
        fun songIdentityFor(song: Song): String = "${song.id}:${song.path}"

        fun candidateKeyFor(hit: PluginSearchHit): String =
            "${hit.sourceId}|${hit.song.id}|${hit.song.title}|${hit.song.artist}"
    }
}
