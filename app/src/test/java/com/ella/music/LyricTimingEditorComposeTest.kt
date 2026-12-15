package com.ella.music

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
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
        val input = compose.onNode(hasSetTextAction())
        input.performTextInput("777123")
        compose.waitForIdle()
        assertEquals("777123", draftText.value)

        // Simulate LazyColumn disposing item off-screen and re-mounting it back into view
        compose.runOnIdle { showField.value = false }
        compose.waitForIdle()
        compose.runOnIdle { showField.value = true }
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertTextContains("777123")
        assertEquals("777123", draftText.value)
        assertTrue(commitCount >= 0)
    }
}
