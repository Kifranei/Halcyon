package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.backgroundVocalEndMs
import com.ella.music.data.model.backgroundVocalStartMs
import com.ella.music.data.model.primaryVocalEndMs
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

/**
 * Projects a display [LyricLine] into independent primary and secondary vocal tracks for external
 * lyric outlets. Standalone background lines promote their background vocal to [ExternalLyricLine.primary]
 * with [ExternalLyricLine.secondary] set to `null`; combined lines keep lead and background metadata
 * strictly separated so background translations or timings never leak onto the primary track.
 */
internal fun LyricLine.toExternalLyricLine(
    nextLine: LyricLine? = null,
    fallbackDurationMs: Long = 3_000L
): ExternalLyricLine? {
    val bgText = firstNonBlank(backgroundVocal?.text, backgroundText)
    val bgWords = backgroundVocal?.words?.ifEmpty { backgroundWords } ?: backgroundWords

    if (text.isBlank()) {
        val promotedText = bgText ?: return null
        val startMs = backgroundVocalStartMs() ?: timeMs
        val endMs = backgroundVocalEndMs(
            nextLine = nextLine,
            fallbackDurationMs = fallbackDurationMs
        ) ?: (startMs + fallbackDurationMs)
        return ExternalLyricLine(
            primary = ExternalVocalTrack(
                text = promotedText,
                words = bgWords,
                startMs = startMs,
                endMs = endMs,
                translation = firstNonBlank(backgroundVocal?.translation, backgroundTranslation, translation),
                pronunciation = firstNonBlank(backgroundVocal?.pronunciation, pronunciation),
                pronunciationWords = backgroundVocal?.pronunciationWords?.takeIf { it.isNotEmpty() }
                    ?: pronunciationWords
            ),
            secondary = null,
            agent = agent,
            isTtml = isTtml,
            isOpeningMetadata = isOpeningMetadata
        )
    }

    val primary = ExternalVocalTrack(
        text = text,
        words = words,
        startMs = timeMs,
        endMs = primaryVocalEndMs(
            nextLine = nextLine,
            fallbackDurationMs = fallbackDurationMs
        ),
        translation = translation?.takeIf { it.isNotBlank() },
        pronunciation = pronunciation?.takeIf { it.isNotBlank() },
        pronunciationWords = pronunciationWords
    )

    val secondary = bgText?.let { resolvedBgText ->
        val bgStart = backgroundVocalStartMs() ?: timeMs
        val bgEnd = backgroundVocalEndMs(
            nextLine = nextLine,
            fallbackDurationMs = fallbackDurationMs
        ) ?: (bgStart + fallbackDurationMs)
        ExternalVocalTrack(
            text = resolvedBgText,
            words = bgWords,
            startMs = bgStart,
            endMs = bgEnd,
            translation = firstNonBlank(backgroundVocal?.translation, backgroundTranslation),
            pronunciation = backgroundVocal?.pronunciation?.takeIf { it.isNotBlank() },
            pronunciationWords = backgroundVocal?.pronunciationWords.orEmpty()
        )
    }

    return ExternalLyricLine(
        primary = primary,
        secondary = secondary,
        agent = agent,
        isTtml = isTtml,
        isOpeningMetadata = isOpeningMetadata
    )
}

/**
 * Projects a single [ExternalVocalTrack] for compact single-line outlets according to [vocalRole].
 * Standalone background lines always promote their background track; combined lines return only the
 * requested vocal track without cross-track translation or pronunciation fallback.
 */
internal fun LyricLine.toExternalVocalTrack(
    vocalRole: CompactVocalRole = CompactVocalRole.PRIMARY,
    nextLine: LyricLine? = null,
    fallbackDurationMs: Long = 3_000L
): ExternalVocalTrack? {
    val projected = toExternalLyricLine(
        nextLine = nextLine,
        fallbackDurationMs = fallbackDurationMs
    ) ?: return null
    return when {
        text.isBlank() -> projected.primary
        vocalRole == CompactVocalRole.BACKGROUND -> projected.secondary ?: projected.primary
        else -> projected.primary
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

private fun firstNonBlank(vararg values: String?): String? =
    values.firstOrNull { !it.isNullOrBlank() }
