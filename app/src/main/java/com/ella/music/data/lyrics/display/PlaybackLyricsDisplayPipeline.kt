package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricRubySegment
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.Song
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.shiftedBy
import com.ella.music.data.parser.LyricTextFilters
import com.ella.music.data.parser.cleanLyricSecondaryText
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.estimateDuration
import com.ella.music.data.parser.hasCjk
import com.ella.music.data.parser.hasMultipleSingableUnits
import com.ella.music.data.parser.isIgnorableLyricText
import com.ella.music.data.parser.joinLatinLyricUnits
import com.ella.music.data.parser.joinLyricText
import com.ella.music.data.parser.stripWholeLineOnlyWordTiming
import com.ella.music.data.parser.toDisplayWords
import com.ella.music.viewmodel.LyricBlacklistRule
import com.ella.music.viewmodel.filterBlacklistedLyricLines
import com.ella.music.viewmodel.withImplicitLineEndTimes
import com.ella.music.viewmodel.withOpeningMetadataLine
import java.util.Locale
import kotlin.math.abs

internal data class PlaybackDisplayPreferences(
    val preferredTranslationLanguage: String? = null,
    val preferredTransliterationLanguage: String? = null,
    val ignoreHeaderTags: Boolean = false
)

internal data class PreparedPlaybackLyrics(
    val lines: List<LyricLine>,
    val songHasRuby: Boolean,
    val songHasPronunciation: Boolean,
    val songHasTranslation: Boolean,
    val sourceFormat: LyricFormat? = null
) {
    companion object {
        val EMPTY = PreparedPlaybackLyrics(
            lines = emptyList(),
            songHasRuby = false,
            songHasPronunciation = false,
            songHasTranslation = false,
            sourceFormat = null
        )
    }
}

/**
 * Unified, unidirectional base projection from [LyricDocument] to display [LyricLine] entries.
 *
 * Handles all lyric formats (TTML, LRC/ELRC with same-millisecond grouping, YRC, QRC,
 * KRC, Lyricify, and plain text): applies `fileOffsetMs`, companion track selection, Ruby
 * binding, single/multi-background layout, and duet side assignment.
 *
 * Does NOT apply playback blacklist, user playback offset, opening metadata, or implicit line
 * end times — those belong strictly to [preparePlaybackLyrics].
 */
internal fun projectDocumentToLines(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences = PlaybackDisplayPreferences()
): List<LyricLine> = when (document.sourceFormat) {
    LyricFormat.TTML -> projectTtmlForPlayback(document, preferences)
    LyricFormat.LRC, LyricFormat.ELRC -> projectLrcForDisplay(document, preferences)
    else -> projectGenericForDisplay(document, preferences)
}

/**
 * Pure-Kotlin, single-pass display preparation pipeline.
 *
 * Converts a [LoadedLyrics] document into ordered display [LyricLine] entries, applying
 * base projection (`fileOffsetMs`, track selection, Ruby, background layout), blacklist
 * filtering, `userOffsetMs`, opening metadata insertion, and implicit line end times exactly
 * once in a fixed order, and precomputing song-level aggregate flags.
 */
internal fun preparePlaybackLyrics(
    loaded: LoadedLyrics?,
    song: Song? = null,
    userOffsetMs: Long = 0L,
    blacklistRules: List<LyricBlacklistRule> = emptyList(),
    hideExtraInfo: Boolean = true,
    openingTemplate: String = "",
    openingAsFallback: Boolean = false,
    preferences: PlaybackDisplayPreferences = PlaybackDisplayPreferences(),
    independentVocals: Boolean = false
): PreparedPlaybackLyrics {
    val document = loaded?.document ?: return PreparedPlaybackLyrics.EMPTY
    val projected = if (independentVocals) projectDocumentToVocalLines(document, preferences)
        else projectDocumentToLines(document, preferences)
    return finalizePlaybackLyrics(
        rawLines = projected,
        song = song,
        userOffsetMs = userOffsetMs,
        blacklistRules = blacklistRules,
        hideExtraInfo = hideExtraInfo,
        openingTemplate = openingTemplate,
        openingAsFallback = openingAsFallback,
        sourceFormat = document.sourceFormat
    )
}

/**
 * Fallback entry point when only pre-projected [LyricLine] instances are available.
 */
internal fun preparePlaybackLyricsFromLines(
    rawLines: List<LyricLine>,
    song: Song? = null,
    userOffsetMs: Long = 0L,
    blacklistRules: List<LyricBlacklistRule> = emptyList(),
    hideExtraInfo: Boolean = true,
    openingTemplate: String = "",
    openingAsFallback: Boolean = false,
    sourceFormat: LyricFormat? = null
): PreparedPlaybackLyrics = finalizePlaybackLyrics(
    rawLines = rawLines,
    song = song,
    userOffsetMs = userOffsetMs,
    blacklistRules = blacklistRules,
    hideExtraInfo = hideExtraInfo,
    openingTemplate = openingTemplate,
    openingAsFallback = openingAsFallback,
    sourceFormat = sourceFormat
)

private fun finalizePlaybackLyrics(
    rawLines: List<LyricLine>,
    song: Song?,
    userOffsetMs: Long,
    blacklistRules: List<LyricBlacklistRule>,
    hideExtraInfo: Boolean,
    openingTemplate: String,
    openingAsFallback: Boolean,
    sourceFormat: LyricFormat?
): PreparedPlaybackLyrics {
    if (rawLines.isEmpty()) {
        val withOpening = if (song != null) {
            emptyList<LyricLine>().withOpeningMetadataLine(song, openingTemplate, openingAsFallback)
        } else {
            emptyList()
        }
        return buildPreparedResult(withOpening, sourceFormat)
    }

    var lines = rawLines
        .filterBlacklistedLyricLines(blacklistRules, hideExtraInfo)
        .shiftedBy(userOffsetMs)

    if (song != null) {
        lines = lines.withOpeningMetadataLine(song, openingTemplate, openingAsFallback)
    }

    lines = lines.withVocalPlaybackIntervals().withImplicitLineEndTimes()
    return buildPreparedResult(lines, sourceFormat)
}

private fun buildPreparedResult(
    lines: List<LyricLine>,
    sourceFormat: LyricFormat?
): PreparedPlaybackLyrics {
    val songHasRuby = lines.any { line ->
        line.hasExplicitRuby || line.backgroundVocal?.hasExplicitRuby == true
    }
    val songHasPronunciation = lines.any { line ->
        !line.pronunciation.isNullOrBlank() || !line.backgroundVocal?.pronunciation.isNullOrBlank()
    }
    val songHasTranslation = lines.any { line ->
        !line.translation.isNullOrBlank() ||
            !line.backgroundTranslation.isNullOrBlank() ||
            !line.backgroundVocal?.translation.isNullOrBlank()
    }
    return PreparedPlaybackLyrics(
        lines = lines,
        songHasRuby = songHasRuby,
        songHasPronunciation = songHasPronunciation,
        songHasTranslation = songHasTranslation,
        sourceFormat = sourceFormat
    )
}

private data class ProjectedVocalDisplay(
    val vocalId: String,
    val text: String,
    val words: List<LyricWord>,
    val rubySegments: List<LyricRubySegment>,
    val hasExplicitRuby: Boolean,
    val translation: String?,
    val pronunciation: String?,
    val pronunciationWords: List<LyricWord>,
    val startMs: Long?,
    val endMs: Long?,
    val agentIds: List<String>
)

private fun projectTtmlForPlayback(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences
): List<LyricLine> {
    val agentInfo = document.agents.associateBy { it.id }
    val forceLineTiming = document.timingKind == LyricTimingKind.LINE

    val projectedLines = mutableListOf<LyricLine>()

    document.lines.forEach { docLine ->
        val lineEnd = docLine.endMs
        val preserveSpace = document.xmlSpacePreserve || docLine.xmlSpacePreserve
        val primary = docLine.primary?.let { vocal ->
            projectTtmlVocal(
                vocal = vocal,
                parentStartMs = docLine.startMs,
                parentEndMs = lineEnd,
                xmlSpacePreserve = preserveSpace,
                forceLineTiming = forceLineTiming,
                ignoreHeaderTags = preferences.ignoreHeaderTags,
                isBackground = false,
                preferences = preferences
            )
        }?.takeIf { it.text.isNotBlank() }

        val backgrounds = docLine.backgrounds.mapNotNull { bgVocal ->
            projectTtmlVocal(
                vocal = bgVocal,
                parentStartMs = docLine.startMs,
                parentEndMs = lineEnd,
                xmlSpacePreserve = preserveSpace,
                forceLineTiming = forceLineTiming,
                ignoreHeaderTags = false,
                isBackground = true,
                preferences = preferences
            )?.takeIf { it.text.isNotBlank() }
        }

        when {
            primary == null && backgrounds.isEmpty() -> return@forEach

            // Pure background paragraph (no primary): emit each background as an independent line.
            primary == null -> {
                backgrounds.forEach { bg ->
                    val bgStart = bg.startMs ?: docLine.startMs ?: return@forEach
                    projectedLines += buildIndependentBackgroundLine(
                        sourceLineId = docLine.id,
                        bg = bg,
                        startMs = bgStart,
                        fallbackEndMs = bg.endMs ?: lineEnd,
                        agentInfo = agentInfo,
                        isTtml = true
                    )
                }
            }

            // Primary only (0 backgrounds).
            backgrounds.isEmpty() -> {
                val primaryStart = primary.startMs ?: docLine.startMs ?: return@forEach
                val primaryEnd = primary.endMs ?: lineEnd
                projectedLines += buildPrimaryLine(
                    sourceLineId = docLine.id,
                    primary = primary,
                    startMs = primaryStart,
                    endMs = primaryEnd,
                    background = null,
                    backgroundBeforePrimary = false,
                    agentInfo = agentInfo,
                    isTtml = true
                )
            }

            // Single background + primary: ALWAYS 1 combined display paragraph.
            backgrounds.size == 1 -> {
                val bg = backgrounds.single()
                val primaryStart = primary.startMs ?: docLine.startMs ?: return@forEach
                val bgStart = bg.startMs ?: primaryStart
                val bgBeforePrimary = bgStart < primaryStart
                val bgVocal = bg.toLyricBackgroundVocal(fallbackStartMs = bgStart, fallbackEndMs = lineEnd)
                projectedLines += buildPrimaryLine(
                    sourceLineId = docLine.id,
                    primary = primary,
                    startMs = primaryStart,
                    endMs = primary.endMs ?: lineEnd,
                    background = bgVocal,
                    backgroundBeforePrimary = bgBeforePrimary,
                    agentInfo = agentInfo,
                    isTtml = true
                )
            }

            // Multiple backgrounds (>= 2): split ALL backgrounds into independent display lines,
            // and emit primary as its own standalone line (no "keep first attached" exception).
            else -> {
                val primaryStart = primary.startMs ?: docLine.startMs
                if (primaryStart != null) {
                    projectedLines += buildPrimaryLine(
                        sourceLineId = docLine.id,
                        primary = primary,
                        startMs = primaryStart,
                        endMs = primary.endMs ?: lineEnd,
                        background = null,
                        backgroundBeforePrimary = false,
                        agentInfo = agentInfo,
                        isTtml = true
                    )
                }
                backgrounds.forEach { bg ->
                    val bgStart = bg.startMs ?: docLine.startMs ?: primaryStart ?: return@forEach
                    projectedLines += buildIndependentBackgroundLine(
                        sourceLineId = docLine.id,
                        bg = bg,
                        startMs = bgStart,
                        fallbackEndMs = bg.endMs ?: lineEnd,
                        agentInfo = agentInfo,
                        isTtml = true
                    )
                }
            }
        }
    }

    if (projectedLines.isEmpty()) return emptyList()

    // Stable sort by earliestStartMs (Kotlin's sortedBy uses TimSort, preserving document order on ties).
    val sorted = projectedLines.sortedBy { it.earliestStartMs() }
    val withSides = assignDuetSides(sorted, agentInfo)
    return withSides.shiftedBy(-document.fileOffsetMs)
}

private fun projectTtmlVocal(
    vocal: Vocal,
    parentStartMs: Long?,
    parentEndMs: Long?,
    xmlSpacePreserve: Boolean,
    forceLineTiming: Boolean,
    ignoreHeaderTags: Boolean,
    isBackground: Boolean,
    preferences: PlaybackDisplayPreferences
): ProjectedVocalDisplay? {
    val effectiveEnd = vocal.endMs ?: parentEndMs
    val rawText = vocal.fullText()
    val cleanedText = if (isBackground) {
        rawText.removeOuterParentheses().cleanLyricText()
    } else {
        rawText.cleanLyricText()
    }
    if (cleanedText.isBlank() || cleanedText.isIgnorableLyricText()) return null
    if (!isBackground && ignoreHeaderTags && LyricTextFilters.isHeaderTagLine(cleanedText)) return null

    val sourceWords = extractVocalTimedWords(vocal, effectiveEnd, stripBackgroundParens = isBackground)
    val startMs = sourceWords.minOfOrNull { it.startMs }
        ?: vocal.startMs
        ?: parentStartMs

    val displayText = if (
        !isBackground &&
        cleanedText.isNotBlank() &&
        !xmlSpacePreserve &&
        !cleanedText.contains(' ') &&
        !cleanedText.hasCjk() &&
        sourceWords.size > 1
    ) {
        sourceWords.joinLatinLyricUnits()
    } else {
        cleanedText
    }

    val hasExplicitRuby = vocal.hasRuby()
    val rubySegments = if (hasExplicitRuby) {
        extractVocalRubySegments(vocal, stripBackgroundParens = isBackground)
    } else {
        emptyList()
    }

    val displayWords = if (startMs != null) {
        buildTtmlDisplayWords(
            sourceWords = sourceWords,
            lineText = displayText,
            lineStart = startMs,
            lineEnd = effectiveEnd,
            forceLineTiming = forceLineTiming,
            preserveSingleRubyUnit = hasExplicitRuby
        )
    } else {
        emptyList()
    }

    val endMs = displayWords.maxOfOrNull { it.endMs }
        ?: sourceWords.maxOfOrNull { it.endMs }
        ?: vocal.endMs
        ?: parentEndMs

    val selectedTranslation = selectCompanionTrack(
        tracks = vocal.translations,
        preferredLanguage = preferences.preferredTranslationLanguage
    )?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()

    val selectedTranslitTrack = selectCompanionTrack(
        tracks = vocal.transliterations,
        preferredLanguage = preferences.preferredTransliterationLanguage
    )
    val pronText = selectedTranslitTrack?.fullText()
        ?.let { if (isBackground) it.removeOuterParentheses() else it }
        ?.cleanLyricSecondaryText()
        ?.takeUsefulSecondaryText()
    val pronWords = selectedTranslitTrack?.toDisplayPronunciationWords(endMs).orEmpty()

    return ProjectedVocalDisplay(
        vocalId = vocal.id,
        text = displayText,
        words = displayWords,
        rubySegments = rubySegments,
        hasExplicitRuby = hasExplicitRuby,
        translation = selectedTranslation,
        pronunciation = pronText,
        pronunciationWords = pronWords,
        startMs = startMs,
        endMs = endMs,
        agentIds = vocal.agentIds
    )
}

private data class ProjectedLrcBg(
    val text: String,
    val words: List<LyricWord>,
    val rubySegments: List<LyricRubySegment>,
    val hasExplicitRuby: Boolean,
    val translation: String?,
    val pronunciation: String?,
    val pronunciationWords: List<LyricWord>,
    val startMs: Long?,
    val endMs: Long?
)

private fun projectLrcForDisplay(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences
): List<LyricLine> {
    val agentInfo = document.agents.associateBy { it.id }
    val rawEntries = mutableListOf<ProjectedLrcEntry>()

    fun buildStandaloneLrcBackgroundEntry(
        sourceLineId: String,
        bgVocal: Vocal,
        projectedBg: ProjectedLrcBg,
        fallbackStart: Long,
        fallbackAgent: String? = null
    ): ProjectedLrcEntry {
        val bgStart = projectedBg.startMs ?: fallbackStart
        val bgModel = LyricBackgroundVocal(
            text = projectedBg.text,
            words = projectedBg.words,
            rubySegments = projectedBg.rubySegments,
            hasExplicitRuby = projectedBg.hasExplicitRuby,
            pronunciation = projectedBg.pronunciation,
            pronunciationWords = projectedBg.pronunciationWords,
            translation = projectedBg.translation,
            startMs = bgStart,
            endMs = projectedBg.endMs,
            vocalId = bgVocal.id
        )
        val agentIds = bgVocal.agentIds
        return ProjectedLrcEntry(
            line = LyricLine(
                timeMs = bgStart,
                text = "",
                translation = projectedBg.translation,
                pronunciation = projectedBg.pronunciation,
                pronunciationWords = projectedBg.pronunciationWords,
                backgroundText = projectedBg.text,
                backgroundWords = projectedBg.words,
                backgroundStartMs = bgStart,
                backgroundEndMs = projectedBg.endMs,
                backgroundTranslation = projectedBg.translation,
                agent = fallbackAgent ?: agentIds.firstOrNull(),
                agentName = agentIds.resolveAgentNames(agentInfo),
                isTtml = false,
                endMs = projectedBg.endMs,
                hasExplicitWordTiming = projectedBg.words.size > 1,
                sourceLineId = sourceLineId,
                vocalId = bgVocal.id,
                hasExplicitRuby = projectedBg.hasExplicitRuby,
                rubySegments = projectedBg.rubySegments,
                backgroundVocal = bgModel
            ),
            sourceHasExplicitWordTiming = false
        )
    }

    document.lines.forEach { line ->
        val primary = line.primary
        val lineStart = line.effectiveStartMs() ?: return@forEach
        val lineEnd = line.endMs ?: primary?.endMs

        val playableBgs = extractPlayableLrcBackgrounds(line.backgrounds, lineStart, lineEnd, preferences)

        if (primary != null) {
            val rawPrimaryText = primary.fullText()
            val cleanedPrimaryText = rawPrimaryText.cleanLyricText()
            if (preferences.ignoreHeaderTags && LyricTextFilters.isHeaderTagLine(cleanedPrimaryText)) {
                playableBgs.forEach { (bgVocal, projectedBg) ->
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
                playableBgs.forEach { (bgVocal, projectedBg) ->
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
            val primaryTranslation = selectCompanionTrack(
                tracks = primary.translations,
                preferredLanguage = preferences.preferredTranslationLanguage
            )?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
                ?: primary.translations
                    .mapNotNull { it.fullText().cleanLyricSecondaryText().takeUsefulSecondaryText() }
                    .distinct()
                    .joinToString("\n")
                    .takeIf { it.isNotBlank() }

            val selectedTranslitTrack = selectCompanionTrack(
                tracks = primary.transliterations,
                preferredLanguage = preferences.preferredTransliterationLanguage
            )
            val pronWords = selectedTranslitTrack?.toDisplayPronunciationWords(lineEnd).orEmpty()
            val pronText = selectedTranslitTrack?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
                ?: pronWords.joinLyricText().takeIf { it.isNotBlank() }

            val hasExplicitRuby = primary.hasRuby()
            val rubySegments = if (hasExplicitRuby) {
                extractVocalRubySegments(primary, stripBackgroundParens = false)
            } else {
                emptyList()
            }

            val splitMultiBackgrounds = playableBgs.size >= 2
            val attachedBgPair = if (splitMultiBackgrounds) null else playableBgs.firstOrNull()
            val attachedBgVocal = attachedBgPair?.first
            val attachedBg = attachedBgPair?.second
            val attachedBgStart = attachedBg?.startMs
            val attachedBgBeforePrimary = attachedBgStart != null && attachedBgStart < lineStart
            val attachedBgModel = attachedBg?.let { bg ->
                LyricBackgroundVocal(
                    text = bg.text,
                    words = bg.words,
                    rubySegments = bg.rubySegments,
                    hasExplicitRuby = bg.hasExplicitRuby,
                    pronunciation = bg.pronunciation,
                    pronunciationWords = bg.pronunciationWords,
                    translation = bg.translation,
                    startMs = bg.startMs ?: lineStart,
                    endMs = bg.endMs,
                    vocalId = attachedBgVocal?.id
                )
            }

            val displayWords = if (hasWordTiming) alignDisplayWordsPreservingRuby(words, text) else emptyList()
            rawEntries += ProjectedLrcEntry(
                line = LyricLine(
                    timeMs = lineStart,
                    text = text,
                    words = displayWords,
                    hasExplicitWordTiming = hasWordTiming,
                    translation = primaryTranslation,
                    pronunciation = pronText,
                    pronunciationWords = pronWords,
                    agent = primary.agentIds.firstOrNull(),
                    agentName = primary.agentIds.resolveAgentNames(agentInfo),
                    backgroundText = attachedBg?.text,
                    backgroundWords = attachedBg?.words.orEmpty(),
                    backgroundStartMs = attachedBg?.startMs,
                    backgroundEndMs = attachedBg?.endMs,
                    backgroundTranslation = attachedBg?.translation,
                    isTtml = false,
                    endMs = lineEnd ?: words.lastOrNull()?.endMs,
                    sourceLineId = line.id,
                    vocalId = primary.id,
                    hasExplicitRuby = hasExplicitRuby,
                    rubySegments = rubySegments,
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
        } else if (playableBgs.isNotEmpty()) {
            playableBgs.forEach { (bgVocal, projectedBg) ->
                rawEntries += buildStandaloneLrcBackgroundEntry(
                    sourceLineId = line.id,
                    bgVocal = bgVocal,
                    projectedBg = projectedBg,
                    fallbackStart = lineStart
                )
            }
        }
    }

    if (rawEntries.isEmpty()) return emptyList()

    return groupSameTimestampLrcEntries(rawEntries)
        .stripWholeLineOnlyWordTiming()
        .let { lines -> if (agentInfo.isNotEmpty()) assignDuetSides(lines, agentInfo) else lines }
        .shiftedBy(-document.fileOffsetMs)
}

private fun extractPlayableLrcBackgrounds(
    backgrounds: List<Vocal>,
    lineStart: Long,
    lineEnd: Long?,
    preferences: PlaybackDisplayPreferences
): List<Pair<Vocal, ProjectedLrcBg>> {
    val result = mutableListOf<Pair<Vocal, ProjectedLrcBg>>()
    backgrounds.forEach { bg ->
        if (!bg.hasPlayableBackgroundText()) return@forEach
        val bgStart = bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() ?: lineStart
        val bgEnd = bg.endMs ?: bg.units.mapNotNull { it.endMs }.maxOrNull() ?: lineEnd
        val bgWords = extractLrcDisplayWords(bg, bgEnd)
        val bgText = if (bgWords.isNotEmpty()) bgWords.joinLyricText() else bg.fullText().cleanLyricText()
        if (!bgText.isIgnorableLyricText()) {
            val hasBgWordTiming = bgWords.size > 1 ||
                (bgWords.size == 1 && bg.hasExplicitWordTiming() && !bgText.hasMultipleSingableUnits())
            val hasRuby = bg.hasRuby()
            val rubySegments = if (hasRuby) extractVocalRubySegments(bg, stripBackgroundParens = false) else emptyList()
            val translation = selectCompanionTrack(bg.translations, preferences.preferredTranslationLanguage)
                ?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
            val pronTrack = selectCompanionTrack(bg.transliterations, preferences.preferredTransliterationLanguage)
            val pronWords = pronTrack?.toDisplayPronunciationWords(bgEnd).orEmpty()
            val pronText = pronTrack?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
                ?: pronWords.joinLyricText().takeIf { it.isNotBlank() }
            result += bg to ProjectedLrcBg(
                text = bgText,
                words = if (hasBgWordTiming) alignDisplayWordsPreservingRuby(bgWords, bgText) else emptyList(),
                rubySegments = rubySegments,
                hasExplicitRuby = hasRuby,
                translation = translation,
                pronunciation = pronText,
                pronunciationWords = pronWords,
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
            endMs = end.coerceAtLeast(start + 1L),
            ruby = unit.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) }
        )
    }
    return result
}

private fun projectGenericForDisplay(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences
): List<LyricLine> {
    val agentInfo = document.agents.associateBy { it.id }
    val lines = mutableListOf<LyricLine>()

    fun extractGenericWords(vocal: Vocal, lineEnd: Long?): List<LyricWord> {
        if (!vocal.hasExplicitWordTiming()) return emptyList()
        val result = mutableListOf<LyricWord>()
        var pendingPrefix = ""
        vocal.units.forEach { u ->
            if (u.isLineBreak || u.text.isEmpty()) return@forEach
            if (u.text.isBlank()) {
                if (pendingPrefix.isEmpty()) pendingPrefix = u.text
                return@forEach
            }
            if (!u.hasExplicitTiming || u.startMs == null) {
                if (result.isNotEmpty()) {
                    val last = result.removeAt(result.lastIndex)
                    result += last.copy(text = last.text + pendingPrefix + u.text)
                    pendingPrefix = ""
                } else {
                    pendingPrefix += u.text
                }
                return@forEach
            }
            val uStart = u.startMs
            val uEnd = u.endMs ?: vocal.endMs ?: lineEnd ?: (uStart + estimateDuration(u.text))
            val text = if (pendingPrefix.isNotEmpty() && u.text.firstOrNull()?.isWhitespace() != true) {
                pendingPrefix + u.text
            } else {
                u.text
            }
            pendingPrefix = ""
            result += LyricWord(
                text = text,
                startMs = uStart,
                endMs = uEnd.coerceAtLeast(uStart),
                ruby = u.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) }
            )
        }
        return result
    }

    fun buildGenericStandaloneBg(sourceLineId: String, bg: Vocal, fallbackStart: Long, lineEnd: Long?): LyricLine {
        val bgWords = extractGenericWords(bg, lineEnd)
        val bgStart = bg.startMs ?: bgWords.minOfOrNull { it.startMs } ?: fallbackStart
        val bgEnd = bg.endMs ?: bgWords.maxOfOrNull { it.endMs } ?: lineEnd
        val bgText = bg.fullText().takeIf { it.isNotBlank() }.orEmpty()
        val bgTranslation = selectCompanionTrack(bg.translations, preferences.preferredTranslationLanguage)
            ?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
        val bgPronTrack = selectCompanionTrack(bg.transliterations, preferences.preferredTransliterationLanguage)
        val bgPronWords = bgPronTrack?.toDisplayPronunciationWords(bgEnd).orEmpty()
        val bgPronText = bgPronTrack?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
            ?: bgPronWords.joinLyricText().takeIf { it.isNotBlank() }
        val bgHasRuby = bg.hasRuby()
        val bgRubySegments = if (bgHasRuby) extractVocalRubySegments(bg, stripBackgroundParens = false) else emptyList()
        val agentIds = bg.agentIds
        return LyricLine(
            timeMs = bgStart,
            text = "",
            translation = bgTranslation,
            pronunciation = bgPronText,
            pronunciationWords = bgPronWords,
            agent = agentIds.firstOrNull(),
            agentName = agentIds.resolveAgentNames(agentInfo),
            backgroundText = bgText,
            backgroundWords = bgWords,
            backgroundTranslation = bgTranslation,
            backgroundStartMs = bgStart,
            backgroundEndMs = bgEnd,
            isTtml = false,
            endMs = bgEnd,
            hasExplicitWordTiming = bgWords.size > 1 || (bgWords.size == 1 && bgWords[0].endMs > bgWords[0].startMs),
            sourceLineId = sourceLineId,
            vocalId = bg.id,
            hasExplicitRuby = bgHasRuby,
            rubySegments = bgRubySegments,
            backgroundVocal = LyricBackgroundVocal(
                text = bgText,
                words = bgWords,
                rubySegments = bgRubySegments,
                hasExplicitRuby = bgHasRuby,
                pronunciation = bgPronText,
                pronunciationWords = bgPronWords,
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
        val playablePrimary = primary?.hasPlayablePrimaryText(preferences.ignoreHeaderTags) == true
        val text = if (playablePrimary) rawText else ""
        val playableBgs = line.backgrounds.filter { it.hasPlayableBackgroundText() }
        if (text.isBlank() && playableBgs.isEmpty()) return@forEach

        if (text.isBlank()) {
            playableBgs.forEach { bg ->
                lines += buildGenericStandaloneBg(line.id, bg, start, line.endMs)
            }
            return@forEach
        }

        val words = extractGenericWords(primary!!, line.endMs ?: primary.endMs)
        val hasWordTiming = words.size > 1 || (words.size == 1 && words[0].endMs > words[0].startMs)
        val translation = selectCompanionTrack(primary.translations, preferences.preferredTranslationLanguage)
            ?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
        val pronTrack = selectCompanionTrack(primary.transliterations, preferences.preferredTransliterationLanguage)
        val pronWords = pronTrack?.toDisplayPronunciationWords(line.endMs ?: primary.endMs).orEmpty()
        val pronText = pronTrack?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
            ?: pronWords.joinLyricText().takeIf { it.isNotBlank() }
        val hasRuby = primary.hasRuby()
        val rubySegments = if (hasRuby) extractVocalRubySegments(primary, stripBackgroundParens = false) else emptyList()

        val splitMultiBackgrounds = playableBgs.size >= 2
        val attachedBg = if (splitMultiBackgrounds) null else playableBgs.firstOrNull()
        val bgWords = attachedBg?.let { extractGenericWords(it, line.endMs) }.orEmpty()
        val bgText = attachedBg?.fullText()?.takeIf { it.isNotBlank() }
        val bgTranslation = attachedBg?.let {
            selectCompanionTrack(it.translations, preferences.preferredTranslationLanguage)
                ?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
        }
        val bgPronTrack = attachedBg?.let {
            selectCompanionTrack(it.transliterations, preferences.preferredTransliterationLanguage)
        }
        val bgStart = attachedBg?.startMs ?: bgWords.minOfOrNull { it.startMs }
        val bgEnd = attachedBg?.endMs ?: bgWords.maxOfOrNull { it.endMs }
        val bgPronWords = bgPronTrack?.toDisplayPronunciationWords(bgEnd ?: line.endMs).orEmpty()
        val bgPronText = bgPronTrack?.fullText()?.cleanLyricSecondaryText()?.takeUsefulSecondaryText()
            ?: bgPronWords.joinLyricText().takeIf { it.isNotBlank() }
        val bgHasRuby = attachedBg?.hasRuby() == true
        val bgRubySegments = if (bgHasRuby) extractVocalRubySegments(attachedBg, stripBackgroundParens = false) else emptyList()

        val effectiveAgentIds = primary.agentIds.ifEmpty { attachedBg?.agentIds.orEmpty() }
        lines += LyricLine(
            timeMs = start,
            text = text,
            words = words,
            hasExplicitWordTiming = hasWordTiming,
            translation = translation,
            pronunciation = pronText,
            pronunciationWords = pronWords,
            agent = effectiveAgentIds.firstOrNull(),
            agentName = effectiveAgentIds.resolveAgentNames(agentInfo),
            backgroundText = bgText,
            backgroundWords = bgWords,
            backgroundTranslation = bgTranslation,
            backgroundStartMs = bgStart,
            backgroundEndMs = bgEnd,
            isTtml = false,
            endMs = line.endMs ?: primary.endMs,
            sourceLineId = line.id,
            vocalId = primary.id,
            hasExplicitRuby = hasRuby,
            rubySegments = rubySegments,
            backgroundBeforePrimary = bgStart != null && bgStart < start,
            backgroundVocal = bgText?.let {
                LyricBackgroundVocal(
                    text = it,
                    words = bgWords,
                    rubySegments = bgRubySegments,
                    hasExplicitRuby = bgHasRuby,
                    pronunciation = bgPronText,
                    pronunciationWords = bgPronWords,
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

    if (lines.isEmpty()) return emptyList()

    val sorted = lines.sortedBy { it.earliestStartMs() }
        .stripWholeLineOnlyWordTiming()
    val withSides = assignDuetSides(sorted, agentInfo)
    return withSides.shiftedBy(-document.fileOffsetMs)
}

/**
 * Selects at most one companion track (translation or transliteration) for a vocal:
 * 1. Match explicit preferred language if set and available.
 * 2. Otherwise use the language of the first non-empty track.
 * 3. Within the chosen language: prefer valid word-timed tracks, then HEADER origin, then document order.
 */
internal fun selectCompanionTrack(
    tracks: List<CompanionTrack>,
    preferredLanguage: String?
): CompanionTrack? {
    val nonEmpty = tracks.filter { track ->
        track.fullText().cleanLyricSecondaryText().takeUsefulSecondaryText() != null ||
            track.parts.any { it.text.isNotBlank() }
    }
    if (nonEmpty.isEmpty()) return null

    val normalizedPref = preferredLanguage?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
    val matchingPref = if (normalizedPref != null) {
        nonEmpty.filter { it.language.matchesPreferredLanguage(normalizedPref) }
    } else {
        emptyList()
    }

    val targetLanguageGroup = if (matchingPref.isNotEmpty()) {
        matchingPref
    } else {
        val firstLang = nonEmpty.first().language?.trim()?.lowercase(Locale.ROOT)
        nonEmpty.filter { it.language?.trim()?.lowercase(Locale.ROOT) == firstLang }
    }

    return targetLanguageGroup.minWithOrNull(
        compareBy<CompanionTrack> { track -> if (track.hasValidWordTiming()) 0 else 1 }
            .thenBy { track -> if (track.origin == CompanionOrigin.HEADER) 0 else 1 }
            .thenBy { track -> track.order }
    )
}

private fun CompanionTrack.hasValidWordTiming(): Boolean =
    parts.any { part ->
        part.text.isNotBlank() &&
            part.startMs != null &&
            (part.endMs == null || part.endMs >= part.startMs)
    }

private fun String?.matchesPreferredLanguage(normalizedPref: String): Boolean {
    val lang = this?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return false
    if (lang == normalizedPref) return true
    val basePref = normalizedPref.substringBefore('-')
    val baseLang = lang.substringBefore('-')
    return baseLang == basePref
}

private fun CompanionTrack.toDisplayPronunciationWords(fallbackEndMs: Long?): List<LyricWord> {
    if (parts.isEmpty()) return emptyList()
    val timedParts = parts.filter { it.startMs != null && it.text.isNotBlank() }
    if (timedParts.isEmpty()) return emptyList()
    return timedParts.mapIndexed { index, part ->
        val start = part.startMs!!
        val nextStart = timedParts.getOrNull(index + 1)?.startMs
        val end = part.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs?.takeIf { it > start }
            ?: (start + estimateDuration(part.text))
        LyricWord(
            text = part.text,
            startMs = start,
            endMs = end.coerceAtLeast(start)
        )
    }
}

private fun extractVocalTimedWords(
    vocal: Vocal,
    fallbackEndMs: Long?,
    stripBackgroundParens: Boolean
): List<LyricWord> {
    val timedUnits = vocal.units.filter { !it.isLineBreak && it.startMs != null }
    if (timedUnits.isEmpty()) return emptyList()
    return timedUnits.mapIndexedNotNull { index, unit ->
        val start = unit.startMs ?: return@mapIndexedNotNull null
        var text = unit.text
        if (stripBackgroundParens) {
            if (index == 0) text = text.replace(Regex("""^[（(]+\s*"""), "")
            if (index == timedUnits.lastIndex) text = text.replace(Regex("""\s*[）)]+$"""), "")
        }
        if (text.isEmpty()) return@mapIndexedNotNull null
        val nextStart = timedUnits.getOrNull(index + 1)?.startMs
        val end = unit.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs?.takeIf { it > start }
            ?: (start + estimateDuration(text))
        LyricWord(
            text = text,
            startMs = start,
            endMs = end.coerceAtLeast(start),
            ruby = unit.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) }
        )
    }
}

private fun extractVocalRubySegments(
    vocal: Vocal,
    stripBackgroundParens: Boolean
): List<LyricRubySegment> {
    val units = vocal.units.filterNot { it.isLineBreak }
    if (units.isEmpty()) return emptyList()
    return units.mapIndexedNotNull { index, unit ->
        var text = unit.text
        if (stripBackgroundParens) {
            if (index == 0) text = text.replace(Regex("""^[（(]+\s*"""), "")
            if (index == units.lastIndex) text = text.replace(Regex("""\s*[）)]+$"""), "")
        }
        if (text.isEmpty() && unit.rubies.isEmpty()) return@mapIndexedNotNull null
        LyricRubySegment(
            baseText = text,
            ruby = unit.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) },
            startMs = unit.startMs,
            endMs = unit.endMs
        )
    }
}

private fun buildTtmlDisplayWords(
    sourceWords: List<LyricWord>,
    lineText: String,
    lineStart: Long,
    lineEnd: Long?,
    forceLineTiming: Boolean,
    preserveSingleRubyUnit: Boolean
): List<LyricWord> {
    if (lineText.isBlank() || forceLineTiming || sourceWords.isEmpty()) return emptyList()
    val aligned = alignDisplayWordsPreservingRuby(sourceWords, lineText)
        .moveTrailingSpacesToFollowingWord()
    val onlyWord = aligned.singleOrNull() ?: return aligned
    if (preserveSingleRubyUnit && onlyWord.ruby.isNotEmpty()) return aligned
    val sameText = onlyWord.text.cleanLyricText() == lineText.cleanLyricText()
    val sameStart = abs(onlyWord.startMs - lineStart) <= 25L
    val sameEnd = lineEnd == null || abs(onlyWord.endMs - lineEnd) <= 25L
    return if (sameText && sameStart && sameEnd && lineText.hasMultipleSingableUnits()) emptyList() else aligned
}

/**
 * Applies display-word spacing normalization while preserving [LyricWord.ruby] bindings.
 */
private fun alignDisplayWordsPreservingRuby(
    sourceWords: List<LyricWord>,
    lineText: String
): List<LyricWord> {
    val normalized = sourceWords.toDisplayWords(lineText)
    if (sourceWords.none { it.ruby.isNotEmpty() }) return normalized
    if (normalized.size == sourceWords.size) {
        return normalized.mapIndexed { index, word ->
            word.copy(ruby = sourceWords[index].ruby)
        }
    }
    return sourceWords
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

private fun ProjectedVocalDisplay.toLyricBackgroundVocal(
    fallbackStartMs: Long,
    fallbackEndMs: Long?
): LyricBackgroundVocal = LyricBackgroundVocal(
    text = text,
    words = words,
    rubySegments = rubySegments,
    hasExplicitRuby = hasExplicitRuby,
    pronunciation = pronunciation,
    pronunciationWords = pronunciationWords,
    translation = translation,
    startMs = startMs ?: fallbackStartMs,
    endMs = endMs ?: fallbackEndMs,
    vocalId = vocalId
)

private fun buildPrimaryLine(
    sourceLineId: String,
    primary: ProjectedVocalDisplay,
    startMs: Long,
    endMs: Long?,
    background: LyricBackgroundVocal?,
    backgroundBeforePrimary: Boolean,
    agentInfo: Map<String, LyricAgent>,
    isTtml: Boolean
): LyricLine {
    val agentIds = primary.agentIds
    val hasExplicitWordTiming = primary.words.size > 1 ||
        (primary.words.size == 1 && primary.words[0].endMs > primary.words[0].startMs)
    return LyricLine(
        timeMs = startMs,
        text = primary.text,
        words = primary.words,
        translation = primary.translation,
        pronunciation = primary.pronunciation,
        pronunciationWords = primary.pronunciationWords,
        agent = agentIds.firstOrNull(),
        agentName = agentIds.resolveAgentNames(agentInfo),
        backgroundText = background?.text,
        backgroundWords = background?.words.orEmpty(),
        backgroundTranslation = background?.translation,
        backgroundStartMs = background?.startMs,
        backgroundEndMs = background?.endMs,
        isTtml = isTtml,
        endMs = endMs,
        hasExplicitWordTiming = hasExplicitWordTiming,
        sourceLineId = sourceLineId,
        vocalId = primary.vocalId,
        hasExplicitRuby = primary.hasExplicitRuby,
        rubySegments = primary.rubySegments,
        backgroundBeforePrimary = backgroundBeforePrimary,
        backgroundVocal = background
    )
}

private fun buildIndependentBackgroundLine(
    sourceLineId: String,
    bg: ProjectedVocalDisplay,
    startMs: Long,
    fallbackEndMs: Long?,
    agentInfo: Map<String, LyricAgent>,
    isTtml: Boolean
): LyricLine {
    val bgEnd = bg.endMs ?: fallbackEndMs
    val bgVocal = bg.toLyricBackgroundVocal(fallbackStartMs = startMs, fallbackEndMs = bgEnd)
    val agentIds = bg.agentIds
    return LyricLine(
        timeMs = startMs,
        text = "",
        words = emptyList(),
        translation = bg.translation,
        pronunciation = bg.pronunciation,
        pronunciationWords = bg.pronunciationWords,
        agent = agentIds.firstOrNull(),
        agentName = agentIds.resolveAgentNames(agentInfo),
        backgroundText = bg.text,
        backgroundWords = bg.words,
        backgroundTranslation = bg.translation,
        backgroundStartMs = startMs,
        backgroundEndMs = bgEnd,
        isTtml = isTtml,
        endMs = bgEnd,
        hasExplicitWordTiming = bg.words.size > 1,
        sourceLineId = sourceLineId,
        vocalId = bg.vocalId,
        hasExplicitRuby = bg.hasExplicitRuby,
        rubySegments = bg.rubySegments,
        backgroundBeforePrimary = false,
        backgroundVocal = bgVocal
    )
}

private val unknownTtmlAgentIdPattern = Regex("""v\d+|agent\d+""", RegexOption.IGNORE_CASE)

private fun List<String>.resolveAgentNames(agentInfo: Map<String, LyricAgent>): String? {
    if (isEmpty()) return null
    val names = mapNotNull { id ->
        val info = agentInfo[id]
        val explicit = info?.name?.trim()?.takeIf { it.isNotBlank() }
        explicit ?: id.takeUnless { unknownTtmlAgentIdPattern.matches(it) }
    }.distinct()
    return names.joinToString(" / ").takeIf { it.isNotBlank() }
}

private fun assignDuetSides(
    lines: List<LyricLine>,
    agentInfo: Map<String, LyricAgent>
): List<LyricLine> {
    val distinctAgents = lines.mapNotNull { it.agent?.trim()?.takeIf { a -> a.isNotBlank() } }.distinct()
    val hasMultipleAgents = distinctAgents.size > 1 ||
        distinctAgents.any { id -> agentInfo[id]?.type?.equals("group", ignoreCase = true) == true }
    if (!hasMultipleAgents) return lines

    val sideMap = mutableMapOf<String, String>()
    var nextSide = 0
    distinctAgents.forEach { agentId ->
        val normalized = agentId.lowercase(Locale.ROOT)
        val info = agentInfo[agentId]
        when {
            normalized == "v1" || normalized == "agent1" -> sideMap[agentId] = "v1"
            normalized == "v2" || normalized == "agent2" -> sideMap[agentId] = "v2"
            info?.type?.equals("group", ignoreCase = true) == true -> sideMap[agentId] = "v1"
            else -> {
                sideMap[agentId] = if (nextSide == 0) "v1" else "v2"
                nextSide++
            }
        }
    }

    return lines.map { line ->
        val mapped = line.agent?.let { sideMap[it] }
        if (mapped != null && mapped != line.agent) line.copy(agent = mapped) else line
    }
}

private fun String.removeOuterParentheses(): String =
    trim()
        .replace(Regex("""^[（(]+\s*"""), "")
        .replace(Regex("""\s*[）)]+$"""), "")
        .trim()

private fun String.takeUsefulSecondaryText(): String? =
    cleanLyricSecondaryText().takeIf { !it.isIgnorableLyricText() }
