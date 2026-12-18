package com.ella.music

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricTimingEditorComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun blankDraftInput_firstChar_consecutiveNewlines_longPaste_andDelete_doNotCrash() {
        val rawText = mutableStateOf("")
        var confirmCalls = 0

        compose.setContent {
            MiuixTheme {
                Box(modifier = Modifier.size(360.dp, 480.dp)) {
                    BlankDraftInputArea(
                        rawText = rawText.value,
                        enabled = true,
                        cardBackground = Color.White,
                        onRawTextChange = { rawText.value = it },
                        onConfirm = { confirmCalls++ },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        val input = compose.onNode(hasSetTextAction())
        input.performClick()
        compose.waitForIdle()

        // First character
        input.performTextInput("1")
        compose.waitForIdle()
        assertEquals("1", rawText.value)

        // Rapid consecutive newlines and lines (reproducing Blank.flac crash path)
        input.performTextInput("23\n456\n789\n\n")
        compose.waitForIdle()
        assertEquals("123\n456\n789\n\n", rawText.value)

        // Long multi-screen paste
        val longText = (1..60).joinToString("\n") { "Line $it of pasted lyrics" }
        input.performTextReplacement(longText)
        compose.waitForIdle()
        assertEquals(longText, rawText.value)

        // Bulk delete back to shorter text and then empty
        input.performTextReplacement("Single line")
        compose.waitForIdle()
        assertEquals("Single line", rawText.value)

        input.performTextReplacement("")
        compose.waitForIdle()
        assertTrue(rawText.value.isEmpty())
        assertEquals(0, confirmCalls)
    }

    @Test
    fun wordDraftLineField_retainsDraftAcrossDisposeAndRemount() {
        val showField = mutableStateOf(true)
        val draftText = mutableStateOf("")

        compose.setContent {
            MiuixTheme {
                Box(modifier = Modifier.size(360.dp, 240.dp)) {
                    if (showField.value) {
                        WordDraftLineField(
                            lineId = "draft_1",
                            draftText = draftText.value,
                            enabled = true,
                            onDraftTextChange = { draftText.value = it },
                            onCommit = {},
                            onFieldFocused = {}
                        )
                    }
                }
            }
        }

        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val placeholderText = context.getString(R.string.lyric_timing_editor_word_draft_placeholder)
        compose.onNodeWithText(placeholderText).assertIsDisplayed()

        val input = compose.onNode(hasSetTextAction())
        input.performTextInput("777123")
        compose.waitForIdle()
        assertEquals("777123", draftText.value)
        compose.onNodeWithText(placeholderText).assertDoesNotExist()

        // Simulate LazyColumn disposing item off-screen and re-mounting it back into view
        compose.runOnIdle { showField.value = false }
        compose.waitForIdle()
        compose.runOnIdle { showField.value = true }
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertTextContains("777123")
        assertEquals("777123", draftText.value)
    }

    @Test
    fun bottomControlDeck_narrowLargeFont_keepsLocateAndSpeedVisibleAndClickable() {
        var locateCalls = 0
        var speedCalls = 0
        val playbackSpeed = 1.25f
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.5f)) {
                    Box(modifier = Modifier.width(320.dp).testTag("controls")) {
                        EditorBottomControlPanel(
                            songDurationMs = 240_000L, currentPositionMs = 56_180L,
                            isPlaying = false, canStamp = true, canShift = true,
                            showSameStartToggle = true, syncSameStart = false,
                            playbackSpeed = playbackSpeed, cardBackground = Color.White,
                            onTogglePlay = {}, onSeekBack = {}, onSeekForward = {}, onSeek = {},
                            onToggleSpeed = { speedCalls++ }, onLocatePlayback = { locateCalls++ },
                            onStampStart = {}, onStampNext = {}, onStampEnd = {}, onShiftDelta = {},
                            onToggleSyncSameStart = {}, onTimingActionsPositioned = {}, onLocateButtonPositioned = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val locate = compose.onNodeWithContentDescription(context.getString(R.string.player_locate_current_song))
        val speed = compose.onNodeWithText("${playbackSpeed}x")
        val container = compose.onNodeWithTag("controls").getUnclippedBoundsInRoot()
        listOf(locate, speed).forEach { node ->
            node.assertIsDisplayed().assertIsEnabled()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("Control must fit horizontally: $bounds in $container",
                bounds.left >= container.left && bounds.right <= container.right)
            node.performClick()
        }
        assertEquals(1, locateCalls)
        assertEquals(1, speedCalls)
    }

    @Test
    fun adaptiveDialogActionRow_switchesToVerticalWhenNarrowAndStaysHorizontalWhenWide() {
        val narrow = mutableStateOf(false)
        val countdown = mutableStateOf(3)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val saveLabel = context.getString(R.string.lyric_timing_editor_save_as_copy)
        val overwriteLabel = context.getString(R.string.lyric_timing_editor_force_overwrite)
        fun countdownLabel() = context.getString(R.string.lyric_timing_editor_force_overwrite_countdown, countdown.value)
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = if (narrow.value) 1.5f else 1f)) {
                    Box(modifier = Modifier.width(if (narrow.value) 210.dp else 360.dp)) {
                        val overwrite = AdaptiveDialogAction(
                            text = if (countdown.value > 0) countdownLabel() else overwriteLabel,
                            measureVariants = (3 downTo 1).map { context.getString(R.string.lyric_timing_editor_force_overwrite_countdown, it) } + overwriteLabel,
                            onClick = {}, dangerous = true, enabled = countdown.value == 0
                        )
                        val saveCopy = AdaptiveDialogAction(text = saveLabel, onClick = {}, primary = true)
                        AdaptiveDialogActionRow(listOf(overwrite, saveCopy), listOf(saveCopy, overwrite))
                    }
                }
            }
        }
        compose.waitForIdle()
        val wideOverwrite = compose.onNodeWithText(countdownLabel()).getUnclippedBoundsInRoot()
        val wideSave = compose.onNodeWithText(saveLabel).getUnclippedBoundsInRoot()
        assertTrue("Wide actions share a row", wideOverwrite.top < wideSave.bottom && wideSave.top < wideOverwrite.bottom)
        assertTrue("Wide actions are beside each other", wideOverwrite.right <= wideSave.left || wideSave.right <= wideOverwrite.left)
        compose.runOnIdle { narrow.value = true }
        compose.waitForIdle()
        val narrowSave = compose.onNodeWithText(saveLabel).getUnclippedBoundsInRoot()
        val narrowOverwrite = compose.onNodeWithText(countdownLabel()).getUnclippedBoundsInRoot()
        assertTrue("Narrow actions stack", narrowSave.bottom <= narrowOverwrite.top)
        compose.runOnIdle { countdown.value = 0 }
        compose.waitForIdle()
        val ready = compose.onNodeWithText(overwriteLabel).assertIsDisplayed().assertIsEnabled().getUnclippedBoundsInRoot()
        assertTrue("Ready actions keep the vertical order", compose.onNodeWithText(saveLabel).getUnclippedBoundsInRoot().bottom <= ready.top)
    }

    @Test
    fun lossyOverwriteConfirmDialog_keepsBothButtonsVisibleAndScrollsLongRiskList() {
        val countdown = mutableStateOf(3)
        val losses = (1..6).map { "Loss detail item $it with enough descriptive text to wrap across multiple lines" }
        val context = ApplicationProvider.getApplicationContext<Context>()
        var saveCalls = 0
        var overwriteCalls = 0
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 2f)) {
                    Box(modifier = Modifier.size(320.dp, 520.dp)) {
                        Scaffold(modifier = Modifier.fillMaxSize()) { _ ->
                            LossyOverwriteConfirmDialog(
                                lossLines = losses, countdown = countdown.value, onDismiss = {},
                                onSaveAsCopy = { saveCalls++ }, onConfirmForceOverwrite = { overwriteCalls++ }
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val save = compose.onNodeWithText(context.getString(R.string.lyric_timing_editor_save_as_copy))
        val counting = compose.onNodeWithText(context.getString(R.string.lyric_timing_editor_force_overwrite_countdown, countdown.value))
        save.assertIsDisplayed().assertIsEnabled()
        counting.assertIsDisplayed().assertIsNotEnabled().performClick()
        assertEquals(0, overwriteCalls)
        val last = compose.onNodeWithText(losses.last(), substring = true)
        last.performScrollTo()
        compose.waitForIdle()
        last.assertIsDisplayed()
        save.assertIsDisplayed().performClick()
        assertEquals(1, saveCalls)
        counting.assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { countdown.value = 0 }
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.lyric_timing_editor_force_overwrite))
            .assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, overwriteCalls)
    }
}
