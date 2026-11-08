package com.ella.music.ui.components

import android.content.Context
import android.content.Intent
import com.ella.music.SpectrumViewerActivity
import com.ella.music.data.model.Song
import com.ella.music.data.ExternalAudioToolConfig
import com.ella.music.data.ExternalAudioToolCustomApp
import com.ella.music.data.ExternalAudioToolLaunchMode
import com.ella.music.data.SettingsManager
import com.ella.music.data.decodeExternalAudioToolCustomApps
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** Small intent bridge for the standalone spectrum activity. */
internal object SpectrumViewerLauncher {
    const val BUILTIN = "builtin"
    const val ASK_EACH_TIME = "ask_each_time"
    const val ASPECT_PRO = "aspect_pro"
    const val KASPEK = "kaspek"
    const val SALT = "salt"
    private const val EXTRA_SONG = "spectrum_song"

    fun createIntent(context: Context, song: Song): Intent = Intent(context, SpectrumViewerActivity::class.java)
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        )
        .putExtra(EXTRA_SONG, song.toSpectrumJson().toString())

    fun songFrom(context: Context, intent: Intent): Song? = runCatching {
        intent.getStringExtra(EXTRA_SONG)?.let(::JSONObject)?.toSpectrumSong()
    }.getOrNull() ?: context.songFromExternalAudioToolIntent(intent)

    val viewerIds = listOf(BUILTIN, ASPECT_PRO, KASPEK, SALT)

    suspend fun config(context: Context, customApps: List<ExternalAudioToolCustomApp>): ExternalAudioToolConfig {
        val raw = SettingsManager.getInstance(context).spectrumViewerId.first()
        return ExternalAudioToolConfig.parse(
            raw = raw,
            defaultOrder = viewerIds + customApps.map { it.id },
            defaultLaunchMode = ExternalAudioToolLaunchMode.NewTaskExcludeRecents
        )
    }

    suspend fun openSelected(context: Context, song: Song, onAskEachTime: (Song) -> Unit) {
        val settings = SettingsManager.getInstance(context)
        val customApps = decodeExternalAudioToolCustomApps(settings.externalAudioToolCustomApps.first())
        val toolConfig = config(context, customApps)
        val available = viewerIds + customApps.map { it.id }
        val configuredVisible = toolConfig.visibleIds(available).filter { it in available }
        val visible = configuredVisible.ifEmpty { available }
        if (visible.size == 1) {
            open(context, song, visible.first(), toolConfig.launchMode, customApps.firstOrNull { it.id == visible.first() })
        } else {
            onAskEachTime(song)
        }
    }

    fun open(
        context: Context,
        song: Song,
        viewerId: String,
        launchMode: ExternalAudioToolLaunchMode = ExternalAudioToolLaunchMode.NewTaskExcludeRecents,
        customApp: ExternalAudioToolCustomApp? = null
    ) {
        when {
            viewerId == ASPECT_PRO -> openSongSpectrumWithAspectPro(context, song, launchMode)
            viewerId == KASPEK -> openSongSpectrumWithKaspek(context, song, launchMode)
            viewerId == SALT -> openSongSpectrumWithSalt(context, song, launchMode)
            customApp != null && viewerId == customApp.id -> openSongWithCustomAudioTool(context, song, customApp, launchMode)
            viewerId == BUILTIN -> context.startActivity(createIntent(context, song))
        }
    }

    private fun Song.toSpectrumJson(): JSONObject = JSONObject()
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

    private fun JSONObject.toSpectrumSong(): Song = Song(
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
        dateModified = optLong("dateModified")
    )
}
