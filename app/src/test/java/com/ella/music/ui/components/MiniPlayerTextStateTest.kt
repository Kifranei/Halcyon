package com.ella.music.ui.components

import com.ella.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerTextStateTest {
    private val song = Song(
        id = 1L,
        title = "Song",
        artist = "Artist",
        album = "Album",
        albumId = 2L,
        duration = 180_000L,
        path = "/music/song.flac",
        fileName = "song.flac"
    )

    @Test
    fun `original-only lyric keeps song metadata as a fixed secondary row`() {
        val state = rememberMiniPlayerTextState(song, lyricText = "Original lyric", lyricTranslation = null)

        assertEquals("Song - Artist", state.secondary)
        assertFalse(state.scrollSecondary)
    }

    @Test
    fun `translated lyric allows the secondary lyric row to animate and scroll`() {
        val state = rememberMiniPlayerTextState(song, lyricText = "Original lyric", lyricTranslation = "Translation")

        assertEquals("Translation", state.secondary)
        assertTrue(state.scrollSecondary)
    }

    @Test
    fun `primary key stays stable when only secondary switches between translation artist and background`() {
        val translationState = MiniPlayerTextState(
            songId = song.id,
            primary = "Lead line",
            secondary = "Line translation",
            showingLyric = true,
            scrollSecondary = true,
            highlightSecondaryWithProgress = false,
            primaryIsExplicit = false,
            secondaryIsExplicit = false
        )
        val backgroundState = translationState.copy(
            secondary = "(Trailing echo)",
            highlightSecondaryWithProgress = true
        )
        val artistState = translationState.copy(
            secondary = "Song - Artist",
            scrollSecondary = false
        )

        assertEquals(translationState.primaryTransitionKey(), backgroundState.primaryTransitionKey())
        assertEquals(artistState.primaryTransitionKey(), backgroundState.primaryTransitionKey())
        assertNotEquals(translationState.secondaryTransitionKey(), backgroundState.secondaryTransitionKey())
        assertNotEquals(artistState.secondaryTransitionKey(), backgroundState.secondaryTransitionKey())
    }

    @Test
    fun `secondary transition style crossfades when primary stays unchanged and slides on line changes`() {
        val translationState = MiniPlayerTextState(
            songId = song.id,
            primary = "Lead line",
            secondary = "Line translation",
            showingLyric = true,
            scrollSecondary = true,
            highlightSecondaryWithProgress = false,
            primaryIsExplicit = false,
            secondaryIsExplicit = false
        )
        val backgroundState = translationState.copy(
            secondary = "(Trailing echo)",
            highlightSecondaryWithProgress = true
        )
        val artistState = translationState.copy(
            secondary = "Song - Artist",
            scrollSecondary = false
        )
        val nextArtistState = artistState.copy(primary = "Next lead line")
        val nextTranslatedState = translationState.copy(
            primary = "Next lead line",
            secondary = "Next translation"
        )

        // Translation <-> trailing background while primary is unchanged -> CROSSFADE.
        assertEquals(
            MiniPlayerSecondaryTransitionStyle.CROSSFADE,
            resolveMiniPlayerSecondaryTransitionStyle(translationState, backgroundState)
        )
        assertEquals(
            MiniPlayerSecondaryTransitionStyle.CROSSFADE,
            resolveMiniPlayerSecondaryTransitionStyle(backgroundState, translationState)
        )

        // Artist metadata <-> trailing background while primary is unchanged -> CROSSFADE.
        assertEquals(
            MiniPlayerSecondaryTransitionStyle.CROSSFADE,
            resolveMiniPlayerSecondaryTransitionStyle(artistState, backgroundState)
        )
        assertEquals(
            MiniPlayerSecondaryTransitionStyle.CROSSFADE,
            resolveMiniPlayerSecondaryTransitionStyle(backgroundState, artistState)
        )

        // Static non-scrolling metadata unchanged across primary lyric changes -> NONE.
        assertEquals(
            MiniPlayerSecondaryTransitionStyle.NONE,
            resolveMiniPlayerSecondaryTransitionStyle(artistState, nextArtistState)
        )

        // Normal lyric line change -> SLIDE.
        assertEquals(
            MiniPlayerSecondaryTransitionStyle.SLIDE,
            resolveMiniPlayerSecondaryTransitionStyle(translationState, nextTranslatedState)
        )
    }
}
