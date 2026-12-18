package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.LyricEditCoordinator
import com.ella.music.data.lyrics.edit.LyricEditSession
import com.ella.music.data.lyrics.edit.LyricEditStorage
import com.ella.music.data.lyrics.edit.OriginalSnapshot
import com.ella.music.data.lyrics.edit.SaveDecision
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetResult
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.toWriteTargetIdentity
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.lyrics.formats.KrcDocumentReader
import com.ella.music.data.lyrics.formats.LyricifyDocumentReader
import com.ella.music.data.lyrics.formats.QrcDocumentReader
import com.ella.music.data.lyrics.formats.YrcDocumentReader
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsPayloadType
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import com.ella.music.viewmodel.toLyricFormat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class Pr4RectificationPhase4Test {

    private val testSource = LyricSource.InMemory

    private fun sampleSong(id: Long = 42L, path: String = "/music/phase4.flac"): Song = Song(
        id = id,
        title = "Phase4",
        artist = "Artist",
        album = "Album",
        duration = 180_000L,
        path = path,
        albumId = 1L,
        fileName = path.substringAfterLast('/')
    )

    private fun sampleHit(id: String, title: String): PluginSearchHit = PluginSearchHit(
        sourceId = "src",
        sourceName = "Source",
        song = PluginSongSearchResult(
            id = id,
            title = title,
            artist = "Artist",
            album = "Album",
            duration = 180_000L,
            pluginId = "src",
            pluginName = "Source"
        )
    )

    private fun pluginLrcResult(lrc: String): PluginLyricsResult = PluginLyricsResult(
        tags = emptyMap(),
        original = emptyList(),
        translated = null,
        romanization = null,
        payloadType = PluginLyricsPayloadType.RAW_PLAIN_LRC,
        rawPlainLrc = lrc
    )

    private fun assertDocumentsEquivalent(expected: LyricDocument, actual: LyricDocument) {
        assertEquals(expected.sourceFormat, actual.sourceFormat)
        assertEquals(expected.fileOffsetMs, actual.fileOffsetMs)
        assertEquals(expected.agents, actual.agents)
        assertEquals(expected.lines.size, actual.lines.size)
        expected.lines.zip(actual.lines).forEach { (eLine, aLine) ->
            assertEquals(eLine.startMs, aLine.startMs)
            assertEquals(eLine.endMs, aLine.endMs)
            assertEquals(eLine.primary?.agentIds, aLine.primary?.agentIds)
            assertEquals(eLine.primary?.fullText(), aLine.primary?.fullText())
            assertEquals(eLine.primary?.units, aLine.primary?.units)
            assertEquals(eLine.primary?.translations, aLine.primary?.translations)
            assertEquals(eLine.primary?.transliterations, aLine.primary?.transliterations)
            assertEquals(eLine.backgrounds.size, aLine.backgrounds.size)
            eLine.backgrounds.zip(aLine.backgrounds).forEach { (eBg, aBg) ->
                assertEquals(eBg.agentIds, aBg.agentIds)
                assertEquals(eBg.fullText(), aBg.fullText())
                assertEquals(eBg.units, aBg.units)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 1. UTF-8 BOM stripping across QRC / KRC / YRC / Lyricify & loader entries
    // -------------------------------------------------------------------------

    @Test
    fun qrcWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricAndOffsetFirstLines() {
        val lyricFirst = "[1000,1000]FIRST(1000,1000)\n[2500,1200]SECOND(2500,1200)"
        val offsetFirst = "[offset:150]\n$lyricFirst"

        for (raw in listOf(lyricFirst, offsetFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())
            assertEquals(1000L, loaderBom.document.lines[0].primary?.units?.single()?.startMs)
            assertEquals(2000L, loaderBom.document.lines[0].primary?.units?.single()?.endMs)

            val directNoBom = QrcDocumentReader.read(raw, testSource)!!
            val directBom = QrcDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(150L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun krcWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricOffsetAndLanguageFirstLines() {
        val langJson = """{"content":[{"type":1,"lyricContent":[["第一句"],["第二句"]]}]}"""
        val langHeader = "[language:${Base64.getEncoder().encodeToString(langJson.toByteArray(Charsets.UTF_8))}]"
        val body = "[1000,1000]<0,1000,0>FIRST\n[2500,1200]<0,1200,0>SECOND"

        val lyricFirst = "$body\n$langHeader"
        val offsetFirst = "[offset:-200]\n$body\n$langHeader"
        val languageFirst = "$langHeader\n$body"

        for (raw in listOf(lyricFirst, offsetFirst, languageFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())
            val firstTr = loaderBom.document.lines[0].primary?.translations?.firstOrNull()?.fullText()
            assertEquals("第一句", firstTr)

            val directNoBom = KrcDocumentReader.read(raw, testSource)!!
            val directBom = KrcDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(-200L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun yrcWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricAndOffsetFirstLines() {
        val lyricFirst = "[1000,1000](1000,1000,0)FIRST\n[2500,1200](2500,1200,0)SECOND"
        val offsetFirst = "[offset:300]\n$lyricFirst"

        for (raw in listOf(lyricFirst, offsetFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())

            val directNoBom = YrcDocumentReader.read(raw, testSource)!!
            val directBom = YrcDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(300L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun lyricifyWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricAndOffsetFirstLines() {
        val lyricFirst = "[0]FIRST(1000,1000)\n[2]SECOND(2500,1200)"
        val offsetFirst = "[offset:75]\n$lyricFirst"

        for (raw in listOf(lyricFirst, offsetFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals(listOf("v1"), loaderBom.document.lines[0].primary?.agentIds)
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())
            assertEquals(listOf("v2"), loaderBom.document.lines[1].primary?.agentIds)

            val directNoBom = LyricifyDocumentReader.read(raw, testSource)!!
            val directBom = LyricifyDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(75L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun bomBeforeHtmlWrapperAndPlainTextFallbackAreStrippedCleanly() {
        val wrapped = "\uFEFF<html><body>[00:01.00]A<br>[00:02.00]B</body></html>"
        val loaded = LyricDocumentLoader.load(wrapped, testSource)!!
        assertEquals(listOf("A", "B"), loaded.document.lines.map { it.primary?.fullText() })

        val plain = LyricDocumentLoader.loadPlainTextFallback("\uFEFFHello\nWorld", testSource)!!
        assertEquals(listOf("Hello", "World"), plain.document.lines.map { it.primary?.fullText() })
    }

    @Test
    fun bomOnlyModificationOnDiskIsDetectedAsConflictDuringPreSaveReverification() {
        val tempDir = Files.createTempDirectory("pr4-phase4-bom-conflict").toFile()
        try {
            val lrcFile = File(tempDir, "song.lrc")
            val bodyBytes = "[1000,1000]FIRST(1000,1000)\n[2500,1200]SECOND(2500,1200)".toByteArray(Charsets.UTF_8)
            val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bodyBytes

            // Case 1: Opened with BOM, external tool strips BOM
            lrcFile.writeBytes(bomBytes)
            val readWithBom = LyricsSidecarStorage.readFileWithDigest(lrcFile)!!
            val sourceWithBom = LyricSource.ExternalFile(
                path = lrcFile.absolutePath,
                displayName = lrcFile.name,
                contentDigest = readWithBom.rawBytesDigest
            )
            val targetIdentity = sourceWithBom.toWriteTargetIdentity()!!
            val expectedWithBom = WriteTargetSnapshot(
                target = targetIdentity,
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.Occupied(digest = readWithBom.rawBytesDigest)
            )
            lrcFile.writeBytes(bodyBytes)
            val reinspectedNoBom = WriteTargetSnapshot(
                target = targetIdentity,
                intent = WriteIntent.OVERWRITE,
                inspection = LyricsSidecarStorage.inspectFileTarget(lrcFile)
            )
            assertNotEquals(
                (expectedWithBom.inspection as TargetInspectionResult.Occupied).digest,
                (reinspectedNoBom.inspection as TargetInspectionResult.Occupied).digest
            )
            assertEquals(
                TargetVerificationOutcome.CONFLICT,
                verifyTargetSnapshot(expectedWithBom, reinspectedNoBom)
            )

            // Case 2: Opened without BOM, external tool adds BOM
            val readNoBom = LyricsSidecarStorage.readFileWithDigest(lrcFile)!!
            val expectedNoBom = WriteTargetSnapshot(
                target = targetIdentity,
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.Occupied(digest = readNoBom.rawBytesDigest)
            )
            lrcFile.writeBytes(bomBytes)
            val reinspectedWithBom = WriteTargetSnapshot(
                target = targetIdentity,
                intent = WriteIntent.OVERWRITE,
                inspection = LyricsSidecarStorage.inspectFileTarget(lrcFile)
            )
            assertEquals(
                TargetVerificationOutcome.CONFLICT,
                verifyTargetSnapshot(expectedNoBom, reinspectedWithBom)
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun bomQrcInLrcFileForceOverwrittenAsTtmlPreservesFirstLineAndEditedSecondLine() = runBlocking {
        val tempDir = Files.createTempDirectory("pr4-phase4-bom-qrc-overwrite").toFile()
        try {
            val lrcFile = File(tempDir, "AAAReview4.lrc")
            val qrcText = "[1000,1000]FIRST(1000,1000)\n[2500,1200]SECOND(2500,1200)"
            val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                qrcText.toByteArray(Charsets.UTF_8)
            lrcFile.writeBytes(bomBytes)

            val read = LyricsSidecarStorage.readFileWithDigest(lrcFile)!!
            val source = LyricSource.ExternalFile(
                path = lrcFile.absolutePath,
                displayName = lrcFile.name,
                contentDigest = read.rawBytesDigest
            )
            val loaded = LyricDocumentLoader.load(read.content, source)!!
            assertEquals(LyricFormat.QRC, loaded.document.sourceFormat)
            assertEquals(listOf("FIRST", "SECOND"), loaded.document.lines.map { it.primary?.fullText() })

            val session = LyricEditSession(loaded)
            val secondLineId = session.state.document.lines[1].id
            session.updateWordText(secondLineId, 0, "SECOND789")

            val storage = object : LyricEditStorage {
                override suspend fun inspectOriginalBypassingCache(source: LyricSource): WriteTargetSnapshot? {
                    val target = source.toWriteTargetIdentity() ?: return null
                    val file = File((source as LyricSource.ExternalFile).path)
                    return WriteTargetSnapshot(
                        target = target,
                        intent = WriteIntent.OVERWRITE,
                        inspection = LyricsSidecarStorage.inspectFileTarget(file)
                    )
                }

                override suspend fun inspectAudioTagTarget(songPath: String, tagKey: String): TargetInspectionResult =
                    TargetInspectionResult.Empty

                override suspend fun writeToOriginal(source: LyricSource, output: PreparedOutput): WriteTargetResult {
                    val external = source as LyricSource.ExternalFile
                    val bytes = output.text.toByteArray(Charsets.UTF_8)
                    File(external.path).writeBytes(bytes)
                    val digest = LyricsSidecarStorage.sha256HexBytes(bytes)
                    return WriteTargetResult.Success(
                        updatedSource = external.copy(contentDigest = digest),
                        newContentDigest = digest
                    )
                }

                override suspend fun writeToNewAudioTag(songPath: String, output: PreparedOutput): WriteTargetResult =
                    WriteTargetResult.Failure("unused")

                override suspend fun writeToExportUri(uri: String, output: PreparedOutput): WriteTargetResult =
                    WriteTargetResult.Failure("unused")

                override suspend fun invalidateCaches(songPath: String) = Unit
            }

            val coordinator = LyricEditCoordinator(storage)
            val songPath = File(tempDir, "AAAReview4.flac").absolutePath
            val openedSnapshot = OriginalSnapshot(
                source = source,
                contentDigest = read.rawBytesDigest
            )
            val firstDecision = coordinator.requestSaveOriginal(
                state = session.state,
                openedSnapshot = openedSnapshot,
                songPath = songPath
            )
            assertTrue(
                "Expected ConfirmLossyOverwrite for QRC->TTML, got $firstDecision",
                firstDecision is SaveDecision.ConfirmLossyOverwrite
            )
            val confirm = firstDecision as SaveDecision.ConfirmLossyOverwrite
            assertEquals(ExportFormat.TTML, confirm.forceOutput.format)

            val savedDecision = coordinator.executeForceOverwrite(
                source = source,
                forceOutput = confirm.forceOutput,
                songPath = songPath,
                expectedOriginalSnapshot = confirm.expectedOriginalSnapshot,
                recommendedCopy = confirm.recommendedCopy,
                forceDestination = confirm.forceDestination,
                expectedTargetSnapshot = confirm.expectedTargetSnapshot
            )
            assertTrue("Expected Saved, got $savedDecision", savedDecision is SaveDecision.Saved)
            val saved = savedDecision as SaveDecision.Saved
            assertEquals(ExportFormat.TTML, saved.format)

            // Independently read back from disk and verify both lines + timings
            val reloadedText = lrcFile.readText(Charsets.UTF_8)
            val reloaded = LyricDocumentLoader.load(reloadedText, source)!!
            assertEquals(LyricFormat.TTML, reloaded.document.sourceFormat)
            assertEquals(2, reloaded.document.lines.size)
            assertEquals("FIRST", reloaded.document.lines[0].primary?.fullText())
            assertEquals(1000L, reloaded.document.lines[0].startMs)
            assertEquals(2000L, reloaded.document.lines[0].endMs)
            assertEquals("SECOND789", reloaded.document.lines[1].primary?.fullText())
            assertEquals(2500L, reloaded.document.lines[1].startMs)
            assertEquals(3700L, reloaded.document.lines[1].endMs)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // 2. PluginLyricsMatchSessionStore coroutine hoisting & cancellation guards
    // -------------------------------------------------------------------------

    @Test
    fun searchSurvivesCancelDiscardConfirmRemountAndPreservesEditedCandidate() = runTest {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore(this)
        val song = sampleSong()
        store.ensureSession(song)

        // Seed an edited candidate so discard-confirm is active
        val hitOld = sampleHit("old", "Hanabi")
        val origDoc = LyricDocumentLoader.load("[00:01.00]Old", testSource)!!.document
        val editedDoc = LyricDocumentLoader.load("[00:01.00]Old456", testSource)!!.document
        val fetchToken = store.beginCandidateFetch(hitOld)!!
        store.completeCandidateFetch(
            token = fetchToken,
            hit = hitOld,
            rawResult = pluginLrcResult("[00:01.00]Old"),
            document = origDoc,
            defaultFormat = PluginLyricsRenderFormat.PLAIN_LRC
        )
        val editReq = store.createEditorRequestForSelectedCandidate()!!
        assertTrue(
            store.applyEditorResult(
                MatchCandidateEditResult(
                    token = editReq.token,
                    matchSessionId = editReq.matchSessionId,
                    songIdentity = editReq.songIdentity,
                    candidateKey = editReq.candidateKey,
                    baseDocumentVersion = editReq.documentVersion,
                    updatedDocument = editedDoc
                )
            )
        )
        store.setShowPreviewSheet(false)
        assertTrue(store.state.value!!.hasEditedUnappliedCandidate)

        // Start a slow search
        val searchGate = CompletableDeferred<List<PluginSearchHit>>()
        val hitNew = sampleHit("new", "NEW")
        val searchJob = store.launchSearch(
            query = "Hanabi X",
            emptyMessage = "No results",
            searchAction = { searchGate.await() }
        )!!
        runCurrent()
        assertTrue(store.state.value!!.loading)
        assertTrue(searchJob.isActive)

        // User hits system back -> discard confirm -> taps Cancel (remounts sheet)
        var closed = false
        store.requestDismiss { closed = true }
        assertFalse(closed)
        assertTrue(store.state.value!!.showDiscardConfirm)
        val nonceBefore = store.state.value!!.sheetRemountNonce
        store.cancelDiscardConfirm()
        assertEquals(nonceBefore + 1, store.state.value!!.sheetRemountNonce)
        assertFalse(store.state.value!!.showDiscardConfirm)

        // In-flight search must still be active and complete cleanly
        assertTrue(searchJob.isActive)
        searchGate.complete(listOf(hitNew))
        advanceUntilIdle()

        val finalState = store.state.value!!
        assertFalse(finalState.loading)
        assertEquals(listOf(hitNew), finalState.results)
        assertTrue(finalState.hasEditedUnappliedCandidate)
        assertEquals(
            "Old456",
            finalState.candidates[PluginLyricsMatchSessionStore.candidateKeyFor(hitOld)]
                ?.confirmedDocument?.lines?.single()?.primary?.fullText()
        )
    }

    @Test
    fun candidateFetchSurvivesCancelDiscardConfirmRemountAndPreservesEditedCandidate() = runTest {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore(this)
        val song = sampleSong()
        store.ensureSession(song)

        val hitA = sampleHit("A", "Alpha")
        val hitB = sampleHit("B", "Beta")
        val docA = LyricDocumentLoader.load("[00:01.00]Alpha", testSource)!!.document
        val editedA = LyricDocumentLoader.load("[00:01.00]Alpha456", testSource)!!.document
        val tokenA = store.beginCandidateFetch(hitA)!!
        store.completeCandidateFetch(
            token = tokenA,
            hit = hitA,
            rawResult = pluginLrcResult("[00:01.00]Alpha"),
            document = docA,
            defaultFormat = PluginLyricsRenderFormat.PLAIN_LRC
        )
        val reqA = store.createEditorRequestForSelectedCandidate()!!
        store.applyEditorResult(
            MatchCandidateEditResult(
                token = reqA.token,
                matchSessionId = reqA.matchSessionId,
                songIdentity = reqA.songIdentity,
                candidateKey = reqA.candidateKey,
                baseDocumentVersion = reqA.documentVersion,
                updatedDocument = editedA
            )
        )
        store.setShowPreviewSheet(false)

        // Start a slow fetch for hitB
        val fetchGate = CompletableDeferred<PluginLyricsResult?>()
        val fetchJob = store.launchCandidateFetch(
            hit = hitB,
            fetchFailedMessage = "Fetch failed",
            fetchAction = { fetchGate.await() }
        )!!
        runCurrent()
        assertTrue(store.state.value!!.fetchingLyrics)
        assertTrue(fetchJob.isActive)

        // Trigger discard confirm + cancel (remount)
        store.requestDismiss {}
        store.cancelDiscardConfirm()
        assertTrue(fetchJob.isActive)

        // Complete fetch for hitB
        fetchGate.complete(pluginLrcResult("[00:02.00]Beta"))
        advanceUntilIdle()

        val finalState = store.state.value!!
        assertFalse(finalState.fetchingLyrics)
        assertTrue(finalState.showPreviewSheet)
        assertEquals(hitB, finalState.selectedHit)
        assertEquals(
            "Alpha456",
            finalState.candidates[PluginLyricsMatchSessionStore.candidateKeyFor(hitA)]
                ?.confirmedDocument?.lines?.single()?.primary?.fullText()
        )
    }

    @Test
    fun concurrentSearchAndCandidateFetchCancelStaleRequestsWithoutClearingNewLoadingState() = runTest {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore(this)
        store.ensureSession(sampleSong())

        val hit1 = sampleHit("1", "First")
        val hit2 = sampleHit("2", "Second")

        // Concurrent searches: search1 cancelled when search2 starts; search2 stays loading until its own gate resolves
        val gate1 = CompletableDeferred<List<PluginSearchHit>>()
        val gate2 = CompletableDeferred<List<PluginSearchHit>>()
        val job1 = store.launchSearch("q1", "empty") { gate1.await() }!!
        runCurrent()
        val job2 = store.launchSearch("q2", "empty") { gate2.await() }!!
        runCurrent()

        assertTrue(job1.isCancelled)
        assertTrue(job2.isActive)
        assertTrue("Cancelling stale search must not clear new search loading state", store.state.value!!.loading)

        gate2.complete(listOf(hit2))
        advanceUntilIdle()
        assertFalse(store.state.value!!.loading)
        assertEquals(listOf(hit2), store.state.value!!.results)

        // Concurrent candidate fetches: fetch1 cancelled when fetch2 starts; fetch2 stays fetchingLyrics until resolved
        val fetchGate1 = CompletableDeferred<PluginLyricsResult?>()
        val fetchGate2 = CompletableDeferred<PluginLyricsResult?>()
        val fetchJob1 = store.launchCandidateFetch(hit1, "failed") { fetchGate1.await() }!!
        runCurrent()
        val fetchJob2 = store.launchCandidateFetch(hit2, "failed") { fetchGate2.await() }!!
        runCurrent()

        assertTrue(fetchJob1.isCancelled)
        assertTrue(fetchJob2.isActive)
        assertTrue("Cancelling stale candidate fetch must not clear new fetchingLyrics state", store.state.value!!.fetchingLyrics)
        assertEquals(hit2, store.state.value!!.fetchingHit)

        fetchGate2.complete(pluginLrcResult("[00:03.00]Second lyric"))
        advanceUntilIdle()
        assertFalse(store.state.value!!.fetchingLyrics)
        assertEquals(hit2, store.state.value!!.selectedHit)
        assertTrue(store.state.value!!.showPreviewSheet)
        assertFalse(store.state.value!!.candidates.containsKey(PluginLyricsMatchSessionStore.candidateKeyFor(hit1)))
    }

    @Test
    fun externalCancellationOfMatchingTokenResetsLoadingAndClearSessionCancelsActiveJobs() = runTest {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore(this)
        store.ensureSession(sampleSong())

        val searchGate = CompletableDeferred<List<PluginSearchHit>>()
        val searchJob = store.launchSearch("q", "empty") { searchGate.await() }!!
        runCurrent()
        assertTrue(store.state.value!!.loading)

        // Direct cancellation while token is still current resets loading cleanly
        searchJob.cancel()
        advanceUntilIdle()
        assertFalse(store.state.value!!.loading)

        val hit = sampleHit("1", "One")
        val fetchGate = CompletableDeferred<PluginLyricsResult?>()
        val fetchJob = store.launchCandidateFetch(hit, "failed") { fetchGate.await() }!!
        runCurrent()
        assertTrue(store.state.value!!.fetchingLyrics)

        fetchJob.cancel()
        advanceUntilIdle()
        assertFalse(store.state.value!!.fetchingLyrics)
        assertNull(store.state.value!!.fetchingHit)

        // clearSession cancels both in-flight search and candidate fetch jobs
        val activeSearch = store.launchSearch("q2", "empty") { CompletableDeferred<List<PluginSearchHit>>().await() }!!
        val activeFetch = store.launchCandidateFetch(hit, "failed") { CompletableDeferred<PluginLyricsResult?>().await() }!!
        runCurrent()
        assertTrue(activeSearch.isActive)
        assertTrue(activeFetch.isActive)

        store.clearSession()
        advanceUntilIdle()
        assertTrue(activeSearch.isCancelled)
        assertTrue(activeFetch.isCancelled)
        assertNull(store.state.value)
    }

    // -------------------------------------------------------------------------
    // 3. ExportFormat -> LyricFormat mapping helper
    // -------------------------------------------------------------------------

    @Test
    fun exportFormatToLyricFormatMapsAllFormatsAccurately() {
        assertEquals(LyricFormat.TTML, ExportFormat.TTML.toLyricFormat())
        assertEquals(LyricFormat.LRC, ExportFormat.LRC.toLyricFormat())
        assertEquals(LyricFormat.ELRC, ExportFormat.ELRC.toLyricFormat())
        assertEquals(LyricFormat.ELRC, ExportFormat.WORD_LRC.toLyricFormat())
    }
}
