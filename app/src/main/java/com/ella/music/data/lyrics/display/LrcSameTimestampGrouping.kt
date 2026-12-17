package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.excludesPronunciationInference
import com.ella.music.data.parser.hasCjk
import com.ella.music.data.parser.isMusicSymbolOnly
import com.ella.music.data.parser.looksLikeCjkReading
import com.ella.music.data.parser.usesOnlyRomanizationLetters

internal data class ProjectedLrcEntry(
    val line: LyricLine,
    val sourceHasExplicitWordTiming: Boolean
)

/**
 * Display-only same-millisecond companion grouping (Scheme C) for single-file LRC / ELRC
 * documents without explicit companion roles.
 *
 * Groups entries sharing the exact same raw timestamp into primary + pronunciation + translation
 * while preserving independent duet lines, multiple word-timed lead lines, and standalone
 * background entries. Never mutates or writes back to any document.
 */
internal fun groupSameTimestampLrcEntries(entries: List<ProjectedLrcEntry>): List<LyricLine> {
    if (entries.isEmpty()) return emptyList()

    val standaloneBackgrounds = mutableListOf<LyricLine>()
    val mainEntries = mutableListOf<ProjectedLrcEntry>()
    entries.forEach { entry ->
        if (entry.line.text.isBlank() && !entry.line.backgroundText.isNullOrBlank()) {
            standaloneBackgrounds += entry.line
        } else {
            mainEntries += entry
        }
    }

    val mergedMain = mainEntries
        .sortedBy { it.line.timeMs }
        .groupBy { it.line.timeMs }
        .values
        .flatMap { group ->
            if (group.size == 1) return@flatMap listOf(group.first().line)
            if (group.shouldKeepIndependentDuetLines()) {
                return@flatMap group.map { it.line }
            }
            if (group.count { it.sourceHasExplicitWordTiming && it.line.text.isUsefulMainText() } >= 2) {
                return@flatMap group.map { it.line }
            }

            val primaryEntry = group.singleOrNull {
                it.sourceHasExplicitWordTiming && it.line.text.isUsefulMainText()
            }
                ?: group.firstOrNull { it.line.text.isUsefulMainText() }
                ?: group.first()
            val primary = primaryEntry.line
            val primaryText = primary.text.cleanLyricText()

            val remaining = group.filter { it !== primaryEntry }
            val pronunciationEntry = if (primaryText.hasCjk() && primary.pronunciation == null) {
                remaining.firstOrNull { it.line.text.isKanaPronunciationLine() }
                    ?: if (group.size == 2) {
                        remaining.firstOrNull { it.line.text.isLikelyWholeLinePronunciation() }
                    } else {
                        remaining.firstOrNull { it.line.text.isLatinPronunciationLine() }
                    }
            } else {
                null
            }

            val translationCandidates = remaining
                .asSequence()
                .filter { it !== pronunciationEntry }
                .map { it.line.text.cleanLyricText() }
                .filter { it.isUsefulMainText() && it != primaryText }
                .toList()
            val preferredTranslation = translationCandidates
                .firstOrNull { primaryText.hasCjk() && it.hasCjk() }
                ?: translationCandidates.firstOrNull()
            val translation = (listOfNotNull(preferredTranslation) + translationCandidates)
                .distinct()
                .joinToString("\n")
                .takeIf { it.isNotBlank() }

            val bgCandidate = remaining.firstOrNull { !it.line.backgroundText.isNullOrBlank() }?.line
            val chosenBg = if (!primary.backgroundText.isNullOrBlank()) primary else bgCandidate
            listOf(
                primary.copy(
                    translation = primary.translation.mergeLyricCompanionText(translation),
                    pronunciation = primary.pronunciation ?: pronunciationEntry?.line?.text?.cleanLyricText(),
                    pronunciationWords = if (primary.pronunciation != null) {
                        primary.pronunciationWords
                    } else {
                        pronunciationEntry?.line?.words.orEmpty()
                    },
                    backgroundText = chosenBg?.backgroundText,
                    backgroundWords = chosenBg?.backgroundWords.orEmpty(),
                    backgroundStartMs = chosenBg?.let {
                        it.backgroundStartMs
                            ?: it.backgroundWords.firstOrNull()?.startMs
                            ?: it.words.firstOrNull()?.startMs
                            ?: it.timeMs
                    },
                    backgroundEndMs = chosenBg?.let {
                        it.backgroundEndMs
                            ?: it.backgroundWords.lastOrNull()?.endMs
                            ?: it.words.lastOrNull()?.endMs
                            ?: it.endMs
                    },
                    backgroundTranslation = chosenBg?.backgroundTranslation,
                    backgroundBeforePrimary = chosenBg?.backgroundBeforePrimary ?: false,
                    backgroundVocal = chosenBg?.backgroundVocal,
                    endMs = listOfNotNull(
                        primary.endMs,
                        bgCandidate?.endMs,
                        group.mapNotNull { it.line.endMs }.maxOrNull()
                    ).maxOrNull()
                )
            )
        }

    return (mergedMain + standaloneBackgrounds).sortedBy { it.earliestStartMs() }
}

private fun List<ProjectedLrcEntry>.shouldKeepIndependentDuetLines(): Boolean =
    mapNotNull { entry ->
        entry.line.agent
            ?.trim()
            ?.takeIf { it.isNotBlank() && entry.line.text.isUsefulMainText() }
    }.distinct().size >= 2

private fun String?.mergeLyricCompanionText(text: String?): String? =
    listOfNotNull(this?.takeIf { it.isNotBlank() }, text?.takeIf { it.isNotBlank() })
        .distinct()
        .joinToString("\n")
        .takeIf { it.isNotBlank() }

private fun String.isUsefulMainText(): Boolean = isNotBlank() && !isMusicSymbolOnly()

private fun String.isKanaPronunciationLine(): Boolean {
    val text = cleanLyricText()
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
    if (!text.usesOnlyRomanizationLetters()) return false
    val letters = text.count { it.isLetter() }
    return letters >= 2 && text.all {
        it.isLetter() ||
            it.isWhitespace() ||
            it in "-'`.:,;!?/()[]{}" ||
            it in setOf('‘', '’', '“', '”', 'ʼ', '・', '·')
    }
}

private fun String.isLikelyWholeLinePronunciation(): Boolean {
    val text = cleanLyricText()
    if (!isLatinPronunciationLine()) return false
    val words = text.split(Regex("\\s+")).filter(String::isNotBlank)
    if (words.size < 2) return false
    val obviousEnglishWords = setOf(
        "an", "and", "are", "can", "for", "from", "in", "is", "it",
        "me", "my", "not", "of", "on", "that", "the", "this", "to", "we", "what",
        "when", "will", "with", "you", "your"
    )
    if (words.any { it.lowercase() in obviousEnglishWords }) return false
    if (!text.looksLikeCjkReading()) return false
    return text.any { it in "āēīōūǖáéíóúǎěǐǒǔàèìòùǜ" } || text == text.lowercase()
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
