package com.ella.music.data.lyrics.timeline

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.earliestStartMs
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.AppleMusicInterlude
import com.ella.music.ui.player.interludes
import java.util.TreeSet

internal const val DEFAULT_LINE_END_HOLD_MS = 800
internal const val INFINITE_LINE_END_HOLD_MS = -1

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
 * Default hold policy: keep a finished line illuminated up to [holdMs] after its singing end
 * (or indefinitely when [holdMs] < 0), clipped at the earliest visual entry of any subsequent
 * line belonging to a different group and at the start of any subsequent real interlude.
 *
 * Uses [List] for [interludeStarts] so structural value equality works directly as a cache key.
 */
internal data class DefaultCrossGroupHoldPolicy(
    val holdMs: Long = DEFAULT_LINE_END_HOLD_MS.toLong(),
    val interludeStarts: List<Long> = emptyList()
) : LineHoldPolicy {
    override fun holdUntilMs(
        lineIndex: Int,
        line: LyricLine,
        lineEndMs: Long,
        lines: List<LyricLine>,
        visualStarts: List<Long>
    ): Long {
        if (holdMs == 0L) return lineEndMs
        val visualStart = visualStarts[lineIndex]
        val nextEntry = lines.indices.asSequence().filter { other ->
            other != lineIndex &&
                !lines[other].isOpeningMetadata &&
                lines[other].hasTiming &&
                lines[other].text.isNotBlank() &&
                visualStarts[other] > visualStart &&
                (line.groupId.isBlank() || lines[other].groupId != line.groupId)
        }.minOfOrNull { visualStarts[it] } ?: Long.MAX_VALUE
        val nextInterlude = interludeStarts.firstOrNull { it >= lineEndMs } ?: Long.MAX_VALUE
        val cap = minOf(nextEntry, nextInterlude)
        if (holdMs < 0L) return cap
        val target = if (lineEndMs > Long.MAX_VALUE - holdMs) Long.MAX_VALUE else lineEndMs + holdMs
        return minOf(target, cap)
    }
}

internal fun resolveLineHoldPolicy(
    holdMs: Int = DEFAULT_LINE_END_HOLD_MS,
    interludes: List<AppleMusicInterlude> = emptyList()
): LineHoldPolicy {
    val normalizedHoldMs = if (holdMs < 0) INFINITE_LINE_END_HOLD_MS.toLong() else holdMs.toLong()
    val starts = if (interludes.isEmpty()) emptyList() else interludes.map { it.startMs }.sorted().distinct()
    return DefaultCrossGroupHoldPolicy(
        holdMs = normalizedHoldMs,
        interludeStarts = starts
    )
}

/**
 * Immutable event index expressing actual singing intervals only (excluding opening metadata
 * and untimed plain-text lines). [frameAt] is an absolute query, so seeks and reopened windows agree.
 */
internal class LyricTimeline(
    val lines: List<LyricLine>,
    val advanceMs: Long = 400L,
    val holdPolicy: LineHoldPolicy = DefaultCrossGroupHoldPolicy(DEFAULT_LINE_END_HOLD_MS.toLong())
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
            val end = line.primaryEndMs(nextLine = lines.getOrNull(i + 1))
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
        var holdMsTag: Int?,
        val timeline: LyricTimeline
    )

    private val cache = ArrayDeque<CacheEntry>()

    @Synchronized
    fun get(
        lines: List<LyricLine>,
        advanceMs: Long = 400L,
        holdMs: Int = DEFAULT_LINE_END_HOLD_MS
    ): LyricTimeline {
        val normalizedHoldMs = if (holdMs < 0) INFINITE_LINE_END_HOLD_MS else holdMs
        cache.firstOrNull {
            it.lines === lines && it.advanceMs == advanceMs && it.holdMsTag == normalizedHoldMs
        }?.let { return it.timeline }
        val policy = resolveLineHoldPolicy(holdMs = normalizedHoldMs, interludes = lines.interludes())
        cache.firstOrNull {
            it.lines === lines && it.advanceMs == advanceMs && it.holdPolicy == policy
        }?.let {
            it.holdMsTag = normalizedHoldMs
            return it.timeline
        }
        return LyricTimeline(lines, advanceMs, policy).also {
            cache.addFirst(CacheEntry(lines, advanceMs, policy, normalizedHoldMs, it))
            if (cache.size > 8) cache.removeLast()
        }
    }

    @Synchronized
    fun get(
        lines: List<LyricLine>,
        advanceMs: Long = 400L,
        holdPolicy: LineHoldPolicy
    ): LyricTimeline {
        cache.firstOrNull {
            it.lines === lines && it.advanceMs == advanceMs && it.holdPolicy == holdPolicy
        }?.let { return it.timeline }
        return LyricTimeline(lines, advanceMs, holdPolicy).also {
            cache.addFirst(CacheEntry(lines, advanceMs, holdPolicy, holdMsTag = null, it))
            if (cache.size > 8) cache.removeLast()
        }
    }
}
