package com.ella.music.viewmodel

import com.ella.music.data.lyrics.timeline.LyricTimelines

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.backgroundVocalEndMs
import com.ella.music.data.model.backgroundVocalStartMs
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryEndMs
import com.ella.music.data.model.primaryVocalEndMs

internal const val LEADING_ZERO_LYRIC_SUPPRESSION_MS = 750L

/** The focus policy can only change at these boundaries, not on every animation frame. */
internal fun lyricFocusBoundaries(lyrics: List<LyricLine>): LongArray = buildSet<Long> {
    lyrics.forEachIndexed { index, line ->
        val next = lyrics.getOrNull(index + 1)
        add(line.earliestStartMs())
        add(line.timeMs)
        add(line.primaryVocalEndMs(nextLine = next))
        add(line.primaryEndMs(nextLine = next))
    }
}.toLongArray().apply { sort() }

internal fun LongArray.focusIntervalStart(positionMs: Long): Long {
    val result = binarySearch(positionMs)
    return getOrNull(if (result >= 0) result else -result - 2) ?: Long.MIN_VALUE
}

internal enum class CompactVocalRole {
    PRIMARY,
    BACKGROUND
}

internal data class LyricIndexResult(
    val index: Int,
    val suppressedLeadingZero: Boolean,
    val vocalRole: CompactVocalRole = CompactVocalRole.PRIMARY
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
 * O(1) evaluation of a single line's independent primary and background vocal windows at [positionMs].
 */
internal fun activeVocalWindowForLine(
    index: Int,
    line: LyricLine,
    nextLine: LyricLine?,
    positionMs: Long
): ActiveVocalWindow? {
    if (!line.hasVisibleLyricText()) return null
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
    return if (primaryActive || backgroundActive) {
        ActiveVocalWindow(
            lineIndex = index,
            primaryActive = primaryActive,
            backgroundActive = backgroundActive
        )
    } else {
        null
    }
}

/**
 * 1. Scroll Focus selection:
 * Finds the line that should drive scroll position at [positionMs].
 * - Prioritizes an actively singing primary vocal so the lead vocal stays cleanly in view when
 *   overlapping with independent background lines.
 * - Otherwise uses reverse-order hit across visible lines starting from `earliestStartMs()`.
 * - During instrumental gaps, keeps the most recently started visible line instead of snapping
 *   back to the top (-1).
 */
internal fun currentLyricIndexAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean
): LyricIndexResult {
    if (lyrics.firstOrNull { !it.isOpeningMetadata }?.origin != null) {
        val timeline = LyricTimelines.get(lyrics)
        val frame = timeline.frameAt(positionMs)
        val index = if (frame.contentFocus >= 0) frame.contentFocus else
            lyrics.indexOfFirst { line -> !line.isOpeningMetadata && line.origin?.let { it.startMs == null && it.words.none { part -> part.startMs != null } } == true }
        val suppressed = suppressLeadingZero && lyrics.getOrNull(index)?.earliestStartMs() == 0L &&
            positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS
        return LyricIndexResult(if (suppressed) -1 else index, suppressed,
            if (index >= 0 && timeline.isBackground(index)) CompactVocalRole.BACKGROUND else CompactVocalRole.PRIMARY)
    }
    if (lyrics.isEmpty()) return LyricIndexResult(index = -1, suppressedLeadingZero = false)

    var index = -1

    // First pass: prefer an actively singing primary vocal over overlapping independent backgrounds.
    for (i in lyrics.indices.reversed()) {
        val line = lyrics[i]
        if (!line.text.hasDisplayableLyricText()) continue
        val nextLine = lyrics.getOrNull(i + 1)
        val primaryEnd = line.primaryVocalEndMs(nextLine = nextLine)
        if (positionMs >= line.timeMs && positionMs < primaryEnd) {
            index = i
            break
        }
    }

    // Second pass: any visible line whose full [earliestStartMs, primaryEndMs) window is active.
    if (index == -1) {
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
    }

    // Third pass: instrumental gap or past the end of the last line — stay on the most recently
    // started visible line instead of snapping back to the top (-1).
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

    val chosenLine = lyrics.getOrNull(index)
    val shouldSuppressLeadingZero = suppressLeadingZero &&
        chosenLine?.earliestStartMs() == 0L &&
        positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS

    val vocalRole = when {
        chosenLine == null -> CompactVocalRole.PRIMARY
        !chosenLine.text.hasDisplayableLyricText() -> CompactVocalRole.BACKGROUND
        chosenLine.backgroundVocalStartMs()?.let { bgStart ->
            positionMs >= bgStart && positionMs < chosenLine.timeMs
        } == true -> CompactVocalRole.BACKGROUND
        else -> CompactVocalRole.PRIMARY
    }

    return LyricIndexResult(
        index = if (shouldSuppressLeadingZero) -1 else index,
        suppressedLeadingZero = shouldSuppressLeadingZero,
        vocalRole = vocalRole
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
        val window = activeVocalWindowForLine(
            index = index,
            line = line,
            nextLine = lyrics.getOrNull(index + 1),
            positionMs = positionMs
        )
        if (window != null) {
            result[index] = window
        }
    }
    return result
}

/**
 * 3. Compact Target selection:
 * Used by single/two-line compact outputs (mini player bar, desktop lyrics, status bar,
 * Bluetooth, notifications, OEM bridges).
 * - Prefers an active primary vocal (latest started in reverse order) with [CompactVocalRole.PRIMARY].
 * - Otherwise picks an active background vocal (latest started in reverse order) with
 *   [CompactVocalRole.BACKGROUND].
 * - When no vocal is currently singing, falls back to [currentLyricIndexAt] so compact outputs
 *   preserve their existing stay-on-last-line behavior while retaining the appropriate vocal role.
 */
internal fun compactLyricIndexAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean = false
): LyricIndexResult {
    if (lyrics.firstOrNull { !it.isOpeningMetadata }?.origin != null) {
        val timeline = LyricTimelines.get(lyrics)
        val frame = timeline.frameAt(positionMs)
        val index = if (frame.contentFocus >= 0) frame.contentFocus else
            lyrics.indexOfFirst { line -> !line.isOpeningMetadata && line.origin?.let { it.startMs == null && it.words.none { part -> part.startMs != null } } == true }
        val suppressed = suppressLeadingZero && lyrics.getOrNull(index)?.earliestStartMs() == 0L &&
            positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS
        return LyricIndexResult(if (suppressed) -1 else index, suppressed,
            if (index >= 0 && timeline.isBackground(index)) CompactVocalRole.BACKGROUND else CompactVocalRole.PRIMARY)
    }
    if (lyrics.isEmpty()) return LyricIndexResult(index = -1, suppressedLeadingZero = false)

    // Background start order need not match the parent lines. Break equal starts by later row.
    var chosen = -1
    var role = CompactVocalRole.BACKGROUND
    var latestStart = Long.MIN_VALUE
    lyrics.forEachIndexed { i, line ->
        val active = activeVocalWindowForLine(i, line, lyrics.getOrNull(i + 1), positionMs)
            ?: return@forEachIndexed
        if (active.primaryActive) {
            if (role != CompactVocalRole.PRIMARY || line.timeMs >= latestStart) {
                role = CompactVocalRole.PRIMARY
                latestStart = line.timeMs
                chosen = i
            }
        } else if (active.backgroundActive && role == CompactVocalRole.BACKGROUND) {
            val start = line.backgroundVocalStartMs() ?: return@forEachIndexed
            if (start >= latestStart) {
                latestStart = start
                chosen = i
            }
        }
    }
    if (chosen >= 0) {
        val suppress = suppressLeadingZero && lyrics[chosen].earliestStartMs() == 0L &&
            positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS
        return LyricIndexResult(if (suppress) -1 else chosen, suppress, role)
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
