package com.ella.music.data.lyrics.lrc

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.parser.lrcGenericMetaPattern
import kotlin.math.abs

/**
 * Structured outcome for LRC / ELRC reading.
 *
 * Distinguishes:
 * - [UnrecognizedPlainText]: No recognized LRC/ELRC timestamps or `[bg:...]` syntax were found.
 *   Only this outcome may fall back to plain-text preview loading.
 * - [Parsed]: Valid LRC/ELRC syntax was recognized, even if the document contains only symbol
 *   placeholders (`♪`, `……`) or empty timestamp markers (in which case `document.isPlayable()`
 *   is `false`, so automatic source selection skips it without falling back to `PLAIN_TEXT`).
 */
internal sealed interface LrcReadOutcome {
    data object UnrecognizedPlainText : LrcReadOutcome
    data class Parsed(val loaded: LoadedLyrics) : LrcReadOutcome
}

/**
 * Shared structured reader for both standard LRC and Enhanced LRC (ELRC).
 *
 * Preserves source structure on the **file timeline** without playback heuristics:
 * - No sorting, no clamping to 0, no applying `offset` (stored separately in `fileOffsetMs`)
 * - No filtering of `♪` / `……` placeholders, no deduplicating or merging same-timestamp lines
 * - No estimating missing word/line durations, no adding synthetic spaces, no guessing language
 * - Preserves millisecond precision, multi-timestamp expansion in order, explicit `v1`/`v2` agents,
 *   `[bg:...]` background vocals, untimed companion lines, standalone end-markers, `<t>` and `[t]`
 *   word markers, explicit spaces/gaps, and metadata headers.
 */
internal object LrcDocumentReader {

    internal val lrcTimePattern = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,6}))?]""")
    private val lrcMetaPattern = Regex("""^\[(ti|ar|al|by|offset|re|ve):\s*(.*)]$""", RegexOption.IGNORE_CASE)
    private val genericMetaKeyValuePattern = Regex("""^\[(?!bg:)([A-Za-z][A-Za-z0-9 _\-]*):\s*(.*)]$""", RegexOption.IGNORE_CASE)
    private val backgroundLinePattern = Regex("""^\[bg:\s*(.*)]$""", RegexOption.IGNORE_CASE)
    private val timedWordMarkerPattern = Regex("""<([^>]+)>|\[([^\]]+)]""")
    private val timestampOnlyPattern = Regex("""\d+(?::\d{1,2}){1,2}(?:[.:]\d{1,6})?""")
    private val agentPrefixPattern = Regex("""^(v[12])\s*[:：]\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val bracketAgentPrefixPattern = Regex("""^\[(v[12])]\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val enhancedAgentPrefixPattern = Regex(
        """^(\s*(?:<\d{1,3}:\d{1,2}(?:[.:]\d{1,6})?>|\[\d{1,3}:\d{1,2}(?:[.:]\d{1,6})?])\s*)(v[12])\s*[:：]\s*""",
        RegexOption.IGNORE_CASE
    )

    fun read(
        rawContent: String,
        source: LyricSource = LyricSource.InMemory,
        formatHint: LyricFormat? = null
    ): LrcReadOutcome {
        if (rawContent.isBlank()) return LrcReadOutcome.UnrecognizedPlainText

        val normalizedInput = rawContent.removePrefix("\uFEFF")
        val rawLines = normalizedInput.split('\n').map { it.removeSuffix("\r") }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var fileOffsetMs = 0L
        val customEntries = mutableListOf<Pair<String, String>>()
        val agents = LinkedHashMap<String, LyricAgent>()
        val lines = mutableListOf<DocumentLine>()
        val findings = mutableListOf<ReadFinding>()
        var companionTargetIndexes = emptyList<Int>()

        var sawLrcTimestamp = false
        var sawBackgroundSyntax = false
        var sawWordTiming = false
        var lineCounter = 0

        fun registerAgent(agentId: String?) {
            if (agentId.isNullOrBlank()) return
            if (agentId !in agents) {
                agents[agentId] = LyricAgent(id = agentId, type = "person")
            }
        }

        rawLines.forEachIndexed { rawLineIdx, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                companionTargetIndexes = emptyList()
                return@forEachIndexed
            }

            // 1. Standard LRC metadata headers: [ti:], [ar:], [al:], [offset:], [by:], [re:], [ve:]
            lrcMetaPattern.matchEntire(trimmed)?.let { match ->
                val key = match.groupValues[1].lowercase()
                val value = match.groupValues[2].trim()
                when (key) {
                    "ti" -> title = value
                    "ar" -> artist = value
                    "al" -> album = value
                    "offset" -> {
                        val parsedOffset = value.toLongOrNull()
                        if (parsedOffset != null) {
                            fileOffsetMs = parsedOffset
                        } else if (value.isNotEmpty()) {
                            findings += ReadFinding(
                                code = ReadFindingCode.PARSE_ERROR,
                                lineIndex = rawLineIdx,
                                detail = "Unparseable LRC [offset:] header",
                                blocksInPlaceOverwrite = true
                            )
                        }
                    }
                    else -> customEntries += key to value
                }
                companionTargetIndexes = emptyList()
                return@forEachIndexed
            }

            // 2. Standalone timestamp-only end marker: [00:02.00] or [00:02.00][00:03.00]
            parseTimestampOnlyLine(trimmed, rawLineIdx, findings)?.let { endMs ->
                sawLrcTimestamp = true
                applyLineEnd(lines, companionTargetIndexes, endMs)
                companionTargetIndexes = emptyList()
                return@forEachIndexed
            }

            // 3. Conventional placeholder end-marker: [00:02.00]// or [00:02.00]／／
            val leadingForPlaceholder = trimmed.leadingLrcTimeMatches()
            if (leadingForPlaceholder.isNotEmpty()) {
                val afterLeading = trimmed.substring(leadingForPlaceholder.last().range.last + 1).trim()
                val strippedPlaceholders = lrcTimePattern.replace(afterLeading, "").replace(Regex("""\s+"""), "")
                if (strippedPlaceholders == "//" || strippedPlaceholders == "／／") {
                    sawLrcTimestamp = true
                    val lastMatch = lrcTimePattern.findAll(trimmed).last()
                    val endMs = parseLrcTime(lastMatch.groupValues, rawLineIdx, findings)
                    if (endMs > 0L) {
                        applyLineEnd(lines, companionTargetIndexes, endMs)
                    }
                    companionTargetIndexes = emptyList()
                    return@forEachIndexed
                }
            }

            // 4. Standalone [bg:...] line without leading [mm:ss.cc]
            backgroundLinePattern.matchEntire(trimmed)?.let { match ->
                sawBackgroundSyntax = true
                val inner = match.groupValues[1].trim()
                val (agent, content) = extractAgent(inner)
                registerAgent(agent)
                val parsedBody = parseBody(
                    content = content,
                    lineStartMs = 0L,
                    hasExplicitLineStart = false,
                    rawLineIdx = rawLineIdx,
                    findings = findings
                )
                if (parsedBody.hasWordTiming) sawWordTiming = true
                val bgStart = parsedBody.inferredStartMs
                val bgEnd = parsedBody.explicitEndMs
                val bgVocal = Vocal(
                    id = "lrc-bg-${lineCounter++}",
                    agentIds = listOfNotNull(agent),
                    startMs = bgStart,
                    endMs = bgEnd,
                    units = parsedBody.units
                )
                val validTargets = companionTargetIndexes.filter { idx ->
                    lines.getOrNull(idx)?.primary != null
                }
                when {
                    validTargets.size == 1 -> {
                        val targetIdx = validTargets.single()
                        val target = lines[targetIdx]
                        lines[targetIdx] = target.copy(backgrounds = target.backgrounds + bgVocal)
                    }
                    validTargets.size > 1 -> {
                        findings += ReadFinding(
                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                            lineIndex = rawLineIdx,
                            detail = "Ambiguous background attachment after multi-start expansion",
                            blocksInPlaceOverwrite = true
                        )
                        lines += DocumentLine(
                            id = "lrc-line-${lineCounter++}",
                            startMs = bgStart,
                            endMs = bgEnd,
                            primary = null,
                            backgrounds = listOf(bgVocal)
                        )
                    }
                    else -> {
                        lines += DocumentLine(
                            id = "lrc-line-${lineCounter++}",
                            startMs = bgStart,
                            endMs = bgEnd,
                            primary = null,
                            backgrounds = listOf(bgVocal)
                        )
                        companionTargetIndexes = emptyList()
                    }
                }
                return@forEachIndexed
            }

            // 5. Other generic metadata header tags (e.g. [length:...], [kana:...], [trans:...])
            if (lrcGenericMetaPattern.matches(trimmed) && !trimmed.startsWith("[bg:", ignoreCase = true)) {
                genericMetaKeyValuePattern.matchEntire(trimmed)?.let { match ->
                    customEntries += match.groupValues[1].trim() to match.groupValues[2].trim()
                }
                companionTargetIndexes = emptyList()
                return@forEachIndexed
            }

            // 6. Standard timed LRC / ELRC line(s): [00:01.00]... or [00:01.00][00:03.00]...
            val leadingTimes = trimmed.leadingLrcTimeMatches()
            if (leadingTimes.isNotEmpty()) {
                sawLrcTimestamp = true
                val contentStart = leadingTimes.last().range.last + 1
                val rawBody = trimmed.substring(contentStart)
                val bodyTrimmed = rawBody.trim()
                if (bodyTrimmed.isEmpty()) {
                    companionTargetIndexes = emptyList()
                    return@forEachIndexed
                }

                val embeddedBg = backgroundLinePattern.matchEntire(bodyTrimmed)
                if (embeddedBg != null) {
                    sawBackgroundSyntax = true
                    val inner = embeddedBg.groupValues[1].trim()
                    val (agent, content) = extractAgent(inner)
                    registerAgent(agent)
                    val validTargets = companionTargetIndexes.filter { idx ->
                        lines.getOrNull(idx)?.primary != null
                    }
                    val parsedTimes = resolveLeadingTimestamps(leadingTimes, content, rawLineIdx, findings)
                    var attachedAll = true
                    parsedTimes.forEach { ts ->
                        val parsedBody = parseBody(
                            content = content,
                            lineStartMs = 0L,
                            hasExplicitLineStart = false,
                            rawLineIdx = rawLineIdx,
                            findings = findings
                        )
                        if (parsedBody.hasWordTiming) sawWordTiming = true
                        val bgStart = parsedBody.inferredStartMs ?: ts
                        val bgEnd = parsedBody.explicitEndMs
                        val bgVocal = Vocal(
                            id = "lrc-bg-${lineCounter++}",
                            agentIds = listOfNotNull(agent),
                            startMs = bgStart,
                            endMs = bgEnd,
                            units = parsedBody.units
                        )
                        val matchingTargets = validTargets.filter { idx ->
                            lines[idx].effectiveStartMs() == ts
                        }
                        when {
                            matchingTargets.size == 1 -> {
                                val targetIdx = matchingTargets.single()
                                val target = lines[targetIdx]
                                lines[targetIdx] = target.copy(backgrounds = target.backgrounds + bgVocal)
                            }
                            matchingTargets.size > 1 -> {
                                attachedAll = false
                                findings += ReadFinding(
                                    code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                                    lineIndex = rawLineIdx,
                                    timeMs = ts,
                                    detail = "Ambiguous background attachment after multi-start expansion",
                                    blocksInPlaceOverwrite = true
                                )
                                lines += DocumentLine(
                                    id = "lrc-line-${lineCounter++}",
                                    startMs = bgStart,
                                    endMs = bgEnd,
                                    primary = null,
                                    backgrounds = listOf(bgVocal)
                                )
                            }
                            else -> {
                                attachedAll = false
                                lines += DocumentLine(
                                    id = "lrc-line-${lineCounter++}",
                                    startMs = bgStart,
                                    endMs = bgEnd,
                                    primary = null,
                                    backgrounds = listOf(bgVocal)
                                )
                            }
                        }
                    }
                    if (!attachedAll) {
                        companionTargetIndexes = emptyList()
                    }
                    return@forEachIndexed
                }

                // Primary vocal line (possibly expanded across multiple leading timestamps)
                val (agent, bodyWithoutAgent) = extractAgent(bodyTrimmed)
                registerAgent(agent)
                val parsedTimes = resolveLeadingTimestamps(leadingTimes, bodyWithoutAgent, rawLineIdx, findings)
                val addedIndexes = mutableListOf<Int>()
                parsedTimes.forEach { ts ->
                    val parsedBody = parseBody(
                        content = bodyWithoutAgent,
                        lineStartMs = ts,
                        hasExplicitLineStart = true,
                        rawLineIdx = rawLineIdx,
                        findings = findings
                    )
                    if (parsedBody.hasWordTiming) sawWordTiming = true
                    val vocal = Vocal(
                        id = "lrc-v-${lineCounter++}",
                        agentIds = listOfNotNull(agent),
                        startMs = ts,
                        endMs = parsedBody.explicitEndMs,
                        units = parsedBody.units
                    )
                    addedIndexes += lines.size
                    lines += DocumentLine(
                        id = "lrc-line-${lineCounter++}",
                        startMs = ts,
                        endMs = parsedBody.explicitEndMs,
                        primary = vocal
                    )
                }
                companionTargetIndexes = addedIndexes
                return@forEachIndexed
            }

            // 7. Untimed line following a timed line -> untimed companion track (e.g. translation)
            if (companionTargetIndexes.isNotEmpty()) {
                val (_, companionContent) = extractPlainAgent(trimmed)
                val companionText = companionContent.trim()
                if (companionText.isNotEmpty()) {
                    var attachedToPrimary = false
                    companionTargetIndexes.forEach { idx ->
                        val target = lines.getOrNull(idx) ?: return@forEach
                        val primary = target.primary
                        if (primary != null) {
                            val track = CompanionTrack(
                                kind = CompanionKind.TRANSLATION,
                                origin = CompanionOrigin.MERGED_LINE,
                                order = primary.translations.size,
                                rawText = companionText
                            )
                            lines[idx] = target.copy(
                                primary = primary.copy(translations = primary.translations + track)
                            )
                            attachedToPrimary = true
                        }
                    }
                    if (attachedToPrimary) {
                        return@forEachIndexed
                    }
                }
            }

            findings += ReadFinding(
                code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                lineIndex = rawLineIdx,
                detail = "Orphan untimed text at line ${rawLineIdx + 1} has no timed parent line",
                blocksInPlaceOverwrite = true
            )
            companionTargetIndexes = emptyList()
        }

        if (!sawLrcTimestamp && !sawBackgroundSyntax) {
            return LrcReadOutcome.UnrecognizedPlainText
        }

        val resolvedFormat = when {
            sawWordTiming -> LyricFormat.ELRC
            formatHint == LyricFormat.ELRC -> LyricFormat.ELRC
            else -> LyricFormat.LRC
        }
        val timingKind = when {
            sawWordTiming -> LyricTimingKind.WORD
            lines.any { it.effectiveStartMs() != null } -> LyricTimingKind.LINE
            else -> LyricTimingKind.NONE
        }

        val document = LyricDocument(
            sourceFormat = resolvedFormat,
            timingKind = timingKind,
            metadata = LyricMetadata(
                title = title,
                artist = artist,
                album = album,
                customEntries = customEntries
            ),
            fileOffsetMs = fileOffsetMs,
            agents = agents.values.toList(),
            lines = lines,
            isSynthesizedFromAdapter = false
        )

        return LrcReadOutcome.Parsed(
            LoadedLyrics(
                document = document,
                source = source,
                findings = findings
            )
        )
    }

    private data class ParsedBody(
        val units: List<TextUnit>,
        val hasWordTiming: Boolean,
        val inferredStartMs: Long?,
        val explicitEndMs: Long?
    )

    private data class InlineMarker(
        val startIndex: Int,
        val endIndex: Int,
        val timeMs: Long,
        val isAngleBracket: Boolean
    )

    private fun extractInlineMarkers(
        content: String,
        rawLineIdx: Int,
        findings: MutableList<ReadFinding>?
    ): List<InlineMarker> = timedWordMarkerPattern.findAll(content)
        .mapNotNull { match ->
            val angleValue = match.groupValues.getOrNull(1).orEmpty()
            val bracketValue = match.groupValues.getOrNull(2).orEmpty()
            val isAngle = angleValue.isNotEmpty()
            val rawTime = (if (isAngle) angleValue else bracketValue).trim()
            if (!timestampOnlyPattern.matches(rawTime.replace(',', '.'))) return@mapNotNull null
            val timeMs = parseFlexibleTimeMs(rawTime, rawLineIdx, findings)
            InlineMarker(
                startIndex = match.range.first,
                endIndex = match.range.last + 1,
                timeMs = timeMs,
                isAngleBracket = isAngle
            )
        }
        .toList()

    private fun resolveLeadingTimestamps(
        leadingTimes: List<MatchResult>,
        body: String,
        rawLineIdx: Int,
        findings: MutableList<ReadFinding>
    ): List<Long> {
        if (leadingTimes.size > 1 && extractInlineMarkers(body, -1, null).isNotEmpty()) {
            val firstTs = parseLrcTime(leadingTimes.first().groupValues, rawLineIdx, findings)
            findings += ReadFinding(
                code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                lineIndex = rawLineIdx,
                timeMs = firstTs,
                detail = "Ambiguous mixed multi-start and inline timing",
                blocksInPlaceOverwrite = true
            )
            return listOf(firstTs)
        }
        return leadingTimes.map { parseLrcTime(it.groupValues, rawLineIdx, findings) }
    }

    private fun parseBody(
        content: String,
        lineStartMs: Long,
        hasExplicitLineStart: Boolean,
        rawLineIdx: Int,
        findings: MutableList<ReadFinding>
    ): ParsedBody {
        val markers = extractInlineMarkers(content, rawLineIdx, findings)

        if (markers.isEmpty()) {
            return ParsedBody(
                units = listOf(TextUnit(text = content, hasExplicitTiming = false)),
                hasWordTiming = false,
                inferredStartMs = if (hasExplicitLineStart) lineStartMs else null,
                explicitEndMs = null
            )
        }

        // Case: single trailing bracket end-timestamp on an otherwise plain line, e.g.
        // `[00:01.00]Hello[00:02.00]`. Only sets explicit line end without upgrading to word timing.
        if (markers.size == 1 && !markers[0].isAngleBracket && hasExplicitLineStart) {
            val only = markers[0]
            val before = content.substring(0, only.startIndex)
            val after = content.substring(only.endIndex)
            if (before.isNotBlank() && after.isBlank()) {
                val endMs = if (only.timeMs >= lineStartMs) {
                    only.timeMs
                } else {
                    findings += ReadFinding(
                        code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                        lineIndex = rawLineIdx,
                        timeMs = lineStartMs,
                        detail = "Trailing line end timestamp precedes line start",
                        blocksInPlaceOverwrite = true
                    )
                    null
                }
                return ParsedBody(
                    units = listOf(TextUnit(text = before, hasExplicitTiming = false)),
                    hasWordTiming = false,
                    inferredStartMs = lineStartMs,
                    explicitEndMs = endMs
                )
            }
        }

        // Relative timing detection (matches existing EnhancedLrcRegressionTest behavior):
        // e.g. `[00:10.000]Lead <00:00.500>word<00:01.000>end`
        val relativeTiming = hasExplicitLineStart &&
            markers.first().timeMs < lineStartMs &&
            abs(markers.first().timeMs - lineStartMs) > 2_000L

        val units = mutableListOf<TextUnit>()
        var activeStart: Long? = if (relativeTiming) 0L else if (hasExplicitLineStart) lineStartMs else null
        var textStart = 0
        var lastExplicitEnd: Long? = null
        var sawBackwardMarker = false

        markers.forEach { marker ->
            val segment = content.substring(textStart, marker.startIndex)
            val currentStart = activeStart
            if (currentStart != null && marker.timeMs < currentStart) {
                sawBackwardMarker = true
                if (segment.isNotEmpty()) {
                    // Preserve readable text without collapsing or producing an invalid negative span.
                    units += TextUnit(
                        text = segment,
                        startMs = currentStart,
                        endMs = currentStart,
                        hasExplicitTiming = segment.isNotBlank()
                    )
                }
                activeStart = marker.timeMs
                textStart = marker.endIndex
                return@forEach
            }

            if (segment.isNotEmpty()) {
                val unitStart = currentStart
                val unitEnd = marker.timeMs
                if (segment.isBlank()) {
                    // Preserve explicit inter-word whitespace (including timed gaps).
                    units += TextUnit(
                        text = segment,
                        startMs = unitStart,
                        endMs = unitEnd,
                        hasExplicitTiming = false
                    )
                } else {
                    units += TextUnit(
                        text = segment,
                        startMs = unitStart,
                        endMs = unitEnd,
                        hasExplicitTiming = unitStart != null
                    )
                }
                lastExplicitEnd = maxOf(lastExplicitEnd ?: unitEnd, unitEnd)
            } else if (currentStart != null && marker.timeMs > currentStart) {
                lastExplicitEnd = maxOf(lastExplicitEnd ?: marker.timeMs, marker.timeMs)
            }

            activeStart = marker.timeMs
            textStart = marker.endIndex
        }

        val tail = content.substring(textStart)
        if (tail.isNotEmpty()) {
            val unitStart = activeStart
            if (tail.isBlank()) {
                units += TextUnit(text = tail, startMs = unitStart, endMs = null, hasExplicitTiming = false)
            } else {
                units += TextUnit(
                    text = tail,
                    startMs = unitStart,
                    endMs = null,
                    hasExplicitTiming = unitStart != null
                )
            }
        } else if (markers.isNotEmpty()) {
            // Trailing marker with no text after it closes the line end.
            val finalTime = markers.last().timeMs
            if (lastExplicitEnd == null || finalTime >= lastExplicitEnd!!) {
                lastExplicitEnd = finalTime
            }
        }

        val shiftedUnits = if (relativeTiming) {
            units.map { u ->
                u.copy(
                    startMs = u.startMs?.plus(lineStartMs),
                    endMs = u.endMs?.plus(lineStartMs)
                )
            }
        } else {
            units
        }
        if (sawBackwardMarker) {
            findings += ReadFinding(
                code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                lineIndex = rawLineIdx,
                timeMs = if (hasExplicitLineStart) lineStartMs else shiftedUnits.mapNotNull { it.startMs }.minOrNull(),
                detail = "Overlapping or backward inline word timestamp in LRC/ELRC",
                blocksInPlaceOverwrite = true
            )
        }
        val resolvedExplicitEnd = if (tail.isNotBlank()) null else lastExplicitEnd
        val shiftedEnd = if (relativeTiming) resolvedExplicitEnd?.plus(lineStartMs) else resolvedExplicitEnd
        val inferredStart = if (hasExplicitLineStart) {
            lineStartMs
        } else {
            shiftedUnits.mapNotNull { it.startMs }.minOrNull()
        }

        val hasExplicitTimedUnit = shiftedUnits.any { it.hasExplicitTiming && it.text.isNotBlank() }
        return ParsedBody(
            units = shiftedUnits.ifEmpty { listOf(TextUnit(text = content, hasExplicitTiming = false)) },
            hasWordTiming = hasExplicitTimedUnit,
            inferredStartMs = inferredStart,
            explicitEndMs = shiftedEnd
        )
    }

    private fun applyLineEnd(
        lines: MutableList<DocumentLine>,
        targetIndexes: List<Int>,
        endMs: Long
    ) {
        targetIndexes.forEach { idx ->
            val line = lines.getOrNull(idx) ?: return@forEach
            val startMs = line.effectiveStartMs() ?: return@forEach
            if (endMs > startMs) {
                val updatedPrimary = line.primary?.let { p ->
                    if (p.endMs == null || endMs > p.endMs) p.copy(endMs = endMs) else p
                }
                val updatedLineEnd = if (line.endMs == null || endMs > line.endMs) endMs else line.endMs
                lines[idx] = line.copy(
                    endMs = updatedLineEnd,
                    primary = updatedPrimary
                )
            }
        }
    }

    private fun extractAgent(text: String): Pair<String?, String> {
        val (plainAgent, plainBody) = extractPlainAgent(text)
        if (plainAgent != null) return plainAgent to plainBody
        val enhancedMatch = enhancedAgentPrefixPattern.find(text) ?: return null to text
        val agent = enhancedMatch.groupValues[2].lowercase()
        val body = enhancedMatch.groupValues[1] + text.substring(enhancedMatch.range.last + 1)
        return agent to body
    }

    private fun extractPlainAgent(text: String): Pair<String?, String> {
        agentPrefixPattern.matchEntire(text)?.let { match ->
            return match.groupValues[1].lowercase() to match.groupValues[2]
        }
        bracketAgentPrefixPattern.matchEntire(text)?.let { match ->
            return match.groupValues[1].lowercase() to match.groupValues[2]
        }
        return null to text
    }

    private fun parseTimestampOnlyLine(
        line: String,
        rawLineIdx: Int,
        findings: MutableList<ReadFinding>
    ): Long? {
        val times = lrcTimePattern.findAll(line).toList()
        if (times.isEmpty()) return null
        var cursor = 0
        times.forEach { match ->
            if (line.substring(cursor, match.range.first).isNotBlank()) return null
            cursor = match.range.last + 1
        }
        if (line.substring(cursor).isNotBlank()) return null
        return parseLrcTime(times.last().groupValues, rawLineIdx, findings)
    }

    private fun String.leadingLrcTimeMatches(): List<MatchResult> {
        val result = mutableListOf<MatchResult>()
        var cursor = 0
        lrcTimePattern.findAll(this).forEach { match ->
            if (substring(cursor, match.range.first).isNotBlank()) return result
            result += match
            cursor = match.range.last + 1
        }
        return result
    }

    internal fun parseLrcTime(
        groups: List<String>,
        rawLineIdx: Int = -1,
        findings: MutableList<ReadFinding>? = null
    ): Long {
        val minutes = groups[1].toLongOrNull() ?: 0L
        val seconds = groups[2].toLongOrNull() ?: 0L
        val fracRaw = groups.getOrNull(3).orEmpty()
        val millis = parseFractionToMs(fracRaw, rawLineIdx, findings)
        return minutes * 60_000L + seconds * 1_000L + millis
    }

    private fun parseFlexibleTimeMs(
        raw: String,
        rawLineIdx: Int,
        findings: MutableList<ReadFinding>?
    ): Long {
        val value = raw.trim().replace(',', '.')
        val parts = value.split(':')
        fun secondsMs(part: String): Long {
            val pieces = part.split('.')
            val seconds = pieces.getOrNull(0)?.toLongOrNull()?.times(1_000L) ?: 0L
            val fracRaw = pieces.getOrNull(1).orEmpty()
            return seconds + parseFractionToMs(fracRaw, rawLineIdx, findings)
        }
        return when (parts.size) {
            1 -> secondsMs(parts[0])
            2 -> (parts[0].toLongOrNull() ?: 0L) * 60_000L + secondsMs(parts[1])
            3 -> (parts[0].toLongOrNull() ?: 0L) * 3_600_000L +
                (parts[1].toLongOrNull() ?: 0L) * 60_000L +
                secondsMs(parts[2])
            else -> 0L
        }
    }

    private fun parseFractionToMs(
        fracRaw: String,
        rawLineIdx: Int,
        findings: MutableList<ReadFinding>?
    ): Long {
        if (fracRaw.length > 3 && fracRaw.substring(3).any { it != '0' }) {
            findings?.add(
                ReadFinding(
                    code = ReadFindingCode.SUB_MILLISECOND_PRECISION,
                    lineIndex = rawLineIdx.takeIf { it >= 0 },
                    detail = "Sub-millisecond timestamp precision truncated to milliseconds",
                    blocksInPlaceOverwrite = false
                )
            )
        }
        return when (fracRaw.length) {
            0 -> 0L
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
    }
}
