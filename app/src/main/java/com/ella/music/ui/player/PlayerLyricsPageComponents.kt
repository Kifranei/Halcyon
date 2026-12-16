package com.ella.music.ui.player

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.ui.components.EllaMiuixBottomSheet
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import com.ella.music.ui.components.GlassChevronBackwardIcon
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun LyricsPlayerHeader(
    song: Song?,
    embeddedCover: Bitmap?,
    annotation: String,
    activeSinger: String?,
    isFavorite: Boolean,
    onDismissLyrics: () -> Unit,
    onArtist: () -> Unit,
    onOpenAlbum: (() -> Unit)? = null,
    onToggleFavorite: () -> Unit,
    onShowMenu: () -> Unit,
    fontFamily: FontFamily? = null,
    modifier: Modifier = Modifier,
    coverModifier: Modifier = Modifier,
    artworkPainter: Painter? = null,
    useAppleIcons: Boolean = false
) {
    // The lyrics header sits outside the player gesture host, so the switches are read here
    // directly instead of relying on LocalPlayerQuickGestures (#755).
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val showFavorite by settingsManager.playerShowFavoriteButton.collectAsState(initial = true)
    val titleMarquee by settingsManager.playerTitleMarquee.collectAsState(initial = true)
    val subtitleMarquee by settingsManager.playerSubtitleMarquee.collectAsState(initial = true)
    val titleOpensAlbum by settingsManager.playerTitleOpensAlbum.collectAsState(initial = false)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArtView(
            song = song,
            embeddedCover = embeddedCover,
            artworkPainter = artworkPainter,
            cornerRadius = 12.dp,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(56.dp)
                .then(coverModifier)
                .clickable(onClick = onDismissLyrics)
        )
        Spacer(modifier = Modifier.width(12.dp))
        PlayerSongMetaText(
            song = song,
            annotation = annotation,
            titleFontSize = 22.sp,
            artistFontSize = 14.sp,
            artistAlpha = 0.72f,
            showArtistWithAnnotation = true,
            artistOverride = activeSinger,
            artistIconRes = activeSinger?.takeIf { it.isNotBlank() }?.let { R.drawable.ic_ttml_singer },
            contentColor = LocalPlayerContentColor.current,
            fontFamily = fontFamily,
            onArtistClick = onArtist,
            onTitleClick = if (titleOpensAlbum) onOpenAlbum else null,
            titleMarqueeEnabled = titleMarquee,
            artistMarqueeEnabled = subtitleMarquee,
            modifier = Modifier
                .weight(1f)
                .widthIn(max = if (showFavorite) 230.dp else androidx.compose.ui.unit.Dp.Unspecified)
        )
        Spacer(modifier = Modifier.width(20.dp))
        if (showFavorite) {
            PlayerHeaderAction(
                kind = PlayerHeaderActionKind.Favorite,
                selected = isFavorite,
                useAppleIcons = useAppleIcons,
                onClick = onToggleFavorite
            )
        }
        PlayerHeaderAction(
            kind = PlayerHeaderActionKind.More,
            useAppleIcons = useAppleIcons,
            onClick = onShowMenu
        )
    }
}

@Composable
internal fun LyricsPlayerMenuSheet(
    show: Boolean,
    showPronunciation: Boolean,
    showTranslation: Boolean,
    showRuby: Boolean = true,
    songHasRuby: Boolean = false,
    keepScreenOn: Boolean,
    perspectiveEffect: Boolean,
    perspectiveYAngle: Int,
    lyricFormatAvailability: MusicRepository.LyricFormatAvailability,
    preferTtmlLyrics: Boolean?,
    lyricSourceMode: Int,
    layoutProfile: PlayerLyricLayoutProfile,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    onDismiss: () -> Unit,
    onTogglePronunciation: () -> Unit,
    onToggleTranslation: () -> Unit,
    onToggleRuby: (() -> Unit)? = null,
    onToggleKeepScreenOn: () -> Unit,
    onTogglePerspectiveEffect: () -> Unit,
    onPerspectiveYAngle: (Int) -> Unit,
    onLyricSourceMode: (Int) -> Unit,
    onLyricFormatPreference: (Boolean) -> Unit,
    onFontScale: (Float) -> Unit,
    onSecondaryFontScale: (Float) -> Unit,
    onPrimaryTextSize: (Float) -> Unit,
    onSecondaryTextSize: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!show) return
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val lyricNonCurrentBlurPercent by settingsManager.lyricNonCurrentBlurPercent.collectAsState(initial = 70)
    var page by remember(show) { mutableStateOf(LyricsPlayerMenuPage.Main) }
    LaunchedEffect(show) {
        if (show) page = LyricsPlayerMenuPage.Main
    }
    EllaMiuixBottomSheet(
        show = true,
        enableNestedScroll = false,
        title = if (page == LyricsPlayerMenuPage.Style) {
            stringResource(R.string.player_lyric_style_settings)
        } else {
            stringResource(R.string.player_lyrics_display)
        },
        startAction = if (page == LyricsPlayerMenuPage.Style) {
            {
                IconButton(onClick = { page = LyricsPlayerMenuPage.Main }) {
                    Icon(
                        imageVector = GlassChevronBackwardIcon,
                        contentDescription = stringResource(R.string.common_back),
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        } else null,
        onDismissRequest = onDismiss
    ) {
        when (page) {
            LyricsPlayerMenuPage.Main -> {
                LyricActionMenu(
                    showPronunciation = showPronunciation,
                    showTranslation = showTranslation,
                    showRuby = showRuby,
                    songHasRuby = songHasRuby,
                    keepScreenOn = keepScreenOn,
                    lyricFormatAvailability = lyricFormatAvailability,
                    preferTtmlLyrics = preferTtmlLyrics,
                    lyricSourceMode = lyricSourceMode,
                    layoutProfile = layoutProfile,
                    fontScale = fontScale,
                    secondaryFontScale = secondaryFontScale,
                    primaryTextSizeSp = primaryTextSizeSp,
                    secondaryTextSizeSp = secondaryTextSizeSp,
                    perspectiveEffect = perspectiveEffect,
                    perspectiveYAngle = perspectiveYAngle,
                    showPerspectiveToggle = true,
                    onTogglePronunciation = onTogglePronunciation,
                    onToggleTranslation = onToggleTranslation,
                    onToggleRuby = onToggleRuby,
                    onToggleKeepScreenOn = onToggleKeepScreenOn,
                    onTogglePerspectiveEffect = onTogglePerspectiveEffect,
                    onPerspectiveYAngle = onPerspectiveYAngle,
                    onLyricSourceMode = onLyricSourceMode,
                    onLyricFormatPreference = onLyricFormatPreference,
                    onFontScale = onFontScale,
                    onSecondaryFontScale = onSecondaryFontScale,
                    onPrimaryTextSize = onPrimaryTextSize,
                    onSecondaryTextSize = onSecondaryTextSize,
                    onStyleSettings = { page = LyricsPlayerMenuPage.Style },
                    modifier = modifier
                )
            }
            LyricsPlayerMenuPage.Style -> {
                LyricStyleSettingsContent(
                    layoutProfile = layoutProfile,
                    fontScale = fontScale,
                    secondaryFontScale = secondaryFontScale,
                    primaryTextSizeSp = primaryTextSizeSp,
                    secondaryTextSizeSp = secondaryTextSizeSp,
                    perspectiveEffect = perspectiveEffect,
                    perspectiveYAngle = perspectiveYAngle,
                    onPerspectiveYAngle = onPerspectiveYAngle,
                    onFontScale = onFontScale,
                    onSecondaryFontScale = onSecondaryFontScale,
                    onPrimaryTextSize = onPrimaryTextSize,
                    onSecondaryTextSize = onSecondaryTextSize,
                    onBack = { page = LyricsPlayerMenuPage.Main },
                    initialBlurPercent = lyricNonCurrentBlurPercent,
                    showSheetHeader = false,
                    applyScrollableContainer = true,
                    modifier = modifier
                )
            }
        }
    }
}

private enum class LyricsPlayerMenuPage {
    Main,
    Style
}
