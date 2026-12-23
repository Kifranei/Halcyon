package com.ella.music.data.lyrics.display

import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.primaryEndMs
import com.ella.music.viewmodel.CompactVocalRole

internal data class ExternalVocalTrack(
    val text: String,
    val words: List<LyricWord>,
    val startMs: Long,
    val endMs: Long,
    val translation: String?,
    val pronunciation: String?,
    val pronunciationWords: List<LyricWord>
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)

    fun wordsWithLineSpacing(): List<LyricWord> = words.withLineSpacing(text)
}

internal data class ExternalLyricLine(
    val primary: ExternalVocalTrack,
    val secondary: ExternalVocalTrack?,
    val agent: String?,
    val isTtml: Boolean,
    val isOpeningMetadata: Boolean
)

internal fun LyricLine.toExternalVocalTrack(
    vocalRole: CompactVocalRole = CompactVocalRole.PRIMARY,
    nextLine: LyricLine? = null,
    fallbackDurationMs: Long = 3_000L
): ExternalVocalTrack? {
    if (text.isBlank()) return null
    val end = if (id.isNotBlank() || sourceEndMs != null || inferredEnd) {
        endMs.coerceAtLeast(timeMs + 1L)
    } else {
        primaryEndMs(nextLine = nextLine, fallbackDurationMs = fallbackDurationMs)
    }
    val words = if (hasAuthoredBodyTiming || hasTimedBodyParts || isOpeningMetadata) {
        extractExternalWords(parts, text, end)
    } else {
        emptyList()
    }
    return ExternalVocalTrack(
        text = text,
        words = words,
        startMs = timeMs,
        endMs = end,
        translation = translation?.takeIf { it.isNotBlank() },
        pronunciation = pronunciation?.takeIf { it.isNotBlank() },
        pronunciationWords = extractExternalWords(
            parts = pronunciationTrack?.parts.orEmpty(),
            expectedText = pronunciationTrack?.text ?: pronunciation.orEmpty(),
            fallbackEndMs = end
        )
    )
}

internal fun extractCompleteTimedPartsOrEmpty(
    parts: List<TimedTextPart>,
    expectedText: String,
    fallbackEndMs: Long
): List<TimedTextPart> {
    if (parts.isEmpty() || expectedText.isBlank()) return emptyList()
    // Reject static non-blank parts immediately so callers fall back to whole-line rendering/output.
    if (parts.any { it.startMs == null && it.text.isNotBlank() }) return emptyList()

    val hasValidRanges = parts.all { part ->
        part.from in 0..expectedText.length &&
            part.until in part.from..expectedText.length &&
            expectedText.substring(part.from, part.until) == part.text
    } && parts.zipWithNext().all { (prev, curr) ->
        prev.until <= curr.from
    }

    if (hasValidRanges) {
        if (expectedText.substring(0, parts.first().from).isNotBlank()) return emptyList()
        for (i in 0 until parts.lastIndex) {
            if (expectedText.substring(parts[i].until, parts[i + 1].from).isNotBlank()) {
                return emptyList()
            }
        }
        val trailingGap = expectedText.substring(parts.last().until)
        if (trailingGap.any { !it.isWhitespace() && !isTrailingPunctuationChar(it) }) {
            return emptyList()
        }
    } else {
        val partsCompact = parts.joinToString("") { it.text }.filterNot(Char::isWhitespace)
        val expectedCompact = expectedText.filterNot(Char::isWhitespace)
        val matchesCompact = partsCompact == expectedCompact || (
            expectedCompact.startsWith(partsCompact) &&
                expectedCompact.substring(partsCompact.length).all(::isTrailingPunctuationChar)
            )
        if (!matchesCompact) return emptyList()
    }

    val nonEmpty = parts.filter { it.text.isNotEmpty() }
    if (nonEmpty.isEmpty()) return emptyList()

    val result = ArrayList<TimedTextPart>(nonEmpty.size)
    var leadingSpace = ""
    var offset = 0
    nonEmpty.forEachIndexed { index, part ->
        if (part.text.isBlank()) {
            if (result.isEmpty()) {
                leadingSpace += part.text
            } else {
                val last = result.removeAt(result.lastIndex)
                val mergedText = last.text + part.text
                offset = last.from + mergedText.length
                result += last.copy(until = offset, text = mergedText)
            }
            return@forEachIndexed
        }
        val start = part.startMs!!
        val nextStart = nonEmpty.drop(index + 1).firstOrNull { it.text.isNotBlank() }?.startMs
        val end = (part.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs.takeIf { it > start }
            ?: start).coerceAtLeast(start)
        val mergedText = leadingSpace + part.text
        leadingSpace = ""
        val from = offset
        offset += mergedText.length
        result += TimedTextPart(
            from = from,
            until = offset,
            text = mergedText,
            sourceStartMs = part.sourceStartMs,
            sourceEndMs = part.sourceEndMs,
            startMs = start,
            endMs = end,
            ruby = part.ruby
        )
    }
    return result
}

private fun isTrailingPunctuationChar(ch: Char): Boolean = when (Character.getType(ch)) {
    Character.END_PUNCTUATION.toInt(),
    Character.FINAL_QUOTE_PUNCTUATION.toInt(),
    Character.OTHER_PUNCTUATION.toInt(),
    Character.DASH_PUNCTUATION.toInt() -> true
    else -> ch == '~' || ch == '～'
}

private fun extractExternalWords(
    parts: List<TimedTextPart>,
    expectedText: String,
    fallbackEndMs: Long
): List<LyricWord> {
    return extractCompleteTimedPartsOrEmpty(parts, expectedText, fallbackEndMs).mapNotNull { part ->
        val start = part.startMs ?: return@mapNotNull null
        val end = (part.endMs ?: start).coerceAtLeast(start)
        LyricWord(
            text = part.text,
            startMs = start,
            endMs = end,
            ruby = part.ruby
        )
    }
}

internal fun LyricLine.toExternalLyricLine(
    nextLine: LyricLine? = null,
    fallbackDurationMs: Long = 3_000L,
    companionBackground: LyricLine? = null
): ExternalLyricLine? {
    val primaryTrack = toExternalVocalTrack(
        nextLine = nextLine,
        fallbackDurationMs = fallbackDurationMs
    ) ?: return null
    val secondaryTrack = companionBackground?.toExternalVocalTrack(
        fallbackDurationMs = fallbackDurationMs
    )
    return ExternalLyricLine(
        primary = primaryTrack,
        secondary = secondaryTrack,
        agent = agent,
        isTtml = isTtml,
        isOpeningMetadata = isOpeningMetadata
    )
}

/**
 * Unidirectional adapter for external lyric outlets (notifications, status bar, vendor bridges,
 * share cards, lyric video, Web v1). Combines [GroupBackgroundMode.EXPANDABLE_SINGLE] groups into
 * primary + secondary tracks while emitting independent vocals on their own entries.
 */
internal fun PreparedPlaybackLyrics.toExternalLyricLines(
    fallbackDurationMs: Long = 3_000L
): List<ExternalLyricLine> {
    if (lines.isEmpty()) return emptyList()
    val attachedBgByPrimary = mutableMapOf<Int, Int>()
    val consumedBgIndices = mutableSetOf<Int>()
    groups.forEach { group ->
        if (group.backgroundMode == GroupBackgroundMode.EXPANDABLE_SINGLE) {
            val primaryIdx = group.primaryIndex
            val bgIdx = group.backgroundIndices.singleOrNull()
            if (primaryIdx != null && bgIdx != null) {
                attachedBgByPrimary[primaryIdx] = bgIdx
                consumedBgIndices += bgIdx
            }
        }
    }
    return buildList {
        lines.forEachIndexed { index, line ->
            if (index in consumedBgIndices) return@forEachIndexed
            val companion = attachedBgByPrimary[index]?.let { lines.getOrNull(it) }
            line.toExternalLyricLine(
                nextLine = lines.getOrNull(index + 1),
                fallbackDurationMs = fallbackDurationMs,
                companionBackground = companion
            )?.let { add(it) }
        }
    }
}

internal fun List<LyricWord>.withLineSpacing(lineText: String): List<LyricWord> {
    if (isEmpty() || lineText.isBlank()) return emptyList()

    val result = ArrayList<LyricWord>(size)
    var cursor = 0

    for (index in indices) {
        val word = this[index]
        val start = lineText.indexOf(word.text, startIndex = cursor)
        if (start < 0) return emptyList()

        val prefix = if (start > cursor) {
            val leadingGap = lineText.substring(cursor, start)
            if (index == 0 && leadingGap.isBlank()) {
                leadingGap
            } else {
                return emptyList()
            }
        } else {
            ""
        }

        val end = start + word.text.length
        val nextText = getOrNull(index + 1)?.text
        val nextStart = if (nextText != null) lineText.indexOf(nextText, startIndex = end) else -1
        val suffix = when {
            nextText != null -> {
                if (nextStart < 0) return emptyList()
                if (nextStart > end) {
                    val gap = lineText.substring(end, nextStart)
                    if (gap.any { !it.isWhitespace() }) return emptyList()
                    gap
                } else {
                    ""
                }
            }
            end < lineText.length -> {
                val trailingGap = lineText.substring(end)
                if (trailingGap.any { !it.isWhitespace() && !isTrailingPunctuationChar(it) }) {
                    return emptyList()
                }
                trailingGap
            }
            else -> ""
        }
        result += word.copy(text = prefix + word.text + suffix)
        cursor = end + suffix.length
    }

    return result.takeIf { it.size == size && it.joinToString("") { w -> w.text } == lineText } ?: emptyList()
}
