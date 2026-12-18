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
import java.io.File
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricSaveFormatTest {

    @Test
    fun bomQrcInLrcFileForceOverwrittenAsTtmlPreservesFirstLineAndEditedSecondLine() = runBlocking {
        val tempDir = Files.createTempDirectory("lyrics-save-bom-qrc-overwrite").toFile()
        try {
            val lrcFile = File(tempDir, "bom-qrc.lrc")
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
            val songPath = File(tempDir, "bom-qrc.flac").absolutePath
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

    @Test
    fun exportFormatToLyricFormatMapsAllFormatsAccurately() {
        assertEquals(LyricFormat.TTML, ExportFormat.TTML.toLyricFormat())
        assertEquals(LyricFormat.LRC, ExportFormat.LRC.toLyricFormat())
        assertEquals(LyricFormat.ELRC, ExportFormat.ELRC.toLyricFormat())
        assertEquals(LyricFormat.ELRC, ExportFormat.WORD_LRC.toLyricFormat())
    }
}
