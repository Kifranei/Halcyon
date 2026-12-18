package com.ella.music.viewmodel

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ella.music.R
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.ui.components.ExternalLyricsReadTarget
import com.ella.music.ui.components.LyricTimingEditorLauncher
import com.ella.music.ui.components.localFilePathOrNull
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class LyricTimingEditorViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testSong(path: String): Song = Song(
        id = 101L,
        title = "Test",
        artist = "Artist",
        album = "Album",
        albumId = 1L,
        duration = 120_000L,
        path = path,
        fileName = File(path).name
    )

    private fun drainMainLooperUntil(vm: LyricTimingEditorViewModel, predicate: () -> Boolean) {
        val looper = Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(200) {
            looper.idle()
            if (predicate()) return
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for editor state; current state=${vm.uiState.value}")
    }

    @Test
    fun slowLoadWithExistingLyrics_staysInLoadingAndIgnoresInputsUntilLoaded() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        val dir = tempFolder.newFolder("existing")
        val audioFile = File(dir, "sample.flac").apply { writeBytes(byteArrayOf(0)) }
        File(dir, "sample.lrc").writeText("[00:01.00]Loaded lyric line")

        val song = testSong(audioFile.absolutePath)
        val gate = CompletableDeferred<ExternalLyricsReadTarget>()
        val vm = LyricTimingEditorViewModel(app)
        val musicRepo = MusicRepository(app)

        vm.initialize(
            song = song,
            resolveReadTarget = { gate.await() },
            preferEmbeddedLyrics = false,
            preferTtml = null,
            musicRepository = musicRepo,
            audioTagRepository = musicRepo.tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )

        drainMainLooperUntil(vm) { vm.uiState.value.isLoading }
        assertTrue(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)

        // Edits or saves attempted while still loading must be ignored.
        vm.updateDraftRawText("typed too early")
        vm.confirmBlankDraft()
        vm.requestSaveOriginal()
        assertEquals("", vm.uiState.value.editState.draftRawText)
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)
        assertEquals(EditorDialogState.None, vm.uiState.value.dialog)

        gate.complete(ExternalLyricsReadTarget(song = song, copiedToCache = false))
        drainMainLooperUntil(vm) { !vm.uiState.value.isLoading }

        assertFalse(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)
        assertEquals(1, vm.uiState.value.editState.document.lines.size)
        assertEquals("Loaded lyric line", vm.uiState.value.editState.document.lines.single().primary?.fullText())
    }

    @Test
    fun slowLoadWithNoLyrics_entersBlankModeOnlyAfterLoadCompletes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        val dir = tempFolder.newFolder("blank")
        val audioFile = File(dir, "empty.flac").apply { writeBytes(byteArrayOf(0)) }

        val song = testSong(audioFile.absolutePath)
        val gate = CompletableDeferred<ExternalLyricsReadTarget>()
        val vm = LyricTimingEditorViewModel(app)
        val musicRepo = MusicRepository(app)

        vm.initialize(
            song = song,
            resolveReadTarget = { gate.await() },
            preferEmbeddedLyrics = false,
            preferTtml = null,
            musicRepository = musicRepo,
            audioTagRepository = musicRepo.tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )

        drainMainLooperUntil(vm) { vm.uiState.value.isLoading }
        assertTrue(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)

        vm.updateDraftRawText("ignored while loading")
        assertEquals("", vm.uiState.value.editState.draftRawText)

        gate.complete(ExternalLyricsReadTarget(song = song, copiedToCache = false))
        drainMainLooperUntil(vm) { !vm.uiState.value.isLoading }

        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.editState.isBlankDraftMode)

        vm.updateDraftRawText("First line")
        assertEquals("First line", vm.uiState.value.editState.draftRawText)
        vm.confirmBlankDraft()
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)
        assertEquals(1, vm.uiState.value.editState.document.lines.size)
    }

    @Test
    fun backWhileLoading_finishesWithoutOpeningUnsavedDialog() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        val dir = tempFolder.newFolder("back")
        val audioFile = File(dir, "slow.flac").apply { writeBytes(byteArrayOf(0)) }

        val song = testSong(audioFile.absolutePath)
        val gate = CompletableDeferred<ExternalLyricsReadTarget>()
        val vm = LyricTimingEditorViewModel(app)
        val musicRepo = MusicRepository(app)

        vm.initialize(
            song = song,
            resolveReadTarget = { gate.await() },
            preferEmbeddedLyrics = false,
            preferTtml = null,
            musicRepository = musicRepo,
            audioTagRepository = musicRepo.tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )

        drainMainLooperUntil(vm) { vm.uiState.value.isLoading }
        vm.requestBack()
        val event = withTimeout(1_000L) { vm.events.first() }
        assertEquals(EditorUiEvent.Finish, event)
        gate.cancel()
    }

    @Test
    fun saveTargetDialog_distinguishesNewLyricsFromReadOnlyCacheCopy() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )

        // Case 1: New lyrics -> ReadOnlyTargetChoice(isNewLyrics = true)
        val blankDir = tempFolder.newFolder("new_save")
        val blankAudio = File(blankDir, "blank.flac").apply { writeBytes(byteArrayOf(0)) }
        val blankSong = testSong(blankAudio.absolutePath)
        val newVm = LyricTimingEditorViewModel(app)
        newVm.initialize(
            song = blankSong,
            resolveReadTarget = { ExternalLyricsReadTarget(song = blankSong, copiedToCache = false) },
            preferEmbeddedLyrics = false,
            preferTtml = null,
            musicRepository = MusicRepository(app),
            audioTagRepository = MusicRepository(app).tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )
        drainMainLooperUntil(newVm) { !newVm.uiState.value.isLoading }
        newVm.updateDraftRawText("New line")
        newVm.confirmBlankDraft()
        newVm.stampStartAt(1_000L)
        newVm.requestSaveOriginal()
        drainMainLooperUntil(newVm) { newVm.uiState.value.dialog is EditorDialogState.ReadOnlyTargetChoice }
        val newDialog = newVm.uiState.value.dialog as EditorDialogState.ReadOnlyTargetChoice
        assertTrue(newDialog.isNewLyrics)

        // Case 2: External cache copy -> ReadOnlyTargetChoice(isNewLyrics = false)
        val cacheDir = tempFolder.newFolder("cache_save")
        val cacheAudio = File(cacheDir, "cached.flac").apply { writeBytes(byteArrayOf(0)) }
        File(cacheDir, "cached.lrc").writeText("[00:01.00]Cached line")
        val cacheSong = testSong(cacheAudio.absolutePath)
        val cacheVm = LyricTimingEditorViewModel(app)
        cacheVm.initialize(
            song = cacheSong,
            resolveReadTarget = { ExternalLyricsReadTarget(song = cacheSong, copiedToCache = true) },
            preferEmbeddedLyrics = false,
            preferTtml = null,
            musicRepository = MusicRepository(app),
            audioTagRepository = MusicRepository(app).tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )
        drainMainLooperUntil(cacheVm) { !cacheVm.uiState.value.isLoading }
        cacheVm.shiftSelected(100L)
        cacheVm.requestSaveOriginal()
        drainMainLooperUntil(cacheVm) { cacheVm.uiState.value.dialog is EditorDialogState.ReadOnlyTargetChoice }
        val cacheDialog = cacheVm.uiState.value.dialog as EditorDialogState.ReadOnlyTargetChoice
        assertFalse(cacheDialog.isNewLyrics)
    }

    @Test
    fun localFilePathOrNull_handlesLocalRemoteAndContentUris() {
        assertEquals(
            "/storage/emulated/0/Music/My Song.flac",
            Uri.parse("file:///storage/emulated/0/Music/My%20Song.flac").localFilePathOrNull()
        )
        assertEquals(
            "/storage/emulated/0/Music/Line.flac",
            Uri.parse("file://localhost/storage/emulated/0/Music/Line.flac").localFilePathOrNull()
        )
        assertNull(Uri.parse("file://remote-host/share/Line.flac").localFilePathOrNull())
        assertNull(Uri.parse("content://com.android.providers.media.documents/document/audio%3A1").localFilePathOrNull())
    }

    @Test
    fun externalFileUriWithSpaces_resolvesLocalPathAndLoadsExternalLyrics() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        val dir = tempFolder.newFolder("external space")
        val audioFile = File(dir, "My Line.flac").apply { writeBytes(byteArrayOf(0)) }
        File(dir, "My Line.lrc").writeText("[00:01.00]Space line")

        val intent = Intent(Intent.ACTION_EDIT).setDataAndType(Uri.fromFile(audioFile), "audio/flac")
        val song = LyricTimingEditorLauncher.songFrom(app, intent)
        assertNotNull(song)
        assertEquals(audioFile.absolutePath, song!!.path)
        assertEquals("My Line.flac", song.fileName)

        val vm = LyricTimingEditorViewModel(app)
        val musicRepo = MusicRepository(app)
        vm.initialize(
            song = song,
            resolveReadTarget = { LyricTimingEditorLauncher.lyricsReadTargetFromExternal(app, intent, song) },
            preferEmbeddedLyrics = true,
            preferTtml = null,
            musicRepository = musicRepo,
            audioTagRepository = musicRepo.tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )

        drainMainLooperUntil(vm) { !vm.uiState.value.isLoading }
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)
        assertFalse(vm.uiState.value.isCacheCopyReadOnly)
        assertEquals(1, vm.uiState.value.editState.document.lines.size)
        assertEquals("Space line", vm.uiState.value.editState.document.lines.single().primary?.fullText())
        assertTrue(vm.uiState.value.availableSources.isNotEmpty())
    }

    @Test
    fun externalFileUri_unreadableLocalPath_emitsUnreadableToast() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        val dir = tempFolder.newFolder("missing")
        val missingAudio = File(dir, "Missing Song.flac")

        val intent = Intent(Intent.ACTION_EDIT).setDataAndType(Uri.fromFile(missingAudio), "audio/flac")
        val song = LyricTimingEditorLauncher.songFrom(app, intent)
        assertNotNull(song)
        assertEquals(missingAudio.absolutePath, song!!.path)

        val vm = LyricTimingEditorViewModel(app)
        val musicRepo = MusicRepository(app)
        vm.initialize(
            song = song,
            resolveReadTarget = { LyricTimingEditorLauncher.lyricsReadTargetFromExternal(app, intent, song) },
            preferEmbeddedLyrics = true,
            preferTtml = null,
            musicRepository = musicRepo,
            audioTagRepository = musicRepo.tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )

        drainMainLooperUntil(vm) { !vm.uiState.value.isLoading }
        val event = withTimeout(1_000L) { vm.events.first() }
        assertEquals(
            EditorUiEvent.ToastText(
                text = app.getString(R.string.lyric_timing_editor_audio_unreadable),
                longDuration = true
            ),
            event
        )
    }

    @Test
    fun forceOverwriteQrcToTtml_updatesDocumentSourceFormatAndClearsUnsavedState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        val dir = tempFolder.newFolder("qrc_bom_overwrite")
        val audioFile = File(dir, "bom-qrc.flac").apply { writeBytes(byteArrayOf(0)) }
        val qrcText = "[1000,1000]FIRST(1000,1000)\n[2500,1200]SECOND(2500,1200)"
        val lrcFile = File(dir, "bom-qrc.lrc").apply {
            writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + qrcText.toByteArray(Charsets.UTF_8))
        }

        val song = testSong(audioFile.absolutePath)
        val vm = LyricTimingEditorViewModel(app)
        val musicRepo = MusicRepository(app)
        vm.initialize(
            song = song,
            resolveReadTarget = { ExternalLyricsReadTarget(song = song, copiedToCache = false) },
            preferEmbeddedLyrics = false,
            preferTtml = null,
            musicRepository = musicRepo,
            audioTagRepository = musicRepo.tagRepository,
            writeSongTags = { _, _ -> Result.success(Unit) }
        )

        drainMainLooperUntil(vm) { !vm.uiState.value.isLoading }
        assertEquals(LyricFormat.QRC, vm.uiState.value.editState.document.sourceFormat)
        assertEquals(2, vm.uiState.value.editState.document.lines.size)
        assertEquals("FIRST", vm.uiState.value.editState.document.lines[0].primary?.fullText())
        assertEquals("SECOND", vm.uiState.value.editState.document.lines[1].primary?.fullText())

        val secondLineId = vm.uiState.value.editState.document.lines[1].id
        vm.updateWordText(secondLineId, 0, "SECOND789")
        assertTrue(vm.uiState.value.editState.hasUnsavedChanges)

        vm.requestSaveOriginal()
        drainMainLooperUntil(vm) { vm.uiState.value.dialog is EditorDialogState.LossyOverwriteConfirm }
        val confirmDialog = vm.uiState.value.dialog as EditorDialogState.LossyOverwriteConfirm
        assertTrue(com.ella.music.data.lyrics.edit.OverwriteRisk.EXTERNAL_EXTENSION_MISMATCH in confirmDialog.decision.overwriteRisks)

        vm.confirmForceOverwrite(confirmDialog.decision)
        drainMainLooperUntil(vm) { !vm.uiState.value.isSaving && vm.uiState.value.dialog == EditorDialogState.None }

        assertEquals(LyricFormat.TTML, vm.uiState.value.editState.document.sourceFormat)
        assertFalse(vm.uiState.value.editState.hasUnsavedChanges)

        val reloaded = LyricDocumentLoader.load(
            lrcFile.readText(Charsets.UTF_8),
            LyricSource.ExternalFile(lrcFile.absolutePath, lrcFile.name)
        )!!
        assertEquals(LyricFormat.TTML, reloaded.document.sourceFormat)
        assertEquals(listOf("FIRST", "SECOND789"), reloaded.document.lines.map { it.primary?.fullText() })
        assertEquals(1000L, reloaded.document.lines[0].startMs)
        assertEquals(2000L, reloaded.document.lines[0].endMs)
        assertEquals(2500L, reloaded.document.lines[1].startMs)
        assertEquals(3700L, reloaded.document.lines[1].endMs)
    }
}
