package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.toDisplayWords
import com.ella.music.data.model.toPronunciationWords
import com.ella.music.data.parser.needsPhoneticAnnotation
import com.ella.music.ui.player.isInlineRubyPronunciation

internal enum class PronunciationPlacement {
    NONE,
    INLINE_RUBY,
    SEPARATE_ROW
}

internal fun resolvePronunciationPlacement(
    baseText: String,
    primaryWords: List<LyricWord>,
    pronunciation: String?,
    pronunciationWords: List<LyricWord>,
    hasExplicitRuby: Boolean,
    showPronunciation: Boolean,
    allowInlineRuby: Boolean = true
): PronunciationPlacement {
    val trimmedPronunciation = pronunciation?.trim().orEmpty()
    if (!showPronunciation || trimmedPronunciation.isBlank()) {
        return PronunciationPlacement.NONE
    }
    if (!allowInlineRuby) {
        return PronunciationPlacement.SEPARATE_ROW
    }

    if (hasExplicitRuby) {
        // Allow dual-layer display (explicit Ruby + inline aligned transliteration) when word-level
        // binding is reliable; fall back to a separate row only for lines that cannot bind cleanly.
        if (primaryWords.isEmpty() || pronunciationWords.isEmpty() ||
            !canReliablyAlignPronunciationWords(primaryWords, pronunciationWords)
        ) {
            return PronunciationPlacement.SEPARATE_ROW
        }
        return PronunciationPlacement.INLINE_RUBY
    }

    val annotatableBase = baseText.needsPhoneticAnnotation()
    val timedKanaReading = pronunciationWords.any { it.endMs > it.startMs } &&
        pronunciationWords.all { isInlineRubyPronunciation(it.text) }
    val passesLegacyHeuristic = (annotatableBase || timedKanaReading) &&
        (pronunciationWords.isNotEmpty() || isInlineRubyPronunciation(trimmedPronunciation))
    if (!passesLegacyHeuristic) {
        return PronunciationPlacement.SEPARATE_ROW
    }

    if (pronunciationWords.isNotEmpty() && primaryWords.isNotEmpty()) {
        if (!canReliablyAlignPronunciationWords(primaryWords, pronunciationWords)) {
            return PronunciationPlacement.SEPARATE_ROW
        }
    }

    return PronunciationPlacement.INLINE_RUBY
}

internal fun resolvePronunciationPlacement(
    line: LyricLine,
    showPronunciation: Boolean,
    allowInlineRuby: Boolean = true
): PronunciationPlacement = resolvePronunciationPlacement(
    baseText = line.text,
    primaryWords = line.toDisplayWords(),
    pronunciation = line.pronunciation,
    pronunciationWords = line.toPronunciationWords(),
    hasExplicitRuby = line.hasExplicitRuby,
    showPronunciation = showPronunciation,
    allowInlineRuby = allowInlineRuby
)

internal fun canReliablyAlignPronunciationWords(
    primaryWords: List<LyricWord>,
    pronunciationWords: List<LyricWord>,
    toleranceMs: Long = 25L
): Boolean {
    val timedPrimary = primaryWords.filter { it.text.isNotBlank() && it.endMs > it.startMs }
    if (timedPrimary.isEmpty()) return true
    val nonBlankReadings = pronunciationWords.filter { it.text.isNotBlank() }
    if (nonBlankReadings.isEmpty()) return false
    if (nonBlankReadings.none { it.endMs > it.startMs }) return true
    if (nonBlankReadings.any { it.endMs <= it.startMs }) return false

    return com.ella.music.ui.player.groupRubySpansByWord(timedPrimary, nonBlankReadings, toleranceMs) != null
}
