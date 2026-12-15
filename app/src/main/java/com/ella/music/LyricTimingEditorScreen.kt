package com.ella.music

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.FieldEditability
import com.ella.music.data.lyrics.edit.LineEditability
import com.ella.music.data.lyrics.edit.LyricEditTokenizer
import com.ella.music.data.lyrics.edit.PrimaryTextEditability
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ImpactSummary
import com.ella.music.data.metadata.AudioTagRepository
import com.ella.music.data.model.Song
import com.ella.music.ui.components.ConfirmDangerDialog
import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.EllaMiuixAction
import com.ella.music.ui.components.EllaMiuixActionRow
import com.ella.music.ui.components.EllaMiuixChip
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.EllaMiuixDialogActions
import com.ella.music.ui.components.EllaSmallTopAppBar
import com.ella.music.ui.components.ExternalLyricsReadTarget
import com.ella.music.ui.components.GlassChevronBackwardIcon
import com.ella.music.ui.components.toast
import com.ella.music.viewmodel.EditorDeleteTarget
import com.ella.music.viewmodel.EditorDialogState
import com.ella.music.viewmodel.EditorUiEvent
import com.ella.music.viewmodel.LyricTimingEditorViewModel
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
internal fun LyricTimingEditorScreen(
    song: Song,
    resolveReadTarget: suspend () -> ExternalLyricsReadTarget,
    preferEmbeddedLyrics: Boolean = false,
    preferTtmlOverride: Boolean? = null,
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    editorViewModel: LyricTimingEditorViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()
    val currentSong by playerViewModel.currentSong.collectAsStateWithLifecycle()
    val currentPosition by playerViewModel.currentPosition.collectAsStateWithLifecycle()
    val isPlayerPlaying by playerViewModel.isPlaying.collectAsStateWithLifecycle()

    val isCurrentSong = currentSong?.let { it.id == song.id && it.path == song.path } == true
    val lyricListState = rememberLazyListState()
    var followPlayback by remember(song.path) { mutableStateOf(true) }
    var playbackSpeed by remember { mutableStateOf(1.0f) }

    val audioTagRepository = mainViewModel.repository.tagRepository

    // Initialize ViewModel session once per logical song/intent (survives rotation).
    LaunchedEffect(song.id, song.path, preferEmbeddedLyrics, preferTtmlOverride) {
        editorViewModel.initialize(
            song = song,
            resolveReadTarget = resolveReadTarget,
            preferEmbeddedLyrics = preferEmbeddedLyrics,
            preferTtml = preferTtmlOverride,
            musicRepository = mainViewModel.repository,
            audioTagRepository = audioTagRepository,
            writeSongTags = { s, tags -> mainViewModel.writeSongMetadata(s, tags).map { Unit } }
        )
    }

    // Ensure playback follows the edited song when opened.
    LaunchedEffect(song.id, song.path) {
        if (!isCurrentSong) playerViewModel.playSong(song)
    }

    DisposableEffect(Unit) {
        onDispose {
            playerViewModel.setPlaybackSpeed(1.0f)
        }
    }

    // Intercept system back button to guard unsaved edits.
    BackHandler {
        editorViewModel.requestBack()
    }

    var pendingCreateMime by remember { mutableStateOf("text/plain") }
    val exportDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        editorViewModel.onExportDocumentCreated(uri)
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            editorViewModel.onImportedDocumentPicked(uri)
        }
    }

    // Strictly verify Activity.RESULT_OK on write permission callback (fixes B4).
    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        editorViewModel.onWritePermissionResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(editorViewModel, isCurrentSong) {
        editorViewModel.events.collect { event ->
            when (event) {
                is EditorUiEvent.ToastText -> {
                    context.toast(
                        event.text,
                        if (event.longDuration) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                    )
                }
                is EditorUiEvent.LaunchWritePermission -> {
                    writePermissionLauncher.launch(
                        IntentSenderRequest.Builder(event.intentSender).build()
                    )
                }
                is EditorUiEvent.LaunchCreateDocument -> {
                    pendingCreateMime = event.mimeType
                    exportDocumentLauncher.launch(event.suggestedFileName)
                }
                EditorUiEvent.LaunchOpenDocument -> {
                    openDocumentLauncher.launch(arrayOf("*/*"))
                }
                EditorUiEvent.NotifyLyricsSaved -> {
                    if (isCurrentSong) {
                        playerViewModel.reloadCurrentLyrics()
                    }
                }
                EditorUiEvent.Finish -> onBack()
            }
        }
    }

    LaunchedEffect(editorViewModel) {
        editorViewModel.scrollEvents.collect { lineIndex ->
            followPlayback = false
            lyricListState.animateScrollToItem(lineIndex)
        }
    }

    val editState = uiState.editState
    val lines = editState.document.lines
    val selectedLine = editState.selectedLine
    val selectedLineIndex = selectedLine?.let { sel -> lines.indexOfFirst { it.id == sel.id } } ?: -1

    // File-timeline position for active-line highlight (audioPosition + fileOffsetMs).
    val filePositionMs = editorViewModel.audioPositionToFileTimeMs(currentPosition)
    val activeLineIndex = remember(lines, filePositionMs, isCurrentSong) {
        if (!isCurrentSong) return@remember null
        lines.indexOfLast { line ->
            val start = line.effectiveStartMs() ?: return@indexOfLast false
            val end = line.effectiveEndMs()
            start <= filePositionMs && (end == null || filePositionMs < end)
        }.takeIf { it >= 0 }
            ?: lines.indexOfLast { (it.effectiveStartMs() ?: Long.MAX_VALUE) <= filePositionMs }.takeIf { it >= 0 }
    }

    LaunchedEffect(activeLineIndex, followPlayback, isPlayerPlaying) {
        if (followPlayback && isPlayerPlaying && activeLineIndex != null) {
            lyricListState.animateScrollToItem(activeLineIndex)
        }
    }

    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val pageBackground = if (isDark) Color(0xFF101014) else Color(0xFFF4F4F7)
    val cardBackground = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = if (isDark) 0.72f else 0.92f)

    Column(
        Modifier
            .fillMaxSize()
            .background(pageBackground)
    ) {
        // Row 1: Top bar (Back | Title | Export Save As | Save)
        EllaSmallTopAppBar(
            title = stringResource(R.string.settings_lyric_timing_editor),
            color = pageBackground,
            titleEndPadding = 120.dp,
            navigationIcon = {
                IconButton(onClick = { editorViewModel.requestBack() }) {
                    Icon(
                        GlassChevronBackwardIcon,
                        stringResource(R.string.common_back),
                        tint = MiuixTheme.colorScheme.onSurface
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = { editorViewModel.openExportFormatPicker() },
                    enabled = !uiState.isSaving
                ) {
                    Icon(
                        imageVector = EllaIcons.Download,
                        contentDescription = stringResource(R.string.common_export),
                        tint = MiuixTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { editorViewModel.requestSaveOriginal() },
                    enabled = !uiState.isSaving
                ) {
                    Icon(
                        imageVector = EllaIcons.Ok,
                        contentDescription = stringResource(R.string.lyric_timing_editor_save_action),
                        tint = MiuixTheme.colorScheme.primary
                    )
                }
            }
        )

        // Row 2: Mode toggle (Line / Word) on the left + clickable Source Tag on the right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EllaMiuixChip(
                    selected = !editState.isWordMode,
                    onClick = { editorViewModel.setWordMode(false) }
                ) { color ->
                    Text(
                        stringResource(R.string.lyric_timing_editor_mode_line),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = color
                    )
                }
                EllaMiuixChip(
                    selected = editState.isWordMode,
                    onClick = { editorViewModel.setWordMode(true) }
                ) { color ->
                    Text(
                        stringResource(R.string.lyric_timing_editor_mode_word),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = color
                    )
                }
            }

            val sourceTagLabel = formatSourceTagLabel(
                source = editState.source,
                format = editState.document.sourceFormat,
                isCacheCopy = uiState.isCacheCopyReadOnly,
                isBlankDraft = editState.isBlankDraftMode
            )
            EllaMiuixChip(
                selected = true,
                onClick = { editorViewModel.openSourceMenu() }
            ) { color ->
                Text(
                    text = sourceTagLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!isCurrentSong) {
            Text(
                text = stringResource(R.string.lyric_timing_editor_song_mismatch_hint),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        // Main content area
        if (editState.isBlankDraftMode) {
            // Fixes B7: multi-line input remains stable until user taps Confirm.
            BlankDraftInputArea(
                rawText = editState.draftRawText,
                onRawTextChange = { editorViewModel.updateDraftRawText(it) },
                onConfirm = { editorViewModel.confirmBlankDraft() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        } else {
            LazyColumn(
                state = lyricListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(lines, key = { _, line -> line.id }) { index, line ->
                    val isSelected = line.id == editState.selectedLineId
                    val isActive = index == activeLineIndex
                    val editability = remember(line, editState.isWordMode) {
                        editorViewModel.lineEditability(line.id)
                    }
                    DocumentLineCard(
                        line = line,
                        index = index,
                        isSelected = isSelected,
                        isActive = isActive,
                        isWordMode = editState.isWordMode,
                        selectedWordIndex = if (isSelected) editState.selectedWordIndex else -1,
                        editability = editability,
                        cardBackground = cardBackground,
                        onSelect = {
                            followPlayback = false
                            editorViewModel.selectLine(line.id)
                        },
                        onLongClickDelete = {
                            editorViewModel.requestDeleteLine(line.id)
                        },
                        onSelectWord = { wordIdx ->
                            followPlayback = false
                            editorViewModel.selectWord(line.id, wordIdx)
                        },
                        onLongClickWordDelete = { wordIdx ->
                            editorViewModel.requestDeleteWord(line.id, wordIdx)
                        },
                        onUpdatePrimaryText = { text -> editorViewModel.updatePrimaryLineText(line.id, text) },
                        onUpdateWordText = { wordIdx, text -> editorViewModel.updateWordText(line.id, wordIdx, text) },
                        onRequestRetokenize = { editorViewModel.openRetokenizeDialog(line.id) },
                        onUpdateTranslation = { text -> editorViewModel.updateTranslation(line.id, text) },
                        onUpdateTransliteration = { text -> editorViewModel.updateTransliteration(line.id, text) },
                        onUpdateBackground = { text -> editorViewModel.updateSimpleBackground(line.id, text) },
                        onUpdateAgent = { agent -> editorViewModel.updateAgent(line.id, agent) }
                    )
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }

        // Bottom transport & timing control panel
        EditorBottomControlPanel(
            songDurationMs = song.duration.coerceAtLeast(1L),
            currentPositionMs = if (isCurrentSong) currentPosition else 0L,
            isPlaying = isCurrentSong && isPlayerPlaying,
            canStamp = isCurrentSong && !editState.isBlankDraftMode && selectedLine != null,
            canUndo = editState.canUndo,
            canRedo = editState.canRedo,
            isContinuous = false,
            showSameStartToggle = editorViewModel.hasSameStartPeers(editState.selectedLineId),
            syncSameStart = editState.syncSameStartLines,
            selectedIndex = selectedLineIndex,
            totalLines = lines.size,
            playbackSpeed = playbackSpeed,
            cardBackground = cardBackground,
            onTogglePlay = {
                if (!isCurrentSong) {
                    playerViewModel.playSong(song)
                } else {
                    playerViewModel.togglePlayPause()
                }
            },
            onSeek = { pos ->
                if (isCurrentSong) playerViewModel.seekTo(pos)
            },
            onToggleSpeed = {
                val next = when {
                    playbackSpeed < 0.7f -> 0.75f
                    playbackSpeed < 0.9f -> 1.0f
                    playbackSpeed < 1.15f -> 1.25f
                    else -> 0.5f
                }
                playbackSpeed = next
                playerViewModel.setPlaybackSpeed(next)
            },
            onStampStart = {
                followPlayback = false
                editorViewModel.stampStartAt(currentPosition)
            },
            onToggleContinuous = {
                followPlayback = false
                editorViewModel.stampNextAt(currentPosition)
            },
            onStampEnd = {
                followPlayback = false
                editorViewModel.stampEndAt(currentPosition)
            },
            onShiftDelta = { delta ->
                followPlayback = false
                editorViewModel.shiftSelected(delta)
            },
            onUndo = { editorViewModel.undo() },
            onRedo = { editorViewModel.redo() },
            onAddLine = { editorViewModel.insertLineAfterSelected() },
            onDeleteSelectedLine = {
                selectedLine?.let { editorViewModel.requestDeleteLine(it.id) }
            },
            onToggleSyncSameStart = {
                editorViewModel.setSyncSameStartLines(!editState.syncSameStartLines)
            }
        )
    }

    // Dialogs (all rendered inside Miuix Scaffold's overlay host, fixing B6)
    EditorDialogsHost(
        dialog = uiState.dialog,
        availableSources = uiState.availableSources,
        onDismiss = { editorViewModel.dismissDialog() },
        onSwitchSource = { editorViewModel.requestSwitchToSource(it) },
        onImportFile = { editorViewModel.requestImportLocalFile() },
        onCreateBlank = { editorViewModel.requestCreateBlank() },
        onExportFormat = { editorViewModel.requestExportFormat(it) },
        onSaveAsCopy = { editorViewModel.startExportWithPreparedOutput(it) },
        onConfirmForceOverwrite = { editorViewModel.confirmForceOverwrite(it) },
        onReloadFromDisk = { editorViewModel.reloadFromDisk(mainViewModel.repository) },
        onWriteAudioTag = { editorViewModel.writeToNewAudioTagFromReadOnly() },
        onDiscardUnsaved = { editorViewModel.discardUnsavedAndProceed(it) },
        onSaveUnsaved = { editorViewModel.saveAndProceed(it) },
        onConfirmDelete = { editorViewModel.confirmDelete(it) },
        onConfirmRetokenize = { id, text -> editorViewModel.confirmRetokenize(id, text) }
    )
}

@Composable
private fun BlankDraftInputArea(
    rawText: String,
    onRawTextChange: (String) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.lyric_timing_editor_blank_draft_hint),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        TextField(
            value = rawText,
            onValueChange = onRawTextChange,
            label = stringResource(R.string.lyric_timing_editor_text),
            singleLine = false,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
        EllaMiuixActionRow(
            actions = listOf(
                EllaMiuixAction(
                    text = stringResource(R.string.lyric_timing_editor_blank_draft_confirm),
                    onClick = onConfirm,
                    primary = true,
                    enabled = rawText.isNotBlank()
                )
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun DocumentLineCard(
    line: DocumentLine,
    index: Int,
    isSelected: Boolean,
    isActive: Boolean,
    isWordMode: Boolean,
    selectedWordIndex: Int,
    editability: LineEditability?,
    cardBackground: Color,
    onSelect: () -> Unit,
    onLongClickDelete: () -> Unit,
    onSelectWord: (Int) -> Unit,
    onLongClickWordDelete: (Int) -> Unit,
    onUpdatePrimaryText: (String) -> Unit,
    onUpdateWordText: (Int, String) -> Unit,
    onRequestRetokenize: () -> Unit,
    onUpdateTranslation: (String) -> Unit,
    onUpdateTransliteration: (String) -> Unit,
    onUpdateBackground: (String) -> Unit,
    onUpdateAgent: (String?) -> Unit
) {
    val startMs = line.effectiveStartMs()
    val endMs = line.effectiveEndMs()
    val containerColor = when {
        isSelected -> MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
        isActive -> MiuixTheme.colorScheme.primary.copy(alpha = 0.07f)
        else -> cardBackground
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .combinedClickable(
                onClick = onSelect,
                onLongClick = onLongClickDelete
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header row: line number + timestamp or "缺时间" badge + agent tag
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#${index + 1}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                if (startMs == null) {
                    Text(
                        text = stringResource(R.string.lyric_timing_editor_missing_time),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MiuixTheme.colorScheme.error.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                } else {
                    val timeLabel = if (endMs != null) {
                        "${LyricEditTokenizer.formatTimingDisplay(startMs)} - ${LyricEditTokenizer.formatTimingDisplay(endMs)}"
                    } else {
                        LyricEditTokenizer.formatTimingDisplay(startMs)
                    }
                    Text(
                        text = timeLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.primary
                    )
                }
                if (line.primary == null && line.backgrounds.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.lyric_timing_editor_independent_bg_label),
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            val agentLabel = (line.primary?.agentIds ?: line.backgrounds.firstOrNull()?.agentIds.orEmpty())
                .joinToString(", ")
            if (agentLabel.isNotBlank()) {
                Text(
                    text = agentLabel,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }

        // Primary text preview (with explicit Ruby shown read-only; never guessed from pronunciationWords)
        val primary = line.primary
        if (primary != null) {
            Text(
                text = primary.fullText().ifBlank { "—" },
                fontSize = 15.sp,
                fontWeight = if (isSelected || isActive) FontWeight.SemiBold else FontWeight.Normal,
                color = MiuixTheme.colorScheme.onSurface
            )
            if (primary.hasRuby()) {
                val rubySummary = primary.units
                    .filter { it.rubies.isNotEmpty() }
                    .joinToString("  ") { u ->
                        "${u.text}(${u.rubies.joinToString("") { it.text }})"
                    }
                if (rubySummary.isNotBlank()) {
                    Text(
                        text = rubySummary,
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.primary.copy(alpha = 0.85f)
                    )
                }
            }
        }

        // Background preview (independent or attached)
        line.backgrounds.forEach { bg ->
            Text(
                text = "(${bg.fullText()})",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }

        // Translation / Transliteration preview
        primary?.translations?.forEach { tr ->
            val t = tr.fullText()
            if (t.isNotBlank()) {
                Text(
                    text = t,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        primary?.transliterations?.forEach { tl ->
            val t = tl.fullText()
            if (t.isNotBlank()) {
                Text(
                    text = t,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.8f)
                )
            }
        }

        // Expanded editing controls when this line is selected
        if (isSelected && editability != null) {
            Spacer(Modifier.height(4.dp))
            if (editability.hasAnyComplexField) {
                Text(
                    text = stringResource(R.string.lyric_timing_editor_complex_hint),
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.primary
                )
            }

            when (editability.primaryText) {
                PrimaryTextEditability.SIMPLE_LINE -> {
                    TextField(
                        value = primary?.fullText().orEmpty(),
                        onValueChange = onUpdatePrimaryText,
                        label = stringResource(R.string.lyric_timing_editor_line_text),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                PrimaryTextEditability.SIMPLE_WORD -> {
                    val units = primary?.units.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.lyric_timing_editor_word_mode_hint),
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        EllaMiuixChip(
                            selected = false,
                            onClick = onRequestRetokenize,
                            horizontalPadding = 10.dp,
                            verticalPadding = 4.dp
                        ) { color ->
                            Text(
                                stringResource(R.string.lyric_timing_editor_retokenize),
                                fontSize = 11.sp,
                                color = color
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        units.forEachIndexed { wIdx, unit ->
                            val wordSelected = wIdx == selectedWordIndex
                            EllaMiuixChip(
                                selected = wordSelected,
                                onClick = { onSelectWord(wIdx) },
                                onLongClick = { onLongClickWordDelete(wIdx) },
                                horizontalPadding = 10.dp,
                                verticalPadding = 6.dp
                            ) { color ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = unit.text.ifEmpty { "␣" },
                                        fontSize = 13.sp,
                                        fontWeight = if (wordSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = color
                                    )
                                    Text(
                                        text = unit.startMs?.let { LyricEditTokenizer.formatTimingDisplay(it) } ?: "--:--",
                                        fontSize = 9.sp,
                                        color = color.copy(alpha = 0.75f)
                                    )
                                }
                            }
                        }
                    }
                    units.getOrNull(selectedWordIndex)?.let { activeUnit ->
                        TextField(
                            value = activeUnit.text,
                            onValueChange = { onUpdateWordText(selectedWordIndex, it) },
                            label = stringResource(R.string.lyric_timing_editor_selected_word),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY -> {
                    if (isWordMode && primary != null && primary.units.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            primary.units.forEachIndexed { wIdx, unit ->
                                val wordSelected = wIdx == selectedWordIndex
                                EllaMiuixChip(
                                    selected = wordSelected,
                                    onClick = { onSelectWord(wIdx) },
                                    horizontalPadding = 10.dp,
                                    verticalPadding = 6.dp
                                ) { color ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(text = unit.text, fontSize = 13.sp, color = color)
                                        Text(
                                            text = unit.startMs?.let { LyricEditTokenizer.formatTimingDisplay(it) } ?: "--:--",
                                            fontSize = 9.sp,
                                            color = color.copy(alpha = 0.75f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                PrimaryTextEditability.NO_PRIMARY -> Unit
            }

            // Simple companion fields (only editable when FieldEditability.SIMPLE)
            if (primary != null && editability.translation == FieldEditability.SIMPLE) {
                TextField(
                    value = primary.translations.firstOrNull()?.fullText().orEmpty(),
                    onValueChange = onUpdateTranslation,
                    label = stringResource(R.string.lyric_timing_editor_translation),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (primary != null && editability.transliteration == FieldEditability.SIMPLE) {
                TextField(
                    value = primary.transliterations.firstOrNull()?.fullText().orEmpty(),
                    onValueChange = onUpdateTransliteration,
                    label = stringResource(R.string.lyric_timing_editor_pronunciation),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (editability.background == FieldEditability.SIMPLE) {
                TextField(
                    value = line.backgrounds.firstOrNull()?.fullText().orEmpty(),
                    onValueChange = onUpdateBackground,
                    label = stringResource(R.string.lyric_timing_editor_background_text),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (editability.agent == FieldEditability.SIMPLE) {
                val currentAgent = (primary?.agentIds ?: line.backgrounds.firstOrNull()?.agentIds.orEmpty())
                    .firstOrNull().orEmpty()
                TextField(
                    value = currentAgent,
                    onValueChange = { onUpdateAgent(it) },
                    label = stringResource(R.string.lyric_timing_editor_agent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun EditorBottomControlPanel(
    songDurationMs: Long,
    currentPositionMs: Long,
    isPlaying: Boolean,
    canStamp: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    isContinuous: Boolean,
    showSameStartToggle: Boolean,
    syncSameStart: Boolean,
    selectedIndex: Int,
    totalLines: Int,
    playbackSpeed: Float,
    cardBackground: Color,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleSpeed: () -> Unit,
    onStampStart: () -> Unit,
    onToggleContinuous: () -> Unit,
    onStampEnd: () -> Unit,
    onShiftDelta: (Long) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onAddLine: () -> Unit,
    onDeleteSelectedLine: () -> Unit,
    onToggleSyncSameStart: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBackground)
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Seek row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (isPlaying) EllaIcons.Pause else EllaIcons.Play,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary
                )
            }
            Text(
                text = LyricEditTokenizer.formatTimingDisplay(currentPositionMs),
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Slider(
                value = (currentPositionMs.toFloat() / songDurationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { fraction -> onSeek((fraction * songDurationMs).toLong()) },
                modifier = Modifier.weight(1f)
            )
            EllaMiuixChip(
                selected = playbackSpeed != 1.0f,
                onClick = onToggleSpeed,
                horizontalPadding = 8.dp,
                verticalPadding = 4.dp
            ) { color ->
                Text("${playbackSpeed}x", fontSize = 11.sp, color = color)
            }
        }

        // Same-start LRC/ELRC group sync toggle (shown only when current line has same-start peers)
        if (showSameStartToggle) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                EllaMiuixChip(
                    selected = syncSameStart,
                    onClick = onToggleSyncSameStart,
                    horizontalPadding = 10.dp,
                    verticalPadding = 4.dp
                ) { color ->
                    Text(
                        text = stringResource(R.string.lyric_timing_editor_sync_same_start),
                        fontSize = 11.sp,
                        color = color
                    )
                }
            }
        }

        // Primary timing action row: Start | Continuous | End | -100ms | +100ms
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EllaMiuixChip(
                selected = canStamp,
                onClick = { if (canStamp) onStampStart() }
            ) { color ->
                Text(
                    stringResource(R.string.lyric_timing_editor_start),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (canStamp) color else color.copy(alpha = 0.4f)
                )
            }
            EllaMiuixChip(
                selected = isContinuous,
                onClick = onToggleContinuous
            ) { color ->
                Text(stringResource(R.string.lyric_timing_editor_continuous), fontSize = 13.sp, color = color)
            }
            EllaMiuixChip(
                selected = false,
                onClick = { if (canStamp) onStampEnd() }
            ) { color ->
                Text(
                    stringResource(R.string.lyric_timing_editor_end),
                    fontSize = 13.sp,
                    color = if (canStamp) color else color.copy(alpha = 0.4f)
                )
            }
            EllaMiuixChip(selected = false, onClick = { onShiftDelta(-100L) }) { color ->
                Text("-100ms", fontSize = 12.sp, color = color)
            }
            EllaMiuixChip(selected = false, onClick = { onShiftDelta(100L) }) { color ->
                Text("+100ms", fontSize = 12.sp, color = color)
            }
        }

        // Utility row: Undo | Redo | Add line | Delete | Line counter
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EllaMiuixChip(
                    selected = false,
                    onClick = { if (canUndo) onUndo() },
                    horizontalPadding = 10.dp,
                    verticalPadding = 5.dp
                ) { color ->
                    Text(
                        stringResource(R.string.lyric_timing_editor_undo),
                        fontSize = 12.sp,
                        color = if (canUndo) color else color.copy(alpha = 0.35f)
                    )
                }
                EllaMiuixChip(
                    selected = false,
                    onClick = { if (canRedo) onRedo() },
                    horizontalPadding = 10.dp,
                    verticalPadding = 5.dp
                ) { color ->
                    Text(
                        stringResource(R.string.lyric_timing_editor_redo),
                        fontSize = 12.sp,
                        color = if (canRedo) color else color.copy(alpha = 0.35f)
                    )
                }
                EllaMiuixChip(
                    selected = false,
                    onClick = onAddLine,
                    horizontalPadding = 10.dp,
                    verticalPadding = 5.dp
                ) { color ->
                    Text(stringResource(R.string.lyric_timing_editor_add_line), fontSize = 12.sp, color = color)
                }
                if (selectedIndex >= 0) {
                    EllaMiuixChip(
                        selected = false,
                        onClick = onDeleteSelectedLine,
                        horizontalPadding = 10.dp,
                        verticalPadding = 5.dp
                    ) { color ->
                        Text(stringResource(R.string.common_delete), fontSize = 12.sp, color = MiuixTheme.colorScheme.error)
                    }
                }
            }
            if (totalLines > 0 && selectedIndex >= 0) {
                Text(
                    text = stringResource(R.string.lyric_timing_editor_selected_line, selectedIndex + 1, totalLines),
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun EditorDialogsHost(
    dialog: EditorDialogState,
    availableSources: List<LoadedLyrics>,
    onDismiss: () -> Unit,
    onSwitchSource: (LoadedLyrics) -> Unit,
    onImportFile: () -> Unit,
    onCreateBlank: () -> Unit,
    onExportFormat: (ExportFormat) -> Unit,
    onSaveAsCopy: (com.ella.music.data.lyrics.export.PreparedOutput) -> Unit,
    onConfirmForceOverwrite: (com.ella.music.data.lyrics.edit.SaveDecision.ConfirmLossyOverwrite) -> Unit,
    onReloadFromDisk: () -> Unit,
    onWriteAudioTag: () -> Unit,
    onDiscardUnsaved: (com.ella.music.viewmodel.UnsavedPendingAction) -> Unit,
    onSaveUnsaved: (com.ella.music.viewmodel.UnsavedPendingAction) -> Unit,
    onConfirmDelete: (EditorDeleteTarget) -> Unit,
    onConfirmRetokenize: (String, String) -> Unit
) {
    when (dialog) {
        EditorDialogState.None -> Unit

        EditorDialogState.SourceMenu -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_source_menu_title),
                onDismissRequest = onDismiss
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableSources.forEach { loaded ->
                        val label = formatSourceTagLabel(
                            source = loaded.source,
                            format = loaded.document.sourceFormat,
                            isCacheCopy = false,
                            isBlankDraft = false
                        )
                        DialogOptionRow(
                            text = label,
                            onClick = { onSwitchSource(loaded) }
                        )
                    }
                    DialogOptionRow(
                        text = stringResource(R.string.lyric_timing_editor_source_import_file),
                        onClick = onImportFile
                    )
                    DialogOptionRow(
                        text = stringResource(R.string.lyric_timing_editor_source_create_blank),
                        onClick = onCreateBlank
                    )
                }
            }
        }

        EditorDialogState.ExportFormatPicker -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_export),
                onDismissRequest = onDismiss
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ExportFormat.TTML to "TTML (.ttml)",
                        ExportFormat.ELRC to "ELRC (.lrc)",
                        ExportFormat.LRC to "LRC (.lrc)"
                    ).forEach { (fmt, label) ->
                        DialogOptionRow(text = label, onClick = { onExportFormat(fmt) })
                    }
                }
            }
        }

        is EditorDialogState.LossyOverwriteConfirm -> {
            var countdown by remember(dialog) { mutableIntStateOf(3) }
            LaunchedEffect(dialog) {
                while (countdown > 0) {
                    delay(1_000L)
                    countdown--
                }
            }
            val lossLines = formatLossSummaryLines(
                impact = dialog.decision.lossImpact,
                overwriteRisks = dialog.decision.overwriteRisks
            )
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_lossy_title),
                summary = stringResource(R.string.lyric_timing_editor_lossy_summary),
                onDismissRequest = onDismiss
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    lossLines.forEach { line ->
                        Text(
                            text = "• $line",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val overwriteLabel = if (countdown > 0) {
                        stringResource(R.string.lyric_timing_editor_force_overwrite_countdown, countdown)
                    } else {
                        stringResource(R.string.lyric_timing_editor_force_overwrite)
                    }
                    EllaMiuixActionRow(
                        actions = listOf(
                            EllaMiuixAction(
                                text = overwriteLabel,
                                onClick = { onConfirmForceOverwrite(dialog.decision) },
                                dangerous = true,
                                enabled = countdown == 0
                            ),
                            EllaMiuixAction(
                                text = stringResource(R.string.lyric_timing_editor_save_as_copy),
                                onClick = { onSaveAsCopy(dialog.decision.recommendedCopy) },
                                primary = true
                            )
                        )
                    )
                }
            }
        }

        is EditorDialogState.ExternalConflict -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_conflict_title),
                summary = stringResource(R.string.lyric_timing_editor_conflict_message),
                onDismissRequest = onDismiss
            ) {
                EllaMiuixActionRow(
                    actions = listOf(
                        EllaMiuixAction(
                            text = stringResource(R.string.lyric_timing_editor_reload),
                            onClick = onReloadFromDisk,
                            dangerous = true
                        ),
                        EllaMiuixAction(
                            text = stringResource(R.string.lyric_timing_editor_save_as_copy),
                            onClick = { onSaveAsCopy(dialog.decision.recommendedCopy) },
                            primary = true
                        )
                    )
                )
            }
        }

        is EditorDialogState.ReadOnlyTargetChoice -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_readonly_title),
                summary = stringResource(R.string.lyric_timing_editor_readonly_message),
                onDismissRequest = onDismiss
            ) {
                val actions = buildList {
                    if (dialog.decision.canWriteAudioTag) {
                        add(
                            EllaMiuixAction(
                                text = stringResource(R.string.lyric_timing_editor_write_audio_tag),
                                onClick = onWriteAudioTag
                            )
                        )
                    }
                    add(
                        EllaMiuixAction(
                            text = stringResource(R.string.lyric_timing_editor_export_as_file),
                            onClick = { onSaveAsCopy(dialog.decision.recommendedCopy) },
                            primary = true
                        )
                    )
                }
                EllaMiuixActionRow(actions = actions)
            }
        }

        is EditorDialogState.UnsavedChanges -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_unsaved_title),
                summary = stringResource(R.string.lyric_timing_editor_unsaved_message),
                onDismissRequest = onDismiss
            ) {
                EllaMiuixActionRow(
                    actions = listOf(
                        EllaMiuixAction(
                            text = stringResource(R.string.common_cancel),
                            onClick = onDismiss
                        ),
                        EllaMiuixAction(
                            text = stringResource(R.string.lyric_timing_editor_discard),
                            onClick = { onDiscardUnsaved(dialog.pendingAction) },
                            dangerous = true
                        ),
                        EllaMiuixAction(
                            text = stringResource(R.string.lyric_timing_editor_save_action),
                            onClick = { onSaveUnsaved(dialog.pendingAction) },
                            primary = true
                        )
                    )
                )
            }
        }

        is EditorDialogState.DeleteConfirm -> {
            val isWord = dialog.target is EditorDeleteTarget.Word
            ConfirmDangerDialog(
                show = true,
                title = stringResource(
                    if (isWord) R.string.lyric_timing_editor_delete_word_title
                    else R.string.lyric_timing_editor_delete_line_title
                ),
                message = stringResource(
                    if (isWord) R.string.lyric_timing_editor_delete_word_message
                    else R.string.lyric_timing_editor_delete_line_message
                ),
                onDismiss = onDismiss,
                onConfirm = { onConfirmDelete(dialog.target) }
            )
        }

        is EditorDialogState.Retokenize -> {
            var draft by remember(dialog) { mutableStateOf(dialog.initialText) }
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_retokenize_title),
                summary = stringResource(R.string.lyric_timing_editor_retokenize_hint),
                onDismissRequest = onDismiss
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = stringResource(R.string.lyric_timing_editor_line_text),
                        modifier = Modifier.fillMaxWidth()
                    )
                    EllaMiuixDialogActions(
                        cancelText = stringResource(R.string.common_cancel),
                        confirmText = stringResource(R.string.lyric_timing_editor_retokenize),
                        onCancel = onDismiss,
                        onConfirm = { onConfirmRetokenize(dialog.lineId, draft) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogOptionRow(
    text: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun formatSourceTagLabel(
    source: LyricSource,
    format: LyricFormat,
    isCacheCopy: Boolean,
    isBlankDraft: Boolean
): String {
    if (isCacheCopy) return stringResource(R.string.lyric_timing_editor_source_cache_readonly)
    if (isBlankDraft) return stringResource(R.string.lyric_timing_editor_source_new)
    val fmtName = when (format) {
        LyricFormat.TTML -> "TTML"
        LyricFormat.ELRC -> "ELRC"
        LyricFormat.LRC -> "LRC"
        LyricFormat.PLAIN_TEXT -> "TXT"
        else -> format.name
    }
    return when (source) {
        is LyricSource.ExternalFile, is LyricSource.ExternalDocumentUri ->
            stringResource(R.string.lyric_timing_editor_source_external, fmtName)
        is LyricSource.EmbeddedTag ->
            stringResource(R.string.lyric_timing_editor_source_embedded, fmtName)
        is LyricSource.EmbeddedStpp ->
            stringResource(R.string.lyric_timing_editor_source_stpp)
        is LyricSource.Online, is LyricSource.RemoteSidecarCache ->
            stringResource(R.string.lyric_timing_editor_source_online)
        LyricSource.InMemory ->
            stringResource(R.string.lyric_timing_editor_source_new)
    }
}

@Composable
private fun formatLossSummaryLines(
    impact: ImpactSummary?,
    overwriteRisks: Set<com.ella.music.data.lyrics.edit.OverwriteRisk> = emptySet()
): List<String> {
    val lines = mutableListOf<String>()
    if (com.ella.music.data.lyrics.edit.OverwriteRisk.MULTI_VALUE_SAME_KEY in overwriteRisks) {
        lines += stringResource(R.string.lyric_timing_editor_loss_multi_value_tag)
    }
    if (com.ella.music.data.lyrics.edit.OverwriteRisk.TARGET_TAG_OCCUPIED in overwriteRisks) {
        lines += stringResource(R.string.lyric_timing_editor_loss_target_tag_occupied)
    }
    if (impact != null) {
        val categories = impact.items.map { it.category }.distinct()
        categories.forEach { cat ->
            val label = when (cat) {
                ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED -> stringResource(R.string.lyric_timing_editor_loss_background)
                ExportLossCategory.TIMING_STRUCTURE_CHANGED -> stringResource(R.string.lyric_timing_editor_loss_word_timing)
                ExportLossCategory.TRANSLATION_OR_READING_OMITTED -> stringResource(R.string.lyric_timing_editor_loss_companion)
                ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED -> stringResource(R.string.lyric_timing_editor_loss_agent)
                ExportLossCategory.TIMING_PRECISION_ROUNDED -> stringResource(R.string.lyric_timing_editor_loss_precision)
            }
            lines += label
        }
        if (impact.hasSourceRisk || (lines.isEmpty() && overwriteRisks.isEmpty())) {
            lines += stringResource(R.string.lyric_timing_editor_loss_structure)
        }
    } else if (lines.isEmpty()) {
        lines += stringResource(R.string.lyric_timing_editor_loss_structure)
    }
    return lines.distinct()
}
