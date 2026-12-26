package com.ella.music.ui.components

import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.timeline.DEFAULT_LINE_END_HOLD_MS
import com.ella.music.data.lyrics.display.toExternalVocalTrack
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.primaryEndMs
import com.ella.music.isMusicSymbolOnly
import com.ella.music.viewmodel.compactLyricIndexAt

internal data class MiniPlayerLyricPresentation(
    val primaryText: String?,
    val secondaryText: String?,
    val timing: MiniPlayerLyricTiming?
)

internal fun miniPlayerBackingText(line: LyricLine?): String? =
    line?.takeIf { it.isBackground }?.text
        ?.takeIf { text -> text.isNotBlank() && text.any { it.isLetterOrDigit() } }

internal fun miniPlayerAlignEnd(agent: String?): Boolean = agent.equals("v2", true)

internal fun resolveMiniPlayerLyricPresentation(
    lyrics: List<LyricLine>,
    positionMs: Long,
    secondaryMode: Int,
    suppressLeadingZero: Boolean = false,
    lineEndHoldMs: Int = DEFAULT_LINE_END_HOLD_MS
): MiniPlayerLyricPresentation {
    if (lyrics.isEmpty()) return MiniPlayerLyricPresentation(null, null, null)

    val target = compactLyricIndexAt(
        positionMs = positionMs,
        lyrics = lyrics,
        suppressLeadingZero = suppressLeadingZero,
        lineEndHoldMs = lineEndHoldMs
    )
    val rawLine = lyrics.getOrNull(target.index)
        ?: return MiniPlayerLyricPresentation(null, null, null)
    val nextLine = lyrics.getOrNull(target.index + 1)

    val primaryText = rawLine.text.takeIf { it.isNotBlank() && !it.isMusicSymbolOnly() }
    val activeSiblingBg = if (!rawLine.isBackground && rawLine.groupId.isNotBlank()) {
        lyrics.withIndex().firstOrNull { (i, candidate) ->
            candidate.isBackground &&
                candidate.groupId == rawLine.groupId &&
                candidate.text.isNotBlank() &&
                candidate.text.any { it.isLetterOrDigit() } &&
                positionMs >= candidate.timeMs &&
                positionMs < candidate.primaryEndMs(nextLine = lyrics.getOrNull(i + 1))
        }?.value
    } else {
        null
    }

    val backingText = activeSiblingBg?.text
    val secondaryText = if (backingText != null) {
        backingText
    } else {
        when (secondaryMode) {
            SettingsManager.LYRIC_SECONDARY_TRANSLATION -> rawLine.translation?.takeIf { it.isNotBlank() }
            SettingsManager.LYRIC_SECONDARY_PRONUNCIATION -> rawLine.pronunciation?.takeIf { it.isNotBlank() }
            else -> null
        }
    }
    val activeBgWords = activeSiblingBg?.toExternalVocalTrack()?.words.orEmpty()
    val lineStartMs = rawLine.timeMs
    val lineEndMs = rawLine.primaryEndMs(nextLine = nextLine, fallbackDurationMs = 5_000L)

    return MiniPlayerLyricPresentation(
        primaryText = primaryText,
        secondaryText = secondaryText,
        timing = MiniPlayerLyricTiming(
            lineStartMs = lineStartMs,
            lineEndMs = lineEndMs,
            words = rawLine.toExternalVocalTrack(nextLine = nextLine, fallbackDurationMs = 5_000L)?.words.orEmpty(),
            agent = rawLine.agent,
            backgroundWords = activeBgWords,
            backgroundText = backingText
        )
    )
}
