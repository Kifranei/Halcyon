package com.ella.music.data.lyrics.ttml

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
 */
internal object TtmlWriter {

    fun write(document: LyricDocument): String {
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

        // Resolve line keys and bg xml:ids only when needed for header references.
        val resolvedLineKeys = HashMap<Int, String>()
        val resolvedBgXmlIds = HashMap<Pair<Int, Int>, String>()

        document.lines.forEachIndexed { lineIdx, line ->
            val primaryHasHeader = line.primary?.let { v ->
                v.translations.any { it.origin == CompanionOrigin.HEADER } ||
                    v.transliterations.any { it.origin == CompanionOrigin.HEADER }
            } == true
            val bgHasHeader = line.backgrounds.any { bg ->
                bg.translations.any { it.origin == CompanionOrigin.HEADER } ||
                    bg.transliterations.any { it.origin == CompanionOrigin.HEADER }
            }
            val key = line.sourceKey ?: if (primaryHasHeader || bgHasHeader) nextKey() else null
            if (key != null) resolvedLineKeys[lineIdx] = key

            line.backgrounds.forEachIndexed { bgIdx, bg ->
                val thisBgHasHeader = bg.translations.any { it.origin == CompanionOrigin.HEADER } ||
                    bg.transliterations.any { it.origin == CompanionOrigin.HEADER }
                val bgId = bg.sourceXmlId ?: if (thisBgHasHeader && line.backgrounds.size > 1) nextBgId() else null
                if (bgId != null) resolvedBgXmlIds[lineIdx to bgIdx] = bgId
            }
        }

        val agentList = document.agents.distinctBy { it.id }

        val hasAmllMeta = document.fileOffsetMs != 0L || document.metadata.customEntries.isNotEmpty()
        val timingAttr = when (document.timingKind) {
            LyricTimingKind.WORD -> "Word"
            LyricTimingKind.LINE -> "Line"
            LyricTimingKind.NONE -> "Line"
        }

        val totalEndMs = document.lines.mapNotNull { it.effectiveEndMs() ?: it.effectiveStartMs() }.maxOrNull()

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

            appendHead(document, agentList, resolvedLineKeys, resolvedBgXmlIds)

            val durAttr = totalEndMs?.let { """ dur="${formatTtmlMs(it)}"""" }.orEmpty()
            appendLine("  <body$durAttr>")

            val groupedDivs = document.lines.withIndex().groupBy { it.value.divIndex }
            if (groupedDivs.isEmpty()) {
                appendLine("    <div/>")
            } else {
                groupedDivs.values.forEach { divEntries ->
                    val songPart = divEntries.firstNotNullOfOrNull { it.value.songPart }
                    val divBegin = divEntries.mapNotNull { it.value.effectiveStartMs() }.minOrNull()
                    val divEnd = divEntries.mapNotNull { it.value.effectiveEndMs() }.maxOrNull()
                    append("    <div")
                    divBegin?.let { append(""" begin="${formatTtmlMs(it)}"""") }
                    divEnd?.let { append(""" end="${formatTtmlMs(it)}"""") }
                    songPart?.let { append(""" itunes:songPart="${it.xmlEscapeAttr()}"""") }
                    appendLine(">")

                    divEntries.forEach { (lineIdx, line) ->
                        appendParagraph(line, resolvedLineKeys[lineIdx], lineIdx, resolvedBgXmlIds)
                    }

                    appendLine("    </div>")
                }
            }

            appendLine("  </body>")
            appendLine("</tt>")
        }
    }

    private fun StringBuilder.appendHead(
        document: LyricDocument,
        agents: List<LyricAgent>,
        resolvedLineKeys: Map<Int, String>,
        resolvedBgXmlIds: Map<Pair<Int, Int>, String>
    ) {
        data class HeaderItem(
            val lineKey: String,
            val bgXmlId: String?,
            val isBackground: Boolean,
            val track: CompanionTrack
        )

        val headerTranslations = mutableListOf<HeaderItem>()
        val headerTransliterations = mutableListOf<HeaderItem>()

        document.lines.forEachIndexed { lineIdx, line ->
            val key = resolvedLineKeys[lineIdx] ?: return@forEachIndexed
            line.primary?.translations?.filter { it.origin == CompanionOrigin.HEADER }?.forEach {
                headerTranslations += HeaderItem(key, null, false, it)
            }
            line.primary?.transliterations?.filter { it.origin == CompanionOrigin.HEADER }?.forEach {
                headerTransliterations += HeaderItem(key, null, false, it)
            }
            line.backgrounds.forEachIndexed { bgIdx, bg ->
                val bgId = resolvedBgXmlIds[lineIdx to bgIdx]
                bg.translations.filter { it.origin == CompanionOrigin.HEADER }.forEach {
                    headerTranslations += HeaderItem(key, bgId, true, it)
                }
                bg.transliterations.filter { it.origin == CompanionOrigin.HEADER }.forEach {
                    headerTransliterations += HeaderItem(key, bgId, true, it)
                }
            }
        }

        val hasMetadata = !document.metadata.title.isNullOrBlank() ||
            !document.metadata.artist.isNullOrBlank() ||
            !document.metadata.album.isNullOrBlank() ||
            document.metadata.customEntries.isNotEmpty() ||
            document.fileOffsetMs != 0L ||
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
        if (document.fileOffsetMs != 0L) {
            appendLine("""      <amll:meta key="offset" value="${document.fileOffsetMs}"/>""")
        }
        val customKeys = document.metadata.customEntries.map { it.first.lowercase(Locale.ROOT) }.toSet()
        document.metadata.artist?.takeIf { it.isNotBlank() && "artists" !in customKeys }?.let {
            appendLine("""      <amll:meta key="artists" value="${it.xmlEscapeAttr()}"/>""")
        }
        document.metadata.album?.takeIf { it.isNotBlank() && "album" !in customKeys }?.let {
            appendLine("""      <amll:meta key="album" value="${it.xmlEscapeAttr()}"/>""")
        }
        document.metadata.customEntries
            .filterNot { it.first.equals("offset", ignoreCase = true) }
            .forEach { (k, v) ->
                appendLine("""      <amll:meta key="${k.xmlEscapeAttr()}" value="${v.xmlEscapeAttr()}"/>""")
            }

        if (headerTranslations.isNotEmpty() || headerTransliterations.isNotEmpty()) {
            appendLine("""      <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">""")
            if (headerTransliterations.isNotEmpty()) {
                appendLine("        <transliterations>")
                val byLang = headerTransliterations.groupBy { it.track.language }
                byLang.forEach { (lang, items) ->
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
                val byLangType = headerTranslations.groupBy { it.track.language to it.track.type }
                byLangType.forEach { (keyPair, items) ->
                    val (lang, type) = keyPair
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
        resolvedKey: String?,
        lineIdx: Int,
        resolvedBgXmlIds: Map<Pair<Int, Int>, String>
    ) {
        append("      <p")
        resolvedKey?.let { append(""" itunes:key="${it.xmlEscapeAttr()}"""") }
        line.sourceXmlId?.let { append(""" xml:id="${it.xmlEscapeAttr()}"""") }
        line.startMs?.let { append(""" begin="${formatTtmlMs(it)}"""") }
        line.endMs?.let { append(""" end="${formatTtmlMs(it)}"""") }
        val pAgents = line.primary?.agentIds?.takeIf { it.isNotEmpty() }
        pAgents?.let { append(""" ttm:agent="${it.joinToString(" ").xmlEscapeAttr()}"""") }
        append(">")

        // Primary vocal (omitted completely when null — no fake empty spans!)
        line.primary?.let { primary ->
            appendUnits(primary.units)
            appendInlineCompanions(primary)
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
            appendInlineCompanions(bg)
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

    private fun StringBuilder.appendInlineCompanions(vocal: Vocal) {
        vocal.translations
            .filter { it.origin == CompanionOrigin.INLINE || it.origin == CompanionOrigin.MERGED_LINE || it.origin == CompanionOrigin.ONLINE }
            .forEach { track ->
                append("""<span ttm:role="x-translation"""")
                track.language?.let { append(""" xml:lang="${it.xmlEscapeAttr()}"""") }
                append(">")
                appendTrackContent(track)
                append("</span>")
            }
        vocal.transliterations
            .filter { it.origin == CompanionOrigin.INLINE || it.origin == CompanionOrigin.MERGED_LINE || it.origin == CompanionOrigin.ONLINE }
            .forEach { track ->
                append("""<span ttm:role="x-roman"""")
                track.language?.let { append(""" xml:lang="${it.xmlEscapeAttr()}"""") }
                append(">")
                appendTrackContent(track)
                append("</span>")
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
