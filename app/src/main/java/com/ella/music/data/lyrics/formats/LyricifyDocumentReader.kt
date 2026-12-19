package com.ella.music.data.lyrics.formats

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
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
 * Native reader for Lyricify Syllable format (`[attr]word(start,dur)...`).
 *
 * Preserves:
 * - Post-word absolute millisecond timing with literal parentheses and spaces intact.
 * - Agent roles (`attr in {2, 5, 8}` -> `v2`, otherwise `v1`).
 * - Original order of background lines (`attr !in 0..5`) as independent background
 *   [DocumentLine] entries so multiple backgrounds are never dropped by heuristic merging.
 */
internal object LyricifyDocumentReader {

    private val metaTagPattern = Regex("""^\[([A-Za-z][A-Za-z0-9 _\-]*):(.*)]$""")
    private val attributePattern = Regex("""^\[(\d+)]""")
    private val wordMarkerPattern = Regex("""\((\d+),(\d+)\)""")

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
        val seenAgents = LinkedHashSet<String>()
        var anyWordTimed = false

        sanitized.lines().forEachIndexed { rawIndex, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed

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
                return@forEachIndexed
            }

            val attrMatch = attributePattern.find(trimmed)
            val attr = attrMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            val body = if (attrMatch != null) trimmed.substring(attrMatch.range.last + 1) else trimmed

            val markers = wordMarkerPattern.findAll(body).toList()
            if (markers.isEmpty()) return@forEachIndexed

            val lineId = "lyricify-${lines.size}"
            val units = mutableListOf<TextUnit>()
            var hasExplicitTimedWord = false
            var minStart: Long? = null
            var maxEnd: Long? = null
            var cursor = 0

            markers.forEach { marker ->
                val wordText = body.substring(cursor, marker.range.first).decodeHtmlCompat()
                cursor = marker.range.last + 1
                val wordStart = marker.groupValues[1].toLongOrNull() ?: return@forEach
                val wordDur = marker.groupValues[2].toLongOrNull() ?: 0L
                val wordEnd = wordStart + wordDur

                if (minStart == null || wordStart < minStart) minStart = wordStart
                if (maxEnd == null || wordEnd > maxEnd) maxEnd = wordEnd

                if (wordDur == 0L && wordText.isNotBlank()) {
                    findings += ReadFinding(
                        code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                        lineId = lineId,
                        lineIndex = rawIndex + 1,
                        timeMs = wordStart,
                        detail = "Lyricify word has zero duration"
                    )
                }

                if (wordText.isEmpty()) return@forEach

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

            if (cursor < body.length) {
                val tail = body.substring(cursor).decodeHtmlCompat()
                if (tail.isNotEmpty()) {
                    units += TextUnit(text = tail, hasExplicitTiming = false)
                }
            }

            if (units.isEmpty() || minStart == null) return@forEachIndexed
            if (hasExplicitTimedWord) anyWordTimed = true

            val isBackground = attr != null && attr !in 0..5
            val agentId = if (attr != null) {
                val resolved = if (attr == 2 || attr == 5 || attr == 8) "v2" else "v1"
                seenAgents += resolved
                resolved
            } else {
                null
            }

            if (isBackground) {
                val bgVocal = Vocal(
                    id = "$lineId-bg-0",
                    agentIds = listOfNotNull(agentId),
                    startMs = minStart,
                    endMs = maxEnd,
                    units = units
                )
                lines += DocumentLine(
                    id = lineId,
                    startMs = minStart,
                    endMs = maxEnd,
                    primary = null,
                    backgrounds = listOf(bgVocal)
                )
            } else {
                val primary = Vocal(
                    id = "$lineId-p",
                    agentIds = listOfNotNull(agentId),
                    startMs = minStart,
                    endMs = maxEnd,
                    units = units
                )
                lines += DocumentLine(
                    id = lineId,
                    startMs = minStart,
                    endMs = maxEnd,
                    primary = primary
                )
            }
        }

        if (lines.isEmpty()) return null

        val agents = seenAgents.map { id -> LyricAgent(id = id, type = "person") }
        val document = LyricDocument(
            sourceFormat = LyricFormat.LYRICIFY,
            timingKind = if (anyWordTimed) LyricTimingKind.WORD else LyricTimingKind.LINE,
            metadata = LyricMetadata(
                title = title,
                artist = artist,
                album = album,
                customEntries = customMeta
            ),
            fileOffsetMs = fileOffsetMs,
            agents = agents,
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
