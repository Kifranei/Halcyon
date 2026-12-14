package com.ella.music.data.parser

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.shiftedBy
import java.util.Base64
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object EllaLyricsParser {
    private val lrcTimePattern = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,6}))?]""")
    private val lrcMetaPattern = Regex("""\[(ti|ar|al|by|offset|re|ve):\s*(.*)]""", RegexOption.IGNORE_CASE)
    private val timedWordMarkerPattern = Regex("""<([^>]+)>|\[([^\]]+)]""")
    private val backgroundLinePattern = Regex("""^\[bg:\s*(.*)]$""", RegexOption.IGNORE_CASE)
    private val lyricifySyllablePattern = Regex("""(.*?)\((\d+),(\d+)\)""")
    private val lyricifyAttributePattern = Regex("""^\[(\d+)]""")
    private val timestampOnlyPattern = Regex("""\d+(?::\d{1,2}){1,2}(?:[.:]\d{1,6})?""")
    private val krcLinePattern = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val krcWordPattern = Regex("""<(\d+),(\d+),\d+>""")
    private const val krcLanguagePrefix = "[language:"

    fun parse(content: String, ignoreHeaderTags: Boolean = false): LrcParser.LrcResult {
        val detected = com.ella.music.data.lyrics.LyricFormatDispatcher.detect(content)
        if (detected == com.ella.music.data.lyrics.document.LyricFormat.TTML) {
            return parseTtml(content) ?: LrcParser.LrcResult(lyrics = emptyList())
        }
        if (detected == com.ella.music.data.lyrics.document.LyricFormat.YRC) {
            com.ella.music.data.netease.parseNeteaseYrc(content).takeIf { it.isNotEmpty() }?.let {
                return LrcParser.LrcResult(lyrics = it)
            }
        }
        val normalized = preprocessLyricContent(content)
        val effective = if (normalized == content) detected else com.ella.music.data.lyrics.LyricFormatDispatcher.detect(normalized)
        return when (effective) {
            com.ella.music.data.lyrics.document.LyricFormat.TTML ->
                parseTtml(normalized) ?: LrcParser.LrcResult(lyrics = emptyList())
            com.ella.music.data.lyrics.document.LyricFormat.YRC ->
                com.ella.music.data.netease.parseNeteaseYrc(normalized).takeIf { it.isNotEmpty() }
                    ?.let { LrcParser.LrcResult(lyrics = it) }
                    ?: parseLrc(normalized, ignoreHeaderTags)
            com.ella.music.data.lyrics.document.LyricFormat.QRC ->
                parseQrc(normalized) ?: parseLrc(normalized, ignoreHeaderTags)
            com.ella.music.data.lyrics.document.LyricFormat.KRC ->
                parseKrc(normalized)
            com.ella.music.data.lyrics.document.LyricFormat.LYRICIFY ->
                parseLyricify(normalized) ?: parseLrc(normalized, ignoreHeaderTags)
            else -> parseLrc(normalized, ignoreHeaderTags)
        }
    }

    private fun preprocessLyricContent(content: String): String {
        var text = content
        val hasHtmlWrapper = text.contains("<html", ignoreCase = true) ||
            text.contains("<body", ignoreCase = true) ||
            text.contains("<br", ignoreCase = true)
        if (hasHtmlWrapper) {
            text = text.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            text = text.replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), "")
            text = text.replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
            text = text.replace(Regex("""</?(?:html|body|div|p|span|head|style|script)[^>]*>""", RegexOption.IGNORE_CASE), "")
        }
        if (text.contains('&')) {
            text = text
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
                .replace(Regex("""&#(\d+);""")) { match ->
                    val code = match.groupValues[1].toIntOrNull()
                    if (code != null && code in 32..65535) code.toChar().toString() else match.value
                }
        }
        return text
    }

    private data class KrcMetadata(
        val translations: List<String> = emptyList(),
        val pronunciations: List<List<String>> = emptyList()
    )

    /** Plain QQ QRC uses text(start,duration), with absolute millisecond word times.
     * Its [start,duration] line header is also used by KRC, whose word markers come BEFORE
     * the text and contain three fields. Keep the two formats separate. */
    private fun parseQrc(content: String): LrcParser.LrcResult? {
        val rawLines = content.lineSequence().map(String::trim).toList()
        val headers = rawLines.mapNotNull(krcLinePattern::matchEntire)
        if (headers.any { krcWordPattern.containsMatchIn(it.groupValues[3]) } ||
            headers.none { lyricifySyllablePattern.containsMatchIn(it.groupValues[3]) }
        ) return null

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var offset = 0L
        val lyrics = rawLines.mapNotNull { line ->
            lrcMetaPattern.matchEntire(line)?.let { meta ->
                val value = meta.groupValues[2].trim()
                when (meta.groupValues[1].lowercase()) {
                    "ti" -> title = value
                    "ar" -> artist = value
                    "al" -> album = value
                    "offset" -> offset = value.toLongOrNull() ?: 0L
                }
                return@mapNotNull null
            }
            val header = krcLinePattern.matchEntire(line) ?: return@mapNotNull null
            val start = header.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val duration = header.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            val body = header.groupValues[3]
            val matches = lyricifySyllablePattern.findAll(body).toList()
            val words = mutableListOf<LyricWord>()
            var lastWordEnd = start
            matches.forEach { marker ->
                val text = marker.groupValues[1].cleanTimedLyricSegment()
                val wordStart = marker.groupValues[2].toLongOrNull() ?: return@forEach
                val wordDuration = marker.groupValues[3].toLongOrNull() ?: return@forEach
                val wordEnd = wordStart + wordDuration.coerceAtLeast(1L)
                lastWordEnd = maxOf(lastWordEnd, wordEnd)
                if (text.isBlank()) {
                    // A timed separator has no sung glyph. Keep it on the previous word so
                    // renderers which skip whitespace-only words still draw the separator.
                    if (words.isNotEmpty()) words[words.lastIndex] = words.last().copy(text = words.last().text + text)
                } else {
                    words += LyricWord(text, wordStart, wordEnd)
                }
            }
            // Closing quotes/parentheses can follow the final timing tuple. They belong to
            // that last word, rather than disappearing from the displayed lyric.
            matches.lastOrNull()?.let { last ->
                val tail = body.substring(last.range.last + 1).cleanTimedLyricSegment()
                if (tail.isNotEmpty() && words.isNotEmpty()) {
                    words[words.lastIndex] = words.last().copy(text = words.last().text + tail)
                }
            }
            val text = (if (words.isEmpty()) body else words.joinToString("") { it.text }).cleanLyricText()
            if (text.isIgnorableLyricText()) return@mapNotNull null
            LyricLine(start, text, words = words.toDisplayWords(text),
                hasExplicitWordTiming = words.size > 1,
                endMs = maxOf(start + duration, lastWordEnd))
        }
        return LrcParser.LrcResult(
            lyrics.sortedBy { it.timeMs }.stripWholeLineOnlyWordTiming().shiftedBy(-offset),
            title,
            artist,
            album,
            offset
        )
            .takeIf { it.lyrics.isNotEmpty() }
    }

    private fun parseKrc(content: String): LrcParser.LrcResult {
        val rawLines = content.lines().map(String::trim)
        val metadata = decodeKrcMetadata(rawLines.firstOrNull { it.startsWith(krcLanguagePrefix) })
        var lyricIndex = 0
        val lyrics = rawLines.mapNotNull { line ->
            val match = krcLinePattern.matchEntire(line) ?: return@mapNotNull null
            val lineStart = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val lineDuration = match.groupValues[2].toLongOrNull() ?: 0L
            val rawContent = match.groupValues[3]
            val markers = krcWordPattern.findAll(rawContent).toList()
            if (markers.isEmpty()) {
                val plainText = rawContent.cleanLyricText()
                if (plainText.isIgnorableLyricText()) return@mapNotNull null
                val currentIndex = lyricIndex++
                val pronunciationText = metadata.pronunciations.getOrNull(currentIndex)
                    .orEmpty()
                    .filter(String::isNotBlank)
                    .joinToString(" ")
                    .takeIf(String::isNotBlank)
                return@mapNotNull LyricLine(
                    timeMs = lineStart,
                    text = plainText,
                    words = emptyList(),
                    hasExplicitWordTiming = false,
                    translation = metadata.translations.getOrNull(currentIndex)?.takeIf(String::isNotBlank),
                    pronunciation = pronunciationText,
                    endMs = (lineStart + lineDuration).takeIf { lineDuration > 0L }
                )
            }
            val words = markers.mapIndexedNotNull { index, marker ->
                val textStart = marker.range.last + 1
                val textEnd = markers.getOrNull(index + 1)?.range?.first ?: rawContent.length
                val text = rawContent.substring(textStart, textEnd)
                if (text.isEmpty()) return@mapIndexedNotNull null
                val offset = marker.groupValues[1].toLongOrNull() ?: 0L
                val duration = marker.groupValues[2].toLongOrNull() ?: 0L
                LyricWord(
                    text = text,
                    startMs = lineStart + offset,
                    endMs = lineStart + offset + duration.coerceAtLeast(1L)
                )
            }
            if (words.isEmpty()) return@mapNotNull null
            val currentIndex = lyricIndex++
            val pronunciationTokens = metadata.pronunciations.getOrNull(currentIndex).orEmpty()
            val pronunciationWords = if (pronunciationTokens.size == words.size) {
                words.mapIndexedNotNull { index, word ->
                    pronunciationTokens[index].takeIf(String::isNotBlank)?.let { pronunciation ->
                        LyricWord(pronunciation, word.startMs, word.endMs)
                    }
                }
            } else {
                emptyList()
            }
            LyricLine(
                timeMs = words.first().startMs,
                text = words.joinToString("") { it.text },
                words = words,
                translation = metadata.translations.getOrNull(currentIndex)?.takeIf(String::isNotBlank),
                pronunciation = pronunciationWords.joinToString(" ") { it.text }.takeIf(String::isNotBlank),
                pronunciationWords = pronunciationWords,
                endMs = maxOf(lineStart + lineDuration, words.last().endMs)
            )
        }
        return LrcParser.LrcResult(lyrics = lyrics.stripWholeLineOnlyWordTiming())
    }

    private fun decodeKrcMetadata(languageHeader: String?): KrcMetadata {
        if (languageHeader.isNullOrBlank()) return KrcMetadata()
        return runCatching {
            val encoded = languageHeader.substringAfter(krcLanguagePrefix).substringBeforeLast(']').trim()
            val root = Json.parseToJsonElement(
                Base64.getDecoder().decode(encoded).decodeToString()
            ).jsonObject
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
            KrcMetadata(translations, pronunciations)
        }.getOrDefault(KrcMetadata())
    }

    private fun parseLrc(content: String, ignoreHeaderTags: Boolean = false): LrcParser.LrcResult {
        val lines = mutableListOf<LyricLine>()
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var offset = 0L
        var companionTargetIndexes = emptyList<Int>()

        content.lines().forEach { raw ->
            val line = raw.trim()
            if (line.isBlank()) {
                companionTargetIndexes = emptyList()
                return@forEach
            }

            lrcMetaPattern.matchEntire(line)?.let { match ->
                when (match.groupValues[1].lowercase()) {
                    "ti" -> title = match.groupValues[2].trim()
                    "ar" -> artist = match.groupValues[2].trim()
                    "al" -> album = match.groupValues[2].trim()
                    "offset" -> offset = match.groupValues[2].trim().toLongOrNull() ?: 0L
                }
                companionTargetIndexes = emptyList()
                return@forEach
            }
            parseTimestampOnlyLine(line)?.let { endMs ->
                lines.applyLineEnd(companionTargetIndexes, endMs)
                companionTargetIndexes = emptyList()
                return@forEach
            }
            val withoutTimes = lrcTimePattern.replace(line, "").trim()
            val hasTimestamps = withoutTimes != line.trim()
            if (hasTimestamps && isPlaceholderOnlyLine(withoutTimes)) {
                val endMs = parseLrcTime(lrcTimePattern.findAll(line).last().groupValues)
                if (endMs > 0L) {
                    lines.applyLineEnd(companionTargetIndexes, endMs)
                }
                companionTargetIndexes = emptyList()
                return@forEach
            }
            if (hasTimestamps && withoutTimes.isBlank()) {
                companionTargetIndexes = emptyList()
                return@forEach
            }
            if (lrcGenericMetaPattern.matches(line) && !backgroundLinePattern.matches(line)) {
                companionTargetIndexes = emptyList()
                return@forEach
            }
            if (ignoreHeaderTags && isHeaderTagLine(line)) {
                companionTargetIndexes = emptyList()
                return@forEach
            }

            val parsed = parseLrcLine(line)
            if (parsed.isNotEmpty()) {
                val firstIndex = lines.size
                lines += parsed
                companionTargetIndexes = (firstIndex until lines.size).toList()
            } else if (!lines.appendUntimedTranslation(companionTargetIndexes, line)) {
                companionTargetIndexes = emptyList()
            }
        }

        return LrcParser.LrcResult(
            lyrics = mergeCompanionLines(lines)
                .stripWholeLineOnlyWordTiming()
                .shiftedBy(-offset),
            title = title,
            artist = artist,
            album = album,
            offset = offset
        )
    }

    private fun parseTimestampOnlyLine(line: String): Long? {
        val times = lrcTimePattern.findAll(line).toList()
        if (times.isEmpty()) return null
        var cursor = 0
        times.forEach { match ->
            if (line.substring(cursor, match.range.first).isNotBlank()) return null
            cursor = match.range.last + 1
        }
        if (line.substring(cursor).isNotBlank()) return null
        return parseLrcTime(times.last().groupValues)
    }

    private fun String?.mergeLyricCompanionText(text: String?): String? =
        listOfNotNull(this?.takeIf { it.isNotBlank() }, text?.takeIf { it.isNotBlank() })
            .distinct()
            .joinToString("\n")
            .takeIf { it.isNotBlank() }

    private fun MutableList<LyricLine>.applyLineEnd(indexes: List<Int>, endMs: Long) {
        indexes.forEach { index ->
            val line = getOrNull(index) ?: return@forEach
            if (endMs > line.timeMs) {
                this[index] = line.copy(endMs = line.endMs ?: endMs)
            }
        }
    }

    private fun MutableList<LyricLine>.appendUntimedTranslation(indexes: List<Int>, rawLine: String): Boolean {
        if (indexes.isEmpty()) return false
        val (_, content) = rawLine.extractLrcAgent()
        val text = content.cleanLyricSecondaryText()
        if (text.isIgnorableLyricText()) return false
        indexes.forEach { index ->
            val line = getOrNull(index) ?: return@forEach
            this[index] = line.copy(
                translation = line.translation.mergeLyricCompanionText(text)
            )
        }
        return true
    }

    private fun parseLrcLine(line: String): List<LyricLine> {
        backgroundLinePattern.matchEntire(line)?.let { match ->
            val content = match.groupValues[1].trim()
            val words = parseEnhancedWords(content, 0L)
            val text = if (words.isNotEmpty()) words.joinLyricText() else content.cleanLyricText()
            if (text.isIgnorableLyricText()) return emptyList()
            val hasLeadingWordMarker = timedWordMarkerPattern.matchAt(content.trimStart(), 0) != null
            val hasWordTiming = words.size > 1 ||
                (words.size == 1 && hasLeadingWordMarker && !text.hasMultipleSingableUnits())
            return listOf(
                LyricLine(
                    timeMs = words.firstOrNull()?.startMs ?: 0L,
                    text = "",
                    backgroundText = text,
                    backgroundWords = if (hasWordTiming) words.toDisplayWords(text) else emptyList(),
                    backgroundStartMs = words.firstOrNull()?.startMs ?: 0L,
                    backgroundEndMs = words.lastOrNull()?.endMs,
                    endMs = words.lastOrNull()?.endMs
                )
            )
        }

        val leadingTimes = line.leadingLrcTimeMatches()
        if (leadingTimes.isEmpty()) return emptyList()

        val contentStart = leadingTimes.last().range.last + 1
        val taggedContent = line.substring(contentStart).trim()
        val embeddedBackground = backgroundLinePattern.matchEntire(taggedContent)
        val rawContent = embeddedBackground?.groupValues?.get(1)?.trim() ?: taggedContent
        if (rawContent.isBlank()) return emptyList()

        val (agent, content) = rawContent.extractLrcAgent().let { (agent, content) ->
            if (agent != null) {
                agent to content
            } else {
                content.extractEnhancedLrcAgent()
            }
        }

        val hasLeadingWordMarker = timedWordMarkerPattern.matchAt(content.trimStart(), 0) != null
        return leadingTimes.mapNotNull { timeMatch ->
            val start = parseLrcTime(timeMatch.groupValues)
            val words = parseEnhancedWords(content, start)
            val text = if (words.isNotEmpty()) words.joinLyricText() else content.cleanLyricText()
            if (text.isIgnorableLyricText()) return@mapNotNull null
            val hasWordTiming = words.size > 1 ||
                (words.size == 1 && hasLeadingWordMarker && !text.hasMultipleSingableUnits())
            if (embeddedBackground != null) {
                return@mapNotNull LyricLine(
                    timeMs = words.firstOrNull()?.startMs ?: start,
                    text = "",
                    backgroundText = text,
                    backgroundWords = if (hasWordTiming) words.toDisplayWords(text) else emptyList(),
                    backgroundStartMs = words.firstOrNull()?.startMs ?: start,
                    backgroundEndMs = words.lastOrNull()?.endMs,
                    agent = agent,
                    endMs = words.lastOrNull()?.endMs
                )
            }
            LyricLine(
                timeMs = start,
                text = text,
                words = if (hasWordTiming) words.toDisplayWords(text) else emptyList(),
                hasExplicitWordTiming = hasWordTiming,
                agent = agent,
                endMs = words.lastOrNull()?.endMs
            )
        }
    }

    private fun String.extractLrcAgent(): Pair<String?, String> {
        Regex("""^(v[12])\s*[:：]\s*(.*)$""", RegexOption.IGNORE_CASE)
            .matchEntire(this)
            ?.let { match ->
                return match.groupValues[1].lowercase() to match.groupValues[2].trim()
            }
        Regex("""^\[(v[12])]\s*(.*)$""", RegexOption.IGNORE_CASE)
            .matchEntire(this)
            ?.let { match ->
                return match.groupValues[1].lowercase() to match.groupValues[2].trim()
            }
        return null to this
    }

    private fun String.extractEnhancedLrcAgent(): Pair<String?, String> {
        val match = Regex(
            """^(\s*(?:<\d{1,3}:\d{2}(?:\.\d{1,3})?>|\[\d{1,3}:\d{2}(?:\.\d{1,3})?])\s*)(v[12])\s*[:：]\s*""",
            RegexOption.IGNORE_CASE
        ).find(this) ?: return null to this
        return match.groupValues[2].lowercase() to match.groupValues[1] + substring(match.range.last + 1)
    }

    private fun parseEnhancedWords(content: String, lineStartMs: Long): List<LyricWord> {
        val markers = timedWordMarkerPattern.findAll(content)
            .mapNotNull { match ->
                val time = match.groupValues.getOrNull(1).orEmpty()
                    .ifBlank { match.groupValues.getOrNull(2).orEmpty() }
                    .trim()
                if (!time.isTimestampLike()) return@mapNotNull null
                TimedMarker(match.range.first, match.range.last + 1, time.parseFlexibleTime().toLong())
            }
            .toList()
        if (markers.isEmpty()) return emptyList()

        val relativeTiming = markers.first().timeMs < lineStartMs &&
            abs(markers.first().timeMs - lineStartMs) > 2_000L
        val words = mutableListOf<LyricWord>()
        var activeStart = if (relativeTiming) 0L else lineStartMs
        var textStart = 0
        var pendingLeadingSpace = false

        markers.forEach { marker ->
            if (marker.timeMs < activeStart) return@forEach
            val rawText = content.substring(textStart, marker.startIndex)
            var text = rawText.cleanTimedLyricSegment()
            if (text.isBlank() && rawText.any(Char::isWhitespace)) {
                pendingLeadingSpace = true
            } else if (pendingLeadingSpace && text.firstOrNull()?.isWhitespace() != true) {
                text = " $text"
                pendingLeadingSpace = false
            }
            if (text.isNotBlank()) {
                words += LyricWord(
                    text = text,
                    startMs = activeStart,
                    endMs = marker.timeMs.coerceAtLeast(activeStart + 120L)
                )
            }
            activeStart = marker.timeMs
            textStart = marker.endIndex
        }

        var tail = content.substring(textStart).cleanTimedLyricSegment()
        if (pendingLeadingSpace && tail.isNotBlank() && tail.firstOrNull()?.isWhitespace() != true) {
            tail = " $tail"
        }
        tail.takeIf { it.isNotBlank() }?.let {
            words += LyricWord(
                text = it,
                startMs = activeStart,
                endMs = activeStart + estimateDuration(it)
            )
        }

        if (words.isEmpty()) return emptyList()

        return if (relativeTiming) {
            words.map { it.copy(startMs = it.startMs + lineStartMs, endMs = it.endMs + lineStartMs) }
        } else {
            words
        }
    }

    private data class TimedMarker(
        val startIndex: Int,
        val endIndex: Int,
        val timeMs: Long
    )

    private fun parseLyricify(content: String): LrcParser.LrcResult? {
        val parsed = content.lines()
            .mapNotNull { raw ->
                val line = raw.trim()
                if (line.isBlank() || lrcMetaPattern.matches(line)) return@mapNotNull null

                val attr = lyricifyAttributePattern.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val real = lyricifyAttributePattern.replace(line, "")
                val words = lyricifySyllablePattern.findAll(real)
                    .mapNotNull { match ->
                        val text = match.groupValues[1]
                        val start = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                        val duration = match.groupValues[3].toLongOrNull() ?: return@mapNotNull null
                        LyricWord(text, start, start + duration)
                    }
                    .toList()
                if (words.isEmpty()) return@mapNotNull null

                val isBackground = attr != null && attr !in 0..5
                val agent = if (attr == 2 || attr == 5 || attr == 8) "v2" else "v1"
                val text = words.joinLyricText()
                if (text.isIgnorableLyricText()) return@mapNotNull null

                if (isBackground) {
                    LyricLine(
                        timeMs = words.first().startMs,
                        text = "",
                        backgroundText = text,
                        backgroundWords = words.toDisplayWords(text),
                        agent = agent,
                        isTtml = true,
                        endMs = words.last().endMs
                    )
                } else {
                    LyricLine(
                        timeMs = words.first().startMs,
                        text = text,
                        words = words.toDisplayWords(text),
                        agent = agent,
                        isTtml = true,
                        endMs = words.last().endMs
                    )
                }
            }
        return LrcParser.LrcResult(
            lyrics = attachBackgroundLines(parsed).stripWholeLineOnlyWordTiming()
        ).takeIf { it.lyrics.isNotEmpty() }
    }

    private fun String.leadingLrcTimeMatches(): List<MatchResult> {
        val result = mutableListOf<MatchResult>()
        var cursor = 0
        lrcTimePattern.findAll(this).forEach { match ->
            if (substring(cursor, match.range.first).isNotBlank()) return result
            result += match
            cursor = match.range.last + 1
        }
        return result
    }

    private fun mergeCompanionLines(lines: List<LyricLine>): List<LyricLine> {
        val timestampGroups = lines
            .sortedBy { it.timeMs }
            .groupBy { it.timeMs }
            .values
        val orderedPairsAreTranslations = timestampGroups.all { it.size <= 2 }
        val merged = timestampGroups
            .flatMap { group ->
                if (group.size == 1) return@flatMap listOf(group.first())
                // Two independently timed vocal rows must not become a translation pair.
                if (group.count { it.hasExplicitWordTiming && it.text.isUsefulMainText() } > 1 &&
                    group.none { it.text.isLikelyWholeLinePronunciation(group.first().text) && it !== group.first() }) {
                    return@flatMap group
                }
                if (group.shouldKeepIndependentDuetLines()) {
                    return@flatMap group.sortedBy { it.agentSortOrder() }
                }
                val pairHasPronunciation = group.any { it.text.isKanaPronunciationLine() } ||
                    group.any { candidate ->
                        group.any { other ->
                            other !== candidate && candidate.text.isLikelyWholeLinePronunciation(other.text)
                        }
                    }
                if (orderedPairsAreTranslations && group.size == 2 && !pairHasPronunciation && group.none { it.hasExplicitWordTiming }) {
                    val primary = group[0]
                    val companionText = group[1].text.cleanLyricText().takeIf {
                        it.isUsefulMainText() && it != primary.text.cleanLyricText()
                    }
                    return@flatMap listOf(
                        primary.copy(
                            translation = primary.translation.mergeLyricCompanionText(companionText),
                            endMs = listOfNotNull(primary.endMs, group[1].endMs).maxOrNull()
                        )
                    )
                }
                val cjkCandidates = group.filter {
                    it.text.cleanLyricText().hasCjk() && it.text.isUsefulMainText()
                }
                val latinPronunciationCandidate = group.firstOrNull {
                    it.text.isLatinPronunciationLine()
                }
                // A line-level LRC/ELRC pronunciation is often stored as a second line with
                // the exact same timestamp. With only two lines there is no separate
                // translation row to identify it, so use a conservative romaji/pinyin shape
                // check (Japanese kana in the primary is an unambiguous signal) instead of
                // treating every English translation as pronunciation.
                val hasTwoLineLatinPronunciation = group.size == 2 &&
                    cjkCandidates.firstOrNull()?.let { primaryCandidate ->
                        latinPronunciationCandidate != null &&
                            latinPronunciationCandidate !== primaryCandidate &&
                            latinPronunciationCandidate.text.isLikelyWholeLinePronunciation(
                                primaryCandidate.text
                            )
                    } == true
                val hasPronunciationCompanion = group.any { it.text.isKanaPronunciationLine() } ||
                    (group.size >= 3 && latinPronunciationCandidate != null) ||
                    hasTwoLineLatinPronunciation
                val primary = if (hasPronunciationCompanion) {
                    group.firstOrNull { it.text.cleanLyricText().hasCjk() && it.text.isUsefulMainText() }
                } else {
                    if (cjkCandidates.size >= 2) {
                        cjkCandidates.firstOrNull {
                            val t = it.text.cleanLyricText()
                            t.hasJapaneseKana() && !t.isLyricCreditLine()
                        } ?: cjkCandidates.firstOrNull { it.text.cleanLyricText().hasJapaneseKana() }
                    } else null
                }
                    // The sung row is the one carrying karaoke timings; a companion translation
                    // is a single untimed block. Preferring it keeps the lyric rather than its
                    // translation as the primary row when neither rule above decided.
                    ?: group.firstOrNull { it.words.size > 1 && it.text.isUsefulMainText() }
                    ?: group.firstOrNull { it.text.isUsefulMainText() }
                    ?: group.first()
                val primaryText = primary.text.cleanLyricText()
                val pronunciation = group
                    .takeIf { primaryText.hasCjk() }
                    ?.firstOrNull { it !== primary && it.text.isKanaPronunciationLine() }
                    ?: group
                        .takeIf {
                            primaryText.hasCjk() &&
                                (group.size >= 3 || hasTwoLineLatinPronunciation)
                        }
                        ?.firstOrNull {
                            it !== primary && it.text.isLatinPronunciationLine()
                        }
                val translationCandidates = group
                    .asSequence()
                    .filter { it !== primary && it !== pronunciation }
                    .map { it.text.cleanLyricText() }
                    .filter { it.isUsefulMainText() && it != primaryText }
                    .toList()
                val preferredTranslation = translationCandidates
                    .firstOrNull { primaryText.hasCjk() && it.hasCjk() }
                    ?: translationCandidates.firstOrNull()
                val translation = (listOfNotNull(preferredTranslation) + translationCandidates)
                    .distinct()
                    .joinToString("\n")
                    .takeIf { it.isNotBlank() }
                val bgCandidate = group.firstOrNull { it !== primary && !it.backgroundText.isNullOrBlank() }
                listOf(
                    primary.copy(
                        translation = primary.translation.mergeLyricCompanionText(translation),
                        pronunciation = primary.pronunciation ?: pronunciation?.text?.cleanLyricText(),
                        pronunciationWords = primary.pronunciationWords.ifEmpty { pronunciation?.words.orEmpty() },
                        backgroundText = primary.backgroundText ?: bgCandidate?.backgroundText,
                        backgroundWords = primary.backgroundWords.ifEmpty { bgCandidate?.backgroundWords.orEmpty() },
                        backgroundStartMs = primary.backgroundStartMs ?: bgCandidate?.backgroundStartMs ?: bgCandidate?.backgroundWords?.firstOrNull()?.startMs ?: bgCandidate?.words?.firstOrNull()?.startMs ?: bgCandidate?.timeMs,
                        backgroundEndMs = primary.backgroundEndMs ?: bgCandidate?.backgroundEndMs ?: bgCandidate?.backgroundWords?.lastOrNull()?.endMs ?: bgCandidate?.words?.lastOrNull()?.endMs ?: bgCandidate?.endMs,
                        backgroundTranslation = primary.backgroundTranslation ?: bgCandidate?.backgroundTranslation,
                        endMs = listOfNotNull(primary.endMs, bgCandidate?.endMs, group.mapNotNull { it.endMs }.maxOrNull()).maxOrNull()
                    )
                )
            }
        val timeMerged = attachBackgroundLines(merged)
        return mergeNearbyCompanionLines(timeMerged)
    }

    private fun mergeNearbyCompanionLines(lines: List<LyricLine>): List<LyricLine> {
        // Only exact timestamp groups are reliable lyric companions. A previous 500 ms
        // proximity heuristic turned independently timed credits such as "词：" and "曲："
        // into a primary line plus translation, and could also swallow closely sung lyrics.
        // Exact groups have already been merged above, so preserve every remaining line.
        return lines
    }

    private fun List<LyricLine>.shouldKeepIndependentDuetLines(): Boolean =
        mapNotNull { line ->
            line.agent
                ?.trim()
                ?.takeIf { it.isNotBlank() && line.text.isUsefulMainText() }
        }.distinct().size >= 2

    private fun LyricLine.agentSortOrder(): Int =
        when (agent?.trim()?.lowercase()) {
            "v1" -> 0
            "v2" -> 1
            else -> 2
        }

    private fun attachBackgroundLines(lines: List<LyricLine>): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        lines.sortedBy { it.timeMs }.forEach { line ->
            if (line.text.isBlank() && !line.backgroundText.isNullOrBlank()) {
                val targetIndex = result.indexOfLast { target ->
                    target.text.isNotBlank() && target.backgroundText.isNullOrBlank() && (
                        abs(target.timeMs - line.timeMs) <= 1500L ||
                        (line.timeMs >= target.timeMs && line.timeMs <= (target.endMs ?: (target.timeMs + 4000L)))
                    )
                }
                if (targetIndex >= 0) {
                    val target = result[targetIndex]
                    result[targetIndex] = target.copy(
                        backgroundText = target.backgroundText ?: line.backgroundText,
                        backgroundWords = target.backgroundWords.ifEmpty { line.backgroundWords },
                        backgroundTranslation = target.backgroundTranslation
                            ?: line.backgroundTranslation
                            ?: line.backgroundText.takeIf {
                                !target.backgroundText.isNullOrBlank() && it != target.backgroundText
                            },
                        backgroundStartMs = target.backgroundStartMs ?: line.backgroundStartMs ?: line.timeMs,
                        backgroundEndMs = target.backgroundEndMs ?: line.backgroundEndMs ?: line.endMs,
                        endMs = listOfNotNull(target.endMs, line.endMs).maxOrNull()
                    )
                } else {
                    result += line
                }
            } else {
                result += line
            }
        }
        return result
    }

    private fun parseLrcTime(groups: List<String>): Long {
        val minutes = groups[1].toLongOrNull() ?: 0L
        val seconds = groups[2].toLongOrNull() ?: 0L
        val millisRaw = groups.getOrNull(3).orEmpty()
        val millis = when (millisRaw.length) {
            0 -> 0L
            1 -> millisRaw.toLongOrNull()?.times(100) ?: 0L
            2 -> millisRaw.toLongOrNull()?.times(10) ?: 0L
            else -> millisRaw.take(3).toLongOrNull() ?: 0L
        }
        return minutes * 60_000 + seconds * 1000 + millis
    }

    private fun String.isTimestampLike(): Boolean = timestampOnlyPattern.matches(trim().replace(',', '.'))

    fun isPlaceholderOnlyLine(line: String): Boolean =
        lrcTimePattern.replace(line.cleanLyricText(), "")
            .replace(Regex("""\s+"""), "")
            .let { it == "//" || it == "／／" }

    fun isIgnorableRawLyricLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isBlank()) return true
        if (lrcGenericMetaPattern.matches(trimmed)) return true
        val withoutTimes = lrcTimePattern.replace(trimmed, "").trim()
        if (isPlaceholderOnlyLine(trimmed)) return true
        return withoutTimes != trimmed && (
            withoutTimes.isBlank() ||
                isPlaceholderOnlyLine(withoutTimes)
            )
    }

    fun isHeaderTagLine(line: String): Boolean {
        val trimmed = line.trim()
        val withoutTimes = lrcTimePattern.replace(trimmed, "").trim()
        val content = withoutTimes.takeIf { it.isNotBlank() } ?: trimmed
        return content.startsWith("[kana:", ignoreCase = true) ||
            content.startsWith("[trans:", ignoreCase = true) ||
            content.startsWith("[roma:", ignoreCase = true)
    }

    private fun String.cleanTimedLyricSegment(): String =
        replace(timedWordMarkerPattern) { match ->
                val time = match.groupValues.getOrNull(1).orEmpty()
                    .ifBlank { match.groupValues.getOrNull(2).orEmpty() }
                    .trim()
                if (time.isTimestampLike()) "" else match.value
            }
            .decodeHtmlCompat()
            .replace(Regex("""[ \t\r\n]+"""), " ")

    private fun String.isUsefulMainText(): Boolean = isNotBlank() && !isMusicSymbolOnly()

    private fun String.hasJapaneseKana(): Boolean =
        any {
            val block = Character.UnicodeBlock.of(it)
            block == Character.UnicodeBlock.HIRAGANA || block == Character.UnicodeBlock.KATAKANA
        }

    private val creditPrefixPattern = Regex(
        "^(作词|作詞|作曲|编曲|編曲|原唱|翻唱|制作|製作|演唱|录音|錄音|混音|监制|監製|企划|企劃|出品|填词|填詞|歌手|歌|曲|词|詞|Lyrics|Music|Arrangement|Compose[rd]?|Vocal|Mix|Produce[rd]?)[：:]",
        RegexOption.IGNORE_CASE
    )

    private fun String.isLyricCreditLine(): Boolean =
        isLyricExtraInfoLine(this)

    fun isLyricExtraInfoLine(line: String): Boolean =
        creditPrefixPattern.containsMatchIn(
            lrcTimePattern.replace(line.trim(), "").trim()
        )

    private fun String.isKanaPronunciationLine(): Boolean {
        val text = cleanLyricText()
        // A dash followed by a space marks a credit/ordinary lyric, not an inferred reading.
        if (text.excludesPronunciationInference()) return false
        if (text.isBlank() || text.isMusicSymbolOnly() || text.any { it.isCjkIdeograph() }) return false
        if (!text.any { it.isJapaneseKanaChar() }) return false
        val kanaMarks = setOf('・', '·', 'ー', 'ﾞ', 'ﾟ')
        return text.all {
            it.isJapaneseKanaChar() ||
                it.isWhitespace() ||
                it in "-'`.:,;!?/()[]{}" ||
                it in kanaMarks
        }
    }

    private fun String.isLatinPronunciationLine(): Boolean {
        val text = cleanLyricText()
        if (text.excludesPronunciationInference()) return false
        if (text.isBlank() || text.hasCjk() || text.isMusicSymbolOnly()) return false
        // A reading may only carry the accents pinyin/romaji/romaja emit. Vietnamese shares
        // acute and grave with pinyin but never `đ ơ ư ă` or the hook/dot-below vowels, so this
        // keeps a sung Vietnamese row from being read as the pronunciation of its translation.
        if (!text.usesOnlyRomanizationLetters()) return false
        val letters = text.count { it.isLetter() }
        return letters >= 2 && text.all {
            it.isLetter() ||
                it.isWhitespace() ||
                it in "-'`.:,;!?/()[]{}" ||
                it in setOf('‘', '’', '“', '”', 'ʼ', '・', '·')
        }
    }

    private fun String.isLikelyWholeLinePronunciation(primaryText: String): Boolean {
        val text = cleanLyricText()
        if (!isLatinPronunciationLine()) return false
        val words = text.split(Regex("\\s+")).filter(String::isNotBlank)
        if (words.size < 2) return false
        val normalized = text.lowercase()
        val obviousEnglishWords = setOf(
            "a", "an", "and", "are", "can", "for", "from", "i", "in", "is", "it",
            "me", "my", "not", "of", "on", "that", "the", "this", "to", "we", "what",
            "when", "will", "with", "you", "your"
        )
        if (words.any { it.lowercase() in obviousEnglishWords }) return false
        if (primaryText.hasJapaneseKana()) return true

        // Without kana in the primary there is no unambiguous signal left, and the pair is only
        // two rows, so the reading has to prove itself: its tokens must decompose into pinyin or
        // romaji syllables. A tone mark alone is not proof — `màn` is pinyin-shaped, but the
        // `khi`/`vừa`/`buông` around it in the same Vietnamese line are not (#lyrics ruby).
        if (!text.looksLikeCjkReading()) return false

        // Untagged romaji/pinyin is normally lower-case and syllable-spaced, with short tokens
        // rather than natural sentence words; a tone mark makes it decisive on its own.
        val hasToneMark = text.any { it in "āēīōūǖáéíóúǎěǐǒǔàèìòùǜ" }
        return hasToneMark || (
            text == normalized &&
                words.all { word -> word.count(Char::isLetter) in 1..8 }
            )
    }

    private fun Char.isCjkIdeograph(): Boolean {
        val block = Character.UnicodeBlock.of(this)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
            block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
    }

    private fun Char.isJapaneseKanaChar(): Boolean {
        val block = Character.UnicodeBlock.of(this)
        return block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA
    }
}
