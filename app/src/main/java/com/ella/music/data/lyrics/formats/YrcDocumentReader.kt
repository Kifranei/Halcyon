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
 * Native reader for Netease YRC lyrics (`[lineStart,lineDuration](wordStart,wordDur,param)text...`).
 *
 * Preserves:
 * - Pre-word absolute millisecond timestamps on the file timeline.
 * - Mixed line-timed and word-timed lines in the same document.
 * - Exact Latin word spaces without collapsing or padding.
 * - Separate line end (`lineStart + lineDuration`) vs last word end.
 * - Original source line order (no reordering or deduplication).
 */
internal object YrcDocumentReader {

    private val metaTagPattern = Regex("""^\[([A-Za-z][A-Za-z0-9 _\-]*):(.*)]$""")
    private val lineHeaderPattern = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val wordMarkerPattern = Regex("""\((\d+),(\d+),\d+\)""")

    fun read(
        content: String,
        source: LyricSource = LyricSource.InMemory
    ): LoadedLyrics? {
        val sanitized = content.removePrefix("\uFEFF")
        if (sanitized.isBlank()) return null

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var fileOffsetMs = 0L
        val customMeta = mutableListOf<Pair<String, String>>()
        val lines = mutableListOf<DocumentLine>()
        val findings = mutableListOf<ReadFinding>()
        var anyWordTimed = false

        sanitized.lines().forEachIndexed { rawIndex, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed
            // Netease YRC commonly starts with JSON credit lines like {"t":0,"c":[...]}
            if (trimmed.startsWith('{') && trimmed.endsWith('}')) return@forEachIndexed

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
            val lineId = "yrc-${lines.size}"

            if (lineDuration == 0L && body.isNotBlank()) {
                findings += ReadFinding(
                    code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                    lineId = lineId,
                    lineIndex = rawIndex + 1,
                    timeMs = lineStart,
                    detail = "YRC line has zero duration"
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

                    val wordStart = marker.groupValues[1].toLongOrNull() ?: return@forEachIndexed
                    val wordDur = marker.groupValues[2].toLongOrNull() ?: 0L
                    val wordEnd = wordStart + wordDur

                    if (wordDur == 0L && wordText.isNotBlank()) {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineId = lineId,
                            lineIndex = rawIndex + 1,
                            timeMs = wordStart,
                            detail = "YRC word has zero duration"
                        )
                    }
                    if (lineEnd != null && wordEnd > lineEnd) {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineId = lineId,
                            lineIndex = rawIndex + 1,
                            timeMs = wordStart,
                            detail = "YRC word end ($wordEnd) exceeds line end ($lineEnd)"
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
            sourceFormat = LyricFormat.YRC,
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
