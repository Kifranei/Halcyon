package com.ella.music.ui.player

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.ella.music.data.model.AudioInfo
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.ella.music.data.SettingsManager

@Composable
internal fun PlayerLandscapeOverlayHost(
    context: Context,
    expanded: Boolean,
    layoutStyle: Int,
    dynamicCoverEnabled: Boolean,
    dynamicCoverCustomFolders: List<String>,
    musicVideoCustomFolders: List<String>,
    musicVideoEnabled: Boolean,
    song: Song?,
    embeddedCover: Bitmap?,
    paletteBitmap: Bitmap?,
    annotation: String,
    dynamicCoverFailedPath: String?,
    isPlaying: Boolean,
    playWhenReady: Boolean,
    currentPosition: Long,
    duration: Long,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    audioInfo: AudioInfo?,
    palette: PlayerPalette,
    lyrics: List<LyricLine>,
    currentLyricIndex: Int,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    showRuby: Boolean = true,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily? = fontFamily,
    fontPath: String,
    fontWeight: FontWeight,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    showTotalDuration: Boolean,
    queueExpanded: Boolean,
    playlist: List<Song>,
    selectedQueueIndex: Int = -1,
    audioSessionId: Int,
    visualizerEnabled: Boolean,
    visualizerOpacity: Float,
    coverSwipeEnabled: Boolean,
    beautifulLyricsBackground: Boolean,
    flowEffectMode: Int,
    isFavorite: Boolean,
    onDynamicCoverFailed: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleQueue: () -> Unit,
    onDismissQueue: () -> Unit,
    onLyricLineClick: (LyricLine) -> Unit,
    onLyricLineLongClick: (LyricLine) -> Unit,
    onSeekProgress: (Float) -> Unit,
    onCyclePlaybackMode: () -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onQueueSongClick: (Int) -> Unit,
    onRemoveQueueSong: (Int) -> Unit,
    onMoveQueueSong: (Int, Int) -> Unit,
    onAddQueueToPlaylist: () -> Unit,
    onClearQueue: () -> Unit,
    onArtist: () -> Unit,
    onDismiss: () -> Unit,
    interceptBack: Boolean = true,
    showBackButton: Boolean = true,
    forceLandscape: Boolean = true
) {
    if (!expanded) return

    ForceLandscapePlayerBars(onDismiss = onDismiss, interceptBack = interceptBack, forceLandscape = forceLandscape)
    if (layoutStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_WIDE) return
    if (layoutStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_COVER_CLOCK) {
        LandscapeClockPlayer(song, embeddedCover, palette, isPlaying,
            onPrevious, onPlayPause, onNext, onDismiss, showBackButton = showBackButton || forceLandscape,
            lyrics = lyrics, currentLyricIndex = currentLyricIndex, currentPosition = currentPosition,
            fontFamily = fontFamily, fontWeight = fontWeight, fontScale = fontScale)
        return
    }

    val dynamicCoverSongKey = song?.dynamicCoverResolutionKey().orEmpty()
    val useMusicVideoBackground =
        layoutStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO &&
            musicVideoEnabled
    // Resolve off the main thread (file scan + media probe) so opening the landscape player
    // doesn't jank, even for songs without a dynamic cover. Clear the previous source first so
    // switching songs cannot keep the old video attached while the next source is resolving.
    val coverSource = rememberPlayerDynamicCoverSource(
        if (useMusicVideoBackground) null else song, dynamicCoverEnabled, dynamicCoverCustomFolders, dynamicCoverFailedPath
    )
    val musicVideoSource by produceState<DynamicCoverSource?>(null,
        useMusicVideoBackground, dynamicCoverCustomFolders, musicVideoCustomFolders, dynamicCoverSongKey, dynamicCoverFailedPath
    ) {
        value = null
        value = if (!useMusicVideoBackground || song == null) null else withContext(Dispatchers.IO) {
            song.musicVideoSource(context, customRootPaths = dynamicCoverCustomFolders,
                musicVideoCustomFolders = musicVideoCustomFolders)?.takeUnless { it.failureKey == dynamicCoverFailedPath }
        }
    }
    // The portrait MV decoder is removed in the same frame this host appears. Wait until
    // that player has released its codec before opening another one, otherwise the new
    // surface fails and fullscreen shows only the lyric pane.
    var previousDecoderReleased by remember(dynamicCoverSongKey, useMusicVideoBackground) {
        mutableStateOf(!useMusicVideoBackground)
    }
    LaunchedEffect(dynamicCoverSongKey, useMusicVideoBackground) {
        if (!useMusicVideoBackground) {
            previousDecoderReleased = true
        } else {
            previousDecoderReleased = false
            withFrameNanos { }
            withFrameNanos { }
            previousDecoderReleased = true
        }
    }
    val landscapeDynamicCoverSource = when {
        useMusicVideoBackground && !previousDecoderReleased -> null
        useMusicVideoBackground -> musicVideoSource
        else -> coverSource
    }
    if (layoutStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_CLASSIC_SPLIT) {
        ClassicSplitLandscapePlayer(song, embeddedCover, paletteBitmap, beautifulLyricsBackground, landscapeDynamicCoverSource,
            isPlaying, currentPosition, palette, lyrics, currentLyricIndex,
            showTranslation, showPronunciation, showRuby, fontFamily, translationFontFamily, fontWeight, fontScale,
            secondaryFontScale, primaryTextSizeSp, secondaryTextSizeSp, isFavorite,
            onToggleFavorite, onLyricLineClick, onLyricLineLongClick,
            onPrevious, onPlayPause, onNext, onArtist, onDismiss, onDynamicCoverFailed)
        return
    }
    LandscapeCoverPlaybackOverlay(
        song = song,
        embeddedCover = embeddedCover,
        paletteBitmap = paletteBitmap,
        annotation = annotation,
        dynamicCoverSource = landscapeDynamicCoverSource?.takeIf { it.playbackOwnerKey == dynamicCoverSongKey },
        isPlaying = isPlaying,
        currentPosition = currentPosition,
        duration = duration,
        shuffleEnabled = shuffleEnabled,
        repeatMode = repeatMode,
        audioInfo = audioInfo,
        palette = palette,
        lyrics = lyrics,
        currentLyricIndex = currentLyricIndex,
        showTranslation = showTranslation,
        showPronunciation = showPronunciation,
        showRuby = showRuby,
        fontFamily = fontFamily,
        translationFontFamily = translationFontFamily,
        fontPath = fontPath,
        fontWeight = fontWeight,
        fontScale = fontScale,
        secondaryFontScale = secondaryFontScale,
        primaryTextSizeSp = primaryTextSizeSp,
        secondaryTextSizeSp = secondaryTextSizeSp,
        showTotalDuration = showTotalDuration,
        queueExpanded = queueExpanded,
        playlist = playlist,
        selectedQueueIndex = selectedQueueIndex,
        audioSessionId = audioSessionId,
        visualizerEnabled = visualizerEnabled,
        visualizerOpacity = visualizerOpacity,
        coverSwipeEnabled = coverSwipeEnabled,
        flowEffectMode = flowEffectMode,
        beautifulLyricsBackground = beautifulLyricsBackground,
        hideNeighborCoversInitially =
            layoutStyle == SettingsManager.PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO,
        onDynamicCoverFailed = onDynamicCoverFailed,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        onToggleQueue = onToggleQueue,
        onDismissQueue = onDismissQueue,
        onLyricLineClick = onLyricLineClick,
        onLyricLineLongClick = onLyricLineLongClick,
        onSeek = onSeekProgress,
        onCyclePlaybackMode = onCyclePlaybackMode,
        onPrevious = onPrevious,
        onSwipePrevious = onSwipePrevious,
        onPlayPause = {
            // The MV uses its own silent decoder. Pause it immediately rather than waiting
            // for the audio state to propagate through the player view model. The source can
            // still be resolving when lyrics are double-tapped, so use the stable song owner.
            if (useMusicVideoBackground) {
                // `isPlaying` is false while buffering/crossfading. The audio controller toggles
                // from playWhenReady, so use the same projected target for the silent MV decoder.
                MusicVideoPlaybackBridge.setPlaying(dynamicCoverSongKey, !playWhenReady)
            }
            onPlayPause()
        },
        onNext = onNext,
        onQueueSongClick = onQueueSongClick,
        onRemoveQueueSong = onRemoveQueueSong,
        onMoveQueueSong = onMoveQueueSong,
        onAddQueueToPlaylist = onAddQueueToPlaylist,
        onClearQueue = onClearQueue,
        onArtist = onArtist,
        onDismiss = onDismiss,
        showBackButton = showBackButton,
        modifier = Modifier.fillMaxSize()
    )
}
