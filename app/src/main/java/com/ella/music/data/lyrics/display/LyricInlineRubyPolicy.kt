package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.parser.needsPhoneticAnnotation
import com.ella.music.ui.player.isInlineRubyPronunciation

internal enum class PronunciationPlacement {
    NONE,
    INLINE_RUBY,
    SEPARATE_ROW
}

/**
 * Single source of truth for deciding whether a vocal's transliteration/pronunciation track
 * should be rendered inline over base words (legacy kana-alignment compatibility) or on its own
 * separate row.
 *
 * Rules:
 * - When a vocal has explicit Ruby (`hasExplicitRuby == true`), transliteration ALWAYS renders on
 *   its own separate row, even if Ruby is temporarily toggled off.
 * - When there is no explicit Ruby and inline ruby is allowed, allow inline alignment only if the
 *   reading passes the legacy phonetic annotation heuristic AND (when timed pronunciation words
 *   exist alongside timed primary words) every non-empty reading syllable reliably fits within a
 *   single primary word window without crossing word boundaries or missing timing.
 */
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
    if (hasExplicitRuby || !allowInlineRuby) {
        return PronunciationPlacement.SEPARATE_ROW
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
): PronunciationPlacement {
    val isBackgroundOnly = line.text.isBlank() && !line.backgroundText.isNullOrBlank()
    val baseText = if (isBackgroundOnly) line.backgroundText.orEmpty() else line.text
    val baseWords = if (isBackgroundOnly) line.backgroundWords else line.words
    return resolvePronunciationPlacement(
        baseText = baseText,
        primaryWords = baseWords,
        pronunciation = line.pronunciation,
        pronunciationWords = line.pronunciationWords,
        hasExplicitRuby = line.hasExplicitRuby,
        showPronunciation = showPronunciation,
        allowInlineRuby = allowInlineRuby
    )
}

/**
 * Checks whether every non-blank pronunciation syllable has valid timing and falls cleanly inside
 * a single primary word (multiple syllables inside the same primary word are allowed; crossing
 * word boundaries or ambiguous multi-word matches fall back to a separate row).
 */
internal fun canReliablyAlignPronunciationWords(
    primaryWords: List<LyricWord>,
    pronunciationWords: List<LyricWord>,
    toleranceMs: Long = 25L
): Boolean {
    val timedPrimary = primaryWords.filter { it.text.isNotBlank() && it.endMs > it.startMs }
    if (timedPrimary.isEmpty()) return true
    val nonBlankReadings = pronunciationWords.filter { it.text.isNotBlank() }
    if (nonBlankReadings.isEmpty()) return false
    // Untimed readings (all endMs <= startMs) rely on legacy character-slot distribution.
    if (nonBlankReadings.none { it.endMs > it.startMs }) return true
    // If some readings have timing and others are missing timing, cannot align reliably.
    if (nonBlankReadings.any { it.endMs <= it.startMs }) return false

    return nonBlankReadings.all { syllable ->
        val matchingWords = timedPrimary.filter { word ->
            syllable.startMs >= word.startMs - toleranceMs &&
                syllable.endMs <= word.endMs + toleranceMs
        }
        matchingWords.size == 1
    }
}
