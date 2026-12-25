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
    val isFocusIlluminated: Boolean = false
)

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
            val attachedBackgrounds = HashSet<Int>()
            val primaryByBackground = HashMap<Int, Int>()
            displayIndex.groups.forEach { group ->
                val primary = group.primaryIndex
                if (primary != null) {
                    group.backgroundIndices.forEach { bgIdx ->
                        attachedBackgrounds += bgIdx
                        primaryByBackground[bgIdx] = primary
                    }
                }
            }
            val queueIndices = lines.indices.filter { idx ->
                val line = lines[idx]
                !line.isOpeningMetadata && (!line.isBackground || idx !in attachedBackgrounds)
            }
            val slotByLineIndex = IntArray(lines.size) { -1 }
            for ((slot, lineIdx) in queueIndices.withIndex()) {
                slotByLineIndex[lineIdx] = slot
            }
            for ((bgIdx, primaryIdx) in primaryByBackground) {
                if (bgIdx in slotByLineIndex.indices && primaryIdx in slotByLineIndex.indices) {
                    slotByLineIndex[bgIdx] = slotByLineIndex[primaryIdx]
                }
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
            isFocusIlluminated = false
        )
    }

    val focusIndex = displayState.displayFocusIndex
    val isFocusIlluminated = focusIndex >= 0 && focusIndex in displayState.illuminatedIndices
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
    val previousOverlapping: Int?
    if (singing.isEmpty() || (singing.size == 1 && singing.first() == focusIndex)) {
        overlappingPrimaryIndices = emptySet()
        previousOverlapping = null
    } else {
        var set: MutableSet<Int>? = null
        var maxBefore = -1
        var maxAny = -1
        for (idx in singing) {
            if (idx != focusIndex &&
                idx in lines.indices &&
                !lines[idx].isBackground &&
                !lines[idx].isOpeningMetadata
            ) {
                if (set == null) set = HashSet(4)
                set.add(idx)
                if (idx < focusIndex && idx > maxBefore) maxBefore = idx
                if (idx > maxAny) maxAny = idx
            }
        }
        overlappingPrimaryIndices = set ?: emptySet()
        previousOverlapping = when {
            maxBefore >= 0 -> maxBefore
            maxAny >= 0 -> maxAny
            else -> null
        }
    }

    return PosterQueueAndOverlap(
        displayState = displayState,
        focusIndex = focusIndex,
        queueIndices = queueIndices,
        focusQueuePosition = focusQueuePos,
        overlappingPrimaryIndices = overlappingPrimaryIndices,
        previousOverlappingPrimaryIndex = previousOverlapping,
        isFocusIlluminated = isFocusIlluminated
    )
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    displayIndex: LyricDisplayIndex,
    timeline: LyricTimeline,
    positionMs: Long
): PosterQueueAndOverlap {
    val trackQueue = PosterTrackQueue.from(lines, displayIndex)
    return resolvePosterQueueAndOverlap(
        lines = lines,
        trackQueue = trackQueue,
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
    return resolvePosterQueueAndOverlap(
        lines = lines,
        trackQueue = trackQueue,
        displayIndex = displayIndex,
        timeline = timeline,
        positionMs = positionMs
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
    val focusSlotIndex: Int,
    val isFocusIlluminated: Boolean,
    val focusIllumination: State<Float>,
    val position: State<Long>,
    val ambientSeconds: State<Float>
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
    val queueState = remember(lyrics, trackQueue, displayIndex, timeline, position) {
        derivedStateOf {
            resolvePosterQueueAndOverlap(
                lines = lyrics,
                trackQueue = trackQueue,
                displayIndex = displayIndex,
                timeline = timeline,
                positionMs = position.value
            )
        }
    }
    val currentQueue by queueState
    val safeFocusIndex = currentQueue.focusIndex.takeIf { it in lyrics.indices }
        ?: fallbackIndex.takeIf { it in lyrics.indices }
        ?: lyrics.indexOfFirst { it.hasMiniLyric() }
    val focusSlotIndex = if (safeFocusIndex == currentQueue.focusIndex) {
        currentQueue.focusQueuePosition
    } else {
        trackQueue.slotFor(safeFocusIndex)
    }
    val isFocusIlluminated = currentQueue.isFocusIlluminated
    val focusIllumination = animateFloatAsState(
        targetValue = if (isFocusIlluminated) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "posterLyricIllumination"
    )
    return remember(
        lyrics,
        interludes,
        holdPolicy,
        timeline,
        displayIndex,
        trackQueue,
        queueState,
        safeFocusIndex,
        focusSlotIndex,
        isFocusIlluminated,
        focusIllumination,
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
            safeFocusIndex = safeFocusIndex,
            focusSlotIndex = focusSlotIndex,
            isFocusIlluminated = isFocusIlluminated,
            focusIllumination = focusIllumination,
            position = position,
            ambientSeconds = ambientSeconds
        )
    }
}
