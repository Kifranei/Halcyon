package com.ella.music

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
        var commitCount = 0

        compose.setContent {
            MiuixTheme {
                Box(modifier = Modifier.size(360.dp, 240.dp)) {
                    if (showField.value) {
                        WordDraftLineField(
                            lineId = "draft_1",
                            draftText = draftText.value,
                            enabled = true,
                            onDraftTextChange = { draftText.value = it },
                            onCommit = { commitCount++ },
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
        assertTrue(commitCount >= 0)
    }

    @Test
    fun bottomControlDeck_narrowLargeFont_keepsLocateVisibleAndUnifiedCap() {
        var longLabelMetrics: ControlDeckMetrics? = null
        var shortLabelMetrics: ControlDeckMetrics? = null

        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.5f)) {
                    val density = LocalDensity.current
                    val measurer = rememberTextMeasurer()
                    val widthPx = with(density) { (320.dp - 24.dp).toPx() }
                    longLabelMetrics = computeControlDeckMetrics(
                        availableWidthPx = widthPx,
                        density = density,
                        textMeasurer = measurer,
                        fontFamily = null,
                        durationDigits = 2,
                        startLabel = "Démarrer",
                        nextLabel = "Suivant",
                        endLabel = "Fin"
                    )
                    shortLabelMetrics = computeControlDeckMetrics(
                        availableWidthPx = widthPx,
                        density = density,
                        textMeasurer = measurer,
                        fontFamily = null,
                        durationDigits = 2,
                        startLabel = "开始",
                        nextLabel = "连续",
                        endLabel = "结束"
                    )

                    Box(modifier = Modifier.width(320.dp)) {
                        EditorBottomControlPanel(
                            songDurationMs = 240_000L,
                            currentPositionMs = 56_180L,
                            isPlaying = false,
                            canStamp = true,
                            canShift = true,
                            showSameStartToggle = true,
                            syncSameStart = false,
                            playbackSpeed = 1.0f,
                            cardBackground = Color.White,
                            onTogglePlay = {},
                            onSeekBack = {},
                            onSeekForward = {},
                            onSeek = {},
                            onToggleSpeed = {},
                            onLocatePlayback = {},
                            onStampStart = {},
                            onStampNext = {},
                            onStampEnd = {},
                            onShiftDelta = {},
                            onToggleSyncSameStart = {},
                            onTimingActionsPositioned = {},
                            onLocateButtonPositioned = {}
                        )
                    }
                }
            }
        }

        compose.waitForIdle()
        // Long French button text caps both rows strictly lower than short Chinese text on 320dp
        val longMetrics = requireNotNull(longLabelMetrics)
        val shortMetrics = requireNotNull(shortLabelMetrics)
        assertTrue(
            "Expected French cap (${longMetrics.visualFontSizeDp}) < Chinese cap (${shortMetrics.visualFontSizeDp})",
            longMetrics.visualFontSizeDp < shortMetrics.visualFontSizeDp
        )
        assertTrue(longMetrics.visualFontSizeDp >= 10f)
        assertTrue(shortMetrics.visualFontSizeDp <= 13.5f * 1.5f)

        // Locate button and speed button stay completely visible inside 320dp
        compose.onNodeWithText("1.0x").assertIsDisplayed()
        val locateDesc = ApplicationProvider.getApplicationContext<Context>().getString(R.string.player_locate_current_song)
        val locateNode = compose.onNodeWithContentDescription(locateDesc)
        locateNode.assertIsDisplayed()
        val locateBounds = locateNode.getUnclippedBoundsInRoot()
        assertTrue("Locate icon should fit within 320dp, right=${locateBounds.right}", locateBounds.right <= 320.dp)
        assertTrue("Locate icon width should be preserved, width=${locateBounds.right - locateBounds.left}", (locateBounds.right - locateBounds.left) >= 30.dp)
    }

    @Test
    fun adaptiveDialogActionRow_switchesToVerticalWhenNarrowAndStaysHorizontalWhenWide() {
        val narrow = mutableStateOf(false)
        val countdownVariant = mutableStateOf("Overwrite (3)")

        compose.setContent {
            MiuixTheme {
                val fontScale = if (narrow.value) 1.5f else 1.0f
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = fontScale)) {
                    Box(modifier = Modifier.width(if (narrow.value) 210.dp else 360.dp)) {
                        val overwrite = AdaptiveDialogAction(
                            text = countdownVariant.value,
                            measureVariants = listOf("Overwrite (3)", "Overwrite (2)", "Overwrite (1)", "Overwrite"),
                            onClick = {},
                            dangerous = true,
                            enabled = countdownVariant.value == "Overwrite"
                        )
                        val saveCopy = AdaptiveDialogAction(
                            text = "Save copy",
                            onClick = {},
                            primary = true
                        )
                        AdaptiveDialogActionRow(
                            horizontalActions = listOf(overwrite, saveCopy),
                            verticalActions = listOf(saveCopy, overwrite)
                        )
                    }
                }
            }
        }

        compose.waitForIdle()
        val wideOverwriteBounds = compose.onNodeWithText("Overwrite (3)").getUnclippedBoundsInRoot()
        val wideSaveBounds = compose.onNodeWithText("Save copy").getUnclippedBoundsInRoot()
        assertEquals(wideOverwriteBounds.top, wideSaveBounds.top)

        // Switch to narrow dialog width -> stacks vertically with Save copy on top
        compose.runOnIdle { narrow.value = true }
        compose.waitForIdle()
        val narrowSaveBounds = compose.onNodeWithText("Save copy").getUnclippedBoundsInRoot()
        val narrowOverwriteBounds = compose.onNodeWithText("Overwrite (3)").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected vertical stack: save=$narrowSaveBounds, overwrite=$narrowOverwriteBounds",
            narrowSaveBounds.bottom <= narrowOverwriteBounds.top
        )

        // Countdown finishing keeps vertical orientation and height
        compose.runOnIdle { countdownVariant.value = "Overwrite" }
        compose.waitForIdle()
        val readyOverwriteBounds = compose.onNodeWithText("Overwrite").getUnclippedBoundsInRoot()
        assertEquals(narrowOverwriteBounds.top, readyOverwriteBounds.top)
        assertEquals(narrowOverwriteBounds.bottom - narrowOverwriteBounds.top, readyOverwriteBounds.bottom - readyOverwriteBounds.top)
    }

    @Test
    fun lossyOverwriteConfirmDialog_keepsBothButtonsVisibleAndScrollsLongRiskList() {
        val countdown = mutableStateOf(3)
        val losses = (1..6).map { "Loss detail item $it with enough descriptive text to wrap across multiple lines" }

        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 2.0f)) {
                    Box(modifier = Modifier.size(320.dp, 520.dp)) {
                        Scaffold(modifier = Modifier.fillMaxSize()) { _ ->
                            LossyOverwriteConfirmDialog(
                                lossLines = losses,
                                countdown = countdown.value,
                                onDismiss = {},
                                onSaveAsCopy = {},
                                onConfirmForceOverwrite = {}
                            )
                        }
                    }
                }
            }
        }

        compose.waitForIdle()
        val saveCopyNode = compose.onNodeWithText("Save copy")
        val overwriteCountdownNode = compose.onNodeWithText("Overwrite (3)")
        saveCopyNode.assertIsDisplayed()
        overwriteCountdownNode.assertIsDisplayed()
        val initialSaveBounds = saveCopyNode.getUnclippedBoundsInRoot()
        val initialOverwriteBounds = overwriteCountdownNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected overwrite button within dialog height (<= 520dp), got bottom=${initialOverwriteBounds.bottom}",
            initialOverwriteBounds.bottom <= 520.dp
        )
        assertTrue(
            "Expected vertical stack with Save copy above Overwrite, got save=$initialSaveBounds overwrite=$initialOverwriteBounds",
            initialSaveBounds.bottom <= initialOverwriteBounds.top
        )

        // Scrolling the risk list makes the final item readable while keeping both action buttons visible
        val lastItemNode = compose.onNodeWithText("• ${losses.last()}")
        lastItemNode.performScrollTo()
        compose.waitForIdle()
        lastItemNode.assertIsDisplayed()
        saveCopyNode.assertIsDisplayed()
        overwriteCountdownNode.assertIsDisplayed()

        // Countdown finishing preserves button placement
        compose.runOnIdle { countdown.value = 0 }
        compose.waitForIdle()
        val readyOverwriteBounds = compose.onNodeWithText("Overwrite").getUnclippedBoundsInRoot()
        assertEquals(initialOverwriteBounds.top, readyOverwriteBounds.top)
        assertEquals(initialOverwriteBounds.bottom, readyOverwriteBounds.bottom)
    }
}
