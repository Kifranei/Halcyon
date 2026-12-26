package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.document.expandedTimingBounds
import com.ella.music.data.lyrics.document.containerEndMs

import java.util.Locale

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal

/**
 * Pure-Kotlin TTML writer serializing a [LyricDocument] back to semantic TTML XML.
 *
 * Preserves primary vocals, multi-background `x-bg` vocals, independent background-only `<p>`,
 * Ruby containers (with optional per-syllable timing), header vs. inline translations and
 * transliterations (with two-level `for` references), agent declarations, and file-level offset.
 *
 * When a vocal carries multiple distinct inline-origin tracks sharing the same language (e.g.,
 * a built-in inline `x-roman` reading plus an untagged online transliteration), additional tracks
 * are emitted as header `<transliterations>` / `<translations>` entries referencing the line key
 * so they remain separate tracks on round-trip instead of merging into one inline `x-roman`.
 */
internal object TtmlWriter {

    private data class PartitionedTracks(
        val inlineTracks: List<CompanionTrack>,
        val headerTracks: List<CompanionTrack>
    )

    fun write(sourceDocument: LyricDocument): String {
        val document = sourceDocument.expandedTimingBounds()
        val usedKeys = document.lines.mapNotNull { it.sourceKey }.toMutableSet()
        val usedBgIds = document.lines.flatMap { line -> line.backgrounds.mapNotNull { it.sourceXmlId } }.toMutableSet()

        var syntheticKeyCounter = 1
        fun nextKey(): String {
            while (true) {
                val candidate = "L${syntheticKeyCounter++}"
                if (usedKeys.add(candidate)) return candidate
            }
        }

        var syntheticBgCounter = 1
        fun nextBgId(): String {
            while (true) {
                val candidate = "bg-${syntheticBgCounter++}"
                if (usedBgIds.add(candidate)) return candidate
            }
        }

        // Partition each vocal's tracks into inline vs. header so colliding same-language inline
        // tracks (such as built-in x-roman + online transliteration) stay distinct via header tracks.
        val primaryTranslations = HashMap<Int, PartitionedTracks>()
        val primaryTransliterations = HashMap<Int, PartitionedTracks>()
        val bgTranslations = HashMap<Pair<Int, Int>, PartitionedTracks>()
        val bgTransliterations = HashMap<Pair<Int, Int>, PartitionedTracks>()

        // Resolve line keys and bg xml:ids only when needed for header references.
        val resolvedLineKeys = HashMap<Int, String>()
        val resolvedBgXmlIds = HashMap<Pair<Int, Int>, String>()

        document.lines.forEachIndexed { lineIdx, line ->
            val pTr = line.primary?.let { partitionTracks(it.translations) }
            val pTl = line.primary?.let { partitionTracks(it.transliterations) }
            if (pTr != null) primaryTranslations[lineIdx] = pTr
            if (pTl != null) primaryTransliterations[lineIdx] = pTl

            var anyBgHasHeader = false
            line.backgrounds.forEachIndexed { bgIdx, bg ->
                val bTr = partitionTracks(bg.translations)
                val bTl = partitionTracks(bg.transliterations)
                bgTranslations[lineIdx to bgIdx] = bTr
                bgTransliterations[lineIdx to bgIdx] = bTl
                val thisBgHasHeader = bTr.headerTracks.isNotEmpty() || bTl.headerTracks.isNotEmpty()
                if (thisBgHasHeader) anyBgHasHeader = true
                val bgId = bg.sourceXmlId ?: if (thisBgHasHeader && line.backgrounds.size > 1) nextBgId() else null
                if (bgId != null) resolvedBgXmlIds[lineIdx to bgIdx] = bgId
            }

            val primaryHasHeader = (pTr?.headerTracks?.isNotEmpty() == true) ||
                (pTl?.headerTracks?.isNotEmpty() == true)
            val key = line.sourceKey ?: if (primaryHasHeader || anyBgHasHeader) nextKey() else null
            if (key != null) resolvedLineKeys[lineIdx] = key
        }

        val agentList = document.agents.distinctBy { it.id }

        val amllMetaEntries = buildAmllMetaEntries(document)
        val hasAmllMeta = amllMetaEntries.isNotEmpty()
        val timingAttr = when (document.timingKind) {
            LyricTimingKind.WORD -> "Word"
            LyricTimingKind.LINE -> "Line"
            LyricTimingKind.NONE -> "Line"
        }

        val totalEndMs = document.lines.mapNotNull { it.containerEndMs() ?: it.effectiveStartMs() }.maxOrNull()

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("""<tt xmlns="http://www.w3.org/ns/ttml"""")
            append(""" xmlns:tts="http://www.w3.org/ns/ttml#styling"""")
            append(""" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"""")
            append(""" xmlns:itunes="http://music.apple.com/lyric-ttml-internal"""")
            if (hasAmllMeta) {
                append(""" xmlns:amll="http://www.example.com/ns/amll"""")
            }
            if (document.xmlSpacePreserve) {
                append(""" xml:space="preserve"""")
            }
            document.language?.takeIf { it.isNotBlank() }?.let {
                append(""" xml:lang="${it.xmlEscapeAttr()}"""")
            }
            appendLine(""" itunes:timing="$timingAttr">""")

            appendHead(
                document = document,
                agents = agentList,
                amllMetaEntries = amllMetaEntries,
                resolvedLineKeys = resolvedLineKeys,
                resolvedBgXmlIds = resolvedBgXmlIds,
                primaryTranslations = primaryTranslations,
                primaryTransliterations = primaryTransliterations,
                bgTranslations = bgTranslations,
                bgTransliterations = bgTransliterations
            )

            val durAttr = totalEndMs?.let { """ dur="${formatTtmlMs(it)}"""" }.orEmpty()
            appendLine("  <body$durAttr>")

            val groupedDivs = document.lines.withIndex().groupBy { it.value.divIndex }
            if (groupedDivs.isEmpty()) {
                appendLine("    <div/>")
            } else {
                groupedDivs.values.forEach { divEntries ->
                    val songPart = divEntries.firstNotNullOfOrNull { it.value.songPart }
                    val emittedStarts = divEntries.flatMap { (_, line) ->
                        emittedStartTimes(line)
                    }
                    val emittedEnds = divEntries.flatMap { (_, line) ->
                        emittedEndTimes(line)
                    }
                    val divBegin = emittedStarts.minOrNull()
                    val divEnd = emittedEnds.maxOrNull()
                    append("    <div")
                    divBegin?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                    divEnd?.let { append(""" end="${formatTtmlMs(it)}"""") }
                    songPart?.let { append(""" itunes:songPart="${it.xmlEscapeAttr()}"""") }
                    appendLine(">")

                    divEntries.forEach { (lineIdx, line) ->
                        appendParagraph(
                            line = line,
                            documentXmlSpacePreserve = document.xmlSpacePreserve,
                            resolvedKey = resolvedLineKeys[lineIdx],
                            lineIdx = lineIdx,
                            resolvedBgXmlIds = resolvedBgXmlIds,
                            primaryInlineTranslations = primaryTranslations[lineIdx]?.inlineTracks.orEmpty(),
                            primaryInlineTransliterations = primaryTransliterations[lineIdx]?.inlineTracks.orEmpty(),
                            bgTranslations = bgTranslations,
                            bgTransliterations = bgTransliterations
                        )
                    }

                    appendLine("    </div>")
                }
            }

            appendLine("  </body>")
            appendLine("</tt>")
        }
    }

    /**
     * Keeps existing [CompanionOrigin.HEADER] tracks in the header, keeps at most one inline
     * track per normalized language key, and promotes any additional distinct inline-candidate
     * track with a colliding language key to header tracks so TTML round-trip never concatenates
     * two distinct tracks into one.
     */
    private fun partitionTracks(tracks: List<CompanionTrack>): PartitionedTracks {
        val inline = mutableListOf<CompanionTrack>()
        val header = mutableListOf<CompanionTrack>()
        val seenInlineLangs = HashSet<String>()
        tracks.forEach { track ->
            if (track.origin == CompanionOrigin.HEADER) {
                header += track
            } else {
                val langKey = track.language?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (seenInlineLangs.add(langKey)) {
                    inline += track
                } else {
                    header += track
                }
            }
        }
        return PartitionedTracks(inlineTracks = inline, headerTracks = header)
    }

    private fun buildAmllMetaEntries(document: LyricDocument): List<Pair<String, String>> = buildList {
        if (document.fileOffsetMs != 0L) {
            add("offset" to document.fileOffsetMs.toString())
        }
        val customKeys = document.metadata.customEntries.map { it.first.lowercase(Locale.ROOT) }.toSet()
        document.metadata.artist?.takeIf { it.isNotBlank() && "artists" !in customKeys }?.let {
            add("artists" to it)
        }
        document.metadata.album?.takeIf { it.isNotBlank() && "album" !in customKeys }?.let {
            add("album" to it)
        }
        document.metadata.customEntries
            .filterNot { it.first.equals("offset", ignoreCase = true) }
            .forEach { add(it) }
    }

    private fun StringBuilder.appendHead(
        document: LyricDocument,
        agents: List<LyricAgent>,
        amllMetaEntries: List<Pair<String, String>>,
        resolvedLineKeys: Map<Int, String>,
        resolvedBgXmlIds: Map<Pair<Int, Int>, String>,
        primaryTranslations: Map<Int, PartitionedTracks>,
        primaryTransliterations: Map<Int, PartitionedTracks>,
        bgTranslations: Map<Pair<Int, Int>, PartitionedTracks>,
        bgTransliterations: Map<Pair<Int, Int>, PartitionedTracks>
    ) {
        data class HeaderItem(
            val lineKey: String,
            val bgXmlId: String?,
            val isBackground: Boolean,
            val slotIndex: Int,
            val track: CompanionTrack
        )

        val headerTranslations = mutableListOf<HeaderItem>()
        val headerTransliterations = mutableListOf<HeaderItem>()

        document.lines.forEachIndexed { lineIdx, line ->
            val key = resolvedLineKeys[lineIdx] ?: return@forEachIndexed
            primaryTranslations[lineIdx]?.headerTracks?.forEachIndexed { slot, track ->
                headerTranslations += HeaderItem(key, null, false, slot, track)
            }
            primaryTransliterations[lineIdx]?.headerTracks?.forEachIndexed { slot, track ->
                headerTransliterations += HeaderItem(key, null, false, slot, track)
            }
            line.backgrounds.forEachIndexed { bgIdx, _ ->
                val bgId = resolvedBgXmlIds[lineIdx to bgIdx]
                bgTranslations[lineIdx to bgIdx]?.headerTracks?.forEachIndexed { slot, track ->
                    headerTranslations += HeaderItem(key, bgId, true, slot, track)
                }
                bgTransliterations[lineIdx to bgIdx]?.headerTracks?.forEachIndexed { slot, track ->
                    headerTransliterations += HeaderItem(key, bgId, true, slot, track)
                }
            }
        }

        val hasMetadata = !document.metadata.title.isNullOrBlank() ||
            document.metadata.songwriters.isNotEmpty() ||
            amllMetaEntries.isNotEmpty() ||
            agents.isNotEmpty() ||
            headerTranslations.isNotEmpty() ||
            headerTransliterations.isNotEmpty()

        if (!hasMetadata) return

        appendLine("  <head>")
        appendLine("    <metadata>")
        document.metadata.title?.takeIf { it.isNotBlank() }?.let {
            appendLine("      <ttm:title>${it.xmlEscapeText()}</ttm:title>")
        }
        agents.forEach { agent ->
            append("""      <ttm:agent type="${agent.type.xmlEscapeAttr()}" xml:id="${agent.id.xmlEscapeAttr()}"""")
            if (!agent.name.isNullOrBlank()) {
                appendLine(">")
                appendLine("        <ttm:name type=\"full\">${agent.name.xmlEscapeText()}</ttm:name>")
                appendLine("      </ttm:agent>")
            } else {
                appendLine("/>")
            }
        }
        amllMetaEntries.forEach { (k, v) ->
            appendLine("""      <amll:meta key="${k.xmlEscapeAttr()}" value="${v.xmlEscapeAttr()}"/>""")
        }

        if (document.metadata.songwriters.isNotEmpty() || headerTranslations.isNotEmpty() || headerTransliterations.isNotEmpty()) {
            appendLine("""      <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">""")
            if (document.metadata.songwriters.isNotEmpty()) {
                appendLine("        <songwriters>")
                document.metadata.songwriters.forEach { songwriter ->
                    appendLine("          <songwriter>${songwriter.xmlEscapeText()}</songwriter>")
                }
                appendLine("        </songwriters>")
            }
            if (headerTransliterations.isNotEmpty()) {
                appendLine("        <transliterations>")
                val byLangSlot = headerTransliterations.groupBy { it.track.language to it.slotIndex }
                byLangSlot.forEach { (keyPair, items) ->
                    val lang = keyPair.first
                    val langAttr = lang?.let { """ xml:lang="${it.xmlEscapeAttr()}"""" }.orEmpty()
                    appendLine("          <transliteration$langAttr>")
                    items.sortedBy { it.track.order }.forEach { item ->
                        append("            <text for=\"${item.lineKey.xmlEscapeAttr()}\">")
                        if (item.isBackground) {
                            val bgFor = item.bgXmlId?.let { """ for="${it.xmlEscapeAttr()}"""" }.orEmpty()
                            append("""<span ttm:role="x-bg"$bgFor>""")
                            appendTrackContent(item.track)
                            append("</span>")
                        } else {
                            appendTrackContent(item.track)
                        }
                        appendLine("</text>")
                    }
                    appendLine("          </transliteration>")
                }
                appendLine("        </transliterations>")
            }
            if (headerTranslations.isNotEmpty()) {
                appendLine("        <translations>")
                val byLangTypeSlot = headerTranslations.groupBy { Triple(it.track.language, it.track.type, it.slotIndex) }
                byLangTypeSlot.forEach { (keyTriple, items) ->
                    val (lang, type, _) = keyTriple
                    val typeAttr = type?.let { """ type="${it.xmlEscapeAttr()}"""" }.orEmpty()
                    val langAttr = lang?.let { """ xml:lang="${it.xmlEscapeAttr()}"""" }.orEmpty()
                    appendLine("          <translation$typeAttr$langAttr>")
                    items.sortedBy { it.track.order }.forEach { item ->
                        append("            <text for=\"${item.lineKey.xmlEscapeAttr()}\">")
                        if (item.isBackground) {
                            val bgFor = item.bgXmlId?.let { """ for="${it.xmlEscapeAttr()}"""" }.orEmpty()
                            append("""<span ttm:role="x-bg"$bgFor>""")
                            appendTrackContent(item.track)
                            append("</span>")
                        } else {
                            appendTrackContent(item.track)
                        }
                        appendLine("</text>")
                    }
                    appendLine("          </translation>")
                }
                appendLine("        </translations>")
            }
            appendLine("      </iTunesMetadata>")
        }

        appendLine("    </metadata>")
        appendLine("  </head>")
    }

    private fun StringBuilder.appendTrackContent(track: CompanionTrack) {
        if (track.parts.isNotEmpty()) {
            track.parts.forEach { part ->
                if (part.startMs != null || part.endMs != null) {
                    append("<span")
                    part.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                    part.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
                    append(">")
                    append(part.text.xmlEscapeText())
                    append("</span>")
                } else {
                    append(part.text.xmlEscapeText())
                }
            }
        } else {
            append(track.fullText().xmlEscapeText())
        }
    }

    private fun StringBuilder.appendParagraph(
        line: DocumentLine,
        documentXmlSpacePreserve: Boolean,
        resolvedKey: String?,
        lineIdx: Int,
        resolvedBgXmlIds: Map<Pair<Int, Int>, String>,
        primaryInlineTranslations: List<CompanionTrack>,
        primaryInlineTransliterations: List<CompanionTrack>,
        bgTranslations: Map<Pair<Int, Int>, PartitionedTracks>,
        bgTransliterations: Map<Pair<Int, Int>, PartitionedTracks>
    ) {
        append("      <p")
        resolvedKey?.let { append(""" itunes:key="${it.xmlEscapeAttr()}"""") }
        line.sourceXmlId?.let { append(""" xml:id="${it.xmlEscapeAttr()}"""") }
        if (!documentXmlSpacePreserve && line.xmlSpacePreserve) {
            append(""" xml:space="preserve"""")
        }
        line.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
        line.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
        val pAgents = line.primary?.agentIds?.takeIf { it.isNotEmpty() }
        pAgents?.let { append(""" ttm:agent="${it.joinToString(" ").xmlEscapeAttr()}"""") }
        append(">")

        // Primary vocal (omitted completely when null — no fake empty spans!)
        line.primary?.let { primary ->
            appendUnits(primary.units)
            appendInlineCompanions(primaryInlineTranslations, primaryInlineTransliterations)
        }

        // All background vocals in order
        line.backgrounds.forEachIndexed { bgIdx, bg ->
            val bgId = resolvedBgXmlIds[lineIdx to bgIdx]
            append("""<span ttm:role="x-bg"""")
            bgId?.let { append(""" xml:id="${it.xmlEscapeAttr()}"""") }
            bg.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
            bg.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
            if (bg.agentIds.isNotEmpty() && bg.agentIds != pAgents) {
                append(""" ttm:agent="${bg.agentIds.joinToString(" ").xmlEscapeAttr()}"""")
            }
            append(">")
            appendUnits(bg.units)
            appendInlineCompanions(
                bgTranslations[lineIdx to bgIdx]?.inlineTracks.orEmpty(),
                bgTransliterations[lineIdx to bgIdx]?.inlineTracks.orEmpty()
            )
            append("</span>")
        }

        appendLine("</p>")
    }

    private fun StringBuilder.appendUnits(units: List<TextUnit>) {
        units.forEach { unit ->
            when {
                unit.isLineBreak -> append("<br/>")
                unit.rubies.isNotEmpty() -> {
                    append("<span")
                    if (unit.hasExplicitTiming) {
                        unit.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                        unit.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
                    }
                    append(""" tts:ruby="container">""")
                    append("""<span tts:ruby="base">${unit.text.xmlEscapeText()}</span>""")
                    if (unit.rubies.size == 1) {
                        val r = unit.rubies.single()
                        append("""<span tts:ruby="text"""")
                        r.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                        r.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
                        append(">${r.text.xmlEscapeText()}</span>")
                    } else {
                        append("""<span tts:ruby="textContainer">""")
                        unit.rubies.forEach { r ->
                            append("""<span tts:ruby="text"""")
                            r.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                            r.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
                            append(">${r.text.xmlEscapeText()}</span>")
                        }
                        append("</span>")
                    }
                    append("</span>")
                }
                unit.hasExplicitTiming && (unit.startMs != null || unit.endMs != null) -> {
                    append("<span")
                    unit.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                    unit.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
                    append(">${unit.text.xmlEscapeText()}</span>")
                }
                else -> append(unit.text.xmlEscapeText())
            }
        }
    }

    private fun StringBuilder.appendInlineCompanions(
        translations: List<CompanionTrack>,
        transliterations: List<CompanionTrack>
    ) {
        translations.forEach { track ->
            append("""<span ttm:role="x-translation"""")
            track.language?.let { append(""" xml:lang="${it.xmlEscapeAttr()}"""") }
            append(">")
            appendTrackContent(track)
            append("</span>")
        }
        transliterations.forEach { track ->
            append("""<span ttm:role="x-roman"""")
            track.language?.let { append(""" xml:lang="${it.xmlEscapeAttr()}"""") }
            append(">")
            appendTrackContent(track)
            append("</span>")
        }
    }

    private fun emittedStartTimes(line: DocumentLine): List<Long> = buildList {
        line.startMs?.let(::add)
        line.primary?.units?.forEach { unit ->
            if (unit.hasExplicitTiming) unit.startMs?.let(::add)
            unit.rubies.forEach { ruby -> ruby.startMs?.let(::add) }
        }
        line.backgrounds.forEach { bg ->
            bg.startMs?.let(::add)
            bg.units.forEach { unit ->
                if (unit.hasExplicitTiming) unit.startMs?.let(::add)
                unit.rubies.forEach { ruby -> ruby.startMs?.let(::add) }
            }
        }
    }

    private fun emittedEndTimes(line: DocumentLine): List<Long> = buildList {
        line.endMs?.let(::add)
        line.primary?.units?.forEach { unit ->
            if (unit.hasExplicitTiming) unit.endMs?.let(::add)
            unit.rubies.forEach { ruby -> ruby.endMs?.let(::add) }
        }
        line.backgrounds.forEach { bg ->
            bg.endMs?.let(::add)
            bg.units.forEach { unit ->
                if (unit.hasExplicitTiming) unit.endMs?.let(::add)
                unit.rubies.forEach { ruby -> ruby.endMs?.let(::add) }
            }
        }
    }

    internal fun formatTtmlMs(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
        } else {
            String.format(Locale.ROOT, "%02d:%02d.%03d", minutes, seconds, millis)
        }
    }

    private fun String.xmlEscapeText(): String =
        replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private fun String.xmlEscapeAttr(): String =
        xmlEscapeText()
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
