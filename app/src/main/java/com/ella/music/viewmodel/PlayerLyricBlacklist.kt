package com.ella.music.viewmodel

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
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
    fun blocked(value: String?): Boolean =
        value?.let {
            LyricTextFilters.isIgnorableRawLyricLine(it) || LyricTextFilters.isPlaceholderOnlyLine(it)
        } == true ||
            (hideExtraInfo && value?.let(LyricTextFilters::isLyricExtraInfoLine) == true) ||
            rules.any { it.matches(value) }

    val textBlocked = blocked(text)
    val translationBlocked = blocked(translation)
    val pronunciationBlocked = blocked(pronunciation)

    val remainingText = text.takeUnless { textBlocked }.orEmpty()
    val remainingTranslation = translationTrack.takeUnless { translationBlocked }
    val remainingPronunciation = pronunciationTrack.takeUnless { pronunciationBlocked }

    val promotedText = remainingText.ifBlank {
        remainingTranslation?.text?.takeIf { it.isNotBlank() }
            ?: remainingPronunciation?.text?.takeIf { it.isNotBlank() }
            ?: ""
    }
    val promotedFromTranslation = remainingText.isBlank() && promotedText.isNotBlank() && promotedText == remainingTranslation?.text
    val promotedFromPronunciation = remainingText.isBlank() && promotedText.isNotBlank() && promotedText == remainingPronunciation?.text

    val textMutated = textBlocked || promotedText != text
    val filtered = copy(
        text = promotedText,
        parts = if (textMutated) emptyList() else parts,
        hasExplicitWordTiming = if (textMutated) false else hasExplicitWordTiming,
        hasExplicitRuby = if (textMutated) false else hasExplicitRuby,
        translationTrack = remainingTranslation.takeUnless { promotedFromTranslation },
        pronunciationTrack = remainingPronunciation.takeUnless { promotedFromPronunciation }
    )
    return filtered.takeIf {
        it.text.isNotBlank() ||
            !it.translation.isNullOrBlank() ||
            !it.pronunciation.isNullOrBlank()
    }
}

internal fun List<LyricLine>.preparedForDisplay(
    rules: List<LyricBlacklistRule>,
    hideExtraInfo: Boolean = true
): List<LyricLine> =
    filterBlacklistedLyricLines(rules, hideExtraInfo)
        .mergeSameTimestampDisplayCompanions()

internal fun List<LyricLine>.mergeSameTimestampDisplayCompanions(): List<LyricLine> {
    if (size < 2) return this
    return sortedBy { it.timeMs }
        .groupBy { it.timeMs }
        .values
        .flatMap { group ->
            if (group.size == 1) return@flatMap group
            val primary = group.firstOrNull {
                !it.isBackground && (it.hasAuthoredBodyTiming || it.hasTimedBodyParts) && it.text.isUsefulLyricText()
            }
                ?: group.firstOrNull { !it.isBackground && it.text.isUsefulLyricText() }
                ?: group.first()
            val mergeableCompanions = group.filter { line ->
                line !== primary &&
                    !line.isBackground &&
                    !line.hasAuthoredBodyTiming &&
                    !line.hasTimedBodyParts &&
                    line.text.isUsefulLyricText() &&
                    (line.agent == null || line.agent == primary.agent)
            }
            if (mergeableCompanions.isEmpty()) return@flatMap group

            val translationText = mergeableCompanions
                .map { it.text.trim() }
                .filter { it != primary.text.trim() }
                .distinct()
                .joinToString(separator = "\n")
                .takeIf { it.isNotBlank() }
            val mergedTranslation = listOfNotNull(
                primary.translation?.takeIf { it.isNotBlank() },
                translationText
            ).distinct().joinToString("\n").takeIf { it.isNotBlank() }?.let { merged ->
                if (primary.translationTrack != null && merged == primary.translationTrack.text) {
                    primary.translationTrack
                } else {
                    SelectedCompanionTrack(text = merged, language = primary.translationTrack?.language)
                }
            }
            val mergedPrimary = primary.copy(
                translationTrack = mergedTranslation,
                endMs = group.maxOf { it.endMs }
            )
            listOf(mergedPrimary) + group.filter { it !== primary && it !in mergeableCompanions }
        }
}
