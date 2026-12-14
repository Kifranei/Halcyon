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
import com.ella.music.data.parser.EllaLyricsParser
import com.ella.music.data.parser.LrcParser
import com.ella.music.data.parser.cleanLyricSecondaryText
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.estimateDuration
import com.ella.music.data.parser.excludesPronunciationInference
import com.ella.music.data.parser.hasCjk
import com.ella.music.data.parser.hasMultipleSingableUnits
import com.ella.music.data.parser.isIgnorableLyricText
import com.ella.music.data.parser.isKanjiOrHangul
import com.ella.music.data.parser.isMusicSymbolOnly
import com.ella.music.data.parser.joinLatinLyricUnits
import com.ella.music.data.parser.joinLyricText
import com.ella.music.data.parser.looksLikeCjkReading
import com.ella.music.data.parser.stripWholeLineOnlyWordTiming
import com.ella.music.data.parser.toDisplayWords
import com.ella.music.data.parser.usesOnlyRomanizationLetters
import kotlin.math.abs

/**
 * Unidirectional, read-only projection from [LyricDocument] to the legacy [LrcParser.LrcResult]
 * playback model.
 *
 * Never mutates [LyricDocument]. All display-only transformations (single pronunciation slot,
 * single background slot, LRC/ELRC companion merging, symbol filtering, header-tag filtering,
 * agent side assignment, Latin spacing heuristics, duration estimation, `-fileOffsetMs` shifting)
 * live strictly here and never feed back into any writer.
 */
internal object LegacyLyricsProjection {

    private val unknownTtmlAgentIdPattern = Regex("""v\d+|agent\d+""", RegexOption.IGNORE_CASE)

    fun toLegacyResult(
        document: LyricDocument,
        ignoreHeaderTags: Boolean = false
    ): LrcParser.LrcResult? {
        return when (document.sourceFormat) {
            LyricFormat.TTML -> projectTtml(document)
            LyricFormat.LRC, LyricFormat.ELRC -> projectLrc(document, ignoreHeaderTags)
            else -> projectGeneric(document)
        }
    }

    private data class SelectedPronunciation(
        val text: String?,
        val words: List<LyricWord>
    )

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

            val selectedPron = selectTtmlPronunciation(
                primary = primary,
                rubyPronunciationWords = rubyPronunciationWords,
                displayWords = displayWords,
                sourceWords = words,
                displayText = displayText,
                lineStart = start,
                lineEnd = lineEnd
            )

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
                pronunciation = selectedPron.text?.takeUsefulSecondaryText(),
                pronunciationWords = if (selectedPron.words.any { it.endMs > it.startMs }) {
                    selectedPron.words
                } else {
                    selectedPron.words.toDisplayWords(selectedPron.text.orEmpty())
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

    /**
     * Selects ONE pronunciation track so `pronunciation` text and `pronunciationWords` always
     * come from the same track and never mix readings across distinct tracks (e.g., kana text
     * with romaji timed words).
     */
    private fun selectTtmlPronunciation(
        primary: Vocal?,
        rubyPronunciationWords: List<LyricWord>,
        displayWords: List<LyricWord>,
        sourceWords: List<LyricWord>,
        displayText: String,
        lineStart: Long,
        lineEnd: Long?
    ): SelectedPronunciation {
        val inlineTranslit = primary?.transliterations?.firstOrNull { it.origin == CompanionOrigin.INLINE }
        val headerTranslit = primary?.transliterations?.firstOrNull { it.origin == CompanionOrigin.HEADER }
        val onlineTranslit = primary?.transliterations?.firstOrNull { it.origin == CompanionOrigin.ONLINE }

        val inlineText = inlineTranslit?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
        val inlineWords = inlineTranslit?.toTimedPronunciationWords(lineEnd).orEmpty()

        val headerText = headerTranslit?.fullText()
            ?.removeBackgroundParentheses()
            ?.cleanLyricSecondaryText()
            ?.takeUsefulSecondaryText()
        val headerWords = headerTranslit?.toHeaderPronunciationWords().orEmpty()

        val onlineText = onlineTranslit?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
        val onlineWords = onlineTranslit?.toTimedPronunciationWords(lineEnd).orEmpty()

        // If header and inline carry the exact same reading text and only header has timing, prefer header.
        if (inlineText != null && headerText != null && inlineText == headerText && inlineWords.isEmpty() && headerWords.isNotEmpty()) {
            val aligned = headerWords.alignPronunciationWords(displayWords, sourceWords, displayText, lineStart, lineEnd)
            return SelectedPronunciation(headerText, aligned)
        }

        if (inlineText != null || inlineWords.isNotEmpty()) {
            val aligned = if (inlineWords.isNotEmpty()) {
                inlineWords.alignPronunciationWords(displayWords, sourceWords, displayText, lineStart, lineEnd)
            } else {
                emptyList()
            }
            val text = inlineText ?: aligned.joinLyricText().takeIf { it.isNotBlank() }
            return SelectedPronunciation(text, aligned)
        }

        if (headerText != null || headerWords.isNotEmpty()) {
            val aligned = if (headerWords.isNotEmpty()) {
                headerWords.alignPronunciationWords(displayWords, sourceWords, displayText, lineStart, lineEnd)
            } else {
                emptyList()
            }
            val text = headerText ?: aligned.joinLyricText().takeIf { it.isNotBlank() }
            return SelectedPronunciation(text, aligned)
        }

        if (rubyPronunciationWords.isNotEmpty()) {
            return SelectedPronunciation(
                text = rubyPronunciationWords.joinLyricText().takeIf { it.isNotBlank() },
                words = rubyPronunciationWords
            )
        }

        if (onlineText != null || onlineWords.isNotEmpty()) {
            val text = onlineText ?: onlineWords.joinLyricText().takeIf { it.isNotBlank() }
            return SelectedPronunciation(text, onlineWords)
        }

        return SelectedPronunciation(null, emptyList())
    }

    /**
     * Projects structured LRC / ELRC [LyricDocument] to legacy [LrcParser.LrcResult],
     * applying playback-only heuristics: header-tag filtering, symbol-only filtering,
     * word-timing display spacing, duration estimation, same-timestamp companion merging,
     * background line attachment, whole-line word-timing stripping, and `-fileOffsetMs` shift.
     */
    private fun projectLrc(
        document: LyricDocument,
        ignoreHeaderTags: Boolean
    ): LrcParser.LrcResult? {
        val rawLines = mutableListOf<LyricLine>()

        document.lines.forEach { line ->
            val primary = line.primary
            val firstBg = line.backgrounds.firstOrNull()
            val lineStart = line.effectiveStartMs() ?: return@forEach
            val lineEnd = line.endMs ?: primary?.endMs

            val projectedBg = firstBg?.let { bg ->
                val bgStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: lineStart
                val bgEnd = bg.endMs ?: bg.units.mapNotNull { it.endMs }.maxOrNull() ?: lineEnd
                val bgWords = extractLrcDisplayWords(bg, bgEnd)
                val bgText = if (bgWords.isNotEmpty()) bgWords.joinLyricText() else bg.fullText().cleanLyricText()
                if (bgText.isIgnorableLyricText()) {
                    null
                } else {
                    val hasBgWordTiming = bgWords.size > 1 ||
                        (bgWords.size == 1 && bg.hasExplicitWordTiming() && !bgText.hasMultipleSingableUnits())
                    ProjectedBg(
                        text = bgText,
                        words = if (hasBgWordTiming) bgWords.toDisplayWords(bgText) else emptyList(),
                        translation = bg.translations.firstOrNull()?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText(),
                        startMs = bgWords.firstOrNull()?.startMs ?: bgStart,
                        endMs = bgWords.lastOrNull()?.endMs ?: bgEnd
                    )
                }
            }

            if (primary != null) {
                val rawPrimaryText = primary.fullText()
                if (ignoreHeaderTags && EllaLyricsParser.isHeaderTagLine(rawPrimaryText)) {
                    if (projectedBg != null) {
                        rawLines += LyricLine(
                            timeMs = projectedBg.startMs ?: lineStart,
                            text = "",
                            backgroundText = projectedBg.text,
                            backgroundWords = projectedBg.words,
                            backgroundStartMs = projectedBg.startMs ?: lineStart,
                            backgroundEndMs = projectedBg.endMs,
                            backgroundTranslation = projectedBg.translation,
                            agent = firstBg?.agentIds?.firstOrNull(),
                            endMs = projectedBg.endMs
                        )
                    }
                    return@forEach
                }

                val words = extractLrcDisplayWords(primary, lineEnd)
                val text = if (words.isNotEmpty()) words.joinLyricText() else rawPrimaryText.cleanLyricText()

                if (text.isIgnorableLyricText()) {
                    if (projectedBg != null) {
                        rawLines += LyricLine(
                            timeMs = projectedBg.startMs ?: lineStart,
                            text = "",
                            backgroundText = projectedBg.text,
                            backgroundWords = projectedBg.words,
                            backgroundStartMs = projectedBg.startMs ?: lineStart,
                            backgroundEndMs = projectedBg.endMs,
                            backgroundTranslation = projectedBg.translation,
                            agent = primary.agentIds.firstOrNull() ?: firstBg?.agentIds?.firstOrNull(),
                            endMs = projectedBg.endMs
                        )
                    }
                    return@forEach
                }

                val hasWordTiming = words.size > 1 ||
                    (words.size == 1 && primary.hasExplicitWordTiming() && !text.hasMultipleSingableUnits())
                val primaryTranslation = primary.translations
                    .mapNotNull { it.fullText().cleanLyricSecondaryText().takeUsefulSecondaryText() }
                    .distinct()
                    .joinToString("\n")
                    .takeIf { it.isNotBlank() }

                val selectedPron = selectSingleGenericPronunciation(primary, lineEnd)

                rawLines += LyricLine(
                    timeMs = lineStart,
                    text = text,
                    words = if (hasWordTiming) words.toDisplayWords(text) else emptyList(),
                    hasExplicitWordTiming = hasWordTiming,
                    translation = primaryTranslation,
                    pronunciation = selectedPron.text,
                    pronunciationWords = selectedPron.words,
                    agent = primary.agentIds.firstOrNull(),
                    backgroundText = projectedBg?.text,
                    backgroundWords = projectedBg?.words.orEmpty(),
                    backgroundStartMs = projectedBg?.startMs,
                    backgroundEndMs = projectedBg?.endMs,
                    backgroundTranslation = projectedBg?.translation,
                    isTtml = false,
                    endMs = lineEnd ?: words.lastOrNull()?.endMs
                )
            } else if (projectedBg != null) {
                rawLines += LyricLine(
                    timeMs = projectedBg.startMs ?: lineStart,
                    text = "",
                    backgroundText = projectedBg.text,
                    backgroundWords = projectedBg.words,
                    backgroundStartMs = projectedBg.startMs ?: lineStart,
                    backgroundEndMs = projectedBg.endMs,
                    backgroundTranslation = projectedBg.translation,
                    agent = firstBg?.agentIds?.firstOrNull(),
                    isTtml = false,
                    endMs = projectedBg.endMs
                )
            }
        }

        if (rawLines.isEmpty()) return null

        val projected = mergeCompanionLines(rawLines)
            .stripWholeLineOnlyWordTiming()
            .shiftedBy(-document.fileOffsetMs)

        if (projected.isEmpty()) return null

        return LrcParser.LrcResult(
            lyrics = projected,
            title = document.metadata.title,
            artist = document.metadata.artist,
            album = document.metadata.album,
            offset = document.fileOffsetMs
        )
    }

    private fun extractLrcDisplayWords(vocal: Vocal, fallbackEnd: Long?): List<LyricWord> {
        if (!vocal.hasExplicitWordTiming()) return emptyList()
        val result = mutableListOf<LyricWord>()
        var pendingLeadingSpace = false
        vocal.units.forEachIndexed { idx, unit ->
            if (unit.isLineBreak) return@forEachIndexed
            if (unit.text.isBlank()) {
                if (unit.text.any(Char::isWhitespace)) {
                    pendingLeadingSpace = true
                }
                return@forEachIndexed
            }
            val start = unit.startMs ?: return@forEachIndexed
            var text = unit.text
            if (pendingLeadingSpace && text.firstOrNull()?.isWhitespace() != true) {
                text = " $text"
            }
            pendingLeadingSpace = false
            val end = unit.endMs
                ?: vocal.units.getOrNull(idx + 1)?.startMs
                ?: fallbackEnd?.takeIf { it > start }
                ?: (start + estimateDuration(text))
            result += LyricWord(
                text = text,
                startMs = start,
                endMs = end.coerceAtLeast(start + 1L)
            )
        }
        return result
    }

    private fun selectSingleGenericPronunciation(
        primary: Vocal,
        fallbackEnd: Long?
    ): SelectedPronunciation {
        val track = primary.transliterations.firstOrNull { track ->
            track.fullText().cleanLyricSecondaryText().takeUsefulSecondaryText() != null || track.hasTimedParts()
        } ?: return SelectedPronunciation(null, emptyList())
        val words = track.toTimedPronunciationWords(fallbackEnd)
        val text = track.fullText().cleanLyricSecondaryText().takeUsefulSecondaryText()
            ?: words.joinLyricText().takeIf { it.isNotBlank() }
        return SelectedPronunciation(text, words)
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

            val selectedPron = primary?.let { selectSingleGenericPronunciation(it, line.endMs ?: it.endMs) }
                ?: SelectedPronunciation(null, emptyList())

            LyricLine(
                timeMs = start,
                text = text,
                words = words,
                translation = primary?.translations?.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() },
                pronunciation = selectedPron.text,
                pronunciationWords = selectedPron.words,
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

    // ---- LRC/ELRC playback companion merging & background attachment heuristics ----

    private fun mergeCompanionLines(lines: List<LyricLine>): List<LyricLine> {
        val timestampGroups = lines
            .sortedBy { it.timeMs }
            .groupBy { it.timeMs }
            .values
        val orderedPairsAreTranslations = timestampGroups.all { it.size <= 2 }
        val merged = timestampGroups
            .flatMap { group ->
                if (group.size == 1) return@flatMap listOf(group.first())
                // Two independently timed vocal rows must not become a translation pair.
                if (group.count { it.hasExplicitWordTiming && it.text.isUsefulMainText() } > 1 &&
                    group.none { it.text.isLikelyWholeLinePronunciation(group.first().text) && it !== group.first() }) {
                    return@flatMap group
                }
                if (group.shouldKeepIndependentDuetLines()) {
                    return@flatMap group.sortedBy { it.agentSortOrder() }
                }
                val pairHasPronunciation = group.any { it.text.isKanaPronunciationLine() } ||
                    group.any { candidate ->
                        group.any { other ->
                            other !== candidate && candidate.text.isLikelyWholeLinePronunciation(other.text)
                        }
                    }
                if (orderedPairsAreTranslations && group.size == 2 && !pairHasPronunciation && group.none { it.hasExplicitWordTiming }) {
                    val primary = group[0]
                    val companionText = group[1].text.cleanLyricText().takeIf {
                        it.isUsefulMainText() && it != primary.text.cleanLyricText()
                    }
                    return@flatMap listOf(
                        primary.copy(
                            translation = primary.translation.mergeLyricCompanionText(companionText),
                            endMs = listOfNotNull(primary.endMs, group[1].endMs).maxOrNull()
                        )
                    )
                }
                val cjkCandidates = group.filter {
                    it.text.cleanLyricText().hasCjk() && it.text.isUsefulMainText()
                }
                val latinPronunciationCandidate = group.firstOrNull {
                    it.text.isLatinPronunciationLine()
                }
                val hasTwoLineLatinPronunciation = group.size == 2 &&
                    cjkCandidates.firstOrNull()?.let { primaryCandidate ->
                        latinPronunciationCandidate != null &&
                            latinPronunciationCandidate !== primaryCandidate &&
                            latinPronunciationCandidate.text.isLikelyWholeLinePronunciation(
                                primaryCandidate.text
                            )
                    } == true
                val hasPronunciationCompanion = group.any { it.text.isKanaPronunciationLine() } ||
                    (group.size >= 3 && latinPronunciationCandidate != null) ||
                    hasTwoLineLatinPronunciation
                val primary = if (hasPronunciationCompanion) {
                    group.firstOrNull { it.text.cleanLyricText().hasCjk() && it.text.isUsefulMainText() }
                } else {
                    if (cjkCandidates.size >= 2) {
                        cjkCandidates.firstOrNull {
                            val t = it.text.cleanLyricText()
                            t.hasJapaneseKana() && !EllaLyricsParser.isLyricExtraInfoLine(t)
                        } ?: cjkCandidates.firstOrNull { it.text.cleanLyricText().hasJapaneseKana() }
                    } else null
                }
                    ?: group.firstOrNull { it.words.size > 1 && it.text.isUsefulMainText() }
                    ?: group.firstOrNull { it.text.isUsefulMainText() }
                    ?: group.first()
                val primaryText = primary.text.cleanLyricText()
                val pronunciation = group
                    .takeIf { primaryText.hasCjk() }
                    ?.firstOrNull { it !== primary && it.text.isKanaPronunciationLine() }
                    ?: group
                        .takeIf {
                            primaryText.hasCjk() &&
                                (group.size >= 3 || hasTwoLineLatinPronunciation)
                        }
                        ?.firstOrNull {
                            it !== primary && it.text.isLatinPronunciationLine()
                        }
                val translationCandidates = group
                    .asSequence()
                    .filter { it !== primary && it !== pronunciation }
                    .map { it.text.cleanLyricText() }
                    .filter { it.isUsefulMainText() && it != primaryText }
                    .toList()
                val preferredTranslation = translationCandidates
                    .firstOrNull { primaryText.hasCjk() && it.hasCjk() }
                    ?: translationCandidates.firstOrNull()
                val translation = (listOfNotNull(preferredTranslation) + translationCandidates)
                    .distinct()
                    .joinToString("\n")
                    .takeIf { it.isNotBlank() }
                val bgCandidate = group.firstOrNull { it !== primary && !it.backgroundText.isNullOrBlank() }
                listOf(
                    primary.copy(
                        translation = primary.translation.mergeLyricCompanionText(translation),
                        pronunciation = primary.pronunciation ?: pronunciation?.text?.cleanLyricText(),
                        pronunciationWords = if (primary.pronunciation != null) {
                            primary.pronunciationWords
                        } else {
                            pronunciation?.words.orEmpty()
                        },
                        backgroundText = primary.backgroundText ?: bgCandidate?.backgroundText,
                        backgroundWords = primary.backgroundWords.ifEmpty { bgCandidate?.backgroundWords.orEmpty() },
                        backgroundStartMs = primary.backgroundStartMs ?: bgCandidate?.backgroundStartMs ?: bgCandidate?.backgroundWords?.firstOrNull()?.startMs ?: bgCandidate?.words?.firstOrNull()?.startMs ?: bgCandidate?.timeMs,
                        backgroundEndMs = primary.backgroundEndMs ?: bgCandidate?.backgroundEndMs ?: bgCandidate?.backgroundWords?.lastOrNull()?.endMs ?: bgCandidate?.words?.lastOrNull()?.endMs ?: bgCandidate?.endMs,
                        backgroundTranslation = primary.backgroundTranslation ?: bgCandidate?.backgroundTranslation,
                        endMs = listOfNotNull(primary.endMs, bgCandidate?.endMs, group.mapNotNull { it.endMs }.maxOrNull()).maxOrNull()
                    )
                )
            }
        return attachBackgroundLines(merged)
    }

    private fun attachBackgroundLines(lines: List<LyricLine>): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        lines.sortedBy { it.timeMs }.forEach { line ->
            if (line.text.isBlank() && !line.backgroundText.isNullOrBlank()) {
                val targetIndex = result.indexOfLast { target ->
                    target.text.isNotBlank() && target.backgroundText.isNullOrBlank() && (
                        abs(target.timeMs - line.timeMs) <= 1500L ||
                            (line.timeMs >= target.timeMs && line.timeMs <= (target.endMs ?: (target.timeMs + 4000L)))
                        )
                }
                if (targetIndex >= 0) {
                    val target = result[targetIndex]
                    result[targetIndex] = target.copy(
                        backgroundText = target.backgroundText ?: line.backgroundText,
                        backgroundWords = target.backgroundWords.ifEmpty { line.backgroundWords },
                        backgroundTranslation = target.backgroundTranslation
                            ?: line.backgroundTranslation
                            ?: line.backgroundText.takeIf {
                                !target.backgroundText.isNullOrBlank() && it != target.backgroundText
                            },
                        backgroundStartMs = target.backgroundStartMs ?: line.backgroundStartMs ?: line.timeMs,
                        backgroundEndMs = target.backgroundEndMs ?: line.backgroundEndMs ?: line.endMs,
                        endMs = listOfNotNull(target.endMs, line.endMs).maxOrNull()
                    )
                } else {
                    result += line
                }
            } else {
                result += line
            }
        }
        return result
    }

    private fun List<LyricLine>.shouldKeepIndependentDuetLines(): Boolean =
        mapNotNull { line ->
            line.agent
                ?.trim()
                ?.takeIf { it.isNotBlank() && line.text.isUsefulMainText() }
        }.distinct().size >= 2

    private fun LyricLine.agentSortOrder(): Int =
        when (agent?.trim()?.lowercase()) {
            "v1" -> 0
            "v2" -> 1
            else -> 2
        }

    private fun String?.mergeLyricCompanionText(text: String?): String? =
        listOfNotNull(this?.takeIf { it.isNotBlank() }, text?.takeIf { it.isNotBlank() })
            .distinct()
            .joinToString("\n")
            .takeIf { it.isNotBlank() }

    private fun String.isUsefulMainText(): Boolean = isNotBlank() && !isMusicSymbolOnly()

    private fun String.hasJapaneseKana(): Boolean =
        any {
            val block = Character.UnicodeBlock.of(it)
            block == Character.UnicodeBlock.HIRAGANA || block == Character.UnicodeBlock.KATAKANA
        }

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

    private fun String.isLikelyWholeLinePronunciation(primaryText: String): Boolean {
        val text = cleanLyricText()
        if (!isLatinPronunciationLine()) return false
        val words = text.split(Regex("\\s+")).filter(String::isNotBlank)
        if (words.size < 2) return false
        val normalized = text.lowercase()
        val obviousEnglishWords = setOf(
            "a", "an", "and", "are", "can", "for", "from", "i", "in", "is", "it",
            "me", "my", "not", "of", "on", "that", "the", "this", "to", "we", "what",
            "when", "will", "with", "you", "your"
        )
        if (words.any { it.lowercase() in obviousEnglishWords }) return false
        if (primaryText.hasJapaneseKana()) return true
        if (!text.looksLikeCjkReading()) return false
        val hasToneMark = text.any { it in "āēīōūǖáéíóúǎěǐǒǔàèìòùǜ" }
        return hasToneMark || (
            text == normalized &&
                words.all { word -> word.count(Char::isLetter) in 1..8 }
            )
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

    // ---- TTML helper projections ----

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
