package com.ella.music.data.lyrics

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
import com.ella.music.data.lyrics.edit.inspectDocumentStreamTarget
import com.ella.music.data.lyrics.edit.reloadExternalFileExact
import com.ella.music.data.lyrics.edit.toWriteTargetIdentity
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.repository.selectPlayableExternalFileLyrics
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLyricsSnapshotTest {

    private class RealExternalFileStorage(
        private var nextWriteNeedsPermission: Boolean = false
    ) : LyricEditStorage {
        var inspectCalls = 0
        var writeOriginalCalls = 0

        override suspend fun inspectOriginalBypassingCache(source: LyricSource): WriteTargetSnapshot? {
            inspectCalls++
            val target = source.toWriteTargetIdentity() ?: return null
            val inspection = when (source) {
                is LyricSource.ExternalFile -> LyricsSidecarStorage.inspectFileTarget(File(source.path))
                else -> TargetInspectionResult.Unreadable("Unsupported source in test")
            }
            return WriteTargetSnapshot(
                target = target,
                intent = WriteIntent.OVERWRITE,
                inspection = inspection
            )
        }

        override suspend fun inspectAudioTagTarget(songPath: String, tagKey: String): TargetInspectionResult =
            TargetInspectionResult.Empty

        override suspend fun writeToOriginal(source: LyricSource, output: PreparedOutput): WriteTargetResult {
            val external = source as? LyricSource.ExternalFile
                ?: return WriteTargetResult.Failure("Unsupported source")
            if (nextWriteNeedsPermission) {
                nextWriteNeedsPermission = false
                return WriteTargetResult.PermissionRequired(targetPath = external.path)
            }
            writeOriginalCalls++
            val file = File(external.path)
            val bytes = output.text.toByteArray(Charsets.UTF_8)
            file.writeBytes(bytes)
            val digest = LyricsSidecarStorage.sha256HexBytes(bytes)
            return WriteTargetResult.Success(
                updatedSource = external.copy(contentDigest = digest),
                newContentDigest = digest
            )
        }

        override suspend fun writeToNewAudioTag(songPath: String, output: PreparedOutput): WriteTargetResult =
            WriteTargetResult.Failure("Unused")

        override suspend fun writeToExportUri(uri: String, output: PreparedOutput): WriteTargetResult =
            WriteTargetResult.Failure("Unused")

        override suspend fun invalidateCaches(songPath: String) = Unit
    }

    @Test
    fun externalFileReplacedDuringOpenReturnsOldDigestAndConflictsOnReinspect() {
        val dir = Files.createTempDirectory("external-snapshot-open").toFile()
        try {
            val file = File(dir, "song.lrc").apply { writeText("[00:01.00]OLD\n") }
            val oldBytes = file.readBytes()
            val newBytes = "[00:01.00]NEW\n".toByteArray(Charsets.UTF_8)
            var opens = 0
            var closed = false
            val openStream: (File) -> InputStream = { target ->
                opens++
                val bytes = target.readBytes()
                if (opens == 1) target.writeBytes(newBytes)
                object : ByteArrayInputStream(bytes) {
                    override fun close() { closed = true; super.close() }
                }
            }
            val loaded = selectPlayableExternalFileLyrics(File(dir, "song.flac").path, preferTtml = false, openStream = openStream)!!
            val source = loaded.source as LyricSource.ExternalFile
            val snapshot = OriginalSnapshot(source, source.contentDigest)
            assertEquals("Only one open must provide both text and digest", 1, opens)
            assertTrue("The opened stream must be closed", closed)
            assertEquals("OLD", loaded.document.lines.single().primary!!.fullText())
            assertEquals(LyricsSidecarStorage.sha256HexBytes(oldBytes), snapshot.contentDigest)
            assertEquals(snapshot.contentDigest, (loaded.source as LyricSource.ExternalFile).contentDigest)
            // Opening the same path again observes the replacement, without shell tools or threads.
            val newRead = LyricsSidecarStorage.readFileWithDigest(file, openStream = openStream)!!
            assertEquals(2, opens)
            assertEquals("[00:01.00]NEW\n", newRead.content)
            assertNotEquals(snapshot.contentDigest, newRead.rawBytesDigest)
            val expected = snapshot.toWriteTargetSnapshot()!!
            val fresh = LyricsSidecarStorage.reinspectTarget(expected.target, null)
            assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(expected, fresh))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun reloadExternalFileExactUsesSingleOpenReadAndDetectsConcurrentReplacement() {
        val dir = Files.createTempDirectory("external-snapshot-open").toFile()
        try {
            val file = File(dir, "song.lrc").apply { writeText("[00:01.00]OLD\n") }
            val oldBytes = file.readBytes()
            val newBytes = "[00:01.00]NEW\n".toByteArray(Charsets.UTF_8)
            var opens = 0
            var closed = false
            val openStream: (File) -> InputStream = { target ->
                opens++
                val bytes = target.readBytes()
                if (opens == 1) target.writeBytes(newBytes)
                object : ByteArrayInputStream(bytes) {
                    override fun close() { closed = true; super.close() }
                }
            }
            val source = LyricSource.ExternalFile(file.path, file.name, formatHint = LyricFormat.LRC, contentDigest = "stale")
            val (loaded, snapshot) = reloadExternalFileExact(source, openStream = openStream)!!
            assertEquals("Only one open must provide both text and digest", 1, opens)
            assertTrue("The opened stream must be closed", closed)
            assertEquals("OLD", loaded.document.lines.single().primary!!.fullText())
            assertEquals(LyricsSidecarStorage.sha256HexBytes(oldBytes), snapshot.contentDigest)
            assertEquals(snapshot.contentDigest, (loaded.source as LyricSource.ExternalFile).contentDigest)
            // Opening the same path again observes the replacement, without shell tools or threads.
            val newRead = LyricsSidecarStorage.readFileWithDigest(file, openStream = openStream)!!
            assertEquals(2, opens)
            assertEquals("[00:01.00]NEW\n", newRead.content)
            assertNotEquals(snapshot.contentDigest, newRead.rawBytesDigest)
            val expected = snapshot.toWriteTargetSnapshot()!!
            val fresh = LyricsSidecarStorage.reinspectTarget(expected.target, null)
            assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(expected, fresh))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unchangedExternalFileSavesInPlaceSuccessfully() = runBlocking {
        val dir = Files.createTempDirectory("external-snapshot-save-ok").toFile()
        try {
            val songFile = File(dir, "song.flac")
            val lrcFile = File(dir, "song.lrc").apply {
                writeText("[00:01.00]Original Line\n", Charsets.UTF_8)
            }
            val loaded = selectPlayableExternalFileLyrics(songFile.absolutePath, preferTtml = false)!!
            val source = loaded.source as LyricSource.ExternalFile
            val openedSnapshot = OriginalSnapshot(source, source.contentDigest)

            val session = LyricEditSession(loaded)
            session.shiftLine(session.state.document.lines.first().id, 500L)

            val storage = RealExternalFileStorage()
            val coordinator = LyricEditCoordinator(storage)
            val decision = coordinator.requestSaveOriginal(
                state = session.state,
                openedSnapshot = openedSnapshot,
                songPath = songFile.absolutePath
            )
            assertTrue("Expected Saved, got $decision", decision is SaveDecision.Saved)
            assertEquals(1, storage.inspectCalls)
            assertEquals(1, storage.writeOriginalCalls)
            assertTrue(lrcFile.readText(Charsets.UTF_8).contains("[00:01.50]Original Line"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun utf8BomExternalFileOpensAndSavesWithoutFalseConflict() = runBlocking {
        val dir = Files.createTempDirectory("external-snapshot-utf8-bom").toFile()
        try {
            val songFile = File(dir, "song.flac")
            val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            val body = "[00:01.00]Hello BOM\n[00:03.00]Second Line\n".toByteArray(Charsets.UTF_8)
            val rawBytes = bom + body
            val lrcFile = File(dir, "song.lrc").apply { writeBytes(rawBytes) }

            val loaded = selectPlayableExternalFileLyrics(songFile.absolutePath, preferTtml = false)
            assertNotNull("UTF-8 BOM external LRC should load cleanly", loaded)
            val source = loaded!!.source as LyricSource.ExternalFile
            assertEquals(LyricsSidecarStorage.sha256HexBytes(rawBytes), source.contentDigest)

            val openedSnapshot = OriginalSnapshot(source, source.contentDigest)
            val freshSnapshot = LyricsSidecarStorage.reinspectTarget(
                openedSnapshot.toWriteTargetSnapshot()!!.target,
                null
            )
            assertEquals(
                TargetVerificationOutcome.ALLOW_OVERWRITE,
                verifyTargetSnapshot(openedSnapshot.toWriteTargetSnapshot(), freshSnapshot)
            )

            val session = LyricEditSession(loaded)
            session.shiftLine(session.state.document.lines.first().id, 250L)
            val storage = RealExternalFileStorage()
            val coordinator = LyricEditCoordinator(storage)
            val decision = coordinator.requestSaveOriginal(
                state = session.state,
                openedSnapshot = openedSnapshot,
                songPath = songFile.absolutePath
            )
            assertTrue("UTF-8 BOM file must not trigger false conflict, got $decision", decision is SaveDecision.Saved)
            assertEquals(1, storage.writeOriginalCalls)
            assertTrue(lrcFile.readText(Charsets.UTF_8).contains("Hello BOM"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun externalFileReplacedDuringConfirmationCountdownOrPermissionWaitBlocksWithZeroWrites() = runBlocking {
        val dir = Files.createTempDirectory("external-snapshot-replace-midflow").toFile()
        try {
            val songFile = File(dir, "song.flac")
            // Subcase A: replaced during lossy confirmation countdown
            val lrcFile = File(dir, "song.lrc").apply {
                writeText("[00:01.00]Line One\n", Charsets.UTF_8)
            }
            val loaded = selectPlayableExternalFileLyrics(songFile.absolutePath, preferTtml = false)!!
            val source = loaded.source as LyricSource.ExternalFile
            val openedSnapshot = OriginalSnapshot(source, source.contentDigest)

            val storageA = RealExternalFileStorage()
            val coordinatorA = LyricEditCoordinator(storageA)
            val forceOutput = PreparedOutput(
                format = ExportFormat.LRC,
                text = "[00:02.00]Edited Line\n",
                revision = 1L,
                targetScope = TargetScope.ORIGINAL_ONLY
            )

            // Simulate another app replacing the file while the user is on the confirmation dialog
            val externallyModifiedContent = "[00:01.00]Replaced During Countdown\n"
            lrcFile.writeText(externallyModifiedContent, Charsets.UTF_8)

            val confirmDecision = coordinatorA.executeForceOverwrite(
                source = source,
                forceOutput = forceOutput,
                songPath = songFile.absolutePath,
                expectedOriginalSnapshot = openedSnapshot,
                expectedTargetSnapshot = openedSnapshot.toWriteTargetSnapshot()
            )
            assertTrue(
                "Expected ConflictExternallyModified after countdown replacement, got $confirmDecision",
                confirmDecision is SaveDecision.ConflictExternallyModified
            )
            assertEquals(0, storageA.writeOriginalCalls)
            assertEquals(externallyModifiedContent, lrcFile.readText(Charsets.UTF_8))

            // Subcase B: replaced while waiting for write permission grant
            val lrcFileB = File(dir, "track2.lrc").apply {
                writeText("[00:01.00]Before Permission\n", Charsets.UTF_8)
            }
            val songFileB = File(dir, "track2.flac")
            val loadedB = selectPlayableExternalFileLyrics(songFileB.absolutePath, preferTtml = false)!!
            val sourceB = loadedB.source as LyricSource.ExternalFile
            val openedSnapshotB = OriginalSnapshot(sourceB, sourceB.contentDigest)

            val sessionB = LyricEditSession(loadedB)
            sessionB.shiftLine(sessionB.state.document.lines.first().id, 300L)

            val storageB = RealExternalFileStorage(nextWriteNeedsPermission = true)
            val coordinatorB = LyricEditCoordinator(storageB)
            val firstDecision = coordinatorB.requestSaveOriginal(
                state = sessionB.state,
                openedSnapshot = openedSnapshotB,
                songPath = songFileB.absolutePath
            )
            assertTrue("Expected NeedPermission, got $firstDecision", firstDecision is SaveDecision.NeedPermission)
            val pending = (firstDecision as SaveDecision.NeedPermission).pendingOp
            assertEquals(0, storageB.writeOriginalCalls)

            // External file is replaced while the permission prompt is open
            val replacedDuringPermission = "[00:01.00]Replaced During Permission Wait\n"
            lrcFileB.writeText(replacedDuringPermission, Charsets.UTF_8)

            val resumedDecision = coordinatorB.executePendingWrite(
                pendingOp = pending,
                songPath = songFileB.absolutePath,
                reverifyOriginal = true
            )
            assertTrue(
                "Expected ConflictExternallyModified after permission-wait replacement, got $resumedDecision",
                resumedDecision is SaveDecision.ConflictExternallyModified
            )
            assertEquals(0, storageB.writeOriginalCalls)
            assertEquals(replacedDuringPermission, lrcFileB.readText(Charsets.UTF_8))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun externalDocumentUriReverificationUsesStreamingInspectionWithoutBufferingFullPayload() {
        // 9 MiB synthetic stream (> 8 MiB SAF read cap) generated on-the-fly in small chunks
        val totalBytes = 9 * 1024 * 1024
        val pattern = "[00:01.00]Streamed Line\n".toByteArray(Charsets.UTF_8)
        val expectedDigest = MessageDigest.getInstance("SHA-256").let { md ->
            var remaining = totalBytes
            while (remaining > 0) {
                val len = minOf(remaining, pattern.size)
                md.update(pattern, 0, len)
                remaining -= len
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }

        val streamingResult = inspectDocumentStreamTarget {
            object : InputStream() {
                private var emitted = 0
                override fun read(): Int {
                    if (emitted >= totalBytes) return -1
                    val b = pattern[emitted % pattern.size].toInt() and 0xFF
                    emitted++
                    return b
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (emitted >= totalBytes) return -1
                    val toWrite = minOf(len, totalBytes - emitted)
                    var written = 0
                    while (written < toWrite) {
                        val patOffset = (emitted + written) % pattern.size
                        val chunk = minOf(toWrite - written, pattern.size - patOffset)
                        System.arraycopy(pattern, patOffset, b, off + written, chunk)
                        written += chunk
                    }
                    emitted += toWrite
                    return toWrite
                }
            }
        }
        assertTrue("Expected Occupied for >8 MiB stream, got $streamingResult", streamingResult is TargetInspectionResult.Occupied)
        assertEquals(expectedDigest, (streamingResult as TargetInspectionResult.Occupied).digest)

        // Empty stream -> Empty
        assertEquals(
            TargetInspectionResult.Empty,
            inspectDocumentStreamTarget { ByteArrayInputStream(ByteArray(0)) }
        )

        // Null stream -> NotFound
        assertEquals(
            TargetInspectionResult.NotFound,
            inspectDocumentStreamTarget { null }
        )

        // IOException -> Unreadable
        val unreadable = inspectDocumentStreamTarget {
            object : InputStream() {
                override fun read(): Int = throw IOException("simulated read error")
            }
        }
        assertTrue("Expected Unreadable on IOException, got $unreadable", unreadable is TargetInspectionResult.Unreadable)
    }

    @Test
    fun bomOnlyModificationOnDiskIsDetectedAsConflictDuringPreSaveReverification() {
        val tempDir = Files.createTempDirectory("lyrics-save-bom-conflict").toFile()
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
}
