package com.ella.music.ui.player

import com.ella.music.data.lyrics.display.PreparedPlaybackLyrics
import com.ella.music.data.lyrics.display.buildLyricGroups
import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.TimelineFrame
import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.LyricGroup
import com.ella.music.data.model.LyricLine
import com.ella.music.viewmodel.hasVisibleLyricText

/**
 * Window-level display selection layered on top of pure singing [TimelineFrame].
 *
 * Unifies opening-metadata active windows (illuminated & focused without polluting singing/outro
 * facts), plain-text fallback selection, and desktop single-row companion background pairing.
 */
internal data class WindowDisplayState(
    val timelineFrame: TimelineFrame,
    val displayFocusIndex: Int,
    val illuminatedIndices: Set<Int>,
    val activeInterlude: AppleMusicInterlude?,
    val desktopPrimaryIndex: Int,
    val desktopCompanionIndex: Int?
)

internal object LyricDisplayResolver {
    fun resolve(
        prepared: PreparedPlaybackLyrics,
        positionMs: Long
    ): WindowDisplayState = resolve(
        lines = prepared.lines,
        groups = prepared.groups,
        timeline = prepared.timeline,
        interludes = prepared.interludes,
        isPlainTextFallback = prepared.isPlainTextFallback,
        positionMs = positionMs
    )

    fun resolve(
        lines: List<LyricLine>,
        positionMs: Long,
        groups: List<LyricGroup> = buildLyricGroups(lines),
        timeline: LyricTimeline = LyricTimelines.get(lines),
        interludes: List<AppleMusicInterlude> = lines.interludes(),
        isPlainTextFallback: Boolean = lines.isNotEmpty() && lines.all { !it.hasTiming }
    ): WindowDisplayState {
        val frame = timeline.frameAt(positionMs)
        if (lines.isEmpty()) {
            return WindowDisplayState(
                timelineFrame = frame,
                displayFocusIndex = -1,
                illuminatedIndices = emptySet(),
                activeInterlude = null,
                desktopPrimaryIndex = -1,
                desktopCompanionIndex = null
            )
        }

        val onlyOpeningMetadata = lines.all { it.isOpeningMetadata }
        val activeOpeningIndices = buildSet {
            lines.forEachIndexed { index, line ->
                if (!line.isOpeningMetadata) return@forEachIndexed
                val inTimedWindow = line.hasTiming &&
                    positionMs in line.timeMs until line.endMs.coerceAtLeast(line.timeMs + 1L)
                val fallbackOnlyActive = onlyOpeningMetadata && frame.contentFocus < 0
                if (inTimedWindow || fallbackOnlyActive) {
                    add(index)
                }
            }
        }

        val illuminated = if (activeOpeningIndices.isEmpty()) {
            frame.illuminated
        } else {
            frame.illuminated + activeOpeningIndices
        }

        val plainFallback = isPlainTextFallback || lines.all { !it.hasTiming }
        val displayFocus = when {
            frame.contentFocus >= 0 -> frame.contentFocus
            activeOpeningIndices.isNotEmpty() -> activeOpeningIndices.first()
            plainFallback -> lines.indexOfFirst { !it.isOpeningMetadata && it.hasVisibleLyricText() }
                .takeIf { it >= 0 }
                ?: lines.indexOfFirst { it.hasVisibleLyricText() }
                .takeIf { it >= 0 }
                ?: 0
            else -> -1
        }

        val activeInterlude = if (activeOpeningIndices.isNotEmpty()) {
            null
        } else {
            interludes.firstOrNull { it.isActiveAt(positionMs) }
        }

        val desktopPrimary = displayFocus
        val desktopCompanion = if (desktopPrimary in lines.indices && !lines[desktopPrimary].isBackground) {
            groups.firstOrNull { group ->
                group.primaryIndex == desktopPrimary &&
                    group.backgroundMode == GroupBackgroundMode.EXPANDABLE_SINGLE
            }?.backgroundIndices?.singleOrNull()?.takeIf { it in lines.indices }
        } else {
            null
        }

        return WindowDisplayState(
            timelineFrame = frame,
            displayFocusIndex = displayFocus,
            illuminatedIndices = illuminated,
            activeInterlude = activeInterlude,
            desktopPrimaryIndex = desktopPrimary,
            desktopCompanionIndex = desktopCompanion
        )
    }
}
