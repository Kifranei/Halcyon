package com.ella.music.data.repository

import android.content.Context
import android.util.Log
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToLines
import com.ella.music.data.lyrics.LyricsSidecarPaths
import com.ella.music.data.lyrics.LyricsSidecarStorage
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.audioTagValuesDigest
import com.ella.music.data.lyrics.edit.inspectAudioTagByKey
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.AudioTagRepository
import com.ella.music.data.metadata.EmbeddedLyricOrigin
import com.ella.music.data.metadata.EmbeddedLyricSelection
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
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
                LyricsSidecarStorage.prefersSidecar(context, song)) {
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
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val loaded = getLoadedLyrics(song, sourceMode) ?: return@withContext emptyList()
        projectDocumentToLines(
            document = loaded.document,
            preferences = PlaybackDisplayPreferences(ignoreHeaderTags = ignoreHeaderTags)
        )
    }

    suspend fun reloadLoadedLyrics(song: Song, sourceMode: Int): LoadedLyrics? = withContext(Dispatchers.IO) {
        val safeMode = sourceMode.coerceIn(SettingsManager.LYRIC_SOURCE_AUTO, SettingsManager.LYRIC_SOURCE_EMBEDDED)
        val metadataPrefix = "${song.metadataCachePrefix()}:"
        loadedLyricsCache.removeKeysMatching { it.startsWith(metadataPrefix) }
        loadedLyricsEmptyKeys.removeIf { it.startsWith(metadataPrefix) }
        lyricFormatAvailabilityCache.removeKeysMatching { it.startsWith(metadataPrefix) }
        getLoadedLyrics(song, safeMode)
    }

    suspend fun getLyricFormatAvailability(song: Song): MusicRepository.LyricFormatAvailability = withContext(Dispatchers.IO) {
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val cacheKey = "${song.metadataCacheKey()}:availability:$ignoreHeaderTags"
        lyricFormatAvailabilityCache[cacheKey]?.let { cached ->
            // Do not retain a temporary "no lyrics" result for a WebDAV song while its
            // cancellable metadata header is still being hydrated.
            if (cached.hasAnyFormat() || !song.isFileLibraryRemoteSong() || song.hasWebDavMetadataCache()) {
                return@withContext cached
            }
            lyricFormatAvailabilityCache.remove(cacheKey)
        }
        val effectivePath = song.effectiveLocalPathForMetadataBlocking(settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir)
        val ttml = loadExternalLoadedLyricsByFormat(song, effectivePath, preferTtml = true, ignoreHeaderTags = ignoreHeaderTags)
            ?: loadEmbeddedLoadedLyricsByFormat(effectivePath, preferTtml = true, ignoreHeaderTags = ignoreHeaderTags)
        val plain = loadExternalLoadedLyricsByFormat(song, effectivePath, preferTtml = false, ignoreHeaderTags = ignoreHeaderTags)
            ?: loadEmbeddedLoadedLyricsByFormat(effectivePath, preferTtml = false, ignoreHeaderTags = ignoreHeaderTags)
        MusicRepository.LyricFormatAvailability(
            hasTtml = ttml?.isPlayableForSelection(ignoreHeaderTags) == true,
            hasPlain = plain?.isPlayableForSelection(ignoreHeaderTags) == true
        ).also { availability ->
            if (!song.isFileLibraryRemoteSong() || availability.hasAnyFormat() || song.hasWebDavMetadataCache()) {
                lyricFormatAvailabilityCache[cacheKey] = availability
            }
        }
    }

    suspend fun reloadLoadedLyricsByFormat(song: Song, preferTtml: Boolean): LoadedLyrics? = withContext(Dispatchers.IO) {
        val sourcePriority = settingsManager.lyricSourcePriority.first()
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val cacheKey = "${song.metadataCacheKey()}:format:$preferTtml:$sourcePriority:$ignoreHeaderTags"
        loadedLyricsCache.remove(cacheKey)
        loadedLyricsEmptyKeys.remove(cacheKey)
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
        val playable = loaded?.isPlayableForSelection(ignoreHeaderTags) == true
        if (!song.isFileLibraryRemoteSong() || playable || song.hasWebDavMetadataCache()) {
            if (loaded != null && playable) {
                loadedLyricsCache[cacheKey] = loaded
            } else {
                loadedLyricsEmptyKeys.add(cacheKey)
            }
        }
        loaded
    }

    suspend fun listAvailableLocalLoadedLyrics(song: Song): List<LoadedLyrics> = withContext(Dispatchers.IO) {
        val sourcePriority = settingsManager.lyricSourcePriority.first()
        val ignoreHeaderTags = settingsManager.ignoreLyricHeaderTags.first()
        val effectivePath = song.effectiveLocalPathForMetadataBlocking(
            settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir
        )
        val seenKeys = LinkedHashSet<String>()
        val results = mutableListOf<LoadedLyrics>()
        for (sourceId in orderedLyricSourceIds(sourcePriority, SettingsManager.LYRIC_SOURCE_AUTO)) {
            val loaded = loadLoadedLyricsBySourceId(song, effectivePath, sourceId, ignoreHeaderTags) ?: continue
            val dedupKey = when (val src = loaded.source) {
                is LyricSource.ExternalFile -> "file:${src.path}"
                is LyricSource.ExternalDocumentUri -> "uri:${src.uri}"
                is LyricSource.EmbeddedTag -> "tag:${src.songPath}:${src.tagKey}:${src.valueIndex}"
                is LyricSource.EmbeddedStpp -> "stpp:${src.songPath}"
                is LyricSource.RemoteSidecarCache -> "remote:${src.remoteUrl}"
                is LyricSource.Online -> "online:${src.provider}:${src.songId}"
                LyricSource.InMemory -> "mem"
            }
            if (seenKeys.add(dedupKey)) {
                results += loaded
            }
        }
        results
    }

    fun clearCache() {
        loadedLyricsCache.clear()
        loadedLyricsEmptyKeys.clear()
        lyricFormatAvailabilityCache.clear()
    }

    fun clearMetadataCache(song: Song) {
        val metadataPrefix = "${song.metadataCachePrefix()}:"
        loadedLyricsCache.removeKeysMatching { it.startsWith(metadataPrefix) || it.startsWith("${song.id}:") }
        loadedLyricsEmptyKeys.removeIf { it.startsWith(metadataPrefix) || it.startsWith("${song.id}:") }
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
        selectPlayableExternalFileLyrics(effectivePath, preferTtml, ignoreHeaderTags)?.let { return it }

        // Same-basename sidecars reachable only through SAF (USB trees, or picker-granted
        // folders whose SAF-created files are hidden from raw paths without all-files access).
        LyricsSidecarStorage.readCandidatesViaDocuments(context, effectivePath, preferTtml).forEach { saf ->
            val source = LyricSource.ExternalDocumentUri(
                uri = saf.uri,
                displayName = saf.displayName,
                formatHint = if (preferTtml) LyricFormat.TTML else null,
                contentDigest = saf.rawBytesDigest
            )
            loadPlayableExternalLyricsByFormat(saf.content, source, preferTtml, ignoreHeaderTags)?.let { return it }
        }

        return loadWebDavExternalLyrics(song, preferTtml, ignoreHeaderTags)
    }

    private suspend fun loadWebDavExternalLyrics(
        song: Song,
        preferTtml: Boolean,
        ignoreHeaderTags: Boolean
    ): LoadedLyrics? = withContext(Dispatchers.IO) {
        if (!song.isWebDavRemoteSong()) return@withContext null
        val config = loadWebDavConfig(settingsManager) ?: return@withContext null
        val parentUrl = runCatching {
            val uri = URI(song.path)
            val parentPath = uri.path.orEmpty().substringBeforeLast('/', missingDelimiterValue = "")
            URI(uri.scheme, uri.userInfo, uri.host, uri.port, "$parentPath/", null, null).toString()
        }.getOrNull() ?: return@withContext null
        val audioName = song.fileName.ifBlank { URI(song.path).path.orEmpty().substringAfterLast('/') }
        val entries = runCatching {
            WebDavClient.list(config, parentUrl, includeNonAudioFiles = true)
        }.getOrNull() ?: return@withContext null
        for (sidecar in matchingWebDavLyrics(entries, audioName, preferTtml)) {
            val extension = sidecar.name.substringAfterLast('.').lowercase()
            val cacheFile = File(remoteSidecarLyricsDir, "${song.path.sha256()}_${sidecar.url.sha256()}.$extension")
            if (!cacheFile.exists() || cacheFile.length() <= 0L) {
                runCatching { WebDavClient.downloadToFile(sidecar.url, config, cacheFile) }.getOrNull() ?: continue
            }
            val text = readTextIfExists(cacheFile.absolutePath) ?: continue
            val source = LyricSource.RemoteSidecarCache(song.path, sidecar.url, sidecar.name)
            loadPlayableExternalLyricsByFormat(text, source, preferTtml, ignoreHeaderTags)?.let {
                return@withContext it
            }
        }
        null
    }

    private fun loadEmbeddedLoadedLyricsByFormat(
        effectivePath: String,
        preferTtml: Boolean,
        ignoreHeaderTags: Boolean
    ): LoadedLyrics? {
        val info = audioTagRepository.readTagsBlocking(effectivePath) ?: return null
        val selection = info.embeddedLyricsSelection(preferTtml = preferTtml) ?: return null
        val source = selection.toLyricSource(effectivePath, info)
        val loaded = LyricDocumentLoader.load(selection.content, source, ignoreHeaderTags)
            ?: (if (!preferTtml) LyricDocumentLoader.loadPlainTextFallback(selection.content, source, ignoreHeaderTags) else null)
            ?: return null
        if (!loaded.isPlayableForSelection(ignoreHeaderTags)) return null
        val isTtml = loaded.document.sourceFormat == LyricFormat.TTML
        return loaded.takeIf { isTtml == preferTtml }
    }

    private fun EmbeddedLyricSelection.toLyricSource(songPath: String, info: AudioTagInfo): LyricSource {
        fun keyInspection(resolvedTagKey: String): Pair<String, Int> {
            val occupied = inspectAudioTagByKey(info, resolvedTagKey) as? TargetInspectionResult.Occupied
            return if (occupied != null) {
                occupied.digest to occupied.keyValueCount
            } else {
                audioTagValuesDigest(listOf(content)) to keyValueCount
            }
        }
        return when (origin) {
            EmbeddedLyricOrigin.STPP -> LyricSource.EmbeddedStpp(
                songPath = songPath,
                contentDigest = LyricDocumentLoader.sha256Hex(content)
            )
            EmbeddedLyricOrigin.DEDICATED_TAG -> {
                val resolvedKey = tagKey ?: "TTMLLYRICS"
                val (keyDigest, count) = keyInspection(resolvedKey)
                LyricSource.EmbeddedTag(
                    songPath = songPath,
                    tagKey = resolvedKey,
                    valueIndex = valueIndex,
                    isDedicatedTtmlKey = true,
                    isAmbiguousMergedValue = false,
                    contentDigest = keyDigest,
                    keyValueCount = count
                )
            }
            EmbeddedLyricOrigin.STANDARD_TAG -> {
                val resolvedKey = tagKey ?: "LYRICS"
                val (keyDigest, count) = keyInspection(resolvedKey)
                LyricSource.EmbeddedTag(
                    songPath = songPath,
                    tagKey = resolvedKey,
                    valueIndex = valueIndex,
                    isDedicatedTtmlKey = false,
                    isAmbiguousMergedValue = false,
                    contentDigest = keyDigest,
                    keyValueCount = count
                )
            }
            EmbeddedLyricOrigin.MERGED_STANDARD -> {
                val resolvedKey = tagKey ?: "LYRICS"
                val (keyDigest, count) = keyInspection(resolvedKey)
                LyricSource.EmbeddedTag(
                    songPath = songPath,
                    tagKey = resolvedKey,
                    valueIndex = valueIndex,
                    isDedicatedTtmlKey = false,
                    isAmbiguousMergedValue = true,
                    contentDigest = keyDigest,
                    keyValueCount = count
                )
            }
        }
    }

    private suspend fun fetchOnlineLoadedLyrics(song: Song, ignoreHeaderTags: Boolean): LoadedLyrics? {
        val onlineSource = LyricSource.Online(
            provider = song.onlineSource.ifBlank { "online" },
            songId = song.onlineId.takeIf { it.isNotBlank() }
        )
        song.onlineLyrics.takeIf(String::isNotBlank)?.let { raw ->
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = raw,
                onlineTranslation = song.onlineLyricTranslation,
                onlinePronunciation = song.onlineLyricPronunciation,
                source = onlineSource,
                ignoreHeaderTags = ignoreHeaderTags
            )?.takeIf { it.isPlayableForSelection(ignoreHeaderTags) }?.let { return it }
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
                    ?.takeIf { it.isPlayableForSelection(ignoreHeaderTags) }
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
                ?.let { payload ->
                    LyricDocumentLoader.loadOnlineWithCompanions(
                        rawLyrics = payload.original,
                        onlineTranslation = payload.translation.takeIf { it.isNotBlank() },
                        onlinePronunciation = null,
                        source = onlineSource,
                        ignoreHeaderTags = ignoreHeaderTags
                    )
                }
                ?.takeIf { it.isPlayableForSelection(ignoreHeaderTags) }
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
                parseKuwoJsonToLoadedLyrics(response.body.string(), onlineSource)
                    ?.takeIf { it.isPlayableForSelection(ignoreHeaderTags) }
            }
        }.getOrElse {
            Log.w("MusicRepo", "Failed to fetch online lyrics for ${song.title}", it)
            null
        }
    }

    private fun Song.hasWebDavMetadataCache(): Boolean =
        effectiveLocalPathForMetadataBlocking(settingsManager, httpClient, remoteAudioCacheDir, remoteMetadataHeaderCacheDir) != path

    private fun MusicRepository.LyricFormatAvailability.hasAnyFormat(): Boolean = hasTtml || hasPlain
}

internal fun matchingWebDavLyrics(
    entries: List<WebDavItem>,
    audioName: String,
    preferTtml: Boolean
): Sequence<WebDavItem> =
    LyricsSidecarPaths.candidateNames(audioName, preferTtml).asSequence().mapNotNull { name ->
        entries.firstOrNull { !it.isDirectory && it.name.equals(name, ignoreCase = true) }
    }

internal fun selectPlayableExternalFileLyrics(
    effectivePath: String,
    preferTtml: Boolean,
    ignoreHeaderTags: Boolean = false
): LoadedLyrics? {
    findExternalLyricCandidatesByFormat(effectivePath, preferTtml).forEach { candidate ->
        val rawDigest = (LyricsSidecarStorage.inspectFileTarget(File(candidate.path)) as? TargetInspectionResult.Occupied)
            ?.digest
            ?: LyricsSidecarStorage.sha256HexBytes(candidate.content.toByteArray(Charsets.UTF_8))
        val source = LyricSource.ExternalFile(
            path = candidate.path,
            displayName = candidate.displayName,
            formatHint = if (preferTtml) LyricFormat.TTML else null,
            contentDigest = rawDigest
        )
        loadPlayableExternalLyricsByFormat(candidate.content, source, preferTtml, ignoreHeaderTags)?.let {
            return it
        }
    }
    return null
}

internal fun loadPlayableExternalLyricsByFormat(
    content: String,
    source: LyricSource,
    preferTtml: Boolean,
    ignoreHeaderTags: Boolean = false
): LoadedLyrics? {
    val loaded = LyricDocumentLoader.load(content, source, ignoreHeaderTags) ?: return null
    if (!loaded.isPlayableForSelection(ignoreHeaderTags)) return null
    val isTtml = loaded.document.sourceFormat == LyricFormat.TTML
    return loaded.takeIf { isTtml == preferTtml }
}

internal fun LoadedLyrics.isPlayableForSelection(ignoreHeaderTags: Boolean): Boolean =
    document.isPlayable(ignoreHeaderTags) &&
        projectDocumentToLines(
            document = document,
            preferences = PlaybackDisplayPreferences(ignoreHeaderTags = ignoreHeaderTags)
        ).isNotEmpty()

internal fun parseKuwoJsonToLoadedLyrics(
    jsonText: String,
    source: LyricSource
): LoadedLyrics? {
    if (jsonText.isBlank()) return null
    val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
    val list = root.optJSONObject("data")?.optJSONArray("lrclist") ?: return null
    val docLines = buildList {
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val text = item.optString("lineLyric").trim()
            if (text.isBlank()) continue
            val timeMs = ((item.optString("time").toDoubleOrNull() ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            val lineId = "kw-$size"
            add(
                DocumentLine(
                    id = lineId,
                    startMs = timeMs,
                    primary = Vocal(
                        id = "$lineId-p",
                        startMs = timeMs,
                        units = listOf(TextUnit(text = text, hasExplicitTiming = false))
                    )
                )
            )
        }
    }
    if (docLines.isEmpty()) return null
    return LoadedLyrics(
        document = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            timingKind = LyricTimingKind.LINE,
            lines = docLines
        ),
        source = source
    )
}
