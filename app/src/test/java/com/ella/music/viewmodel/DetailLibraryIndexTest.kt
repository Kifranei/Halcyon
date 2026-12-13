package com.ella.music.viewmodel

import com.ella.music.data.LibraryAlbumAggregator
import com.ella.music.data.NameSplitConfigStore
import com.ella.music.data.model.Song
import com.ella.music.data.model.albumIdentityId
import com.ella.music.data.tagIdentityKey
import com.ella.music.ui.artist.selectArtistCoverSong
import com.ella.music.ui.components.selectMatchedCategoryCoverSong
import com.ella.music.ui.components.selectMetadataCategoryCoverSong
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailLibraryIndexTest {
    @Test
    fun compilationCreditsKeepAlbumScopeAndCoverPriority() = runBlocking {
        val old = NameSplitConfigStore.artistCustomSeparators
        try {
            NameSplitConfigStore.artistCustomSeparators = listOf("/")
            val duet = Song(1, "One", "A / B", "Live", 10, 100, "/1", "1", composer = "A / C")
            val solo = duet.copy(id = 2, artist = "A", path = "/2", composer = "A")
            val other = duet.copy(id = 3, artist = "B", album = "Studio", albumId = 11,
                albumArtist = "A", path = "/3", composer = "C")
            val songs = listOf(duet, solo, other)
            val albums = LibraryAlbumAggregator.toAlbums(songs)
            val index = DetailLibraryIndex(songs, albums, 0).apply { build() }
            assertEquals(listOf(duet, solo), index.tracks("A"))
            assertEquals(setOf(duet.albumIdentityId(), solo.albumIdentityId()), index.participated("A").map { it.id }.toSet())
            assertEquals(other.albumIdentityId(), index.released("A").single().id)
            assertEquals(LibraryAlbumAggregator.durationsByAlbumIdentity(songs), index.albumDurations)
            for (name in listOf("A", "B", "C")) {
                assertEquals(selectArtistCoverSong(songs, name), index.artistCover(name))
                assertEquals(
                    selectMetadataCategoryCoverSong(songs, "composer", name),
                    selectMatchedCategoryCoverSong("composer", name.tagIdentityKey(),
                        index.category("composer", name), index.albumArtistTracks(name))
                )
            }
        } finally {
            NameSplitConfigStore.artistCustomSeparators = old
        }
    }
}
