package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.model.LyricGroup
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole

/**
 * Pure document projection containing file offset, same-timestamp bilingual LRC merge,
 * companion track selection, unified effective interval inference, and vocal groups.
 * Does NOT apply phone user offset, blacklist, or opening metadata.
 */
internal data class BaseVocalProjection(
    val sourceFormat: LyricFormat,
    val fileOffsetMs: Long,
    val isPlainTextFallback: Boolean,
    val agents: List<LyricAgent>,
    val lines: List<LyricLine>,
    val groups: List<LyricGroup>
) {
    companion object {
        val EMPTY = BaseVocalProjection(
            sourceFormat = LyricFormat.PLAIN_TEXT,
            fileOffsetMs = 0L,
            isPlainTextFallback = false,
            agents = emptyList(),
            lines = emptyList(),
            groups = emptyList()
        )
    }
}

/**
 * Computes effective playback end timestamps for every vocal line using the unified four-step rule:
 * 1. Explicit line end (`sourceEndMs != null`) -> keep validated end (covering known real child endpoints).
 * 2. Missing line end, final content word has a real source end -> max of all real child endpoints
 *    (text words, ruby, timed companions) so timed transliteration/ruby is never truncated.
 * 3. Primary still missing end -> strictly later next primary start (skipping simultaneous primaries
 *    and intervening backgrounds); if none, extend to [songDurationMs] (or temporary [fallbackDurationMs]).
 * 4. Background still missing end -> owning primary's effective end if it is strictly after start and
 *    covers known real endpoints; otherwise strictly later next timed vocal start, or [songDurationMs]
 *    (or [fallbackDurationMs]).
 *
 * Missing playback `endMs` on text/companion parts are filled strictly AFTER line `endMs` is resolved,
 * leaving `sourceEndMs` null whenever the source had no explicit endpoint.
 */
internal fun List<LyricLine>.withVocalPlaybackIntervals(
    songDurationMs: Long? = null,
    fallbackDurationMs: Long = 4_000L
): List<LyricLine> {
    if (isEmpty()) return this

    val validDurationMs = songDurationMs?.takeIf { it > 0L }

    // Distinct sorted primary start timestamps for strictly-later lookup.
    val primaryStarts = asSequence()
        .filter { it.role == VocalRole.PRIMARY && it.hasTiming }
        .map { it.timeMs }
        .distinct()
        .sorted()
        .toList()

    // Distinct sorted timed vocal start timestamps (any non-opening timed vocal) for standalone backgrounds.
    val allTimedStarts = asSequence()
        .filter { it.role != VocalRole.OPENING_METADATA && it.hasTiming }
        .map { it.timeMs }
        .distinct()
        .sorted()
        .toList()

    fun nextStrictlyLater(sortedStarts: List<Long>, startMs: Long): Long? {
        val pos = sortedStarts.binarySearch(startMs)
        val nextIndex = if (pos >= 0) pos + 1 else -pos - 1
        return sortedStarts.getOrNull(nextIndex)
    }

    fun maxKnownRealEndpointMs(line: LyricLine): Long {
        var maxEnd = line.timeMs
        fun consider(value: Long?) {
            if (value != null && value > maxEnd) maxEnd = value
        }
        for (part in line.parts) {
            consider(part.startMs)
            if (part.sourceEndMs != null) consider(part.endMs)
            for (ruby in part.ruby) {
                consider(ruby.startMs)
                consider(ruby.endMs)
            }
        }
        line.pronunciationTrack?.parts?.forEach { part ->
            consider(part.startMs)
            if (part.sourceEndMs != null) consider(part.endMs)
        }
        line.translationTrack?.parts?.forEach { part ->
            consider(part.startMs)
            if (part.sourceEndMs != null) consider(part.endMs)
        }
        return maxEnd
    }

    fun hasRealFinalWordEnd(line: LyricLine): Boolean {
        val lastContent = line.parts.lastOrNull { it.text.isNotBlank() } ?: return false
        return lastContent.sourceEndMs != null && lastContent.endMs != null
    }

    val result = toMutableList()

    // First pass: resolve primary lines (and untimed lines).
    for (index in indices) {
        val line = this[index]
        if (line.role == VocalRole.OPENING_METADATA) continue
        if (!line.hasTiming) {
            result[index] = line.copy(endMs = (line.timeMs + 1L), inferredEnd = true)
            continue
        }
        if (line.isBackground) continue

        val maxKnown = maxKnownRealEndpointMs(line)
        val resolvedEnd = when {
            line.sourceEndMs != null -> maxOf(line.endMs, maxKnown)
            hasRealFinalWordEnd(line) -> maxKnown
            else -> {
                val nextPrimary = nextStrictlyLater(primaryStarts, line.timeMs)
                val inferred = nextPrimary
                    ?: validDurationMs
                    ?: (maxOf(line.timeMs, maxKnown) + fallbackDurationMs)
                maxOf(inferred, maxKnown)
            }
        }.coerceAtLeast(line.timeMs + 1L)

        result[index] = line.copy(
            endMs = resolvedEnd,
            inferredEnd = line.sourceEndMs == null
        ).fillMissingPartPlaybackEnds()
    }

    // Map groupId -> resolved primary endMs for unended backgrounds.
    val primaryEndByGroup = mutableMapOf<String, Long>()
    result.forEach { line ->
        if (line.role == VocalRole.PRIMARY && line.groupId.isNotBlank() && line.hasTiming) {
            val existing = primaryEndByGroup[line.groupId]
            primaryEndByGroup[line.groupId] = if (existing == null) line.endMs else maxOf(existing, line.endMs)
        }
    }

    // Second pass: resolve background vocals.
    for (index in indices) {
        val line = this[index]
        if (!line.isBackground || !line.hasTiming) continue

        val maxKnown = maxKnownRealEndpointMs(line)
        val resolvedEnd = when {
            line.sourceEndMs != null -> maxOf(line.endMs, maxKnown)
            hasRealFinalWordEnd(line) -> maxKnown
            else -> {
                val groupPrimaryEnd = line.groupId.takeIf { it.isNotBlank() }
                    ?.let(primaryEndByGroup::get)
                    ?.takeIf { it > line.timeMs && it >= maxKnown }
                val inferred = groupPrimaryEnd
                    ?: nextStrictlyLater(allTimedStarts, line.timeMs)
                    ?: validDurationMs
                    ?: (maxOf(line.timeMs, maxKnown) + fallbackDurationMs)
                maxOf(inferred, maxKnown)
            }
        }.coerceAtLeast(line.timeMs + 1L)

        result[index] = line.copy(
            endMs = resolvedEnd,
            inferredEnd = line.sourceEndMs == null
        ).fillMissingPartPlaybackEnds()
    }

    return result
}

private fun LyricLine.fillMissingPartPlaybackEnds(): LyricLine {
    if (!hasTiming) return this
    val updatedParts = parts.fillMissingPlaybackEnds(lineEndMs = endMs)
    val updatedPron = pronunciationTrack?.let { track ->
        if (track.parts.isEmpty()) track else track.copy(parts = track.parts.fillMissingPlaybackEnds(lineEndMs = endMs))
    }
    val updatedTrans = translationTrack?.let { track ->
        if (track.parts.isEmpty()) track else track.copy(parts = track.parts.fillMissingPlaybackEnds(lineEndMs = endMs))
    }
    return copy(
        parts = updatedParts,
        pronunciationTrack = updatedPron,
        translationTrack = updatedTrans
    )
}

private fun List<TimedTextPart>.fillMissingPlaybackEnds(lineEndMs: Long): List<TimedTextPart> {
    if (isEmpty()) return this
    var changed = false
    val filled = mapIndexed { index, part ->
        val start = part.startMs
        if (start != null && part.sourceEndMs == null) {
            var nextStart: Long? = null
            for (j in (index + 1) until size) {
                val candidate = this[j].startMs
                if (candidate != null && candidate > start) {
                    nextStart = candidate
                    break
                }
            }
            val effEnd = (nextStart ?: lineEndMs).coerceAtLeast(start)
            if (part.endMs != effEnd) {
                changed = true
                part.copy(endMs = effEnd)
            } else {
                part
            }
        } else {
            part
        }
    }
    return if (changed) filled else this
}
