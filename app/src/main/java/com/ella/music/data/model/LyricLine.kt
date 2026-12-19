package com.ella.music.data.model

data class LyricRubyPart(
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null
)

data class LyricRubySegment(
    val baseText: String,
    val ruby: List<LyricRubyPart> = emptyList(),
    val startMs: Long? = null,
    val endMs: Long? = null
) {
    val rubyText: String
        get() = ruby.joinToString("") { it.text }
}

data class LyricBackgroundVocal(
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val rubySegments: List<LyricRubySegment> = emptyList(),
    val hasExplicitRuby: Boolean = false,
    val pronunciation: String? = null,
    val pronunciationWords: List<LyricWord> = emptyList(),
    val translation: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val vocalId: String? = null
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val translation: String? = null,
    val pronunciation: String? = null,
    val pronunciationWords: List<LyricWord> = emptyList(),
    val agent: String? = null,
    val agentName: String? = null,
    val backgroundText: String? = null,
    val backgroundWords: List<LyricWord> = emptyList(),
    val backgroundTranslation: String? = null,
    val backgroundStartMs: Long? = null,
    val backgroundEndMs: Long? = null,
    val isTtml: Boolean = false,
    val endMs: Long? = null,
    val isOpeningMetadata: Boolean = false,
    /** A terminal line-end marker alone does not make a translation an independent vocal. */
    val hasExplicitWordTiming: Boolean = words.size > 1,
    val sourceLineId: String? = null,
    val vocalId: String? = null,
    val hasExplicitRuby: Boolean = false,
    val rubySegments: List<LyricRubySegment> = emptyList(),
    val backgroundBeforePrimary: Boolean = false,
    val backgroundVocal: LyricBackgroundVocal? = null,
    val origin: LyricLineOrigin? = null,
    val inferredEnd: Boolean = false
)

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val ruby: List<LyricRubyPart> = emptyList()
) {
    val rubyText: String
        get() = ruby.joinToString("") { it.text }
}

fun LyricLine.earliestStartMs(): Long {
    val bgStart = backgroundStartMs ?: backgroundVocal?.startMs
    return when {
        text.isBlank() && bgStart != null -> bgStart
        bgStart != null && backgroundBeforePrimary -> minOf(timeMs, bgStart)
        else -> timeMs
    }
}

fun LyricLine.primaryVocalEndMs(
    nextLine: LyricLine? = null,
    nextLineStartMs: Long? = null,
    fallbackDurationMs: Long = 4_000L
): Long {
    if (origin != null) return (endMs ?: words.maxOfOrNull { it.endMs } ?: timeMs + fallbackDurationMs).coerceAtLeast(timeMs + 1)
    val resolvedNextLineStartMs = (nextLineStartMs ?: nextLine?.earliestStartMs())?.takeIf { it > timeMs }
    val mainWordEndMs = words.maxOfOrNull { it.endMs }
    val mainEnd = mainWordEndMs ?: endMs
    val cappedEnd = when {
        resolvedNextLineStartMs == null -> mainEnd
        mainEnd == null -> resolvedNextLineStartMs
        mainEnd > resolvedNextLineStartMs &&
            !preservesPrimaryOverlapWith(
                nextLine = nextLine,
                sungEndMs = mainEnd
            ) -> resolvedNextLineStartMs
        else -> mainEnd
    }
    return (cappedEnd ?: timeMs + fallbackDurationMs).coerceAtLeast(timeMs + 1L)
}

fun LyricLine.backgroundVocalStartMs(): Long? {
    if (backgroundText.isNullOrBlank() && backgroundVocal == null) return null
    return backgroundStartMs
        ?: backgroundVocal?.startMs
        ?: backgroundWords.minOfOrNull { it.startMs }
        ?: backgroundVocal?.words?.minOfOrNull { it.startMs }
        ?: timeMs
}

fun LyricLine.backgroundVocalEndMs(
    nextLine: LyricLine? = null,
    nextLineStartMs: Long? = null,
    fallbackDurationMs: Long = 4_000L
): Long? {
    val startMs = backgroundVocalStartMs() ?: return null
    if (origin != null) return (backgroundEndMs ?: endMs ?: startMs + fallbackDurationMs).coerceAtLeast(startMs + 1)
    val resolvedNextLineStartMs = (nextLineStartMs ?: nextLine?.earliestStartMs())?.takeIf { it > startMs }
    val explicitEnd = backgroundEndMs
        ?: backgroundVocal?.endMs
        ?: backgroundWords.maxOfOrNull { it.endMs }
        ?: backgroundVocal?.words?.maxOfOrNull { it.endMs }
        ?: endMs.takeIf { text.isBlank() }
    val resolvedEnd = when {
        explicitEnd != null && (isTtml || backgroundWords.isNotEmpty() || backgroundVocal?.words?.isNotEmpty() == true) ->
            explicitEnd
        explicitEnd != null && resolvedNextLineStartMs != null ->
            minOf(explicitEnd, resolvedNextLineStartMs)
        explicitEnd != null -> explicitEnd
        else -> resolvedNextLineStartMs ?: (startMs + fallbackDurationMs)
    }
    return resolvedEnd.coerceAtLeast(startMs + 1L)
}

fun LyricLine.primaryEndMs(
    nextLine: LyricLine? = null,
    nextLineStartMs: Long? = null,
    fallbackDurationMs: Long = 4_000L
): Long {
    if (origin != null) return if (origin.background) backgroundVocalEndMs(fallbackDurationMs = fallbackDurationMs) ?: timeMs + fallbackDurationMs
        else primaryVocalEndMs(fallbackDurationMs = fallbackDurationMs)
    val resolvedNextLineStartMs = (nextLineStartMs ?: nextLine?.earliestStartMs())?.takeIf { it > timeMs }
    if (text.isBlank() && !backgroundText.isNullOrBlank()) {
        val explicitBackgroundEnd = backgroundEndMs
            ?: backgroundVocal?.endMs
            ?: backgroundWords.maxOfOrNull { it.endMs }
            ?: backgroundVocal?.words?.maxOfOrNull { it.endMs }
            ?: endMs
        val backgroundOnlyEnd = when {
            explicitBackgroundEnd != null &&
                (isTtml || backgroundWords.isNotEmpty() || backgroundVocal?.words?.isNotEmpty() == true) ->
                explicitBackgroundEnd
            explicitBackgroundEnd != null && resolvedNextLineStartMs != null ->
                minOf(explicitBackgroundEnd, resolvedNextLineStartMs)
            explicitBackgroundEnd != null -> explicitBackgroundEnd
            else -> resolvedNextLineStartMs ?: (timeMs + fallbackDurationMs)
        }
        return backgroundOnlyEnd.coerceAtLeast(timeMs + 1L)
    }

    val mainWordEndMs = words.maxOfOrNull { it.endMs }
    val backgroundWordEndMs = backgroundWords.maxOfOrNull { it.endMs }
        ?: backgroundVocal?.words?.maxOfOrNull { it.endMs }
    val backgroundTimedEndMs = listOfNotNull(
        backgroundEndMs ?: backgroundVocal?.endMs,
        backgroundWordEndMs
    ).maxOrNull()
    val mainEnd = when {
        mainWordEndMs != null && backgroundTimedEndMs != null -> maxOf(mainWordEndMs, backgroundTimedEndMs)
        mainWordEndMs != null -> mainWordEndMs
        backgroundTimedEndMs != null -> backgroundTimedEndMs
        else -> endMs
    }
    val cappedEnd = when {
        resolvedNextLineStartMs == null -> mainEnd
        mainEnd == null -> resolvedNextLineStartMs
        mainEnd > resolvedNextLineStartMs &&
            !preservesPrimaryOverlapWith(
                nextLine = nextLine,
                sungEndMs = mainEnd
            ) -> resolvedNextLineStartMs
        else -> mainEnd
    }
    return (cappedEnd ?: timeMs + fallbackDurationMs).coerceAtLeast(timeMs + 1L)
}

private fun LyricLine.preservesPrimaryOverlapWith(
    nextLine: LyricLine?,
    sungEndMs: Long
): Boolean {
    val nextLineStartMs = nextLine?.earliestStartMs() ?: return false
    if (sungEndMs <= nextLineStartMs) return false
    // TTML explicitly times each vocal; different text and a missing/same agent are valid overlaps.
    if (isTtml) return true
    // Independent background lines overlapping a primary vocal never truncate the primary end time.
    if (nextLine.text.isBlank() && (!nextLine.backgroundText.isNullOrBlank() || nextLine.backgroundVocal != null)) {
        return true
    }
    // Word timings carry their own end, including overlapping ELRC vocals.
    if (!isTtml && words.isNotEmpty() && nextLine.words.isNotEmpty()) return true
    if (!isTtml && !nextLine.isTtml && timeMs == nextLineStartMs) return true
    val currentAgent = agent?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    val nextAgent = nextLine.agent?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    if (currentAgent == nextAgent) return false
    if (!((currentAgent == "v1" && nextAgent == "v2") ||
            (currentAgent == "v2" && nextAgent == "v1"))
    ) {
        return false
    }

    val currentText = normalizedDuetText()
    val nextText = nextLine.normalizedDuetText()
    return currentText.isNotBlank() && currentText == nextText
}

private fun LyricLine.normalizedDuetText(): String =
    buildString {
        append(text)
        if (!backgroundText.isNullOrBlank()) append(backgroundText)
    }.lowercase()
        .replace(Regex("""\s+"""), "")

fun LyricLine.isSingingAt(positionMs: Long, nextLine: LyricLine? = null): Boolean =
    positionMs >= earliestStartMs() && positionMs < primaryEndMs(nextLine = nextLine)

fun List<LyricLine>.shiftedBy(offsetMs: Long): List<LyricLine> {
    if (offsetMs == 0L || isEmpty()) return this
    fun Long.shift() = (this + offsetMs).coerceAtLeast(0L)
    fun Long?.shiftNullable() = this?.let { (it + offsetMs).coerceAtLeast(0L) }
    fun LyricRubyPart.shifted() = copy(
        startMs = startMs.shiftNullable(),
        endMs = endMs.shiftNullable()
    )
    fun LyricRubySegment.shifted() = copy(
        ruby = ruby.map { it.shifted() },
        startMs = startMs.shiftNullable(),
        endMs = endMs.shiftNullable()
    )
    fun LyricWord.shifted() = copy(
        startMs = startMs.shift(),
        endMs = endMs.shift(),
        ruby = ruby.map { it.shifted() }
    )
    fun LyricBackgroundVocal.shifted() = copy(
        words = words.map { it.shifted() },
        rubySegments = rubySegments.map { it.shifted() },
        pronunciationWords = pronunciationWords.map { it.shifted() },
        startMs = startMs.shiftNullable(),
        endMs = endMs.shiftNullable()
    )

    return map { line ->
        line.copy(
            timeMs = line.timeMs.shift(),
            words = line.words.map { it.shifted() },
            pronunciationWords = line.pronunciationWords.map { it.shifted() },
            backgroundWords = line.backgroundWords.map { it.shifted() },
            backgroundStartMs = line.backgroundStartMs.shiftNullable(),
            backgroundEndMs = line.backgroundEndMs.shiftNullable(),
            endMs = line.endMs.shiftNullable(),
            rubySegments = line.rubySegments.map { it.shifted() },
            backgroundVocal = line.backgroundVocal?.shifted()
        )
    }
}
