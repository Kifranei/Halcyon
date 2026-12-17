package com.ella.music.viewmodel

import com.ella.music.data.model.LyricLine
import com.ella.music.data.parser.LyricTextFilters

internal class LyricBlacklistRule(rawRule: String) {
    private val raw = rawRule.trim()
    private val regex = runCatching { Regex(raw, RegexOption.IGNORE_CASE) }.getOrNull()

    fun matches(text: String?): Boolean {
        if (raw.isEmpty() || text.isNullOrBlank()) return false
        return regex?.containsMatchIn(text) ?: text.contains(raw, ignoreCase = true)
    }
}

private fun String.isUsefulLyricText(): Boolean =
    isNotBlank() && !LyricTextFilters.isPlaceholderOnlyLine(this)

private fun String?.mergeDisplayText(extra: String?): String? =
    listOfNotNull(this?.takeIf { it.isNotBlank() }, extra?.takeIf { it.isNotBlank() })
        .distinct()
        .joinToString(separator = "\u000A")
        .takeIf { it.isNotBlank() }

internal fun List<LyricLine>.filterBlacklistedLyricLines(
    rules: List<LyricBlacklistRule>,
    hideExtraInfo: Boolean = true
): List<LyricLine> {
    if (isEmpty()) return this
    return mapNotNull { line -> line.withoutBlacklistedParts(rules, hideExtraInfo) }
}

internal fun LyricLine.withoutBlacklistedParts(
    rules: List<LyricBlacklistRule>,
    hideExtraInfo: Boolean = true
): LyricLine? {
    if (hideExtraInfo && LyricTextFilters.isLyricExtraInfoLine(text)) return null
    fun blocked(text: String?): Boolean =
        text?.let {
            LyricTextFilters.isIgnorableRawLyricLine(it) || LyricTextFilters.isPlaceholderOnlyLine(it)
        } == true ||
            (hideExtraInfo && text?.let(LyricTextFilters::isLyricExtraInfoLine) == true) ||
            rules.any { it.matches(text) }

    val backgroundOnlyLine = text.isBlank() &&
        (!backgroundText.isNullOrBlank() || backgroundVocal != null)

    val textBlocked = blocked(text)
    val translationBlocked = blocked(translation)
    val pronunciationBlocked = blocked(pronunciation)
    val backgroundBlocked = blocked(backgroundText)
    val backgroundTranslationBlocked = blocked(backgroundTranslation)
    val bgPronunciation = backgroundVocal?.pronunciation
    val bgPronunciationBlocked = blocked(bgPronunciation)

    val remainingText = text.takeUnless { textBlocked }.orEmpty()
    val remainingTranslation = translation.takeUnless { translationBlocked }
    val remainingPronunciation = pronunciation.takeUnless { pronunciationBlocked }
    val remainingBackgroundText = backgroundText.takeUnless { backgroundBlocked }
    val remainingBackgroundTranslation = backgroundTranslation.takeUnless { backgroundTranslationBlocked }
    val remainingBgPronunciation = bgPronunciation.takeUnless { bgPronunciationBlocked }

    val promotedText = if (backgroundOnlyLine) {
        ""
    } else {
        remainingText.ifBlank {
            remainingTranslation
                ?.takeIf { it.isNotBlank() }
                ?: remainingPronunciation?.takeIf { it.isNotBlank() }
                ?: remainingBackgroundText?.takeIf { it.isNotBlank() }
                ?: ""
        }
    }
    val promotedFromTranslation = !backgroundOnlyLine && remainingText.isBlank() && promotedText == remainingTranslation
    val promotedFromPronunciation = !backgroundOnlyLine && remainingText.isBlank() && promotedText == remainingPronunciation
    val promotedFromBackground = !backgroundOnlyLine && remainingText.isBlank() && promotedText == remainingBackgroundText

    val filteredBgText = remainingBackgroundText.takeUnless { promotedFromBackground }
    val filteredBgWords = if (backgroundBlocked || promotedFromBackground) emptyList() else backgroundWords
    val filteredBgVocal = backgroundVocal?.let { bg ->
        if (promotedFromBackground) {
            null
        } else {
            val bgTextBlocked = blocked(bg.text)
            val bgTextRemaining = bg.text.takeUnless { bgTextBlocked }.orEmpty()
            val bgTransRemaining = bg.translation.takeUnless { blocked(bg.translation) }
            val bgPronRemaining = remainingBgPronunciation
            val bgWordsRemaining = if (bgTextBlocked) emptyList() else bg.words
            val bgRubyRemaining = if (bgTextBlocked) emptyList() else bg.rubySegments
            val bgHasRuby = if (bgTextBlocked) false else bg.hasExplicitRuby
            val bgPronWordsRemaining = if (bgPronunciationBlocked) emptyList() else bg.pronunciationWords
            if (bgTextRemaining.isBlank() && bgTransRemaining.isNullOrBlank() && bgPronRemaining.isNullOrBlank()) {
                null
            } else {
                bg.copy(
                    text = bgTextRemaining,
                    words = bgWordsRemaining,
                    translation = bgTransRemaining,
                    pronunciation = bgPronRemaining,
                    pronunciationWords = bgPronWordsRemaining,
                    hasExplicitRuby = bgHasRuby,
                    rubySegments = bgRubyRemaining
                )
            }
        }
    }

    val textMutated = !backgroundOnlyLine && (textBlocked || promotedText != text)
    val filtered = copy(
        text = promotedText,
        words = if (textMutated) emptyList() else words,
        rubySegments = if (textMutated) emptyList() else rubySegments,
        hasExplicitRuby = if (textMutated) false else hasExplicitRuby,
        translation = remainingTranslation.takeUnless { promotedFromTranslation },
        pronunciation = remainingPronunciation.takeUnless { promotedFromPronunciation },
        pronunciationWords = if (pronunciationBlocked || promotedFromPronunciation) emptyList() else pronunciationWords,
        backgroundText = filteredBgText,
        backgroundWords = filteredBgWords,
        backgroundTranslation = remainingBackgroundTranslation,
        backgroundVocal = filteredBgVocal
    )
    return filtered.takeIf {
        it.text.isNotBlank() ||
            !it.translation.isNullOrBlank() ||
            !it.pronunciation.isNullOrBlank() ||
            !it.backgroundText.isNullOrBlank() ||
            !it.backgroundTranslation.isNullOrBlank() ||
            it.backgroundVocal != null
    }
}

internal fun List<LyricLine>.preparedForDisplay(
    rules: List<LyricBlacklistRule>,
    hideExtraInfo: Boolean = true
): List<LyricLine> =
    filterBlacklistedLyricLines(rules, hideExtraInfo)
        .mergeSameTimestampDisplayCompanions()
        .withImplicitLineEndTimes()

internal fun List<LyricLine>.mergeSameTimestampDisplayCompanions(): List<LyricLine> {
    if (size < 2) return this
    return sortedBy { it.timeMs }
        .groupBy { it.timeMs }
        .values
        .flatMap { group ->
            if (group.size == 1) return@flatMap group
            val primary = group.firstOrNull { it.words.isNotEmpty() && it.text.isUsefulLyricText() }
                ?: group.firstOrNull { it.text.isUsefulLyricText() }
                ?: group.first()
            val mergeableCompanions = group.filter { line ->
                line !== primary &&
                    line.words.isEmpty() &&
                    line.backgroundWords.isEmpty() &&
                    line.text.isUsefulLyricText() &&
                    (line.agent == null || line.agent == primary.agent)
            }
            if (mergeableCompanions.isEmpty()) return@flatMap group

            val translation = mergeableCompanions
                .map { it.text.trim() }
                .filter { it != primary.text.trim() }
                .distinct()
                .joinToString(separator = "\n")
                .takeIf { it.isNotBlank() }
            val mergedPrimary = primary.copy(
                translation = primary.translation.mergeDisplayText(translation),
                endMs = group.mapNotNull { it.endMs }.maxOrNull() ?: primary.endMs
            )
            listOf(mergedPrimary) + group.filter { it !== primary && it !in mergeableCompanions }
        }
}

internal fun List<LyricLine>.withImplicitLineEndTimes(): List<LyricLine> {
    if (isEmpty()) return this
    return mapIndexed { index, line ->
        val nextStartMs = getOrNull(index + 1)?.timeMs
        if (
            !line.isTtml &&
            line.endMs == null &&
            nextStartMs != null &&
            nextStartMs > line.timeMs &&
            line.words.isEmpty() &&
            line.backgroundWords.isEmpty()
        ) {
            line.copy(endMs = nextStartMs)
        } else {
            line
        }
    }
}
