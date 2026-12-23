package com.ella.music.ui.poster

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.primaryEndMs
import java.text.BreakIterator
import java.util.Locale

private data class IndexedPartRange(
    val sourcePartIndex: Int,
    val start: Int,
    val end: Int,
    val part: TimedTextPart
)

private fun extractPosterTimedParts(
    parts: List<TimedTextPart>,
    fallbackEndMs: Long
): List<TimedTextPart> {
    val timed = parts.filter { it.startMs != null && it.text.isNotEmpty() }
    if (timed.isEmpty()) return emptyList()
    val result = ArrayList<TimedTextPart>(timed.size)
    var pendingSpace = ""
    var offset = 0
    timed.forEachIndexed { index, part ->
        if (part.text.isBlank()) {
            pendingSpace += part.text
            return@forEachIndexed
        }
        val start = part.startMs!!
        val nextStart = timed.drop(index + 1).firstOrNull { it.text.isNotBlank() }?.startMs
        val end = (part.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs.takeIf { it > start }
            ?: start).coerceAtLeast(start)
        val text = pendingSpace + part.text
        pendingSpace = ""
        val from = offset
        offset += text.length
        result += TimedTextPart(
            from = from,
            until = offset,
            text = text,
            sourceStartMs = part.sourceStartMs,
            sourceEndMs = part.sourceEndMs,
            startMs = start,
            endMs = end,
            ruby = part.ruby
        )
    }
    if (pendingSpace.isNotEmpty() && result.isNotEmpty()) {
        val last = result.removeAt(result.lastIndex)
        val mergedText = last.text + pendingSpace
        result += last.copy(until = last.from + mergedText.length, text = mergedText)
    }
    return result
}

private fun extractPosterCompanionParts(
    track: SelectedCompanionTrack?,
    fallbackEndMs: Long
): List<TimedTextPart> {
    val parts = track?.parts ?: return emptyList()
    val timed = parts.filter { it.startMs != null && it.text.isNotBlank() }
    if (timed.isEmpty()) return emptyList()
    var offset = 0
    return timed.mapIndexed { index, part ->
        val start = part.startMs!!
        val nextStart = timed.getOrNull(index + 1)?.startMs
        val end = (part.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs.takeIf { it > start }
            ?: start).coerceAtLeast(start)
        val from = offset
        offset += part.text.length
        TimedTextPart(
            from = from,
            until = offset,
            text = part.text,
            sourceStartMs = part.sourceStartMs,
            sourceEndMs = part.sourceEndMs,
            startMs = start,
            endMs = end
        )
    }
}

/** Split visual words without losing the timing of syllables inside an English word. */
internal fun posterLyricWords(line: LyricLine, nextLine: LyricLine? = null): List<LyricLine> {
    val sourceText = line.text.ifBlank { "♪" }
    val lineFallbackEndMs = line.primaryEndMs(nextLine)
    val sourceParts = if (line.hasAuthoredBodyTiming || line.hasTimedBodyParts || line.isOpeningMetadata) {
        extractPosterTimedParts(line.parts, lineFallbackEndMs)
    } else {
        emptyList()
    }
    val sourcePronParts = extractPosterCompanionParts(line.pronunciationTrack, line.endMs)
    val sourceRubyParts = line.parts.filter { it.ruby.isNotEmpty() }

    val parts = sourceParts.ifEmpty {
        listOf(
            TimedTextPart(
                from = 0,
                until = sourceText.length,
                text = sourceText,
                startMs = line.timeMs,
                endMs = lineFallbackEndMs
            )
        )
    }
    val text = parts.joinToString("") { it.text }
    var partOffset = 0
    val timedRanges = parts.mapIndexed { index, part ->
        val start = partOffset
        partOffset += part.text.length
        IndexedPartRange(index, start, partOffset, part)
    }
    val atomicRubyIntervals = buildList {
        timedRanges.forEach { range ->
            if (range.part.ruby.isNotEmpty() && range.end > range.start) {
                add(range.start until range.end)
            }
        }
        if (sourceParts.isEmpty() && sourceRubyParts.isNotEmpty()) {
            sourceRubyParts.forEach { part ->
                val from = part.from.coerceIn(0, text.length)
                val until = part.until.coerceIn(from, text.length)
                if (until > from) add(from until until)
            }
        }
    }
    val ranges = posterWordRanges(text, atomicRubyIntervals)

    val claimedRubySourceParts = HashSet<Int>()
    val tokenTimedParts = ranges.map { range ->
        var localOffset = 0
        timedRanges.mapNotNull { indexed ->
            val from = maxOf(indexed.start, range.first)
            val to = minOf(indexed.end, range.last + 1)
            if (from >= to) return@mapNotNull null
            val part = indexed.part
            val partStart = part.startMs ?: line.timeMs
            val partEnd = (part.endMs ?: lineFallbackEndMs).coerceAtLeast(partStart)
            val duration = (partEnd - partStart).coerceAtLeast(0L)
            val length = part.text.codePointCount(0, part.text.length).coerceAtLeast(1)
            fun at(offset: Int) = partStart + duration * part.text.codePointCount(0, offset) / length
            val preservedRuby = if (part.ruby.isNotEmpty() && claimedRubySourceParts.add(indexed.sourcePartIndex)) {
                part.ruby
            } else {
                emptyList()
            }
            val sliceText = text.substring(from, to)
            val sliceFrom = localOffset
            localOffset += sliceText.length
            val sliceStart = at(from - indexed.start)
            val sliceEnd = at(to - indexed.start)
            TimedTextPart(
                from = sliceFrom,
                until = localOffset,
                text = sliceText,
                sourceStartMs = sliceStart,
                sourceEndMs = sliceEnd,
                startMs = sliceStart,
                endMs = sliceEnd,
                ruby = preservedRuby
            )
        }
    }

    val readingsByToken = Array(ranges.size) { mutableListOf<TimedTextPart>() }
    sourcePronParts.forEach { reading ->
        val rStart = reading.startMs ?: return@forEach
        val rEnd = reading.endMs ?: rStart
        var bestToken = -1
        var bestOverlap = 0L
        tokenTimedParts.forEachIndexed { tokenIndex, timed ->
            val overlap = timed.sumOf { part ->
                val pStart = part.startMs ?: return@sumOf 0L
                val pEnd = part.endMs ?: pStart
                val start = maxOf(pStart, rStart)
                val end = minOf(pEnd, rEnd)
                (end - start).coerceAtLeast(0L)
            }
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                bestToken = tokenIndex
            }
        }
        if (bestToken >= 0) {
            readingsByToken[bestToken] += reading
        }
    }

    // Attach untimed Ruby parts to the first overlapping token when source has no word timing.
    val untimedRubyByToken = Array(ranges.size) { mutableListOf<LyricRubyPart>() }
    if (sourceParts.isEmpty() && sourceRubyParts.isNotEmpty()) {
        sourceRubyParts.forEach { part ->
            val targetToken = ranges.indexOfFirst { range ->
                part.from <= range.last && part.until > range.first
            }
            if (targetToken >= 0) {
                untimedRubyByToken[targetToken] += part.ruby
            }
        }
    }

    return ranges.mapIndexed { index, range ->
        val timed = tokenTimedParts[index]
        val readings = readingsByToken[index]
        val extraRuby = untimedRubyByToken[index]
        val enrichedTimed = if (extraRuby.isNotEmpty() && timed.isNotEmpty() && timed.none { it.ruby.isNotEmpty() }) {
            listOf(timed.first().copy(ruby = extraRuby)) + timed.drop(1)
        } else {
            timed
        }
        val tokenHasExplicitRuby = enrichedTimed.any { it.ruby.isNotEmpty() }
        val pronTrack = if (readings.isNotEmpty()) {
            var pronOffset = 0
            val pronParts = readings.map { r ->
                val from = pronOffset
                pronOffset += r.text.length
                r.copy(from = from, until = pronOffset)
            }
            SelectedCompanionTrack(
                text = readings.joinToString("") { it.text },
                language = line.pronunciationTrack?.language,
                parts = pronParts
            )
        } else {
            null
        }
        line.copy(
            timeMs = enrichedTimed.minOf { it.startMs ?: line.timeMs },
            text = text.substring(range),
            endMs = enrichedTimed.maxOf { it.endMs ?: lineFallbackEndMs },
            parts = enrichedTimed,
            hasExplicitWordTiming = enrichedTimed.isNotEmpty(),
            hasExplicitRuby = tokenHasExplicitRuby,
            pronunciationTrack = pronTrack,
            translationTrack = null
        )
    }
}

private fun posterWordRanges(text: String, atomicIntervals: List<IntRange> = emptyList()): List<IntRange> {
    val characters = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
    val ranges = mutableListOf<IntRange>()
    var start = characters.first()
    var groupStart = -1
    var groupEnd = -1
    fun flush() {
        if (groupStart >= 0) ranges += groupStart until groupEnd
        groupStart = -1
    }
    var end = characters.next()
    while (end != BreakIterator.DONE) {
        val atomic = atomicIntervals.firstOrNull { start in it }
        if (atomic != null && start == atomic.first) {
            flush()
            ranges += atomic
            var nextStart = start
            var nextEnd = end
            while (nextEnd != BreakIterator.DONE && nextEnd <= atomic.last) {
                nextStart = nextEnd
                nextEnd = characters.next()
            }
            start = nextEnd
            end = if (start != BreakIterator.DONE) characters.next() else BreakIterator.DONE
            continue
        }
        val part = text.substring(start, end)
        val codePoint = text.codePointAt(start)
        val script = Character.UnicodeScript.of(codePoint)
        val separateCharacter = script == Character.UnicodeScript.HAN ||
            script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA ||
            codePoint >= 0x1F000
        when {
            part.isBlank() -> flush()
            separateCharacter -> { flush(); ranges += start until end }
            part.all { !it.isLetterOrDigit() && it != '\'' && it != '’' } && groupStart < 0 && ranges.isNotEmpty() -> {
                ranges[ranges.lastIndex] = ranges.last().first until end
            }
            else -> { if (groupStart < 0) groupStart = start; groupEnd = end }
        }
        start = end
        end = characters.next()
    }
    flush()
    return ranges
}
