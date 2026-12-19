package com.ella.music.ui.poster

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubySegment
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.primaryEndMs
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
    val isBackgroundOnly = line.text.isBlank()
    val bgVocal = line.backgroundVocal
    val sourceText = line.text.ifBlank {
        bgVocal?.text?.ifBlank { null } ?: line.backgroundText.orEmpty().ifBlank { "♪" }
    }
    val sourceWords = line.words.ifEmpty {
        if (isBackgroundOnly) {
            bgVocal?.words?.ifEmpty { line.backgroundWords } ?: line.backgroundWords
        } else {
            emptyList()
        }
    }
    val sourcePronunciationWords = if (isBackgroundOnly) {
        bgVocal?.pronunciationWords?.ifEmpty { line.pronunciationWords } ?: line.pronunciationWords
    } else {
        line.pronunciationWords
    }
    val sourceRubySegments = if (isBackgroundOnly) {
        bgVocal?.rubySegments.orEmpty()
    } else {
        line.rubySegments
    }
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
        if (sourceWords.isEmpty() && sourceRubySegments.isNotEmpty()) {
            var segOffset = 0
            sourceRubySegments.forEach { segment ->
                val segEnd = segOffset + segment.baseText.length
                if (segment.ruby.isNotEmpty() && segEnd > segOffset) {
                    add(segOffset until segEnd)
                }
                segOffset = segEnd
            }
        }
    }
    val ranges = posterWordRanges(text, atomicRubyIntervals)

    // Pre-compute each token's sliced LyricWords and preserved Ruby bindings.
    val claimedRubySourceWords = HashSet<Int>()
    val tokenTimedWords = ranges.map { range ->
        timedRanges.mapNotNull { indexed ->
            val from = maxOf(indexed.start, range.first)
            val to = minOf(indexed.end, range.last + 1)
            if (from >= to) return@mapNotNull null
            val word = indexed.word
            val duration = (word.endMs - word.startMs).coerceAtLeast(0L)
            // Count code points rather than UTF-16 units, so supplementary characters don't
            // take twice the share of the source word's duration.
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

    // Assign each pronunciation reading to at most one token (maximum time overlap, earliest tie-break)
    // so a reading spanning multiple sliced characters/words is never duplicated.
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

    // Map line-level rubySegments (for untimed lines) by character offset without duplication.
    val rubySegmentsByToken = Array(ranges.size) { mutableListOf<LyricRubySegment>() }
    if (sourceWords.isEmpty() && sourceRubySegments.isNotEmpty()) {
        var segOffset = 0
        sourceRubySegments.forEach { segment ->
            val segStart = segOffset
            val segEnd = segOffset + segment.baseText.length
            segOffset = segEnd
            if (segment.ruby.isEmpty() || segEnd <= segStart) return@forEach
            val targetToken = ranges.indexOfFirst { range ->
                segStart <= range.last && segEnd > range.first
            }
            if (targetToken >= 0) {
                rubySegmentsByToken[targetToken] += segment
            }
        }
    }

    return ranges.mapIndexed { index, range ->
        val timed = tokenTimedWords[index]
        val readings = readingsByToken[index]
        val tokenRubySegments = rubySegmentsByToken[index]
        val tokenHasExplicitRuby = timed.any { it.ruby.isNotEmpty() } || tokenRubySegments.any { it.ruby.isNotEmpty() }
        line.copy(
            timeMs = timed.minOf { it.startMs },
            text = text.substring(range),
            words = timed,
            endMs = timed.maxOf { it.endMs },
            translation = null,
            pronunciation = readings.joinToString("") { it.text }.ifBlank { null },
            pronunciationWords = readings,
            backgroundText = null,
            backgroundWords = emptyList(),
            backgroundTranslation = null,
            backgroundStartMs = null,
            backgroundEndMs = null,
            hasExplicitRuby = tokenHasExplicitRuby,
            rubySegments = tokenRubySegments,
            backgroundBeforePrimary = false,
            backgroundVocal = null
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
