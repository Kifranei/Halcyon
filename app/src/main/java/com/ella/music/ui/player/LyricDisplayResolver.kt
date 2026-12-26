package com.ella.music.ui.player

import com.ella.music.data.lyrics.display.PreparedPlaybackLyrics
import com.ella.music.data.lyrics.display.buildLyricGroups
import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.TimelineFrame
import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.LyricGroup
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryEndMs
import com.ella.music.viewmodel.hasVisibleLyricText

internal data class ExpandableGroupInterval(
    val groupId: String,
    val primaryIndex: Int,
    val backgroundIndex: Int,
    val minStartMs: Long,
    val maxEndMs: Long
)

/**
 * Per-lyric-version precomputed display index so steady playback frames resolve window state
 * in O(1) map/index lookups + O(log N) binary searches instead of scanning the full song.
 */
internal class LyricDisplayIndex(
    val lines: List<LyricLine>,
    val groups: List<LyricGroup>,
    interludes: List<AppleMusicInterlude>,
    isPlainTextFallback: Boolean
) {
    val openingMetadataIndices: IntArray
    val onlyOpeningMetadata: Boolean
    val isPlainTextFallback: Boolean
    val plainFallbackFocusIndex: Int
    val expandableCompanionByPrimary: Map<Int, Int>
    val expandableBackgroundIndices: Set<Int>
    val expandableGroupIntervals: List<ExpandableGroupInterval>
    val interludeByNextLine: Map<Int, AppleMusicInterlude>
    private val sortedInterludes: List<AppleMusicInterlude>
    private val interludeStarts: LongArray

    init {
        val openingList = ArrayList<Int>(2)
        var allOpening = lines.isNotEmpty()
        var allUntimed = lines.isNotEmpty()
        var firstNonOpeningVisible = -1
        var firstVisible = -1

        lines.forEachIndexed { index, line ->
            if (line.isOpeningMetadata) {
                openingList += index
            } else {
                allOpening = false
            }
            if (line.hasTiming) {
                allUntimed = false
            }
            if (firstVisible < 0 && line.hasVisibleLyricText()) {
                firstVisible = index
            }
            if (firstNonOpeningVisible < 0 && !line.isOpeningMetadata && line.hasVisibleLyricText()) {
                firstNonOpeningVisible = index
            }
        }

        openingMetadataIndices = openingList.toIntArray()
        onlyOpeningMetadata = allOpening
        this.isPlainTextFallback = isPlainTextFallback || allUntimed
        plainFallbackFocusIndex = when {
            lines.isEmpty() -> -1
            firstNonOpeningVisible >= 0 -> firstNonOpeningVisible
            firstVisible >= 0 -> firstVisible
            else -> 0
        }

        val companionMap = HashMap<Int, Int>()
        val expandableBgSet = HashSet<Int>()
        val expandableIntervals = ArrayList<ExpandableGroupInterval>()
        groups.forEach { group ->
            if (group.backgroundMode == GroupBackgroundMode.EXPANDABLE_SINGLE) {
                val singleBg = group.backgroundIndices.singleOrNull()
                if (singleBg != null && singleBg in lines.indices) {
                    expandableBgSet += singleBg
                    val primaryIndex = group.primaryIndex
                    if (primaryIndex != null && primaryIndex in lines.indices) {
                        companionMap[primaryIndex] = singleBg
                        val primaryLine = lines[primaryIndex]
                        val resolvedGroupId = primaryLine.groupId.ifBlank { group.groupId }
                        if (resolvedGroupId.isNotBlank()) {
                            val timedIndices = listOf(primaryIndex, singleBg).filter {
                                lines[it].hasTiming && lines[it].text.isNotBlank()
                            }
                            val minStartMs = timedIndices.minOfOrNull { lines[it].earliestStartMs() } ?: Long.MAX_VALUE
                            val maxEndMs = timedIndices.maxOfOrNull {
                                lines[it].primaryEndMs(nextLine = lines.getOrNull(it + 1))
                            } ?: Long.MIN_VALUE
                            expandableIntervals += ExpandableGroupInterval(
                                groupId = resolvedGroupId,
                                primaryIndex = primaryIndex,
                                backgroundIndex = singleBg,
                                minStartMs = minStartMs,
                                maxEndMs = maxEndMs
                            )
                        }
                    }
                }
            }
        }
        expandableCompanionByPrimary = companionMap
        expandableBackgroundIndices = expandableBgSet
        expandableGroupIntervals = expandableIntervals

        sortedInterludes = interludes.sortedBy { it.startMs }
        interludeStarts = LongArray(sortedInterludes.size) { sortedInterludes[it].startMs }
        val byNextLine = HashMap<Int, AppleMusicInterlude>(sortedInterludes.size)
        sortedInterludes.forEach { interlude ->
            byNextLine.putIfAbsent(interlude.nextLineIndex, interlude)
        }
        interludeByNextLine = byNextLine
    }

    fun activeInterludeAt(positionMs: Long): AppleMusicInterlude? {
        if (sortedInterludes.isEmpty()) return null
        val found = interludeStarts.binarySearch(positionMs)
        var idx = if (found >= 0) found else -found - 2
        while (idx >= 0) {
            val candidate = sortedInterludes[idx]
            if (candidate.isActiveAt(positionMs)) return candidate
            if (candidate.endMs <= positionMs) break
            idx--
        }
        return null
    }

    companion object {
        fun from(
            lines: List<LyricLine>,
            groups: List<LyricGroup> = buildLyricGroups(lines),
            interludes: List<AppleMusicInterlude> = lines.interludes(),
            isPlainTextFallback: Boolean = lines.isNotEmpty() && lines.all { !it.hasTiming }
        ): LyricDisplayIndex = LyricDisplayIndex(
            lines = lines,
            groups = groups,
            interludes = interludes,
            isPlainTextFallback = isPlainTextFallback
        )
    }
}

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
    val desktopCompanionIndex: Int?,
    val expandedGroupIds: Set<String> = emptySet()
)

internal object LyricDisplayResolver {
    fun resolve(
        prepared: PreparedPlaybackLyrics,
        positionMs: Long
    ): WindowDisplayState = resolve(
        index = prepared.displayIndex,
        timeline = prepared.timeline,
        positionMs = positionMs
    )

    fun resolve(
        index: LyricDisplayIndex,
        timeline: LyricTimeline,
        positionMs: Long
    ): WindowDisplayState {
        val frame = timeline.frameAt(positionMs)
        val lines = index.lines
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

        val openingIndices = index.openingMetadataIndices
        var activeOpeningIndices: Set<Int> = emptySet()
        if (openingIndices.isNotEmpty()) {
            val matched = LinkedHashSet<Int>(openingIndices.size)
            for (openingIdx in openingIndices) {
                val line = lines[openingIdx]
                val inTimedWindow = line.hasTiming &&
                    positionMs in line.timeMs until line.endMs.coerceAtLeast(line.timeMs + 1L)
                val fallbackOnlyActive = index.onlyOpeningMetadata && frame.contentFocus < 0
                if (inTimedWindow || fallbackOnlyActive) {
                    matched += openingIdx
                }
            }
            if (matched.isNotEmpty()) {
                activeOpeningIndices = matched
            }
        }

        val illuminated = if (activeOpeningIndices.isEmpty()) {
            frame.illuminated
        } else {
            frame.illuminated + activeOpeningIndices
        }

        val displayFocus = when {
            frame.contentFocus >= 0 -> frame.contentFocus
            activeOpeningIndices.isNotEmpty() -> activeOpeningIndices.first()
            index.isPlainTextFallback -> index.plainFallbackFocusIndex
            else -> -1
        }

        val activeInterlude = if (activeOpeningIndices.isNotEmpty()) {
            null
        } else {
            index.activeInterludeAt(positionMs)
        }

        val desktopPrimary = displayFocus
        val desktopCompanion = if (desktopPrimary in lines.indices && !lines[desktopPrimary].isBackground) {
            index.expandableCompanionByPrimary[desktopPrimary]
        } else {
            null
        }

        val expandedGroupIds = if (index.expandableGroupIntervals.isEmpty()) {
            emptySet()
        } else {
            var matched: MutableSet<String>? = null
            val advanceMs = timeline.advanceMs
            for (interval in index.expandableGroupIntervals) {
                val anyIlluminated = interval.primaryIndex in illuminated ||
                    interval.backgroundIndex in illuminated
                val inGroupInterval = interval.minStartMs != Long.MAX_VALUE &&
                    positionMs in (interval.minStartMs - advanceMs).coerceAtLeast(0L) until interval.maxEndMs
                if (anyIlluminated || inGroupInterval) {
                    if (matched == null) matched = HashSet()
                    matched += interval.groupId
                }
            }
            matched ?: emptySet()
        }

        return WindowDisplayState(
            timelineFrame = frame,
            displayFocusIndex = displayFocus,
            illuminatedIndices = illuminated,
            activeInterlude = activeInterlude,
            desktopPrimaryIndex = desktopPrimary,
            desktopCompanionIndex = desktopCompanion,
            expandedGroupIds = expandedGroupIds
        )
    }

    fun resolve(
        lines: List<LyricLine>,
        positionMs: Long,
        groups: List<LyricGroup>? = null,
        timeline: LyricTimeline = LyricTimelines.get(lines),
        interludes: List<AppleMusicInterlude>? = null,
        isPlainTextFallback: Boolean? = null
    ): WindowDisplayState {
        val index = if (groups == null && interludes == null && isPlainTextFallback == null) {
            LyricDisplayIndices.get(lines)
        } else {
            LyricDisplayIndex.from(
                lines = lines,
                groups = groups ?: buildLyricGroups(lines),
                interludes = interludes ?: lines.interludes(),
                isPlainTextFallback = isPlainTextFallback ?: (lines.isNotEmpty() && lines.all { !it.hasTiming })
            )
        }
        return resolve(index = index, timeline = timeline, positionMs = positionMs)
    }
}

private object LyricDisplayIndices {
    private class CacheEntry(
        val lines: List<LyricLine>,
        val index: LyricDisplayIndex
    )

    private val cache = ArrayDeque<CacheEntry>()

    @Synchronized
    fun get(lines: List<LyricLine>): LyricDisplayIndex {
        cache.firstOrNull { it.lines === lines }?.let { return it.index }
        val built = LyricDisplayIndex.from(
            lines = lines,
            groups = buildLyricGroups(lines),
            interludes = lines.interludes(),
            isPlainTextFallback = lines.isNotEmpty() && lines.all { !it.hasTiming }
        )
        cache.addFirst(CacheEntry(lines, built))
        if (cache.size > 8) cache.removeLast()
        return built
    }
}
