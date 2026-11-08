package com.ella.music.ui.artist

import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.dragSelectList
import com.ella.music.ui.components.rememberSettledActiveListState
import com.ella.music.ui.components.dragSelectGrid

import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.folder.musicSortKey

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import com.ella.music.ui.components.rememberBackgroundBrowseCalculation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.CategoryResumeKeys
import com.ella.music.data.model.Album
import com.ella.music.data.model.Artist
import com.ella.music.data.model.FAVORITES_PLAYLIST_ID
import com.ella.music.data.model.Song
import com.ella.music.data.model.UserPlaylist
import com.ella.music.data.model.albumIdentityId
import com.ella.music.data.playbackSourcesForSongs
import com.ella.music.data.artistNamesForSong
import com.ella.music.data.splitArtistNames
import com.ella.music.data.tagIdentityKey
import com.ella.music.ui.LibrarySortUiState
import com.ella.music.ui.components.AddToPlaylistSheet
import com.ella.music.ui.components.ConfirmDangerDialog
import com.ella.music.ui.components.CreatePlaylistAndAddSheet
import com.ella.music.ui.components.createPlaylistOrShowDuplicateToast
import com.ella.music.ui.components.EllaCenteredLoadingIndicator
import com.ella.music.ui.components.rememberSongDeleteRequester
import com.ella.music.ui.components.requestPinnedEllaShortcut
import com.ella.music.ui.components.preserveScrollPositionAcrossReorder
import com.ella.music.ui.components.shareLocalSongs
import com.ella.music.ui.navigation.Screen
import com.ella.music.ui.components.EllaSearchBar
import com.ella.music.ui.components.FastIndexBar
import com.ella.music.ui.components.FloatingSelectionControls
import com.ella.music.ui.components.rememberLibrarySelectionState
import com.ella.music.ui.components.LibraryFloatingControlsBottomPadding
import com.ella.music.ui.components.LibraryFloatingControlsEndPadding
import com.ella.music.ui.components.LazyListScrollIndicator
import com.ella.music.ui.components.LocalTopBarBlurStyle
import com.ella.music.ui.components.ShuffleAllSummaryButton
import com.ella.music.ui.components.SortSummaryHeader
import com.ella.music.ui.components.sortLabel
import com.ella.music.data.SettingsManager
import com.ella.music.ui.components.SideIndexListEndPadding
import com.ella.music.ui.components.ScrollIndicatorListEndPadding
import com.ella.music.ui.components.DirectionalSortModeField
import com.ella.music.ui.components.SortDropdownMenu
import com.ella.music.ui.components.directionalSortModeDropdownItems
import com.ella.music.ui.components.ellaPageBackground
import com.ella.music.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import com.ella.music.ui.components.EllaSmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import com.ella.music.ui.components.GlassChevronBackwardIcon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.ella.music.ui.components.ellaLayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

private data class ArtistListAggregate(
    val artists: List<Artist> = emptyList(),
    val representativeSongsByArtist: Map<String, Song> = emptyMap(),
    val artistDurations: Map<String, Long> = emptyMap(),
    val participatedAlbumCounts: Map<String, Int> = emptyMap(),
    val releaseAlbumCounts: Map<String, Int> = emptyMap()
)

private class ArtistListAccumulator(
    val name: String
) {
    var songCount: Int = 0
    var duration: Long = 0L
    val albumIds: MutableSet<Long> = linkedSetOf()
    val participatedAlbumIds: MutableSet<Long> = linkedSetOf()
}

internal fun buildArtistCoverCandidates(
    songs: List<Song>,
    includeFeaturedArtists: Boolean = com.ella.music.data.NameSplitConfigStore.parseFeaturedArtists
): Map<String, List<Song>> {
    val candidates = linkedMapOf<String, MutableList<Song>>()
    songs.forEach { song ->
        (artistNamesForSong(song, includeFeaturedArtists) + splitArtistNames(song.albumArtist))
            .distinctBy { it.tagIdentityKey() }
            .forEach { rawName ->
                candidates
                    .getOrPut(rawName.tagIdentityKey()) { mutableListOf() }
                    .add(song)
            }
    }
    return candidates
}

private fun buildArtistListAggregate(
    songs: List<Song>,
    albums: List<Album>,
    includeAlbumArtists: Boolean,
    includeFeaturedArtists: Boolean
): ArtistListAggregate {
    val artistsByKey = linkedMapOf<String, ArtistListAccumulator>()
    // Cover candidates are collected from both artist fields regardless of the
    // "show album artists" list setting. That setting controls which artists appear and how
    // their counts are calculated; it must not change the #266 image priority for an artist that
    // is already visible in the list.
    val coverCandidatesByArtist = buildArtistCoverCandidates(songs, includeFeaturedArtists)
    val participatedAlbumCounts = mutableMapOf<String, Int>()
    val releaseAlbumCounts = mutableMapOf<String, Int>()

    fun accumulatorFor(rawName: String): ArtistListAccumulator {
        val key = rawName.tagIdentityKey()
        return artistsByKey.getOrPut(key) { ArtistListAccumulator(rawName) }
    }

    songs.forEach { song ->
        val albumIdentityId = song.albumIdentityId()
        artistNamesForSong(song, includeFeaturedArtists).forEach { artistName ->
            val accumulator = accumulatorFor(artistName)
            accumulator.songCount += 1
            accumulator.duration += song.duration
            accumulator.albumIds += albumIdentityId
            accumulator.participatedAlbumIds += albumIdentityId
        }
        if (includeAlbumArtists) {
            splitArtistNames(song.albumArtist).forEach { artistName ->
                val accumulator = accumulatorFor(artistName)
                accumulator.albumIds += albumIdentityId
            }
        }
    }

    if (includeAlbumArtists) {
        albums.forEach { album ->
            splitArtistNames(album.albumArtist).forEach { artistName ->
                val key = artistName.tagIdentityKey()
                val accumulator = accumulatorFor(artistName)
                if (album.id > 0L) {
                    accumulator.albumIds += album.id
                }
                releaseAlbumCounts[key] = (releaseAlbumCounts[key] ?: 0) + 1
            }
        }
    }

    val artists = artistsByKey.values
        .map { accumulator ->
            Artist(
                name = accumulator.name,
                songCount = accumulator.songCount,
                albumCount = accumulator.albumIds.size
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    val representativeSongsByArtist = artistsByKey.mapNotNull { (key, accumulator) ->
        selectArtistCoverSong(
            songs = coverCandidatesByArtist[key].orEmpty(),
            artistName = accumulator.name
        )?.let { key to it }
    }.toMap()
    val artistDurations = artistsByKey.mapNotNull { (key, accumulator) ->
        accumulator.duration.takeIf { it > 0L }?.let { key to it }
    }.toMap()
    artistsByKey.forEach { (key, accumulator) ->
        participatedAlbumCounts[key] = accumulator.participatedAlbumIds.size
    }

    return ArtistListAggregate(
        artists = artists,
        representativeSongsByArtist = representativeSongsByArtist,
        artistDurations = artistDurations,
        participatedAlbumCounts = participatedAlbumCounts,
        releaseAlbumCounts = releaseAlbumCounts
    )
}

@Composable
fun ArtistListScreen(
    mainViewModel: MainViewModel,
    playerViewModel: com.ella.music.viewmodel.PlayerViewModel,
    showBackButton: Boolean = true,
    onBack: () -> Unit,
    onArtistClick: (String) -> Unit
) {
    val context = LocalContext.current
    val songs by mainViewModel.songs.collectAsState()
    val albums by mainViewModel.albums.collectAsState()
    val playlists by mainViewModel.playlists.collectAsState()
    val libraryCacheLoaded by mainViewModel.libraryCacheLoaded.collectAsState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    val selection = rememberLibrarySelectionState<String>()
    var playlistPickerSongs by remember { mutableStateOf<List<Song>?>(null) }
    var batchEditSongs by remember { mutableStateOf<List<Song>?>(null) }
    var createPlaylistSongs by remember { mutableStateOf<List<Song>?>(null) }
    var artistMenuTarget by remember { mutableStateOf<Artist?>(null) }
    var batchArtistTarget by remember { mutableStateOf<Artist?>(null) }
    var pendingDeleteSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    val sortIndex by mainViewModel.settingsManager.artistListSortIndex.collectAsState(initial = LibrarySortUiState.artistListSortIndex)
    val detailSongSortIndex by mainViewModel.settingsManager.artistDetailSongSortIndex.collectAsState(initial = LibrarySortUiState.artistDetailSongSortIndex)
    val detailSongSortMode = ArtistDetailSongSortMode.entries.getOrElse(detailSongSortIndex) { ArtistDetailSongSortMode.Title }
    val showAlbumArtists by mainViewModel.settingsManager.showAlbumArtists.collectAsState(initial = true)
    val artistCoverFolderUri by mainViewModel.settingsManager.artistCoverFolderUri.collectAsState(initial = "")
    val tagIgnoreCase by mainViewModel.settingsManager.tagIgnoreCase.collectAsState(initial = false)
    val parseFeaturedArtists by mainViewModel.settingsManager.parseFeaturedArtists.collectAsState(initial = false)
    val nameSplitRevision by com.ella.music.data.NameSplitConfigStore.revision.collectAsState()
    val pinnedArtistKeys by mainViewModel.settingsManager.pinnedKeysFlow("artist").collectAsState(initial = emptyList())
    val requestDeleteSongs = rememberSongDeleteRequester(mainViewModel)
    val persistedSortMode = ArtistSortMode.entries.getOrElse(sortIndex) { ArtistSortMode.Name }
    // Album-count modes depend on album-artist tags. When that setting is disabled, keep the
    // persisted selection usable by falling back to the real participated-album count instead
    // of leaving the list on a sort option that is no longer offered in the menu.
    val sortMode = if (!showAlbumArtists && persistedSortMode in setOf(
            ArtistSortMode.AlbumCount,
            ArtistSortMode.AlbumCountAsc,
            ArtistSortMode.ReleaseAlbumCount,
            ArtistSortMode.ReleaseAlbumCountAsc
        )
    ) {
        if (persistedSortMode.isDescending()) ArtistSortMode.ParticipatedAlbumCount
        else ArtistSortMode.ParticipatedAlbumCountAsc
    } else {
        persistedSortMode
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var scrollToTopRequest by remember { mutableStateOf(0) }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    var listCoversEnabled by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(220L)
        listCoversEnabled = true
    }

    val aggregate by produceState<ArtistListAggregate?>(
        null,
        songs,
        albums,
        showAlbumArtists,
        tagIgnoreCase,
        parseFeaturedArtists,
        nameSplitRevision
    ) {
        value = withContext(Dispatchers.Default) {
            buildArtistListAggregate(
                songs = songs,
                albums = albums,
                includeAlbumArtists = showAlbumArtists,
                includeFeaturedArtists = parseFeaturedArtists
            )
        }
    }
    val artists = aggregate?.artists.orEmpty()
    val representativeSongsByArtist = aggregate?.representativeSongsByArtist.orEmpty()
    val artistDurations = aggregate?.artistDurations.orEmpty()
    val participatedAlbumCounts = aggregate?.participatedAlbumCounts.orEmpty()
    val releaseAlbumCounts = aggregate?.releaseAlbumCounts.orEmpty()
    val filteredArtists by rememberBackgroundBrowseCalculation(emptyList<Artist>(), artists, searchQuery, sortMode, artistDurations, participatedAlbumCounts, releaseAlbumCounts, pinnedArtistKeys) {
        val filtered = if (searchQuery.isBlank()) {
            artists
        } else {
            artists.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
        val sorted = when (sortMode) {
            ArtistSortMode.Name -> filtered.sortedBy { it.name.musicSortKey() }
            ArtistSortMode.NameDesc -> filtered.sortedByDescending { it.name.musicSortKey() }
            ArtistSortMode.SongCount -> filtered.sortedByDescending { it.songCount }
            ArtistSortMode.SongCountAsc -> filtered.sortedBy { it.songCount }
            ArtistSortMode.AlbumCount -> filtered.sortedByDescending { it.albumCount }
            ArtistSortMode.AlbumCountAsc -> filtered.sortedBy { it.albumCount }
            ArtistSortMode.ParticipatedAlbumCount -> filtered.sortedByDescending {
                participatedAlbumCounts[it.name.tagIdentityKey()] ?: 0
            }
            ArtistSortMode.ParticipatedAlbumCountAsc -> filtered.sortedBy {
                participatedAlbumCounts[it.name.tagIdentityKey()] ?: 0
            }
            ArtistSortMode.ReleaseAlbumCount -> filtered.sortedByDescending { releaseAlbumCounts[it.name.tagIdentityKey()] ?: 0 }
            ArtistSortMode.ReleaseAlbumCountAsc -> filtered.sortedBy { releaseAlbumCounts[it.name.tagIdentityKey()] ?: 0 }
            ArtistSortMode.Duration -> filtered.sortedByDescending { artistDurations[it.name.tagIdentityKey()] ?: 0L }
            ArtistSortMode.DurationAsc -> filtered.sortedBy { artistDurations[it.name.tagIdentityKey()] ?: 0L }
        }
        if (pinnedArtistKeys.isEmpty()) {
            sorted
        } else {
            val pinnedRank = pinnedArtistKeys.withIndex().associate { it.value to it.index }
            val pinnedSet = pinnedRank.keys
            val pinned = sorted
                .filter { it.name.tagIdentityKey() in pinnedSet }
                .sortedBy { pinnedRank[it.name.tagIdentityKey()] ?: Int.MAX_VALUE }
            pinned + sorted.filterNot { it.name.tagIdentityKey() in pinnedSet }
        }
    }

    fun selectedArtistSongs(): List<Song> {
        if (selection.selectedIds.isEmpty()) return emptyList()
        return songs.filter { song ->
            val names = if (showAlbumArtists) artistNamesForSong(song, parseFeaturedArtists) + splitArtistNames(song.albumArtist)
            else artistNamesForSong(song, parseFeaturedArtists)
            names.any { it.tagIdentityKey() in selection.selectedIds }
        }.distinctBy { it.id }
    }
    fun selectedArtistSongSources(): Map<String, String> =
        playbackSourcesForSongs(
            filteredArtists
                .filter { it.name.tagIdentityKey() in selection.selectedIds }
                .map { artist ->
                    val artistKey = artist.name.tagIdentityKey()
                    CategoryResumeKeys.artist(artist.name) to songs.filter { song ->
                        val names = if (showAlbumArtists) {
                            artistNamesForSong(song, parseFeaturedArtists) + splitArtistNames(song.albumArtist)
                        } else {
                            artistNamesForSong(song, parseFeaturedArtists)
                        }
                        names.any { it.tagIdentityKey() == artistKey }
                    }
                }
        )
    fun visibleArtistSongSources(): Map<String, String> =
        playbackSourcesForSongs(
            filteredArtists.map { artist ->
                val artistKey = artist.name.tagIdentityKey()
                CategoryResumeKeys.artist(artist.name) to songs.filter { song ->
                    val names = if (showAlbumArtists) {
                        artistNamesForSong(song, parseFeaturedArtists) + splitArtistNames(song.albumArtist)
                    } else {
                        artistNamesForSong(song, parseFeaturedArtists)
                    }
                    names.any { it.tagIdentityKey() == artistKey }
                }
            }
        )
    val filteredArtistKeys = remember(filteredArtists) {
        filteredArtists.map { it.name.tagIdentityKey() }
    }
    val randomArtistSongs by rememberBackgroundBrowseCalculation(emptyList<Song>(), filteredArtists, songs, showAlbumArtists, parseFeaturedArtists, nameSplitRevision) {
        val visibleArtistKeys = filteredArtists.mapTo(mutableSetOf()) { it.name.tagIdentityKey() }
        songs.filter { song ->
            val names = if (showAlbumArtists) {
                artistNamesForSong(song, parseFeaturedArtists) + splitArtistNames(song.albumArtist)
            } else {
                artistNamesForSong(song, parseFeaturedArtists)
            }
            names.any { it.tagIdentityKey() in visibleArtistKeys }
        }.distinctBy { it.id }
    }
    val artistIndexByKey = remember(filteredArtists) {
        buildMap {
            filteredArtists.forEachIndexed { index, artist -> put(artist.name.tagIdentityKey(), index) }
        }
    }
    val selectedVisibleArtistCount = remember(selection.selectedIds, filteredArtists) {
        filteredArtists.count { it.name.tagIdentityKey() in selection.selectedIds }
    }
    val rangeSelectionAvailable = remember(selection.selectedIds, selection.rangeAnchorId, selection.rangeTargetId, artistIndexByKey) {
        selection.isRangeSelectionAvailable(artistIndexByKey)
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
    LaunchedEffect(selection.selectionMode, filteredArtists) {
        if (!selection.selectionMode) return@LaunchedEffect
        val visibleKeys = filteredArtists.mapTo(mutableSetOf()) { it.name.tagIdentityKey() }
        selection.selectedIds = selection.selectedIds.filterTo(mutableSetOf()) { it in visibleKeys }
        if (selection.rangeAnchorId !in visibleKeys) selection.rangeAnchorId = null
        if (selection.rangeTargetId !in visibleKeys) selection.rangeTargetId = null
    }

    val pageBackground = ellaPageBackground()
    val artistBackdrop = rememberLayerBackdrop()
    // #784: with the flat top bar the old fixed summary row returns and the count leaves the title.
    val topBarBlurOff = LocalTopBarBlurStyle.current == SettingsManager.TOP_BAR_BLUR_OFF
    Scaffold(
        containerColor = pageBackground,
        topBar = {
            EllaSmallTopAppBar(
                backdrop = artistBackdrop,
                enableProgressiveBlur = true,
                title = if (selection.selectionMode) {
                    stringResource(R.string.library_selected_fraction, selection.selectedIds.size, filteredArtists.size)
                } else if (topBarBlurOff) {
                    stringResource(R.string.category_artist)
                } else {
                    "${stringResource(R.string.category_artist)} (${filteredArtists.size})"
                },
                color = pageBackground,
                navigationIcon = {
                    if (showBackButton || selection.selectionMode) {
                        IconButton(onClick = { if (selection.selectionMode) selection.finishSelectionMode() else onBack() }) {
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
                            val keys = selection.selectedIdsInSelectionOrder()
                            if (keys.isNotEmpty()) {
                                scope.launch { mainViewModel.settingsManager.pinKeysInOrder("artist", keys) }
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
                            val selectedSongs = selectedArtistSongs()
                            if (selectedSongs.isNotEmpty()) batchEditSongs = selectedSongs
                        })
                        IconButton(onClick = {
                            val selectedSongs = selectedArtistSongs()
                            if (selectedSongs.isNotEmpty()) {
                                playerViewModel.playNext(selectedSongs, selectedArtistSongSources())
                                selection.finishSelectionMode()
                            }
                        }) {
                            com.ella.music.ui.components.PlayNextActionIcon(
                                contentDescription = stringResource(R.string.song_more_play_next),
                                tint = MiuixTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val selectedSongs = selectedArtistSongs()
                            if (selectedSongs.isNotEmpty()) playlistPickerSongs = selectedSongs
                        }) {
                            com.ella.music.ui.components.AddToPlaylistActionIcon(
                                contentDescription = stringResource(R.string.player_add_to_playlist),
                                tint = MiuixTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val selectedSongs = selectedArtistSongs()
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
                        if (!topBarBlurOff && randomArtistSongs.isNotEmpty()) {
                            IconButton(onClick = {
                                playerViewModel.setShuffledPlaylist(
                                    randomArtistSongs,
                                    0,
                                    songSources = visibleArtistSongSources()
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
                                fields = buildList {
                                    add(
                                        DirectionalSortModeField(
                                            text = stringResource(R.string.artist_list_sort_name),
                                            ascendingMode = ArtistSortMode.Name,
                                            descendingMode = ArtistSortMode.NameDesc
                                        )
                                    )
                                    add(
                                        DirectionalSortModeField(
                                            text = stringResource(R.string.artist_list_sort_song_count),
                                            ascendingMode = ArtistSortMode.SongCountAsc,
                                            descendingMode = ArtistSortMode.SongCount
                                        )
                                    )
                                    if (showAlbumArtists) {
                                        add(
                                            DirectionalSortModeField(
                                                text = stringResource(R.string.artist_list_sort_album_count),
                                                ascendingMode = ArtistSortMode.AlbumCountAsc,
                                                descendingMode = ArtistSortMode.AlbumCount
                                            )
                                        )
                                    }
                                    add(
                                        DirectionalSortModeField(
                                            text = stringResource(R.string.artist_list_sort_participated_album_count),
                                            ascendingMode = ArtistSortMode.ParticipatedAlbumCountAsc,
                                            descendingMode = ArtistSortMode.ParticipatedAlbumCount
                                        )
                                    )
                                    if (showAlbumArtists) {
                                        add(
                                            DirectionalSortModeField(
                                                text = stringResource(R.string.artist_list_sort_release_album_count),
                                                ascendingMode = ArtistSortMode.ReleaseAlbumCountAsc,
                                                descendingMode = ArtistSortMode.ReleaseAlbumCount
                                            )
                                        )
                                    }
                                    add(
                                        DirectionalSortModeField(
                                            text = stringResource(R.string.artist_list_sort_duration),
                                            ascendingMode = ArtistSortMode.DurationAsc,
                                            descendingMode = ArtistSortMode.Duration
                                        )
                                    )
                                },
                                selectedMode = sortMode,
                                onSelect = { mode ->
                                    LibrarySortUiState.artistListSortIndex = mode.ordinal
                                    scope.launch { mainViewModel.settingsManager.setArtistListSortIndex(mode.ordinal) }
                                }
                            )
                        )
                    }
                },
                bottomContent = {
                    if (topBarBlurOff) {
                        SortSummaryHeader(
                            text = stringResource(
                                R.string.artist_list_summary,
                                filteredArtists.size,
                                sortLabel(sortMode.labelRes, sortMode.isDescending())
                            ),
                            leadingContent = {
                                ShuffleAllSummaryButton(
                                    visible = !selection.selectionMode && randomArtistSongs.isNotEmpty(),
                                    onClick = {
                                        playerViewModel.setShuffledPlaylist(
                                            randomArtistSongs,
                                            0,
                                            songSources = visibleArtistSongSources()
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
                            placeholder = stringResource(R.string.artist_list_search_placeholder),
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
                .ellaLayerBackdrop(artistBackdrop)
                .background(pageBackground)
        ) {
        if (com.ella.music.ui.components.showLibraryLoadingPlaceholder(
                libraryCacheLoaded = libraryCacheLoaded,
                contentResolved = aggregate != null,
                isEmpty = filteredArtists.isEmpty()
            )
        ) {
            EllaCenteredLoadingIndicator(modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()))
        } else if (filteredArtists.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()), contentAlignment = Alignment.Center) {
                Text(text = stringResource(R.string.artist_list_empty), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        } else {
            // #777: expanded search gets its own scroll container — a "search page" inside
            // the screen — so result scrolling can never overwrite the page position.
            val searchListState = com.ella.music.ui.components.rememberSearchListState(searchExpanded, searchQuery)
            var fastScrollJob by remember { mutableStateOf<Job?>(null) }
            LaunchedEffect(scrollToTopRequest) {
                if (scrollToTopRequest > 0) listState.animateScrollToItem(0)
            }
            val fastIndexLetters = remember(filteredArtists) {
                filteredArtists.map { it.indexLetter() }
            }
            val fastIndexTargets = remember(fastIndexLetters) {
                buildMap {
                    fastIndexLetters.forEachIndexed { index, letter -> putIfAbsent(letter, index) }
                }
            }
            val showArtistSideIndex = filteredArtists.size > 30
            val activeListState = rememberSettledActiveListState(searchExpanded, searchListState, listState, filteredArtists.size)
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = activeListState,
                    modifier = Modifier.fillMaxSize().dragSelectList(activeListState, selection, filteredArtistKeys, itemIdsByKey = remember(filteredArtists) { filteredArtists.associate { (it.name as Any) to listOf(it.name.tagIdentityKey()) } }),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        top = paddingValues.calculateTopPadding() + 8.dp,
                        end = when {
                            !showArtistSideIndex -> 0.dp
                            sortMode in setOf(ArtistSortMode.Name, ArtistSortMode.NameDesc) -> SideIndexListEndPadding
                            else -> ScrollIndicatorListEndPadding
                        },
                        bottom = 160.dp
                    )
                ) {
                    items(filteredArtists, key = { it.name }) { artist ->
                        val artistKey = artist.name.tagIdentityKey()
                        val selected = artistKey in selection.selectedIds
                        val isPinned = artistKey in pinnedArtistKeys
                        ArtistRow(
                            artist = artist,
                            representativeSong = representativeSongsByArtist[artistKey],
                            mainViewModel = mainViewModel,
                            artistCoverFolderUri = artistCoverFolderUri,
                            coversEnabled = listCoversEnabled,
                            selectionMode = selection.selectionMode,
                            selected = selected,
                            summary = artist.summaryForSort(
                                sortMode = sortMode,
                                duration = artistDurations[artistKey] ?: 0L,
                                participatedAlbumCount = participatedAlbumCounts[artistKey] ?: 0,
                                releaseAlbumCount = releaseAlbumCounts[artistKey] ?: 0,
                                stringResolver = { resId, args -> context.getString(resId, *args) }
                            ),
                            isPinned = isPinned,
                            onClick = {
                                if (selection.selectionMode) selection.toggleSelection(artistKey) else onArtistClick(artist.name)
                            },
                            onLongClick = {
                                if (selection.selectionMode) {
                                    selection.toggleSelection(artistKey)
                                    return@ArtistRow
                                }
                                artistMenuTarget = artist
                            }
                        )
                    }
                }

                if (sortMode in setOf(ArtistSortMode.Name, ArtistSortMode.NameDesc) && showArtistSideIndex) {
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
                                fastScrollJob = scope.launch { listState.scrollToItem(index) }
                            }
                        }
                    )
                } else if (showArtistSideIndex) {
                    LazyListScrollIndicator(
                        state = activeListState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight().padding(top = paddingValues.calculateTopPadding())
                    )
                }
                FloatingSelectionControls(
                    visible = selection.selectionMode && filteredArtists.isNotEmpty(),
                    rangeEnabled = rangeSelectionAvailable,
                    allSelected = filteredArtists.isNotEmpty() && selectedVisibleArtistCount == filteredArtists.size,
                    onRangeSelect = { selection.applyRangeSelection(filteredArtistKeys, artistIndexByKey) },
                    onSelectAll = { selection.toggleSelectAll(filteredArtistKeys) },
                    onInvertSelection = { selection.invertSelection(filteredArtistKeys) },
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

    artistMenuTarget?.let { artist ->
        val artistKey = artist.name.tagIdentityKey()
        val isPinned = artistKey in pinnedArtistKeys
        com.ella.music.ui.components.LibraryEntityActionSheet(
            show = true,
            title = stringResource(R.string.player_more_actions),
            onDismissRequest = { artistMenuTarget = null },
            actions = listOf(
                com.ella.music.ui.components.LibraryEntityActions.pin(isPinned = isPinned) {
                    scope.launch {
                        if (isPinned) {
                            listState.preserveScrollPositionAcrossReorder(
                                reorderSettled = {
                                    androidx.compose.runtime.snapshotFlow { pinnedArtistKeys }
                                        .first { artistKey !in it }
                                }
                            ) {
                                mainViewModel.settingsManager.setPinned("artist", artistKey, false)
                            }
                        } else {
                            mainViewModel.settingsManager.setPinned("artist", artistKey, true)
                        }
                    }
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.share {
                    shareLocalSongs(context, mainViewModel.getSongsForArtist(artist.name))
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.addToPlaylist {
                    playlistPickerSongs = mainViewModel.getSongsForArtist(artist.name).sortedForArtistDetail(detailSongSortMode)
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.addToQueue {
                    playerViewModel.addToPlaylist(mainViewModel.getSongsForArtist(artist.name).sortedForArtistDetail(detailSongSortMode))
                    Toast.makeText(context, context.getString(R.string.song_more_added_to_queue), Toast.LENGTH_SHORT).show()
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.playNext {
                    playerViewModel.playNext(mainViewModel.getSongsForArtist(artist.name).sortedForArtistDetail(detailSongSortMode))
                    Toast.makeText(context, context.getString(R.string.song_more_added_to_play_next), Toast.LENGTH_SHORT).show()
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.desktopShortcut {
                    val ok = requestPinnedEllaShortcut(
                        context = context,
                        id = "artist_${artistKey}",
                        label = artist.name,
                        route = Screen.ArtistDetail.createRoute(artist.name)
                    )
                    Toast.makeText(
                        context,
                        if (ok) context.getString(R.string.playlist_shortcut_requested, artist.name) else context.getString(R.string.playlist_shortcut_unsupported),
                        Toast.LENGTH_SHORT
                    ).show()
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityActions.searchImage {
                    com.ella.music.ArtistImageSearchActivity.open(context, artist.name)
                    artistMenuTarget = null
                },
                com.ella.music.ui.components.LibraryEntityAction(
                    title = stringResource(R.string.category_batch_edit),
                    icon = com.ella.music.ui.components.ActionMenuCommonIcons.edit,
                    onClick = { batchArtistTarget = artist; artistMenuTarget = null }
                ),
                com.ella.music.ui.components.LibraryEntityActions.deletePermanently {
                    pendingDeleteSongs = mainViewModel.getSongsForArtist(artist.name)
                    artistMenuTarget = null
                }
            )
        )
    }

    batchArtistTarget?.let { batchArtist ->
        com.ella.music.ui.category.BatchTagEditSheet(
            type = "artist",
            category = batchArtist.name,
            songs = remember(batchArtist.name) { mainViewModel.getSongsForArtist(batchArtist.name) },
            specs = com.ella.music.ui.category.ARTIST_BATCH_FIELD_SPECS,
            mainViewModel = mainViewModel,
            onDismiss = { batchArtistTarget = null }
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
