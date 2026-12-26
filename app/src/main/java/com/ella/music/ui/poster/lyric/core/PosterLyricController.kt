package com.ella.music.ui.poster.lyric.core

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.ella.music.data.lyrics.timeline.DEFAULT_LINE_END_HOLD_MS
import com.ella.music.data.lyrics.timeline.LineHoldPolicy
import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.resolveLineHoldPolicy
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.earliestStartMs
import com.ella.music.ui.player.AppleMusicInterlude
import com.ella.music.ui.player.LyricDisplayIndex
import com.ella.music.ui.player.LyricDisplayResolver
import com.ella.music.ui.player.WindowDisplayState
import com.ella.music.ui.player.hasMiniLyric
import com.ella.music.ui.player.interludes

internal data class PosterQueueAndOverlap(
    val displayState: WindowDisplayState,
    val focusIndex: Int,
    val queueIndices: List<Int>,
    val focusQueuePosition: Int,
    val overlappingPrimaryIndices: Set<Int>,
    val previousOverlappingPrimaryIndex: Int?,
    val isFocusIlluminated: Boolean = false,
    val secondaryTopIndex: Int? = previousOverlappingPrimaryIndex,
    val isCompanionVisible: Boolean = isFocusIlluminated,
    val isInOutro: Boolean = false
)

internal class PosterSingleTrackTimeline(
    lines: List<LyricLine>,
    val displayIndex: LyricDisplayIndex,
    val timeline: LyricTimeline
) {
    private data class PrimaryStartEvent(
        val startMs: Long,
        val index: Int
    )

    private val boundaries: LongArray
    private val monotoneFocusByBoundary: IntArray

    init {
        val candidates = ArrayList<PrimaryStartEvent>(lines.size)
        var hasPrimary = false
        for (i in lines.indices) {
            val line = lines[i]
            if (!line.isOpeningMetadata && line.hasTiming && line.text.isNotBlank() && !line.isBackground) {
                hasPrimary = true
                candidates += PrimaryStartEvent(line.earliestStartMs(), i)
            }
        }
        if (!hasPrimary) {
            for (i in lines.indices) {
                val line = lines[i]
                if (!line.isOpeningMetadata && line.hasTiming && line.text.isNotBlank()) {
                    candidates += PrimaryStartEvent(line.earliestStartMs(), i)
                }
            }
        }
        if (candidates.isEmpty()) {
            boundaries = LongArray(0)
            monotoneFocusByBoundary = IntArray(0)
        } else {
            candidates.sortWith(compareBy<PrimaryStartEvent> { it.startMs }.thenBy { it.index })
            val timeList = ArrayList<Long>(candidates.size)
            val focusList = ArrayList<Int>(candidates.size)
            var cursor = 0
            var lastPrimaryFocus = -1
            while (cursor < candidates.size) {
                val startMs = candidates[cursor].startMs
                var maxIdxAtTime = candidates[cursor].index
                cursor++
                while (cursor < candidates.size && candidates[cursor].startMs == startMs) {
                    if (candidates[cursor].index > maxIdxAtTime) {
                        maxIdxAtTime = candidates[cursor].index
                    }
                    cursor++
                }
                lastPrimaryFocus = maxOf(lastPrimaryFocus, maxIdxAtTime)
                timeList += startMs
                focusList += lastPrimaryFocus
            }
            boundaries = timeList.toLongArray()
            monotoneFocusByBoundary = focusList.toIntArray()
        }
    }

    val hasTimedBoundaries: Boolean
        get() = boundaries.isNotEmpty()

    fun monotonePrimaryFocusAt(positionMs: Long): Int {
        if (boundaries.isEmpty()) return -1
        val found = boundaries.binarySearch(positionMs)
        val idx = if (found >= 0) found else -found - 2
        return if (idx >= 0) monotoneFocusByBoundary[idx] else -1
    }

    fun hasLaterPrimaryAfter(positionMs: Long): Boolean =
        boundaries.isNotEmpty() && positionMs < boundaries.last()
}

internal data class PosterTrackQueue(
    val queueIndices: List<Int>,
    val slotByLineIndex: IntArray
) {
    fun slotFor(lineIndex: Int): Int =
        if (lineIndex in slotByLineIndex.indices) slotByLineIndex[lineIndex] else -1

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PosterTrackQueue) return false
        return queueIndices == other.queueIndices &&
            slotByLineIndex.contentEquals(other.slotByLineIndex)
    }

    override fun hashCode(): Int {
        var result = queueIndices.hashCode()
        result = 31 * result + slotByLineIndex.contentHashCode()
        return result
    }

    companion object {
        fun from(lines: List<LyricLine>, displayIndex: LyricDisplayIndex): PosterTrackQueue {
            if (lines.isEmpty()) {
                return PosterTrackQueue(emptyList(), IntArray(0))
            }
            val primaryIndices = lines.indices.filter { idx ->
                val line = lines[idx]
                !line.isOpeningMetadata && !line.isBackground
            }
            val queueIndices = if (primaryIndices.isNotEmpty()) {
                primaryIndices
            } else {
                lines.indices.filter { idx -> !lines[idx].isOpeningMetadata }
            }
            val slotByLineIndex = IntArray(lines.size) { -1 }
            for ((slot, lineIdx) in queueIndices.withIndex()) {
                slotByLineIndex[lineIdx] = slot
            }
            return PosterTrackQueue(
                queueIndices = queueIndices,
                slotByLineIndex = slotByLineIndex
            )
        }
    }
}

internal data class PosterTrackSlot(
    val slotIndex: Int,
    val displayLineIndex: Int,
    val isFocus: Boolean
)

internal fun buildPosterTrackWindow(
    trackQueue: PosterTrackQueue,
    focusSlotIndex: Int,
    focusLineIndex: Int,
    backCount: Int,
    aheadCount: Int
): List<PosterTrackSlot> {
    if (focusLineIndex < 0) return emptyList()
    val queue = trackQueue.queueIndices
    if (focusSlotIndex in queue.indices) {
        val start = (focusSlotIndex - backCount).coerceAtLeast(0)
        val end = (focusSlotIndex + aheadCount).coerceAtMost(queue.lastIndex)
        val result = ArrayList<PosterTrackSlot>(end - start + 1)
        for (qPos in start..end) {
            result += if (qPos == focusSlotIndex) {
                PosterTrackSlot(qPos, focusLineIndex, isFocus = true)
            } else {
                PosterTrackSlot(qPos, queue[qPos], isFocus = false)
            }
        }
        return result
    }
    val ahead = minOf(aheadCount.coerceAtLeast(0), queue.size)
    val result = ArrayList<PosterTrackSlot>(1 + ahead)
    result += PosterTrackSlot(-1, focusLineIndex, isFocus = true)
    for (qPos in 0 until ahead) {
        result += PosterTrackSlot(qPos, queue[qPos], isFocus = false)
    }
    return result
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    trackQueue: PosterTrackQueue,
    singleTrackTimeline: PosterSingleTrackTimeline,
    displayIndex: LyricDisplayIndex,
    timeline: LyricTimeline,
    positionMs: Long
): PosterQueueAndOverlap {
    val displayState = LyricDisplayResolver.resolve(
        index = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
    if (lines.isEmpty()) {
        return PosterQueueAndOverlap(
            displayState = displayState,
            focusIndex = -1,
            queueIndices = emptyList(),
            focusQueuePosition = -1,
            overlappingPrimaryIndices = emptySet(),
            previousOverlappingPrimaryIndex = null,
            isFocusIlluminated = false,
            secondaryTopIndex = null,
            isCompanionVisible = false,
            isInOutro = false
        )
    }

    val monotoneFocus = singleTrackTimeline.monotonePrimaryFocusAt(positionMs)
    val focusIndex = when {
        monotoneFocus >= 0 -> monotoneFocus
        displayIndex.isPlainTextFallback -> displayState.displayFocusIndex
        displayState.displayFocusIndex in lines.indices &&
            lines[displayState.displayFocusIndex].isOpeningMetadata -> displayState.displayFocusIndex
        else -> -1
    }
    val isFocusIlluminated = focusIndex >= 0 && focusIndex in displayState.illuminatedIndices
    val isCompanionVisible = isFocusIlluminated || displayIndex.isPlainTextFallback
    val isInOutro = focusIndex >= 0 &&
        !isFocusIlluminated &&
        displayState.activeInterlude == null &&
        singleTrackTimeline.hasTimedBoundaries &&
        !singleTrackTimeline.hasLaterPrimaryAfter(positionMs)

    val queueIndices = trackQueue.queueIndices
    var focusQueuePos = trackQueue.slotFor(focusIndex)
    if (focusQueuePos < 0 && focusIndex in lines.indices && !lines[focusIndex].isOpeningMetadata) {
        if (queueIndices.isEmpty()) {
            focusQueuePos = -1
        } else {
            var lo = 0
            var hi = queueIndices.lastIndex
            var lastLess = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (queueIndices[mid] < focusIndex) {
                    lastLess = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            focusQueuePos = if (lastLess >= 0) lastLess else 0
        }
    }

    val singing = displayState.timelineFrame.singing
    val overlappingPrimaryIndices: Set<Int>
    val secondaryTopIndex: Int?
    if (singing.isEmpty() || (singing.size == 1 && singing.first() == focusIndex)) {
        overlappingPrimaryIndices = emptySet()
        secondaryTopIndex = null
    } else {
        var set: MutableSet<Int>? = null
        var bestSecondary = -1
        var bestStart = Long.MIN_VALUE
        var bestIsBg = false
        for (idx in singing) {
            if (idx == focusIndex || idx !in lines.indices) continue
            val line = lines[idx]
            if (line.isOpeningMetadata) continue
            if (!line.isBackground) {
                if (set == null) set = HashSet(4)
                set.add(idx)
            }
            val startMs = line.earliestStartMs()
            val isBg = line.isBackground
            val better = bestSecondary < 0 ||
                (!isBg && bestIsBg) ||
                (isBg == bestIsBg && (
                    startMs > bestStart ||
                        (startMs == bestStart && idx > bestSecondary)
                    ))
            if (better) {
                bestSecondary = idx
                bestStart = startMs
                bestIsBg = isBg
            }
        }
        overlappingPrimaryIndices = set ?: emptySet()
        secondaryTopIndex = if (bestSecondary >= 0) bestSecondary else null
    }

    return PosterQueueAndOverlap(
        displayState = displayState,
        focusIndex = focusIndex,
        queueIndices = queueIndices,
        focusQueuePosition = focusQueuePos,
        overlappingPrimaryIndices = overlappingPrimaryIndices,
        previousOverlappingPrimaryIndex = secondaryTopIndex,
        isFocusIlluminated = isFocusIlluminated,
        secondaryTopIndex = secondaryTopIndex,
        isCompanionVisible = isCompanionVisible,
        isInOutro = isInOutro
    )
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    trackQueue: PosterTrackQueue,
    displayIndex: LyricDisplayIndex,
    timeline: LyricTimeline,
    positionMs: Long
): PosterQueueAndOverlap = resolvePosterQueueAndOverlap(
    lines = lines,
    trackQueue = trackQueue,
    singleTrackTimeline = PosterSingleTrackTimeline(lines, displayIndex, timeline),
    displayIndex = displayIndex,
    timeline = timeline,
    positionMs = positionMs
)

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    displayIndex: LyricDisplayIndex,
    timeline: LyricTimeline,
    positionMs: Long
): PosterQueueAndOverlap {
    val trackQueue = PosterTrackQueue.from(lines, displayIndex)
    val singleTrackTimeline = PosterSingleTrackTimeline(lines, displayIndex, timeline)
    return resolvePosterQueueAndOverlap(
        lines = lines,
        trackQueue = trackQueue,
        singleTrackTimeline = singleTrackTimeline,
        displayIndex = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    positionMs: Long,
    holdMs: Int = DEFAULT_LINE_END_HOLD_MS
): PosterQueueAndOverlap {
    val interludes = lines.interludes()
    val policy = resolveLineHoldPolicy(holdMs = holdMs, interludes = interludes)
    val timeline = LyricTimelines.get(lines, holdPolicy = policy)
    val displayIndex = LyricDisplayIndex.from(lines, interludes = interludes)
    val trackQueue = PosterTrackQueue.from(lines, displayIndex)
    val singleTrackTimeline = PosterSingleTrackTimeline(lines, displayIndex, timeline)
    return resolvePosterQueueAndOverlap(
        lines = lines,
        trackQueue = trackQueue,
        singleTrackTimeline = singleTrackTimeline,
        displayIndex = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
}

/**
 * Pure scene target indices and visibility flags derived from the lyric timeline and queue.
 * Enforces that [secondaryTopIndex] is never simultaneously chosen as [safeFocusIndex] or
 * [trackPreviewFocusIndex].
 */
internal data class PosterSceneTargets(
    val safeFocusIndex: Int,
    val focusSlotIndex: Int,
    val trackPreviewFocusIndex: Int,
    val trackPreviewSlotIndex: Int,
    val flowFocusIndex: Int,
    val secondaryTopIndex: Int?,
    val isFocusIlluminated: Boolean,
    val isCompanionVisible: Boolean
)

internal fun resolvePosterSceneTargets(
    lyrics: List<LyricLine>,
    trackQueue: PosterTrackQueue,
    queueState: PosterQueueAndOverlap,
    fallbackIndex: Int = -1
): PosterSceneTargets {
    val secondaryTopIndex = queueState.secondaryTopIndex
    val fallbackValidIndex = fallbackIndex.takeIf { it in lyrics.indices }
    val safeFallbackIndex = fallbackValidIndex?.takeIf { it != secondaryTopIndex }
    val safeFocusIndex = queueState.focusIndex.takeIf { it in lyrics.indices }
        ?: safeFallbackIndex
        ?: -1
    val focusSlotIndex = when {
        safeFocusIndex < 0 -> -1
        safeFocusIndex == queueState.focusIndex -> queueState.focusQueuePosition
        else -> trackQueue.slotFor(safeFocusIndex)
    }
    val trackPreviewFocusIndex: Int
    val trackPreviewSlotIndex: Int
    if (safeFocusIndex >= 0) {
        trackPreviewFocusIndex = safeFocusIndex
        trackPreviewSlotIndex = focusSlotIndex
    } else {
        val previewIdx = trackQueue.queueIndices.firstOrNull { it != secondaryTopIndex } ?: -1
        trackPreviewFocusIndex = previewIdx
        trackPreviewSlotIndex = if (previewIdx >= 0) trackQueue.slotFor(previewIdx) else -1
    }
    val firstMiniIndex = lyrics.indexOfFirst { it.hasMiniLyric() }
    val flowFocusIndex = queueState.displayState.displayFocusIndex.takeIf { it in lyrics.indices }
        ?: fallbackValidIndex
        ?: firstMiniIndex
    val isFocusIlluminated = safeFocusIndex >= 0 && queueState.isFocusIlluminated
    val isCompanionVisible = safeFocusIndex >= 0 && queueState.isCompanionVisible
    return PosterSceneTargets(
        safeFocusIndex = safeFocusIndex,
        focusSlotIndex = focusSlotIndex,
        trackPreviewFocusIndex = trackPreviewFocusIndex,
        trackPreviewSlotIndex = trackPreviewSlotIndex,
        flowFocusIndex = flowFocusIndex,
        secondaryTopIndex = secondaryTopIndex,
        isFocusIlluminated = isFocusIlluminated,
        isCompanionVisible = isCompanionVisible
    )
}

internal fun resolvePosterSceneTargets(
    lyrics: List<LyricLine>,
    positionMs: Long,
    holdMs: Int = DEFAULT_LINE_END_HOLD_MS,
    fallbackIndex: Int = -1
): PosterSceneTargets {
    val interludes = lyrics.interludes()
    val policy = resolveLineHoldPolicy(holdMs = holdMs, interludes = interludes)
    val timeline = LyricTimelines.get(lyrics, holdPolicy = policy)
    val displayIndex = LyricDisplayIndex.from(lyrics, interludes = interludes)
    val trackQueue = PosterTrackQueue.from(lyrics, displayIndex)
    val singleTrackTimeline = PosterSingleTrackTimeline(lyrics, displayIndex, timeline)
    val queueState = resolvePosterQueueAndOverlap(
        lines = lyrics,
        trackQueue = trackQueue,
        singleTrackTimeline = singleTrackTimeline,
        displayIndex = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
    return resolvePosterSceneTargets(
        lyrics = lyrics,
        trackQueue = trackQueue,
        queueState = queueState,
        fallbackIndex = fallbackIndex
    )
}

/**
 * Shared state holder driving timeline indexing, focus illumination, and queue windowing
 * across all poster lyric scenes.
 */
internal class PosterLyricState(
    val lyrics: List<LyricLine>,
    val interludes: List<AppleMusicInterlude>,
    val holdPolicy: LineHoldPolicy,
    val timeline: LyricTimeline,
    val displayIndex: LyricDisplayIndex,
    val trackQueue: PosterTrackQueue,
    val queueState: State<PosterQueueAndOverlap>,
    val safeFocusIndex: Int,
    val flowFocusIndex: Int,
    val focusSlotIndex: Int,
    val isFocusIlluminated: Boolean,
    val focusIllumination: State<Float>,
    val companionAlpha: State<Float>,
    val position: State<Long>,
    val ambientSeconds: State<Float>,
    val trackPreviewFocusIndex: Int = safeFocusIndex,
    val trackPreviewSlotIndex: Int = focusSlotIndex,
    val isCompanionVisible: Boolean = isFocusIlluminated
)

@Composable
internal fun rememberPosterLyricState(
    lyrics: List<LyricLine>,
    fallbackIndex: Int,
    position: State<Long>,
    ambientSeconds: State<Float>,
    lineEndHoldMs: Int
): PosterLyricState {
    val interludes = remember(lyrics) { lyrics.interludes() }
    val holdPolicy = remember(interludes, lineEndHoldMs) {
        resolveLineHoldPolicy(holdMs = lineEndHoldMs, interludes = interludes)
    }
    val timeline = remember(lyrics, holdPolicy) {
        LyricTimelines.get(lyrics, holdPolicy = holdPolicy)
    }
    val displayIndex = remember(lyrics, interludes) {
        LyricDisplayIndex.from(lyrics, interludes = interludes)
    }
    val trackQueue = remember(lyrics, displayIndex) {
        PosterTrackQueue.from(lyrics, displayIndex)
    }
    val singleTrackTimeline = remember(lyrics, displayIndex, timeline) {
        PosterSingleTrackTimeline(lyrics, displayIndex, timeline)
    }
    val queueState = remember(lyrics, trackQueue, singleTrackTimeline, displayIndex, timeline, position) {
        derivedStateOf {
            resolvePosterQueueAndOverlap(
                lines = lyrics,
                trackQueue = trackQueue,
                singleTrackTimeline = singleTrackTimeline,
                displayIndex = displayIndex,
                timeline = timeline,
                positionMs = position.value
            )
        }
    }
    val currentQueue by queueState
    val targets = resolvePosterSceneTargets(
        lyrics = lyrics,
        trackQueue = trackQueue,
        queueState = currentQueue,
        fallbackIndex = fallbackIndex
    )
    val focusIllumination = animateFloatAsState(
        targetValue = if (targets.isFocusIlluminated) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterLyricIllumination"
    )
    val companionAlpha = animateFloatAsState(
        targetValue = if (targets.isCompanionVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterCompanionAlpha"
    )
    return remember(
        lyrics,
        interludes,
        holdPolicy,
        timeline,
        displayIndex,
        trackQueue,
        queueState,
        targets,
        focusIllumination,
        companionAlpha,
        position,
        ambientSeconds
    ) {
        PosterLyricState(
            lyrics = lyrics,
            interludes = interludes,
            holdPolicy = holdPolicy,
            timeline = timeline,
            displayIndex = displayIndex,
            trackQueue = trackQueue,
            queueState = queueState,
            safeFocusIndex = targets.safeFocusIndex,
            flowFocusIndex = targets.flowFocusIndex,
            focusSlotIndex = targets.focusSlotIndex,
            isFocusIlluminated = targets.isFocusIlluminated,
            focusIllumination = focusIllumination,
            companionAlpha = companionAlpha,
            position = position,
            ambientSeconds = ambientSeconds,
            trackPreviewFocusIndex = targets.trackPreviewFocusIndex,
            trackPreviewSlotIndex = targets.trackPreviewSlotIndex,
            isCompanionVisible = targets.isCompanionVisible
        )
    }
}
