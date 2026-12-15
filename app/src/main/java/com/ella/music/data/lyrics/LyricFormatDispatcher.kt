package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.metadata.isTtmlCandidate

internal object LyricHtmlWrapper {
    private val htmlWrapperMarkerPattern = Regex(
        """<(?:html|body)(?=[\s/>])|<br(?:\s*/?>|\s+[^>]*>)""",
        RegexOption.IGNORE_CASE
    )
    private val brTagPattern = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val styleBlockPattern = Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val scriptBlockPattern = Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val wrapperTagPattern = Regex(
        """</?(?:html|body|div|p|span|head|style|script)[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val numericEntityPattern = Regex("""&#(\d+);""")

    data class UnwrapResult(
        val text: String,
        val strippedHtmlWrapper: Boolean
    )

    fun unwrapIfPresent(content: String): UnwrapResult {
        val trimmed = content.trim('\uFEFF', '\u0000', ' ', '\t', '\r', '\n')
        if (trimmed.isEmpty() || trimmed.isTtmlCandidate()) {
            return UnwrapResult(content, strippedHtmlWrapper = false)
        }
        if (!htmlWrapperMarkerPattern.containsMatchIn(content)) {
            return UnwrapResult(content, strippedHtmlWrapper = false)
        }
        var text = content
        text = text.replace(brTagPattern, "\n")
        text = text.replace(styleBlockPattern, "")
        text = text.replace(scriptBlockPattern, "")
        text = text.replace(wrapperTagPattern, "")
        text = decodeEntities(text)
        return UnwrapResult(text, strippedHtmlWrapper = true)
    }

    fun decodeEntities(content: String): String {
        if (!content.contains('&')) return content
        return content
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace(numericEntityPattern) { match ->
                val code = match.groupValues[1].toIntOrNull()
                if (code != null && code in 32..65535) code.toChar().toString() else match.value
            }
    }
}

/**
 * Single-pass format detector for decoded lyric text.
 *
 * Prevents `[start,duration]` line-header collisions where line-level YRC previously intercepted
 * QRC (`text(start,dur)`) and KRC (`<offset,dur,param>text`) before their dedicated parsers ran.
 */
internal object LyricFormatDispatcher {
    private val lrcLineTimePattern = Regex("""^\[\d{1,3}:\d{1,2}(?:[.:]\d{1,6})?]""")
    private val elrcWordMarkerPattern = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,6})?>""")
    private val lrcMetaPattern = Regex("""^\[[A-Za-z][A-Za-z0-9 _\-]*:[^\]]*]$""")
    private val msHeaderPattern = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val krcWordPattern = Regex("""<\d+,\d+,\d+>""")
    private val yrcWordPattern = Regex("""\(\d+,\d+,\d+\)""")
    private val qrcOrLyricifyWordPattern = Regex(""".+?\(\d+,\d+\)""")
    private val lyricifyAttrPattern = Regex("""^\[\d+]""")

    fun detect(content: String, formatHint: LyricFormat? = null): LyricFormat {
        val trimmed = content.trim('\uFEFF', '\u0000', ' ', '\t', '\r', '\n')
        if (trimmed.isEmpty()) return LyricFormat.UNKNOWN
        if (trimmed.isTtmlCandidate()) return LyricFormat.TTML
        if (formatHint == LyricFormat.TTML) return LyricFormat.TTML

        val scanTarget = LyricHtmlWrapper.unwrapIfPresent(trimmed).text

        var sawLrcTimestamp = false
        var sawElrcWordMarker = false
        var sawMsHeader = false
        var sawKrcWord = false
        var sawYrcWord = false
        var sawQrcWord = false
        var sawLyricifyLine = false
        var sawKrcLanguageHeader = false

        for (rawLine in scanTarget.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[language:", ignoreCase = true)) {
                sawKrcLanguageHeader = true
                continue
            }
            if (line.startsWith("[bg:", ignoreCase = true)) {
                sawLrcTimestamp = true
                if (elrcWordMarkerPattern.containsMatchIn(line)) sawElrcWordMarker = true
                continue
            }
            if (lrcLineTimePattern.containsMatchIn(line)) {
                sawLrcTimestamp = true
                if (elrcWordMarkerPattern.containsMatchIn(line)) {
                    sawElrcWordMarker = true
                    // Clear ELRC signal; no need to scan further unless ambiguous.
                    return LyricFormat.ELRC
                }
                continue
            }
            val msMatch = msHeaderPattern.matchEntire(line)
            if (msMatch != null) {
                sawMsHeader = true
                val body = msMatch.groupValues[3]
                if (krcWordPattern.containsMatchIn(body)) {
                    sawKrcWord = true
                    // KRC 3-tuple angle-bracket syntax is unambiguous even when lyrics contain
                    // literal `(100,20)` parentheses.
                    return LyricFormat.KRC
                }
                if (yrcWordPattern.containsMatchIn(body)) {
                    sawYrcWord = true
                    return LyricFormat.YRC
                }
                if (qrcOrLyricifyWordPattern.containsMatchIn(body)) {
                    sawQrcWord = true
                }
                continue
            }
            if (lrcMetaPattern.matches(line)) continue

            val withoutAttr = lyricifyAttrPattern.replaceFirst(line, "")
            if (qrcOrLyricifyWordPattern.containsMatchIn(withoutAttr)) {
                sawLyricifyLine = true
            }
        }

        if (sawMsHeader) {
            return when {
                sawKrcWord || sawKrcLanguageHeader -> LyricFormat.KRC
                sawYrcWord -> LyricFormat.YRC
                sawQrcWord -> LyricFormat.QRC
                else -> formatHint?.takeIf {
                    it == LyricFormat.YRC || it == LyricFormat.QRC || it == LyricFormat.KRC
                } ?: LyricFormat.YRC
            }
        }
        if (sawLrcTimestamp) {
            return if (sawElrcWordMarker) LyricFormat.ELRC else LyricFormat.LRC
        }
        if (sawLyricifyLine) {
            return LyricFormat.LYRICIFY
        }
        return LyricFormat.PLAIN_TEXT
    }
}
