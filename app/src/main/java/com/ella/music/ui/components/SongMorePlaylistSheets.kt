package com.ella.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import com.ella.music.data.model.UserPlaylist
import com.ella.music.data.model.Song
import com.ella.music.data.model.playlistIdentityKey
import com.ella.music.data.repository.mediaStoreAlbumArtUri
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AddToPlaylistSheet(
    playlists: List<UserPlaylist>,
    songsToAdd: List<Song> = emptyList(),
    songCount: Int? = null,
    onDismiss: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onPlaylistsConfirm: (List<UserPlaylist>, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val savedAppendToEnd by settingsManager.addToPlaylistAppendToEnd.collectAsState(initial = false)
    val playlistCustomOrderIds by settingsManager.playlistCustomOrder.collectAsState(initial = emptyList())
    // Server playlists are shown as read-only snapshots. Keep this picker limited to writable
    // local playlists so a tap never looks successful while changing nothing remotely.
    val writablePlaylists = remember(playlists) { playlists.filter { !it.isRemote || it.remoteWritable } }
    var selectedIds by remember(writablePlaylists) { mutableStateOf(emptySet<String>()) }
    var query by remember { mutableStateOf("") }
    var multiSelect by remember { mutableStateOf(false) }
    var appendToEnd by remember(savedAppendToEnd) { mutableStateOf(savedAppendToEnd) }
    var sortMode by remember { mutableStateOf(AddPlaylistSortMode.Custom) }
    val sortedPlaylists = remember(writablePlaylists, playlistCustomOrderIds, sortMode) {
        writablePlaylists.sortedForAddToPlaylist(
            mode = sortMode,
            customOrderIds = playlistCustomOrderIds
        )
    }
    val visiblePlaylists = remember(sortedPlaylists, query) {
        query.trim().takeIf { it.isNotBlank() }?.let { q ->
            sortedPlaylists.filter { it.name.contains(q, ignoreCase = true) }
        } ?: sortedPlaylists
    }
    val selectedPlaylists = writablePlaylists.filter { it.id in selectedIds }
    val targetSongKeys = remember(songsToAdd) { songsToAdd.mapTo(mutableSetOf()) { it.playlistIdentityKey() } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .heightIn(max = 560.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        songCount?.let { count ->
            Text(
                text = stringResource(R.string.library_selected_count, count),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        EllaSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(R.string.common_search),
            onSearch = {},
            autoFocus = false,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f)) {
                SortDropdownMenuContent(
                    items = directionalSortModeDropdownItems(
                        fields = listOf(
                            DirectionalSortModeField(
                                text = stringResource(R.string.playlist_sort_custom),
                                ascendingMode = AddPlaylistSortMode.Custom,
                                descendingMode = AddPlaylistSortMode.CustomDesc
                            ),
                            DirectionalSortModeField(
                                text = stringResource(R.string.playlist_sort_updated_at),
                                ascendingMode = AddPlaylistSortMode.UpdatedAtAsc,
                                descendingMode = AddPlaylistSortMode.UpdatedAt
                            ),
                            DirectionalSortModeField(
                                text = stringResource(R.string.playlist_sort_created_at),
                                ascendingMode = AddPlaylistSortMode.CreatedAtAsc,
                                descendingMode = AddPlaylistSortMode.CreatedAt
                            ),
                            DirectionalSortModeField(
                                text = stringResource(R.string.playlist_sort_name),
                                ascendingMode = AddPlaylistSortMode.Name,
                                descendingMode = AddPlaylistSortMode.NameDesc
                            ),
                            DirectionalSortModeField(
                                text = stringResource(R.string.playlist_sort_song_count),
                                ascendingMode = AddPlaylistSortMode.SongCountAsc,
                                descendingMode = AddPlaylistSortMode.SongCount
                            ),
                            DirectionalSortModeField(
                                text = stringResource(R.string.playlist_sort_duration),
                                ascendingMode = AddPlaylistSortMode.DurationAsc,
                                descendingMode = AddPlaylistSortMode.Duration
                            )
                        ),
                        selectedMode = sortMode,
                        onSelect = { sortMode = it }
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(999.dp))
                            .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f))
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.common_sort) + ": " + stringResource(sortMode.labelRes),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            AddPlaylistChip(
                text = if (appendToEnd) stringResource(R.string.song_more_add_position_end) else stringResource(R.string.song_more_add_position_start),
                onClick = {
                    appendToEnd = !appendToEnd
                    scope.launch { settingsManager.setAddToPlaylistAppendToEnd(appendToEnd) }
                },
                modifier = Modifier.weight(1f)
            )
            AddPlaylistChip(
                text = stringResource(R.string.common_multi_select),
                selected = multiSelect,
                onClick = {
                    multiSelect = !multiSelect
                    if (!multiSelect) selectedIds = emptySet()
                },
                modifier = Modifier.weight(1f)
            )
        }
        EllaMiuixActionMenuGroup {
            EllaMiuixMenuItem(
                text = stringResource(R.string.song_more_create_playlist),
                icon = ActionMenuCommonIcons.add,
                onClick = onCreatePlaylist
            )
        }
        if (writablePlaylists.isEmpty()) {
            Text(
                text = stringResource(R.string.song_more_no_custom_playlists),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 18.dp)
            )
        } else {
            val dragState = androidx.compose.foundation.lazy.rememberLazyListState()
            val selectableIds = remember(visiblePlaylists, targetSongKeys) {
                visiblePlaylists.filterNot { playlist -> targetSongKeys.isNotEmpty() && targetSongKeys.all { key -> playlist.songs.any { it.key == key } } }.map { it.id }
            }
            if (multiSelect) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                InvertSelectionButton({ selectedIds = invertedSelection(selectableIds, selectedIds) })
            }
            LazyColumn(
                state = dragState,
                modifier = Modifier.dragSelectList(dragState, multiSelect, selectableIds, selectedIds, onSelectionChange = { selectedIds = it })
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visiblePlaylists, key = { it.id }) { playlist ->
                    val selected = playlist.id in selectedIds
                    val alreadyContainsAll = targetSongKeys.isNotEmpty() &&
                        targetSongKeys.all { targetKey -> playlist.songs.any { it.key == targetKey } }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.defaultColors(color = ellaOverlayCardColor()),
                        cornerRadius = 14.dp
                    ) {
                        AddToPlaylistRow(
                            playlist = playlist,
                            selected = selected,
                            enabled = !alreadyContainsAll,
                            onClick = {
                                if (multiSelect) {
                                    selectedIds = if (selected) {
                                        selectedIds - playlist.id
                                    } else {
                                        selectedIds + playlist.id
                                    }
                                } else {
                                    onPlaylistsConfirm(listOf(playlist), appendToEnd)
                                }
                            }
                        )
                    }
                }
            }
        }
        EllaMiuixActionRow(
            actions = if (multiSelect) {
                listOf(
                    EllaMiuixAction(text = stringResource(R.string.common_cancel), onClick = onDismiss),
                    EllaMiuixAction(
                        text = stringResource(R.string.song_more_done_selected, selectedIds.size),
                        onClick = {
                            if (selectedPlaylists.isNotEmpty()) {
                                onPlaylistsConfirm(selectedPlaylists, appendToEnd)
                            }
                        },
                        primary = true
                    )
                )
            } else {
                listOf(
                    EllaMiuixAction(text = stringResource(R.string.common_cancel), onClick = onDismiss)
                )
            }
        )
    }
}

@Composable
private fun AddToPlaylistRow(
    playlist: UserPlaylist,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val coverModel = remember(playlist.id, playlist.songs) { playlist.coverModel() }
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)),
        onClick = onClick,
        enabled = enabled,
        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
        startAction = {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center
            ) {
            if (coverModel != null) {
                SafeCoverImage(
                    model = coverModel,
                    contentDescription = null,
                    modifier = Modifier.size(42.dp),
                    contentScale = ContentScale.Crop,
                    sizePx = 128,
                    showDefaultPlaceholder = false
                )
            } else {
                DefaultAlbumCover(modifier = Modifier.size(42.dp))
            }
            }
        },
        endActions = {
            if (selected) {
                Icon(
                    imageVector = EllaIcons.Ok,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    ) {
            Text(
                text = playlist.name,
                style = MiuixTheme.textStyles.body1,
                color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.song_count, playlist.songs.size),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 1f else 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
    }
}

private fun UserPlaylist.coverModel(): Any? {
    val song = songs.firstOrNull() ?: return null
    return song.coverUrl.takeIf { it.isNotBlank() }
        ?: mediaStoreAlbumArtUri(song.albumId)
}

@Composable
private fun AddPlaylistChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        minWidth = 0.dp,
        minHeight = 40.dp,
        cornerRadius = 999.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
        colors = ButtonDefaults.buttonColors(
            color = if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.16f)
            else MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
            contentColor = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
        )
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ArtistPickerContent(
    artists: List<String>,
    mainViewModel: com.ella.music.viewmodel.MainViewModel,
    onArtistSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    SongSheetColumn {
        ArtistPickerRows(
            artists = artists,
            mainViewModel = mainViewModel,
            onArtistSelected = onArtistSelected
        )
        BasicComponent(
            title = stringResource(R.string.common_cancel),
            onClick = onDismiss
        )
    }
}

@Composable
fun CreatePlaylistAndAddSheet(
    onDismiss: () -> Unit,
    songCount: Int? = null,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    EllaMiuixDialog(
        show = true,
        title = stringResource(R.string.playlist_create_title),
        onDismissRequest = onDismiss
    ) {
        val focusRequester = remember { FocusRequester() }
        val keyboardController = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            delay(180L)
            if (focusRequester.requestFocus()) keyboardController?.show()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (songCount != null) {
                Text(
                    text = stringResource(R.string.library_create_playlist_add_count, songCount),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            TextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.playlist_name_label),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = stringResource(R.string.common_create),
                onCancel = onDismiss,
                onConfirm = { onCreate(name) }
            )
        }
    }
}
