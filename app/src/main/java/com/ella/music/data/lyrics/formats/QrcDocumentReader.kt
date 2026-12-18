package com.ella.music.data.lyrics.formats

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
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.parser.LyricTextFilters
import com.ella.music.data.parser.decodeHtmlCompat

/**
 * Native reader for plain QQ Music QRC lyrics (`[lineStart,lineDuration]word(start,dur)...`).
 *
 * Preserves:
 * - File-timeline absolute timestamps (never subtracts `offset` during read).
 * - Separate line end (`lineStart + lineDuration`) vs last word end.
 * - Literal parentheses and meaningful whitespace in lyric text.
 * - Untimed trailing punctuation/text as untimed [TextUnit]s.
 * - Original source line order (no reordering or deduplication).
 */
internal object QrcDocumentReader {

    private val metaTagPattern = Regex("""^\[([A-Za-z][A-Za-z0-9 _\-]*):(.*)]$""")
    private val lineHeaderPattern = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val wordMarkerPattern = Regex("""\((\d+),(\d+)\)""")
    private val krcWordPattern = Regex("""<\d+,\d+,\d+>""")

    fun read(
        content: String,
        source: LyricSource = LyricSource.InMemory
    ): LoadedLyrics? {
        val sanitized = content.removePrefix("\uFEFF")
        if (sanitized.isBlank()) return null

        val rawLines = sanitized.lines()
        val headerMatches = rawLines.mapNotNull { lineHeaderPattern.matchEntire(it.trim()) }
        if (headerMatches.isEmpty()) return null
        if (headerMatches.any { krcWordPattern.containsMatchIn(it.groupValues[3]) }) return null

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var fileOffsetMs = 0L
        val customMeta = mutableListOf<Pair<String, String>>()
        val lines = mutableListOf<DocumentLine>()
        val findings = mutableListOf<ReadFinding>()
        var anyWordTimed = false

        rawLines.forEachIndexed { rawIndex, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed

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
            val lineId = "qrc-${lines.size}"

            if (lineDuration == 0L && body.isNotBlank()) {
                findings += ReadFinding(
                    code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                    lineId = lineId,
                    lineIndex = rawIndex + 1,
                    timeMs = lineStart,
                    detail = "QRC line has zero duration"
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
                var cursor = 0
                markers.forEach { marker ->
                    val rawWordText = body.substring(cursor, marker.range.first).decodeHtmlCompat()
                    cursor = marker.range.last + 1
                    val wordStart = marker.groupValues[1].toLongOrNull() ?: return@forEach
                    val wordDur = marker.groupValues[2].toLongOrNull() ?: 0L
                    val wordEnd = wordStart + wordDur

                    if (wordDur == 0L && rawWordText.isNotBlank()) {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineId = lineId,
                            lineIndex = rawIndex + 1,
                            timeMs = wordStart,
                            detail = "QRC word has zero duration"
                        )
                    }
                    if (lineEnd != null && wordEnd > lineEnd) {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineId = lineId,
                            lineIndex = rawIndex + 1,
                            timeMs = wordStart,
                            detail = "QRC word end ($wordEnd) exceeds line end ($lineEnd)"
                        )
                    }

                    if (rawWordText.isEmpty()) {
                        // End-only marker with empty text is not a timed word.
                        return@forEach
                    }

                    val isPlaceholder = LyricTextFilters.isPlaceholderOnlyLine(rawWordText)
                    val isRealTimedWord = rawWordText.isNotBlank() && !isPlaceholder
                    if (isRealTimedWord) {
                        hasExplicitTimedWord = true
                    }
                    units += TextUnit(
                        text = rawWordText,
                        startMs = if (isRealTimedWord) wordStart else null,
                        endMs = if (isRealTimedWord) wordEnd else null,
                        hasExplicitTiming = isRealTimedWord
                    )
                }

                if (cursor < body.length) {
                    val tail = body.substring(cursor).decodeHtmlCompat()
                    if (tail.isNotEmpty()) {
                        units += TextUnit(
                            text = tail,
                            startMs = null,
                            endMs = null,
                            hasExplicitTiming = false
                        )
                    }
                }
            }

            if (units.isEmpty()) return@forEachIndexed
            if (hasExplicitTimedWord) anyWordTimed = true

            val primary = Vocal(
                id = "$lineId-p",
                startMs = lineStart,
                endMs = lineEnd,
                units = units
            )
            lines += DocumentLine(
                id = lineId,
                startMs = lineStart,
                endMs = lineEnd,
                primary = primary
            )
        }

        if (lines.isEmpty()) return null

        val document = LyricDocument(
            sourceFormat = LyricFormat.QRC,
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
}
