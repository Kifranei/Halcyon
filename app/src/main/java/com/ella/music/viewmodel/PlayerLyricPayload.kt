package com.ella.music.viewmodel

import com.ella.music.data.lyrics.display.toExternalVocalTrack
import com.ella.music.data.model.LyricLine

internal fun List<LyricLine>.bluetoothPayloadAt(
    index: Int,
    includeTranslation: Boolean,
    includePronunciation: Boolean,
    vocalRole: CompactVocalRole = CompactVocalRole.PRIMARY
): Pair<String, String?>? {
    return lyricPayloadAt(
        index = index,
        includeTranslation = includeTranslation,
        includePronunciation = includePronunciation,
        vocalRole = vocalRole
    )
}

internal fun List<LyricLine>.lyricPayloadAt(
    index: Int,
    includeTranslation: Boolean,
    includePronunciation: Boolean = false,
    vocalRole: CompactVocalRole = CompactVocalRole.PRIMARY
): Pair<String, String?>? {
    val line = getOrNull(index) ?: return null
    val track = line.toExternalVocalTrack(vocalRole) ?: return null
    val text = track.text.cleanBluetoothLyricText() ?: return null
    val directTranslation = when {
        includePronunciation -> track.pronunciation?.cleanBluetoothLyricText()
        includeTranslation -> track.translation?.cleanBluetoothLyricText()
        else -> null
    }

    if (!includeTranslation && !includePronunciation) return text to null

    if (includePronunciation && directTranslation != null) {
        return text to directTranslation
    }

    if (directTranslation != null) {
        if (line.isTtml) return text to directTranslation
        return orderBluetoothLyricPair(text, directTranslation, preferFirstAsPrimary = true)
    }

    return text to null
}

/**
 * Resolves the single-vocal [LyricLine] for compact outputs (including OriginOS Media Island)
 * at [positionMs], sharing [compactLyricIndexAt] across normal playback ticks and manual seeks.
 */
internal fun compactLyricLineAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean = false
): LyricLine? {
    val target = compactLyricIndexAt(
        positionMs = positionMs,
        lyrics = lyrics,
        suppressLeadingZero = suppressLeadingZero
    )
    return lyrics.getOrNull(target.index)
}

/** Single-vocal [LyricLine] already carries one vocal; retained for call-site compatibility. */
internal fun LyricLine.resolveForCompactVocalRole(
    @Suppress("UNUSED_PARAMETER") vocalRole: CompactVocalRole
): LyricLine = this

private fun orderBluetoothLyricPair(
    first: String,
    second: String,
    preferFirstAsPrimary: Boolean
): Pair<String, String> {
    val firstLooksTranslated = first.looksLikeChineseTranslationOf(second)
    val secondLooksTranslated = second.looksLikeChineseTranslationOf(first)
    return when {
        firstLooksTranslated && !secondLooksTranslated -> second to first
        secondLooksTranslated && !firstLooksTranslated -> first to second
        preferFirstAsPrimary -> first to second
        else -> second to first
    }
}

private fun String.cleanBluetoothLyricText(): String? =
    trim().takeIf { it.isNotBlank() && !it.isMusicSymbolOnly() }

private fun String.looksLikeChineseTranslationOf(other: String): Boolean =
    hasCjkOrHangul() && other.hasLatinLetter()

private fun String.hasLatinLetter(): Boolean =
    any { it in 'A'..'Z' || it in 'a'..'z' }

private fun String.hasCjkOrHangul(): Boolean =
    any { char ->
        Character.UnicodeBlock.of(char) in setOf(
            Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
            Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
            Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B,
            Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
            Character.UnicodeBlock.HIRAGANA,
            Character.UnicodeBlock.KATAKANA,
            Character.UnicodeBlock.HANGUL_SYLLABLES,
            Character.UnicodeBlock.HANGUL_JAMO,
            Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
        )
    }

private fun String.isMusicSymbolOnly(): Boolean {
    val content = trim()
    if (content.isBlank()) return true
    return content.all { char ->
        char.isWhitespace() ||
            char in setOf('♪', '♫', '♬', '♩', '♭', '♯', '♮') ||
            Character.UnicodeBlock.of(char) == Character.UnicodeBlock.MUSICAL_SYMBOLS
    }
}
