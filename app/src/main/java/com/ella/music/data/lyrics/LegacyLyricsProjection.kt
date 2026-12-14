package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.shiftedBy
import com.ella.music.data.parser.LrcParser
import com.ella.music.data.parser.cleanLyricSecondaryText
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.estimateDuration
import com.ella.music.data.parser.hasCjk
import com.ella.music.data.parser.isIgnorableLyricText
import com.ella.music.data.parser.isKanjiOrHangul
import com.ella.music.data.parser.isMusicSymbolOnly
import com.ella.music.data.parser.joinLatinLyricUnits
import com.ella.music.data.parser.joinLyricText
import com.ella.music.data.parser.toDisplayWords
import kotlin.math.abs

/**
 * Unidirectional, read-only projection from [LyricDocument] to the legacy [LrcParser.LrcResult]
 * playback model.
 *
 * Never mutates [LyricDocument]. Display-only transformations (single pronunciation slot, single
 * background slot, agent side assignment, Latin spacing heuristics, `-fileOffsetMs` shifting) live
 * strictly here and never feed back into any writer.
 */
internal object LegacyLyricsProjection {

    private val unknownTtmlAgentIdPattern = Regex("""v\d+|agent\d+""", RegexOption.IGNORE_CASE)

    fun toLegacyResult(document: LyricDocument): LrcParser.LrcResult? {
        return if (document.sourceFormat == LyricFormat.TTML) {
            projectTtml(document)
        } else {
            projectGeneric(document)
        }
    }

    private fun projectTtml(document: LyricDocument): LrcParser.LrcResult? {
        val agentInfo = document.agents.associateBy { it.id }
        val forceLineTiming = document.timingKind == LyricTimingKind.LINE

        val lines = document.lines.mapNotNull { line ->
            val primary = line.primary
            val lineEnd = line.endMs ?: primary?.endMs
            val words = primary?.let { extractTimedWords(it, lineEnd) }.orEmpty()
            val rubyPronunciationWords = primary?.let { extractRubyPronunciationWords(it, lineEnd) }.orEmpty()

            val collectedText = primary?.fullText()?.cleanLyricText().orEmpty()
            val headerTranslationRaw = primary?.translations
                ?.firstOrNull { it.origin == CompanionOrigin.HEADER }
                ?.fullText()
                ?.cleanLyricSecondaryText()
            val inlineTranslation = primary?.translations
                ?.firstOrNull { it.origin == CompanionOrigin.INLINE }
                ?.fullText()
                ?.cleanLyricSecondaryText()
            val onlineTranslation = primary?.translations
                ?.firstOrNull { it.origin == CompanionOrigin.ONLINE }
                ?.fullText()
                ?.cleanLyricSecondaryText()

            val bg = line.backgrounds.firstOrNull()?.let { bgVocal ->
                projectTtmlBackground(bgVocal, lineEnd, headerTranslationRaw)
            }

            val start = line.startMs
                ?: primary?.startMs
                ?: words.minOfOrNull { it.startMs }
                ?: bg?.startMs
                ?: return@mapNotNull null

            val text = if (
                collectedText.isNotBlank() &&
                !document.xmlSpacePreserve &&
                !collectedText.contains(' ') &&
                !collectedText.hasCjk() &&
                words.size > 1
            ) {
                words.joinLatinLyricUnits()
            } else {
                collectedText
            }
            val displayText = text.takeUnless { it.isIgnorableLyricText() }.orEmpty()
            val displayWords = words.toTtmlDisplayWords(
                lineText = displayText,
                lineStart = start,
                lineEnd = lineEnd,
                forceLineTiming = forceLineTiming
            )

            val inlineTranslit = primary?.transliterations
                ?.firstOrNull { it.origin == CompanionOrigin.INLINE }
            val headerTranslit = primary?.transliterations
                ?.firstOrNull { it.origin == CompanionOrigin.HEADER }
            val onlineTranslit = primary?.transliterations
                ?.firstOrNull { it.origin == CompanionOrigin.ONLINE }

            val inlinePronunciationText = inlineTranslit?.fullText()?.cleanLyricSecondaryText()
            val inlinePronunciationWords = inlineTranslit?.toTimedPronunciationWords(lineEnd).orEmpty()

            val headerPronunciationText = headerTranslit?.fullText()
                ?.removeBackgroundParentheses()
                ?.cleanLyricSecondaryText()
                ?.takeUsefulSecondaryText()
            val headerPronunciationWords = headerTranslit?.toHeaderPronunciationWords().orEmpty()

            val onlinePronunciationText = onlineTranslit?.fullText()
                ?.cleanLyricSecondaryText()
                ?.takeUsefulSecondaryText()
            val onlinePronunciationWords = onlineTranslit?.toTimedPronunciationWords(lineEnd).orEmpty()

            val pronunciationWords = when {
                headerPronunciationWords.isNotEmpty() ->
                    headerPronunciationWords.alignPronunciationWords(
                        mainWords = displayWords,
                        sourceWords = words,
                        mainText = displayText,
                        lineStart = start,
                        lineEnd = lineEnd
                    )
                inlinePronunciationWords.isNotEmpty() ->
                    inlinePronunciationWords.alignPronunciationWords(
                        mainWords = displayWords,
                        sourceWords = words,
                        mainText = displayText,
                        lineStart = start,
                        lineEnd = lineEnd
                    )
                rubyPronunciationWords.isNotEmpty() -> rubyPronunciationWords
                onlinePronunciationWords.isNotEmpty() -> onlinePronunciationWords
                else -> emptyList()
            }

            val pronunciation = inlinePronunciationText?.takeUsefulSecondaryText()
                ?: headerPronunciationText
                ?: rubyPronunciationWords.joinLyricText().takeIf { it.isNotBlank() }
                ?: onlinePronunciationText
                ?: pronunciationWords.joinLyricText().takeIf { it.isNotBlank() }

            if (displayText.isBlank() && bg == null) return@mapNotNull null

            val agentIds = primary?.agentIds.orEmpty()
                .ifEmpty { line.backgrounds.firstOrNull()?.agentIds.orEmpty() }
            val displayAgentName = agentIds.resolveTtmlAgentNames(agentInfo)

            val primaryTranslation = inlineTranslation?.takeUsefulSecondaryText()
                ?: headerTranslationRaw?.splitAppleTranslation()?.first
                ?: onlineTranslation?.takeUsefulSecondaryText()

            LyricLine(
                timeMs = start,
                text = displayText,
                words = displayWords,
                translation = primaryTranslation,
                pronunciation = pronunciation?.takeUsefulSecondaryText(),
                pronunciationWords = if (pronunciationWords.any { it.endMs > it.startMs }) {
                    pronunciationWords
                } else {
                    pronunciationWords.toDisplayWords(pronunciation.orEmpty())
                },
                agent = agentIds.firstOrNull(),
                agentName = displayAgentName,
                backgroundText = bg?.text,
                backgroundWords = bg?.words.orEmpty().toDisplayWords(bg?.text.orEmpty()),
                backgroundTranslation = bg?.translation,
                backgroundStartMs = bg?.startMs,
                backgroundEndMs = bg?.endMs,
                isTtml = true,
                endMs = lineEnd
            )
        }

        if (lines.isEmpty()) return null

        return LrcParser.LrcResult(
            lyrics = assignTtmlAgentSides(lines.sortedBy { it.timeMs }, agentInfo)
                .shiftedBy(-document.fileOffsetMs),
            title = document.metadata.title,
            artist = document.metadata.artist,
            album = document.metadata.album,
            offset = document.fileOffsetMs
        )
    }

    private fun projectGeneric(document: LyricDocument): LrcParser.LrcResult? {
        val lines = document.lines.mapNotNull { line ->
            val start = line.effectiveStartMs() ?: return@mapNotNull null
            val primary = line.primary
            val text = primary?.fullText().orEmpty()
            val bg = line.backgrounds.firstOrNull()
            if (text.isBlank() && bg == null) return@mapNotNull null

            val words = primary?.units
                ?.filter { it.hasExplicitTiming && it.startMs != null && it.text.isNotEmpty() }
                ?.map { u ->
                    val uStart = u.startMs!!
                    val uEnd = u.endMs ?: line.endMs ?: (uStart + estimateDuration(u.text))
                    LyricWord(u.text, uStart, uEnd)
                }
                .orEmpty()

            val bgWords = bg?.units
                ?.filter { it.hasExplicitTiming && it.startMs != null && it.text.isNotEmpty() }
                ?.map { u ->
                    val uStart = u.startMs!!
                    val uEnd = u.endMs ?: bg.endMs ?: line.endMs ?: (uStart + estimateDuration(u.text))
                    LyricWord(u.text, uStart, uEnd)
                }
                .orEmpty()

            val translit = primary?.transliterations?.firstOrNull()
            val pronWords = translit?.parts
                ?.filter { it.startMs != null && it.text.isNotBlank() }
                ?.map { p ->
                    val pStart = p.startMs!!
                    val pEnd = p.endMs ?: (pStart + estimateDuration(p.text))
                    LyricWord(p.text, pStart, pEnd)
                }
                .orEmpty()

            LyricLine(
                timeMs = start,
                text = text,
                words = words,
                translation = primary?.translations?.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() },
                pronunciation = translit?.fullText()?.takeIf { it.isNotBlank() },
                pronunciationWords = pronWords,
                agent = primary?.agentIds?.firstOrNull(),
                backgroundText = bg?.fullText()?.takeIf { it.isNotBlank() },
                backgroundWords = bgWords,
                backgroundTranslation = bg?.translations?.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() },
                backgroundStartMs = bg?.startMs,
                backgroundEndMs = bg?.endMs,
                isTtml = false,
                endMs = line.endMs ?: primary?.endMs
            )
        }

        if (lines.isEmpty()) return null

        return LrcParser.LrcResult(
            lyrics = lines.sortedBy { it.timeMs }.shiftedBy(-document.fileOffsetMs),
            title = document.metadata.title,
            artist = document.metadata.artist,
            album = document.metadata.album,
            offset = document.fileOffsetMs
        )
    }

    private fun extractTimedWords(vocal: Vocal, fallbackEnd: Long?): List<LyricWord> {
        val result = mutableListOf<LyricWord>()
        vocal.units.forEach { unit ->
            if (unit.isLineBreak) return@forEach
            val text = unit.text
            if (text.isBlank()) return@forEach
            val start = unit.startMs ?: unit.rubies.mapNotNull { it.startMs }.minOrNull()
            if (start != null) {
                val end = unit.endMs
                    ?: unit.rubies.mapNotNull { it.endMs }.maxOrNull()
                    ?: fallbackEnd
                    ?: (start + estimateDuration(text))
                result += LyricWord(text = text, startMs = start, endMs = end)
            }
        }
        return result
    }

    private fun extractRubyPronunciationWords(vocal: Vocal, fallbackEnd: Long?): List<LyricWord> {
        val result = mutableListOf<LyricWord>()
        vocal.units.forEach { unit ->
            unit.rubies.forEach { ruby ->
                val value = ruby.text.cleanLyricText()
                val start = ruby.startMs
                if (value.isNotBlank() && start != null) {
                    val end = ruby.endMs ?: fallbackEnd ?: (start + estimateDuration(value))
                    result += LyricWord(text = value, startMs = start, endMs = end)
                }
            }
        }
        return result
    }

    private fun CompanionTrack.toHeaderPronunciationWords(): List<LyricWord> {
        if (parts.isEmpty()) return emptyList()
        val hasAnyTimedPart = parts.any { it.startMs != null }
        if (!hasAnyTimedPart && parts.size <= 1) return emptyList()
        return parts.mapNotNull { part ->
            val value = part.text
                .removeBackgroundParentheses()
                .cleanLyricText()
                .takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val start = part.startMs
            val end = part.endMs ?: start?.plus(estimateDuration(value))
            LyricWord(
                text = value,
                startMs = start ?: 0L,
                endMs = end ?: 0L
            )
        }
    }

    private fun CompanionTrack.toTimedPronunciationWords(fallbackEnd: Long?): List<LyricWord> {
        return parts.mapNotNull { part ->
            val value = part.text.cleanLyricSecondaryText().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val start = part.startMs ?: return@mapNotNull null
            val end = part.endMs ?: fallbackEnd ?: (start + estimateDuration(value))
            LyricWord(text = value, startMs = start, endMs = end)
        }
    }

    private data class ProjectedBg(
        val text: String,
        val words: List<LyricWord>,
        val translation: String?,
        val startMs: Long?,
        val endMs: Long?
    )

    private fun projectTtmlBackground(
        bg: Vocal,
        fallbackEnd: Long?,
        fallbackPrimaryHeaderTranslation: String?
    ): ProjectedBg {
        val ownTranslation = bg.translations
            .firstOrNull { it.origin == CompanionOrigin.INLINE }
            ?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
            ?: bg.translations
                .firstOrNull { it.origin == CompanionOrigin.HEADER }
                ?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
            ?: fallbackPrimaryHeaderTranslation?.splitAppleTranslation()?.second

        val rawWords = extractTimedWords(bg, bg.endMs ?: fallbackEnd)
        val text = bg.fullText()
            .removeBackgroundParentheses()
            .cleanLyricText()
        val cleanedWords = rawWords
            .map { word -> word.copy(text = word.text.removeBackgroundParentheses()) }
            .filter { it.text.isNotBlank() }

        val displayText = if (cleanedWords.size > 1 && text.isNotBlank() && !text.hasCjk() && !text.contains(' ')) {
            cleanedWords.joinLatinLyricUnits()
        } else {
            text
        }
        val bgStart = bg.startMs ?: cleanedWords.minOfOrNull { it.startMs }
        val bgEnd = bg.endMs ?: cleanedWords.maxOfOrNull { it.endMs } ?: fallbackEnd
        val effectiveWords = if (cleanedWords.isEmpty() && displayText.isNotBlank() && bgStart != null && bgEnd != null) {
            displayText.estimateTtmlBackgroundWords(bgStart, bgEnd)
        } else {
            cleanedWords
        }
        return ProjectedBg(
            text = displayText,
            words = effectiveWords,
            translation = ownTranslation,
            startMs = bgStart,
            endMs = bgEnd
        )
    }

    private fun List<String>.resolveTtmlAgentNames(agentInfo: Map<String, LyricAgent>): String? {
        val names = mapNotNull { id ->
            agentInfo[id]?.name
                ?: id.takeUnless { unknownTtmlAgentIdPattern.matches(it) }
        }
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.isMusicSymbolOnly() }
            .distinct()
        return names.takeIf { it.isNotEmpty() }?.joinToString("/")
    }

    private fun assignTtmlAgentSides(
        lines: List<LyricLine>,
        agentInfo: Map<String, LyricAgent>
    ): List<LyricLine> {
        var prevSoloId: String? = null
        var prevSoloSide: String? = null
        return lines.map { line ->
            val id = line.agent?.takeIf { it.isNotBlank() } ?: return@map line
            val side = when (agentInfo[id]?.type?.lowercase()) {
                "group" -> "v1"
                "other" -> "v2"
                else -> {
                    val resolved = when {
                        prevSoloSide == null -> "v1"
                        id == prevSoloId -> prevSoloSide
                        else -> if (prevSoloSide == "v1") "v2" else "v1"
                    }
                    prevSoloId = id
                    prevSoloSide = resolved
                    resolved
                }
            }
            line.copy(agent = side)
        }
    }

    private fun String.estimateTtmlBackgroundWords(startMs: Long, endMs: Long): List<LyricWord> {
        val cleaned = cleanLyricText()
        if (cleaned.isBlank()) return emptyList()
        val duration = (endMs - startMs).coerceAtLeast(cleaned.length * 120L)
        val segments = if (cleaned.hasCjk()) {
            cleaned.chunked(1)
        } else {
            Regex("""\S+\s*""").findAll(cleaned).map { it.value }.toList()
        }
        if (segments.isEmpty()) return emptyList()
        val totalWeight = segments.sumOf { estimateWordWeight(it) }.coerceAtLeast(1.0)
        var cursorMs = startMs
        return segments.mapNotNull { segment ->
            val weight = estimateWordWeight(segment)
            val segDuration = (duration * weight / totalWeight).toLong().coerceAtLeast(120L)
            val segStart = cursorMs
            val segEnd = cursorMs + segDuration
            cursorMs = segEnd
            if (segment.trim().isNotBlank()) {
                LyricWord(text = segment, startMs = segStart, endMs = segEnd)
            } else null
        }.filter { it.text.isNotBlank() }
    }

    private fun estimateWordWeight(text: String): Double =
        text.cleanLyricText().let { cleaned ->
            if (cleaned.hasCjk()) cleaned.length.toDouble()
            else cleaned.split(Regex("""\s+""")).filter { it.isNotBlank() }.size.toDouble().coerceAtLeast(1.0)
        }

    private fun List<LyricWord>.expandSyllableWords(): List<LyricWord> {
        val hasSyllableSpans = any { word ->
            word.text.trim().contains(' ') && word.text.any { it in 'a'..'z' || it in 'A'..'Z' }
        }
        if (!hasSyllableSpans) return this

        return flatMap { word ->
            val rawTokens = word.text.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
            if (rawTokens.size <= 1) return@flatMap listOf(word)

            val duration = (word.endMs - word.startMs).coerceAtLeast(rawTokens.size.toLong())
            rawTokens.mapIndexed { index, token ->
                val cleanToken = token.trim { !it.isLetterOrDigit() && it != '\'' }
                val start = word.startMs + duration * index / rawTokens.size
                val end = if (index == rawTokens.lastIndex) {
                    word.endMs
                } else {
                    word.startMs + duration * (index + 1) / rawTokens.size
                }
                LyricWord(
                    text = cleanToken.ifBlank { token },
                    startMs = start,
                    endMs = end.coerceAtLeast(start + 1L)
                )
            }
        }
    }

    private fun List<LyricWord>.alignPronunciationWords(
        mainWords: List<LyricWord>,
        sourceWords: List<LyricWord>,
        mainText: String,
        lineStart: Long? = null,
        lineEnd: Long? = null
    ): List<LyricWord> {
        if (isEmpty()) return emptyList()
        val expandedWords = expandSyllableWords()
        val timedWords = expandedWords.filter { it.endMs > it.startMs }
        val timingAnchors = sourceWords + mainWords
        if (timedWords.isNotEmpty() && timedWords.all { reading ->
                timingAnchors.any { word ->
                    abs(word.startMs - reading.startMs) <= 25L && abs(word.endMs - reading.endMs) <= 25L
                }
            }) return expandedWords
        if (timedWords.isEmpty()) {
            if (mainWords.size == expandedWords.size) {
                return mainWords.mapIndexed { index, word -> word.copy(text = expandedWords[index].text) }
            }
            val kanjiWordIndices = mainWords.mapIndexedNotNull { index, word ->
                index.takeIf { word.text.any(Char::isKanjiOrHangul) }
            }
            if (kanjiWordIndices.size == expandedWords.size) {
                return kanjiWordIndices.mapIndexed { rubyIndex, wordIndex ->
                    mainWords[wordIndex].copy(text = expandedWords[rubyIndex].text)
                }
            }
            return expandedWords
        }

        val effectiveMainWords = if (mainWords.isEmpty() && timedWords.isNotEmpty() && mainText.isNotBlank()) {
            val start = lineStart ?: timedWords.minOfOrNull { it.startMs } ?: return expandedWords
            val end = lineEnd
                ?: timedWords.maxOfOrNull { it.endMs }
                ?: (start + estimateDuration(mainText))
            listOf(LyricWord(mainText, start, end.coerceAtLeast(start + 1L)))
        } else {
            mainWords
        }
        if (effectiveMainWords.isEmpty()) return expandedWords

        val characterSlots = effectiveMainWords.flatMap { word ->
            val characters = word.text.toList()
            if (characters.isEmpty()) return@flatMap emptyList()
            val duration = (word.endMs - word.startMs).coerceAtLeast(characters.size.toLong())
            characters.mapIndexedNotNull { index, character ->
                if (!character.isKanjiOrHangul()) return@mapIndexedNotNull null
                val slotStart = word.startMs + duration * index / characters.size
                val slotEnd = if (index == characters.lastIndex) {
                    word.endMs
                } else {
                    word.startMs + duration * (index + 1) / characters.size
                }
                LyricWord(character.toString(), slotStart, slotEnd.coerceAtLeast(slotStart + 1L))
            }
        }
        if (characterSlots.isEmpty()) {
            return if (mainText.any(Char::isKanjiOrHangul)) expandedWords else emptyList()
        }

        val englishTokensInMain = Regex("""[A-Za-z0-9']+""").findAll(mainText)
            .map { it.value.lowercase() }
            .toSet()
        val phoneticWords = timedWords.filter { word ->
            val clean = word.text.lowercase().trim { !it.isLetterOrDigit() && it != '\'' }
            clean !in englishTokensInMain
        }

        if (phoneticWords.size == characterSlots.size) {
            return characterSlots.mapIndexed { index, slot ->
                LyricWord(
                    text = phoneticWords[index].text,
                    startMs = slot.startMs,
                    endMs = slot.endMs
                )
            }
        }

        val used = BooleanArray(characterSlots.size)
        var lastSlotIndex = -1
        val mapped = phoneticWords.mapNotNull { pronunciation ->
            val midpoint = pronunciation.startMs +
                (pronunciation.endMs - pronunciation.startMs).coerceAtLeast(1L) / 2L
            val forwardCandidates = characterSlots.indices.filter { index ->
                !used[index] && index >= lastSlotIndex
            }
            val candidates = forwardCandidates.ifEmpty {
                characterSlots.indices.filterNot { used[it] }
            }
            val best = candidates.minWithOrNull(
                compareBy<Int> { index ->
                    if (ttmlRangesOverlap(characterSlots[index], pronunciation)) 0 else 1
                }.thenBy { index ->
                    abs(
                        characterSlots[index].startMs +
                            (characterSlots[index].endMs - characterSlots[index].startMs) / 2L - midpoint
                    )
                }.thenBy { index -> abs(characterSlots[index].startMs - pronunciation.startMs) }
            ) ?: return@mapNotNull null
            used[best] = true
            lastSlotIndex = best
            pronunciation.copy(
                startMs = characterSlots[best].startMs,
                endMs = characterSlots[best].endMs
            )
        }
        return mapped.takeIf { it.size == phoneticWords.size } ?: expandedWords
    }

    private fun ttmlRangesOverlap(first: LyricWord, second: LyricWord): Boolean =
        minOf(first.endMs, second.endMs) > maxOf(first.startMs, second.startMs)

    private fun String.takeUsefulSecondaryText(): String? =
        cleanLyricSecondaryText().takeIf { !it.isIgnorableLyricText() }

    private fun String.splitAppleTranslation(): Pair<String?, String?> {
        val text = cleanLyricSecondaryText()
        if (!text.endsWith('）')) return text.takeUsefulSecondaryText() to null
        val start = text.lastIndexOf('（')
        if (start < 0) return text.takeUsefulSecondaryText() to null
        val main = text.substring(0, start).takeUsefulSecondaryText()
        val bg = text.substring(start + 1, text.length - 1).takeUsefulSecondaryText()
        return main to bg
    }

    private fun String.removeBackgroundParentheses(): String =
        cleanLyricText()
            .replace(Regex("""^[（(]+\s*"""), "")
            .replace(Regex("""\s*[）)]+$"""), "")
            .replace(Regex("""(?<=\s)[（(]+"""), "")
            .replace(Regex("""[）)]+(?=\s|$)"""), "")
            .cleanLyricText()

    private fun List<LyricWord>.toTtmlDisplayWords(
        lineText: String,
        lineStart: Long,
        lineEnd: Long?,
        forceLineTiming: Boolean
    ): List<LyricWord> {
        if (lineText.isBlank()) return emptyList()
        if (forceLineTiming) return emptyList()
        val displayWords = toDisplayWords(lineText).moveTrailingSpacesToFollowingWord()
        val onlyWord = displayWords.singleOrNull() ?: return displayWords
        val sameText = onlyWord.text.cleanLyricText() == lineText.cleanLyricText()
        val sameStart = abs(onlyWord.startMs - lineStart) <= 25L
        val sameEnd = lineEnd == null || abs(onlyWord.endMs - lineEnd) <= 25L
        return if (sameText && sameStart && sameEnd) emptyList() else displayWords
    }

    private fun List<LyricWord>.moveTrailingSpacesToFollowingWord(): List<LyricWord> {
        var pendingSpace = ""
        return map { word ->
            val textWithoutTrailingSpace = word.text.trimEnd(Char::isWhitespace)
            val trailingSpace = word.text.substring(textWithoutTrailingSpace.length)
            val adjusted = word.copy(text = pendingSpace + textWithoutTrailingSpace)
            pendingSpace = trailingSpace
            adjusted
        }
    }
}
