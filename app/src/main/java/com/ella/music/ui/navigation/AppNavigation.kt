package com.ella.music.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.ella.music.data.SettingsManager
import com.ella.music.data.remote.RemoteMusicProvider
import com.ella.music.ui.about.AboutScreen
import com.ella.music.ui.about.UpdateScreen
import com.ella.music.ui.analytics.AnalyticsScreen
import com.ella.music.ui.analytics.LibraryAnalysisScreen
import com.ella.music.ui.analytics.PlaybackHistoryScreen
import com.ella.music.ui.analytics.RecentPlaybackScreen
import com.ella.music.ui.ai.AiChatScreen
import com.ella.music.ui.album.AlbumDetailLayoutHint
import com.ella.music.ui.player.hasSearchableDynamicCover
import com.ella.music.ui.album.AlbumDetailScreen
import com.ella.music.ui.album.AlbumScreen
import com.ella.music.ui.artist.ArtistListScreen
import com.ella.music.ui.artist.ArtistScreen
import com.ella.music.ui.category.MetadataCategoryDetailScreen
import com.ella.music.ui.category.MetadataCategoryScreen
import com.ella.music.ui.folder.FolderDetailScreen
import com.ella.music.ui.folder.FolderPlaylistDetailScreen
import com.ella.music.ui.folder.FolderPlaylistsScreen
import com.ella.music.ui.folder.FolderScreen
import com.ella.music.ui.folder.ScanSettingsScreen
import com.ella.music.ui.folder.WebDavScreen
import com.ella.music.ui.home.HomeScreen
import com.ella.music.ui.home.LibraryScreen
import com.ella.music.ui.online.MusicFreeOnlineScreen
import com.ella.music.ui.online.MusicFreePluginSettingsScreen
import com.ella.music.ui.online.LxOnlineScreen
import com.ella.music.ui.online.LxSourceSettingsScreen
import com.ella.music.ui.online.RemoteServerSettingsScreen
import com.ella.music.ui.online.RemoteServerEditorScreen
import com.ella.music.ui.playlist.PlaylistDetailScreen
import com.ella.music.ui.playlist.PlaylistScreen
import com.ella.music.ui.search.LibrarySearchScreen
import com.ella.music.ui.settings.AudioSettingsScreen
import com.ella.music.ui.settings.EqualizerScreen
import com.ella.music.ui.settings.BackupSettingsScreen
import com.ella.music.ui.settings.BottomNavigationSettingsScreen
import com.ella.music.ui.settings.PlayerShortcutSettingsScreen
import com.ella.music.ui.settings.AppearanceSubpageScreen
import com.ella.music.ui.settings.CoverMediaSettingsScreen
import com.ella.music.ui.settings.LyricFontScreen
import com.ella.music.ui.settings.SettingsWizardScreen
import com.ella.music.ui.settings.SettingsMaintenanceScreen
import com.ella.music.ui.settings.PerformanceDiagnosticsScreen
import com.ella.music.ui.settings.appearanceSubpageForHighlight
import com.ella.music.ui.settings.LyricPluginSourceSettingsScreen
import com.ella.music.ui.settings.LogScreen
import com.ella.music.ui.settings.LastFmSettingsScreen
import com.ella.music.ui.settings.SettingsDetailScreen
import com.ella.music.ui.settings.SettingsDetailMode
import com.ella.music.ui.settings.SettingsScreen
import com.ella.music.ui.components.LocalSettingsCloseAction
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel

val LocalAppNavigator = staticCompositionLocalOf<(String) -> Unit> { {} }

private const val AlbumListRestoreScrollRequestKey = "album_list_restore_scroll_request"
private const val AlbumListRestoreAnchorIdKey = "album_list_restore_anchor_id"
private const val AlbumListRestoreAnchorOffsetKey = "album_list_restore_anchor_offset"

sealed class Screen(val route: String) {
    data object Home : Screen("home")
    data object Library : Screen("library")
    data object PosterWall : Screen("poster_wall")
    data object LibrarySearch : Screen("library_search?type={type}&keyword={keyword}&focus={focus}&localOnly={localOnly}") {
        const val baseRoute = "library_search"
        fun createRoute(type: String? = null, keyword: String? = null, focus: Boolean = false, localOnly: Boolean = false): String {
            val params = buildList {
                type?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    add("type=${java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")}")
                }
                keyword?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    add("keyword=${java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")}")
                }
                if (focus) add("focus=true")
                if (localOnly) add("localOnly=true")
            }
            return if (params.isEmpty()) baseRoute else "$baseRoute?${params.joinToString("&")}"
        }
    }
    data object Album : Screen("album?fromDock={fromDock}") {
        const val baseRoute = "album"
        fun createRoute(fromDock: Boolean = false) = "$baseRoute?fromDock=$fromDock"
    }
    data object Artist : Screen("artist?fromDock={fromDock}") {
        const val baseRoute = "artist"
        fun createRoute(fromDock: Boolean = false) = "$baseRoute?fromDock=$fromDock"
    }
    data object AlbumDetail : Screen("album/{albumId}") {
        fun createRoute(albumId: Long) = "album/$albumId"
    }
    data object ArtistDetail : Screen("artist/{artistName}") {
        fun createRoute(artistName: String) = "artist/${java.net.URLEncoder.encode(artistName, "UTF-8")}"
    }
    data object Folder : Screen("folder?fromDock={fromDock}") {
        const val baseRoute = "folder"
        fun createRoute(fromDock: Boolean = false) = "$baseRoute?fromDock=$fromDock"
    }
    data object ScanSettings : Screen("scan_settings?highlight={highlight}&fromDock={fromDock}") {
        const val baseRoute = "scan_settings"
        fun createRoute(highlight: String = "", fromDock: Boolean = false): String {
            val encodedHighlight = java.net.URLEncoder.encode(highlight, "UTF-8")
            return "$baseRoute?highlight=$encodedHighlight&fromDock=$fromDock"
        }
    }
    data object MetadataCategory : Screen("category/{type}?fromDock={fromDock}") {
        const val baseRoute = "category"
        fun createRoute(type: String, fromDock: Boolean = false): String {
            val route = "$baseRoute/${java.net.URLEncoder.encode(type, "UTF-8")}"
            return if (fromDock) "$route?fromDock=true" else route
        }
    }
    data object MetadataCategoryDetail : Screen("category/{type}/{name}") {
        fun createRoute(type: String, name: String) =
            "category/${java.net.URLEncoder.encode(type, "UTF-8")}/${java.net.URLEncoder.encode(name, "UTF-8")}"
    }
    data object Playlists : Screen("playlists?fromDock={fromDock}") {
        const val baseRoute = "playlists"
        fun createRoute(fromDock: Boolean = false) = "$baseRoute?fromDock=$fromDock"
    }
    data object PlaylistDetail : Screen("playlist/{playlistId}") {
        fun createRoute(playlistId: String) = "playlist/${java.net.URLEncoder.encode(playlistId, "UTF-8")}"
    }
    data object WebDav : Screen("webdav")
    data object Smb : Screen("smb")
    data object WebDavLibrary : Screen("webdav_library")
    data object SmbLibrary : Screen("smb_library")
    data object TransferLibrary : Screen("transfer_library/{source}") {
        fun createRoute(source: String): String {
            require(source in setOf(SettingsManager.LIBRARY_SOURCE_FTP, SettingsManager.LIBRARY_SOURCE_SFTP))
            return "transfer_library/$source"
        }
    }
    data object FolderDetail : Screen("folder/{folderPath}") {
        fun createRoute(folderPath: String) = "folder/${java.net.URLEncoder.encode(folderPath, "UTF-8")}"
    }
    data object FolderPlaylists : Screen("folder_playlists")
    data object FolderPlaylistDetail : Screen("folder_playlist/{playlistId}") {
        fun createRoute(playlistId: String) = "folder_playlist/${java.net.URLEncoder.encode(playlistId, "UTF-8")}"
    }
    data object LibraryAnalysis : Screen("library_analysis") {
        fun createBucketRoute(quality: Boolean, label: String): String {
            val encoded = java.net.URLEncoder.encode(label, "UTF-8").replace("+", "%20")
            return "library_analysis_bucket/${if (quality) "quality" else "format"}/$encoded"
        }
    }
    data object LibraryAnalysisBucket : Screen("library_analysis_bucket/{kind}/{label}")
    data object Settings : Screen("settings?fromDock={fromDock}") {
        const val baseRoute = "settings"
        fun createRoute(fromDock: Boolean = false) = "$baseRoute?fromDock=$fromDock"
    }
    data object SettingsDetail : Screen("settings_detail?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "settings_detail?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object HomeDisplaySettings : Screen("settings_home_display?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "settings_home_display?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object BottomNavigationSettings : Screen("settings_bottom_navigation")
    data object PlayerShortcutSettings : Screen("settings_player_shortcut?mode={mode}") {
        fun createRoute(mode: String = "horizontal") = "settings_player_shortcut?mode=$mode"
    }
    data object LibrarySettings : Screen("library_settings?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "library_settings?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object IntegrationSettings : Screen("integration_settings?highlight={highlight}") {
        fun createRoute(highlight: String = ""): String {
            val encodedHighlight = java.net.URLEncoder.encode(highlight, "UTF-8")
            return "integration_settings?highlight=$encodedHighlight"
        }
    }
    data object LastFmSettings : Screen("lastfm_settings")
    data object LyricSettings : Screen("lyric_settings?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "lyric_settings?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object LyricPluginSources : Screen("lyric_plugin_sources")
    data object AudioSettings : Screen("audio_settings?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "audio_settings?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object Equalizer : Screen("equalizer?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "equalizer?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object BackupSettings : Screen("backup_settings?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "backup_settings?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object CoverMediaSettings : Screen("cover_media_settings?highlight={highlight}") {
        fun createRoute(highlight: String = "") = "cover_media_settings?highlight=${java.net.URLEncoder.encode(highlight, "UTF-8")}"
    }
    data object SettingsWizard : Screen("settings_wizard")
    data object SettingsMaintenance : Screen("settings_maintenance")
    data object OtherSettings : Screen("other_settings")
    data object ExperimentalSettings : Screen("experimental_settings")
    data object VideoPlayer : Screen("video_player")
    data object PerformanceDiagnostics : Screen("performance_diagnostics")
    data object AppearanceSubpage : Screen("appearance_subpage/{page}?highlight={highlight}") {
        fun createRoute(page: String, highlight: String = ""): String {
            val encodedPage = java.net.URLEncoder.encode(page, "UTF-8")
            val encodedHighlight = java.net.URLEncoder.encode(highlight, "UTF-8")
            return "appearance_subpage/$encodedPage?highlight=$encodedHighlight"
        }
    }
    data object LyricFont : Screen("lyric_font")
    data object Logs : Screen("logs")
    data object MusicFreeOnline : Screen("musicfree_online")
    data object MusicFreePlugins : Screen("musicfree_plugins")
    data object NeteaseSearch : Screen("netease_search")
    data object SourcePluginSearch : Screen("source_plugin_search")
    data object SourcePluginSettings : Screen("source_plugin_settings")
    data object LxOnline : Screen("lx_online")
    data object LxSourceSettings : Screen("lx_source_settings")
    data object NavidromeServerSettings : Screen("navidrome_server_settings")
    data object OpenSubsonicServerSettings : Screen("opensubsonic_server_settings")
    data object EmbyServerSettings : Screen("emby_server_settings")
    data object RemoteServerEditor : Screen("remote_server_editor/{provider}?serverId={serverId}") {
        fun createRoute(provider: RemoteMusicProvider, serverId: String? = null): String {
            val query = if (serverId != null) "?serverId=${java.net.URLEncoder.encode(serverId, "UTF-8")}" else ""
            return "remote_server_editor/${provider.id}$query"
        }
    }
    data object Analytics : Screen("analytics")
    data object AnalyticsRanking : Screen("analytics_ranking/{kind}") {
        const val baseRoute = "analytics_ranking"
        fun createRoute(kind: String): String = "$baseRoute/$kind"
    }
    data object AiChat : Screen("ai_chat")
    data object PlaybackHistory : Screen("playback_history")
    data object RecentPlayback : Screen("recent_playback?type={type}") {
        const val baseRoute = "recent_playback"
        fun createRoute(type: String = "collection"): String =
            "$baseRoute?type=${java.net.URLEncoder.encode(type, "UTF-8")}"
    }
    data object About : Screen("about")
    data object Update : Screen("update")
    data object Player : Screen("player")
}

@Composable
internal fun AppNavigation(
    navController: NavHostController,
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    initialBottomDockItems: List<String> = SettingsManager.DEFAULT_BOTTOM_DOCK_ITEMS.split(','),
    initialStartDestination: String = Screen.Home.route,
    mainPageState: com.ella.music.MainPageState? = null,
    mainPageRoutes: List<String> = emptyList(),
    mainPageSwipeEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    onNavigateToPlayer: () -> Unit = {},
    posterWallBottomPadding: Dp = 0.dp,
    onPosterWallFullscreenChanged: (Boolean) -> Unit = {}
) {
    val currentEntry by navController.currentBackStackEntryAsState()
    val backSourceEntry = currentEntry
    val backTargetEntry = navController.previousBackStackEntry
    fun requestAlbumListRestore(entry: androidx.navigation.NavBackStackEntry) {
        if (entry.destination.route == Screen.Album.route) {
            entry.savedStateHandle[AlbumListRestoreScrollRequestKey] =
                (entry.savedStateHandle.get<Int>(AlbumListRestoreScrollRequestKey) ?: 0) + 1
        }
    }
    fun prepareNavigationBack() {
        if (navController.currentDestination?.route != Screen.AlbumDetail.route) return
        val previousEntry = navController.previousBackStackEntry ?: return
        requestAlbumListRestore(previousEntry)
    }
    val bottomDockItems by mainViewModel.settingsManager.bottomDockItems.collectAsState(
        initial = initialBottomDockItems
    )
    fun isDockItem(itemId: String): Boolean = itemId in bottomDockItems
    // Hoisted above the NavHost: covering the main pages must not throw away every
    // tab's saved scroll state (#750).
    val mainPageSaveableStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    androidx.compose.runtime.SideEffect { mainPageState?.routes = mainPageRoutes }
    val closeSettings: () -> Unit = {
        // Do not save or restore the settings graph. This intentionally removes every nested
        // settings destination, so the next visit always starts at the settings home page.
        if (!com.ella.music.MainPageNavigation.select(navController, Screen.Home.route)) navController.navigate(Screen.Home.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
    }


    fun navigateRestorableTopLevel(route: String) {
        if (com.ella.music.MainPageNavigation.select(navController, route)) return
        val resetFolder = com.ella.music.ui.folder.FolderHierarchySession.consumeRoot(route)
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = !resetFolder }
            launchSingleTop = true
            restoreState = !resetFolder
        }
    }

    val closeFolderHierarchy: () -> Unit = {
        com.ella.music.ui.folder.FolderHierarchySession.requestRoot()
        listOf(
            Screen.Folder.route,
            Screen.Folder.baseRoute,
            Screen.Folder.createRoute(false),
            Screen.Folder.createRoute(true)
        ).forEach { route -> runCatching { navController.clearBackStack(route) } }
        if (!com.ella.music.MainPageNavigation.select(navController, Screen.Home.route)) {
            navController.navigate(Screen.Home.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                launchSingleTop = true
                restoreState = false
            }
        }
    }

    @Composable
    fun mainDestination(destination: String, backStackEntry: androidx.navigation.NavBackStackEntry,
        pageRoute: String = "", fromPager: Boolean = false) {
        val pageArguments = remember(fromPager, pageRoute, backStackEntry) {
            if (!fromPager) backStackEntry.arguments else android.os.Bundle().apply {
            val uri = android.net.Uri.parse("https://main/" + pageRoute)
            uri.queryParameterNames.forEach { key ->
                val value = uri.getQueryParameter(key)
                if (key in listOf("fromDock", "localOnly", "focus")) putBoolean(key, value == "true")
                else putString(key, value)
            }
            putBoolean("fromDock", true)
            if (destination == Screen.MetadataCategory.route) putString("type", uri.encodedPath.orEmpty().substringAfterLast('/'))
            }
        }
        val onMainPageBack: () -> Unit = {
            if (fromPager) {
                if (!com.ella.music.MainPageNavigation.exitSearch(navController))
                    com.ella.music.MainPageNavigation.select(navController, Screen.Home.route)
            } else navController.popBackStack()
        }
        when (destination) {
            Screen.Home.route -> {
                HomeScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    onNavigateToLibrary = { navigateRestorableTopLevel(Screen.Library.route) },
                    onNavigateToArtist = { navigateRestorableTopLevel(Screen.Artist.createRoute()) },
                    onNavigateToAlbum = { navigateRestorableTopLevel(Screen.Album.createRoute()) },
                    onNavigateToFolder = { navigateRestorableTopLevel(Screen.Folder.createRoute()) },
                    onNavigateToFolderPlaylists = { navigateRestorableTopLevel(Screen.FolderPlaylists.route) },
                    onNavigateToPlaylists = { navigateRestorableTopLevel(Screen.Playlists.createRoute()) },
                    onNavigateToMusicFreeOnline = { navController.navigate(Screen.MusicFreeOnline.route) },
                    onNavigateToLxOnline = { navController.navigate(Screen.LxOnline.route) },
                    onNavigateToWebDav = { navController.navigate(Screen.WebDavLibrary.route) },
                    onNavigateToAnalytics = { navController.navigate(Screen.Analytics.route) },
                    onNavigateToRecentPlayback = { navController.navigate(Screen.RecentPlayback.createRoute()) },
                    onNavigateToPosterWall = { navController.navigate(Screen.PosterWall.route) },
                    onNavigateToAiChat = { navController.navigate(Screen.AiChat.route) },
                    onNavigateToMetadataCategory = { type -> navigateRestorableTopLevel(Screen.MetadataCategory.createRoute(type)) },
                    onNavigateToPlayer = onNavigateToPlayer,
                    onNavigateToSettings = {
                        if (isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_SETTINGS)) {
                            navigateRestorableTopLevel(Screen.Settings.createRoute(fromDock = true))
                        } else {
                            navController.navigate(Screen.Settings.createRoute())
                        }
                    }
                )

            }
            Screen.Library.route -> {
                LibraryScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    mainPageState = mainPageState,
                    onNavigateToPlayer = onNavigateToPlayer,
                    onNavigateToAbout = { navController.navigate(Screen.About.route) },
                    onNavigateToSearch = { navController.navigate(Screen.LibrarySearch.createRoute()) },
                    onNavigateToAlbum = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                    onNavigateToArtist = { artistName -> navController.navigate(Screen.ArtistDetail.createRoute(artistName)) },
                    onNavigateToAnalytics = { navController.navigate(Screen.Analytics.route) },
                    onNavigateToAiChat = { navController.navigate(Screen.AiChat.route) },
                    onNavigateToSettings = {
                        if (isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_SETTINGS)) {
                            navigateRestorableTopLevel(Screen.Settings.createRoute(fromDock = true))
                        } else {
                            navController.navigate(Screen.Settings.createRoute())
                        }
                    }
                )

            }
            Screen.LibrarySearch.route -> {
                LibrarySearchScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    localOnly = pageArguments?.getBoolean("localOnly") == true,
                    initialFilterType = pageArguments?.getString("type"),
                    initialQuery = pageArguments?.getString("keyword"),
                    autoFocusSearch = pageArguments?.getBoolean("focus") == true,
                    showBackButton = false,
                    onBack = onMainPageBack,
                    onNavigateToAlbum = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                    onNavigateToArtist = { artistName -> navController.navigate(Screen.ArtistDetail.createRoute(artistName)) },
                    onNavigateToPlaylist = { playlistId -> navController.navigate(Screen.PlaylistDetail.createRoute(playlistId)) },
                    onNavigateToMetadataCategory = { type, name ->
                        navController.navigate(Screen.MetadataCategoryDetail.createRoute(type, name))
                    },
                    onNavigateToPlayer = onNavigateToPlayer
                )

            }
            Screen.Album.route -> {
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                val restoreScrollRequest by backStackEntry.savedStateHandle
                    .getStateFlow(AlbumListRestoreScrollRequestKey, 0)
                    .collectAsState()
                val restoreAnchorAlbumId by backStackEntry.savedStateHandle
                    .getStateFlow<Long?>(AlbumListRestoreAnchorIdKey, null)
                    .collectAsState()
                val restoreAnchorOffset by backStackEntry.savedStateHandle
                    .getStateFlow(AlbumListRestoreAnchorOffsetKey, 0)
                    .collectAsState()
                AlbumScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    showBackButton = !(fromDock && isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_ALBUM)),
                    onBack = onMainPageBack,
                    onAlbumClick = { albumId, anchorAlbumId, anchorOffset ->
                        backStackEntry.savedStateHandle[AlbumListRestoreAnchorIdKey] = anchorAlbumId
                        backStackEntry.savedStateHandle[AlbumListRestoreAnchorOffsetKey] = anchorOffset
                        // Sidecar probe only (cheap) — custom-folder matches resolve after enter.
                        AlbumDetailLayoutHint.rememberForNavigation(
                            albumId,
                            mainViewModel.getSongsForAlbum(albumId).any { it.hasSearchableDynamicCover() }
                        )
                        navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                    },
                    restoreScrollRequest = restoreScrollRequest,
                    restoreAnchorAlbumId = restoreAnchorAlbumId,
                    restoreAnchorOffset = restoreAnchorOffset
                )

            }
            Screen.Artist.route -> {
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                ArtistListScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    showBackButton = !(fromDock && isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_ARTIST)),
                    onBack = onMainPageBack,
                    onArtistClick = { artistName ->
                        navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                    }
                )

            }
            Screen.Folder.route -> {
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                FolderScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    showBackButton = !(fromDock && isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_FOLDER_TREE)),
                    onBack = onMainPageBack,
                    onNavigateToPlayer = onNavigateToPlayer,
                    onNavigateToLibraryAnalysis = { navController.navigate(Screen.LibraryAnalysis.route) },
                    onNavigateToScanSettings = { navController.navigate(Screen.ScanSettings.createRoute()) },
                    onFolderClick = { folderPath ->
                        navController.navigate(Screen.FolderDetail.createRoute(folderPath))
                    },
                    onClose = closeFolderHierarchy
                )

            }
            Screen.ScanSettings.route -> {
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                SettingsLevel3Or4Scope(closeSettings) {
                    ScanSettingsScreen(
                        mainViewModel = mainViewModel,
                        showBackButton = !(fromDock && isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_SCAN_SETTINGS)),
                        onBack = onMainPageBack,
                        highlightKey = pageArguments?.getString("highlight").orEmpty()
                    )
                }

            }
            Screen.FolderPlaylists.route -> {
                FolderPlaylistsScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    showBackButton = !fromPager,
                    onBack = onMainPageBack,
                    onOpenPlaylist = { playlistId ->
                        navController.navigate(Screen.FolderPlaylistDetail.createRoute(playlistId))
                    }
                )

            }
            Screen.MetadataCategory.route -> {
                val type = java.net.URLDecoder.decode(
                    pageArguments?.getString("type").orEmpty(),
                    "UTF-8"
                )
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                MetadataCategoryScreen(
                    type = type,
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    showBackButton = !(fromDock && type.bottomDockItemIdForMetadataCategory() in bottomDockItems),
                    onBack = onMainPageBack,
                    onCategoryClick = { name ->
                        navController.navigate(Screen.MetadataCategoryDetail.createRoute(type, name))
                    }
                )

            }
            Screen.Playlists.route -> {
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                PlaylistScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    showBackButton = !(fromDock && isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_PLAYLISTS)),
                    onBack = onMainPageBack,
                    onPlaylistClick = { playlistId ->
                        navController.navigate(Screen.PlaylistDetail.createRoute(playlistId))
                    }
                )

            }
            Screen.Settings.route -> {
                val fromDock = pageArguments?.getBoolean("fromDock") == true
                SettingsScreen(
                    onNavigateToSearchPage = { navController.navigate(it) },
                    onNavigateToSearchAppearancePage = { navController.navigate(Screen.AppearanceSubpage.createRoute(it)) },
                    onNavigateToAbout = { navController.navigate(Screen.About.route) },
                    onNavigateToAppearanceSettings = { navController.navigate(Screen.SettingsDetail.createRoute()) },
                    onNavigateToLibrarySettings = { navController.navigate(Screen.LibrarySettings.createRoute()) },
                    onNavigateToIntegrationSettings = { navController.navigate(Screen.IntegrationSettings.createRoute()) },
                    onNavigateToLyricSettings = { navController.navigate(Screen.LyricSettings.createRoute()) },
                    onNavigateToAudioSettings = { navController.navigate(Screen.AudioSettings.createRoute()) },
                    onNavigateToBackupSettings = { navController.navigate(Screen.BackupSettings.createRoute()) },
                    onNavigateToLogs = { navController.navigate(Screen.Logs.route) },
                    onNavigateToBottomNavigationSettings = {
                        navController.navigate(Screen.BottomNavigationSettings.route)
                    },
                    onNavigateToPlayerShortcutSettings = { mode ->
                        navController.navigate(Screen.PlayerShortcutSettings.createRoute(mode))
                    },
                    onNavigateToHomeDisplaySettings = { highlight ->
                        navController.navigate(Screen.HomeDisplaySettings.createRoute(highlight))
                    },
                    onNavigateToScanFolders = { navController.navigate(Screen.ScanSettings.createRoute()) },
                    onNavigateToHighlightedScanFolders = { highlight ->
                        navController.navigate(Screen.ScanSettings.createRoute(highlight))
                    },
                    onNavigateToLyricFont = { navController.navigate(Screen.LyricFont.route) },
                    onNavigateToLyricPluginSources = { navController.navigate(Screen.LyricPluginSources.route) },
                    onNavigateToHighlightedLyricSettings = { highlight ->
                        navController.navigate(Screen.LyricSettings.createRoute(highlight))
                    },
                    onNavigateToHighlightedAppearanceSettings = { highlight ->
                        when {
                            highlight.isBlank() || highlight == "appearance" -> {
                                navController.navigate(Screen.SettingsDetail.createRoute(highlight))
                            }
                            highlight == "lyric_font" || highlight == "font_settings" -> {
                                navController.navigate(Screen.LyricFont.route)
                            }
                            else -> {
                                navController.navigate(
                                    Screen.AppearanceSubpage.createRoute(
                                        appearanceSubpageForHighlight(highlight),
                                        highlight
                                    )
                                )
                            }
                        }
                    },
                    onNavigateToHighlightedLibrarySettings = { highlight ->
                        navController.navigate(Screen.LibrarySettings.createRoute(highlight))
                    },
                    onNavigateToHighlightedIntegrationSettings = { highlight ->
                        navController.navigate(Screen.IntegrationSettings.createRoute(highlight))
                    },
                    onNavigateToHighlightedAudioSettings = { highlight ->
                        navController.navigate(Screen.AudioSettings.createRoute(highlight))
                    },
                    onNavigateToHighlightedBackupSettings = { highlight ->
                        navController.navigate(Screen.BackupSettings.createRoute(highlight))
                    },
                    onNavigateToEqualizer = { navController.navigate(Screen.Equalizer.createRoute()) },
                    onNavigateToHighlightedEqualizer = { highlight ->
                        navController.navigate(Screen.Equalizer.createRoute(highlight))
                    },
                    onNavigateToCoverMediaSettings = { navController.navigate(Screen.CoverMediaSettings.createRoute()) },
                    onNavigateToHighlightedCoverMediaSettings = { highlight ->
                        navController.navigate(Screen.CoverMediaSettings.createRoute(highlight))
                    },
                    onNavigateToSetupWizard = { navController.navigate(Screen.SettingsWizard.route) },
                    onNavigateToMaintenance = { navController.navigate(Screen.SettingsMaintenance.route) },
                    onNavigateToOther = { navController.navigate(Screen.OtherSettings.route) },
                    onNavigateToExperimental = { navController.navigate(Screen.ExperimentalSettings.route) },
                    onBack = onMainPageBack,
                    showBackButton = !(fromDock && isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_SETTINGS)),
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel
                )

            }
            Screen.Analytics.route -> {
                AnalyticsScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    onBack = onMainPageBack,
                    showBackButton = !isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_ANALYTICS),
                    onNavigateToHistory = { navController.navigate(Screen.PlaybackHistory.route) },
                    onNavigateToArtist = { navController.navigate(Screen.ArtistDetail.createRoute(it)) },
                    onNavigateToAlbum = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                    onNavigateToGenre = { genre -> navController.navigate(Screen.MetadataCategoryDetail.createRoute("genre", genre)) },
                    onNavigateToRanking = { kind -> navController.navigate(Screen.AnalyticsRanking.createRoute(kind)) }
                )

            }
            Screen.LibraryAnalysis.route -> {
                LibraryAnalysisScreen(
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    onBack = onMainPageBack,
                    showBackButton = !isDockItem(SettingsManager.BOTTOM_DOCK_ITEM_LIBRARY_ANALYSIS),
                    onNavigateToPlayer = onNavigateToPlayer,
                    onNavigateToAlbum = { albumId ->
                        navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                    },
                    onNavigateToArtist = { artistName ->
                        navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                    }
                )

            }
        }
    }

    NavigationBackScope(
        modifier = modifier,
        swipeEnabled = navController.previousBackStackEntry != null,
        gestureKey = currentEntry?.id,
        canStartSwipe = { currentEntry?.lifecycle?.currentState == androidx.lifecycle.Lifecycle.State.RESUMED },
        onBackCompleted = {
            // Update the list anchor only after an actual pop, before the next layout frame.
            if (backSourceEntry?.destination?.route == Screen.AlbumDetail.route && backTargetEntry != null &&
                navController.currentBackStackEntry?.id == backTargetEntry.id) {
                requestAlbumListRestore(backTargetEntry)
            }
        }
    ) {
    NavHost(
        navController = navController,
        startDestination = if (mainPageState != null && mainPageRoutes.any {
            com.ella.music.mainPageIdentity(it) == com.ella.music.mainPageIdentity(initialStartDestination)
        }) com.ella.music.MAIN_PAGES_ROUTE else initialStartDestination,
        modifier = Modifier.fillMaxSize(),
            enterTransition = {
                fadeIn(animationSpec = tween(300)) + slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start, tween(300)
                )
            },
            exitTransition = { fadeOut(animationSpec = tween(300)) },
            popEnterTransition = { fadeIn(animationSpec = tween(300)) },
            popExitTransition = {
                fadeOut(animationSpec = tween(300)) + slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End, tween(300)
                )
            },
            predictivePopEnterTransition = {
                // The previous sheet stays still while the opaque top sheet slides away.
                EnterTransition.None
            },
            predictivePopExitTransition = {
                slideOutHorizontally(tween(300, easing = LinearEasing)) { it }
            }
        ) {


        navigationPage(com.ella.music.MAIN_PAGES_ROUTE) { backStackEntry ->
            mainPageState?.let { state ->
                com.ella.music.MainPagePager(state, mainPageRoutes, mainPageSwipeEnabled,
                    saveableStateHolder = mainPageSaveableStateHolder,
                    onBackToHome = {
                        if (!com.ella.music.MainPageNavigation.exitSearch(navController))
                            com.ella.music.MainPageNavigation.select(navController, Screen.Home.route)
                    }) { route ->
                    val destination = when (route.substringBefore('?').substringBefore('/')) {
                        Screen.LibrarySearch.route.substringBefore('?').substringBefore('/') -> Screen.LibrarySearch.route
                        Screen.Album.route.substringBefore('?').substringBefore('/') -> Screen.Album.route
                        Screen.Analytics.route.substringBefore('?').substringBefore('/') -> Screen.Analytics.route
                        Screen.Folder.route.substringBefore('?').substringBefore('/') -> Screen.Folder.route
                        Screen.Home.route.substringBefore('?').substringBefore('/') -> Screen.Home.route
                        Screen.LibraryAnalysis.route.substringBefore('?').substringBefore('/') -> Screen.LibraryAnalysis.route
                        Screen.Library.route.substringBefore('?').substringBefore('/') -> Screen.Library.route
                        Screen.FolderPlaylists.route.substringBefore('?').substringBefore('/') -> Screen.FolderPlaylists.route
                        Screen.Playlists.route.substringBefore('?').substringBefore('/') -> Screen.Playlists.route
                        Screen.MetadataCategory.route.substringBefore('?').substringBefore('/') -> Screen.MetadataCategory.route
                        Screen.ScanSettings.route.substringBefore('?').substringBefore('/') -> Screen.ScanSettings.route
                        Screen.Artist.route.substringBefore('?').substringBefore('/') -> Screen.Artist.route
                        Screen.Settings.route.substringBefore('?').substringBefore('/') -> Screen.Settings.route
                        else -> Screen.Home.route
                    }
                    mainDestination(destination, backStackEntry, route, fromPager = true)
                }
            }
        }

        navigationPage(Screen.Home.route) { backStackEntry ->
            mainDestination(Screen.Home.route, backStackEntry)
        }

        navigationPage(Screen.PosterWall.route) {
            com.ella.music.ui.poster.PosterWallScreen(
                mainViewModel, playerViewModel,
                onBack = { navController.popBackStack() }, onOpenPlayer = onNavigateToPlayer,
                onAlbum = { navController.navigate(Screen.AlbumDetail.createRoute(it)) },
                onArtist = { navController.navigate(Screen.ArtistDetail.createRoute(it)) },
                bottomContentPadding = posterWallBottomPadding,
                onFullscreenChanged = onPosterWallFullscreenChanged
            )
        }

        navigationPage(Screen.Library.route) { backStackEntry ->
            mainDestination(Screen.Library.route, backStackEntry)
        }

        navigationPage(
            route = Screen.LibrarySearch.route,
            arguments = listOf(
                navArgument("localOnly") { type = NavType.BoolType; defaultValue = false },
                navArgument("type") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("keyword") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("focus") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            mainDestination(Screen.LibrarySearch.route, backStackEntry)
        }

        navigationPage(
            route = Screen.Album.route,
            arguments = listOf(navArgument("fromDock") { type = NavType.BoolType; defaultValue = false })
        ) { backStackEntry ->
            mainDestination(Screen.Album.route, backStackEntry)
        }

        navigationPage(
            route = Screen.Artist.route,
            arguments = listOf(navArgument("fromDock") { type = NavType.BoolType; defaultValue = false })
        ) { backStackEntry ->
            mainDestination(Screen.Artist.route, backStackEntry)
        }

        navigationPage(
            route = Screen.AlbumDetail.route,
            arguments = listOf(navArgument("albumId") { type = NavType.LongType })
        ) { backStackEntry ->
            val albumId = backStackEntry.arguments?.getLong("albumId") ?: 0L
            AlbumDetailScreen(
                albumId = albumId,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = {
                    prepareNavigationBack()
                    navController.popBackStack()
                },
                onNavigateToAlbum = { targetAlbumId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(targetAlbumId))
                },
                onNavigateToArtist = { artistName ->
                    navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                },
                onNavigateToMetadataCategory = { type, name ->
                    navController.navigate(Screen.MetadataCategoryDetail.createRoute(type, name))
                },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }

        navigationPage(
            route = Screen.Folder.route,
            arguments = listOf(navArgument("fromDock") { type = NavType.BoolType; defaultValue = false })
        ) { backStackEntry ->
            mainDestination(Screen.Folder.route, backStackEntry)
        }

        navigationPage(
            route = Screen.ScanSettings.route,
            arguments = listOf(
                navArgument("highlight") { defaultValue = "" },
                navArgument("fromDock") { type = NavType.BoolType; defaultValue = false }
            )
        ) { backStackEntry ->
            mainDestination(Screen.ScanSettings.route, backStackEntry)
        }

        navigationPage(Screen.FolderPlaylists.route) { backStackEntry ->
            mainDestination(Screen.FolderPlaylists.route, backStackEntry)
        }

        navigationPage(
            route = Screen.FolderPlaylistDetail.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
        ) { backStackEntry ->
            val playlistId = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("playlistId").orEmpty(),
                "UTF-8"
            )
            FolderPlaylistDetailScreen(
                playlistId = playlistId,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToPlayer = onNavigateToPlayer,
                onNavigateToFolder = { path ->
                    navController.navigate(Screen.FolderDetail.createRoute(path))
                },
                onNavigateToAlbum = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                onNavigateToArtist = { artistName -> navController.navigate(Screen.ArtistDetail.createRoute(artistName)) }
            )
        }

        navigationPage(
            route = Screen.MetadataCategory.route,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("fromDock") { type = NavType.BoolType; defaultValue = false }
            )
        ) { backStackEntry ->
            mainDestination(Screen.MetadataCategory.route, backStackEntry)
        }

        navigationPage(
            route = Screen.MetadataCategoryDetail.route,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val type = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("type").orEmpty(),
                "UTF-8"
            )
            val name = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("name").orEmpty(),
                "UTF-8"
            )
            MetadataCategoryDetailScreen(
                type = type,
                name = name,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onAlbumClick = { albumId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                },
                onArtistClick = { artistName ->
                    navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                },
                onMetadataCategoryClick = { categoryType, categoryName ->
                    navController.navigate(Screen.MetadataCategoryDetail.createRoute(categoryType, categoryName))
                },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }

        navigationPage(
            route = Screen.Playlists.route,
            arguments = listOf(navArgument("fromDock") { type = NavType.BoolType; defaultValue = false })
        ) { backStackEntry ->
            mainDestination(Screen.Playlists.route, backStackEntry)
        }

        navigationPage(
            route = Screen.PlaylistDetail.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
        ) { backStackEntry ->
            val playlistId = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("playlistId").orEmpty(),
                "UTF-8"
            )
            PlaylistDetailScreen(
                playlistId = playlistId,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToAlbum = { albumId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                },
                onNavigateToArtist = { artistName ->
                    navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }

        navigationPage(Screen.WebDav.route) {
            WebDavScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToPlayer = onNavigateToPlayer,
                onNavigateToSmb = { navController.navigate(Screen.Smb.route) }
            )
        }
        navigationPage(Screen.Smb.route) {
            com.ella.music.ui.folder.SmbScreen(mainViewModel, playerViewModel,
                onBack = { navController.popBackStack() }, onNavigateToPlayer = onNavigateToPlayer)
        }
        navigationPage(Screen.WebDavLibrary.route) {
            com.ella.music.ui.settings.FileLibrarySettingsScreen(SettingsManager.LIBRARY_SOURCE_WEBDAV, mainViewModel,
                onBack = { navController.popBackStack() }, onBrowse = { navController.navigate(Screen.WebDav.route) })
        }
        navigationPage(Screen.TransferLibrary.route,
            arguments = listOf(navArgument("source") { type = NavType.StringType })) { entry ->
            com.ella.music.ui.settings.TransferLibrarySettingsScreen(entry.arguments?.getString("source").orEmpty(), mainViewModel,
                onBack = { navController.popBackStack() })
        }
        navigationPage(Screen.SmbLibrary.route) {
            com.ella.music.ui.settings.FileLibrarySettingsScreen(SettingsManager.LIBRARY_SOURCE_SMB, mainViewModel,
                onBack = { navController.popBackStack() }, onBrowse = { navController.navigate(Screen.Smb.route) })
        }

        navigationPage(
            route = Screen.ArtistDetail.route,
            arguments = listOf(navArgument("artistName") { type = NavType.StringType })
        ) { backStackEntry ->
            val artistName = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("artistName") ?: "",
                "UTF-8"
            )
            ArtistScreen(
                artistName = artistName,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onOpenLastFmSettings = { navController.navigate(Screen.LastFmSettings.route) },
                onBack = { navController.popBackStack() },
                onAlbumClick = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                onArtistClick = { targetArtist -> navController.navigate(Screen.ArtistDetail.createRoute(targetArtist)) },
                onMetadataCategoryClick = { type, name ->
                    navController.navigate(Screen.MetadataCategoryDetail.createRoute(type, name))
                },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }

        navigationPage(
            route = Screen.FolderDetail.route,
            arguments = listOf(navArgument("folderPath") { type = NavType.StringType })
        ) { backStackEntry ->
            val folderPath = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("folderPath") ?: "",
                "UTF-8"
            )
            FolderDetailScreen(
                folderPath = folderPath,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToAlbum = { albumId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                },
                onNavigateToArtist = { artistName ->
                    navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                },
                onFolderClick = { childFolderPath ->
                    navController.navigate(Screen.FolderDetail.createRoute(childFolderPath))
                },
                onNavigateToPlayer = onNavigateToPlayer,
                onClose = closeFolderHierarchy
            )
        }

        navigationPage(
            route = Screen.Settings.route,
            arguments = listOf(navArgument("fromDock") { type = NavType.BoolType; defaultValue = false })
        ) { backStackEntry ->
            mainDestination(Screen.Settings.route, backStackEntry)
        }

        navigationPage(Screen.OtherSettings.route) {
            com.ella.music.ui.settings.OtherSettingsScreen(
                onBack = { navController.popBackStack() },
                onVideo = { navController.navigate(Screen.VideoPlayer.route) })
        }
        navigationPage(Screen.ExperimentalSettings.route) {
            com.ella.music.ui.settings.ExperimentalSettingsScreen(
                onBack = { navController.popBackStack() })
        }
        navigationPage(Screen.VideoPlayer.route) {
            com.ella.music.ui.video.VideoToolsScreen(onBack = { navController.popBackStack() })
        }

        navigationPage(
            route = Screen.AudioSettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            AudioSettingsScreen(
                onBack = { navController.popBackStack() },
                playerViewModel = playerViewModel,
                onNavigateToEqualizer = { navController.navigate(Screen.Equalizer.createRoute()) },
                highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty()
            )
        }

        navigationPage(
            route = Screen.Equalizer.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsLevel3Or4Scope(closeSettings) {
                EqualizerScreen(
                    onBack = { navController.popBackStack() },
                    highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty()
                )
            }
        }

        navigationPage(
            route = Screen.BackupSettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            BackupSettingsScreen(
                onBack = { navController.popBackStack() },
                mainViewModel = mainViewModel,
                highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty()
            )
        }

        navigationPage(
            route = Screen.CoverMediaSettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsLevel3Or4Scope(closeSettings) {
                CoverMediaSettingsScreen(
                    onBack = { navController.popBackStack() },
                    highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty()
                )
            }
        }

        navigationPage(Screen.SettingsWizard.route) {
            // The wizard can be the NavHost start destination on first launch — popping then
            // would leave an empty stack, so fall back to opening the main pages instead.
            val leaveWizard = {
                if (!navController.popBackStack()) {
                    navController.navigate(com.ella.music.MAIN_PAGES_ROUTE) {
                        popUpTo(Screen.SettingsWizard.route) { inclusive = true }
                    }
                }
            }
            SettingsWizardScreen(
                onBack = { leaveWizard() },
                onOpenScanFolders = { navController.navigate(Screen.ScanSettings.createRoute()) },
                onOpenCoverMedia = { navController.navigate(Screen.CoverMediaSettings.createRoute()) },
                onFinish = { leaveWizard() },
                mainViewModel = mainViewModel
            )
        }

        navigationPage(Screen.SettingsMaintenance.route) {
            SettingsMaintenanceScreen(
                onBack = { navController.popBackStack() },
                onNavigateToSetupWizard = { navController.navigate(Screen.SettingsWizard.route) },
                onNavigateToPerformanceDiagnostics = { navController.navigate(Screen.PerformanceDiagnostics.route) },
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel
            )
        }

        navigationPage(Screen.PerformanceDiagnostics.route) {
            PerformanceDiagnosticsScreen(onBack = { navController.popBackStack() })
        }

        navigationPage(
            route = Screen.SettingsDetail.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsDetailScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLyricFont = { navController.navigate(Screen.LyricFont.route) },
                mode = SettingsDetailMode.AppearanceHome,
                onNavigateToBottomNavigationSettings = {
                    navController.navigate(Screen.BottomNavigationSettings.route)
                },
                onNavigateToHomeDisplaySettings = {
                    navController.navigate(Screen.HomeDisplaySettings.createRoute(""))
                },
                onNavigateToPlayerShortcutSettings = { mode ->
                    navController.navigate(Screen.PlayerShortcutSettings.createRoute(mode))
                },
                onNavigateToAppearancePage = { page ->
                    navController.navigate(Screen.AppearanceSubpage.createRoute(page))
                },
                highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty(),
                onCloseSettings = closeSettings
            )
        }

        navigationPage(
            route = Screen.AppearanceSubpage.route,
            arguments = listOf(
                navArgument("page") { defaultValue = "theme" },
                navArgument("highlight") { defaultValue = "" }
            )
        ) { backStackEntry ->
            val page = java.net.URLDecoder.decode(
                backStackEntry.arguments?.getString("page").orEmpty().ifBlank { "theme" },
                "UTF-8"
            )
            SettingsLevel3Or4Scope(closeSettings) {
                AppearanceSubpageScreen(
                    page = page,
                    onBack = { navController.popBackStack() },
                    highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty(),
                    onNavigateToBottomNavigationSettings = {
                        navController.navigate(Screen.BottomNavigationSettings.route)
                    },
                    onNavigateToPlayerShortcutSettings = { mode ->
                        navController.navigate(Screen.PlayerShortcutSettings.createRoute(mode))
                    },
                    onNavigateToAppearancePage = { nestedPage ->
                        navController.navigate(Screen.AppearanceSubpage.createRoute(nestedPage))
                    }
                )
            }
        }

        navigationPage(Screen.BottomNavigationSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                BottomNavigationSettingsScreen(
                    onBack = { navController.popBackStack() }
                )
            }
        }

        navigationPage(
            route = Screen.PlayerShortcutSettings.route,
            arguments = listOf(
                navArgument("mode") { defaultValue = "horizontal" }
            )
        ) { backStackEntry ->
            val modeArg = backStackEntry.arguments?.getString("mode").orEmpty()
            val initialMode = if (modeArg == "non_immersive") {
                com.ella.music.ui.settings.PlayerShortcutEditMode.NonImmersive4
            } else {
                com.ella.music.ui.settings.PlayerShortcutEditMode.Horizontal5
            }
            SettingsLevel3Or4Scope(closeSettings) {
                PlayerShortcutSettingsScreen(
                    initialMode = initialMode,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        navigationPage(
            route = Screen.LibrarySettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsDetailScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLyricFont = { navController.navigate(Screen.LyricFont.route) },
                mode = SettingsDetailMode.LibraryScanning,
                highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty(),
                onNavigateToScanFolders = { navController.navigate(Screen.ScanSettings.createRoute()) },
                onNavigateToNavidromeConfig = { navController.navigate(Screen.NavidromeServerSettings.route) },
                onNavigateToOpenSubsonicConfig = { navController.navigate(Screen.OpenSubsonicServerSettings.route) },
                onNavigateToEmbyConfig = { navController.navigate(Screen.EmbyServerSettings.route) },
                onNavigateToWebDavConfig = { navController.navigate(Screen.WebDavLibrary.route) },
                onNavigateToSmbConfig = { navController.navigate(Screen.SmbLibrary.route) },
                onNavigateToTransferConfig = { source -> navController.navigate(Screen.TransferLibrary.createRoute(source)) },
                onNavigateToSourcePlugins = { navController.navigate(Screen.SourcePluginSettings.route) },
                mainViewModel = mainViewModel,
                onCloseSettings = closeSettings
            )
        }

        navigationPage(Screen.NavidromeServerSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                RemoteServerSettingsScreen(
                    provider = RemoteMusicProvider.Navidrome,
                    onBack = { navController.popBackStack() },
                    onNavigateToEditor = { serverId ->
                        navController.navigate(Screen.RemoteServerEditor.createRoute(RemoteMusicProvider.Navidrome, serverId))
                    }
                )
            }
        }

        navigationPage(Screen.OpenSubsonicServerSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                RemoteServerSettingsScreen(
                    provider = RemoteMusicProvider.OpenSubsonic,
                    onBack = { navController.popBackStack() },
                    onNavigateToEditor = { serverId ->
                        navController.navigate(Screen.RemoteServerEditor.createRoute(RemoteMusicProvider.OpenSubsonic, serverId))
                    }
                )
            }
        }

        navigationPage(Screen.EmbyServerSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                RemoteServerSettingsScreen(
                    provider = RemoteMusicProvider.Emby,
                    onBack = { navController.popBackStack() },
                    onNavigateToEditor = { serverId ->
                        navController.navigate(Screen.RemoteServerEditor.createRoute(RemoteMusicProvider.Emby, serverId))
                    }
                )
            }
        }

        navigationPage(
            route = Screen.RemoteServerEditor.route,
            arguments = listOf(
                navArgument("provider") { type = NavType.StringType },
                navArgument("serverId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val providerId = backStackEntry.arguments?.getString("provider").orEmpty()
            val serverId = backStackEntry.arguments?.getString("serverId")
            val provider = RemoteMusicProvider.fromId(providerId)
            SettingsLevel3Or4Scope(closeSettings) {
                RemoteServerEditorScreen(
                    provider = provider,
                    serverId = serverId,
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() }
                )
            }
        }

        navigationPage(
            route = Screen.IntegrationSettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsDetailScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLyricFont = { navController.navigate(Screen.LyricFont.route) },
                mode = SettingsDetailMode.Integrations,
                highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty(),
                onNavigateToLastFmSettings = { navController.navigate(Screen.LastFmSettings.route) },
                onCloseSettings = closeSettings
            )
        }

        navigationPage(Screen.LastFmSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                LastFmSettingsScreen(onBack = { navController.popBackStack() })
            }
        }

        navigationPage(
            route = Screen.LyricSettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsDetailScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLyricFont = { navController.navigate(Screen.LyricFont.route) },
                onNavigateToLyricPluginSources = { navController.navigate(Screen.LyricPluginSources.route) },
                playerViewModel = playerViewModel,
                showOnlyLyrics = true,
                highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty(),
                onCloseSettings = closeSettings
            )
        }

        navigationPage(
            route = Screen.HomeDisplaySettings.route,
            arguments = listOf(navArgument("highlight") { defaultValue = "" })
        ) { backStackEntry ->
            SettingsLevel3Or4Scope(closeSettings) {
                SettingsDetailScreen(
                    onBack = { navController.popBackStack() },
                    onNavigateToLyricFont = { navController.navigate(Screen.LyricFont.route) },
                    mode = SettingsDetailMode.AppearanceHome,
                    initialHomeDisplay = true,
                    onNavigateToBottomNavigationSettings = {
                        navController.navigate(Screen.BottomNavigationSettings.route)
                    },
                    highlightKey = backStackEntry.arguments?.getString("highlight").orEmpty(),
                    onCloseSettings = closeSettings
                )
            }
        }

        navigationPage(Screen.LyricPluginSources.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                LyricPluginSourceSettingsScreen(
                    onBack = { navController.popBackStack() }
                )
            }
        }

        navigationPage(Screen.LyricFont.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                LyricFontScreen(
                    onBack = { navController.popBackStack() }
                )
            }
        }

        navigationPage(Screen.Logs.route) {
            LogScreen(
                onBack = { navController.popBackStack() }
            )
        }

        navigationPage(Screen.MusicFreeOnline.route) {
            MusicFreeOnlineScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToPlayer = onNavigateToPlayer,
                onNavigateToPluginSettings = { navController.navigate(Screen.MusicFreePlugins.route) },
                onNavigateToAlbum = { navController.navigate(Screen.AlbumDetail.createRoute(it)) },
                onNavigateToArtist = { navController.navigate(Screen.ArtistDetail.createRoute(it)) }
            )
        }
        navigationPage(Screen.MusicFreePlugins.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                MusicFreePluginSettingsScreen(onBack = { navController.popBackStack() })
            }
        }

        navigationPage(Screen.NeteaseSearch.route) {
            com.ella.music.ui.online.NeteaseSearchScreen(
                mainViewModel, playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToAlbum = { navController.navigate(Screen.AlbumDetail.createRoute(it)) },
                onNavigateToArtist = { navController.navigate(Screen.ArtistDetail.createRoute(it)) },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }
        navigationPage(Screen.SourcePluginSearch.route) {
            com.ella.music.ui.online.SourcePluginSearchScreen(
                mainViewModel, playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToAlbum = { navController.navigate(Screen.AlbumDetail.createRoute(it)) },
                onNavigateToArtist = { navController.navigate(Screen.ArtistDetail.createRoute(it)) },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }
        navigationPage(Screen.SourcePluginSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                com.ella.music.ui.settings.SourcePluginSettingsScreen(
                    onBack = { navController.popBackStack() },
                    mainViewModel = mainViewModel
                )
            }
        }
        navigationPage(Screen.LxOnline.route) {
            LxOnlineScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                providerOverride = RemoteMusicProvider.Lx,
                titleOverride = "LX Music",
                onBack = { navController.popBackStack() },
                onNavigateToPlayer = onNavigateToPlayer,
                onNavigateToSourceSettings = { navController.navigate(Screen.LxSourceSettings.route) },
                onNavigateToAlbum = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                onNavigateToArtist = { artistName -> navController.navigate(Screen.ArtistDetail.createRoute(artistName)) }
            )
        }

        navigationPage(Screen.LxSourceSettings.route) {
            SettingsLevel3Or4Scope(closeSettings) {
                LxSourceSettingsScreen(
                    onBack = { navController.popBackStack() }
                )
            }
        }

        navigationPage(Screen.Analytics.route) { backStackEntry ->
            mainDestination(Screen.Analytics.route, backStackEntry)
        }

        navigationPage(Screen.AiChat.route) {
            AiChatScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToPlayer = onNavigateToPlayer
            )
        }

        navigationPage(
            route = Screen.AnalyticsRanking.route,
            arguments = listOf(
                navArgument("kind") {
                    type = NavType.StringType
                    defaultValue = "duration"
                }
            )
        ) { entry ->
            com.ella.music.ui.analytics.AnalyticsRankingScreen(
                kind = entry.arguments?.getString("kind") ?: "duration",
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        navigationPage(Screen.PlaybackHistory.route) {
            PlaybackHistoryScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToAlbum = { albumId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                },
                onNavigateToArtist = { artistName ->
                    navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                }
            )
        }

        navigationPage(
            route = Screen.RecentPlayback.route,
            arguments = listOf(
                navArgument("type") {
                    type = NavType.StringType
                    defaultValue = "collection"
                }
            )
        ) { entry ->
            RecentPlaybackScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                initialType = entry.arguments?.getString("type"),
                onNavigateToRoute = { navController.navigate(it) },
                onBack = { navController.popBackStack() },
                onNavigateToPlayer = onNavigateToPlayer,
                onNavigateToAlbum = { albumId -> navController.navigate(Screen.AlbumDetail.createRoute(albumId)) },
                onNavigateToArtist = { artistName -> navController.navigate(Screen.ArtistDetail.createRoute(artistName)) }
            )
        }

        navigationPage(Screen.LibraryAnalysis.route) { backStackEntry ->
            mainDestination(Screen.LibraryAnalysis.route, backStackEntry)
        }

        navigationPage(
            route = Screen.LibraryAnalysisBucket.route,
            arguments = listOf(
                navArgument("kind") { type = NavType.StringType },
                navArgument("label") { type = NavType.StringType }
            )
        ) { entry ->
            val kind = entry.arguments?.getString("kind").orEmpty()
            val label = java.net.URLDecoder.decode(
                entry.arguments?.getString("label").orEmpty(),
                "UTF-8"
            )
            LibraryAnalysisScreen(
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                showBackButton = true,
                onNavigateToPlayer = onNavigateToPlayer,
                onNavigateToAlbum = { albumId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                },
                onNavigateToArtist = { artistName ->
                    navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                },
                initialQualityBucket = kind == "quality",
                initialBucketLabel = label
            )
        }

        navigationPage(Screen.About.route) {
            AboutScreen(
                onBack = { navController.popBackStack() },
                onNavigateToUpdate = { navController.navigate(Screen.Update.route) }
            )
        }

        navigationPage(Screen.Update.route) {
            UpdateScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
    }
}

@Composable
private fun SettingsLevel3Or4Scope(
    closeAction: () -> Unit,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalSettingsCloseAction provides closeAction,
        content = content
    )
}

private fun String.bottomDockItemIdForMetadataCategory(): String? = when (this) {
    "folder" -> SettingsManager.BOTTOM_DOCK_ITEM_FOLDER
    "year" -> SettingsManager.BOTTOM_DOCK_ITEM_YEAR
    "genre" -> SettingsManager.BOTTOM_DOCK_ITEM_GENRE
    "composer" -> SettingsManager.BOTTOM_DOCK_ITEM_COMPOSER
    "arranger" -> SettingsManager.BOTTOM_DOCK_ITEM_ARRANGER
    "lyricist" -> SettingsManager.BOTTOM_DOCK_ITEM_LYRICIST
    "producer" -> SettingsManager.BOTTOM_DOCK_ITEM_PRODUCER
    else -> null
}
