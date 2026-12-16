package com.ella.music.viewmodel

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.ui.components.ExternalLyricsReadTarget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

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

    private fun drainMainLooperUntil(predicate: () -> Boolean) {
        val looper = Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(200) {
            looper.idle()
            if (predicate()) return
            Thread.sleep(10)
        }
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

        drainMainLooperUntil { vm.uiState.value.isLoading }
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
        drainMainLooperUntil { !vm.uiState.value.isLoading }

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

        drainMainLooperUntil { vm.uiState.value.isLoading }
        assertTrue(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.editState.isBlankDraftMode)

        vm.updateDraftRawText("ignored while loading")
        assertEquals("", vm.uiState.value.editState.draftRawText)

        gate.complete(ExternalLyricsReadTarget(song = song, copiedToCache = false))
        drainMainLooperUntil { !vm.uiState.value.isLoading }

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

        drainMainLooperUntil { vm.uiState.value.isLoading }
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
        drainMainLooperUntil { !newVm.uiState.value.isLoading }
        newVm.updateDraftRawText("New line")
        newVm.confirmBlankDraft()
        newVm.stampStartAt(1_000L)
        newVm.requestSaveOriginal()
        drainMainLooperUntil { newVm.uiState.value.dialog is EditorDialogState.ReadOnlyTargetChoice }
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
        drainMainLooperUntil { !cacheVm.uiState.value.isLoading }
        cacheVm.shiftSelected(100L)
        cacheVm.requestSaveOriginal()
        drainMainLooperUntil { cacheVm.uiState.value.dialog is EditorDialogState.ReadOnlyTargetChoice }
        val cacheDialog = cacheVm.uiState.value.dialog as EditorDialogState.ReadOnlyTargetChoice
        assertFalse(cacheDialog.isNewLyrics)
    }
}
