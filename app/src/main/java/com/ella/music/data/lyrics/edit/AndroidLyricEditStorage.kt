package com.ella.music.data.lyrics.edit

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ella.music.data.SettingsManager
import com.ella.music.data.exception.WritePermissionRequiredException
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.LyricsSidecarStorage
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.AudioTagRepository
import com.ella.music.data.metadata.EmbeddedLyricOrigin
import com.ella.music.data.metadata.cleanEmbeddedTagValue
import com.ella.music.data.model.Song
import com.ella.music.data.repository.MusicRepository
import com.ella.music.data.repository.embeddedLyricsSelection
import com.ella.music.ui.components.TagEditorEditTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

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

    override suspend fun inspectOriginalBypassingCache(source: LyricSource): WriteTargetSnapshot? =
        withContext(Dispatchers.IO) {
            val target = source.toWriteTargetIdentity() ?: return@withContext null
            val inspection = when (source) {
                is LyricSource.ExternalFile -> LyricsSidecarStorage.inspectFileTarget(File(source.path))
                is LyricSource.ExternalDocumentUri -> {
                    val uri = runCatching { Uri.parse(source.uri) }.getOrNull()
                        ?: return@withContext WriteTargetSnapshot(
                            target = target,
                            intent = WriteIntent.OVERWRITE,
                            inspection = TargetInspectionResult.Unreadable("Invalid document URI")
                        )
                    inspectDocumentStreamTarget { context.contentResolver.openInputStream(uri) }
                }
                is LyricSource.EmbeddedTag -> inspectAudioTagTarget(source.songPath, source.tagKey)
                else -> TargetInspectionResult.Unreadable("Unsupported original source")
            }
            WriteTargetSnapshot(
                target = target,
                intent = WriteIntent.OVERWRITE,
                inspection = inspection
            )
        }

    override suspend fun writeToOriginal(
        source: LyricSource,
        output: PreparedOutput
    ): WriteTargetResult = withContext(Dispatchers.IO) {
        val rawBytesDigest = LyricsSidecarStorage.sha256HexBytes(output.text.toByteArray(Charsets.UTF_8))
        when (source) {
            is LyricSource.ExternalFile -> {
                runCatching {
                    val file = File(source.path)
                    file.parentFile?.mkdirs()
                    file.writeText(output.text, Charsets.UTF_8)
                    WriteTargetResult.Success(
                        updatedSource = source.copy(
                            formatHint = output.format.toLyricFormat(),
                            contentDigest = rawBytesDigest
                        ),
                        newContentDigest = rawBytesDigest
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
                        contentDigest = rawBytesDigest
                    ),
                    newContentDigest = rawBytesDigest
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
                    val tagDigest = audioTagValuesDigest(listOf(output.text.cleanEmbeddedTagValue() ?: output.text))
                    WriteTargetResult.Success(
                        updatedSource = source.copy(contentDigest = tagDigest, keyValueCount = 1),
                        newContentDigest = tagDigest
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

    override suspend fun inspectAudioTagTarget(
        songPath: String,
        tagKey: String
    ): TargetInspectionResult = withContext(Dispatchers.IO) {
        if (songPath.isBlank()) return@withContext TargetInspectionResult.Unreadable("Blank song path")
        audioTagRepository.clear(songPath)
        val info = runCatching { audioTagRepository.readTagsForInspectionBlocking(songPath) }.getOrNull()
            ?: return@withContext TargetInspectionResult.Unreadable("Failed to read audio tags")
        inspectAudioTagByKey(info, tagKey)
    }

    override suspend fun writeToNewAudioTag(
        songPath: String,
        output: PreparedOutput
    ): WriteTargetResult = withContext(Dispatchers.IO) {
        val isTtml = output.format == ExportFormat.TTML
        val tagKey = tagKeyForExportFormat(output.format)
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
            val newDigest = audioTagValuesDigest(listOf(output.text.cleanEmbeddedTagValue() ?: output.text))
            WriteTargetResult.Success(
                updatedSource = LyricSource.EmbeddedTag(
                    songPath = songPath,
                    tagKey = tagKey,
                    valueIndex = 0,
                    isDedicatedTtmlKey = isTtml,
                    isAmbiguousMergedValue = false,
                    contentDigest = newDigest,
                    keyValueCount = 1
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
        val newDigest = LyricsSidecarStorage.sha256HexBytes(output.text.toByteArray(Charsets.UTF_8))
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
     * Reads a user-picked local lyric document (SAF URI) directly through [LyricDocumentLoader],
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
            is LyricSource.ExternalFile -> reloadExternalFileExact(source, ignoreHeaderTags)
            is LyricSource.ExternalDocumentUri -> {
                val uri = runCatching { Uri.parse(source.uri) }.getOrNull() ?: return@withContext null
                loadDocumentUriInternal(uri, ignoreHeaderTags)
            }
            is LyricSource.EmbeddedTag -> {
                audioTagRepository.clear(source.songPath)
                val info = runCatching { audioTagRepository.readTagsForInspectionBlocking(source.songPath) }.getOrNull()
                    ?: return@withContext null
                val read = readEmbeddedTagOriginal(info, source) as? OriginalReadResult.Content
                    ?: return@withContext null
                val raw = read.rawText
                val updatedSource = source.copy(contentDigest = read.contentDigest, keyValueCount = read.keyValueCount)
                val loaded = LyricDocumentLoader.load(raw, updatedSource, ignoreHeaderTags)
                    ?: LyricDocumentLoader.loadPlainTextFallback(raw, updatedSource, ignoreHeaderTags)
                    ?: return@withContext null
                loaded to OriginalSnapshot(
                    source = updatedSource,
                    contentDigest = read.contentDigest,
                    keyValueCount = read.keyValueCount
                )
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
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        val decoded = LyricsSidecarStorage.decodeBytesWithDigest(bytes) ?: return null
        val raw = decoded.content
        if (raw.isBlank()) return null
        val displayName = queryDisplayName(uri) ?: "imported.lrc"
        val formatHint = formatHintFromName(displayName)
        val digest = decoded.rawBytesDigest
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
        ExportFormat.ELRC, ExportFormat.WORD_LRC -> LyricFormat.ELRC
        ExportFormat.TTML -> LyricFormat.TTML
    }

    private fun ExportFormat.extension(): String = when (this) {
        ExportFormat.LRC -> "lrc"
        ExportFormat.ELRC -> "elrc"
        ExportFormat.WORD_LRC -> "lrc"
        ExportFormat.TTML -> "ttml"
    }
}

/**
 * Pure JVM-testable single-open reload for local external lyric files.
 * Decodes text and computes the raw-byte digest from the exact same read.
 */
internal fun reloadExternalFileExact(
    source: LyricSource.ExternalFile,
    ignoreHeaderTags: Boolean = false,
    openStream: (File) -> InputStream = { it.inputStream() }
): Pair<LoadedLyrics, OriginalSnapshot>? {
    val read = LyricsSidecarStorage.readFileWithDigest(File(source.path), openStream = openStream) ?: return null
    if (read.content.isBlank()) return null
    val updatedSource = source.copy(contentDigest = read.rawBytesDigest)
    val loaded = LyricDocumentLoader.load(read.content, updatedSource, ignoreHeaderTags)
        ?: LyricDocumentLoader.loadPlainTextFallback(read.content, updatedSource, ignoreHeaderTags)
        ?: return null
    return loaded to OriginalSnapshot(source = updatedSource, contentDigest = read.rawBytesDigest)
}

/**
 * Pure JVM-testable streaming inspection for document URIs.
 * Uses [LyricsSidecarStorage.inspectInputStream] without buffering the full payload in memory.
 */
internal fun inspectDocumentStreamTarget(
    openStream: () -> InputStream?
): TargetInspectionResult = runCatching {
    val stream = openStream() ?: return@runCatching TargetInspectionResult.NotFound
    stream.use { LyricsSidecarStorage.inspectInputStream(it) }
}.getOrElse { err ->
    TargetInspectionResult.Unreadable(err.message)
}

internal fun tagKeyForExportFormat(format: ExportFormat): String =
    if (format == ExportFormat.TTML) "TTMLLYRIC" else "LYRICS"

/**
 * Computes a deterministic digest over all values under a single tag key in original order,
 * incorporating both value count and per-value lengths to prevent boundary collisions.
 */
internal fun audioTagValuesDigest(values: List<String>): String {
    val encoded = buildString {
        append(values.size)
        for (value in values) {
            append('\u0000')
            append(value.length)
            append(':')
            append(value)
        }
    }
    return LyricDocumentLoader.sha256Hex(encoded)
}

/**
 * Shared key-based audio tag inspection for the editor and plugin match sheet.
 *
 * Reads all raw values under [tagKey] case-insensitively from [AudioTagInfo.customTags],
 * falling back to BOTH [AudioTagInfo.embeddedLyrics.lyricsSelection] and
 * [AudioTagInfo.embeddedLyrics.ttmlSelection] whose `tagKey` matches [tagKey] so TTML stored
 * inside the ordinary `LYRICS` key is never misclassified as empty.
 */
internal fun inspectAudioTagByKey(
    info: AudioTagInfo,
    tagKey: String
): TargetInspectionResult {
    val normalizedKey = tagKey.trim()
    if (normalizedKey.isEmpty()) {
        return TargetInspectionResult.Unreadable("Empty audio tag key")
    }
    val keyValues = info.customTags.entries
        .filter { it.key.equals(normalizedKey, ignoreCase = true) }
        .flatMap { it.value }
        .mapNotNull { it.cleanEmbeddedTagValue() }
    if (keyValues.isNotEmpty()) {
        return TargetInspectionResult.Occupied(
            digest = audioTagValuesDigest(keyValues),
            keyValueCount = keyValues.size
        )
    }

    val resolved = info.embeddedLyrics
    val fallbackValues = mutableListOf<String>()
    resolved.lyricsSelection
        ?.takeIf { it.tagKey != null && it.tagKey.equals(normalizedKey, ignoreCase = true) }
        ?.content
        ?.cleanEmbeddedTagValue()
        ?.let { fallbackValues.add(it) }
    resolved.ttmlSelection
        ?.takeIf { it.tagKey != null && it.tagKey.equals(normalizedKey, ignoreCase = true) }
        ?.content
        ?.cleanEmbeddedTagValue()
        ?.let { value ->
            if (value !in fallbackValues) fallbackValues.add(value)
        }

    if (fallbackValues.isNotEmpty()) {
        return TargetInspectionResult.Occupied(
            digest = audioTagValuesDigest(fallbackValues),
            keyValueCount = fallbackValues.size
        )
    }

    // If standard lyrics text exists on the ordinary LYRICS field without customTags (e.g.
    // malformed TTML candidate skipped by TtmlContentValidator), still treat LYRICS as occupied.
    if (normalizedKey.equals("LYRICS", ignoreCase = true)) {
        val rawStandard = info.lyrics.cleanEmbeddedTagValue()
        if (rawStandard != null) {
            return TargetInspectionResult.Occupied(
                digest = audioTagValuesDigest(listOf(rawStandard)),
                keyValueCount = 1
            )
        }
    }

    // If a dedicated TTML key is inspected and raw ttmlLyrics exists without verifiable key
    // ownership (not STPP and no matching customTags/selection key), stop rather than assuming Empty.
    if (normalizedKey.equals("TTMLLYRIC", ignoreCase = true) ||
        normalizedKey.equals("TTMLLYRICS", ignoreCase = true)
    ) {
        val rawTtml = info.ttmlLyrics.cleanEmbeddedTagValue()
        val ttmlSel = resolved.ttmlSelection
        if (rawTtml != null &&
            ttmlSel?.origin != EmbeddedLyricOrigin.STPP &&
            (ttmlSel?.tagKey == null)
        ) {
            return TargetInspectionResult.Unreadable("Unable to determine owning key for embedded TTML")
        }
    }

    return TargetInspectionResult.Empty
}

internal fun readEmbeddedTagOriginal(
    info: AudioTagInfo,
    source: LyricSource.EmbeddedTag
): OriginalReadResult {
    val keyInspection = inspectAudioTagByKey(info, source.tagKey)
    if (keyInspection is TargetInspectionResult.Unreadable) {
        return OriginalReadResult.Unreadable
    }
    if (keyInspection is TargetInspectionResult.Empty || keyInspection is TargetInspectionResult.NotFound) {
        return OriginalReadResult.Missing
    }
    val occupied = keyInspection as TargetInspectionResult.Occupied

    val matchingKeyEntries = info.customTags.entries
        .filter { it.key.equals(source.tagKey, ignoreCase = true) }
    val indexedCustomRaw = matchingKeyEntries
        .firstOrNull()
        ?.value
        ?.getOrNull(source.valueIndex)
        ?.cleanEmbeddedTagValue()
    val selection = info.embeddedLyricsSelection(preferTtml = source.isDedicatedTtmlKey)
    val raw = when {
        indexedCustomRaw != null -> indexedCustomRaw
        selection != null && (selection.tagKey == null || selection.tagKey.equals(source.tagKey, ignoreCase = true)) ->
            selection.content
        source.tagKey.equals("LYRICS", ignoreCase = true) ->
            info.lyrics.cleanEmbeddedTagValue()
                ?: info.embeddedLyrics.ttmlSelection
                    ?.takeIf { it.tagKey.equals(source.tagKey, ignoreCase = true) }
                    ?.content
        source.tagKey.equals("TTMLLYRIC", ignoreCase = true) || source.tagKey.equals("TTMLLYRICS", ignoreCase = true) ->
            info.ttmlLyrics.cleanEmbeddedTagValue()
                ?: matchingKeyEntries.firstOrNull()?.value?.getOrNull(source.valueIndex)?.cleanEmbeddedTagValue()
        else -> matchingKeyEntries.firstOrNull()?.value?.getOrNull(source.valueIndex)?.cleanEmbeddedTagValue()
    }
    return if (raw == null) {
        OriginalReadResult.Unreadable
    } else {
        OriginalReadResult.Content(
            contentDigest = occupied.digest,
            rawText = raw,
            keyValueCount = occupied.keyValueCount
        )
    }
}
