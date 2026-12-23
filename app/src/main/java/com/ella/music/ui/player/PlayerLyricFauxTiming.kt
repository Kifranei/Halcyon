package com.ella.music.ui.player

import com.ella.music.data.lyrics.display.visibleSingableGraphemeCount
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.primaryEndMs
import com.ella.music.data.model.toTimedTextParts

/**
 * #781 「逐行歌词逐字化」: synthesize karaoke timings for line-timed lyrics so the player can
 * sweep them like real word-timed rows. Each line's span [timeMs, primaryEndMs) is distributed
 * over display units — Latin text splits at word boundaries, CJK reveals per character — and
 * every unit's duration is weighted by its visible character count.
 *
 * Existing Ruby attachments and their real syllable timestamps are always preserved intact.
 */
internal fun List<LyricLine>.withPlayerFauxWordTiming(): List<LyricLine> =
    mapIndexed { index, line ->
        line.withPlayerFauxWordTiming(nextLine = getOrNull(index + 1))
    }

internal fun LyricLine.withPlayerFauxWordTiming(nextLine: LyricLine? = null): LyricLine {
    // Real karaoke (and TTML syllables) keep their authored timings; the opening title card
    // has its own scrub interaction.
    if (hasExplicitWordTiming || isOpeningMetadata) return this
    val startMs = timeMs
    val endMs = primaryEndMs(nextLine = nextLine).coerceAtLeast(startMs + 1L)
    val duration = endMs - startMs

    // Preserve explicit Ruby parts and their real syllable timestamps when synthesizing body timing.
    if (parts.any { it.ruby.isNotEmpty() }) {
        val weights = parts.map { it.text.visibleSingableGraphemeCount() }
        val totalWeight = weights.sum().coerceAtLeast(1)
        var elapsedWeight = 0
        var cursor = startMs
        val updatedParts = parts.mapIndexed { index, part ->
            val w = weights[index]
            val pStart = cursor
            val pEnd = if (w == 0) {
                pStart
            } else {
                elapsedWeight += w
                if (elapsedWeight == totalWeight) endMs
                else (startMs + duration * elapsedWeight / totalWeight).coerceAtLeast(pStart)
            }
            cursor = pEnd
            part.copy(
                sourceStartMs = null,
                sourceEndMs = null,
                startMs = pStart,
                endMs = pEnd
            )
        }
        return copy(parts = updatedParts, hasExplicitWordTiming = true)
    }

    val units = splitPlayerFauxWordUnits(text)
    if (units.size < 2) return this
    val weights = units.map { unit -> unit.count { !it.isWhitespace() }.coerceAtLeast(1) }
    val totalWeight = weights.sum().coerceAtLeast(1)
    val words = ArrayList<LyricWord>(units.size)
    var elapsedWeight = 0
    units.forEachIndexed { index, unit ->
        val wordStart = startMs + duration * elapsedWeight / totalWeight
        elapsedWeight += weights[index]
        val wordEnd = if (index == units.lastIndex) {
            endMs
        } else {
            (startMs + duration * elapsedWeight / totalWeight).coerceAtLeast(wordStart + 1L)
        }
        words += LyricWord(text = unit, startMs = wordStart, endMs = wordEnd)
    }
    // Synthesized words count as explicit timing so the line renders through the karaoke path
    // instead of the line-timed whole-line alpha.
    return copy(parts = words.toTimedTextParts(preserveSourceTiming = false), hasExplicitWordTiming = true)
}

/**
 * Returns the sung visible-grapheme progress fraction `[0f, 1f]` of [line]'s body at [clockMs],
 * naturally following body word speed changes and inter-word pauses. Falls back to linear
 * line progress over `[timeMs, endMs)` when the body has no timed parts.
 */
internal fun vocalBodySungCharFraction(line: LyricLine, clockMs: Long): Float {
    val timedParts = if (line.hasExplicitWordTiming) {
        line.parts.filter { it.startMs != null && it.endMs != null }
    } else {
        emptyList()
    }
    if (timedParts.isNotEmpty()) {
        var totalWeight = 0.0
        var sungWeight = 0.0
        for (part in timedParts) {
            val weight = part.text.visibleSingableGraphemeCount().toDouble()
            if (weight <= 0.0) continue
            totalWeight += weight
            val start = part.startMs!!
            val end = part.endMs!!
            val frac = when {
                end <= start -> if (clockMs >= start) 1.0 else 0.0
                else -> ((clockMs - start).toDouble() / (end - start).toDouble()).coerceIn(0.0, 1.0)
            }
            sungWeight += weight * frac
        }
        if (totalWeight > 0.0) {
            return (sungWeight / totalWeight).toFloat().coerceIn(0f, 1f)
        }
    }
    val span = (line.endMs - line.timeMs).coerceAtLeast(1L)
    return ((clockMs - line.timeMs).toFloat() / span).coerceIn(0f, 1f)
}

/**
 * Split [text] into consecutive reveal units whose concatenation reproduces the input exactly,
 * including whitespace: Latin runs end at word boundaries (trailing spaces stay on the unit),
 * CJK code points become single-character units, and bare punctuation attaches to the
 * preceding unit so it never flashes alone between characters.
 */
private fun splitPlayerFauxWordUnits(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val units = ArrayList<String>()
    val pending = StringBuilder()
    fun flushPending() {
        if (pending.isEmpty()) return
        val segment = pending.toString()
        if (segment.none { it.isLetterOrDigit() }) {
            if (units.isNotEmpty()) {
                pending.clear()
                units[units.lastIndex] = units.last() + segment
            }
            // Leading whitespace stays pending so it merges into the first emitted unit.
            return
        }
        pending.clear()
        units += segment
    }
    var index = 0
    while (index < text.length) {
        val char = text[index]
        when {
            char.isPlayerFauxCjkCharacter() -> {
                flushPending()
                val unit = StringBuilder().append(char)
                index++
                // Keep the spaces behind a CJK glyph inside its unit, matching the Latin rule.
                while (index < text.length && text[index].isWhitespace()) {
                    unit.append(text[index])
                    index++
                }
                units += unit.toString()
            }
            char.isWhitespace() -> {
                pending.append(char)
                index++
            }
            else -> {
                // A new Latin word starts after whitespace: close the previous unit.
                if (pending.isNotEmpty() && pending.last().isWhitespace()) flushPending()
                pending.append(char)
                index++
            }
        }
    }
    flushPending()
    return units
}

/** Same script classes the karaoke renderer treats as per-character CJK units. */
private fun Char.isPlayerFauxCjkCharacter(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
        block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.HANGUL_SYLLABLES
}
