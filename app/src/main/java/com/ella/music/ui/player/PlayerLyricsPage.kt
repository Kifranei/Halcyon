package com.ella.music.ui.player

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.ui.components.EllaCenteredLoadingIndicator
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.abs

// A warm lyric load resolves from the in-memory caches within a frame or two (#866). Waiting
// briefly before drawing the centered spinner keeps that common path from flashing a full-screen
// loading indicator on every song change; only a genuinely slow cold-cache load shows it.
private const val LYRICS_LOADING_INDICATOR_DELAY_MS = 260L

@Composable
internal fun LyricsPlayerPage(
    song: Song?,
    embeddedCover: Bitmap?,
    paletteBitmap: Bitmap?,
    annotation: String,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean,
    currentLyricIndex: Int,
    currentPosition: Long,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    showRuby: Boolean = true,
    songHasRuby: Boolean = false,
    keepScreenOn: Boolean,
    appleMusicWordLiftEnabled: Boolean,
    lyricFormatAvailability: MusicRepository.LyricFormatAvailability,
    preferTtmlLyrics: Boolean?,
    lyricSourceMode: Int,
    layoutProfile: PlayerLyricLayoutProfile,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily? = fontFamily,
    fontPath: String,
    fontWeight: FontWeight,
    italic: Boolean,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    perspectiveEffect: Boolean,
    perspectiveYAngle: Int,
    lyricTextAlign: Int,
    palette: PlayerPalette,
    flowEffectMode: Int,
    currentPositionMs: Long,
    isPlaying: Boolean,
    isPaused: Boolean = !isPlaying,
    playerBackgroundEnabled: Boolean,
    playerBackgroundUri: String,
    playerBackgroundOpacity: Float,
    playerBackgroundDim: Float,
    beautifulLyricsBackground: Boolean,
    dynamicFlowEnabled: Boolean,
    isFavorite: Boolean,
    audioSessionId: Int,
    visualizerEnabled: Boolean,
    visualizerOpacity: Float,
    onLineClick: (LyricLine) -> Unit,
    onLineDoubleClick: () -> Unit,
    onLineLongClick: (LyricLine) -> Unit,
    /** #727: opening blank-lyric scrubs preview through the seek bar and commit on release. */
    onOpeningLyricPreview: ((Long?) -> Unit)? = null,
    onOpeningLyricCommit: ((Long) -> Unit)? = null,
    onDismissLyrics: () -> Unit,
    onTogglePronunciation: () -> Unit,
    onToggleTranslation: () -> Unit,
    onToggleRuby: (() -> Unit)? = null,
    onToggleKeepScreenOn: () -> Unit,
    onTogglePerspectiveEffect: () -> Unit,
    onPerspectiveYAngle: (Int) -> Unit,
    onToggleFavorite: () -> Unit,
    onFontScale: (Float) -> Unit,
    onSecondaryFontScale: (Float) -> Unit,
    onLyricSourceMode: (Int) -> Unit,
    onLyricFormatPreference: (Boolean) -> Unit,
    onArtist: () -> Unit,
    onOpenAlbum: () -> Unit = {},
    onPrimaryTextSize: (Float) -> Unit,
    onSecondaryTextSize: (Float) -> Unit,
    enableSwipeDismiss: Boolean,
    backEnabled: Boolean = true,
    pageVisible: Boolean = true,
    useBlurBackground: Boolean,
    drawBackground: Boolean = true,
    modifier: Modifier = Modifier
) {
    var lyricMenuExpanded by remember { mutableStateOf(false) }
    var dismissDragX by remember { mutableFloatStateOf(0f) }
    // Visible spinner lags the loading flag so cached lyrics (the common case) never flash it;
    // a slow cold-cache load still shows it once the short delay has passed (#866).
    var showLoadingIndicator by remember { mutableStateOf(false) }
    LaunchedEffect(lyricsLoading) {
        if (lyricsLoading) {
            delay(LYRICS_LOADING_INDICATOR_DELAY_MS)
            showLoadingIndicator = true
        } else {
            showLoadingIndicator = false
        }
    }
    val activeAgentLabel = remember(lyrics, currentPosition) {
        lyrics.activeTtmlAgentLabel(currentPosition)
    }
    // #781 当前行歌词位置: user-tunable focus anchor stored in ten-thousandths of the viewport.
    val lyricFocusContext = LocalContext.current
    val lyricFocusPosition by remember(lyricFocusContext) {
        SettingsManager.getInstance(lyricFocusContext).playerLyricFocusPosition
    }.collectAsState(
        initial = LocalAppleMusicLyricsViewPreferences.current?.focusPosition
            ?: SettingsManager.DEFAULT_PLAYER_LYRIC_FOCUS_POSITION
    )
    val lyricFocusRatio = lyricFocusPosition / 10_000f

    val swipeDismissModifier = if (enableSwipeDismiss) {
        Modifier.pointerInput(onDismissLyrics) {
            detectDragGestures(
                onDragStart = { dismissDragX = 0f },
                onDrag = { change, dragAmount ->
                    if (abs(dragAmount.x) > abs(dragAmount.y)) {
                        dismissDragX += dragAmount.x
                        change.consume()
                    }
                },
                onDragCancel = { dismissDragX = 0f },
                onDragEnd = {
                    if (dismissDragX > 96.dp.toPx()) {
                        onDismissLyrics()
                    }
                    dismissDragX = 0f
                }
            )
        }
    } else {
        Modifier
    }

    BackHandler(enabled = backEnabled, onBack = onDismissLyrics)

    Box(modifier = modifier.then(swipeDismissModifier)) {
        val useCustomPlayerBackground = playerBackgroundEnabled && playerBackgroundUri.isNotBlank() && !useBlurBackground
        if (drawBackground) {
            SharedPlayerPageBackground(
                song = song,
                embeddedCover = embeddedCover,
                paletteBitmap = paletteBitmap,
                palette = palette,
                currentPositionMs = currentPositionMs,
                isPlaying = isPlaying,
                playerBackgroundEnabled = playerBackgroundEnabled,
                playerBackgroundUri = playerBackgroundUri,
                playerBackgroundOpacity = playerBackgroundOpacity,
                playerBackgroundDim = playerBackgroundDim,
                beautifulLyricsBackground = beautifulLyricsBackground,
                dynamicFlowEnabled = dynamicFlowEnabled,
                useBlurBackground = useBlurBackground,
                modifier = Modifier.fillMaxSize()
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 28.dp)
        ) {
            LyricsPlayerHeader(
                song = song,
                embeddedCover = embeddedCover,
                annotation = annotation,
                activeSinger = activeAgentLabel,
                isFavorite = isFavorite,
                onDismissLyrics = onDismissLyrics,
                onArtist = onArtist,
                onOpenAlbum = onOpenAlbum,
                onToggleFavorite = onToggleFavorite,
                onShowMenu = { lyricMenuExpanded = true },
                fontFamily = fontFamily,
                modifier = Modifier.padding(top = 28.dp)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
            ) {
                when {
                    lyricsLoading -> {
                        // The background stays on its own while the short delay runs; nothing is
                        // drawn over it until we know the load is actually slow.
                        if (showLoadingIndicator) {
                            EllaCenteredLoadingIndicator(modifier = Modifier.fillMaxSize())
                        }
                    }
                    lyrics.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.player_no_lyrics),
                            color = palette.onBackground.copy(alpha = 0.54f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = fontFamily,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    else -> {
                        AppleMusicLyricsView(
                            lyrics = lyrics,
                            currentIndex = currentLyricIndex,
                            currentPositionMs = currentPositionMs,
                            isPlaying = isPlaying,
                            isPaused = isPaused,
                            pageVisible = pageVisible,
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
                            perspectiveEffectEnabled = perspectiveEffect,
                            perspectiveYAngle = perspectiveYAngle,
                            contentColor = palette.onBackground,
                            wordLiftEnabled = appleMusicWordLiftEnabled,
                            onLineClick = onLineClick,
                            onLineDoubleClick = onLineDoubleClick,
                            onLineLongClick = onLineLongClick,
                            onOpeningLyricPreview = onOpeningLyricPreview,
                            onOpeningLyricCommit = onOpeningLyricCommit,
                            nonCurrentLineBlurEnabled = true,
                            topContentPadding = 72.dp,
                            bottomContentPadding = 72.dp,
                            useFocusLeadingPadding = false,
                            focusOffsetRatio = resolveLyricPageFocusOffsetRatio(lyricFocusRatio),
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        LyricsPlayerMenuSheet(
            show = lyricMenuExpanded,
            showPronunciation = showPronunciation,
            showTranslation = showTranslation,
            showRuby = showRuby,
            songHasRuby = songHasRuby,
            keepScreenOn = keepScreenOn,
            perspectiveEffect = perspectiveEffect,
            perspectiveYAngle = perspectiveYAngle,
            lyricFormatAvailability = lyricFormatAvailability,
            preferTtmlLyrics = preferTtmlLyrics,
            lyricSourceMode = lyricSourceMode,
            layoutProfile = layoutProfile,
            fontScale = fontScale,
            secondaryFontScale = secondaryFontScale,
            primaryTextSizeSp = primaryTextSizeSp,
            secondaryTextSizeSp = secondaryTextSizeSp,
            onDismiss = { lyricMenuExpanded = false },
            onTogglePronunciation = {
                onTogglePronunciation()
            },
            onToggleRuby = onToggleRuby,
            onToggleTranslation = {
                onToggleTranslation()
            },
            onToggleKeepScreenOn = {
                lyricMenuExpanded = false
                onToggleKeepScreenOn()
            },
            onTogglePerspectiveEffect = {
                onTogglePerspectiveEffect()
            },
            onPerspectiveYAngle = onPerspectiveYAngle,
            onLyricSourceMode = { mode ->
                lyricMenuExpanded = false
                onLyricSourceMode(mode)
            },
            onLyricFormatPreference = { preferTtml ->
                lyricMenuExpanded = false
                onLyricFormatPreference(preferTtml)
            },
            onFontScale = onFontScale,
            onSecondaryFontScale = onSecondaryFontScale,
            onPrimaryTextSize = onPrimaryTextSize,
            onSecondaryTextSize = onSecondaryTextSize,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun List<LyricLine>.activeTtmlAgentLabel(positionMs: Long): String? {
    val names = asSequence()
        .filter { line ->
            line.isTtml &&
                !line.agentName.isNullOrBlank() &&
                positionMs >= line.timeMs &&
                positionMs < (line.endMs ?: (line.timeMs + 3_500L))
        }
        .mapNotNull { it.agentName?.trim()?.takeIf(String::isNotBlank) }
        .distinct()
        .take(3)
        .toList()
    if (names.isEmpty()) return null
    return names.joinToString("/")
}
