package com.ella.music.data.lyrics.edit

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ella.music.data.SettingsManager
import com.ella.music.data.exception.WritePermissionRequiredException
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.AudioTagRepository
import com.ella.music.data.metadata.EmbeddedLyricOrigin
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.data.repository.embeddedLyricsSelection
import com.ella.music.ui.components.TagEditorEditTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Android implementation of [LyricEditStorage].
 *
 * Writes ONLY to the single requested target:
 * - [LyricSource.ExternalFile]: overwrites only that file path.
 * - [LyricSource.ExternalDocumentUri]: overwrites only that SAF document URI.
 * - [LyricSource.EmbeddedTag]: writes only that single audio tag key (never touches other lyric keys).
 * - [writeToNewAudioTag]: writes `TTMLLYRIC` for TTML or `LYRICS` for LRC/ELRC.
 * - [writeToExportUri]: writes to a user-chosen `CreateDocument` URI.
 */
internal class AndroidLyricEditStorage(
    private val context: Context,
    private val musicRepository: MusicRepository,
    private val audioTagRepository: AudioTagRepository,
    private val song: Song,
    private val writeSongTags: suspend (Song, AudioTagInfo) -> Result<Unit>
) : LyricEditStorage {

    override suspend fun readOriginalBypassingCache(source: LyricSource): OriginalReadResult =
        withContext(Dispatchers.IO) {
            when (source) {
                is LyricSource.ExternalFile -> {
                    val file = File(source.path)
                    if (!file.exists()) return@withContext OriginalReadResult.Missing
                    runCatching {
                        val raw = file.readText(Charsets.UTF_8)
                        OriginalReadResult.Content(LyricDocumentLoader.sha256Hex(raw), raw)
                    }.getOrElse { OriginalReadResult.Unreadable }
                }
                is LyricSource.ExternalDocumentUri -> {
                    val uri = runCatching { Uri.parse(source.uri) }.getOrNull()
                        ?: return@withContext OriginalReadResult.Unreadable
                    runCatching {
                        val stream = context.contentResolver.openInputStream(uri)
                            ?: return@withContext OriginalReadResult.Missing
                        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        OriginalReadResult.Content(LyricDocumentLoader.sha256Hex(raw), raw)
                    }.getOrElse { OriginalReadResult.Unreadable }
                }
                is LyricSource.EmbeddedTag -> {
                    audioTagRepository.clear(source.songPath)
                    val info = runCatching { audioTagRepository.readTagsBlocking(source.songPath) }.getOrNull()
                        ?: return@withContext OriginalReadResult.Unreadable
                    val matchingKeyEntries = info.customTags.entries
                        .filter { it.key.equals(source.tagKey, ignoreCase = true) }
                    val keyValueCount = matchingKeyEntries
                        .sumOf { entry -> entry.value.count { v -> v.isNotBlank() } }
                        .coerceAtLeast(1)
                    val indexedCustomRaw = matchingKeyEntries
                        .firstOrNull()
                        ?.value
                        ?.getOrNull(source.valueIndex)
                        ?.takeIf { it.isNotBlank() }
                    val selection = info.embeddedLyricsSelection(preferTtml = source.isDedicatedTtmlKey)
                    val raw = when {
                        indexedCustomRaw != null -> indexedCustomRaw
                        selection != null && (selection.tagKey == null || selection.tagKey.equals(source.tagKey, ignoreCase = true)) ->
                            selection.content
                        source.tagKey.equals("LYRICS", ignoreCase = true) -> info.lyrics
                        source.tagKey.equals("TTMLLYRIC", ignoreCase = true) || source.tagKey.equals("TTMLLYRICS", ignoreCase = true) ->
                            info.ttmlLyrics ?: matchingKeyEntries.firstOrNull()?.value?.getOrNull(source.valueIndex)
                        else -> matchingKeyEntries.firstOrNull()?.value?.getOrNull(source.valueIndex)
                    }
                    if (raw == null) {
                        OriginalReadResult.Missing
                    } else {
                        OriginalReadResult.Content(
                            contentDigest = LyricDocumentLoader.sha256Hex(raw),
                            rawText = raw,
                            keyValueCount = keyValueCount
                        )
                    }
                }
                else -> OriginalReadResult.Unreadable
            }
        }

    override suspend fun writeToOriginal(
        source: LyricSource,
        output: PreparedOutput
    ): WriteTargetResult = withContext(Dispatchers.IO) {
        val newDigest = LyricDocumentLoader.sha256Hex(output.text)
        when (source) {
            is LyricSource.ExternalFile -> {
                runCatching {
                    val file = File(source.path)
                    file.parentFile?.mkdirs()
                    file.writeText(output.text, Charsets.UTF_8)
                    WriteTargetResult.Success(
                        updatedSource = source.copy(
                            formatHint = output.format.toLyricFormat(),
                            contentDigest = newDigest
                        ),
                        newContentDigest = newDigest
                    )
                }.getOrElse { err ->
                    WriteTargetResult.Failure(err.localizedMessage)
                }
            }
            is LyricSource.ExternalDocumentUri -> {
                val uri = runCatching { Uri.parse(source.uri) }.getOrNull()
                    ?: return@withContext WriteTargetResult.Failure("Invalid document URI")
                writeTextToUri(uri, output.text)?.let { err ->
                    return@withContext WriteTargetResult.Failure(err)
                }
                WriteTargetResult.Success(
                    updatedSource = source.copy(
                        formatHint = output.format.toLyricFormat(),
                        contentDigest = newDigest
                    ),
                    newContentDigest = newDigest
                )
            }
            is LyricSource.EmbeddedTag -> {
                if (source.isAmbiguousMergedValue) {
                    return@withContext WriteTargetResult.Failure("Ambiguous multi-value tag cannot be overwritten")
                }
                val tags = singleKeyTagInfo(source.tagKey, output.text)
                val targetSong = if (source.songPath.isNotBlank() && source.songPath != song.path) {
                    song.copy(path = source.songPath)
                } else {
                    song
                }
                val res = writeSongTags(targetSong, tags)
                if (res.isSuccess) {
                    WriteTargetResult.Success(
                        updatedSource = source.copy(contentDigest = newDigest, keyValueCount = 1),
                        newContentDigest = newDigest
                    )
                } else {
                    val err = res.exceptionOrNull()
                    if (err is WritePermissionRequiredException) {
                        WriteTargetResult.PermissionRequired(
                            targetPath = source.songPath,
                            permissionPayload = err.intentSender
                        )
                    } else {
                        WriteTargetResult.Failure(err?.localizedMessage)
                    }
                }
            }
            else -> WriteTargetResult.Failure("Read-only source")
        }
    }

    override suspend fun inspectNewAudioTagTarget(
        songPath: String,
        format: ExportFormat
    ): NewAudioTagInspection = withContext(Dispatchers.IO) {
        if (songPath.isBlank()) return@withContext NewAudioTagInspection(isOccupied = false)
        audioTagRepository.clear(songPath)
        val info = runCatching { audioTagRepository.readTagsBlocking(songPath) }.getOrNull()
            ?: return@withContext NewAudioTagInspection(isOccupied = false)
        val isTtml = format == ExportFormat.TTML
        val targetKey = if (isTtml) "TTMLLYRIC" else "LYRICS"
        val keyValues = info.customTags.entries
            .filter { it.key.equals(targetKey, ignoreCase = true) }
            .flatMap { it.value }
            .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        val fallbackExisting = if (isTtml) {
            info.embeddedLyrics.ttmlSelection
                ?.takeIf { it.tagKey.equals(targetKey, ignoreCase = true) }
                ?.content
        } else {
            info.embeddedLyrics.lyricsSelection
                ?.takeIf { it.tagKey.equals(targetKey, ignoreCase = true) }
                ?.content
                ?: info.lyrics?.takeIf {
                    it.isNotBlank() && info.embeddedLyrics.lyricsSelection?.origin == EmbeddedLyricOrigin.MERGED_STANDARD
                }
        }
        val effectiveValues = if (keyValues.isNotEmpty()) keyValues else listOfNotNull(fallbackExisting)
        if (effectiveValues.isEmpty()) {
            NewAudioTagInspection(isOccupied = false)
        } else {
            NewAudioTagInspection(
                isOccupied = true,
                existingDigest = LyricDocumentLoader.sha256Hex(effectiveValues.joinToString("\u0000")),
                keyValueCount = effectiveValues.size
            )
        }
    }

    override suspend fun writeToNewAudioTag(
        songPath: String,
        output: PreparedOutput
    ): WriteTargetResult = withContext(Dispatchers.IO) {
        val isTtml = output.format == ExportFormat.TTML
        val tagKey = if (isTtml) "TTMLLYRIC" else "LYRICS"
        val tags = if (isTtml) {
            AudioTagInfo(ttmlLyrics = output.text)
        } else {
            AudioTagInfo(lyrics = output.text)
        }
        val targetSong = if (songPath.isNotBlank() && songPath != song.path) {
            song.copy(path = songPath)
        } else {
            song
        }
        val res = writeSongTags(targetSong, tags)
        if (res.isSuccess) {
            val newDigest = LyricDocumentLoader.sha256Hex(output.text)
            WriteTargetResult.Success(
                updatedSource = LyricSource.EmbeddedTag(
                    songPath = songPath,
                    tagKey = tagKey,
                    valueIndex = 0,
                    isDedicatedTtmlKey = isTtml,
                    isAmbiguousMergedValue = false,
                    contentDigest = newDigest
                ),
                newContentDigest = newDigest
            )
        } else {
            val err = res.exceptionOrNull()
            if (err is WritePermissionRequiredException) {
                WriteTargetResult.PermissionRequired(
                    targetPath = songPath,
                    permissionPayload = err.intentSender
                )
            } else {
                WriteTargetResult.Failure(err?.localizedMessage)
            }
        }
    }

    override suspend fun writeToExportUri(
        uri: String,
        output: PreparedOutput
    ): WriteTargetResult = withContext(Dispatchers.IO) {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull()
            ?: return@withContext WriteTargetResult.Failure("Invalid export URI")
        writeTextToUri(parsed, output.text)?.let { err ->
            return@withContext WriteTargetResult.Failure(err)
        }
        val newDigest = LyricDocumentLoader.sha256Hex(output.text)
        val displayName = queryDisplayName(parsed) ?: "lyrics.${output.format.extension()}"
        WriteTargetResult.Success(
            updatedSource = LyricSource.ExternalDocumentUri(
                uri = uri,
                displayName = displayName,
                formatHint = output.format.toLyricFormat(),
                contentDigest = newDigest
            ),
            newContentDigest = newDigest
        )
    }

    override suspend fun invalidateCaches(songPath: String) {
        withContext(Dispatchers.IO) {
            if (songPath.isNotBlank()) {
                audioTagRepository.clear(songPath)
            }
            musicRepository.clearMetadataCache(song)
            TagEditorEditTracker.mark(song)
        }
    }

    /**
     * Reads a user-picked local lyric document (SAF URI) directly through PR1's [LyricDocumentLoader],
     * including completely untimed / half-timed TTML files that auto playback selection skips.
     */
    suspend fun loadImportedDocumentUri(uri: Uri): Pair<LoadedLyrics, OriginalSnapshot>? =
        withContext(Dispatchers.IO) {
            val ignoreHeaderTags = SettingsManager.getInstance(context).ignoreLyricHeaderTags.first()
            loadDocumentUriInternal(uri, ignoreHeaderTags)
        }

    /**
     * Reloads the exact currently opened [source] bypassing caches.
     * Returns null when the exact target is missing, unreadable, or fails to parse so the caller
     * can keep the user's unsaved draft intact.
     */
    suspend fun reloadExactSource(
        source: LyricSource,
        readSong: Song,
        preferEmbedded: Boolean,
        preferTtmlOverride: Boolean?
    ): Pair<LoadedLyrics, OriginalSnapshot?>? = withContext(Dispatchers.IO) {
        val ignoreHeaderTags = SettingsManager.getInstance(context).ignoreLyricHeaderTags.first()
        musicRepository.clearMetadataCache(readSong)
        when (source) {
            is LyricSource.ExternalFile -> {
                val file = File(source.path)
                if (!file.exists()) return@withContext null
                val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: return@withContext null
                val digest = LyricDocumentLoader.sha256Hex(raw)
                val updatedSource = source.copy(contentDigest = digest)
                val loaded = LyricDocumentLoader.load(raw, updatedSource, ignoreHeaderTags)
                    ?: LyricDocumentLoader.loadPlainTextFallback(raw, updatedSource, ignoreHeaderTags)
                    ?: return@withContext null
                loaded to OriginalSnapshot(source = updatedSource, contentDigest = digest)
            }
            is LyricSource.ExternalDocumentUri -> {
                val uri = runCatching { Uri.parse(source.uri) }.getOrNull() ?: return@withContext null
                loadDocumentUriInternal(uri, ignoreHeaderTags)
            }
            is LyricSource.EmbeddedTag -> {
                audioTagRepository.clear(source.songPath)
                val read = readOriginalBypassingCache(source) as? OriginalReadResult.Content
                    ?: return@withContext null
                val raw = read.rawText
                val digest = LyricDocumentLoader.sha256Hex(raw)
                val updatedSource = source.copy(contentDigest = digest, keyValueCount = read.keyValueCount)
                val loaded = LyricDocumentLoader.load(raw, updatedSource, ignoreHeaderTags)
                    ?: LyricDocumentLoader.loadPlainTextFallback(raw, updatedSource, ignoreHeaderTags)
                    ?: return@withContext null
                loaded to OriginalSnapshot(source = updatedSource, contentDigest = digest)
            }
            is LyricSource.EmbeddedStpp -> {
                audioTagRepository.clear(source.songPath)
                val info = runCatching { audioTagRepository.readTags(source.songPath) }.getOrNull()
                    ?: return@withContext null
                val stppSelection = info.embeddedLyrics.ttmlSelection
                    ?.takeIf { it.origin == EmbeddedLyricOrigin.STPP }
                    ?: return@withContext null
                val digest = LyricDocumentLoader.sha256Hex(stppSelection.content)
                val updatedSource = source.copy(contentDigest = digest)
                val loaded = LyricDocumentLoader.load(stppSelection.content, updatedSource, ignoreHeaderTags)
                    ?: return@withContext null
                loaded to null
            }
            is LyricSource.RemoteSidecarCache, is LyricSource.Online, LyricSource.InMemory -> {
                val loaded = when {
                    preferEmbedded -> {
                        musicRepository.getLoadedLyrics(readSong, SettingsManager.LYRIC_SOURCE_EMBEDDED)
                            ?: musicRepository.getLoadedLyrics(readSong)
                    }
                    preferTtmlOverride != null -> {
                        musicRepository.reloadLoadedLyricsByFormat(readSong, preferTtmlOverride)
                            ?: musicRepository.getLoadedLyrics(readSong)
                    }
                    else -> musicRepository.getLoadedLyrics(readSong)
                } ?: return@withContext null
                loaded to null
            }
        }
    }

    private fun loadDocumentUriInternal(
        uri: Uri,
        ignoreHeaderTags: Boolean
    ): Pair<LoadedLyrics, OriginalSnapshot>? {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull() ?: return null
        if (raw.isBlank()) return null
        val displayName = queryDisplayName(uri) ?: "imported.lrc"
        val formatHint = formatHintFromName(displayName)
        val digest = LyricDocumentLoader.sha256Hex(raw)
        val source = LyricSource.ExternalDocumentUri(
            uri = uri.toString(),
            displayName = displayName,
            formatHint = formatHint,
            contentDigest = digest
        )
        val loaded = LyricDocumentLoader.load(raw, source, ignoreHeaderTags = ignoreHeaderTags)
            ?: LyricDocumentLoader.loadPlainTextFallback(raw, source, ignoreHeaderTags = ignoreHeaderTags)
            ?: return null
        return loaded to OriginalSnapshot(source = source, contentDigest = digest)
    }

    private fun singleKeyTagInfo(tagKey: String, text: String): AudioTagInfo = when {
        tagKey.equals("LYRICS", ignoreCase = true) -> AudioTagInfo(lyrics = text)
        tagKey.equals("TTMLLYRIC", ignoreCase = true) -> AudioTagInfo(ttmlLyrics = text)
        else -> AudioTagInfo(customTags = mapOf(tagKey to listOf(text)))
    }

    private fun writeTextToUri(uri: Uri, text: String): String? {
        return runCatching {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri, "w")
                ?: context.contentResolver.openOutputStream(uri)
                ?: return "Cannot open output stream"
            stream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
            null
        }.getOrElse { it.localizedMessage ?: "Write failed" }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun formatHintFromName(name: String): LyricFormat? {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".ttml") || lower.endsWith(".xml") -> LyricFormat.TTML
            lower.endsWith(".elrc") -> LyricFormat.ELRC
            lower.endsWith(".lrc") -> LyricFormat.LRC
            else -> null
        }
    }

    private fun ExportFormat.toLyricFormat(): LyricFormat = when (this) {
        ExportFormat.LRC -> LyricFormat.LRC
        ExportFormat.ELRC -> LyricFormat.ELRC
        ExportFormat.TTML -> LyricFormat.TTML
    }

    private fun ExportFormat.extension(): String = when (this) {
        ExportFormat.LRC -> "lrc"
        ExportFormat.ELRC -> "elrc"
        ExportFormat.TTML -> "ttml"
    }
}
