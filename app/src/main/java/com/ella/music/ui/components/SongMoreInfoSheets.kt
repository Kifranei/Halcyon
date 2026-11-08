package com.ella.music.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.ActionMenuIds
import com.ella.music.data.ActionMenuLayout
import com.ella.music.data.NeteaseArtist
import com.ella.music.data.NeteaseKeyInfo
import com.ella.music.data.PlaybackStatsStore
import com.ella.music.data.SettingsManager
import com.ella.music.data.customFieldLabelFor
import com.ella.music.data.parseCustomFieldLabels
import com.ella.music.data.decodeNeteaseKey
import com.ella.music.data.encodeNeteaseKeyJson
import com.ella.music.data.exception.WritePermissionRequiredException
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.updateNeteaseKeyJson
import com.ella.music.data.detailedAudioInfo
import com.ella.music.data.formatBitRate
import com.ella.music.data.model.AudioInfo
import com.ella.music.data.model.Song
import com.ella.music.data.metadata.songInfoCustomRows
import com.ella.music.data.model.SongTagInfo
import com.ella.music.data.model.formatPlaybackDuration
import com.ella.music.ui.navigation.LocalAppNavigator
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.extractYear
import com.ella.music.viewmodel.parentFolderPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SongInfoSheet(
    song: Song,
    audioInfoLoader: (Song) -> AudioInfo,
    tagInfoLoader: (Song) -> SongTagInfo,
    mainViewModel: MainViewModel,
    onPickerTitleChange: ((String?) -> Unit)? = null,
    onOpenMediaInfo: () -> Unit = {},
    onDismiss: () -> Unit,
    onUpdateModifiedTime: (suspend (Long) -> Boolean)? = null,
    onWritePermissionRequired: ((WritePermissionRequiredException, suspend () -> Unit) -> Unit)? = null,
    leadingContent: @Composable ColumnScope.() -> Unit = {}
) {
    val context = LocalContext.current
    val navigateTo = LocalAppNavigator.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val songInfoLayout by settingsManager.songInfoLayout.collectAsState(initial = "")
    val visibleInfoFields = remember(songInfoLayout) {
        ActionMenuLayout.parse(songInfoLayout, ActionMenuIds.songInfoDefaults)
            .visibleIds(ActionMenuIds.songInfoDefaults)
    }
    val scope = rememberCoroutineScope()
    var showNeteaseKeyInfo by remember(song.id) { mutableStateOf(false) }
    var editingNeteaseKey by remember(song.id) { mutableStateOf(false) }
    var neteaseTagInfoRevision by remember(song.id) { mutableStateOf(0) }
    var editingModifiedTime by remember { mutableStateOf(false) }
    var modifiedTimeDraft by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue()) }
    var displayedModifiedMs by remember(song.id, song.dateModified) { mutableStateOf(song.dateModified) }
    var showNeteaseArtistPicker by remember(song.id) { mutableStateOf(false) }
    var neteaseArtistPickerForWiki by remember(song.id) { mutableStateOf(false) }
    var neteaseCommentsSongId by remember(song.id) { mutableStateOf<String?>(null) }
    com.ella.music.ui.player.NeteaseCommentsSheet(
        show = neteaseCommentsSongId != null,
        song = song,
        onDismiss = { neteaseCommentsSongId = null },
        songIdOverride = neteaseCommentsSongId
    )
    var namePicker by remember(song.id) { mutableStateOf<SongInfoNamePicker?>(null) }
    LaunchedEffect(namePicker?.title) { onPickerTitleChange?.invoke(namePicker?.title) }
    val audioInfo by produceState<AudioInfo?>(initialValue = null, song.id, song.dateModified, song.fileSize) {
        value = withContext(Dispatchers.IO) { audioInfoLoader(song) }
    }
    val tagInfo by produceState<SongTagInfo?>(initialValue = null, song.id, song.dateModified, song.fileSize, neteaseTagInfoRevision) {
        value = withContext(Dispatchers.IO) { tagInfoLoader(song) }
    }
    val neteaseInfo = remember(tagInfo?.neteaseKey) { decodeNeteaseKey(tagInfo?.neteaseKey.orEmpty()) }
    val neteaseArtists = remember(neteaseInfo) {
        neteaseInfo?.artists.orEmpty().filter { it.id.isNotBlank() }
    }
    NeteaseKeyEditSheet(
        show = editingNeteaseKey,
        song = song,
        info = neteaseInfo,
        mainViewModel = mainViewModel,
        onWritePermissionRequired = onWritePermissionRequired,
        onSaved = { neteaseTagInfoRevision += 1 },
        onDismiss = { editingNeteaseKey = false }
    )
    val jumpTo: (String?) -> Unit = { route ->
        if (!route.isNullOrBlank()) {
            onDismiss()
            navigateTo(route)
        }
    }
    val jumpField: (SongInfoJump, String, String) -> Unit = { jump, label, value ->
        val choices = songInfoJumpChoices(jump, value)
        when {
            choices.size > 1 -> namePicker = SongInfoNamePicker(
                title = when (jump) {
                    SongInfoJump.Artist, SongInfoJump.AlbumArtist ->
                        context.getString(R.string.song_more_select_artist)
                    SongInfoJump.Composer -> context.getString(R.string.song_more_select_composer)
                    SongInfoJump.Arranger -> context.getString(R.string.song_more_select_arranger)
                    SongInfoJump.Lyricist -> context.getString(R.string.song_more_select_lyricist)
                    SongInfoJump.Producer -> context.getString(R.string.song_more_select_producer)
                    SongInfoJump.Genre -> context.getString(R.string.song_more_select_genre)
                    else -> label
                },
                names = choices,
                jump = jump
            )
            else -> jumpTo(songInfoJumpRoute(jump, song, audioInfo, choices.firstOrNull().orEmpty()))
        }
    }

    namePicker?.let { picker ->
        SongSheetColumn {
            if (onPickerTitleChange == null) Text(
                text = picker.title,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            ArtistPickerRows(picker.names, mainViewModel,
                onArtistSelected = { name -> jumpTo(songInfoJumpRoute(picker.jump, song, audioInfo, name)) },
                categoryType = when (picker.jump) {
                    SongInfoJump.Composer -> "composer"
                    SongInfoJump.Arranger -> "arranger"
                    SongInfoJump.Lyricist -> "lyricist"
                    SongInfoJump.Producer -> "producer"
                    SongInfoJump.Genre -> "genre"
                    else -> null
                })
            SongMenuItem(stringResource(R.string.common_cancel), onClick = { namePicker = null })
        }
        return
    }

    if (showNeteaseArtistPicker && neteaseArtists.isNotEmpty()) {
        SongSheetColumn {
            Text(
                text = stringResource(R.string.player_choose_netease_artist),
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            neteaseArtists.forEach { artist ->
                SongMenuItem(artist.name.ifBlank { "ID ${artist.id}" }, onClick = {
                    com.ella.music.data.netease.NeteaseLinks.open(context, if (neteaseArtistPickerForWiki) com.ella.music.data.netease.NeteaseLinkKind.ArtistWiki else com.ella.music.data.netease.NeteaseLinkKind.Artist, artist.id)
                })
            }
            SongMenuItem(stringResource(R.string.song_more_back_to_netease_key), onClick = { showNeteaseArtistPicker = false })
        }
        return
    }

    if (showNeteaseKeyInfo && neteaseInfo != null) {
        SongSheetColumn {
            Text(
                text = stringResource(R.string.song_more_netease_key),
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            neteaseInfo.musicName.takeIf { it.isNotBlank() }?.let { SongInfoRow(stringResource(R.string.player_detail_song), it) }
            neteaseInfo.translatedNames.joinToString(" / ").takeIf { it.isNotBlank() }
                ?.let { SongInfoRow(stringResource(R.string.player_detail_translated_name), it) }
            neteaseInfo.aliases
                .joinToString(" / ")
                .takeIf { it.isNotBlank() }
                ?.let { SongInfoRow(stringResource(R.string.song_more_alias), it) }
            neteaseInfo.artists
                .joinToString(" / ") { it.name.ifBlank { it.id } }
                .takeIf { it.isNotBlank() }
                ?.let { SongInfoRow(stringResource(R.string.player_detail_artist), it) }
            neteaseInfo.albumName.takeIf { it.isNotBlank() }?.let { SongInfoRow(stringResource(R.string.player_detail_album), it) }
            neteaseInfo.comment.takeIf { it.isNotBlank() }?.let { SongInfoRow(stringResource(R.string.player_detail_comment), it) }
            // Order: 歌曲页 → 歌曲评论 → 歌手页 → 艺人百科 → 专辑页 → MV.
            neteaseInfo.musicId.takeIf { it.isNotBlank() }?.let { id ->
                SongMenuItem(stringResource(R.string.player_netease_song_page), onClick = { com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.Song, id) })
                SongMenuItem(stringResource(R.string.netease_link_song_wiki), onClick = { com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.SongWiki, id) })
                SongMenuItem(stringResource(R.string.netease_link_song_comments), onClick = {
                    if (com.ella.music.data.netease.NeteaseLinks.commentsOpenExternally(context)) com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.Comment, id)
                    else neteaseCommentsSongId = id
                })
            }
            if (neteaseArtists.isNotEmpty()) {
                SongMenuItem(
                    title = stringResource(R.string.player_netease_artist_page),
                    onClick = {
                        if (neteaseArtists.size == 1) {
                            com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.Artist, neteaseArtists.first().id)
                        } else {
                            neteaseArtistPickerForWiki = false
                            showNeteaseArtistPicker = true
                        }
                    }
                )
                SongMenuItem(
                    title = stringResource(R.string.netease_link_artist_wiki),
                    onClick = {
                        if (neteaseArtists.size == 1) {
                            com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.ArtistWiki, neteaseArtists.first().id)
                        } else {
                            neteaseArtistPickerForWiki = true
                            showNeteaseArtistPicker = true
                        }
                    }
                )
            }
            neteaseInfo.albumId.takeIf { it.isNotBlank() }?.let { id ->
                SongMenuItem(stringResource(R.string.player_netease_album_page), onClick = { com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.Album, id) })
                SongMenuItem(stringResource(R.string.netease_link_album_comments), onClick = { com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.AlbumComment, id) })
            }
            neteaseInfo.mvId.takeIf { it.isNotBlank() }?.let { id ->
                SongMenuItem(
                    stringResource(R.string.player_netease_music_video),
                    onClick = { com.ella.music.MusicVideoLauncher.openNetease(context, song, id) }
                )
                SongMenuItem(stringResource(R.string.netease_link_mv_comments), onClick = { com.ella.music.data.netease.NeteaseLinks.open(context, com.ella.music.data.netease.NeteaseLinkKind.MusicVideoComment, id) })
            }
            SongInfoRow(stringResource(R.string.song_more_raw_netease_key), neteaseInfo.raw)
            neteaseInfo.decodedJson.takeIf { it.isNotBlank() }?.let {
                SongInfoRow(
                    label = stringResource(R.string.library_decoded_json),
                    value = it,
                    onClick = { editingNeteaseKey = true }
                )
            }
            SongMenuItem(stringResource(R.string.common_back), onClick = { showNeteaseKeyInfo = false })
        }
        return
    }

    val artistValue = tagInfo?.artist?.ifBlank { song.artist } ?: song.artist
    val albumValue = tagInfo?.album?.ifBlank { song.album } ?: song.album
    val albumArtistValue = tagInfo?.albumArtist?.ifBlank { song.albumArtist }.orEmpty()
    val genreValue = tagInfo?.genre?.ifBlank { song.genre }.orEmpty()
    val yearValue = tagInfo?.year?.ifBlank { song.year }.orEmpty()
    val composerValue = tagInfo?.composer?.ifBlank { song.composer }.orEmpty()
    val arrangerValue = tagInfo?.arranger?.ifBlank { song.arranger }.orEmpty()
    val lyricistValue = tagInfo?.lyricist?.ifBlank { song.lyricist }.orEmpty()
    val producerValue = tagInfo?.producer?.ifBlank { song.producer }.orEmpty()
    val copyrightValue = tagInfo?.copyright.orEmpty()
    val languageValue = tagInfo?.language.orEmpty()
    val customFieldLabelsRaw by settingsManager.customFieldLabels.collectAsState(initial = "")
    val customFieldLabels = remember(customFieldLabelsRaw) { parseCustomFieldLabels(customFieldLabelsRaw) }
    val customRows = tagInfo?.customTags?.songInfoCustomRows().orEmpty()
    val directoryValue = song.parentFolderPath().orEmpty()
    val artistLabel = stringResource(R.string.player_detail_artist)
    val albumLabel = stringResource(R.string.player_detail_album)
    val albumArtistLabel = stringResource(R.string.song_more_detail_album_artist)
    val genreLabel = stringResource(R.string.song_more_detail_genre)
    val yearLabel = stringResource(R.string.song_more_detail_year)
    val composerLabel = stringResource(R.string.player_detail_composer)
    val arrangerLabel = stringResource(R.string.player_detail_arranger)
    val lyricistLabel = stringResource(R.string.player_detail_lyricist)
    val producerLabel = stringResource(R.string.player_detail_producer)
    val copyrightLabel = stringResource(R.string.song_more_metadata_copyright)
    val languageLabel = stringResource(R.string.player_detail_language)
    val formatLabelText = stringResource(R.string.song_more_detail_format)
    val bitrateLabel = stringResource(R.string.song_more_detail_bitrate)
    val pathLabel = stringResource(R.string.song_more_detail_path)
    val directoryLabel = stringResource(R.string.song_more_detail_directory)

    val playbackStats = remember(song.id) {
        PlaybackStatsStore.getInstance(context).stats.value.firstOrNull { it.songId == song.id }
    }
    val modifiedLabel = stringResource(R.string.song_more_detail_modified_time)
    val mediaInfoIndex = visibleInfoFields.indexOf(ActionMenuIds.SONG_INFO_MEDIA_INFO)
    val mediaInfoVisible = mediaInfoIndex >= 0
    val mediaInfoAtStart = mediaInfoVisible && mediaInfoIndex == 0
    val mediaInfoAtEnd = mediaInfoVisible && mediaInfoIndex == visibleInfoFields.lastIndex
    EllaMiuixSheetColumn(
        verticalPadding = 8.dp,
        spacing = 8.dp,
        showHandle = false
    ) {
        if (mediaInfoAtStart) {
            EllaMiuixActionMenuGroup {
                SongMenuItem(stringResource(R.string.song_more_open_media_info), onOpenMediaInfo)
            }
        }
        EllaMiuixActionMenuGroup {
            leadingContent()
            for (fieldId in visibleInfoFields) {
                if (fieldId == ActionMenuIds.SONG_INFO_MEDIA_INFO) {
                    if (!mediaInfoAtStart && !mediaInfoAtEnd) {
                        SongMenuItem(stringResource(R.string.song_more_open_media_info), onOpenMediaInfo)
                    }
                    continue
                }
                when (fieldId) {
                ActionMenuIds.SONG_INFO_TITLE ->
                    SongInfoRow(stringResource(R.string.player_detail_song), tagInfo?.title?.ifBlank { song.title } ?: song.title)
                ActionMenuIds.SONG_INFO_ARTIST ->
                    SongInfoRow(artistLabel, artistValue, onClick = { jumpField(SongInfoJump.Artist, artistLabel, artistValue) })
                ActionMenuIds.SONG_INFO_ALBUM ->
                    SongInfoRow(albumLabel, albumValue, onClick = { jumpTo(songInfoJumpRoute(SongInfoJump.Album, song)) })
                ActionMenuIds.SONG_INFO_ALBUM_ARTIST ->
                    SongInfoRow(albumArtistLabel, albumArtistValue, onClick = {
                        jumpField(SongInfoJump.AlbumArtist, albumArtistLabel, albumArtistValue)
                    })
                ActionMenuIds.SONG_INFO_GENRE ->
                    SongInfoRow(genreLabel, genreValue, onClick = { jumpField(SongInfoJump.Genre, genreLabel, genreValue) })
                ActionMenuIds.SONG_INFO_YEAR ->
                    SongInfoRow(
                        yearLabel,
                        yearValue,
                        onClick = yearValue.extractYear()?.let { { jumpField(SongInfoJump.Year, yearLabel, yearValue) } }
                    )
                ActionMenuIds.SONG_INFO_COMPOSER ->
                    SongInfoRow(composerLabel, composerValue, onClick = {
                        jumpField(SongInfoJump.Composer, composerLabel, composerValue)
                    })
                ActionMenuIds.SONG_INFO_ARRANGER ->
                    SongInfoRow(arrangerLabel, arrangerValue, onClick = {
                        jumpField(SongInfoJump.Arranger, arrangerLabel, arrangerValue)
                    })
                ActionMenuIds.SONG_INFO_LYRICIST ->
                    SongInfoRow(lyricistLabel, lyricistValue, onClick = {
                        jumpField(SongInfoJump.Lyricist, lyricistLabel, lyricistValue)
                    })
                ActionMenuIds.SONG_INFO_PRODUCER ->
                    SongInfoRow(producerLabel, producerValue, onClick = {
                        jumpField(SongInfoJump.Producer, producerLabel, producerValue)
                    })
                ActionMenuIds.SONG_INFO_COPYRIGHT ->
                    SongInfoRow(copyrightLabel, copyrightValue)
                ActionMenuIds.SONG_INFO_LANGUAGE ->
                    SongInfoRow(languageLabel, languageValue)
                ActionMenuIds.SONG_INFO_CUSTOM -> customRows.forEach { (key, value) ->
                    SongInfoRow(customFieldLabelFor(key, customFieldLabels) ?: key, value)
                }
                ActionMenuIds.SONG_INFO_COMMENT ->
                    SongInfoRow(stringResource(R.string.player_detail_comment), tagInfo?.displayComment.orEmpty())
                ActionMenuIds.SONG_INFO_NETEASE -> if (!tagInfo?.neteaseKey.isNullOrBlank()) {
                    SongInfoActionRow(
                        label = stringResource(R.string.song_more_netease_key),
                        value = neteaseInfo?.musicName?.ifBlank { null }
                            ?: neteaseInfo?.musicId?.takeIf { it.isNotBlank() }?.let {
                                context.getString(R.string.song_more_netease_song_id, it)
                            }
                            ?: stringResource(R.string.song_more_view_netease_info),
                        onClick = { showNeteaseKeyInfo = true }
                    )
                }
                ActionMenuIds.SONG_INFO_FORMAT -> SongInfoRow(
                    formatLabelText,
                    audioInfo?.let { detailedAudioInfo(it) }.orEmpty(),
                    onClick = audioInfo?.let { { jumpTo(songInfoJumpRoute(SongInfoJump.Format, song, it)) } }
                )
                ActionMenuIds.SONG_INFO_BITRATE -> SongInfoRow(
                    bitrateLabel,
                    audioInfo?.let { formatBitRate(it.bitRate) }.orEmpty(),
                    onClick = audioInfo?.let { { jumpTo(songInfoJumpRoute(SongInfoJump.Bitrate, song, it)) } }
                )
                ActionMenuIds.SONG_INFO_DURATION ->
                    SongInfoRow(stringResource(R.string.song_more_detail_duration), song.durationText)
                ActionMenuIds.SONG_INFO_PLAY_COUNT ->
                    SongInfoRow(
                        stringResource(R.string.song_more_detail_play_count),
                        (playbackStats?.playCount ?: 0).toString()
                    )
                ActionMenuIds.SONG_INFO_LISTENED ->
                    SongInfoRow(
                        stringResource(R.string.song_more_detail_listened_duration),
                        (playbackStats?.listenedMs ?: 0L).formatPlaybackDuration()
                    )
                ActionMenuIds.SONG_INFO_LAST_PLAYED ->
                    SongInfoRow(
                        stringResource(R.string.song_more_detail_last_played),
                        playbackStats?.lastPlayedAt?.takeIf { it > 0L }?.formatSongDateTime().orEmpty()
                    )
                ActionMenuIds.SONG_INFO_SIZE ->
                    SongInfoRow(stringResource(R.string.song_more_detail_size), formatFileSize(song.fileSize))
                ActionMenuIds.SONG_INFO_MODIFIED ->
                    SongInfoRow(
                        modifiedLabel,
                        displayedModifiedMs.formatSongDateTime(),
                        onClick = {
                            modifiedTimeDraft = displayedModifiedMs.formatSongDateTime().let { androidx.compose.ui.text.input.TextFieldValue(it, androidx.compose.ui.text.TextRange(0, it.length)) }
                            editingModifiedTime = true
                        }
                    )
                ActionMenuIds.SONG_INFO_ADDED ->
                    SongInfoRow(stringResource(R.string.song_more_detail_added_time), song.dateAdded.formatSongDateTime())
                ActionMenuIds.SONG_INFO_FILE_NAME ->
                    SongInfoRow(
                        stringResource(R.string.song_more_detail_file_name),
                        song.fileName.ifBlank { song.path.substringAfterLast('/') }
                    )
                ActionMenuIds.SONG_INFO_PATH ->
                    SongInfoRow(pathLabel, song.path, onClick = { jumpTo(songInfoJumpRoute(SongInfoJump.Path, song)) })
                ActionMenuIds.SONG_INFO_DIRECTORY ->
                    SongInfoRow(directoryLabel, directoryValue, onClick = { jumpTo(songInfoJumpRoute(SongInfoJump.Directory, song)) })
                }
            }
        }
        if (mediaInfoAtEnd && !mediaInfoAtStart) {
            EllaMiuixActionMenuGroup {
                SongMenuItem(stringResource(R.string.song_more_open_media_info), onOpenMediaInfo)
            }
        }
    }
    val modifiedFocusRequester = remember { FocusRequester() }
    val modifiedKeyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(editingModifiedTime) {
        if (editingModifiedTime) {
            delay(180L)
            runCatching { modifiedFocusRequester.requestFocus() }
            modifiedKeyboard?.show()
        }
    }
    EllaMiuixDialog(
        show = editingModifiedTime,
        title = modifiedLabel,
        onDismissRequest = { editingModifiedTime = false }
    ) {
        TextField(
            value = modifiedTimeDraft,
            onValueChange = { modifiedTimeDraft = it },
            label = "yyyy-MM-dd HH:mm:ss",
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(modifiedFocusRequester),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Done
            )
        )
        Spacer(modifier = Modifier.padding(top = 12.dp))
        EllaMiuixDialogActions(
            cancelText = stringResource(R.string.common_cancel),
            confirmText = stringResource(R.string.common_save),
            onCancel = { editingModifiedTime = false },
            onConfirm = {
                val parsed = parseSongDateTime(modifiedTimeDraft.text)
                if (parsed == null) {
                    Toast.makeText(context, context.getString(R.string.song_more_modified_time_invalid), Toast.LENGTH_SHORT).show()
                    return@EllaMiuixDialogActions
                }
                scope.launch {
                    val ok = onUpdateModifiedTime?.invoke(parsed) ?: java.io.File(song.path).setLastModified(parsed)
                    if (ok) {
                        displayedModifiedMs = parsed
                        editingModifiedTime = false
                    } else {
                        Toast.makeText(context, context.getString(R.string.song_more_modified_time_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }
}

internal fun parseSongDateTime(text: String): Long? {
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).parse(text.trim())?.time
    }.getOrNull()
}

@Composable
internal fun SongAiInterpretationSheet(
    song: Song,
    mainViewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val openAiApiKey by settingsManager.openAiApiKey.collectAsState(initial = "")
    val aiFailedText = stringResource(R.string.song_more_ai_failed)
    var requestKey by remember(song.id) { mutableStateOf(0) }
    var isLoading by remember(song.id) { mutableStateOf(false) }
    var resultText by remember(song.id) { mutableStateOf("") }
    var errorText by remember(song.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(song.id, requestKey, openAiApiKey) {
        if (openAiApiKey.isBlank()) {
            Toast.makeText(context, R.string.library_ai_missing_api_key, Toast.LENGTH_SHORT).show()
            onDismiss()
            return@LaunchedEffect
        }
        isLoading = true
        errorText = null
        resultText = ""
        runCatching {
            mainViewModel.interpretSongWithOpenAi(song)
        }.onSuccess {
            resultText = it
        }.onFailure {
            errorText = it.message ?: aiFailedText
        }
        isLoading = false
    }

    EllaMiuixSheetColumn(
        verticalPadding = 8.dp,
        spacing = 10.dp,
        showHandle = false
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            colors = CardDefaults.defaultColors(color = ellaOverlayCardColor())
        ) {
            val displayText = when {
                isLoading -> stringResource(R.string.song_more_loading_ai)
                errorText != null -> errorText.orEmpty()
                resultText.isNotBlank() -> resultText
                else -> ""
            }
            Text(
                text = displayText,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
        }
        if (errorText != null) {
            EllaMiuixActionMenuGroup {
                SongMenuItem(stringResource(R.string.library_retry), onClick = { requestKey++ })
            }
        } else if (resultText.isNotBlank()) {
            EllaMiuixActionMenuGroup {
                SongMenuItem(stringResource(R.string.library_reinterpret), onClick = { requestKey++ })
            }
        }
        EllaMiuixActionMenuGroup {
            SongMenuItem(stringResource(R.string.common_close), onDismiss)
        }
    }
}

private data class SongInfoNamePicker(
    val title: String,
    val names: List<String>,
    val jump: SongInfoJump
)

@Composable
private fun NeteaseKeyEditField(
    label: String,
    value: String,
    original: String,
    singleLine: Boolean = true,
    onValueChange: (String) -> Unit
) {
    var undoValue by remember(original) { mutableStateOf<String?>(null) }
    var redoValue by remember(original) { mutableStateOf<String?>(null) }
    fun change(next: String) {
        if (next == value) return
        undoValue = value
        redoValue = null
        onValueChange(next)
    }
    val showRedo = redoValue != null
    val showUndo = !showRedo && undoValue != null
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            if (showUndo) TextButton(stringResource(R.string.metadata_field_undo), onClick = {
                val restored = undoValue ?: return@TextButton
                redoValue = value
                undoValue = null
                onValueChange(restored)
            }) else if (showRedo) TextButton(stringResource(R.string.metadata_field_redo), onClick = {
                val restored = redoValue ?: return@TextButton
                undoValue = value
                redoValue = null
                onValueChange(restored)
            })
        }
        Box(Modifier.fillMaxWidth()) {
            TextField(
                value,
                ::change,
                label = "",
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 3,
                modifier = Modifier.fillMaxWidth()
            )
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = { change("") },
                    modifier = Modifier.align(if (singleLine) Alignment.CenterEnd else Alignment.TopEnd).padding(end = 2.dp, top = if (singleLine) 0.dp else 4.dp)
                ) {
                    Icon(EllaIcons.Close, stringResource(R.string.common_clear), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun NeteaseKeyEditSheet(
    show: Boolean,
    song: Song,
    info: NeteaseKeyInfo?,
    mainViewModel: MainViewModel,
    onWritePermissionRequired: ((WritePermissionRequiredException, suspend () -> Unit) -> Unit)?,
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!show || info == null || info.decodedJson.isBlank()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val storedKeepModifiedTime by settingsManager.neteaseKeyEditorKeepModifiedTime.collectAsState(initial = false)
    var keepModifiedTimeOverride by remember(info.raw) { mutableStateOf<Boolean?>(null) }
    val keepModifiedTime = keepModifiedTimeOverride ?: storedKeepModifiedTime
    var saving by remember { mutableStateOf(false) }

    var musicId by remember(info.raw) { mutableStateOf(info.musicId) }
    var musicName by remember(info.raw) { mutableStateOf(info.musicName) }
    var translatedNames by remember(info.raw) { mutableStateOf(info.translatedNames.joinToString("\n")) }
    var aliases by remember(info.raw) { mutableStateOf(info.aliases.joinToString("\n")) }
    var artists by remember(info.raw) {
        mutableStateOf(info.artists.ifEmpty { listOf(NeteaseArtist("", "")) })
    }
    var albumName by remember(info.raw) { mutableStateOf(info.albumName) }
    var albumId by remember(info.raw) { mutableStateOf(info.albumId) }
    var mvId by remember(info.raw) { mutableStateOf(info.mvId) }

    fun splitEditedList(value: String): List<String> =
        value.lines().map(String::trim).filter(String::isNotEmpty)

    suspend fun writeEncodedKey(encodedKey: String): Boolean {
        val tags = AudioTagInfo(comment = encodedKey)
        val result = mainViewModel.writeSongMetadata(song, tags)
        if (result.isSuccess) {
            if (keepModifiedTime) mainViewModel.keepSongModifiedTime(song)
            Toast.makeText(context, context.getString(R.string.song_more_metadata_saved), Toast.LENGTH_SHORT).show()
            onSaved()
            onDismiss()
            return true
        }
        val error = result.exceptionOrNull()
        if (error is WritePermissionRequiredException && onWritePermissionRequired != null) {
            onWritePermissionRequired.invoke(error) {
                writeEncodedKey(encodedKey)
            }
        } else {
            Toast.makeText(
                context,
                error?.localizedMessage ?: context.getString(R.string.song_more_metadata_save_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
        return false
    }

    fun performSave() {
        val editedArtists = artists
            .map { it.copy(name = it.name.trim(), id = it.id.trim()) }
            .filter { it.name.isNotBlank() || it.id.isNotBlank() }
        val json = updateNeteaseKeyJson(
            decodedJson = info.decodedJson,
            musicId = musicId,
            musicName = musicName,
            translatedNames = splitEditedList(translatedNames),
            aliases = splitEditedList(aliases),
            artists = editedArtists,
            albumName = albumName,
            albumId = albumId,
            mvId = mvId
        )
        if (json == null) {
            Toast.makeText(context, context.getString(R.string.song_more_metadata_save_failed), Toast.LENGTH_SHORT).show()
            return
        }
        val encodedKey = encodeNeteaseKeyJson(json)
        scope.launch {
            saving = true
            try {
                writeEncodedKey(encodedKey)
            } finally {
                saving = false
            }
        }
    }

    SettingsEditSheet(
        show = true,
        title = stringResource(R.string.song_more_edit_netease_key),
        saveEnabled = !saving,
        onDismissRequest = onDismiss,
        onSave = ::performSave
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.batch_keep_modified_time),
                    modifier = Modifier.weight(1f),
                    color = MiuixTheme.colorScheme.onSurface
                )
                Switch(
                    checked = keepModifiedTime,
                    onCheckedChange = { checked ->
                        keepModifiedTimeOverride = checked
                        scope.launch { settingsManager.setNeteaseKeyEditorKeepModifiedTime(checked) }
                    }
                )
            }
            NeteaseKeyEditField(stringResource(R.string.song_more_netease_music_id), musicId, info.musicId) { musicId = it }
            NeteaseKeyEditField(stringResource(R.string.player_detail_song), musicName, info.musicName) { musicName = it }
            NeteaseKeyEditField(stringResource(R.string.player_detail_translated_name), translatedNames, info.translatedNames.joinToString("\n"), singleLine = false) { translatedNames = it }
            NeteaseKeyEditField(stringResource(R.string.song_more_alias), aliases, info.aliases.joinToString("\n"), singleLine = false) { aliases = it }
            Text(
                text = stringResource(R.string.song_more_netease_values_per_line),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            artists.forEachIndexed { index, artist ->
                Text(
                    text = "${stringResource(R.string.player_detail_artist)}${index + 1}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.primary
                )
                NeteaseKeyEditField(
                    label = "${stringResource(R.string.player_detail_artist)}${index + 1}",
                    value = artist.name,
                    original = info.artists.getOrNull(index)?.name.orEmpty()
                ) { value ->
                    artists = artists.mapIndexed { itemIndex, item -> if (itemIndex == index) item.copy(name = value) else item }
                }
                NeteaseKeyEditField(
                    label = stringResource(R.string.song_more_netease_artist_id).replace(" ID", "") + "${index + 1} ID",
                    value = artist.id,
                    original = info.artists.getOrNull(index)?.id.orEmpty()
                ) { value ->
                    artists = artists.mapIndexed { itemIndex, item -> if (itemIndex == index) item.copy(id = value) else item }
                }
            }
            SongMenuItem(
                title = stringResource(R.string.song_more_netease_add_artist),
                onClick = { artists = artists + NeteaseArtist("", "") }
            )
            NeteaseKeyEditField(stringResource(R.string.player_detail_album), albumName, info.albumName) { albumName = it }
            NeteaseKeyEditField(stringResource(R.string.song_more_netease_album_id), albumId, info.albumId) { albumId = it }
            NeteaseKeyEditField(stringResource(R.string.song_more_netease_mv_id), mvId, info.mvId) { mvId = it }
        }
    }
}

@Composable
internal fun SongInfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    if (value.isBlank()) return
    val context = LocalContext.current
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onClick?.invoke() },
                onLongClick = { copySongInfoValue(context, label, value) }
            ),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SongInfoActionRow(label: String, value: String, onClick: () -> Unit) {
    val context = LocalContext.current
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = { copySongInfoValue(context, label, value) }
            ),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface
        )
    }
}

internal fun copySongInfoValue(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, context.getString(R.string.song_more_copied, label), Toast.LENGTH_SHORT).show()
}

private fun openUrl(context: Context, url: String) {
    if (url.isBlank()) return
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1 -> String.format(Locale.ROOT, "%.2f GB", gb)
        mb >= 1 -> String.format(Locale.ROOT, "%.2f MB", mb)
        else -> String.format(Locale.ROOT, "%.0f KB", kb)
    }
}

private fun Long.formatSongDateTime(): String {
    if (this <= 0L) return ""
    val millis = if (this < 10_000_000_000L) this * 1000L else this
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
}
