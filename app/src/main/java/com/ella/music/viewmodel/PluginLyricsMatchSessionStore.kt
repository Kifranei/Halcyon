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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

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
    val candidates: Map<String, PluginCandidateDocument> = emptyMap(),
    val renderFormat: PluginLyricsRenderFormat = PluginLyricsRenderFormat.PLAIN_LRC,
    val includeTranslation: Boolean = true,
    val includeRomanization: Boolean = true,
    val fetchingLyrics: Boolean = false,
    val showPreviewSheet: Boolean = false,
    val pendingWritePlan: PluginWritePlan? = null,
    val showDiscardConfirm: Boolean = false,
    val resultListScrollIndex: Int = 0,
    val resultListScrollOffset: Int = 0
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
internal class PluginLyricsMatchSessionStore {
    private val _state = MutableStateFlow<PluginLyricsMatchSessionState?>(null)
    val state: StateFlow<PluginLyricsMatchSessionState?> = _state.asStateFlow()

    fun ensureSession(song: Song): PluginLyricsMatchSessionState {
        val identity = songIdentityFor(song)
        val existing = _state.value
        if (existing != null && existing.songIdentity == identity) {
            return existing
        }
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
        _state.value = current.copy(showDiscardConfirm = false)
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

    fun markSearchStarted() {
        val current = _state.value ?: return
        _state.value = current.copy(
            hasSearched = true,
            loading = true,
            message = null,
            selectedHit = null,
            showPreviewSheet = false,
            pendingWritePlan = null
        )
    }

    fun setMessage(message: String?) {
        val current = _state.value ?: return
        _state.value = current.copy(message = message)
    }

    fun setSearchCompleted(results: List<PluginSearchHit>, emptyMessage: String?) {
        val current = _state.value ?: return
        _state.value = current.copy(
            loading = false,
            results = results,
            message = if (results.isEmpty()) emptyMessage else null,
            resultListScrollIndex = 0,
            resultListScrollOffset = 0
        )
    }

    fun setFetchingLyrics(hit: PluginSearchHit, fetching: Boolean) {
        val current = _state.value ?: return
        _state.value = current.copy(
            selectedHit = hit,
            fetchingLyrics = fetching,
            message = if (fetching) null else current.message
        )
    }

    fun openCandidatePreview(
        hit: PluginSearchHit,
        rawResult: PluginLyricsResult,
        document: LyricDocument,
        defaultFormat: PluginLyricsRenderFormat
    ) {
        val current = _state.value ?: return
        val key = candidateKeyFor(hit)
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
            candidates = current.candidates + (key to candidate),
            renderFormat = if (existingCandidate != null) current.renderFormat else defaultFormat,
            fetchingLyrics = false,
            showPreviewSheet = true,
            pendingWritePlan = null
        )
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
