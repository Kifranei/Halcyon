package com.ella.music.ui.category

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.ella.music.R
import com.ella.music.data.CustomCategoryConfigStore
import com.ella.music.data.CustomMetadataCategory
import com.ella.music.data.customCategoryIsAlbum
import com.ella.music.data.customCategoryTagKey
import com.ella.music.data.model.Album
import com.ella.music.data.model.Song
import com.ella.music.data.model.formatPlaybackDuration
import com.ella.music.ui.components.toFastIndexSection
import com.ella.music.ui.folder.musicSortKey
import com.ella.music.ui.listmodel.SortDirection
import com.ella.music.ui.listmodel.releaseDateSortKeyOrNull
import com.ella.music.ui.listmodel.sortedByReleaseDate
import com.ella.music.viewmodel.MetadataCategoryItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class MetadataCategorySortMode {
    Name,
    NameDesc,
    SongCount,
    AlbumCount,
    Duration,
    DateModified,
    DateModifiedAsc,
    SongCountAsc,
    AlbumCountAsc,
    DurationAsc,
    AlbumArtist,
    AlbumArtistDesc,
    Artist,
    ArtistDesc,
    Composer,
    ComposerDesc,
    ReleaseDate,
    ReleaseDateAsc
}

internal enum class MetadataCategorySortField {
    Name,
    SongCount,
    AlbumCount,
    Duration,
    DateModified,
    AlbumArtist,
    Artist,
    Composer,
    ReleaseDate
}

@Composable
internal fun MetadataCategorySortField.displayLabel(type: String): String {
    val context = LocalContext.current
    return when (this) {
        MetadataCategorySortField.Name -> if (type == "year") {
            context.getString(R.string.category_year)
        } else {
            context.getString(R.string.category_sort_name)
        }
        MetadataCategorySortField.SongCount -> context.getString(R.string.playlist_sort_song_count)
        MetadataCategorySortField.AlbumCount -> if (type in PERSON_METADATA_CATEGORY_TYPES) {
            context.getString(R.string.category_sort_participating_albums)
        } else {
            context.getString(R.string.category_sort_album_count)
        }
        MetadataCategorySortField.Duration -> context.getString(R.string.playlist_sort_duration)
        MetadataCategorySortField.DateModified -> context.getString(R.string.playlist_song_sort_date_modified)
        MetadataCategorySortField.AlbumArtist -> context.getString(R.string.custom_category_merge_album_artist)
        MetadataCategorySortField.Artist -> context.getString(R.string.category_artist)
        MetadataCategorySortField.Composer -> context.getString(R.string.category_composer)
        MetadataCategorySortField.ReleaseDate -> context.getString(R.string.custom_category_merge_date)
    }
}

private fun customAlbumMergeFields(type: String): List<String>? {
    val key = customCategoryTagKey(type) ?: return null
    if (!customCategoryIsAlbum(key)) return null
    return CustomCategoryConfigStore.category(type)?.albumMergeFields
}

internal fun MetadataCategorySortMode.availableFor(type: String): Boolean {
    return when (this) {
        MetadataCategorySortMode.DateModified,
        MetadataCategorySortMode.DateModifiedAsc -> type == "folder"
        MetadataCategorySortMode.AlbumArtist,
        MetadataCategorySortMode.AlbumArtistDesc ->
            customAlbumMergeFields(type)?.contains(CustomMetadataCategory.MERGE_ALBUM_ARTIST) == true
        MetadataCategorySortMode.Artist,
        MetadataCategorySortMode.ArtistDesc ->
            customAlbumMergeFields(type)?.contains(CustomMetadataCategory.MERGE_ARTIST) == true
        MetadataCategorySortMode.Composer,
        MetadataCategorySortMode.ComposerDesc ->
            customAlbumMergeFields(type)?.contains(CustomMetadataCategory.MERGE_COMPOSER) == true
        MetadataCategorySortMode.ReleaseDate,
        MetadataCategorySortMode.ReleaseDateAsc ->
            customAlbumMergeFields(type)?.contains(CustomMetadataCategory.MERGE_DATE) == true
        else -> true
    }
}

@Composable
internal fun MetadataCategorySortMode.displayLabel(type: String): String =
    com.ella.music.ui.components.sortLabel(
        field = sortField().displayLabel(type),
        descending = isDescending()
    )

internal fun List<MetadataCategoryItem>.sortedForCategory(
    type: String,
    mode: MetadataCategorySortMode
): List<MetadataCategoryItem> {
    fun MetadataCategoryItem.nameSortKey(): String =
        (if (type == "folder") name.substringAfterLast('/').ifBlank { name } else name).musicSortKey()
    return when (mode) {
        MetadataCategorySortMode.Name -> sortedBy { it.nameSortKey() }
        MetadataCategorySortMode.NameDesc -> if (type == "year") {
            sortedByDescending { it.name.toIntOrNull() ?: Int.MIN_VALUE }
        } else {
            sortedByDescending { it.nameSortKey() }
        }
        MetadataCategorySortMode.SongCount -> sortedByDescending { it.songCount }
        MetadataCategorySortMode.SongCountAsc -> sortedBy { it.songCount }
        MetadataCategorySortMode.AlbumCount -> sortedByDescending { it.albumCount }
        MetadataCategorySortMode.AlbumCountAsc -> sortedBy { it.albumCount }
        MetadataCategorySortMode.Duration -> sortedByDescending { it.duration }
        MetadataCategorySortMode.DurationAsc -> sortedBy { it.duration }
        MetadataCategorySortMode.DateModified -> sortedByDescending { it.dateModified }
        MetadataCategorySortMode.DateModifiedAsc -> sortedBy { it.dateModified }
        MetadataCategorySortMode.AlbumArtist -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.albumArtist.isNullOrBlank() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.representativeSong?.albumArtist.orEmpty().musicSortKey() }
        )
        MetadataCategorySortMode.AlbumArtistDesc -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.albumArtist.isNullOrBlank() }
                .thenByDescending(String.CASE_INSENSITIVE_ORDER) { it.representativeSong?.albumArtist.orEmpty().musicSortKey() }
        )
        MetadataCategorySortMode.Artist -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.artist.isNullOrBlank() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.representativeSong?.artist.orEmpty().musicSortKey() }
        )
        MetadataCategorySortMode.ArtistDesc -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.artist.isNullOrBlank() }
                .thenByDescending(String.CASE_INSENSITIVE_ORDER) { it.representativeSong?.artist.orEmpty().musicSortKey() }
        )
        MetadataCategorySortMode.Composer -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.composer.isNullOrBlank() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.representativeSong?.composer.orEmpty().musicSortKey() }
        )
        MetadataCategorySortMode.ComposerDesc -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.composer.isNullOrBlank() }
                .thenByDescending(String.CASE_INSENSITIVE_ORDER) { it.representativeSong?.composer.orEmpty().musicSortKey() }
        )
        MetadataCategorySortMode.ReleaseDate -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.releaseDateSortKeyOrNull() == null }
                .thenByDescending { it.representativeSong?.releaseDateSortKeyOrNull() ?: Int.MIN_VALUE }
        )
        MetadataCategorySortMode.ReleaseDateAsc -> sortedWith(
            compareBy<MetadataCategoryItem> { it.representativeSong?.releaseDateSortKeyOrNull() == null }
                .thenBy { it.representativeSong?.releaseDateSortKeyOrNull() ?: Int.MAX_VALUE }
        )
    }
}

internal fun MetadataCategorySortMode.sortField(): MetadataCategorySortField = when (this) {
    MetadataCategorySortMode.Name,
    MetadataCategorySortMode.NameDesc -> MetadataCategorySortField.Name
    MetadataCategorySortMode.SongCount,
    MetadataCategorySortMode.SongCountAsc -> MetadataCategorySortField.SongCount
    MetadataCategorySortMode.AlbumCount,
    MetadataCategorySortMode.AlbumCountAsc -> MetadataCategorySortField.AlbumCount
    MetadataCategorySortMode.Duration,
    MetadataCategorySortMode.DurationAsc -> MetadataCategorySortField.Duration
    MetadataCategorySortMode.DateModified,
    MetadataCategorySortMode.DateModifiedAsc -> MetadataCategorySortField.DateModified
    MetadataCategorySortMode.AlbumArtist,
    MetadataCategorySortMode.AlbumArtistDesc -> MetadataCategorySortField.AlbumArtist
    MetadataCategorySortMode.Artist,
    MetadataCategorySortMode.ArtistDesc -> MetadataCategorySortField.Artist
    MetadataCategorySortMode.Composer,
    MetadataCategorySortMode.ComposerDesc -> MetadataCategorySortField.Composer
    MetadataCategorySortMode.ReleaseDate,
    MetadataCategorySortMode.ReleaseDateAsc -> MetadataCategorySortField.ReleaseDate
}

internal fun MetadataCategorySortMode.isDescending(): Boolean = when (this) {
    MetadataCategorySortMode.NameDesc,
    MetadataCategorySortMode.SongCount,
    MetadataCategorySortMode.AlbumCount,
    MetadataCategorySortMode.Duration,
    MetadataCategorySortMode.DateModified,
    MetadataCategorySortMode.AlbumArtistDesc,
    MetadataCategorySortMode.ArtistDesc,
    MetadataCategorySortMode.ComposerDesc,
    MetadataCategorySortMode.ReleaseDate -> true
    else -> false
}

internal fun MetadataCategorySortField.toMode(descending: Boolean): MetadataCategorySortMode = when (this) {
    MetadataCategorySortField.Name -> if (descending) MetadataCategorySortMode.NameDesc else MetadataCategorySortMode.Name
    MetadataCategorySortField.SongCount -> if (descending) MetadataCategorySortMode.SongCount else MetadataCategorySortMode.SongCountAsc
    MetadataCategorySortField.AlbumCount -> if (descending) MetadataCategorySortMode.AlbumCount else MetadataCategorySortMode.AlbumCountAsc
    MetadataCategorySortField.Duration -> if (descending) MetadataCategorySortMode.Duration else MetadataCategorySortMode.DurationAsc
    MetadataCategorySortField.DateModified -> if (descending) MetadataCategorySortMode.DateModified else MetadataCategorySortMode.DateModifiedAsc
    MetadataCategorySortField.AlbumArtist -> if (descending) MetadataCategorySortMode.AlbumArtistDesc else MetadataCategorySortMode.AlbumArtist
    MetadataCategorySortField.Artist -> if (descending) MetadataCategorySortMode.ArtistDesc else MetadataCategorySortMode.Artist
    MetadataCategorySortField.Composer -> if (descending) MetadataCategorySortMode.ComposerDesc else MetadataCategorySortMode.Composer
    MetadataCategorySortField.ReleaseDate -> if (descending) MetadataCategorySortMode.ReleaseDate else MetadataCategorySortMode.ReleaseDateAsc
}

internal fun MetadataCategoryItem.matchesCategorySearch(query: String, type: String): Boolean {
    return name.contains(query, ignoreCase = true) ||
        (type == "folder" && name.substringAfterLast('/').contains(query, ignoreCase = true))
}

@Composable
internal fun MetadataCategoryItem.categorySortSummary(sortMode: MetadataCategorySortMode): String {
    val context = LocalContext.current
    return when (sortMode) {
        MetadataCategorySortMode.AlbumCount,
        MetadataCategorySortMode.AlbumCountAsc -> context.getString(R.string.category_album_count_detail, albumCount)
        MetadataCategorySortMode.Duration,
        MetadataCategorySortMode.DurationAsc -> duration.formatDuration()
        else -> context.getString(R.string.category_song_count_card, songCount)
    }
}

@Composable
internal fun MetadataCategoryItem.folderSortSummary(sortMode: MetadataCategorySortMode): String {
    val context = LocalContext.current
    return when (sortMode) {
        MetadataCategorySortMode.AlbumCount,
        MetadataCategorySortMode.AlbumCountAsc -> context.getString(R.string.category_album_count_detail, albumCount)
        MetadataCategorySortMode.Duration,
        MetadataCategorySortMode.DurationAsc -> duration.formatDuration()
        MetadataCategorySortMode.DateModified,
        MetadataCategorySortMode.DateModifiedAsc -> dateModified.formatDateTimeText(context)
        else -> context.getString(R.string.analytics_song_count_value, songCount)
    }
}

@Composable
internal fun MetadataCategoryItem.personSortSummary(
    sortMode: MetadataCategorySortMode,
    compact: Boolean = false
): String {
    val context = LocalContext.current
    return when (sortMode) {
        MetadataCategorySortMode.Duration,
        MetadataCategorySortMode.DurationAsc -> context.getString(
            if (compact) R.string.category_person_sort_duration_compact else R.string.category_person_sort_duration,
            duration.formatDuration(),
            albumCount
        )
        else -> context.getString(
            if (compact) R.string.category_person_sort_compact else R.string.category_person_sort,
            songCount,
            albumCount
        )
    }
}

@Composable
internal fun MetadataCategoryItem.customAlbumSortSummary(
    sortMode: MetadataCategorySortMode,
    compact: Boolean,
    cardStyle: Boolean,
    mergeFields: List<String>
): String {
    val context = LocalContext.current
    val song = representativeSong
    val songCountText = context.getString(
        if (compact) R.string.custom_category_count else R.string.category_song_count_card,
        songCount
    )
    val albumCountText = context.getString(
        if (compact) R.string.custom_category_album_count else R.string.category_album_count_detail,
        albumCount
    )
    if (cardStyle) {
        return when (sortMode.sortField()) {
            MetadataCategorySortField.Name,
            MetadataCategorySortField.SongCount -> songCountText
            MetadataCategorySortField.AlbumCount -> albumCountText
            MetadataCategorySortField.Duration -> duration.formatDuration()
            MetadataCategorySortField.AlbumArtist -> song?.albumArtist?.takeIf(String::isNotBlank) ?: songCountText
            MetadataCategorySortField.Artist -> song?.artist?.takeIf(String::isNotBlank) ?: songCountText
            MetadataCategorySortField.Composer -> song?.composer?.takeIf(String::isNotBlank) ?: songCountText
            MetadataCategorySortField.ReleaseDate -> song?.year?.takeIf(String::isNotBlank) ?: songCountText
            MetadataCategorySortField.DateModified -> songCountText
        }
    }

    fun mergedValue(field: String, value: String?): String? =
        if (field in mergeFields) value?.trim()?.takeIf(String::isNotEmpty) else null

    val albumArtist = mergedValue(CustomMetadataCategory.MERGE_ALBUM_ARTIST, song?.albumArtist)
    val artist = mergedValue(CustomMetadataCategory.MERGE_ARTIST, song?.artist)
    val composer = mergedValue(CustomMetadataCategory.MERGE_COMPOSER, song?.composer)
    val releaseDate = mergedValue(CustomMetadataCategory.MERGE_DATE, song?.year)
    val personValues = listOfNotNull(albumArtist, artist, composer)
    val metadataValues = listOfNotNull(releaseDate, albumArtist, artist, composer)
    val albums = if (albumCount >= 2) listOf(albumCountText) else emptyList()

    return when (sortMode.sortField()) {
        MetadataCategorySortField.Duration ->
            (listOf(duration.formatDuration()) + albums + metadataValues).joinToString(" · ")
        MetadataCategorySortField.AlbumArtist,
        MetadataCategorySortField.Artist,
        MetadataCategorySortField.Composer ->
            (personValues + listOfNotNull(releaseDate) + listOf(songCountText) + albums).joinToString(" · ")
        else ->
            (listOf(songCountText) + albums + metadataValues).joinToString(" · ")
    }
}

internal enum class MetadataDetailSongSortMode {
    AlbumTrack,
    Title,
    FileName,
    Duration,
    YearAsc,
    YearDesc,
    DateAdded,
    DateAddedAsc,
    DateModified,
    DateModifiedAsc,
    AlbumTrackDesc,
    TitleDesc,
    FileNameDesc,
    DurationAsc,
    Random
}

internal fun MetadataDetailSongSortMode.isDescending(): Boolean = when (this) {
    MetadataDetailSongSortMode.AlbumTrackDesc,
    MetadataDetailSongSortMode.TitleDesc,
    MetadataDetailSongSortMode.FileNameDesc,
    MetadataDetailSongSortMode.Duration,
    MetadataDetailSongSortMode.YearDesc,
    MetadataDetailSongSortMode.DateAdded,
    MetadataDetailSongSortMode.DateModified -> true
    else -> false
}

@Composable
internal fun MetadataDetailSongSortMode.label(): String {
    val context = LocalContext.current
    return context.getString(when (this) {
        MetadataDetailSongSortMode.AlbumTrack,
        MetadataDetailSongSortMode.AlbumTrackDesc -> R.string.category_sort_album_track
        MetadataDetailSongSortMode.Title,
        MetadataDetailSongSortMode.TitleDesc -> R.string.playlist_song_sort_title
        MetadataDetailSongSortMode.FileName,
        MetadataDetailSongSortMode.FileNameDesc -> R.string.playlist_song_sort_file_name
        MetadataDetailSongSortMode.Duration,
        MetadataDetailSongSortMode.DurationAsc -> R.string.playlist_sort_duration
        MetadataDetailSongSortMode.YearAsc -> R.string.playlist_song_sort_year_asc
        MetadataDetailSongSortMode.YearDesc -> R.string.playlist_song_sort_year_desc
        MetadataDetailSongSortMode.DateAdded -> R.string.playlist_song_sort_date_added
        MetadataDetailSongSortMode.DateAddedAsc -> R.string.category_sort_date_added_asc
        MetadataDetailSongSortMode.DateModified -> R.string.playlist_song_sort_date_modified
        MetadataDetailSongSortMode.DateModifiedAsc -> R.string.category_sort_date_modified_asc
        MetadataDetailSongSortMode.Random -> R.string.common_sort_random
    })
}

internal fun List<com.ella.music.data.model.Song>.sortedForMetadataDetail(
    mode: MetadataDetailSongSortMode
): List<com.ella.music.data.model.Song> {
    return when (mode) {
        MetadataDetailSongSortMode.AlbumTrack -> sortedWith(
            compareBy<com.ella.music.data.model.Song> { it.album.lowercase(Locale.ROOT) }
                .thenBy { if (it.discNumber > 0) it.discNumber else Int.MAX_VALUE }
                .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                .thenBy { it.title.lowercase(Locale.ROOT) }
        )
        MetadataDetailSongSortMode.AlbumTrackDesc -> sortedWith(
            compareByDescending<com.ella.music.data.model.Song> { it.album.lowercase(Locale.ROOT) }
                .thenByDescending { if (it.discNumber > 0) it.discNumber else Int.MIN_VALUE }
                .thenByDescending { if (it.trackNumber > 0) it.trackNumber else Int.MIN_VALUE }
                .thenByDescending { it.title.lowercase(Locale.ROOT) }
        )
        MetadataDetailSongSortMode.Title -> sortedBy { it.title.musicSortKey() }
        MetadataDetailSongSortMode.TitleDesc -> sortedByDescending { it.title.musicSortKey() }
        MetadataDetailSongSortMode.FileName -> sortedBy { song ->
            song.fileName.ifBlank { song.path.substringAfterLast('/') }.musicSortKey()
        }
        MetadataDetailSongSortMode.FileNameDesc -> sortedByDescending { song ->
            song.fileName.ifBlank { song.path.substringAfterLast('/') }.musicSortKey()
        }
        MetadataDetailSongSortMode.Duration -> sortedByDescending { it.duration }
        MetadataDetailSongSortMode.DurationAsc -> sortedBy { it.duration }
        MetadataDetailSongSortMode.YearAsc -> sortedByReleaseDate(SortDirection.Ascending)
        MetadataDetailSongSortMode.YearDesc -> sortedByReleaseDate(SortDirection.Descending)
        MetadataDetailSongSortMode.DateAdded -> sortedByDescending { it.dateAdded }
        MetadataDetailSongSortMode.DateAddedAsc -> sortedBy { it.dateAdded }
        MetadataDetailSongSortMode.DateModified -> sortedByDescending { it.dateModified }
        MetadataDetailSongSortMode.DateModifiedAsc -> sortedBy { it.dateModified }
        MetadataDetailSongSortMode.Random -> let { com.ella.music.ui.LibrarySortUiState.applyRandomSort(it) }
    }
}

internal fun MetadataCategoryItem.categoryIndexLetter(
    type: String,
    sortMode: MetadataCategorySortMode = MetadataCategorySortMode.Name
): String {
    val sortText = when (sortMode.sortField()) {
        MetadataCategorySortField.AlbumArtist -> representativeSong?.albumArtist.orEmpty()
        MetadataCategorySortField.Artist -> representativeSong?.artist.orEmpty()
        MetadataCategorySortField.Composer -> representativeSong?.composer.orEmpty()
        else -> if (type == "folder") name.substringAfterLast('/').ifBlank { name } else name
    }
    return sortText.musicSortKey().toFastIndexSection()
}

internal fun Song.metadataDetailIndexLetter(mode: MetadataDetailSongSortMode): String {
    val sortText = when (mode) {
        MetadataDetailSongSortMode.FileName,
        MetadataDetailSongSortMode.FileNameDesc -> fileName.ifBlank { path.substringAfterLast('/') }
        else -> title
    }
    return sortText.musicSortKey().toFastIndexSection()
}

internal enum class MetadataDetailTab {
    Songs,
    Albums
}

@Composable
internal fun MetadataDetailTab.label(): String {
    val context = LocalContext.current
    return context.getString(when (this) {
        MetadataDetailTab.Songs -> R.string.album_stat_songs
        MetadataDetailTab.Albums -> R.string.category_album
    })
}

internal enum class MetadataDetailAlbumSortMode {
    YearAsc,
    YearDesc,
    SongCount,
    Duration,
    Name,
    SongCountAsc,
    DurationAsc,
    NameDesc
}

@Composable
internal fun MetadataDetailSongSortMode.displayLabel(): String =
    com.ella.music.ui.components.sortLabel(label(), isDescending())

internal fun MetadataDetailAlbumSortMode.isDescending(): Boolean = when (this) {
    MetadataDetailAlbumSortMode.YearDesc,
    MetadataDetailAlbumSortMode.SongCount,
    MetadataDetailAlbumSortMode.Duration,
    MetadataDetailAlbumSortMode.NameDesc -> true
    else -> false
}

@Composable
internal fun MetadataDetailAlbumSortMode.label(): String {
    val context = LocalContext.current
    return context.getString(when (this) {
        MetadataDetailAlbumSortMode.YearAsc -> R.string.playlist_song_sort_year_asc
        MetadataDetailAlbumSortMode.YearDesc -> R.string.playlist_song_sort_year_desc
        MetadataDetailAlbumSortMode.SongCount,
        MetadataDetailAlbumSortMode.SongCountAsc -> R.string.playlist_sort_song_count
        MetadataDetailAlbumSortMode.Duration,
        MetadataDetailAlbumSortMode.DurationAsc -> R.string.playlist_sort_duration
        MetadataDetailAlbumSortMode.Name,
        MetadataDetailAlbumSortMode.NameDesc -> R.string.category_sort_album_name
    })
}

@Composable
internal fun MetadataDetailAlbumSortMode.displayLabel(): String =
    com.ella.music.ui.components.sortLabel(label(), isDescending())

internal fun List<Album>.sortedForMetadataAlbumDetail(
    mode: MetadataDetailAlbumSortMode,
    durations: Map<Long, Long>
): List<Album> {
    return when (mode) {
        MetadataDetailAlbumSortMode.YearAsc -> sortedWith(compareBy<Album> { it.releaseDateSortKey <= 0 }.thenBy { it.releaseDateSortKey }.thenBy { it.name.lowercase(Locale.ROOT) })
        MetadataDetailAlbumSortMode.YearDesc -> sortedWith(compareBy<Album> { it.releaseDateSortKey <= 0 }.thenByDescending { it.releaseDateSortKey }.thenByDescending { it.name.lowercase(Locale.ROOT) })
        MetadataDetailAlbumSortMode.SongCount -> sortedByDescending { it.songCount }
        MetadataDetailAlbumSortMode.SongCountAsc -> sortedBy { it.songCount }
        MetadataDetailAlbumSortMode.Duration -> sortedByDescending { durations[it.id] ?: 0L }
        MetadataDetailAlbumSortMode.DurationAsc -> sortedBy { durations[it.id] ?: 0L }
        MetadataDetailAlbumSortMode.Name -> sortedBy { it.name.lowercase(Locale.ROOT) }
        MetadataDetailAlbumSortMode.NameDesc -> sortedByDescending { it.name.lowercase(Locale.ROOT) }
    }
}

@Composable
internal fun String.categoryTitle(): String {
    val context = LocalContext.current
    val categories by com.ella.music.data.SettingsManager.getInstance(context).customMetadataCategories.collectAsState(initial = emptyList())
    return categories.firstOrNull { it.type == this }?.name ?: when (this) {
        "genre" -> context.getString(R.string.category_genre)
        "year" -> context.getString(R.string.category_year)
        "composer" -> context.getString(R.string.category_composer)
        "arranger" -> context.getString(R.string.category_arranger)
        "lyricist" -> context.getString(R.string.category_lyricist)
        "producer" -> context.getString(R.string.category_producer)
        "folder" -> context.getString(R.string.category_folder)
        else -> context.getString(R.string.category_general)
    }
}

@Composable
internal fun String.categoryCountSummary(count: Int): String {
    val context = LocalContext.current
    return when (this) {
        "genre" -> context.getString(R.string.category_count_genres, count)
        "composer" -> context.getString(R.string.category_count_composers, count)
        "arranger" -> context.getString(R.string.category_count_arrangers, count)
        "lyricist" -> context.getString(R.string.category_count_lyricists, count)
        "producer" -> context.getString(R.string.category_count_producers, count)
        "folder" -> context.getString(R.string.category_count_folders, count)
        "year" -> context.getString(R.string.category_count_years, count)
        else -> context.getString(R.string.category_count_general, count)
    }
}

internal fun String.usesSingleColumnCategory(): Boolean {
    return this in PERSON_METADATA_CATEGORY_TYPES || this == "folder"
}

internal fun MetadataCategorySortMode.usesSongCountSummary(): Boolean =
    this != MetadataCategorySortMode.AlbumCount &&
        this != MetadataCategorySortMode.AlbumCountAsc &&
        this != MetadataCategorySortMode.Duration &&
        this != MetadataCategorySortMode.DurationAsc

internal val PERSON_METADATA_CATEGORY_TYPES = setOf("composer", "arranger", "lyricist", "producer")

internal fun Long.formatDuration(): String {
    return formatPlaybackDuration()
}

internal fun Long.formatDateTimeText(context: android.content.Context): String {
    if (this <= 0L) return context.getString(R.string.folder_unknown_modified_time)
    val millis = if (this < 10_000_000_000L) this * 1000L else this
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
}
