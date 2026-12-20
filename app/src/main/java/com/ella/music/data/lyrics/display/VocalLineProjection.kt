package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.model.LyricGroup
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.VocalRole

/**
 * Pure document projection containing file offset, same-timestamp bilingual LRC merge,
 * companion track selection, strictly-later primary implicit end inference, and vocal groups.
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
 * Computes effective playback end timestamps for every vocal line.
 *
 * Primaries without an explicit end share the start timestamp of the next primary whose start is
 * strictly later than the current group's start, preventing simultaneous primaries from truncating
 * each other to 1 ms. Intervening background vocals never truncate a primary vocal.
 */
internal fun List<LyricLine>.withVocalPlaybackIntervals(
    fallbackDurationMs: Long = 4_000L
): List<LyricLine> {
    if (isEmpty()) return this

    // Collect distinct sorted primary start timestamps for strictly-later lookup.
    val primaryStarts = asSequence()
        .filter { it.role == VocalRole.PRIMARY && it.hasTiming }
        .map { it.timeMs }
        .distinct()
        .sorted()
        .toList()

    fun nextStrictlyLaterPrimary(startMs: Long): Long? {
        val pos = primaryStarts.binarySearch(startMs)
        val nextIndex = if (pos >= 0) pos + 1 else -pos - 1
        return primaryStarts.getOrNull(nextIndex)
    }

    val result = toMutableList()

    // First pass: resolve primary and opening metadata lines.
    for (index in indices) {
        val line = this[index]
        if (line.role == VocalRole.OPENING_METADATA) continue
        if (!line.hasTiming) {
            result[index] = line.copy(endMs = (line.timeMs + 1L), inferredEnd = true)
            continue
        }
        if (line.isBackground) continue

        val end = if (line.sourceEndMs != null) {
            line.endMs.coerceAtLeast(line.timeMs + 1L)
        } else {
            val lastPartEnd = line.parts.lastOrNull()?.endMs
            val wordEnd = if (lastPartEnd != null) line.parts.mapNotNull { it.endMs }.maxOrNull() else null
            val maxPartTime = line.parts.mapNotNull { it.endMs ?: it.startMs }.maxOrNull()
            val candidate = wordEnd
                ?: nextStrictlyLaterPrimary(line.timeMs)
                ?: (maxOf(line.timeMs, maxPartTime ?: line.timeMs) + fallbackDurationMs)
            candidate.coerceAtLeast(line.timeMs + 1L)
        }
        result[index] = line.copy(endMs = end, inferredEnd = line.sourceEndMs == null)
    }

    // Build quick lookup from groupId -> resolved primary endMs for unended backgrounds.
    val primaryEndByGroup = mutableMapOf<String, Long>()
    result.forEach { line ->
        if (line.role == VocalRole.PRIMARY && line.groupId.isNotBlank() && line.hasTiming) {
            primaryEndByGroup[line.groupId] = line.endMs
        }
    }

    // Second pass: resolve background vocals without explicit end.
    for (index in indices) {
        val line = this[index]
        if (!line.isBackground || !line.hasTiming) continue
        val end = if (line.sourceEndMs != null) {
            line.endMs.coerceAtLeast(line.timeMs + 1L)
        } else {
            val wordEnd = line.parts.mapNotNull { it.endMs }.maxOrNull()
            val groupPrimaryEnd = line.groupId.takeIf { it.isNotBlank() }
                ?.let(primaryEndByGroup::get)
                ?.takeIf { it > line.timeMs }
            val candidate = wordEnd
                ?: line.endMs.takeIf { !line.inferredEnd && it > line.timeMs }
                ?: groupPrimaryEnd
                ?: (line.timeMs + fallbackDurationMs)
            candidate.coerceAtLeast(line.timeMs + 1L)
        }
        result[index] = line.copy(endMs = end, inferredEnd = line.sourceEndMs == null)
    }

    return result
}
