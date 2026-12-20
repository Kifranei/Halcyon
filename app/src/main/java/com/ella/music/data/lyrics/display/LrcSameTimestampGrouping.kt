package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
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
 * Display-only same-millisecond companion grouping for single-file LRC / ELRC
 * documents without explicit companion roles.
 *
 * Groups primary entries sharing the exact same raw timestamp into primary + pronunciation +
 * translation, carrying selected [SelectedCompanionTrack]s and their [TimedTextPart]s directly.
 * Preserves independent duet lines, multiple word-timed lead lines, and background vocals.
 */
internal fun groupSameTimestampLrcEntries(entries: List<ProjectedLrcEntry>): List<LyricLine> {
    if (entries.isEmpty()) return emptyList()

    val backgroundLines = mutableListOf<LyricLine>()
    val mainEntries = mutableListOf<ProjectedLrcEntry>()
    entries.forEach { entry ->
        if (entry.line.isBackground) {
            backgroundLines += entry.line
        } else {
            mainEntries += entry
        }
    }

    val mergedMain = mainEntries
        .sortedBy { it.line.sourceStartMs ?: it.line.timeMs }
        .groupBy { it.line.sourceStartMs ?: it.line.timeMs }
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
            val pronunciationEntry = if (primaryText.hasCjk() && primary.pronunciationTrack == null) {
                remaining.firstOrNull { it.line.text.isKanaPronunciationLine() }
                    ?: if (group.size == 2) {
                        remaining.firstOrNull { it.line.text.isLikelyWholeLinePronunciation() }
                    } else {
                        remaining.firstOrNull { it.line.text.isLatinPronunciationLine() }
                    }
            } else {
                null
            }

            val translationEntries = remaining
                .filter { it !== pronunciationEntry }
                .mapNotNull { candidate ->
                    val cleaned = candidate.line.text.cleanLyricText()
                    if (cleaned.isUsefulMainText() && cleaned != primaryText) candidate to cleaned else null
                }

            val orderedTranslationEntries = buildList {
                val preferred = translationEntries.firstOrNull { primaryText.hasCjk() && it.second.hasCjk() }
                    ?: translationEntries.firstOrNull()
                if (preferred != null) add(preferred)
                translationEntries.forEach { pair ->
                    if (none { it.second == pair.second }) add(pair)
                }
            }

            val mergedPronunciation = primary.pronunciationTrack ?: pronunciationEntry?.let { entry ->
                val pronText = entry.line.text.cleanLyricText()
                val pronParts = if (entry.line.hasExplicitWordTiming && entry.line.parts.isNotEmpty()) {
                    entry.line.parts
                } else {
                    emptyList()
                }
                SelectedCompanionTrack(
                    text = pronText,
                    language = null,
                    parts = pronParts
                )
            }

            val mergedTranslation = mergeCompanionTracks(
                existing = primary.translationTrack,
                additions = orderedTranslationEntries.map { (entry, cleaned) ->
                    SelectedCompanionTrack(
                        text = cleaned,
                        language = null,
                        parts = if (entry.line.hasExplicitWordTiming && entry.line.parts.isNotEmpty()) {
                            entry.line.parts
                        } else {
                            emptyList()
                        }
                    )
                }
            )

            val explicitGroupEnd = group.mapNotNull { it.line.sourceEndMs }.maxOrNull()
            val bestEnd = listOfNotNull(
                explicitGroupEnd,
                primary.endMs.takeUnless { primary.inferredEnd },
                group.mapNotNull { it.line.endMs.takeUnless { _ -> it.line.inferredEnd } }.maxOrNull()
            ).maxOrNull()

            listOf(
                primary.copy(
                    translationTrack = mergedTranslation,
                    pronunciationTrack = mergedPronunciation,
                    sourceEndMs = explicitGroupEnd ?: primary.sourceEndMs,
                    endMs = bestEnd ?: primary.endMs,
                    inferredEnd = (explicitGroupEnd ?: primary.sourceEndMs) == null
                )
            )
        }

    return (mergedMain + backgroundLines).sortedWith(
        compareBy<LyricLine> { it.earliestStartMs() }
            .thenBy { if (it.isBackground) 1 else 0 }
            .thenBy { it.paragraphIndex }
            .thenBy { it.vocalIndex }
    )
}

private fun mergeCompanionTracks(
    existing: SelectedCompanionTrack?,
    additions: List<SelectedCompanionTrack>
): SelectedCompanionTrack? {
    val all = buildList {
        if (existing != null && existing.text.isNotBlank()) add(existing)
        additions.forEach { track ->
            if (track.text.isNotBlank() && none { it.text == track.text }) {
                add(track)
            }
        }
    }
    if (all.isEmpty()) return null
    if (all.size == 1) return all.single()
    return SelectedCompanionTrack(
        text = all.joinToString("\n") { it.text },
        language = all.firstOrNull { !it.language.isNullOrBlank() }?.language,
        parts = emptyList()
    )
}

private fun List<ProjectedLrcEntry>.shouldKeepIndependentDuetLines(): Boolean =
    mapNotNull { entry ->
        entry.line.agent
            ?.trim()
            ?.takeIf { it.isNotBlank() && entry.line.text.isUsefulMainText() }
    }.distinct().size >= 2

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
