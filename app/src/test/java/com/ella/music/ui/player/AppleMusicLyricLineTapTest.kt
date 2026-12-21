package com.ella.music.ui.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.toTimedTextParts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppleMusicLyricLineTapTest {
    @get:Rule
    val compose = createComposeRule()

    private fun sampleLine(): LyricLine {
        val words = listOf(
            LyricWord("Alpha ", 1_000L, 2_000L),
            LyricWord("Bravo", 2_000L, 3_500L)
        )
        return LyricLine(
            timeMs = 1_000L,
            endMs = 3_500L,
            text = "Alpha Bravo",
            parts = words.toTimedTextParts(),
            hasExplicitWordTiming = true,
            translationTrack = com.ella.music.data.model.SelectedCompanionTrack(text = "译文示例")
        )
    }

    @Test
    fun wordSeekDisabled_tapBodyBlankAndTranslationAllTriggerLineClick() {
        val line = sampleLine()
        val position = mutableLongStateOf(1_500L)
        var lineClicks = 0
        var latestPlan: VocalLayoutPlan? = null
        compose.setContent {
            Box(Modifier.width(420.dp)) {
                AppleMusicLyricLine(
                    line = line,
                    active = false,
                    paused = true,
                    distance = 1,
                    userScrolling = true,
                    nonCurrentLineBlurEnabled = false,
                    currentPositionMs = 1_500L,
                    currentPositionState = position,
                    showTranslation = true,
                    showPronunciation = false,
                    pronunciationBelow = false,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    secondaryFontScale = 1f,
                    primaryTextSizeSp = 28f,
                    secondaryTextSizeSp = 18f,
                    defaultTextAlign = TextAlign.Start,
                    contentColor = Color.White,
                    wordLiftEnabled = false,
                    reserveExtraLyricSpace = false,
                    onClick = { lineClicks++ },
                    onDoubleClick = null,
                    onLongClick = {},
                    onWordClick = null,
                    onLayoutPlan = { latestPlan = it },
                    modifier = Modifier.fillMaxWidth().testTag("lyric-row")
                )
            }
        }
        compose.waitForIdle()
        val row = compose.onNodeWithTag("lyric-row")
        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val plan = requireNotNull(latestPlan)
        val firstWord = plan.wordTargets.first().bounds

        // 1. Tap primary word body
        row.performTouchInput { click(Offset(firstWord.center.x, firstWord.center.y)) }
        compose.waitForIdle()
        assertEquals("Tap on primary body should trigger line click", 1, lineClicks)
        // 2. Tap right-side blank area of the primary row (within the 0.91x scaled row bounds)
        val blankX = rowBounds.width * 0.75f
        org.junit.Assert.assertTrue(blankX > plan.wordTargets.last().bounds.right + 16f)
        row.performTouchInput { click(Offset(blankX, firstWord.center.y)) }
        compose.waitForIdle()
        assertEquals("Tap on right-side blank space should trigger line click", 2, lineClicks)
        // 3. Tap translation row below primary body (within the 0.91x scaled row height)
        row.performTouchInput { click(Offset(firstWord.center.x, rowBounds.height * 0.80f)) }
        compose.waitForIdle()
        assertEquals("Tap on translation row should trigger line click", 3, lineClicks)
    }

    @Test
    fun wordSeekEnabled_hitsWordAndFallsBackToLineClickOnBlankAndTranslation() {
        val line = sampleLine()
        val position = mutableLongStateOf(1_500L)
        var lineClicks = 0
        val wordClicks = mutableListOf<Long>()
        var latestPlan: VocalLayoutPlan? = null
        compose.setContent {
            Box(Modifier.width(420.dp)) {
                AppleMusicLyricLine(
                    line = line,
                    active = true,
                    paused = true,
                    distance = 0,
                    userScrolling = false,
                    nonCurrentLineBlurEnabled = false,
                    currentPositionMs = 1_500L,
                    currentPositionState = position,
                    showTranslation = true,
                    showPronunciation = false,
                    pronunciationBelow = false,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    secondaryFontScale = 1f,
                    primaryTextSizeSp = 28f,
                    secondaryTextSizeSp = 18f,
                    defaultTextAlign = TextAlign.Start,
                    contentColor = Color.White,
                    wordLiftEnabled = false,
                    reserveExtraLyricSpace = false,
                    onClick = { lineClicks++ },
                    onDoubleClick = null,
                    onLongClick = {},
                    onWordClick = { wordClicks += it },
                    onLayoutPlan = { latestPlan = it },
                    modifier = Modifier.fillMaxWidth().testTag("lyric-row")
                )
            }
        }
        compose.waitForIdle()
        val row = compose.onNodeWithTag("lyric-row")
        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val plan = requireNotNull(latestPlan)
        val secondWord = plan.wordTargets[1].bounds
        // Column has 2.dp horizontal padding before the TimedLyricText canvas.
        val padPx = with(compose.density) { 2.dp.toPx() }

        // 1. Hit second word ("Bravo" -> 2000ms)
        row.performTouchInput { click(Offset(padPx + secondWord.center.x, secondWord.center.y)) }
        // 2. Right-side blank space falls back to line click
        row.performTouchInput { click(Offset(rowBounds.width - 12f, secondWord.center.y)) }
        // 3. Translation row falls back to line click
        row.performTouchInput { click(Offset(padPx + secondWord.center.x, rowBounds.height - 8f)) }
        compose.waitForIdle()

        assertEquals(listOf(2_000L), wordClicks)
        assertEquals(2, lineClicks)
    }

    @Test
    fun longPressAndDoubleTapFireOnPrimaryBody() {
        val line = sampleLine()
        val position = mutableLongStateOf(1_500L)
        var doubleTaps = 0
        var longPresses = 0
        var latestPlan: VocalLayoutPlan? = null
        compose.setContent {
            Box(Modifier.width(420.dp)) {
                AppleMusicLyricLine(
                    line = line,
                    active = true,
                    paused = true,
                    distance = 0,
                    userScrolling = false,
                    nonCurrentLineBlurEnabled = false,
                    currentPositionMs = 1_500L,
                    currentPositionState = position,
                    showTranslation = false,
                    showPronunciation = false,
                    pronunciationBelow = false,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    secondaryFontScale = 1f,
                    primaryTextSizeSp = 28f,
                    secondaryTextSizeSp = 18f,
                    defaultTextAlign = TextAlign.Start,
                    contentColor = Color.White,
                    wordLiftEnabled = false,
                    reserveExtraLyricSpace = false,
                    onClick = {},
                    onDoubleClick = { doubleTaps++ },
                    onLongClick = { longPresses++ },
                    onWordClick = null,
                    onLayoutPlan = { latestPlan = it },
                    modifier = Modifier.fillMaxWidth().testTag("lyric-row")
                )
            }
        }
        compose.waitForIdle()
        val row = compose.onNodeWithTag("lyric-row")
        val word = requireNotNull(latestPlan).wordTargets.first().bounds
        val target = Offset(word.center.x, word.center.y)

        row.performTouchInput { doubleClick(target) }
        compose.waitForIdle()
        assertEquals(1, doubleTaps)

        row.performTouchInput { longClick(target) }
        compose.waitForIdle()
        assertEquals(1, longPresses)
    }

    @Test
    fun miniLyrics_tappingPrimaryBodyInvokesOnLineClick() {
        val lines = listOf(sampleLine())
        val clicked = mutableListOf<LyricLine>()
        compose.setContent {
            Box(Modifier.width(360.dp).height(120.dp)) {
                MiniLyricsPreview(
                    lyrics = lines,
                    currentIndex = 0,
                    currentPositionMs = 1_500L,
                    isPlaying = false,
                    isPaused = true,
                    showTranslation = false,
                    showPronunciation = false,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    contentColor = Color.White,
                    wordLiftEnabled = false,
                    onLineClick = { clicked += it },
                    modifier = Modifier.fillMaxWidth().height(120.dp).testTag("mini-lyrics")
                )
            }
        }
        compose.waitForIdle()
        val mini = compose.onNodeWithTag("mini-lyrics")
        val bounds = mini.fetchSemanticsNode().boundsInRoot
        mini.performTouchInput { click(Offset(bounds.width * 0.25f, bounds.height * 0.5f)) }
        compose.waitForIdle()

        assertEquals(1, clicked.size)
        assertEquals("Alpha Bravo", clicked.single().text)
    }
}
