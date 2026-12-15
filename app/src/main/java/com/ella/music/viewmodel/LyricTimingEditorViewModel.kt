package com.ella.music.viewmodel

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    data class ReadOnlyTargetChoice(val decision: SaveDecision.ReadOnlyMustChooseTarget) : EditorDialogState
    data class UnsavedChanges(val pendingAction: UnsavedPendingAction) : EditorDialogState
    data class DeleteConfirm(val target: EditorDeleteTarget) : EditorDialogState
    data class Retokenize(val lineId: String, val initialText: String) : EditorDialogState
}

internal sealed interface EditorUiEvent {
    data class ToastText(val text: String, val longDuration: Boolean = false) : EditorUiEvent
    data class ScrollToLine(val lineIndex: Int) : EditorUiEvent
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
        isBlankDraftMode = true
    ),
    val availableSources: List<LoadedLyrics> = emptyList(),
    val isCacheCopyReadOnly: Boolean = false,
    val dialog: EditorDialogState = EditorDialogState.None
)

internal class LyricTimingEditorViewModel(
    application: Application
) : AndroidViewModel(application) {

    private var initializedKey: String? = null
    private var currentSong: Song? = null
    private var currentReadSong: Song? = null
    private var preferEmbedded: Boolean = false
    private var preferTtmlOverride: Boolean? = null
    private var copiedToCache: Boolean = false

    private var session: LyricEditSession = LyricEditSession(
        initialLoaded = LoadedLyrics(
            document = LyricDocument(sourceFormat = LyricFormat.PLAIN_TEXT, timingKind = LyricTimingKind.NONE),
            source = LyricSource.InMemory
        ),
        startInBlankDraftMode = true
    )
    private var openedSnapshot: OriginalSnapshot? = null
    private var storage: AndroidLyricEditStorage? = null
    private var coordinator: LyricEditCoordinator? = null
    private var pendingWriteOp: PendingWriteOperation? = null
    private var pendingExportOutput: PreparedOutput? = null
    private var pendingAfterSaveAction: UnsavedPendingAction? = null

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<EditorUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<EditorUiEvent> = _events.asSharedFlow()

    fun initialize(
        song: Song,
        readSong: Song,
        preferEmbeddedLyrics: Boolean,
        preferTtml: Boolean?,
        isCopiedToCache: Boolean,
        musicRepository: MusicRepository,
        audioTagRepository: AudioTagRepository,
        writeSongTags: suspend (Song, AudioTagInfo) -> Result<Unit>
    ) {
        val key = "${song.id}:${song.path}:${readSong.path}:$preferEmbeddedLyrics:$preferTtml:$isCopiedToCache"
        if (initializedKey == key) return
        initializedKey = key

        currentSong = song
        currentReadSong = readSong
        preferEmbedded = preferEmbeddedLyrics
        preferTtmlOverride = preferTtml
        copiedToCache = isCopiedToCache

        val androidStorage = AndroidLyricEditStorage(
            context = getApplication(),
            musicRepository = musicRepository,
            audioTagRepository = audioTagRepository,
            song = song,
            writeSongTags = writeSongTags
        )
        storage = androidStorage
        coordinator = LyricEditCoordinator(androidStorage)

        loadInitialLyrics(musicRepository, readSong)
    }

    private fun loadInitialLyrics(musicRepository: MusicRepository, readSong: Song) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val (loaded, locals) = withContext(Dispatchers.IO) {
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
                initial to available
            }
            openLoadedLyrics(loaded, locals)
        }
    }

    private fun openLoadedLyrics(
        rawLoaded: LoadedLyrics?,
        availableSources: List<LoadedLyrics> = _uiState.value.availableSources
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
        session = LyricEditSession(effectiveLoaded, startInBlankDraftMode = startBlank)
        openedSnapshot = snapshotFor(effectiveLoaded.source)
        _uiState.value = EditorUiState(
            isLoading = false,
            isSaving = false,
            editState = session.state,
            availableSources = availableSources,
            isCacheCopyReadOnly = copiedToCache,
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
        return OriginalSnapshot(source = source, contentDigest = digest)
    }

    fun lineEditability(lineId: String): LineEditability? = session.lineEditability(lineId)

    fun hasSameStartPeers(lineId: String?): Boolean =
        lineId != null && session.hasSameStartPeers(lineId)

    fun audioPositionToFileTimeMs(audioPositionMs: Long): Long =
        session.audioPositionToFileTimeMs(audioPositionMs)

    fun selectLine(lineId: String?, wordIndex: Int = 0) {
        session.selectLine(lineId, wordIndex)
        publishSession()
    }

    fun selectWord(lineId: String, wordIndex: Int) {
        session.selectWord(lineId, wordIndex)
        publishSession()
    }

    fun setWordMode(enabled: Boolean) {
        session.setWordMode(enabled)
        if (enabled) {
            session.state.selectedLineId?.let { session.ensureLineTokenizedForWordMode(it) }
        }
        publishSession()
    }

    fun setContinuousMode(enabled: Boolean) {
        session.setContinuousMode(enabled)
        publishSession()
    }

    fun setSyncSameStartLines(enabled: Boolean) {
        session.setSyncSameStartLines(enabled)
        publishSession()
    }

    fun updateDraftRawText(rawText: String) {
        session.updateDraftRawText(rawText)
        publishSession()
    }

    fun confirmBlankDraft() {
        val result = session.confirmBlankDraft()
        if (result is EditResult.Rejected && result.reason == EditRejectionReason.EMPTY_INPUT) {
            emitToast(R.string.lyric_timing_editor_no_lines)
        }
        publishSession()
    }

    fun undo() {
        if (session.undo()) publishSession()
    }

    fun redo() {
        if (session.redo()) publishSession()
    }

    fun stampStartAt(audioPositionMs: Long) {
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.ensureLineTokenizedForWordMode(lineId)
            session.stampWordStart(
                lineId = lineId,
                wordIndex = session.state.selectedWordIndex,
                timeMs = fileTimeMs,
                advanceToNext = session.state.isContinuousMode
            )
        } else {
            session.setLineStart(
                lineId = lineId,
                timeMs = fileTimeMs,
                advanceToNext = session.state.isContinuousMode
            )
        }
        handleEditResult(result)
    }

    fun stampEndAt(audioPositionMs: Long) {
        val fileTimeMs = session.audioPositionToFileTimeMs(audioPositionMs)
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.stampWordEnd(lineId, session.state.selectedWordIndex, fileTimeMs)
        } else {
            session.setLineEnd(lineId, fileTimeMs)
        }
        handleEditResult(result)
    }

    fun shiftSelected(deltaMs: Long) {
        val lineId = session.state.selectedLineId ?: return
        val result = if (session.state.isWordMode) {
            session.shiftWord(lineId, session.state.selectedWordIndex, deltaMs)
        } else {
            session.shiftLine(lineId, deltaMs)
        }
        handleEditResult(result)
    }

    fun updatePrimaryLineText(lineId: String, text: String) {
        handleEditResult(session.updatePrimaryLineText(lineId, text))
    }

    fun updateWordText(lineId: String, wordIndex: Int, text: String) {
        handleEditResult(session.updateWordText(lineId, wordIndex, text))
    }

    fun updateTranslation(lineId: String, text: String) {
        handleEditResult(session.updateTranslation(lineId, text))
    }

    fun updateTransliteration(lineId: String, text: String) {
        handleEditResult(session.updateTransliteration(lineId, text))
    }

    fun updateSimpleBackground(lineId: String, text: String) {
        handleEditResult(session.updateSimpleBackground(lineId, text))
    }

    fun updateAgent(lineId: String, agentId: String?) {
        handleEditResult(session.updateAgent(lineId, agentId))
    }

    fun insertLineAfterSelected() {
        handleEditResult(session.insertLineAfter(session.state.selectedLineId))
    }

    fun openRetokenizeDialog(lineId: String) {
        val line = session.state.document.lines.firstOrNull { it.id == lineId } ?: return
        val editability = session.lineEditability(lineId) ?: return
        if (editability.primaryText == com.ella.music.data.lyrics.edit.PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY) {
            emitToast(R.string.lyric_timing_editor_complex_hint)
            return
        }
        setDialog(EditorDialogState.Retokenize(lineId, line.primary?.fullText().orEmpty()))
    }

    fun confirmRetokenize(lineId: String, newText: String) {
        setDialog(EditorDialogState.None)
        handleEditResult(session.retokenizePrimaryLine(lineId, newText))
    }

    fun requestDeleteLine(lineId: String) {
        setDialog(EditorDialogState.DeleteConfirm(EditorDeleteTarget.Line(lineId)))
    }

    fun requestDeleteWord(lineId: String, wordIndex: Int) {
        setDialog(EditorDialogState.DeleteConfirm(EditorDeleteTarget.Word(lineId, wordIndex)))
    }

    fun confirmDelete(target: EditorDeleteTarget) {
        setDialog(EditorDialogState.None)
        val res = when (target) {
            is EditorDeleteTarget.Line -> session.deleteLine(target.lineId)
            is EditorDeleteTarget.Word -> session.deleteWord(target.lineId, target.wordIndex)
        }
        handleEditResult(res)
    }

    fun openSourceMenu() {
        setDialog(EditorDialogState.SourceMenu)
    }

    fun openExportFormatPicker() {
        setDialog(EditorDialogState.ExportFormatPicker)
    }

    fun dismissDialog() {
        setDialog(EditorDialogState.None)
    }

    fun requestBack() {
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.ExitEditor))
        } else {
            _events.tryEmit(EditorUiEvent.Finish)
        }
    }

    fun requestSwitchToSource(loaded: LoadedLyrics) {
        setDialog(EditorDialogState.None)
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.SwitchSource(loaded)))
        } else {
            openLoadedLyrics(loaded)
        }
    }

    fun requestImportLocalFile() {
        setDialog(EditorDialogState.None)
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.ImportFile))
        } else {
            _events.tryEmit(EditorUiEvent.LaunchOpenDocument)
        }
    }

    fun requestCreateBlank() {
        setDialog(EditorDialogState.None)
        if (session.state.hasUnsavedChanges) {
            setDialog(EditorDialogState.UnsavedChanges(UnsavedPendingAction.CreateBlank))
        } else {
            openLoadedLyrics(null)
        }
    }

    fun discardUnsavedAndProceed(action: UnsavedPendingAction) {
        setDialog(EditorDialogState.None)
        executePendingAction(action)
    }

    fun saveAndProceed(action: UnsavedPendingAction) {
        setDialog(EditorDialogState.None)
        pendingAfterSaveAction = action
        requestSaveOriginal()
    }

    fun onImportedDocumentPicked(uri: Uri) {
        val activeStorage = storage ?: return
        viewModelScope.launch {
            val loadedPair = activeStorage.loadImportedDocumentUri(uri)
            if (loadedPair == null) {
                emitToast(R.string.lyric_timing_editor_source_import_failed)
                return@launch
            }
            val (loaded, snapshot) = loadedPair
            session = LyricEditSession(loaded, startInBlankDraftMode = loaded.document.lines.isEmpty())
            openedSnapshot = snapshot
            _uiState.value = _uiState.value.copy(
                editState = session.state,
                isCacheCopyReadOnly = false,
                dialog = EditorDialogState.None
            )
        }
    }

    fun requestSaveOriginal() {
        val activeCoordinator = coordinator ?: return
        if (session.state.isBlankDraftMode) {
            if (session.confirmBlankDraft() is EditResult.Rejected) {
                emitToast(R.string.lyric_timing_editor_no_lines)
                pendingAfterSaveAction = null
                return
            }
            publishSession()
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val decision = activeCoordinator.requestSaveOriginal(
                state = session.state,
                openedSnapshot = openedSnapshot,
                songPath = currentSong?.path,
                allowWriteAudioTag = !copiedToCache
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(decision, isAudioTagTarget = session.state.source is LyricSource.EmbeddedTag)
        }
    }

    fun confirmForceOverwrite(decision: SaveDecision.ConfirmLossyOverwrite) {
        val activeCoordinator = coordinator ?: return
        setDialog(EditorDialogState.None)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.executeForceOverwrite(
                source = session.state.source,
                forceOutput = decision.forceOutput,
                songPath = currentSong?.path
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(result, isAudioTagTarget = session.state.source is LyricSource.EmbeddedTag)
        }
    }

    fun writeToNewAudioTagFromReadOnly() {
        val activeCoordinator = coordinator ?: return
        val songPath = currentSong?.path ?: return
        setDialog(EditorDialogState.None)
        val format = session.recommendedNewFormat()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.requestWriteToNewAudioTag(
                state = session.state,
                format = format,
                songPath = songPath
            )
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(result, isAudioTagTarget = true)
        }
    }

    fun startExportWithPreparedOutput(output: PreparedOutput) {
        setDialog(EditorDialogState.None)
        pendingExportOutput = output
        launchCreateDocumentFor(output.format)
    }

    fun requestExportFormat(format: ExportFormat) {
        val activeCoordinator = coordinator ?: return
        setDialog(EditorDialogState.None)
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
        if (uri == null || output == null) return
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
                    _events.tryEmit(EditorUiEvent.NotifyLyricsSaved)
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
            if (!granted) {
                emitToast(R.string.lyric_timing_editor_permission_denied)
            }
            return
        }
        val activeCoordinator = coordinator ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = activeCoordinator.executePendingWrite(pending, currentSong?.path)
            _uiState.value = _uiState.value.copy(isSaving = false)
            handleSaveDecision(result, isAudioTagTarget = true)
        }
    }

    fun reloadFromDisk(musicRepository: MusicRepository) {
        setDialog(EditorDialogState.None)
        val readSong = currentReadSong ?: return
        loadInitialLyrics(musicRepository, readSong)
    }

    private fun handleSaveDecision(decision: SaveDecision, isAudioTagTarget: Boolean) {
        val ctx = getApplication<Application>()
        when (decision) {
            SaveDecision.Unchanged -> {
                emitToast(R.string.lyric_timing_editor_unchanged)
                pendingAfterSaveAction?.let { action ->
                    pendingAfterSaveAction = null
                    executePendingAction(action)
                }
            }
            is SaveDecision.NeedsEdit -> {
                pendingAfterSaveAction = null
                handleNeedsEdit(decision)
            }
            SaveDecision.GenerationFailed -> {
                pendingAfterSaveAction = null
                emitToast(R.string.lyric_timing_editor_generation_failed)
            }
            is SaveDecision.Saved -> {
                val updatedLoaded = session.state.loaded.copy(source = decision.updatedSource)
                session.markSaved(updatedLoaded)
                openedSnapshot = decision.newSnapshot
                publishSession()
                _events.tryEmit(EditorUiEvent.NotifyLyricsSaved)
                val msg = if (isAudioTagTarget) {
                    ctx.getString(R.string.lyric_timing_editor_saved_audio_tag, decision.format.name)
                } else {
                    ctx.getString(R.string.lyric_timing_editor_saved_original, decision.format.name)
                }
                _events.tryEmit(EditorUiEvent.ToastText(msg))
                pendingAfterSaveAction?.let { action ->
                    pendingAfterSaveAction = null
                    executePendingAction(action)
                }
            }
            is SaveDecision.NeedPermission -> {
                val sender = decision.permissionPayload as? IntentSender
                if (sender != null) {
                    pendingWriteOp = decision.pendingOp
                    _events.tryEmit(EditorUiEvent.LaunchWritePermission(sender))
                } else {
                    pendingAfterSaveAction = null
                    emitToast(R.string.song_more_metadata_save_failed)
                }
            }
            is SaveDecision.ConflictExternallyModified -> {
                pendingAfterSaveAction = null
                setDialog(EditorDialogState.ExternalConflict(decision))
            }
            is SaveDecision.ConfirmLossyOverwrite -> {
                pendingAfterSaveAction = null
                setDialog(EditorDialogState.LossyOverwriteConfirm(decision))
            }
            is SaveDecision.ReadOnlyMustChooseTarget -> {
                pendingAfterSaveAction = null
                setDialog(EditorDialogState.ReadOnlyTargetChoice(decision))
            }
            is SaveDecision.ExportReadyForPicker -> {
                pendingExportOutput = decision.output
                launchCreateDocumentFor(decision.output.format)
            }
            is SaveDecision.Failed -> {
                pendingAfterSaveAction = null
                val msg = decision.message?.takeIf { it.isNotBlank() }
                    ?: ctx.getString(R.string.song_more_metadata_save_failed)
                _events.tryEmit(EditorUiEvent.ToastText(msg, longDuration = true))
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
            _events.tryEmit(EditorUiEvent.ScrollToLine(idx))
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
        _events.tryEmit(EditorUiEvent.ToastText(msg, longDuration = true))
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
            ExportFormat.ELRC -> "lrc"
            ExportFormat.TTML -> "ttml"
        }
        val mime = when (format) {
            ExportFormat.TTML -> "application/ttml+xml"
            ExportFormat.LRC, ExportFormat.ELRC -> "text/plain"
        }
        _events.tryEmit(EditorUiEvent.LaunchCreateDocument("$baseName.$ext", mime))
    }

    private fun executePendingAction(action: UnsavedPendingAction) {
        when (action) {
            UnsavedPendingAction.ExitEditor -> _events.tryEmit(EditorUiEvent.Finish)
            is UnsavedPendingAction.SwitchSource -> openLoadedLyrics(action.loaded)
            UnsavedPendingAction.ImportFile -> _events.tryEmit(EditorUiEvent.LaunchOpenDocument)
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

    private fun publishSession() {
        _uiState.value = _uiState.value.copy(editState = session.state)
    }

    private fun setDialog(dialog: EditorDialogState) {
        _uiState.value = _uiState.value.copy(dialog = dialog)
    }

    private fun emitToast(resId: Int, longDuration: Boolean = false) {
        _events.tryEmit(
            EditorUiEvent.ToastText(
                text = getApplication<Application>().getString(resId),
                longDuration = longDuration
            )
        )
    }
}
