@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.ella.music.ui.player

import android.app.Activity
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import com.ella.music.R
import com.ella.music.playerDismissBackEnabled
import com.ella.music.data.SettingsManager
import com.ella.music.data.normalizedAudioFormat
import com.ella.music.data.normalizedBitDepth
import com.ella.music.data.artistNamesForSong
import com.ella.music.data.splitArtistNames
import com.ella.music.data.tagIdentityKey
import com.ella.music.data.model.AudioInfo
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.ella.music.data.model.playlistIdentityKey
import com.ella.music.player.PlaybackAudioSession
import com.ella.music.ui.components.LyricVideoProgress
import com.ella.music.ui.components.LyricVideoShareProgressOverlay
import com.ella.music.ui.components.LyricVideoEffect
import com.ella.music.ui.components.LyricVideoEffectDialog
import com.ella.music.ui.components.LyricVideoCompletedSheet
import com.ella.music.ui.components.generateLyricVideo
import com.ella.music.ui.components.copySelectedLyricText
import com.ella.music.ui.components.LyricShareOptions
import com.ella.music.ui.components.saveLyricCardToPictures
import com.ella.music.ui.components.shareLyricCard
import com.ella.music.ui.components.toast
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import com.ella.music.ui.settings.rememberMusicVideoSyncPermissionLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun PlayerScreen(
    mainViewModel: MainViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    onNavigateToAlbum: (Long) -> Unit = {},
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToMetadataCategory: (String, String) -> Unit = { _, _ -> },
    onNavigateToEqualizer: () -> Unit = {},
    onDismissProgressChange: (Float) -> Unit = {},
    openToken: Int = 0,
    playerVisible: Boolean = true,
    restorePlayerOnBack: Boolean = false
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val uriHandler = LocalUriHandler.current
    val view = LocalView.current
    val isLargeScreenDevice = configuration.smallestScreenWidthDp >= 600
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val globalSystemBarsMode by settingsManager.systemBarsMode.collectAsState(
        initial = SettingsManager.SYSTEM_BARS_MODE_SHOW_BOTH
    )
    val systemBarsReserveSpace by settingsManager.systemBarsReserveSpace.collectAsState(
        initial = SettingsManager.DEFAULT_SYSTEM_BARS_RESERVE_SPACE
    )
    val playerSystemBarsMode by settingsManager.playerSystemBarsMode.collectAsState(
        initial = SettingsManager.DEFAULT_PLAYER_SYSTEM_BARS_MODE
    )
    val hideLandscapeSystemBars by settingsManager.playerLandscapeHideSystemBars.collectAsState(
        initial = false
    )
    val hideMusicVideoSystemBars by settingsManager.musicVideoImmersiveLyricsHideSystemBars.collectAsState(
        initial = SettingsManager.DEFAULT_MUSIC_VIDEO_IMMERSIVE_LYRICS_HIDE_SYSTEM_BARS
    )
    val playerSettings = rememberPlayerScreenSettings(settingsManager)
    val playerTapSeekEnabled = playerSettings.playerTapSeekEnabled
    val playerShowTotalDuration = playerSettings.playerShowTotalDuration
    val coverSwipeEnabled = playerSettings.coverSwipeEnabled
    val playerTitlePosition = playerSettings.playerTitlePosition
    val playerPageStyle = playerSettings.playerPageStyle
    val defaultAppleMusicShowLyrics = isLargeScreenDevice &&
        SettingsManager.normalizePlayerPageStyle(playerPageStyle) == SettingsManager.PLAYER_PAGE_STYLE_APPLE_MUSIC
    val playerLandscapeStyle = playerSettings.playerLandscapeStyle
    val selectedQueueIndex by playerViewModel.currentQueueIndex.collectAsState()
    val playerKeepScreenOn = playerSettings.playerKeepScreenOn
    val lyricSourceMode = playerSettings.lyricSourceMode
    val lyricFontState = rememberPlayerLyricFontState(context, settingsManager)
    // Collected here (resident) so on-demand lyric pages start from the stored values.
    val appleMusicLyricsViewPreferences = rememberAppleMusicLyricsViewPreferences(settingsManager)
    val lyricFontFamily = lyricFontState.originalFontFamily
    val lyricTranslationFontFamily = lyricFontState.translationFontFamily
    val effectiveLyricFontPath = lyricFontState.originalFontPath
    val lyricFontWeight = lyricFontState.fontWeight
    val lyricLayoutProfile = remember(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.smallestScreenWidthDp
    ) {
        resolvePlayerLyricLayoutProfile(
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp,
            smallestScreenWidthDp = configuration.smallestScreenWidthDp
        )
    }
    val lyricUltraWideScaleEnabled = remember(configuration.screenWidthDp, configuration.screenHeightDp) {
        isUltraWideLandscapePlayerLayout(
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp
        )
    }
    val lyricFontScaleRange = remember(lyricLayoutProfile, lyricUltraWideScaleEnabled) {
        lyricLayoutProfile.primaryScaleRangePercent(lyricUltraWideScaleEnabled)
    }
    val lyricSecondaryFontScaleRange = remember(lyricLayoutProfile, lyricUltraWideScaleEnabled) {
        lyricLayoutProfile.secondaryScaleRangePercent(lyricUltraWideScaleEnabled)
    }
    val lyricFontScale = lyricFontState.fontScale.coerceIn(
        lyricFontScaleRange.first / 100f,
        lyricFontScaleRange.last / 100f
    )
    val lyricSecondaryFontScale = lyricFontState.secondaryFontScale.coerceIn(
        lyricSecondaryFontScaleRange.first / 100f,
        lyricSecondaryFontScaleRange.last / 100f
    )
    val lyricPrimaryTextSizeSp = lyricFontState.primaryTextSizeSp(lyricLayoutProfile)
    val lyricSecondaryTextSizeSp = lyricFontState.secondaryTextSizeSp(lyricLayoutProfile)
    val lyricShareTypeface = lyricFontState.shareTypeface
    val currentSong by playerViewModel.currentSong.collectAsState()
    val currentSongKey = remember(currentSong) { currentSong?.playlistIdentityKey() }
    val isPlaying by playerViewModel.isPlaying.collectAsState()
    val playWhenReady by playerViewModel.playWhenReady.collectAsState()
    val currentPosition = rememberThrottledPlayerPosition(
        positionFlow = playerViewModel.currentPosition,
        isPlaying = isPlaying,
        anchorKey = currentSongKey,
        livePositionProvider = playerViewModel::lyricPositionMs
    )
    val duration by playerViewModel.duration.collectAsState()
    val shuffleEnabled by playerViewModel.shuffleEnabled.collectAsState()
    val repeatMode by playerViewModel.repeatMode.collectAsState()
    val playbackSpeed by playerViewModel.playbackSpeed.collectAsState()
    val playbackPitch by playerViewModel.playbackPitch.collectAsState()
    val audioSessionId by PlaybackAudioSession.audioSessionId.collectAsState()
    val audioVisualizerEnabled = playerSettings.audioVisualizerEnabled
    val audioVisualizerOpacity = playerSettings.audioVisualizerOpacity / 100f
    val dynamicCoverEnabled = playerSettings.dynamicCoverEnabled
    val musicVideoSyncEnabled = playerSettings.musicVideoSyncEnabled
    val dynamicCoverCustomFolders = playerSettings.dynamicCoverCustomFolders
    val musicVideoCustomFolders = playerSettings.musicVideoCustomFolders
    val immersiveAlbumCover = playerSettings.immersiveAlbumCover
    val coverContentColor = playerSettings.coverContentColor
    val playerBackgroundEnabled = playerSettings.playerBackgroundEnabled
    val playerBackgroundUri = playerSettings.playerBackgroundUri
    val playerBackgroundOpacity = playerSettings.playerBackgroundOpacity / 100f
    val playerBackgroundDim = playerSettings.playerBackgroundDim / 100f
    val beautifulLyricsBackground = playerSettings.beautifulLyricsBackground
    val playerDynamicFlowEnabled = playerSettings.playerDynamicFlowEnabled
    val hiResLogoEnabled = playerSettings.hiResLogoEnabled
    val hiResLogoUri = playerSettings.hiResLogoUri
    val lyricShareCustomInfo = playerSettings.lyricShareCustomInfo
    val lyricShareExportFolderUri by settingsManager.lyricShareExportFolderUri.collectAsState(initial = "")
    val lyricShareLongPressEnabled by settingsManager.lyricShareLongPressEnabled.collectAsState(initial = true)
    val metadataEditorId = playerSettings.metadataEditorId
    val lyricTimingEditorId = playerSettings.lyricTimingEditorId
    val sleepTimerCustomMinutes = playerSettings.sleepTimerCustomMinutes
    val sleepTimerStopAfterCurrent = playerSettings.sleepTimerStopAfterCurrent
    val playlists by mainViewModel.playlists.collectAsState()
    val librarySongs by mainViewModel.songs.collectAsState()
    val artistCoverFolderUri by settingsManager.artistCoverFolderUri.collectAsState(initial = "")
    val playlist by playerViewModel.playlist.collectAsState()
    val lyrics by playerViewModel.lyrics.collectAsState()
    val lyricsLoading by playerViewModel.lyricsLoading.collectAsState()
    val lyricFormatAvailability by playerViewModel.lyricFormatAvailability.collectAsState()
    val preferTtmlLyrics by playerViewModel.preferTtmlLyrics.collectAsState()
    val currentLyricOffsetMs by playerViewModel.currentLyricOffsetMs.collectAsState()
    val currentLyricIndex by playerViewModel.currentLyricIndex.collectAsState()
    val showLyrics by playerViewModel.showLyrics.collectAsState()
    val showLyricTranslation by playerViewModel.showLyricTranslation.collectAsState()
    val showLyricPronunciation by playerViewModel.showLyricPronunciation.collectAsState()
    val showLyricRuby by playerViewModel.showLyricRuby.collectAsState()
    val songHasLyricRuby by playerViewModel.songHasLyricRuby.collectAsState()
    val lyricPageKeepScreenOn = playerSettings.lyricPageKeepScreenOn
    val appleMusicLyricsWordLift = playerSettings.appleMusicLyricsWordLift
    val lyricPerspectiveEffect = playerSettings.lyricPerspectiveEffect
    val lyricPerspectiveYAngle = playerSettings.lyricPerspectiveYAngle
    val playerLyricTextAlign = playerSettings.playerLyricTextAlign
    val favoriteSongKeys by playerViewModel.favoriteSongKeys.collectAsState()
    val ratingRevision by mainViewModel.ratingRevision.collectAsState()
    val sleepTimerEndRealtimeMs by playerViewModel.sleepTimerEndRealtimeMs.collectAsState()
    val stopAfterCurrentEnabled by playerViewModel.stopAfterCurrentEnabled.collectAsState()
    val currentLyricLine = lyrics.getOrNull(currentLyricIndex)
    val miniLyricLine = currentLyricLine
        ?.takeIf { it.hasMiniLyric() }
        ?: lyrics.firstOrNull { it.hasMiniLyric() }
    val uiState = rememberPlayerScreenUiState()
    val musicVideoPermissionLauncher = rememberMusicVideoSyncPermissionLauncher(settingsManager)
    val landscapeState = rememberPlayerLandscapeUiState()
    var landscapeOverlayFromNaturalLandscape by remember { mutableStateOf(false) }
    val musicVideoLandscapePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            uiState.musicVideoVisible = true
            uiState.musicVideoOwnerKey = currentSong?.dynamicCoverResolutionKey()
            landscapeState.expanded = true
        }
    }
    val song = currentSong
    val musicVideoSongKey = song?.dynamicCoverResolutionKey().orEmpty()
    val musicVideoVisibleForCurrentSong = song != null &&
        uiState.musicVideoVisible &&
        uiState.musicVideoOwnerKey == musicVideoSongKey
    var playerViewport by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val isLandscape = playerViewport.width > playerViewport.height ||
        configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val isMusicVideoLandscape = (landscapeState.expanded && musicVideoVisibleForCurrentSong) ||
        (isLandscape && playerLandscapeStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO && musicVideoVisibleForCurrentSong)
    val effectivePlayerSystemBarsMode = when {
        isMusicVideoLandscape && hideMusicVideoSystemBars -> SettingsManager.SYSTEM_BARS_MODE_HIDE_BOTH
        (isLandscape || landscapeState.expanded) && hideLandscapeSystemBars -> SettingsManager.SYSTEM_BARS_MODE_HIDE_BOTH
        else -> SettingsManager.playerSystemBarsEffectiveMode(
            playerMode = playerSystemBarsMode,
            globalMode = globalSystemBarsMode
        )
    }
    // The cover/background must remain full-window. When the user asks to keep a hidden bar's
    // area unused, apply the stable (ignoring-visibility) insets to the foreground pager only;
    // padding the whole PlayerScreen is what produced the dark bands around the cover.
    val playerForegroundSystemBarsModifier = Modifier
        .then(
            if (systemBarsReserveSpace && effectivePlayerSystemBarsMode in setOf(
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_STATUS,
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_BOTH
                )
            ) {
                Modifier.windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            } else {
                Modifier
            }
        )
        .then(
            if (systemBarsReserveSpace && effectivePlayerSystemBarsMode in setOf(
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_NAVIGATION,
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_BOTH
                )
            ) {
                Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            } else {
                Modifier
            }
        )
    // HyperOS hides the icons/gesture handle while keeping the system-bar insets visible.  In
    // that mode `windowInsetsPadding(WindowInsets.statusBars)` in the individual player pages
    // would still reserve a black/white strip even when the user explicitly chose to use the
    // hidden pixels. Consume those insets at the player root so every page (including the
    // landscape host) can paint its background all the way to the window edge.
    val playerHiddenSystemBarsConsumptionModifier = Modifier
        .then(
            if (!systemBarsReserveSpace && effectivePlayerSystemBarsMode in setOf(
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_STATUS,
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_BOTH
                )
            ) {
                Modifier
                    .consumeWindowInsets(WindowInsets.statusBars)
                    .consumeWindowInsets(WindowInsets.statusBarsIgnoringVisibility)
            } else {
                Modifier
            }
        )
        .then(
            if (!systemBarsReserveSpace && effectivePlayerSystemBarsMode in setOf(
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_NAVIGATION,
                    SettingsManager.SYSTEM_BARS_MODE_HIDE_BOTH
                )
            ) {
                Modifier
                    .consumeWindowInsets(WindowInsets.navigationBars)
                    .consumeWindowInsets(WindowInsets.navigationBarsIgnoringVisibility)
            } else {
                Modifier
            }
        )
    LaunchedEffect(openToken, playerVisible, isLandscape, playerLandscapeStyle) {
        if (!playerVisible) {
            landscapeState.expanded = false
            landscapeOverlayFromNaturalLandscape = false
        } else if (isLandscape && !landscapeState.expanded) {
            // A permanently-landscape device (for example an in-car display) never performs the
            // portrait-to-landscape rotation that used to open this host. Apply the user's chosen
            // landscape presentation as soon as the player page itself opens instead.
            landscapeOverlayFromNaturalLandscape = true
            landscapeState.expanded =
                playerLandscapeStyle != SettingsManager.PLAYER_LANDSCAPE_STYLE_WIDE
        } else if (!isLandscape && landscapeOverlayFromNaturalLandscape) {
            landscapeState.expanded = false
            landscapeOverlayFromNaturalLandscape = false
        }
    }
    val visualizerPermissionState = rememberPlayerVisualizerPermissionState(
        context = context,
        scope = scope,
        settingsManager = settingsManager,
        audioVisualizerEnabled = audioVisualizerEnabled,
        isPlaying = isPlaying
    )
    val effectiveAudioVisualizerEnabled = visualizerPermissionState.effectiveEnabled
    val setAudioVisualizerEnabled = visualizerPermissionState.setEnabled
    // Shared by the bottom visualizer and the cover artwork slots of the RawS cover-overlay style.
    val coverVisualizerHost = remember { PlayerCoverVisualizerHost() }
    val deletePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            uiState.pendingWriteRetry?.let { retry ->
                scope.launch { retry() }
            }
            uiState.pendingWriteRetry = null
        } else {
            uiState.pendingWriteRetry = null
        }
    }
    val lyricHdrWindowEnabled by remember(context) {
        SettingsManager.getInstance(context).lyricHdrHighlightEnabled
    }.collectAsState(initial = false)
    val lyricHdrBrightness by remember(context) {
        SettingsManager.getInstance(context).lyricHdrBrightness
    }.collectAsState(initial = SettingsManager.DEFAULT_LYRIC_HDR_BRIGHTNESS)
    LaunchedEffect(lyricHdrBrightness) { LyricHdrWindow.userRatio.floatValue = lyricHdrBrightness / 10f }
    androidx.compose.runtime.DisposableEffect(context, playerVisible, lyricHdrWindowEnabled, lyricHdrBrightness) {
        val activity = context.findActivityForHdr()
        if (activity != null) {
            if (playerVisible && lyricHdrWindowEnabled) LyricHdrWindow.apply(activity, true, lyricHdrBrightness / 10f)
            else LyricHdrWindow.release(activity)
        }
        onDispose { if (activity != null) LyricHdrWindow.release(activity) }
    }
    if (playerVisible) {
        PlayerSystemBarsEffect(
            context = context,
            view = view,
            trigger = landscapeState.expanded to isMusicVideoLandscape,
            landscape = isLandscape || landscapeState.expanded,
            isMusicVideoLandscape = isMusicVideoLandscape
        )
        PlayerSurfaceKeepScreenOnEffect(
            view = view,
            // Player always-on is a page-level choice, not a large-screen-only feature. The
            // same Activity hosts portrait and landscape player layouts, so this also covers
            // the landscape player while it is visible.
            keepScreenOn = (showLyrics && lyricPageKeepScreenOn) || playerKeepScreenOn
        )
    }

    val isCurrentSongFavorite = song?.playlistIdentityKey()?.let { it in favoriteSongKeys } == true
    fun requestDeleteSong(targetSong: Song) {
        uiState.deleteConfirmSong = targetSong
    }
    val playerBackgroundTheme by settingsManager.playerBackgroundTheme
        .collectAsState(initial = SettingsManager.PLAYER_BG_THEME_DARK)
    val playerLight = when (playerBackgroundTheme) {
        SettingsManager.PLAYER_BG_THEME_LIGHT -> true
        SettingsManager.PLAYER_BG_THEME_DARK -> false
        else -> MiuixTheme.colorScheme.background.luminance() >= 0.5f
    }
    val songPresentation = rememberPlayerSongPresentationState(
        context = context,
        song = song,
        playerViewModel = playerViewModel,
        playerLight = playerLight
    )
    val embeddedCover = songPresentation.embeddedCover
    val paletteBitmap = songPresentation.paletteBitmap
    val palette = if (coverContentColor && !(landscapeState.expanded && musicVideoVisibleForCurrentSong)) {
        songPresentation.palette.withCoverContentColor()
    } else {
        songPresentation.palette
    }
    val lyricPalette = if (coverContentColor && !(landscapeState.expanded && musicVideoVisibleForCurrentSong)) {
        songPresentation.lyricPalette.withCoverContentColor()
    } else {
        songPresentation.lyricPalette
    }
    val audioInfo = songPresentation.audioInfo
    val tagInfo = songPresentation.tagInfo
    val songAnnotation = songPresentation.annotation
    val displayAnnotation = if (playerSettings.showSongAnnotation) songAnnotation else ""
    val neteaseInfo = songPresentation.neteaseInfo
    val lyricVideoShareEnabled = remember(song?.path, song?.mimeType, audioInfo?.format, audioInfo?.sampleRate, audioInfo?.bitDepth) {
        !isLyricVideoShareUnsupported(song, audioInfo)
    }
    var lyricShareRequest by remember { mutableStateOf<LyricShareRequest?>(null) }
    fun openLyricSharePicker(line: LyricLine) {
        lyricShareRequest = LyricShareRequest(
            song = song,
            lyrics = lyrics.toList(),
            initialLine = line,
            cover = embeddedCover ?: paletteBitmap,
            backgroundColors = listOf(palette.top, palette.middle, palette.bottom),
            contentColor = palette.onBackground,
            annotation = songAnnotation,
            customInfo = lyricShareCustomInfo,
            exportFolderUri = lyricShareExportFolderUri,
            shareTypeface = lyricShareTypeface
        )
    }
    fun shareSelectedLyrics(lines: List<LyricLine>, options: LyricShareOptions) {
        val request = lyricShareRequest ?: return
        shareLyricCard(
            context = context,
            song = request.song,
            lines = lines,
            cover = request.cover,
            backgroundColors = request.backgroundColors.map { it.toArgb() },
            annotation = request.annotation,
            customInfo = request.customInfo,
            shareTypeface = request.shareTypeface,
            includeOriginal = options.includeOriginal,
            includeTranslation = options.includeTranslation,
            includePronunciation = options.includePronunciation,
            appendEllipsis = options.appendEllipsis,
            style = options.style
        )
        lyricShareRequest = null
    }
    fun copySelectedLyrics(lines: List<LyricLine>, options: LyricShareOptions) {
        val text = copySelectedLyricText(lines, options)
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.lyric_share_copy), text))
        context.toast(R.string.lyric_share_copied)
    }
    fun saveSelectedLyrics(lines: List<LyricLine>, options: LyricShareOptions) {
        val request = lyricShareRequest ?: return
        if (saveLyricCardToPictures(
                context = context,
                song = request.song,
                lines = lines,
                cover = request.cover,
                backgroundColors = request.backgroundColors.map { it.toArgb() },
                annotation = request.annotation,
                customInfo = request.customInfo,
                exportFolderUri = request.exportFolderUri,
                shareTypeface = request.shareTypeface,
                options = options
            )
        ) {
            context.toast(R.string.lyric_share_saved)
        }
    }
    var videoShareProgress by remember { mutableStateOf<LyricVideoProgress?>(null) }
    var videoShareGenerating by remember { mutableStateOf(false) }
    var videoShareJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showLyricVideoEffectDialog by remember { mutableStateOf(false) }
    var selectedLyricVideoEffect by remember { mutableStateOf(LyricVideoEffect.Particle) }
    var pendingVideoLines by remember { mutableStateOf<List<LyricLine>?>(null) }
    var pendingVideoOptions by remember { mutableStateOf<LyricShareOptions?>(null) }
    var pendingVideoRequest by remember { mutableStateOf<LyricShareRequest?>(null) }
    var completedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var completedVideoSong by remember { mutableStateOf<Song?>(null) }
    var completedVideoExportFolderUri by remember { mutableStateOf("") }

    fun startGeneratingLyricVideo(effect: LyricVideoEffect) {
        val request = pendingVideoRequest ?: return
        val lines = pendingVideoLines ?: return
        val options = pendingVideoOptions ?: return
        videoShareGenerating = true
        videoShareProgress = LyricVideoProgress(0, 1)
        videoShareJob = scope.launch {
            val uri = generateLyricVideo(
                context = context,
                song = request.song,
                lines = lines,
                cover = request.cover,
                includeOriginal = options.includeOriginal,
                includeTranslation = options.includeTranslation,
                includePronunciation = options.includePronunciation,
                typeface = request.shareTypeface,
                effect = effect,
                onProgress = { progress -> videoShareProgress = progress }
            )
            videoShareGenerating = false
            videoShareProgress = null
            videoShareJob = null
            if (uri != null) {
                withContext(Dispatchers.Main) {
                    completedVideoUri = uri
                    completedVideoSong = request.song
                    completedVideoExportFolderUri = request.exportFolderUri
                }
            } else {
                withContext(Dispatchers.Main) {
                    context.toast(R.string.lyric_video_share_failed)
                }
            }
        }
    }

    fun shareSelectedLyricsVideo(lines: List<LyricLine>, options: LyricShareOptions) {
        val request = lyricShareRequest ?: return
        lyricShareRequest = null
        pendingVideoLines = lines
        pendingVideoOptions = options
        pendingVideoRequest = request
        showLyricVideoEffectDialog = true
    }

    fun navigateToArtistOrChoose(artistText: String) {
        val artists = if (song != null && artistText == song.artist) {
            artistNamesForSong(song)
        } else {
            splitArtistNames(artistText)
        }
            .distinctBy { it.tagIdentityKey() }
        when (artists.size) {
            0 -> context.toast(R.string.player_no_artist_jump)
            1 -> onNavigateToArtist(artists.first())
            else -> uiState.artistChoices = artists
        }
    }

    fun openNetease(url: String?) {
        if (url.isNullOrBlank()) {
            context.toast(R.string.player_no_netease_jump)
        } else {
            uriHandler.openUri(url)
        }
    }
    // Read the requested entry directly: a hidden resident player may still be on its cover
    // when a poster lyric tap sets showLyrics and opens the surface in the same frame.
    val entryShowLyrics = remember(openToken, immersiveAlbumCover) { playerViewModel.showLyrics.value }
    val entryPage = if (entryShowLyrics && !immersiveAlbumCover) PLAYER_PAGE_LYRICS else PLAYER_PAGE_COVER
    var entryAligned by remember(openToken, immersiveAlbumCover) { mutableStateOf(false) }
    val playerPagerState = rememberPagerState(
        initialPage = entryPage,
        pageCount = { PLAYER_PAGE_COUNT }
    )
    PlayerPagerEntryEffects(openToken, immersiveAlbumCover, playerPagerState, entryPage) {
        entryAligned = true
    }
    // Only clear remembered cover/MV positions when the track identity actually changes.
    // Remounting PlayerScreen (lyrics page / AM playlist leave→return) must NOT wipe
    // DynamicCoverPlaybackMemory, or the video restarts from 0.
    var previousDynamicCoverKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(song?.dynamicCoverResolutionKey()) {
        val key = song?.dynamicCoverResolutionKey()
        uiState.musicVideoVisible = false
        uiState.musicVideoOwnerKey = null
        val prev = previousDynamicCoverKey
        if (prev != null && prev != key) {
            DynamicCoverPlaybackMemory.clearAll()
        }
        previousDynamicCoverKey = key
    }
    PlayerPagerSyncEffects(
        immersiveAlbumCover = immersiveAlbumCover,
        showLyrics = showLyrics,
        pagerState = playerPagerState,
        onShowLyricsChange = playerViewModel::setShowLyrics,
        playerVisible = playerVisible && entryAligned
    )

    PlayerDismissMotionHost(
        openToken = openToken,
        onDismissProgressChange = onDismissProgressChange,
        // Always retain an in-app back handler while the player overlay is visible. Disabling
        // it made Android fall through to MainActivity's default back action and finish the app.
        backEnabled = playerDismissBackEnabled(playerVisible, restorePlayerOnBack),
        onDismiss = {
            playerViewModel.setShowLyrics(false)
            onBack()
        },
        overlayContent = {
            PlayerLyricShareHost(
                request = lyricShareRequest,
                onDismiss = { lyricShareRequest = null },
                onShare = ::shareSelectedLyrics,
                onCopy = ::copySelectedLyrics,
                onSaveImage = ::saveSelectedLyrics,
                onVideoShare = if (lyricVideoShareEnabled) ::shareSelectedLyricsVideo else null
            )
            LyricVideoShareProgressOverlay(
                visible = videoShareGenerating,
                progress = videoShareProgress,
                onCancel = {
                    videoShareJob?.cancel()
                    videoShareJob = null
                    videoShareGenerating = false
                    videoShareProgress = null
                }
            )
            LyricVideoEffectDialog(
                show = showLyricVideoEffectDialog,
                currentEffect = selectedLyricVideoEffect,
                onDismiss = {
                    showLyricVideoEffectDialog = false
                    pendingVideoLines = null
                    pendingVideoOptions = null
                    pendingVideoRequest = null
                },
                onSelectEffect = { effect ->
                    selectedLyricVideoEffect = effect
                    startGeneratingLyricVideo(effect)
                }
            )
            LyricVideoCompletedSheet(
                show = completedVideoUri != null,
                videoUri = completedVideoUri,
                song = completedVideoSong,
                destinationTreeUri = completedVideoExportFolderUri,
                onDismiss = { completedVideoUri = null }
            )
        }
    ) { dismissingPlayer ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { playerViewport = it }
                .then(playerHiddenSystemBarsConsumptionModifier)
        ) {
          CompositionLocalProvider(
              // With cover colouring off, palette is the neutral variant: dark content on a
              // light player background, white on a dark one (the pre-1.2.3 behaviour). A
              // hardcoded white fallback made light backgrounds unreadable.
              LocalPlayerContentColor provides palette.onBackground,
              LocalPlayerTimelinePlaying provides isPlaying,
              LocalPlayerSurfaceActive provides playerVisible,
              LocalPlayerCoverVisualizerHost provides coverVisualizerHost,
              LocalPlayerLyricPositionProvider provides remember(playerViewModel) { playerViewModel::lyricPositionMs },
              // #727: lyric-driven scrubs (the opening blank row) write their preview
              // fraction here so every seek bar inside the player shows it.
              LocalPlayerSeekPreviewOverride provides remember { mutableStateOf<Float?>(null) },
              LocalAppleMusicLyricsViewPreferences provides appleMusicLyricsViewPreferences
          ) {
            // Keep one background composed for both pages. Recreating Apple/Beautiful Lyrics
            // backgrounds while opening lyrics was the white flash seen on immersive players.
            SharedPlayerPageBackground(
                song = song,
                embeddedCover = embeddedCover,
                paletteBitmap = paletteBitmap,
                palette = palette,
                currentPositionMs = currentPosition,
                isPlaying = isPlaying,
                playerBackgroundEnabled = playerBackgroundEnabled,
                playerBackgroundUri = playerBackgroundUri,
                playerBackgroundOpacity = playerBackgroundOpacity,
                playerBackgroundDim = playerBackgroundDim,
                beautifulLyricsBackground = beautifulLyricsBackground,
                dynamicFlowEnabled = playerDynamicFlowEnabled,
                useBlurBackground = false,
                modifier = Modifier.fillMaxSize()
            )
            // The orientation effect opens natural landscape. A manual dismissal must be able
            // to dispose the host and release its orientation lock before rotation completes.
            val overlayExpanded = landscapeState.expanded
            val overlayStyle = if (landscapeState.expanded && musicVideoVisibleForCurrentSong) {
                SettingsManager.PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO
            } else playerLandscapeStyle
            // The occluded page cannot contribute a second artwork to the shared morph.
            CompositionLocalProvider(LocalPlayerMorphSurface provides playerMorphPageArtworkEnabled(
                LocalPlayerMorphSurface.current, overlayExpanded, overlayStyle)) {
            PlayerScreenPageHost(
                immersiveAlbumCover = immersiveAlbumCover,
                showLyrics = if (entryAligned) showLyrics else entryShowLyrics,
                pendingEntryPage = entryPage.takeUnless { entryAligned },
                pagerState = playerPagerState,
                userScrollEnabled = !dismissingPlayer &&
                    !(
                        (
                            playerPageStyle == SettingsManager.PLAYER_PAGE_STYLE_APPLE_MUSIC ||
                                playerPageStyle == SettingsManager.PLAYER_PAGE_STYLE_IMMERSIVE_LYRICS
                            ) &&
                            playerPagerState.currentPage == PLAYER_PAGE_COVER
                        ),
                onShowImmersiveLyrics = { playerViewModel.setShowLyrics(true) },
                onDismissImmersiveLyrics = {
                    playerViewModel.setShowLyrics(false)
                    if (entryShowLyrics) onBack()
                },
                onShowPagedLyrics = {
                    scope.launch { playerPagerState.animateScrollToPage(PLAYER_PAGE_LYRICS) }
                },
                onDismissPagedLyrics = {
                    scope.launch { playerPagerState.animateScrollToPage(PLAYER_PAGE_COVER) }
                },
                coverPage = { onShowLyrics, pageModifier ->
                    val videoPlaybackActive = if (immersiveAlbumCover) {
                        !showLyrics
                    } else {
                        playerPagerState.currentPage == PLAYER_PAGE_COVER
                    }
                    CoverPageContent(
                        context = context,
                        mainViewModel = mainViewModel,
                        playerViewModel = playerViewModel,
                        settingsManager = settingsManager,
                        scope = scope,
                        song = song,
                        embeddedCover = embeddedCover,
                        paletteBitmap = paletteBitmap,
                        songAnnotation = displayAnnotation,
                        dynamicCoverFailedPath = uiState.dynamicCoverFailedPath,
                        dynamicCoverEnabled = dynamicCoverEnabled,
                        dynamicCoverCustomFolders = dynamicCoverCustomFolders,
                        musicVideoCustomFolders = musicVideoCustomFolders,
                        musicVideoSyncEnabled = musicVideoSyncEnabled,
                        // The landscape host owns its MV decoder while expanded. Keeping the
                        // portrait surface composed underneath created a second video pipeline.
                        musicVideoVisible = musicVideoVisibleForCurrentSong && !landscapeState.expanded,
                        videoPlaybackActive = videoPlaybackActive,
                        onMusicVideoVisibleChange = { visible ->
                            if (!musicVideoSyncEnabled) {
                                uiState.musicVideoVisible = false
                                uiState.musicVideoOwnerKey = null
                            } else if (visible && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                                musicVideoPermissionLauncher.launch(Manifest.permission.READ_MEDIA_VIDEO)
                            } else {
                                uiState.musicVideoVisible = visible
                                uiState.musicVideoOwnerKey = if (visible) musicVideoSongKey else null
                            }
                        },
                        onOpenMusicVideoLandscape = {
                            if (musicVideoSyncEnabled) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    musicVideoLandscapePermissionLauncher.launch(Manifest.permission.READ_MEDIA_VIDEO)
                                } else {
                                    uiState.musicVideoVisible = true
                                    uiState.musicVideoOwnerKey = musicVideoSongKey
                                    landscapeState.expanded = true
                                }
                            }
                        },
                        immersiveAlbumCover = immersiveAlbumCover,
                        coverContentColor = coverContentColor,
                        playerBackgroundEnabled = playerBackgroundEnabled,
                        playerBackgroundUri = playerBackgroundUri,
                        playerBackgroundOpacity = playerBackgroundOpacity,
                        playerBackgroundDim = playerBackgroundDim,
                        beautifulLyricsBackground = beautifulLyricsBackground,
                        playerDynamicFlowEnabled = playerDynamicFlowEnabled,
                        hiResLogoEnabled = hiResLogoEnabled,
                        hiResLogoUri = hiResLogoUri,
                        isPlaying = isPlaying,
                        currentPosition = currentPosition,
                        duration = duration,
                        shuffleEnabled = shuffleEnabled,
                        repeatMode = repeatMode,
                        audioInfo = audioInfo,
                        palette = palette,
                        lyricPalette = palette,
                        lyrics = lyrics,
                        lyricsLoading = lyricsLoading,
                        currentLyricIndex = currentLyricIndex,
                        miniLyricLine = miniLyricLine,
                        showLyricTranslation = showLyricTranslation,
                        showLyricPronunciation = showLyricPronunciation,
                        showLyricRuby = showLyricRuby,
                        songHasLyricRuby = songHasLyricRuby,
                        lyricPageKeepScreenOn = lyricPageKeepScreenOn,
                        appleMusicLyricsWordLift = appleMusicLyricsWordLift,
                        lyricFormatAvailability = lyricFormatAvailability,
                        preferTtmlLyrics = preferTtmlLyrics,
                        lyricSourceMode = lyricSourceMode,
                        lyricLayoutProfile = lyricLayoutProfile,
                        lyricFontFamily = lyricFontFamily,
                        lyricTranslationFontFamily = lyricTranslationFontFamily,
                        effectiveLyricFontPath = effectiveLyricFontPath,
                        lyricFontWeight = lyricFontWeight,
                        lyricFontScale = lyricFontScale,
                        lyricSecondaryFontScale = lyricSecondaryFontScale,
                        lyricPrimaryTextSizeSp = lyricPrimaryTextSizeSp,
                        lyricSecondaryTextSizeSp = lyricSecondaryTextSizeSp,
                        lyricPerspectiveEffect = lyricPerspectiveEffect,
                        lyricPerspectiveYAngle = lyricPerspectiveYAngle,
                        lyricTextAlign = playerLyricTextAlign,
                        playerTapSeekEnabled = playerTapSeekEnabled,
                        playerShowTotalDuration = playerShowTotalDuration,
                        coverSwipeEnabled = coverSwipeEnabled,
                        playerTitlePosition = playerTitlePosition,
                        playerPageStyle = playerPageStyle,
                        defaultAppleMusicShowLyrics = defaultAppleMusicShowLyrics,
                        showPlayerKeepScreenOnAction = true,
                        playerKeepScreenOn = playerKeepScreenOn,
                        menuExpanded = uiState.menuExpanded,
                        onMenuExpandedChange = { uiState.menuExpanded = it },
                        queueExpanded = uiState.queueExpanded,
                        onQueueExpandedChange = { uiState.queueExpanded = it },
                        playlist = playlist,
                        librarySongs = librarySongs,
                        favoriteSongKeys = favoriteSongKeys,
                        loadSongRating = mainViewModel::getSongRating,
                        ratingRevision = ratingRevision,
                        sleepTimerEndRealtimeMs = sleepTimerEndRealtimeMs,
                        stopAfterCurrentEnabled = stopAfterCurrentEnabled,
                        sleepTimerCustomMinutes = sleepTimerCustomMinutes,
                        sleepTimerStopAfterCurrent = sleepTimerStopAfterCurrent,
                        playbackSpeed = playbackSpeed,
                        playbackPitch = playbackPitch,
                        isCurrentSongFavorite = isCurrentSongFavorite,
                        audioSessionId = audioSessionId,
                        audioVisualizerEnabled = audioVisualizerEnabled,
                        audioVisualizerOpacity = audioVisualizerOpacity,
                        audioVisualizerOpacityPercent = playerSettings.audioVisualizerOpacity,
                        lyricOffsetMs = currentLyricOffsetMs,
                        metadataEditorId = metadataEditorId,
                        lyricTimingEditorId = lyricTimingEditorId,
                        onVisualizerEnabled = setAudioVisualizerEnabled,
                        onVisualizerOpacityChange = {
                            scope.launch { settingsManager.setAudioVisualizerOpacity(it) }
                        },
                        onPlayerKeepScreenOnChange = {
                            scope.launch { settingsManager.setPlayerKeepScreenOn(it) }
                        },
                        onDynamicCoverFailedPathChange = {
                            uiState.dynamicCoverFailedPath = it
                            if (musicVideoVisibleForCurrentSong) {
                                uiState.musicVideoVisible = false
                                uiState.musicVideoOwnerKey = null
                            }
                        },
                        onDynamicCoverSheetSongChange = { uiState.dynamicCoverSheetSong = it },
                        onPlaylistPickerSongChange = { uiState.playlistPickerSong = it },
                        onPlaylistPickerSongsChange = { uiState.playlistPickerSongs = it },
                        onLandscapeExpandedChange = {
                            if (it) {
                                landscapeOverlayFromNaturalLandscape =
                                    configuration.screenWidthDp > configuration.screenHeightDp
                                val useMusicVideo =
                                    playerLandscapeStyle ==
                                        SettingsManager.PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO
                                uiState.musicVideoVisible = useMusicVideo && musicVideoSyncEnabled
                                uiState.musicVideoOwnerKey = if (useMusicVideo && musicVideoSyncEnabled) {
                                    musicVideoSongKey
                                } else {
                                    null
                                }
                            }
                            landscapeState.expanded = it
                        },
                        onLyricTheaterExpandedChange = { uiState.lyricTheaterExpanded = it },
                        onSongInfoExpandedChange = { uiState.songInfoExpanded = it },
                        onRatingSheetSongChange = { uiState.ratingSheetSong = it },
                        onSongAudioSheetSongChange = { uiState.songAudioSheetSong = it },
                        onAiSheetSongChange = { uiState.aiSheetSong = it },
                        onTagEditorSongChange = { uiState.tagEditorSong = it },
                        onTagEditorKindChange = { uiState.tagEditorKind = it },
                        onLyricMatchSongChange = { uiState.lyricMatchSong = it },
                        onOpenEqualizer = onNavigateToEqualizer,
                        onRequestDeleteSong = ::requestDeleteSong,
                        onNavigateToAlbum = onNavigateToAlbum,
                        onNavigateToArtist = onNavigateToArtist,
                        openLyricSharePicker = if (lyricShareLongPressEnabled) {
                            ::openLyricSharePicker
                        } else {
                            { }
                        },
                        onLyricShare = {
                            currentLyricLine?.let(::openLyricSharePicker)
                                ?: lyrics.firstOrNull()?.let(::openLyricSharePicker)
                                ?: context.toast(R.string.player_no_song_playing)
                        },
                        navigateToArtistOrChoose = ::navigateToArtistOrChoose,
                        onShowLyrics = onShowLyrics,
                        onSwipePrevious = { playerViewModel.skipToPreviousTrack() },
                        drawBackground = false,
                        modifier = pageModifier
                    )
                },
                lyricsPage = { onDismissLyrics, enableSwipeDismiss, backEnabled, pageVisible, pageModifier ->
                    LyricsPageContent(
                        song = song,
                        embeddedCover = embeddedCover,
                        paletteBitmap = paletteBitmap,
                        songAnnotation = displayAnnotation,
                        lyrics = lyrics,
                        lyricsLoading = lyricsLoading,
                        currentLyricIndex = currentLyricIndex,
                        currentPosition = currentPosition,
                        showLyricTranslation = showLyricTranslation,
                        showLyricPronunciation = showLyricPronunciation,
                        showLyricRuby = showLyricRuby,
                        songHasLyricRuby = songHasLyricRuby,
                        lyricPageKeepScreenOn = lyricPageKeepScreenOn,
                        appleMusicLyricsWordLift = appleMusicLyricsWordLift,
                        lyricFormatAvailability = lyricFormatAvailability,
                        preferTtmlLyrics = preferTtmlLyrics,
                        lyricSourceMode = lyricSourceMode,
                        lyricLayoutProfile = lyricLayoutProfile,
                        lyricFontFamily = lyricFontFamily,
                        lyricTranslationFontFamily = lyricTranslationFontFamily,
                        effectiveLyricFontPath = effectiveLyricFontPath,
                        lyricFontWeight = lyricFontWeight,
                        lyricFontScale = lyricFontScale,
                        lyricSecondaryFontScale = lyricSecondaryFontScale,
                        lyricPrimaryTextSizeSp = lyricPrimaryTextSizeSp,
                        lyricSecondaryTextSizeSp = lyricSecondaryTextSizeSp,
                        lyricPerspectiveEffect = lyricPerspectiveEffect,
                        lyricPerspectiveYAngle = lyricPerspectiveYAngle,
                        lyricTextAlign = playerLyricTextAlign,
                        lyricPalette = palette,
                        isPlaying = isPlaying,
                        playerBackgroundEnabled = playerBackgroundEnabled,
                        playerBackgroundUri = playerBackgroundUri,
                        playerBackgroundOpacity = playerBackgroundOpacity,
                        playerBackgroundDim = playerBackgroundDim,
                        beautifulLyricsBackground = beautifulLyricsBackground,
                        playerDynamicFlowEnabled = playerDynamicFlowEnabled,
                        isCurrentSongFavorite = isCurrentSongFavorite,
                        audioSessionId = audioSessionId,
                        effectiveAudioVisualizerEnabled = effectiveAudioVisualizerEnabled,
                        audioVisualizerOpacity = audioVisualizerOpacity,
                        playerViewModel = playerViewModel,
                        settingsManager = settingsManager,
                        scope = scope,
                        openLyricSharePicker = if (lyricShareLongPressEnabled) {
                            ::openLyricSharePicker
                        } else {
                            { }
                        },
                        navigateToArtistOrChoose = ::navigateToArtistOrChoose,
                        onNavigateToAlbum = onNavigateToAlbum,
                        onDismissLyrics = onDismissLyrics,
                        enableSwipeDismiss = enableSwipeDismiss,
                        backEnabled = backEnabled,
                        pageVisible = pageVisible,
                        immersiveAlbumCover = immersiveAlbumCover,
                        drawBackground = false,
                        modifier = pageModifier
                    )
                },
                detailPage = { pageModifier ->
                    DetailPageContent(
                        context = context,
                        song = song,
                        embeddedCover = embeddedCover,
                        paletteBitmap = paletteBitmap,
                        tagInfo = tagInfo,
                        neteaseInfo = neteaseInfo,
                        librarySongs = librarySongs,
                        albumArtForAlbum = mainViewModel::getAlbumArtUri,
                        artistCoverFolderUri = artistCoverFolderUri,
                        mainViewModel = mainViewModel,
                        lyricPalette = palette,
                        currentPosition = currentPosition,
                        isPlaying = isPlaying,
                        beautifulLyricsBackground = beautifulLyricsBackground,
                        playerDynamicFlowEnabled = playerDynamicFlowEnabled,
                        playerBackgroundUri = playerBackgroundUri,
                        playerBackgroundOpacity = playerBackgroundOpacity,
                        playerBackgroundDim = playerBackgroundDim,
                        immersiveAlbumCover = immersiveAlbumCover,
                        playerBackgroundEnabled = playerBackgroundEnabled,
                        onNavigateToAlbum = onNavigateToAlbum,
                        onNavigateToArtist = onNavigateToArtist,
                        onNavigateToMetadataCategory = onNavigateToMetadataCategory,
                        openNetease = ::openNetease,
                        // Detail-page MVs are an independent, audible player. The sync switch
                        // only controls the silent MV surface on the main playback page.
                        musicVideoEnabled = dynamicCoverEnabled,
                        musicVideoCustomFolders = musicVideoCustomFolders,
                        dynamicCoverCustomFolders = dynamicCoverCustomFolders,
                        onOpenMusicVideo = { source ->
                            uiState.musicVideoVisible = false
                            uiState.musicVideoOwnerKey = null
                            playerViewModel.pauseForMusicVideo()
                            com.ella.music.MusicVideoLauncher.open(context, song, source)
                        },
                        drawBackground = false,
                        modifier = pageModifier
                    )
                },
                playerVisible = playerVisible,
                modifier = Modifier
                    .fillMaxSize()
                    .then(playerHiddenSystemBarsConsumptionModifier)
                    .then(playerForegroundSystemBarsModifier)
            )

            }

            PlayerLandscapeOverlayHost(
                context = context,
                expanded = overlayExpanded,
                // The explicit MV landscape action is an intent to open the MV-backed player,
                // regardless of the default landscape style selected in Settings.
                layoutStyle = overlayStyle,
                dynamicCoverEnabled = dynamicCoverEnabled,
                dynamicCoverCustomFolders = dynamicCoverCustomFolders,
                musicVideoCustomFolders = musicVideoCustomFolders,
                musicVideoEnabled = musicVideoSyncEnabled,
                song = song,
                embeddedCover = embeddedCover,
                paletteBitmap = paletteBitmap,
                annotation = displayAnnotation,
                dynamicCoverFailedPath = uiState.dynamicCoverFailedPath,
                isPlaying = isPlaying,
                playWhenReady = playWhenReady,
                currentPosition = currentPosition,
                duration = duration,
                shuffleEnabled = shuffleEnabled,
                repeatMode = repeatMode,
                audioInfo = audioInfo,
                palette = palette,
                lyrics = lyrics,
                currentLyricIndex = currentLyricIndex,
                showTranslation = showLyricTranslation,
                showPronunciation = showLyricPronunciation,
                showRuby = showLyricRuby,
                fontFamily = lyricFontFamily,
                translationFontFamily = lyricTranslationFontFamily,
                fontPath = effectiveLyricFontPath,
                fontWeight = lyricFontWeight,
                fontScale = lyricFontScale,
                secondaryFontScale = lyricSecondaryFontScale,
                primaryTextSizeSp = lyricPrimaryTextSizeSp,
                secondaryTextSizeSp = lyricSecondaryTextSizeSp,
                showTotalDuration = playerShowTotalDuration,
                queueExpanded = uiState.queueExpanded,
                playlist = playlist,
                selectedQueueIndex = selectedQueueIndex,
                audioSessionId = audioSessionId,
                visualizerEnabled = effectiveAudioVisualizerEnabled,
                visualizerOpacity = audioVisualizerOpacity,
                // Landscape player always allows swiping covers to switch songs,
                // regardless of the "swipe cover to switch song" setting (which only
                // applies to the portrait player cover page).
                coverSwipeEnabled = true,
                beautifulLyricsBackground = beautifulLyricsBackground,
                flowEffectMode = SettingsManager.PLAYER_FLOW_EFFECT_DARK,
                isFavorite = isCurrentSongFavorite,
                onDynamicCoverFailed = { uiState.dynamicCoverFailedPath = it },
                onToggleFavorite = { playerViewModel.toggleCurrentSongFavorite() },
                onToggleQueue = { uiState.queueExpanded = !uiState.queueExpanded },
                onDismissQueue = { uiState.queueExpanded = false },
                onLyricLineClick = { line -> playerViewModel.seekTo(line.timeMs) },
                onLyricLineLongClick = if (lyricShareLongPressEnabled) {
                    ::openLyricSharePicker
                } else {
                    { }
                },
                onSeekProgress = { progress ->
                    playerViewModel.seekToProgress(progress, duration)
                },
                onCyclePlaybackMode = { playerViewModel.cyclePlaybackMode() },
                onPrevious = { playerViewModel.skipToPrevious() },
                onSwipePrevious = { playerViewModel.skipToPreviousTrack() },
                onPlayPause = { playerViewModel.togglePlayPause() },
                onNext = { playerViewModel.skipToNext() },
                onQueueSongClick = { index ->
                    uiState.queueExpanded = false
                    playerViewModel.playQueueIndex(index)
                },
                onRemoveQueueSong = { index -> playerViewModel.removeFromPlaylist(index) },
                onMoveQueueSong = { fromIndex, toIndex ->
                    playerViewModel.movePlaylistItem(fromIndex, toIndex)
                },
                onAddQueueToPlaylist = {
                    uiState.queueExpanded = false
                    uiState.playlistPickerSongs = playlist
                },
                onClearQueue = {
                    uiState.queueExpanded = false
                    playerViewModel.clearPlaylist()
                },
                onArtist = {
                    navigateToArtistOrChoose(song?.artist.orEmpty())
                },
                interceptBack = playerLandscapeStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_WIDE ||
                    !landscapeOverlayFromNaturalLandscape,
                showBackButton = playerLandscapeStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_WIDE,
                forceLandscape = !landscapeOverlayFromNaturalLandscape,
                onDismiss = {
                    landscapeState.expanded = false
                }
            )
            // Poster-wall lyric theater as a standalone player action (#698). Opening it keeps
            // the player page visible, so the "播放页隐藏桌面歌词" setting applies unchanged.
            if (uiState.lyricTheaterExpanded) {
                com.ella.music.ui.poster.PosterLyricTheaterScreen(
                    playerViewModel = playerViewModel,
                    onBack = { uiState.lyricTheaterExpanded = false }
                )
            }
            // A draw-only overlay: shared by portrait, AM/Halcyon wide layouts and the
            // expanded landscape host, without reserving a row below the transport controls.
            AudioVisualizer(
                enabled = effectiveAudioVisualizerEnabled && playerVisible,
                audioSessionId = audioSessionId,
                isPlaying = isPlaying,
                positionMs = currentPosition,
                opacity = audioVisualizerOpacity,
                accent = palette.onBackground,
                // The landscape host hides the portrait cover; draw the cover style at the bottom.
                coverOverlayAllowed = !landscapeState.expanded,
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomCenter)

            )
          }

            PlayerScreenSheetHost(
                context = context,
                scope = scope,
                mainViewModel = mainViewModel,
                playerViewModel = playerViewModel,
                song = song,
                playlists = playlists,
                artistChoices = uiState.artistChoices,
                onArtistChoicesChange = { uiState.artistChoices = it },
                onNavigateToArtist = onNavigateToArtist,
                songInfoExpanded = uiState.songInfoExpanded,
                onSongInfoExpandedChange = { uiState.songInfoExpanded = it },
                dynamicCoverSheetSong = uiState.dynamicCoverSheetSong,
                onDynamicCoverSheetSongChange = { uiState.dynamicCoverSheetSong = it },
                ratingSheetSong = uiState.ratingSheetSong,
                onRatingSheetSongChange = { uiState.ratingSheetSong = it },
                songAudioSheetSong = uiState.songAudioSheetSong,
                onSongAudioSheetSongChange = { uiState.songAudioSheetSong = it },
                aiSheetSong = uiState.aiSheetSong,
                onAiSheetSongChange = { uiState.aiSheetSong = it },
                deleteConfirmSong = uiState.deleteConfirmSong,
                onDeleteConfirmSongChange = { uiState.deleteConfirmSong = it },
                lyricMatchSong = uiState.lyricMatchSong,
                onLyricMatchSongChange = { uiState.lyricMatchSong = it },
                tagEditorSong = uiState.tagEditorSong,
                onTagEditorSongChange = { uiState.tagEditorSong = it },
                tagEditorKind = uiState.tagEditorKind,
                onTagEditorKindChange = { uiState.tagEditorKind = it },
                metadataEditorId = metadataEditorId,
                lyricTimingEditorId = lyricTimingEditorId,
                metadataEditorSong = uiState.metadataEditorSong,
                onMetadataEditorSongChange = { uiState.metadataEditorSong = it },
                lyricTimingEditorSong = uiState.lyricTimingEditorSong,
                onLyricTimingEditorSongChange = { uiState.lyricTimingEditorSong = it },
                onWritePermissionRequired = { error, retry ->
                    uiState.pendingWriteRetry = retry
                    deletePermissionLauncher.launch(
                        IntentSenderRequest.Builder(error.intentSender).build()
                    )
                },
                playlistPickerSong = uiState.playlistPickerSong,
                onPlaylistPickerSongChange = { uiState.playlistPickerSong = it },
                playlistPickerSongs = uiState.playlistPickerSongs,
                onPlaylistPickerSongsChange = { uiState.playlistPickerSongs = it },
                createPlaylistSong = uiState.createPlaylistSong,
                onCreatePlaylistSongChange = { uiState.createPlaylistSong = it },
                createPlaylistSongs = uiState.createPlaylistSongs,
                onCreatePlaylistSongsChange = { uiState.createPlaylistSongs = it }
            )
        }
    }
}

private fun isLyricVideoShareUnsupported(
    song: Song?,
    audioInfo: AudioInfo?
): Boolean {
    if (isLikelyLosslessM4aLyricVideoSource(song, audioInfo)) return true

    // Master / Hi-Res 24-bit 192kHz+ audio — transcode pipeline produces pitch-shifted output
    // due to PCM buffer size miscalculation at very high sample rates.
    // Disable video sharing for these until the encoder is fixed.
    val sampleRate = audioInfo?.sampleRate ?: 0
    val bitDepth = audioInfo?.bitDepth ?: 0
    if (sampleRate >= 192_000 && bitDepth >= 24) return true

    return false
}

private fun isLikelyLosslessM4aLyricVideoSource(
    song: Song?,
    audioInfo: AudioInfo?
): Boolean {
    if (normalizedAudioFormat(audioInfo?.format.orEmpty()) == "ALAC") return true

    val mimeType = song?.mimeType.orEmpty().lowercase()
    if ("alac" in mimeType) return true

    val path = song?.path.orEmpty().lowercase()
    if (path.endsWith(".alac")) return true

    val isM4aContainer = path.endsWith(".m4a") ||
        path.endsWith(".mp4") ||
        "audio/mp4" in mimeType ||
        "audio/x-m4a" in mimeType ||
        "mp4a" in mimeType
    if (!isM4aContainer) return false

    val sampleRate = audioInfo?.sampleRate ?: 0
    val bitRate = audioInfo?.bitRate ?: 0
    val bitDepth = audioInfo?.let(::normalizedBitDepth) ?: 0
    return sampleRate >= 44_100 && (
        bitDepth >= 24 ||
            (bitDepth >= 16 && bitRate >= 450_000)
        )
}
