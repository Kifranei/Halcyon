package com.ella.music.viewmodel

import com.ella.music.data.NameSplitConfigStore
import com.ella.music.data.artistNamesForSong
import com.ella.music.data.model.Album
import com.ella.music.data.model.Song
import com.ella.music.data.model.albumIdentityId
import com.ella.music.data.splitArtistNames
import com.ella.music.data.tagIdentityKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
internal fun detailLibraryIndex(
    scope: CoroutineScope,
    songs: Flow<List<Song>>,
    albums: Flow<List<Album>>
) = combine(songs, albums, NameSplitConfigStore.revision, ::Triple)
    .mapLatest { (tracks, records, revision) ->
        withContext(Dispatchers.Default) { DetailLibraryIndex(tracks, records, revision).apply { build() } }
    }
    .stateIn(scope, SharingStarted.WhileSubscribed(30_000, replayExpirationMillis = 0), null)

/** One snapshot shared by detail routes. Preserve library order for cover tie-breaking. */
internal class DetailLibraryIndex(
    val songs: List<Song>,
    val albums: List<Album>,
    val revision: Int
) {
    private val byAlbum = mutableMapOf<Long, MutableList<Song>>()
    private val durations = mutableMapOf<Long, Long>()
    private val byArtist = mutableMapOf<String, MutableList<Song>>()
    private val byAlbumArtist = mutableMapOf<String, MutableList<Song>>()
    private val byCategory = mutableMapOf<String, MutableMap<String, MutableList<Song>>>()
    private val appearances = mutableMapOf<String, MutableList<Album>>()
    private val releases = mutableMapOf<String, MutableList<Album>>()
    private val covers = mutableMapOf<String, Pair<Int, Song>>()

    val albumSongs: Map<Long, List<Song>> get() = byAlbum
    val albumDurations: Map<Long, Long> get() = durations
    fun tracks(name: String): List<Song> = byArtist[name.tagIdentityKey()].orEmpty()
    fun albumArtistTracks(name: String): List<Song> = byAlbumArtist[name.tagIdentityKey()].orEmpty()
    fun category(type: String, name: String): List<Song> = byCategory[type]?.get(name.tagIdentityKey()).orEmpty()
    fun participated(name: String): List<Album> = appearances[name.tagIdentityKey()].orEmpty()
    fun released(name: String): List<Album> = releases[name.tagIdentityKey()].orEmpty()
    fun artistCover(name: String): Song? = covers[name.tagIdentityKey()]?.second

    suspend fun build() {
        val context = currentCoroutineContext()
        val performers = mutableMapOf<Long, MutableSet<String>>()
        val types = listOf("composer", "arranger", "lyricist", "producer", "genre", "year")
        for (song in songs) {
            context.ensureActive()
            val id = song.albumIdentityId()
            byAlbum.getOrPut(id) { mutableListOf() }.add(song)
            durations[id] = (durations[id] ?: 0L) + song.duration
            val artists = artistNamesForSong(song)
            val albumArtists = splitArtistNames(song.albumArtist)
            // Same priority as ArtistCoverPolicy: sole album artist, sole performer, then shared credits.
            fun credit(names: List<String>, albumArtist: Boolean) {
                val rank = (if (names.size == 1) 0 else 2) + (if (albumArtist) 0 else 1)
                val target = if (albumArtist) byAlbumArtist else byArtist
                for (name in names) {
                    val key = name.tagIdentityKey()
                    target.getOrPut(key) { mutableListOf() }.add(song)
                    if (!albumArtist) performers.getOrPut(id) { mutableSetOf() }.add(key)
                    if (rank < (covers[key]?.first ?: 4)) covers[key] = rank to song
                }
            }
            credit(artists, false)
            credit(albumArtists, true)
            for (type in types) {
                for (name in song.metadataCategoryNames(type)) {
                    byCategory.getOrPut(type) { mutableMapOf() }
                        .getOrPut(name.tagIdentityKey()) { mutableListOf() }.add(song)
                }
            }
        }
        for (album in albums.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })) {
            context.ensureActive()
            for (key in performers[album.id].orEmpty()) {
                appearances.getOrPut(key) { mutableListOf() }.add(album)
            }
            for (name in splitArtistNames(album.albumArtist)) {
                releases.getOrPut(name.tagIdentityKey()) { mutableListOf() }.add(album)
            }
        }
    }
}
