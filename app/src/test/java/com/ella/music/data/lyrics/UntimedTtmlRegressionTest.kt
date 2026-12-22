package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.export.EditProblem
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.ReadablePosition
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.ttml.TtmlReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UntimedTtmlRegressionTest {
    private fun input(second: String) = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <body><div><p begin="00:01.000" end="00:02.000">First</p>$second</div></body>
        </tt>
    """.trimIndent()

    @Test
    fun untimedLeadIsRetainedSkippedDuringPlaybackAndRequiresTimingUntilRepaired() {
        listOf(
            "<p>Missing start</p>" to listOf("First"),
            "<p>Missing start<span ttm:role=\"x-bg\" begin=\"00:03.000\" end=\"00:04.000\">(echo)</span></p>" to listOf("First", "echo")
        ).forEach { (second, expectedPlayableTexts) ->
            val loaded = TtmlReader.read(input(second), LyricSource.ExternalFile("/music/song.ttml", "song.ttml"))!!
            val document = loaded.document
            assertEquals(2, document.lines.size)
            val line = document.lines[1]
            assertEquals("Missing start", line.primary!!.fullText())
            assertNull(line.startMs)
            assertNull(line.primary!!.startMs)
            val projected = projectDocumentForTest(document)!!.lyrics
            assertEquals(expectedPlayableTexts, projected.map { it.text })
            projected.firstOrNull { it.text == "echo" }?.let { echo ->
                assertEquals(3000L, echo.timeMs)
                assertEquals(4000L, echo.endMs)
            }

            val edited = document.copy(metadata = document.metadata.copy(title = "Edited"))
            val expected = ExportPlan.NeedsEdit(EditProblem(EditProblemReason.MISSING_REQUIRED_TIMING, ReadablePosition.LineNumber(2)))
            fun plan(intent: ExportIntent, doc: com.ella.music.data.lyrics.document.LyricDocument) = ExportPlanner.planExport(
                ExportRequest(loaded.copy(document = doc), 1L, document, intent,
                    if (intent is ExportIntent.SaveOriginal) TargetState.OriginalUnchanged else TargetState.NewCopyTarget)
            )
            assertEquals(expected, plan(ExportIntent.SaveOriginal, edited))
            assertEquals(expected, plan(ExportIntent.ExportCopy(ExportFormat.TTML), edited))
            assertEquals(expected, plan(ExportIntent.ExportCopy(ExportFormat.LRC), edited))
            assertEquals(expected, plan(ExportIntent.ExportCopy(ExportFormat.ELRC), edited))

            val fixedLine = line.copy(startMs = 3000L, endMs = 4000L,
                primary = line.primary!!.copy(startMs = 3000L, endMs = 4000L))
            val fixed = edited.copy(lines = edited.lines.toMutableList().also { it[1] = fixedLine })
            assertTrue(plan(ExportIntent.SaveOriginal, fixed) is ExportPlan.Ready)
            assertFalse(plan(ExportIntent.ExportCopy(ExportFormat.TTML), fixed) is ExportPlan.NeedsEdit)
            assertTrue(projectDocumentForTest(fixed)!!.lyrics.any { it.text == "Missing start" })
        }
    }

    @Test
    fun timedBackgroundAndMusicPlaceholderRemainPlayable() {
        val loaded = TtmlReader.read(input("<p begin=\"00:03.000\" end=\"00:04.000\">♪<span ttm:role=\"x-bg\" begin=\"00:03.000\" end=\"00:04.000\">(echo)</span></p>"))!!
        val projected = projectDocumentForTest(loaded.document)!!
        assertEquals(2, projected.lyrics.size)
        assertEquals(3000L, projected.lyrics[1].timeMs)
    }
}
