@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.ella.music.ui.search

import com.ella.music.ui.components.dragSelectList
import com.ella.music.ui.components.dragSelectGrid

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ella.music.LocalMainPageActive
import com.ella.music.R
import com.ella.music.ui.folder.songsForFolderPlaylist
import com.ella.music.data.BottomBarStyle
import com.ella.music.data.SettingsManager
import com.ella.music.data.decodeNeteaseKey
import com.ella.music.data.artistNamesForSong
import com.ella.music.data.matchesArtistName
import com.ella.music.data.model.hasLyricMetadata
import com.ella.music.data.model.hasTtmlLyricMetadata
import com.ella.music.data.model.Song
import com.ella.music.data.model.albumIdentityId
import com.ella.music.data.tagIdentityKey
import com.ella.music.ui.components.ellaPageBackground
import com.ella.music.ui.components.rememberLibrarySelectionState
import com.ella.music.ui.components.rememberSongDeleteRequester
import com.ella.music.ui.components.toast
import com.ella.music.ui.folder.toFolderSettingList
import com.ella.music.ui.navigation.Screen
import com.ella.music.ui.player.buildDynamicCoverNameIndex
import com.ella.music.ui.player.hasSearchableLocalMusicVideo
import com.ella.music.ui.player.matchesDynamicCoverIndex
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LibrarySearchScreen(
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    localOnly: Boolean = false,
    initialFilterType: String? = null,
    initialQuery: String? = null,
    autoFocusSearch: Boolean = false,
    showBackButton: Boolean = true,
    onBack: () -> Unit,
    onNavigateToAlbum: (Long) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToPlaylist: (String) -> Unit,
    onNavigateToMetadataCategory: (String, String) -> Unit,
    onNavigateToPlayer: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val settingsManager = mainViewModel.settingsManager
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    // A programmatic jump commits to this page the moment the spring starts — the IME
    // does not need to wait for the full settle (#756). User swipes still require it.
    val searchActive = (LocalMainPageActive.current || com.ella.music.LocalMainPageEntryTarget.current) &&
        lifecycleState == Lifecycle.State.RESUMED
    val autoShowSearchKeyboard by settingsManager.autoShowSearchKeyboard.collectAsState(initial = false)
    val currentSongs by mainViewModel.songs.collectAsState()
    val currentAlbums by mainViewModel.albums.collectAsState()
    val currentPlaylists by mainViewModel.playlists.collectAsState()
    val currentLibraryLoaded by mainViewModel.libraryCacheLoaded.collectAsState()
    val librarySource by settingsManager.librarySource.collectAsState(initial = SettingsManager.LIBRARY_SOURCE_LOCAL)
    val useLocalSnapshot = localOnly && librarySource != SettingsManager.LIBRARY_SOURCE_LOCAL
    val localSnapshot by produceState<Pair<List<Song>, List<com.ella.music.data.model.Album>>?>(null, useLocalSnapshot) {
        value = if (useLocalSnapshot) mainViewModel.localSearchSnapshot() else null
    }
    val localPlaylists by remember(context) { com.ella.music.data.PlaylistStore.getInstance(context).playlists }.collectAsState()
    val songs = if (useLocalSnapshot) localSnapshot?.first.orEmpty() else currentSongs
    val albums = if (useLocalSnapshot) localSnapshot?.second.orEmpty() else currentAlbums
    val playlists = if (useLocalSnapshot) localPlaylists else currentPlaylists
    val libraryCacheLoaded = if (useLocalSnapshot) localSnapshot != null else currentLibraryLoaded
    val currentSong by playerViewModel.currentSong.collectAsState()
    val requestDeleteSongs = rememberSongDeleteRequester(mainViewModel)
    val lyricSourceMode by settingsManager.lyricSourceMode.collectAsState(initial = SettingsManager.LYRIC_SOURCE_AUTO)
    val showPlayNextInLists by settingsManager.showPlayNextInLists.collectAsState(initial = false)
    val excludeSearchResultsFromPlaylist by settingsManager.excludeSearchResultsFromPlaylist.collectAsState(initial = false)
    val searchClickPlaybackMode by settingsManager.searchClickPlaybackMode.collectAsState(
        initial = SettingsManager.DEFAULT_SEARCH_CLICK_PLAYBACK_MODE
    )
    val showAlbumArtists by settingsManager.showAlbumArtists.collectAsState(initial = true)
    val parseFeaturedArtists by settingsManager.parseFeaturedArtists.collectAsState(initial = false)
    val artistCoverFolderUri by settingsManager.artistCoverFolderUri.collectAsState(initial = "")
    val fullTagSearchEnabled by settingsManager.fullTagSearchEnabled.collectAsState(initial = true)
    val songRatingDisplayMode by settingsManager.songRatingDisplayMode.collectAsState(
        initial = SettingsManager.SONG_RATING_DISPLAY_STAR_NUMBER
    )
    val searchAllCategoryTypes by settingsManager.searchAllCategoryTypes.collectAsState(initial = SettingsManager.SEARCH_ALL_CATEGORY_TYPES)
    val searchAllSongMatchTypes by settingsManager.searchAllSongMatchTypes.collectAsState(
        initial = SettingsManager.SEARCH_ALL_SONG_MATCH_TYPES
    )
    val dynamicCoverCustomFolders by settingsManager.dynamicCoverCustomFolders.collectAsState(initial = emptyList())
    val musicVideoCustomFolders by settingsManager.musicVideoCustomFolders.collectAsState(initial = emptyList())
    val scanExcludeFolders by settingsManager.scanExcludeFolders.collectAsState(initial = "")
    val blockedFolders = remember(scanExcludeFolders) { scanExcludeFolders.toFolderSettingList() }
    val searchDock = LocalLibrarySearchDockState.current
    val useDockSearchBar = searchDock != null
    val bottomBarStyle by settingsManager.bottomBarStyle.collectAsState(
        initial = BottomBarStyle.Floating
    )
    val mergeSearch by settingsManager.bottomDockMergeSearch.collectAsState(initial = true)
    val useTopSearchBar = !useDockSearchBar || bottomBarStyle == BottomBarStyle.Normal || mergeSearch ||
        com.ella.music.LocalNavigationRailState.current != null
    var localQuery by rememberSaveable(initialQuery) { mutableStateOf(initialQuery.orEmpty()) }
    val query = if (searchDock != null) searchDock.query else localQuery
    fun updateQuery(value: String) {
        if (searchDock != null) searchDock.query = value else localQuery = value
    }
    var filter by rememberSaveable(initialFilterType, stateSaver = SearchFilterSaver) {
        mutableStateOf(SearchFilter.fromRouteType(initialFilterType))
    }
    var duplicatesOnly by remember { mutableStateOf(false) }
    var noLyricsOnly by remember { mutableStateOf(false) }
    var ttmlLyricsOnly by remember { mutableStateOf(false) }
    var musicVideoOnly by remember { mutableStateOf(false) }
    var localMusicVideoOnly by remember { mutableStateOf(false) }
    var onlineMusicVideoOnly by remember { mutableStateOf(false) }
    var dynamicCoverOnly by remember { mutableStateOf(false) }
    var mvFiltersExpanded by remember { mutableStateOf(false) }
    var actionSong by remember { mutableStateOf<Song?>(null) }
    var actionTarget by remember { mutableStateOf<SearchActionTarget?>(null) }
    var playlistPickerSongs by remember { mutableStateOf<List<Song>?>(null) }
    var batchEditSongs by remember { mutableStateOf<List<Song>?>(null) }
    var createPlaylistSongs by remember { mutableStateOf<List<Song>?>(null) }
    var pendingDeleteSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var history by remember { mutableStateOf(loadSearchHistory(context)) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    val selection = rememberLibrarySelectionState<String>()

    // Completion flags for the asynchronous result producers. The "all results loaded"
    // footer must stay hidden while any of them is still emitting incremental results.
    var duplicatesPending by remember { mutableStateOf(false) }
    var contentIndexPending by remember { mutableStateOf(false) }
    var songSearchPending by remember { mutableStateOf(false) }
    var facetPending by remember { mutableStateOf(false) }

    val trimmedQuery = query.trim()
    val songSelectionAvailable = filter in listOf(SearchFilter.Songs, SearchFilter.MusicVideos, SearchFilter.Lyrics)
    val duplicateSongs by produceState(initialValue = emptyList<Song>(), songs, duplicatesOnly) {
        duplicatesPending = duplicatesOnly
        value = if (duplicatesOnly) {
            withContext(Dispatchers.Default) { songs.duplicateTitleAlbumSongs() }
        } else {
            emptyList()
        }
        duplicatesPending = false
    }
    val duplicatesOnlyActive = duplicatesOnly && filter.supportsDuplicateFilter
    val songSearchSource = remember(songs, duplicateSongs, duplicatesOnlyActive) {
        if (duplicatesOnlyActive) duplicateSongs else songs
    }
    val contentFilters = LibrarySearchContentFilters(
        noLyrics = noLyricsOnly,
        ttmlLyrics = ttmlLyricsOnly,
        musicVideo = filter == SearchFilter.MusicVideos || musicVideoOnly,
        localMusicVideo = localMusicVideoOnly,
        onlineMusicVideo = onlineMusicVideoOnly,
        dynamicCover = dynamicCoverOnly
    )
    val contentIndexFingerprint = remember(
        songSearchSource,
        musicVideoCustomFolders,
        dynamicCoverCustomFolders
    ) {
        librarySearchContentFingerprint(
            songSearchSource,
            musicVideoCustomFolders,
            dynamicCoverCustomFolders
        )
    }
    val needsContentIndex = contentFilters.hasActiveFilter
    val contentIndex by produceState<Map<String, LibrarySearchContentFlags>?>(
        initialValue = LibrarySearchContentIndexCache.get(contentIndexFingerprint),
        contentIndexFingerprint,
        needsContentIndex,
        songSearchSource,
        dynamicCoverCustomFolders,
        musicVideoCustomFolders,
        context
    ) {
        contentIndexPending = false
        val cached = LibrarySearchContentIndexCache.get(contentIndexFingerprint)
        if (cached != null) {
            value = cached
            return@produceState
        }
        if (!needsContentIndex) {
            value = null
            return@produceState
        }
        value = null
        contentIndexPending = true
        val flags = linkedMapOf<String, LibrarySearchContentFlags>()
        withContext(Dispatchers.IO) {
            val dynamicCoverTokens = buildDynamicCoverNameIndex(context, dynamicCoverCustomFolders)
            songSearchSource.forEach { song ->
                val tagInfo = mainViewModel.repository.getCachedSongTagInfo(song)
                    ?: mainViewModel.getSongTagInfo(song)
                val key = song.searchIdentityKey()
                flags[key] = LibrarySearchContentFlags(
                    hasLyrics = song.onlineLyrics.isNotBlank() || tagInfo.hasLyricMetadata(),
                    hasTtmlLyrics = tagInfo.hasTtmlLyricMetadata(),
                    hasLocalMusicVideo = song.hasSearchableLocalMusicVideo(
                        context = context,
                        musicVideoCustomFolders = musicVideoCustomFolders
                    ),
                    hasOnlineMusicVideo = (decodeNeteaseKey(tagInfo.neteaseKey)?.mvId?.toLongOrNull() ?: 0L) > 0L,
                    hasDynamicCover = song.matchesDynamicCoverIndex(dynamicCoverTokens)
                )
                if (flags.size == 1 || flags.size % 24 == 0) {
                    val snapshot = flags.toMap()
                    LibrarySearchContentIndexCache.put(contentIndexFingerprint, snapshot)
                    withContext(Dispatchers.Main.immediate) {
                        value = snapshot
                    }
                }
            }
        }
        LibrarySearchContentIndexCache.put(contentIndexFingerprint, flags)
        value = flags
        contentIndexPending = false
    }
    val contentFilteredSongKeys = remember(contentIndex, contentFilters, songSearchSource) {
        if (!contentFilters.hasActiveFilter) {
            emptySet()
        } else {
            contentIndex?.let { index ->
                buildSet {
                    songSearchSource.forEach { song ->
                        val key = song.searchIdentityKey()
                        val flags = index[key] ?: return@forEach
                        if (flags.matches(contentFilters)) add(key)
                    }
                }
            }
        }
    }
    val contentFilterPending = contentFilters.hasActiveFilter && contentIndex == null
    val effectiveSongSearchSource = remember(songSearchSource, contentFilters, contentFilteredSongKeys) {
        val keys = contentFilteredSongKeys
        if (!contentFilters.hasActiveFilter) {
            songSearchSource
        } else if (keys == null) {
            emptyList()
        } else {
            songSearchSource.filter { it.searchIdentityKey() in keys }
        }
    }
    val cachedSongResults = remember(
        context,
        songs,
        trimmedQuery,
        filter,
        duplicatesOnlyActive,
        fullTagSearchEnabled,
        contentFilters
    ) {
        if (duplicatesOnlyActive || contentFilters.hasActiveFilter || !fullTagSearchEnabled) {
            emptyList()
        } else {
            loadCachedSongSearchResults(context, songs, trimmedQuery, filter)
        }
    }
    val songResults by produceState(
        initialValue = cachedSongResults,
        effectiveSongSearchSource,
        trimmedQuery,
        filter,
        duplicateSongs,
        duplicatesOnlyActive,
        cachedSongResults,
        lyricSourceMode,
        fullTagSearchEnabled,
        contentFilters
    ) {
        songSearchPending = true
        try {
        val initialResults = cachedSongResults
        value = initialResults
        if (!filter.acceptsSongResults) {
            value = emptyList()
            return@produceState
        }
        if (trimmedQuery.isBlank()) {
            value = if (duplicatesOnlyActive || contentFilters.hasActiveFilter) {
                withContext(Dispatchers.Default) {
                    buildDirectSongSearchResults(effectiveSongSearchSource, trimmedQuery, filter)
                }
            } else {
                emptyList()
            }
            return@produceState
        }
        if (!fullTagSearchEnabled && filter == SearchFilter.Lyrics) {
            return@produceState
        }
        if (filter == SearchFilter.Lyrics) {
            val current = mutableListOf<SongSearchResult>()
            for (song in effectiveSongSearchSource) {
                val snippet = mainViewModel.repository
                    .getLoadedLyrics(song, lyricSourceMode)
                    ?.firstMatchingLyricSnippet(trimmedQuery)
                    ?: continue
                current += SongSearchResult(song = song, lyricSnippet = snippet)
                value = current.toList()
            }
            return@produceState
        }
        if (duplicatesOnlyActive) {
            value = withContext(Dispatchers.Default) {
                buildDirectSongSearchResults(effectiveSongSearchSource, trimmedQuery, filter)
            }
            return@produceState
        }
        val current = if (initialResults.isNotEmpty()) {
            initialResults.map { result ->
                if (result.lyricSnippet == null && result.matches.isEmpty()) {
                    val tagInfo = if (fullTagSearchEnabled) mainViewModel.getSongTagInfo(result.song) else null
                    result.copy(
                        matches = result.song.directSearchMatches(
                            trimmedQuery,
                            tagInfo = tagInfo,
                            includeSnapshotTag = fullTagSearchEnabled
                        )
                    )
                } else {
                    result
                }
            }.toMutableList()
        } else {
            withContext(Dispatchers.Default) {
                buildDirectSongSearchResults(effectiveSongSearchSource, trimmedQuery, filter)
            }.toMutableList()
        }
        if (current != initialResults) value = current.toList()
        val seenKeys = current.map { it.song.searchIdentityKey() }.toMutableSet()
        val remainingSongs = effectiveSongSearchSource.filter { it.searchIdentityKey() !in seenKeys }
        val snapshotMatches = mainViewModel
            .filterSongsBySearchSnapshot(remainingSongs, trimmedQuery)
            .asSequence()
            .filter { it.searchIdentityKey() !in seenKeys }
            .toList()
        snapshotMatches.forEach { song ->
            val tagInfo = if (fullTagSearchEnabled) mainViewModel.getSongTagInfo(song) else null
            current += SongSearchResult(
                song = song,
                matches = song.directSearchMatches(
                    trimmedQuery,
                    tagInfo = tagInfo,
                    includeSnapshotTag = fullTagSearchEnabled
                )
            )
            seenKeys += song.searchIdentityKey()
        }
        if (snapshotMatches.isNotEmpty()) value = current.toList()
        if (!fullTagSearchEnabled) {
            return@produceState
        }
        for (song in remainingSongs) {
            if (song.searchIdentityKey() in seenKeys) continue
            val snippet = mainViewModel.repository
                .getLoadedLyrics(song, lyricSourceMode)
                ?.firstMatchingLyricSnippet(trimmedQuery)
                ?: continue
            current += SongSearchResult(song = song, lyricSnippet = snippet)
            seenKeys += song.searchIdentityKey()
            value = current.toList()
        }
        if (!contentFilters.hasActiveFilter) {
            saveCachedSongSearchResults(context, trimmedQuery, filter, current)
        }
        } finally {
            songSearchPending = false
        }
    }

    val requestedCategoryTypes = remember(filter, searchAllCategoryTypes) {
        when (filter) {
            SearchFilter.All -> {
                listOf("folder", "composer", "arranger", "lyricist", "producer", "genre", "year")
                    .filter { it in searchAllCategoryTypes }
            }
            SearchFilter.Folders -> listOf("folder")
            SearchFilter.Composers -> listOf("composer")
            SearchFilter.Arrangers -> listOf("arranger")
            SearchFilter.Lyricists -> listOf("lyricist")
            SearchFilter.Producers -> listOf("producer")
            SearchFilter.Genres -> listOf("genre")
            SearchFilter.Years -> listOf("year")
            else -> emptyList()
        }
    }
    val facetCacheKey = remember(
        trimmedQuery,
        filter,
        duplicatesOnlyActive,
        contentFilters,
        showAlbumArtists,
        parseFeaturedArtists,
        requestedCategoryTypes,
        songs,
        albums,
        playlists
    ) {
        librarySearchFacetCacheKey(
            query = trimmedQuery,
            filter = filter,
            duplicatesOnlyActive = duplicatesOnlyActive,
            showAlbumArtists = showAlbumArtists,
            categoryTypes = requestedCategoryTypes,
            songs = songs,
            albums = albums,
            playlists = playlists
        )
    }
    val facetResults by produceState(
        initialValue = loadCachedLibrarySearchFacetResults(facetCacheKey) ?: LibrarySearchFacetResults(),
        facetCacheKey,
        trimmedQuery,
        filter,
        duplicatesOnlyActive,
        contentFilters,
        showAlbumArtists,
        parseFeaturedArtists,
        requestedCategoryTypes,
        songs,
        albums,
        playlists
    ) {
        facetPending = true
        try {
        if (duplicatesOnlyActive || contentFilters.hasActiveFilter || trimmedQuery.isBlank()) {
            value = LibrarySearchFacetResults()
            return@produceState
        }
        loadCachedLibrarySearchFacetResults(facetCacheKey)?.let { cached ->
            value = cached
            return@produceState
        }
        val needsAlbums = filter in listOf(SearchFilter.All, SearchFilter.Albums)
        val needsArtists = filter in listOf(SearchFilter.All, SearchFilter.Artists)
        val needsPlaylists = filter in listOf(SearchFilter.All, SearchFilter.Playlists)
        val result = withContext(Dispatchers.Default) {
            val albumResults = if (needsAlbums) {
                albums.filter { it.matchesLibrarySearch(trimmedQuery) }
            } else {
                emptyList()
            }
            val artistResults = if (needsArtists) {
                songs.asSequence()
                    .flatMap { song ->
                        val names = if (showAlbumArtists) {
                            (artistNamesForSong(song, parseFeaturedArtists) +
                                com.ella.music.data.splitArtistNames(song.albumArtist))
                                .distinctBy { it.tagIdentityKey() }
                        } else {
                            artistNamesForSong(song, parseFeaturedArtists)
                        }
                        names.asSequence()
                            .filter { it.isNotBlank() && it.contains(trimmedQuery, ignoreCase = true) }
                            .map { it to song }
                    }
                    .groupBy { it.first.tagIdentityKey() }
                    .values
                    .map { pairs ->
                        val name = pairs.first().first
                        val participatingSongs = pairs.map { it.second }.distinctBy { it.searchIdentityKey() }
                        // Album artists may appear on a release even when they do not perform a
                        // given track. Match the artist page: the song count only includes tracks
                        // whose *song artist* actually contains this artist.
                        val artistSongs = participatingSongs.filter { song ->
                            song.artist.matchesArtistName(name)
                        }
                        ArtistSearchResult(
                            artist = com.ella.music.data.model.Artist(
                                name = name,
                                songCount = artistSongs.size,
                                albumCount = participatingSongs.map { it.albumIdentityId() }.distinct().size
                            ),
                            representativeSong = artistSongs.firstOrNull() ?: participatingSongs.firstOrNull(),
                            participatedAlbumCount = participatingSongs.map { it.albumIdentityId() }.distinct().size
                        )
                    }
                    .sortedBy { it.artist.name.lowercase() }
            } else {
                emptyList()
            }
            val playlistResults = if (needsPlaylists) {
                playlists.filter { playlist ->
                    playlist.name.contains(trimmedQuery, ignoreCase = true) ||
                        playlist.songs.any { song ->
                            song.title.contains(trimmedQuery, ignoreCase = true) ||
                                song.artist.contains(trimmedQuery, ignoreCase = true) ||
                                song.album.contains(trimmedQuery, ignoreCase = true)
                        }
                }
            } else {
                emptyList()
            }
            val categoryResults = requestedCategoryTypes.associateWith { type ->
                mainViewModel.getMetadataCategoryItems(songs, type)
                    .filter { it.name.contains(trimmedQuery, ignoreCase = true) }
            }
            LibrarySearchFacetResults(
                albums = albumResults,
                artists = artistResults,
                playlists = playlistResults,
                categoriesByType = categoryResults
            )
        }
        saveCachedLibrarySearchFacetResults(facetCacheKey, result)
        value = result
        } finally {
            facetPending = false
        }
    }
    val visibleFacetResults = if (duplicatesOnlyActive || contentFilters.hasActiveFilter) {
        LibrarySearchFacetResults()
    } else {
        facetResults
    }
    val albumResults = visibleFacetResults.albums
    val artistResults = visibleFacetResults.artists
    val playlistResults = visibleFacetResults.playlists
    val folderPlaylists by settingsManager.folderPlaylists.collectAsState(initial = emptyList())
    val folderPlaylistResults = remember(folderPlaylists, trimmedQuery, filter, searchAllCategoryTypes, duplicatesOnlyActive, contentFilters) {
        if (trimmedQuery.isBlank() || duplicatesOnlyActive || contentFilters.hasActiveFilter ||
            (filter != SearchFilter.FolderPlaylists && (filter != SearchFilter.All || "folder_playlist" !in searchAllCategoryTypes))) emptyList()
        else folderPlaylists.filter { it.name.contains(trimmedQuery, ignoreCase = true) }
    }
    val categoryResultsByType = visibleFacetResults.categoriesByType
    val categoryResultsCount = remember(categoryResultsByType) { categoryResultsByType.values.sumOf { it.size } }
    val visibleAlbumCount = if (filter in listOf(SearchFilter.All, SearchFilter.Albums)) albumResults.size else 0
    val visibleArtistCount = if (filter in listOf(SearchFilter.All, SearchFilter.Artists)) artistResults.size else 0
    val visiblePlaylistCount = if (filter in listOf(SearchFilter.All, SearchFilter.Playlists)) playlistResults.size else 0
    val songResultGroups = remember(songResults, filter, searchAllSongMatchTypes) {
        val groupOrder = SearchSongMatchType.entries
            .map { it.labelRes }
            .distinct()
        songResults
            .flatMap { it.toSearchGroupEntries(filter, searchAllSongMatchTypes) }
            .groupBy({ it.first }, { it.second })
            .map { it.key to it.value }
            .sortedBy { (labelRes, _) -> groupOrder.indexOf(labelRes).takeIf { it >= 0 } ?: Int.MAX_VALUE }
    }
    val displayedSongResults = remember(songResultGroups) {
        songResultGroups
            .flatMap { (_, entries) -> entries.map { it.result } }
            .distinctBy { it.song.searchIdentityKey() }
    }
    val visibleResultCount = displayedSongResults.size + visibleAlbumCount + visibleArtistCount + visiblePlaylistCount + categoryResultsCount + folderPlaylistResults.size

    // Any producer still walking the library keeps the pane in its loading state so the
    // "all results loaded" footer only appears once every section has finished.
    val resultsStillLoading = contentFilterPending || contentIndexPending || duplicatesPending ||
        songSearchPending || facetPending || (useLocalSnapshot && localSnapshot == null)

    LaunchedEffect(filter, trimmedQuery) {
        selection.finishSelectionMode()
    }

    val displayedSongKeys = remember(displayedSongResults) {
        displayedSongResults.map { it.song.searchIdentityKey() }
    }
    val displayedSongIndexByKey = remember(displayedSongKeys) {
        buildMap {
            displayedSongKeys.forEachIndexed { index, key -> put(key, index) }
        }
    }
    val rangeSelectionAvailable = selection.isRangeSelectionAvailable(displayedSongIndexByKey)

    fun toggleSelectAllSongResults() {
        val allKeys = displayedSongResults.mapTo(mutableSetOf()) { it.song.searchIdentityKey() }
        selection.selectedIds = if (allKeys.isNotEmpty() && allKeys.all { it in selection.selectedIds }) {
            selection.rangeAnchorId = null
            selection.rangeTargetId = null
            emptySet()
        } else {
            selection.rangeAnchorId = displayedSongResults.firstOrNull()?.song?.searchIdentityKey()
            selection.rangeTargetId = displayedSongResults.lastOrNull()?.song?.searchIdentityKey()
            allKeys
        }
    }

    fun selectedSearchSongs(): List<Song> =
        displayedSongResults
            .map { it.song }
            .distinctBy { it.searchIdentityKey() }
            .filter { it.searchIdentityKey() in selection.selectedIds }

    fun selectedOrToast(): List<Song> {
        val selected = selectedSearchSongs()
        if (selected.isEmpty()) {
            context.toast(R.string.library_select_songs_first)
        }
        return selected
    }

    fun commitSearch(text: String = query) {
        val value = text.trim()
        if (value.isBlank()) return
        history = saveSearchHistory(context, value)
    }

    fun songsForActionTarget(target: SearchActionTarget): List<Song> = when (target) {
        is SearchActionTarget.AlbumTarget -> mainViewModel.getSongsForAlbum(target.album.id)
        is SearchActionTarget.ArtistTarget -> mainViewModel.getSongsForArtist(
            artistName = target.artist.name,
            includeAlbumArtist = showAlbumArtists
        )
        is SearchActionTarget.PlaylistTarget -> mainViewModel.playlistSongs(target.playlist)
        is SearchActionTarget.FolderPlaylistTarget -> songs.songsForFolderPlaylist(target.playlist.folders)
        is SearchActionTarget.CategoryTarget -> mainViewModel.getSongsForMetadataCategory(target.type, target.item.name)
    }

    fun shortcutRouteForActionTarget(target: SearchActionTarget): String = when (target) {
        is SearchActionTarget.AlbumTarget -> Screen.AlbumDetail.createRoute(target.album.id)
        is SearchActionTarget.ArtistTarget -> Screen.ArtistDetail.createRoute(target.artist.name)
        is SearchActionTarget.PlaylistTarget -> Screen.PlaylistDetail.createRoute(target.playlist.id)
        is SearchActionTarget.FolderPlaylistTarget -> Screen.FolderPlaylistDetail.createRoute(target.playlist.id)
        is SearchActionTarget.CategoryTarget -> Screen.MetadataCategoryDetail.createRoute(target.type, target.item.name)
    }

    fun shortcutIdForActionTarget(target: SearchActionTarget): String = when (target) {
        is SearchActionTarget.AlbumTarget -> "album_${target.album.id}"
        is SearchActionTarget.ArtistTarget -> "artist_${target.artist.name.tagIdentityKey()}"
        is SearchActionTarget.PlaylistTarget -> "playlist_${target.playlist.id}"
        is SearchActionTarget.FolderPlaylistTarget -> "folder_playlist_${target.playlist.id}"
        is SearchActionTarget.CategoryTarget -> "category_${target.type}_${target.item.name.tagIdentityKey()}"
    }

    val resolvedSearchAutoFocus = when {
        autoFocusSearch -> true
        !initialQuery.isNullOrBlank() -> false
        else -> autoShowSearchKeyboard
    }

    var queryInitialized by remember(initialQuery) { mutableStateOf(false) }
    LaunchedEffect(searchActive, initialQuery) {
        if (!searchActive || queryInitialized) return@LaunchedEffect
        val incoming = initialQuery?.trim()?.takeIf { it.isNotBlank() }
        if (incoming != null) {
            updateQuery(incoming)
            history = saveSearchHistory(context, incoming)
            searchDock?.selectAll = false
            searchDock?.let { it.selectionRequestKey++ }
            queryInitialized = true
            return@LaunchedEffect
        }
        val behavior = settingsManager.searchReopenBehavior.first()
        val next = applySearchReopenQuery(behavior, query, null)
        updateQuery(next)
        searchDock?.selectAll = searchReopenSelectsQuery(behavior, next)
        searchDock?.let { it.selectionRequestKey++ }
        queryInitialized = true
    }

    val searchOwner = remember { Any() }
    DisposableEffect(searchDock, searchOwner) {
        onDispose { searchDock?.unbind(searchOwner) }
    }
    SideEffect {
        searchDock?.let { dock ->
            if (searchActive) dock.bind(searchOwner, resolvedSearchAutoFocus) { commitSearch() }
            else dock.unbind(searchOwner)
        }
    }

    val imeVisible = WindowInsets.isImeVisible
    BackHandler {
        if (imeVisible) {
            keyboardController?.hide()
            focusManager.clearFocus()
        } else if (selection.selectionMode) {
            selection.finishSelectionMode()
        } else {
            onBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ellaPageBackground())
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        if (useTopSearchBar) {
            LibrarySearchTopBar(
                query = query,
                autoFocus = resolvedSearchAutoFocus,
                active = searchActive,
                autoSelectAll = searchDock?.selectAll == true,
                selectionRequestKey = searchDock?.selectionRequestKey ?: 0,
                onAutoSelectAllConsumed = { searchDock?.selectAll = false },
                showBackButton = showBackButton,
                onBack = onBack,
                onQueryChange = { updateQuery(it) },
                onSearch = { commitSearch() }
            )
        }
        LibrarySearchFilterBar(
            filter = filter,
            trimmedQuery = trimmedQuery,
            duplicatesOnlyActive = duplicatesOnlyActive,
            songOnlyResults = duplicatesOnlyActive || contentFilters.hasActiveFilter,
            songResultsCount = displayedSongResults.size,
            albumResultsCount = albumResults.size,
            artistResultsCount = artistResults.size,
            playlistResultsCount = playlistResults.size,
            folderPlaylistResultsCount = folderPlaylistResults.size,
            categoryResultsByType = categoryResultsByType,
            onFilterChange = { item ->
                filter = item
                if (!item.supportsDuplicateFilter) duplicatesOnly = false
                if (item == SearchFilter.MusicVideos) {
                    musicVideoOnly = false
                    localMusicVideoOnly = false
                    onlineMusicVideoOnly = false
                    mvFiltersExpanded = true
                } else {
                    musicVideoOnly = false
                    localMusicVideoOnly = false
                    onlineMusicVideoOnly = false
                    mvFiltersExpanded = false
                }
            }
        )
        LibrarySearchContentFilterBar(
            visible = filter.supportsDuplicateFilter || filter == SearchFilter.MusicVideos,
            musicVideoTab = filter == SearchFilter.MusicVideos,
            duplicatesOnly = duplicatesOnly,
            onDuplicatesToggle = { duplicatesOnly = !duplicatesOnly },
            filters = contentFilters,
            mvExpanded = mvFiltersExpanded,
            onNoLyricsChange = { noLyricsOnly = it },
            onTtmlLyricsChange = { ttmlLyricsOnly = it },
            onMusicVideoChange = { enabled ->
                if (filter == SearchFilter.MusicVideos) {
                    musicVideoOnly = false
                    localMusicVideoOnly = false
                    onlineMusicVideoOnly = false
                    mvFiltersExpanded = enabled
                } else {
                    musicVideoOnly = enabled
                    localMusicVideoOnly = false
                    onlineMusicVideoOnly = false
                    mvFiltersExpanded = enabled
                }
            },
            onLocalMusicVideoChange = { enabled ->
                musicVideoOnly = false
                localMusicVideoOnly = enabled
                mvFiltersExpanded = true
            },
            onOnlineMusicVideoChange = { enabled ->
                musicVideoOnly = false
                onlineMusicVideoOnly = enabled
                mvFiltersExpanded = true
            },
            onDynamicCoverChange = { dynamicCoverOnly = it },
            onContentFilterInteraction = {
                keyboardController?.hide()
                focusManager.clearFocus()
            }
        )
        if (selection.selectionMode) {
            LibrarySearchSelectionToolbar(
                selectedCount = selection.selectedIds.size,
                totalCount = displayedSongResults.size,
                rangeEnabled = rangeSelectionAvailable,
                allSelected = displayedSongResults.isNotEmpty() && displayedSongResults.all { it.song.searchIdentityKey() in selection.selectedIds },
                onRangeSelect = { selection.applyRangeSelection(displayedSongKeys, displayedSongIndexByKey) },
                onSelectAll = ::toggleSelectAllSongResults,
                onInvertSelection = { selection.invertSelection(displayedSongKeys) },
                onBatchEdit = {
                    val selected = selectedOrToast()
                    if (selected.isNotEmpty()) batchEditSongs = selected
                },
                onPlayNext = {
                    val selected = selectedOrToast()
                    if (selected.isNotEmpty()) {
                        playerViewModel.playNext(selected)
                        context.toast(R.string.song_more_added_to_play_next)
                        selection.finishSelectionMode()
                    }
                },
                onAddToPlaylist = {
                    val selected = selectedOrToast()
                    if (selected.isNotEmpty()) {
                        playlistPickerSongs = selected
                    }
                },
                onAddToQueue = {
                    val selected = selectedOrToast()
                    if (selected.isNotEmpty()) {
                        playerViewModel.addToPlaylist(selected)
                        context.toast(R.string.song_more_added_to_queue)
                        selection.finishSelectionMode()
                    }
                },
                onShare = {
                    val selected = selectedOrToast()
                    if (selected.isNotEmpty()) {
                        com.ella.music.ui.components.shareLocalSongs(context, selected)
                    }
                },
                onDelete = {
                    val selected = selectedOrToast()
                    if (selected.isNotEmpty()) pendingDeleteSongs = selected
                },
                onFinishSelection = selection::finishSelectionMode
            )
        }
        LibrarySearchResultsPane(
            mainViewModel = mainViewModel,
            playerViewModel = playerViewModel,
            songs = songs,
            libraryCacheLoaded = libraryCacheLoaded,
            currentSong = currentSong,
            showPlayNextInLists = showPlayNextInLists,
            songRatingDisplayMode = songRatingDisplayMode,
            excludeSearchResultsFromPlaylist = excludeSearchResultsFromPlaylist,
            searchClickPlaybackMode = searchClickPlaybackMode,
            filter = filter,
            trimmedQuery = trimmedQuery,
            duplicatesOnlyActive = duplicatesOnlyActive,
            hasActiveContentFilter = contentFilters.hasActiveFilter,
            contentFilterPending = resultsStillLoading,
            history = history,
            selectionMode = selection.selectionMode,
            selectedSongKeys = selection.selectedIds,
            onSongSelectionChange = { selection.selectedIds = it; selection.rangeAnchorId = null; selection.rangeTargetId = null },
            songSelectionAvailable = songSelectionAvailable,
            songResults = displayedSongResults,
            songResultGroups = songResultGroups,
            albumResults = albumResults,
            artistResults = artistResults,
            playlistResults = playlistResults,
            folderPlaylistResults = folderPlaylistResults,
            categoryResultsByType = categoryResultsByType,
            artistCoverFolderUri = artistCoverFolderUri,
            visibleResultCount = visibleResultCount,
            onSelectHistory = { item ->
                updateQuery(item)
                duplicatesOnly = false
                commitSearch(item)
                keyboardController?.hide()
                focusManager.clearFocus()
            },
            onDeleteHistory = { item ->
                history = history - item
                saveSearchHistory(context, history)
            },
            onClearHistoryRequest = { showClearHistoryConfirm = true },
            onToggleSongSelection = { song -> selection.toggleSelection(song.searchIdentityKey()) },
            onEnterSongSelection = { song ->
                selection.selectionMode = true
                val songKey = song.searchIdentityKey()
                selection.selectedIds = selection.selectedIds + songKey
                selection.updateRangeAnchorsForManualSelection(songKey, selectedNow = true)
            },
            onSongAction = { actionSong = it },
            onActionTarget = { actionTarget = it },
            onCommitSearch = {
                commitSearch()
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
            },
            onNavigateToAlbum = onNavigateToAlbum,
            onNavigateToArtist = onNavigateToArtist,
            onNavigateToPlaylist = onNavigateToPlaylist,
            onNavigateToMetadataCategory = onNavigateToMetadataCategory,
            onNavigateToPlayer = onNavigateToPlayer
        )
    }

    com.ella.music.ui.category.SongBatchEditSheetHost(batchEditSongs, mainViewModel) { batchEditSongs = null }
    LibrarySearchAuxiliarySurfaces(
        mainViewModel = mainViewModel,
        playerViewModel = playerViewModel,
        settingsManager = settingsManager,
        allSongs = songs,
        playlists = playlists,
        blockedFolders = blockedFolders,
        actionSong = actionSong,
        onActionSongChange = { actionSong = it },
        actionTarget = actionTarget,
        onActionTargetChange = { actionTarget = it },
        playlistPickerSongs = playlistPickerSongs,
        onPlaylistPickerSongsChange = { playlistPickerSongs = it },
        createPlaylistSongs = createPlaylistSongs,
        onCreatePlaylistSongsChange = { createPlaylistSongs = it },
        showClearHistoryConfirm = showClearHistoryConfirm,
        onShowClearHistoryConfirmChange = { showClearHistoryConfirm = it },
        onClearHistoryConfirmed = {
            history = emptyList()
            saveSearchHistory(context, emptyList())
        },
        pendingDeleteSongs = pendingDeleteSongs,
        onPendingDeleteSongsChange = { pendingDeleteSongs = it },
        onRequestDeleteSongs = requestDeleteSongs,
        onFinishSelectionMode = selection::finishSelectionMode,
        songsForActionTarget = ::songsForActionTarget,
        shortcutIdForActionTarget = ::shortcutIdForActionTarget,
        shortcutRouteForActionTarget = ::shortcutRouteForActionTarget,
        onNavigateToAlbum = onNavigateToAlbum,
        onNavigateToArtist = onNavigateToArtist
    )
}
