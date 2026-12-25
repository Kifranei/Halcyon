package com.ella.music.ui.poster

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.ui.player.LocalKaraokeRainbowOverride
import com.ella.music.ui.player.hasMiniLyric
import com.ella.music.ui.poster.lyric.core.PosterLyricConfig
import com.ella.music.ui.poster.lyric.core.rememberPosterLyricState
import com.ella.music.ui.poster.lyric.scenes.ClockLyricScene
import com.ella.music.ui.poster.lyric.scenes.ColorFieldLyricScene
import com.ella.music.ui.poster.lyric.scenes.FlowLyricScene
import com.ella.music.ui.poster.lyric.scenes.GlowLyricScene
import com.ella.music.ui.poster.lyric.scenes.OrbitLyricScene
import com.ella.music.ui.poster.lyric.scenes.SonnetLyricScene

internal enum class PosterLyricStyle(val titleRes: Int) {
    Orbit(R.string.poster_lyric_orbit),
    Clock(R.string.poster_lyric_clock),
    ColorField(R.string.poster_lyric_color),
    Glow(R.string.poster_lyric_glow),
    Sonnet(R.string.poster_lyric_sonnet),
    Flow(R.string.poster_lyric_flow);

    companion object {
        fun fromSetting(value: Int) = entries.getOrElse(value) { Orbit }
    }
}

/** A local visual clock; pausing or leaving the theater suspends the frame loop. */
@Composable
internal fun rememberPosterSceneTime(playing: Boolean): State<Float> {
    val elapsed = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var previous = 0L
        while (true) {
            val frame = withFrameNanos { it }
            if (previous != 0L) elapsed.floatValue = (elapsed.floatValue + (frame - previous) / 1_000_000_000f) % 3600f
            previous = frame
        }
    }
    return elapsed
}

/** Original native compositions following the reference layouts. */
@Composable
internal fun PosterLyricScene(
    style: PosterLyricStyle,
    lyrics: List<LyricLine>,
    currentIndex: Int,
    position: State<Long>,
    time: State<Float>,
    fallbackTitle: String,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    fontFamily: FontFamily? = null,
    translationFontFamily: FontFamily? = fontFamily,
    fontWeight: FontWeight = FontWeight.ExtraBold,
    fontScale: Float = 1f,
    wordLiftEnabled: Boolean = true,
    showRuby: Boolean = true,
    pronunciationAligned: Boolean = false,
    pronunciationBelow: Boolean = false,
    fauxWordTimingEnabled: Boolean = false,
    lineEndHoldMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS,
    modifier: Modifier = Modifier
) {
    val config = PosterLyricConfig(
        showTranslation = showTranslation,
        showPronunciation = showPronunciation,
        showRuby = showRuby,
        pronunciationAligned = pronunciationAligned,
        pronunciationBelow = pronunciationBelow,
        fauxWordTimingEnabled = fauxWordTimingEnabled,
        wordLiftEnabled = wordLiftEnabled,
        lineEndHoldMs = lineEndHoldMs,
        fontFamily = fontFamily,
        translationFontFamily = translationFontFamily,
        fontWeight = fontWeight,
        fontScale = fontScale
    )
    PosterLyricScene(
        style = style,
        lyrics = lyrics,
        fallbackIndex = currentIndex,
        position = position,
        time = time,
        fallbackTitle = fallbackTitle,
        config = config,
        modifier = modifier
    )
}

@Composable
internal fun PosterLyricScene(
    style: PosterLyricStyle,
    lyrics: List<LyricLine>,
    fallbackIndex: Int,
    position: State<Long>,
    time: State<Float>,
    fallbackTitle: String,
    config: PosterLyricConfig,
    modifier: Modifier = Modifier
) {
    val safeIndex = fallbackIndex.takeIf { it in lyrics.indices }
        ?: lyrics.indexOfFirst { it.hasMiniLyric() }
    val state = rememberPosterLyricState(
        lyrics = lyrics,
        fallbackIndex = safeIndex,
        position = position,
        ambientSeconds = time,
        lineEndHoldMs = config.lineEndHoldMs
    )
    CompositionLocalProvider(LocalKaraokeRainbowOverride provides false) {
        Box(
            modifier
                .fillMaxSize()
                .clipToBounds()
                .background(Color(0xFF07080C))
                .testTag("lyric-scene-${style.name}")
        ) {
            when (style) {
                PosterLyricStyle.Orbit -> OrbitLyricScene(state, config, fallbackTitle, Modifier.fillMaxSize())
                PosterLyricStyle.Clock -> ClockLyricScene(state, config, fallbackTitle, Modifier.fillMaxSize())
                PosterLyricStyle.ColorField -> ColorFieldLyricScene(state, config, fallbackTitle, Modifier.fillMaxSize())
                PosterLyricStyle.Glow -> GlowLyricScene(state, config, fallbackTitle, Modifier.fillMaxSize())
                PosterLyricStyle.Sonnet -> SonnetLyricScene(state, config, fallbackTitle, Modifier.fillMaxSize())
                PosterLyricStyle.Flow -> FlowLyricScene(state, config, fallbackTitle, Modifier.fillMaxSize())
            }
        }
    }
}
