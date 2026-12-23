package com.ella.music.ui.player

import com.ella.music.data.lyrics.display.hasSingableContent
import com.ella.music.data.lyrics.display.visibleSingableGraphemeCount
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.data.parser.needsPhoneticAnnotation
import kotlin.math.abs

private val prepGraphemeRegex = Regex("\\X")

internal sealed interface SegmentTiming {
    data object Static : SegmentTiming
    data class Timed(val startMs: Long, val endMs: Long) : SegmentTiming {
        init {
            require(endMs >= startMs) { "Timed segment endMs ($endMs) must be >= startMs ($startMs)" }
        }
    }
}

internal data class PreparedAnnotationRun(
    val text: String,
    val timing: SegmentTiming
)

internal data class PreparedBodySegment(
    val sourcePartIndex: Int,
    val from: Int,
    val until: Int,
    val text: String,
    val timing: SegmentTiming,
    val seekStartMs: Long?,
    val rubyRuns: List<PreparedAnnotationRun>,
    val inlinePronRuns: List<PreparedAnnotationRun>
)

internal data class PreparedPronSegment(
    val from: Int,
    val until: Int,
    val text: String,
    val timing: SegmentTiming
)

internal sealed interface PreparedPronunciation {
    data object None : PreparedPronunciation
    data object Inline : PreparedPronunciation
    data class SeparateRow(
        val text: String,
        val segments: List<PreparedPronSegment>,
        val followBodyProgress: Boolean
    ) : PreparedPronunciation
}

internal data class VocalRenderConfig(
    val fauxWordTimingEnabled: Boolean = false,
    val showRuby: Boolean = true,
    val showPronunciation: Boolean = true,
    val alignPronunciation: Boolean = false
)

internal data class PreparedVocalRenderModel(
    val lineId: String,
    val role: VocalRole,
    val text: String,
    val timeMs: Long,
    val endMs: Long,
    val hasTiming: Boolean,
    val isBodyKaraoke: Boolean,
    val hasExplicitRuby: Boolean,
    val segments: List<PreparedBodySegment>,
    val pronunciation: PreparedPronunciation
) {
    val isBackground: Boolean get() = role == VocalRole.BACKGROUND
    val isOpeningMetadata: Boolean get() = role == VocalRole.OPENING_METADATA

    fun bodySungFractionAt(clockMs: Long): Float {
        var totalWeight = 0.0
        var sungWeight = 0.0
        for (segment in segments) {
            val timed = segment.timing as? SegmentTiming.Timed ?: continue
            val weight = segment.text.visibleSingableGraphemeCount().toDouble()
            if (weight <= 0.0) continue
            totalWeight += weight
            val frac = when {
                timed.endMs <= timed.startMs -> if (clockMs >= timed.startMs) 1.0 else 0.0
                else -> ((clockMs - timed.startMs).toDouble() / (timed.endMs - timed.startMs).toDouble())
                    .coerceIn(0.0, 1.0)
            }
            sungWeight += weight * frac
        }
        if (totalWeight > 0.0) {
            return (sungWeight / totalWeight).toFloat().coerceIn(0f, 1f)
        }
        val span = (endMs - timeMs).coerceAtLeast(1L)
        return ((clockMs - timeMs).toFloat() / span).coerceIn(0f, 1f)
    }
}

/**
 * Splits [text] into inclusive character index ranges (`start..endInclusive`) strictly
 * covering `0 until text.length` with no gaps, overlaps, or character reordering.
 *
 * - Non-CJK letter/digit runs form word units (allowing internal apostrophes between non-CJK
 *   singable graphemes, e.g. `don't`).
 * - CJK, Hiragana, Katakana, and Hangul graphemes form single-grapheme units.
 * - Leading punctuation/whitespace before the first singable unit merges into the first unit.
 * - Punctuation/whitespace between or after singable units merges into the preceding unit.
 */
internal fun splitFauxWordRanges(text: String): List<IntRange> {
    if (text.isEmpty()) return emptyList()
    val graphemes = prepGraphemeRegex.findAll(text).toList()
    if (graphemes.isEmpty()) return listOf(0 until text.length)

    val isSingable = BooleanArray(graphemes.size) { idx ->
        graphemes[idx].value.hasSingableContent()
    }
    val isCjk = BooleanArray(graphemes.size) { idx ->
        isSingable[idx] && graphemes[idx].value.isCjkOrKanaOrHangulGrapheme()
    }

    val ranges = ArrayList<IntRange>()
    var pendingLeadStart = -1
    var inLatinRun = false

    for (idx in graphemes.indices) {
        val g = graphemes[idx]
        val gStart = g.range.first
        val gEnd = g.range.last
        when {
            !isSingable[idx] -> {
                val isInternalApostrophe = inLatinRun &&
                    (g.value == "'" || g.value == "’") &&
                    idx + 1 < graphemes.size &&
                    isSingable[idx + 1] &&
                    !isCjk[idx + 1]
                if (isInternalApostrophe) {
                    val last = ranges.last()
                    ranges[ranges.lastIndex] = last.first..gEnd
                } else {
                    inLatinRun = false
                    if (ranges.isNotEmpty()) {
                        val last = ranges.last()
                        ranges[ranges.lastIndex] = last.first..gEnd
                    } else if (pendingLeadStart < 0) {
                        pendingLeadStart = gStart
                    }
                }
            }
            isCjk[idx] -> {
                inLatinRun = false
                val start = if (pendingLeadStart >= 0) pendingLeadStart else gStart
                pendingLeadStart = -1
                ranges += start..gEnd
            }
            else -> {
                if (inLatinRun) {
                    val last = ranges.last()
                    ranges[ranges.lastIndex] = last.first..gEnd
                } else {
                    val start = if (pendingLeadStart >= 0) pendingLeadStart else gStart
                    pendingLeadStart = -1
                    ranges += start..gEnd
                    inLatinRun = true
                }
            }
        }
    }

    return if (ranges.isEmpty()) listOf(0 until text.length) else ranges
}

/**
 * Aligns timed [pronParts] onto timed [segments] using Scheme A only (strict timestamp
 * alignment within [toleranceMs], never guessing or splitting body segments).
 *
 * Static body segments are never candidates and remain untouched.
 */
internal fun alignPronunciationToBodySegments(
    segments: List<PreparedBodySegment>,
    pronParts: List<TimedTextPart>,
    toleranceMs: Long = 25L
): Map<Int, List<PreparedAnnotationRun>>? {
    val nonBlankProns = pronParts.filter { it.text.isNotBlank() }
    if (nonBlankProns.isEmpty()) return null
    if (nonBlankProns.any { it.startMs == null || it.endMs == null || it.endMs < it.startMs }) {
        return null
    }
    if (nonBlankProns.none { it.endMs!! > it.startMs!! }) return null

    val candidateIndices = segments.indices.filter { idx ->
        val seg = segments[idx]
        val timed = seg.timing as? SegmentTiming.Timed ?: return@filter false
        timed.endMs > timed.startMs && seg.text.isNotBlank()
    }
    if (candidateIndices.isEmpty()) return null

    val grouped = LinkedHashMap<Int, MutableList<PreparedAnnotationRun>>()

    for (pron in nonBlankProns) {
        val pStart = pron.startMs!!
        val pEnd = pron.endMs!!
        val candidates = candidateIndices.indices.filter { pos ->
            val segTiming = segments[candidateIndices[pos]].timing as SegmentTiming.Timed
            val nextTiming = candidateIndices.getOrNull(pos + 1)
                ?.let { segments[it].timing as SegmentTiming.Timed }
            val trailingEnd = maxOf(segTiming.endMs, nextTiming?.startMs ?: segTiming.endMs)
            pStart >= segTiming.startMs - toleranceMs &&
                pStart < segTiming.endMs + toleranceMs &&
                pEnd <= trailingEnd + toleranceMs
        }
        val exact = candidates.filter { pos ->
            val segTiming = segments[candidateIndices[pos]].timing as SegmentTiming.Timed
            pEnd <= segTiming.endMs + toleranceMs
        }
        val ownerPos = exact.singleOrNull() ?: candidates.singleOrNull() ?: return null
        val segIdx = candidateIndices[ownerPos]
        grouped.getOrPut(segIdx) { mutableListOf() } += PreparedAnnotationRun(
            text = pron.text.trim(),
            timing = SegmentTiming.Timed(pStart, pEnd)
        )
    }

    for (pos in candidateIndices.indices) {
        val segIdx = candidateIndices[pos]
        val group = grouped[segIdx] ?: continue
        val segTiming = segments[segIdx].timing as SegmentTiming.Timed
        val nextTiming = candidateIndices.getOrNull(pos + 1)
            ?.let { segments[it].timing as SegmentTiming.Timed }
        val firstStart = (group.first().timing as SegmentTiming.Timed).startMs
        if (abs(firstStart - segTiming.startMs) > toleranceMs) return null

        val lastEnd = (group.last().timing as SegmentTiming.Timed).endMs
        val inTrailingPause = lastEnd >= segTiming.endMs &&
            lastEnd <= (nextTiming?.startMs ?: segTiming.endMs) + toleranceMs
        if (abs(lastEnd - segTiming.endMs) > toleranceMs && !inTrailingPause) {
            val bodyText = segments[segIdx].text.trim()
            val stem = bodyText.dropLastWhile { it.isPrepPunctuation() }
            val punctuatedLatinWord = stem.length < bodyText.length &&
                stem.any { it in 'a'..'z' || it in 'A'..'Z' } &&
                stem.all { it.isLetterOrDigit() || it in "'’-" }
            if (!punctuatedLatinWord) return null
        }
    }

    return grouped
}

internal fun prepareVocalForRender(
    line: LyricLine,
    config: VocalRenderConfig
): PreparedVocalRenderModel {
    val lineExplicitRuby = line.parts.any { it.ruby.isNotEmpty() }

    fun buildRubyRuns(part: TimedTextPart, bodyTiming: SegmentTiming): List<PreparedAnnotationRun> {
        if (!config.showRuby || part.ruby.isEmpty()) return emptyList()
        val hasTimedRuby = part.ruby.any { it.startMs != null || it.endMs != null }
        if (hasTimedRuby) {
            return part.ruby.map { syllable ->
                val timing = if (syllable.startMs != null && syllable.endMs != null && syllable.endMs >= syllable.startMs) {
                    SegmentTiming.Timed(syllable.startMs, syllable.endMs)
                } else {
                    SegmentTiming.Static
                }
                PreparedAnnotationRun(text = syllable.text, timing = timing)
            }
        }
        if (config.fauxWordTimingEnabled && bodyTiming is SegmentTiming.Timed) {
            val count = part.ruby.size
            val span = (bodyTiming.endMs - bodyTiming.startMs).coerceAtLeast(0L)
            return part.ruby.mapIndexed { idx, syllable ->
                val rStart = bodyTiming.startMs + span * idx / count
                val rEnd = if (idx == count - 1) {
                    bodyTiming.endMs
                } else {
                    (bodyTiming.startMs + span * (idx + 1) / count).coerceAtLeast(rStart)
                }
                PreparedAnnotationRun(text = syllable.text, timing = SegmentTiming.Timed(rStart, rEnd))
            }
        }
        return part.ruby.map { syllable ->
            PreparedAnnotationRun(text = syllable.text, timing = SegmentTiming.Static)
        }
    }

    val rawBodySegments: List<PreparedBodySegment> = when {
        line.hasAuthoredBodyTiming || line.hasTimedBodyParts || line.isOpeningMetadata -> {
            if (line.parts.isNotEmpty()) {
                line.parts.mapIndexed { index, part ->
                    val timing = if (part.startMs != null && part.endMs != null && part.endMs >= part.startMs) {
                        SegmentTiming.Timed(part.startMs, part.endMs)
                    } else {
                        SegmentTiming.Static
                    }
                    val seekStartMs = if (timing is SegmentTiming.Timed && !line.isOpeningMetadata) {
                        timing.startMs
                    } else {
                        null
                    }
                    PreparedBodySegment(
                        sourcePartIndex = index,
                        from = part.from,
                        until = part.until,
                        text = part.text,
                        timing = timing,
                        seekStartMs = seekStartMs,
                        rubyRuns = buildRubyRuns(part, timing),
                        inlinePronRuns = emptyList()
                    )
                }
            } else if (line.text.isNotEmpty()) {
                listOf(
                    PreparedBodySegment(
                        sourcePartIndex = 0,
                        from = 0,
                        until = line.text.length,
                        text = line.text,
                        timing = SegmentTiming.Static,
                        seekStartMs = null,
                        rubyRuns = emptyList(),
                        inlinePronRuns = emptyList()
                    )
                )
            } else {
                emptyList()
            }
        }
        lineExplicitRuby && line.parts.isNotEmpty() -> {
            if (config.fauxWordTimingEnabled && line.hasTiming) {
                val startMs = line.timeMs
                val endMs = line.endMs.coerceAtLeast(startMs + 1L)
                val duration = endMs - startMs
                val weights = line.parts.map { it.text.visibleSingableGraphemeCount() }
                val totalWeight = weights.sum()
                if (totalWeight <= 0) {
                    line.parts.mapIndexed { index, part ->
                        PreparedBodySegment(
                            sourcePartIndex = index,
                            from = part.from,
                            until = part.until,
                            text = part.text,
                            timing = SegmentTiming.Static,
                            seekStartMs = null,
                            rubyRuns = buildRubyRuns(part, SegmentTiming.Static),
                            inlinePronRuns = emptyList()
                        )
                    }
                } else {
                    var elapsedWeight = 0
                    var cursor = startMs
                    line.parts.mapIndexed { index, part ->
                        val w = weights[index]
                        val pStart = cursor
                        val pEnd = if (w == 0) {
                            pStart
                        } else {
                            elapsedWeight += w
                            if (elapsedWeight == totalWeight) {
                                endMs
                            } else {
                                (startMs + duration * elapsedWeight / totalWeight).coerceAtLeast(pStart)
                            }
                        }
                        cursor = pEnd
                        val timing = SegmentTiming.Timed(pStart, pEnd)
                        PreparedBodySegment(
                            sourcePartIndex = index,
                            from = part.from,
                            until = part.until,
                            text = part.text,
                            timing = timing,
                            seekStartMs = timing.startMs,
                            rubyRuns = buildRubyRuns(part, timing),
                            inlinePronRuns = emptyList()
                        )
                    }
                }
            } else {
                line.parts.mapIndexed { index, part ->
                    PreparedBodySegment(
                        sourcePartIndex = index,
                        from = part.from,
                        until = part.until,
                        text = part.text,
                        timing = SegmentTiming.Static,
                        seekStartMs = null,
                        rubyRuns = buildRubyRuns(part, SegmentTiming.Static),
                        inlinePronRuns = emptyList()
                    )
                }
            }
        }
        config.fauxWordTimingEnabled && line.hasTiming && line.text.isNotEmpty() -> {
            val ranges = splitFauxWordRanges(line.text)
            if (ranges.size >= 2) {
                val startMs = line.timeMs
                val endMs = line.endMs.coerceAtLeast(startMs + 1L)
                val duration = endMs - startMs
                val weights = ranges.map { range ->
                    val sub = line.text.substring(range.first, range.last + 1)
                    prepGraphemeRegex.findAll(sub).count { it.value.isNotBlank() }.coerceAtLeast(1)
                }
                val totalWeight = weights.sum().coerceAtLeast(1)
                var elapsedWeight = 0
                var cursor = startMs
                ranges.mapIndexed { index, range ->
                    val segStart = cursor
                    elapsedWeight += weights[index]
                    val segEnd = if (index == ranges.lastIndex) {
                        endMs.coerceAtLeast(segStart)
                    } else {
                        (startMs + duration * elapsedWeight / totalWeight)
                            .coerceAtLeast(segStart + 1L)
                            .coerceAtMost(endMs)
                    }
                    cursor = segEnd
                    val timing = SegmentTiming.Timed(segStart, segEnd)
                    PreparedBodySegment(
                        sourcePartIndex = index,
                        from = range.first,
                        until = range.last + 1,
                        text = line.text.substring(range.first, range.last + 1),
                        timing = timing,
                        seekStartMs = timing.startMs,
                        rubyRuns = emptyList(),
                        inlinePronRuns = emptyList()
                    )
                }
            } else {
                listOf(
                    PreparedBodySegment(
                        sourcePartIndex = 0,
                        from = 0,
                        until = line.text.length,
                        text = line.text,
                        timing = SegmentTiming.Static,
                        seekStartMs = null,
                        rubyRuns = emptyList(),
                        inlinePronRuns = emptyList()
                    )
                )
            }
        }
        line.text.isNotEmpty() -> listOf(
            PreparedBodySegment(
                sourcePartIndex = 0,
                from = 0,
                until = line.text.length,
                text = line.text,
                timing = SegmentTiming.Static,
                seekStartMs = null,
                rubyRuns = emptyList(),
                inlinePronRuns = emptyList()
            )
        )
        else -> emptyList()
    }

    var finalSegments = rawBodySegments
    val pronunciation: PreparedPronunciation = if (!config.showPronunciation || line.pronunciation.isNullOrBlank()) {
        PreparedPronunciation.None
    } else {
        val pronTrack = line.pronunciationTrack
        val nonBlankProns = pronTrack?.parts?.filter { it.text.isNotBlank() }.orEmpty()
        val allowInlineByScript = line.text.needsPhoneticAnnotation() ||
            (nonBlankProns.isNotEmpty() && nonBlankProns.all { isInlineRubyPronunciation(it.text) })
        val aligned = if (config.alignPronunciation && pronTrack != null && allowInlineByScript) {
            alignPronunciationToBodySegments(rawBodySegments, pronTrack.parts)
        } else {
            null
        }
        if (aligned != null) {
            finalSegments = rawBodySegments.mapIndexed { idx, seg ->
                val runs = aligned[idx].orEmpty()
                if (runs.isEmpty()) seg else seg.copy(inlinePronRuns = runs)
            }
            PreparedPronunciation.Inline
        } else {
            val pronText = pronTrack?.text ?: line.pronunciation.orEmpty()
            val hasTimedPronParts = pronTrack != null && pronTrack.parts.any {
                it.startMs != null && it.endMs != null
            }
            if (hasTimedPronParts) {
                val pronSegments = pronTrack.parts.map { part ->
                    val timing = if (part.startMs != null && part.endMs != null && part.endMs >= part.startMs) {
                        SegmentTiming.Timed(part.startMs, part.endMs)
                    } else {
                        SegmentTiming.Static
                    }
                    PreparedPronSegment(
                        from = part.from,
                        until = part.until,
                        text = part.text,
                        timing = timing
                    )
                }
                PreparedPronunciation.SeparateRow(
                    text = pronText,
                    segments = pronSegments,
                    followBodyProgress = false
                )
            } else {
                PreparedPronunciation.SeparateRow(
                    text = pronText,
                    segments = emptyList(),
                    followBodyProgress = config.fauxWordTimingEnabled && line.hasTiming
                )
            }
        }
    }

    return PreparedVocalRenderModel(
        lineId = line.id,
        role = line.role,
        text = line.text,
        timeMs = line.timeMs,
        endMs = line.endMs,
        hasTiming = line.hasTiming,
        isBodyKaraoke = finalSegments.any { it.timing is SegmentTiming.Timed },
        hasExplicitRuby = lineExplicitRuby,
        segments = finalSegments,
        pronunciation = pronunciation
    )
}

private fun String.isCjkOrKanaOrHangulGrapheme(): Boolean =
    codePoints().anyMatch { cp ->
        when (Character.UnicodeScript.of(cp)) {
            Character.UnicodeScript.HAN,
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HANGUL -> true
            else -> false
        }
    }

private fun Char.isPrepPunctuation(): Boolean = when (Character.getType(this)) {
    Character.CONNECTOR_PUNCTUATION.toInt(),
    Character.DASH_PUNCTUATION.toInt(),
    Character.START_PUNCTUATION.toInt(),
    Character.END_PUNCTUATION.toInt(),
    Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
    Character.FINAL_QUOTE_PUNCTUATION.toInt(),
    Character.OTHER_PUNCTUATION.toInt() -> true
    else -> false
}
