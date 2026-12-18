package com.ella.music.data.lyrics

import com.ella.music.R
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
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetResult
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.audioTagValuesDigest
import com.ella.music.data.lyrics.edit.inspectAudioTagByKey
import com.ella.music.data.lyrics.edit.toWriteTargetIdentity
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.lyrics.formats.KrcDocumentReader
import com.ella.music.data.lyrics.formats.LyricifyDocumentReader
import com.ella.music.data.lyrics.formats.QrcDocumentReader
import com.ella.music.data.lyrics.formats.YrcDocumentReader
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsLine
import com.ella.music.plugin.source.PluginLyricsPayloadType
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginLyricsWord
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.plugin.source.toLyricDocument
import com.ella.music.ui.components.LyricExportLossFormatter
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import com.ella.music.viewmodel.toLyricFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PluginLyricsMatchSessionStoreTest {

    private val candidateSource = LyricSource.InMemory

    private fun candidateSong(id: Long = 42L, path: String = "/music/candidate.flac"): Song = Song(
        id = id,
        title = "Candidate",
        artist = "Artist",
        album = "Album",
        duration = 180_000L,
        path = path,
        albumId = 1L,
        fileName = path.substringAfterLast('/')
    )

    private fun candidateHit(id: String, title: String): PluginSearchHit = PluginSearchHit(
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

    private val testSource = LyricSource.Online("test")

    private fun requestSong(id: Long = 1L, path: String = "/music/song.flac"): Song = Song(
        id = id,
        title = "Song",
        artist = "Artist",
        album = "Album",
        duration = 180_000L,
        path = path,
        albumId = 1L,
        fileName = path.substringAfterLast('/')
    )

    private fun requestHit(id: String, title: String): PluginSearchHit = PluginSearchHit(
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
    fun sessionStoreRejectsOutOfOrderSearchAndCandidateCallbacksAndIncrementsRemountNonce() {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore()
        val song = requestSong()
        store.ensureSession(song)

        val hitA = requestHit("A", "Alpha")
        val hitB = requestHit("B", "Beta")
        val docA = LyricDocumentLoader.load("[00:01.00]Alpha", testSource)!!.document
        val docB = LyricDocumentLoader.load("[00:01.00]Beta", testSource)!!.document
        val emptyResult = PluginLyricsResult(emptyMap(), emptyList(), null, null)

        // 1. Out-of-order search: search 1 slow, search 2 fast -> search 1 late result/failure ignored
        val search1 = store.beginSearch("first")!!
        val search2 = store.beginSearch("second")!!
        assertTrue(store.completeSearch(search2, listOf(hitB), "empty"))
        assertFalse(store.completeSearch(search1, listOf(hitA), "empty"))
        assertFalse(store.failSearch(search1, "old error"))
        assertEquals(listOf(hitB), store.state.value!!.results)
        assertNull(store.state.value!!.message)

        // 2. Out-of-order candidate fetch: A slow, B fast -> A delayed completion & failure both ignored
        val fetchA = store.beginCandidateFetch(hitA)!!
        val fetchB = store.beginCandidateFetch(hitB)!!
        assertTrue(store.completeCandidateFetch(fetchB, hitB, emptyResult, docB, PluginLyricsRenderFormat.PLAIN_LRC))
        assertFalse(store.completeCandidateFetch(fetchA, hitA, emptyResult, docA, PluginLyricsRenderFormat.PLAIN_LRC))
        assertFalse(store.failCandidateFetch(fetchA, "stale fetch error"))
        assertEquals(hitB, store.state.value!!.selectedHit)
        assertTrue(store.state.value!!.showPreviewSheet)
        assertNull(store.state.value!!.message)
        assertFalse(store.state.value!!.candidates.containsKey(PluginLyricsMatchSessionStore.candidateKeyFor(hitA)))

        // 3. Cached candidate click invalidates in-flight remote fetch
        store.setShowPreviewSheet(false)
        val fetchA2 = store.beginCandidateFetch(hitA)!!
        assertTrue(store.openCachedCandidatePreview(hitB))
        assertFalse(store.completeCandidateFetch(fetchA2, hitA, emptyResult, docA, PluginLyricsRenderFormat.PLAIN_LRC))
        assertEquals(hitB, store.state.value!!.selectedHit)

        // 4. New search invalidates in-flight candidate fetch
        val fetchA3 = store.beginCandidateFetch(hitA)!!
        store.beginSearch("third")
        assertFalse(store.completeCandidateFetch(fetchA3, hitA, emptyResult, docA, PluginLyricsRenderFormat.PLAIN_LRC))
        assertFalse(store.state.value!!.showPreviewSheet)

        // 5. Close & reopen session invalidates old session's in-flight token
        val oldToken = store.beginCandidateFetch(hitA)!!
        store.clearSession()
        store.ensureSession(song)
        assertFalse(store.completeCandidateFetch(oldToken, hitA, emptyResult, docA, PluginLyricsRenderFormat.PLAIN_LRC))

        // 6. cancelDiscardConfirm increments sheetRemountNonce so host sheet re-expands cleanly
        val beforeNonce = store.state.value!!.sheetRemountNonce
        store.cancelDiscardConfirm()
        assertEquals(beforeNonce + 1, store.state.value!!.sheetRemountNonce)
        assertFalse(store.state.value!!.showDiscardConfirm)
    }

    @Test
    fun searchSurvivesCancelDiscardConfirmRemountAndPreservesEditedCandidate() = runTest {
        MatchCandidateEditBridge.clearAllForTest()
        val store = PluginLyricsMatchSessionStore(this)
        val song = candidateSong()
        store.ensureSession(song)

        // Seed an edited candidate so discard-confirm is active
        val hitOld = candidateHit("old", "Hanabi")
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
        val hitNew = candidateHit("new", "NEW")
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
        val song = candidateSong()
        store.ensureSession(song)

        val hitA = candidateHit("A", "Alpha")
        val hitB = candidateHit("B", "Beta")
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
        store.ensureSession(candidateSong())

        val hit1 = candidateHit("1", "First")
        val hit2 = candidateHit("2", "Second")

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
        store.ensureSession(candidateSong())

        val searchGate = CompletableDeferred<List<PluginSearchHit>>()
        val searchJob = store.launchSearch("q", "empty") { searchGate.await() }!!
        runCurrent()
        assertTrue(store.state.value!!.loading)

        // Direct cancellation while token is still current resets loading cleanly
        searchJob.cancel()
        advanceUntilIdle()
        assertFalse(store.state.value!!.loading)

        val hit = candidateHit("1", "One")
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
}
