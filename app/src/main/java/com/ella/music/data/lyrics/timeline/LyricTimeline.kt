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
 * Immutable event index expressing actual singing intervals only (excluding opening metadata
 * and untimed plain-text lines). [frameAt] is an absolute query, so seeks and reopened windows agree.
 */
internal class LyricTimeline(val lines: List<LyricLine>, advanceMs: Long = 400L, holdMs: Long = 800L) {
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
            val nextEntry = lines.indices.asSequence().filter { other ->
                other != i &&
                    !lines[other].isOpeningMetadata &&
                    lines[other].hasTiming &&
                    visualStarts[other] > visualStarts[i] &&
                    (line.groupId.isBlank() || lines[other].groupId != line.groupId)
            }.minOfOrNull { visualStarts[it] }
            interval(end, minOf(end + holdMs, nextEntry ?: Long.MAX_VALUE), 2)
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

/** Small identity cache for legacy outlets. It does not hash or compare an entire lyric list. */
internal object LyricTimelines {
    private val cache = ArrayDeque<Pair<List<LyricLine>, LyricTimeline>>()
    fun get(lines: List<LyricLine>): LyricTimeline {
        cache.firstOrNull { it.first === lines }?.let { return it.second }
        return LyricTimeline(lines).also {
            cache.addFirst(lines to it)
            if (cache.size > 8) cache.removeLast()
        }
    }
}
