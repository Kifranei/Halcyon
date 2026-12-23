package com.ella.music.data.model

data class LyricRubyPart(
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null
)

enum class VocalRole {
    PRIMARY,
    BACKGROUND,
    OPENING_METADATA
}

/**
 * Primary text word or companion track segment.
 * Retains source ranges and nullable source timestamps alongside shifted playback timestamps.
 */
data class TimedTextPart(
    val from: Int,
    val until: Int,
    val text: String,
    val sourceStartMs: Long? = null,
    val sourceEndMs: Long? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val ruby: List<LyricRubyPart> = emptyList()
)

/** Selected translation or transliteration track carrying its source/timed segments directly. */
data class SelectedCompanionTrack(
    val text: String,
    val language: String? = null,
    val parts: List<TimedTextPart> = emptyList()
) {
    val hasAuthoredTiming: Boolean
        get() = parts.any { it.sourceStartMs != null || it.sourceEndMs != null }

    val hasTimedParts: Boolean
        get() = parts.any { it.startMs != null && it.endMs != null }
}

enum class GroupBackgroundMode {
    NONE,
    EXPANDABLE_SINGLE,
    INDEPENDENT_MULTI,
    STANDALONE_BACKGROUND
}

/** Group relationship referencing indices in the vocal list without duplicating lyric text. */
data class LyricGroup(
    val groupId: String,
    val primaryIndex: Int?,
    val backgroundIndices: List<Int>,
    val backgroundMode: GroupBackgroundMode
)

/**
 * Unified single-vocal display model (primary, background, or opening metadata).
 * Lead and background vocals share the same primary fields; group relationships live in [LyricGroup].
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val endMs: Long = (timeMs + 4_000L).coerceAtLeast(timeMs + 1L),
    val id: String = "",
    val groupId: String = "",
    val role: VocalRole = VocalRole.PRIMARY,
    val paragraphIndex: Int = -1,
    val vocalIndex: Int = 0,
    val originalLineId: String? = null,
    val originalVocalId: String? = null,
    val agentIds: List<String> = emptyList(),
    val agent: String? = null,
    val agentName: String? = null,
    val sourceStartMs: Long? = null,
    val sourceEndMs: Long? = null,
    val hasTiming: Boolean = true,
    val inferredEnd: Boolean = false,
    val isTtml: Boolean = false,
    val parts: List<TimedTextPart> = emptyList(),
    val hasExplicitWordTiming: Boolean = parts.any {
        (it.sourceStartMs ?: it.sourceEndMs ?: it.startMs ?: it.endMs) != null && it.text.isNotBlank()
    },
    val hasExplicitRuby: Boolean = parts.any { it.ruby.isNotEmpty() },
    val pronunciationTrack: SelectedCompanionTrack? = null,
    val translationTrack: SelectedCompanionTrack? = null
) {
    val isBackground: Boolean get() = role == VocalRole.BACKGROUND
    val isOpeningMetadata: Boolean get() = role == VocalRole.OPENING_METADATA
    val hasAuthoredBodyTiming: Boolean
        get() = parts.any { it.sourceStartMs != null || it.sourceEndMs != null }
    val hasTimedBodyParts: Boolean
        get() = parts.any { it.startMs != null && it.endMs != null }
    val pronunciation: String? get() = pronunciationTrack?.text
    val translation: String? get() = translationTrack?.text
    val words: List<LyricWord> get() = toDisplayWords()
    val pronunciationWords: List<LyricWord> get() = toPronunciationWords()
}

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val ruby: List<LyricRubyPart> = emptyList()
) {
    val rubyText: String
        get() = ruby.joinToString("") { it.text }
}

fun List<LyricWord>.toTimedTextParts(preserveSourceTiming: Boolean = true): List<TimedTextPart> {
    var offset = 0
    return map { word ->
        val from = offset
        offset += word.text.length
        TimedTextPart(
            from = from,
            until = offset,
            text = word.text,
            sourceStartMs = if (preserveSourceTiming) word.startMs else null,
            sourceEndMs = if (preserveSourceTiming) word.endMs else null,
            startMs = word.startMs,
            endMs = word.endMs,
            ruby = word.ruby
        )
    }
}

fun LyricLine.toDisplayWords(): List<LyricWord> {
    if (!hasExplicitWordTiming && !isOpeningMetadata) return emptyList()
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
            ?: endMs.takeIf { it > start }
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

fun SelectedCompanionTrack.toDisplayWords(fallbackEndMs: Long? = null): List<LyricWord> {
    val timed = parts.filter { it.startMs != null && it.text.isNotBlank() }
    if (timed.isEmpty()) return emptyList()
    return timed.mapIndexed { index, part ->
        val start = part.startMs!!
        val nextStart = timed.getOrNull(index + 1)?.startMs
        val end = part.endMs
            ?: nextStart?.takeIf { it > start }
            ?: fallbackEndMs?.takeIf { it > start }
            ?: start
        LyricWord(
            text = part.text,
            startMs = start,
            endMs = end.coerceAtLeast(start)
        )
    }
}

fun LyricLine.toPronunciationWords(): List<LyricWord> =
    pronunciationTrack?.toDisplayWords(fallbackEndMs = endMs).orEmpty()

fun LyricLine.earliestStartMs(): Long = timeMs

fun LyricLine.primaryVocalEndMs(
    nextLine: LyricLine? = null,
    nextLineStartMs: Long? = null,
    fallbackDurationMs: Long = 4_000L
): Long {
    // Projected lines already carry their unified effective playback interval; never re-guess or truncate.
    if (id.isNotBlank() || sourceEndMs != null || inferredEnd) {
        return endMs.coerceAtLeast(timeMs + 1L)
    }
    val defaultEnd = (timeMs + 4_000L).coerceAtLeast(timeMs + 1L)
    if (endMs != defaultEnd && endMs > timeMs) {
        return endMs
    }
    val lastContentPart = parts.lastOrNull { it.text.isNotBlank() }
    val wordEnd = if (hasExplicitWordTiming && lastContentPart != null && (lastContentPart.sourceEndMs != null || lastContentPart.endMs != null)) {
        parts.mapNotNull { it.endMs }.maxOrNull()?.takeIf { it > timeMs }
    } else {
        null
    }
    val resolvedNext = (nextLineStartMs ?: nextLine?.timeMs)?.takeIf { it > timeMs }
    val baseEnd = wordEnd ?: resolvedNext ?: (timeMs + fallbackDurationMs)
    return baseEnd.coerceAtLeast(timeMs + 1L)
}

fun LyricLine.primaryEndMs(
    nextLine: LyricLine? = null,
    nextLineStartMs: Long? = null,
    fallbackDurationMs: Long = 4_000L
): Long = primaryVocalEndMs(
    nextLine = nextLine,
    nextLineStartMs = nextLineStartMs,
    fallbackDurationMs = fallbackDurationMs
)

fun LyricLine.isSingingAt(positionMs: Long, nextLine: LyricLine? = null): Boolean =
    hasTiming && positionMs >= timeMs && positionMs < primaryEndMs(nextLine = nextLine)

fun List<LyricLine>.shiftedBy(offsetMs: Long): List<LyricLine> {
    if (offsetMs == 0L || isEmpty()) return this
    fun Long.shift() = (this + offsetMs).coerceAtLeast(0L)
    fun Long?.shiftNullable() = this?.let { (it + offsetMs).coerceAtLeast(0L) }
    fun LyricRubyPart.shifted() = copy(
        startMs = startMs.shiftNullable(),
        endMs = endMs.shiftNullable()
    )
    fun TimedTextPart.shifted() = copy(
        startMs = startMs.shiftNullable(),
        endMs = endMs.shiftNullable(),
        ruby = ruby.map { it.shifted() }
    )
    fun SelectedCompanionTrack.shifted() = copy(
        parts = parts.map { it.shifted() }
    )

    return map { line ->
        if (!line.hasTiming) {
            line
        } else {
            val newTime = line.timeMs.shift()
            val newEnd = line.endMs.shift().coerceAtLeast(newTime + 1L)
            line.copy(
                timeMs = newTime,
                endMs = newEnd,
                parts = line.parts.map { it.shifted() },
                pronunciationTrack = line.pronunciationTrack?.shifted(),
                translationTrack = line.translationTrack?.shifted()
            )
        }
    }
}
