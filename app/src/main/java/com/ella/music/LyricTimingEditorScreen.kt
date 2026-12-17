package com.ella.music

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit as ComposeTextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.edit.FieldEditability
import com.ella.music.data.lyrics.edit.LineEditability
import com.ella.music.data.lyrics.edit.LyricEditTokenizer
import com.ella.music.data.lyrics.edit.OverwriteRisk
import com.ella.music.data.lyrics.edit.PrimaryTextEditability
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ImpactSummary
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.model.Song
import com.ella.music.ui.components.ConfirmDangerDialog
import com.ella.music.ui.components.EllaCenteredLoadingIndicator
import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.EllaMiuixAction
import com.ella.music.ui.components.EllaMiuixActionRow
import com.ella.music.ui.components.EllaMiuixChip
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.EllaSmallTopAppBar
import com.ella.music.ui.components.ExternalLyricsReadTarget
import com.ella.music.ui.components.GlassChevronBackwardIcon
import com.ella.music.ui.components.SelectionCheck
import com.ella.music.ui.components.toast
import com.ella.music.viewmodel.EditorDeleteTarget
import com.ella.music.viewmodel.EditorDialogState
import com.ella.music.viewmodel.EditorUiEvent
import com.ella.music.viewmodel.LyricTimingEditorViewModel
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import com.ella.music.viewmodel.UnsavedPendingAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private const val COACH_MARK_PREFS = "lyric_timing_editor_prefs"
private const val KEY_COACH_MARK_SEEN = "coach_mark_v1_seen"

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
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()
    val currentSong by playerViewModel.currentSong.collectAsStateWithLifecycle()
    val currentPosition by playerViewModel.currentPosition.collectAsStateWithLifecycle()
    val isPlayerPlaying by playerViewModel.isPlaying.collectAsStateWithLifecycle()

    val isCurrentSong = currentSong?.let { it.id == song.id && it.path == song.path } == true
    val lyricListState = rememberLazyListState()
    var followPlayback by remember(song.path) { mutableStateOf(true) }
    var playbackSpeed by remember { mutableStateOf(1.0f) }
    var pendingAutoFocusLineId by remember { mutableStateOf<String?>(null) }

    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val audioTagRepository = mainViewModel.repository.tagRepository

    val coachPrefs = remember(context) {
        context.getSharedPreferences(COACH_MARK_PREFS, Context.MODE_PRIVATE)
    }
    var showCoachMark by remember { mutableStateOf(false) }
    var coachMarkStep by remember { mutableIntStateOf(0) }
    var sourceTagBounds by remember { mutableStateOf<Rect?>(null) }
    var lineCardBounds by remember { mutableStateOf<Rect?>(null) }
    var timingActionsBounds by remember { mutableStateOf<Rect?>(null) }
    var locateButtonBounds by remember { mutableStateOf<Rect?>(null) }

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

    // Intercept system back button to dismiss coach-mark or guard unsaved edits.
    BackHandler {
        if (showCoachMark) {
            coachPrefs.edit().putBoolean(KEY_COACH_MARK_SEEN, true).apply()
            showCoachMark = false
        } else {
            editorViewModel.requestBack()
        }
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

    // Auto-trigger first-time coach-mark once when lyric lines exist.
    LaunchedEffect(uiState.isLoading, editState.isBlankDraftMode, lines.isNotEmpty()) {
        if (!uiState.isLoading && !editState.isBlankDraftMode && lines.isNotEmpty()) {
            if (!coachPrefs.getBoolean(KEY_COACH_MARK_SEEN, false)) {
                delay(250L)
                coachMarkStep = 0
                showCoachMark = true
            }
        }
    }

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
    val hasEditableLines = !uiState.isLoading && !editState.isBlankDraftMode && lines.isNotEmpty()
    val isInteractive = !uiState.isSaving && !uiState.isLoading

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(pageBackground)
        ) {
            // Row 1: Top bar (Back | Title | Guide ? | Export Save As | Save)
            EllaSmallTopAppBar(
                title = stringResource(R.string.lyric_timing_editor_title),
                color = pageBackground,
                titleEndPadding = 148.dp,
                navigationIcon = {
                    IconButton(onClick = { editorViewModel.requestBack() }, enabled = !uiState.isSaving) {
                        Icon(
                            GlassChevronBackwardIcon,
                            stringResource(R.string.common_back),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (hasEditableLines) {
                                coachMarkStep = 0
                                showCoachMark = true
                            }
                        },
                        enabled = isInteractive && hasEditableLines
                    ) {
                        Icon(
                            imageVector = EllaIcons.Help,
                            contentDescription = stringResource(R.string.lyric_timing_editor_help),
                            tint = if (isInteractive && hasEditableLines) {
                                MiuixTheme.colorScheme.onSurface
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)
                            }
                        )
                    }
                    IconButton(
                        onClick = { editorViewModel.openExportFormatPicker() },
                        enabled = isInteractive
                    ) {
                        Icon(
                            imageVector = EllaIcons.Download,
                            contentDescription = stringResource(R.string.common_export),
                            tint = if (isInteractive) {
                                MiuixTheme.colorScheme.onSurface
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)
                            }
                        )
                    }
                    IconButton(
                        onClick = { editorViewModel.requestSaveOriginal() },
                        enabled = isInteractive
                    ) {
                        Icon(
                            imageVector = EllaIcons.Save,
                            contentDescription = stringResource(R.string.lyric_timing_editor_save_action),
                            tint = if (isInteractive) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)
                            }
                        )
                    }
                }
            )

            // Row 2: Mode toggle (Line / Word) on the left + clickable Source Tag on the right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EllaMiuixChip(
                        selected = !editState.isWordMode,
                        onClick = { if (isInteractive) editorViewModel.setWordMode(false) },
                        horizontalPadding = 12.dp,
                        verticalPadding = 6.dp
                    ) { color ->
                        Text(
                            stringResource(R.string.lyric_timing_editor_mode_line),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            color = color
                        )
                    }
                    EllaMiuixChip(
                        selected = editState.isWordMode,
                        onClick = { if (isInteractive) editorViewModel.setWordMode(true) },
                        horizontalPadding = 12.dp,
                        verticalPadding = 6.dp
                    ) { color ->
                        Text(
                            stringResource(R.string.lyric_timing_editor_mode_word),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            color = color
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (!uiState.isLoading) {
                    SourceTagBadge(
                        source = editState.source,
                        format = editState.document.sourceFormat,
                        isCacheCopy = uiState.isCacheCopyReadOnly,
                        isBlankDraft = editState.isBlankDraftMode,
                        onClick = { if (isInteractive) editorViewModel.openSourceMenu() },
                        modifier = Modifier.onGloballyPositioned { coords ->
                            sourceTagBounds = coords.boundsInRoot()
                        }
                    )
                }
            }

            // Row 3: Line counter on left + Undo / Redo icon buttons on right
            if (!uiState.isLoading && !editState.isBlankDraftMode) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                ) {
                    val isNarrow = maxWidth < 360.dp
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (lines.isNotEmpty() && selectedLineIndex >= 0) {
                            val counterText = if (isNarrow) {
                                "${selectedLineIndex + 1}/${lines.size}"
                            } else {
                                stringResource(
                                    R.string.lyric_timing_editor_selected_line,
                                    selectedLineIndex + 1,
                                    lines.size
                                )
                            }
                            Text(
                                text = counterText,
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { editorViewModel.undo() },
                                enabled = editState.canUndo && isInteractive,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = EllaIcons.Undo,
                                    contentDescription = stringResource(R.string.lyric_timing_editor_undo),
                                    tint = if (editState.canUndo && isInteractive) {
                                        MiuixTheme.colorScheme.onSurface
                                    } else {
                                        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)
                                    }
                                )
                            }
                            IconButton(
                                onClick = { editorViewModel.redo() },
                                enabled = editState.canRedo && isInteractive,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = EllaIcons.Redo,
                                    contentDescription = stringResource(R.string.lyric_timing_editor_redo),
                                    tint = if (editState.canRedo && isInteractive) {
                                        MiuixTheme.colorScheme.onSurface
                                    } else {
                                        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!isCurrentSong) {
                Text(
                    text = stringResource(R.string.lyric_timing_editor_song_mismatch_hint),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            // Main content area
            when {
                uiState.isLoading -> {
                    EllaCenteredLoadingIndicator(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
                editState.isBlankDraftMode -> {
                    // Fixes B7 & review: top-aligned scrollable multiline input, full height without transport bar
                    BlankDraftInputArea(
                        rawText = editState.draftRawText,
                        enabled = isInteractive,
                        cardBackground = cardBackground,
                        onRawTextChange = { editorViewModel.updateDraftRawText(it) },
                        onConfirm = { editorViewModel.confirmBlankDraft() },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                else -> {
                    LazyColumn(
                    state = lyricListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(if (isImeVisible) Modifier.imePadding() else Modifier)
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(lines, key = { _, line -> line.id }) { index, line ->
                        val isSelected = line.id == editState.selectedLineId
                        val isActive = index == activeLineIndex
                        val editability = remember(line, editState.isWordMode) {
                            editorViewModel.lineEditability(line.id)
                        }
                        val cardModifier = if (isSelected || (selectedLineIndex < 0 && index == 0)) {
                            Modifier.onGloballyPositioned { coords ->
                                lineCardBounds = coords.boundsInRoot()
                            }
                        } else {
                            Modifier
                        }
                        val displayUnits = remember(line, editState.isWordMode) {
                            editorViewModel.displayWordUnits(line)
                        }
                        DocumentLineCard(
                            line = line,
                            index = index,
                            isSelected = isSelected,
                            isActive = isActive,
                            isWordMode = editState.isWordMode,
                            isWordDraftLine = editState.pendingWordDraftLineId == line.id,
                            wordDraftText = if (editState.pendingWordDraftLineId == line.id) {
                                editState.pendingWordDraftText
                            } else {
                                ""
                            },
                            displayWordUnits = displayUnits,
                            shouldAutoFocusLineText = pendingAutoFocusLineId == line.id,
                            onConsumedAutoFocus = {
                                if (pendingAutoFocusLineId == line.id) pendingAutoFocusLineId = null
                            },
                            enabled = isInteractive,
                            selectedWordIndex = if (isSelected) editState.selectedWordIndex else -1,
                            editability = editability,
                            cardBackground = cardBackground,
                            canStampBackground = isCurrentSong && isInteractive,
                            modifier = cardModifier,
                            onSelect = {
                                if (!isInteractive) return@DocumentLineCard
                                followPlayback = false
                                editorViewModel.selectLine(line.id)
                                if (isCurrentSong) {
                                    line.effectiveStartMs()?.let { startFileMs ->
                                        playerViewModel.seekTo(editorViewModel.fileTimeToAudioPositionMs(startFileMs))
                                    }
                                }
                            },
                            onOpenLineActions = {
                                if (isInteractive) editorViewModel.openLineActionsMenu(line.id)
                            },
                            onSelectWord = { wordIdx ->
                                if (isInteractive) {
                                    followPlayback = false
                                    editorViewModel.selectWord(line.id, wordIdx)
                                }
                            },
                            onLongClickWordDelete = { wordIdx ->
                                if (isInteractive) editorViewModel.requestDeleteWord(line.id, wordIdx)
                            },
                            onWordDraftTextChange = { text -> editorViewModel.updatePendingWordDraftText(line.id, text) },
                            onCommitWordDraft = { editorViewModel.commitPendingWordDraft(line.id) },
                            onUpdatePrimaryText = { text -> editorViewModel.updatePrimaryLineText(line.id, text) },
                            onUpdateWordText = { wordIdx, text -> editorViewModel.updateWordText(line.id, wordIdx, text) },
                            onRequestRetokenize = { editorViewModel.openRetokenizeDialog(line.id) },
                            onUpdateTranslation = { text -> editorViewModel.updateTranslation(line.id, text) },
                            onUpdateTransliteration = { text -> editorViewModel.updateTransliteration(line.id, text) },
                            onUpdateBackground = { text -> editorViewModel.updateSimpleBackground(line.id, text) },
                            onStampBackgroundStart = {
                                followPlayback = false
                                editorViewModel.stampBackgroundStartAt(line.id, currentPosition)
                            },
                            onStampBackgroundEnd = {
                                followPlayback = false
                                editorViewModel.stampBackgroundEndAt(line.id, currentPosition)
                            },
                            onUpdateAgent = { agent -> editorViewModel.updateAgent(line.id, agent) },
                            onFieldFocused = {
                                scope.launch {
                                    delay(160L)
                                    lyricListState.animateScrollToItem(index)
                                }
                            }
                        )
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
                }
            }

            // Bottom transport & timing control panel (hidden while loading, in blank draft mode, or while typing)
            if (!uiState.isLoading && !editState.isBlankDraftMode && !isImeVisible) {
                EditorBottomControlPanel(
                    songDurationMs = song.duration.coerceAtLeast(1L),
                    currentPositionMs = if (isCurrentSong) currentPosition else 0L,
                    isPlaying = isCurrentSong && isPlayerPlaying,
                    canStamp = isCurrentSong && selectedLine != null && isInteractive,
                    canShift = selectedLine != null && isInteractive,
                    showSameStartToggle = editorViewModel.hasSameStartPeers(editState.selectedLineId),
                    syncSameStart = editState.syncSameStartLines,
                    playbackSpeed = playbackSpeed,
                    cardBackground = cardBackground,
                    onTogglePlay = {
                        if (!isCurrentSong) {
                            playerViewModel.playSong(song)
                        } else {
                            playerViewModel.togglePlayPause()
                        }
                    },
                    onSeekBack = {
                        if (isCurrentSong) {
                            playerViewModel.seekTo((currentPosition - 2_000L).coerceAtLeast(0L))
                        }
                    },
                    onSeekForward = {
                        if (isCurrentSong) {
                            playerViewModel.seekTo((currentPosition + 2_000L).coerceAtMost(song.duration.coerceAtLeast(1L)))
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
                    onLocatePlayback = {
                        followPlayback = true
                        activeLineIndex?.let { idx ->
                            scope.launch { lyricListState.animateScrollToItem(idx) }
                        }
                    },
                    onStampStart = {
                        followPlayback = false
                        editorViewModel.stampStartAt(currentPosition)
                    },
                    onStampNext = {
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
                    onToggleSyncSameStart = {
                        if (isInteractive) {
                            editorViewModel.setSyncSameStartLines(!editState.syncSameStartLines)
                        }
                    },
                    onTimingActionsPositioned = { timingActionsBounds = it },
                    onLocateButtonPositioned = { locateButtonBounds = it }
                )
            }
        }

        if (showCoachMark && hasEditableLines) {
            EditorCoachMarkOverlay(
                step = coachMarkStep,
                isReadOnlySource = uiState.isCacheCopyReadOnly || editState.source.isReadOnly,
                targetBounds = when (coachMarkStep) {
                    0 -> sourceTagBounds
                    1 -> lineCardBounds
                    2 -> timingActionsBounds
                    else -> locateButtonBounds
                },
                onPrev = { if (coachMarkStep > 0) coachMarkStep-- },
                onNext = {
                    if (coachMarkStep < 3) {
                        coachMarkStep++
                    } else {
                        coachPrefs.edit().putBoolean(KEY_COACH_MARK_SEEN, true).apply()
                        showCoachMark = false
                    }
                },
                onSkip = {
                    coachPrefs.edit().putBoolean(KEY_COACH_MARK_SEEN, true).apply()
                    showCoachMark = false
                }
            )
        }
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
        onConfirmRetokenize = { id, text -> editorViewModel.confirmRetokenize(id, text) },
        onInsertLineBefore = { lineId ->
            editorViewModel.dismissDialog()
            editorViewModel.insertLineBefore(lineId)
            pendingAutoFocusLineId = editorViewModel.uiState.value.editState.selectedLineId
        },
        onInsertLineAfter = { lineId ->
            editorViewModel.dismissDialog()
            editorViewModel.insertLineAfter(lineId)
            pendingAutoFocusLineId = editorViewModel.uiState.value.editState.selectedLineId
        },
        onDeleteLineFromMenu = { lineId ->
            editorViewModel.requestDeleteLine(lineId)
        }
    )
}

@Composable
private fun SourceTagBadge(
    source: LyricSource,
    format: LyricFormat,
    isCacheCopy: Boolean,
    isBlankDraft: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val parts = resolveSourceLabelParts(
        source = source,
        format = format,
        isCacheCopy = isCacheCopy,
        isBlankDraft = isBlankDraft
    )
    EllaMiuixChip(
        selected = true,
        onClick = onClick,
        horizontalPadding = 10.dp,
        verticalPadding = 6.dp,
        modifier = modifier
    ) { color ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = parts.prefix,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (parts.readOnlySuffix != null) {
                Text(
                    text = parts.readOnlySuffix,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

private data class SourceLabelParts(
    val prefix: String,
    val readOnlySuffix: String? = null
)

@Composable
private fun resolveSourceLabelParts(
    source: LyricSource,
    format: LyricFormat,
    isCacheCopy: Boolean,
    isBlankDraft: Boolean
): SourceLabelParts {
    if (isCacheCopy) {
        val full = stringResource(R.string.lyric_timing_editor_source_cache_readonly)
        return splitReadOnlySuffix(full)
    }
    if (isBlankDraft) return SourceLabelParts(stringResource(R.string.lyric_timing_editor_source_new))
    val fmtName = when (format) {
        LyricFormat.TTML -> "TTML"
        LyricFormat.ELRC -> "ELRC"
        LyricFormat.LRC -> "LRC"
        LyricFormat.PLAIN_TEXT -> "TXT"
        else -> format.name
    }
    return when (source) {
        is LyricSource.ExternalFile, is LyricSource.ExternalDocumentUri ->
            splitReadOnlySuffix(stringResource(R.string.lyric_timing_editor_source_external, fmtName))
        is LyricSource.EmbeddedTag -> {
            splitReadOnlySuffix(stringResource(R.string.lyric_timing_editor_source_embedded, fmtName))
        }
        is LyricSource.EmbeddedStpp ->
            splitReadOnlySuffix(stringResource(R.string.lyric_timing_editor_source_stpp))
        is LyricSource.Online, is LyricSource.RemoteSidecarCache ->
            splitReadOnlySuffix(stringResource(R.string.lyric_timing_editor_source_online))
        LyricSource.InMemory ->
            SourceLabelParts(stringResource(R.string.lyric_timing_editor_source_new))
    }
}

private fun splitReadOnlySuffix(full: String): SourceLabelParts {
    val sep = " · "
    val idx = full.indexOf(sep)
    if (idx <= 0) return SourceLabelParts(full)
    return SourceLabelParts(
        prefix = full.substring(0, idx),
        readOnlySuffix = full.substring(idx)
    )
}

@Composable
internal fun BlankDraftInputArea(
    rawText: String,
    enabled: Boolean,
    cardBackground: Color,
    onRawTextChange: (String) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    var isFocused by remember { mutableStateOf(false) }
    var lastSeenRawText by remember { mutableStateOf(rawText) }
    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(text = rawText, selection = TextRange(rawText.length)))
    }
    if (rawText != lastSeenRawText) {
        lastSeenRawText = rawText
        if (textFieldValue.text != rawText) {
            textFieldValue = TextFieldValue(text = rawText, selection = TextRange(rawText.length))
        }
    }
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(textFieldValue.text, textFieldValue.selection, textLayoutResult, viewportHeightPx) {
        val layout = textLayoutResult ?: return@LaunchedEffect
        if (viewportHeightPx <= 0) return@LaunchedEffect
        val layoutText = layout.layoutInput.text.text
        if (layoutText != textFieldValue.text) return@LaunchedEffect
        val offset = textFieldValue.selection.end.coerceIn(0, layoutText.length)
        val cursorRect = layout.getCursorRect(offset)
        val topVisible = scrollState.value.toFloat()
        val bottomVisible = topVisible + viewportHeightPx
        val margin = 24f
        when {
            cursorRect.bottom + margin > bottomVisible -> {
                val target = (cursorRect.bottom + margin - viewportHeightPx).roundToInt()
                    .coerceIn(0, scrollState.maxValue)
                scrollState.animateScrollTo(target)
            }
            cursorRect.top - margin < topVisible -> {
                val target = (cursorRect.top - margin).roundToInt()
                    .coerceIn(0, scrollState.maxValue)
                scrollState.animateScrollTo(target)
            }
        }
    }

    val borderColor = if (isFocused) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.outline.copy(alpha = 0.25f)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBackground)
                .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { focusRequester.requestFocus() }
                .padding(14.dp)
                .onSizeChanged { viewportHeightPx = it.height },
            contentAlignment = Alignment.TopStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState),
                contentAlignment = Alignment.TopStart
            ) {
                BasicTextField(
                    value = textFieldValue,
                    onValueChange = { next ->
                        textFieldValue = next
                        if (next.text != rawText) {
                            onRawTextChange(next.text)
                        }
                    },
                    enabled = enabled,
                    textStyle = TextStyle(
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    onTextLayout = { textLayoutResult = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp)
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused },
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.TopStart
                        ) {
                            if (textFieldValue.text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.lyric_timing_editor_blank_draft_hint),
                                    fontFamily = FontFamily.Default,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.42f)
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }
        }
        EllaMiuixActionRow(
            actions = listOf(
                EllaMiuixAction(
                    text = stringResource(R.string.lyric_timing_editor_blank_draft_confirm),
                    onClick = onConfirm,
                    primary = true,
                    enabled = enabled && rawText.isNotBlank()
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
    isWordDraftLine: Boolean,
    wordDraftText: String,
    displayWordUnits: List<TextUnit>,
    shouldAutoFocusLineText: Boolean,
    onConsumedAutoFocus: () -> Unit,
    enabled: Boolean,
    selectedWordIndex: Int,
    editability: LineEditability?,
    cardBackground: Color,
    canStampBackground: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onOpenLineActions: () -> Unit,
    onSelectWord: (Int) -> Unit,
    onLongClickWordDelete: (Int) -> Unit,
    onWordDraftTextChange: (String) -> Unit,
    onCommitWordDraft: () -> Unit,
    onUpdatePrimaryText: (String) -> Unit,
    onUpdateWordText: (Int, String) -> Unit,
    onRequestRetokenize: () -> Unit,
    onUpdateTranslation: (String) -> Unit,
    onUpdateTransliteration: (String) -> Unit,
    onUpdateBackground: (String) -> Unit,
    onStampBackgroundStart: () -> Unit,
    onStampBackgroundEnd: () -> Unit,
    onUpdateAgent: (String?) -> Unit,
    onFieldFocused: () -> Unit
) {
    val startMs = line.effectiveStartMs()
    val endMs = line.effectiveEndMs()
    val containerColor = when {
        isSelected -> MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
        isActive -> MiuixTheme.colorScheme.primary.copy(alpha = 0.07f)
        else -> cardBackground
    }
    val primary = line.primary
    val agentLabel = (primary?.agentIds ?: line.backgrounds.firstOrNull()?.agentIds.orEmpty())
        .joinToString(", ")

    var showMoreFields by remember(line.id) { mutableStateOf(false) }

    val trValue = primary?.translations?.firstOrNull()?.fullText().orEmpty()
    val tlValue = primary?.transliterations?.firstOrNull()?.fullText().orEmpty()
    val bgVocal = line.backgrounds.firstOrNull()
    val bgValue = bgVocal?.fullText().orEmpty()
    val currentAgent = (primary?.agentIds ?: bgVocal?.agentIds.orEmpty()).firstOrNull().orEmpty()

    val canEditTr = primary != null && editability?.translation == FieldEditability.SIMPLE
    val canEditTl = primary != null && editability?.transliteration == FieldEditability.SIMPLE
    val canEditBg = editability?.background == FieldEditability.SIMPLE
    val canEditAgent = editability?.agent == FieldEditability.SIMPLE
    val showsAgentEditor = isSelected && canEditAgent && (currentAgent.isNotBlank() || showMoreFields)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .combinedClickable(
                enabled = enabled,
                onClick = onSelect,
                onLongClick = onOpenLineActions
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header row: line number + timestamp/"缺时间" + agent badge + "⋯" menu on selected card
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
                if (agentLabel.isNotBlank() && !showsAgentEditor) {
                    Text(
                        text = agentLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                if (primary == null && line.backgrounds.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.lyric_timing_editor_independent_bg_label),
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            if (isSelected) {
                IconButton(
                    onClick = onOpenLineActions,
                    enabled = enabled,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = EllaIcons.More,
                        contentDescription = stringResource(R.string.lyric_timing_editor_line_actions),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Non-selected preview OR read-only complex preview (no duplicate preview for simple editable fields!)
        val showPrimaryPreview = !isSelected ||
            isWordMode ||
            editability?.primaryText == PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY
        if (primary != null && showPrimaryPreview && !isWordDraftLine) {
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

        val showBgPreview = !isSelected || editability?.background == FieldEditability.COMPLEX_READ_ONLY
        if (showBgPreview) {
            line.backgrounds.forEach { bg ->
                val bgText = bg.fullText()
                if (bgText.isNotBlank()) {
                    Text(
                        text = "${stringResource(R.string.lyric_timing_editor_background_text)}: $bgText",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }

        val showTrPreview = !isSelected || editability?.translation == FieldEditability.COMPLEX_READ_ONLY
        if (showTrPreview) {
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
        }

        val showTlPreview = !isSelected || editability?.transliteration == FieldEditability.COMPLEX_READ_ONLY
        if (showTlPreview) {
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
        }

        // Expanded editing controls when this line is selected
        if (isSelected && editability != null) {
            Spacer(Modifier.height(2.dp))
            if (editability.hasAnyComplexField) {
                Text(
                    text = stringResource(R.string.lyric_timing_editor_complex_hint),
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.primary
                )
            }

            val scope = rememberCoroutineScope()

            if (isWordDraftLine) {
                WordDraftLineField(
                    lineId = line.id,
                    draftText = wordDraftText,
                    enabled = enabled,
                    onDraftTextChange = onWordDraftTextChange,
                    onCommit = onCommitWordDraft,
                    onFieldFocused = onFieldFocused
                )
            } else {
                when (editability.primaryText) {
                    PrimaryTextEditability.SIMPLE_LINE -> {
                        val lineFocusRequester = remember(line.id) { FocusRequester() }
                        val bringIntoViewRequester = remember(line.id) { BringIntoViewRequester() }
                        LaunchedEffect(shouldAutoFocusLineText) {
                            if (shouldAutoFocusLineText) {
                                lineFocusRequester.requestFocus()
                                onConsumedAutoFocus()
                            }
                        }
                        EditorLabeledTextField(
                            value = primary?.fullText().orEmpty(),
                            onValueChange = onUpdatePrimaryText,
                            label = stringResource(R.string.lyric_timing_editor_line_text),
                            enabled = enabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(bringIntoViewRequester)
                                .focusRequester(lineFocusRequester)
                                .onFocusChanged { fs ->
                                    if (fs.isFocused) {
                                        onFieldFocused()
                                        scope.launch { bringIntoViewRequester.bringIntoView() }
                                    }
                                }
                        )
                    }
                    PrimaryTextEditability.SIMPLE_WORD -> {
                        val units = displayWordUnits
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val activeUnit = units.getOrNull(selectedWordIndex)
                            if (activeUnit != null) {
                                val wordBringIntoView = remember(line.id, selectedWordIndex) { BringIntoViewRequester() }
                                TextField(
                                    value = activeUnit.text,
                                    onValueChange = { onUpdateWordText(selectedWordIndex, it) },
                                    label = stringResource(R.string.lyric_timing_editor_selected_word),
                                    singleLine = true,
                                    enabled = enabled,
                                    modifier = Modifier
                                        .weight(1f)
                                        .bringIntoViewRequester(wordBringIntoView)
                                        .onFocusChanged { fs ->
                                            if (fs.isFocused) {
                                                onFieldFocused()
                                                scope.launch { wordBringIntoView.bringIntoView() }
                                            }
                                        }
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            EllaMiuixChip(
                                selected = false,
                                onClick = { if (enabled) onRequestRetokenize() },
                                horizontalPadding = 12.dp,
                                verticalPadding = 8.dp,
                                modifier = Modifier.widthIn(max = 128.dp)
                            ) { color ->
                                Text(
                                    stringResource(R.string.lyric_timing_editor_retokenize),
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = color
                                )
                            }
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
            }

            val hasEmptyOptionalFields = (canEditTr && trValue.isBlank()) ||
                (canEditTl && tlValue.isBlank()) ||
                (canEditBg && bgValue.isBlank()) ||
                (canEditAgent && currentAgent.isBlank())

            if (canEditTr && (trValue.isNotBlank() || showMoreFields)) {
                val bringIntoView = remember(line.id) { BringIntoViewRequester() }
                EditorLabeledTextField(
                    value = trValue,
                    onValueChange = onUpdateTranslation,
                    label = stringResource(R.string.lyric_timing_editor_translation),
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { fs ->
                            if (fs.isFocused) {
                                onFieldFocused()
                                scope.launch { bringIntoView.bringIntoView() }
                            }
                        }
                )
            }
            if (canEditTl && (tlValue.isNotBlank() || showMoreFields)) {
                val bringIntoView = remember(line.id) { BringIntoViewRequester() }
                EditorLabeledTextField(
                    value = tlValue,
                    onValueChange = onUpdateTransliteration,
                    label = stringResource(R.string.lyric_timing_editor_pronunciation),
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { fs ->
                            if (fs.isFocused) {
                                onFieldFocused()
                                scope.launch { bringIntoView.bringIntoView() }
                            }
                        }
                )
            }
            if (canEditBg && (bgValue.isNotBlank() || showMoreFields)) {
                val bringIntoView = remember(line.id) { BringIntoViewRequester() }
                EditorLabeledTextField(
                    value = bgValue,
                    onValueChange = onUpdateBackground,
                    label = stringResource(R.string.lyric_timing_editor_background_text),
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { fs ->
                            if (fs.isFocused) {
                                onFieldFocused()
                                scope.launch { bringIntoView.bringIntoView() }
                            }
                        }
                )
                if (bgValue.isNotBlank()) {
                    val bgStartText = bgVocal?.startMs?.let { LyricEditTokenizer.formatTimingDisplay(it) } ?: "--:--"
                    val bgEndText = bgVocal?.endMs?.let { LyricEditTokenizer.formatTimingDisplay(it) } ?: "--:--"
                    if (bgVocal?.startMs != null || bgVocal?.endMs != null) {
                        Text(
                            text = "$bgStartText - $bgEndText",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EllaMiuixChip(
                            selected = canStampBackground,
                            onClick = { if (canStampBackground) onStampBackgroundStart() },
                            horizontalPadding = 14.dp,
                            verticalPadding = 8.dp
                        ) { color ->
                            Text(
                                text = stringResource(R.string.lyric_timing_editor_background_start),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                color = if (canStampBackground) color else color.copy(alpha = 0.4f)
                            )
                        }
                        EllaMiuixChip(
                            selected = canStampBackground,
                            onClick = { if (canStampBackground) onStampBackgroundEnd() },
                            horizontalPadding = 14.dp,
                            verticalPadding = 8.dp
                        ) { color ->
                            Text(
                                text = stringResource(R.string.lyric_timing_editor_background_end),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                color = if (canStampBackground) color else color.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
            if (canEditAgent && (currentAgent.isNotBlank() || showMoreFields)) {
                val bringIntoView = remember(line.id) { BringIntoViewRequester() }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val noneLabel = stringResource(R.string.lyric_timing_editor_none)
                    EllaMiuixChip(
                        selected = currentAgent.isBlank(),
                        onClick = { if (enabled) onUpdateAgent(null) },
                        horizontalPadding = 10.dp,
                        verticalPadding = 5.dp
                    ) { color ->
                        Text(noneLabel, fontSize = 12.sp, color = color)
                    }
                    listOf("v1", "v2", "v1000").forEach { preset ->
                        EllaMiuixChip(
                            selected = currentAgent == preset,
                            onClick = { if (enabled) onUpdateAgent(preset) },
                            horizontalPadding = 10.dp,
                            verticalPadding = 5.dp
                        ) { color ->
                            Text(preset, fontSize = 12.sp, color = color)
                        }
                    }
                }
                EditorLabeledTextField(
                    value = currentAgent,
                    onValueChange = { onUpdateAgent(it) },
                    label = stringResource(R.string.lyric_timing_editor_agent),
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { fs ->
                            if (fs.isFocused) {
                                onFieldFocused()
                                scope.launch { bringIntoView.bringIntoView() }
                            }
                        }
                )
            }

            if (hasEmptyOptionalFields) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    EllaMiuixChip(
                        selected = showMoreFields,
                        onClick = { showMoreFields = !showMoreFields },
                        horizontalPadding = 10.dp,
                        verticalPadding = 5.dp
                    ) { color ->
                        Text(
                            text = stringResource(
                                if (showMoreFields) R.string.lyric_timing_editor_less_fields
                                else R.string.lyric_timing_editor_more_fields
                            ),
                            fontSize = 11.sp,
                            color = color
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorLabeledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(
        fontFamily = MiuixTheme.textStyles.main.fontFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal
    )
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxLabelWidthPx = with(density) { (maxWidth - 34.dp).coerceAtLeast(1.dp).toPx() }
        val fitsInside = remember(label, maxLabelWidthPx, density.density, density.fontScale, labelStyle.fontFamily) {
            textMeasurer.measure(
                text = label,
                style = labelStyle,
                density = density,
                maxLines = 1,
                softWrap = false
            ).size.width.toFloat() <= maxLabelWidthPx
        }
        if (fitsInside) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                label = label,
                singleLine = singleLine,
                enabled = enabled,
                modifier = modifier
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                TextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = "",
                    singleLine = singleLine,
                    enabled = enabled,
                    modifier = modifier
                )
            }
        }
    }
}

@Composable
internal fun WordDraftLineField(
    lineId: String,
    draftText: String,
    enabled: Boolean,
    onDraftTextChange: (String) -> Unit,
    onCommit: () -> Unit,
    onFieldFocused: () -> Unit
) {
    val context = LocalContext.current
    var hadFocus by remember(lineId) { mutableStateOf(false) }
    val focusRequester = remember(lineId) { FocusRequester() }
    val bringIntoView = remember(lineId) { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(lineId) {
        focusRequester.requestFocus()
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextField(
            value = draftText,
            onValueChange = onDraftTextChange,
            label = stringResource(R.string.lyric_timing_editor_word_draft_placeholder),
            useLabelAsPlaceholder = true,
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onCommit() }),
            modifier = Modifier
                .weight(1f)
                .bringIntoViewRequester(bringIntoView)
                .focusRequester(focusRequester)
                .onFocusChanged { fs ->
                    if (fs.isFocused) {
                        hadFocus = true
                        onFieldFocused()
                        scope.launch { bringIntoView.bringIntoView() }
                    } else if (hadFocus && (context as? Activity)?.isChangingConfigurations != true) {
                        onCommit()
                    }
                }
        )
        IconButton(
            onClick = onCommit,
            enabled = enabled,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = EllaIcons.Ok,
                contentDescription = stringResource(R.string.common_confirm),
                tint = MiuixTheme.colorScheme.primary
            )
        }
    }
}

internal data class ControlDeckMetrics(
    val isCompact: Boolean,
    val fontSizeSp: ComposeTextUnit,
    val visualFontSizeDp: Float,
    val row1Gap: Dp,
    val row3Gap: Dp,
    val playBtnSize: Dp,
    val playIconSize: Dp,
    val locateBtnSize: Dp,
    val locateIconSize: Dp,
    val edgeBtnHPadding: Dp,
    val centerBtnHPadding: Dp
)

internal fun computeControlDeckMetrics(
    availableWidthPx: Float,
    density: Density,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    durationDigits: Int,
    startLabel: String,
    nextLabel: String,
    endLabel: String
): ControlDeckMetrics {
    val safeDensity = density.density.coerceAtLeast(1f)
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val availableDp = availableWidthPx / safeDensity
    val isCompact = availableDp < 340f

    val row1Gap = if (isCompact) 4.dp else 8.dp
    val row3Gap = if (isCompact) 4.dp else 6.dp
    val playBtnSize = if (isCompact) 34.dp else 40.dp
    val playIconSize = if (isCompact) 22.dp else 28.dp
    val locateBtnSize = if (isCompact) 34.dp else 40.dp
    val locateIconSize = if (isCompact) 19.dp else 23.dp
    val edgeBtnHPadding = if (isCompact) 6.dp else 12.dp
    val centerBtnHPadding = if (isCompact) 4.dp else 8.dp

    val minVisualDp = 10f
    val baseTargetVisualDp = 13.5f
    val scaledTargetVisualDp = (baseTargetVisualDp * fontScale).coerceAtLeast(minVisualDp)
    val searchCeilingDp = scaledTargetVisualDp.coerceAtLeast(minVisualDp)

    val row1FixedPx = with(density) {
        playBtnSize.toPx() + locateBtnSize.toPx() + row1Gap.toPx() * 5f + edgeBtnHPadding.toPx() * 6f + 3.dp.toPx()
    }
    val row3FixedPx = with(density) {
        row3Gap.toPx() * 4f + edgeBtnHPadding.toPx() * 4f + 3.dp.toPx()
    }
    val centerPadPerBtnPx = with(density) { centerBtnHPadding.toPx() * 2f + 2.dp.toPx() }

    val widestTimeSample = buildString {
        repeat(durationDigits.coerceAtLeast(2)) { append('8') }
        append(":88.88")
    }
    val speedOptions = listOf("0.5x", "0.75x", "1.0x", "1.25x")

    fun measureWidthPx(text: String, visualDp: Float, weight: FontWeight): Float {
        val sp = (visualDp / fontScale).sp
        return textMeasurer.measure(
            text = text,
            style = TextStyle(
                fontFamily = fontFamily,
                fontSize = sp,
                fontWeight = weight
            ),
            density = density,
            maxLines = 1,
            softWrap = false
        ).size.width.toFloat()
    }

    fun row1Fits(visualDp: Float): Boolean {
        val seekBackW = measureWidthPx("-2s", visualDp, FontWeight.SemiBold)
        val seekFwdW = measureWidthPx("+2s", visualDp, FontWeight.SemiBold)
        val maxSpeedW = speedOptions.maxOf { measureWidthPx(it, visualDp, FontWeight.SemiBold) }
        val timeW = measureWidthPx(widestTimeSample, visualDp, FontWeight.Bold)
        return row1FixedPx + seekBackW + seekFwdW + maxSpeedW + timeW <= availableWidthPx
    }

    fun row3Fits(visualDp: Float): Boolean {
        val minus50W = measureWidthPx("-50", visualDp, FontWeight.SemiBold)
        val plus50W = measureWidthPx("+50", visualDp, FontWeight.SemiBold)
        val remainingForThree = availableWidthPx - row3FixedPx - minus50W - plus50W
        if (remainingForThree <= 0f) return false
        val eachSlotMaxTextW = remainingForThree / 3f - centerPadPerBtnPx
        if (eachSlotMaxTextW <= 0f) return false
        return measureWidthPx(startLabel, visualDp, FontWeight.SemiBold) <= eachSlotMaxTextW &&
            measureWidthPx(nextLabel, visualDp, FontWeight.SemiBold) <= eachSlotMaxTextW &&
            measureWidthPx(endLabel, visualDp, FontWeight.SemiBold) <= eachSlotMaxTextW
    }

    fun maxFittingVisualDp(predicate: (Float) -> Boolean): Float {
        if (!predicate(minVisualDp)) return minVisualDp
        if (predicate(searchCeilingDp)) return searchCeilingDp
        var lo = minVisualDp
        var hi = searchCeilingDp
        repeat(12) {
            val mid = (lo + hi) * 0.5f
            if (predicate(mid)) lo = mid else hi = mid
        }
        return lo
    }

    val row1Max = maxFittingVisualDp(::row1Fits)
    val row3Max = maxFittingVisualDp(::row3Fits)
    val deckCap = minOf(row1Max, row3Max)
    val actualVisualDp = minOf(scaledTargetVisualDp, deckCap).coerceAtLeast(minVisualDp)

    return ControlDeckMetrics(
        isCompact = isCompact,
        fontSizeSp = (actualVisualDp / fontScale).sp,
        visualFontSizeDp = actualVisualDp,
        row1Gap = row1Gap,
        row3Gap = row3Gap,
        playBtnSize = playBtnSize,
        playIconSize = playIconSize,
        locateBtnSize = locateBtnSize,
        locateIconSize = locateIconSize,
        edgeBtnHPadding = edgeBtnHPadding,
        centerBtnHPadding = centerBtnHPadding
    )
}

@Composable
internal fun EditorBottomControlPanel(
    songDurationMs: Long,
    currentPositionMs: Long,
    isPlaying: Boolean,
    canStamp: Boolean,
    canShift: Boolean,
    showSameStartToggle: Boolean,
    syncSameStart: Boolean,
    playbackSpeed: Float,
    cardBackground: Color,
    onTogglePlay: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleSpeed: () -> Unit,
    onLocatePlayback: () -> Unit,
    onStampStart: () -> Unit,
    onStampNext: () -> Unit,
    onStampEnd: () -> Unit,
    onShiftDelta: (Long) -> Unit,
    onToggleSyncSameStart: () -> Unit,
    onTimingActionsPositioned: (Rect) -> Unit,
    onLocateButtonPositioned: (Rect) -> Unit
) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val textMeasurer = rememberTextMeasurer()
    val baseFontFamily = MiuixTheme.textStyles.main.fontFamily
    val localeTag = remember(configuration) {
        configuration.locales.toLanguageTags()
    }
    val durationDigits = when {
        songDurationMs >= 60_000_000L -> 4
        songDurationMs >= 6_000_000L -> 3
        else -> 2
    }
    val startLabel = stringResource(R.string.lyric_timing_editor_start)
    val nextLabel = stringResource(R.string.lyric_timing_editor_continuous)
    val endLabel = stringResource(R.string.lyric_timing_editor_end)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBackground)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        val availableWidthPx = with(density) { maxWidth.coerceAtLeast(1.dp).toPx() }
        val metrics = remember(
            availableWidthPx,
            density.density,
            density.fontScale,
            localeTag,
            durationDigits,
            startLabel,
            nextLabel,
            endLabel,
            baseFontFamily
        ) {
            computeControlDeckMetrics(
                availableWidthPx = availableWidthPx,
                density = density,
                textMeasurer = textMeasurer,
                fontFamily = baseFontFamily,
                durationDigits = durationDigits,
                startLabel = startLabel,
                nextLabel = nextLabel,
                endLabel = endLabel
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (showSameStartToggle) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (syncSameStart) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (syncSameStart) {
                                MiuixTheme.colorScheme.primary.copy(alpha = 0.45f)
                            } else {
                                MiuixTheme.colorScheme.outline.copy(alpha = 0.25f)
                            },
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(onClick = onToggleSyncSameStart)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectionCheck(
                        selected = syncSameStart,
                        size = 18.dp,
                        unselectedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.2f)
                    )
                    Text(
                        text = stringResource(R.string.lyric_timing_editor_sync_same_start),
                        fontSize = 12.sp,
                        fontWeight = if (syncSameStart) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (syncSameStart) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom Row 1: -2s | Play/Pause | +2s | Bold current time | Speed | Locate
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(metrics.row1Gap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorTransportTextButton(
                    text = "-2s",
                    onClick = onSeekBack,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.edgeBtnHPadding
                )
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(metrics.playBtnSize)
                ) {
                    Icon(
                        imageVector = if (isPlaying) EllaIcons.Pause else EllaIcons.Play,
                        contentDescription = stringResource(if (isPlaying) R.string.common_pause else R.string.common_play),
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(metrics.playIconSize)
                    )
                }
                EditorTransportTextButton(
                    text = "+2s",
                    onClick = onSeekForward,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.edgeBtnHPadding
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = LyricEditTokenizer.formatTimingDisplay(currentPositionMs),
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = metrics.fontSizeSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
                EditorTransportTextButton(
                    text = "${if (playbackSpeed == 1.0f) "1.0" else playbackSpeed.toString()}x",
                    onClick = onToggleSpeed,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.edgeBtnHPadding
                )
                IconButton(
                    onClick = onLocatePlayback,
                    modifier = Modifier
                        .size(metrics.locateBtnSize)
                        .onGloballyPositioned { onLocateButtonPositioned(it.boundsInRoot()) }
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_my_location),
                        contentDescription = stringResource(R.string.player_locate_current_song),
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(metrics.locateIconSize)
                    )
                }
            }

            // Bottom Row 2: Dedicated progress slider
            Slider(
                value = (currentPositionMs.toFloat() / songDurationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { fraction -> onSeek((fraction * songDurationMs).toLong()) },
                modifier = Modifier.fillMaxWidth()
            )

            // Bottom Row 3: -50 | Start | Next | End | +50
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { onTimingActionsPositioned(it.boundsInRoot()) },
                horizontalArrangement = Arrangement.spacedBy(metrics.row3Gap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorTransportTextButton(
                    text = "-50",
                    onClick = { onShiftDelta(-50L) },
                    enabled = canShift,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.edgeBtnHPadding
                )
                EditorTransportTextButton(
                    text = startLabel,
                    onClick = onStampStart,
                    primary = canStamp,
                    enabled = canStamp,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.centerBtnHPadding,
                    modifier = Modifier.weight(1f)
                )
                EditorTransportTextButton(
                    text = nextLabel,
                    onClick = onStampNext,
                    primary = canStamp,
                    enabled = canStamp,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.centerBtnHPadding,
                    modifier = Modifier.weight(1f)
                )
                EditorTransportTextButton(
                    text = endLabel,
                    onClick = onStampEnd,
                    primary = canStamp,
                    enabled = canStamp,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.centerBtnHPadding,
                    modifier = Modifier.weight(1f)
                )
                EditorTransportTextButton(
                    text = "+50",
                    onClick = { onShiftDelta(50L) },
                    enabled = canShift,
                    fontSize = metrics.fontSizeSp,
                    horizontalPadding = metrics.edgeBtnHPadding
                )
            }
        }
    }
}

@Composable
private fun EditorTransportTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    fontSize: ComposeTextUnit = 13.sp,
    horizontalPadding: Dp = 12.dp
) {
    val bgColor = when {
        !enabled -> MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f)
        primary -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = when {
        !enabled -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.38f)
        primary -> MiuixTheme.colorScheme.onPrimary
        else -> MiuixTheme.colorScheme.onSurface
    }
    Text(
        text = text,
        color = textColor,
        fontSize = fontSize,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 10.dp)
    )
}

@Composable
private fun EditorCoachMarkOverlay(
    step: Int,
    isReadOnlySource: Boolean,
    targetBounds: Rect?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    val density = LocalDensity.current
    val primaryColor = MiuixTheme.colorScheme.primary
    val title = when (step) {
        0 -> stringResource(R.string.lyric_timing_editor_guide_step_1_title)
        1 -> stringResource(R.string.lyric_timing_editor_guide_step_2_title)
        2 -> stringResource(R.string.lyric_timing_editor_guide_step_3_title)
        else -> stringResource(R.string.lyric_timing_editor_guide_step_4_title)
    }
    val desc = when (step) {
        0 -> stringResource(
            if (isReadOnlySource) R.string.lyric_timing_editor_guide_step_1_desc_readonly
            else R.string.lyric_timing_editor_guide_step_1_desc
        )
        1 -> stringResource(R.string.lyric_timing_editor_guide_step_2_desc)
        2 -> stringResource(R.string.lyric_timing_editor_guide_step_3_desc)
        else -> stringResource(R.string.lyric_timing_editor_guide_step_4_desc)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val padPx = with(density) { 6.dp.toPx() }
        val radiusPx = with(density) { 14.dp.toPx() }
        val strokePx = with(density) { 2.dp.toPx() }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(Color.Black.copy(alpha = 0.65f))
            if (targetBounds != null && !targetBounds.isEmpty) {
                val left = (targetBounds.left - padPx).coerceAtLeast(0f)
                val top = (targetBounds.top - padPx).coerceAtLeast(0f)
                val right = (targetBounds.right + padPx).coerceAtMost(size.width)
                val bottom = (targetBounds.bottom + padPx).coerceAtMost(size.height)
                val rectSize = Size((right - left).coerceAtLeast(0f), (bottom - top).coerceAtLeast(0f))
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = rectSize,
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(left, top),
                    size = rectSize,
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = strokePx)
                )
            }
        }

        val showBelow = targetBounds == null || targetBounds.center.y < screenHeightPx * 0.5f
        var cardHeightPx by remember { mutableIntStateOf(0) }
        val marginPx = with(density) { 14.dp.toPx() }
        val yOffsetPx = if (targetBounds == null || targetBounds.isEmpty) {
            ((screenHeightPx - cardHeightPx) / 2f).roundToInt().coerceAtLeast(0)
        } else if (showBelow) {
            (targetBounds.bottom + padPx + marginPx).roundToInt()
                .coerceIn(0, (screenHeightPx - cardHeightPx - marginPx).roundToInt().coerceAtLeast(0))
        } else {
            (targetBounds.top - padPx - marginPx - cardHeightPx).roundToInt()
                .coerceIn(0, (screenHeightPx - cardHeightPx - marginPx).roundToInt().coerceAtLeast(0))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .offset { IntOffset(0, yOffsetPx) }
                .onSizeChanged { cardHeightPx = it.height }
                .clip(RoundedCornerShape(20.dp))
                .background(MiuixTheme.colorScheme.surface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${step + 1} / 4",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.primary
                )
            }
            Text(
                text = desc,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EllaMiuixChip(
                    selected = false,
                    onClick = onSkip,
                    horizontalPadding = 12.dp,
                    verticalPadding = 7.dp
                ) { color ->
                    Text(stringResource(R.string.lyric_timing_editor_guide_skip), fontSize = 12.sp, color = color)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (step > 0) {
                        EllaMiuixChip(
                            selected = false,
                            onClick = onPrev,
                            horizontalPadding = 12.dp,
                            verticalPadding = 7.dp
                        ) { color ->
                            Text(stringResource(R.string.lyric_timing_editor_guide_prev), fontSize = 12.sp, color = color)
                        }
                    }
                    EllaMiuixChip(
                        selected = true,
                        onClick = onNext,
                        horizontalPadding = 14.dp,
                        verticalPadding = 7.dp
                    ) { color ->
                        Text(
                            text = stringResource(
                                if (step < 3) R.string.lyric_timing_editor_guide_next
                                else R.string.lyric_timing_editor_guide_done
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = color
                        )
                    }
                }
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
    onSaveAsCopy: (PreparedOutput) -> Unit,
    onConfirmForceOverwrite: (com.ella.music.data.lyrics.edit.SaveDecision.ConfirmLossyOverwrite) -> Unit,
    onReloadFromDisk: () -> Unit,
    onWriteAudioTag: () -> Unit,
    onDiscardUnsaved: (UnsavedPendingAction) -> Unit,
    onSaveUnsaved: (UnsavedPendingAction) -> Unit,
    onConfirmDelete: (EditorDeleteTarget) -> Unit,
    onConfirmRetokenize: (String, String) -> Unit,
    onInsertLineBefore: (String) -> Unit,
    onInsertLineAfter: (String) -> Unit,
    onDeleteLineFromMenu: (String) -> Unit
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
                        val parts = resolveSourceLabelParts(
                            source = loaded.source,
                            format = loaded.document.sourceFormat,
                            isCacheCopy = false,
                            isBlankDraft = false
                        )
                        val label = parts.prefix + (parts.readOnlySuffix ?: "")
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

        is EditorDialogState.LineActions -> {
            EllaMiuixDialog(
                show = true,
                title = "#${dialog.oneBasedIndex}",
                summary = null,
                onDismissRequest = onDismiss
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dialog.previewText.isNotBlank()) {
                        Text(
                            text = dialog.previewText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                    DialogOptionRow(
                        text = stringResource(R.string.lyric_timing_editor_insert_above),
                        onClick = { onInsertLineBefore(dialog.lineId) }
                    )
                    DialogOptionRow(
                        text = stringResource(R.string.lyric_timing_editor_insert_below),
                        onClick = { onInsertLineAfter(dialog.lineId) }
                    )
                    DialogOptionRow(
                        text = stringResource(R.string.lyric_timing_editor_delete_this_line),
                        textColor = MiuixTheme.colorScheme.error,
                        onClick = { onDeleteLineFromMenu(dialog.lineId) }
                    )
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
            LossyOverwriteConfirmDialog(
                lossLines = lossLines,
                countdown = countdown,
                onDismiss = onDismiss,
                onSaveAsCopy = { onSaveAsCopy(dialog.decision.recommendedCopy) },
                onConfirmForceOverwrite = { onConfirmForceOverwrite(dialog.decision) }
            )
        }

        is EditorDialogState.ExternalConflict -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_conflict_title),
                summary = stringResource(R.string.lyric_timing_editor_conflict_message),
                onDismissRequest = onDismiss
            ) {
                val reloadAction = AdaptiveDialogAction(
                    text = stringResource(R.string.lyric_timing_editor_reload),
                    onClick = onReloadFromDisk,
                    dangerous = true
                )
                val saveCopyAction = AdaptiveDialogAction(
                    text = stringResource(R.string.lyric_timing_editor_save_as_copy),
                    onClick = { onSaveAsCopy(dialog.decision.recommendedCopy) },
                    primary = true
                )
                AdaptiveDialogActionRow(
                    horizontalActions = listOf(reloadAction, saveCopyAction),
                    verticalActions = listOf(saveCopyAction, reloadAction)
                )
            }
        }

        is EditorDialogState.ReadOnlyTargetChoice -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(
                    if (dialog.isNewLyrics) R.string.lyric_timing_editor_new_save_title
                    else R.string.lyric_timing_editor_readonly_title
                ),
                summary = stringResource(
                    if (dialog.decision.canWriteAudioTag) R.string.lyric_timing_editor_readonly_message
                    else R.string.lyric_timing_editor_readonly_message_export_only
                ),
                onDismissRequest = onDismiss
            ) {
                val writeTagAction = if (dialog.decision.canWriteAudioTag) {
                    AdaptiveDialogAction(
                        text = stringResource(R.string.lyric_timing_editor_write_audio_tag),
                        onClick = onWriteAudioTag
                    )
                } else {
                    null
                }
                val exportAction = AdaptiveDialogAction(
                    text = stringResource(R.string.lyric_timing_editor_export_as_file),
                    onClick = { onSaveAsCopy(dialog.decision.recommendedCopy) },
                    primary = true
                )
                AdaptiveDialogActionRow(
                    horizontalActions = listOfNotNull(writeTagAction, exportAction),
                    verticalActions = listOfNotNull(exportAction, writeTagAction)
                )
            }
        }

        is EditorDialogState.SaveFailed -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_write_failed_title),
                summary = dialog.reason ?: stringResource(R.string.lyric_timing_editor_write_failed_default),
                onDismissRequest = onDismiss
            ) {
                val closeAction = AdaptiveDialogAction(
                    text = stringResource(R.string.common_close),
                    onClick = onDismiss
                )
                val saveCopyAction = dialog.recommendedCopy?.let { copy ->
                    AdaptiveDialogAction(
                        text = stringResource(R.string.lyric_timing_editor_save_as_copy),
                        onClick = { onSaveAsCopy(copy) },
                        primary = true
                    )
                }
                AdaptiveDialogActionRow(
                    horizontalActions = listOfNotNull(closeAction, saveCopyAction),
                    verticalActions = listOfNotNull(saveCopyAction, closeAction)
                )
            }
        }

        is EditorDialogState.UnsavedChanges -> {
            EllaMiuixDialog(
                show = true,
                title = stringResource(R.string.lyric_timing_editor_unsaved_title),
                summary = stringResource(R.string.lyric_timing_editor_unsaved_message),
                onDismissRequest = onDismiss
            ) {
                val cancelAction = AdaptiveDialogAction(
                    text = stringResource(R.string.common_cancel),
                    onClick = onDismiss
                )
                val discardAction = AdaptiveDialogAction(
                    text = stringResource(R.string.lyric_timing_editor_discard),
                    onClick = { onDiscardUnsaved(dialog.pendingAction) },
                    dangerous = true
                )
                val saveAction = AdaptiveDialogAction(
                    text = stringResource(R.string.lyric_timing_editor_save_action),
                    onClick = { onSaveUnsaved(dialog.pendingAction) },
                    primary = true
                )
                AdaptiveDialogActionRow(
                    horizontalActions = listOf(cancelAction, discardAction, saveAction),
                    verticalActions = listOf(saveAction, discardAction, cancelAction)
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
                    val cancelAction = AdaptiveDialogAction(
                        text = stringResource(R.string.common_cancel),
                        onClick = onDismiss
                    )
                    val confirmAction = AdaptiveDialogAction(
                        text = stringResource(R.string.lyric_timing_editor_retokenize),
                        onClick = { onConfirmRetokenize(dialog.lineId, draft) },
                        primary = true
                    )
                    AdaptiveDialogActionRow(
                        horizontalActions = listOf(cancelAction, confirmAction),
                        verticalActions = listOf(confirmAction, cancelAction)
                    )
                }
            }
        }
    }
}

@Composable
internal fun LossyOverwriteConfirmDialog(
    lossLines: List<String>,
    countdown: Int,
    onDismiss: () -> Unit,
    onSaveAsCopy: () -> Unit,
    onConfirmForceOverwrite: () -> Unit
) {
    EllaMiuixDialog(
        show = true,
        title = stringResource(R.string.lyric_timing_editor_lossy_title),
        summary = null,
        onDismissRequest = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.lyric_timing_editor_lossy_summary),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                lossLines.forEach { line ->
                    Text(
                        text = "• $line",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                }
            }
            val countdownVariants = (3 downTo 1).map {
                stringResource(R.string.lyric_timing_editor_force_overwrite_countdown, it)
            } + stringResource(R.string.lyric_timing_editor_force_overwrite)
            val overwriteLabel = if (countdown > 0) {
                stringResource(R.string.lyric_timing_editor_force_overwrite_countdown, countdown)
            } else {
                stringResource(R.string.lyric_timing_editor_force_overwrite)
            }
            val saveCopyLabel = stringResource(R.string.lyric_timing_editor_save_as_copy)
            val overwriteAction = AdaptiveDialogAction(
                text = overwriteLabel,
                measureVariants = countdownVariants,
                onClick = onConfirmForceOverwrite,
                dangerous = true,
                enabled = countdown == 0
            )
            val saveCopyAction = AdaptiveDialogAction(
                text = saveCopyLabel,
                onClick = onSaveAsCopy,
                primary = true
            )
            AdaptiveDialogActionRow(
                horizontalActions = listOf(overwriteAction, saveCopyAction),
                verticalActions = listOf(saveCopyAction, overwriteAction)
            )
        }
    }
}

internal data class AdaptiveDialogAction(
    val text: String,
    val measureVariants: List<String> = listOf(text),
    val onClick: () -> Unit,
    val primary: Boolean = false,
    val dangerous: Boolean = false,
    val enabled: Boolean = true
)

@Composable
internal fun AdaptiveDialogActionRow(
    horizontalActions: List<AdaptiveDialogAction>,
    verticalActions: List<AdaptiveDialogAction> = horizontalActions,
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp
) {
    if (horizontalActions.isEmpty()) return
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val measureStyle = TextStyle(
        fontFamily = MiuixTheme.textStyles.main.fontFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold
    )

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidthPx = with(density) { maxWidth.toPx() }
        val spacingPx = with(density) { spacing.toPx() }
        val innerHorizontalPadPx = with(density) { 28.dp.toPx() }
        val slotWidthPx = if (horizontalActions.size <= 1) {
            availableWidthPx
        } else {
            (availableWidthPx - spacingPx * (horizontalActions.size - 1)) / horizontalActions.size
        }
        val maxTextWidthPx = (slotWidthPx - innerHorizontalPadPx).coerceAtLeast(0f)

        val useVertical = horizontalActions.size > 1 && horizontalActions.any { action ->
            action.measureVariants.any { variant ->
                val measured = textMeasurer.measure(
                    text = variant,
                    style = measureStyle,
                    density = density,
                    maxLines = 1,
                    softWrap = false
                )
                measured.size.width.toFloat() > maxTextWidthPx
            }
        }

        if (useVertical) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                verticalActions.forEach { action ->
                    AdaptiveDialogButton(
                        action = action,
                        allowWrap = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                horizontalActions.forEach { action ->
                    AdaptiveDialogButton(
                        action = action,
                        allowWrap = false,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AdaptiveDialogButton(
    action: AdaptiveDialogAction,
    allowWrap: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = when {
        action.dangerous -> ButtonDefaults.buttonColors(
            color = MiuixTheme.colorScheme.error,
            disabledColor = MiuixTheme.colorScheme.error.copy(alpha = 0.42f),
            contentColor = MiuixTheme.colorScheme.onError,
            disabledContentColor = MiuixTheme.colorScheme.onError.copy(alpha = 0.72f)
        )
        action.primary -> ButtonDefaults.buttonColorsPrimary()
        else -> ButtonDefaults.buttonColors(
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            contentColor = MiuixTheme.colorScheme.onSurface
        )
    }
    val textColor = when {
        action.dangerous -> if (action.enabled) {
            MiuixTheme.colorScheme.onError
        } else {
            MiuixTheme.colorScheme.onError.copy(alpha = 0.72f)
        }
        action.primary -> if (action.enabled) {
            MiuixTheme.colorScheme.onPrimary
        } else {
            MiuixTheme.colorScheme.disabledOnPrimary
        }
        else -> if (action.enabled) {
            MiuixTheme.colorScheme.onSurface
        } else {
            MiuixTheme.colorScheme.disabledOnSecondary
        }
    }
    Button(
        onClick = action.onClick,
        enabled = action.enabled,
        minWidth = 0.dp,
        minHeight = 48.dp,
        colors = colors,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = modifier
    ) {
        Text(
            text = action.text,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = if (allowWrap) 2 else 1,
            softWrap = allowWrap,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun DialogOptionRow(
    text: String,
    textColor: Color = MiuixTheme.colorScheme.onSurface,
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
            color = textColor
        )
    }
}

@Composable
private fun formatLossSummaryLines(
    impact: ImpactSummary?,
    overwriteRisks: Set<OverwriteRisk> = emptySet()
): List<String> {
    val lines = mutableListOf<String>()
    if (OverwriteRisk.MULTI_VALUE_SAME_KEY in overwriteRisks) {
        lines += stringResource(R.string.lyric_timing_editor_loss_multi_value_tag)
    }
    if (OverwriteRisk.TARGET_TAG_OCCUPIED in overwriteRisks) {
        lines += stringResource(R.string.lyric_timing_editor_loss_target_tag_occupied)
    }
    if (OverwriteRisk.EXTERNAL_EXTENSION_MISMATCH in overwriteRisks) {
        lines += stringResource(R.string.lyric_timing_editor_loss_external_extension_mismatch)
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
