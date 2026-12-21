package com.ella.music.data.lyrics.timeline

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryEndMs
import java.util.TreeSet

internal data class TimelineFrame(
    val intervalStartMs: Long,
    val singing: Set<Int>,
    val visual: Set<Int>,
    val held: Set<Int>,
    val contentFocus: Int,
    val instrumental: Boolean
) {
    val illuminated: Set<Int> = visual + held
}

/**
 * Pluggable post-singing hold policy controlling how long a finished vocal remains in
 * [TimelineFrame.held] before dimming out.
 */
internal interface LineHoldPolicy {
    fun holdUntilMs(
        lineIndex: Int,
        line: LyricLine,
        lineEndMs: Long,
        lines: List<LyricLine>,
        visualStarts: List<Long>
    ): Long
}

/**
 * Default hold policy: keep a finished line illuminated up to [holdMs] after its singing end,
 * clipped at the earliest visual entry of any subsequent line belonging to a different group.
 */
internal data class DefaultCrossGroupHoldPolicy(val holdMs: Long = 800L) : LineHoldPolicy {
    override fun holdUntilMs(
        lineIndex: Int,
        line: LyricLine,
        lineEndMs: Long,
        lines: List<LyricLine>,
        visualStarts: List<Long>
    ): Long {
        if (holdMs <= 0L) return lineEndMs
        val nextEntry = lines.indices.asSequence().filter { other ->
            other != lineIndex &&
                !lines[other].isOpeningMetadata &&
                lines[other].hasTiming &&
                visualStarts[other] > visualStarts[lineIndex] &&
                (line.groupId.isBlank() || lines[other].groupId != line.groupId)
        }.minOfOrNull { visualStarts[it] }
        return minOf(lineEndMs + holdMs, nextEntry ?: Long.MAX_VALUE)
    }
}

/**
 * Immutable event index expressing actual singing intervals only (excluding opening metadata
 * and untimed plain-text lines). [frameAt] is an absolute query, so seeks and reopened windows agree.
 */
internal class LyricTimeline(
    val lines: List<LyricLine>,
    val advanceMs: Long = 400L,
    val holdPolicy: LineHoldPolicy = DefaultCrossGroupHoldPolicy(800L)
) {
    constructor(lines: List<LyricLine>, advanceMs: Long, holdMs: Long) :
        this(lines, advanceMs, DefaultCrossGroupHoldPolicy(holdMs))

    private data class Event(val time: Long, val index: Int, val track: Int, val start: Boolean)
    private val boundaries: LongArray
    private val frames: List<TimelineFrame>
    private val empty = TimelineFrame(Long.MIN_VALUE, emptySet(), emptySet(), emptySet(), -1, true)

    init {
        val starts = lines.map { it.earliestStartMs() }
        val visualStarts = starts.map { (it - advanceMs).coerceAtLeast(0L) }
        val events = mutableListOf<Event>()
        lines.forEachIndexed { i, line ->
            if (line.isOpeningMetadata || !line.hasTiming || line.text.isBlank()) return@forEachIndexed
            val end = if (line.id.isNotBlank() || line.sourceEndMs != null || line.inferredEnd) {
                line.endMs.coerceAtLeast(starts[i] + 1L)
            } else {
                line.primaryEndMs(nextLine = lines.getOrNull(i + 1))
            }
            fun interval(start: Long, stop: Long, track: Int) {
                if (stop <= start) return
                events += Event(start, i, track, true)
                events += Event(stop, i, track, false)
            }
            interval(starts[i], end, 0)
            interval(visualStarts[i], end, 1)
            val holdUntil = holdPolicy.holdUntilMs(i, line, end, lines, visualStarts)
            interval(end, holdUntil, 2)
        }
        val ordered = events.sortedWith(compareBy<Event> { it.time }.thenBy { it.start }.thenBy { it.index })
        val sets = List(3) { TreeSet<Int>() }
        val framesBuilder = mutableListOf<TimelineFrame>()
        var cursor = 0
        var lastFocus = -1
        while (cursor < ordered.size) {
            val time = ordered[cursor].time
            while (cursor < ordered.size && ordered[cursor].time == time) {
                val event = ordered[cursor++]
                if (event.start) sets[event.track].add(event.index) else sets[event.track].remove(event.index)
            }
            val focus = selectFocus(sets[0])
            if (focus >= 0) lastFocus = focus
            framesBuilder += TimelineFrame(time, sets[0].toSet(), sets[1].toSet(), sets[2].toSet(), lastFocus, sets[0].isEmpty())
        }
        frames = framesBuilder
        boundaries = frames.map { it.intervalStartMs }.toLongArray()
    }

    fun isBackground(index: Int): Boolean = lines[index].isBackground

    fun selectFocus(indices: Collection<Int>): Int = indices.maxWithOrNull(
        compareBy<Int> { if (isBackground(it)) 0 else 1 }.thenBy { lines[it].earliestStartMs() }.thenBy { it }
    ) ?: -1

    fun frameAt(positionMs: Long): TimelineFrame {
        val found = boundaries.binarySearch(positionMs)
        return frames.getOrNull(if (found >= 0) found else -found - 2) ?: empty
    }
}

/** Small identity cache for legacy outlets. Keyed by line-list identity plus advance/hold policy. */
internal object LyricTimelines {
    private class CacheEntry(
        val lines: List<LyricLine>,
        val advanceMs: Long,
        val holdPolicy: LineHoldPolicy,
        val timeline: LyricTimeline
    )

    private val cache = ArrayDeque<CacheEntry>()

    fun get(
        lines: List<LyricLine>,
        advanceMs: Long = 400L,
        holdPolicy: LineHoldPolicy = DefaultCrossGroupHoldPolicy(800L)
    ): LyricTimeline {
        cache.firstOrNull {
            it.lines === lines && it.advanceMs == advanceMs && it.holdPolicy == holdPolicy
        }?.let { return it.timeline }
        return LyricTimeline(lines, advanceMs, holdPolicy).also {
            cache.addFirst(CacheEntry(lines, advanceMs, holdPolicy, it))
            if (cache.size > 8) cache.removeLast()
        }
    }
}
