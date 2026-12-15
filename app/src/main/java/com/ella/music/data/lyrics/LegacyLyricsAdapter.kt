package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFinding
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.parser.LrcParser

/**
 * Transitional adapter mapping legacy [LrcParser.LrcResult] outputs (LRC, ELRC, YRC, QRC, KRC,
 * Lyricify) into [LoadedLyrics]. Native format readers will replace this in PR 5.
 *
 * Legacy parsers already shift [LyricLine] timestamps by `-result.offset`. This adapter un-shifts
 * them back to the file timeline so [LyricDocument] consistently stores file-axis timestamps plus
 * a single [LyricDocument.fileOffsetMs].
 */
internal object LegacyLyricsAdapter {

    fun fromLegacyResult(
        result: LrcParser.LrcResult,
        format: LyricFormat,
        source: LyricSource = LyricSource.InMemory
    ): LoadedLyrics {
        val offset = result.offset
        fun Long.toFileTime(): Long = (this + offset).coerceAtLeast(0L)
        fun Long?.toFileTimeNullable(): Long? = this?.let { (it + offset).coerceAtLeast(0L) }

        val findings = mutableListOf<ReadFinding>()
        val agentMap = linkedMapOf<String, LyricAgent>()

        val docLines = result.lyrics.mapIndexed { index, line ->
            val lineId = "line-$index"
            if (offset > 0L && (line.timeMs == 0L || line.words.any { it.startMs == 0L })) {
                findings += ReadFinding(
                    code = ReadFindingCode.ESTIMATED_TIMING,
                    lineId = lineId,
                    lineIndex = index,
                    timeMs = 0L,
                    detail = "Line timestamp may have been clamped at zero by positive file offset",
                    blocksInPlaceOverwrite = true
                )
            }
            val agentIds = line.agent?.trim()?.takeIf { it.isNotBlank() }?.let { id ->
                agentMap.putIfAbsent(id, LyricAgent(id = id, name = line.agentName))
                listOf(id)
            } ?: emptyList()

            val primary = if (line.text.isNotBlank() || line.words.isNotEmpty()) {
                val units = if (line.words.isNotEmpty()) {
                    line.words.map { w ->
                        TextUnit(
                            text = w.text,
                            startMs = w.startMs.toFileTime(),
                            endMs = w.endMs.toFileTime(),
                            hasExplicitTiming = line.hasExplicitWordTiming
                        )
                    }
                } else {
                    listOf(TextUnit(text = line.text, hasExplicitTiming = false))
                }
                val translations = line.translation?.takeIf { it.isNotBlank() }?.let { tr ->
                    listOf(
                        CompanionTrack(
                            kind = CompanionKind.TRANSLATION,
                            origin = CompanionOrigin.MERGED_LINE,
                            order = 0,
                            rawText = tr
                        )
                    )
                } ?: emptyList()
                val transliterations = buildList {
                    if (line.pronunciationWords.isNotEmpty()) {
                        add(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                origin = CompanionOrigin.MERGED_LINE,
                                order = 0,
                                parts = line.pronunciationWords.map { pw ->
                                    TrackPart(
                                        text = pw.text,
                                        startMs = pw.startMs.toFileTime(),
                                        endMs = pw.endMs.toFileTime()
                                    )
                                },
                                rawText = line.pronunciation?.takeIf { it.isNotBlank() }
                            )
                        )
                    } else if (!line.pronunciation.isNullOrBlank()) {
                        add(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                origin = CompanionOrigin.MERGED_LINE,
                                order = 0,
                                rawText = line.pronunciation
                            )
                        )
                    }
                }
                if (transliterations.isNotEmpty() && (format == LyricFormat.LRC || format == LyricFormat.ELRC)) {
                    findings += ReadFinding(
                        code = ReadFindingCode.ADAPTER_INFERRED_COMPANION,
                        lineId = lineId,
                        lineIndex = index,
                        timeMs = line.timeMs.toFileTime(),
                        blocksInPlaceOverwrite = false
                    )
                }
                Vocal(
                    id = "$lineId-primary",
                    agentIds = agentIds,
                    startMs = line.timeMs.toFileTime(),
                    endMs = line.endMs.toFileTimeNullable(),
                    units = units,
                    translations = translations,
                    transliterations = transliterations
                )
            } else {
                null
            }

            val backgrounds = if (!line.backgroundText.isNullOrBlank() || line.backgroundWords.isNotEmpty()) {
                val bgUnits = if (line.backgroundWords.isNotEmpty()) {
                    line.backgroundWords.map { w ->
                        TextUnit(
                            text = w.text,
                            startMs = w.startMs.toFileTime(),
                            endMs = w.endMs.toFileTime(),
                            hasExplicitTiming = true
                        )
                    }
                } else {
                    listOf(TextUnit(text = line.backgroundText.orEmpty(), hasExplicitTiming = false))
                }
                val bgTranslations = line.backgroundTranslation?.takeIf { it.isNotBlank() }?.let { tr ->
                    listOf(
                        CompanionTrack(
                            kind = CompanionKind.TRANSLATION,
                            origin = CompanionOrigin.MERGED_LINE,
                            order = 0,
                            rawText = tr
                        )
                    )
                } ?: emptyList()
                listOf(
                    Vocal(
                        id = "$lineId-bg-0",
                        agentIds = agentIds,
                        startMs = (line.backgroundStartMs ?: line.timeMs).toFileTime(),
                        endMs = (line.backgroundEndMs ?: line.endMs).toFileTimeNullable(),
                        units = bgUnits,
                        translations = bgTranslations
                    )
                )
            } else {
                emptyList()
            }

            DocumentLine(
                id = lineId,
                startMs = line.timeMs.toFileTime(),
                endMs = line.endMs.toFileTimeNullable(),
                primary = primary,
                backgrounds = backgrounds
            )
        }

        val hasWordTiming = result.lyrics.any { it.hasExplicitWordTiming || it.words.size > 1 || it.backgroundWords.size > 1 }
        val timingKind = when {
            result.lyrics.isEmpty() -> LyricTimingKind.NONE
            hasWordTiming -> LyricTimingKind.WORD
            else -> LyricTimingKind.LINE
        }

        return LoadedLyrics(
            document = LyricDocument(
                sourceFormat = format,
                timingKind = timingKind,
                metadata = LyricMetadata(
                    title = result.title,
                    artist = result.artist,
                    album = result.album
                ),
                fileOffsetMs = offset,
                agents = agentMap.values.toList(),
                lines = docLines,
                isSynthesizedFromAdapter = true
            ),
            source = source,
            findings = findings
        )
    }

    fun fromPlainTextFallback(
        rawText: String,
        source: LyricSource = LyricSource.InMemory
    ): LoadedLyrics {
        val lines = rawText.lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .mapIndexed { index, text ->
                val lineId = "plain-$index"
                DocumentLine(
                    id = lineId,
                    startMs = null,
                    endMs = null,
                    primary = Vocal(
                        id = "$lineId-primary",
                        startMs = null,
                        endMs = null,
                        units = listOf(TextUnit(text = text, hasExplicitTiming = false)),
                        isTimingEstimated = true
                    )
                )
            }
            .toList()
        return LoadedLyrics(
            document = LyricDocument(
                sourceFormat = LyricFormat.PLAIN_TEXT,
                timingKind = LyricTimingKind.NONE,
                lines = lines,
                isSynthesizedFromAdapter = true
            ),
            source = source,
            findings = listOf(
                ReadFinding(
                    code = ReadFindingCode.ESTIMATED_TIMING,
                    blocksInPlaceOverwrite = true
                )
            )
        )
    }
}
