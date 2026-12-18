@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.ella.music.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ella.music.data.PlaylistBatchImportResult
import com.ella.music.data.PlaylistBatchExportResult
import com.ella.music.data.PlaylistExportResult
import com.ella.music.data.PlaylistExportFormat
import com.ella.music.data.PlaylistImportResult
import com.ella.music.data.PlaylistImportMode
import com.ella.music.data.PlaylistStore
import com.ella.music.data.SettingsManager
import com.ella.music.data.PlaybackHistoryEntry
import com.ella.music.data.netease.toPlaybackHistoryEntry
import com.ella.music.data.sourceplugin.toPlaybackHistoryEntry
import com.ella.music.data.PlaybackHistorySource
import com.ella.music.data.PlaybackStatsStore
import com.ella.music.data.SongPlaybackStats
import com.ella.music.data.lastfm.LastFmHistoryStore
import com.ella.music.data.lastfm.ListeningHistorySource
import com.ella.music.data.ArtistCoverRepository
import com.ella.music.data.ArtistCoverAsset
import com.ella.music.data.ArtistImageRepository
import com.ella.music.data.matchesArtistName
import com.ella.music.data.model.Album
import com.ella.music.data.model.AudioInfo
import com.ella.music.data.model.Song
import com.ella.music.data.repository.RemoteAudioCache
import com.ella.music.data.model.SongTagInfo
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.AudioCoverInfo
import com.ella.music.data.model.UserPlaylist
import com.ella.music.data.model.albumIdentityId
import com.ella.music.data.remote.NavidromeService
import com.ella.music.data.remote.OpenSubsonicCollectionsStore
import com.ella.music.data.remote.RemoteMusicProvider
import com.ella.music.data.remote.isSubsonicLike
import com.ella.music.data.repository.CoverUsage
import com.ella.music.data.repository.MusicRepository
import com.ella.music.ui.analytics.prewarmLibraryAnalysisCache
import com.ella.music.ui.components.clearArtworkModelMemoryCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class MainViewModel(application: Application) : AndroidViewModel(application) {
    internal val lyricMatchSessionStore = PluginLyricsMatchSessionStore(viewModelScope)

    val repository = MusicRepository.getInstance(application)
    val settingsManager = SettingsManager.getInstance(application)
    private val artistCoverRepository = ArtistCoverRepository.getInstance(application)
    private val playlistStore = PlaylistStore.getInstance(application)
    private val openSubsonicCollectionsStore = OpenSubsonicCollectionsStore.getInstance(application)
    private val playbackStatsStore = PlaybackStatsStore.getInstance(application)
    private val lastFmHistoryStore = LastFmHistoryStore.getInstance(application)
    private val aiCoordinator = MainViewModelAiCoordinator(getApplication(), settingsManager, repository)
    private val neteaseLinkResolver = MainNeteaseLinkResolver(
        repository = repository,
        songsForArtist = ::getSongsForArtist,
        songsForAlbum = ::getSongsForAlbum
    )

    val songs: StateFlow<List<Song>> = repository.songs

    private val playlistCoordinator = MainViewModelPlaylistCoordinator(
        playlistStore = playlistStore,
        settingsManager = settingsManager,
        scope = viewModelScope,
        currentSongs = { songs.value },
        resolveSongForPlaylist = { song -> repository.resolveSongForPlayback(song) }
    )

    val albums: StateFlow<List<Album>> = repository.albums
    internal val detailIndex = detailLibraryIndex(viewModelScope, songs, albums)

    val isScanning: StateFlow<Boolean> = repository.isScanning
    val scanProgress: StateFlow<Int> = repository.scanProgress
    val scanSummaryEvents = repository.scanSummaryEvents
    val playbackStats: StateFlow<List<SongPlaybackStats>> = playbackStatsStore.stats
    val listeningHistorySource: StateFlow<ListeningHistorySource> = settingsManager.listeningHistorySource
        .map(ListeningHistorySource::fromPreference)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ListeningHistorySource.Local)
    private val lastFmDailyListenMs: StateFlow<Map<String, Long>> = combine(
        lastFmHistoryStore.history,
        songs,
        playbackStatsStore.history,
        playbackStatsStore.hiddenRemoteHistoryEntryIds
    ) { history, librarySongs, localHistory, hiddenRemoteEntryIds ->
        estimateLastFmDailyListenMs(
            history = history.filterNot { "lastfm:${it.cacheKey}" in hiddenRemoteEntryIds },
            librarySongs = librarySongs,
            existingHistory = localHistory
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val neteaseLibraryStoreForHistory = com.ella.music.data.netease.NeteaseLibraryStore.getInstance(application)
    /** Recent plays of the active account-source plugin (empty for every other source). */
    @kotlinx.coroutines.ExperimentalCoroutinesApi
    private val pluginRecentPlays: kotlinx.coroutines.flow.Flow<List<com.ella.music.data.sourceplugin.SourcePluginRecentPlay>> =
        settingsManager.librarySource.flatMapLatest { source: String ->
            if (!com.ella.music.data.sourceplugin.isSourcePluginKey(source)) flowOf(emptyList())
            else com.ella.music.data.sourceplugin.SourcePluginRegistry.recentPlaysFor(getApplication<Application>(), source)
        }
    /** In a remote-account library the account's cloud history is merged in directly (#NetEase history). */
    private val neteaseCloudHistory: kotlinx.coroutines.flow.Flow<List<PlaybackHistoryEntry>> = combine(
        neteaseLibraryStoreForHistory.recentPlays,
        pluginRecentPlays,
        settingsManager.librarySource
    ) { plays, pluginPlays, source ->
        when {
            source == SettingsManager.LIBRARY_SOURCE_NETEASE -> plays.map { it.toPlaybackHistoryEntry() }
            com.ella.music.data.sourceplugin.isSourcePluginKey(source) ->
                pluginPlays.map { it.toPlaybackHistoryEntry() }
            else -> emptyList()
        }
    }
    /** Cloud songs are not all in the favourites library; exposing them lets history rows resolve and play. */
    val neteaseHistorySongs: StateFlow<List<Song>> = combine(
        neteaseLibraryStoreForHistory.recentPlays,
        pluginRecentPlays,
        settingsManager.librarySource
    ) { plays, pluginPlays, source ->
        when {
            source == SettingsManager.LIBRARY_SOURCE_NETEASE -> plays.map { it.song }.distinctBy { it.onlineId }
            com.ella.music.data.sourceplugin.isSourcePluginKey(source) ->
                pluginPlays.map { it.song }.distinctBy { it.onlineId }
            else -> emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun refreshNeteaseHistory(force: Boolean = false) {
        viewModelScope.launch {
            val source = settingsManager.librarySource.first()
            if (source == SettingsManager.LIBRARY_SOURCE_NETEASE) {
                neteaseLibraryStoreForHistory.refreshRecentPlays(force)
            } else if (com.ella.music.data.sourceplugin.isSourcePluginKey(source)) {
                com.ella.music.data.sourceplugin.SourcePluginRegistry
                    .libraryStoreForSource(getApplication(), source)?.refreshRecentPlays(force)
            }
        }
    }

    /** Immediate sessions used by the home-page "recently played" list. */
    val recentPlaybackHistory: StateFlow<List<PlaybackHistoryEntry>> = combine(
        playbackStatsStore.recentHistory,
        lastFmHistoryStore.history,
        listeningHistorySource,
        playbackStatsStore.hiddenRemoteHistoryEntryIds,
        neteaseCloudHistory
    ) { local, lastFm, source, hiddenRemoteEntryIds, netease ->
        val remote = lastFm.map { it.toPlaybackHistoryEntry() }
            .filterNot { it.entryId in hiddenRemoteEntryIds }
        val base = when (source) {
            ListeningHistorySource.Local -> local
            ListeningHistorySource.LastFm -> remote
            ListeningHistorySource.Combined -> mergePlaybackHistorySources(local, remote)
        }
        val cloud = netease.filterNot { it.entryId in hiddenRemoteEntryIds }
        if (cloud.isEmpty()) base else mergePlaybackHistorySources(base, cloud)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Qualified history: local sessions appear only after the configured #419 threshold. */
    val playbackHistory: StateFlow<List<PlaybackHistoryEntry>> = combine(
        playbackStatsStore.history,
        lastFmHistoryStore.history,
        listeningHistorySource,
        playbackStatsStore.hiddenRemoteHistoryEntryIds
    ) { local, lastFm, source, hiddenRemoteEntryIds ->
        val qualifiedLocal = local.filter(PlaybackHistoryEntry::playCounted)
        val remote = lastFm.map { it.toPlaybackHistoryEntry() }
            .filterNot { it.entryId in hiddenRemoteEntryIds }
        when (source) {
            ListeningHistorySource.Local -> qualifiedLocal
            ListeningHistorySource.LastFm -> remote
            ListeningHistorySource.Combined -> mergePlaybackHistorySources(qualifiedLocal, remote)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val dailyListenMs: StateFlow<Map<String, Long>> = combine(
        playbackStatsStore.dailyListenMs,
        lastFmDailyListenMs,
        listeningHistorySource
    ) { local, lastFm, source ->
        when (source) {
            ListeningHistorySource.Local -> local
            ListeningHistorySource.LastFm -> lastFm
            ListeningHistorySource.Combined -> mergeDailyListenMs(local, lastFm)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    suspend fun removePlaybackHistoryEntry(entry: PlaybackHistoryEntry) {
        if (entry.source == PlaybackHistorySource.LOCAL) {
            playbackStatsStore.removeHistoryEntry(entry)
        } else if (entry.source == PlaybackHistorySource.LAST_FM) {
            playbackStatsStore.hideRemoteHistoryEntry(entry.entryId)
        }
    }

    suspend fun removeRecentPlaybackHistoryEntry(entry: PlaybackHistoryEntry) {
        if (entry.source == PlaybackHistorySource.LOCAL) {
            playbackStatsStore.removeRecentHistoryEntry(entry)
        } else if (entry.source == PlaybackHistorySource.LAST_FM) {
            playbackStatsStore.hideRemoteHistoryEntry(entry.entryId)
        }
    }

    suspend fun removeRecentPlaybackHistoryEntries(entries: Collection<PlaybackHistoryEntry>) {
        playbackStatsStore.removeRecentHistoryEntries(entries)
    }
    suspend fun localSearchSnapshot() = repository.localSearchSnapshot()

    @kotlinx.coroutines.ExperimentalCoroutinesApi
    private val remoteLibraryPlaylists = settingsManager.librarySource.flatMapLatest { source: String ->
        when {
            source == SettingsManager.LIBRARY_SOURCE_NETEASE ->
                com.ella.music.data.netease.NeteaseLibraryStore.getInstance(getApplication<Application>()).playlists
            com.ella.music.data.sourceplugin.isSourcePluginKey(source) ->
                com.ella.music.data.sourceplugin.SourcePluginRegistry.playlistsFor(getApplication<Application>(), source)
            else -> flowOf(emptyList())
        }
    }
    @kotlinx.coroutines.ExperimentalCoroutinesApi
    val playlists: StateFlow<List<UserPlaylist>> = combine(
        playlistStore.playlists,
        openSubsonicCollectionsStore.playlists,
        remoteLibraryPlaylists,
        settingsManager.librarySource
    ) { localPlaylists, remotePlaylists, onlinePlaylists, source ->
        if (source == SettingsManager.LIBRARY_SOURCE_NETEASE ||
            com.ella.music.data.sourceplugin.isSourcePluginKey(source)
        ) onlinePlaylists else localPlaylists + remotePlaylists
    }.stateIn(viewModelScope, SharingStarted.Eagerly, playlistStore.playlists.value)
    private val _libraryCacheLoaded = MutableStateFlow(false)
    val libraryCacheLoaded: StateFlow<Boolean> = _libraryCacheLoaded.asStateFlow()
    private val _ratingRevision = MutableStateFlow(0)
    val ratingRevision: StateFlow<Int> = _ratingRevision.asStateFlow()

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()
    private var scanJob: Job? = null
    private var cachedLibraryLoadJob: Job? = null
    private val librarySourceSwitchGeneration = AtomicLong(0L)
    private var searchSnapshotPrewarmJob: Job? = null
    private var webDavMetadataHydrationJob: Job? = null
    private var autoScanRequested = false
    @Volatile private var incrementalRescanPending = false
    private val metadataCategoryItemsCache = ConcurrentHashMap<String, MetadataCategoryItemsCacheEntry>()

    val metadataBatchEditor = MetadataCategoryBatchEditor(viewModelScope,
        write = repository::writeCategoryTagForBatch, publish = repository::publishCategoryTagEdits)

    init {
        viewModelScope.launch {
            settingsManager.customMetadataCategories.distinctUntilChanged().collect { categories ->
                metadataCategoryItemsCache.clear()
                com.ella.music.data.CustomCategoryConfigStore.update(categories)
            }
        }
        viewModelScope.launch {
            combine(settingsManager.customMetadataCategories, songs) { categories, library ->
                categories.isNotEmpty() && library.any { !it.customTagsLoaded &&
                    (it.path.startsWith("/") || it.path.startsWith("content://") || it.path.startsWith("file://")) }
            }.distinctUntilChanged().collect { needed -> if (needed) repository.hydrateCustomCategoryTags() }
        }
        viewModelScope.launchNameSplitConfigObservers(
            settingsManager = settingsManager,
            onNameSplitConfigChanged = { metadataCategoryItemsCache.clear() },
            onAlbumIdentityConfigChanged = { repository.rebuildAlbumAggregation() }
        )
        // Start restoring the persisted library before the first composition. Previously the
        // activity waited for a post-frame LaunchedEffect, so every cold start rendered empty
        // collections once and then visibly rebuilt them from cache.
        loadCachedLibrary()
        scanMusicIfAutoEnabled()
    }

    fun scanMusic(
        fullRescan: Boolean = false,
        deepRescan: Boolean? = null,
        refreshMediaStore: Boolean = true
    ) {
        if (scanJob?.isActive == true || isScanning.value) {
            if (!fullRescan) {
                // The running pass may have read older folder settings; run once more afterwards
                // instead of dropping this request (#117). Hook whichever scan is running now.
                if (!incrementalRescanPending) {
                    incrementalRescanPending = true
                    scanJob?.invokeOnCompletion { cause ->
                        if (incrementalRescanPending) {
                            incrementalRescanPending = false
                            if (cause == null) viewModelScope.launch { scanMusic() }
                        }
                    }
                }
                return
            }
            // A complete scan must replace an in-flight incremental pass; otherwise newly
            // copied files in custom folders stay invisible until MediaStore catches up.
            scanJob?.cancel()
        }
        incrementalRescanPending = false
        scanJob = viewModelScope.launch {
            awaitCachedLibraryRestoreBeforeScanning()
            val source = settingsManager.librarySource.first()
            if (source != SettingsManager.LIBRARY_SOURCE_LOCAL) {
                // Remote library: the refresh button re-fetches the whole remote library.
                loadRemoteLibrarySource(source, forceRefresh = true)
                return@launch
            }
            val effectiveDeepRescan = deepRescan ?: (fullRescan || settingsManager.fullTagSearchEnabled.first())
            scanFromCurrentSettings(
                fullRescan = fullRescan,
                deepRescan = effectiveDeepRescan,
                refreshMediaStore = refreshMediaStore
            )
        }
    }

    fun setLibrarySource(source: String, forceRefresh: Boolean = false) {
        val requestedSource = SettingsManager.normalizeLibrarySource(source)
        val switchGeneration = librarySourceSwitchGeneration.incrementAndGet()
        scanJob?.cancel()
        scanJob = null
        repository.finishScanning()
        webDavMetadataHydrationJob?.cancel()
        webDavMetadataHydrationJob = null
        cachedLibraryLoadJob?.cancel()
        cachedLibraryLoadJob = null
        // Invalidate any previous remote page callbacks immediately; a cancelled fetch may still
        // finish an in-flight response while the next DataStore write is being committed.
        repository.clearInMemoryLibrary()
        _libraryCacheLoaded.value = false
        viewModelScope.launch sourceSwitch@{
            settingsManager.setLibrarySource(requestedSource)
            if (switchGeneration != librarySourceSwitchGeneration.get()) return@sourceSwitch
            scanJob = viewModelScope.launch sourceLoad@{
                if (switchGeneration != librarySourceSwitchGeneration.get()) return@sourceLoad
                if (requestedSource == SettingsManager.LIBRARY_SOURCE_LOCAL) {
                    repository.loadCachedLibrary()
                    scanFromCurrentSettings(fullRescan = false, deepRescan = false)
                } else {
                    loadRemoteLibrarySource(requestedSource, forceRefresh = forceRefresh)
                }
                if (switchGeneration == librarySourceSwitchGeneration.get()) {
                    _libraryCacheLoaded.value = true
                }
            }
        }
    }

    private suspend fun loadRemoteLibrarySource(source: String, forceRefresh: Boolean) {
        webDavMetadataHydrationJob?.cancel()
        webDavMetadataHydrationJob = null
        val ownerJob = currentCoroutineContext()[Job]
        repository.startScanning()
        val summary = try {
            if (source == SettingsManager.LIBRARY_SOURCE_SMB) withContext(Dispatchers.IO) {
                com.ella.music.data.smb.SmbMetadataCache.trim(getApplication())
            }
            repository.loadRemoteLibrary(source, forceRefresh = forceRefresh)
        } finally {
            if (scanJob === ownerJob) {
                repository.finishScanning()
                scanJob = null
            }
        }
        openSubsonicCollectionsStore.refreshForLibrarySource(source)
        refreshAccountLibraryStore(source)
        repository.emitScanSummary(summary)
        _libraryCacheLoaded.value = true
        preloadLibrarySearchSnapshot()
        startWebDavMetadataHydrationIfNeeded(source)
    }

    private suspend fun refreshAccountLibraryStore(source: String) {
        if (source == SettingsManager.LIBRARY_SOURCE_NETEASE) {
            try { com.ella.music.data.netease.NeteaseLibraryStore.getInstance(getApplication()).refresh(false) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { /* Account settings exposes the sync error; preserve the last snapshot. */ }
            com.ella.music.data.netease.NeteaseLibraryStore.getInstance(getApplication()).refreshRecentPlays()
        } else if (com.ella.music.data.sourceplugin.isSourcePluginKey(source)) {
            val store = com.ella.music.data.sourceplugin.SourcePluginRegistry
                .libraryStoreForSource(getApplication(), source) ?: return
            try { store.refresh(false) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { /* Account settings exposes the sync error; preserve the last snapshot. */ }
            store.refreshRecentPlays()
        }
    }

    private fun startWebDavMetadataHydrationIfNeeded(source: String) {
        webDavMetadataHydrationJob?.cancel()
        webDavMetadataHydrationJob = null
        if (source !in setOf(SettingsManager.LIBRARY_SOURCE_WEBDAV, SettingsManager.LIBRARY_SOURCE_SMB,
                SettingsManager.LIBRARY_SOURCE_FTP, SettingsManager.LIBRARY_SOURCE_SFTP)) return
        webDavMetadataHydrationJob = viewModelScope.launch(Dispatchers.IO) {
            repository.trimRemoteMetadataCaches()
        }
    }

    fun fullRescanMusic() {
        scanMusic(fullRescan = true, deepRescan = true)
    }

    /**
     * Refreshes (re-scans) the songs within the given [folders] and **merges** the results into
     * the current library. Unlike [scanMusicForFolders], this does NOT replace the entire library —
     * it only re-scans the specified folders for metadata/cover updates and adds any newly-found
     * songs in those folders, leaving all other library entries untouched.
     *
     * Use this for the "文件夹歌单" (folder playlist) refresh action.
     */
    fun refreshFolderPlaylistFolders(folders: List<String>) {
        if (scanJob?.isActive == true || isScanning.value) return
        val normalizedFolders = folders.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (normalizedFolders.isEmpty()) return
        scanJob = viewModelScope.launch {
            val ownerJob = currentCoroutineContext()[Job]
            awaitCachedLibraryRestoreBeforeScanning()
            repository.startScanning()
            val summary = try {
                val minDuration = settingsManager.minDurationSec.first() * 1000L
                val filterVideoFiles = settingsManager.filterVideoFiles.first()
                repository.refreshFolders(
                    folders = normalizedFolders,
                    minDurationMs = minDuration,
                    deepMetadata = true,
                    filterVideoFiles = filterVideoFiles
                )
            } finally {
                if (scanJob === ownerJob) {
                    repository.finishScanning()
                    scanJob = null
                }
            }
            repository.emitScanSummary(summary)
            preloadLibrarySearchSnapshot()
            withContext(Dispatchers.IO) {
                prewarmLibraryAnalysisCache(getApplication(), songs.value, this@MainViewModel)
            }
        }
    }

    fun scanMusicIfAutoEnabled() {
        if (autoScanRequested) return
        autoScanRequested = true
        if (scanJob?.isActive == true || isScanning.value) return
        scanJob = viewModelScope.launch {
            awaitCachedLibraryRestoreBeforeScanning()
            if (!settingsManager.coldStartAutoScan.first()) return@launch
            when (val source = settingsManager.librarySource.first()) {
                // Incremental pass: only new/changed files are read, the cached library stays visible.
                SettingsManager.LIBRARY_SOURCE_LOCAL -> scanFromCurrentSettings(fullRescan = false, deepRescan = false)
                // NetEase favourites are already re-synced quietly by loadCachedLibrary(); it has no
                // scan to report, so it never enters the scan flow (and never shows scan toasts).
                SettingsManager.LIBRARY_SOURCE_NETEASE -> Unit
                // Remote servers: fetch the server library so songs added since the last sync appear.
                else -> loadRemoteLibrarySource(source, forceRefresh = true)
            }
        }
    }

    /**
     * A cache restore and a full scan both replace the entire library state. Let the lightweight
     * restore finish first so an old on-disk snapshot cannot win a race after a user-initiated
     * scan has already discovered moved files and rebuilt their metadata.
     */
    private suspend fun awaitCachedLibraryRestoreBeforeScanning() {
        cachedLibraryLoadJob?.takeIf { it.isActive }?.join()
    }

    private suspend fun scanFromCurrentSettings(
        fullRescan: Boolean = false,
        deepRescan: Boolean = fullRescan,
        refreshMediaStore: Boolean = false
    ) {
        val includeFolders = settingsManager.scanIncludeFolders.first().toFolderFilterList()
        scanWithIncludeFolders(
            includeFolders = includeFolders,
            fullRescan = fullRescan,
            deepRescan = deepRescan,
            refreshMediaStore = refreshMediaStore
        )
    }

    private suspend fun scanWithIncludeFolders(
        includeFolders: List<String>,
        preferExplicitFolders: Boolean = false,
        fullRescan: Boolean = false,
        deepRescan: Boolean = fullRescan,
        refreshMediaStore: Boolean = false
    ) {
        val ownerJob = currentCoroutineContext()[Job]
        repository.startScanning()
        val completedSummary = try {
            val minDuration = settingsManager.minDurationSec.first() * 1000L
            val excludeFolders = settingsManager.scanExcludeFolders.first().toFolderFilterList()
            val useAndroidMediaLibrary = settingsManager.useAndroidMediaLibrary.first()
            val fullTagSearchEnabled = settingsManager.fullTagSearchEnabled.first()
            val filterVideoFiles = settingsManager.filterVideoFiles.first()
            // The media-store source and deep-tag indexing are independent preferences.  In
            // particular, disabling full tag search must not silently turn the media-store
            // source back on, otherwise the UI cannot honour an explicit "off" choice.
            val effectiveUseAndroidMediaLibrary = useAndroidMediaLibrary
            // A long-press full scan is intentionally stronger than the normal full-tag-search
            // preference: it re-reads tags and also checks configured folders that MediaStore may
            // not have indexed yet.
            val effectiveDeepRescan = fullRescan || (deepRescan && fullTagSearchEnabled)
            val scanIncludeFolders = when {
                preferExplicitFolders -> includeFolders
                effectiveUseAndroidMediaLibrary -> emptyList()
                else -> includeFolders.ifEmpty { listOf("__ella_no_custom_folder__") }
            }
            val filesystemFallbackFolders = when {
                preferExplicitFolders -> includeFolders
                includeFolders.isNotEmpty() -> includeFolders
                else -> scanIncludeFolders
            }
            var summary = repository.scanMusic(
                minDuration,
                scanIncludeFolders,
                excludeFolders,
                fullRescan = fullRescan,
                deepRescan = effectiveDeepRescan,
                deepMetadataEnabled = fullRescan || fullTagSearchEnabled,
                filesystemFallbackFolders = filesystemFallbackFolders,
                filterVideoFiles = filterVideoFiles,
                refreshMediaStore = refreshMediaStore
            )
            if (!preferExplicitFolders && summary.total == 0 && includeFolders.isNotEmpty() && (fullRescan || useAndroidMediaLibrary)) {
                summary = repository.scanMusic(
                    minDuration,
                    includeFolders,
                    excludeFolders,
                    fullRescan = fullRescan,
                    deepRescan = effectiveDeepRescan,
                    deepMetadataEnabled = fullRescan || fullTagSearchEnabled,
                    filterVideoFiles = filterVideoFiles,
                    refreshMediaStore = refreshMediaStore
                )
            }
            val usbFolderUris = settingsManager.usbFolderUris.first()
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (usbFolderUris.isNotEmpty()) {
                val uris = usbFolderUris.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
                repository.scanUsbFolders(
                    usbUris = uris,
                    minDurationMs = minDuration,
                    deepMetadata = effectiveDeepRescan
                )
            }
            summary
        } finally {
            if (scanJob === ownerJob) {
                repository.finishScanning()
                // Release the scan gate as soon as the repository scan is done. Search/cache
                // prewarming below is intentionally best-effort and must not block a new scan.
                scanJob = null
            }
        }
        repository.emitScanSummary(completedSummary)
        preloadLibrarySearchSnapshot()
        withContext(Dispatchers.IO) {
            prewarmLibraryAnalysisCache(getApplication(), songs.value, this@MainViewModel)
        }
    }

    fun loadCachedLibrary() {
        if (_libraryCacheLoaded.value || cachedLibraryLoadJob?.isActive == true) return
        cachedLibraryLoadJob = viewModelScope.launch(Dispatchers.IO) {
            val source = settingsManager.librarySource.first()
            if (source != SettingsManager.LIBRARY_SOURCE_LOCAL) {
                // Load the cached remote library instantly on startup (network refresh happens via
                // scanMusicIfAutoEnabled / the refresh button).
                repository.loadRemoteLibrary(source, forceRefresh = false)
                startWebDavMetadataHydrationIfNeeded(source)
            } else {
                repository.loadCachedLibrary()
            }
            openSubsonicCollectionsStore.refreshForLibrarySource(source)
            refreshAccountLibraryStore(source)
            _libraryCacheLoaded.value = true
            preloadLibrarySearchSnapshot()
        }
    }

    fun preloadLibrarySearchSnapshot() {
        val currentSongs = songs.value
        if (currentSongs.isEmpty()) return
        searchSnapshotPrewarmJob?.cancel()
        searchSnapshotPrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            // Prewarm a cheap base snapshot immediately so the first search can hit cached
            // normalized song fields. Deeper tag fields are enriched in a second pass.
            repository.preloadLibrarySearchSnapshot(currentSongs)
            repository.preloadSongRatings(currentSongs)
            if (settingsManager.fullTagSearchEnabled.first()) {
                repository.preloadSongTagInfos(currentSongs)
                repository.preloadLibrarySearchSnapshot(currentSongs, refreshExisting = true)
            }
        }
    }

    suspend fun updateSongModifiedTime(song: Song, modifiedAtMs: Long): Boolean =
        repository.updateSongModifiedTime(song, modifiedAtMs)

    fun getSongsForAlbum(albumId: Long): List<Song> {
        return repository.getSongsForAlbum(albumId)
    }

    fun getSongsForArtist(artistName: String, includeAlbumArtist: Boolean = false): List<Song> {
        return filterSongsForArtist(
            songs = songs.value,
            artistName = artistName,
            includeAlbumArtist = includeAlbumArtist
        )
    }

    fun getParticipatedAlbumsForArtist(artistName: String): List<Album> {
        val artistSongs = getSongsForArtist(artistName)
        val artistAlbumIds = artistSongs.map { it.albumIdentityId() }.toSet()
        return albums.value
            .filter { it.id in artistAlbumIds }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    fun getReleaseAlbumsForArtist(artistName: String): List<Album> {
        return albums.value
            .filter { it.albumArtist.isNotBlank() && it.albumArtist.matchesArtistName(artistName) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    fun hasAlbumArtistTags(): Boolean {
        return songs.value.any { it.albumArtist.isNotBlank() } || albums.value.any { it.albumArtist.isNotBlank() }
    }

    fun getMetadataCategoryItems(type: String): List<MetadataCategoryItem> {
        return getMetadataCategoryItems(songs.value, type)
    }

    fun getMetadataCategoryItems(
        songs: List<Song>,
        type: String
    ): List<MetadataCategoryItem> {
        val cacheKey = "$type:${System.identityHashCode(songs)}"
        metadataCategoryItemsCache[cacheKey]?.let { return it.items }
        val items = buildMetadataCategoryItems(songs, type)
        metadataCategoryItemsCache.entries.removeIf { (key, _) -> key.startsWith("$type:") && key != cacheKey }
        metadataCategoryItemsCache[cacheKey] = MetadataCategoryItemsCacheEntry(items)
        return items
    }

    fun getMetadataCategoryCounts(types: Collection<String>): Map<String, Int> {
        return countMetadataCategories(songs.value, types)
    }

    fun getSongsForMetadataCategory(type: String, name: String): List<Song> {
        return filterSongsForMetadataCategory(songs.value, type, name)
    }

    fun getSongsForMetadataCategories(type: String, names: Collection<String>): List<Song> {
        return filterSongsForMetadataCategories(songs.value, type, names)
    }

    fun hasMetadataCategory(type: String, name: String): Boolean {
        return containsMetadataCategory(songs.value, type, name)
    }

    suspend fun getNeteaseArtistUrlForArtist(artistName: String): String? =
        neteaseLinkResolver.artistUrlForArtist(artistName)

    suspend fun getNeteaseAlbumUrlForAlbum(albumId: Long): String? =
        neteaseLinkResolver.albumUrlForAlbum(albumId)

    fun getAlbumArtUri(albumId: Long) = repository.getAlbumArtUri(albumId)

    fun getCoverArtBitmap(song: Song) = repository.getCoverArtBitmap(song, 128, CoverUsage.ListThumbnail)

    fun getMiniPlayerCoverArtBitmap(song: Song) =
        repository.getCoverArtBitmap(song, 512, CoverUsage.Player)

    fun getCoverArtBitmap(song: Song, maxSize: Int) = repository.getCoverArtBitmap(song, maxSize, CoverUsage.ListThumbnail)

    fun getAlbumCoverArtBitmap(song: Song) = repository.getCoverArtBitmap(song, 512, CoverUsage.AlbumGrid)

    fun getArtistCoverArtBitmap(song: Song) = repository.getCoverArtBitmap(song, 512, CoverUsage.ArtistImage)

    fun getLargeCoverArtBitmap(song: Song) = repository.getCoverArtBitmap(song, 1200, CoverUsage.Player)

    fun getOriginalCoverModel(song: Song): Any? = repository.getOriginalCoverModel(song)

    fun getArtistCoverModel(song: Song): Any? = repository.getArtistCoverModel(song)

    fun getReplayGain(song: Song): Float? {
        return repository.getReplayGain(song)
    }

    fun getAudioQualityInfo(song: Song): AudioInfo = repository.getAudioQualityInfo(song)
    val audioQualityRevision: Long get() = repository.audioQualityRevision

    fun getAudioInfo(song: Song): AudioInfo {
        return repository.getAudioInfo(song)
    }

    fun getSongTagInfo(song: Song): SongTagInfo {
        return repository.getSongTagInfo(song)
    }

    fun getArtistCoverUri(artistName: String, folderLocation: String): Uri? {
        return artistCoverRepository.getArtistCoverUri(artistName, folderLocation)
    }

    fun getArtistCoverAsset(artistName: String, folderLocation: String): ArtistCoverAsset? {
        return artistCoverRepository.getArtistCoverAsset(artistName, folderLocation)
    }

    fun getArtistCoverAssets(artistName: String, folderLocation: String): List<ArtistCoverAsset> {
        return artistCoverRepository.getArtistCoverAssets(artistName, folderLocation)
    }

    suspend fun getFiveStarSongs(): List<Song> = withContext(Dispatchers.IO) {
        songs.value.filter { repository.getSongRating(it) >= 5 }
    }

    fun getSongRating(song: Song): Int = repository.getSongRating(song)

    suspend fun writeSongRating(song: Song, rating: Int): Result<Song?> {
        val result = repository.writeSongRating(song, rating)
        if (result.isSuccess) {
            _ratingRevision.value += 1
        }
        return result
    }

    suspend fun writeSongCustomTag(song: Song, key: String, value: String): Result<Song?> =
        repository.writeSongCustomTag(song, key, value)

    suspend fun keepSongModifiedTime(song: Song) = repository.keepSongModifiedTime(song)

    suspend fun writeSongMetadata(song: Song, tags: AudioTagInfo): Result<Song?> {
        val result = repository.writeSongMetadata(song, tags)
        if (result.isSuccess && tags.rating != null) {
            _ratingRevision.value += 1
        }
        return result
    }

    suspend fun writeSongEmbeddedCover(song: Song, cover: AudioCoverInfo?): Result<Song?> =
        repository.writeSongEmbeddedCover(song, cover)

    fun getFullAudioTagInfo(song: Song): AudioTagInfo? =
        repository.getFullAudioTagInfo(song)

    suspend fun interpretSongWithOpenAi(song: Song): String =
        aiCoordinator.interpretSong(song)

    suspend fun chatWithOpenAiLibraryAssistant(
        message: String,
        conversationHistory: List<Pair<String, String>> = emptyList(),
        maxPlayableItems: Int = 30
    ): AiLibraryChatResult =
        aiCoordinator.chatWithLibrary(
            librarySongs = songs.value,
            playbackStats = playbackStats.value,
            playbackHistory = playbackHistory.value,
            message = message,
            conversationHistory = conversationHistory,
            maxPlayableItems = maxPlayableItems
        )

    fun clearOnlineMetadataCache() {
        repository.clearRemoteMetadataCache()
    }

    fun clearRemoteAudioCache() {
        repository.clearRemoteAudioCache()
    }

    fun cacheSongsToLocal(songs: List<Song>): kotlinx.coroutines.Job =
        viewModelScope.launch {
            RemoteAudioCache.cacheSongs(resolveRemoteCacheSongs(songs), viewModelScope)
        }

    private suspend fun resolveRemoteCacheSongs(songs: List<Song>): List<Song> {
        val needsFreshStream = songs.any { song ->
            song.onlineId.isNotBlank() && RemoteMusicProvider.fromId(song.onlineSource).isSubsonicLike
        }
        if (!needsFreshStream) return songs
        val service = NavidromeService(getApplication())
        val navidrome = settingsManager.navidromeConfig.first()
        val openSubsonic = settingsManager.openSubsonicConfig.first()
        return songs.map { song ->
            val provider = RemoteMusicProvider.fromId(song.onlineSource)
            val config = when (provider) {
                RemoteMusicProvider.Navidrome -> navidrome
                RemoteMusicProvider.OpenSubsonic -> openSubsonic
                else -> return@map song
            }
            if (song.onlineId.isBlank() || !config.isConfigured) song
            else song.copy(path = service.streamUrl(config, song.onlineId, config.downloadMaxBitRate))
        }
    }

    val remoteAudioCacheProgress = RemoteAudioCache.progress

    suspend fun clearDownloadedArtistImageCache() {
        ArtistImageRepository.clearDownloadedCache(getApplication())
    }

    suspend fun resolveSongForPlayback(song: Song): Song =
        repository.resolveSongForPlayback(song)

    suspend fun songMatchesSearchSnapshot(song: Song, query: String): Boolean =
        repository.songMatchesSearchSnapshot(song, query, includeFullTags = settingsManager.fullTagSearchEnabled.first())

    suspend fun filterSongsBySearchSnapshot(songs: List<Song>, query: String): List<Song> =
        repository.filterSongsBySearchSnapshot(songs, query, includeFullTags = settingsManager.fullTagSearchEnabled.first())

    fun clearLibrarySnapshotCache() {
        viewModelScope.launch {
            repository.clearLibrarySnapshotCache()
        }
    }

    fun refreshSongAfterExternalEdit(song: Song, onUpdated: (Song?) -> Unit = {}) {
        viewModelScope.launch {
            onUpdated(repository.refreshSongAfterExternalEdit(song))
        }
    }

    fun playlistSongs(playlist: UserPlaylist): List<Song> {
        return playlistCoordinator.playlistSongs(playlist)
    }

    fun playlistSongsById(playlists: List<UserPlaylist>): Map<String, List<Song>> =
        playlistCoordinator.playlistSongsById(playlists)

    fun createPlaylist(name: String, onCreated: (UserPlaylist?) -> Unit = {}) {
        playlistCoordinator.createPlaylist(name, onCreated)
    }

    fun renamePlaylist(id: String, newName: String, onRenamed: (Boolean) -> Unit = {}) {
        if (playlists.value.firstOrNull { it.id == id }?.remoteWritable == true) {
            viewModelScope.launch { onRenamed(openSubsonicCollectionsStore.renamePlaylist(id, newName)) }
            return
        }
        playlistCoordinator.renamePlaylist(id, newName, onRenamed)
    }

    fun deletePlaylist(id: String) {
        if (playlists.value.firstOrNull { it.id == id }?.remoteWritable == true) {
            viewModelScope.launch { openSubsonicCollectionsStore.deletePlaylist(id) }
            return
        }
        playlistCoordinator.deletePlaylist(id)
    }

    fun deletePlaylists(ids: Set<String>) {
        playlistCoordinator.deletePlaylists(ids)
    }

    fun removeSongFromPlaylist(playlistId: String, songKey: String) {
        if (playlists.value.firstOrNull { it.id == playlistId }?.remoteWritable == true) {
            viewModelScope.launch { openSubsonicCollectionsStore.removeSongs(playlistId, setOf(songKey)) }
            return
        }
        playlistCoordinator.removeSongFromPlaylist(playlistId, songKey)
    }

    fun removeSongsFromPlaylist(playlistId: String, songKeys: Set<String>) {
        if (playlists.value.firstOrNull { it.id == playlistId }?.remoteWritable == true) {
            viewModelScope.launch { openSubsonicCollectionsStore.removeSongs(playlistId, songKeys) }
            return
        }
        playlistCoordinator.removeSongsFromPlaylist(playlistId, songKeys)
    }

    fun addSongsToPlaylist(playlistId: String, songs: Collection<Song>, appendToEnd: Boolean = false) {
        if (playlists.value.firstOrNull { it.id == playlistId }?.remoteWritable == true) {
            viewModelScope.launch { openSubsonicCollectionsStore.addSongs(playlistId, songs) }
            return
        }
        playlistCoordinator.addSongsToPlaylist(playlistId, songs, appendToEnd)
    }

    fun reorderPlaylistSongs(playlistId: String, orderedKeys: List<String>) {
        if (playlists.value.firstOrNull { it.id == playlistId }?.remoteWritable == true) {
            viewModelScope.launch { openSubsonicCollectionsStore.reorderSongs(playlistId, orderedKeys) }
            return
        }
        playlistCoordinator.reorderPlaylistSongs(playlistId, orderedKeys)
    }

    fun reorderPlaylists(orderedIds: List<String>) {
        playlistCoordinator.reorderPlaylists(orderedIds)
    }

    fun importLocalPlaylist(uri: Uri, onResult: (Result<PlaylistImportResult>) -> Unit) {
        playlistCoordinator.importLocalPlaylist(uri, onResult)
    }

    fun importLocalPlaylists(
        uris: List<Uri>,
        mode: PlaylistImportMode = PlaylistImportMode.MergeKeepExisting,
        onResult: (Result<PlaylistBatchImportResult>) -> Unit
    ) {
        playlistCoordinator.importLocalPlaylists(uris, mode, onResult)
    }

    fun scanLocalPlaylistFiles(
        onResult: (Result<PlaylistBatchImportResult>) -> Unit = {}
    ) {
        playlistCoordinator.scanLocalPlaylistFiles(onResult)
    }

    fun exportLocalPlaylist(
        playlist: UserPlaylist,
        uri: Uri,
        format: PlaylistExportFormat = PlaylistExportFormat.PlainText,
        onResult: (Result<PlaylistExportResult>) -> Unit
    ) {
        playlistCoordinator.exportLocalPlaylist(playlist, uri, format, onResult)
    }

    fun exportLocalPlaylists(
        playlists: List<UserPlaylist>,
        treeUri: Uri,
        format: PlaylistExportFormat = PlaylistExportFormat.PlainText,
        onResult: (Result<PlaylistBatchExportResult>) -> Unit
    ) {
        playlistCoordinator.exportLocalPlaylists(playlists, treeUri, format, onResult)
    }

    fun deleteSongs(songs: Collection<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.deleteSongs(songs) }
        }
    }

    suspend fun deleteSongsResult(songs: Collection<Song>): Result<Int> {
        if (songs.isEmpty()) return Result.success(0)
        return runCatching { repository.deleteSongs(songs) }
    }

    fun removeSongsFromLibrary(songs: Collection<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            repository.removeSongsFromLibrary(songs)
        }
    }

}

private data class MetadataCategoryItemsCacheEntry(
    val items: List<MetadataCategoryItem>
)
