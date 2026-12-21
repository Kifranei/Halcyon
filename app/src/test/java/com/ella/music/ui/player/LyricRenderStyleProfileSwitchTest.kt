package com.ella.music.ui.player

import android.app.Application
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.toTimedTextParts
import com.ella.music.player.LyricRenderMetrics
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w800dp-h400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricRenderStyleProfileSwitchTest {
    @get:Rule
    val compose = androidx.compose.ui.test.junit4.v2.createComposeRule()

    private fun testPreferences(
        compactSp: Int = 22,
        wideSp: Int = 40,
        rainbowEnabled: Boolean = false,
        hdrHighlightEnabled: Boolean = false,
        sharedUnsungOpacity: Int = 36
    ) = AppleMusicLyricsViewPreferences(
        sustainMotion = true,
        pronunciationBelow = false,
        nonCurrentLineBlurPercent = 0,
        pauseCurrentOnly = true,
        dimmedOpacityTenths = 240,
        focusPosition = SettingsManager.DEFAULT_PLAYER_LYRIC_FOCUS_POSITION,
        blockAlign = SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_TOP,
        unsungOpacityTenths = 360,
        unsungOpacityCustomized = false,
        fauxWordTiming = false,
        pronunciationWordAligned = false,
        compactBackgroundTextSizeSp = compactSp,
        wideBackgroundTextSizeSp = wideSp,
        rainbowEnabled = rainbowEnabled,
        hdrHighlightEnabled = hdrHighlightEnabled,
        sharedUnsungOpacity = sharedUnsungOpacity
    )

    @Test
    fun backgroundTextSizeSwitchesBidirectionallyAcross840dpWithoutRecreate() {
        val configState = mutableStateOf(
            Configuration().apply {
                screenWidthDp = 800
                screenHeightDp = 400
                smallestScreenWidthDp = 400
                fontScale = 1f
            }
        )
        var resolvedSize = -1f
        compose.setContent {
            CompositionLocalProvider(
                LocalConfiguration provides configState.value,
                LocalAppleMusicLyricsViewPreferences provides testPreferences(compactSp = 22, wideSp = 40)
            ) {
                resolvedSize = rememberResolvedBackgroundTextSizeSp(
                    fontScale = 1f,
                    fallbackSecondarySp = 16f
                )
            }
        }
        compose.waitForIdle()
        assertEquals(22f, resolvedSize, 0.01f)

        compose.runOnIdle {
            configState.value = Configuration(configState.value).apply { screenWidthDp = 880 }
        }
        compose.waitForIdle()
        assertEquals(40f, resolvedSize, 0.01f)

        compose.runOnIdle {
            configState.value = Configuration(configState.value).apply { screenWidthDp = 800 }
        }
        compose.waitForIdle()
        assertEquals(22f, resolvedSize, 0.01f)
    }

    @Test
    fun appleMusicLyricsViewHasZeroRecompositionMeasurementAndTrajectoryChurnDuringSteadyFrames() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                endMs = 4_000L,
                text = "夜空に咲いた花火",
                parts = listOf(
                    LyricWord("夜空に", 1_000L, 2_000L),
                    LyricWord("咲いた", 2_000L, 3_000L),
                    LyricWord("花火", 3_000L, 4_000L)
                ).toTimedTextParts(),
                hasExplicitWordTiming = true
            ),
            LyricLine(
                timeMs = 5_000L,
                endMs = 8_000L,
                text = "静かに消えてゆく",
                parts = listOf(
                    LyricWord("静かに", 5_000L, 6_000L),
                    LyricWord("消えて", 6_000L, 7_000L),
                    LyricWord("ゆく", 7_000L, 8_000L)
                ).toTimedTextParts(),
                hasExplicitWordTiming = true
            )
        )
        val positionState = mutableLongStateOf(1_200L)
        compose.setContent {
            CompositionLocalProvider(
                LocalAppleMusicLyricsViewPreferences provides testPreferences()
            ) {
                Box(Modifier.size(400.dp, 600.dp)) {
                    AppleMusicLyricsView(
                        lyrics = lines,
                        currentIndex = 0,
                        currentPositionMs = positionState.longValue,
                        isPlaying = true,
                        isPaused = false,
                        pageVisible = true,
                        showTranslation = false,
                        showPronunciation = false,
                        fontFamily = FontFamily.SansSerif,
                        translationFontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontScale = 1f,
                        secondaryFontScale = 1f,
                        lyricTextAlign = SettingsManager.PLAYER_LYRIC_ALIGN_LEFT,
                        primaryTextSizeSp = 28f,
                        secondaryTextSizeSp = 18f,
                        contentColor = Color.White,
                        onLineClick = {},
                        onLineLongClick = {},
                        wordLiftEnabled = false
                    )
                }
            }
        }
        compose.waitForIdle()
        val baseCompositions = LyricRenderMetrics.compositions
        val baseMeasurements = LyricRenderMetrics.measurements
        val baseTrajectories = LyricRenderMetrics.trajectories

        for (ms in listOf(1_400L, 1_800L, 2_200L, 2_600L, 3_000L)) {
            compose.runOnIdle { positionState.longValue = ms }
            compose.waitForIdle()
        }

        assertEquals("Steady-frame playback must not recompose lyric rows", baseCompositions, LyricRenderMetrics.compositions)
        assertEquals("Steady-frame playback must not re-measure text runs", baseMeasurements, LyricRenderMetrics.measurements)
        assertEquals("Steady-frame playback must not rebuild sweep trajectories", baseTrajectories, LyricRenderMetrics.trajectories)
    }

    @Test
    fun singleLyricLineReadsVisualStylePreferencesWhilePosterDisablesRainbowAndDesktopKeepsAlpha() {
        val sample = LyricLine(
            timeMs = 1_000L,
            endMs = 4_000L,
            text = "夜空に咲いた花火",
            parts = listOf(
                LyricWord("夜空に", 1_000L, 2_000L),
                LyricWord("咲いた", 2_000L, 3_000L),
                LyricWord("花火", 3_000L, 4_000L)
            ).toTimedTextParts(),
            hasExplicitWordTiming = true
        )
        var resolvedStyle: LyricVisualStylePreferences? = null
        val rainbowOverride = mutableStateOf<Boolean?>(null)
        val unsungAlphaState = mutableStateOf<Float?>(null)
        compose.setContent {
            CompositionLocalProvider(
                LocalAppleMusicLyricsViewPreferences provides testPreferences(
                    rainbowEnabled = true,
                    hdrHighlightEnabled = true,
                    sharedUnsungOpacity = 70
                ),
                LocalKaraokeRainbowOverride provides rainbowOverride.value
            ) {
                resolvedStyle = rememberLyricVisualStylePreferences()
                Box(
                    Modifier
                        .size(360.dp, 120.dp)
                        .background(Color.Black)
                        .testTag("single_line")
                ) {
                    AppleMusicSingleLyricLine(
                        line = sample,
                        currentPositionMs = 2_800L,
                        showTranslation = false,
                        showPronunciation = false,
                        fontFamily = FontFamily.SansSerif,
                        translationFontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontScale = 1f,
                        secondaryFontScale = 1f,
                        lyricTextAlign = SettingsManager.PLAYER_LYRIC_ALIGN_LEFT,
                        primaryTextSizeSp = 28f,
                        secondaryTextSizeSp = 18f,
                        contentColor = Color.White,
                        wordLiftEnabled = false,
                        singleLine = false,
                        unsungAlpha = unsungAlphaState.value
                    )
                }
            }
        }
        compose.waitForIdle()
        assertEquals(
            LyricVisualStylePreferences(rainbowEnabled = true, hdrHighlightEnabled = true, sharedUnsungOpacity = 70),
            resolvedStyle
        )
        val hasRainbowPixels = hasChromaticPixels(compose.onNodeWithTag("single_line").captureToImage().toPixelMap())
        assertTrue("AppleMusicSingleLyricLine must render chromatic pixels when rainbowEnabled=true", hasRainbowPixels)

        // Poster explicitly disables rainbow via LocalKaraokeRainbowOverride(false).
        compose.runOnIdle { rainbowOverride.value = false }
        compose.waitForIdle()
        val posterHasRainbow = hasChromaticPixels(compose.onNodeWithTag("single_line").captureToImage().toPixelMap())
        assertFalse("Poster override must disable rainbow even when preference is true", posterHasRainbow)

        // Desktop explicit unsungAlpha still overrides sharedUnsungOpacity without crashing or dropping rainbow.
        compose.runOnIdle {
            rainbowOverride.value = null
            unsungAlphaState.value = 0.25f
        }
        compose.waitForIdle()
        val desktopHasRainbow = hasChromaticPixels(compose.onNodeWithTag("single_line").captureToImage().toPixelMap())
        assertTrue("Desktop explicit unsungAlpha must preserve rainbow preference", desktopHasRainbow)
    }

    private fun hasChromaticPixels(pixels: androidx.compose.ui.graphics.PixelMap): Boolean {
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val c = pixels[x, y]
                val maxCh = maxOf(c.red, c.green, c.blue)
                val minCh = minOf(c.red, c.green, c.blue)
                if (maxCh > 0.25f && abs(maxCh - minCh) > 0.15f) return true
            }
        }
        return false
    }
}
