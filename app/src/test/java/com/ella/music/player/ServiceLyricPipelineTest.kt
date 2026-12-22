package com.ella.music.player

import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.data.repository.loadPlayableExternalLyricsByFormat
import com.ella.music.viewmodel.applyLyricSourceModeChange
import com.ella.music.viewmodel.lyricIdentityKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServiceLyricPipelineTest {

    private val songA = Song(
        id = 1L,
        title = "Song A",
        artist = "Artist",
        album = "Album",
        duration = 120_000L,
        path = "/music/a.mp3",
        fileName = "a.mp3",
        albumId = 1L
    )
    private val songB = Song(
        id = 2L,
        title = "Song B",
        artist = "Artist",
        album = "Album",
        duration = 180_000L,
        path = "/music/b.mp3",
        fileName = "b.mp3",
        albumId = 2L
    )

    @Before
    fun setUp() {
        PlaybackLyricStore.resetForTest()
    }

    @Test
    fun displayOnlySettingsReprojectWithoutReloadingSources() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val instanceAndSong = MutableStateFlow<Pair<Long?, Song?>>(1L to songA)
        val sourceMode = MutableStateFlow(SettingsManager.LYRIC_SOURCE_AUTO)
        val sourcePriority = MutableStateFlow(SettingsManager.DEFAULT_LYRIC_SOURCE_PRIORITY)
        val ignoreHeader = MutableStateFlow(false)
        val selection = MutableStateFlow(LyricSelectionState())
        val reloadTrigger = MutableStateFlow<Pair<String?, Long>>(null to 0L)
        val display = MutableStateFlow(ServiceLyricDisplayInputs(emptyMap(), emptyList(), false, "", false))
        val readyDuration = MutableStateFlow<Long?>(null)

        var loadCalls = 0
        val job = launch {
            collectServicePlaybackLyrics(
                instanceAndSong = instanceAndSong,
                sourceMode = sourceMode,
                sourcePriority = sourcePriority,
                ignoreHeaderTags = ignoreHeader,
                selection = selection,
                reloadTrigger = reloadTrigger,
                displayOptions = display,
                readyDurationMs = readyDuration,
                getAvailability = { MusicRepository.LyricFormatAvailability(hasTtml = false, hasPlain = true) },
                loadByFormat = { _, _ -> loadCalls++; null },
                reloadLyrics = { _, _ -> loadCalls++; null },
                getLyrics = { _, _ ->
                    loadCalls++
                    loadPlayableExternalLyricsByFormat("[00:01.00]Hello\n[00:05.00]DropMe", LyricSource.InMemory, false, false)
                },
                currentInstance = { instanceAndSong.value.first },
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher
            )
        }
        advanceUntilIdle()
        assertEquals(1, loadCalls)
        assertEquals(listOf("Hello", "DropMe"), PlaybackLyricStore.state.value.prepared.lines.map { it.text })
        val v1 = PlaybackLyricStore.state.value.version

        // Offset change: reprojects only, no reload
        display.value = display.value.copy(offsets = mapOf(songA.lyricIdentityKey() to 500L))
        advanceUntilIdle()
        assertEquals(1, loadCalls)
        assertTrue(PlaybackLyricStore.state.value.version > v1)
        assertFalse(PlaybackLyricStore.state.value.loading)

        // Blacklist change: reprojects only, no reload
        display.value = display.value.copy(blacklist = listOf("DropMe"))
        advanceUntilIdle()
        assertEquals(1, loadCalls)
        assertEquals(listOf("Hello"), PlaybackLyricStore.state.value.prepared.lines.map { it.text })

        // Opening template change: reprojects only, no reload
        display.value = display.value.copy(openingTemplate = "Intro", openingAsFallback = false)
        advanceUntilIdle()
        assertEquals(1, loadCalls)

        job.cancel()
    }

    @Test
    fun enablingIgnoreHeaderTagsReselectsNextPlayableCandidate() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val candidates = listOf("[00:01.00][kana:foo] bar", "[00:01.00]Second")
        val instanceAndSong = MutableStateFlow<Pair<Long?, Song?>>(1L to songA)
        val sourceMode = MutableStateFlow(SettingsManager.LYRIC_SOURCE_AUTO)
        val sourcePriority = MutableStateFlow(SettingsManager.DEFAULT_LYRIC_SOURCE_PRIORITY)
        val ignoreHeader = MutableStateFlow(false)
        val selection = MutableStateFlow(LyricSelectionState())
        val reloadTrigger = MutableStateFlow<Pair<String?, Long>>(null to 0L)
        val display = MutableStateFlow(ServiceLyricDisplayInputs(emptyMap(), emptyList(), false, "", false))
        val readyDuration = MutableStateFlow<Long?>(null)

        var loadCalls = 0
        val job = launch {
            collectServicePlaybackLyrics(
                instanceAndSong = instanceAndSong,
                sourceMode = sourceMode,
                sourcePriority = sourcePriority,
                ignoreHeaderTags = ignoreHeader,
                selection = selection,
                reloadTrigger = reloadTrigger,
                displayOptions = display,
                readyDurationMs = readyDuration,
                getAvailability = { MusicRepository.LyricFormatAvailability(hasTtml = false, hasPlain = true) },
                loadByFormat = { _, _ -> null },
                reloadLyrics = { _, _ -> null },
                getLyrics = { _, _ ->
                    loadCalls++
                    val ignore = ignoreHeader.value
                    candidates.firstNotNullOfOrNull { raw ->
                        loadPlayableExternalLyricsByFormat(raw, LyricSource.InMemory, false, ignore)
                    }
                },
                currentInstance = { instanceAndSong.value.first },
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher
            )
        }
        advanceUntilIdle()
        assertEquals(1, loadCalls)
        assertEquals(listOf("[kana:foo] bar"), PlaybackLyricStore.state.value.prepared.lines.map { it.text })

        ignoreHeader.value = true
        advanceUntilIdle()
        assertEquals(2, loadCalls)
        assertEquals(listOf("Second"), PlaybackLyricStore.state.value.prepared.lines.map { it.text })

        job.cancel()
    }

    @Test
    fun sourceModePriorityAndFormatOverrideEachTriggerSingleLoad() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val instanceAndSong = MutableStateFlow<Pair<Long?, Song?>>(1L to songA)
        val sourceMode = MutableStateFlow(SettingsManager.LYRIC_SOURCE_AUTO)
        val sourcePriority = MutableStateFlow(SettingsManager.DEFAULT_LYRIC_SOURCE_PRIORITY)
        val ignoreHeader = MutableStateFlow(false)
        val reloadTrigger = PlaybackLyricStore.reloadTrigger
        val display = MutableStateFlow(ServiceLyricDisplayInputs(emptyMap(), emptyList(), false, "", false))
        val readyDuration = MutableStateFlow<Long?>(null)

        var getCalls = 0
        var formatCalls = 0
        var reloadCalls = 0
        val job = launch {
            collectServicePlaybackLyrics(
                instanceAndSong = instanceAndSong,
                sourceMode = sourceMode,
                sourcePriority = sourcePriority,
                ignoreHeaderTags = ignoreHeader,
                selection = PlaybackLyricStore.selection,
                reloadTrigger = reloadTrigger,
                displayOptions = display,
                readyDurationMs = readyDuration,
                getAvailability = { MusicRepository.LyricFormatAvailability(hasTtml = true, hasPlain = true) },
                loadByFormat = { _, preferTtml ->
                    formatCalls++
                    val text = if (preferTtml) "[00:01.00]TTML" else "[00:01.00]Plain"
                    loadPlayableExternalLyricsByFormat(text, LyricSource.InMemory, false, false)
                },
                reloadLyrics = { _, _ -> reloadCalls++; null },
                getLyrics = { _, _ ->
                    getCalls++
                    loadPlayableExternalLyricsByFormat("[00:01.00]Auto", LyricSource.InMemory, false, false)
                },
                currentInstance = { instanceAndSong.value.first },
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher
            )
        }
        advanceUntilIdle()
        assertEquals(1, getCalls)
        assertEquals(0, formatCalls)
        assertEquals(0, reloadCalls)

        // Switching source mode online with no format override: atomic intent + write, zero ForceReload, 1 load.
        val beforeReloadSeq = reloadTrigger.value.second
        applyLyricSourceModeChange(
            mode = SettingsManager.LYRIC_SOURCE_EMBEDDED,
            currentSong = songA,
            serviceOnline = true,
            writeSourceMode = { sourceMode.value = it },
            reloadOffline = { reloadCalls++ }
        )
        advanceUntilIdle()
        assertEquals(2, getCalls)
        assertEquals(0, formatCalls)
        assertEquals(0, reloadCalls)
        assertEquals(beforeReloadSeq, reloadTrigger.value.second)
        assertNull(PlaybackLyricStore.selection.value.pendingSourceMode)

        // Changing priority triggers exactly 1 load.
        sourcePriority.value = "embedded_plain,external_plain,embedded_ttml,external_ttml"
        advanceUntilIdle()
        assertEquals(3, getCalls)

        // Format override for songB must NOT reload songA.
        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride(songB.lyricIdentityKey(), true))
        advanceUntilIdle()
        assertEquals(3, getCalls)
        assertEquals(0, formatCalls)

        // Format override for songA triggers exactly 1 format load.
        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride(songA.lyricIdentityKey(), false))
        advanceUntilIdle()
        assertEquals(3, getCalls)
        assertEquals(1, formatCalls)
        assertEquals(listOf("Plain"), PlaybackLyricStore.state.value.prepared.lines.map { it.text })

        // Offline source mode change still calls reloadOffline once.
        var offlineReloads = 0
        applyLyricSourceModeChange(
            mode = SettingsManager.LYRIC_SOURCE_EXTERNAL,
            currentSong = songA,
            serviceOnline = false,
            writeSourceMode = {},
            reloadOffline = { offlineReloads++ }
        )
        assertEquals(1, offlineReloads)

        job.cancel()
    }

    @Test
    fun trackSwitchHandlesBothServiceFirstAndViewModelFirstOrders() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val instanceAndSong = MutableStateFlow<Pair<Long?, Song?>>(1L to songA)
        val display = MutableStateFlow(ServiceLyricDisplayInputs(emptyMap(), emptyList(), false, "", false))
        val job = launch {
            collectServicePlaybackLyrics(
                instanceAndSong = instanceAndSong,
                sourceMode = MutableStateFlow(SettingsManager.LYRIC_SOURCE_AUTO),
                sourcePriority = MutableStateFlow(SettingsManager.DEFAULT_LYRIC_SOURCE_PRIORITY),
                ignoreHeaderTags = MutableStateFlow(false),
                selection = MutableStateFlow(LyricSelectionState()),
                reloadTrigger = MutableStateFlow(null to 0L),
                displayOptions = display,
                readyDurationMs = MutableStateFlow(null),
                getAvailability = { MusicRepository.LyricFormatAvailability(hasTtml = false, hasPlain = true) },
                loadByFormat = { _, _ -> null },
                reloadLyrics = { _, _ -> null },
                getLyrics = { song, _ ->
                    loadPlayableExternalLyricsByFormat("[00:01.00]${song.title}", LyricSource.InMemory, false, false)
                },
                currentInstance = { instanceAndSong.value.first },
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher
            )
        }
        advanceUntilIdle()
        assertEquals("Song A", selectPublishedLyricsForSong(songA.lyricIdentityKey(), PlaybackLyricStore.state.value)?.prepared?.lines?.single()?.text)

        // Order 1: Service switches to songB before ViewModel sees songB.
        instanceAndSong.value = 2L to songB
        advanceUntilIdle()
        assertNull(selectPublishedLyricsForSong(songA.lyricIdentityKey(), PlaybackLyricStore.state.value))
        assertEquals("Song B", selectPublishedLyricsForSong(songB.lyricIdentityKey(), PlaybackLyricStore.state.value)?.prepared?.lines?.single()?.text)

        // Order 2: ViewModel switches to songA before Service publishes songA.
        val vmActiveSongKey = songA.lyricIdentityKey()
        assertNull(selectPublishedLyricsForSong(vmActiveSongKey, PlaybackLyricStore.state.value))
        instanceAndSong.value = 3L to songA
        advanceUntilIdle()
        assertEquals("Song A", selectPublishedLyricsForSong(vmActiveSongKey, PlaybackLyricStore.state.value)?.prepared?.lines?.single()?.text)

        job.cancel()
    }

    @Test
    fun switchingSourceModeWithActiveFormatOverrideLoadsNewModeOnceWhenWriteSuspendsOrCompletesImmediately() = runTest {
        suspend fun verify(suspendWrite: Boolean) {
            PlaybackLyricStore.resetForTest()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val instanceAndSong = MutableStateFlow<Pair<Long?, Song?>>(1L to songA)
            val sourceMode = MutableStateFlow(SettingsManager.LYRIC_SOURCE_AUTO)
            val display = MutableStateFlow(ServiceLyricDisplayInputs(emptyMap(), emptyList(), false, "", false))
            val getModes = mutableListOf<Int>()
            var formatCalls = 0
            val job = launch {
                collectServicePlaybackLyrics(
                    instanceAndSong = instanceAndSong,
                    sourceMode = sourceMode,
                    sourcePriority = MutableStateFlow(SettingsManager.DEFAULT_LYRIC_SOURCE_PRIORITY),
                    ignoreHeaderTags = MutableStateFlow(false),
                    selection = PlaybackLyricStore.selection,
                    reloadTrigger = PlaybackLyricStore.reloadTrigger,
                    displayOptions = display,
                    readyDurationMs = MutableStateFlow(null),
                    getAvailability = { MusicRepository.LyricFormatAvailability(hasTtml = true, hasPlain = true) },
                    loadByFormat = { _, preferTtml ->
                        formatCalls++
                        val text = if (preferTtml) "[00:01.00]TTML" else "[00:01.00]Plain"
                        loadPlayableExternalLyricsByFormat(text, LyricSource.InMemory, false, false)
                    },
                    reloadLyrics = { _, _ -> null },
                    getLyrics = { _, mode ->
                        getModes += mode
                        loadPlayableExternalLyricsByFormat("[00:01.00]Mode$mode", LyricSource.InMemory, false, false)
                    },
                    currentInstance = { instanceAndSong.value.first },
                    ioDispatcher = dispatcher,
                    defaultDispatcher = dispatcher
                )
            }
            advanceUntilIdle()
            PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride(songA.lyricIdentityKey(), false))
            advanceUntilIdle()
            assertEquals(1, formatCalls)
            getModes.clear()

            applyLyricSourceModeChange(
                mode = SettingsManager.LYRIC_SOURCE_EMBEDDED,
                currentSong = songA,
                serviceOnline = true,
                writeSourceMode = {
                    if (suspendWrite) kotlinx.coroutines.delay(10L)
                    sourceMode.value = it
                },
                reloadOffline = {}
            )
            advanceUntilIdle()

            assertEquals(listOf(SettingsManager.LYRIC_SOURCE_EMBEDDED), getModes)
            assertEquals(1, formatCalls)
            assertFalse(songA.lyricIdentityKey() in PlaybackLyricStore.formatOverrides.value)
            assertNull(PlaybackLyricStore.selection.value.pendingSourceMode)
            job.cancel()
        }

        verify(suspendWrite = true)
        verify(suspendWrite = false)
    }

    @Test
    fun clearingFormatOverrideWithoutChangingSourceModeReloadsOnce() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val instanceAndSong = MutableStateFlow<Pair<Long?, Song?>>(1L to songA)
        val sourceMode = MutableStateFlow(SettingsManager.LYRIC_SOURCE_AUTO)
        val display = MutableStateFlow(ServiceLyricDisplayInputs(emptyMap(), emptyList(), false, "", false))
        val getModes = mutableListOf<Int>()
        var formatCalls = 0
        val job = launch {
            collectServicePlaybackLyrics(
                instanceAndSong = instanceAndSong,
                sourceMode = sourceMode,
                sourcePriority = MutableStateFlow(SettingsManager.DEFAULT_LYRIC_SOURCE_PRIORITY),
                ignoreHeaderTags = MutableStateFlow(false),
                selection = PlaybackLyricStore.selection,
                reloadTrigger = PlaybackLyricStore.reloadTrigger,
                displayOptions = display,
                readyDurationMs = MutableStateFlow(null),
                getAvailability = { MusicRepository.LyricFormatAvailability(hasTtml = true, hasPlain = true) },
                loadByFormat = { _, _ ->
                    formatCalls++
                    loadPlayableExternalLyricsByFormat("[00:01.00]Plain", LyricSource.InMemory, false, false)
                },
                reloadLyrics = { _, _ -> null },
                getLyrics = { _, mode ->
                    getModes += mode
                    loadPlayableExternalLyricsByFormat("[00:01.00]Auto", LyricSource.InMemory, false, false)
                },
                currentInstance = { instanceAndSong.value.first },
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher
            )
        }
        advanceUntilIdle()
        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride(songA.lyricIdentityKey(), false))
        advanceUntilIdle()
        getModes.clear()

        // Same source mode (AUTO), only clears format override -> must reselect once.
        applyLyricSourceModeChange(
            mode = SettingsManager.LYRIC_SOURCE_AUTO,
            currentSong = songA,
            serviceOnline = true,
            writeSourceMode = { sourceMode.value = it },
            reloadOffline = {}
        )
        advanceUntilIdle()

        assertEquals(listOf(SettingsManager.LYRIC_SOURCE_AUTO), getModes)
        assertEquals(1, formatCalls)
        assertFalse(songA.lyricIdentityKey() in PlaybackLyricStore.formatOverrides.value)
        assertNull(PlaybackLyricStore.selection.value.pendingSourceMode)
        job.cancel()
    }

    @Test
    fun failedSourceModeWriteClearsPendingMode() = runTest {
        var threw = false
        try {
            applyLyricSourceModeChange(
                mode = SettingsManager.LYRIC_SOURCE_EMBEDDED,
                currentSong = songA,
                serviceOnline = true,
                writeSourceMode = { error("disk full") },
                reloadOffline = {}
            )
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertNull(PlaybackLyricStore.selection.value.pendingSourceMode)
    }
}
