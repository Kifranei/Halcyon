package com.ella.music.ui.components

import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.backgroundVocalEndMs
import com.ella.music.data.model.backgroundVocalStartMs
import com.ella.music.data.model.earliestStartMs
import com.ella.music.viewmodel.CompactVocalRole
import com.ella.music.viewmodel.compactLyricIndexAt
import com.ella.music.isMusicSymbolOnly
import com.ella.music.viewmodel.resolveForCompactVocalRole

internal data class MiniPlayerLyricPresentation(
    val primaryText: String?,
    val secondaryText: String?,
    val timing: MiniPlayerLyricTiming?
)

internal fun miniPlayerBackingText(line: LyricLine?): String? =
    (line?.backgroundVocal?.text ?: line?.backgroundText)
        ?.takeIf { text -> text.isNotBlank() && text.any { it.isLetterOrDigit() } }

internal fun miniPlayerAlignEnd(agent: String?): Boolean = agent.equals("v2", true)

internal fun resolveMiniPlayerLyricPresentation(
    lyrics: List<LyricLine>,
    positionMs: Long,
    secondaryMode: Int,
    suppressLeadingZero: Boolean = false
): MiniPlayerLyricPresentation {
    if (lyrics.isEmpty()) return MiniPlayerLyricPresentation(null, null, null)

    val target = compactLyricIndexAt(
        positionMs = positionMs,
        lyrics = lyrics,
        suppressLeadingZero = suppressLeadingZero
    )
    val rawLine = lyrics.getOrNull(target.index)
        ?: return MiniPlayerLyricPresentation(null, null, null)
    val nextLine = lyrics.getOrNull(target.index + 1)
    val useBackgroundAsPrimary = target.vocalRole == CompactVocalRole.BACKGROUND || rawLine.text.isBlank()

    if (useBackgroundAsPrimary) {
        val resolved = rawLine.resolveForCompactVocalRole(CompactVocalRole.BACKGROUND)
        val primaryText = resolved.text.takeIf { it.isNotBlank() && !it.isMusicSymbolOnly() }
        val secondaryText = when (secondaryMode) {
            SettingsManager.LYRIC_SECONDARY_TRANSLATION -> resolved.translation?.takeIf { it.isNotBlank() }
            SettingsManager.LYRIC_SECONDARY_PRONUNCIATION -> resolved.pronunciation?.takeIf { it.isNotBlank() }
            else -> null
        }
        val bgStart = rawLine.backgroundVocalStartMs() ?: resolved.timeMs
        val bgEnd = rawLine.backgroundVocalEndMs(
            nextLine = nextLine,
            fallbackDurationMs = 5_000L
        ) ?: (bgStart + 5_000L)
        return MiniPlayerLyricPresentation(
            primaryText = primaryText,
            secondaryText = secondaryText,
            timing = MiniPlayerLyricTiming(
                lineStartMs = bgStart,
                lineEndMs = bgEnd,
                words = resolved.words,
                agent = resolved.agent,
                backgroundWords = emptyList(),
                backgroundText = null
            )
        )
    }

    val primaryText = rawLine.text.takeIf { it.isNotBlank() && !it.isMusicSymbolOnly() }
    val backingText = miniPlayerBackingText(rawLine)
    val bgStart = rawLine.backgroundVocalStartMs()
    val bgEnd = rawLine.backgroundVocalEndMs(nextLine = nextLine)
    val hasExplicitBgTiming = rawLine.backgroundStartMs != null ||
        rawLine.backgroundVocal?.startMs != null ||
        rawLine.backgroundWords.isNotEmpty() ||
        rawLine.backgroundVocal?.words?.isNotEmpty() == true
    val backingActive = backingText != null && (
        if (hasExplicitBgTiming) {
            bgStart != null && bgEnd != null && positionMs >= bgStart && positionMs < bgEnd
        } else {
            true
        }
    )
    val secondaryText = if (backingActive) {
        backingText
    } else {
        when (secondaryMode) {
            SettingsManager.LYRIC_SECONDARY_TRANSLATION -> rawLine.translation?.takeIf { it.isNotBlank() }
            SettingsManager.LYRIC_SECONDARY_PRONUNCIATION -> rawLine.pronunciation?.takeIf { it.isNotBlank() }
            else -> null
        }
    }
    val activeBgWords = if (backingActive) {
        rawLine.backgroundVocal?.words?.ifEmpty { rawLine.backgroundWords } ?: rawLine.backgroundWords
    } else {
        emptyList()
    }
    val lineStartMs = rawLine.timeMs
    val lineEndMs = rawLine.endMs
        ?: nextLine?.earliestStartMs()?.takeIf { it > lineStartMs }
        ?: (lineStartMs + 5_000L)
    return MiniPlayerLyricPresentation(
        primaryText = primaryText,
        secondaryText = secondaryText,
        timing = MiniPlayerLyricTiming(
            lineStartMs = lineStartMs,
            lineEndMs = lineEndMs,
            words = rawLine.words,
            agent = rawLine.agent,
            backgroundWords = activeBgWords,
            backgroundText = if (backingActive) backingText else null
        )
    )
}
