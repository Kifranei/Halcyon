package com.ella.music.data.parser

import com.ella.music.data.lyrics.LegacyLyricsProjection
import com.ella.music.data.lyrics.LyricFormatDispatcher
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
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
    private val lyricifySyllablePattern = Regex("""(.*?)\((\d+),(\d+)\)""")
    private val lyricifyAttributePattern = Regex("""^\[(\d+)]""")
    private val timestampOnlyPattern = Regex("""\d+(?::\d{1,2}){1,2}(?:[.:]\d{1,6})?""")
    private val krcLinePattern = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val krcWordPattern = Regex("""<(\d+),(\d+),\d+>""")
    private const val krcLanguagePrefix = "[language:"

    fun parse(content: String, ignoreHeaderTags: Boolean = false): LrcParser.LrcResult {
        val detected = LyricFormatDispatcher.detect(content)
        if (detected == LyricFormat.TTML) {
            return parseTtml(content) ?: LrcParser.LrcResult(lyrics = emptyList())
        }
        if (detected == LyricFormat.YRC) {
            com.ella.music.data.netease.parseNeteaseYrc(content).takeIf { it.isNotEmpty() }?.let {
                return LrcParser.LrcResult(lyrics = it)
            }
        }
        val normalized = preprocessLyricContent(content)
        val effective = if (normalized == content) detected else LyricFormatDispatcher.detect(normalized)
        return when (effective) {
            LyricFormat.TTML ->
                parseTtml(normalized) ?: LrcParser.LrcResult(lyrics = emptyList())
            LyricFormat.YRC ->
                com.ella.music.data.netease.parseNeteaseYrc(normalized).takeIf { it.isNotEmpty() }
                    ?.let { LrcParser.LrcResult(lyrics = it) }
                    ?: parseLrcViaDocument(normalized, ignoreHeaderTags)
            LyricFormat.QRC ->
                parseQrc(normalized) ?: parseLrcViaDocument(normalized, ignoreHeaderTags)
            LyricFormat.KRC ->
                parseKrc(normalized)
            LyricFormat.LYRICIFY ->
                parseLyricify(normalized) ?: parseLrcViaDocument(normalized, ignoreHeaderTags)
            else -> parseLrcViaDocument(normalized, ignoreHeaderTags)
        }
    }

    /**
     * Routes legacy LRC / ELRC facade parsing through the single structured [LrcDocumentReader]
     * followed by [LegacyLyricsProjection] so only one LRC/ELRC syntax implementation exists.
     */
    private fun parseLrcViaDocument(content: String, ignoreHeaderTags: Boolean): LrcParser.LrcResult {
        val outcome = LrcDocumentReader.read(content)
        if (outcome !is LrcReadOutcome.Parsed) {
            return LrcParser.LrcResult(lyrics = emptyList())
        }
        val doc = outcome.loaded.document
        return LegacyLyricsProjection.toLegacyResult(doc, ignoreHeaderTags)
            ?: LrcParser.LrcResult(
                lyrics = emptyList(),
                title = doc.metadata.title,
                artist = doc.metadata.artist,
                album = doc.metadata.album,
                offset = doc.fileOffsetMs
            )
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
                    if (words.isNotEmpty()) words[words.lastIndex] = words.last().copy(text = words.last().text + text)
                } else {
                    words += LyricWord(text, wordStart, wordEnd)
                }
            }
            matches.lastOrNull()?.let { last ->
                val tail = body.substring(last.range.last + 1).cleanTimedLyricSegment()
                if (tail.isNotEmpty() && words.isNotEmpty()) {
                    words[words.lastIndex] = words.last().copy(text = words.last().text + tail)
                }
            }
            val text = (if (words.isEmpty()) body else words.joinToString("") { it.text }).cleanLyricText()
            if (text.isIgnorableLyricText()) return@mapNotNull null
            LyricLine(
                start,
                text,
                words = words.toDisplayWords(text),
                hasExplicitWordTiming = words.size > 1,
                endMs = maxOf(start + duration, lastWordEnd)
            )
        }
        return LrcParser.LrcResult(
            lyrics.sortedBy { it.timeMs }.stripWholeLineOnlyWordTiming().shiftedBy(-offset),
            title,
            artist,
            album,
            offset
        ).takeIf { it.lyrics.isNotEmpty() }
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

    private val creditPrefixPattern = Regex(
        "^(作词|作詞|作曲|编曲|編曲|原唱|翻唱|制作|製作|演唱|录音|錄音|混音|监制|監製|企划|企劃|出品|填词|填詞|歌手|歌|曲|词|詞|Lyrics|Music|Arrangement|Compose[rd]?|Vocal|Mix|Produce[rd]?)[：:]",
        RegexOption.IGNORE_CASE
    )

    fun isLyricExtraInfoLine(line: String): Boolean =
        creditPrefixPattern.containsMatchIn(
            lrcTimePattern.replace(line.trim(), "").trim()
        )
}
