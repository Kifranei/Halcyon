package com.ella.music.ui.components

import android.content.Context
import android.widget.Toast
import com.ella.music.R
import com.ella.music.data.model.Song
import com.ella.music.data.netease.NeteaseDownloadService
import com.ella.music.data.repository.RemoteAudioCache
import com.ella.music.data.sourceplugin.SourcePluginDownloadService
import com.ella.music.data.sourceplugin.sourcePluginKeyOf

/** Which downloader a song routes to, or null when nothing can fetch it. */
internal enum class SongDownloadRoute { Netease, SourcePlugin, RemoteStream }

internal fun songDownloadRoute(song: Song): SongDownloadRoute? = when {
    song.onlineSource == "netease" && song.onlineId.isNotBlank() -> SongDownloadRoute.Netease
    sourcePluginKeyOf(song.onlineSource).isNotBlank() -> SongDownloadRoute.SourcePlugin
    RemoteAudioCache.isCacheableRemoteSong(song) -> SongDownloadRoute.RemoteStream
    else -> null
}

/**
 * Selection-mode batch download. Plain remote files (HTTP/SMB/FTP streams) go through the
 * stream cache; NetEase and source-plugin songs need their own download services — the same
 * dispatch the player's single-song download uses.
 */
internal fun downloadLibrarySongs(
    context: Context,
    songs: List<Song>,
    cacheRemoteSongs: (List<Song>) -> Unit,
) {
    val netease = ArrayList<Song>()
    val plugins = ArrayList<Song>()
    val cacheable = ArrayList<Song>()
    songs.forEach { song ->
        when (songDownloadRoute(song)) {
            SongDownloadRoute.Netease -> netease += song
            SongDownloadRoute.SourcePlugin -> plugins += song
            SongDownloadRoute.RemoteStream -> cacheable += song
            null -> {}
        }
    }
    val started = netease.size + plugins.size + cacheable.size
    if (started == 0) {
        context.toast(R.string.library_cache_nothing)
        return
    }
    val toast = if (netease.isNotEmpty() || plugins.isNotEmpty()) {
        context.getString(R.string.library_download_started, started)
    } else {
        context.getString(R.string.library_cache_started, started)
    }
    context.toast(toast)
    if (cacheable.isNotEmpty()) cacheRemoteSongs(cacheable)
    if (netease.isNotEmpty()) NeteaseDownloadService.enqueueSongs(context, netease)
    plugins.forEach { SourcePluginDownloadService.enqueue(context, it) }
}
