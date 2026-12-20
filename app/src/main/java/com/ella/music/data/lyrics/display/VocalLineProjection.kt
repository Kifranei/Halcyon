package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.document.*
import com.ella.music.data.model.*

/** Assign identity before the legacy spacing/companion matcher can reorder or combine entries.
 * The temporary keys are internal to this projection; files and editor identities are untouched.
 */
internal fun projectDocumentToVocalLines(
    document: LyricDocument,
    preferences: PlaybackDisplayPreferences = PlaybackDisplayPreferences()
): List<LyricLine> {
    val origins = mutableMapOf<String, LyricLineOrigin>()
    val bounded = document.expandedTimingBounds()
    val identified = bounded.copy(lines = bounded.lines.mapIndexed { p, line ->
        val group = "p:$p"
        fun Vocal.identified(v: Int, background: Boolean): Vocal {
            val key = "$group:v:$v"
            var offset = 0
            val words = units.map { unit ->
                val from = offset
                offset += if (unit.isLineBreak) 1 else unit.text.length
                LyricSourcePart(from, offset, unit.startMs, unit.endMs,
                    unit.rubies.map { LyricRubyPart(it.text, it.startMs, it.endMs) })
            }
            origins[key] = LyricLineOrigin(group, key, p, v, line.sourceXmlId ?: line.id,
                sourceXmlId ?: id, background, agentIds, fullText(), startMs.takeUnless { document.isPlainTextFallback }, endMs.takeUnless { document.isPlainTextFallback }, words,
                (translations + transliterations).map { track ->
                    var trackOffset = 0
                    LyricSourceTrack(track.kind.name, track.language, track.fullText(), track.parts.map { part ->
                        val from = trackOffset
                        trackOffset += part.text.length
                        LyricSourcePart(from, trackOffset, part.startMs, part.endMs)
                    })
                })
            return copy(id = key)
        }
        line.copy(id = group, primary = line.primary?.identified(0, false),
            backgrounds = line.backgrounds.mapIndexed { b, vocal -> vocal.identified(b + 1, true) })
    })
    return projectDocumentToLines(identified, preferences).flatMap { line ->
        val primary = line.origin ?: line.vocalId?.let(origins::get)
        val background = line.backgroundVocal
        if (line.text.isNotBlank() && background != null) {
            listOf(line.copy(origin = primary, backgroundText = null, backgroundWords = emptyList(),
                backgroundStartMs = null, backgroundEndMs = null, backgroundTranslation = null,
                backgroundVocal = null, backgroundBeforePrimary = false),
                LyricLine(background.startMs ?: line.timeMs, "", translation = background.translation,
                    pronunciation = background.pronunciation, pronunciationWords = background.pronunciationWords,
                    agent = line.agent, agentName = line.agentName, backgroundText = background.text,
                    backgroundWords = background.words, backgroundTranslation = background.translation,
                    backgroundStartMs = background.startMs, backgroundEndMs = background.endMs,
                    isTtml = line.isTtml, endMs = background.endMs, sourceLineId = line.sourceLineId,
                    vocalId = background.vocalId, hasExplicitRuby = background.hasExplicitRuby,
                    rubySegments = background.rubySegments, backgroundVocal = background,
                    origin = background.vocalId?.let(origins::get)))
        } else listOf(line.copy(origin = primary))
    }.let { projected ->
        val seen = projected.mapNotNull { it.origin?.id }.toSet()
        projected + origins.values.filter { origin -> origin.id !in seen && origin.startMs == null && origin.text.isNotBlank() &&
            !(preferences.ignoreHeaderTags && com.ella.music.data.parser.LyricTextFilters.isHeaderTagLine(origin.text)) }.map { origin ->
            LyricLine(0, if (origin.background) "" else origin.text,
                backgroundText = origin.text.takeIf { origin.background }, origin = origin, inferredEnd = true)
        }
    }.map { line ->
        val origin = line.origin ?: return@map line
        val start = origin.startMs?.let { (it - document.fileOffsetMs).coerceAtLeast(0) }
        val end = origin.endMs?.let { (it - document.fileOffsetMs).coerceAtLeast(0) }
        val sourceReading = origin.companions.firstOrNull { track -> track.kind == "TRANSLITERATION" &&
            track.text.filterNot(Char::isWhitespace) == line.pronunciation.orEmpty().filterNot(Char::isWhitespace) }
        val readingWords = sourceReading?.parts?.map { part ->
            val from = part.startMs?.let { (it - document.fileOffsetMs).coerceAtLeast(0) } ?: 0
            val until = if (part.startMs != null && part.endMs != null) (part.endMs - document.fileOffsetMs).coerceAtLeast(0) else from
            LyricWord(sourceReading.text.substring(part.from, part.until), from, until)
        } ?: line.pronunciationWords
        line.copy(timeMs = minOf(line.timeMs, start ?: line.timeMs), endMs = end ?: line.endMs,
            pronunciationWords = readingWords,
            backgroundStartMs = if (origin.background) start ?: line.backgroundStartMs else null,
            backgroundEndMs = if (origin.background) end ?: line.backgroundEndMs else null,
            inferredEnd = origin.endMs == null)
    }.sortedWith(compareBy<LyricLine> { it.earliestStartMs() }
        .thenBy { it.origin?.paragraphIndex }.thenBy { it.origin?.vocalIndex })
}

/** Implicit primary ends look for the next primary, never an intervening background. */
internal fun List<LyricLine>.withVocalPlaybackIntervals(): List<LyricLine> {
    var nextPrimary: Long? = null
    val result = toMutableList()
    for (index in indices.reversed()) {
        val line = this[index]
        val origin = line.origin ?: continue
        val end = if (origin.endMs == null) {
            val wordEnd = (if (origin.background) line.backgroundWords else line.words).maxOfOrNull { it.endMs }
            maxOf(line.timeMs + 1, wordEnd ?: if (!origin.background) nextPrimary ?: (line.timeMs + 4_000) else line.endMs ?: (line.timeMs + 4_000))
        } else line.endMs ?: line.timeMs + 1
        result[index] = line.copy(endMs = end, backgroundEndMs = if (origin.background) end else null)
        if (!origin.background && line.timeMs != nextPrimary) nextPrimary = line.timeMs
    }
    return result
}
