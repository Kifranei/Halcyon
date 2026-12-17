package com.ella.music.ui.player

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.AudioInfo
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.ella.music.data.model.playlistIdentityKey
import com.ella.music.ui.components.DefaultAlbumCover
import com.ella.music.ui.components.SafeCoverImage
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun LandscapeCoverPlayerPage(
    song: Song?,
    embeddedCover: Bitmap?,
    paletteBitmap: Bitmap?,
    annotation: String,
    dynamicCoverSource: DynamicCoverSource?,
    isPlaying: Boolean,
    currentPosition: Long,
    duration: Long,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    audioInfo: AudioInfo?,
    hiResLogoEnabled: Boolean,
    hiResLogoUri: String,
    palette: PlayerPalette,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean,
    currentLyricIndex: Int,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    showRuby: Boolean = true,
    appleMusicWordLiftEnabled: Boolean,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily? = fontFamily,
    fontPath: String,
    fontWeight: FontWeight,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    lyricPerspectiveEffect: Boolean,
    lyricPerspectiveYAngle: Int,
    lyricTextAlign: Int,
    showTotalDuration: Boolean,
    playerTapSeekEnabled: Boolean,
    playerTitlePosition: Int,
    coverSwipeEnabled: Boolean,
    coverLongPressPreviewEnabled: Boolean,
    previousSongTitle: String? = null,
    nextSongTitle: String? = null,
    queueExpanded: Boolean,
    playlist: List<Song>,
    currentQueueIndexHint: Int = -1,
    queueLocked: Boolean,
    favoriteSongKeys: Set<String> = emptySet(),
    loadSongRating: (Song) -> Int = { 0 },
    ratingRevision: Int = 0,
    audioSessionId: Int,
    visualizerEnabled: Boolean,
    visualizerOpacity: Float,
    flowEffectMode: Int,
    dynamicFlowEnabled: Boolean,
    customBackgroundUri: String,
    customBackgroundOpacity: Float,
    customBackgroundDim: Float,
    beautifulLyricsBackground: Boolean,
    onDynamicCoverFailed: (String) -> Unit,
    isFavorite: Boolean,
    onToggleMenu: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleQueue: () -> Unit,
    onDismissQueue: () -> Unit,
    onToggleQueueLock: () -> Unit,
    onShowLyrics: () -> Unit,
    onLyricLineClick: (LyricLine) -> Unit,
    onLyricLineLongClick: (LyricLine) -> Unit,
    /** #727: opening blank-lyric scrubs preview through the seek bar and commit on release. */
    onOpeningLyricPreview: ((Long?) -> Unit)? = null,
    onOpeningLyricCommit: ((Long) -> Unit)? = null,
    onSeek: (Float) -> Unit,
    onCyclePlaybackMode: () -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit,
    onPreviewCover: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onQueueSongClick: (Int) -> Unit,
    onRemoveQueueSong: (Int) -> Unit,
    onMoveQueueSong: (Int, Int) -> Unit,
    onRandomizeQueue: () -> Unit,
    onAddQueueToPlaylist: () -> Unit,
    onClearQueue: () -> Unit,
    onLineClick: () -> Unit,
    onArtist: () -> Unit,
    onSongInfo: (() -> Unit)? = null,
    onDismiss: () -> Unit = {},
    drawBackground: Boolean = true,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val bluetoothDeviceName = rememberBluetoothOutputName()
    val hasLyrics = lyrics.isNotEmpty()
    val songLayoutKey = song?.playlistIdentityKey() ?: song?.id?.toString().orEmpty()
    var lyricDecisionPending by remember(songLayoutKey) { mutableStateOf(songLayoutKey.isNotBlank()) }
    LaunchedEffect(songLayoutKey, lyricsLoading, hasLyrics) {
        when {
            songLayoutKey.isBlank() || hasLyrics -> lyricDecisionPending = false
            !lyricsLoading -> {
                delay(120)
                lyricDecisionPending = false
            }
        }
    }
    val showLyricsPane = hasLyrics || lyricsLoading || lyricDecisionPending
    val ultraWideLandscape = isUltraWideLandscapePlayerLayout(
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp
    )
    val compactPhoneLandscape = configuration.smallestScreenWidthDp < 600 && !ultraWideLandscape
    // #781 当前行歌词位置: the landscape lyric pane follows the same focus anchor as portrait.
    val lyricFocusContext = LocalContext.current
    val lyricFocusPosition by remember(lyricFocusContext) {
        SettingsManager.getInstance(lyricFocusContext).playerLyricFocusPosition
    }.collectAsState(
        initial = LocalAppleMusicLyricsViewPreferences.current?.focusPosition
            ?: SettingsManager.DEFAULT_PLAYER_LYRIC_FOCUS_POSITION
    )
    val lyricFocusRatio = lyricFocusPosition / 10_000f
    val showHiResLogo = hiResLogoEnabled && audioInfo?.isHiResLogoTrack() == true
    val leftPaneWeight = if (showLyricsPane && ultraWideLandscape) 0.34f else 0.38f
    val rightPaneWeight = if (ultraWideLandscape) 0.66f else 0.62f
    val coverWidthFraction = when {
        ultraWideLandscape && showLyricsPane -> 0.72f
        ultraWideLandscape -> 0.70f
        showLyricsPane -> 0.88f
        else -> 0.78f
    }
    val coverMaxSize = when {
        ultraWideLandscape && showLyricsPane -> 300.dp
        ultraWideLandscape -> 340.dp
        showLyricsPane -> 520.dp
        else -> 620.dp
    }
    val lyricPrimaryTextSize = primaryTextSizeSp
    val lyricSecondaryTextSize = secondaryTextSizeSp
    val lyricTopPadding = if (ultraWideLandscape) 0.dp else 8.dp
    val titleAboveCover = playerTitlePosition ==
        com.ella.music.data.SettingsManager.PLAYER_TITLE_POSITION_ABOVE_COVER
    val canvasFillsPlayer = dynamicCoverSource?.fillsPlayer() == true
    val foregroundDynamicCoverSource = dynamicCoverSource?.takeUnless { it.preferLandscapeBackground || canvasFillsPlayer }

    if (compactPhoneLandscape) {
        CompactPhoneLandscapeCoverPlayerPage(
            song = song,
            embeddedCover = embeddedCover,
            paletteBitmap = paletteBitmap,
            annotation = annotation,
            dynamicCoverSource = dynamicCoverSource,
            isPlaying = isPlaying,
            currentPosition = currentPosition,
            duration = duration,
            audioInfo = audioInfo,
            showHiResLogo = showHiResLogo,
            hiResLogoUri = hiResLogoUri,
            palette = palette,
            lyrics = lyrics,
            lyricsLoading = lyricsLoading,
            currentLyricIndex = currentLyricIndex,
            showTranslation = showTranslation,
            showPronunciation = showPronunciation,
            showRuby = showRuby,
            appleMusicWordLiftEnabled = appleMusicWordLiftEnabled,
            fontFamily = fontFamily,
            translationFontFamily = translationFontFamily,
            fontPath = fontPath,
            fontWeight = fontWeight,
            fontScale = fontScale,
            secondaryFontScale = secondaryFontScale,
            primaryTextSizeSp = primaryTextSizeSp,
            secondaryTextSizeSp = secondaryTextSizeSp,
            lyricPerspectiveEffect = lyricPerspectiveEffect,
            lyricPerspectiveYAngle = lyricPerspectiveYAngle,
            lyricTextAlign = lyricTextAlign,
            showTotalDuration = showTotalDuration,
            playerTapSeekEnabled = playerTapSeekEnabled,
            coverSwipeEnabled = coverSwipeEnabled,
            previousSongTitle = previousSongTitle,
            nextSongTitle = nextSongTitle,
            audioSessionId = audioSessionId,
            visualizerEnabled = visualizerEnabled,
            visualizerOpacity = visualizerOpacity,
            flowEffectMode = flowEffectMode,
            dynamicFlowEnabled = dynamicFlowEnabled,
            customBackgroundUri = customBackgroundUri,
            customBackgroundOpacity = customBackgroundOpacity,
            customBackgroundDim = customBackgroundDim,
            beautifulLyricsBackground = beautifulLyricsBackground,
            onDynamicCoverFailed = onDynamicCoverFailed,
            isFavorite = isFavorite,
            onToggleMenu = onToggleMenu,
            onToggleFavorite = onToggleFavorite,
            onSeek = onSeek,
            onPrevious = onPrevious,
            onSwipePrevious = onSwipePrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onLyricLineClick = onLyricLineClick,
            onLyricLineLongClick = onLyricLineLongClick,
            onOpeningLyricPreview = onOpeningLyricPreview,
            onOpeningLyricCommit = onOpeningLyricCommit,
            onShowLyrics = onShowLyrics,
            onArtist = onArtist,
            drawBackground = drawBackground,
            modifier = modifier
        )
        return
    }

    Box(modifier = modifier.then(if (drawBackground && !canvasFillsPlayer) Modifier.background(palette.middle) else Modifier)) {
        if (drawBackground && !canvasFillsPlayer) {
            LandscapeCoverModeBackground(
                palette = palette,
                dynamicCoverSource = dynamicCoverSource,
                embeddedCover = embeddedCover,
                paletteBitmap = paletteBitmap,
                currentPosition = currentPosition,
                duration = duration,
                isPlaying = isPlaying,
                flowEffectMode = flowEffectMode,
                dynamicFlowEnabled = dynamicFlowEnabled,
                visualizerEnabled = visualizerEnabled,
                visualizerOpacity = visualizerOpacity,
                customBackgroundUri = customBackgroundUri,
                customBackgroundOpacity = customBackgroundOpacity,
                customBackgroundDim = customBackgroundDim,
                beautifulLyricsBackground = beautifulLyricsBackground,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Black.copy(alpha = 0.04f),
                                0.34f to Color.Transparent,
                                0.50f to palette.middle.copy(alpha = 0.08f),
                                0.66f to Color.Transparent,
                                1.00f to Color.Black.copy(alpha = 0.05f)
                            )
                        )
                    )
            )
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = if (ultraWideLandscape) 24.dp else 32.dp)
                .padding(
                    top = if (ultraWideLandscape) 6.dp else 22.dp,
                    bottom = if (ultraWideLandscape) 14.dp else 22.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (showLyricsPane) Arrangement.Start else Arrangement.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .then(
                        if (showLyricsPane) Modifier.weight(leftPaneWeight)
                        else Modifier.fillMaxWidth(if (ultraWideLandscape) 0.42f else 0.46f)
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (titleAboveCover) {
                    PlayerCoverTitleRow(
                        song = song,
                        annotation = annotation,
                        palette = palette,
                        fontFamily = fontFamily,
                        isFavorite = isFavorite,
                        onArtist = onArtist,
                        onToggleFavorite = onToggleFavorite,
                        onToggleMenu = onToggleMenu,
                        onSongInfo = onSongInfo,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(if (ultraWideLandscape) 14.dp else 16.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(coverWidthFraction)
                            .widthIn(max = coverMaxSize)
                            .aspectRatio(1f)
                            .playerMorphArtwork()
                            .clip(RoundedCornerShape(14.dp))
                            .then(
                                if (coverLongPressPreviewEnabled) {
                                    Modifier.combinedClickable(
                                        onClick = {},
                                        onLongClick = onPreviewCover
                                    )
                                } else Modifier
                            )
                            .then(
                                Modifier.playerCoverGestures(
                                    swipeEnabled = coverSwipeEnabled,
                                    onSwipePrevious = onSwipePrevious,
                                    onSwipeNext = onNext,
                                    dismissHandle = LocalPlayerCoverDismiss.current,
                                    hintColor = palette.onBackground,
                                    previousSongTitle = previousSongTitle,
                                    nextSongTitle = nextSongTitle
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (foregroundDynamicCoverSource != null) {
                            DynamicCoverVideo(
                                source = foregroundDynamicCoverSource,
                                isPlaying = isPlaying,
                                onPlaybackError = { onDynamicCoverFailed(foregroundDynamicCoverSource.failureKey) },
                                modifier = Modifier.fillMaxSize(),
                                cornerRadiusDp = 14f
                            )
                        } else if (!canvasFillsPlayer) {
                            AlbumArtView(
                                song = song,
                                embeddedCover = embeddedCover,
                                showHiResLogo = showHiResLogo,
                                hiResLogoUri = hiResLogoUri,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (showHiResLogo) {
                            HiResLogoBadge(
                                logoUri = hiResLogoUri,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            )
                        }
                    }
                }
                if (!titleAboveCover) {
                    Spacer(modifier = Modifier.height(if (ultraWideLandscape) 14.dp else 16.dp))
                    PlayerCoverTitleRow(
                        song = song,
                        annotation = annotation,
                        palette = palette,
                        fontFamily = fontFamily,
                        isFavorite = isFavorite,
                        onArtist = onArtist,
                        onToggleFavorite = onToggleFavorite,
                        onToggleMenu = onToggleMenu,
                        onSongInfo = onSongInfo,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(if (ultraWideLandscape) 6.dp else 10.dp))
                PlayerProgressBlock(
                    currentPosition = currentPosition,
                    duration = duration,
                    song = song,
                    audioInfo = audioInfo,
                    bluetoothDeviceName = bluetoothDeviceName,
                    palette = palette,
                    allowTapSeek = playerTapSeekEnabled,
                    showTotalDuration = showTotalDuration,
                    onSeek = onSeek,
                    fontFamily = fontFamily
                )
                Spacer(modifier = Modifier.height(if (ultraWideLandscape) 6.dp else 10.dp))
                PlayerTransportControls(
                    isPlaying = isPlaying,
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode,
                    palette = palette,
                    queueExpanded = queueExpanded,
                    playlist = playlist,
                    currentSongKey = song?.playlistIdentityKey(),
                    currentQueueIndexHint = currentQueueIndexHint,
                    queueLocked = queueLocked,
                    favoriteSongKeys = favoriteSongKeys,
                    loadSongRating = loadSongRating,
                    ratingRevision = ratingRevision,
                    onCyclePlaybackMode = onCyclePlaybackMode,
                    onToggleQueueLock = onToggleQueueLock,
                    onPrevious = onPrevious,
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                    onToggleQueue = onToggleQueue,
                    onDismissQueue = onDismissQueue,
                    onQueueSongClick = onQueueSongClick,
                    onRemoveQueueSong = onRemoveQueueSong,
                    onMoveQueueSong = onMoveQueueSong,
                    onRandomizeQueue = onRandomizeQueue,
                    onAddQueueToPlaylist = onAddQueueToPlaylist,
                    onClearQueue = onClearQueue
                )
            }
            if (showLyricsPane) {
                Spacer(modifier = Modifier.width(if (ultraWideLandscape) 28.dp else 48.dp))
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(rightPaneWeight)
                        .widthIn(max = if (ultraWideLandscape) 940.dp else 840.dp)
                        .padding(start = 0.dp)
                        .clipToBounds()
                ) {
                    if (hasLyrics) {
                        AppleMusicLyricsView(
                                lyrics = lyrics,
                                currentIndex = currentLyricIndex,
                                currentPositionMs = currentPosition,
                                isPlaying = isPlaying,
                                showTranslation = showTranslation,
                                showPronunciation = showPronunciation,
                                showRuby = showRuby,
                                fontFamily = fontFamily,
                                translationFontFamily = translationFontFamily,
                                fontWeight = fontWeight,
                                fontScale = fontScale,
                                secondaryFontScale = secondaryFontScale,
                                primaryTextSizeSp = lyricPrimaryTextSize,
                                secondaryTextSizeSp = lyricSecondaryTextSize,
                                lyricTextAlign = lyricTextAlign,
                                perspectiveEffectEnabled = lyricPerspectiveEffect,
                                perspectiveYAngle = lyricPerspectiveYAngle,
                                contentColor = palette.onBackground,
                                wordLiftEnabled = appleMusicWordLiftEnabled,
                                onLineClick = onLyricLineClick,
                                onLineDoubleClick = onPlayPause,
                                onLineLongClick = onLyricLineLongClick,
                                onOpeningLyricPreview = onOpeningLyricPreview,
                                onOpeningLyricCommit = onOpeningLyricCommit,
                                topContentPadding = lyricTopPadding,
                                bottomContentPadding = if (ultraWideLandscape) 32.dp else 44.dp,
                                lineSpacing = if (ultraWideLandscape) 18.dp else 21.dp,
                                focusOffsetRatio = lyricFocusRatio,
                                // Perspective and blur are independent lyric-style controls. The
                                // landscape page used to disable the configured non-current-line
                                // blur whenever perspective was enabled, making the setting look
                                // broken in landscape (#632).
                                nonCurrentLineBlurEnabled = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                        )
                    }
                }
            }
        }

    }
}

@Composable
private fun CompactPhoneLandscapeCoverPlayerPage(
    song: Song?,
    embeddedCover: Bitmap?,
    paletteBitmap: Bitmap?,
    annotation: String,
    dynamicCoverSource: DynamicCoverSource?,
    isPlaying: Boolean,
    currentPosition: Long,
    duration: Long,
    audioInfo: AudioInfo?,
    showHiResLogo: Boolean,
    hiResLogoUri: String,
    palette: PlayerPalette,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean,
    currentLyricIndex: Int,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    showRuby: Boolean = true,
    appleMusicWordLiftEnabled: Boolean,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily? = fontFamily,
    fontPath: String,
    fontWeight: FontWeight,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    lyricPerspectiveEffect: Boolean,
    lyricPerspectiveYAngle: Int,
    lyricTextAlign: Int,
    showTotalDuration: Boolean,
    playerTapSeekEnabled: Boolean,
    coverSwipeEnabled: Boolean,
    previousSongTitle: String? = null,
    nextSongTitle: String? = null,
    audioSessionId: Int,
    visualizerEnabled: Boolean,
    visualizerOpacity: Float,
    flowEffectMode: Int,
    dynamicFlowEnabled: Boolean,
    customBackgroundUri: String,
    customBackgroundOpacity: Float,
    customBackgroundDim: Float,
    beautifulLyricsBackground: Boolean,
    onDynamicCoverFailed: (String) -> Unit,
    isFavorite: Boolean,
    onToggleMenu: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSeek: (Float) -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onLyricLineClick: (LyricLine) -> Unit,
    onLyricLineLongClick: (LyricLine) -> Unit,
    /** #727: opening blank-lyric scrubs preview through the seek bar and commit on release. */
    onOpeningLyricPreview: ((Long?) -> Unit)? = null,
    onOpeningLyricCommit: ((Long) -> Unit)? = null,
    onShowLyrics: () -> Unit,
    onArtist: () -> Unit,
    drawBackground: Boolean,
    modifier: Modifier = Modifier
) {
    var previewProgress by (LocalPlayerSeekPreviewOverride.current
        ?: remember(song?.id, song?.path) { mutableStateOf<Float?>(null) })
    // #781 当前行歌词位置: compact landscape follows the same focus anchor as the other panes.
    val lyricFocusContext = LocalContext.current
    val lyricFocusPosition by remember(lyricFocusContext) {
        SettingsManager.getInstance(lyricFocusContext).playerLyricFocusPosition
    }.collectAsState(
        initial = LocalAppleMusicLyricsViewPreferences.current?.focusPosition
            ?: SettingsManager.DEFAULT_PLAYER_LYRIC_FOCUS_POSITION
    )
    val lyricFocusRatio = lyricFocusPosition / 10_000f
    val canvasFillsPlayer = dynamicCoverSource?.fillsPlayer() == true
    val foregroundDynamicCoverSource = dynamicCoverSource?.takeUnless { it.preferLandscapeBackground || canvasFillsPlayer }
    val coverGestureModifier = Modifier.playerCoverGestures(
        swipeEnabled = coverSwipeEnabled,
        onSwipePrevious = onSwipePrevious,
        onSwipeNext = onNext,
        dismissHandle = LocalPlayerCoverDismiss.current,
        hintColor = palette.onBackground,
        previousSongTitle = previousSongTitle,
        nextSongTitle = nextSongTitle
    )

    Box(modifier = modifier.then(if (drawBackground && !canvasFillsPlayer) Modifier.background(palette.middle) else Modifier)) {
        if (drawBackground && !canvasFillsPlayer) {
            LandscapeCoverModeBackground(
                palette = palette,
                dynamicCoverSource = dynamicCoverSource,
                embeddedCover = embeddedCover,
                paletteBitmap = paletteBitmap,
                currentPosition = currentPosition,
                duration = duration,
                isPlaying = isPlaying,
                flowEffectMode = flowEffectMode,
                dynamicFlowEnabled = dynamicFlowEnabled,
                visualizerEnabled = visualizerEnabled,
                visualizerOpacity = visualizerOpacity,
                customBackgroundUri = customBackgroundUri,
                customBackgroundOpacity = customBackgroundOpacity,
                customBackgroundDim = customBackgroundDim,
                beautifulLyricsBackground = beautifulLyricsBackground,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.18f))
            )
        }

        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    // Keep this half unchanged so the right-side top controls retain their position.
                    .weight(0.50f)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        // Keep enough space for the right-side title lane on short landscapes.
                        .fillMaxWidth(0.64f)
                        .widthIn(max = 220.dp)
                        .weight(0.82f, fill = false)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .then(coverGestureModifier),
                    contentAlignment = Alignment.Center
                ) {
                    if (foregroundDynamicCoverSource != null) {
                        DynamicCoverVideo(
                            source = foregroundDynamicCoverSource,
                            isPlaying = isPlaying,
                            onPlaybackError = { onDynamicCoverFailed(foregroundDynamicCoverSource.failureKey) },
                            modifier = Modifier.fillMaxSize(),
                            cornerRadiusDp = 22f
                        )
                    } else if (!canvasFillsPlayer) {
                        PhoneLandscapeCoverImage(
                            song = song,
                            embeddedCover = embeddedCover,
                            showHiResLogo = showHiResLogo,
                            hiResLogoUri = hiResLogoUri,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                GlowSeekBar(
                    value = if (duration > 0L) currentPosition.toFloat() / duration.toFloat() else 0f,
                    onSeek = onSeek,
                    allowTapSeek = playerTapSeekEnabled,
                    onPreviewProgressChange = { previewProgress = it },
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .padding(top = 4.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .padding(top = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatTime(currentPosition),
                            fontSize = 12.sp,
                            fontFamily = fontFamily,
                            color = palette.onBackground.copy(alpha = if (previewProgress == null) 0.76f else 0.48f)
                        )
                        previewProgress?.let { progress ->
                            Text(
                                text = formatTime((duration * progress).toLong()),
                                fontSize = 12.sp,
                                fontFamily = fontFamily,
                                color = palette.onBackground.copy(alpha = 0.84f),
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = formatTime(duration.coerceAtLeast(0L)),
                        fontSize = 12.sp,
                        fontFamily = fontFamily,
                        color = palette.onBackground.copy(alpha = 0.76f)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(0.50f)
                    .padding(start = 18.dp, end = 26.dp)
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        // Stay below the status bar, but keep these controls visually higher.
                        .padding(top = 10.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Keep the title in the same lane as playback controls on compact phones.
                        PlayerSongTitleText(
                            text = song?.title?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.app_name),
                            color = palette.onBackground.copy(alpha = 0.96f),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = fontFamily,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                        CompactLandscapeIconButton(onClick = onPrevious) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_skip_previous),
                                contentDescription = stringResource(R.string.common_previous),
                                tint = palette.onBackground.copy(alpha = 0.94f),
                                modifier = Modifier.size(27.dp)
                            )
                        }
                        CompactLandscapeIconButton(onClick = onPlayPause) {
                            CenteredPlayPauseGlyph(
                                isPlaying = isPlaying,
                                tint = palette.onBackground.copy(alpha = 0.96f),
                                modifier = Modifier.size(31.dp)
                            )
                        }
                        CompactLandscapeIconButton(onClick = onNext) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_skip_next),
                                contentDescription = stringResource(R.string.common_next),
                                tint = palette.onBackground.copy(alpha = 0.94f),
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxSize()
                        .widthIn(max = 900.dp)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        // The compact landscape title/playback row only needs a short lane;
                        // a 118dp gap made the lyric panel look detached from it.
                        .padding(top = 82.dp, bottom = 24.dp)
                        .clipToBounds()
                ) {
                    if (lyrics.isNotEmpty()) {
                        AppleMusicLyricsView(
                                lyrics = lyrics,
                                currentIndex = currentLyricIndex,
                                currentPositionMs = currentPosition,
                                isPlaying = isPlaying,
                                showTranslation = showTranslation,
                                showPronunciation = showPronunciation,
                                showRuby = showRuby,
                                fontFamily = fontFamily,
                                translationFontFamily = translationFontFamily,
                                fontWeight = fontWeight,
                                fontScale = fontScale,
                                secondaryFontScale = secondaryFontScale,
                                primaryTextSizeSp = primaryTextSizeSp,
                                secondaryTextSizeSp = secondaryTextSizeSp,
                                lyricTextAlign = lyricTextAlign,
                                perspectiveEffectEnabled = lyricPerspectiveEffect,
                                perspectiveYAngle = lyricPerspectiveYAngle,
                                contentColor = palette.onBackground,
                                wordLiftEnabled = appleMusicWordLiftEnabled,
                                onLineClick = onLyricLineClick,
                                onLineDoubleClick = onPlayPause,
                                onLineLongClick = onLyricLineLongClick,
                                onOpeningLyricPreview = onOpeningLyricPreview,
                                onOpeningLyricCommit = onOpeningLyricCommit,
                                topContentPadding = 0.dp,
                                bottomContentPadding = 28.dp,
                                lineSpacing = 18.dp,
                                focusOffsetRatio = lyricFocusRatio,
                                // Compact landscape reserves a tall title/transport lane, so the shared
                                // focus ratio otherwise lands visually low inside the remaining pane.
                                focusOffsetNudgeDp = 24.dp,
                                // Keep the same blur preference in the compact landscape layout;
                                // perspective must not silently turn it off (#632).
                                nonCurrentLineBlurEnabled = true,
                                modifier = Modifier.fillMaxSize()
                        )
                    } else if (!lyricsLoading) {
                        Text(
                            text = stringResource(R.string.player_no_lyrics),
                            color = palette.onBackground.copy(alpha = 0.54f),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = fontFamily,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .playerNoIndicationClick(onShowLyrics)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactLandscapeIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .playerNoIndicationClick(onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun PhoneLandscapeCoverImage(
    song: Song?,
    embeddedCover: Bitmap?,
    showHiResLogo: Boolean,
    hiResLogoUri: String,
    modifier: Modifier = Modifier
) {
    val coverModel = resolveCoverPreviewModel(song, embeddedCover)

    Box(
        modifier = Modifier.playerMorphArtwork().then(modifier).clip(RoundedCornerShape(22.dp)).background(MiuixTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        if (coverModel != null) {
            SafeCoverImage(
                model = coverModel,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                sizePx = 960,
                loadOriginal = true,
                showDefaultPlaceholder = false
            )
        } else {
            DefaultAlbumCover(modifier = Modifier.fillMaxSize())
        }
        if (showHiResLogo) {
            HiResLogoBadge(
                logoUri = hiResLogoUri,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
            )
        }
    }
}
