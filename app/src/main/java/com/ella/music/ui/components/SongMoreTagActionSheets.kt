package com.ella.music.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.ella.music.R
import com.ella.music.data.exception.WritePermissionRequiredException
import com.ella.music.data.decodeExternalAudioToolCustomApps
import com.ella.music.data.model.Song
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun SongMoreTagActionSheets(
    context: Context,
    scope: CoroutineScope,
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    tagEditorSong: Song?,
    onTagEditorSongChange: (Song?) -> Unit,
    tagEditorKind: TagEditorOptionKind,
    metadataEditorId: String,
    lyricTimingEditorId: String,
    editTagTitle: String,
    lyricTimingTitle: String,
    metadataEditorSong: Song?,
    onMetadataEditorSongChange: (Song?) -> Unit,
    lyricTimingEditorSong: Song?,
    onLyricTimingEditorSongChange: (Song?) -> Unit,
    onWritePermissionRequired: (WritePermissionRequiredException, suspend () -> Unit) -> Unit
) {
    val rawCustomApps by mainViewModel.settingsManager.externalAudioToolCustomApps.collectAsState(initial = "")
    val customApps = remember(rawCustomApps) { decodeExternalAudioToolCustomApps(rawCustomApps) }
    tagEditorSong?.let { song ->
        val builtinOption = remember(song.id, tagEditorKind) {
            TagEditorOption(
                id = TagEditorOptionIds.BUILTIN_CUSTOM_TAG,
                label = context.getString(R.string.settings_editor_builtin_custom_tag),
                summary = context.getString(R.string.tag_editor_builtin_custom_tag_summary),
                kind = TagEditorOptionKind.Metadata,
                intents = emptyList(),
                sourceSong = song
            )
        }
        val builtinLyricTimingOption = remember(song.id, tagEditorKind) {
            TagEditorOption(
                id = TagEditorOptionIds.BUILTIN_LYRIC_TIMING,
                label = context.getString(R.string.settings_editor_builtin_lyric_timing),
                summary = context.getString(R.string.tag_editor_builtin_lyric_timing_summary),
                kind = TagEditorOptionKind.LyricTiming,
                intents = emptyList(),
                sourceSong = song
            )
        }
        val preferredEditorId = if (tagEditorKind == TagEditorOptionKind.LyricTiming) {
            lyricTimingEditorId
        } else {
            metadataEditorId
        }
        val toolConfig = remember(preferredEditorId, tagEditorKind, customApps) {
            ExternalAudioToolCatalog.tagConfig(preferredEditorId, tagEditorKind, customApps)
        }
        val tagOptions = remember(
            song.id, song.path, song.mimeType, tagEditorKind, builtinOption, preferredEditorId, customApps
        ) {
            val allOptions = when (tagEditorKind) {
                TagEditorOptionKind.Metadata -> listOf(builtinOption) + buildTagEditorOptions(context, song, customApps)
                TagEditorOptionKind.LyricTiming -> listOf(builtinLyricTimingOption) + buildTagEditorOptions(context, song, customApps)
            }
            ExternalAudioToolCatalog.orderedVisibleTagOptions(allOptions, tagEditorKind, preferredEditorId, customApps)
        }
        val singleOption = tagOptions.singleOrNull()
        LaunchedEffect(song.id, preferredEditorId, singleOption, tagEditorKind) {
            if (singleOption != null) {
                when (singleOption.id) {
                    TagEditorOptionIds.BUILTIN_CUSTOM_TAG -> onMetadataEditorSongChange(song)
                    TagEditorOptionIds.BUILTIN_LYRIC_TIMING -> onLyricTimingEditorSongChange(song)
                    else -> launchTagEditorOption(context, singleOption, toolConfig.launchMode)
                }
                onTagEditorSongChange(null)
            }
        }
        EllaMiuixBottomSheet(
            show = true,
            enableNestedScroll = false,
            title = if (tagEditorKind == TagEditorOptionKind.LyricTiming) lyricTimingTitle else editTagTitle,
            onDismissRequest = { onTagEditorSongChange(null) }
        ) {
            SongTagEditorSheet(
                song = song,
                options = tagOptions,
                onDismiss = { onTagEditorSongChange(null) },
                onOptionClick = { option ->
                    when (option.id) {
                        TagEditorOptionIds.BUILTIN_CUSTOM_TAG -> onMetadataEditorSongChange(song)
                        TagEditorOptionIds.BUILTIN_LYRIC_TIMING -> onLyricTimingEditorSongChange(song)
                        else -> launchTagEditorOption(context, option, toolConfig.launchMode)
                    }
                    onTagEditorSongChange(null)
                }
            )
        }
    }

    metadataEditorSong?.let { song ->
        SongMetadataEditorSheet(
            song = song,
            mainViewModel = mainViewModel,
            onDismiss = { onMetadataEditorSongChange(null) },
            onWritePermissionRequired = onWritePermissionRequired,
            onSave = { tags, cover, coverChanged, keepModifiedTime ->
                scope.launch {
                    val result = mainViewModel.writeSongMetadata(song, tags)
                    if (result.isSuccess) {
                        val coverResult = if (coverChanged) {
                            mainViewModel.writeSongEmbeddedCover(song, cover)
                        } else {
                            Result.success(result.getOrNull())
                        }
                        if (coverResult.isSuccess) {
                            completeMetadataSave(mainViewModel, song, keepModifiedTime, context) {
                                onMetadataEditorSongChange(null)
                            }
                        } else {
                            handleMetadataSaveError(
                                context = context,
                                error = coverResult.exceptionOrNull(),
                                onWritePermissionRequired = onWritePermissionRequired,
                                retry = {
                                    val retryResult = mainViewModel.writeSongEmbeddedCover(song, cover)
                                    if (retryResult.isSuccess) {
                                        completeMetadataSave(mainViewModel, song, keepModifiedTime, context) {
                                            onMetadataEditorSongChange(null)
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            retryResult.exceptionOrNull()?.localizedMessage
                                                ?: context.getString(R.string.song_more_metadata_save_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            )
                        }
                    } else {
                        val error = result.exceptionOrNull()
                        handleMetadataSaveError(
                            context = context,
                            error = error,
                            onWritePermissionRequired = onWritePermissionRequired,
                            retry = {
                                val retryResult = mainViewModel.writeSongMetadata(song, tags)
                                if (retryResult.isSuccess) {
                                    val coverResult = if (coverChanged) {
                                        mainViewModel.writeSongEmbeddedCover(song, cover)
                                    } else {
                                        Result.success(retryResult.getOrNull())
                                    }
                                    if (coverResult.isSuccess) {
                                        completeMetadataSave(mainViewModel, song, keepModifiedTime, context) {
                                            onMetadataEditorSongChange(null)
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            coverResult.exceptionOrNull()?.localizedMessage
                                                ?: context.getString(R.string.song_more_metadata_save_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } else {
                                    Toast.makeText(
                                        context,
                                        retryResult.exceptionOrNull()?.localizedMessage
                                            ?: context.getString(R.string.song_more_metadata_save_failed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                }
            }
        )
    }

    lyricTimingEditorSong?.let { song ->
        // The timing workflow has dense word cells and fixed transport controls, so it lives in
        // a dedicated full-screen activity rather than a gesture-dismissable bottom sheet.
        LaunchedEffect(song.id, song.path) {
            context.startActivity(LyricTimingEditorLauncher.createIntent(context, song))
            onLyricTimingEditorSongChange(null)
        }
    }
}

private suspend fun completeMetadataSave(
    mainViewModel: MainViewModel,
    song: Song,
    keepModifiedTime: Boolean,
    context: Context,
    onDismiss: () -> Unit,
) {
    if (keepModifiedTime) mainViewModel.keepSongModifiedTime(song)
    Toast.makeText(context, context.getString(R.string.song_more_metadata_saved), Toast.LENGTH_SHORT).show()
    onDismiss()
}

private fun handleMetadataSaveError(
    context: Context,
    error: Throwable?,
    onWritePermissionRequired: (WritePermissionRequiredException, suspend () -> Unit) -> Unit,
    retry: suspend () -> Unit
) {
    if (error is WritePermissionRequiredException) {
        onWritePermissionRequired(error, retry)
    } else {
        Toast.makeText(
            context,
            error?.localizedMessage ?: context.getString(R.string.song_more_metadata_save_failed),
            Toast.LENGTH_SHORT
        ).show()
    }
}
