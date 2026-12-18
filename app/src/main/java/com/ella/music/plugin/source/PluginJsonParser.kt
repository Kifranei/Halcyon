package com.ella.music.plugin.source

import com.ella.music.data.lyrics.CompanionCandidate
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.OnlineCompanionMatcher
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.DocumentWriteOptions
import com.ella.music.data.lyrics.export.ExportFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

class PluginJsonParser(
    private val json: Json
) {
    fun parseSongResults(rawJson: String, pluginId: String, pluginName: String): List<PluginSongSearchResult> =
        parseSongResultItems(rawJson, pluginId, pluginName, requireId = true)

    fun parseCoverResults(
        rawJson: String,
        pluginId: String,
        pluginName: String,
        enforceApi4Contract: Boolean = false
    ): List<PluginSongSearchResult> = parseSongResultItems(
        rawJson = rawJson,
        pluginId = pluginId,
        pluginName = pluginName,
        requireId = false,
        enforceCoverJudgmentMetadata = enforceApi4Contract
    )

    private fun parseSongResultItems(
        rawJson: String,
        pluginId: String,
        pluginName: String,
        requireId: Boolean,
        enforceCoverJudgmentMetadata: Boolean = false
    ): List<PluginSongSearchResult> {
        val root = json.parseToJsonElement(rawJson)
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> root.array("items", "results", "songs", "data") ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return items.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val coverUrl = obj.string("picUrl", "coverUrl", "cover_url", "artworkUrl").orEmpty()
            val id = obj.string("id", "songId", "trackId")
                ?: if (requireId) return@mapIndexedNotNull null else coverUrl.ifBlank {
                    "$pluginId:cover:$index"
                }
            val title = obj.string("title", "name", "songName").orEmpty()
            val artist = obj.string("artist", "artists", "singer").orEmpty()
            val album = obj.string("album", "albumName").orEmpty()
            val date = obj.string("year", "date", "releaseDate", "release_date").orEmpty()
            if (enforceCoverJudgmentMetadata && listOf(title, artist, album, date, coverUrl).any(String::isBlank)) {
                return@mapIndexedNotNull null
            }
            PluginSongSearchResult(
                id = id,
                pluginId = pluginId,
                pluginName = pluginName,
                title = title,
                artist = artist,
                album = album,
                duration = obj.long("duration", "durationMs", "duration_ms") ?: 0L,
                date = date,
                trackNumber = obj.string("trackNumber", "trackerNumber", "track_number").orEmpty(),
                picUrl = coverUrl,
                fields = obj.stringMap("fields", "metadata").orEmpty(),
                internal = obj.stringMap("internal").orEmpty()
                    .filter { (key, value) -> key.isNotBlank() && key.length <= 64 && value.length <= 4096 }
                    .entries.take(64).associate { it.key to it.value }
            )
        }
    }

    fun parseLyricsCandidates(
        rawJson: String,
        pluginId: String,
        pluginName: String,
        fallbackSong: PluginSongSearchResult,
        enforceApi4Contract: Boolean = false
    ): List<PluginLyricsCandidateResult> {
        val root = json.parseToJsonElement(rawJson)
        if (root is JsonNull) return emptyList()
        val candidateElements = when (root) {
            is JsonArray -> root.toList()
            is JsonObject -> root.array("items", "results", "candidates")?.toList() ?: listOf(root)
            else -> listOf(root)
        }
        return candidateElements.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject
            val tags = obj?.stringMap("tags").orEmpty()
            if (enforceApi4Contract && listOf(tags["ti"], tags["ar"], tags["al"], tags["date"])
                    .any { it.isNullOrBlank() }
            ) {
                return@mapIndexedNotNull null
            }
            val lyrics = parseLyrics(element.toString()) ?: return@mapIndexedNotNull null
            val candidateId = if (candidateElements.size == 1) {
                fallbackSong.id
            } else {
                "${fallbackSong.id}:lyrics:$index"
            }
            PluginLyricsCandidateResult(
                song = fallbackSong.copy(
                    id = candidateId,
                    title = tags["ti"] ?: fallbackSong.title,
                    artist = tags["ar"] ?: fallbackSong.artist,
                    album = tags["al"] ?: fallbackSong.album,
                    date = tags["date"] ?: fallbackSong.date
                ),
                lyrics = lyrics
            )
        }
    }

    fun parseLyrics(rawJson: String): PluginLyricsResult? =
        parseLyricsElement(json.parseToJsonElement(rawJson))

    private fun parseLyricsElement(root: JsonElement): PluginLyricsResult? {
        if (root is JsonArray) {
            return root.firstNotNullOfOrNull { parseLyricsElement(it) }
        }
        if (root is JsonNull) return null
        if (root is JsonPrimitive) {
            val lrc = root.contentOrNull.orEmpty()
            return lrc.takeIf { it.isNotBlank() }?.let {
                PluginLyricsResult(
                    tags = emptyMap(),
                    original = emptyList(),
                    translated = null,
                    romanization = null,
                    payloadType = PluginLyricsPayloadType.RAW_PLAIN_LRC,
                    rawPlainLrc = it
                )
            }
        }
        val obj = root as? JsonObject ?: return null
        if (obj.boolean("notFound") == true) return null
        val tags = obj.stringMap("tags").orEmpty()
        val payloadType = obj.primitiveString("type")?.toPayloadType() ?: PluginLyricsPayloadType.STRUCTURED
        val rawPlain = obj.primitiveString("rawPlainLrc", "raw_plain_lrc", "plainLrc", "plain_lrc", "lrc", "originalLrc", "original_lrc").orEmpty()
        val rawOriginal = obj.primitiveString("original").orEmpty()
        val rawVerbatim = obj.primitiveString("rawVerbatimLrc", "raw_verbatim_lrc").orEmpty()
        val rawEnhanced = obj.primitiveString("rawEnhancedLrc", "raw_enhanced_lrc").orEmpty()
        val rawTtml = obj.primitiveString("rawTtml", "raw_ttml").orEmpty()
        val rawMulti = obj.primitiveString("rawMultiPersonEnhancedLrc", "raw_multi_person_enhanced_lrc").orEmpty()
        if (payloadType != PluginLyricsPayloadType.STRUCTURED) {
            val plain = rawPlain.ifBlank { rawOriginal }
            val hasRaw = when (payloadType) {
                PluginLyricsPayloadType.RAW_PLAIN_LRC -> plain.isNotBlank()
                PluginLyricsPayloadType.RAW_VERBATIM_LRC -> rawVerbatim.isNotBlank()
                PluginLyricsPayloadType.RAW_ENHANCED_LRC -> rawEnhanced.isNotBlank()
                PluginLyricsPayloadType.RAW_TTML -> rawTtml.isNotBlank()
                PluginLyricsPayloadType.RAW_MULTI_PERSON_ENHANCED_LRC -> rawMulti.isNotBlank()
                PluginLyricsPayloadType.STRUCTURED -> false
            }
            if (!hasRaw) return null
            return PluginLyricsResult(tags, emptyList(), null, null, payloadType, plain, rawVerbatim, rawEnhanced, rawTtml, rawMulti)
        }
        val original = obj.array("original", "lines").parseWordLines()
        if (original.isEmpty()) return null
        return PluginLyricsResult(
            tags = tags,
            original = original,
            translated = obj.array("translated", "translation", "translations").parseTextLines().takeIf { it.isNotEmpty() },
            romanization = obj.array("romanization", "romanized", "roma").parseWordLines().takeIf { it.isNotEmpty() }
        )
    }
}

enum class PluginLyricsRenderFormat {
    AUTO,
    WORD_LRC,
    ENHANCED_LRC,
    PLAIN_LRC,
    TTML
}

data class PluginLyricsRenderOptions(
    val format: PluginLyricsRenderFormat = PluginLyricsRenderFormat.AUTO,
    val includeTranslation: Boolean = true,
    val includeRomanization: Boolean = true
)

internal fun PluginLyricsRenderFormat.toExportFormat(document: LyricDocument): ExportFormat = when (this) {
    PluginLyricsRenderFormat.TTML -> ExportFormat.TTML
    PluginLyricsRenderFormat.WORD_LRC -> ExportFormat.WORD_LRC
    PluginLyricsRenderFormat.ENHANCED_LRC -> ExportFormat.ELRC
    PluginLyricsRenderFormat.PLAIN_LRC -> ExportFormat.LRC
    PluginLyricsRenderFormat.AUTO -> when {
        document.sourceFormat == LyricFormat.TTML -> ExportFormat.TTML
        document.timingKind == LyricTimingKind.WORD -> ExportFormat.ELRC
        else -> ExportFormat.LRC
    }
}

fun PluginLyricsResult.toEmbeddedLyricsText(
    options: PluginLyricsRenderOptions = PluginLyricsRenderOptions()
): String {
    val format = effectiveRenderFormat(options.format)
    directRawFor(format, options)?.let { raw ->
        return if (format == PluginLyricsRenderFormat.TTML) {
            raw.trim()
        } else {
            DocumentFormatWriters.stripCreditMetadataHeaders(raw)
        }
    }
    val document = toLyricDocument() ?: return ""
    val exportFormat = format.toExportFormat(document)
    val preparedDoc = if (exportFormat == ExportFormat.TTML) {
        document.copy(xmlSpacePreserve = true)
    } else {
        document
    }
    return DocumentFormatWriters.write(
        document = preparedDoc,
        format = exportFormat,
        options = DocumentWriteOptions(
            includeTranslation = options.includeTranslation,
            includeRomanization = options.includeRomanization,
            stripCreditHeaders = true,
            emitSameTimestampRomanization = options.includeRomanization
        )
    ).text.trim()
}

internal fun PluginLyricsResult.toLyricDocument(): LyricDocument? {
    val source = LyricSource.Online(provider = "plugin")
    if (payloadType != PluginLyricsPayloadType.STRUCTURED) {
        val raw = rawTtml
            .ifBlank { rawEnhancedLrc }
            .ifBlank { rawMultiPersonEnhancedLrc }
            .ifBlank { rawVerbatimLrc }
            .ifBlank { rawPlainLrc }
        return raw.takeIf { it.isNotBlank() }?.let {
            LyricDocumentLoader.load(it, source)?.document
        }
    }

    val sortedOriginal = original.sortedBy { it.start }
    var hasAnyWordTiming = false
    val docLines = sortedOriginal.mapIndexedNotNull { index, line ->
        val text = line.text
        if (text.isBlank()) return@mapIndexedNotNull null
        val isWordTimed = line.hasExplicitWords && line.words.isNotEmpty()
        val units = if (isWordTimed) {
            hasAnyWordTiming = true
            line.words.map { w ->
                TextUnit(
                    text = w.text,
                    startMs = w.start,
                    endMs = w.end.takeIf { it >= w.start },
                    hasExplicitTiming = true
                )
            }
        } else {
            listOf(TextUnit(text = text, hasExplicitTiming = false))
        }
        val explicitEnd = line.end.takeIf { it > line.start }
            ?: line.words.lastOrNull()?.end?.takeIf { it > line.start }
        DocumentLine(
            id = "plugin-$index",
            startMs = line.start,
            endMs = explicitEnd,
            primary = Vocal(
                id = "plugin-v-$index",
                startMs = line.start,
                endMs = explicitEnd,
                units = units
            )
        )
    }
    if (docLines.isEmpty()) return null

    val baseDoc = LyricDocument(
        sourceFormat = if (hasAnyWordTiming) LyricFormat.ELRC else LyricFormat.LRC,
        timingKind = if (hasAnyWordTiming) LyricTimingKind.WORD else LyricTimingKind.LINE,
        xmlSpacePreserve = true,
        metadata = LyricMetadata(
            title = tags["ti"]?.takeIf { it.isNotBlank() },
            artist = tags["ar"]?.takeIf { it.isNotBlank() },
            album = tags["al"]?.takeIf { it.isNotBlank() }
        ),
        lines = docLines
    )

    val translationCandidates = translated.orEmpty().mapNotNull { line ->
        val text = line.text.trim()
        if (text.isBlank()) return@mapNotNull null
        CompanionCandidate(
            fileStartMs = line.start,
            text = text
        )
    }
    val romanCandidates = romanization.orEmpty().mapNotNull { line ->
        val text = line.text.trim()
        val parts = if (line.hasExplicitWords && line.words.isNotEmpty()) {
            line.words.map { w ->
                TrackPart(
                    text = w.text,
                    startMs = w.start,
                    endMs = w.end.takeIf { it >= w.start }
                )
            }
        } else {
            emptyList()
        }
        if (text.isBlank() && parts.isEmpty()) return@mapNotNull null
        CompanionCandidate(
            fileStartMs = line.start,
            text = text,
            timedParts = parts
        )
    }

    return OnlineCompanionMatcher.attachCandidates(
        document = baseDoc,
        translationCandidates = translationCandidates,
        pronunciationCandidates = romanCandidates,
        toleranceMs = OnlineCompanionMatcher.PLUGIN_STRUCTURED_TOLERANCE_MS
    )
}

fun PluginLyricsResult.defaultRenderFormat(): PluginLyricsRenderFormat =
    effectiveRenderFormat(PluginLyricsRenderFormat.AUTO)

private fun PluginLyricsResult.effectiveRenderFormat(requested: PluginLyricsRenderFormat): PluginLyricsRenderFormat {
    if (requested != PluginLyricsRenderFormat.AUTO) return requested
    return when {
        rawTtml.isNotBlank() -> PluginLyricsRenderFormat.TTML
        rawEnhancedLrc.isNotBlank() || rawMultiPersonEnhancedLrc.isNotBlank() -> PluginLyricsRenderFormat.ENHANCED_LRC
        rawVerbatimLrc.isNotBlank() -> PluginLyricsRenderFormat.WORD_LRC
        original.any { it.hasExplicitWords && it.words.isNotEmpty() } -> PluginLyricsRenderFormat.ENHANCED_LRC
        else -> PluginLyricsRenderFormat.PLAIN_LRC
    }
}

private fun PluginLyricsResult.directRawFor(
    format: PluginLyricsRenderFormat,
    options: PluginLyricsRenderOptions
): String? {
    if (!options.includeTranslation || !options.includeRomanization) return null
    return when (format) {
        PluginLyricsRenderFormat.TTML -> rawTtml.takeIf { it.isNotBlank() }
        PluginLyricsRenderFormat.ENHANCED_LRC -> rawEnhancedLrc
            .ifBlank { rawMultiPersonEnhancedLrc }
            .takeIf { it.isNotBlank() }
        PluginLyricsRenderFormat.WORD_LRC -> rawVerbatimLrc.takeIf { it.isNotBlank() }
        PluginLyricsRenderFormat.PLAIN_LRC -> rawPlainLrc.takeIf { it.isNotBlank() }
        PluginLyricsRenderFormat.AUTO -> null
    }
}

fun PluginSongSearchResult.toPluginSongRequest(): PluginSongRequest =
    PluginSongRequest(
        id = id,
        title = title,
        artist = artist,
        album = album,
        date = date,
        duration = duration,
        sourceId = pluginId,
        pluginId = pluginId,
        fields = fields,
        internal = internal
    )

private fun String.toPayloadType(): PluginLyricsPayloadType? = when (trim()) {
    "structured", "STRUCTURED" -> PluginLyricsPayloadType.STRUCTURED
    "rawPlainLrc", "raw_plain_lrc", "RAW_PLAIN_LRC", "plainLrc", "plain_lrc", "lrc" -> PluginLyricsPayloadType.RAW_PLAIN_LRC
    "rawVerbatimLrc", "raw_verbatim_lrc", "RAW_VERBATIM_LRC" -> PluginLyricsPayloadType.RAW_VERBATIM_LRC
    "rawEnhancedLrc", "raw_enhanced_lrc", "RAW_ENHANCED_LRC" -> PluginLyricsPayloadType.RAW_ENHANCED_LRC
    "rawTtml", "raw_ttml", "RAW_TTML", "ttml" -> PluginLyricsPayloadType.RAW_TTML
    "rawMultiPersonEnhancedLrc", "raw_multi_person_enhanced_lrc", "RAW_MULTI_PERSON_ENHANCED_LRC" -> PluginLyricsPayloadType.RAW_MULTI_PERSON_ENHANCED_LRC
    else -> null
}

private fun JsonArray?.parseWordLines(): List<PluginLyricsLine> = this?.mapNotNull { element ->
    val line = element as? JsonArray ?: return@mapNotNull null
    val start = line.longAt(0) ?: return@mapNotNull null
    val end = line.longAt(1) ?: start
    val wordsArray = line.arrayAt(2)
    val text = line.stringAt(2)
    when {
        wordsArray != null -> {
            val words = wordsArray.mapNotNull { wordElement ->
                val word = wordElement as? JsonArray ?: return@mapNotNull null
                PluginLyricsWord(
                    start = word.longAt(0) ?: start,
                    end = word.longAt(1) ?: end,
                    text = word.stringAt(2).orEmpty()
                ).takeIf { it.text.isNotEmpty() }
            }
            if (words.isEmpty()) null else PluginLyricsLine(
                start = start,
                end = end,
                words = words,
                lineText = null,
                hasExplicitWords = true
            )
        }
        !text.isNullOrEmpty() -> PluginLyricsLine(
            start = start,
            end = end,
            words = emptyList(),
            lineText = text,
            hasExplicitWords = false
        )
        else -> null
    }
}.orEmpty()

private fun JsonArray?.parseTextLines(): List<PluginLyricsLine> = this?.mapNotNull { element ->
    val line = element as? JsonArray ?: return@mapNotNull null
    val start = line.longAt(0) ?: return@mapNotNull null
    val end = line.longAt(1) ?: start
    val text = line.stringAt(2).orEmpty()
    if (text.isBlank()) null else PluginLyricsLine(
        start = start,
        end = end,
        words = emptyList(),
        lineText = text,
        hasExplicitWords = false
    )
}.orEmpty()

private fun JsonArray.longAt(index: Int): Long? =
    (getOrNull(index) as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

private fun JsonArray.stringAt(index: Int): String? = (getOrNull(index) as? JsonPrimitive)?.contentOrNull
private fun JsonArray.arrayAt(index: Int): JsonArray? = getOrNull(index) as? JsonArray
private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.array(vararg keys: String): JsonArray? = keys.firstNotNullOfOrNull { this[it] as? JsonArray }
private fun JsonObject.primitiveString(vararg keys: String): String? = keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.contentOrNull }
private fun JsonObject.long(vararg keys: String): Long? =
    keys.firstNotNullOfOrNull { key -> (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } }

private fun JsonObject.string(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    when (val value = this[key]) {
        is JsonPrimitive -> value.contentOrNull
        is JsonArray -> value.joinToString("/") { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull.orEmpty()
                is JsonObject -> item.string("name", "title", "value").orEmpty()
                else -> ""
            }
        }.takeIf { it.isNotBlank() }
        else -> null
    }
}

private fun JsonObject.stringMap(vararg keys: String): Map<String, String>? {
    val obj = keys.firstNotNullOfOrNull { this[it] as? JsonObject } ?: return null
    return obj.mapNotNull { (key, value) ->
        val text = when (value) {
            is JsonPrimitive -> value.contentOrNull
            else -> value.toString()
        }
        text?.takeIf { it.isNotBlank() }?.let { key to it }
    }.toMap()
}
