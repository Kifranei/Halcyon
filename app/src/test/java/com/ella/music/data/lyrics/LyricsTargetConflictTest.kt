package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.audioTagValuesDigest
import com.ella.music.data.lyrics.edit.inspectAudioTagByKey
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTargetConflictTest {
    private class FakeSidecarSafClient : SidecarSafClient {
        var existenceByUri: MutableMap<String, SafDocumentExistence> = mutableMapOf()
        var contentByUri: MutableMap<String, ByteArray> = mutableMapOf()
        var createResultUri: String? = "content://tree/doc/created"
        var displayNameByUri: MutableMap<String, String?> = mutableMapOf()
        var failOutputStream = false
        var openOutputStreamCalls = 0
        val deletedUris = mutableListOf<String>()
        val writtenByUri = mutableMapOf<String, ByteArray>()

        override fun buildDocumentUriUsingTree(treeUri: String, documentId: String): String =
            "$treeUri/document/$documentId"

        override fun queryExistence(documentUri: String): SafDocumentExistence =
            existenceByUri[documentUri] ?: SafDocumentExistence.QUERY_FAILED

        override fun openInputStream(documentUri: String): InputStream? =
            contentByUri[documentUri]?.let { ByteArrayInputStream(it) }

        override fun createDocument(parentDocumentUri: String, mimeType: String, displayName: String): String? =
            createResultUri

        override fun queryDisplayName(documentUri: String): String? =
            displayNameByUri[documentUri]

        override fun deleteDocument(documentUri: String): Boolean {
            deletedUris += documentUri
            return true
        }

        override fun openOutputStream(documentUri: String): OutputStream? {
            openOutputStreamCalls++
            if (failOutputStream) return null
            return object : ByteArrayOutputStream() {
                override fun close() {
                    super.close()
                    writtenByUri[documentUri] = toByteArray()
                }
            }
        }
    }

    @Test
    fun sharedVerifyTargetSnapshotMatrixHandlesAllTransitions() {
        val fileTarget = WriteTargetIdentity.DirectFile("/music/a.lrc")
        val otherTarget = WriteTargetIdentity.DirectFile("/music/b.lrc")
        val occ1 = TargetInspectionResult.Occupied("aaa")
        val occ2 = TargetInspectionResult.Occupied("bbb")

        val createNotFound = WriteTargetSnapshot(fileTarget, WriteIntent.CREATE, TargetInspectionResult.NotFound)
        val overwriteEmpty = WriteTargetSnapshot(fileTarget, WriteIntent.OVERWRITE, TargetInspectionResult.Empty)
        val overwriteOcc1 = WriteTargetSnapshot(fileTarget, WriteIntent.OVERWRITE, occ1)
        val overwriteOcc2 = WriteTargetSnapshot(fileTarget, WriteIntent.OVERWRITE, occ2)
        val unreadable = WriteTargetSnapshot(fileTarget, WriteIntent.OVERWRITE, TargetInspectionResult.Unreadable("io"))

        assertEquals(TargetVerificationOutcome.ALLOW_CREATE, verifyTargetSnapshot(createNotFound, createNotFound))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(createNotFound, overwriteOcc1))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(createNotFound, overwriteEmpty))
        assertEquals(TargetVerificationOutcome.ALLOW_OVERWRITE, verifyTargetSnapshot(overwriteEmpty, overwriteEmpty))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(overwriteEmpty, overwriteOcc1))
        assertEquals(TargetVerificationOutcome.ALLOW_OVERWRITE, verifyTargetSnapshot(overwriteOcc1, overwriteOcc1))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(overwriteOcc1, overwriteOcc2))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(overwriteOcc1, createNotFound))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(overwriteOcc1, overwriteOcc1.copy(target = otherTarget)))
        assertEquals(TargetVerificationOutcome.UNVERIFIABLE, verifyTargetSnapshot(overwriteOcc1, unreadable))
        assertEquals(TargetVerificationOutcome.UNVERIFIABLE, verifyTargetSnapshot(unreadable, overwriteOcc1))
        assertEquals(TargetVerificationOutcome.UNVERIFIABLE, verifyTargetSnapshot(null, overwriteOcc1))
    }

    @Test
    fun safQueryFailureIsUnreadableAndNeverTreatedAsNotFoundOrOverwritten() {
        val saf = FakeSidecarSafClient()
        val tree = "content://com.android.externalstorage.documents/tree/primary:Music"
        val parentId = "primary:Music"
        val expectedUri = "$tree/document/primary:Music/song.lrc"

        // Query failed (exception or null cursor) -> Unreadable, zero output streams
        saf.existenceByUri[expectedUri] = SafDocumentExistence.QUERY_FAILED
        val failedSnap = LyricsSidecarStorage.inspectSafDocumentTarget(saf, tree, parentId, "song.lrc")
        assertTrue(failedSnap.inspection is TargetInspectionResult.Unreadable)
        assertEquals(0, saf.openOutputStreamCalls)

        // Query returns 0 rows -> NotFound with CREATE intent; then file appears before commit -> CONFLICT
        saf.existenceByUri[expectedUri] = SafDocumentExistence.NOT_FOUND
        val notFoundSnap = LyricsSidecarStorage.inspectSafDocumentTarget(saf, tree, parentId, "song.lrc")
        assertEquals(TargetInspectionResult.NotFound, notFoundSnap.inspection)
        assertEquals(WriteIntent.CREATE, notFoundSnap.intent)

        saf.existenceByUri[expectedUri] = SafDocumentExistence.EXISTS
        saf.contentByUri[expectedUri] = "[00:01.00]Appeared".toByteArray()
        val reinspected = LyricsSidecarStorage.reinspectTarget(notFoundSnap.target, saf)
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(notFoundSnap, reinspected))
        assertEquals(0, saf.openOutputStreamCalls)

        // SAF permission lost on reinspect -> UNVERIFIABLE
        saf.existenceByUri[expectedUri] = SafDocumentExistence.QUERY_FAILED
        val lostSnap = LyricsSidecarStorage.reinspectTarget(notFoundSnap.target, saf)
        assertEquals(TargetVerificationOutcome.UNVERIFIABLE, verifyTargetSnapshot(notFoundSnap, lostSnap))
    }

    @Test
    fun safCreateAutoRenameOrNullDisplayNameDeletesEmptyDocAndReturnsConflictWithZeroWrites() {
        val tree = "content://com.android.externalstorage.documents/tree/primary:Music"
        val parentId = "primary:Music"
        val createSnap = WriteTargetSnapshot(
            target = WriteTargetIdentity.NewSafDocument(tree, parentId, "song.lrc"),
            intent = WriteIntent.CREATE,
            inspection = TargetInspectionResult.NotFound
        )

        // 1. Provider auto-renamed to "song (1).lrc" -> delete & Conflict, 0 output streams
        val safRenamed = FakeSidecarSafClient().apply {
            createResultUri = "content://tree/doc/auto-renamed"
            displayNameByUri["content://tree/doc/auto-renamed"] = "song (1).lrc"
        }
        val renamedRes = LyricsSidecarStorage.executeVerifiedWrite(createSnap, "song.lrc", "[00:01.00]New", safRenamed)
        assertEquals(LyricsSidecarSaveResult.Conflict, renamedRes)
        assertEquals(listOf("content://tree/doc/auto-renamed"), safRenamed.deletedUris)
        assertEquals(0, safRenamed.openOutputStreamCalls)

        // 2. Provider returned null display name -> delete & Conflict, 0 output streams
        val safNullName = FakeSidecarSafClient().apply {
            createResultUri = "content://tree/doc/null-name"
            displayNameByUri["content://tree/doc/null-name"] = null
        }
        val nullNameRes = LyricsSidecarStorage.executeVerifiedWrite(createSnap, "song.lrc", "[00:01.00]New", safNullName)
        assertEquals(LyricsSidecarSaveResult.Conflict, nullNameRes)
        assertEquals(listOf("content://tree/doc/null-name"), safNullName.deletedUris)
        assertEquals(0, safNullName.openOutputStreamCalls)

        // 3. Exact display name match -> writes bytes and returns Saved
        val safOk = FakeSidecarSafClient().apply {
            createResultUri = "content://tree/doc/exact"
            displayNameByUri["content://tree/doc/exact"] = "song.lrc"
        }
        val okRes = LyricsSidecarStorage.executeVerifiedWrite(createSnap, "song.lrc", "[00:01.00]New", safOk)
        assertTrue(okRes is LyricsSidecarSaveResult.Saved)
        assertEquals(1, safOk.openOutputStreamCalls)
        assertEquals("[00:01.00]New", safOk.writtenByUri["content://tree/doc/exact"]?.decodeToString())

        // 4. Write stream failure on new doc -> deletes empty doc and returns NoWriteAccess
        val safFailWrite = FakeSidecarSafClient().apply {
            createResultUri = "content://tree/doc/fail-write"
            displayNameByUri["content://tree/doc/fail-write"] = "song.lrc"
            failOutputStream = true
        }
        val failRes = LyricsSidecarStorage.executeVerifiedWrite(createSnap, "song.lrc", "[00:01.00]New", safFailWrite)
        assertEquals(LyricsSidecarSaveResult.NoWriteAccess, failRes)
        assertEquals(listOf("content://tree/doc/fail-write"), safFailWrite.deletedUris)
    }

    @Test
    fun directFileExclusiveCreateDetectsConcurrentFileCreationWithoutOverwriting() {
        val tempDir = File.createTempFile("halcyon_create_test_", "").apply {
            delete()
            mkdirs()
        }
        try {
            val targetFile = File(tempDir, "song.lrc")
            val createSnap = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile(targetFile.absolutePath),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
            // Concurrent process creates file before write
            targetFile.writeText("[00:01.00]Existing Concurrent Content")
            val result = LyricsSidecarStorage.executeVerifiedWrite(createSnap, "song.lrc", "[00:01.00]New", null)
            assertEquals(LyricsSidecarSaveResult.Conflict, result)
            assertEquals("[00:01.00]Existing Concurrent Content", targetFile.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
