package com.ella.music.viewmodel

import com.ella.music.data.lyrics.timeline.DEFAULT_LINE_END_HOLD_MS
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryEndMs

internal const val LEADING_ZERO_LYRIC_SUPPRESSION_MS = 750L

/** The focus policy can only change at these boundaries, not on every animation frame. */
internal fun lyricFocusBoundaries(lyrics: List<LyricLine>): LongArray = buildSet<Long> {
    lyrics.forEachIndexed { index, line ->
        if (!line.hasTiming) return@forEachIndexed
        val next = lyrics.getOrNull(index + 1)
        add(line.timeMs)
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

internal data class ActiveVocalWindow(
    val lineIndex: Int,
    val primaryActive: Boolean,
    val backgroundActive: Boolean
) {
    val anyActive: Boolean
        get() = primaryActive || backgroundActive
}

internal fun activeVocalWindowForLine(
    index: Int,
    line: LyricLine,
    nextLine: LyricLine?,
    positionMs: Long
): ActiveVocalWindow? {
    if (!line.hasTiming || !line.hasVisibleLyricText()) return null
    val end = line.primaryEndMs(nextLine = nextLine)
    if (positionMs < line.timeMs || positionMs >= end) return null
    return ActiveVocalWindow(
        lineIndex = index,
        primaryActive = !line.isBackground,
        backgroundActive = line.isBackground
    )
}

internal fun currentLyricIndexAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean,
    lineEndHoldMs: Int = DEFAULT_LINE_END_HOLD_MS
): LyricIndexResult {
    if (lyrics.isEmpty()) return LyricIndexResult(index = -1, suppressedLeadingZero = false)
    val timeline = LyricTimelines.get(lyrics, holdMs = lineEndHoldMs)
    val displayState = com.ella.music.ui.player.LyricDisplayResolver.resolve(
        lines = lyrics,
        positionMs = positionMs,
        timeline = timeline
    )
    val index = displayState.displayFocusIndex
    val suppressed = suppressLeadingZero &&
        lyrics.getOrNull(index)?.earliestStartMs() == 0L &&
        positionMs in 0L until LEADING_ZERO_LYRIC_SUPPRESSION_MS
    return LyricIndexResult(
        index = if (suppressed) -1 else index,
        suppressedLeadingZero = suppressed,
        vocalRole = if (index >= 0 && timeline.isBackground(index)) CompactVocalRole.BACKGROUND else CompactVocalRole.PRIMARY
    )
}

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

internal fun compactLyricIndexAt(
    positionMs: Long,
    lyrics: List<LyricLine>,
    suppressLeadingZero: Boolean = false,
    lineEndHoldMs: Int = DEFAULT_LINE_END_HOLD_MS
): LyricIndexResult = currentLyricIndexAt(
    positionMs = positionMs,
    lyrics = lyrics,
    suppressLeadingZero = suppressLeadingZero,
    lineEndHoldMs = lineEndHoldMs
)

internal fun LyricLine.hasVisibleLyricText(): Boolean {
    if (text.hasDisplayableLyricText() ||
        translation.hasDisplayableLyricText() ||
        pronunciation.hasDisplayableLyricText()
    ) return true
    return parts.any { it.text.hasDisplayableLyricText() } ||
        pronunciationTrack?.parts?.any { it.text.hasDisplayableLyricText() } == true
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
