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
        extractExternalWords(parts, end)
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
        pronunciationWords = extractExternalWords(pronunciationTrack?.parts.orEmpty(), end)
    )
}

private fun extractExternalWords(
    parts: List<TimedTextPart>,
    fallbackEndMs: Long
): List<LyricWord> {
    val timed = parts.filter { it.startMs != null && it.text.isNotEmpty() }
    if (timed.isEmpty()) return emptyList()
    val words = ArrayList<LyricWord>(timed.size)
    var pendingSpace = ""
    timed.forEachIndexed { index, part ->
        if (part.text.isBlank()) {
            pendingSpace += part.text
            return@forEachIndexed
        }
        val start = part.startMs!!
        val nextStart = timed.drop(index + 1).firstOrNull { it.text.isNotBlank() }?.startMs
        val end = part.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs.takeIf { it > start }
            ?: start
        val text = pendingSpace + part.text
        pendingSpace = ""
        words += LyricWord(
            text = text,
            startMs = start,
            endMs = end.coerceAtLeast(start),
            ruby = part.ruby
        )
    }
    if (pendingSpace.isNotEmpty() && words.isNotEmpty()) {
        val last = words.removeAt(words.lastIndex)
        words += last.copy(text = last.text + pendingSpace)
    }
    return words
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
    if (isEmpty() || lineText.isBlank() || !lineText.any { it.isWhitespace() }) return this

    val result = mutableListOf<LyricWord>()
    var cursor = 0

    forEachIndexed { index, word ->
        val start = lineText.indexOf(word.text, startIndex = cursor)
        if (start < 0) {
            result += word
            return@forEachIndexed
        }

        val end = start + word.text.length
        val nextText = getOrNull(index + 1)?.text
        val nextStart = if (nextText != null) lineText.indexOf(nextText, startIndex = end) else -1
        val suffix = when {
            nextStart > end -> lineText.substring(end, nextStart)
            nextText == null && end < lineText.length -> lineText.substring(end)
            else -> ""
        }
        result += word.copy(text = word.text + suffix)
        cursor = end + suffix.length
    }

    return result.takeIf { it.size == size } ?: this
}
