package com.ella.music.ui.poster

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.primaryEndMs
import com.ella.music.data.model.toDisplayWords
import com.ella.music.data.model.toPronunciationWords
import com.ella.music.data.model.toTimedTextParts
import java.text.BreakIterator
import java.util.Locale

private data class IndexedWordRange(
    val sourceWordIndex: Int,
    val start: Int,
    val end: Int,
    val word: LyricWord
)

/** Split visual words without losing the timing of syllables inside an English word. */
internal fun posterLyricWords(line: LyricLine, nextLine: LyricLine? = null): List<LyricLine> {
    val sourceText = line.text.ifBlank { "♪" }
    val sourceWords = line.toDisplayWords()
    val sourcePronunciationWords = line.toPronunciationWords()
    val sourceRubyParts = line.parts.filter { it.ruby.isNotEmpty() }

    val words = sourceWords.ifEmpty {
        listOf(LyricWord(sourceText, line.timeMs, line.primaryEndMs(nextLine)))
    }
    val text = words.joinToString("") { it.text }
    var wordOffset = 0
    val timedRanges = words.mapIndexed { index, word ->
        val start = wordOffset
        wordOffset += word.text.length
        IndexedWordRange(index, start, wordOffset, word)
    }
    val atomicRubyIntervals = buildList {
        timedRanges.forEach { range ->
            if (range.word.ruby.isNotEmpty() && range.end > range.start) {
                add(range.start until range.end)
            }
        }
        if (sourceWords.isEmpty() && sourceRubyParts.isNotEmpty()) {
            sourceRubyParts.forEach { part ->
                val from = part.from.coerceIn(0, text.length)
                val until = part.until.coerceIn(from, text.length)
                if (until > from) add(from until until)
            }
        }
    }
    val ranges = posterWordRanges(text, atomicRubyIntervals)

    val claimedRubySourceWords = HashSet<Int>()
    val tokenTimedWords = ranges.map { range ->
        timedRanges.mapNotNull { indexed ->
            val from = maxOf(indexed.start, range.first)
            val to = minOf(indexed.end, range.last + 1)
            if (from >= to) return@mapNotNull null
            val word = indexed.word
            val duration = (word.endMs - word.startMs).coerceAtLeast(0L)
            val length = word.text.codePointCount(0, word.text.length).coerceAtLeast(1)
            fun at(offset: Int) = word.startMs + duration * word.text.codePointCount(0, offset) / length
            val preservedRuby = if (word.ruby.isNotEmpty() && claimedRubySourceWords.add(indexed.sourceWordIndex)) {
                word.ruby
            } else {
                emptyList()
            }
            LyricWord(
                text = text.substring(from, to),
                startMs = at(from - indexed.start),
                endMs = at(to - indexed.start),
                ruby = preservedRuby
            )
        }
    }

    val readingsByToken = Array(ranges.size) { mutableListOf<LyricWord>() }
    sourcePronunciationWords.forEach { reading ->
        var bestToken = -1
        var bestOverlap = 0L
        tokenTimedWords.forEachIndexed { tokenIndex, timed ->
            val overlap = timed.sumOf { word ->
                val start = maxOf(word.startMs, reading.startMs)
                val end = minOf(word.endMs, reading.endMs)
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
    val untimedRubyByToken = Array(ranges.size) { mutableListOf<com.ella.music.data.model.LyricRubyPart>() }
    if (sourceWords.isEmpty() && sourceRubyParts.isNotEmpty()) {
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
        val timed = tokenTimedWords[index]
        val readings = readingsByToken[index]
        val extraRuby = untimedRubyByToken[index]
        val enrichedTimed = if (extraRuby.isNotEmpty() && timed.isNotEmpty() && timed.none { it.ruby.isNotEmpty() }) {
            listOf(timed.first().copy(ruby = extraRuby)) + timed.drop(1)
        } else {
            timed
        }
        val tokenParts = enrichedTimed.toTimedTextParts()
        val tokenHasExplicitRuby = tokenParts.any { it.ruby.isNotEmpty() }
        val pronTrack = if (readings.isNotEmpty()) {
            SelectedCompanionTrack(
                text = readings.joinToString("") { it.text },
                language = line.pronunciationTrack?.language,
                parts = readings.toTimedTextParts()
            )
        } else {
            null
        }
        line.copy(
            timeMs = enrichedTimed.minOf { it.startMs },
            text = text.substring(range),
            endMs = enrichedTimed.maxOf { it.endMs },
            parts = tokenParts,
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
