package com.ella.music.player

import com.ella.music.data.lyrics.display.PreparedPlaybackLyrics
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.*
import com.ella.music.data.model.LyricRubyPart
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PlaybackLyricStoreTest {
    @Before
    fun setUp() {
        PlaybackLyricStore.resetForTest()
    }

    @Test fun oldAsyncLyricsCannotOverwriteNewSongOrNewerLyricVersion() {
        val a = PlaybackLyricStore.begin(100, "a")
        val b = PlaybackLyricStore.begin(101, "b")
        val empty = PreparedPlaybackLyrics.EMPTY
        assertFalse(PlaybackLyricStore.publish(100, "a", empty, a))
        assertTrue(PlaybackLyricStore.publish(101, "b", empty, b))
        assertFalse(PlaybackLyricStore.publish(101, "b", empty, b))
    }

    @Test fun desktopProjectionRetainsIndividualSyllableTimesForAssociatedBackground() {
        val background = Vocal(
            id = "bg",
            startMs = 2_000,
            endMs = 3_000,
            units = listOf(
                TextUnit(
                    "命", 2_000, 3_000,
                    listOf(
                        RubyPart("い", 2_000, 2_300),
                        RubyPart("の", 2_300, 2_700),
                        RubyPart("ち", 2_700, 3_000)
                    )
                )
            )
        )
        val doc = LyricDocument(
            LyricFormat.TTML,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(
                DocumentLine(
                    "p",
                    primary = Vocal("main", startMs = 1_000, endMs = 4_000, units = listOf(TextUnit("main", 1_000, 4_000))),
                    backgrounds = listOf(background)
                )
            )
        )
        val loaded = LoadedLyrics(doc, LyricSource.InMemory)
        val prepared = preparePlaybackLyrics(loaded)
        val source = PublishedPlaybackLyrics(instance = 1, version = 1, songKey = "song", prepared = prepared)
        val (primary, companion) = source.desktopPair(0, showTranslation = true, showPronunciation = true)!!
        assertNotNull(companion)
        assertEquals(
            listOf(
                LyricRubyPart("い", 2_000, 2_300),
                LyricRubyPart("の", 2_300, 2_700),
                LyricRubyPart("ち", 2_700, 3_000)
            ),
            companion!!.parts.single().ruby
        )
        assertEquals(4_000L, primary.endMs)
        assertEquals(3_000L, companion.endMs)
    }

    @Test fun coordinatorRecordsFormatOverrideAndForceReloadIntents() {
        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride("song-1", preferTtml = false))
        assertEquals(false, PlaybackLyricStore.formatOverrides.value["song-1"])

        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride("song-1", preferTtml = null))
        assertFalse("song-1" in PlaybackLyricStore.formatOverrides.value)

        val beforeSeq = PlaybackLyricStore.reloadTrigger.value.second
        PlaybackLyricStore.submit(LyricPreparationIntent.ForceReload("song-1"))
        assertEquals("song-1", PlaybackLyricStore.reloadTrigger.value.first)
        assertTrue(PlaybackLyricStore.reloadTrigger.value.second > beforeSeq)
    }

    @Test fun applySourceModeAtomicallyClearsTargetOverrideAndSetsPendingMode() {
        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride("song-1", preferTtml = false))
        PlaybackLyricStore.submit(LyricPreparationIntent.SelectFormatOverride("song-2", preferTtml = true))

        PlaybackLyricStore.submit(LyricPreparationIntent.ApplySourceMode(mode = 2, clearOverrideSongKey = "song-1"))
        val state = PlaybackLyricStore.selection.value
        assertEquals(2, state.pendingSourceMode)
        assertFalse("song-1" in state.formatOverrides)
        assertEquals(true, state.formatOverrides["song-2"])
        assertEquals(state.formatOverrides, PlaybackLyricStore.formatOverrides.value)

        // Mismatched clear does not drop pendingSourceMode
        PlaybackLyricStore.clearPendingSourceMode(expectedMode = 1)
        assertEquals(2, PlaybackLyricStore.selection.value.pendingSourceMode)

        // Matching clear drops pendingSourceMode
        PlaybackLyricStore.clearPendingSourceMode(expectedMode = 2)
        assertNull(PlaybackLyricStore.selection.value.pendingSourceMode)
    }

    @Test fun selectPublishedLyricsHandlesServiceSwitchingAheadOfControllerAndReprojection() {
        val v1 = PlaybackLyricStore.begin(10L, "song-B", loading = true)
        assertTrue(
            PlaybackLyricStore.publish(
                instance = 10L,
                songKey = "song-B",
                prepared = PreparedPlaybackLyrics.EMPTY,
                expectedVersion = v1,
                preferTtml = true
            )
        )
        // Controller still on song-A: must not apply song-B yet.
        assertNull(selectPublishedLyricsForSong("song-A", PlaybackLyricStore.state.value))
        // Once controller catches up to song-B, combined emission matches immediately with preferTtml=true preserved.
        val matched = selectPublishedLyricsForSong("song-B", PlaybackLyricStore.state.value)
        assertNotNull(matched)
        assertEquals("song-B", matched!!.songKey)
        assertEquals(true, matched.preferTtml)

        // Display-only reprojection (e.g. offset or duration update) bumps version without setting loading=true.
        val reprojVersion = PlaybackLyricStore.begin(10L, "song-B", loading = false)
        assertFalse(PlaybackLyricStore.state.value.loading)
        assertTrue(
            PlaybackLyricStore.publish(
                instance = 10L,
                songKey = "song-B",
                prepared = PreparedPlaybackLyrics.EMPTY,
                expectedVersion = reprojVersion,
                preferTtml = true
            )
        )
        assertEquals(true, PlaybackLyricStore.state.value.preferTtml)
    }
}
