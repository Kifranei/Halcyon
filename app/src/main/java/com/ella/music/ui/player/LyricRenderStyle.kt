package com.ella.music.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.ella.music.data.SettingsManager

/**
 * Top-level resolved style snapshot passed down to leaf lyric rows so they never subscribe to
 * DataStore directly or diverge on wide/compact layout profile detection.
 */
internal data class LyricRenderStyle(
    val layoutProfile: PlayerLyricLayoutProfile = PlayerLyricLayoutProfile.Compact,
    val primarySizeSp: Float = 24f,
    val backgroundSizeSp: Float = 16f,
    val secondarySizeSp: Float = 14f,
    val rubyScale: Float = 0.40f,
    val fontScale: Float = 1f,
    val secondaryFontScale: Float = 1f,
    val pronunciationAligned: Boolean = false,
    val pronunciationBelow: Boolean = false,
    val fauxWordTimingEnabled: Boolean = false,
    val wordSeekEnabled: Boolean = false,
    val showRuby: Boolean = true,
    val showPronunciation: Boolean = true,
    val showTranslation: Boolean = true,
    val wordLiftEnabled: Boolean = true,
    val sustainMotionEnabled: Boolean = true,
    val sustainThresholdMs: Int = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS,
    val unsungWordAlpha: Float? = null,
    val untimedLineAlpha: Float = 1f,
    val inactiveOpacityBase: Float = 0.24f,
    val rainbowEnabled: Boolean = false,
    val hdrHighlightEnabled: Boolean = false,
    val sharedUnsungOpacity: Int = 36
)

/**
 * Pure helper matching [SettingsLyrics]'s layout profile selection so 800x400 dp landscape and
 * foldable/tablet configurations always resolve the exact same background text size as Settings.
 */
internal fun resolveBackgroundTextSizeSp(
    layoutProfile: PlayerLyricLayoutProfile,
    compactBackgroundSizeSp: Int,
    wideBackgroundSizeSp: Int,
    fontScale: Float
): Float {
    val rawSp = when (layoutProfile) {
        PlayerLyricLayoutProfile.Wide -> wideBackgroundSizeSp
        PlayerLyricLayoutProfile.Compact -> compactBackgroundSizeSp
    }
    return rawSp * fontScale
}

internal fun resolveBackgroundTextSizeSp(
    screenWidthDp: Int,
    screenHeightDp: Int,
    smallestScreenWidthDp: Int,
    compactBackgroundSizeSp: Int,
    wideBackgroundSizeSp: Int,
    fontScale: Float
): Float = resolveBackgroundTextSizeSp(
    layoutProfile = resolvePlayerLyricLayoutProfile(
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        smallestScreenWidthDp = smallestScreenWidthDp
    ),
    compactBackgroundSizeSp = compactBackgroundSizeSp,
    wideBackgroundSizeSp = wideBackgroundSizeSp,
    fontScale = fontScale
)

internal data class LyricVisualStylePreferences(
    val rainbowEnabled: Boolean = false,
    val hdrHighlightEnabled: Boolean = false,
    val sharedUnsungOpacity: Int = 36
)

/**
 * Resolves shared visual lyric preferences (rainbow, HDR highlight, shared unsung opacity) from
 * [LocalAppleMusicLyricsViewPreferences] when resident, falling back to [SettingsManager] for
 * standalone windows such as classic desktop lyrics and landscape clock.
 */
@Composable
internal fun rememberLyricVisualStylePreferences(): LyricVisualStylePreferences {
    val resident = LocalAppleMusicLyricsViewPreferences.current
    if (resident != null) {
        return LyricVisualStylePreferences(
            rainbowEnabled = resident.rainbowEnabled,
            hdrHighlightEnabled = resident.hdrHighlightEnabled,
            sharedUnsungOpacity = resident.sharedUnsungOpacity
        )
    }
    val context = LocalContext.current
    val settings = remember(context) { SettingsManager.getInstance(context) }
    val rainbowEnabled by remember(settings) { settings.lyricRainbowEnabled }
        .collectAsState(initial = false)
    val hdrHighlightEnabled by remember(settings) { settings.lyricHdrHighlightEnabled }
        .collectAsState(initial = false)
    val sharedUnsungOpacity by remember(settings) { settings.lyricUnsungOpacity }
        .collectAsState(initial = 36)
    return remember(rainbowEnabled, hdrHighlightEnabled, sharedUnsungOpacity) {
        LyricVisualStylePreferences(
            rainbowEnabled = rainbowEnabled,
            hdrHighlightEnabled = hdrHighlightEnabled,
            sharedUnsungOpacity = sharedUnsungOpacity
        )
    }
}

@Composable
internal fun rememberResolvedBackgroundTextSizeSp(
    fontScale: Float,
    fallbackSecondarySp: Float
): Float {
    val configuration = LocalConfiguration.current
    val resident = LocalAppleMusicLyricsViewPreferences.current
    val profile = resolvePlayerLyricLayoutProfile(
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
        smallestScreenWidthDp = configuration.smallestScreenWidthDp
    )
    if (resident != null) {
        return resolveBackgroundTextSizeSp(
            layoutProfile = profile,
            compactBackgroundSizeSp = resident.compactBackgroundTextSizeSp,
            wideBackgroundSizeSp = resident.wideBackgroundTextSizeSp,
            fontScale = fontScale
        )
    }
    val context = LocalContext.current
    val rawSp by remember(context, profile) {
        val settings = SettingsManager.getInstance(context)
        if (profile == PlayerLyricLayoutProfile.Wide) {
            settings.lyricWideBackgroundTextSize
        } else {
            settings.lyricCompactBackgroundTextSize
        }
    }.collectAsState(initial = fallbackSecondarySp.toInt())
    return rawSp * fontScale
}
