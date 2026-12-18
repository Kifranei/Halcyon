package com.ella.music.data.lyrics.formats

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.parser.LyricTextFilters
import com.ella.music.data.parser.decodeHtmlCompat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

/**
 * Native reader for Kugou KRC lyrics (`[lineStart,lineDuration]<relStart,dur,param>word...`
 * with optional base64 `[language:...]` companion header).
 *
 * Preserves:
 * - Pre-word relative offsets added ONCE to `lineStart` on the file timeline.
 * - Companion translation (`type=1`) and pronunciation (`type=0`) alignment by source lyric
 *   line index, resilient to empty/filtered/out-of-order lines and malformed headers.
 * - Literal `(num,num)` parenthesized text without misidentifying as QRC.
 */
internal object KrcDocumentReader {

    private const val LANGUAGE_PREFIX = "[language:"
    private val metaTagPattern = Regex("""^\[([A-Za-z][A-Za-z0-9 _\-]*):(.*)]$""")
    private val lineHeaderPattern = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val wordMarkerPattern = Regex("""<(\d+),(\d+),\d+>""")

    private data class KrcLanguageData(
        val translations: List<String> = emptyList(),
        val pronunciations: List<List<String>> = emptyList(),
        val malformedHeader: Boolean = false
    )

    fun read(
        content: String,
        source: LyricSource = LyricSource.InMemory
    ): LoadedLyrics? {
        val sanitized = content.removePrefix("\uFEFF")
        if (sanitized.isBlank()) return null

        val rawLines = sanitized.lines()
        val findings = mutableListOf<ReadFinding>()

        val languageLine = rawLines.firstOrNull { it.trim().startsWith(LANGUAGE_PREFIX, ignoreCase = true) }?.trim()
        val languageData = decodeLanguageHeader(languageLine)
        if (languageData.malformedHeader) {
            findings += ReadFinding(
                code = ReadFindingCode.PARSE_ERROR,
                detail = "Malformed KRC [language:...] companion header",
                blocksInPlaceOverwrite = true
            )
        }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var fileOffsetMs = 0L
        val customMeta = mutableListOf<Pair<String, String>>()
        val lines = mutableListOf<DocumentLine>()
        var anyWordTimed = false
        var sourceLyricIndex = 0

        rawLines.forEachIndexed { rawIndex, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed
            if (trimmed.startsWith(LANGUAGE_PREFIX, ignoreCase = true)) return@forEachIndexed

            val header = lineHeaderPattern.matchEntire(trimmed)
            if (header == null) {
                metaTagPattern.matchEntire(trimmed)?.let { meta ->
                    val key = meta.groupValues[1].trim()
                    val value = meta.groupValues[2].trim()
                    when (key.lowercase()) {
                        "ti" -> title = value.takeIf { it.isNotEmpty() }
                        "ar" -> artist = value.takeIf { it.isNotEmpty() }
                        "al" -> album = value.takeIf { it.isNotEmpty() }
                        "offset" -> fileOffsetMs = value.toLongOrNull() ?: 0L
                        else -> customMeta += key to value
                    }
                }
                return@forEachIndexed
            }

            val lineStart = header.groupValues[1].toLongOrNull() ?: return@forEachIndexed
            val lineDuration = header.groupValues[2].toLongOrNull() ?: 0L
            val lineEnd = if (lineDuration > 0L) lineStart + lineDuration else null
            val body = header.groupValues[3]
            val lineId = "krc-${lines.size}"

            // Every [start,duration] line occupies one slot in KRC's source-line-index table.
            val currentLyricIndex = sourceLyricIndex++

            if (lineDuration == 0L && body.isNotBlank()) {
                findings += ReadFinding(
                    code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                    lineId = lineId,
                    lineIndex = rawIndex + 1,
                    timeMs = lineStart,
                    detail = "KRC line has zero duration"
                )
            }

            val markers = wordMarkerPattern.findAll(body).toList()
            val units = mutableListOf<TextUnit>()
            var hasExplicitTimedWord = false

            if (markers.isEmpty()) {
                val decoded = body.decodeHtmlCompat()
                if (decoded.isEmpty()) return@forEachIndexed
                units += TextUnit(
                    text = decoded,
                    startMs = null,
                    endMs = null,
                    hasExplicitTiming = false
                )
            } else {
                // Preserve any leading untimed text before the first marker.
                if (markers.first().range.first > 0) {
                    val prefix = body.substring(0, markers.first().range.first).decodeHtmlCompat()
                    if (prefix.isNotEmpty()) {
                        units += TextUnit(text = prefix, hasExplicitTiming = false)
                    }
                }

                markers.forEachIndexed { markerIdx, marker ->
                    val textStart = marker.range.last + 1
                    val textEnd = markers.getOrNull(markerIdx + 1)?.range?.first ?: body.length
                    val wordText = body.substring(textStart, textEnd).decodeHtmlCompat()
                    if (wordText.isEmpty()) return@forEachIndexed

                    val relOffset = marker.groupValues[1].toLongOrNull() ?: 0L
                    val wordDur = marker.groupValues[2].toLongOrNull() ?: 0L
                    val wordStart = lineStart + relOffset
                    val wordEnd = wordStart + wordDur

                    if (wordDur == 0L && wordText.isNotBlank()) {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineId = lineId,
                            lineIndex = rawIndex + 1,
                            timeMs = wordStart,
                            detail = "KRC word has zero duration"
                        )
                    }
                    if (lineEnd != null && wordEnd > lineEnd) {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineId = lineId,
                            lineIndex = rawIndex + 1,
                            timeMs = wordStart,
                            detail = "KRC word end ($wordEnd) exceeds line end ($lineEnd)"
                        )
                    }

                    val isPlaceholder = LyricTextFilters.isPlaceholderOnlyLine(wordText)
                    val isRealTimedWord = wordText.isNotBlank() && !isPlaceholder
                    if (isRealTimedWord) {
                        hasExplicitTimedWord = true
                    }
                    units += TextUnit(
                        text = wordText,
                        startMs = if (isRealTimedWord) wordStart else null,
                        endMs = if (isRealTimedWord) wordEnd else null,
                        hasExplicitTiming = isRealTimedWord
                    )
                }
            }

            if (units.isEmpty()) return@forEachIndexed
            if (hasExplicitTimedWord) anyWordTimed = true

            val translations = buildList {
                languageData.translations.getOrNull(currentLyricIndex)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { tr ->
                        add(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLATION,
                                origin = CompanionOrigin.HEADER,
                                order = 0,
                                rawText = tr
                            )
                        )
                    }
            }

            val transliterations = buildList {
                val syllables = languageData.pronunciations.getOrNull(currentLyricIndex).orEmpty()
                if (syllables.any { it.isNotBlank() }) {
                    val timedUnits = units.filter { it.hasExplicitTiming && it.startMs != null }
                    if (timedUnits.isNotEmpty() && syllables.size == timedUnits.size) {
                        val parts = timedUnits.mapIndexedNotNull { idx, unit ->
                            val pron = syllables[idx].takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                            TrackPart(
                                text = pron,
                                startMs = unit.startMs,
                                endMs = unit.endMs
                            )
                        }
                        if (parts.isNotEmpty()) {
                            add(
                                CompanionTrack(
                                    kind = CompanionKind.TRANSLITERATION,
                                    origin = CompanionOrigin.HEADER,
                                    order = 0,
                                    parts = parts,
                                    rawText = parts.joinToString(" ") { it.text }
                                )
                            )
                        }
                    } else {
                        val joined = syllables.filter { it.isNotBlank() }.joinToString(" ")
                        if (joined.isNotBlank()) {
                            if (timedUnits.isNotEmpty()) {
                                findings += ReadFinding(
                                    code = ReadFindingCode.AMBIGUOUS_RUBY_PAIRING,
                                    lineId = lineId,
                                    lineIndex = rawIndex + 1,
                                    timeMs = lineStart,
                                    detail = "KRC pronunciation token count (${syllables.size}) does not match timed words (${timedUnits.size})"
                                )
                            }
                            add(
                                CompanionTrack(
                                    kind = CompanionKind.TRANSLITERATION,
                                    origin = CompanionOrigin.HEADER,
                                    order = 0,
                                    rawText = joined
                                )
                            )
                        }
                    }
                }
            }

            val primary = Vocal(
                id = "$lineId-p",
                startMs = lineStart,
                endMs = lineEnd,
                units = units,
                translations = translations,
                transliterations = transliterations
            )
            lines += DocumentLine(
                id = lineId,
                startMs = lineStart,
                endMs = lineEnd,
                primary = primary
            )
        }

        if (lines.isEmpty()) return null

        if (languageData.translations.size > sourceLyricIndex || languageData.pronunciations.size > sourceLyricIndex) {
            findings += ReadFinding(
                code = ReadFindingCode.DANGLING_HEADER_REFERENCE,
                detail = "KRC language header contains more companion rows than source lyric lines"
            )
        }

        val document = LyricDocument(
            sourceFormat = LyricFormat.KRC,
            timingKind = if (anyWordTimed) LyricTimingKind.WORD else LyricTimingKind.LINE,
            metadata = LyricMetadata(
                title = title,
                artist = artist,
                album = album,
                customEntries = customMeta
            ),
            fileOffsetMs = fileOffsetMs,
            lines = lines,
            xmlSpacePreserve = true
        )
        return LoadedLyrics(
            document = document,
            source = source,
            findings = findings
        )
    }

    private fun decodeLanguageHeader(languageHeader: String?): KrcLanguageData {
        if (languageHeader.isNullOrBlank()) return KrcLanguageData()
        return runCatching {
            val encoded = languageHeader
                .substringAfter(LANGUAGE_PREFIX, "")
                .substringBeforeLast(']')
                .trim()
            if (encoded.isEmpty()) return KrcLanguageData(malformedHeader = true)
            val decoded = Base64.getDecoder().decode(encoded).decodeToString()
            val root = Json.parseToJsonElement(decoded).jsonObject
            val translations = mutableListOf<String>()
            val pronunciations = mutableListOf<List<String>>()
            root["content"]?.jsonArray?.forEach { element ->
                val item = element.jsonObject
                val rows = item["lyricContent"]?.jsonArray ?: return@forEach
                when (item["type"]?.jsonPrimitive?.intOrNull) {
                    1 -> rows.forEach { row ->
                        translations += row.jsonArray.joinToString("") { it.jsonPrimitive.content }
                    }
                    0 -> rows.forEach { row ->
                        pronunciations += row.jsonArray.map { syllable ->
                            syllable.jsonArray.joinToString("") { it.jsonPrimitive.content }
                        }
                    }
                }
            }
            KrcLanguageData(translations = translations, pronunciations = pronunciations)
        }.getOrElse {
            KrcLanguageData(malformedHeader = true)
        }
    }
}
