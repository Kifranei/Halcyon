package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.edit.TargetInspectionResult
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLyricsTargetTest {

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
}
