package com.ella.music.ui.player

import com.ella.music.data.model.LyricLine

internal data class BackingVocalSpan(val lineIndex: Int, val startMs: Long, val endMs: Long)

internal fun backingVocalSpans(lyrics: List<LyricLine>): List<BackingVocalSpan> =
    lyrics.mapIndexedNotNull { index, line ->
        if (!line.isBackground || !line.hasTiming || line.text.isBlank()) return@mapIndexedNotNull null
        BackingVocalSpan(index, line.timeMs, line.endMs.coerceAtLeast(line.timeMs + 1L))
    }

/** Keep an ongoing backing vocal in the focus region while later lead vocals start. */
internal fun activeBackingVocalIndex(spans: List<BackingVocalSpan>, leadIndex: Int, positionMs: Long): Int? =
    spans.firstOrNull { it.lineIndex <= leadIndex && positionMs in it.startMs until it.endMs }?.lineIndex
