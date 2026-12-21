package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.document.expandedTimingBounds
import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.model.LyricGroup
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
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
import com.ella.music.data.parser.toDisplayWords
import com.ella.music.ui.player.AppleMusicInterlude
import com.ella.music.ui.player.interludes
import com.ella.music.viewmodel.LyricBlacklistRule
import com.ella.music.viewmodel.filterBlacklistedLyricLines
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
    val groups: List<LyricGroup> = buildLyricGroups(lines),
    val timeline: LyricTimeline = LyricTimeline(lines),
    val interludes: List<AppleMusicInterlude> = lines.interludes(),
    val isPlainTextFallback: Boolean = false,
    val songHasRuby: Boolean = false,
    val songHasPronunciation: Boolean = false,
    val songHasTranslation: Boolean = false,
    val sourceFormat: LyricFormat? = null
) {
    val displayIndex: com.ella.music.ui.player.LyricDisplayIndex by lazy {
        com.ella.music.ui.player.LyricDisplayIndex.from(
            lines = lines,
            groups = groups,
            interludes = interludes,
            isPlainTextFallback = isPlainTextFallback
        )
    }

    companion object {
        val EMPTY = PreparedPlaybackLyrics(
            lines = emptyList(),
            groups = emptyList(),
            timeline = LyricTimeline(emptyList()),
            interludes = emptyList(),
            isPlainTextFallback = false,
            songHasRuby = false,
            songHasPronunciation = false,
            songHasTranslation = false,
            sourceFormat = null
        )
    }
}

/**
 * Direct single-pass document projection into independent vocal [LyricLine]s and [LyricGroup]s.
 *
 * Applies `expandedTimingBounds()`, `fileOffsetMs`, same-timestamp bilingual LRC merging,
 * companion track selection (retaining [SelectedCompanionTrack.parts]), duet side assignment,
 * and strictly-later-primary implicit end times.
 *
 * Does NOT apply playback blacklist, phone user offset, or opening metadata.
 */
internal fun projectDocumentToVocals(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences = PlaybackDisplayPreferences(),
    includeUntimed: Boolean = false,
    songDurationMs: Long? = null
): BaseVocalProjection {
    val bounded = document.expandedTimingBounds()
    val rawLines = when (bounded.sourceFormat) {
        LyricFormat.TTML -> projectTtmlVocals(bounded, preferences, includeUntimed)
        LyricFormat.LRC, LyricFormat.ELRC -> projectLrcVocals(bounded, preferences, includeUntimed)
        else -> projectGenericVocals(bounded, preferences, includeUntimed)
    }
    if (rawLines.isEmpty()) {
        return BaseVocalProjection(
            sourceFormat = bounded.sourceFormat,
            fileOffsetMs = bounded.fileOffsetMs,
            isPlainTextFallback = bounded.isPlainTextFallback,
            agents = bounded.agents,
            lines = emptyList(),
            groups = emptyList()
        )
    }
    val sorted = rawLines.sortedWith(
        compareBy<LyricLine> { if (it.hasTiming) 0 else 1 }
            .thenBy { it.earliestStartMs() }
            .thenBy { if (it.isBackground) 1 else 0 }
            .thenBy { it.paragraphIndex }
            .thenBy { it.vocalIndex }
    )
    val withIntervals = sorted.withVocalPlaybackIntervals(songDurationMs = songDurationMs)
    val groups = buildLyricGroups(withIntervals)
    return BaseVocalProjection(
        sourceFormat = bounded.sourceFormat,
        fileOffsetMs = bounded.fileOffsetMs,
        isPlainTextFallback = bounded.isPlainTextFallback,
        agents = bounded.agents,
        lines = withIntervals,
        groups = groups
    )
}

/** Convenience projection returning only the vocal [LyricLine] list. */
internal fun projectDocumentToLines(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences = PlaybackDisplayPreferences(),
    songDurationMs: Long? = null
): List<LyricLine> = projectDocumentToVocals(document, preferences, songDurationMs = songDurationMs).lines

/**
 * Pure-Kotlin, single-pass phone playback preparation pipeline.
 *
 * Overlays blacklist filtering, `userOffsetMs`, opening metadata insertion, playback intervals,
 * associated background ordering, [LyricGroup]s, [LyricTimeline], and [AppleMusicInterlude]s
 * on top of [projectDocumentToVocals].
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
    songDurationMs: Long? = null
): PreparedPlaybackLyrics {
    val document = loaded?.document ?: return PreparedPlaybackLyrics.EMPTY
    val effectiveDurationMs = songDurationMs?.takeIf { it > 0L } ?: song?.duration?.takeIf { it > 0L }
    val base = projectDocumentToVocals(document, preferences, songDurationMs = effectiveDurationMs)
    return finalizePlaybackLyrics(
        rawLines = base.lines,
        song = song,
        userOffsetMs = userOffsetMs,
        blacklistRules = blacklistRules,
        hideExtraInfo = hideExtraInfo,
        openingTemplate = openingTemplate,
        openingAsFallback = openingAsFallback,
        sourceFormat = base.sourceFormat,
        isPlainTextFallback = base.isPlainTextFallback,
        songDurationMs = effectiveDurationMs
    )
}

/** Fallback entry point when only pre-projected [LyricLine] instances are available. */
internal fun preparePlaybackLyricsFromLines(
    rawLines: List<LyricLine>,
    song: Song? = null,
    userOffsetMs: Long = 0L,
    blacklistRules: List<LyricBlacklistRule> = emptyList(),
    hideExtraInfo: Boolean = true,
    openingTemplate: String = "",
    openingAsFallback: Boolean = false,
    sourceFormat: LyricFormat? = null,
    songDurationMs: Long? = null
): PreparedPlaybackLyrics = finalizePlaybackLyrics(
    rawLines = rawLines,
    song = song,
    userOffsetMs = userOffsetMs,
    blacklistRules = blacklistRules,
    hideExtraInfo = hideExtraInfo,
    openingTemplate = openingTemplate,
    openingAsFallback = openingAsFallback,
    sourceFormat = sourceFormat,
    isPlainTextFallback = rawLines.isNotEmpty() && rawLines.all { !it.hasTiming },
    songDurationMs = songDurationMs?.takeIf { it > 0L } ?: song?.duration?.takeIf { it > 0L }
)

private fun finalizePlaybackLyrics(
    rawLines: List<LyricLine>,
    song: Song?,
    userOffsetMs: Long,
    blacklistRules: List<LyricBlacklistRule>,
    hideExtraInfo: Boolean,
    openingTemplate: String,
    openingAsFallback: Boolean,
    sourceFormat: LyricFormat?,
    isPlainTextFallback: Boolean,
    songDurationMs: Long?
): PreparedPlaybackLyrics {
    if (rawLines.isEmpty()) {
        val withOpening = if (song != null) {
            emptyList<LyricLine>().withOpeningMetadataLine(song, openingTemplate, openingAsFallback)
        } else {
            emptyList()
        }
        return buildPreparedResult(withOpening, sourceFormat, isPlainTextFallback)
    }

    var lines = rawLines
        .filterBlacklistedLyricLines(blacklistRules, hideExtraInfo)
        .shiftedBy(userOffsetMs)

    if (song != null) {
        lines = lines.withOpeningMetadataLine(song, openingTemplate, openingAsFallback)
    }

    val effectiveDurationMs = songDurationMs?.let { (it + userOffsetMs).coerceAtLeast(1L) }
    lines = lines.withVocalPlaybackIntervals(songDurationMs = effectiveDurationMs).withAssociatedBackgroundOrder()
    return buildPreparedResult(lines, sourceFormat, isPlainTextFallback)
}

private fun buildPreparedResult(
    lines: List<LyricLine>,
    sourceFormat: LyricFormat?,
    isPlainTextFallback: Boolean
): PreparedPlaybackLyrics {
    val songHasRuby = lines.any { it.hasExplicitRuby }
    val songHasPronunciation = lines.any { !it.pronunciation.isNullOrBlank() }
    val songHasTranslation = lines.any { !it.translation.isNullOrBlank() }
    val groups = buildLyricGroups(lines)
    val timeline = LyricTimeline(lines)
    val interludes = lines.interludes()
    return PreparedPlaybackLyrics(
        lines = lines,
        groups = groups,
        timeline = timeline,
        interludes = interludes,
        isPlainTextFallback = isPlainTextFallback,
        songHasRuby = songHasRuby,
        songHasPronunciation = songHasPronunciation,
        songHasTranslation = songHasTranslation,
        sourceFormat = sourceFormat
    )
}

private fun shiftFileOffset(timeMs: Long?, fileOffsetMs: Long): Long? =
    timeMs?.let { (it - fileOffsetMs).coerceAtLeast(0L) }

private fun buildSelectedCompanionTrack(
    track: CompanionTrack?,
    stripBackgroundParens: Boolean,
    fileOffsetMs: Long,
    fallbackEndMs: Long?
): SelectedCompanionTrack? {
    if (track == null) return null
    val rawFull = track.fullText()
    val cleanedText = (if (stripBackgroundParens) rawFull.removeOuterParentheses() else rawFull)
        .cleanLyricSecondaryText()
        .takeUsefulSecondaryText()
    val timedSourceParts = track.parts.filter { it.text.isNotEmpty() }
    if (cleanedText == null && timedSourceParts.isEmpty()) return null

    var offset = 0
    val hasAnyPartTime = timedSourceParts.any { it.startMs != null }
    val builtParts = if (timedSourceParts.isNotEmpty() && hasAnyPartTime) {
        timedSourceParts.map { part ->
            val partText = part.text
            val from = offset
            offset += partText.length
            val shiftedStart = shiftFileOffset(part.startMs, fileOffsetMs)
            val shiftedEnd = shiftFileOffset(part.endMs, fileOffsetMs)
            TimedTextPart(
                from = from,
                until = offset,
                text = partText,
                sourceStartMs = part.startMs,
                sourceEndMs = part.endMs,
                startMs = shiftedStart,
                endMs = shiftedEnd
            )
        }
    } else {
        emptyList()
    }

    val finalText = cleanedText ?: builtParts.joinToString("") { it.text }.cleanLyricSecondaryText()
        .takeUsefulSecondaryText() ?: return null
    return SelectedCompanionTrack(
        text = finalText,
        language = track.language,
        parts = builtParts
    )
}

private data class ExtractedTimedWord(
    val text: String,
    val sourceStartMs: Long?,
    val sourceEndMs: Long?,
    val displayStartMs: Long,
    val displayEndMs: Long,
    val ruby: List<LyricRubyPart> = emptyList()
) {
    fun toLyricWord(): LyricWord = LyricWord(
        text = text,
        startMs = displayStartMs,
        endMs = displayEndMs.coerceAtLeast(displayStartMs),
        ruby = ruby
    )
}

private fun buildTimedPartsFromExtractedWords(
    words: List<ExtractedTimedWord>,
    fileOffsetMs: Long,
    isPlainTextFallback: Boolean
): List<TimedTextPart> {
    var offset = 0
    return words.map { word ->
        val from = offset
        offset += word.text.length
        val rawStart = if (isPlainTextFallback) null else word.sourceStartMs
        val rawEnd = if (isPlainTextFallback) null else word.sourceEndMs
        val start = if (isPlainTextFallback) null else shiftFileOffset(word.sourceStartMs ?: word.displayStartMs, fileOffsetMs)
        val end = if (isPlainTextFallback) null else shiftFileOffset(word.sourceEndMs, fileOffsetMs)
        TimedTextPart(
            from = from,
            until = offset,
            text = word.text,
            sourceStartMs = rawStart,
            sourceEndMs = rawEnd,
            startMs = start,
            endMs = end,
            ruby = word.ruby.map {
                LyricRubyPart(
                    text = it.text,
                    startMs = if (isPlainTextFallback) null else shiftFileOffset(it.startMs, fileOffsetMs),
                    endMs = if (isPlainTextFallback) null else shiftFileOffset(it.endMs, fileOffsetMs)
                )
            }
        )
    }
}

private fun buildSourceUnitParts(
    vocal: Vocal,
    stripBackgroundParens: Boolean,
    fileOffsetMs: Long,
    isPlainTextFallback: Boolean
): List<TimedTextPart> {
    val units = vocal.units.filterNot { it.isLineBreak }
    if (units.isEmpty()) return emptyList()
    var offset = 0
    return units.mapIndexedNotNull { index, unit ->
        var text = unit.text
        if (stripBackgroundParens) {
            if (index == 0) text = text.replace(Regex("""^[（(]+\s*"""), "")
            if (index == units.lastIndex) text = text.replace(Regex("""\s*[）)]+$"""), "")
        }
        if (text.isEmpty() && unit.rubies.isEmpty()) return@mapIndexedNotNull null
        val from = offset
        offset += text.length
        val rawStart = if (isPlainTextFallback) null else unit.startMs
        val rawEnd = if (isPlainTextFallback) null else unit.endMs
        val start = if (isPlainTextFallback) null else shiftFileOffset(unit.startMs, fileOffsetMs)
        val end = if (isPlainTextFallback) null else shiftFileOffset(unit.endMs, fileOffsetMs)
        TimedTextPart(
            from = from,
            until = offset,
            text = text,
            sourceStartMs = rawStart,
            sourceEndMs = rawEnd,
            startMs = start,
            endMs = end,
            ruby = unit.rubies.map {
                LyricRubyPart(
                    text = it.text,
                    startMs = if (isPlainTextFallback) null else shiftFileOffset(it.startMs, fileOffsetMs),
                    endMs = if (isPlainTextFallback) null else shiftFileOffset(it.endMs, fileOffsetMs)
                )
            }
        )
    }
}

private fun projectTtmlVocals(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences,
    includeUntimed: Boolean = false
): List<LyricLine> {
    val agentInfo = document.agents.associateBy { it.id }
    val forceLineTiming = document.timingKind == LyricTimingKind.LINE
    val fileOffsetMs = document.fileOffsetMs
    val projected = mutableListOf<LyricLine>()

    document.lines.forEachIndexed { pIndex, docLine ->
        val groupId = "p:$pIndex"
        val lineEnd = docLine.endMs
        val preserveSpace = document.xmlSpacePreserve || docLine.xmlSpacePreserve
        if (!document.isPlainTextFallback && !includeUntimed) {
            val primary = docLine.primary
            if (primary != null && primary.startMs == null && docLine.startMs == null && primary.units.none { it.startMs != null }) {
                return@forEachIndexed
            }
        }

        fun projectOne(vocal: Vocal, vocalIndex: Int, isBackground: Boolean): LyricLine? {
            val inheritsParagraphBounds = !isBackground || docLine.primary == null
            val effectiveEnd = vocal.endMs ?: if (inheritsParagraphBounds) lineEnd else null
            val rawText = vocal.fullText()
            val cleanedText = if (isBackground) {
                rawText.removeOuterParentheses().cleanLyricText()
            } else {
                rawText.cleanLyricText()
            }
            if (cleanedText.isBlank() || cleanedText.isIgnorableLyricText()) return null
            if (!isBackground && preferences.ignoreHeaderTags && LyricTextFilters.isHeaderTagLine(cleanedText)) {
                return null
            }

            val sourceWords = extractVocalTimedWords(vocal, effectiveEnd, stripBackgroundParens = isBackground)
            val childMinStart = listOfNotNull(
                sourceWords.mapNotNull { it.sourceStartMs }.minOrNull(),
                vocal.units.flatMap { it.rubies }.mapNotNull { it.startMs }.minOrNull(),
                vocal.transliterations.flatMap { it.parts }.mapNotNull { it.startMs }.minOrNull(),
                vocal.translations.flatMap { it.parts }.mapNotNull { it.startMs }.minOrNull()
            ).minOrNull()
            val explicitStart = vocal.startMs ?: if (inheritsParagraphBounds) docLine.startMs else null
            val rawStartMs = when {
                explicitStart != null && childMinStart != null -> minOf(explicitStart, childMinStart)
                explicitStart != null -> explicitStart
                childMinStart != null -> childMinStart
                else -> null
            }
            val playbackStartMs = rawStartMs ?: docLine.startMs
            if (!document.isPlainTextFallback && !includeUntimed && playbackStartMs == null) return null

            val displayText = if (
                !isBackground &&
                cleanedText.isNotBlank() &&
                !preserveSpace &&
                !cleanedText.contains(' ') &&
                !cleanedText.hasCjk() &&
                sourceWords.size > 1
            ) {
                sourceWords.map { it.toLyricWord() }.joinLatinLyricUnits()
            } else {
                cleanedText
            }

            val hasExplicitRuby = vocal.hasRuby()
            val displayWords = if (playbackStartMs != null && !document.isPlainTextFallback) {
                buildTtmlDisplayWords(
                    sourceWords = sourceWords,
                    lineText = displayText,
                    lineStart = playbackStartMs,
                    lineEnd = effectiveEnd,
                    forceLineTiming = forceLineTiming,
                    preserveSingleRubyUnit = hasExplicitRuby
                )
            } else {
                emptyList()
            }

            val hasWordTiming = displayWords.size > 1 ||
                (displayWords.size == 1 && (displayWords[0].sourceEndMs ?: displayWords[0].displayEndMs) > displayWords[0].displayStartMs)

            val parts = if (displayWords.isNotEmpty()) {
                buildTimedPartsFromExtractedWords(displayWords, fileOffsetMs, document.isPlainTextFallback)
            } else {
                buildSourceUnitParts(vocal, isBackground, fileOffsetMs, document.isPlainTextFallback)
            }

            val rawSourceStart = if (document.isPlainTextFallback) null else rawStartMs
            val rawSourceEnd = if (document.isPlainTextFallback) null else (vocal.endMs ?: if (inheritsParagraphBounds) docLine.endMs else null)
            val shiftedStart = shiftFileOffset(playbackStartMs, fileOffsetMs)
            val shiftedSourceEnd = shiftFileOffset(rawSourceEnd, fileOffsetMs)
            val hasTiming = !document.isPlainTextFallback && (playbackStartMs != null || parts.any { it.startMs != null })
            val timeMs = shiftedStart ?: 0L
            val resolvedEnd = (shiftedSourceEnd ?: (timeMs + 4_000L)).coerceAtLeast(timeMs + 1L)

            val selectedTrans = selectCompanionTrack(
                tracks = vocal.translations,
                preferredLanguage = preferences.preferredTranslationLanguage
            )
            val selectedPron = selectCompanionTrack(
                tracks = vocal.transliterations,
                preferredLanguage = preferences.preferredTransliterationLanguage
            )
            val translationTrack = buildSelectedCompanionTrack(
                track = selectedTrans,
                stripBackgroundParens = false,
                fileOffsetMs = fileOffsetMs,
                fallbackEndMs = effectiveEnd
            )
            val pronunciationTrack = buildSelectedCompanionTrack(
                track = selectedPron,
                stripBackgroundParens = isBackground,
                fileOffsetMs = fileOffsetMs,
                fallbackEndMs = effectiveEnd
            )

            return LyricLine(
                timeMs = timeMs,
                text = displayText,
                endMs = resolvedEnd,
                id = "$groupId:v:$vocalIndex",
                groupId = groupId,
                role = if (isBackground) VocalRole.BACKGROUND else VocalRole.PRIMARY,
                paragraphIndex = pIndex,
                vocalIndex = vocalIndex,
                originalLineId = docLine.sourceXmlId ?: docLine.id,
                originalVocalId = vocal.sourceXmlId ?: vocal.id,
                agentIds = vocal.agentIds,
                agent = vocal.agentIds.firstOrNull(),
                agentName = vocal.agentIds.resolveAgentNames(agentInfo),
                sourceStartMs = rawSourceStart,
                sourceEndMs = rawSourceEnd,
                hasTiming = hasTiming,
                inferredEnd = shiftedSourceEnd == null,
                isTtml = true,
                parts = parts,
                hasExplicitWordTiming = hasWordTiming,
                hasExplicitRuby = hasExplicitRuby,
                pronunciationTrack = pronunciationTrack,
                translationTrack = translationTrack
            )
        }

        docLine.primary?.let { primary ->
            projectOne(primary, vocalIndex = 0, isBackground = false)?.let { projected += it }
        }
        docLine.backgrounds.forEachIndexed { bIndex, bg ->
            projectOne(bg, vocalIndex = bIndex + 1, isBackground = true)?.let { projected += it }
        }
    }

    if (projected.isEmpty()) return emptyList()
    return assignDuetSides(projected, agentInfo)
}

private fun projectLrcVocals(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences,
    includeUntimed: Boolean = false
): List<LyricLine> {
    val agentInfo = document.agents.associateBy { it.id }
    val fileOffsetMs = document.fileOffsetMs
    val rawEntries = mutableListOf<ProjectedLrcEntry>()

    document.lines.forEachIndexed { pIndex, line ->
        val groupId = "p:$pIndex"
        val rawLineStart = line.effectiveStartMs()
        val rawLineEnd = line.endMs ?: line.primary?.endMs

        fun buildLrcVocal(vocal: Vocal, vocalIndex: Int, isBackground: Boolean, fallbackAgent: String? = null): ProjectedLrcEntry? {
            if (isBackground && !vocal.hasPlayableBackgroundText()) return null
            val rawText = vocal.fullText()
            val cleanedText = rawText.cleanLyricText()
            if (!isBackground && preferences.ignoreHeaderTags && LyricTextFilters.isHeaderTagLine(cleanedText)) {
                return null
            }

            val childMinStart = listOfNotNull(
                vocal.units.mapNotNull { it.startMs }.minOrNull(),
                vocal.units.flatMap { it.rubies }.mapNotNull { it.startMs }.minOrNull(),
                vocal.transliterations.flatMap { it.parts }.mapNotNull { it.startMs }.minOrNull(),
                vocal.translations.flatMap { it.parts }.mapNotNull { it.startMs }.minOrNull()
            ).minOrNull()
            val explicitStart = vocal.startMs ?: if (!isBackground) rawLineStart else null
            val rawStart = when {
                explicitStart != null && childMinStart != null -> minOf(explicitStart, childMinStart)
                explicitStart != null -> explicitStart
                childMinStart != null -> childMinStart
                else -> rawLineStart
            }
            if (!document.isPlainTextFallback && !includeUntimed && rawStart == null) return null
            val rawEnd = vocal.endMs ?: if (!isBackground) rawLineEnd else null

            val words = extractLrcDisplayWords(vocal, rawEnd)
            val displayText = if (words.isNotEmpty()) words.map { it.toLyricWord() }.joinLyricText() else cleanedText
            if (displayText.isBlank() || displayText.isIgnorableLyricText()) return null

            val hasWordTiming = words.size > 1 ||
                (words.size == 1 && vocal.hasExplicitWordTiming() && !displayText.hasMultipleSingableUnits())
            val displayWords = if (hasWordTiming) alignExtractedWordsPreservingRuby(words, displayText) else emptyList()
            val parts = if (displayWords.isNotEmpty()) {
                buildTimedPartsFromExtractedWords(displayWords, fileOffsetMs, document.isPlainTextFallback)
            } else {
                buildSourceUnitParts(vocal, stripBackgroundParens = false, fileOffsetMs, document.isPlainTextFallback)
            }

            val hasExplicitRuby = vocal.hasRuby()
            val rawSourceStart = if (document.isPlainTextFallback) null else rawStart
            val rawSourceEnd = if (document.isPlainTextFallback) null else rawEnd
            val shiftedStart = shiftFileOffset(rawStart, fileOffsetMs)
            val shiftedSourceEnd = shiftFileOffset(rawSourceEnd, fileOffsetMs)
            val hasTiming = !document.isPlainTextFallback && (rawStart != null || parts.any { it.startMs != null })
            val timeMs = shiftedStart ?: 0L
            val resolvedEnd = (shiftedSourceEnd ?: (timeMs + 4_000L)).coerceAtLeast(timeMs + 1L)

            val selectedTransTrack = selectCompanionTrack(
                tracks = vocal.translations,
                preferredLanguage = preferences.preferredTranslationLanguage
            )
            val translationTrack = buildSelectedCompanionTrack(
                track = selectedTransTrack,
                stripBackgroundParens = false,
                fileOffsetMs = fileOffsetMs,
                fallbackEndMs = rawEnd
            ) ?: vocal.translations
                .mapNotNull { it.fullText().cleanLyricSecondaryText().takeUsefulSecondaryText() }
                .distinct()
                .joinToString("\n")
                .takeIf { it.isNotBlank() }
                ?.let { SelectedCompanionTrack(text = it) }

            val selectedPronTrack = selectCompanionTrack(
                tracks = vocal.transliterations,
                preferredLanguage = preferences.preferredTransliterationLanguage
            )
            val pronunciationTrack = buildSelectedCompanionTrack(
                track = selectedPronTrack,
                stripBackgroundParens = false,
                fileOffsetMs = fileOffsetMs,
                fallbackEndMs = rawEnd
            )

            val agentIds = vocal.agentIds
            return ProjectedLrcEntry(
                line = LyricLine(
                    timeMs = timeMs,
                    text = displayText,
                    endMs = resolvedEnd,
                    id = "$groupId:v:$vocalIndex",
                    groupId = groupId,
                    role = if (isBackground) VocalRole.BACKGROUND else VocalRole.PRIMARY,
                    paragraphIndex = pIndex,
                    vocalIndex = vocalIndex,
                    originalLineId = line.sourceXmlId ?: line.id,
                    originalVocalId = vocal.sourceXmlId ?: vocal.id,
                    agentIds = agentIds,
                    agent = fallbackAgent ?: agentIds.firstOrNull(),
                    agentName = agentIds.resolveAgentNames(agentInfo),
                    sourceStartMs = rawSourceStart,
                    sourceEndMs = rawSourceEnd,
                    hasTiming = hasTiming,
                    inferredEnd = shiftedSourceEnd == null,
                    isTtml = false,
                    parts = parts,
                    hasExplicitWordTiming = hasWordTiming,
                    hasExplicitRuby = hasExplicitRuby,
                    pronunciationTrack = pronunciationTrack,
                    translationTrack = translationTrack
                ),
                sourceHasExplicitWordTiming = vocal.hasExplicitWordTiming()
            )
        }

        val primaryEntry = line.primary?.let { buildLrcVocal(it, vocalIndex = 0, isBackground = false) }
        if (primaryEntry != null) {
            rawEntries += primaryEntry
        }
        val bgFallbackAgent = if (primaryEntry == null) line.primary?.agentIds?.firstOrNull() else null
        line.backgrounds.forEachIndexed { bIndex, bg ->
            buildLrcVocal(bg, vocalIndex = bIndex + 1, isBackground = true, fallbackAgent = bgFallbackAgent)
                ?.let { rawEntries += it }
        }
    }

    if (rawEntries.isEmpty()) return emptyList()

    val grouped = groupSameTimestampLrcEntries(rawEntries)
        .stripWholeLineOnlyWordTimingOnParts()
    return if (agentInfo.isNotEmpty()) assignDuetSides(grouped, agentInfo) else grouped
}

private fun projectGenericVocals(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences,
    includeUntimed: Boolean = false
): List<LyricLine> {
    val agentInfo = document.agents.associateBy { it.id }
    val fileOffsetMs = document.fileOffsetMs
    val lines = mutableListOf<LyricLine>()

    fun extractGenericWords(vocal: Vocal, lineEnd: Long?): List<ExtractedTimedWord> {
        if (!vocal.hasExplicitWordTiming()) return emptyList()
        val result = mutableListOf<ExtractedTimedWord>()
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
            val uEnd = u.endMs ?: vocal.endMs ?: lineEnd ?: uStart
            val text = if (pendingPrefix.isNotEmpty() && u.text.firstOrNull()?.isWhitespace() != true) {
                pendingPrefix + u.text
            } else {
                u.text
            }
            pendingPrefix = ""
            result += ExtractedTimedWord(
                text = text,
                sourceStartMs = u.startMs,
                sourceEndMs = u.endMs,
                displayStartMs = uStart,
                displayEndMs = uEnd.coerceAtLeast(uStart),
                ruby = u.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) }
            )
        }
        return result
    }

    document.lines.forEachIndexed { pIndex, line ->
        val groupId = "p:$pIndex"
        val rawLineStart = line.effectiveStartMs()
        val rawLineEnd = line.endMs ?: line.primary?.endMs

        fun buildGenericVocal(vocal: Vocal, vocalIndex: Int, isBackground: Boolean): LyricLine? {
            if (isBackground && !vocal.hasPlayableBackgroundText()) return null
            if (!isBackground && !vocal.hasPlayablePrimaryText(preferences.ignoreHeaderTags)) return null
            val displayText = vocal.fullText()
            if (displayText.isBlank()) return null

            val words = extractGenericWords(vocal, rawLineEnd)
            val childMinStart = words.mapNotNull { it.sourceStartMs }.minOrNull()
            val explicitStart = vocal.startMs ?: if (!isBackground) rawLineStart else null
            val rawStart = when {
                explicitStart != null && childMinStart != null -> minOf(explicitStart, childMinStart)
                explicitStart != null -> explicitStart
                childMinStart != null -> childMinStart
                else -> rawLineStart
            }
            val rawEnd = vocal.endMs ?: if (!isBackground) rawLineEnd else null
            val hasWordTiming = words.size > 1 ||
                (words.size == 1 && (words[0].sourceEndMs ?: words[0].displayEndMs) > words[0].displayStartMs)
            val parts = if (words.isNotEmpty() && !document.isPlainTextFallback) {
                buildTimedPartsFromExtractedWords(words, fileOffsetMs, document.isPlainTextFallback)
            } else {
                buildSourceUnitParts(vocal, stripBackgroundParens = false, fileOffsetMs, document.isPlainTextFallback)
            }

            val hasExplicitRuby = vocal.hasRuby()
            val rawSourceStart = if (document.isPlainTextFallback) null else rawStart
            val rawSourceEnd = if (document.isPlainTextFallback) null else rawEnd
            val shiftedStart = shiftFileOffset(rawStart, fileOffsetMs)
            val shiftedSourceEnd = shiftFileOffset(rawSourceEnd, fileOffsetMs)
            val hasTiming = !document.isPlainTextFallback && (rawStart != null || parts.any { it.startMs != null })
            val timeMs = shiftedStart ?: 0L
            val resolvedEnd = (shiftedSourceEnd ?: (timeMs + 4_000L)).coerceAtLeast(timeMs + 1L)

            val selectedTrans = selectCompanionTrack(vocal.translations, preferences.preferredTranslationLanguage)
            val selectedPron = selectCompanionTrack(vocal.transliterations, preferences.preferredTransliterationLanguage)
            val translationTrack = buildSelectedCompanionTrack(
                track = selectedTrans,
                stripBackgroundParens = false,
                fileOffsetMs = fileOffsetMs,
                fallbackEndMs = rawEnd
            )
            val pronunciationTrack = buildSelectedCompanionTrack(
                track = selectedPron,
                stripBackgroundParens = false,
                fileOffsetMs = fileOffsetMs,
                fallbackEndMs = rawEnd
            )

            val agentIds = vocal.agentIds
            return LyricLine(
                timeMs = timeMs,
                text = displayText,
                endMs = resolvedEnd,
                id = "$groupId:v:$vocalIndex",
                groupId = groupId,
                role = if (isBackground) VocalRole.BACKGROUND else VocalRole.PRIMARY,
                paragraphIndex = pIndex,
                vocalIndex = vocalIndex,
                originalLineId = line.sourceXmlId ?: line.id,
                originalVocalId = vocal.sourceXmlId ?: vocal.id,
                agentIds = agentIds,
                agent = agentIds.firstOrNull(),
                agentName = agentIds.resolveAgentNames(agentInfo),
                sourceStartMs = rawSourceStart,
                sourceEndMs = rawSourceEnd,
                hasTiming = hasTiming,
                inferredEnd = shiftedSourceEnd == null,
                isTtml = false,
                parts = parts,
                hasExplicitWordTiming = hasWordTiming,
                hasExplicitRuby = hasExplicitRuby,
                pronunciationTrack = pronunciationTrack,
                translationTrack = translationTrack
            )
        }

        line.primary?.let { primary ->
            buildGenericVocal(primary, vocalIndex = 0, isBackground = false)?.let { lines += it }
        }
        line.backgrounds.forEachIndexed { bIndex, bg ->
            buildGenericVocal(bg, vocalIndex = bIndex + 1, isBackground = true)?.let { lines += it }
        }
    }

    if (lines.isEmpty()) return emptyList()
    val cleaned = lines.stripWholeLineOnlyWordTimingOnParts()
    return assignDuetSides(cleaned, agentInfo)
}

private fun List<LyricLine>.stripWholeLineOnlyWordTimingOnParts(): List<LyricLine> =
    map { line ->
        if (line.hasExplicitWordTiming &&
            line.parts.count { it.startMs != null && it.text.isNotBlank() } == 1 &&
            line.text.hasMultipleSingableUnits() &&
            !line.hasExplicitRuby
        ) {
            line.copy(hasExplicitWordTiming = false)
        } else {
            line
        }
    }

private fun extractLrcDisplayWords(vocal: Vocal, fallbackEnd: Long?): List<ExtractedTimedWord> {
    if (!vocal.hasExplicitWordTiming()) return emptyList()
    val result = mutableListOf<ExtractedTimedWord>()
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
        val nextStart = vocal.units.drop(idx + 1).firstOrNull { !it.isLineBreak && it.startMs != null }?.startMs
        val displayEnd = unit.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEnd?.takeIf { it > start }
            ?: start
        result += ExtractedTimedWord(
            text = text,
            sourceStartMs = unit.startMs,
            sourceEndMs = unit.endMs,
            displayStartMs = start,
            displayEndMs = displayEnd.coerceAtLeast(start),
            ruby = unit.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) }
        )
    }
    return result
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

private fun extractVocalTimedWords(
    vocal: Vocal,
    fallbackEndMs: Long?,
    stripBackgroundParens: Boolean
): List<ExtractedTimedWord> {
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
        val displayEnd = unit.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs?.takeIf { it > start }
            ?: start
        ExtractedTimedWord(
            text = text,
            sourceStartMs = unit.startMs,
            sourceEndMs = unit.endMs,
            displayStartMs = start,
            displayEndMs = displayEnd.coerceAtLeast(start),
            ruby = unit.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) }
        )
    }
}

private fun buildTtmlDisplayWords(
    sourceWords: List<ExtractedTimedWord>,
    lineText: String,
    lineStart: Long,
    lineEnd: Long?,
    forceLineTiming: Boolean,
    preserveSingleRubyUnit: Boolean
): List<ExtractedTimedWord> {
    if (lineText.isBlank() || forceLineTiming || sourceWords.isEmpty()) return emptyList()
    val aligned = alignExtractedWordsPreservingRuby(sourceWords, lineText)
        .moveTrailingSpacesToFollowingExtractedWord()
    val onlyWord = aligned.singleOrNull() ?: return aligned
    if (preserveSingleRubyUnit && onlyWord.ruby.isNotEmpty()) return aligned
    val sameText = onlyWord.text.cleanLyricText() == lineText.cleanLyricText()
    val sameStart = abs(onlyWord.displayStartMs - lineStart) <= 25L
    val sameEnd = lineEnd == null || abs(onlyWord.displayEndMs - lineEnd) <= 25L
    return if (sameText && sameStart && sameEnd && lineText.hasMultipleSingableUnits()) emptyList() else aligned
}

private fun alignExtractedWordsPreservingRuby(
    sourceWords: List<ExtractedTimedWord>,
    lineText: String
): List<ExtractedTimedWord> {
    val normalized = sourceWords.map { it.toLyricWord() }.toDisplayWords(lineText)
    if (normalized.size == sourceWords.size) {
        return normalized.mapIndexed { index, word ->
            val src = sourceWords[index]
            src.copy(
                text = word.text,
                displayStartMs = word.startMs,
                displayEndMs = word.endMs
            )
        }
    }
    if (sourceWords.any { it.ruby.isNotEmpty() }) return sourceWords
    return normalized.map { word ->
        val matchedEnd = sourceWords.lastOrNull { it.sourceEndMs == word.endMs }?.sourceEndMs
        val matchedStart = sourceWords.firstOrNull { it.sourceStartMs == word.startMs }?.sourceStartMs ?: word.startMs
        ExtractedTimedWord(
            text = word.text,
            sourceStartMs = matchedStart,
            sourceEndMs = matchedEnd,
            displayStartMs = word.startMs,
            displayEndMs = word.endMs,
            ruby = word.ruby
        )
    }
}

private fun List<ExtractedTimedWord>.moveTrailingSpacesToFollowingExtractedWord(): List<ExtractedTimedWord> {
    var pendingSpace = ""
    return map { word ->
        val textWithoutTrailingSpace = word.text.trimEnd(Char::isWhitespace)
        val trailingSpace = word.text.substring(textWithoutTrailingSpace.length)
        val adjusted = word.copy(text = pendingSpace + textWithoutTrailingSpace)
        pendingSpace = trailingSpace
        adjusted
    }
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
