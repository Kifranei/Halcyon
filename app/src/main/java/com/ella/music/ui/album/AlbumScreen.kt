package com.ella.music.ui.album

import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.dragSelectList
import com.ella.music.ui.components.dragSelectGrid

import com.ella.music.ui.components.EllaMiuixBottomSheet

import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.ella.music.ui.components.rememberBackgroundBrowseCalculation
import com.ella.music.ui.components.rememberBackgroundBrowseResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.CategoryResumeKeys
import com.ella.music.data.LibraryNormalizer
import com.ella.music.data.model.Album
import com.ella.music.data.model.FAVORITES_PLAYLIST_ID
import com.ella.music.data.model.Song
import com.ella.music.data.model.UserPlaylist
import com.ella.music.data.model.albumIdentityId
import com.ella.music.data.playbackSourcesForSongs
import com.ella.music.ui.LibrarySortUiState
import com.ella.music.ui.components.AlbumCard
import com.ella.music.ui.components.AddToPlaylistSheet
import com.ella.music.ui.components.ConfirmDangerDialog
import com.ella.music.ui.components.CreatePlaylistAndAddSheet
import com.ella.music.ui.components.createPlaylistOrShowDuplicateToast
import com.ella.music.ui.components.EllaCenteredLoadingIndicator
import com.ella.music.ui.components.rememberSongDeleteRequester
import com.ella.music.ui.components.requestPinnedEllaShortcut
import com.ella.music.ui.components.shareLocalSongs
import com.ella.music.ui.navigation.Screen
import com.ella.music.ui.components.EllaSearchBar
import com.ella.music.ui.components.FastIndexBar
import com.ella.music.ui.components.FloatingSelectionControls
import com.ella.music.ui.components.rememberLibrarySelectionState
import com.ella.music.ui.components.LibraryFloatingControlsBottomPadding
import com.ella.music.ui.components.LibraryFloatingControlsEndPadding
import com.ella.music.ui.components.LazyGridScrollIndicator
import com.ella.music.ui.components.rememberSearchGridState
import com.ella.music.ui.components.rememberSettledActiveGridState
import com.ella.music.ui.components.LocalTopBarBlurStyle
import com.ella.music.ui.components.ShuffleAllSummaryButton
import com.ella.music.ui.components.SortSummaryHeader
import com.ella.music.ui.components.sortLabel
import com.ella.music.data.SettingsManager
import com.ella.music.ui.components.SideIndexListEndPadding
import com.ella.music.ui.components.DirectionalSortModeField
import com.ella.music.ui.components.SortDropdownMenu
import com.ella.music.ui.components.directionalSortModeDropdownItems
import com.ella.music.ui.components.ellaPageBackground
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import com.ella.music.ui.components.EllaSmallTopAppBar
import com.ella.music.ui.components.preserveScrollPositionAcrossReorder
import top.yukonga.miuix.kmp.basic.Text
import com.ella.music.ui.components.GlassChevronBackwardIcon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import com.ella.music.ui.components.ellaLayerBackdrop
import com.ella.music.data.LibraryAlbumAggregator

@Composable
fun AlbumScreen(
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    showBackButton: Boolean = true,
    onBack: () -> Unit,
    onAlbumClick: (albumId: Long, anchorAlbumId: Long?, anchorOffset: Int) -> Unit,
    restoreScrollRequest: Int = 0,
    restoreAnchorAlbumId: Long? = null,
    restoreAnchorOffset: Int = 0
) {
    val context = LocalContext.current
    val albums by mainViewModel.albums.collectAsState()
    val songs by mainViewModel.songs.collectAsState()
    val playlists by mainViewModel.playlists.collectAsState()
    val libraryCacheLoaded by mainViewModel.libraryCacheLoaded.collectAsState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    val selection = rememberLibrarySelectionState<Long>()
    var playlistPickerSongs by remember { mutableStateOf<List<Song>?>(null) }
    var batchEditSongs by remember { mutableStateOf<List<Song>?>(null) }
    var createPlaylistSongs by remember { mutableStateOf<List<Song>?>(null) }
    var albumMenuTarget by remember { mutableStateOf<Album?>(null) }
    var pendingDeleteSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var batchAlbumTarget by remember { mutableStateOf<com.ella.music.data.model.Album?>(null) }
    val storedPinnedAlbumKeys by mainViewModel.settingsManager.pinnedKeysFlow("album").collectAsState(initial = null)
    val pinnedAlbumKeys = storedPinnedAlbumKeys.orEmpty()
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    var needsInitialPinnedPosition by rememberSaveable { mutableStateOf(true) }
    var restoredRequest by rememberSaveable { mutableStateOf(0) }
    val requestDeleteSongs = rememberSongDeleteRequester(mainViewModel)
    val sortIndex by mainViewModel.settingsManager.albumListSortIndex.collectAsState(initial = LibrarySortUiState.albumListSortIndex)
    val sortMode = AlbumSortMode.entries.getOrElse(sortIndex) { AlbumSortMode.Name }
    val detailSongSortIndex by mainViewModel.settingsManager.albumDetailSongSortIndex.collectAsState(initial = LibrarySortUiState.albumDetailSongSortIndex)
    val detailSongSortMode = AlbumDetailSongSortMode.entries.getOrElse(detailSongSortIndex) { AlbumDetailSongSortMode.Track }
    val gridColumns by mainViewModel.settingsManager.categoryGridColumns.collectAsState(initial = 2)
    val configuration = LocalConfiguration.current
    val safeGridColumns = if (configuration.smallestScreenWidthDp >= 600) {
        gridColumns.coerceIn(5, 8)
    } else {
        gridColumns.coerceIn(1, 4)
    }
    val scope = rememberCoroutineScope()
    var scrollToTopRequest by remember { mutableStateOf(0) }
    val gridCoversEnabled = true
    val albumDurationResult by rememberBackgroundBrowseResult(emptyMap<Long, Long>(), songs) {
        LibraryAlbumAggregator.durationsByAlbumIdentity(songs)
    }
    val albumDurations = albumDurationResult.value
    val durationSort = sortMode == AlbumSortMode.Duration || sortMode == AlbumSortMode.DurationAsc
    val sortDurations = if (durationSort) albumDurations else emptyMap()
    val representativeSongsByAlbumId by rememberBackgroundBrowseCalculation(emptyMap<Long, Song>(), songs) {
        LibraryAlbumAggregator.representativeSongsByAlbumIdentity(songs)
    }

    val filteredAlbums = remember(albums, searchQuery) {
        if (searchQuery.isBlank()) {
            albums
        } else {
            albums.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                    it.artist.contains(searchQuery, ignoreCase = true)
            }
        }
    }
    val sortedAlbumResult by rememberBackgroundBrowseResult(emptyList<Album>(), filteredAlbums, sortMode, sortDurations) {
        val sorted = when (sortMode) {
            AlbumSortMode.Name -> filteredAlbums.sortedBy { it.name.musicSortKey() }
            AlbumSortMode.NameDesc -> filteredAlbums.sortedByDescending { it.name.musicSortKey() }
            AlbumSortMode.Artist -> filteredAlbums.sortedWith(
                compareBy<Album> { !LibraryNormalizer.isUsableArtistText(it.albumArtist) }
                    .thenBy { it.albumArtist.musicSortKey() }
                    .thenBy { it.name.musicSortKey() }
            )
            AlbumSortMode.ArtistDesc -> filteredAlbums.sortedWith(
                compareBy<Album> { !LibraryNormalizer.isUsableArtistText(it.albumArtist) }
                    .thenByDescending { it.albumArtist.musicSortKey() }
                    .thenBy { it.name.musicSortKey() }
            )
            AlbumSortMode.SongCount -> filteredAlbums.sortedByDescending { it.songCount }
            AlbumSortMode.SongCountAsc -> filteredAlbums.sortedBy { it.songCount }
            AlbumSortMode.Duration -> filteredAlbums.sortedByDescending { sortDurations[it.id] ?: 0L }
            AlbumSortMode.DurationAsc -> filteredAlbums.sortedBy { sortDurations[it.id] ?: 0L }
            AlbumSortMode.YearAsc -> filteredAlbums.sortedWith(compareBy<Album> { it.releaseDateSortKey <= 0 }.thenBy { it.releaseDateSortKey }.thenBy { it.name.musicSortKey() })
            AlbumSortMode.YearDesc -> filteredAlbums.sortedWith(compareBy<Album> { it.releaseDateSortKey <= 0 }.thenByDescending { it.releaseDateSortKey }.thenByDescending { it.name.musicSortKey() })
        }
        sorted
    }

    val sortedAlbums = remember(sortedAlbumResult.value, pinnedAlbumKeys) {
        val sorted = sortedAlbumResult.value
        val pinnedRank = pinnedAlbumKeys.withIndex().associate { it.value to it.index }
        val pinned = sorted.filter { it.id.toString() in pinnedRank }
            .sortedBy { pinnedRank[it.id.toString()] }
        pinned + sorted.filterNot { it.id.toString() in pinnedRank }
    }
    val albumOrderReady = storedPinnedAlbumKeys != null &&
        (!durationSort || albumDurationResult.isReadyFor(songs)) &&
        sortedAlbumResult.isReadyFor(filteredAlbums, sortMode, sortDurations)
    fun selectedAlbumSongs(): List<Song> {
        if (selection.selectedIds.isEmpty()) return emptyList()
        return songs.filter { song -> song.albumIdentityId() in selection.selectedIds }.distinctBy { it.id }
    }
    fun selectedAlbumSongSources(): Map<String, String> =
        playbackSourcesForSongs(
            selection.selectedIds.map { albumId ->
                CategoryResumeKeys.album(albumId) to songs.filter { it.albumIdentityId() == albumId }
            }
        )
    fun visibleAlbumSongSources(): Map<String, String> =
        playbackSourcesForSongs(
            sortedAlbums.map { album ->
                CategoryResumeKeys.album(album.id) to songs.filter { it.albumIdentityId() == album.id }
            }
        )
    val sortedAlbumIds = remember(sortedAlbums) {
        sortedAlbums.map { it.id }
    }
    val albumIndexById = remember(sortedAlbums) {
        buildMap {
            sortedAlbums.forEachIndexed { index, album -> put(album.id, index) }
        }
    }
    val selectedVisibleAlbumCount = remember(selection.selectedIds, sortedAlbums) {
        sortedAlbums.count { it.id in selection.selectedIds }
    }
    val rangeSelectionAvailable = remember(selection.selectedIds, selection.rangeAnchorId, selection.rangeTargetId, albumIndexById) {
        selection.isRangeSelectionAvailable(albumIndexById)
    }
    val randomAlbumSongs by rememberBackgroundBrowseCalculation(emptyList<Song>(), sortedAlbums, songs) {
        val visibleAlbumIds = sortedAlbums.mapTo(mutableSetOf()) { it.id }
        songs.filter { it.albumIdentityId() in visibleAlbumIds }.distinctBy { it.id }
    }

    BackHandler(enabled = selection.selectionMode || searchExpanded || sortExpanded) {
        when {
            selection.selectionMode -> selection.finishSelectionMode()
            searchExpanded -> {
                searchExpanded = false
                searchQuery = ""
            }
            sortExpanded -> sortExpanded = false
        }
    }
    LaunchedEffect(selection.selectionMode, sortedAlbums) {
        if (!selection.selectionMode) return@LaunchedEffect
        val visibleIds = sortedAlbums.mapTo(mutableSetOf()) { it.id }
        selection.selectedIds = selection.selectedIds.filterTo(mutableSetOf()) { it in visibleIds }
        if (selection.rangeAnchorId !in visibleIds) selection.rangeAnchorId = null
        if (selection.rangeTargetId !in visibleIds) selection.rangeTargetId = null
    }

    val pageBackground = ellaPageBackground()
    // #784: with the flat top bar the old fixed summary row returns and the count leaves the title.
    val topBarBlurOff = LocalTopBarBlurStyle.current == SettingsManager.TOP_BAR_BLUR_OFF
    val albumBackdrop = rememberLayerBackdrop()
    Scaffold(
        containerColor = pageBackground,
        topBar = {
            EllaSmallTopAppBar(
                backdrop = albumBackdrop,
                enableProgressiveBlur = true,
                title = if (selection.selectionMode) {
                    stringResource(R.string.library_selected_fraction, selection.selectedIds.size, sortedAlbums.size)
                } else if (topBarBlurOff) {
                    stringResource(R.string.tab_album)
                } else {
                    "${stringResource(R.string.tab_album)} (${sortedAlbums.size})"
                },
                color = pageBackground,
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = GlassChevronBackwardIcon,
                                contentDescription = stringResource(R.string.common_back),
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                },
                titleStartPadding = if (showBackButton || selection.selectionMode) 64.dp else 20.dp,
                titleEndPadding = if (selection.selectionMode) 328.dp else 128.dp,
                onDoubleTapTitle = { scrollToTopRequest++ },
                actions = {
                    if (selection.selectionMode) {
                        IconButton(onClick = {
                            val keys = selection.selectedIdsInSelectionOrder().map(Long::toString)
                            if (keys.isNotEmpty()) {
                                scope.launch { mainViewModel.settingsManager.pinKeysInOrder("album", keys) }
                                selection.finishSelectionMode()
                            }
                        }) {
                            Icon(
                                imageVector = EllaIcons.Pin,
                                contentDescription = stringResource(R.string.common_pin_to_top),
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        com.ella.music.ui.components.SelectionBatchEditButton(onClick = {
                            val selectedSongs = selectedAlbumSongs()
                            if (selectedSongs.isNotEmpty()) batchEditSongs = selectedSongs
                        })
                        IconButton(onClick = {
                            val selectedSongs = selectedAlbumSongs()
                            if (selectedSongs.isNotEmpty()) {
                                playerViewModel.playNext(selectedSongs, selectedAlbumSongSources())
                                selection.finishSelectionMode()
                            }
                        }) {
                            com.ella.music.ui.components.PlayNextActionIcon(
                                contentDescription = stringResource(R.string.song_more_play_next),
                                tint = MiuixTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val selectedSongs = selectedAlbumSongs()
                            if (selectedSongs.isNotEmpty()) playlistPickerSongs = selectedSongs
                        }) {
                            com.ella.music.ui.components.AddToPlaylistActionIcon(
                                contentDescription = stringResource(R.string.player_add_to_playlist),
                                tint = MiuixTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val selectedSongs = selectedAlbumSongs()
                            if (selectedSongs.isNotEmpty()) pendingDeleteSongs = selectedSongs
                        }) {
                            Icon(
                                imageVector = EllaIcons.Delete,
                                contentDescription = stringResource(R.string.common_delete),
                                tint = androidx.compose.ui.graphics.Color(0xFFE5484D),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    } else {
                    if (!topBarBlurOff && randomAlbumSongs.isNotEmpty()) {
                        IconButton(onClick = {
                            playerViewModel.setShuffledPlaylist(
                                randomAlbumSongs,
                                0,
                                songSources = visibleAlbumSongSources()
                            )
                        }) {
                            Icon(
                                imageVector = com.ella.music.ui.home.HomeDailyShuffleIcon,
                                contentDescription = stringResource(R.string.shuffle),
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    IconButton(onClick = {
                        selection.selectionMode = true
                        selection.selectedIds = emptySet()
                        selection.rangeAnchorId = null
                        selection.rangeTargetId = null
                    }) {
                        Icon(
                            imageVector = EllaIcons.SelectAll,
                            contentDescription = stringResource(R.string.common_multi_select),
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    IconButton(onClick = { searchExpanded = !searchExpanded }) {
                        Icon(
                            imageVector = EllaIcons.Search,
                            contentDescription = stringResource(R.string.common_search),
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    SortDropdownMenu(
                        items = directionalSortModeDropdownItems(
                            fields = listOf(
                                DirectionalSortModeField(
                                    text = stringResource(R.string.album_sort_name),
                                    ascendingMode = AlbumSortMode.Name,
                                    descendingMode = AlbumSortMode.NameDesc
                                ),
                                DirectionalSortModeField(
                                    text = stringResource(R.string.album_sort_artist),
                                    ascendingMode = AlbumSortMode.Artist,
                                    descendingMode = AlbumSortMode.ArtistDesc
                                ),
                                DirectionalSortModeField(
                                    text = stringResource(R.string.playlist_sort_song_count),
                                    ascendingMode = AlbumSortMode.SongCountAsc,
                                    descendingMode = AlbumSortMode.SongCount
                                ),
                                DirectionalSortModeField(
                                    text = stringResource(R.string.playlist_song_sort_duration),
                                    ascendingMode = AlbumSortMode.DurationAsc,
                                    descendingMode = AlbumSortMode.Duration
                                ),
                                DirectionalSortModeField(
                                    text = stringResource(R.string.playlist_song_sort_year),
                                    ascendingMode = AlbumSortMode.YearAsc,
                                    descendingMode = AlbumSortMode.YearDesc
                                )
                            ),
                            selectedMode = sortMode,
                            onSelect = { mode ->
                                LibrarySortUiState.albumListSortIndex = mode.ordinal
                                scope.launch { mainViewModel.settingsManager.setAlbumListSortIndex(mode.ordinal) }
                            }
                        )
                    )
                    }
                },
                bottomContent = {
                    if (topBarBlurOff) {
                        SortSummaryHeader(
                            text = stringResource(
                                R.string.album_list_summary,
                                sortedAlbums.size,
                                sortLabel(sortMode.labelRes, sortMode.isDescending())
                            ),
                            leadingContent = {
                                ShuffleAllSummaryButton(
                                    visible = !selection.selectionMode && randomAlbumSongs.isNotEmpty(),
                                    onClick = {
                                        playerViewModel.setShuffledPlaylist(
                                            randomAlbumSongs,
                                            0,
                                            songSources = visibleAlbumSongSources()
                                        )
                                    }
                                )
                            }
                        )
                    }
                    if (searchExpanded) {
                        EllaSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onSearch = { searchExpanded = false },
                            placeholder = stringResource(R.string.album_search_placeholder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .ellaLayerBackdrop(albumBackdrop)
                .background(pageBackground)
        ) {
        if (albums.isEmpty() && !libraryCacheLoaded) {
            EllaCenteredLoadingIndicator(modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()))
        } else if (albums.isNotEmpty() && !albumOrderReady) {
            EllaCenteredLoadingIndicator(modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()))
        } else if (albums.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.album_empty),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        } else {
            // #777: expanded search gets its own scroll container — a "search page" inside
            // the screen — so result scrolling can never overwrite the page position.
            val searchGridState = rememberSearchGridState(searchExpanded, searchQuery)
            val activeGridState = rememberSettledActiveGridState(searchExpanded, searchGridState, gridState, sortedAlbums.size)
            var fastScrollJob by remember { mutableStateOf<Job?>(null) }
            LaunchedEffect(scrollToTopRequest) {
                if (scrollToTopRequest > 0) activeGridState.animateScrollToItem(0)
            }
            // Restoration is applied only to a result calculated from the final pin/sort inputs.
            // requestScrollToItem also disables lazy key anchoring for the next remeasure.
            LaunchedEffect(restoreScrollRequest, restoreAnchorAlbumId, restoreAnchorOffset, sortedAlbums) {
                val target = albumGridScrollTarget(
                    orderingReady = albumOrderReady,
                    albumIds = sortedAlbumIds,
                    request = restoreScrollRequest,
                    restoredRequest = restoredRequest,
                    anchorId = restoreAnchorAlbumId,
                    anchorOffset = restoreAnchorOffset,
                    needsInitialPosition = needsInitialPinnedPosition
                ) ?: return@LaunchedEffect
                gridState.requestScrollToItem(target.index, target.offset)
                restoredRequest = target.restoredRequest
                needsInitialPinnedPosition = false
            }
            val fastIndexLetters = remember(sortedAlbums, sortMode) {
                sortedAlbums.map { it.indexLetter(sortMode) }
            }
            val fastIndexTargets = remember(fastIndexLetters) {
                buildMap {
                    fastIndexLetters.forEachIndexed { index, letter -> putIfAbsent(letter, index) }
                }
            }
            val showAlbumSideIndex = sortedAlbums.size > 30

            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(safeGridColumns),
                        state = activeGridState,
                        modifier = Modifier.fillMaxSize().dragSelectGrid(activeGridState, selection, sortedAlbumIds),
                        contentPadding = PaddingValues(
                            top = paddingValues.calculateTopPadding() + 8.dp,
                            end = if (showAlbumSideIndex) SideIndexListEndPadding else 0.dp,
                            bottom = 160.dp
                        )
                    ) {
                        items(
                            items = sortedAlbums,
                            key = { it.id }
                        ) { album ->
                            val representativeSong = representativeSongsByAlbumId[album.id]
                            val albumArtUri = remember(gridCoversEnabled, album.artAlbumId) {
                                album.artAlbumId
                                    .takeIf { gridCoversEnabled && it > 0L }
                                    ?.let(mainViewModel::getAlbumArtUri)
                            }
                            val selected = album.id in selection.selectedIds
                            AlbumCard(
                                album = album,
                                albumArtUri = albumArtUri,
                                representativeSong = representativeSong,
                                loadCoverArt = mainViewModel::getAlbumCoverArtBitmap,
                                summary = album.summaryForSort(context, sortMode, albumDurations[album.id] ?: 0L),
                                selectionMode = selection.selectionMode,
                                selected = selected,
                                isPinned = album.id.toString() in pinnedAlbumKeys,
                                onClick = {
                                    if (selection.selectionMode) {
                                        selection.toggleSelection(album.id)
                                    } else {
                                        onAlbumClick(
                                            album.id,
                                            gridState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.index == gridState.firstVisibleItemIndex }?.key as? Long
                                                ?: sortedAlbums.getOrNull(gridState.firstVisibleItemIndex)?.id,
                                            gridState.firstVisibleItemScrollOffset
                                        )
                                    }
                                },
                                onLongClick = {
                                    if (selection.selectionMode) {
                                        selection.toggleSelection(album.id)
                                        return@AlbumCard
                                    }
                                    albumMenuTarget = album
                                }
                            )
                        }
                    }
                }

                if (
                    sortMode in setOf(
                        AlbumSortMode.Name,
                        AlbumSortMode.NameDesc,
                        AlbumSortMode.Artist,
                        AlbumSortMode.ArtistDesc
                    ) && showAlbumSideIndex
                ) {
                    FastIndexBar(
                        letters = fastIndexLetters,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .padding(top = paddingValues.calculateTopPadding(), end = 2.dp),
                        onLetterClick = { letter ->
                            val index = fastIndexTargets[letter]
                            if (index != null) {
                                fastScrollJob?.cancel()
                                fastScrollJob = scope.launch { activeGridState.scrollToItem(index) }
                            }
                        }
                    )
                } else if (showAlbumSideIndex) {
                    LazyGridScrollIndicator(
                        state = activeGridState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight().padding(top = paddingValues.calculateTopPadding())
                    )
                }
                FloatingSelectionControls(
                    visible = selection.selectionMode && sortedAlbums.isNotEmpty(),
                    rangeEnabled = rangeSelectionAvailable,
                    allSelected = sortedAlbums.isNotEmpty() && selectedVisibleAlbumCount == sortedAlbums.size,
                    onRangeSelect = { selection.applyRangeSelection(sortedAlbumIds, albumIndexById) },
                    onSelectAll = { selection.toggleSelectAll(sortedAlbumIds) },
                    onInvertSelection = { selection.invertSelection(sortedAlbumIds) },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = LibraryFloatingControlsEndPadding, bottom = LibraryFloatingControlsBottomPadding)
                )
            }
        }
        }
    }

    com.ella.music.ui.category.SongBatchEditSheetHost(batchEditSongs, mainViewModel) { batchEditSongs = null }
    playlistPickerSongs?.let { songsToAdd ->
        EllaMiuixBottomSheet(
            show = true,
            enableNestedScroll = false,
            title = stringResource(R.string.player_add_to_playlist),
            onDismissRequest = { playlistPickerSongs = null }
        ) {
            AddToPlaylistSheet(
                playlists = playlists.sortedWith(
                    compareByDescending<UserPlaylist> { it.id == FAVORITES_PLAYLIST_ID }
                        .thenByDescending { it.createdAt }
                ),
                songsToAdd = songsToAdd,
                songCount = songsToAdd.size,
                onDismiss = { playlistPickerSongs = null },
                onCreatePlaylist = {
                    createPlaylistSongs = songsToAdd
                    playlistPickerSongs = null
                },
                onPlaylistsConfirm = { selectedPlaylists, appendToEnd ->
                    selectedPlaylists.forEach { playlist ->
                        mainViewModel.addSongsToPlaylist(playlist.id, songsToAdd, appendToEnd)
                    }
                    playlistPickerSongs = null
                    selection.finishSelectionMode()
                }
            )
        }
    }

    createPlaylistSongs?.let { songsToAdd ->
        CreatePlaylistAndAddSheet(
            onDismiss = { createPlaylistSongs = null },
            onCreate = { playlistName ->
                mainViewModel.createPlaylistOrShowDuplicateToast(context, playlistName) { playlist ->
                    mainViewModel.addSongsToPlaylist(playlist.id, songsToAdd)
                    createPlaylistSongs = null
                    selection.finishSelectionMode()
                }
            }
        )
    }

    albumMenuTarget?.let { album ->
        val albumKey = album.id.toString()
        val isPinned = albumKey in pinnedAlbumKeys
        com.ella.music.ui.components.LibraryEntityActionSheet(
            show = true,
            title = stringResource(R.string.player_more_actions),
            onDismissRequest = { albumMenuTarget = null },
            actions = listOf(
                com.ella.music.ui.components.LibraryEntityActions.pin(isPinned = isPinned) {
                    scope.launch {
                        if (isPinned) {
                            gridState.preserveScrollPositionAcrossReorder {
                                mainViewModel.settingsManager.setPinned("album", albumKey, false)
                            }
                        } else {
                            mainViewModel.settingsManager.setPinned("album", albumKey, true)
                        }
                    }
                    albumMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.share {
                    shareLocalSongs(context, mainViewModel.getSongsForAlbum(album.id))
                    albumMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.addToPlaylist {
                    playlistPickerSongs = mainViewModel.getSongsForAlbum(album.id).sortedForAlbumDetail(detailSongSortMode)
                    albumMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.addToQueue {
                    playerViewModel.addToPlaylist(mainViewModel.getSongsForAlbum(album.id).sortedForAlbumDetail(detailSongSortMode))
                    Toast.makeText(context, context.getString(R.string.song_more_added_to_queue), Toast.LENGTH_SHORT).show()
                    albumMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.playNext {
                    playerViewModel.playNext(mainViewModel.getSongsForAlbum(album.id).sortedForAlbumDetail(detailSongSortMode))
                    Toast.makeText(context, context.getString(R.string.song_more_added_to_play_next), Toast.LENGTH_SHORT).show()
                    albumMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.desktopShortcut {
                    val ok = requestPinnedEllaShortcut(
                        context = context,
                        id = "album_${album.id}",
                        label = album.name,
                        route = Screen.AlbumDetail.createRoute(album.id)
                    )
                    Toast.makeText(
                        context,
                        if (ok) context.getString(R.string.playlist_shortcut_requested, album.name) else context.getString(R.string.playlist_shortcut_unsupported),
                        Toast.LENGTH_SHORT
                    ).show()
                    albumMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityAction(
                    title = stringResource(R.string.category_batch_edit),
                    icon = com.ella.music.ui.components.ActionMenuCommonIcons.edit,
                    onClick = { batchAlbumTarget = album; albumMenuTarget = null }
                ),
                com.ella.music.ui.components.LibraryEntityActions.deletePermanently {
                    pendingDeleteSongs = mainViewModel.getSongsForAlbum(album.id)
                    albumMenuTarget = null
                }
            )
        )
    }

    batchAlbumTarget?.let { batchAlbum ->
        com.ella.music.ui.category.BatchTagEditSheet(
            type = "album",
            category = batchAlbum.name,
            songs = remember(batchAlbum.id) { mainViewModel.getSongsForAlbum(batchAlbum.id) },
            specs = com.ella.music.ui.category.ALBUM_BATCH_FIELD_SPECS,
            mainViewModel = mainViewModel,
            onDismiss = { batchAlbumTarget = null }
        )
    }

    if (pendingDeleteSongs.isNotEmpty()) {
        ConfirmDangerDialog(
            show = true,
            title = stringResource(R.string.song_more_delete_song_title),
            message = stringResource(R.string.library_delete_selected_message, pendingDeleteSongs.size),
            confirmText = stringResource(R.string.song_more_delete_permanently),
            onDismiss = { pendingDeleteSongs = emptyList() },
            onConfirm = {
                requestDeleteSongs(pendingDeleteSongs)
                pendingDeleteSongs = emptyList()
            }
        )
    }
}
