package com.ella.music.viewmodel

import com.ella.music.data.lyrics.display.toExternalVocalTrack
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.backgroundVocalEndMs
import com.ella.music.data.model.backgroundVocalStartMs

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
    val primaryClean = line.text.cleanBluetoothLyricText()
    val effectiveRole = if (vocalRole == CompactVocalRole.BACKGROUND || primaryClean == null) {
        CompactVocalRole.BACKGROUND
    } else {
        CompactVocalRole.PRIMARY
    }
    val initialTrack = line.toExternalVocalTrack(effectiveRole) ?: return null
    val initialText = initialTrack.text.cleanBluetoothLyricText()
    val (text, track) = if (initialText != null) {
        initialText to initialTrack
    } else if (effectiveRole == CompactVocalRole.BACKGROUND) {
        val fallbackTrack = line.toExternalVocalTrack(CompactVocalRole.PRIMARY) ?: return null
        val fallbackText = fallbackTrack.text.cleanBluetoothLyricText() ?: return null
        fallbackText to fallbackTrack
    } else {
        return null
    }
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
        // Explicit TTML sources already declare primary vs translation tracks; never swap them
        // with the legacy CJK/Latin heuristic.
        if (line.isTtml) return text to directTranslation
        return orderBluetoothLyricPair(text, directTranslation, preferFirstAsPrimary = true)
    }

    return text to null
}

/**
 * Resolves the single-vocal [LyricLine] for compact outputs (including OriginOS Media Island)
 * at [positionMs], sharing [compactLyricIndexAt] and [resolveForCompactVocalRole] across normal
 * playback ticks and manual seeks.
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
    return lyrics.getOrNull(target.index)?.resolveForCompactVocalRole(target.vocalRole)
}

/**
 * Projects a [LyricLine] into a single-vocal line matching [vocalRole] for compact single-line
 * bridges (status bar, SuperLyric, LyricGetter, Live Update, Xiaomi Super Island, OriginOS Island).
 */
internal fun LyricLine.resolveForCompactVocalRole(vocalRole: CompactVocalRole): LyricLine {
    val useBackground = vocalRole == CompactVocalRole.BACKGROUND || text.isBlank()
    if (!useBackground) return this
    val bgText = (backgroundVocal?.text ?: backgroundText)?.takeIf { it.isNotBlank() } ?: return this
    val bgWords = backgroundVocal?.words?.ifEmpty { backgroundWords } ?: backgroundWords
    val bgStart = backgroundVocalStartMs() ?: timeMs
    val bgEnd = backgroundVocalEndMs() ?: endMs
    val bgTranslation = backgroundVocal?.translation
        ?: backgroundTranslation
        ?: translation.takeIf { text.isBlank() }
    val bgPronunciation = backgroundVocal?.pronunciation
        ?: pronunciation.takeIf { text.isBlank() }
    val bgPronunciationWords = backgroundVocal?.pronunciationWords
        ?.takeIf { it.isNotEmpty() }
        ?: if (text.isBlank()) pronunciationWords else emptyList()
    return copy(
        timeMs = bgStart,
        text = bgText,
        words = bgWords,
        translation = bgTranslation,
        pronunciation = bgPronunciation,
        pronunciationWords = bgPronunciationWords,
        endMs = bgEnd,
        hasExplicitWordTiming = bgWords.size > 1,
        backgroundText = null,
        backgroundWords = emptyList(),
        backgroundTranslation = null,
        backgroundStartMs = null,
        backgroundEndMs = null,
        backgroundBeforePrimary = false,
        backgroundVocal = null
    )
}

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
