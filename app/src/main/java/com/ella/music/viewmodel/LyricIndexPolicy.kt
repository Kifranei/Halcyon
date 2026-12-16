package com.ella.music.viewmodel

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.backgroundVocalEndMs
import com.ella.music.data.model.backgroundVocalStartMs
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryEndMs
import com.ella.music.data.model.primaryVocalEndMs

internal const val LEADING_ZERO_LYRIC_SUPPRESSION_MS = 750L

internal data class LyricIndexResult(
    val index: Int,
    val suppressedLeadingZero: Boolean
)

/**
 * Per-line independent vocal activity window at a playback timestamp.
 */
internal data class ActiveVocalWindow(
    val lineIndex: Int,
    val primaryActive: Boolean,
    val backgroundActive: Boolean
) {
    val anyActive: Boolean
        get() = primaryActive || backgroundActive
}

/**
 * 1. Scroll Focus selection:
 * Finds the line that should drive scroll position at [positionMs].
 * - Uses reverse-order hit across visible lines, starting from `earliestStartMs()` so a combined
 *   line whose background starts earlier than its primary enters view on time.
 * - During instrumental gaps, keeps the most recently started visible line instead of snapping
 *   back to the top (-1).
 */
internal fun currentLyricIndexAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean
): LyricIndexResult {
    if (lyrics.isEmpty()) return LyricIndexResult(index = -1, suppressedLeadingZero = false)

    var index = -1
    for (i in lyrics.indices.reversed()) {
        val line = lyrics[i]
        if (!line.hasVisibleLyricText()) continue
        val nextLine = lyrics.getOrNull(i + 1)
        val startMs = line.earliestStartMs()
        val endMs = line.primaryEndMs(nextLine = nextLine)
        if (positionMs >= startMs && positionMs < endMs) {
            index = i
            break
        }
    }

    // No line's [start, end) window contains the position — an instrumental gap, an empty /
    // placeholder-only line (which we skip), or past the end of a short or single-line lyric.
    // Stay on the most recently started visible line instead of snapping back to the top (-1),
    // which otherwise makes the mini lyric flash to the first line and then jump back.
    if (index == -1) {
        for (i in lyrics.indices.reversed()) {
            val line = lyrics[i]
            if (!line.hasVisibleLyricText()) continue
            if (positionMs >= line.earliestStartMs()) {
                index = i
                break
            }
        }
    }

    val shouldSuppressLeadingZero = suppressLeadingZero &&
        lyrics.getOrNull(index)?.earliestStartMs() == 0L &&
        positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS

    return LyricIndexResult(
        index = if (shouldSuppressLeadingZero) -1 else index,
        suppressedLeadingZero = shouldSuppressLeadingZero
    )
}

/**
 * 2. Active Vocal Set:
 * Independently evaluates `[start, end)` for every line's primary and background vocals.
 * Supports multiple overlapping lines singing simultaneously, and allows a completely disjoint
 * primary + background pair to have both vocals inactive during the gap between them.
 */
internal fun activeVocalsAt(
    positionMs: Long,
    lyrics: List<LyricLine>
): Map<Int, ActiveVocalWindow> {
    if (lyrics.isEmpty()) return emptyMap()
    val result = LinkedHashMap<Int, ActiveVocalWindow>()
    lyrics.forEachIndexed { index, line ->
        if (!line.hasVisibleLyricText()) return@forEachIndexed
        val nextLine = lyrics.getOrNull(index + 1)
        val hasPrimary = line.text.hasDisplayableLyricText()
        val primaryActive = if (hasPrimary) {
            val primaryEnd = line.primaryVocalEndMs(nextLine = nextLine)
            positionMs >= line.timeMs && positionMs < primaryEnd
        } else {
            false
        }
        val bgStart = line.backgroundVocalStartMs()
        val bgEnd = line.backgroundVocalEndMs(nextLine = nextLine)
        val backgroundActive = bgStart != null &&
            bgEnd != null &&
            positionMs >= bgStart &&
            positionMs < bgEnd
        if (primaryActive || backgroundActive) {
            result[index] = ActiveVocalWindow(
                lineIndex = index,
                primaryActive = primaryActive,
                backgroundActive = backgroundActive
            )
        }
    }
    return result
}

/**
 * 3. Compact Target selection:
 * Used by single/two-line compact outputs (mini player bar, desktop lyrics, status bar,
 * Bluetooth, notifications, OEM bridges).
 * - Prefers an active primary vocal (latest started in reverse order).
 * - Otherwise picks an active background vocal (latest started in reverse order).
 * - When no vocal is currently singing, falls back to [currentLyricIndexAt] so compact outputs
 *   preserve their existing stay-on-last-line behavior.
 */
internal fun compactLyricIndexAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean = false
): LyricIndexResult {
    if (lyrics.isEmpty()) return LyricIndexResult(index = -1, suppressedLeadingZero = false)

    val active = activeVocalsAt(positionMs, lyrics)
    if (active.isNotEmpty()) {
        val activePrimaryIndex = lyrics.indices.reversed().firstOrNull { i ->
            active[i]?.primaryActive == true
        }
        val chosen = activePrimaryIndex ?: lyrics.indices.reversed().firstOrNull { i ->
            active[i]?.backgroundActive == true
        } ?: -1
        if (chosen >= 0) {
            val shouldSuppressLeadingZero = suppressLeadingZero &&
                lyrics.getOrNull(chosen)?.earliestStartMs() == 0L &&
                positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS
            return LyricIndexResult(
                index = if (shouldSuppressLeadingZero) -1 else chosen,
                suppressedLeadingZero = shouldSuppressLeadingZero
            )
        }
    }

    return currentLyricIndexAt(
        positionMs = positionMs,
        lyrics = lyrics,
        suppressLeadingZero = suppressLeadingZero
    )
}

internal fun LyricLine.hasVisibleLyricText(): Boolean {
    val textFields = listOf(
        text,
        translation,
        pronunciation,
        backgroundText,
        backgroundTranslation,
        backgroundVocal?.text,
        backgroundVocal?.translation,
        backgroundVocal?.pronunciation
    )
    if (textFields.any { value -> value.hasDisplayableLyricText() }) return true
    return words.any { it.text.hasDisplayableLyricText() } ||
        pronunciationWords.any { it.text.hasDisplayableLyricText() } ||
        backgroundWords.any { it.text.hasDisplayableLyricText() } ||
        backgroundVocal?.words?.any { it.text.hasDisplayableLyricText() } == true
}

private fun String?.hasDisplayableLyricText(): Boolean {
    if (isNullOrBlank()) return false
    return !trim().isTimestampOnlyLyricText()
}

private fun String.isTimestampOnlyLyricText(): Boolean =
    replace(',', '.').let { text ->
        timestampOnlyLyricTextRegex.matches(text)
    }

private val timestampOnlyLyricTextRegex = Regex(
    """^\s*(?:\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?]|\[\d{1,2}:\d{2}]|<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>)(?:\s*(?:\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?]|\[\d{1,2}:\d{2}]|<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>))*\s*$"""
)
