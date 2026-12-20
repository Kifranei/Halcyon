package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.display.projectDocumentToLines

import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.plugin.source.PluginLyricsLine
import com.ella.music.plugin.source.PluginLyricsPayloadType
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginLyricsWord
import com.ella.music.plugin.source.toLyricDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSidecarConverterTest {

    private val testSource = LyricSource.Online(provider = "test")

    private fun parseProjected(text: String) =
        projectDocumentToLines(
            LyricDocumentLoader.load(text, testSource)!!.document,
            PlaybackDisplayPreferences()
        )

    private val enhancedLrcWithSameTimestampLines = """
        [00:01.00]<00:01.00>Hello <00:01.50>to the <00:02.00>world<00:02.50>
        [00:01.00]你好世界
        [00:03.00]Walk with me
        [00:03.00]和我一起走
        [00:06.00]Last line here
    """.trimIndent()

    private val wordTtml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
        <p begin="00:00:01.000" end="00:00:02.500"><span begin="00:00:01.000" end="00:00:01.500">Hello </span><span begin="00:00:01.500" end="00:00:02.000">world</span><span ttm:role="x-translation">你好世界</span></p>
        <p begin="00:00:03.000" end="00:00:05.000">Walk with me<span ttm:role="x-translation">和我一起走</span></p>
        </div></body></tt>
    """.trimIndent()

    @Test
    fun lrcConvertsToTtmlPreservingSameTimestampLinesAsIndependentParagraphs() {
        val ttml = LyricsSidecarConverter.convert(enhancedLrcWithSameTimestampLines, LyricsSidecarFormat.TTML)

        assertTrue(LyricsSidecarConverter.looksLikeTtml(ttml))
        val rereadDoc = LyricDocumentLoader.load(ttml, testSource)!!.document
        assertEquals(5, rereadDoc.lines.size)
        assertEquals(
            listOf("Hello to the world", "你好世界", "Walk with me", "和我一起走", "Last line here"),
            rereadDoc.lines.map { it.primary!!.fullText() }
        )
        assertTrue(rereadDoc.lines.all { it.primary!!.translations.isEmpty() })
        assertEquals(1_000L, rereadDoc.lines[0].startMs)
        assertEquals(1_000L, rereadDoc.lines[1].startMs)
        assertTrue(rereadDoc.lines[0].primary!!.units.size >= 3)
        assertEquals(3_000L, rereadDoc.lines[2].startMs)
        assertEquals(3_000L, rereadDoc.lines[3].startMs)
        assertEquals(6_000L, rereadDoc.lines[4].startMs)
    }

    @Test
    fun ttmlConvertsToEnhancedLrcWithTranslationLines() {
        val lrc = LyricsSidecarConverter.convert(wordTtml, LyricsSidecarFormat.LRC)

        assertFalse(LyricsSidecarConverter.looksLikeTtml(lrc))
        assertTrue(lrc.contains("<00:01.50>"))
        assertTrue(lrc.lines().contains("[00:01.00]你好世界"))
        assertTrue(lrc.lines().contains("[00:03.00]和我一起走"))

        val lines = parseProjected(lrc)
        assertEquals(2, lines.size)
        assertFalse(lines.any { it.isTtml })
        assertEquals("Hello world", lines[0].text)
        assertEquals("你好世界", lines[0].translation)
        assertTrue(lines[0].words.size >= 2)
        assertTrue(lines[0].words.any { it.startMs == 1_500L })
        assertEquals(3_000L, lines[1].timeMs)
        assertEquals("Walk with me", lines[1].text)
        assertEquals("和我一起走", lines[1].translation)
    }

    @Test
    fun lineTimedLyricsBecomePlainLrc() {
        val doc = LyricDocumentLoader.load("[00:03.00]Walk with me\n[00:03.00]和我一起走", testSource)!!.document
        val lrc = LyricsSidecarConverter.documentToLrc(doc)

        assertEquals("[00:03.00]Walk with me\n[00:03.00]和我一起走", lrc)
    }

    @Test
    fun sameKindInputIsWrittenVerbatim() {
        assertEquals(
            enhancedLrcWithSameTimestampLines,
            LyricsSidecarConverter.convert("\n$enhancedLrcWithSameTimestampLines\n", LyricsSidecarFormat.LRC)
        )
        assertEquals(wordTtml, LyricsSidecarConverter.convert(wordTtml, LyricsSidecarFormat.TTML))
        assertEquals("", LyricsSidecarConverter.convert("  ", LyricsSidecarFormat.TTML))
    }

    @Test
    fun matchedStructuredResultKeepsWordTimingWhenSavedAsTtmlFromPlainPreview() {
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = listOf(
                PluginLyricsLine(
                    start = 1_000L,
                    end = 2_500L,
                    words = listOf(
                        PluginLyricsWord(1_000L, 1_500L, "Hello "),
                        PluginLyricsWord(1_500L, 2_500L, "world")
                    )
                )
            ),
            translated = listOf(
                PluginLyricsLine(1_000L, 2_500L, lineText = "你好世界", hasExplicitWords = false)
            ),
            romanization = null
        )
        val candidate = PluginCandidateDocument(
            candidateKey = "cand-1",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )
        val options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC)

        val ttmlPlan = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = options,
            targetSnapshot = WriteTargetSnapshot(WriteTargetIdentity.DirectFile("/music/a.ttml"), WriteIntent.CREATE, TargetInspectionResult.NotFound)
        ) as PluginWritePrepareOutcome.Planned).plan

        val line = parseProjected(ttmlPlan.content).single()
        assertTrue(line.isTtml)
        assertEquals("Hello world", line.text)
        assertTrue(line.words.size >= 2)
        assertEquals("你好世界", line.translation)

        val lrcPlan = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.LRC, "a.lrc"),
            candidate = candidate,
            options = options,
            targetSnapshot = WriteTargetSnapshot(WriteTargetIdentity.DirectFile("/music/a.lrc"), WriteIntent.CREATE, TargetInspectionResult.NotFound)
        ) as PluginWritePrepareOutcome.Planned).plan
        assertFalse(lrcPlan.content.contains("<00:01."))
        assertTrue(lrcPlan.content.contains("[00:01.00]Hello world"))
    }

    @Test
    fun rawTtmlSourceIsWrittenAsIsAndCanBeSavedAsEnhancedLrc() {
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = emptyList(),
            translated = null,
            romanization = null,
            payloadType = PluginLyricsPayloadType.RAW_TTML,
            rawTtml = wordTtml
        )
        val candidate = PluginCandidateDocument(
            candidateKey = "cand-ttml",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )
        val lrcPreviewOptions = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC)
        val ttmlPlan = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = lrcPreviewOptions,
            targetSnapshot = WriteTargetSnapshot(WriteTargetIdentity.DirectFile("/music/a.ttml"), WriteIntent.CREATE, TargetInspectionResult.NotFound)
        ) as PluginWritePrepareOutcome.Planned).plan
        assertEquals(wordTtml, ttmlPlan.content)

        val ttmlOptions = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML)
        val lrcPlan = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.LRC, "a.lrc"),
            candidate = candidate,
            options = ttmlOptions,
            targetSnapshot = WriteTargetSnapshot(WriteTargetIdentity.DirectFile("/music/a.lrc"), WriteIntent.CREATE, TargetInspectionResult.NotFound)
        ) as PluginWritePrepareOutcome.Planned).plan
        val lines = parseProjected(lrcPlan.content)
        assertFalse(LyricsSidecarConverter.looksLikeTtml(lrcPlan.content))
        assertTrue(lines[0].words.size >= 2)
        assertEquals("你好世界", lines[0].translation)
    }

    @Test
    fun editedCandidateDocumentIsWrittenInsteadOfRawTtmlPassthrough() {
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = emptyList(),
            translated = null,
            romanization = null,
            payloadType = PluginLyricsPayloadType.RAW_TTML,
            rawTtml = wordTtml
        )
        val initial = PluginCandidateDocument(
            candidateKey = "cand-edited",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )
        val editedDoc = LyricDocumentLoader.load(
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="00:00:03.000" end="00:00:05.000">Walk with me<span ttm:role="x-translation">和我一起走</span></p></div></body></tt>""",
            testSource
        )!!.document
        val editedCandidate = initial.copy(confirmedDocument = editedDoc, version = 1L)
        assertTrue(editedCandidate.isSemanticallyEdited)

        val ttmlPlan = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = editedCandidate,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML),
            targetSnapshot = WriteTargetSnapshot(WriteTargetIdentity.DirectFile("/music/a.ttml"), WriteIntent.CREATE, TargetInspectionResult.NotFound)
        ) as PluginWritePrepareOutcome.Planned).plan

        val line = parseProjected(ttmlPlan.content).single()
        assertEquals("Walk with me", line.text)
        assertEquals("和我一起走", line.translation)
    }

    @Test
    fun sidecarPathHelpers() {
        assertEquals("Song.Name.lrc", LyricsSidecarPaths.sidecarFileName("Song.Name.flac", LyricsSidecarFormat.LRC))
        assertEquals("track.ttml", LyricsSidecarPaths.sidecarFileName("track", LyricsSidecarFormat.TTML))
        assertEquals("primary:Music/A", LyricsSidecarPaths.storagePathToDocumentId("/storage/emulated/0/Music/A"))
        assertEquals("primary:Music", LyricsSidecarPaths.storagePathToDocumentId("/sdcard/Music/"))
        assertEquals("1234-ABCD:Music", LyricsSidecarPaths.storagePathToDocumentId("/storage/1234-ABCD/Music"))
        assertNull(LyricsSidecarPaths.storagePathToDocumentId("/data/user/0/com.ella.music/files/a"))
        assertEquals("primary:Music", LyricsSidecarPaths.parentDocumentId("primary:Music/a.flac"))
        assertEquals("primary:", LyricsSidecarPaths.parentDocumentId("primary:a.flac"))
        assertEquals("primary:Music/a.lrc", LyricsSidecarPaths.childDocumentId("primary:Music", "a.lrc"))
        assertEquals("primary:a.lrc", LyricsSidecarPaths.childDocumentId("primary:", "a.lrc"))
        assertTrue(LyricsSidecarPaths.treeCovers("primary:Music", "primary:Music/Sub"))
        assertFalse(LyricsSidecarPaths.treeCovers("primary:Music", "primary:Music2/Sub"))
        assertTrue(LyricsSidecarPaths.treeCovers("primary:", "primary:Music"))
    }
}
