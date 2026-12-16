package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.earliestStartMs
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
            LyricFormat.TTML -> projectTtml(document, ignoreHeaderTags)
            LyricFormat.LRC, LyricFormat.ELRC -> projectLrc(document, ignoreHeaderTags)
            else -> projectGeneric(document, ignoreHeaderTags)
        }
    }

    /**
     * Playback projection for non-TTML formats that preserves all playable background vocals
     * (0 = primary only, 1 = combined with primary, >=2 = primary + all backgrounds as
     * independent display lines, stably sorted by earliestStartMs).
     */
    fun toPlaybackLines(
        document: LyricDocument,
        ignoreHeaderTags: Boolean = false
    ): List<LyricLine> {
        return when (document.sourceFormat) {
            LyricFormat.TTML -> projectTtml(document, ignoreHeaderTags)?.lyrics.orEmpty()
            LyricFormat.LRC, LyricFormat.ELRC -> projectLrc(
                document = document,
                ignoreHeaderTags = ignoreHeaderTags,
                preserveAllBackgrounds = true
            )?.lyrics.orEmpty()
            else -> projectGeneric(
                document = document,
                ignoreHeaderTags = ignoreHeaderTags,
                preserveAllBackgrounds = true
            )?.lyrics.orEmpty()
        }
    }

    private data class SelectedPronunciation(
        val text: String?,
        val words: List<LyricWord>
    )

    private fun projectTtml(
        document: LyricDocument,
        ignoreHeaderTags: Boolean
    ): LrcParser.LrcResult? {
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

            val preserveLineSpace = document.xmlSpacePreserve || line.xmlSpacePreserve
            val selectedBgPair = line.backgrounds.firstNotNullOfOrNull { bgVocal ->
                projectTtmlBackground(bgVocal, lineEnd, headerTranslationRaw, preserveLineSpace)?.let { bgVocal to it }
            }
            val selectedBg = selectedBgPair?.first
            val bg = selectedBgPair?.second

            val start = line.startMs
                ?: primary?.startMs
                ?: words.minOfOrNull { it.startMs }
                // A timed background must not supply a missing lead-vocal start.
                ?: bg?.startMs?.takeIf { collectedText.isIgnorableLyricText() }
                ?: return@mapNotNull null

            val text = if (
                collectedText.isNotBlank() &&
                !preserveLineSpace &&
                !collectedText.contains(' ') &&
                !collectedText.hasCjk() &&
                words.size > 1
            ) {
                words.joinLatinLyricUnits()
            } else {
                collectedText
            }
            val displayText = text.takeUnless {
                it.isIgnorableLyricText() || (ignoreHeaderTags && EllaLyricsParser.isHeaderTagLine(it))
            }.orEmpty()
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
                .ifEmpty { selectedBg?.agentIds.orEmpty() }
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
    private data class ProjectedLrcEntry(
        val line: LyricLine,
        val sourceHasExplicitWordTiming: Boolean
    )

    private fun projectLrc(
        document: LyricDocument,
        ignoreHeaderTags: Boolean,
        preserveAllBackgrounds: Boolean = false
    ): LrcParser.LrcResult? {
        val rawEntries = mutableListOf<ProjectedLrcEntry>()

        fun buildStandaloneLrcBackgroundEntry(
            sourceLineId: String,
            bgVocal: Vocal,
            projectedBg: ProjectedBg,
            fallbackStart: Long,
            fallbackAgent: String? = null
        ): ProjectedLrcEntry {
            val bgStart = projectedBg.startMs ?: fallbackStart
            val bgModel = LyricBackgroundVocal(
                text = projectedBg.text,
                words = projectedBg.words,
                translation = projectedBg.translation,
                startMs = bgStart,
                endMs = projectedBg.endMs,
                vocalId = bgVocal.id
            )
            return ProjectedLrcEntry(
                line = LyricLine(
                    timeMs = bgStart,
                    text = "",
                    backgroundText = projectedBg.text,
                    backgroundWords = projectedBg.words,
                    backgroundStartMs = bgStart,
                    backgroundEndMs = projectedBg.endMs,
                    backgroundTranslation = projectedBg.translation,
                    agent = fallbackAgent ?: bgVocal.agentIds.firstOrNull(),
                    isTtml = false,
                    endMs = projectedBg.endMs,
                    sourceLineId = sourceLineId,
                    vocalId = bgVocal.id,
                    backgroundVocal = bgModel
                ),
                sourceHasExplicitWordTiming = false
            )
        }

        document.lines.forEach { line ->
            val primary = line.primary
            val lineStart = line.effectiveStartMs() ?: return@forEach
            val lineEnd = line.endMs ?: primary?.endMs

            val playableBgs = extractPlayableLrcBackgrounds(line.backgrounds, lineStart, lineEnd)
            val backgroundsToEmit = if (preserveAllBackgrounds) playableBgs else playableBgs.take(1)

            if (primary != null) {
                val rawPrimaryText = primary.fullText()
                val cleanedPrimaryText = rawPrimaryText.cleanLyricText()
                if (ignoreHeaderTags && EllaLyricsParser.isHeaderTagLine(cleanedPrimaryText)) {
                    backgroundsToEmit.forEach { (bgVocal, projectedBg) ->
                        rawEntries += buildStandaloneLrcBackgroundEntry(
                            sourceLineId = line.id,
                            bgVocal = bgVocal,
                            projectedBg = projectedBg,
                            fallbackStart = lineStart
                        )
                    }
                    return@forEach
                }

                val words = extractLrcDisplayWords(primary, lineEnd)
                val text = if (words.isNotEmpty()) words.joinLyricText() else cleanedPrimaryText

                if (text.isIgnorableLyricText()) {
                    backgroundsToEmit.forEach { (bgVocal, projectedBg) ->
                        rawEntries += buildStandaloneLrcBackgroundEntry(
                            sourceLineId = line.id,
                            bgVocal = bgVocal,
                            projectedBg = projectedBg,
                            fallbackStart = lineStart,
                            fallbackAgent = primary.agentIds.firstOrNull()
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

                val splitMultiBackgrounds = preserveAllBackgrounds && playableBgs.size >= 2
                val attachedBgPair = if (splitMultiBackgrounds) null else playableBgs.firstOrNull()
                val attachedBgVocal = attachedBgPair?.first
                val attachedBg = attachedBgPair?.second
                val attachedBgStart = attachedBg?.startMs
                val attachedBgBeforePrimary = attachedBgStart != null && attachedBgStart < lineStart
                val attachedBgModel = attachedBg?.let { bg ->
                    LyricBackgroundVocal(
                        text = bg.text,
                        words = bg.words,
                        translation = bg.translation,
                        startMs = bg.startMs ?: lineStart,
                        endMs = bg.endMs,
                        vocalId = attachedBgVocal?.id
                    )
                }

                rawEntries += ProjectedLrcEntry(
                    line = LyricLine(
                        timeMs = lineStart,
                        text = text,
                        words = if (hasWordTiming) words.toDisplayWords(text) else emptyList(),
                        hasExplicitWordTiming = hasWordTiming,
                        translation = primaryTranslation,
                        pronunciation = selectedPron.text,
                        pronunciationWords = selectedPron.words,
                        agent = primary.agentIds.firstOrNull(),
                        backgroundText = attachedBg?.text,
                        backgroundWords = attachedBg?.words.orEmpty(),
                        backgroundStartMs = attachedBg?.startMs,
                        backgroundEndMs = attachedBg?.endMs,
                        backgroundTranslation = attachedBg?.translation,
                        isTtml = false,
                        endMs = lineEnd ?: words.lastOrNull()?.endMs,
                        sourceLineId = line.id,
                        vocalId = primary.id,
                        backgroundBeforePrimary = attachedBgBeforePrimary,
                        backgroundVocal = attachedBgModel
                    ),
                    sourceHasExplicitWordTiming = primary.hasExplicitWordTiming()
                )

                if (splitMultiBackgrounds) {
                    playableBgs.forEach { (bgVocal, projectedBg) ->
                        rawEntries += buildStandaloneLrcBackgroundEntry(
                            sourceLineId = line.id,
                            bgVocal = bgVocal,
                            projectedBg = projectedBg,
                            fallbackStart = lineStart
                        )
                    }
                }
            } else if (backgroundsToEmit.isNotEmpty()) {
                backgroundsToEmit.forEach { (bgVocal, projectedBg) ->
                    rawEntries += buildStandaloneLrcBackgroundEntry(
                        sourceLineId = line.id,
                        bgVocal = bgVocal,
                        projectedBg = projectedBg,
                        fallbackStart = lineStart
                    )
                }
            }
        }

        if (rawEntries.isEmpty()) return null

        val projected = mergeCompanionLines(rawEntries)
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

    private fun extractPlayableLrcBackgrounds(
        backgrounds: List<Vocal>,
        lineStart: Long,
        lineEnd: Long?
    ): List<Pair<Vocal, ProjectedBg>> {
        val result = mutableListOf<Pair<Vocal, ProjectedBg>>()
        backgrounds.forEach { bg ->
            if (!bg.hasPlayableBackgroundText()) return@forEach
            val bgStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: lineStart
            val bgEnd = bg.endMs ?: bg.units.mapNotNull { it.endMs }.maxOrNull() ?: lineEnd
            val bgWords = extractLrcDisplayWords(bg, bgEnd)
            val bgText = if (bgWords.isNotEmpty()) bgWords.joinLyricText() else bg.fullText().cleanLyricText()
            if (!bgText.isIgnorableLyricText()) {
                val hasBgWordTiming = bgWords.size > 1 ||
                    (bgWords.size == 1 && bg.hasExplicitWordTiming() && !bgText.hasMultipleSingableUnits())
                result += bg to ProjectedBg(
                    text = bgText,
                    words = if (hasBgWordTiming) bgWords.toDisplayWords(bgText) else emptyList(),
                    translation = bg.translations.firstOrNull()?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText(),
                    startMs = bgWords.firstOrNull()?.startMs ?: bgStart,
                    endMs = bgWords.lastOrNull()?.endMs ?: bgEnd
                )
            }
        }
        return result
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

    private fun projectGeneric(
        document: LyricDocument,
        ignoreHeaderTags: Boolean,
        preserveAllBackgrounds: Boolean = false
    ): LrcParser.LrcResult? {
        val lines = mutableListOf<LyricLine>()

        fun extractGenericBgWords(bg: Vocal, lineEnd: Long?): List<LyricWord> =
            bg.units
                .filter { it.hasExplicitTiming && it.startMs != null && it.text.isNotEmpty() }
                .map { u ->
                    val uStart = u.startMs!!
                    val uEnd = u.endMs ?: bg.endMs ?: lineEnd ?: (uStart + estimateDuration(u.text))
                    LyricWord(u.text, uStart, uEnd)
                }

        fun buildGenericStandaloneBg(sourceLineId: String, bg: Vocal, fallbackStart: Long, lineEnd: Long?): LyricLine {
            val bgWords = extractGenericBgWords(bg, lineEnd)
            val bgStart = bg.startMs ?: bgWords.minOfOrNull { it.startMs } ?: fallbackStart
            val bgEnd = bg.endMs ?: bgWords.maxOfOrNull { it.endMs } ?: lineEnd
            val bgText = bg.fullText().takeIf { it.isNotBlank() }.orEmpty()
            val bgTranslation = bg.translations.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() }
            return LyricLine(
                timeMs = bgStart,
                text = "",
                agent = bg.agentIds.firstOrNull(),
                backgroundText = bgText,
                backgroundWords = bgWords,
                backgroundTranslation = bgTranslation,
                backgroundStartMs = bgStart,
                backgroundEndMs = bgEnd,
                isTtml = false,
                endMs = bgEnd,
                sourceLineId = sourceLineId,
                vocalId = bg.id,
                backgroundVocal = LyricBackgroundVocal(
                    text = bgText,
                    words = bgWords,
                    translation = bgTranslation,
                    startMs = bgStart,
                    endMs = bgEnd,
                    vocalId = bg.id
                )
            )
        }

        document.lines.forEach { line ->
            val start = line.effectiveStartMs() ?: return@forEach
            val primary = line.primary
            val rawText = primary?.fullText().orEmpty()
            val playablePrimary = primary?.hasPlayablePrimaryText(ignoreHeaderTags) == true
            val text = if (playablePrimary) rawText else ""
            val playableBgs = line.backgrounds.filter { it.hasPlayableBackgroundText() }
            if (text.isBlank() && playableBgs.isEmpty()) return@forEach

            if (text.isBlank()) {
                val bgsToEmit = if (preserveAllBackgrounds) playableBgs else playableBgs.take(1)
                bgsToEmit.forEach { bg ->
                    lines += buildGenericStandaloneBg(line.id, bg, start, line.endMs)
                }
                return@forEach
            }

            val words = primary!!.units
                .filter { it.hasExplicitTiming && it.startMs != null && it.text.isNotEmpty() }
                .map { u ->
                    val uStart = u.startMs!!
                    val uEnd = u.endMs ?: line.endMs ?: (uStart + estimateDuration(u.text))
                    LyricWord(u.text, uStart, uEnd)
                }

            val selectedPron = selectSingleGenericPronunciation(primary, line.endMs ?: primary.endMs)
            val splitMultiBackgrounds = preserveAllBackgrounds && playableBgs.size >= 2
            val attachedBg = if (splitMultiBackgrounds) null else playableBgs.firstOrNull()
            val bgWords = attachedBg?.let { extractGenericBgWords(it, line.endMs) }.orEmpty()
            val bgText = attachedBg?.fullText()?.takeIf { it.isNotBlank() }
            val bgTranslation = attachedBg?.translations?.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() }
            val bgStart = attachedBg?.startMs ?: bgWords.minOfOrNull { it.startMs }
            val bgEnd = attachedBg?.endMs ?: bgWords.maxOfOrNull { it.endMs }

            lines += LyricLine(
                timeMs = start,
                text = text,
                words = words,
                translation = primary.translations.firstOrNull()?.fullText()?.takeIf { it.isNotBlank() },
                pronunciation = selectedPron.text,
                pronunciationWords = selectedPron.words,
                agent = primary.agentIds.firstOrNull() ?: attachedBg?.agentIds?.firstOrNull(),
                backgroundText = bgText,
                backgroundWords = bgWords,
                backgroundTranslation = bgTranslation,
                backgroundStartMs = bgStart,
                backgroundEndMs = bgEnd,
                isTtml = false,
                endMs = line.endMs ?: primary.endMs,
                sourceLineId = line.id,
                vocalId = primary.id,
                backgroundBeforePrimary = bgStart != null && bgStart < start,
                backgroundVocal = bgText?.let {
                    LyricBackgroundVocal(
                        text = it,
                        words = bgWords,
                        translation = bgTranslation,
                        startMs = bgStart ?: start,
                        endMs = bgEnd,
                        vocalId = attachedBg.id
                    )
                }
            )

            if (splitMultiBackgrounds) {
                playableBgs.forEach { bg ->
                    lines += buildGenericStandaloneBg(line.id, bg, start, line.endMs)
                }
            }
        }

        if (lines.isEmpty()) return null

        return LrcParser.LrcResult(
            lyrics = lines.sortedBy { it.earliestStartMs() }.shiftedBy(-document.fileOffsetMs),
            title = document.metadata.title,
            artist = document.metadata.artist,
            album = document.metadata.album,
            offset = document.fileOffsetMs
        )
    }

    // ---- LRC/ELRC playback companion merging & background attachment heuristics ----

    private fun mergeCompanionLines(entries: List<ProjectedLrcEntry>): List<LyricLine> {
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
        fallbackPrimaryHeaderTranslation: String?,
        preserveSpace: Boolean = false
    ): ProjectedBg? {
        if (!bg.hasPlayableBackgroundText()) return null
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

        val displayText = if (
            !preserveSpace &&
            cleanedWords.size > 1 &&
            text.isNotBlank() &&
            !text.hasCjk() &&
            !text.contains(' ')
        ) {
            cleanedWords.joinLatinLyricUnits()
        } else {
            text
        }
        if (displayText.isIgnorableLyricText()) return null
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
