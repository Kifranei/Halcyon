package com.ella.music.ui.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.exception.WritePermissionRequiredException
import com.ella.music.data.lyrics.LyricsSidecarFormat
import com.ella.music.data.lyrics.LyricsSidecarPaths
import com.ella.music.data.lyrics.LyricsSidecarSaveResult
import com.ella.music.data.lyrics.LyricsSidecarStorage
import com.ella.music.data.lyrics.MatchCandidateEditBridge
import com.ella.music.data.lyrics.PluginLyricsWriteGuard
import com.ella.music.data.lyrics.PluginTagApplyOutcome
import com.ella.music.data.lyrics.PluginWritePlan
import com.ella.music.data.lyrics.PluginWritePrepareOutcome
import com.ella.music.data.lyrics.PluginWriteTarget
import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToLines
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.inspectAudioTagByKey
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.EditProblem
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ReadablePosition
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubySegment
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.LyricoPluginManager
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.defaultRenderFormat
import com.ella.music.plugin.source.toAudioTagInfo
import com.ella.music.plugin.source.toLyricDocument
import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.EllaLoadingIndicator
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.EllaMiuixDialogActions
import com.ella.music.ui.components.EllaSearchBar
import com.ella.music.ui.components.EllaSpinnerPreference
import com.ella.music.ui.components.LyricExportLossFormatter
import com.ella.music.ui.components.LyricTimingEditorLauncher
import com.ella.music.ui.components.SafeCoverImage
import com.ella.music.ui.components.toast
import com.ella.music.viewmodel.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class PluginLyricsTagEditorMatch(
    val tags: AudioTagInfo,
    val lyrics: String,
    val isTtml: Boolean
)

@Composable
internal fun PluginLyricsMatchSheet(
    song: Song,
    mainViewModel: MainViewModel,
    onWriteMetadata: (suspend (Song, AudioTagInfo) -> Result<Song?>)? = null,
    onDismiss: () -> Unit,
    onWritePermissionRequired: (WritePermissionRequiredException, suspend () -> Unit) -> Unit,
    onSongUpdated: (Song?) -> Unit = {},
    onApplyToTagEditor: ((PluginLyricsTagEditorMatch) -> Unit)? = null,
    onSidecarSaved: (Song) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val manager = remember(context) { LyricoPluginManager(context) }
    val sessionStore = mainViewModel.lyricMatchSessionStore

    // Ensure session exists and is bound to the song at open time (never follows player song changes).
    val sessionState by sessionStore.state.collectAsState()
    val session = remember(song.id, song.path, sessionState) {
        sessionState?.takeIf { it.songIdentity == com.ella.music.viewmodel.PluginLyricsMatchSessionStore.songIdentityFor(song) }
            ?: sessionStore.ensureSession(song)
    }
    val boundSong = session.boundSong

    val enabledSources by produceState(initialValue = -1, manager) {
        value = manager.enabledSources().size
    }

    // Consume any pending or live results returned from LyricTimingEditorActivity.
    LaunchedEffect(session.sessionId) {
        sessionStore.consumePendingBridgeResults()
        MatchCandidateEditBridge.results.collect { result ->
            sessionStore.applyEditorResult(result)
        }
    }

    // Dismiss search keyboard whenever the preview sheet opens.
    LaunchedEffect(session.showPreviewSheet) {
        if (session.showPreviewSheet) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val settingsManager = mainViewModel.settingsManager
    val persistedSaveDestination by settingsManager.lyricMatchSaveDestination
        .collectAsState(initial = SettingsManager.LYRIC_MATCH_SAVE_EMBEDDED)
    var pendingSaveDestination by remember { mutableStateOf<Int?>(null) }
    val saveDestination = pendingSaveDestination ?: persistedSaveDestination
    var savingWrite by remember { mutableStateOf(false) }
    var searchJob by remember(session.sessionId) { mutableStateOf<Job?>(null) }
    var fetchLyricsJob by remember(session.sessionId) { mutableStateOf<Job?>(null) }
    var lastPreviewTitle by remember(session.sessionId) { mutableStateOf<String?>(null) }

    LaunchedEffect(session.selectedHit) {
        session.selectedHit?.song?.title?.takeIf { it.isNotBlank() }?.let { title ->
            lastPreviewTitle = title
        }
    }

    DisposableEffect(session.sessionId) {
        onDispose {
            searchJob?.cancel()
            fetchLyricsJob?.cancel()
        }
    }

    BackHandler(
        enabled = !session.showPreviewSheet &&
            session.pendingWritePlan == null &&
            !session.showDiscardConfirm &&
            session.hasEditedUnappliedCandidate
    ) {
        sessionStore.requestDismiss(onDismiss)
    }

    val lyricsOptions = remember(session.renderFormat, session.includeTranslation, session.includeRomanization) {
        PluginLyricsRenderOptions(
            format = session.renderFormat,
            includeTranslation = session.includeTranslation,
            includeRomanization = session.includeRomanization
        )
    }

    val selectedCandidate = session.selectedCandidate
    val previewOutput = remember(selectedCandidate, lyricsOptions) {
        selectedCandidate?.let { PluginLyricsWriteGuard.generatePreview(it, lyricsOptions) }
    }
    val previewDocForDisplay: LyricDocument? = remember(selectedCandidate, previewOutput, lyricsOptions) {
        previewOutput?.reparsedDocument
            ?: selectedCandidate?.confirmedDocument?.let { doc ->
                DocumentFormatWriters.filterDocumentCompanions(
                    document = doc,
                    includeTranslation = lyricsOptions.includeTranslation,
                    includeRomanization = lyricsOptions.includeRomanization
                )
            }
    }
    val previewLines: List<LyricLine> = remember(previewDocForDisplay) {
        previewDocForDisplay?.let { doc ->
            projectDocumentToLines(doc, PlaybackDisplayPreferences())
        }.orEmpty()
    }
    val isTtmlPreview = previewOutput?.format == ExportFormat.TTML ||
        (previewOutput == null && session.renderFormat == PluginLyricsRenderFormat.TTML)

    fun showEditProblemToast(problem: EditProblem) {
        val lineNum = (problem.position as? ReadablePosition.LineNumber)?.oneBasedLineNumber
        val msg = when (problem.reason) {
            EditProblemReason.NO_SINGABLE_CONTENT -> context.getString(R.string.lyric_timing_editor_no_lines)
            EditProblemReason.MISSING_REQUIRED_TIMING -> if (lineNum != null) {
                context.getString(R.string.lyric_timing_editor_missing_timing_line, lineNum)
            } else {
                context.getString(R.string.lyric_timing_editor_complete_lines)
            }
            EditProblemReason.INVALID_TIME_RANGE -> context.getString(
                R.string.lyric_timing_editor_invalid_range,
                lineNum ?: 1
            )
        }
        context.toast(msg, Toast.LENGTH_LONG)
    }

    suspend fun inspectWriteTarget(
        target: PluginWriteTarget,
        preferSafOnly: Boolean = false
    ): WriteTargetSnapshot =
        withContext(Dispatchers.IO) {
            when (target) {
                PluginWriteTarget.EmbeddedTtmlTag,
                PluginWriteTarget.EmbeddedLyricsTag -> {
                    val tagKey = if (target == PluginWriteTarget.EmbeddedTtmlTag) "TTMLLYRIC" else "LYRICS"
                    val tagRepo = mainViewModel.repository.tagRepository
                    tagRepo.clear(boundSong.path)
                    val readResult = runCatching { tagRepo.readTagsForInspectionBlocking(boundSong.path) }
                    val info = readResult.getOrNull()
                    val inspection = if (readResult.isFailure || info == null) {
                        TargetInspectionResult.Unreadable(readResult.exceptionOrNull()?.message)
                    } else {
                        inspectAudioTagByKey(info, tagKey)
                    }
                    WriteTargetSnapshot(
                        target = WriteTargetIdentity.AudioTag(boundSong.path, tagKey),
                        intent = if (inspection is TargetInspectionResult.NotFound) WriteIntent.CREATE else WriteIntent.OVERWRITE,
                        inspection = inspection
                    )
                }
                is PluginWriteTarget.Sidecar -> {
                    LyricsSidecarStorage.inspectExisting(
                        context = context,
                        song = boundSong,
                        format = target.format,
                        preferSafOnly = preferSafOnly
                    )?.snapshot ?: WriteTargetSnapshot(
                        target = WriteTargetIdentity.DirectFile(boundSong.path),
                        intent = WriteIntent.OVERWRITE,
                        inspection = TargetInspectionResult.Unreadable("Unable to resolve sidecar location")
                    )
                }
            }
        }

    suspend fun commitVerifiedPlan(plan: PluginWritePlan) {
        val currentSession = sessionStore.state.value
        val currentCandidate = currentSession?.selectedCandidate
        val currentOptions = currentSession?.let {
            PluginLyricsRenderOptions(
                format = it.renderFormat,
                includeTranslation = it.includeTranslation,
                includeRomanization = it.includeRomanization
            )
        }
        val currentSnapshot = withContext(Dispatchers.IO) {
            when (plan.target) {
                is PluginWriteTarget.Sidecar ->
                    LyricsSidecarStorage.reinspectForCommit(context, plan.targetSnapshot.target)
                PluginWriteTarget.EmbeddedTtmlTag,
                PluginWriteTarget.EmbeddedLyricsTag ->
                    inspectWriteTarget(plan.target)
            }
        }
        val verification = if (currentSession == null || currentCandidate == null || currentOptions == null) {
            TargetVerificationOutcome.CONFLICT
        } else {
            PluginLyricsWriteGuard.verifyBeforeCommit(
                plan = plan,
                currentSessionId = currentSession.sessionId,
                currentSongId = boundSong.id,
                currentSongPath = boundSong.path,
                currentCandidateKey = currentCandidate.candidateKey,
                currentDocumentVersion = currentCandidate.version,
                currentOptions = currentOptions,
                currentTargetSnapshot = currentSnapshot
            )
        }
        when (verification) {
            TargetVerificationOutcome.UNVERIFIABLE -> {
                context.toast(R.string.lyric_match_target_unreadable, Toast.LENGTH_LONG)
                return
            }
            TargetVerificationOutcome.CONFLICT -> {
                context.toast(R.string.lyric_match_target_conflict, Toast.LENGTH_LONG)
                return
            }
            TargetVerificationOutcome.ALLOW_CREATE,
            TargetVerificationOutcome.ALLOW_OVERWRITE -> Unit
        }
        when (val target = plan.target) {
            PluginWriteTarget.EmbeddedTtmlTag,
            PluginWriteTarget.EmbeddedLyricsTag -> {
                val tags = if (target == PluginWriteTarget.EmbeddedTtmlTag) {
                    AudioTagInfo(customTags = mapOf("TTMLLYRIC" to listOf(plan.content)))
                } else {
                    AudioTagInfo(lyrics = plan.content)
                }
                val result = onWriteMetadata?.invoke(boundSong, tags)
                    ?: mainViewModel.writeSongMetadata(boundSong, tags)
                val error = result.exceptionOrNull()
                if (error is WritePermissionRequiredException) {
                    onWritePermissionRequired(error) { commitVerifiedPlan(plan) }
                    return
                }
                if (result.isSuccess) {
                    mainViewModel.repository.clearLyricsCache(boundSong)
                    onSongUpdated(result.getOrNull())
                    context.toast(R.string.lyric_match_write_success)
                    sessionStore.clearSession()
                    onDismiss()
                } else {
                    context.toast(context.getString(R.string.lyric_match_write_failed, error?.message.orEmpty()))
                }
            }
            is PluginWriteTarget.Sidecar -> {
                val result = withContext(Dispatchers.IO) {
                    LyricsSidecarStorage.saveVerified(
                        context = context,
                        song = boundSong,
                        snapshot = plan.targetSnapshot,
                        fileName = target.fileName,
                        content = plan.content
                    )
                }
                when (result) {
                    is LyricsSidecarSaveResult.Saved -> {
                        mainViewModel.repository.clearLyricsCache(boundSong)
                        onSidecarSaved(boundSong)
                        context.toast(context.getString(R.string.lyric_sidecar_saved, result.fileName))
                        sessionStore.clearSession()
                        onDismiss()
                    }
                    LyricsSidecarSaveResult.Conflict ->
                        context.toast(R.string.lyric_match_target_conflict, Toast.LENGTH_LONG)
                    LyricsSidecarSaveResult.RemoteUnsupported ->
                        context.toast(R.string.lyric_match_remote_not_supported)
                    LyricsSidecarSaveResult.NoWriteAccess -> {
                        // Direct file write failed (e.g., scoped storage): try SAF fallback with fresh inspection.
                        if (plan.targetSnapshot.target is WriteTargetIdentity.DirectFile &&
                            currentSession != null && currentCandidate != null && currentOptions != null
                        ) {
                            val safSnapshot = inspectWriteTarget(target, preferSafOnly = true)
                            if (safSnapshot.target is WriteTargetIdentity.ExistingDocumentUri ||
                                safSnapshot.target is WriteTargetIdentity.NewSafDocument
                            ) {
                                when (
                                    val safOutcome = PluginLyricsWriteGuard.prepareWritePlan(
                                        sessionId = currentSession.sessionId,
                                        songId = boundSong.id,
                                        songPath = boundSong.path,
                                        candidate = currentCandidate,
                                        target = target,
                                        options = currentOptions,
                                        targetSnapshot = safSnapshot
                                    )
                                ) {
                                    is PluginWritePrepareOutcome.Planned -> {
                                        if (safOutcome.plan.requiresConfirmation) {
                                            sessionStore.setPendingWritePlan(safOutcome.plan)
                                        } else {
                                            commitVerifiedPlan(safOutcome.plan)
                                        }
                                        return
                                    }
                                    is PluginWritePrepareOutcome.TargetUnreadable -> {
                                        context.toast(R.string.lyric_match_target_unreadable, Toast.LENGTH_LONG)
                                        return
                                    }
                                    is PluginWritePrepareOutcome.NeedsEdit -> {
                                        showEditProblemToast(safOutcome.problem)
                                        return
                                    }
                                    PluginWritePrepareOutcome.EmptyOrConvertFailed -> {
                                        context.toast(R.string.lyric_sidecar_convert_failed)
                                        return
                                    }
                                }
                            }
                        }
                        context.toast(R.string.lyric_sidecar_no_write_access, Toast.LENGTH_LONG)
                    }
                }
            }
        }
    }

    fun requestProtectedWrite(target: PluginWriteTarget) {
        val startSessionId = session.sessionId
        val candidate = session.selectedCandidate ?: return
        val startOptions = lyricsOptions
        if (boundSong.path.isBlank() ||
            boundSong.path.startsWith("http://", true) ||
            boundSong.path.startsWith("https://", true)
        ) {
            context.toast(R.string.lyric_match_remote_not_supported)
            return
        }
        if (savingWrite) return
        savingWrite = true
        scope.launch {
            try {
                val targetSnapshot = inspectWriteTarget(target)
                val latest = sessionStore.state.value
                val latestCandidate = latest?.selectedCandidate
                if (latest == null ||
                    latest.sessionId != startSessionId ||
                    latestCandidate == null ||
                    latestCandidate.candidateKey != candidate.candidateKey ||
                    latestCandidate.version != candidate.version ||
                    latest.renderFormat != startOptions.format ||
                    latest.includeTranslation != startOptions.includeTranslation ||
                    latest.includeRomanization != startOptions.includeRomanization
                ) {
                    return@launch
                }
                when (
                    val outcome = PluginLyricsWriteGuard.prepareWritePlan(
                        sessionId = startSessionId,
                        songId = boundSong.id,
                        songPath = boundSong.path,
                        candidate = latestCandidate,
                        target = target,
                        options = startOptions,
                        targetSnapshot = targetSnapshot
                    )
                ) {
                    is PluginWritePrepareOutcome.TargetUnreadable -> {
                        context.toast(R.string.lyric_match_target_unreadable, Toast.LENGTH_LONG)
                    }
                    is PluginWritePrepareOutcome.NeedsEdit -> {
                        showEditProblemToast(outcome.problem)
                    }
                    PluginWritePrepareOutcome.EmptyOrConvertFailed -> {
                        context.toast(R.string.lyric_sidecar_convert_failed)
                    }
                    is PluginWritePrepareOutcome.Planned -> {
                        if (outcome.plan.requiresConfirmation) {
                            sessionStore.setPendingWritePlan(outcome.plan)
                        } else {
                            commitVerifiedPlan(outcome.plan)
                        }
                    }
                }
            } finally {
                savingWrite = false
            }
        }
    }

    fun runSearch() {
        if (enabledSources <= 0) {
            sessionStore.setMessage(context.getString(R.string.lyric_match_no_sources))
            return
        }
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        searchJob?.cancel()
        fetchLyricsJob?.cancel()
        val token = sessionStore.beginSearch() ?: return
        val searchQuery = sessionStore.state.value?.query?.ifBlank { boundSong.title } ?: boundSong.title
        searchJob = scope.launch {
            val result = runCatching { manager.searchSongs(searchQuery) }
            result.onSuccess { hits ->
                sessionStore.completeSearch(
                    token = token,
                    results = hits,
                    emptyMessage = context.getString(R.string.lyric_match_no_results)
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                sessionStore.failSearch(
                    token = token,
                    message = context.getString(R.string.lyric_match_no_results)
                )
            }
        }
    }

    // Run initial search only once per session (survives rotation, density/font change, and editor return).
    LaunchedEffect(session.sessionId, enabledSources) {
        if (enabledSources < 0) return@LaunchedEffect
        if (enabledSources == 0) {
            sessionStore.setMessage(context.getString(R.string.lyric_match_no_sources))
        } else if (!session.hasSearched) {
            runSearch()
        }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = session.resultListScrollIndex,
        initialFirstVisibleItemScrollOffset = session.resultListScrollOffset
    )
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                sessionStore.updateScrollPosition(index, offset)
            }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        EllaSearchBar(
            query = session.query,
            onQueryChange = { sessionStore.updateQuery(it) },
            placeholder = stringResource(R.string.lyric_match_query_label),
            onSearch = { runSearch() },
            active = !session.showPreviewSheet,
            autoFocus = if (session.showPreviewSheet) false else null,
            modifier = Modifier.fillMaxWidth()
        )
        session.message?.let {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = it, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        if (session.loading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                EllaLoadingIndicator()
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f, fill = false)
        ) {
            items(session.results) { hit ->
                PluginSearchResultRow(
                    hit = hit,
                    selected = (session.fetchingHit ?: session.selectedHit) == hit,
                    onClick = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        fetchLyricsJob?.cancel()
                        if (sessionStore.openCachedCandidatePreview(hit)) {
                            return@PluginSearchResultRow
                        }
                        val token = sessionStore.beginCandidateFetch(hit) ?: return@PluginSearchResultRow
                        fetchLyricsJob = scope.launch {
                            val fetchResult = runCatching { manager.getLyrics(hit) }
                            fetchResult.onSuccess { result ->
                                val doc = result?.toLyricDocument()
                                if (result == null || doc == null || doc.lines.isEmpty()) {
                                    sessionStore.failCandidateFetch(
                                        token = token,
                                        message = context.getString(R.string.lyric_match_fetch_failed)
                                    )
                                } else {
                                    sessionStore.completeCandidateFetch(
                                        token = token,
                                        hit = hit,
                                        rawResult = result,
                                        document = doc,
                                        defaultFormat = result.defaultRenderFormat()
                                    )
                                }
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                sessionStore.failCandidateFetch(
                                    token = token,
                                    message = context.getString(R.string.lyric_match_fetch_failed)
                                )
                            }
                        }
                    }
                )
            }
        }

        if (session.fetchingLyrics) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                EllaLoadingIndicator()
            }
        }
    }

    EllaMiuixBottomSheet(
        show = session.showPreviewSheet,
        title = session.selectedHit?.song?.title?.takeIf { it.isNotBlank() }
            ?: lastPreviewTitle
            ?: stringResource(R.string.lyric_match_preview),
        onDismissRequest = { sessionStore.setShowPreviewSheet(false) },
        enableNestedScroll = false
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val previewMaxHeight = minOf(280.dp, maxHeight * 0.34f)
            val isNarrow = maxWidth < 360.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                LyricsRenderControls(
                    selectedFormat = session.renderFormat,
                    onFormatChange = { sessionStore.updateRenderFormat(it) },
                    includeTranslation = session.includeTranslation,
                    onIncludeTranslationChange = { sessionStore.updateIncludeTranslation(it) },
                    includeRomanization = session.includeRomanization,
                    onIncludeRomanizationChange = { sessionStore.updateIncludeRomanization(it) }
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lyric_match_preview),
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .clickable(enabled = selectedCandidate != null) {
                                val request = sessionStore.createEditorRequestForSelectedCandidate()
                                if (request == null) {
                                    context.toast(R.string.lyric_match_fetch_failed)
                                } else {
                                    context.startActivity(
                                        LyricTimingEditorLauncher.createMatchCandidateIntent(
                                            context = context,
                                            token = request.token
                                        )
                                    )
                                }
                            }
                            .padding(horizontal = if (isNarrow) 8.dp else 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = EllaIcons.Edit,
                            contentDescription = stringResource(R.string.lyric_match_open_editor),
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        if (!isNarrow) {
                            Text(
                                text = stringResource(R.string.lyric_match_open_editor),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                ReadableLyricsPreviewBox(
                    lines = previewLines,
                    emptyText = stringResource(R.string.lyric_match_fetch_failed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = minOf(120.dp, previewMaxHeight), max = previewMaxHeight)
                )
                Spacer(modifier = Modifier.height(10.dp))

                if (onApplyToTagEditor != null) {
                    Button(
                        onClick = {
                            val hit = session.selectedHit ?: return@Button
                            val candidate = selectedCandidate ?: return@Button
                            val rawTags = candidate.rawResult?.tags.orEmpty()
                            when (val outcome = PluginLyricsWriteGuard.prepareApplyForTagEditor(candidate, lyricsOptions)) {
                                is PluginTagApplyOutcome.NeedsEdit -> {
                                    showEditProblemToast(outcome.problem)
                                }
                                PluginTagApplyOutcome.EmptyOrConvertFailed -> {
                                    context.toast(R.string.lyric_sidecar_convert_failed)
                                }
                                is PluginTagApplyOutcome.Ready -> {
                                    onApplyToTagEditor(
                                        PluginLyricsTagEditorMatch(
                                            tags = hit.toAudioTagInfo(rawTags),
                                            lyrics = outcome.text,
                                            isTtml = outcome.isTtml
                                        )
                                    )
                                    sessionStore.clearSession()
                                    onDismiss()
                                }
                            }
                        },
                        enabled = selectedCandidate != null && session.selectedHit != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.lyric_match_apply_to_tag_editor))
                    }
                } else {
                    LyricsSaveDestinationControl(
                        selected = saveDestination,
                        onSelectedChange = { destination ->
                            pendingSaveDestination = destination
                            scope.launch { settingsManager.setLyricMatchSaveDestination(destination) }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (saveDestination == SettingsManager.LYRIC_MATCH_SAVE_SIDECAR_LRC ||
                        saveDestination == SettingsManager.LYRIC_MATCH_SAVE_SIDECAR_TTML
                    ) {
                        val sidecarFormat = if (saveDestination == SettingsManager.LYRIC_MATCH_SAVE_SIDECAR_TTML) {
                            LyricsSidecarFormat.TTML
                        } else {
                            LyricsSidecarFormat.LRC
                        }
                        Text(
                            text = stringResource(R.string.lyric_sidecar_destination_hint),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        val sidecarFileName = LyricsSidecarPaths.sidecarFileName(
                            boundSong.fileName.ifBlank { boundSong.path.substringAfterLast('/') },
                            sidecarFormat
                        ) ?: "lyrics.${sidecarFormat.extension}"
                        Button(
                            onClick = {
                                requestProtectedWrite(PluginWriteTarget.Sidecar(sidecarFormat, sidecarFileName))
                            },
                            enabled = selectedCandidate != null && !savingWrite,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(
                                    if (sidecarFormat == LyricsSidecarFormat.TTML) {
                                        R.string.lyric_sidecar_save_ttml
                                    } else {
                                        R.string.lyric_sidecar_save_lrc
                                    }
                                )
                            )
                        }
                    } else if (isTtmlPreview) {
                        Button(
                            onClick = { requestProtectedWrite(PluginWriteTarget.EmbeddedTtmlTag) },
                            enabled = selectedCandidate != null && !savingWrite,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(R.string.lyric_match_write_ttml_tag))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { requestProtectedWrite(PluginWriteTarget.EmbeddedLyricsTag) },
                            enabled = selectedCandidate != null && !savingWrite,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(R.string.lyric_match_write_lyrics_tag))
                        }
                    } else {
                        Button(
                            onClick = { requestProtectedWrite(PluginWriteTarget.EmbeddedLyricsTag) },
                            enabled = selectedCandidate != null && !savingWrite,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(R.string.lyric_match_write_embedded))
                        }
                    }
                }
            }
        }
    }

    session.pendingWritePlan?.let { plan ->
        val targetLabel = when (val target = plan.target) {
            PluginWriteTarget.EmbeddedTtmlTag -> stringResource(R.string.lyric_match_embedded_ttml_target)
            PluginWriteTarget.EmbeddedLyricsTag -> stringResource(R.string.lyric_match_embedded_lyrics_target)
            is PluginWriteTarget.Sidecar -> target.fileName
        }
        val summaryLines = remember(plan, targetLabel) {
            LyricExportLossFormatter.formatMatchWriteWarningLines(
                context = context,
                targetLabel = targetLabel,
                targetHasExistingContent = plan.targetHasExistingContent,
                targetMultiValueConflict = plan.targetMultiValueConflict,
                impact = plan.impactSummary
            )
        }
        var showTargetPreview by remember(plan) { mutableStateOf(false) }
        val convertedPreviewLines = remember(plan, showTargetPreview) {
            if (showTargetPreview) {
                plan.reparsedDocument?.let { projectDocumentToLines(it, PlaybackDisplayPreferences()) }.orEmpty()
            } else {
                emptyList()
            }
        }
        EllaMiuixDialog(
            show = true,
            title = stringResource(R.string.lyric_match_confirm_write_title),
            summary = summaryLines.joinToString("\n"),
            onDismissRequest = { sessionStore.setPendingWritePlan(null) }
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (plan.reparsedDocument != null && (plan.isCrossFormatPreview || !plan.impactSummary.isEmpty())) {
                    Text(
                        text = stringResource(
                            if (showTargetPreview) {
                                R.string.lyric_match_hide_target_preview
                            } else {
                                R.string.lyric_match_show_target_preview
                            }
                        ),
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clickable { showTargetPreview = !showTargetPreview }
                            .padding(vertical = 6.dp)
                    )
                    if (showTargetPreview) {
                        ReadableLyricsPreviewBox(
                            lines = convertedPreviewLines,
                            emptyText = stringResource(R.string.lyric_match_fetch_failed),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 80.dp, max = 180.dp)
                                .padding(bottom = 8.dp)
                        )
                    }
                }
                EllaMiuixDialogActions(
                    cancelText = stringResource(R.string.common_cancel),
                    confirmText = stringResource(R.string.lyric_match_confirm_write_action),
                    onCancel = { sessionStore.setPendingWritePlan(null) },
                    onConfirm = {
                        val confirmed = plan
                        sessionStore.setPendingWritePlan(null)
                        scope.launch {
                            if (savingWrite) return@launch
                            savingWrite = true
                            try {
                                commitVerifiedPlan(confirmed)
                            } finally {
                                savingWrite = false
                            }
                        }
                    },
                    confirmDangerous = plan.targetHasExistingContent || !plan.impactSummary.isEmpty()
                )
            }
        }
    }

    if (session.showDiscardConfirm) {
        EllaMiuixDialog(
            show = true,
            title = stringResource(R.string.lyric_match_discard_edits_title),
            summary = stringResource(R.string.lyric_match_discard_edits_summary),
            onDismissRequest = { sessionStore.cancelDiscardConfirm() }
        ) {
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = stringResource(R.string.lyric_match_discard_edits_confirm),
                onCancel = { sessionStore.cancelDiscardConfirm() },
                onConfirm = { sessionStore.confirmDiscardAndClose(onDismiss) },
                confirmDangerous = true
            )
        }
    }
}

@Composable
private fun ReadableLyricsPreviewBox(
    lines: List<LyricLine>,
    emptyText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (lines.isEmpty()) {
            Text(
                text = emptyText,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 13.sp
            )
        } else {
            lines.forEach { line ->
                ReadableLyricPreviewLineItem(line)
            }
        }
    }
}

@Composable
private fun ReadableLyricPreviewLineItem(line: LyricLine) {
    val mainDisplay = remember(line.text, line.hasExplicitRuby, line.rubySegments) {
        formatLineWithInlineRuby(line.text, line.hasExplicitRuby, line.rubySegments)
    }
    val bgText = remember(line.backgroundVocal, line.backgroundText) {
        val bg = line.backgroundVocal
        if (bg != null) {
            formatLineWithInlineRuby(bg.text, bg.hasExplicitRuby, bg.rubySegments)
        } else {
            line.backgroundText.orEmpty()
        }
    }
    val bgTranslation = line.backgroundVocal?.translation ?: line.backgroundTranslation
    val bgPronunciation = line.backgroundVocal?.pronunciation

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (mainDisplay.isNotBlank()) {
            Text(
                text = mainDisplay,
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium
            )
        }
        line.pronunciation?.takeIf { it.isNotBlank() }?.let { pron ->
            Text(
                text = pron,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        line.translation?.takeIf { it.isNotBlank() }?.let { tr ->
            Text(
                text = tr,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
        if (bgText.isNotBlank()) {
            Text(
                text = "($bgText)",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            bgPronunciation?.takeIf { it.isNotBlank() }?.let { pron ->
                Text(
                    text = pron,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
            bgTranslation?.takeIf { it.isNotBlank() }?.let { tr ->
                Text(
                    text = tr,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

internal fun formatLineWithInlineRuby(
    text: String,
    hasExplicitRuby: Boolean,
    rubySegments: List<LyricRubySegment>
): String {
    if (!hasExplicitRuby || rubySegments.isEmpty()) return text
    return buildString {
        rubySegments.forEach { seg ->
            append(seg.baseText)
            val ruby = seg.rubyText.trim()
            if (ruby.isNotEmpty()) {
                append('(')
                append(ruby)
                append(')')
            }
        }
    }.ifBlank { text }
}

@Composable
private fun LyricsSaveDestinationControl(
    selected: Int,
    onSelectedChange: (Int) -> Unit
) {
    val destinations = listOf(
        SettingsManager.LYRIC_MATCH_SAVE_EMBEDDED,
        SettingsManager.LYRIC_MATCH_SAVE_SIDECAR_LRC,
        SettingsManager.LYRIC_MATCH_SAVE_SIDECAR_TTML
    )
    val labels = listOf(
        stringResource(R.string.lyric_sidecar_destination_embedded),
        stringResource(R.string.lyric_sidecar_destination_lrc),
        stringResource(R.string.lyric_sidecar_destination_ttml)
    )
    val selectedIndex = destinations.indexOf(selected).takeIf { it >= 0 } ?: 0
    EllaSpinnerPreference(
        title = stringResource(R.string.lyric_sidecar_destination_title),
        summary = null,
        items = labels.map { DropdownItem(title = it) },
        selectedIndex = selectedIndex,
        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
        onSelectedIndexChange = { index ->
            destinations.getOrNull(index)?.let(onSelectedChange)
        }
    )
}

@Composable
private fun LyricsRenderControls(
    selectedFormat: PluginLyricsRenderFormat,
    onFormatChange: (PluginLyricsRenderFormat) -> Unit,
    includeTranslation: Boolean,
    onIncludeTranslationChange: (Boolean) -> Unit,
    includeRomanization: Boolean,
    onIncludeRomanizationChange: (Boolean) -> Unit
) {
    val formats = listOf(
        PluginLyricsRenderFormat.ENHANCED_LRC,
        PluginLyricsRenderFormat.WORD_LRC,
        PluginLyricsRenderFormat.PLAIN_LRC,
        PluginLyricsRenderFormat.TTML
    )
    val labels = listOf(
        stringResource(R.string.lyric_match_format_enhanced_lrc),
        stringResource(R.string.lyric_match_format_word_lrc),
        stringResource(R.string.lyric_match_format_plain_lrc),
        stringResource(R.string.lyric_match_format_ttml)
    )
    val selectedIndex = formats.indexOf(selectedFormat).takeIf { it >= 0 } ?: 0
    EllaSpinnerPreference(
        title = stringResource(R.string.lyric_match_render_format),
        summary = null,
        items = labels.map { DropdownItem(title = it) },
        selectedIndex = selectedIndex,
        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
        onSelectedIndexChange = { index ->
            formats.getOrNull(index)?.let(onFormatChange)
        }
    )
    Spacer(modifier = Modifier.height(4.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = Color.Transparent)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LyricsOptionCheckboxRow(
                title = stringResource(R.string.lyric_match_include_translation),
                checked = includeTranslation,
                onCheckedChange = onIncludeTranslationChange
            )
            LyricsOptionCheckboxRow(
                title = stringResource(R.string.lyric_match_include_romanization),
                checked = includeRomanization,
                onCheckedChange = onIncludeRomanizationChange
            )
        }
    }
}

@Composable
private fun LyricsOptionCheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Checkbox(
            state = ToggleableState(checked),
            onClick = { onCheckedChange(!checked) }
        )
    }
}

@Composable
private fun PluginSearchResultRow(
    hit: PluginSearchHit,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SafeCoverImage(
            model = hit.song.picUrl.takeIf { it.isNotBlank() },
            contentDescription = null,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = hit.song.title.ifBlank { hit.song.id },
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = listOf(hit.song.artist, hit.song.album, hit.sourceName)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
