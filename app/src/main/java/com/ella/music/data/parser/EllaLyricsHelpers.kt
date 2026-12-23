package com.ella.music.data.parser

import android.text.Html
import com.ella.music.data.model.LyricWord

internal val lrcGenericMetaPattern = Regex("""^\[(?!bg:)[A-Za-z][A-Za-z0-9 _\-]*:[^\]]*]$""", RegexOption.IGNORE_CASE)

internal fun String.parseFlexibleTime(): Int {
    val value = trim().replace(',', '.')
    if (value.isBlank()) return 0

    if (value.endsWith("ms", ignoreCase = true)) return value.dropLast(2).toDoubleOrNull()?.toInt() ?: 0
    if (value.endsWith("s", ignoreCase = true)) return ((value.dropLast(1).toDoubleOrNull() ?: 0.0) * 1000).toInt()

    val parts = value.split(":")
    fun secondsMs(part: String): Int {
        val pieces = part.split(".")
        val seconds = pieces.getOrNull(0)?.toIntOrNull()?.times(1000) ?: 0
        val msRaw = pieces.getOrNull(1).orEmpty()
        val ms = when (msRaw.length) {
            0 -> 0
            1 -> msRaw.toIntOrNull()?.times(100) ?: 0
            2 -> msRaw.toIntOrNull()?.times(10) ?: 0
            else -> msRaw.take(3).toIntOrNull() ?: 0
        }
        return seconds + ms
    }
    return when (parts.size) {
        1 -> secondsMs(parts[0])
        2 -> (parts[0].toIntOrNull() ?: 0) * 60_000 + secondsMs(parts[1])
        3 -> (parts[0].toIntOrNull() ?: 0) * 3_600_000 + (parts[1].toIntOrNull() ?: 0) * 60_000 + secondsMs(parts[2])
        else -> 0
    }
}

internal fun String.cleanLyricText(): String =
    decodeHtmlCompat()
        .replace(Regex("""[ \t\r\n]+"""), " ")
        .trim()

internal fun String.cleanLyricSecondaryText(): String =
    decodeHtmlCompat()
        .replace(Regex("""[ \t\r\n]+"""), " ")
        .trim()

internal fun String.isIgnorableLyricText(): Boolean =
    isBlank() || isMusicSymbolOnly() || LyricTextFilters.isPlaceholderOnlyLine(this) || lrcGenericMetaPattern.matches(cleanLyricText())

internal fun String.decodeHtmlCompat(): String =
    // Html.fromHtml drops leading/standalone whitespace even for plain text. Timed words
    // rely on those literal spaces to stay aligned with the line shown by the player.
    if ('<' !in this && '&' !in this) this else
    runCatching { Html.fromHtml(this, Html.FROM_HTML_MODE_LEGACY).toString() }
        .getOrElse { this }

internal fun List<LyricWord>.joinLyricText(): String {
    val raw = joinToString("") { it.text }.cleanLyricText()
    if (raw.isBlank() || raw.hasCjk() || raw.contains(' ')) return raw
    return joinLatinLyricUnits()
}

/** A hyphen connects timed sung syllables; it is not a separate display word. */
internal fun List<LyricWord>.joinLatinLyricUnits(): String = buildString {
    var previous = ""
    this@joinLatinLyricUnits.forEach { word ->
        val text = word.text.cleanLyricText()
        if (text.isNotBlank()) {
            if (isNotEmpty() && !previous.endsWith('-') && !text.startsWith('-')) append(' ')
            append(text)
            previous = text
        }
    }
}

internal fun estimateDuration(text: String): Long =
    (text.cleanLyricText().length * 150L).coerceIn(180L, 2_200L)

internal fun String.isMusicSymbolOnly(): Boolean {
    val content = trim()
    if (content.isBlank()) return true
    return content.all { char ->
        char.isWhitespace() ||
            char in setOf('♪', '♫', '♬', '♩', '♭', '♯', '♮', '☆', '★', '·', '.', '。', '…') ||
            Character.UnicodeBlock.of(char) == Character.UnicodeBlock.MUSICAL_SYMBOLS
    }
}

internal fun String.hasCjk(): Boolean =
    any { it.isCjkChar() }

internal fun Char.isCjkChar(): Boolean =
    Character.UnicodeBlock.of(this) in setOf(
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B,
        Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
        Character.UnicodeBlock.HIRAGANA,
        Character.UnicodeBlock.KATAKANA,
        Character.UnicodeBlock.HANGUL_SYLLABLES
    )

internal fun Char.isKanjiOrHangul(): Boolean =
    Character.UnicodeBlock.of(this) in setOf(
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B,
        Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
        Character.UnicodeBlock.HANGUL_SYLLABLES,
        Character.UnicodeBlock.HANGUL_JAMO,
        Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
    )

internal fun String.isRtlText(): Boolean {
    var rtlCount = 0
    var ltrCount = 0
    var i = 0
    while (i < length) {
        val cp = codePointAt(i)
        when (Character.getDirectionality(cp).toInt()) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT.toInt(),
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC.toInt() -> rtlCount++
            Character.DIRECTIONALITY_LEFT_TO_RIGHT.toInt() -> ltrCount++
        }
        i += Character.charCount(cp)
    }
    return rtlCount > 0 && rtlCount >= ltrCount
}
