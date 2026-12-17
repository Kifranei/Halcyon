package com.ella.music.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ella.music.LyricTimingEditorActivity
import com.ella.music.data.ExternalUriResolver
import com.ella.music.data.isContentAudioSource
import com.ella.music.data.model.Song
import java.io.File
import org.json.JSONObject

/** Launches the editor in the current task without making [Song] Parcelable. */
internal data class ExternalLyricsReadTarget(
    val song: Song,
    val copiedToCache: Boolean
)

internal object LyricTimingEditorLauncher {
    private const val EXTRA_SONG = "lyric_timing_song"
    private const val EXTRA_PREFER_TTML = "lyric_timing_prefer_ttml"
    private const val EXTRA_MATCH_EDIT_TOKEN = "lyric_timing_match_edit_token"

    fun createIntent(
        context: Context,
        song: Song,
        preferTtmlOverride: Boolean? = null
    ): Intent = Intent(context, LyricTimingEditorActivity::class.java)
        .putExtra(EXTRA_SONG, song.toEditorJson().toString())
        .apply {
            if (preferTtmlOverride != null) {
                putExtra(EXTRA_PREFER_TTML, preferTtmlOverride)
            }
        }

    fun createMatchCandidateIntent(
        context: Context,
        token: String
    ): Intent = Intent(context, LyricTimingEditorActivity::class.java)
        .putExtra(EXTRA_MATCH_EDIT_TOKEN, token)

    fun matchEditTokenFrom(intent: Intent): String? =
        intent.getStringExtra(EXTRA_MATCH_EDIT_TOKEN)?.takeIf { it.isNotBlank() }

    fun songFrom(context: Context, intent: Intent): Song? = runCatching {
        intent.getStringExtra(EXTRA_SONG)?.let(::JSONObject)?.toSong()
    }.getOrNull() ?: context.songFromExternalAudioToolIntent(intent)

    fun preferTtmlOverrideFrom(intent: Intent): Boolean? =
        if (intent.hasExtra(EXTRA_PREFER_TTML)) intent.getBooleanExtra(EXTRA_PREFER_TTML, false) else null

    fun isExternalLaunch(intent: Intent): Boolean =
        !intent.hasExtra(EXTRA_SONG) && !intent.hasExtra(EXTRA_MATCH_EDIT_TOKEN)

    suspend fun lyricsReadTargetFromExternal(
        context: Context,
        intent: Intent,
        song: Song
    ): ExternalLyricsReadTarget {
        if (!isExternalLaunch(intent) || !song.path.isContentAudioSource()) {
            return ExternalLyricsReadTarget(song = song, copiedToCache = false)
        }
        val resolved = ExternalUriResolver(context).resolveForPlayback(
            uri = Uri.parse(song.path),
            grantFlags = intent.flags,
            preferredName = song.fileName
        )
        val readPath = if (resolved.playbackUri.scheme.equals("file", ignoreCase = true)) {
            resolved.playbackUri.path.orEmpty()
        } else {
            resolved.playbackUri.toString()
        }
        return ExternalLyricsReadTarget(
            song = song.copy(
                path = readPath,
                fileSize = if (resolved.copiedToCache) File(readPath).length() else song.fileSize
            ),
            copiedToCache = resolved.copiedToCache
        )
    }

    private fun Song.toEditorJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("artist", artist)
        .put("album", album)
        .put("albumId", albumId)
        .put("duration", duration)
        .put("path", path)
        .put("fileName", fileName)
        .put("fileSize", fileSize)
        .put("mimeType", mimeType)
        .put("dateAdded", dateAdded)
        .put("dateModified", dateModified)
        .put("trackNumber", trackNumber)
        .put("discNumber", discNumber)
        .put("albumArtist", albumArtist)
        .put("genre", genre)
        .put("year", year)
        .put("composer", composer)
        .put("arranger", arranger)
        .put("lyricist", lyricist)
        .put("coverUrl", coverUrl)
        .put("onlineSource", onlineSource)
        .put("onlineId", onlineId)
    .put("onlineMvId", onlineMvId)
        .put("onlineLyrics", onlineLyrics)
        .put("onlineLyricTranslation", onlineLyricTranslation)
        .put("onlineLyricPronunciation", onlineLyricPronunciation)

    private fun JSONObject.toSong(): Song = Song(
        id = optLong("id"),
        title = optString("title"),
        artist = optString("artist"),
        album = optString("album"),
        albumId = optLong("albumId"),
        duration = optLong("duration"),
        path = optString("path"),
        fileName = optString("fileName"),
        fileSize = optLong("fileSize"),
        mimeType = optString("mimeType"),
        dateAdded = optLong("dateAdded"),
        dateModified = optLong("dateModified"),
        trackNumber = optInt("trackNumber"),
        discNumber = optInt("discNumber"),
        albumArtist = optString("albumArtist"),
        genre = optString("genre"),
        year = optString("year"),
        composer = optString("composer"),
        arranger = optString("arranger"),
        lyricist = optString("lyricist"),
        coverUrl = optString("coverUrl"),
        onlineSource = optString("onlineSource"),
        onlineId = optString("onlineId"),
        onlineMvId = optString("onlineMvId"),
        onlineLyrics = optString("onlineLyrics"),
        onlineLyricTranslation = optString("onlineLyricTranslation"),
        onlineLyricPronunciation = optString("onlineLyricPronunciation")
    )
}
