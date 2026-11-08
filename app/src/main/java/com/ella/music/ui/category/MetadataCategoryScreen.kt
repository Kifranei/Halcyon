package com.ella.music.ui.category

import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.dragSelectList
import com.ella.music.ui.components.dragSelectGrid

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import com.ella.music.ui.components.rememberBackgroundBrowseCalculation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.ella.music.R
import com.ella.music.data.CategoryResumeKeys
import com.ella.music.data.CustomMetadataCategory
import com.ella.music.data.customCategoryIsAlbum
import com.ella.music.data.customCategoryTagKey
import com.ella.music.data.model.Song
import com.ella.music.data.model.playlistIdentityKey
import com.ella.music.data.playbackSourcesForSongs
import com.ella.music.ui.LibrarySortUiState
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.MetadataCategoryItem
import com.ella.music.viewmodel.PlayerViewModel
import com.ella.music.ui.components.rememberLibrarySelectionState
import com.ella.music.ui.components.rememberSongDeleteRequester
import com.ella.music.ui.components.DirectionalSortField
import com.ella.music.ui.components.EllaSearchBar
import com.ella.music.ui.components.EllaCenteredLoadingIndicator
import com.ella.music.ui.components.FastIndexBar
import com.ella.music.ui.components.FloatingSelectionControls
import com.ella.music.ui.components.LazyGridScrollIndicator
import com.ella.music.ui.components.rememberSearchGridState
import com.ella.music.ui.components.rememberSettledActiveGridState
import com.ella.music.ui.components.preserveScrollPositionAcrossReorder
import com.ella.music.ui.components.LocalTopBarBlurStyle
import com.ella.music.ui.components.ShuffleAllSummaryButton
import com.ella.music.ui.components.SortSummaryHeader
import com.ella.music.data.SettingsManager
import com.ella.music.ui.components.LibraryFloatingControlsBottomPadding
import com.ella.music.ui.components.LibraryFloatingControlsEndPadding
import com.ella.music.ui.components.SideIndexListEndPadding
import com.ella.music.ui.components.SortDropdownMenu
import com.ella.music.ui.components.directionalSortDropdownItems
import com.ella.music.ui.components.ellaPageBackground
import com.ella.music.ui.folder.toFolderSettingList
import com.ella.music.ui.listmodel.SortDirection
import com.ella.music.ui.settings.findComponentActivity
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import com.ella.music.ui.components.EllaSmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import com.ella.music.ui.components.GlassChevronBackwardIcon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ella.music.data.tagIdentityKey
import com.ella.music.ui.components.AddToPlaylistSheet
import com.ella.music.ui.components.ConfirmDangerDialog
import com.ella.music.ui.components.CreatePlaylistAndAddSheet
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.components.createPlaylistOrShowDuplicateToast
import com.ella.music.ui.components.requestPinnedEllaShortcut
import com.ella.music.ui.components.shareLocalSongs
import com.ella.music.ui.folder.FolderActionSheet
import com.ella.music.ui.folder.FolderBlockDialog
import com.ella.music.ui.folder.LinkToFolderPlaylistSheet
import com.ella.music.ui.folder.normalizeFolderPath
import com.ella.music.ui.navigation.Screen
import com.ella.music.ui.components.ellaLayerBackdrop
import java.util.Locale

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun MetadataCategoryScreen(
    type: String,
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    showBackButton: Boolean = true,
    onCategoryClick: (String) -> Unit
) {
    val context = LocalContext.current
    val requestDeleteSongs = rememberSongDeleteRequester(mainViewModel)
    val songs by mainViewModel.songs.collectAsState()
    val libraryCacheLoaded by mainViewModel.libraryCacheLoaded.collectAsState()
    val nameSplitRevision by com.ella.music.data.NameSplitConfigStore.revision.collectAsState()
    val items by produceState<List<MetadataCategoryItem>?>(null, type, songs, nameSplitRevision) {
        value = withContext(Dispatchers.Default) { mainViewModel.getMetadataCategoryItems(type) }
    }
    val resolvedItems = items.orEmpty()
    var sortExpanded by remember { mutableStateOf(false) }
    val sortIndexFlow = remember(type) { mainViewModel.settingsManager.metadataCategorySortIndex(type) }
    val sortIndex by sortIndexFlow.collectAsState(initial = LibrarySortUiState.metadataCategorySortIndex(type))
    val availableSortModes = remember(type, nameSplitRevision) { MetadataCategorySortMode.entries.filter { it.availableFor(type) } }
    val sortMode = availableSortModes.getOrElse(sortIndex) { MetadataCategorySortMode.Name }
    val sortedItems by rememberBackgroundBrowseCalculation(emptyList<MetadataCategoryItem>(), resolvedItems, type, sortMode) { resolvedItems.sortedForCategory(type, sortMode) }
    val playlists by mainViewModel.playlists.collectAsState()
    val scanExcludeFolders by mainViewModel.settingsManager.scanExcludeFolders.collectAsState(initial = "")
    val blockedFolders = remember(scanExcludeFolders) { scanExcludeFolders.toFolderSettingList() }
    val pinnedCategoryKeys by mainViewModel.settingsManager
        .pinnedKeysFlow("category:$type")
        .collectAsState(initial = emptyList())
    val pinnedOrderedItems = remember(sortedItems, pinnedCategoryKeys) {
        if (pinnedCategoryKeys.isEmpty()) {
            sortedItems
        } else {
            val pinnedRank = pinnedCategoryKeys.withIndex().associate { it.value to it.index }
            val pinnedSet = pinnedRank.keys
            val pinned = sortedItems
                .filter { it.name in pinnedSet }
                .sortedBy { pinnedRank[it.name] ?: Int.MAX_VALUE }
            pinned + sortedItems.filterNot { it.name in pinnedSet }
        }
    }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val selection = rememberLibrarySelectionState<String>()
    var categoryMenuItem by remember { mutableStateOf<MetadataCategoryItem?>(null) }
    var batchCategory by rememberSaveable(type) { mutableStateOf<String?>(null) }
    var folderToBlock by remember { mutableStateOf<String?>(null) }
    var playlistPickerSongs by remember { mutableStateOf<List<Song>?>(null) }
    var batchEditSongs by remember { mutableStateOf<List<Song>?>(null) }
    var createPlaylistSongs by remember { mutableStateOf<List<Song>?>(null) }
    var pendingDeleteSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var associateFolderPaths by remember { mutableStateOf<List<String>?>(null) }
    val folderPlaylists by mainViewModel.settingsManager.folderPlaylists.collectAsState(initial = emptyList())
    val librarySongs by mainViewModel.songs.collectAsState()
    val displayedItems = remember(pinnedOrderedItems, searchQuery, type) {
        val query = searchQuery.trim()
        if (query.isBlank()) {
            pinnedOrderedItems
        } else {
            pinnedOrderedItems.filter { it.matchesCategorySearch(query, type) }
        }
    }
    val gridColumns by mainViewModel.settingsManager.categoryGridColumns.collectAsState(initial = 2)
    val customCategories by mainViewModel.settingsManager.customMetadataCategories.collectAsState(initial = emptyList())
    val customCategory = remember(customCategories, type) { customCategories.firstOrNull { it.type == type } }
    val artistCoverFolderUri by mainViewModel.settingsManager.artistCoverFolderUri.collectAsState(initial = "")
    val configuration = LocalConfiguration.current
    val customCategoryStyle = customCategory?.style
    val customAlbumMergeFields = customCategory
        ?.takeIf { customCategoryIsAlbum(it.tagKey) }
        ?.albumMergeFields
    val safeGridColumns = if (type.usesSingleColumnCategory() || customCategoryStyle == CustomMetadataCategory.STYLE_LIST) {
        1
    } else if (configuration.smallestScreenWidthDp >= 600) {
        gridColumns.coerceIn(5, 8)
    } else {
        gridColumns.coerceIn(1, 4)
    }
    val pageBackground = ellaPageBackground()
    // #784: with the flat top bar the old fixed summary row returns and the count leaves the title.
    val topBarBlurOff = LocalTopBarBlurStyle.current == SettingsManager.TOP_BAR_BLUR_OFF
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    // #777: expanded search gets its own scroll container — a "search page" inside
    // the screen — so result scrolling can never overwrite the page position.
    val searchGridState = rememberSearchGridState(searchExpanded, searchQuery)
    val activeGridState = rememberSettledActiveGridState(searchExpanded, searchGridState, gridState, displayedItems.size)
    val scope = rememberCoroutineScope()
    val saveScope = context.findComponentActivity()?.lifecycleScope ?: scope
    val currentSelectionKeys = remember(displayedItems) { displayedItems.map { it.name } }
    val currentSelectionIndexByName = remember(currentSelectionKeys) {
        buildMap {
            currentSelectionKeys.forEachIndexed { index, name -> put(name, index) }
        }
    }
    fun selectedActionSongs(): List<Song> =
        selection.selectedIds
            .asSequence()
            .flatMap { categoryName -> mainViewModel.getSongsForMetadataCategory(type, categoryName).asSequence() }
            .distinctBy { it.playlistIdentityKey() }
            .toList()
    fun selectedActionSongSources(): Map<String, String> =
        playbackSourcesForSongs(
            selection.selectedIds.map { categoryName ->
                CategoryResumeKeys.metadata(type, categoryName) to
                    mainViewModel.getSongsForMetadataCategory(type, categoryName)
            }
        )
    fun visibleCategorySongSources(): Map<String, String> =
        playbackSourcesForSongs(
            displayedItems.map { item ->
                CategoryResumeKeys.metadata(type, item.name) to
                    mainViewModel.getSongsForMetadataCategory(type, item.name)
            }
        )
    fun toggleSelectAllVisibleItems() {
        if (currentSelectionKeys.isEmpty()) return
        val visible = currentSelectionKeys.toSet()
        if (visible.all { it in selection.selectedIds }) {
            selection.selectedIds = selection.selectedIds - visible
            selection.rangeAnchorId = null
            selection.rangeTargetId = null
        } else {
            selection.selectedIds = selection.selectedIds + visible
        }
        selection.selectionMode = selection.selectedIds.isNotEmpty()
    }
    val selectedVisibleCount = remember(selection.selectedIds, currentSelectionKeys) {
        currentSelectionKeys.count { it in selection.selectedIds }
    }
    val rangeSelectionAvailable = remember(currentSelectionIndexByName, selection.selectedIds, selection.rangeAnchorId, selection.rangeTargetId) {
        selection.isRangeSelectionAvailable(currentSelectionIndexByName)
    }
    val displayedCategoryNames = remember(displayedItems) { displayedItems.map { it.name } }
    val randomCategorySongs by produceState(emptyList<Song>(), type, songs, displayedCategoryNames) {
        value = withContext(Dispatchers.Default) {
            mainViewModel.getSongsForMetadataCategories(type, displayedCategoryNames)
        }
    }
    BackHandler(enabled = selection.selectionMode || sortExpanded || searchExpanded || folderToBlock != null) {
        when {
            folderToBlock != null -> folderToBlock = null
            selection.selectionMode -> selection.finishSelectionMode()
            searchExpanded -> {
                searchExpanded = false
                searchQuery = ""
            }
            sortExpanded -> sortExpanded = false
        }
    }
    LaunchedEffect(selection.selectionMode, currentSelectionKeys) {
        if (!selection.selectionMode) return@LaunchedEffect
        val visibleKeys = currentSelectionKeys.toSet()
        selection.selectedIds = selection.selectedIds.filterTo(linkedSetOf()) { it in visibleKeys }
    }
    LaunchedEffect(type, sortIndex) {
        LibrarySortUiState.updateMetadataCategorySortIndex(type, sortIndex)
    }

    val categoryBackdrop = rememberLayerBackdrop()
    Scaffold(
        containerColor = pageBackground,
        topBar = {
            EllaSmallTopAppBar(
                backdrop = categoryBackdrop,
                enableProgressiveBlur = true,
                title = if (selection.selectionMode) {
                    context.getString(R.string.library_selected_fraction, selection.selectedIds.size, currentSelectionKeys.size)
                } else if (topBarBlurOff) {
                    type.categoryTitle()
                } else {
                    "${type.categoryTitle()} (${displayedItems.size})"
                },
                color = pageBackground,
                navigationIcon = {
                    if (showBackButton) {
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
                onDoubleTapTitle = { scope.launch { activeGridState.animateScrollToItem(0) } },
                actions = {
                    if (selection.selectionMode) {
                        IconButton(onClick = {
                            val keys = selection.selectedIdsInSelectionOrder()
                            if (keys.isNotEmpty()) {
                                scope.launch {
                                    mainViewModel.settingsManager.pinKeysInOrder("category:$type", keys)
                                }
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
                            val selectedSongs = selectedActionSongs()
                            if (selectedSongs.isEmpty()) {
                                Toast.makeText(context, context.getString(R.string.library_select_songs_first), Toast.LENGTH_SHORT).show()
                            } else {
                                batchEditSongs = selectedSongs
                            }
                        })
                        IconButton(onClick = {
                            val selectedSongs = selectedActionSongs()
                            if (selectedSongs.isEmpty()) {
                                Toast.makeText(context, context.getString(R.string.library_select_songs_first), Toast.LENGTH_SHORT).show()
                            } else {
                                playerViewModel.playNext(selectedSongs, selectedActionSongSources())
                                Toast.makeText(context, context.getString(R.string.song_more_added_to_play_next), Toast.LENGTH_SHORT).show()
                                selection.finishSelectionMode()
                            }
                        }) {
                            com.ella.music.ui.components.PlayNextActionIcon(
                                contentDescription = stringResource(R.string.song_more_play_next),
                                tint = MiuixTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val selectedSongs = selectedActionSongs()
                            if (selectedSongs.isEmpty()) {
                                Toast.makeText(context, context.getString(R.string.library_select_songs_first), Toast.LENGTH_SHORT).show()
                            } else {
                                playlistPickerSongs = selectedSongs
                            }
                        }) {
                            com.ella.music.ui.components.AddToPlaylistActionIcon(
                                contentDescription = stringResource(R.string.song_more_add_to_playlist),
                                tint = MiuixTheme.colorScheme.primary
                            )
                        }
                        if (type != "folder") {
                            IconButton(onClick = {
                                val selectedSongs = selectedActionSongs()
                                if (selectedSongs.isEmpty()) {
                                    Toast.makeText(context, context.getString(R.string.library_select_songs_first), Toast.LENGTH_SHORT).show()
                                } else {
                                    pendingDeleteSongs = selectedSongs
                                }
                            }) {
                                Icon(
                                    imageVector = EllaIcons.Delete,
                                    contentDescription = stringResource(R.string.common_delete),
                                    tint = Color(0xFFE5484D),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    } else {
                        if (!topBarBlurOff && randomCategorySongs.isNotEmpty()) {
                            IconButton(onClick = {
                                playerViewModel.setShuffledPlaylist(
                                    randomCategorySongs,
                                    0,
                                    songSources = visibleCategorySongSources()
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
                        }) {
                            Icon(
                                imageVector = EllaIcons.SelectAll,
                                contentDescription = stringResource(R.string.common_multi_select),
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        IconButton(onClick = {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) searchQuery = ""
                        }) {
                            Icon(
                                imageVector = EllaIcons.Search,
                                contentDescription = stringResource(R.string.common_search),
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        SortDropdownMenu(
                            items = directionalSortDropdownItems(
                                fields = availableSortModes
                                    .map { it.sortField() }
                                    .distinct()
                                    .map { field ->
                                        DirectionalSortField(
                                            field = field,
                                            text = field.displayLabel(type),
                                            defaultDirection = when (field) {
                                                MetadataCategorySortField.Name,
                                                MetadataCategorySortField.AlbumArtist,
                                                MetadataCategorySortField.Artist,
                                                MetadataCategorySortField.Composer -> SortDirection.Ascending
                                                MetadataCategorySortField.DateModified,
                                                MetadataCategorySortField.SongCount,
                                                MetadataCategorySortField.AlbumCount,
                                                MetadataCategorySortField.Duration,
                                                MetadataCategorySortField.ReleaseDate -> SortDirection.Descending
                                            },
                                            supportsAscending = true,
                                            supportsDescending = true
                                        )
                                    },
                                selectedField = sortMode.sortField(),
                                selectedDirection = if (sortMode.isDescending()) SortDirection.Descending else SortDirection.Ascending,
                                ascendingSummary = stringResource(R.string.common_sort_ascending),
                                descendingSummary = stringResource(R.string.common_sort_descending)
                            ) { field, direction ->
                                val mode = field.toMode(direction == SortDirection.Descending)
                                val nextSortIndex = availableSortModes.indexOf(mode)
                                LibrarySortUiState.updateMetadataCategorySortIndex(type, nextSortIndex)
                                saveScope.launch { mainViewModel.settingsManager.setMetadataCategorySortIndex(type, nextSortIndex) }
                            }
                        )
                    }
                },
                bottomContent = {
                    if (topBarBlurOff) {
                        SortSummaryHeader(
                            text = "${type.categoryCountSummary(displayedItems.size)} · ${sortMode.displayLabel(type)}",
                            leadingContent = {
                                ShuffleAllSummaryButton(
                                    visible = !selection.selectionMode && randomCategorySongs.isNotEmpty(),
                                    onClick = {
                                        playerViewModel.setShuffledPlaylist(
                                            randomCategorySongs,
                                            0,
                                            songSources = visibleCategorySongSources()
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
                            placeholder = stringResource(R.string.category_search_placeholder, type.categoryTitle()),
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
                .ellaLayerBackdrop(categoryBackdrop)
                .background(pageBackground)
        ) {
        if (com.ella.music.ui.components.showLibraryLoadingPlaceholder(
                libraryCacheLoaded = libraryCacheLoaded,
                contentResolved = items != null,
                isEmpty = displayedItems.isEmpty()
            )
        ) {
            EllaCenteredLoadingIndicator(modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()))
        } else if (displayedItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(top = com.ella.music.ui.components.ellaSmallTopBarHeight()), contentAlignment = Alignment.Center) {
                Text(
                    text = if (searchQuery.isBlank()) stringResource(R.string.category_empty_hint, type.categoryTitle()) else stringResource(R.string.category_no_match, type.categoryTitle()),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 14.sp
                )
            }
        } else {
            // A-Z index bar for the single-column person categories when
            // sorted by name, mirroring the artists list.
            val categoryIndexSortField = sortMode.sortField()
            val customAlbumPersonIndex = customCategoryIsAlbum(customCategoryTagKey(type).orEmpty()) &&
                categoryIndexSortField in setOf(
                    MetadataCategorySortField.AlbumArtist,
                    MetadataCategorySortField.Artist,
                    MetadataCategorySortField.Composer
                )
            val showCategoryIndexBar = (type in PERSON_METADATA_CATEGORY_TYPES || type == "folder" || type.startsWith("tag_")) &&
                (categoryIndexSortField == MetadataCategorySortField.Name || customAlbumPersonIndex) &&
                displayedItems.size > 30
            val categoryIndexLetters = remember(displayedItems, showCategoryIndexBar, type, sortMode) {
                if (showCategoryIndexBar) displayedItems.map { it.categoryIndexLetter(type, sortMode) } else emptyList()
            }
            val categoryIndexTargets = remember(categoryIndexLetters) {
                buildMap {
                    categoryIndexLetters.forEachIndexed { index, letter -> putIfAbsent(letter, index) }
                }
            }
            val showCategorySideIndex = displayedItems.size > 30
            Box(modifier = Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(safeGridColumns),
                    state = activeGridState,
                    modifier = Modifier.fillMaxSize().dragSelectGrid(activeGridState, selection, currentSelectionKeys),
                    contentPadding = PaddingValues(
                        top = paddingValues.calculateTopPadding() + 8.dp,
                        end = if (showCategorySideIndex) SideIndexListEndPadding else 0.dp,
                        bottom = 120.dp
                    )
                ) {
                    items(displayedItems, key = { it.name }) { item ->
                        val coverSong = item.representativeSong
                        val albumArtUri = remember(coverSong?.albumId, item.coverAlbumIds) {
                            coverSong?.albumId?.takeIf { it > 0L }?.let(mainViewModel::getAlbumArtUri)
                                ?: item.coverAlbumIds.firstOrNull()?.let(mainViewModel::getAlbumArtUri)
                        }
                        MetadataCategoryCard(
                            type = type,
                            item = item,
                            sortMode = sortMode,
                            albumArtUri = albumArtUri,
                            representativeSong = coverSong,
                            mainViewModel = mainViewModel,
                            artistCoverFolderUri = artistCoverFolderUri,
                            loadCoverArt = if (type.prefersEmbeddedCategoryCardCover()) mainViewModel::getAlbumCoverArtBitmap else null,
                            selectionMode = selection.selectionMode,
                            selected = item.name in selection.selectedIds,
                            isPinned = item.name in pinnedCategoryKeys,
                            customList = customCategoryStyle == CustomMetadataCategory.STYLE_LIST,
                            customCard = customCategoryStyle == CustomMetadataCategory.STYLE_CARD,
                            customGrid = customCategoryStyle == CustomMetadataCategory.STYLE_GRID,
                            customAlbumMergeFields = customAlbumMergeFields,
                            customCardColumns = safeGridColumns,
                            onClick = {
                                if (selection.selectionMode) selection.toggleSelection(item.name) else onCategoryClick(item.name)
                            },
                            onLongClick = {
                                if (selection.selectionMode) {
                                    selection.toggleSelection(item.name)
                                } else {
                                    categoryMenuItem = item
                                }
                            }
                        )
                    }
                }
                if (showCategoryIndexBar) {
                    FastIndexBar(
                        letters = categoryIndexLetters,
                        reverse = sortMode.isDescending(),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .padding(top = paddingValues.calculateTopPadding(), end = 0.dp),
                        onLetterClick = { letter ->
                            val index = categoryIndexTargets[letter]
                            if (index != null) {
                                scope.launch { activeGridState.scrollToItem(index) }
                            }
                        }
                    )
                } else if (showCategorySideIndex) {
                    LazyGridScrollIndicator(
                        state = activeGridState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight().padding(top = paddingValues.calculateTopPadding())
                    )
                }
                FloatingSelectionControls(
                    visible = selection.selectionMode && currentSelectionKeys.isNotEmpty(),
                    rangeEnabled = rangeSelectionAvailable,
                    allSelected = currentSelectionKeys.isNotEmpty() && selectedVisibleCount == currentSelectionKeys.size,
                    onRangeSelect = { selection.applyRangeSelection(currentSelectionKeys, currentSelectionIndexByName) },
                    onSelectAll = ::toggleSelectAllVisibleItems,
                onInvertSelection = { selection.invertSelection(currentSelectionKeys) },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = LibraryFloatingControlsEndPadding, bottom = LibraryFloatingControlsBottomPadding)
                )
            }
        }
        }
    }

    categoryMenuItem?.let { item ->
        val isPinned = item.name in pinnedCategoryKeys
        if (type == "folder") {
            val folderTitle = item.name.substringAfterLast('/').ifBlank { item.name }
            FolderActionSheet(
                title = stringResource(R.string.player_more_actions),
                isPinned = isPinned,
                onDismiss = { categoryMenuItem = null },
                onTogglePin = {
                    categoryMenuItem = null
                    scope.launch {
                        if (isPinned) {
                            gridState.preserveScrollPositionAcrossReorder {
                                mainViewModel.settingsManager.setPinned("category:$type", item.name, false)
                            }
                        } else {
                            mainViewModel.settingsManager.setPinned("category:$type", item.name, true)
                        }
                    }
                },
                onShare = {
                    val selectedSongs = mainViewModel.getSongsForMetadataCategory(type, item.name)
                    shareLocalSongs(context, selectedSongs)
                    categoryMenuItem = null
                },
                onAssociate = {
                    associateFolderPaths = listOf(item.name)
                    categoryMenuItem = null
                },
                onAddToPlaylist = {
                    scope.launch {
                        playlistPickerSongs = mainViewModel.detailSortedSongsForMetadataCategory(type, item.name)
                    }
                    categoryMenuItem = null
                },
                onAddToQueue = {
                    scope.launch {
                        val selectedSongs = mainViewModel.detailSortedSongsForMetadataCategory(type, item.name)
                        playerViewModel.addToPlaylist(
                            selectedSongs,
                            playbackSourcesForSongs(
                                listOf(CategoryResumeKeys.metadata(type, item.name) to selectedSongs)
                            )
                        )
                        Toast.makeText(context, context.getString(R.string.song_more_added_to_queue), Toast.LENGTH_SHORT).show()
                    }
                    categoryMenuItem = null
                },
                onPlayNext = {
                    scope.launch {
                        val selectedSongs = mainViewModel.detailSortedSongsForMetadataCategory(type, item.name)
                        playerViewModel.playNext(
                            selectedSongs,
                            playbackSourcesForSongs(
                                listOf(CategoryResumeKeys.metadata(type, item.name) to selectedSongs)
                            )
                        )
                        Toast.makeText(context, context.getString(R.string.song_more_added_to_play_next), Toast.LENGTH_SHORT).show()
                    }
                    categoryMenuItem = null
                },
                onAddShortcut = {
                    val ok = requestPinnedEllaShortcut(
                        context = context,
                        id = "folder_${item.name.tagIdentityKey()}",
                        label = folderTitle,
                        route = Screen.FolderDetail.createRoute(item.name)
                    )
                    Toast.makeText(
                        context,
                        if (ok) context.getString(R.string.playlist_shortcut_requested, folderTitle) else context.getString(R.string.playlist_shortcut_unsupported),
                        Toast.LENGTH_SHORT
                    ).show()
                    categoryMenuItem = null
                },
                onBlock = {
                    folderToBlock = item.name.normalizeFolderPath()
                    categoryMenuItem = null
                }
            )
        } else {
            com.ella.music.ui.components.LibraryEntityActionSheet(
                show = true,
                title = stringResource(R.string.player_more_actions),
                onDismissRequest = { categoryMenuItem = null },
                actions = listOf(
                    com.ella.music.ui.components.LibraryEntityActions.pin(isPinned = isPinned) {
                        scope.launch {
                            if (isPinned) {
                                gridState.preserveScrollPositionAcrossReorder {
                                    mainViewModel.settingsManager.setPinned("category:$type", item.name, false)
                                }
                            } else {
                                mainViewModel.settingsManager.setPinned("category:$type", item.name, true)
                            }
                        }
                        categoryMenuItem = null
                    },
                    com.ella.music.ui.components.LibraryEntityActions.share {
                        val selectedSongs = mainViewModel.getSongsForMetadataCategory(type, item.name)
                        shareLocalSongs(context, selectedSongs)
                        categoryMenuItem = null
                    },
                    com.ella.music.ui.components.LibraryEntityActions.addToPlaylist {
                        scope.launch {
                            playlistPickerSongs = mainViewModel.detailSortedSongsForMetadataCategory(type, item.name)
                        }
                        categoryMenuItem = null
                    },
                    com.ella.music.ui.components.LibraryEntityActions.addToQueue {
                        scope.launch {
                            val selectedSongs = mainViewModel.detailSortedSongsForMetadataCategory(type, item.name)
                            playerViewModel.addToPlaylist(
                                selectedSongs,
                                playbackSourcesForSongs(
                                    listOf(CategoryResumeKeys.metadata(type, item.name) to selectedSongs)
                                )
                            )
                            Toast.makeText(context, context.getString(R.string.song_more_added_to_queue), Toast.LENGTH_SHORT).show()
                        }
                        categoryMenuItem = null
                    },
                    com.ella.music.ui.components.LibraryEntityActions.playNext {
                        scope.launch {
                            val selectedSongs = mainViewModel.detailSortedSongsForMetadataCategory(type, item.name)
                            playerViewModel.playNext(
                                selectedSongs,
                                playbackSourcesForSongs(
                                    listOf(CategoryResumeKeys.metadata(type, item.name) to selectedSongs)
                                )
                            )
                            Toast.makeText(context, context.getString(R.string.song_more_added_to_play_next), Toast.LENGTH_SHORT).show()
                        }
                        categoryMenuItem = null
                    },
                    com.ella.music.ui.components.LibraryEntityActions.desktopShortcut {
                        val ok = requestPinnedEllaShortcut(
                            context = context,
                            id = "category_${type}_${item.name.tagIdentityKey()}",
                            label = item.name,
                            route = Screen.MetadataCategoryDetail.createRoute(type, item.name)
                        )
                        Toast.makeText(
                            context,
                            if (ok) context.getString(R.string.playlist_shortcut_requested, item.name) else context.getString(R.string.playlist_shortcut_unsupported),
                            Toast.LENGTH_SHORT
                        ).show()
                        categoryMenuItem = null
                    },
                    // #725 §3: search-image and batch-edit sit above permanent delete.
                    * (if (type in ARTIST_IMAGE_CATEGORY_TYPES) listOf(
                        com.ella.music.ui.components.LibraryEntityActions.searchImage {
                            com.ella.music.ArtistImageSearchActivity.open(context, item.name)
                            categoryMenuItem = null
                        }
                    ) else emptyList()).toTypedArray(),
                    * if (batchFieldSpecs(type).isNotEmpty()) listOf(
                        com.ella.music.ui.components.LibraryEntityAction(
                            title = stringResource(R.string.category_batch_edit),
                            icon = com.ella.music.ui.components.ActionMenuCommonIcons.edit,
                            onClick = { batchCategory = item.name; categoryMenuItem = null }
                        )
                    ).toTypedArray() else emptyArray(),
                    com.ella.music.ui.components.LibraryEntityActions.deletePermanently {
                        pendingDeleteSongs = mainViewModel.getSongsForMetadataCategory(type, item.name)
                        categoryMenuItem = null
                    }
                )
            )
        }
    }

    if (com.ella.music.data.metadataCategoryEditKey(type) != null) {
        MetadataCategoryBatchSheet(type, batchCategory, mainViewModel) { batchCategory = null }
    }

    associateFolderPaths?.let { sourceFolders ->
        LinkToFolderPlaylistSheet(
            show = true,
            songs = librarySongs,
            selectedFolderCount = sourceFolders.size,
            folderPlaylists = folderPlaylists,
            onDismiss = { associateFolderPaths = null },
            onLink = { targets ->
                scope.launch {
                    targets.forEach { target ->
                        mainViewModel.settingsManager.upsertFolderPlaylist(
                            target.id,
                            target.name,
                            (target.folders + sourceFolders).distinctBy { it.lowercase() }
                        )
                    }
                    Toast.makeText(
                        context,
                        if (targets.size == 1) {
                            context.getString(R.string.folder_playlist_associate_done, targets.first().name)
                        } else {
                            context.getString(R.string.folder_playlist_associate_multi_done, targets.size)
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                }
                associateFolderPaths = null
            },
            onCreatePlaylist = { name ->
                scope.launch { mainViewModel.settingsManager.upsertFolderPlaylist(null, name, sourceFolders) }
                associateFolderPaths = null
            }
        )
    }

    folderToBlock?.let { folderPath ->
        FolderBlockDialog(
            folderPath = folderPath,
            onDismiss = { folderToBlock = null },
            onBlock = {
                scope.launch {
                    val normalizedPath = folderPath.normalizeFolderPath()
                    mainViewModel.settingsManager.setScanExcludeFolders(
                        (blockedFolders + normalizedPath)
                            .distinctBy { it.normalizeFolderPath().lowercase(Locale.ROOT) }
                            .joinToString("；")
                    )
                    mainViewModel.scanMusic()
                }
                folderToBlock = null
            }
        )
    }

    SongBatchEditSheetHost(batchEditSongs, mainViewModel) { batchEditSongs = null }
    playlistPickerSongs?.let { songs ->
        EllaMiuixBottomSheet(
            show = true,
            enableNestedScroll = false,
            title = stringResource(R.string.song_more_add_to_playlist_title),
            onDismissRequest = { playlistPickerSongs = null }
        ) {
            AddToPlaylistSheet(
                playlists = playlists,
                songsToAdd = songs,
                songCount = songs.size,
                onDismiss = { playlistPickerSongs = null },
                onCreatePlaylist = {
                    createPlaylistSongs = songs
                    playlistPickerSongs = null
                },
                onPlaylistsConfirm = { selectedPlaylists, appendToEnd ->
                    selectedPlaylists.forEach { playlist ->
                        mainViewModel.addSongsToPlaylist(playlist.id, songs, appendToEnd)
                    }
                    Toast.makeText(
                        context,
                        context.getString(R.string.player_added_to_playlists, selectedPlaylists.size),
                        Toast.LENGTH_SHORT
                    ).show()
                    playlistPickerSongs = null
                }
            )
        }
    }

    createPlaylistSongs?.let { songs ->
        CreatePlaylistAndAddSheet(
            onDismiss = { createPlaylistSongs = null },
            onCreate = { name ->
                mainViewModel.createPlaylistOrShowDuplicateToast(context, name) { playlist ->
                    mainViewModel.addSongsToPlaylist(playlist.id, songs)
                    createPlaylistSongs = null
                }
            }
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

/**
 * Gathers the songs for a metadata category and orders them using that category type's
 * persisted DETAIL-page song-sort setting (matching MetadataCategoryDetailScreen).
 */
private suspend fun MainViewModel.detailSortedSongsForMetadataCategory(
    type: String,
    name: String
): List<Song> {
    val index = settingsManager.metadataCategoryDetailSongSortIndex(type).first()
    val mode = MetadataDetailSongSortMode.entries.getOrElse(index) { MetadataDetailSongSortMode.AlbumTrack }
        .let { resolved ->
            if (type == "folder" && resolved == MetadataDetailSongSortMode.AlbumTrack) {
                MetadataDetailSongSortMode.Title
            } else {
                resolved
            }
        }
    return getSongsForMetadataCategory(type, name).sortedForMetadataDetail(mode)
}

internal val ARTIST_IMAGE_CATEGORY_TYPES = setOf("composer", "arranger", "lyricist", "producer")
