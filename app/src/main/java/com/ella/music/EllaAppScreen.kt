package com.ella.music

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.ella.music.ui.player.PlayerMorphState
import com.ella.music.ui.player.LocalPlayerMorphSurface
import com.ella.music.ui.player.LocalPlayerMorph
import com.ella.music.ui.player.playerMorphSurface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.ella.music.data.AllFilesAccess
import com.ella.music.data.BottomBarGlassEffect
import com.ella.music.data.BottomBarStyle
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.playlistIdentityKey
import com.ella.music.data.repository.MusicScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.ella.music.ui.components.MiniPlayerLyricTiming
import com.ella.music.ui.components.BottomBarLiquidGlassConfig
import com.ella.music.ui.about.aboutCardBlendColors
import com.ella.music.ui.components.LocalSettingsCardFrosting
import com.ella.music.ui.components.SettingsCardFrosting
import com.ella.music.ui.components.LocalSharedAppBackgroundVisible
import com.ella.music.ui.components.LocalBackdrop
import com.ella.music.ui.components.LocalOverlayBackdrop
import com.ella.music.ui.components.EllaDropdownPopupHost
import com.ella.music.ui.components.LocalEllaDropdownPopupHost
import com.ella.music.ui.components.LocalBottomDockHeight
import com.ella.music.ui.components.LocalTopBarBlurStyle
import com.ella.music.ui.components.SafeCoverImage
import com.ella.music.ui.components.ellaPageCanvasColor
import top.yukonga.miuix.kmp.material.isRenderEffectSupported
import com.ella.music.ui.components.TagEditorEditTracker
import com.ella.music.ui.components.supportsNowPlayingFlowBackground
import com.ella.music.ui.components.updateEllaDynamicShortcuts
import com.ella.music.ui.navigation.AppNavigation
import com.ella.music.ui.navigation.EXTRA_SHORTCUT_ROUTE
import com.ella.music.ui.navigation.LocalAppNavigator
import com.ella.music.ui.navigation.LocalNavigationPageBackground
import com.ella.music.ui.navigation.LocalNavigationRailContentInset
import com.ella.music.ui.navigation.rememberNavigationPageBackground
import com.ella.music.ui.navigation.recordNavigationPageBackground
import com.ella.music.ui.navigation.Screen
import com.ella.music.ui.navigation.EXTRA_SHORTCUT_ACTION
import com.ella.music.ui.navigation.SHORTCUT_ACTION_PLAY
import com.ella.music.ui.navigation.SHORTCUT_ACTION_SHUFFLE_ALL
import com.ella.music.player.DesktopLyricService
import com.ella.music.ui.player.PlayerScreen
import com.ella.music.ui.player.AppNowPlayingFlowBackground
import com.ella.music.ui.player.rememberAppNowPlayingArtwork
import com.ella.music.ui.settings.BackupType
import com.ella.music.ui.settings.WebDavCloudRestoreCoordinator
import com.ella.music.ui.settings.availableBackupTypes
import com.ella.music.ui.settings.hasPortableBackupAssets
import com.ella.music.ui.settings.toWebDavRestoreTypes
import com.ella.music.ui.search.LocalLibrarySearchDockState
import com.ella.music.ui.search.rememberLibrarySearchDockState
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import top.yukonga.miuix.kmp.blur.layerBackdrop as layerMiuixBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.rememberGlassNavigationRailState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.padding

// Recording the whole content layer every frame feeds the rail/dock/dropdown glass.
// Kept unconditional: measured at ~0.5ms/frame on RenderThread (unlike the per-page
// scrollable recordings, which ellaLayerBackdrop now records at half resolution).
private const val ENABLE_CONTENT_BACKDROP_RECORDING = true

@Composable
fun EllaApp(
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    isDarkTheme: Boolean,
    televisionFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val initialIslandHome = remember {
        activity?.intent?.action == MainActivity.ACTION_OPEN_HOME_FROM_ISLAND
    }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val navigationRoute = resolvedCurrentRoute(
        destinationRoute = navBackStackEntry?.destination?.route,
        fromDock = navBackStackEntry?.arguments?.let { args ->
            if (args.containsKey("fromDock")) args.getBoolean("fromDock") else null
        },
        metadataCategoryType = navBackStackEntry?.arguments?.getString("type")
    )
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    // MainActivity has already primed DataStore before this composition. Read the settings that
    // shape the root surface once so the first visible frame uses the saved dock, wallpaper and
    // mini-player configuration instead of briefly drawing their defaults.
    val initialUiSettings = remember(settingsManager) {
        runBlocking(Dispatchers.IO) {
            EllaInitialUiSettings(
                miniPlayerLyricSecondary = settingsManager.miniPlayerLyricSecondary.first(),
                miniPlayerCoverRotation = settingsManager.miniPlayerCoverRotation.first(),
                miniPlayerLyricsEnabled = settingsManager.miniPlayerLyricsEnabled.first(),
                miniPlayerRightButton = settingsManager.miniPlayerRightButton.first(),
                miniPlayerSwipeToOpenPlayer = settingsManager.miniPlayerSwipeToOpenPlayer.first(),
                bottomBarStyle = settingsManager.bottomBarStyle.first(),
                bottomBarGlassEffect = settingsManager.bottomBarGlassEffect.first(),
                bottomBarCornerRadius = settingsManager.bottomBarCornerRadius.first(),
                bottomBarLiquidBlurRadius = settingsManager.bottomBarLiquidBlurRadius.first(),
                bottomBarLiquidRefractionHeight = settingsManager.bottomBarLiquidRefractionHeight.first(),
                bottomBarLiquidRefractionAmount = settingsManager.bottomBarLiquidRefractionAmount.first(),
                bottomBarLiquidChromaticAberration = settingsManager.bottomBarLiquidChromaticAberration.first(),
                bottomDockItems = settingsManager.bottomDockItems.first(),
                bottomDockStartupItem = settingsManager.bottomDockStartupItem.first(),
                appWallpaperEnabled = settingsManager.appWallpaperEnabled.first(),
                appWallpaperUri = settingsManager.appWallpaperUri.first(),
                appWallpaperOpacity = settingsManager.appWallpaperOpacity.first(),
                appWallpaperDim = settingsManager.appWallpaperDim.first(),
                appWallpaperContentOverlay = settingsManager.appWallpaperContentOverlay.first(),
                appNowPlayingFlowBackground = settingsManager.appNowPlayingFlowBackground.first(),
                startupPosterEnabled = settingsManager.startupPosterEnabled.first(),
                startupPosterUri = settingsManager.startupPosterUri.first(),
                startupPosterDurationMs = settingsManager.startupPosterDurationMs.first(),
                startupOpenPlayer = settingsManager.startupOpenPlayer.first()
            )
        }
    }
    val mainPageCatalog = bottomDockTabCatalog()
    val mainPageState = rememberMainPageState(
        if (initialIslandHome) Screen.Home.route else
            mainPageCatalog[initialUiSettings.bottomDockStartupItem.takeIf { it in initialUiSettings.bottomDockItems }]?.route ?: Screen.Home.route
    )
    DisposableEffect(navController, mainPageState) {
        MainPageNavigation.register(navController, mainPageState)
        onDispose { MainPageNavigation.unregister(navController) }
    }
    val currentRoute = if (navigationRoute == MAIN_PAGES_ROUTE) mainPageState.selectedRoute else navigationRoute
    val scope = rememberCoroutineScope()
    val pendingWebDavRestore by WebDavCloudRestoreCoordinator.pending.collectAsState()
    val pendingAppUpgradeNotice by com.ella.music.data.AppUpgradeNotice.pending.collectAsState()
    val webDavRestoreDefaults by settingsManager.webDavRestoreDefaultTypes.collectAsState(initial = "")
    var webDavRestoreBusy by remember { mutableStateOf(false) }
    val mainActivity = context as? MainActivity
    val launchIntent = remember { activity?.intent }
    val currentProcessingIntent = remember { mutableStateOf(launchIntent) }
    var pendingShuffleAllConfirmation by remember { mutableStateOf(false) }
    DisposableEffect(mainActivity) {
        mainActivity?.onNewIntentCallback = { intent -> currentProcessingIntent.value = intent }
        onDispose { mainActivity?.onNewIntentCallback = null }
    }
    val initialNotificationPlayer = remember {
        currentProcessingIntent.value?.let {
            it.action == MainActivity.ACTION_MEDIA_NOTIFICATION_CLICK &&
                it.getBooleanExtra(MainActivity.EXTRA_OPEN_PLAYER_FROM_NOTIFICATION, false)
        } == true
    }
    // 打开应用自动进入播放界面 (设置 → 底部导航 → 启动页): the now-playing surface is part of the very
    // first frame, exactly like a media-notification tap, so a cold start lands on the player
    // instead of Home. The preference is read before composition, so no open animation runs at boot.
    val startupPlayerOpen = initialUiSettings.startupOpenPlayer && !initialIslandHome
    var showPlayerOverlay by remember { mutableStateOf(initialNotificationPlayer || startupPlayerOpen) }
    var playerDismissProgress by remember { mutableFloatStateOf(0f) }
    var playerOverlayOpenToken by remember { mutableIntStateOf(0) }
    var snapPlayerOverlay by remember { mutableStateOf(initialNotificationPlayer || startupPlayerOpen) }
    var handledNotificationIntent by remember { mutableStateOf(if (initialNotificationPlayer) currentProcessingIntent.value else null) }
    val incomingPlayerIntent = currentProcessingIntent.value
    if (incomingPlayerIntent !== handledNotificationIntent &&
        incomingPlayerIntent?.action == MainActivity.ACTION_MEDIA_NOTIFICATION_CLICK &&
        incomingPlayerIntent.getBooleanExtra(MainActivity.EXTRA_OPEN_PLAYER_FROM_NOTIFICATION, false)) {
        handledNotificationIntent = incomingPlayerIntent
        playerDismissProgress = 0f
        snapPlayerOverlay = true
        playerOverlayOpenToken++
        showPlayerOverlay = true
    }
    suspend fun openPlaybackSource() {
        // The queue occurrence carries the authoritative source. A song can occur more than
        // once in the queue, and the bridge's process-wide fallback may still point at an older
        // occurrence. Respect an explicit empty source instead of jumping to that stale route.
        val activeSong = playerViewModel.currentSong.value
        val source = if (activeSong?.playbackSourceKey != null) {
            activeSong.playbackSourceKey
                .takeIf(com.ella.music.data.PlaybackSourceNavigation::isNavigableSourceKey)
        } else {
            com.ella.music.data.PlaybackSourceNavigation.resolvedSourceKey(
                activeSong?.playlistIdentityKey()
            )
                ?: playerViewModel.playbackSourceKey.value
                ?.takeIf(com.ella.music.data.PlaybackSourceNavigation::isNavigableSourceKey)
                ?: com.ella.music.data.PlaybackSourceNavigation.resolvedSourceKey()
        }
        val route = playbackSourceRoute(source) ?: return
        val entry = navController.currentBackStackEntry
        val activeRoute = resolvedCurrentRoute(
            destinationRoute = entry?.destination?.route,
            fromDock = entry?.arguments?.let { args ->
                if (args.containsKey("fromDock")) args.getBoolean("fromDock") else null
            },
            metadataCategoryType = entry?.arguments?.getString("type")
        )
        // Inside the main pager a tab switch keeps the `main_pages` entry — the pager's
        // selected route is the effective destination. Waiting on the back-stack entry
        // alone would stall the locate request for the whole timeout (#756).
        val effectiveDestinationRoute = {
            val current = navController.currentBackStackEntry
            if (current?.destination?.route == MAIN_PAGES_ROUTE) mainPageState.selectedRoute
            else current?.destination?.route
        }
        val alreadyThere = isAtPlaybackSourceRoute(
            destinationRoute = effectiveDestinationRoute(),
            argument = { name -> entry?.arguments.navArgument(name) },
            target = route
        )
        if (!alreadyThere) {
            navController.navigatePlaybackSourceRoute(
                route = route,
                currentRoute = activeRoute
            )
        }
        withTimeoutOrNull(1_200L) {
            snapshotFlow { effectiveDestinationRoute() to navController.currentBackStackEntry }
                .first { (destination, current) ->
                    isAtPlaybackSourceRoute(
                        destinationRoute = destination,
                        argument = { name -> current?.arguments.navArgument(name) },
                        target = route
                    )
                }
        }
        snapPlayerOverlay = true
        showPlayerOverlay = false
        playerDismissProgress = 0f
        delay(48L)
        playerViewModel.requestLocateCurrentSong()
        delay(360L)
        playerViewModel.requestLocateCurrentSong()
    }
    LaunchedEffect(navController) {
        com.ella.music.data.PlaybackSourceNavigation.requests.collect {
            openPlaybackSource()
        }
    }
    val currentRouteIdentity = if (navigationRoute == MAIN_PAGES_ROUTE) mainPageIdentity(mainPageState.selectedRoute) else navRouteIdentity(
        destinationRoute = navBackStackEntry?.destination?.route,
        argument = { name -> navBackStackEntry?.arguments.navArgument(name) }
    )
    var returnToPlayerRoute by remember { mutableStateOf<String?>(null) }
    var returnToPlayerEntryId by remember { mutableStateOf<String?>(null) }
    val previousRouteIdentity = remember(navBackStackEntry, mainPageState.selectedRoute) {
        val previous = navController.previousBackStackEntry
        if (previous?.destination?.route == MAIN_PAGES_ROUTE) mainPageIdentity(mainPageState.selectedRoute) else navRouteIdentity(
            destinationRoute = previous?.destination?.route,
            argument = { name -> previous?.arguments.navArgument(name) }
        )
    }
    val restorePlayerOnBack = shouldRestorePlayerOnBack(returnToPlayerRoute, previousRouteIdentity)
    // Predictive back support was removed. Use a regular BackHandler so restore-to-player
    // and stack pops stay reliable.
    BackHandler(enabled = restorePlayerOnBack) {
        snapPlayerOverlay = true
        showPlayerOverlay = true
        playerDismissProgress = 0f
        navController.popBackStack()
    }
    LaunchedEffect(currentRouteIdentity, navBackStackEntry?.id) {
        val saved = returnToPlayerRoute ?: return@LaunchedEffect
        if (currentRouteIdentity == saved && navBackStackEntry?.id == returnToPlayerEntryId) {
            returnToPlayerRoute = null
            returnToPlayerEntryId = null
            playerDismissProgress = 0f
            // Snap the resident overlay back instead of playing the open animation.
            // Animating made returning from artist/album/lyrics feel like a close + reopen (#469).
            snapPlayerOverlay = true
            showPlayerOverlay = true
        } else if (showPlayerOverlay) {
            // Wait until the destination has painted. Hiding on the same frame as the
            // route change flashes Home under the overlay (#495, #564). This also covers
            // pushing an identical destination: same identity, different entry id (#761).
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            snapPlayerOverlay = true
            showPlayerOverlay = false
            playerDismissProgress = 0f
        }
    }
    // Keep the player surface resident in the composition tree once it has been opened, and
    // Drive the surface/artwork morph instead of adding/removing the whole
    // (very heavy) PlayerScreen each time. This removes the first-composition cost that used
    // to land on the slide-in animation frames and caused a stutter on every open.
    var playerEverShown by remember { mutableStateOf(initialNotificationPlayer || startupPlayerOpen) }
    val playerResident = showPlayerOverlay || playerEverShown
    // 0f = expanded player, 1f = collapsed mini-player.
    val playerOpenAnim = remember {
        Animatable(if (initialNotificationPlayer || startupPlayerOpen) 0f else 1f)
    }
    val playerMorph = remember { PlayerMorphState {
        if (!showPlayerOverlay && snapPlayerOverlay) 0f
        else (1f - playerOpenAnim.value) * (1f - playerDismissProgress)
    } }
    playerMorph.onOpeningStart = {
        playerEverShown = true
        playerDismissProgress = 0f
        playerOverlayOpenToken++
    }
    playerMorph.onOpeningComplete = {
        snapPlayerOverlay = true
        showPlayerOverlay = true
    }
    LaunchedEffect(showPlayerOverlay) {
        if (showPlayerOverlay) playerEverShown = true
        val target = if (showPlayerOverlay) 0f else 1f
        if (snapPlayerOverlay) {
            playerOpenAnim.snapTo(target)
            playerMorph.openingProgress = null
            snapPlayerOverlay = false
        } else {
            playerOpenAnim.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = if (showPlayerOverlay) 320 else 240,
                    easing = if (showPlayerOverlay) {
                        CubicBezierEasing(0.20f, 0.95f, 0.22f, 1f)
                    } else {
                        CubicBezierEasing(0.35f, 0f, 0.65f, 1f)
                    }
                )
            )
        }
    }
    val openingPlayer by remember { androidx.compose.runtime.derivedStateOf { playerMorph.openingProgress != null } }
    val isPlayerVisible = showPlayerOverlay || openingPlayer || currentRoute == Screen.Player.route
    val showLyrics by playerViewModel.showLyrics.collectAsState()
    var appInForeground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appInForeground = true
                Lifecycle.Event.ON_STOP -> appInForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerViewModel.desktopLyricBridge.setHostPage(DesktopLyricService.HOST_PAGE_NONE)
        }
    }
    LaunchedEffect(isPlayerVisible, showLyrics, appInForeground) {
        playerViewModel.desktopLyricBridge.setHostPage(
            when {
                !appInForeground -> DesktopLyricService.HOST_PAGE_NONE
                isPlayerVisible && showLyrics -> DesktopLyricService.HOST_PAGE_LYRICS
                isPlayerVisible -> DesktopLyricService.HOST_PAGE_PLAYER
                else -> DesktopLyricService.HOST_PAGE_NONE
            }
        )
    }
    val libraryCacheLoaded by mainViewModel.libraryCacheLoaded.collectAsState()
    val setupWizardCompleted by settingsManager.setupWizardCompleted.collectAsState(initial = true)
    val fullTagSearchPromptHandled by settingsManager.fullTagSearchPromptHandled.collectAsState(initial = true)
    val localPlaylistScanPromptHandled by settingsManager.localPlaylistScanPromptHandled.collectAsState(initial = true)
    val allFilesAccessPromptHandled by settingsManager.allFilesAccessPromptHandled.collectAsState(initial = true)
    val autoScanLocalPlaylists by settingsManager.autoScanLocalPlaylists.collectAsState(initial = false)
    val shortcutLibraryLabel by settingsManager.shortcutLibraryLabel.collectAsState(initial = SettingsManager.DEFAULT_SHORTCUT_LIBRARY_LABEL)
    val shortcutPlaylistsLabel by settingsManager.shortcutPlaylistsLabel.collectAsState(initial = SettingsManager.DEFAULT_SHORTCUT_PLAYLISTS_LABEL)
    val shortcutFolderLabel by settingsManager.shortcutFolderLabel.collectAsState(initial = SettingsManager.DEFAULT_SHORTCUT_FOLDER_LABEL)
    val appShortcutOrder by settingsManager.appShortcutOrder.collectAsState(initial = SettingsManager.DEFAULT_APP_SHORTCUT_ORDER)
    val isScanning by mainViewModel.isScanning.collectAsState()
    var showLocalPlaylistScanPrompt by remember { mutableStateOf(false) }
    var showAllFilesAccessPrompt by remember { mutableStateOf(false) }
    var localPlaylistAutoScanHandled by rememberSaveable { mutableStateOf(false) }

    // #200: a single scan — or a burst of quick back-to-back scans (e.g. after toggling several
    // folders) — should show the "scanning" / "scan finished" toasts at most once each, not once per
    // individual scan/summary. Treat the whole scanning burst as one unit: show "scanning" on the
    // first rising edge, and "finished" only once the library has stayed idle for a short grace
    // window (LaunchedEffect(isScanning) is cancelled + relaunched whenever isScanning flips, so a
    // new scan starting within the grace window seamlessly extends the same burst).
    var scanBurstActive by remember { mutableStateOf(false) }
    var latestScanSummary by remember { mutableStateOf<MusicScanSummary?>(null) }

    LaunchedEffect(mainViewModel) {
        mainViewModel.scanSummaryEvents.collect { summary -> latestScanSummary = summary }
    }

    val scanToastLibrarySource by settingsManager.librarySource.collectAsState(initial = "")
    LaunchedEffect(isScanning) {
        // NetEase syncs favourites rather than scanning files; its refreshes stay silent.
        if (scanToastLibrarySource == SettingsManager.LIBRARY_SOURCE_NETEASE) {
            scanBurstActive = false
            return@LaunchedEffect
        }
        if (isScanning) {
            if (!scanBurstActive) {
                scanBurstActive = true
                latestScanSummary = null
                Toast.makeText(context, context.getString(R.string.library_scan_started), Toast.LENGTH_SHORT).show()
            }
        } else if (scanBurstActive) {
            delay(900)
            scanBurstActive = false
            latestScanSummary?.let { summary ->
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.library_scan_finished_summary,
                        summary.total,
                        summary.added,
                        summary.updated,
                        summary.deleted
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    LaunchedEffect(currentProcessingIntent.value) {
        val activity = context as? Activity
        if (currentProcessingIntent.value?.action == MainActivity.ACTION_OPEN_HOME_FROM_ISLAND) {
            // A card-header tap always returns Home, including a warm app left on settings
            // or the player and a cold start configured to open the now-playing surface.
            snapPlayerOverlay = true
            showPlayerOverlay = false
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            navController.navigateBottomDockRoute(Screen.Home.route, currentRoute)
            currentProcessingIntent.value?.action = null
        }
        val shortcutAction = currentProcessingIntent.value?.resolveShortcutAction().orEmpty()
        when (shortcutAction) {
            SHORTCUT_ACTION_PLAY -> {
                when {
                    playerViewModel.currentSong.value != null || playerViewModel.hasSavedPlaybackQueue() -> {
                        playerViewModel.playRestoredQueue()
                    }
                    else -> {
                        val songs = mainViewModel.songs.first { it.isNotEmpty() }
                        playerViewModel.setPlaylist(songs, 0)
                    }
                }
                runCatching {
                    navController.navigate(Screen.Player.route) {
                        launchSingleTop = true
                    }
                }
            }
            SHORTCUT_ACTION_SHUFFLE_ALL -> {
                pendingShuffleAllConfirmation = true
            }
        }

        val handoffUri = currentProcessingIntent.value?.data
            ?.takeIf { it.scheme == "halcyon" && it.host == "player" }
        if (handoffUri != null) {
            val handoffId = handoffUri.getQueryParameter("id")?.toLongOrNull()
            val handoffPath = handoffUri.getQueryParameter("path")
            val songs = mainViewModel.songs.first { it.isNotEmpty() }
            val handoffSong = songs.firstOrNull { song ->
                (handoffId != null && song.id == handoffId) ||
                    (!handoffPath.isNullOrBlank() && song.path == handoffPath)
            }
            if (handoffSong != null) {
                playerViewModel.playSong(handoffSong)
                handoffUri.getQueryParameter("position")?.toLongOrNull()?.let { positionMs ->
                    playerViewModel.seekTo(positionMs.coerceAtLeast(0L))
                }
            }
        }

        val shortcutRoute = currentProcessingIntent.value?.resolveShortcutRoute().orEmpty()
        if (shortcutRoute.isNotBlank()) {
            runCatching {
                navController.navigateShortcutRoute(
                    route = shortcutRoute,
                    selectedMainRoute = mainPageState.selectedRoute,
                    coldStart = currentProcessingIntent.value === launchIntent
                )
            }
        }
        currentProcessingIntent.value?.removeExtra(EXTRA_SHORTCUT_ACTION)
        currentProcessingIntent.value?.removeExtra(EXTRA_SHORTCUT_ROUTE)
        currentProcessingIntent.value?.removeExtra(MainActivity.EXTRA_OPEN_PLAYER_FROM_NOTIFICATION)
        if (currentProcessingIntent.value?.action == MainActivity.ACTION_MEDIA_NOTIFICATION_CLICK) {
            currentProcessingIntent.value?.action = null
        }
        currentProcessingIntent.value?.setData(null)
    }

    LaunchedEffect(appShortcutOrder, shortcutLibraryLabel, shortcutPlaylistsLabel, shortcutFolderLabel) {
        updateEllaDynamicShortcuts(
            context = context,
            shortcutIds = appShortcutOrder,
            libraryLabel = shortcutLibraryLabel,
            searchLabel = shortcutPlaylistsLabel,
            shuffleLabel = shortcutFolderLabel
        )
    }

    @Suppress("DEPRECATION")
    LaunchedEffect(isPlayerVisible, isDarkTheme) {
        val window = (view.context as ComponentActivity).window
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = if (isPlayerVisible) false else !isDarkTheme
            isAppearanceLightNavigationBars = if (isPlayerVisible) false else !isDarkTheme
        }
    }

    val bottomBarStyle by settingsManager.bottomBarStyle.collectAsState(initial = initialUiSettings.bottomBarStyle)
    val isTabletDevice = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val showBottomBar = currentRoute.isBottomDockRoute()
    val windowSize = LocalWindowInfo.current.containerSize
    val homeSearchPreference by settingsManager.homeSearchTarget.collectAsState(initial = "local")
    val searchLibrarySource by settingsManager.librarySource.collectAsState(initial = SettingsManager.LIBRARY_SOURCE_LOCAL)
    val homeSearchRoute = when (com.ella.music.data.resolveHomeSearchTarget(searchLibrarySource, homeSearchPreference)) {
        "netease" -> Screen.NeteaseSearch.route
        "sourceplugin" -> Screen.SourcePluginSearch.route
        "lx" -> Screen.LxOnline.route
        "musicfree" -> Screen.MusicFreeOnline.route
        else -> Screen.LibrarySearch.createRoute(localOnly = true)
    }
    // The rail's search destination can resolve to an online-source page (lx_online etc.), which
    // is not a dock route; keep the rail mounted there or the rail's own search icon unmounts it.
    val onConfiguredSearchRoute = currentRoute != null && currentRoute.matchesRoute(homeSearchRoute)
    val showNavigationRail = (currentRoute.keepsNavigationRailRoute() || onConfiguredSearchRoute) &&
        with(LocalDensity.current) {
            useNavigationRail(
                style = bottomBarStyle,
                windowWidthDp = windowSize.width.toDp().value,
                windowHeightDp = windowSize.height.toDp().value,
                tablet = isTabletDevice
            )
        }
    val effectiveBottomBarStyle = bottomBarStyle
    val canCompactBottomDock = showBottomBar && !showNavigationRail
    var bottomDockMode by rememberSaveable { mutableStateOf(BottomDockMode.Expanded) }
    var bottomDockHeightPx by remember { mutableIntStateOf(0) }
    var expandedBottomDockHeightPx by remember { mutableIntStateOf(0) }
    var posterWallFullscreen by rememberSaveable { mutableStateOf(false) }

    val currentSong by playerViewModel.currentSong.collectAsState()
    val isPlaying by playerViewModel.isPlaying.collectAsState()
    val librarySongs by mainViewModel.songs.collectAsState()
    val showAlbumArtists by settingsManager.showAlbumArtists.collectAsState(initial = true)
    val parseFeaturedArtists by settingsManager.parseFeaturedArtists.collectAsState(initial = false)
    val artistWordmarkDownload by settingsManager.artistWordmarkDownload.collectAsState(initial = null)
    val nameSplitRevision by com.ella.music.data.NameSplitConfigStore.revision.collectAsState()

    LaunchedEffect(
        libraryCacheLoaded,
        setupWizardCompleted
    ) {
        if (!libraryCacheLoaded || setupWizardCompleted) return@LaunchedEffect
        val wizardAlreadyOpen = runCatching {
            navController.getBackStackEntry(Screen.SettingsWizard.route)
        }.isSuccess
        if (!wizardAlreadyOpen) {
            navController.navigate(Screen.SettingsWizard.route)
        }
    }

    val allFilesAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        scope.launch {
            settingsManager.setAllFilesAccessPromptHandled(true)
            if (AllFilesAccess.isGranted(context)) {
                mainViewModel.scanMusic()
            }
        }
    }

    LaunchedEffect(
        libraryCacheLoaded,
        allFilesAccessPromptHandled,
        setupWizardCompleted,
        showLocalPlaylistScanPrompt
    ) {
        if (!libraryCacheLoaded || !setupWizardCompleted) return@LaunchedEffect
        if (allFilesAccessPromptHandled || AllFilesAccess.isGranted(context)) return@LaunchedEffect
        if (showLocalPlaylistScanPrompt) return@LaunchedEffect
        showAllFilesAccessPrompt = true
    }

    LaunchedEffect(
        libraryCacheLoaded,
        setupWizardCompleted,
        localPlaylistScanPromptHandled,
        autoScanLocalPlaylists,
        librarySongs
    ) {
        if (!libraryCacheLoaded || !setupWizardCompleted || librarySongs.isEmpty()) return@LaunchedEffect
        if (!localPlaylistScanPromptHandled) {
            showLocalPlaylistScanPrompt = true
            return@LaunchedEffect
        }
        if (autoScanLocalPlaylists && !localPlaylistAutoScanHandled) {
            localPlaylistAutoScanHandled = true
            mainViewModel.scanLocalPlaylistFiles()
        }
    }

    LaunchedEffect(
        libraryCacheLoaded,
        setupWizardCompleted,
        librarySongs,
        showAlbumArtists,
        parseFeaturedArtists,
        artistWordmarkDownload,
        nameSplitRevision
    ) {
        if (!libraryCacheLoaded || !setupWizardCompleted || librarySongs.isEmpty()) return@LaunchedEffect
        val mode = artistWordmarkDownload ?: return@LaunchedEffect
        val networkAllowed = when (mode) {
            SettingsManager.ARTIST_WORDMARK_DOWNLOAD_ALWAYS -> true
            SettingsManager.ARTIST_WORDMARK_DOWNLOAD_WIFI -> com.ella.music.data.lastfm.isWifiConnected(context)
            else -> false
        }
        if (!networkAllowed) {
            com.ella.music.data.AppleMusicArtistWordmarkRepository.cancelPrecache()
            return@LaunchedEffect
        }
        val artistNames = kotlinx.coroutines.withContext(Dispatchers.Default) {
            linkedSetOf<String>().also { names ->
                librarySongs.forEach { song ->
                    com.ella.music.data.artistNamesForSong(song, parseFeaturedArtists).forEach(names::add)
                    if (showAlbumArtists) {
                        com.ella.music.data.splitArtistNames(song.albumArtist).forEach(names::add)
                    }
                }
            }
        }
        com.ella.music.data.AppleMusicArtistWordmarkRepository.ensurePrecache(
            context = context.applicationContext,
            artistNames = artistNames,
            allowNetwork = true
        )
    }

    DisposableEffect(lifecycleOwner, mainViewModel, playerViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                com.ella.music.ui.components.clearArtworkModelMemoryCache()
                playerViewModel.ensurePlayerConnected()
                TagEditorEditTracker.consume()?.let { editedSong ->
                    mainViewModel.refreshSongAfterExternalEdit(editedSong) { updatedSong ->
                        playerViewModel.refreshCurrentSongAfterExternalEdit(updatedSong)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val currentPosition by playerViewModel.currentPosition.collectAsState()
    val duration by playerViewModel.duration.collectAsState()
    val lyrics by playerViewModel.lyrics.collectAsState()
    val currentLyricIndex by playerViewModel.currentLyricIndex.collectAsState()
    val miniPlayerLyricSecondary by settingsManager.miniPlayerLyricSecondary.collectAsState(initial = initialUiSettings.miniPlayerLyricSecondary)
    val miniPlayerCoverRotation by settingsManager.miniPlayerCoverRotation.collectAsState(initial = initialUiSettings.miniPlayerCoverRotation)
    val miniPlayerLyricsEnabled by settingsManager.miniPlayerLyricsEnabled.collectAsState(initial = initialUiSettings.miniPlayerLyricsEnabled)
    val miniPlayerRightButton by settingsManager.miniPlayerRightButton.collectAsState(initial = initialUiSettings.miniPlayerRightButton)
    val miniPlayerSwipeToOpenPlayer by settingsManager.miniPlayerSwipeToOpenPlayer.collectAsState(
        initial = initialUiSettings.miniPlayerSwipeToOpenPlayer
    )
    val bottomBarGlassEffect by settingsManager.bottomBarGlassEffect.collectAsState(initial = initialUiSettings.bottomBarGlassEffect)
    val bottomBarCornerRadius by settingsManager.bottomBarCornerRadius.collectAsState(
        initial = initialUiSettings.bottomBarCornerRadius
    )
    val bottomBarLiquidBlurRadius by settingsManager.bottomBarLiquidBlurRadius.collectAsState(
        initial = initialUiSettings.bottomBarLiquidBlurRadius
    )
    val bottomBarLiquidRefractionHeight by settingsManager.bottomBarLiquidRefractionHeight.collectAsState(
        initial = initialUiSettings.bottomBarLiquidRefractionHeight
    )
    val bottomBarLiquidRefractionAmount by settingsManager.bottomBarLiquidRefractionAmount.collectAsState(
        initial = initialUiSettings.bottomBarLiquidRefractionAmount
    )
    val bottomBarLiquidChromaticAberration by settingsManager.bottomBarLiquidChromaticAberration.collectAsState(
        initial = initialUiSettings.bottomBarLiquidChromaticAberration
    )
    val bottomDockItemIds by settingsManager.bottomDockItems.collectAsState(
        initial = initialUiSettings.bottomDockItems
    )
    val bottomDockMergeSearch by settingsManager.bottomDockMergeSearch.collectAsState(initial = true)
    val topBarBlurStyle by settingsManager.topBarBlurStyle.collectAsState(initial = SettingsManager.TOP_BAR_BLUR_OFF)
    val appWallpaperEnabled by settingsManager.appWallpaperEnabled.collectAsState(initial = initialUiSettings.appWallpaperEnabled)
    val appWallpaperUri by settingsManager.appWallpaperUri.collectAsState(initial = initialUiSettings.appWallpaperUri)
    val appWallpaperOpacity by settingsManager.appWallpaperOpacity.collectAsState(initial = initialUiSettings.appWallpaperOpacity)
    val appWallpaperDim by settingsManager.appWallpaperDim.collectAsState(initial = initialUiSettings.appWallpaperDim)
    val appWallpaperContentOverlay by settingsManager.appWallpaperContentOverlay.collectAsState(
        initial = initialUiSettings.appWallpaperContentOverlay
    )
    val appNowPlayingFlowBackground by settingsManager.appNowPlayingFlowBackground.collectAsState(
        initial = initialUiSettings.appNowPlayingFlowBackground
    )
    val startupPosterEnabled by settingsManager.startupPosterEnabled.collectAsState(initial = initialUiSettings.startupPosterEnabled)
    val startupPosterUri by settingsManager.startupPosterUri.collectAsState(initial = initialUiSettings.startupPosterUri)
    val startupPosterDurationMs by settingsManager.startupPosterDurationMs.collectAsState(
        initial = initialUiSettings.startupPosterDurationMs
    )
    var showStartupPoster by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(startupPosterEnabled, startupPosterUri, startupPosterDurationMs) {
        if (startupPosterEnabled && startupPosterUri.isNotBlank() && showStartupPoster) {
            kotlinx.coroutines.delay(startupPosterDurationMs.toLong())
            showStartupPoster = false
        }
    }

    val currentLyricLine = lyrics.getOrNull(currentLyricIndex)
    val allowTabletExpandedMiniLyrics = isTabletDevice && bottomDockMode == BottomDockMode.Expanded
    val miniPlayerLyricsVisible = miniPlayerLyricsEnabled || allowTabletExpandedMiniLyrics
    val miniPlayerLyricText = if (isPlaying && miniPlayerLyricsVisible) {
        currentLyricLine?.text?.takeIf { it.isNotBlank() && !it.isMusicSymbolOnly() }
    } else {
        null
    }
    val miniPlayerLyricSecondaryText = if (isPlaying && miniPlayerLyricsVisible) {
        com.ella.music.ui.components.miniPlayerBackingText(currentLyricLine)
            ?: when (miniPlayerLyricSecondary) {
            SettingsManager.LYRIC_SECONDARY_TRANSLATION -> currentLyricLine?.translation?.takeIf { it.isNotBlank() }
            SettingsManager.LYRIC_SECONDARY_PRONUNCIATION -> currentLyricLine?.pronunciation?.takeIf { it.isNotBlank() }
            else -> null
        }
    } else {
        null
    }

    val nextLyricLine = lyrics.getOrNull(currentLyricIndex + 1)
    val miniPlayerLyricTiming = if (isPlaying && miniPlayerLyricsVisible && currentLyricLine != null) {
        val lineStartMs = currentLyricLine.timeMs
        MiniPlayerLyricTiming(
            lineStartMs = lineStartMs,
            lineEndMs = currentLyricLine.endMs
                ?: nextLyricLine?.timeMs
                ?: (lineStartMs + 5_000L),
            words = currentLyricLine.words,
            agent = currentLyricLine.agent,
            backgroundWords = currentLyricLine.backgroundWords,
            backgroundText = currentLyricLine.backgroundText
        )
    } else {
        null
    }

    val miniPlayerLyricProgress = miniPlayerLyricTiming?.progressAt(currentPosition) ?: 0f

    val showMiniPlayer = currentSong != null &&
        currentRoute != Screen.PosterWall.route &&
        currentRoute != Screen.Player.route &&
        currentRoute != Screen.AiChat.route &&
        currentRoute != Screen.Update.route &&
        currentRoute != Screen.About.route &&
        currentRoute != Screen.SettingsWizard.route
    LaunchedEffect(showMiniPlayer, canCompactBottomDock) {
        if (!showMiniPlayer || !canCompactBottomDock) bottomDockMode = BottomDockMode.Expanded
    }

    val inSearchDock = currentRoute.isSearchRoute()
    val dockScrollConnection = remember(showMiniPlayer, canCompactBottomDock, inSearchDock) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (inSearchDock || !showMiniPlayer || !canCompactBottomDock || source != NestedScrollSource.UserInput) return Offset.Zero
                when {
                    available.y < -12f -> bottomDockMode = BottomDockMode.Compact
                    available.y > 16f -> bottomDockMode = BottomDockMode.Expanded
                }
                return Offset.Zero
            }
        }
    }

    val miuixBackdrop = rememberMiuixLayerBackdrop()
    val useGlass = true
    val bottomDockSpecs = bottomDockTabCatalog()
    val tabs = SettingsManager.visibleBottomDockItems(bottomDockItemIds, bottomDockMergeSearch)
        .mapNotNull { bottomDockSpecs[it] }
        .ifEmpty {
            listOfNotNull(
                bottomDockSpecs[SettingsManager.BOTTOM_DOCK_ITEM_HOME],
                bottomDockSpecs[SettingsManager.BOTTOM_DOCK_ITEM_LIBRARY],
                bottomDockSpecs[SettingsManager.BOTTOM_DOCK_ITEM_SETTINGS],
                bottomDockSpecs[SettingsManager.BOTTOM_DOCK_ITEM_PLAYLISTS]
            )
        }
    // Reset the compact dock on real navigation, but not on horizontal tab swipes between
    // main-pager pages: no vertical scrolling is involved there, so the dock keeps whatever
    // collapsed state the user's scroll left it in.
    val dockTabRoutes = remember(tabs) { tabs.map { it.route }.toSet() }
    var previousRouteForDockReset by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentRoute, canCompactBottomDock) {
        val previousRoute = previousRouteForDockReset
        previousRouteForDockReset = currentRoute
        val tabSwipe = previousRoute != null && previousRoute in dockTabRoutes && currentRoute in dockTabRoutes
        if (!tabSwipe) bottomDockMode = BottomDockMode.Expanded
    }
    val currentTabRoute = currentRoute.toCurrentTabRoute()
    // While the user drags the tab pager, the floating dock bubble tracks the destination
    // page mid-gesture (Miuix demo behaviour) instead of waiting for the route to settle.
    val liveDockTabRoute = if (navigationRoute == MAIN_PAGES_ROUTE) mainPageState.livePagerRoute else null
    // A shortcut/deeplink search stacked over another page returns there instead of a tab (#745).
    val searchStacked = navigationRoute != MAIN_PAGES_ROUTE && currentRoute.isSearchRoute()
    val searchPreviousRoute = if (searchStacked) navController.previousBackStackEntry?.destination?.route else null
    val renderedBottomBarGlassEffect = when (effectiveBottomBarStyle) {
        BottomBarStyle.Floating -> BottomBarGlassEffect.Blur
        BottomBarStyle.LiquidGlass -> BottomBarGlassEffect.LiquidGlass
        BottomBarStyle.FloatingPill -> BottomBarGlassEffect.Blur
        BottomBarStyle.Normal -> bottomBarGlassEffect
    }

    val wallpaperVisible = appWallpaperEnabled && appWallpaperUri.isNotBlank()
    val nowPlayingFlowVisible = !wallpaperVisible &&
        appNowPlayingFlowBackground &&
        currentSong != null &&
        supportsNowPlayingFlowBackground(currentRoute)
    val appNowPlayingArtwork = currentSong
        ?.takeIf { nowPlayingFlowVisible }
        ?.let { song ->
            rememberAppNowPlayingArtwork(
                song = song,
                mainViewModel = mainViewModel,
                light = !isDarkTheme
            )
    }
    val startupRoute = if (initialIslandHome) Screen.Home.route else bottomDockSpecs[initialUiSettings.bottomDockStartupItem]
        ?.takeIf { initialUiSettings.bottomDockStartupItem in initialUiSettings.bottomDockItems }
        ?.route
        ?: Screen.Home.route
    val sharedAppBackgroundVisible = wallpaperVisible || nowPlayingFlowVisible
    val startupPosterVisible = startupPosterEnabled && startupPosterUri.isNotBlank() && showStartupPoster
    val televisionFocusManager = LocalFocusManager.current

    // The root TV focus target lives in MainActivity so it can also receive media-key events.
    // Navigation replaces the focused destination, though, and Compose does not automatically
    // transfer focus to the newly composed destination. Re-enter the focus tree after each route
    // change (and after the startup poster disappears) so a remote never lands on an unfocused
    // screen. The small retry window covers lazy content and the 300 ms NavHost transition.
    LaunchedEffect(
        currentRouteIdentity,
        startupPosterVisible,
        televisionFocusRequester
    ) {
        val requester = televisionFocusRequester ?: return@LaunchedEffect
        if (startupPosterVisible) return@LaunchedEffect

        delay(320L)
        repeat(5) { attempt ->
            withFrameNanos { }
            val rootFocused = runCatching { requester.requestFocus() }.getOrDefault(false)
            if (rootFocused) {
                delay(32L)
                if (televisionFocusManager.moveFocus(FocusDirection.Enter) ||
                    televisionFocusManager.moveFocus(FocusDirection.Next)
                ) {
                    return@LaunchedEffect
                }
            }
            if (attempt < 4) delay(80L)
        }
    }
    val contentModifier = Modifier
        .fillMaxSize()
        .then(if (sharedAppBackgroundVisible) Modifier else Modifier.background(MiuixTheme.colorScheme.background))
    val stableBottomDockHeightPx = if (showMiniPlayer) {
        maxOf(bottomDockHeightPx, expandedBottomDockHeightPx)
    } else {
        bottomDockHeightPx
    }
    val bottomDockHeight = with(LocalDensity.current) { stableBottomDockHeightPx.toDp() }
    val appNavigationModifier = contentModifier
        .nestedScroll(dockScrollConnection)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
    ) {
        if (startupPosterVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeColor.Black)
            ) {
                SafeCoverImage(
                    model = Uri.parse(startupPosterUri),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    sizePx = 1800,
                    showDefaultPlaceholder = false
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ComposeColor.Black.copy(alpha = 0.10f))
                )
            }
        } else {
            val librarySearchDockState = rememberLibrarySearchDockState()
            val sharedBackgroundBackdrop = rememberMiuixLayerBackdrop()
            val railState = rememberGlassNavigationRailState(initialExpanded = false)
            val dropdownPopupHost = remember { EllaDropdownPopupHost() }
            val hasSharedBackground = wallpaperVisible || nowPlayingFlowVisible
            val navigationPageBackground = rememberNavigationPageBackground()
            // The dock still samples both page content and the now full-window background.
            val contentWithBackgroundBackdrop = com.ella.music.ui.components.liquid.rememberCombinedBackdrop(
                sharedBackgroundBackdrop, miuixBackdrop
            )
            val blurSupported = remember { isRenderEffectSupported() }
            val cardBlendColors = remember(isDarkTheme) { aboutCardBlendColors(isDarkTheme) }
            val settingsFrosting = remember(sharedBackgroundBackdrop, blurSupported, cardBlendColors) {
                SettingsCardFrosting(sharedBackgroundBackdrop, blurSupported, cardBlendColors)
            }
            CompositionLocalProvider(
                LocalPlayerMorph provides playerMorph,
                com.ella.music.ui.player.LocalPlayerLyricPositionProvider provides remember(playerViewModel) { playerViewModel::livePositionMs },
                LocalAppNavigator provides { route ->
                    if (showPlayerOverlay) {
                        returnToPlayerRoute = currentRouteIdentity
                        returnToPlayerEntryId = navBackStackEntry?.id
                        snapPlayerOverlay = true
                        showPlayerOverlay = false
                        playerDismissProgress = 0f
                    }
                    navController.navigateAppRoute(route, currentRoute)
                },
                LocalLibrarySearchDockState provides librarySearchDockState,
                LocalSharedAppBackgroundVisible provides sharedAppBackgroundVisible,
                LocalNavigationPageBackground provides (if (hasSharedBackground) navigationPageBackground else null),
                LocalTopBarBlurStyle provides topBarBlurStyle,
                LocalBottomDockHeight provides bottomDockHeight,
                LocalBackdrop provides (if (hasSharedBackground) sharedBackgroundBackdrop else null),
                LocalOverlayBackdrop provides (if (hasSharedBackground) contentWithBackgroundBackdrop else miuixBackdrop),
                LocalNavigationRailState provides (if (showNavigationRail) railState else null),
                LocalNavigationRailContentInset provides (
                    if (showNavigationRail) {
                        (GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth) * railState.progress
                    } else 0.dp
                ),
                LocalEllaDropdownPopupHost provides dropdownPopupHost,
                LocalSettingsCardFrosting provides (if (hasSharedBackground) settingsFrosting else null)
            ) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().then(
                    if (hasSharedBackground) Modifier.layerMiuixBackdrop(sharedBackgroundBackdrop) else Modifier
                ).then(
                    if (hasSharedBackground) Modifier.recordNavigationPageBackground(navigationPageBackground) else Modifier
                )) {
                    if (wallpaperVisible) {
                        val wallpaperDimAlpha = appWallpaperDim.coerceIn(0, 80) / 100f
                        val wallpaperWash = if (isDarkTheme) ComposeColor.Black else ComposeColor.White
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = appWallpaperOpacity.coerceIn(20, 100) / 100f }
                        ) {
                            SafeCoverImage(
                                model = Uri.parse(appWallpaperUri),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                sizePx = 1600,
                                showDefaultPlaceholder = false
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                wallpaperWash.copy(alpha = wallpaperDimAlpha * 0.95f),
                                                wallpaperWash.copy(alpha = wallpaperDimAlpha * 0.55f),
                                                wallpaperWash.copy(alpha = (wallpaperDimAlpha * 1.15f).coerceAtMost(0.9f))
                                            )
                                        )
                                    )
                            )
                        }
                        val contentOverlayAlpha = appWallpaperContentOverlay.coerceIn(0, 80) / 100f
                        val contentOverlayColor = if (isDarkTheme) {
                            ComposeColor.Black.copy(alpha = (contentOverlayAlpha * 0.82f).coerceAtMost(0.70f))
                        } else {
                            ComposeColor.White.copy(alpha = (contentOverlayAlpha * 0.95f).coerceAtMost(0.78f))
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(contentOverlayColor)
                        )
                    } else if (nowPlayingFlowVisible) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                        ) {
                            currentSong?.let { song ->
                                AppNowPlayingFlowBackground(
                                    song = song,
                                    mainViewModel = mainViewModel,
                                    currentPositionMs = currentPosition,
                                    isPlaying = isPlaying,
                                    light = !isDarkTheme,
                                    modifier = Modifier.fillMaxSize(),
                                    artwork = appNowPlayingArtwork
                                )
                            }
                        }
                        val contentOverlayAlpha = appWallpaperContentOverlay.coerceIn(0, 80) / 100f
                        val contentOverlayColor = if (isDarkTheme) {
                            ComposeColor.Black.copy(alpha = (contentOverlayAlpha * 0.82f).coerceAtMost(0.70f))
                        } else {
                            ComposeColor.White.copy(alpha = (contentOverlayAlpha * 0.95f).coerceAtMost(0.78f))
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(contentOverlayColor)
                        )
                    }
                }
            // Keep one navigation/content composition across window changes; only the rail's
            // clearance changes, so page state and the mini-player survive rotation. The glass
            // rail is a full-space overlay (collapsed top capsule -> expanded start panel), not
            // a width-reserving Row child, so content slides right with railState.progress.
            // The recorded layer stays full-width with the page canvas underneath, so the
            // expanded rail's glass panel has something to blur instead of dead window black;
            // with a shared background the transparent strip lets the wallpaper show through.
            Box(
                Modifier.fillMaxSize().then(
                    if (showNavigationRail) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                    else Modifier
                )
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (showNavigationRail && !hasSharedBackground) {
                            Modifier.background(ellaPageCanvasColor())
                        } else Modifier
                    )
                    .then(
                        if (ENABLE_CONTENT_BACKDROP_RECORDING) Modifier.layerMiuixBackdrop(miuixBackdrop) else Modifier
                    )
            ) {
            // Page content keeps the full viewport width; each page pads its own start edge by
            // LocalNavigationRailContentInset, so the page background stays recorded underneath
            // the expanded rail's glass panel (which samples it) instead of exposing window black.
            Box(Modifier.fillMaxSize()) {
                AppNavigation(
                    navController = navController,
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    initialBottomDockItems = initialUiSettings.bottomDockItems,
                    initialStartDestination = startupRoute,
                    mainPageState = mainPageState,
                    mainPageRoutes = tabs.map { it.route }.let { routes ->
                        if (routes.any { it.startsWith(Screen.LibrarySearch.baseRoute) }) routes else routes + homeSearchRoute
                    },
                    mainPageSwipeEnabled = showBottomBar && !showNavigationRail && !showPlayerOverlay,
                    modifier = appNavigationModifier,
                    posterWallBottomPadding = if (showMiniPlayer) bottomDockHeight else 0.dp,
                    onPosterWallFullscreenChanged = { posterWallFullscreen = it },
                    onNavigateToPlayer = {
                        playerDismissProgress = 0f
                        playerOverlayOpenToken++
                        showPlayerOverlay = true
                    }
                )
            }
            }
            // The dock is a sibling of the recorded layer, not a child: its glass surfaces
            // sample miuixBackdrop, which must not contain its own draw calls or the RenderNode
            // tree self-references (RenderThread stack overflow).
            Box(Modifier.fillMaxSize().padding(start = LocalNavigationRailContentInset.current)) {
                FloatingBottomControls(
                    showMiniPlayer = showMiniPlayer,
                    showBottomBar = showBottomBar && !showNavigationRail,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                    coverRotationEnabled = miniPlayerCoverRotation,
                    currentPosition = currentPosition,
                    duration = duration,
                    lyricText = miniPlayerLyricText,
                    lyricTranslation = miniPlayerLyricSecondaryText,
                    lyricProgress = miniPlayerLyricProgress,
                    lyricPositionMs = currentPosition,
                    lyricTiming = miniPlayerLyricTiming,
                    miniPlayerRightButton = miniPlayerRightButton,
                    miniPlayerSwipeToOpenPlayer = miniPlayerSwipeToOpenPlayer,
                    tabs = tabs,
                    currentTabRoute = currentTabRoute,
                    currentRoute = currentRoute,
                    liveTabRoute = liveDockTabRoute,
                    bottomDockMode = bottomDockMode,
                    searchReturnRoute = if (searchStacked && searchPreviousRoute == MAIN_PAGES_ROUTE) {
                        mainPageState.selectedRoute
                    } else mainPageState.searchReturnRoute,
                    searchReturnsBack = searchStacked && searchPreviousRoute != null && searchPreviousRoute != MAIN_PAGES_ROUTE,
                    canCompact = canCompactBottomDock,
                    backdrop = if (hasSharedBackground) contentWithBackgroundBackdrop else miuixBackdrop,
                    bottomBarStyle = effectiveBottomBarStyle,
                    glassEffect = renderedBottomBarGlassEffect,
                    bottomBarCornerRadiusDp = bottomBarCornerRadius,
                    liquidGlassConfig = BottomBarLiquidGlassConfig(
                        blurRadiusDp = bottomBarLiquidBlurRadius.toFloat(),
                        refractionHeightDp = bottomBarLiquidRefractionHeight.toFloat(),
                        refractionAmountDp = bottomBarLiquidRefractionAmount.toFloat(),
                        chromaticAberration = bottomBarLiquidChromaticAberration / 100f,
                    ),
                    stabilizeOverWallpaper = false,
                    mainViewModel = mainViewModel,
                    playerViewModel = playerViewModel,
                    onNavigate = { route ->
                        bottomDockMode = BottomDockMode.Expanded
                        if (!currentRoute.matchesRoute(route)) {
                            navController.navigateBottomDockRoute(route, currentRoute)
                        }
                    },
                    onNavigateSearch = {
                        bottomDockMode = BottomDockMode.Expanded
                        val route = homeSearchRoute
                        if (!currentRoute.matchesRoute(route)) {
                            navController.navigateBottomDockRoute(route, currentRoute)
                        }
                    },
                    onNavigatePlayer = {
                        playerDismissProgress = 0f
                        playerOverlayOpenToken++
                        showPlayerOverlay = true
                    },
                    onNavigatePlaybackSource = {
                        scope.launch { openPlaybackSource() }
                    },
                    onExpand = {
                        bottomDockMode = BottomDockMode.Expanded
                    },
                    onExitSearch = {
                        if (!MainPageNavigation.exitSearch(navController) && !navController.popBackStack()) {
                            navController.navigateBottomDockRoute(Screen.Home.route, currentRoute)
                        }
                    },
                    mergeSearch = bottomDockMergeSearch,
                    modifier = (if (effectiveBottomBarStyle == BottomBarStyle.Normal) {
                        Modifier
                            .fillMaxWidth()
                            .align(androidx.compose.ui.Alignment.BottomCenter)
                    } else {
                        Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                    }).onSizeChanged { size ->
                        bottomDockHeightPx = size.height
                        val measuringExpandedDock = bottomDockMode == BottomDockMode.Expanded ||
                            effectiveBottomBarStyle == BottomBarStyle.Normal ||
                            !canCompactBottomDock
                        if (showMiniPlayer && !inSearchDock && measuringExpandedDock) {
                            expandedBottomDockHeightPx = maxOf(expandedBottomDockHeightPx, size.height)
                        }
                    }.graphicsLayer {
                        val openProgress = playerMorph.progress
                        translationY = 0f
                        alpha = (1f - openProgress * 2.2f).coerceIn(0f, 1f)
                    }
                )
            }
            }
            if (showNavigationRail) {
                MainNavigationRail(
                    state = railState,
                    backdrop = if (hasSharedBackground) contentWithBackgroundBackdrop else miuixBackdrop,
                    tabs = tabs,
                    currentTabRoute = currentTabRoute,
                    currentRoute = currentRoute,
                    searching = currentRoute.isSearchRoute() || onConfiguredSearchRoute,
                    mergeSearch = bottomDockMergeSearch,
                    onNavigate = { route ->
                        bottomDockMode = BottomDockMode.Expanded
                        if (!currentRoute.matchesRoute(route)) {
                            navController.navigateBottomDockRoute(route, currentRoute)
                        }
                    },
                    onNavigateSearch = {
                        val route = homeSearchRoute
                        if (!currentRoute.matchesRoute(route)) {
                            navController.navigateBottomDockRoute(route, currentRoute)
                        }
                    }
                )
            }
            // Glass dropdowns registered by pages render here — same window as the recorded
            // layer, outside it, above the rail — so the panel can sample the backdrop.
            dropdownPopupHost.specs.values.forEach { spec ->
                if (spec.entries != null && spec.anchor != null && spec.anchorContent != null) {
                    GlassIconDropdownMenu(
                        show = spec.show,
                        onDismissRequest = spec.onDismissRequest,
                        anchor = spec.anchor,
                        anchorContent = spec.anchorContent,
                        entries = spec.entries,
                        backdrop = LocalOverlayBackdrop.current,
                        sizing = GlassPopupSizing(maxHeight = spec.maxHeight),
                        modifier = spec.modifier,
                        collapseOnSelection = spec.collapseOnSelection,
                    )
                } else if (spec.content != null) {
                    GlassDropdownPopup(
                        show = spec.show,
                        onDismissRequest = spec.onDismissRequest,
                        anchorBounds = spec.anchorBounds,
                        backdrop = LocalOverlayBackdrop.current,
                        sizing = GlassPopupSizing(maxHeight = spec.maxHeight),
                        modifier = spec.modifier,
                        anchor = spec.anchor,
                        content = spec.content,
                    )
                }
            }
            }
            if (playerResident) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { playerMorph.origin = it.positionInRoot() }
                        .graphicsLayer {
                            translationY = if (playerMorph.progress <= 0f) size.height else 0f
                        }
                        .playerMorphSurface(playerMorph, effectiveBottomBarStyle != BottomBarStyle.Normal,
                            // A direct lyric entry must not replay the resident cover layer over
                            // the lyric page. Read the request before asynchronous flow collection.
                            replayArtwork = { !playerViewModel.showLyrics.value })
                ) {
                    CompositionLocalProvider(
                        LocalPlayerMorphSurface provides true,
                        LocalSettingsCardFrosting provides null,
                        LocalSharedAppBackgroundVisible provides false
                    ) {
                        PlayerScreen(
                            mainViewModel = mainViewModel,
                            playerViewModel = playerViewModel,
                            playerVisible = showPlayerOverlay || openingPlayer,
                            restorePlayerOnBack = restorePlayerOnBack,
                            onBack = {
                                playerViewModel.setShowLyrics(false)
                                // The dismiss host already collapsed the surface. Don't run a second
                                // overlay close animation or the mini-player waits twice as long (#469).
                                snapPlayerOverlay = playerDismissProgress > 0.85f
                                showPlayerOverlay = false
                            },
                            onNavigateToAlbum = { albumId ->
                                returnToPlayerRoute = currentRouteIdentity
                                returnToPlayerEntryId = navBackStackEntry?.id
                                navController.navigate(Screen.AlbumDetail.createRoute(albumId))
                            },
                            onNavigateToArtist = { artistName ->
                                returnToPlayerRoute = currentRouteIdentity
                                returnToPlayerEntryId = navBackStackEntry?.id
                                navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                            },
                            onNavigateToMetadataCategory = { type, name ->
                                returnToPlayerRoute = currentRouteIdentity
                                returnToPlayerEntryId = navBackStackEntry?.id
                                navController.navigate(Screen.MetadataCategoryDetail.createRoute(type, name))
                            },
                            onNavigateToEqualizer = {
                                returnToPlayerRoute = currentRouteIdentity
                                returnToPlayerEntryId = navBackStackEntry?.id
                                navController.navigate(Screen.Equalizer.createRoute())
                            },
                            onDismissProgressChange = { progress ->
                                playerDismissProgress = progress
                            },
                            openToken = playerOverlayOpenToken
                        )
                    }
                }
            }

            AllFilesAccessPromptDialog(
                show = showAllFilesAccessPrompt,
                onDismiss = {
                    showAllFilesAccessPrompt = false
                    scope.launch { settingsManager.setAllFilesAccessPromptHandled(true) }
                },
                onConfirm = {
                    showAllFilesAccessPrompt = false
                    scope.launch { settingsManager.setAllFilesAccessPromptHandled(true) }
                    runCatching {
                        allFilesAccessLauncher.launch(AllFilesAccess.settingsIntent(context))
                    }
                }
            )

            LocalPlaylistScanPromptDialog(
                show = showLocalPlaylistScanPrompt,
                onDismiss = {
                    showLocalPlaylistScanPrompt = false
                    scope.launch {
                        settingsManager.setLocalPlaylistScanPromptHandled(true)
                        settingsManager.setAutoScanLocalPlaylists(false)
                    }
                },
                onScan = {
                    showLocalPlaylistScanPrompt = false
                    scope.launch {
                        settingsManager.setLocalPlaylistScanPromptHandled(true)
                        settingsManager.setAutoScanLocalPlaylists(true)
                    }
                    mainViewModel.scanLocalPlaylistFiles { result ->
                        result
                            .onSuccess { importResult ->
                                val message = if (importResult.importedPlaylists == 0) {
                                    context.getString(R.string.local_playlist_scan_none)
                                } else {
                                    context.getString(
                                        R.string.playlist_import_result,
                                        context.getString(
                                            R.string.playlist_import_playlist_prefix,
                                            importResult.importedPlaylists
                                        ),
                                        importResult.importedCount,
                                        importResult.matchedCount,
                                        if (importResult.missingCount > 0) {
                                            context.getString(R.string.playlist_import_missing_paths, importResult.missingCount)
                                        } else {
                                            ""
                                        },
                                        if (importResult.duplicateCount > 0) {
                                            context.getString(R.string.playlist_import_duplicates, importResult.duplicateCount)
                                        } else {
                                            ""
                                        }
                                    )
                                }
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                            .onFailure {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.playlist_import_failed, it.message.orEmpty()),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                    }
                }
            )

            val appUpgradeNotice = pendingAppUpgradeNotice
            AppUpgradeNoticeDialog(
                show = appUpgradeNotice != null && libraryCacheLoaded,
                previousVersionName = appUpgradeNotice?.previousVersionName,
                onClearData = {
                    com.ella.music.data.AppUpgradeNotice.acknowledge(context)
                    if (!openAppDetailsSettings(context)) {
                        navController.navigate(Screen.SettingsMaintenance.route)
                    }
                },
                onLater = { com.ella.music.data.AppUpgradeNotice.acknowledge(context) }
            )

            val cloudCandidate = pendingWebDavRestore
            WebDavCloudRestorePromptDialog(
                show = cloudCandidate != null,
                restoring = webDavRestoreBusy,
                onDismiss = {
                    cloudCandidate ?: return@WebDavCloudRestorePromptDialog
                    scope.launch { WebDavCloudRestoreCoordinator.dismiss(context, cloudCandidate) }
                },
                onRestore = {
                    cloudCandidate ?: return@WebDavCloudRestorePromptDialog
                    val availableTypes = cloudCandidate.root.availableBackupTypes(
                        cloudCandidate.root.hasPortableBackupAssets()
                    )
                    val configuredTypes = webDavRestoreDefaults.toWebDavRestoreTypes().intersect(availableTypes)
                    val selectedTypes = configuredTypes.ifEmpty {
                        availableTypes.ifEmpty { BackupType.entries.toSet() }
                    }
                    webDavRestoreBusy = true
                    scope.launch {
                        runCatching {
                            WebDavCloudRestoreCoordinator.restore(context, cloudCandidate, selectedTypes)
                        }.onSuccess {
                            mainViewModel.scanMusic()
                            Toast.makeText(context, R.string.settings_backup_restore_success, Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, R.string.settings_backup_restore_failed, Toast.LENGTH_LONG).show()
                        }
                        webDavRestoreBusy = false
                    }
                }
            )
            ShuffleAllShortcutConfirmationDialog(
                show = pendingShuffleAllConfirmation,
                onDismiss = { pendingShuffleAllConfirmation = false },
                onConfirm = {
                    pendingShuffleAllConfirmation = false
                    scope.launch {
                        val songs = mainViewModel.songs.first { it.isNotEmpty() }
                        playerViewModel.setShuffledPlaylist(songs, 0)
                        runCatching {
                            navController.navigate(Screen.Player.route) {
                                launchSingleTop = true
                            }
                        }
                    }
                }
            )
            }
        }
    }
}

private fun Bundle?.navArgument(name: String): Any? {
    val arguments = this ?: return null
    if (!arguments.containsKey(name)) return null
    return when (name) {
        "albumId" -> arguments.getLong(name)
        else -> arguments.getString(name)
    }
}

private fun playbackSourceRoute(key: String?): String? {
    val source = key?.takeIf { it.isNotBlank() } ?: return null
    return when {
        source == com.ella.music.data.CategoryResumeKeys.DASHBOARD -> Screen.Home.route
        source == com.ella.music.data.CategoryResumeKeys.HOME -> Screen.Library.route
        source.startsWith("album:") -> source.substringAfter("album:").toLongOrNull()
            ?.let(Screen.AlbumDetail::createRoute)
        source.startsWith("playlist:") -> Screen.PlaylistDetail.createRoute(source.substringAfter("playlist:"))
        source.startsWith("folderPlaylist:") ->
            Screen.FolderPlaylistDetail.createRoute(source.substringAfter("folderPlaylist:"))
        source == com.ella.music.data.CategoryResumeKeys.FOLDER_HIERARCHY -> Screen.Folder.createRoute()
        source.startsWith("folder:") -> Screen.FolderDetail.createRoute(source.substringAfter("folder:"))
        source.startsWith("artist:") -> Screen.ArtistDetail.createRoute(source.substringAfter("artist:"))
        source.startsWith("category:") -> source.split(':', limit = 3).takeIf { it.size == 3 }
            ?.let { parts -> Screen.MetadataCategoryDetail.createRoute(parts[1], parts[2]) }
        source.startsWith("analysis:") -> source.split(':', limit = 3).takeIf { it.size == 3 }
            ?.let { parts -> Screen.LibraryAnalysis.createBucketRoute(parts[1] == "quality", parts[2]) }
        else -> null
    }
}

private data class EllaInitialUiSettings(
    val miniPlayerLyricSecondary: Int,
    val miniPlayerCoverRotation: Boolean,
    val miniPlayerLyricsEnabled: Boolean,
    val miniPlayerRightButton: Int,
    val miniPlayerSwipeToOpenPlayer: Boolean,
    val bottomBarStyle: BottomBarStyle,
    val bottomBarGlassEffect: BottomBarGlassEffect,
    val bottomBarCornerRadius: Int,
    val bottomBarLiquidBlurRadius: Int,
    val bottomBarLiquidRefractionHeight: Int,
    val bottomBarLiquidRefractionAmount: Int,
    val bottomBarLiquidChromaticAberration: Int,
    val bottomDockItems: List<String>,
    val bottomDockStartupItem: String,
    val appWallpaperEnabled: Boolean,
    val appWallpaperUri: String,
    val appWallpaperOpacity: Int,
    val appWallpaperDim: Int,
    val appWallpaperContentOverlay: Int,
    val appNowPlayingFlowBackground: Boolean,
    val startupPosterEnabled: Boolean,
    val startupPosterUri: String,
    val startupPosterDurationMs: Int,
    val startupOpenPlayer: Boolean,
)
