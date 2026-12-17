package com.ella.music.ui.player

import com.ella.music.ui.components.EllaIcons
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.LyricsSidecarConverter
import com.ella.music.data.lyrics.LyricsSidecarFormat
import com.ella.music.data.lyrics.LyricsSidecarSaveResult
import com.ella.music.data.lyrics.LyricsSidecarPaths
import com.ella.music.data.lyrics.LyricsSidecarStorage
import com.ella.music.data.lyrics.PluginLyricsWriteGuard
import com.ella.music.data.lyrics.PluginWriteInspection
import com.ella.music.data.lyrics.PluginWritePlan
import com.ella.music.data.lyrics.PluginWritePrepareOutcome
import com.ella.music.data.lyrics.PluginWriteTarget
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ImpactSummary
import com.ella.music.data.exception.WritePermissionRequiredException
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.LyricoAudioTagReaderWriter
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.LyricoPluginManager
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.defaultRenderFormat
import com.ella.music.plugin.source.toAudioTagInfo
import com.ella.music.plugin.source.toEmbeddedLyricsText
import com.ella.music.ui.components.EllaLoadingIndicator
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.EllaMiuixDialogActions
import com.ella.music.ui.components.EllaSearchBar
import top.yukonga.miuix.kmp.basic.TextField
import com.ella.music.ui.components.SafeCoverImage
import com.ella.music.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import com.ella.music.ui.components.EllaSpinnerPreference
import com.ella.music.ui.components.toast
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class PluginLyricsTagEditorMatch(
    val tags: AudioTagInfo,
    val lyrics: String,
    val isTtml: Boolean
)

@OptIn(ExperimentalFoundationApi::class)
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
    val manager = remember(context) { LyricoPluginManager(context) }
    val enabledSources by produceState(initialValue = 0, manager) {
        value = manager.enabledSources().size
    }
    var query by remember(song.id, song.path) {
        mutableStateOf(listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" "))
    }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<PluginSearchHit>>(emptyList()) }
    var selectedHit by remember { mutableStateOf<PluginSearchHit?>(null) }
    var lyricsResult by remember { mutableStateOf<PluginLyricsResult?>(null) }
    var renderFormat by remember { mutableStateOf(PluginLyricsRenderFormat.PLAIN_LRC) }
    var includeTranslation by remember { mutableStateOf(true) }
    var includeRomanization by remember { mutableStateOf(true) }
    var fetchingLyrics by remember { mutableStateOf(false) }
    var showPreviewSheet by remember { mutableStateOf(false) }
    var showEditLyricsSheet by remember { mutableStateOf(false) }
    var editingLyricsDraft by remember { mutableStateOf("") }
    var customLyricsText by remember { mutableStateOf<String?>(null) }
    var lastPreviewClickMs by remember { mutableStateOf(0L) }
    val settingsManager = mainViewModel.settingsManager
    val persistedSaveDestination by settingsManager.lyricMatchSaveDestination
        .collectAsState(initial = SettingsManager.LYRIC_MATCH_SAVE_EMBEDDED)
    var pendingSaveDestination by remember { mutableStateOf<Int?>(null) }
    val saveDestination = pendingSaveDestination ?: persistedSaveDestination
    var savingWrite by remember { mutableStateOf(false) }
    var pendingWritePlan by remember { mutableStateOf<PluginWritePlan?>(null) }

    val lyricsOptions = remember(renderFormat, includeTranslation, includeRomanization) {
        PluginLyricsRenderOptions(
            format = renderFormat,
            includeTranslation = includeTranslation,
            includeRomanization = includeRomanization
        )
    }
    LaunchedEffect(lyricsResult) {
        customLyricsText = null
    }
    val lyricsText = remember(lyricsResult, lyricsOptions) {
        lyricsResult?.toEmbeddedLyricsText(lyricsOptions).orEmpty()
    }
    val isPreviewEdited = customLyricsText != null
    val effectiveLyricsText = customLyricsText ?: lyricsText
    val isTtmlLyrics = if (isPreviewEdited) {
        LyricsSidecarConverter.looksLikeTtml(effectiveLyricsText)
    } else {
        renderFormat == PluginLyricsRenderFormat.TTML && effectiveLyricsText.trimStart().startsWith("<")
    }

    suspend fun inspectWriteTarget(target: PluginWriteTarget): PluginWriteInspection =
        withContext(Dispatchers.IO) {
            when (target) {
                PluginWriteTarget.EmbeddedTtmlTag -> {
                    val tags = runCatching { LyricoAudioTagReaderWriter(context).readTags(song.path) }.getOrNull()
                    val existing = tags?.ttmlLyrics?.takeIf { it.isNotBlank() }
                        ?: tags?.customTags?.entries
                            ?.firstOrNull { it.key.equals("TTMLLYRIC", ignoreCase = true) }
                            ?.value
                            ?.firstOrNull { it.isNotBlank() }
                    PluginWriteInspection(
                        targetHasExistingContent = !existing.isNullOrBlank(),
                        targetDigest = PluginLyricsWriteGuard.digestOf(existing)
                    )
                }
                PluginWriteTarget.EmbeddedLyricsTag -> {
                    val tags = runCatching { LyricoAudioTagReaderWriter(context).readTags(song.path) }.getOrNull()
                    val existing = tags?.lyrics?.takeIf { it.isNotBlank() }
                    PluginWriteInspection(
                        targetHasExistingContent = !existing.isNullOrBlank(),
                        targetDigest = PluginLyricsWriteGuard.digestOf(existing)
                    )
                }
                is PluginWriteTarget.Sidecar -> {
                    val existing = LyricsSidecarStorage.inspectExisting(context, song, target.format)
                    PluginWriteInspection(
                        targetHasExistingContent = existing?.existsAndNonEmpty == true,
                        targetDigest = existing?.contentDigest.orEmpty()
                    )
                }
            }
        }

    suspend fun commitVerifiedPlan(plan: PluginWritePlan) {
        val currentInspection = inspectWriteTarget(plan.target)
        if (!PluginLyricsWriteGuard.verifyBeforeCommit(
                plan = plan,
                currentSongId = song.id,
                currentSongPath = song.path,
                currentTargetDigest = currentInspection.targetDigest
            )
        ) {
            context.toast(R.string.lyric_match_target_conflict, Toast.LENGTH_LONG)
            return
        }
        when (val target = plan.target) {
            PluginWriteTarget.EmbeddedTtmlTag,
            PluginWriteTarget.EmbeddedLyricsTag -> {
                val tags = if (target == PluginWriteTarget.EmbeddedTtmlTag) {
                    AudioTagInfo(customTags = mapOf("TTMLLYRIC" to listOf(plan.content)))
                } else {
                    AudioTagInfo(lyrics = plan.content)
                }
                val result = onWriteMetadata?.invoke(song, tags)
                    ?: mainViewModel.writeSongMetadata(song, tags)
                val error = result.exceptionOrNull()
                if (error is WritePermissionRequiredException) {
                    onWritePermissionRequired(error) { commitVerifiedPlan(plan) }
                    return
                }
                if (result.isSuccess) {
                    mainViewModel.repository.clearLyricsCache(song)
                    onSongUpdated(result.getOrNull())
                    context.toast(R.string.lyric_match_write_success)
                    onDismiss()
                } else {
                    context.toast(context.getString(R.string.lyric_match_write_failed, error?.message.orEmpty()))
                }
            }
            is PluginWriteTarget.Sidecar -> {
                val result = withContext(Dispatchers.IO) {
                    LyricsSidecarStorage.save(context, song, target.format, plan.content)
                }
                when (result) {
                    is LyricsSidecarSaveResult.Saved -> {
                        mainViewModel.repository.clearLyricsCache(song)
                        onSidecarSaved(song)
                        context.toast(context.getString(R.string.lyric_sidecar_saved, result.fileName))
                        onDismiss()
                    }
                    LyricsSidecarSaveResult.RemoteUnsupported ->
                        context.toast(R.string.lyric_match_remote_not_supported)
                    LyricsSidecarSaveResult.NoWriteAccess ->
                        context.toast(R.string.lyric_sidecar_no_write_access, Toast.LENGTH_LONG)
                }
            }
        }
    }

    fun requestProtectedWrite(target: PluginWriteTarget) {
        if (song.path.isBlank() || song.path.startsWith("http://", true) || song.path.startsWith("https://", true)) {
            context.toast(R.string.lyric_match_remote_not_supported)
            return
        }
        if (savingWrite) return
        savingWrite = true
        scope.launch {
            try {
                val inspection = inspectWriteTarget(target)
                when (
                    val outcome = PluginLyricsWriteGuard.prepareWritePlan(
                        songId = song.id,
                        songPath = song.path,
                        target = target,
                        previewText = effectiveLyricsText,
                        previewEdited = isPreviewEdited,
                        result = lyricsResult,
                        options = lyricsOptions,
                        inspection = inspection
                    )
                ) {
                    PluginWritePrepareOutcome.EmptyOrConvertFailed -> {
                        context.toast(R.string.lyric_sidecar_convert_failed)
                    }
                    is PluginWritePrepareOutcome.Planned -> {
                        if (outcome.plan.requiresConfirmation) {
                            pendingWritePlan = outcome.plan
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
            message = context.getString(R.string.lyric_match_no_sources)
            return
        }
        scope.launch {
            loading = true
            message = null
            selectedHit = null
            lyricsResult = null
            results = manager.searchSongs(query.ifBlank { song.title })
            if (results.isEmpty()) message = context.getString(R.string.lyric_match_no_results)
            loading = false
        }
    }

    LaunchedEffect(song.id, enabledSources) {
        if (enabledSources > 0) runSearch()
        else message = context.getString(R.string.lyric_match_no_sources)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        EllaSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(R.string.lyric_match_query_label),
            onSearch = { runSearch() },
            modifier = Modifier.fillMaxWidth()
        )
        message?.let {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = it, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        if (loading) {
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
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(results) { hit ->
                PluginSearchResultRow(
                    hit = hit,
                    selected = selectedHit == hit,
                    onClick = {
                        selectedHit = hit
                        fetchingLyrics = true
                        message = null
                        scope.launch {
                            val result = manager.getLyrics(hit)
                            val defaultFormat = result?.defaultRenderFormat() ?: PluginLyricsRenderFormat.PLAIN_LRC
                            lyricsResult = result
                            renderFormat = defaultFormat
                            val previewText = result?.toEmbeddedLyricsText(
                                PluginLyricsRenderOptions(
                                    format = defaultFormat,
                                    includeTranslation = includeTranslation,
                                    includeRomanization = includeRomanization
                                )
                            ).orEmpty()
                            if (previewText.isBlank()) {
                                message = context.getString(R.string.lyric_match_fetch_failed)
                            } else {
                                showPreviewSheet = true
                            }
                            fetchingLyrics = false
                        }
                    }
                )
            }
        }

        if (fetchingLyrics) {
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
        show = showPreviewSheet,
        title = selectedHit?.song?.title?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.lyric_match_preview),
        onDismissRequest = { showPreviewSheet = false },
        enableNestedScroll = false
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val previewMaxHeight = minOf(280.dp, maxHeight * 0.30f)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Measure controls/buttons at their natural height instead of squeezing the
                // last actions into the space left by a long lyric preview.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            LyricsRenderControls(
                selectedFormat = renderFormat,
                onFormatChange = { renderFormat = it },
                includeTranslation = includeTranslation,
                onIncludeTranslationChange = { includeTranslation = it },
                includeRomanization = includeRomanization,
                onIncludeRomanizationChange = { includeRomanization = it }
            )
            Spacer(modifier = Modifier.height(8.dp))
            val openLyricEditor = {
                if (effectiveLyricsText.isNotBlank()) {
                    editingLyricsDraft = effectiveLyricsText
                    showEditLyricsSheet = true
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            val now = android.os.SystemClock.uptimeMillis()
                            if (now - lastPreviewClickMs < 500L) {
                                openLyricEditor()
                                lastPreviewClickMs = 0L
                            } else {
                                lastPreviewClickMs = now
                            }
                        },
                        onDoubleClick = openLyricEditor
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.lyric_match_preview),
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isPreviewEdited) {
                        stringResource(R.string.lyric_match_edited_draft_badge)
                    } else {
                        stringResource(R.string.lyric_match_preview_double_tap_hint)
                    },
                    fontSize = 11.sp,
                    color = if (isPreviewEdited) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            Text(
                text = effectiveLyricsText.ifBlank { stringResource(R.string.lyric_match_fetch_failed) },
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minOf(120.dp, previewMaxHeight), max = previewMaxHeight)
                    .combinedClickable(
                        onClick = {
                            val now = android.os.SystemClock.uptimeMillis()
                            if (now - lastPreviewClickMs < 500L) {
                                openLyricEditor()
                                lastPreviewClickMs = 0L
                            } else {
                                lastPreviewClickMs = now
                            }
                        },
                        onDoubleClick = openLyricEditor
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp)
            )
            if (onApplyToTagEditor != null) {
                Button(
                    onClick = {
                        val hit = selectedHit ?: return@Button
                        val result = lyricsResult ?: return@Button
                        onApplyToTagEditor(
                            PluginLyricsTagEditorMatch(
                                tags = hit.toAudioTagInfo(result.tags),
                                lyrics = effectiveLyricsText,
                                isTtml = isTtmlLyrics
                            )
                        )
                        onDismiss()
                    },
                    enabled = effectiveLyricsText.isNotBlank() && selectedHit != null && lyricsResult != null,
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
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    val sidecarFileName = LyricsSidecarPaths.sidecarFileName(
                        song.fileName.ifBlank { song.path.substringAfterLast('/') },
                        sidecarFormat
                    ) ?: "lyrics.${sidecarFormat.extension}"
                    Button(
                        onClick = {
                            requestProtectedWrite(PluginWriteTarget.Sidecar(sidecarFormat, sidecarFileName))
                        },
                        enabled = effectiveLyricsText.isNotBlank() && !savingWrite,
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
                } else if (isTtmlLyrics) {
                    Text(
                        text = stringResource(R.string.lyric_match_ttml_write_choice),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Button(
                        onClick = { requestProtectedWrite(PluginWriteTarget.EmbeddedTtmlTag) },
                        enabled = effectiveLyricsText.isNotBlank() && !savingWrite,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.lyric_match_write_ttml_tag))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { requestProtectedWrite(PluginWriteTarget.EmbeddedLyricsTag) },
                        enabled = effectiveLyricsText.isNotBlank() && !savingWrite,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.lyric_match_write_lyrics_tag))
                    }
                } else {
                    Button(
                        onClick = { requestProtectedWrite(PluginWriteTarget.EmbeddedLyricsTag) },
                        enabled = effectiveLyricsText.isNotBlank() && !savingWrite,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.lyric_match_write_embedded))
                    }
                }
            }
        }
        }
    }

    EllaMiuixBottomSheet(
        show = showEditLyricsSheet,
        title = stringResource(R.string.lyric_match_edit_title),
        startAction = {
            IconButton(onClick = { showEditLyricsSheet = false }) {
                Icon(
                    imageVector = EllaIcons.Close,
                    contentDescription = stringResource(R.string.common_cancel),
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
        },
        endAction = {
            IconButton(
                onClick = {
                    customLyricsText = editingLyricsDraft
                    showEditLyricsSheet = false
                }
            ) {
                Icon(
                    imageVector = EllaIcons.Ok,
                    contentDescription = stringResource(R.string.common_confirm),
                    tint = MiuixTheme.colorScheme.primary
                )
            }
        },
        onDismissRequest = { showEditLyricsSheet = false },
        enableNestedScroll = false
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            TextField(
                value = editingLyricsDraft,
                onValueChange = { editingLyricsDraft = it },
                singleLine = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 280.dp, max = 480.dp)
            )
        }
    }

    pendingWritePlan?.let { plan ->
        val targetLabel = when (val target = plan.target) {
            PluginWriteTarget.EmbeddedTtmlTag -> stringResource(R.string.lyric_match_embedded_ttml_target)
            PluginWriteTarget.EmbeddedLyricsTag -> stringResource(R.string.lyric_match_embedded_lyrics_target)
            is PluginWriteTarget.Sidecar -> target.fileName
        }
        val summaryLines = buildPluginWriteWarningLines(
            targetLabel = targetLabel,
            targetHasExistingContent = plan.targetHasExistingContent,
            impact = plan.impactSummary
        )
        EllaMiuixDialog(
            show = true,
            title = stringResource(R.string.lyric_match_confirm_write_title),
            summary = summaryLines.joinToString("\n"),
            onDismissRequest = { pendingWritePlan = null }
        ) {
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = stringResource(R.string.lyric_match_confirm_write_action),
                onCancel = { pendingWritePlan = null },
                onConfirm = {
                    val confirmed = plan
                    pendingWritePlan = null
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

@Composable
private fun buildPluginWriteWarningLines(
    targetLabel: String,
    targetHasExistingContent: Boolean,
    impact: ImpactSummary
): List<String> {
    val lines = mutableListOf<String>()
    lines += stringResource(R.string.lyric_match_confirm_write_target, targetLabel)
    if (targetHasExistingContent) {
        lines += stringResource(R.string.lyric_match_confirm_overwrite_existing)
    }
    impact.items.map { it.category }.distinct().forEach { category ->
        lines += when (category) {
            ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED -> stringResource(R.string.lyric_timing_editor_loss_background)
            ExportLossCategory.TIMING_STRUCTURE_CHANGED -> stringResource(R.string.lyric_timing_editor_loss_word_timing)
            ExportLossCategory.TRANSLATION_OR_READING_OMITTED -> stringResource(R.string.lyric_timing_editor_loss_companion)
            ExportLossCategory.ROLE_OR_LANGUAGE_OMITTED -> stringResource(R.string.lyric_timing_editor_loss_agent)
            ExportLossCategory.TIMING_PRECISION_ROUNDED -> stringResource(R.string.lyric_timing_editor_loss_precision)
        }
    }
    return lines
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
        summary = labels[selectedIndex],
        items = labels.map { DropdownItem(title = it) },
        selectedIndex = selectedIndex,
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
        summary = labels[selectedIndex],
        items = labels.map { DropdownItem(title = it) },
        selectedIndex = selectedIndex,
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
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Crop,
            sizePx = 240
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = hit.song.title.ifBlank { hit.song.id },
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOf(hit.song.artist, hit.song.album).filter { it.isNotBlank() }.joinToString(" · "),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = hit.sourceName, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
    }
}
