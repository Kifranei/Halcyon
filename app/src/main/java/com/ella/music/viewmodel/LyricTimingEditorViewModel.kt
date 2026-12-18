package com.ella.music.viewmodel

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.MatchCandidateEditBridge
import com.ella.music.data.lyrics.MatchCandidateEditRequest
import com.ella.music.data.lyrics.MatchCandidateEditResult
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.edit.AndroidLyricEditStorage
import com.ella.music.data.lyrics.edit.EditRejectionReason
import com.ella.music.data.lyrics.edit.EditResult
import com.ella.music.data.lyrics.edit.LineEditability
import com.ella.music.data.lyrics.edit.LyricEditCoordinator
import com.ella.music.data.lyrics.edit.LyricEditSession
import com.ella.music.data.lyrics.edit.LyricEditState
import com.ella.music.data.lyrics.edit.OriginalSnapshot
import com.ella.music.data.lyrics.edit.PendingWriteOperation
import com.ella.music.data.lyrics.edit.SaveDecision
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.lyrics.export.ReadablePosition
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.AudioTagRepository
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.data.sanitizeExportFileName
import com.ella.music.ui.components.ExternalLyricsReadTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal sealed interface EditorDeleteTarget {
    data class Line(val lineId: String) : EditorDeleteTarget
    data class Word(val lineId: String, val wordIndex: Int) : EditorDeleteTarget
}

internal sealed interface UnsavedPendingAction {
    data object ExitEditor : UnsavedPendingAction
    data class SwitchSource(val loaded: LoadedLyrics) : UnsavedPendingAction
    data object ImportFile : UnsavedPendingAction
    data object CreateBlank : UnsavedPendingAction
}

internal sealed interface EditorDialogState {
    data object None : EditorDialogState
    data object SourceMenu : EditorDialogState
    data object ExportFormatPicker : EditorDialogState
    data class LossyOverwriteConfirm(val decision: SaveDecision.ConfirmLossyOverwrite) : EditorDialogState
    data class ExternalConflict(val decision: SaveDecision.ConflictExternallyModified) : EditorDialogState
    data class ReadOnlyTargetChoice(
        val decision: SaveDecision.ReadOnlyMustChooseTarget,
        val isNewLyrics: Boolean = false
    ) : EditorDialogState
    data class UnsavedChanges(val pendingAction: UnsavedPendingAction) : EditorDialogState
    data class DeleteConfirm(val target: EditorDeleteTarget) : EditorDialogState
    data class Retokenize(val lineId: String, val initialText: String) : EditorDialogState
    data class LineActions(
        val lineId: String,
        val oneBasedIndex: Int,
        val previewText: String
    ) : EditorDialogState
    data class SaveFailed(
        val reason: String?,
        val recommendedCopy: PreparedOutput?
    ) : EditorDialogState
}

internal sealed interface EditorUiEvent {
    data class ToastText(val text: String, val longDuration: Boolean = false) : EditorUiEvent
    data class LaunchWritePermission(val intentSender: IntentSender) : EditorUiEvent
    data class LaunchCreateDocument(val suggestedFileName: String, val mimeType: String) : EditorUiEvent
    data object LaunchOpenDocument : EditorUiEvent
    data object NotifyLyricsSaved : EditorUiEvent
    data object Finish : EditorUiEvent
}

internal data class EditorUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val editState: LyricEditState = LyricEditState(
        loaded = LoadedLyrics(
            document = LyricDocument(sourceFormat = LyricFormat.PLAIN_TEXT, timingKind = LyricTimingKind.NONE),
            source = LyricSource.InMemory
        ),
        baselineDocument = LyricDocument(sourceFormat = LyricFormat.PLAIN_TEXT, timingKind = LyricTimingKind.NONE),
        isBlankDraftMode = false
    ),
    val availableSources: List<LoadedLyrics> = emptyList(),
    val isCacheCopyReadOnly: Boolean = false,
    val isMatchCandidateMode: Boolean = false,
    val dialog: EditorDialogState = EditorDialogState.None
)

internal class LyricTimingEditorViewModel(
    application: Application
) : AndroidViewModel(application) {

    private var initializedKey: String? = null
    private var matchCandidateRequest: MatchCandidateEditRequest? = null
    private var hasAutoSelectedPlayback: Boolean = false
    private var currentSong: Song? = null
    private var currentReadSong: Song? = null
    private var preferEmbedded: Boolean = false
    private var preferTtmlOverride: Boolean? = null
    private var copiedToCache: Boolean = false

    private var sessionToken: Long = 0L
    private var pendingSavedDocument: LyricDocument? = null
    private var pendingSavedSessionToken: Long = -1L

    private var session: LyricEditSession = LyricEditSession(
        initialLoaded = LoadedLyrics(
            document = LyricDocument(sourceFormat = LyricFormat.PLAIN_TEXT, timingKind = LyricTimingKind.NONE),
            source = LyricSource.InMemory
        ),
        startInBlankDraftMode = false
    )
    private var openedSnapshot: OriginalSnapshot? = null
    private var storage: AndroidLyricEditStorage? = null
    private var coordinator: LyricEditCoordinator? = null
    private var pendingWriteOp: PendingWriteOperation? = null
    private var pendingExportOutput: PreparedOutput? = null
    private var pendingAfterSaveAction: UnsavedPendingAction? = null

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _events = Channel<EditorUiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val _scrollEvents = Channel<Int>(Channel.BUFFERED)
    val scrollEvents = _scrollEvents.receiveAsFlow()

    fun consumeInitialAutoSelect(): Boolean {
        if (hasAutoSelectedPlayback) return false
        hasAutoSelectedPlayback = true
        return true
    }

    fun initializeForMatchCandidate(request: MatchCandidateEditRequest) {
        val key = "match:${request.matchSessionId}:${request.songIdentity}:${request.candidateKey}:${request.documentVersion}:${request.token}"
        if (initializedKey == key) return
        initializedKey = key
        matchCandidateRequest = request
        hasAutoSelectedPlayback = false

        currentSong = request.song
        currentReadSong = request.song
        preferEmbedded = false
        preferTtmlOverride = null
        copiedToCache = false
        storage = null
        coordinator = null

        openLoadedLyrics(
            rawLoaded = request.loadedLyrics,
            availableSources = emptyList(),
            isMatchCandidateMode = true
        )
    }

    fun initialize(
        song: Song,
        resolveReadTarget: suspend () -> ExternalLyricsReadTarget,
        preferEmbeddedLyrics: Boolean,
        preferTtml: Boolean?,
        musicRepository: MusicRepository,
        audioTagRepository: AudioTagRepository,
        writeSongTags: suspend (Song, AudioTagInfo) -> Result<Unit>
    ) {
        val key = "${song.id}:${song.path}:$preferEmbeddedLyrics:$preferTtml"
        if (initializedKey == key) return
        initializedKey = key
        matchCandidateRequest = null
        hasAutoSelectedPlayback = false

        currentSong = song
        preferEmbedded = preferEmbeddedLyrics
        preferTtmlOverride = preferTtml

        val androidStorage = AndroidLyricEditStorage(
            context = getApplication(),
            musicRepository = musicRepository,
            audioTagRepository = audioTagRepository,
            song = song,
            writeSongTags = writeSongTags
        )
        storage = androidStorage
        coordinator = LyricEditCoordinator(androidStorage)

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val resolvedTarget = withContext(Dispatchers.IO) { resolveReadTarget() }
            currentReadSong = resolvedTarget.song
            copiedToCache = resolvedTarget.copiedToCache
            loadInitialLyrics(musicRepository, resolvedTarget.song)
        }
    }

    private suspend fun loadInitialLyrics(musicRepository: MusicRepository, readSong: Song) {
        _uiState.value = _uiState.value.copy(isLoading = true)
        val (loaded, locals, audioUnreadable) = withContext(Dispatchers.IO) {
            val initial = when {
                preferEmbedded -> {
                    musicRepository.getLoadedLyrics(readSong, SettingsManager.LYRIC_SOURCE_EMBEDDED)
                        ?: musicRepository.getLoadedLyrics(readSong)
                }
                preferTtmlOverride != null -> {
                    musicRepository.reloadLoadedLyricsByFormat(readSong, preferTtmlOverride!!)
                        ?: musicRepository.getLoadedLyrics(readSong)
                }
                else -> musicRepository.getLoadedLyrics(readSong)
            }
            val available = if (copiedToCache) emptyList() else musicRepository.listAvailableLocalLoadedLyrics(readSong)
            val unreadable = initial == null && available.isEmpty() && isUnreadableLocalAudioFile(readSong.path)
            Triple(initial, available, unreadable)
        }
        openLoadedLyrics(loaded, locals)
        if (audioUnreadable) {
            emitToast(R.string.lyric_timing_editor_audio_unreadable, longDuration = true)
        }
    }

    private fun isUnreadableLocalAudioFile(songPath: String): Boolean {
        if (!songPath.startsWith("/")) return false
        val file = File(songPath)
        return !file.exists() || !file.canRead()
    }

    private fun openLoadedLyrics(
        rawLoaded: LoadedLyrics?,
        availableSources: List<LoadedLyrics> = _uiState.value.availableSources,
        isMatchCandidateMode: Boolean = matchCandidateRequest != null
    ) {
        val effectiveLoaded = when {
            rawLoaded == null -> LoadedLyrics(
                document = LyricDocument(sourceFormat = LyricFormat.PLAIN_TEXT, timingKind = LyricTimingKind.NONE),
                source = LyricSource.InMemory
            )
            copiedToCache -> rawLoaded.copy(source = LyricSource.InMemory)
            else -> rawLoaded
        }
        val startBlank = rawLoaded == null || effectiveLoaded.document.lines.isEmpty()
        sessionToken++
        session = LyricEditSession(effectiveLoaded, startInBlankDraftMode = startBlank)
        openedSnapshot = snapshotFor(effectiveLoaded.source)
        pendingWriteOp = null
        pendingExportOutput = null
        pendingSavedDocument = null
        pendingSavedSessionToken = -1L
        _uiState.value = EditorUiState(
            isLoading = false,
            isSaving = false,
            editState = session.state,
            availableSources = availableSources,
            isCacheCopyReadOnly = copiedToCache,
            isMatchCandidateMode = isMatchCandidateMode,
            dialog = EditorDialogState.None
        )
    }

    private fun snapshotFor(source: LyricSource): OriginalSnapshot? {
        if (source.isReadOnly) return null
        val digest = when (source) {
            is LyricSource.ExternalFile -> source.contentDigest
            is LyricSource.ExternalDocumentUri -> source.contentDigest
            is LyricSource.EmbeddedTag -> source.contentDigest
            else -> null
        }
        val keyValueCount = (source as? LyricSource.EmbeddedTag)?.keyValueCount ?: 1
        return OriginalSnapshot(
            source = source,
            contentDigest = digest,
            keyValueCount = keyValueCount
        )
    }

    private val isBusy: Boolean
        get() = _uiState.value.isSaving || _uiState.value.isLoading

    fun lineEditability(lineId: String): LineEditability? = session.lineEditability(lineId)

    fun displayWordUnits(line: DocumentLine): List<TextUnit> = session.displayWordUnits(line)

    fun hasSameStartPeers(lineId: String?): Boolean =
        lineId != null && session.hasSameStartPeers(lineId)

    fun audioPositionToFileTimeMs(audioPositionMs: Long): Long =
        session.audioPositionToFileTimeMs(audioPositionMs)

    fun fileTimeToAudioPositionMs(fileTimeMs: Long): Long =
        session.fileTimeToAudioPositionMs(fileTimeMs)

    fun selectLine(lineId: String?, wordIndex: Int = 0) {
        if (isBusy) return
        session.selectLine(lineId, wordIndex)
        publishSession()
    }

    fun selectWord(lineId: String, wordIndex: Int) {
        if (isBusy) return
        session.selectWord(lineId, wordIndex)
        publishSession()
    }

    fun setWordMode(enabled: Boolean) {
        if (isBusy) return
        session.setWordMode(enabled)
        publishSession()
    }

    fun setSyncSameStartLines(enabled: Boolean) {
        if (isBusy) return
        session.setSyncSameStartLines(enabled)
        publishSession()
    }

    fun updateDraftRawText(rawText: String) {
        if (isBusy) return
        session.updateDraftRawText(rawText)
        publishSession()
    }

    fun confirmBlankDraft() {
        if (isBusy) return
        val result = session.confirmBlankDraft()
        if (result is EditResult.Rejected && result.reason == EditRejectionReason.EMPTY_INPUT) {
            emitToast(R.string.lyric_timing_editor_no_lines)
        }
        publishSession()
    }

    fun undo() {
        if (isBusy) return
        if (session.undo()) publishSession()
    }

    fun redo() {
        if (isBusy) return
        if (session.redo()) publishSession()
    }

    fun stampStartAt(audioPositionMs: Long) {
        if (isBusy) return
        resolvePendingWordDraftIfNeeded()
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.stampWordStart(
                lineId = lineId,
                wordIndex = session.state.selectedWordIndex,
                timeMs = fileTimeMs,
                advanceToNext = false
            )
        } else {
            session.setLineStart(
                lineId = lineId,
                timeMs = fileTimeMs,
                advanceToNext = false
            )
        }
        handleEditResult(result)
    }

    fun stampNextAt(audioPositionMs: Long) {
        if (isBusy) return
        resolvePendingWordDraftIfNeeded()
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.stampWordContinuous(
                lineId = lineId,
                wordIndex = session.state.selectedWordIndex,
                timeMs = fileTimeMs
            )
        } else {
            session.setLineStart(
                lineId = lineId,
                timeMs = fileTimeMs,
                advanceToNext = true
            )
        }
        handleEditResult(result)
    }

    fun stampEndAt(audioPositionMs: Long) {
        if (isBusy) return
        resolvePendingWordDraftIfNeeded()
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.stampWordEnd(
                lineId = lineId,
                wordIndex = session.state.selectedWordIndex,
                timeMs = fileTimeMs,
                advanceToNext = true
            )
        } else {
            session.setLineEnd(lineId, fileTimeMs)
        }
        handleEditResult(result)
    }

    fun stampBackgroundStartAt(lineId: String, audioPositionMs: Long) {
        if (isBusy) return
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        handleEditResult(session.stampBackgroundStart(lineId, fileTimeMs))
    }

    fun stampBackgroundEndAt(lineId: String, audioPositionMs: Long) {
        if (isBusy) return
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        handleEditResult(session.stampBackgroundEnd(lineId, fileTimeMs))
    }

    fun shiftSelected(deltaMs: Long) {
        if (isBusy) return
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.shiftWord(lineId, session.state.selectedWordIndex, deltaMs)
        } else {
            session.shiftLine(lineId, deltaMs)
        }
        handleEditResult(result)
    }

    fun updatePrimaryLineText(lineId: String, text: String) {
        if (isBusy) return
        handleEditResult(session.updatePrimaryLineText(lineId, text))
    }

    fun updateWordText(lineId: String, wordIndex: Int, text: String) {
        if (isBusy) return
        handleEditResult(session.updateWordText(lineId, wordIndex, text))
    }

    fun updateTranslation(lineId: String, text: String) {
        if (isBusy) return
        handleEditResult(session.updateTranslation(lineId, text))
    }

    fun updateTransliteration(lineId: String, text: String) {
        if (isBusy) return
        handleEditResult(session.updateTransliteration(lineId, text))
    }

    fun updateSimpleBackground(lineId: String, text: String) {
        if (isBusy) return
        handleEditResult(session.updateSimpleBackground(lineId, text))
    }

    fun updateAgent(lineId: String, agentId: String?) {
        if (isBusy) return
        handleEditResult(session.updateAgent(lineId, agentId))
    }

    fun insertLineBefore(targetLineId: String) {
        if (isBusy) return
        val linesBefore = session.state.document.lines
        val targetIdx = linesBefore.indexOfFirst { it.id == targetLineId }
        resolvePendingWordDraftIfNeeded()
        val effectiveTargetId = if (session.state.document.lines.any { it.id == targetLineId }) {
            targetLineId
        } else {
            session.state.document.lines.getOrNull(targetIdx)?.id
        }
        val result = if (effectiveTargetId != null) {
            session.insertLineBefore(effectiveTargetId)
        } else {
            session.insertLineAfter(null)
        }
        handleEditResult(result)
        val idx = session.state.document.lines.indexOfFirst { it.id == session.state.selectedLineId }
        if (idx >= 0) _scrollEvents.trySend(idx)
    }

    fun insertLineAfter(targetLineId: String) {
        if (isBusy) return
        val linesBefore = session.state.document.lines
        val targetIdx = linesBefore.indexOfFirst { it.id == targetLineId }
        resolvePendingWordDraftIfNeeded()
        val result = if (session.state.document.lines.any { it.id == targetLineId }) {
            session.insertLineAfter(targetLineId)
        } else {
            val prevId = if (targetIdx > 0) session.state.document.lines.getOrNull(targetIdx - 1)?.id else null
            if (prevId != null) session.insertLineAfter(prevId) else session.insertLineBefore(null)
        }
        handleEditResult(result)
        val idx = session.state.document.lines.indexOfFirst { it.id == session.state.selectedLineId }
        if (idx >= 0) _scrollEvents.trySend(idx)
    }

    fun insertLineAfterSelected() {
        if (isBusy) return
        val selected = session.state.selectedLineId
        if (selected != null) {
            insertLineAfter(selected)
        } else {
            handleEditResult(session.insertLineAfter(null))
        }
    }

    fun updatePendingWordDraftText(lineId: String, text: String) {
        if (isBusy) return
        session.updatePendingWordDraftText(lineId, text)
        publishSession()
    }

    fun commitPendingWordDraft(lineId: String) {
        if (isBusy) return
        if (session.state.pendingWordDraftLineId != lineId) return
        handleEditResult(session.resolvePendingWordDraft(lineId))
    }

    fun commitWordDraftLine(lineId: String, text: String) {
        if (isBusy) return
        handleEditResult(session.commitWordDraftLine(lineId, text))
    }

    fun discardEmptyWordDraftIfNeeded(lineId: String) {
        if (isBusy) return
        handleEditResult(session.discardEmptyWordDraftLine(lineId))
    }

    fun openRetokenizeDialog(lineId: String) {
        if (isBusy) return
        val line = session.state.document.lines.firstOrNull { it.id == lineId } ?: return
        val editability = session.lineEditability(lineId) ?: return
        if (editability.primaryText == com.ella.music.data.lyrics.edit.PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY) {
            emitToast(R.string.lyric_timing_editor_complex_hint)
            return
        }
        setDialog(EditorDialogState.Retokenize(lineId, line.primary?.fullText().orEmpty()))
    }

    fun confirmRetokenize(lineId: String, newText: String) {
        if (isBusy) return
        setDialog(EditorDialogState.None)
        handleEditResult(session.retokenizePrimaryLine(lineId, newText))
    }

    fun requestDeleteLine(lineId: String) {
        if (isBusy) return
        setDialog(EditorDialogState.DeleteConfirm(EditorDeleteTarget.Line(lineId)))
    }

    fun requestDeleteWord(lineId: String, wordIndex: Int) {
        if (isBusy) return
        setDialog(EditorDialogState.DeleteConfirm(EditorDeleteTarget.Word(lineId, wordIndex)))
    }

    fun confirmDelete(target: EditorDeleteTarget) {
        if (isBusy) return
        setDialog(EditorDialogState.None)
        val res = when (target) {
            is EditorDeleteTarget.Line -> session.deleteLine(target.lineId)
            is EditorDeleteTarget.Word -> session.deleteWord(target.lineId, target.wordIndex)
        }
        handleEditResult(res)
    }

    fun openSourceMenu() {
        if (isBusy || matchCandidateRequest != null) return
        setDialog(EditorDialogState.SourceMenu)
    }

    fun openExportFormatPicker() {
        if (isBusy || matchCandidateRequest != null) return
        setDialog(EditorDialogState.ExportFormatPicker)
    }

    fun openLineActionsMenu(lineId: String) {
        if (isBusy) return
        val lines = session.state.document.lines
        val index = lines.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val line = lines[index]
        val rawPreview = if (session.state.pendingWordDraftLineId == lineId && session.state.pendingWordDraftText.isNotBlank()) {
            session.state.pendingWordDraftText
        } else {
            line.primary?.fullText()?.takeIf { it.isNotBlank() }
                ?: line.backgrounds.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() }
                ?: ""
        }
        val truncated = if (rawPreview.length > 120) rawPreview.take(120) + "…" else rawPreview
        setDialog(
            EditorDialogState.LineActions(
                lineId = lineId,
                oneBasedIndex = index + 1,
                previewText = truncated
            )
        )
    }

    fun dismissDialog() {
        val currentDialog = _uiState.value.dialog
        if (currentDialog is EditorDialogState.LossyOverwriteConfirm ||
            currentDialog is EditorDialogState.ExternalConflict ||
            currentDialog is EditorDialogState.ReadOnlyTargetChoice ||
            currentDialog is EditorDialogState.UnsavedChanges ||
            currentDialog is EditorDialogState.SaveFailed
        ) {
            pendingAfterSaveAction = null
        }
        setDialog(EditorDialogState.None)
    }

    fun requestBack() {
        if (_uiState.value.isSaving) return
        if (_uiState.value.isLoading) {
            _events.trySend(EditorUiEvent.Finish)
            return
        }
        resolvePendingWordDraftIfNeeded()
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.ExitEditor))
        } else {
            _events.trySend(EditorUiEvent.Finish)
        }
    }

    fun requestSwitchToSource(loaded: LoadedLyrics) {
        if (isBusy || matchCandidateRequest != null) return
        setDialog(EditorDialogState.None)
        resolvePendingWordDraftIfNeeded()
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.SwitchSource(loaded)))
        } else {
            openLoadedLyrics(loaded)
        }
    }

    fun requestImportLocalFile() {
        if (isBusy || matchCandidateRequest != null) return
        setDialog(EditorDialogState.None)
        resolvePendingWordDraftIfNeeded()
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.ImportFile))
        } else {
            _events.trySend(EditorUiEvent.LaunchOpenDocument)
        }
    }

    fun requestCreateBlank() {
        if (isBusy || matchCandidateRequest != null) return
        setDialog(EditorDialogState.None)
        resolvePendingWordDraftIfNeeded()
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.CreateBlank))
        } else {
            openLoadedLyrics(null)
        }
    }

    fun discardUnsavedAndProceed(action: UnsavedPendingAction) {
        if (isBusy) return
        pendingAfterSaveAction = null
        setDialog(EditorDialogState.None)
        executePendingAction(action)
    }

    fun saveAndProceed(action: UnsavedPendingAction) {
        if (isBusy) return
        setDialog(EditorDialogState.None)
        pendingAfterSaveAction = action
        requestSaveOriginal()
    }

    fun onImportedDocumentPicked(uri: Uri) {
        if (isBusy) return
        val activeStorage = storage ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val loadedPair = activeStorage.loadImportedDocumentUri(uri)
            if (loadedPair == null) {
                _uiState.value = _uiState.value.copy(isLoading = false)
                emitToast(R.string.lyric_timing_editor_source_import_failed)
                return@launch
            }
            val (loaded, snapshot) = loadedPair
            sessionToken++
            session = LyricEditSession(loaded, startInBlankDraftMode = loaded.document.lines.isEmpty())
            openedSnapshot = snapshot
            pendingWriteOp = null
            pendingExportOutput = null
            pendingAfterSaveAction = null
            pendingSavedDocument = null
            pendingSavedSessionToken = -1L
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                editState = session.state,
                isCacheCopyReadOnly = false,
                dialog = EditorDialogState.None
            )
        }
    }

    fun requestSaveOriginal() {
        if (isBusy) return
        val matchRequest = matchCandidateRequest
        if (matchRequest != null) {
            resolvePendingWordDraftIfNeeded()
            if (session.state.isBlankDraftMode) {
                if (session.confirmBlankDraft() is EditResult.Rejected) {
                    emitToast(R.string.lyric_timing_editor_no_lines)
                    pendingAfterSaveAction = null
                    return
                }
                publishSession()
            }
            val updatedDoc = session.state.document
            MatchCandidateEditBridge.publishResult(
                MatchCandidateEditResult(
                    token = matchRequest.token,
                    matchSessionId = matchRequest.matchSessionId,
                    songIdentity = matchRequest.songIdentity,
                    candidateKey = matchRequest.candidateKey,
                    baseDocumentVersion = matchRequest.documentVersion,
                    updatedDocument = updatedDoc
                )
            )
            session.markSaved(
                updatedLoaded = session.state.loaded.copy(document = updatedDoc),
                savedBaselineDocument = updatedDoc
            )
            publishSession()
            pendingAfterSaveAction = null
            _events.trySend(EditorUiEvent.Finish)
            return
        }
        val activeCoordinator = coordinator ?: return
        resolvePendingWordDraftIfNeeded()
        if (session.state.isBlankDraftMode) {
            if (session.confirmBlankDraft() is EditResult.Rejected) {
                emitToast(R.string.lyric_timing_editor_no_lines)
                pendingAfterSaveAction = null
                return
            }
            publishSession()
        }
        val stateSnapshot = session.state
        val snapshotAtStart = openedSnapshot
        val tokenAtStart = sessionToken
        pendingSavedDocument = stateSnapshot.document
        pendingSavedSessionToken = tokenAtStart
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val decision = activeCoordinator.requestSaveOriginal(
                state = stateSnapshot,
                openedSnapshot = snapshotAtStart,
                songPath = currentSong?.path,
                allowWriteAudioTag = !copiedToCache
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(decision, isAudioTagTarget = stateSnapshot.source is LyricSource.EmbeddedTag)
        }
    }

    fun confirmForceOverwrite(decision: SaveDecision.ConfirmLossyOverwrite) {
        if (isBusy) return
        val activeCoordinator = coordinator ?: return
        setDialog(EditorDialogState.None)
        val sourceSnapshot = session.state.source
        val docSnapshot = session.state.document
        val tokenAtStart = sessionToken
        pendingSavedDocument = docSnapshot
        pendingSavedSessionToken = tokenAtStart
        val isAudioTarget = decision.forceDestination is com.ella.music.data.lyrics.edit.PendingWriteDestination.NewAudioTag ||
            ((decision.forceDestination as? com.ella.music.data.lyrics.edit.PendingWriteDestination.Original)?.source
                ?: sourceSnapshot) is LyricSource.EmbeddedTag
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.executeForceOverwrite(
                source = sourceSnapshot,
                forceOutput = decision.forceOutput,
                songPath = currentSong?.path,
                expectedOriginalSnapshot = decision.expectedOriginalSnapshot,
                recommendedCopy = decision.recommendedCopy,
                forceDestination = decision.forceDestination,
                expectedTargetSnapshot = decision.expectedTargetSnapshot
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(result, isAudioTagTarget = isAudioTarget)
        }
    }

    fun writeToNewAudioTagFromReadOnly() {
        if (isBusy) return
        val activeCoordinator = coordinator ?: return
        val songPath = currentSong?.path ?: return
        setDialog(EditorDialogState.None)
        val format = session.recommendedNewFormat()
        val stateSnapshot = session.state
        pendingSavedDocument = stateSnapshot.document
        pendingSavedSessionToken = sessionToken
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.requestWriteToNewAudioTag(
                state = stateSnapshot,
                format = format,
                songPath = songPath
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(result, isAudioTagTarget = true)
        }
    }

    fun startExportWithPreparedOutput(output: PreparedOutput) {
        if (isBusy) return
        setDialog(EditorDialogState.None)
        pendingExportOutput = output
        launchCreateDocumentFor(output.format)
    }

    fun requestExportFormat(format: ExportFormat) {
        if (isBusy) return
        val activeCoordinator = coordinator ?: return
        setDialog(EditorDialogState.None)
        resolvePendingWordDraftIfNeeded()
        if (session.state.isBlankDraftMode) {
            if (session.confirmBlankDraft() is EditResult.Rejected) {
                emitToast(R.string.lyric_timing_editor_no_lines)
                return
            }
            publishSession()
        }
        when (val decision = activeCoordinator.prepareExportCopy(session.state, format)) {
            is SaveDecision.ExportReadyForPicker -> {
                pendingExportOutput = decision.output
                launchCreateDocumentFor(decision.output.format)
            }
            is SaveDecision.NeedsEdit -> handleNeedsEdit(decision)
            SaveDecision.GenerationFailed -> emitToast(R.string.lyric_timing_editor_generation_failed)
            else -> Unit
        }
    }

    fun onExportDocumentCreated(uri: Uri?) {
        val output = pendingExportOutput
        pendingExportOutput = null
        if (uri == null || output == null) {
            pendingAfterSaveAction = null
            return
        }
        val activeCoordinator = coordinator ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.writeExportToUri(
                uri = uri.toString(),
                output = output,
                songPath = currentSong?.path
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            when (result) {
                is SaveDecision.Saved -> {
                    emitToast(R.string.lyric_timing_editor_exported)
                    _events.trySend(EditorUiEvent.NotifyLyricsSaved)
                    pendingAfterSaveAction?.let { action ->
                        pendingAfterSaveAction = null
                        executePendingAction(action)
                    }
                }
                is SaveDecision.Failed -> {
                    emitToast(R.string.lyric_timing_editor_export_failed)
                    pendingAfterSaveAction = null
                }
                else -> pendingAfterSaveAction = null
            }
        }
    }

    /**
     * Handles the system write permission callback (fixes B4):
     * Only resumes the pending write if [granted] is strictly true (`resultCode == Activity.RESULT_OK`).
     * Never re-prompts on denial or cancellation.
     */
    fun onWritePermissionResult(granted: Boolean) {
        val pending = pendingWriteOp
        pendingWriteOp = null
        if (!granted || pending == null) {
            pendingAfterSaveAction = null
            pendingSavedDocument = null
            pendingSavedSessionToken = -1L
            if (!granted) {
                emitToast(R.string.lyric_timing_editor_permission_denied)
            }
            return
        }
        val activeCoordinator = coordinator ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.executePendingWrite(
                pendingOp = pending,
                songPath = currentSong?.path,
                reverifyOriginal = true
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(
                result,
                isAudioTagTarget = pending.destination is com.ella.music.data.lyrics.edit.PendingWriteDestination.NewAudioTag ||
                    (pending.destination as? com.ella.music.data.lyrics.edit.PendingWriteDestination.Original)?.source is LyricSource.EmbeddedTag
            )
        }
    }

    fun reloadFromDisk(musicRepository: MusicRepository) {
        if (isBusy) return
        setDialog(EditorDialogState.None)
        pendingAfterSaveAction = null
        val activeStorage = storage
        val readSong = currentReadSong ?: return
        val currentSource = session.state.source
        if (activeStorage == null) {
            viewModelScope.launch { loadInitialLyrics(musicRepository, readSong) }
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val reloaded = activeStorage.reloadExactSource(
                source = currentSource,
                readSong = readSong,
                preferEmbedded = preferEmbedded,
                preferTtmlOverride = preferTtmlOverride
            )
            if (reloaded == null) {
                _uiState.value = _uiState.value.copy(isLoading = false)
                emitToast(R.string.lyric_timing_editor_reload_failed, longDuration = true)
                return@launch
            }
            val (loaded, newSnapshot) = reloaded
            val available = if (copiedToCache) emptyList() else withContext(Dispatchers.IO) {
                musicRepository.listAvailableLocalLoadedLyrics(readSong)
            }
            sessionToken++
            session = LyricEditSession(loaded, startInBlankDraftMode = loaded.document.lines.isEmpty())
            openedSnapshot = newSnapshot
            pendingWriteOp = null
            pendingExportOutput = null
            pendingSavedDocument = null
            pendingSavedSessionToken = -1L
            _uiState.value = EditorUiState(
                isLoading = false,
                isSaving = false,
                editState = session.state,
                availableSources = available,
                isCacheCopyReadOnly = copiedToCache,
                dialog = EditorDialogState.None
            )
        }
    }

    private fun handleSaveDecision(decision: SaveDecision, isAudioTagTarget: Boolean) {
        val ctx = getApplication<Application>()
        when (decision) {
            SaveDecision.Unchanged -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                emitToast(R.string.lyric_timing_editor_unchanged)
                pendingAfterSaveAction?.let { action ->
                    pendingAfterSaveAction = null
                    executePendingAction(action)
                }
            }
            is SaveDecision.NeedsEdit -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                pendingAfterSaveAction = null
                handleNeedsEdit(decision)
            }
            SaveDecision.GenerationFailed -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                pendingAfterSaveAction = null
                emitToast(R.string.lyric_timing_editor_generation_failed)
            }
            is SaveDecision.Saved -> {
                val expectedDoc = pendingSavedDocument
                val expectedToken = pendingSavedSessionToken
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                if (expectedToken == sessionToken) {
                    val savedFormat = decision.format.toLyricFormat()
                    val currentLoaded = session.state.loaded
                    val updatedDocument = if (currentLoaded.document.sourceFormat != savedFormat) {
                        currentLoaded.document.copy(sourceFormat = savedFormat)
                    } else {
                        currentLoaded.document
                    }
                    val updatedLoaded = currentLoaded.copy(
                        document = updatedDocument,
                        source = decision.updatedSource
                    )
                    val baselineBase = expectedDoc ?: updatedDocument
                    val updatedBaseline = if (baselineBase.sourceFormat != savedFormat) {
                        baselineBase.copy(sourceFormat = savedFormat)
                    } else {
                        baselineBase
                    }
                    session.markSaved(
                        updatedLoaded = updatedLoaded,
                        savedBaselineDocument = updatedBaseline
                    )
                    openedSnapshot = decision.newSnapshot
                    publishSession()
                }
                _events.trySend(EditorUiEvent.NotifyLyricsSaved)
                val msg = if (isAudioTagTarget) {
                    ctx.getString(R.string.lyric_timing_editor_saved_audio_tag, decision.format.name)
                } else {
                    ctx.getString(R.string.lyric_timing_editor_saved_original, decision.format.name)
                }
                _events.trySend(EditorUiEvent.ToastText(msg))
                pendingAfterSaveAction?.let { action ->
                    pendingAfterSaveAction = null
                    executePendingAction(action)
                }
            }
            is SaveDecision.NeedPermission -> {
                val sender = decision.permissionPayload as? IntentSender
                if (sender != null) {
                    pendingWriteOp = decision.pendingOp
                    _events.trySend(EditorUiEvent.LaunchWritePermission(sender))
                } else {
                    pendingSavedDocument = null
                    pendingSavedSessionToken = -1L
                    pendingAfterSaveAction = null
                    emitToast(R.string.song_more_metadata_save_failed)
                }
            }
            is SaveDecision.ConflictExternallyModified -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                setDialog(EditorDialogState.ExternalConflict(decision))
            }
            is SaveDecision.ConfirmLossyOverwrite -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                setDialog(EditorDialogState.LossyOverwriteConfirm(decision))
            }
            is SaveDecision.ReadOnlyMustChooseTarget -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                setDialog(
                    EditorDialogState.ReadOnlyTargetChoice(
                        decision = decision,
                        isNewLyrics = session.state.source is LyricSource.InMemory && !copiedToCache
                    )
                )
            }
            is SaveDecision.ExportReadyForPicker -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                pendingExportOutput = decision.output
                launchCreateDocumentFor(decision.output.format)
            }
            is SaveDecision.Failed -> {
                pendingSavedDocument = null
                pendingSavedSessionToken = -1L
                val sanitized = sanitizeWriteFailureReason(decision.message)
                val fallbackCopy = coordinator
                    ?.prepareExportCopy(session.state, session.recommendedNewFormat())
                    ?.let { it as? SaveDecision.ExportReadyForPicker }
                    ?.output
                setDialog(
                    EditorDialogState.SaveFailed(
                        reason = sanitized,
                        recommendedCopy = fallbackCopy
                    )
                )
            }
        }
    }

    private fun handleNeedsEdit(decision: SaveDecision.NeedsEdit) {
        val ctx = getApplication<Application>()
        val lineNum = (decision.problem.position as? ReadablePosition.LineNumber)?.oneBasedLineNumber
        if (lineNum != null) {
            val idx = (lineNum - 1).coerceIn(0, session.state.document.lines.lastIndex.coerceAtLeast(0))
            session.state.document.lines.getOrNull(idx)?.let { line ->
                session.selectLine(line.id)
                publishSession()
            }
            _scrollEvents.trySend(idx)
        }
        val msg = when (decision.problem.reason) {
            EditProblemReason.NO_SINGABLE_CONTENT -> ctx.getString(R.string.lyric_timing_editor_no_lines)
            EditProblemReason.MISSING_REQUIRED_TIMING -> if (lineNum != null) {
                ctx.getString(R.string.lyric_timing_editor_missing_timing_line, lineNum)
            } else {
                ctx.getString(R.string.lyric_timing_editor_complete_lines)
            }
            EditProblemReason.INVALID_TIME_RANGE -> ctx.getString(
                R.string.lyric_timing_editor_invalid_range,
                lineNum ?: 1
            )
        }
        _events.trySend(EditorUiEvent.ToastText(msg, longDuration = true))
    }

    private fun launchCreateDocumentFor(format: ExportFormat) {
        val song = currentSong
        val baseName = (
            song?.title?.takeIf { it.isNotBlank() }
                ?: song?.fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                ?: "lyrics"
        ).sanitizeExportFileName()
        val ext = when (format) {
            ExportFormat.LRC -> "lrc"
            ExportFormat.ELRC, ExportFormat.WORD_LRC -> "lrc"
            ExportFormat.TTML -> "ttml"
        }
        val mime = when (format) {
            ExportFormat.TTML -> "application/ttml+xml"
            ExportFormat.LRC, ExportFormat.ELRC, ExportFormat.WORD_LRC -> "text/plain"
        }
        _events.trySend(EditorUiEvent.LaunchCreateDocument("$baseName.$ext", mime))
    }

    private fun executePendingAction(action: UnsavedPendingAction) {
        when (action) {
            UnsavedPendingAction.ExitEditor -> _events.trySend(EditorUiEvent.Finish)
            is UnsavedPendingAction.SwitchSource -> openLoadedLyrics(action.loaded)
            UnsavedPendingAction.ImportFile -> _events.trySend(EditorUiEvent.LaunchOpenDocument)
            UnsavedPendingAction.CreateBlank -> openLoadedLyrics(null)
        }
    }

    private fun handleEditResult(result: EditResult) {
        when (result) {
            EditResult.Applied -> publishSession()
            EditResult.NoOp -> Unit
            is EditResult.Rejected -> {
                when (result.reason) {
                    EditRejectionReason.NEGATIVE_TIME -> emitToast(R.string.lyric_timing_editor_negative_time)
                    EditRejectionReason.FIELD_READ_ONLY -> emitToast(R.string.lyric_timing_editor_complex_hint)
                    EditRejectionReason.EMPTY_INPUT -> emitToast(R.string.lyric_timing_editor_no_lines)
                    else -> Unit
                }
            }
        }
    }

    private fun resolvePendingWordDraftIfNeeded() {
        if (session.state.pendingWordDraftLineId == null) return
        session.resolvePendingWordDraft()
        publishSession()
    }

    private fun publishSession() {
        _uiState.value = _uiState.value.copy(editState = session.state)
    }

    private fun setDialog(dialog: EditorDialogState) {
        _uiState.value = _uiState.value.copy(dialog = dialog)
    }

    private fun emitToast(resId: Int, longDuration: Boolean = false) {
        _events.trySend(
            EditorUiEvent.ToastText(
                text = getApplication<Application>().getString(resId),
                longDuration = longDuration
            )
        )
    }

    private fun sanitizeWriteFailureReason(rawMessage: String?): String? {
        val trimmed = rawMessage?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Strip raw local storage paths like "/storage/emulated/0/...: EACCES (Permission denied)"
        val pathPrefixMatch = Regex("""^/(?:storage|data|sdcard|mnt|proc|system)/\S+?:\s*(.+)$""").find(trimmed)
        val cleaned = pathPrefixMatch?.groupValues?.getOrNull(1)?.trim() ?: trimmed
        return cleaned.takeIf { it.isNotBlank() && !it.startsWith("/") }
    }
}

internal fun ExportFormat.toLyricFormat(): LyricFormat = when (this) {
    ExportFormat.TTML -> LyricFormat.TTML
    ExportFormat.LRC -> LyricFormat.LRC
    ExportFormat.ELRC, ExportFormat.WORD_LRC -> LyricFormat.ELRC
}
