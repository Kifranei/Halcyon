package com.ella.music.data.repository

import android.content.Context
import android.util.Log
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.LegacyLyricsAdapter
import com.ella.music.data.lyrics.LegacyLyricsProjection
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.LyricFormatDispatcher
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.metadata.AudioTagRepository
import com.ella.music.data.metadata.EmbeddedLyricOrigin
import com.ella.music.data.metadata.EmbeddedLyricSelection
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.ella.music.data.parser.EllaLyricsParser
import com.ella.music.data.parser.LrcParser
import com.ella.music.data.remote.NavidromeService
import com.ella.music.data.remote.RemoteMusicProvider
import com.ella.music.data.webdav.WebDavClient
import com.ella.music.data.webdav.WebDavItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

internal class MusicLyricsManager(
    private val context: Context,
    private val settingsManager: SettingsManager,
    private val audioTagRepository: AudioTagRepository,
    private val httpClient: OkHttpClient,
    private val remoteAudioCacheDir: File,
    private val remoteMetadataHeaderCacheDir: File
) {
    private val loadedLyricsCache = ConcurrentHashMap<String, LoadedLyrics>()
    private val loadedLyricsEmptyKeys = ConcurrentHashMap.newKeySet<String>()
    private val lyricsCache = ConcurrentHashMap<String, List<LyricLine>>()
    private val lyricFormatAvailabilityCache = ConcurrentHashMap<String, MusicRepository.LyricFormatAvailability>()
    private val remoteSidecarLyricsDir = File(remoteMetadataHeaderCacheDir, "sidecar_lyrics")

    suspend fun getLoadedLyrics(
        song: Song,
        sourceMode: Int = SettingsManager.LYRIC_SOURCE_AUTO
    ): LoadedLyrics? = withContext(Dispatchers.IO) {
        val safeMode = sourceMode.coerceIn(SettingsManager.LYRIC_SOURCE_AUTO, SettingsManager.LYRIC_SOURCE_EMBEDDED)
        val sourcePriority = settingsManager.lyricSourcePriority.first()
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val cacheKey = lyricsCacheKey(song, safeMode, sourcePriority, ignoreHeaderTags)

        loadedLyricsCache[cacheKey]?.let { return@withContext it }
        if (cacheKey in loadedLyricsEmptyKeys) {
            if (!song.isFileLibraryRemoteSong() || song.hasWebDavMetadataCache()) {
                return@withContext null
            }
            loadedLyricsEmptyKeys.remove(cacheKey)
        }

        val effectivePath = song.effectiveLocalPathForMetadataBlocking(
            settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir
        )
        val orderedSources = orderedLyricSourceIds(sourcePriority, safeMode).let { ids ->
            if (safeMode == SettingsManager.LYRIC_SOURCE_AUTO &&
                com.ella.music.data.lyrics.LyricsSidecarStorage.prefersSidecar(context, song)) {
                // The user saved an external file for this song: show it ahead of embedded tags.
                ids.sortedBy {
                    if (it == SettingsManager.LYRIC_SOURCE_EXTERNAL_TTML || it == SettingsManager.LYRIC_SOURCE_EXTERNAL_PLAIN) 0 else 1
                }
            } else ids
        }

        for (sourceId in orderedSources) {
            loadLoadedLyricsBySourceId(song, effectivePath, sourceId, ignoreHeaderTags)?.let { loaded ->
                loadedLyricsCache[cacheKey] = loaded
                loadedLyricsEmptyKeys.remove(cacheKey)
                return@withContext loaded
            }
        }

        // The server/online lyric is a last-resort source, not a short-circuit: remote songs
        // used to return the Subsonic default plain text before embedded TTML (read through
        // the cached metadata header) or sidecar files were ever consulted (#remote-ttml).
        if (safeMode == SettingsManager.LYRIC_SOURCE_AUTO) {
            fetchOnlineLoadedLyrics(song, ignoreHeaderTags)?.let { onlineLoaded ->
                loadedLyricsCache[cacheKey] = onlineLoaded
                loadedLyricsEmptyKeys.remove(cacheKey)
                return@withContext onlineLoaded
            }
        }

        if (!song.isFileLibraryRemoteSong() || song.hasWebDavMetadataCache()) {
            loadedLyricsEmptyKeys.add(cacheKey)
        }
        null
    }

    suspend fun getLyrics(
        song: Song,
        sourceMode: Int = SettingsManager.LYRIC_SOURCE_AUTO
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        val safeMode = sourceMode.coerceIn(SettingsManager.LYRIC_SOURCE_AUTO, SettingsManager.LYRIC_SOURCE_EMBEDDED)
        val sourcePriority = settingsManager.lyricSourcePriority.first()
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val cacheKey = lyricsCacheKey(song, safeMode, sourcePriority, ignoreHeaderTags)
        lyricsCache[cacheKey]?.let { cached ->
            // A WebDAV song can be requested before its cancellable metadata window arrives. Do
            // not let that transient empty result suppress the later retry after hydration.
            if (cached.isNotEmpty() || !song.isFileLibraryRemoteSong() || song.hasWebDavMetadataCache()) {
                return@withContext cached
            }
            lyricsCache.remove(cacheKey)
        }

        val loaded = getLoadedLyrics(song, safeMode)
        val projected = loaded?.let { LegacyLyricsProjection.toLegacyResult(it.document)?.lyrics }.orEmpty()
        if (projected.isNotEmpty() || !song.isFileLibraryRemoteSong() || song.hasWebDavMetadataCache()) {
            lyricsCache[cacheKey] = projected
        }
        projected
    }

    suspend fun reloadLyrics(song: Song, sourceMode: Int): List<LyricLine> = withContext(Dispatchers.IO) {
        val safeMode = sourceMode.coerceIn(SettingsManager.LYRIC_SOURCE_AUTO, SettingsManager.LYRIC_SOURCE_EMBEDDED)
        val metadataPrefix = "${song.metadataCachePrefix()}:"
        loadedLyricsCache.removeKeysMatching { it.startsWith(metadataPrefix) }
        loadedLyricsEmptyKeys.removeIf { it.startsWith(metadataPrefix) }
        lyricsCache.removeKeysMatching { it.startsWith(metadataPrefix) }
        lyricFormatAvailabilityCache.removeKeysMatching { it.startsWith(metadataPrefix) }
        getLyrics(song, safeMode)
    }

    suspend fun getLyricFormatAvailability(song: Song): MusicRepository.LyricFormatAvailability = withContext(Dispatchers.IO) {
        val cacheKey = "${song.metadataCacheKey()}:availability"
        lyricFormatAvailabilityCache[cacheKey]?.let { cached ->
            // Do not retain a temporary "no lyrics" result for a WebDAV song while its
            // cancellable metadata header is still being hydrated.
            if (cached.hasAnyFormat() || !song.isFileLibraryRemoteSong() || song.hasWebDavMetadataCache()) {
                return@withContext cached
            }
            lyricFormatAvailabilityCache.remove(cacheKey)
        }
        val effectivePath = song.effectiveLocalPathForMetadataBlocking(settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir)
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val ttml = loadExternalLoadedLyricsByFormat(song, effectivePath, preferTtml = true)
            ?: loadEmbeddedLoadedLyricsByFormat(effectivePath, preferTtml = true, ignoreHeaderTags = ignoreHeaderTags)
        val plain = loadExternalLoadedLyricsByFormat(song, effectivePath, preferTtml = false)
            ?: loadEmbeddedLoadedLyricsByFormat(effectivePath, preferTtml = false, ignoreHeaderTags = ignoreHeaderTags)
        MusicRepository.LyricFormatAvailability(
            hasTtml = ttml?.document?.isPlayable() == true,
            hasPlain = plain?.document?.isPlayable() == true
        ).also { availability ->
            if (!song.isFileLibraryRemoteSong() || availability.hasAnyFormat() || song.hasWebDavMetadataCache()) {
                lyricFormatAvailabilityCache[cacheKey] = availability
            }
        }
    }

    suspend fun reloadLyricsByFormat(song: Song, preferTtml: Boolean): List<LyricLine> = withContext(Dispatchers.IO) {
        val sourcePriority = settingsManager.lyricSourcePriority.first()
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val cacheKey = "${song.metadataCacheKey()}:format:$preferTtml:$sourcePriority:$ignoreHeaderTags"
        loadedLyricsCache.remove(cacheKey)
        loadedLyricsEmptyKeys.remove(cacheKey)
        lyricsCache.remove(cacheKey)
        lyricFormatAvailabilityCache.removeKeysMatching { it.startsWith("${song.metadataCachePrefix()}:") }
        val effectivePath = song.effectiveLocalPathForMetadataBlocking(settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir)
        var loaded: LoadedLyrics? = null
        for (sourceId in orderedLyricSourceIds(sourcePriority, SettingsManager.LYRIC_SOURCE_AUTO).filter { id ->
                if (preferTtml) {
                    id == SettingsManager.LYRIC_SOURCE_EMBEDDED_TTML || id == SettingsManager.LYRIC_SOURCE_EXTERNAL_TTML
                } else {
                    id == SettingsManager.LYRIC_SOURCE_EMBEDDED_PLAIN || id == SettingsManager.LYRIC_SOURCE_EXTERNAL_PLAIN
                }
            }) {
            if (loaded == null) {
                loaded = loadLoadedLyricsBySourceId(song, effectivePath, sourceId, ignoreHeaderTags)
            }
        }
        val resolvedLyrics = loaded?.let { LegacyLyricsProjection.toLegacyResult(it.document)?.lyrics }.orEmpty()
        if (!song.isFileLibraryRemoteSong() || resolvedLyrics.isNotEmpty() || song.hasWebDavMetadataCache()) {
            if (loaded != null) {
                loadedLyricsCache[cacheKey] = loaded
            } else {
                loadedLyricsEmptyKeys.add(cacheKey)
            }
            lyricsCache[cacheKey] = resolvedLyrics
        }
        resolvedLyrics
    }

    fun clearCache() {
        loadedLyricsCache.clear()
        loadedLyricsEmptyKeys.clear()
        lyricsCache.clear()
        lyricFormatAvailabilityCache.clear()
    }

    fun clearMetadataCache(song: Song) {
        val metadataPrefix = "${song.metadataCachePrefix()}:"
        loadedLyricsCache.removeKeysMatching { it.startsWith(metadataPrefix) || it.startsWith("${song.id}:") }
        loadedLyricsEmptyKeys.removeIf { it.startsWith(metadataPrefix) || it.startsWith("${song.id}:") }
        lyricsCache.removeKeysMatching { it.startsWith(metadataPrefix) || it.startsWith("${song.id}:") }
        lyricFormatAvailabilityCache.removeKeysMatching { it.startsWith(metadataPrefix) || it.startsWith("${song.id}:") }
    }

    private fun lyricsCacheKey(
        song: Song,
        safeMode: Int,
        sourcePriority: String,
        ignoreHeaderTags: Boolean
    ): String =
        "${song.metadataCacheKey()}:lyrics:$safeMode:$sourcePriority:$ignoreHeaderTags:${song.onlineLyrics.hashCode()}:${song.onlineLyricTranslation.hashCode()}:${song.onlineLyricPronunciation.hashCode()}"

    private fun orderedLyricSourceIds(priority: String, sourceMode: Int): List<String> {
        val ordered = SettingsManager.normalizeLyricSourcePriority(priority)
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return when (sourceMode) {
            SettingsManager.LYRIC_SOURCE_EXTERNAL -> ordered.filter {
                it == SettingsManager.LYRIC_SOURCE_EXTERNAL_TTML || it == SettingsManager.LYRIC_SOURCE_EXTERNAL_PLAIN
            }
            SettingsManager.LYRIC_SOURCE_EMBEDDED -> ordered.filter {
                it == SettingsManager.LYRIC_SOURCE_EMBEDDED_TTML || it == SettingsManager.LYRIC_SOURCE_EMBEDDED_PLAIN
            }
            else -> ordered
        }
    }

    private suspend fun loadLoadedLyricsBySourceId(
        song: Song,
        effectivePath: String,
        sourceId: String,
        ignoreHeaderTags: Boolean
    ): LoadedLyrics? {
        return when (sourceId) {
            SettingsManager.LYRIC_SOURCE_EMBEDDED_TTML ->
                loadEmbeddedLoadedLyricsByFormat(effectivePath, preferTtml = true, ignoreHeaderTags = ignoreHeaderTags)
            SettingsManager.LYRIC_SOURCE_EMBEDDED_PLAIN ->
                loadEmbeddedLoadedLyricsByFormat(effectivePath, preferTtml = false, ignoreHeaderTags = ignoreHeaderTags)
            SettingsManager.LYRIC_SOURCE_EXTERNAL_TTML ->
                loadExternalLoadedLyricsByFormat(song, effectivePath, preferTtml = true, ignoreHeaderTags = ignoreHeaderTags)
            SettingsManager.LYRIC_SOURCE_EXTERNAL_PLAIN ->
                loadExternalLoadedLyricsByFormat(song, effectivePath, preferTtml = false, ignoreHeaderTags = ignoreHeaderTags)
            else -> null
        }
    }

    private suspend fun loadExternalLoadedLyricsByFormat(
        song: Song,
        effectivePath: String,
        preferTtml: Boolean,
        ignoreHeaderTags: Boolean = false
    ): LoadedLyrics? {
        val (content, source) = findExternalLyricCandidateByFormat(effectivePath, preferTtml)?.let { candidate ->
            candidate.content to LyricSource.ExternalFile(
                path = candidate.path,
                displayName = candidate.displayName,
                formatHint = if (preferTtml) LyricFormat.TTML else null,
                contentDigest = LyricDocumentLoader.sha256Hex(candidate.content)
            )
        }
            // Same-basename sidecars reachable only through SAF (USB trees, or picker-granted
            // folders whose SAF-created files are hidden from raw paths without all-files access).
            ?: com.ella.music.data.lyrics.LyricsSidecarStorage.readViaDocumentsWithUri(context, effectivePath, preferTtml)?.let { saf ->
                saf.content to LyricSource.ExternalDocumentUri(
                    uri = saf.uri,
                    displayName = saf.displayName,
                    formatHint = if (preferTtml) LyricFormat.TTML else null,
                    contentDigest = LyricDocumentLoader.sha256Hex(saf.content)
                )
            }
            ?: findWebDavExternalLyricCandidate(song, preferTtml)?.let { remote ->
                remote.content to LyricSource.RemoteSidecarCache(
                    songPath = song.path,
                    remoteUrl = remote.remoteUrl,
                    displayName = remote.displayName
                )
            }
            ?: return null

        val loaded = LyricDocumentLoader.load(content, source, ignoreHeaderTags) ?: return null
        if (!loaded.document.isPlayable()) return null
        val isTtml = loaded.document.sourceFormat == LyricFormat.TTML
        return loaded.takeIf { isTtml == preferTtml }
    }

    private data class RemoteSidecarCandidate(
        val remoteUrl: String,
        val displayName: String,
        val content: String
    )

    private suspend fun findWebDavExternalLyricCandidate(
        song: Song,
        preferTtml: Boolean
    ): RemoteSidecarCandidate? = withContext(Dispatchers.IO) {
        if (!song.isWebDavRemoteSong()) return@withContext null
        val config = loadWebDavConfig(settingsManager) ?: return@withContext null
        val parentUrl = runCatching {
            val uri = URI(song.path)
            val parentPath = uri.path.orEmpty().substringBeforeLast('/', missingDelimiterValue = "")
            URI(uri.scheme, uri.userInfo, uri.host, uri.port, "$parentPath/", null, null).toString()
        }.getOrNull() ?: return@withContext null
        val extensions = if (preferTtml) listOf("ttml") else listOf("lrc", "elrc")
        val songName = song.fileName.substringBeforeLast('.').ifBlank {
            URI(song.path).path.orEmpty().substringAfterLast('/').substringBeforeLast('.')
        }
        val sidecar = runCatching {
            WebDavClient.list(config, parentUrl, includeNonAudioFiles = true)
                .asSequence()
                .filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in extensions }
                .sortedWith(compareBy<WebDavItem> { extensions.indexOf(it.name.substringAfterLast('.', "").lowercase()) }.thenBy { it.name })
                .firstOrNull {
                    val sidecarStem = it.name.substringBeforeLast('.')
                    sidecarStem.equals(songName, ignoreCase = true) ||
                        sidecarStem.startsWith(songName, ignoreCase = true) ||
                        songName.startsWith(sidecarStem, ignoreCase = true)
                }
        }.getOrNull() ?: return@withContext null
        val extension = sidecar.name.substringAfterLast('.', "txt").lowercase()
        val cacheFile = File(remoteSidecarLyricsDir, "${song.path.sha256()}_${sidecar.url.sha256()}.$extension")
        if (!cacheFile.exists() || cacheFile.length() <= 0L) {
            runCatching { WebDavClient.downloadToFile(sidecar.url, config, cacheFile) }.getOrNull() ?: return@withContext null
        }
        val text = readTextIfExists(cacheFile.absolutePath) ?: return@withContext null
        RemoteSidecarCandidate(
            remoteUrl = sidecar.url,
            displayName = sidecar.name,
            content = text
        )
    }

    private fun loadEmbeddedLoadedLyricsByFormat(
        effectivePath: String,
        preferTtml: Boolean,
        ignoreHeaderTags: Boolean
    ): LoadedLyrics? {
        val selection = audioTagRepository.readTagsBlocking(effectivePath)
            ?.embeddedLyricsSelection(preferTtml = preferTtml)
            ?: return null
        val source = selection.toLyricSource(effectivePath)
        val loaded = LyricDocumentLoader.load(selection.content, source, ignoreHeaderTags)
            ?: if (!preferTtml) LyricDocumentLoader.loadPlainTextFallback(selection.content, source, ignoreHeaderTags) else null
            ?: return null
        if (!loaded.document.isPlayable()) return null
        val isTtml = loaded.document.sourceFormat == LyricFormat.TTML
        return loaded.takeIf { isTtml == preferTtml }
    }

    private fun EmbeddedLyricSelection.toLyricSource(songPath: String): LyricSource {
        val digest = LyricDocumentLoader.sha256Hex(content)
        return when (origin) {
            EmbeddedLyricOrigin.STPP -> LyricSource.EmbeddedStpp(
                songPath = songPath,
                contentDigest = digest
            )
            EmbeddedLyricOrigin.DEDICATED_TAG -> LyricSource.EmbeddedTag(
                songPath = songPath,
                tagKey = tagKey ?: "TTMLLYRICS",
                valueIndex = valueIndex,
                isDedicatedTtmlKey = true,
                isAmbiguousMergedValue = false,
                contentDigest = digest
            )
            EmbeddedLyricOrigin.STANDARD_TAG -> LyricSource.EmbeddedTag(
                songPath = songPath,
                tagKey = tagKey ?: "LYRICS",
                valueIndex = valueIndex,
                isDedicatedTtmlKey = false,
                isAmbiguousMergedValue = false,
                contentDigest = digest
            )
            EmbeddedLyricOrigin.MERGED_STANDARD -> LyricSource.EmbeddedTag(
                songPath = songPath,
                tagKey = tagKey ?: "LYRICS",
                valueIndex = valueIndex,
                isDedicatedTtmlKey = false,
                isAmbiguousMergedValue = true,
                contentDigest = digest
            )
        }
    }

    private suspend fun fetchOnlineLoadedLyrics(song: Song, ignoreHeaderTags: Boolean): LoadedLyrics? {
        val onlineSource = LyricSource.Online(
            provider = song.onlineSource.ifBlank { "online" },
            songId = song.onlineId.takeIf { it.isNotBlank() }
        )
        song.onlineLyrics.takeIf(String::isNotBlank)?.let { raw ->
            parseRemoteLyrics(raw, ignoreHeaderTags)?.let { baseLines ->
                val merged = com.ella.music.data.netease.mergeOnlineLyricCompanions(
                    baseLines,
                    song.onlineLyricTranslation,
                    song.onlineLyricPronunciation
                )
                return LegacyLyricsAdapter.fromLegacyResult(
                    result = LrcParser.LrcResult(lyrics = merged),
                    format = LyricFormatDispatcher.detect(raw),
                    source = onlineSource
                )
            }
        }
        if (
            song.onlineSource == RemoteMusicProvider.Navidrome.id ||
            song.onlineSource == RemoteMusicProvider.OpenSubsonic.id
        ) {
            val config = if (song.onlineSource == RemoteMusicProvider.OpenSubsonic.id) {
                settingsManager.openSubsonicConfig.first()
            } else {
                settingsManager.navidromeConfig.first()
            }
            if (config.isConfigured && song.onlineId.isNotBlank()) {
                runCatching { NavidromeService(context).getServerLyrics(config, song) }
                    .getOrNull()
                    ?.let { raw ->
                        LyricDocumentLoader.load(raw, onlineSource, ignoreHeaderTags)
                            ?: LyricDocumentLoader.loadPlainTextFallback(raw, onlineSource, ignoreHeaderTags)
                    }
                    ?.let { return it }
            }
        }
        if (song.onlineId.isBlank() && song.onlineSource.isBlank()) return null
        val script = settingsManager.lxSourceScript.first()
        if (song.onlineSource.isNotBlank()) {
            val onlineSong = com.ella.music.data.lx.LxOnlineSong(
                song = song,
                source = song.onlineSource,
                songmid = song.onlineId,
                quality = "128k",
                coverUrl = song.coverUrl
            )
            runCatching {
                com.ella.music.data.lx.LxOnlineService(context).fetchLyrics(onlineSong, script)
            }.getOrNull()
                ?.let { raw ->
                    LyricDocumentLoader.load(raw, onlineSource, ignoreHeaderTags)
                        ?: LyricDocumentLoader.loadPlainTextFallback(raw, onlineSource, ignoreHeaderTags)
                }
                ?.let { return it }
        }
        if (song.onlineSource != "kw" || song.onlineId.isBlank()) return null
        val request = Request.Builder()
            .url("https://www.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${song.onlineId}")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Halcyon/1.0")
            .build()
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val root = JSONObject(response.body?.string().orEmpty())
                val list = root.optJSONObject("data")?.optJSONArray("lrclist") ?: return@use null
                val rawLines = List(list.length()) { index ->
                    val item = list.getJSONObject(index)
                    val timeMs = ((item.optString("time").toDoubleOrNull() ?: 0.0) * 1000).toLong()
                    LyricLine(timeMs = timeMs, text = item.optString("lineLyric").trim())
                }.filter { it.text.isNotBlank() }
                rawLines.takeIf { it.isNotEmpty() }?.let { lines ->
                    LegacyLyricsAdapter.fromLegacyResult(
                        result = LrcParser.LrcResult(lyrics = lines),
                        format = LyricFormat.LRC,
                        source = onlineSource
                    )
                }
            }
        }.getOrElse {
            Log.w("MusicRepo", "Failed to fetch online lyrics for ${song.title}", it)
            null
        }
    }

    private fun parseRemoteLyrics(raw: String, ignoreHeaderTags: Boolean): List<LyricLine>? {
        val timed = LrcParser.parse(raw, ignoreHeaderTags).lyrics
        if (timed.isNotEmpty()) return timed
        return raw.lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .filterNot { ignoreHeaderTags && EllaLyricsParser.isIgnorableRawLyricLine(it) }
            .mapIndexed { index, text -> LyricLine(timeMs = index * 3000L, text = text, words = emptyList()) }
            .toList()
            .takeIf(List<LyricLine>::isNotEmpty)
    }

    private fun Song.hasWebDavMetadataCache(): Boolean =
        effectiveLocalPathForMetadataBlocking(settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir) != path

    private fun MusicRepository.LyricFormatAvailability.hasAnyFormat(): Boolean = hasTtml || hasPlain
}
