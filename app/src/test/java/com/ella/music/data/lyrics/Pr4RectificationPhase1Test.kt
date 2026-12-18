package com.ella.music.data.lyrics

import com.ella.music.R
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsLine
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginLyricsWord
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.plugin.source.toLyricDocument
import com.ella.music.ui.components.LyricExportLossFormatter
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class Pr4RectificationPhase1Test {

    private val testSource = LyricSource.Online(provider = "test")

    private fun sampleSong(id: Long = 100L, path: String = "/music/song.flac") = Song(
        id = id,
        title = "Song",
        artist = "Artist",
        album = "Album",
        albumId = 1L,
        duration = 200_000L,
        path = path,
        fileName = "song.flac"
    )

    private fun sampleHit(id: String, title: String) = PluginSearchHit(
        sourceId = "src1",
        sourceName = "TestSource",
        song = PluginSongSearchResult(id = id, title = title, artist = "Artist", pluginId = "src1", pluginName = "TestSource")
    )

    @Test
    fun threeSameTimestampLrcLinesStayThreeIndependentTtmlParagraphsEvenWithoutTranslation() {
        val raw = """
            [00:01.00]First
            [00:01.00]Second
            [00:01.00]Third
            [00:05.00]Last
        """.trimIndent()
        val doc = LyricDocumentLoader.load(raw, testSource)!!.document
        assertEquals(4, doc.lines.size)

        val ttml = LyricsSidecarConverter.documentToTtml(doc)
        assertTrue(LyricsSidecarConverter.looksLikeTtml(ttml))
        val reread = LyricDocumentLoader.load(ttml, testSource)!!.document
        assertEquals(4, reread.lines.size)
        assertEquals(listOf("First", "Second", "Third", "Last"), reread.lines.map { it.primary!!.fullText() })
        assertEquals(listOf(1_000L, 1_000L, 1_000L, 5_000L), reread.lines.map { it.startMs })
        assertTrue(reread.lines.all { it.primary!!.translations.isEmpty() })

        // Turning off includeTranslation must NOT drop any of the three same-timestamp primary lines.
        val candidate = PluginCandidateDocument(
            candidateKey = "same-ts",
            rawResult = null,
            originalDocument = doc
        )
        val outcome = PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = false,
                includeRomanization = false
            ),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/a.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned
        val rereadNoTr = LyricDocumentLoader.load(outcome.plan.content, testSource)!!.document
        assertEquals(4, rereadNoTr.lines.size)
        assertEquals(listOf("First", "Second", "Third", "Last"), rereadNoTr.lines.map { it.primary!!.fullText() })
    }

    @Test
    fun explicitCompanionTrackIsOmittedWhenToggledOffWithoutReportingFormatLoss() {
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = listOf(
                PluginLyricsLine(1_000L, 3_000L, lineText = "Hello", hasExplicitWords = false)
            ),
            translated = listOf(
                PluginLyricsLine(1_000L, 3_000L, lineText = "你好", hasExplicitWords = false)
            ),
            romanization = listOf(
                PluginLyricsLine(1_000L, 3_000L, lineText = "he lo", hasExplicitWords = false)
            )
        )
        val candidate = PluginCandidateDocument(
            candidateKey = "comp",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )

        // With translation on, TTML includes bound translation
        val withTr = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = true,
                includeRomanization = false
            ),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/a.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned).plan
        val docWithTr = LyricDocumentLoader.load(withTr.content, testSource)!!.document
        assertEquals("你好", docWithTr.lines.single().primary!!.translations.single().fullText())
        assertTrue(docWithTr.lines.single().primary!!.transliterations.isEmpty())
        assertTrue("User-disabled romanization must not be reported as format loss", withTr.impactSummary.isEmpty())
        assertFalse(withTr.requiresConfirmation)

        // With translation off, TTML omits translation and reports zero format loss
        val withoutTr = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = false,
                includeRomanization = false
            ),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/a.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned).plan
        val docWithoutTr = LyricDocumentLoader.load(withoutTr.content, testSource)!!.document
        assertTrue(docWithoutTr.lines.single().primary!!.translations.isEmpty())
        assertTrue("User-disabled companions must not trigger format loss", withoutTr.impactSummary.isEmpty())
        assertFalse(withoutTr.requiresConfirmation)
    }

    @Test
    fun structuredWordPluginWithPlainLrcSidecarWritesPlainLrcAndReportsWordTimingLoss() {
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
            translated = null,
            romanization = null
        )
        val candidate = PluginCandidateDocument(
            candidateKey = "word-plain",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )
        val options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC)

        for (inspection in listOf(
            TargetInspectionResult.NotFound,
            TargetInspectionResult.Occupied(PluginLyricsWriteGuard.digestOf("existing"))
        )) {
            val plan = (PluginLyricsWriteGuard.prepareWritePlan(
                sessionId = "s-1",
                songId = 1L,
                songPath = "/music/a.flac",
                target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.LRC, "a.lrc"),
                candidate = candidate,
                options = options,
                targetSnapshot = WriteTargetSnapshot(
                    target = WriteTargetIdentity.DirectFile("/music/a.lrc"),
                    intent = if (inspection is TargetInspectionResult.NotFound) WriteIntent.CREATE else WriteIntent.OVERWRITE,
                    inspection = inspection
                )
            ) as PluginWritePrepareOutcome.Planned).plan

            assertEquals(ExportFormat.LRC, plan.actualFormat)
            assertFalse("Plain LRC must not emit inline word timestamps", plan.content.contains("<00:01."))
            assertTrue(plan.content.contains("[00:01.00]Hello world"))
            assertTrue(
                "Word timing loss must be reported",
                plan.impactSummary.items.any { it.detail == ExportLossDetail.WORD_TIMING }
            )
            assertTrue(plan.requiresConfirmation)
        }
    }

    @Test
    fun sidecarInspectionHandlesMissingEmptyOccupiedOver8MiBAndUnreadable() {
        val tempDir = File.createTempFile("halcyon_sidecar_test_", "").apply {
            delete()
            mkdirs()
        }
        try {
            // 1. NotFound
            val missing = File(tempDir, "missing.lrc")
            assertEquals(TargetInspectionResult.NotFound, LyricsSidecarStorage.inspectFileTarget(missing))

            // 2. Empty (whitespace-only)
            val emptyFile = File(tempDir, "empty.lrc").apply { writeText("  \n\t ") }
            assertEquals(TargetInspectionResult.Empty, LyricsSidecarStorage.inspectFileTarget(emptyFile))

            // 3. Normal occupied
            val normalFile = File(tempDir, "normal.lrc").apply { writeText("[00:01.00]Hi") }
            val normalResult = LyricsSidecarStorage.inspectFileTarget(normalFile) as TargetInspectionResult.Occupied
            assertEquals(PluginLyricsWriteGuard.digestOf("[00:01.00]Hi"), normalResult.digest)

            // 4. > 8 MiB stream must return Occupied with streaming SHA-256, NEVER Empty
            val over8MiBBytes = ByteArray(8 * 1024 * 1024 + 128) { 'A'.code.toByte() }
            val largeResult = LyricsSidecarStorage.inspectInputStream(ByteArrayInputStream(over8MiBBytes))
            assertTrue("Over-8MiB file must be Occupied, got $largeResult", largeResult is TargetInspectionResult.Occupied)
            val largeDigest = (largeResult as TargetInspectionResult.Occupied).digest
            assertTrue("Expected unified 64-char SHA-256 hex, got $largeDigest", largeDigest.matches(Regex("[0-9a-f]{64}")))

            // Same content produces identical streaming digest; 1-byte mutation produces different digest
            val largeResult2 = LyricsSidecarStorage.inspectInputStream(ByteArrayInputStream(over8MiBBytes)) as TargetInspectionResult.Occupied
            assertEquals(largeDigest, largeResult2.digest)
            over8MiBBytes[over8MiBBytes.lastIndex] = 'B'.code.toByte()
            val largeMutated = LyricsSidecarStorage.inspectInputStream(ByteArrayInputStream(over8MiBBytes)) as TargetInspectionResult.Occupied
            assertFalse(largeDigest == largeMutated.digest)

            // 5. Directory instead of regular file returns Unreadable
            val unreadableDir = File(tempDir, "dir_as_file.lrc").apply { mkdirs() }
            assertTrue(LyricsSidecarStorage.inspectFileTarget(unreadableDir) is TargetInspectionResult.Unreadable)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun exportPlannerGenerateAndVerifyRejectsCorruptedWriters() {
        val doc = LyricDocumentLoader.load(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:00:01.000" end="00:00:03.000">
                  <span begin="00:00:01.000" end="00:00:02.000">Hello </span>
                  <span begin="00:00:02.000" end="00:00:03.000">world</span>
                  <span ttm:role="x-bg" begin="00:00:02.500" end="00:00:03.000">(yeah)</span>
                </p>
                <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
              </div></body>
            </tt>
            """.trimIndent(),
            testSource
        )!!.document

        // Dropped line
        val droppedLine = ExportPlanner.generateAndVerify(
            document = doc,
            format = ExportFormat.TTML,
            writer = { _, _, _ ->
                FormatWriteResult(
                    format = ExportFormat.TTML,
                    text = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:00:01.000" end="00:00:03.000">Hello world</p></div></body></tt>""",
                    losses = emptyList(),
                    emittedLineCount = 1
                )
            }
        )
        assertNull(droppedLine)

        // Altered word timing
        val alteredTiming = ExportPlanner.generateAndVerify(
            document = doc,
            format = ExportFormat.TTML,
            writer = { _, _, _ ->
                FormatWriteResult(
                    format = ExportFormat.TTML,
                    text = """
                    <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                      <body><div>
                        <p begin="00:00:01.000" end="00:00:03.000">
                          <span begin="00:00:01.000" end="00:00:01.200">Hello </span>
                          <span begin="00:00:01.200" end="00:00:03.000">world</span>
                          <span ttm:role="x-bg" begin="00:00:02.500" end="00:00:03.000">(yeah)</span>
                        </p>
                        <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
                      </div></body>
                    </tt>
                    """.trimIndent(),
                    losses = emptyList(),
                    emittedLineCount = 2
                )
            }
        )
        assertNull(alteredTiming)

        // Misbound background (background dropped)
        val missingBg = ExportPlanner.generateAndVerify(
            document = doc,
            format = ExportFormat.TTML,
            writer = { _, _, _ ->
                FormatWriteResult(
                    format = ExportFormat.TTML,
                    text = """
                    <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                      <body><div>
                        <p begin="00:00:01.000" end="00:00:03.000">
                          <span begin="00:00:01.000" end="00:00:02.000">Hello </span>
                          <span begin="00:00:02.000" end="00:00:03.000">world</span>
                        </p>
                        <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
                      </div></body>
                    </tt>
                    """.trimIndent(),
                    losses = emptyList(),
                    emittedLineCount = 2
                )
            }
        )
        assertNull(missingBg)
    }

    @Test
    fun sessionStoreAndBridgeIsolateCandidatesRejectStaleResultsAndGuardUnappliedEdits() {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore()
        val song = sampleSong(id = 7L, path = "/music/test.flac")
        store.ensureSession(song)

        val hitA = sampleHit("A", "Alpha")
        val hitB = sampleHit("B", "Beta")
        val docA = LyricDocumentLoader.load("[00:01.00]Alpha", testSource)!!.document
        val docB = LyricDocumentLoader.load("[00:01.00]Beta", testSource)!!.document
        val emptyResult = PluginLyricsResult(emptyMap(), emptyList(), null, null)

        val tokenB = store.beginCandidateFetch(hitB)!!
        assertTrue(store.completeCandidateFetch(tokenB, hitB, emptyResult, docB, PluginLyricsRenderFormat.PLAIN_LRC))
        val tokenA = store.beginCandidateFetch(hitA)!!
        assertTrue(store.completeCandidateFetch(tokenA, hitA, emptyResult, docA, PluginLyricsRenderFormat.PLAIN_LRC))

        val keyA = PluginLyricsMatchSessionStore.candidateKeyFor(hitA)
        val keyB = PluginLyricsMatchSessionStore.candidateKeyFor(hitB)

        // Launch edit for cand-A
        val req1 = store.createEditorRequestForSelectedCandidate()!!
        assertNotNull(MatchCandidateEditBridge.getRequest(req1.token))

        val editedDocA = LyricDocumentLoader.load("[00:01.00]Alpha Edited", testSource)!!.document
        val result1 = MatchCandidateEditResult(
            token = req1.token,
            matchSessionId = req1.matchSessionId,
            songIdentity = req1.songIdentity,
            candidateKey = keyA,
            baseDocumentVersion = req1.documentVersion,
            updatedDocument = editedDocA
        )
        assertTrue(store.applyEditorResult(result1))
        assertEquals("Alpha Edited", store.state.value!!.candidates[keyA]!!.confirmedDocument.lines.single().primary!!.fullText())
        assertTrue(store.state.value!!.candidates[keyA]!!.isSemanticallyEdited)
        assertEquals("Beta", store.state.value!!.candidates[keyB]!!.confirmedDocument.lines.single().primary!!.fullText())
        assertFalse(store.state.value!!.candidates[keyB]!!.isSemanticallyEdited)

        // Stale baseDocumentVersion result must be rejected
        val staleResult = result1.copy(
            updatedDocument = LyricDocumentLoader.load("[00:01.00]Stale", testSource)!!.document
        )
        assertFalse(store.applyEditorResult(staleResult))
        assertEquals("Alpha Edited", store.state.value!!.candidates[keyA]!!.confirmedDocument.lines.single().primary!!.fullText())

        // Re-edit then discard (removeRequest without publish) keeps first saved edit
        val req2 = store.createEditorRequestForSelectedCandidate()!!
        MatchCandidateEditBridge.removeRequest(req2.token)
        assertNull(MatchCandidateEditBridge.getRequest(req2.token))
        assertEquals("Alpha Edited", store.state.value!!.candidates[keyA]!!.confirmedDocument.lines.single().primary!!.fullText())

        // Unapplied edit blocks direct dismiss and opens discard confirm dialog
        var dismissed = false
        store.requestDismiss { dismissed = true }
        assertFalse(dismissed)
        assertTrue(store.state.value!!.showDiscardConfirm)
        store.cancelDiscardConfirm()
        assertFalse(store.state.value!!.showDiscardConfirm)

        // Undo back to original content restores non-edited passthrough state
        val req3 = store.createEditorRequestForSelectedCandidate()!!
        assertTrue(
            store.applyEditorResult(
                MatchCandidateEditResult(
                    token = req3.token,
                    matchSessionId = req3.matchSessionId,
                    songIdentity = req3.songIdentity,
                    candidateKey = keyA,
                    baseDocumentVersion = req3.documentVersion,
                    updatedDocument = docA
                )
            )
        )
        assertFalse(store.state.value!!.candidates[keyA]!!.isSemanticallyEdited)
        assertFalse(store.state.value!!.hasEditedUnappliedCandidate)

        // Now dismiss succeeds directly without confirmation dialog
        store.requestDismiss { dismissed = true }
        assertTrue(dismissed)
        assertNull(store.state.value)
    }

    @Test
    fun lossFormatterMapsRubyAndAgentRoleToConcreteLabels() {
        val richTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata><ttm:agent xml:id="v1" type="person"/><ttm:agent xml:id="v1000" type="group"/></metadata></head>
              <body><div>
                <p begin="00:00:01.000" end="00:00:03.000" ttm:agent="v1">
                  <span begin="00:00:01.000" end="00:00:02.000"><span tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span></span>
                  <span begin="00:00:02.000" end="00:00:03.000">咲く</span>
                  <span ttm:role="x-bg" begin="00:00:02.500" end="00:00:03.000">(ah)</span>
                </p>
                <p begin="00:00:04.000" end="00:00:06.000" ttm:agent="v1000">次の行</p>
              </div></body>
            </tt>
        """.trimIndent()
        val doc = LyricDocumentLoader.load(richTtml, testSource)!!.document
        val verified = ExportPlanner.generateAndVerify(doc, ExportFormat.LRC)!!
        val resIds = LyricExportLossFormatter.collectConcreteLossResIds(verified.impact)
        assertTrue("Ruby must map to concrete ruby label", R.string.lyric_loss_item_ruby in resIds)
        assertTrue("Agent role must map to concrete singer role label", R.string.lyric_loss_item_agent_role in resIds)
        assertTrue("Word timing must map to concrete word timing label", R.string.lyric_loss_item_word_timing in resIds)
        assertTrue("Background role loss must map to concrete background role label", R.string.lyric_loss_item_background_role in resIds)
    }
}
