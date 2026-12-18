package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.repository.embeddedLyricsSelection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricEditCoordinatorTest {

    private class FakeStorage : LyricEditStorage {
        var originalInspection: TargetInspectionResult = TargetInspectionResult.Occupied("digest-1", keyValueCount = 1)
        var newTagInspection: TargetInspectionResult = TargetInspectionResult.Empty
        var writeResult: WriteTargetResult = WriteTargetResult.Success(
            updatedSource = LyricSource.ExternalFile("/tmp/a.lrc", "a.lrc", LyricFormat.LRC, "digest-2"),
            newContentDigest = "digest-2"
        )
        var readCalls = 0
        var writeOriginalCalls = 0
        var writeNewTagCalls = 0
        var writeUriCalls = 0
        val invalidatedPaths = mutableListOf<String>()

        override suspend fun inspectOriginalBypassingCache(source: LyricSource): WriteTargetSnapshot? {
            readCalls++
            val target = source.toWriteTargetIdentity() ?: return null
            return WriteTargetSnapshot(
                target = target,
                intent = WriteIntent.OVERWRITE,
                inspection = originalInspection
            )
        }

        override suspend fun inspectAudioTagTarget(songPath: String, tagKey: String): TargetInspectionResult =
            newTagInspection

        override suspend fun writeToOriginal(source: LyricSource, output: PreparedOutput): WriteTargetResult {
            writeOriginalCalls++
            return writeResult
        }

        override suspend fun writeToNewAudioTag(songPath: String, output: PreparedOutput): WriteTargetResult {
            writeNewTagCalls++
            return writeResult
        }

        override suspend fun writeToExportUri(uri: String, output: PreparedOutput): WriteTargetResult {
            writeUriCalls++
            return writeResult
        }

        override suspend fun invalidateCaches(songPath: String) {
            invalidatedPaths += songPath
        }
    }

    private fun simpleLrcSession(
        source: LyricSource = LyricSource.ExternalFile("/tmp/a.lrc", "a.lrc", LyricFormat.LRC, "digest-1"),
        findings: List<ReadFinding> = emptyList()
    ): LyricEditSession {
        val doc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine(
                    id = "L1",
                    startMs = 1000L,
                    primary = Vocal("V1", startMs = 1000L, units = listOf(TextUnit("Hello")))
                )
            )
        )
        return LyricEditSession(LoadedLyrics(doc, source, findings))
    }

    @Test
    fun unchangedDocument_performsZeroIO() = runBlocking {
        val storage = FakeStorage()
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession()

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(session.state.source, "digest-1"),
            songPath = "/tmp/a.flac"
        )
        assertEquals(SaveDecision.Unchanged, decision)
        assertEquals(0, storage.readCalls)
        assertEquals(0, storage.writeOriginalCalls)
        assertTrue(storage.invalidatedPaths.isEmpty())
    }

    @Test
    fun externallyModifiedOriginal_blocksOverwriteWithoutWriting() = runBlocking {
        val storage = FakeStorage().apply {
            originalInspection = TargetInspectionResult.Occupied("digest-CHANGED", keyValueCount = 1)
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession()
        session.shiftLine("L1", 500L)

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(session.state.source, "digest-1"),
            songPath = "/tmp/a.flac"
        )
        assertTrue("Expected ConflictExternallyModified, got $decision", decision is SaveDecision.ConflictExternallyModified)
        assertEquals(1, storage.readCalls)
        assertEquals(0, storage.writeOriginalCalls)
    }

    @Test
    fun readOnlyStppSource_cannotOverwriteInPlace() = runBlocking {
        val storage = FakeStorage()
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(source = LyricSource.EmbeddedStpp("/tmp/a.m4a", "digest-1"))
        session.shiftLine("L1", 500L)

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(session.state.source, "digest-1"),
            songPath = "/tmp/a.m4a"
        )
        assertTrue(decision is SaveDecision.ReadOnlyMustChooseTarget)
        assertEquals(0, storage.writeOriginalCalls)
    }

    @Test
    fun writableButLossySource_requestsConfirmThenAllowsForceOverwriteAndInvalidatesCache() = runBlocking {
        val storage = FakeStorage()
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(
            findings = listOf(ReadFinding(ReadFindingCode.UNREPRESENTED_STRUCTURE, blocksInPlaceOverwrite = true))
        )
        session.shiftLine("L1", 500L)

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(session.state.source, "digest-1"),
            songPath = "/tmp/a.flac"
        )
        assertTrue("Expected ConfirmLossyOverwrite, got $decision", decision is SaveDecision.ConfirmLossyOverwrite)
        assertEquals(0, storage.writeOriginalCalls)

        val confirm = decision as SaveDecision.ConfirmLossyOverwrite
        val forced = coordinator.executeForceOverwrite(
            source = session.state.source,
            forceOutput = confirm.forceOutput,
            songPath = "/tmp/a.flac"
        )
        assertTrue("Expected Saved, got $forced", forced is SaveDecision.Saved)
        assertEquals(1, storage.writeOriginalCalls)
        assertEquals(listOf("/tmp/a.flac"), storage.invalidatedPaths)
    }

    @Test
    fun permissionRequired_haltsUntilExplicitlyResumed() = runBlocking {
        val storage = FakeStorage().apply {
            writeResult = WriteTargetResult.PermissionRequired("/tmp/a.flac")
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession()
        session.shiftLine("L1", 500L)

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(session.state.source, "digest-1"),
            songPath = "/tmp/a.flac"
        )
        assertTrue(decision is SaveDecision.NeedPermission)
        assertTrue(storage.invalidatedPaths.isEmpty())

        // If user denies permission, caller simply drops pendingOp -> zero extra writes or cache invalidation.
        // If user grants permission (RESULT_OK), caller invokes executePendingWrite:
        val pending = (decision as SaveDecision.NeedPermission).pendingOp
        storage.writeResult = WriteTargetResult.Success(session.state.source, "digest-2")
        val resumed = coordinator.executePendingWrite(pending, songPath = "/tmp/a.flac")
        assertTrue(resumed is SaveDecision.Saved)
        assertEquals(listOf("/tmp/a.flac"), storage.invalidatedPaths)
    }

    @Test
    fun prepareExportCopy_succeedsEvenWhenDocumentUnchanged() {
        val storage = FakeStorage()
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession()

        val decision = coordinator.prepareExportCopy(session.state, ExportFormat.TTML)
        assertTrue("Expected ExportReadyForPicker, got $decision", decision is SaveDecision.ExportReadyForPicker)
        assertEquals(ExportFormat.TTML, (decision as SaveDecision.ExportReadyForPicker).output.format)
        assertFalse(decision.output.text.isBlank())
    }

    @Test
    fun confirmLossyOverwrite_detectsExternalModificationDuringCountdown() = runBlocking {
        val storage = FakeStorage()
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(
            findings = listOf(ReadFinding(ReadFindingCode.UNREPRESENTED_STRUCTURE, blocksInPlaceOverwrite = true))
        )
        session.shiftLine("L1", 500L)

        val snapshot = OriginalSnapshot(session.state.source, "digest-1")
        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = snapshot,
            songPath = "/tmp/a.flac"
        )
        assertTrue(decision is SaveDecision.ConfirmLossyOverwrite)
        val confirm = decision as SaveDecision.ConfirmLossyOverwrite

        // Simulate external modification while user waited for 3s countdown
        storage.originalInspection = TargetInspectionResult.Occupied("digest-EXTERNAL", keyValueCount = 1)
        val forced = coordinator.executeForceOverwrite(
            source = session.state.source,
            forceOutput = confirm.forceOutput,
            songPath = "/tmp/a.flac",
            expectedOriginalSnapshot = confirm.expectedOriginalSnapshot,
            recommendedCopy = confirm.recommendedCopy
        )
        assertTrue("Expected ConflictExternallyModified, got $forced", forced is SaveDecision.ConflictExternallyModified)
        assertEquals(0, storage.writeOriginalCalls)
    }

    @Test
    fun permissionResume_detectsExternalModificationWhileDialogWasOpen() = runBlocking {
        val storage = FakeStorage().apply {
            writeResult = WriteTargetResult.PermissionRequired("/tmp/a.flac")
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession()
        session.shiftLine("L1", 500L)

        val snapshot = OriginalSnapshot(session.state.source, "digest-1")
        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = snapshot,
            songPath = "/tmp/a.flac"
        )
        assertTrue(decision is SaveDecision.NeedPermission)
        assertEquals(1, storage.writeOriginalCalls)
        val pending = (decision as SaveDecision.NeedPermission).pendingOp

        // Simulate external edit while permission dialog was shown
        storage.originalInspection = TargetInspectionResult.Occupied("digest-CHANGED", keyValueCount = 1)
        storage.writeResult = WriteTargetResult.Success(session.state.source, "digest-2")
        val resumed = coordinator.executePendingWrite(
            pendingOp = pending,
            songPath = "/tmp/a.flac",
            reverifyOriginal = true
        )
        assertTrue("Expected ConflictExternallyModified, got $resumed", resumed is SaveDecision.ConflictExternallyModified)
        assertEquals(1, storage.writeOriginalCalls)
    }

    @Test
    fun multiValueSameKeyEmbeddedTag_requiresForceConfirmThenWrites() = runBlocking {
        val multiValueSource = LyricSource.EmbeddedTag(
            songPath = "/tmp/song.flac",
            tagKey = "LYRICS",
            valueIndex = 0,
            isDedicatedTtmlKey = false,
            isAmbiguousMergedValue = false,
            contentDigest = "digest-1",
            keyValueCount = 2
        )
        val storage = FakeStorage().apply {
            originalInspection = TargetInspectionResult.Occupied("digest-1", keyValueCount = 2)
            writeResult = WriteTargetResult.Success(multiValueSource.copy(contentDigest = "digest-2", keyValueCount = 1), "digest-2")
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(source = multiValueSource)
        session.shiftLine("L1", 500L)

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(multiValueSource, "digest-1", keyValueCount = 2),
            songPath = "/tmp/song.flac"
        )
        assertTrue("Expected ConfirmLossyOverwrite, got $decision", decision is SaveDecision.ConfirmLossyOverwrite)
        val confirm = decision as SaveDecision.ConfirmLossyOverwrite
        assertTrue(OverwriteRisk.MULTI_VALUE_SAME_KEY in confirm.overwriteRisks)
        assertEquals(0, storage.writeOriginalCalls)

        val forced = coordinator.executeForceOverwrite(
            source = multiValueSource,
            forceOutput = confirm.forceOutput,
            songPath = "/tmp/song.flac",
            expectedOriginalSnapshot = confirm.expectedOriginalSnapshot,
            recommendedCopy = confirm.recommendedCopy,
            forceDestination = confirm.forceDestination,
            expectedTargetSnapshot = confirm.expectedTargetSnapshot
        )
        assertTrue("Expected Saved, got $forced", forced is SaveDecision.Saved)
        assertEquals(1, storage.writeOriginalCalls)
    }

    @Test
    fun writeToNewAudioTag_whenTargetOccupied_requiresConfirmThenWrites() = runBlocking {
        val storage = FakeStorage().apply {
            newTagInspection = TargetInspectionResult.Occupied(digest = "old-tag-digest", keyValueCount = 1)
            writeResult = WriteTargetResult.Success(
                updatedSource = LyricSource.EmbeddedTag("/tmp/song.mp3", "LYRICS", contentDigest = "new-tag-digest"),
                newContentDigest = "new-tag-digest"
            )
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(source = LyricSource.InMemory)

        val decision = coordinator.requestWriteToNewAudioTag(
            state = session.state,
            format = ExportFormat.LRC,
            songPath = "/tmp/song.mp3"
        )
        assertTrue("Expected ConfirmLossyOverwrite, got $decision", decision is SaveDecision.ConfirmLossyOverwrite)
        val confirm = decision as SaveDecision.ConfirmLossyOverwrite
        assertTrue(OverwriteRisk.TARGET_TAG_OCCUPIED in confirm.overwriteRisks)
        assertEquals(0, storage.writeNewTagCalls)

        // If target changed while countdown was open, block overwrite
        storage.newTagInspection = TargetInspectionResult.Occupied(digest = "changed-tag-digest", keyValueCount = 1)
        val conflict = coordinator.executeForceOverwrite(
            source = session.state.source,
            forceOutput = confirm.forceOutput,
            songPath = "/tmp/song.mp3",
            expectedOriginalSnapshot = confirm.expectedOriginalSnapshot,
            recommendedCopy = confirm.recommendedCopy,
            forceDestination = confirm.forceDestination,
            expectedTargetSnapshot = confirm.expectedTargetSnapshot
        )
        assertTrue("Expected ConflictExternallyModified, got $conflict", conflict is SaveDecision.ConflictExternallyModified)
        assertEquals(0, storage.writeNewTagCalls)

        // With matching digest, overwrite succeeds
        storage.newTagInspection = TargetInspectionResult.Occupied(digest = "old-tag-digest", keyValueCount = 1)
        val forced = coordinator.executeForceOverwrite(
            source = session.state.source,
            forceOutput = confirm.forceOutput,
            songPath = "/tmp/song.mp3",
            expectedOriginalSnapshot = confirm.expectedOriginalSnapshot,
            recommendedCopy = confirm.recommendedCopy,
            forceDestination = confirm.forceDestination,
            expectedTargetSnapshot = confirm.expectedTargetSnapshot
        )
        assertTrue("Expected Saved, got $forced", forced is SaveDecision.Saved)
        assertEquals(1, storage.writeNewTagCalls)
    }

    @Test
    fun writeToNewAudioTag_unreadableTarget_allowsExportOnlyWithZeroWrites() = runBlocking {
        val storage = FakeStorage().apply {
            newTagInspection = TargetInspectionResult.Unreadable()
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(source = LyricSource.InMemory)

        val decision = coordinator.requestWriteToNewAudioTag(
            state = session.state,
            format = ExportFormat.LRC,
            songPath = "/tmp/unreadable.mp3"
        )
        assertTrue("Expected ReadOnlyMustChooseTarget, got $decision", decision is SaveDecision.ReadOnlyMustChooseTarget)
        assertFalse((decision as SaveDecision.ReadOnlyMustChooseTarget).canWriteAudioTag)
        assertEquals(0, storage.writeNewTagCalls)
    }

    @Test
    fun writeToNewAudioTag_emptyInitiallyThenOccupiedDuringPermission_blocksPostPermissionWrite() = runBlocking {
        val storage = FakeStorage().apply {
            newTagInspection = TargetInspectionResult.Empty
            writeResult = WriteTargetResult.PermissionRequired("/tmp/song.flac")
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(source = LyricSource.InMemory)

        val decision = coordinator.requestWriteToNewAudioTag(
            state = session.state,
            format = ExportFormat.LRC,
            songPath = "/tmp/song.flac"
        )
        assertTrue("Expected NeedPermission, got $decision", decision is SaveDecision.NeedPermission)
        val pending = (decision as SaveDecision.NeedPermission).pendingOp
        assertEquals(TargetInspectionResult.Empty, pending.expectedTargetSnapshot?.inspection)
        assertEquals(1, storage.writeNewTagCalls)

        // Simulate external writer populating the target tag while user was granting permission
        storage.newTagInspection = TargetInspectionResult.Occupied(digest = "external-lyrics-digest", keyValueCount = 1)
        storage.writeResult = WriteTargetResult.Success(
            updatedSource = LyricSource.EmbeddedTag("/tmp/song.flac", "LYRICS", contentDigest = "should-not-write"),
            newContentDigest = "should-not-write"
        )

        val resumed = coordinator.executePendingWrite(
            pendingOp = pending,
            songPath = "/tmp/song.flac",
            reverifyOriginal = true
        )
        assertTrue("Expected ConflictExternallyModified, got $resumed", resumed is SaveDecision.ConflictExternallyModified)
        assertEquals(1, storage.writeNewTagCalls)

        // Simulate target becoming unreadable while waiting for permission -> export only, zero writes
        storage.newTagInspection = TargetInspectionResult.Unreadable()
        val unreadableResume = coordinator.executePendingWrite(
            pendingOp = pending,
            songPath = "/tmp/song.flac",
            reverifyOriginal = true
        )
        assertTrue("Expected ReadOnlyMustChooseTarget, got $unreadableResume", unreadableResume is SaveDecision.ReadOnlyMustChooseTarget)
        assertFalse((unreadableResume as SaveDecision.ReadOnlyMustChooseTarget).canWriteAudioTag)
        assertEquals(1, storage.writeNewTagCalls)
    }

    @Test
    fun embeddedMultiValueWithTrailingNewline_matchesOpenedDigestAndTriggersLossyOverwrite() = runBlocking {
        val rawFirst = "[00:01.00]First\n[00:05.00]Line two\n"
        val rawSecond = "[00:01.00]Second\n"
        val info = AudioTagInfo(
            lyrics = rawFirst,
            customTags = mapOf("LYRICS" to listOf(rawFirst, rawSecond))
        )
        val selection = info.embeddedLyricsSelection(preferTtml = false)!!
        val openedDigest = (inspectAudioTagByKey(info, selection.tagKey ?: "LYRICS") as TargetInspectionResult.Occupied).digest
        val source = LyricSource.EmbeddedTag(
            songPath = "/tmp/multi.flac",
            tagKey = selection.tagKey ?: "LYRICS",
            valueIndex = selection.valueIndex,
            isDedicatedTtmlKey = false,
            isAmbiguousMergedValue = false,
            contentDigest = openedDigest,
            keyValueCount = selection.keyValueCount
        )

        val reread = readEmbeddedTagOriginal(info, source)
        assertTrue("Expected Content, got $reread", reread is OriginalReadResult.Content)
        val content = reread as OriginalReadResult.Content
        assertEquals(openedDigest, content.contentDigest)
        assertEquals(2, content.keyValueCount)

        val storage = FakeStorage().apply {
            originalInspection = TargetInspectionResult.Occupied(content.contentDigest, keyValueCount = content.keyValueCount)
        }
        val coordinator = LyricEditCoordinator(storage)
        val session = simpleLrcSession(source = source)
        session.shiftLine("L1", 500L)

        val decision = coordinator.requestSaveOriginal(
            state = session.state,
            openedSnapshot = OriginalSnapshot(source, openedDigest, keyValueCount = selection.keyValueCount),
            songPath = "/tmp/multi.flac"
        )
        assertTrue("Expected ConfirmLossyOverwrite, got $decision", decision is SaveDecision.ConfirmLossyOverwrite)
        assertTrue(OverwriteRisk.MULTI_VALUE_SAME_KEY in (decision as SaveDecision.ConfirmLossyOverwrite).overwriteRisks)
    }
}
