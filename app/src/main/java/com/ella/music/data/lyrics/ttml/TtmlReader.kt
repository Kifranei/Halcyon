package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.document.expandedTimingBounds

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
import com.ella.music.data.lyrics.document.RubyPart
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.parser.isIgnorableLyricText
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Pure-Kotlin TTML reader producing a full semantic [LoadedLyrics] ([LyricDocument] + [ReadFinding]s).
 *
 * Preserves:
 * - Primary vocals and ALL background (`x-bg`) vocals per `<p>` (including independent bg-only `<p>`)
 * - Ruby containers (`base`, direct `text`, `textContainer`, untimed ruby, base-inner timed spans)
 * - Header `<translations>` and `<transliterations>` with two-level association (paragraph `itunes:key`
 *   + inner `span[ttm:role=x-bg]@for` -> background `xml:id`), preserving same-language duplicates
 * - Inline `x-translation`, `x-roman`, `x-romanization` on both primary and background vocals
 * - File-timeline timestamps (before applying [LyricDocument.fileOffsetMs])
 */
internal object TtmlReader {

    private val subMillisecondFractionPattern = Regex("""\.\d{4,}""")

    fun read(content: String, source: LyricSource = LyricSource.InMemory): LoadedLyrics? {
        val document = openTtmlDocument(content, preformat = false) ?: return null
        val root = document.documentElement ?: return null

        val findings = mutableListOf<ReadFinding>()
        val clock = root.ttmlClock()
        val language = root.attr("xml:lang").ifBlank { root.attr("lang") }.takeIf { it.isNotBlank() }
        val xmlSpacePreserve = root.attr("xml:space").equals("preserve", ignoreCase = true)
        val timingAttr = root.attr("itunes:timing").ifBlank { root.attr("timing") }
        val (metadata, fileOffsetMs) = parseMetadataAndOffset(root, clock)
        val agents = parseAgents(root)

        val headerEntries = parseHeaderCompanionEntries(root, clock, findings)

        val containerBaseCache = HashMap<Element, Long>()
        val bodyElements = root.allElements().filter { it.localTagName() == "body" }
        val body = bodyElements.firstOrNull()
        data class RawParagraph(val element: Element, val divIndex: Int, val songPart: String?)
        val rawParagraphs = mutableListOf<RawParagraph>()
        if (body != null) {
            var nextDivIdx = 0
            body.childrenElements().forEach { child ->
                when (child.localTagName()) {
                    "div" -> {
                        val divIdx = nextDivIdx++
                        val part = child.attr("itunes:songPart").ifBlank { child.attr("songPart") }.takeIf { it.isNotBlank() }
                        child.allElements().filter { it.localTagName() == "p" }.forEach { p ->
                            rawParagraphs += RawParagraph(p, divIdx, part)
                        }
                    }
                    "p" -> {
                        val divIdx = nextDivIdx++
                        rawParagraphs += RawParagraph(child, divIdx, null)
                    }
                }
            }
            if (rawParagraphs.isEmpty()) {
                body.allElements().filter { it.localTagName() == "p" }.forEach { p ->
                    rawParagraphs += RawParagraph(p, 0, null)
                }
            }
        } else {
            root.allElements().filter { it.localTagName() == "p" }.forEach { p ->
                rawParagraphs += RawParagraph(p, 0, null)
            }
        }

        val mutableLines = mutableListOf<MutableLine>()
        val keyToLineIndices = linkedMapOf<String, MutableList<Int>>()

        rawParagraphs.forEachIndexed { rawIdx, rawP ->
            val p = rawP.element
            val lineId = "p-$rawIdx"
            val lineClock = clock.copy(baseMs = p.ttmlContainerBaseMs(clock, containerBaseCache))
            checkSubMillisecond(p, lineId, rawIdx, findings)

            val sourceKey = p.attr("itunes:key").ifBlank { p.attr("key") }.takeIf { it.isNotBlank() }
            val sourceXmlId = p.attr("xml:id").ifBlank { p.attr("id") }.takeIf { it.isNotBlank() }
            val explicitStart = p.timeAttr("begin", lineClock)
            val explicitEnd = p.timeAttr("end", lineClock)
            val agentIds = parseAgentIds(p.attr("ttm:agent").ifBlank { p.attr("agent") })

            val primaryUnits = mutableListOf<TextUnit>()
            val primaryInlineTranslations = mutableListOf<CompanionTrack>()
            val primaryInlineTransliterations = mutableListOf<CompanionTrack>()
            val backgrounds = mutableListOf<MutableVocal>()

            val lineXmlSpacePreserve = p.attr("xml:space").equals("preserve", ignoreCase = true)
            val preserveSpace = xmlSpacePreserve || lineXmlSpacePreserve

            collectVocalChildren(
                parent = p,
                lineId = lineId,
                lineIndex = rawIdx,
                clock = lineClock,
                preserveSpace = preserveSpace,
                allowBackgroundChildren = true,
                units = primaryUnits,
                inlineTranslations = primaryInlineTranslations,
                inlineTransliterations = primaryInlineTransliterations,
                backgrounds = backgrounds,
                defaultAgentIds = agentIds,
                findings = findings
            )

            val trimmedPrimaryUnits = trimOuterFormattingUnits(primaryUnits)
            val hasPrimaryText = trimmedPrimaryUnits.any { !it.isLineBreak && it.text.isNotBlank() }

            val primaryVocal = if (hasPrimaryText) {
                val pStart = explicitStart ?: trimmedPrimaryUnits.mapNotNull { it.startMs }.minOrNull()
                val pEnd = deriveVocalEndMs(explicitEnd, trimmedPrimaryUnits)
                MutableVocal(
                    id = "$lineId-primary",
                    sourceXmlId = null,
                    agentIds = agentIds,
                    startMs = pStart,
                    endMs = pEnd,
                    units = trimmedPrimaryUnits,
                    translations = primaryInlineTranslations,
                    transliterations = aggregateInlineTransliterations(primaryInlineTransliterations)
                )
            } else {
                null
            }

            val isPureBackgroundParagraph = primaryVocal == null
            backgrounds.forEach { bg ->
                val resolvedStart = bg.startMs
                    ?: (if (isPureBackgroundParagraph) explicitStart else null)
                    ?: bg.units.mapNotNull { it.startMs }.minOrNull()
                val resolvedEnd = bg.endMs
                    ?: (if (isPureBackgroundParagraph) explicitEnd else null)
                    ?: deriveVocalEndMs(null, bg.units)
                bg.startMs = resolvedStart
                bg.endMs = resolvedEnd
            }

            val effectiveStart = explicitStart
                ?: primaryVocal?.startMs
                ?: primaryVocal?.units?.mapNotNull { it.startMs }?.minOrNull()
                ?: backgrounds.mapNotNull { bg -> bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull() }.minOrNull()

            val hasUntimedPrimaryText = effectiveStart == null && primaryVocal != null &&
                !trimmedPrimaryUnits.joinToString("") { it.text }.isIgnorableLyricText()
            if ((effectiveStart == null && !hasUntimedPrimaryText) ||
                (primaryVocal == null && backgrounds.isEmpty())) {
                val rawText = p.textContent.orEmpty().trim()
                if (rawText.isNotBlank() && !rawText.isIgnorableLyricText()) {
                    findings += ReadFinding(
                        code = ReadFindingCode.SKIPPED_UNPLAYABLE_LINE,
                        lineId = lineId,
                        lineIndex = rawIdx,
                        blocksInPlaceOverwrite = true
                    )
                }
                return@forEachIndexed
            }

            val lineIndex = mutableLines.size
            mutableLines += MutableLine(
                id = lineId,
                sourceKey = sourceKey,
                sourceXmlId = sourceXmlId,
                startMs = explicitStart,
                endMs = explicitEnd,
                primary = primaryVocal,
                backgrounds = backgrounds,
                divIndex = rawP.divIndex,
                songPart = rawP.songPart,
                xmlSpacePreserve = lineXmlSpacePreserve,
                containerBaseMs = lineClock.baseMs
            )
            if (sourceKey != null) {
                keyToLineIndices.getOrPut(sourceKey) { mutableListOf() }.add(lineIndex)
            }
        }

        // Record duplicate keys
        keyToLineIndices.forEach { (key, indices) ->
            if (indices.size > 1) {
                indices.forEach { idx ->
                    findings += ReadFinding(
                        code = ReadFindingCode.DUPLICATE_LINE_KEY,
                        lineId = mutableLines[idx].id,
                        lineIndex = idx,
                        timeMs = mutableLines[idx].startMs,
                        trackRef = key,
                        blocksInPlaceOverwrite = true
                    )
                }
            }
        }

        // Associate header translations & transliterations (two-level: paragraph key -> background xml:id)
        headerEntries.forEach { entry ->
            val matchingLineIndices = keyToLineIndices[entry.forLineKey]
            if (matchingLineIndices.isNullOrEmpty()) {
                findings += ReadFinding(
                    code = ReadFindingCode.DANGLING_HEADER_REFERENCE,
                    trackRef = entry.forLineKey,
                    blocksInPlaceOverwrite = true
                )
                return@forEach
            }
            if (matchingLineIndices.size > 1) {
                // Ambiguous due to duplicate key; already flagged above, do not guess.
                return@forEach
            }
            val line = mutableLines[matchingLineIndices.single()]
            val shiftedTrack = entry.track.shiftByBase(line.containerBaseMs)

            if (!entry.isBackground) {
                val target = line.primary ?: line.backgrounds.singleOrNull()
                if (target != null) {
                    target.addCompanion(shiftedTrack)
                } else {
                    findings += ReadFinding(
                        code = ReadFindingCode.AMBIGUOUS_BACKGROUND_REFERENCE,
                        lineId = line.id,
                        timeMs = line.startMs,
                        trackRef = entry.forLineKey,
                        blocksInPlaceOverwrite = true
                    )
                }
            } else {
                val bgForId = entry.forBackgroundId
                val matchedBg = when {
                    !bgForId.isNullOrBlank() -> line.backgrounds.firstOrNull { it.sourceXmlId == bgForId }
                    line.backgrounds.size == 1 -> line.backgrounds.single()
                    else -> null
                }
                if (matchedBg != null) {
                    matchedBg.addCompanion(shiftedTrack)
                } else {
                    val code = if (!bgForId.isNullOrBlank()) {
                        ReadFindingCode.DANGLING_HEADER_REFERENCE
                    } else {
                        ReadFindingCode.AMBIGUOUS_BACKGROUND_REFERENCE
                    }
                    findings += ReadFinding(
                        code = code,
                        lineId = line.id,
                        timeMs = line.startMs,
                        trackRef = bgForId ?: entry.forLineKey,
                        blocksInPlaceOverwrite = true
                    )
                }
            }
        }

        val lines = mutableLines.map { it.toDocumentLine() }
        val hasWordTiming = lines.any { line ->
            (line.primary?.hasExplicitWordTiming() == true) ||
                line.backgrounds.any { it.hasExplicitWordTiming() }
        }
        val timingKind = when {
            lines.isEmpty() -> LyricTimingKind.NONE
            timingAttr.equals("Line", ignoreCase = true) -> LyricTimingKind.LINE
            timingAttr.equals("Word", ignoreCase = true) || hasWordTiming -> LyricTimingKind.WORD
            else -> LyricTimingKind.LINE
        }

        val lyricDocument = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            language = language,
            timingKind = timingKind,
            metadata = metadata,
            fileOffsetMs = fileOffsetMs,
            agents = agents,
            lines = lines,
            xmlSpacePreserve = xmlSpacePreserve,
            isPlainTextFallback = false
        )

        return LoadedLyrics(
            document = lyricDocument.expandedTimingBounds(),
            source = source,
            findings = findings
        )
    }

    private fun parseMetadataAndOffset(root: Element, clock: TtmlClock): Pair<LyricMetadata, Long> {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var rawOffset: String? = null
        val custom = mutableListOf<Pair<String, String>>()
        val songwriters = mutableListOf<String>()

        root.allElements().forEach { element ->
            when (element.localTagName()) {
                "iTunesMetadata" -> element.childrenElements()
                    .filter { it.localTagName() == "songwriters" }
                    .flatMap { it.childrenElements().filter { child -> child.localTagName() == "songwriter" } }
                    .forEach { songwriters += it.textContent.orEmpty() }
                "title" -> {
                    val t = element.textContent.orEmpty().trim()
                    if (title == null && t.isNotEmpty()) title = t
                }
                "meta" -> {
                    val key = element.attr("key").trim()
                    val value = element.attr("value").ifBlank { element.textContent.orEmpty() }.trim()
                    if (key.isEmpty() || value.isEmpty()) return@forEach
                    when {
                        key.equals("offset", ignoreCase = true) -> if (rawOffset == null) rawOffset = value
                        key == "musicName" -> {
                            if (title == null) title = value
                            custom += key to value
                        }
                        key == "artists" -> {
                            if (artist == null) artist = value
                            custom += key to value
                        }
                        key == "album" -> {
                            if (album == null) album = value
                            custom += key to value
                        }
                        else -> custom += key to value
                    }
                }
            }
        }

        val offsetMs = (rawOffset ?: root.attr("offset").takeIf { it.isNotBlank() })
            ?.parseTtmlFileOffsetMs(clock)
            ?: 0L

        return LyricMetadata(
            title = title,
            artist = artist,
            album = album,
            customEntries = custom,
            songwriters = songwriters
        ) to offsetMs
    }

    private fun parseAgents(root: Element): List<LyricAgent> {
        val seen = LinkedHashMap<String, LyricAgent>()
        root.allElements()
            .filter { it.localTagName() == "agent" }
            .forEach { agent ->
                val id = agent.attr("xml:id").ifBlank { agent.attr("id") }.trim()
                if (id.isEmpty()) return@forEach
                val type = agent.attr("type").trim().lowercase().ifBlank { "person" }
                val attrName = agent.attr("name")
                    .ifBlank { agent.attr("ttm:name") }
                    .ifBlank { agent.attr("xml:name") }
                    .trim()
                val textName = agent.childrenElements()
                    .firstOrNull { it.localTagName() == "name" }
                    ?.textContent
                    .orEmpty()
                    .replace(Regex("""[ \t\r\n]+"""), " ")
                    .trim()
                    .ifBlank {
                        agent.textContent.orEmpty().replace(Regex("""[ \t\r\n]+"""), " ").trim()
                    }
                val name = attrName.ifBlank { textName }.takeIf { it.isNotBlank() }
                seen.putIfAbsent(id, LyricAgent(id = id, type = type, name = name))
            }
        return seen.values.toList()
    }

    private fun parseAgentIds(raw: String): List<String> =
        raw.split(Regex("""[\s,;]+"""))
            .map { it.trim().trimStart('#') }
            .filter { it.isNotBlank() }
            .distinct()

    private data class HeaderCompanionEntry(
        val forLineKey: String,
        val isBackground: Boolean,
        val forBackgroundId: String?,
        val track: CompanionTrack
    )

    private fun parseHeaderCompanionEntries(
        root: Element,
        clock: TtmlClock,
        findings: MutableList<ReadFinding>
    ): List<HeaderCompanionEntry> {
        val entries = mutableListOf<HeaderCompanionEntry>()
        var orderCounter = 0

        // Translations
        root.allElements()
            .filter { it.localTagName() == "translation" }
            .forEach { trEl ->
                val lang = trEl.attr("xml:lang").ifBlank { trEl.attr("lang") }.takeIf { it.isNotBlank() }
                val type = trEl.attr("type").takeIf { it.isNotBlank() }
                trEl.childrenElements()
                    .filter { it.localTagName() == "text" }
                    .forEach { textEl ->
                        val forKey = textEl.attr("for").trim()
                        if (forKey.isEmpty()) return@forEach
                        extractHeaderTextEntries(
                            textEl = textEl,
                            forLineKey = forKey,
                            kind = CompanionKind.TRANSLATION,
                            language = lang,
                            type = type,
                            clock = clock,
                            orderProvider = { orderCounter++ },
                            out = entries
                        )
                    }
            }

        // Transliterations
        root.allElements()
            .filter { it.localTagName() == "transliteration" }
            .forEach { trEl ->
                val lang = trEl.attr("xml:lang").ifBlank { trEl.attr("lang") }.takeIf { it.isNotBlank() }
                trEl.childrenElements()
                    .filter { it.localTagName() == "text" }
                    .forEach { textEl ->
                        val forKey = textEl.attr("for").trim()
                        if (forKey.isEmpty()) return@forEach
                        extractHeaderTextEntries(
                            textEl = textEl,
                            forLineKey = forKey,
                            kind = CompanionKind.TRANSLITERATION,
                            language = lang,
                            type = null,
                            clock = clock,
                            orderProvider = { orderCounter++ },
                            out = entries
                        )
                    }
            }

        return entries
    }

    private fun extractHeaderTextEntries(
        textEl: Element,
        forLineKey: String,
        kind: CompanionKind,
        language: String?,
        type: String?,
        clock: TtmlClock,
        orderProvider: () -> Int,
        out: MutableList<HeaderCompanionEntry>
    ) {
        val primaryParts = mutableListOf<TrackPart>()
        val primaryPlain = StringBuilder()

        textEl.childNodes.toNodeList().forEach { node ->
            when (node.nodeType) {
                Node.TEXT_NODE -> {
                    val raw = node.nodeValue.orEmpty()
                    val cleaned = raw.withoutXmlIndentWhitespace()
                    if (cleaned.isNotEmpty()) {
                        primaryPlain.append(cleaned)
                        if (primaryParts.isNotEmpty()) {
                            primaryParts += TrackPart(text = cleaned)
                        }
                    }
                }
                Node.ELEMENT_NODE -> {
                    val child = node as? Element ?: return@forEach
                    if (child.hasRole("x-bg")) {
                        val bgFor = child.attr("for").trim().takeIf { it.isNotEmpty() }
                        val bgParts = collectTrackParts(child, clock)
                        val bgPlain = collectPlainElementText(child)
                        if (bgParts.isNotEmpty() || bgPlain.isNotBlank()) {
                            out += HeaderCompanionEntry(
                                forLineKey = forLineKey,
                                isBackground = true,
                                forBackgroundId = bgFor,
                                track = CompanionTrack(
                                    kind = kind,
                                    language = language,
                                    origin = CompanionOrigin.HEADER,
                                    order = orderProvider(),
                                    type = type,
                                    parts = bgParts,
                                    rawText = if (bgParts.isEmpty()) bgPlain else null
                                )
                            )
                        }
                    } else if (child.localTagName() == "span") {
                        val spanParts = collectTrackPartsFromSpan(child, clock)
                        if (spanParts.isNotEmpty()) {
                            primaryParts += spanParts
                        }
                        primaryPlain.append(collectPlainElementText(child))
                    } else if (child.localTagName() == "br") {
                        primaryPlain.append('\n')
                        if (primaryParts.isNotEmpty()) primaryParts += TrackPart(text = "\n")
                    }
                }
            }
        }

        val trimmedPlain = primaryPlain.toString().trim()
        val hasTimedParts = primaryParts.any { it.startMs != null || it.endMs != null }
        if (hasTimedParts || trimmedPlain.isNotEmpty()) {
            out += HeaderCompanionEntry(
                forLineKey = forLineKey,
                isBackground = false,
                forBackgroundId = null,
                track = CompanionTrack(
                    kind = kind,
                    language = language,
                    origin = CompanionOrigin.HEADER,
                    order = orderProvider(),
                    type = type,
                    parts = if (hasTimedParts) trimOuterBlankTrackParts(primaryParts) else emptyList(),
                    rawText = if (hasTimedParts) null else trimmedPlain
                )
            )
        }
    }

    private fun collectTrackParts(container: Element, clock: TtmlClock): List<TrackPart> {
        val parts = mutableListOf<TrackPart>()
        container.childNodes.toNodeList().forEach { node ->
            when (node.nodeType) {
                Node.TEXT_NODE -> {
                    val cleaned = node.nodeValue.orEmpty().withoutXmlIndentWhitespace()
                    if (cleaned.isNotEmpty()) parts += TrackPart(text = cleaned)
                }
                Node.ELEMENT_NODE -> {
                    val child = node as? Element ?: return@forEach
                    if (child.localTagName() == "span") {
                        parts += collectTrackPartsFromSpan(child, clock)
                    } else if (child.localTagName() == "br") {
                        parts += TrackPart(text = "\n")
                    }
                }
            }
        }
        return if (parts.any { it.startMs != null || it.endMs != null }) trimOuterBlankTrackParts(parts) else emptyList()
    }

    private fun collectTrackPartsFromSpan(span: Element, clock: TtmlClock): List<TrackPart> {
        val begin = span.timeAttr("begin", clock)
        val end = span.timeAttr("end", clock)
        val innerSpans = span.childrenElements().filter { it.localTagName() == "span" }
        if (innerSpans.isNotEmpty() && innerSpans.any { it.timeAttr("begin", clock) != null || it.timeAttr("end", clock) != null }) {
            return collectTrackParts(span, clock)
        }
        val text = collectPlainElementText(span)
        if (text.isEmpty()) return emptyList()
        return listOf(TrackPart(text = text, startMs = begin, endMs = end))
    }

    private fun trimOuterBlankTrackParts(parts: List<TrackPart>): List<TrackPart> =
        parts.dropWhile { it.startMs == null && it.endMs == null && it.text.isBlank() }
            .dropLastWhile { it.startMs == null && it.endMs == null && it.text.isBlank() }

    private fun collectVocalChildren(
        parent: Element,
        lineId: String,
        lineIndex: Int,
        clock: TtmlClock,
        preserveSpace: Boolean,
        allowBackgroundChildren: Boolean,
        units: MutableList<TextUnit>,
        inlineTranslations: MutableList<CompanionTrack>,
        inlineTransliterations: MutableList<CompanionTrack>,
        backgrounds: MutableList<MutableVocal>?,
        defaultAgentIds: List<String>,
        findings: MutableList<ReadFinding>
    ) {
        var inlineOrder = 0
        parent.childNodes.toNodeList().forEach { node ->
            when (node.nodeType) {
                Node.TEXT_NODE -> {
                    val raw = node.nodeValue.orEmpty()
                    val text = if (preserveSpace) raw.withoutXmlIndentWhitespace() else raw.withoutFormattingWhitespace()
                    if (text.isNotEmpty()) {
                        units += TextUnit(text = text, hasExplicitTiming = false)
                    }
                }
                Node.ELEMENT_NODE -> {
                    val child = node as? Element ?: return@forEach
                    checkSubMillisecond(child, lineId, lineIndex, findings)
                    when {
                        child.localTagName() == "br" -> {
                            units += TextUnit(text = "\n", hasExplicitTiming = false, isLineBreak = true)
                        }
                        child.hasRole("x-bg") && allowBackgroundChildren && backgrounds != null -> {
                            val bgIdx = backgrounds.size
                            val bgId = "$lineId-bg-$bgIdx"
                            val bgXmlId = child.attr("xml:id").ifBlank { child.attr("id") }.takeIf { it.isNotBlank() }
                            val bgAgents = parseAgentIds(child.attr("ttm:agent").ifBlank { child.attr("agent") })
                                .ifEmpty { defaultAgentIds }
                            val bgUnits = mutableListOf<TextUnit>()
                            val bgInlineTr = mutableListOf<CompanionTrack>()
                            val bgInlineRo = mutableListOf<CompanionTrack>()
                            val bgPreserve = preserveSpace || child.attr("xml:space").equals("preserve", ignoreCase = true)

                            collectVocalChildren(
                                parent = child,
                                lineId = bgId,
                                lineIndex = lineIndex,
                                clock = clock,
                                preserveSpace = bgPreserve,
                                allowBackgroundChildren = false,
                                units = bgUnits,
                                inlineTranslations = bgInlineTr,
                                inlineTransliterations = bgInlineRo,
                                backgrounds = null,
                                defaultAgentIds = bgAgents,
                                findings = findings
                            )
                            val trimmedBgUnits = trimOuterFormattingUnits(bgUnits)
                            if (trimmedBgUnits.any { !it.isLineBreak && it.text.isNotBlank() }) {
                                // Keep only x-bg's own explicit endpoints here; fallback to <p> bounds
                                // (pure background paragraph) or child word times is resolved once <p> finishes.
                                backgrounds += MutableVocal(
                                    id = bgId,
                                    sourceXmlId = bgXmlId,
                                    agentIds = bgAgents,
                                    startMs = child.timeAttr("begin", clock),
                                    endMs = child.timeAttr("end", clock),
                                    units = trimmedBgUnits,
                                    translations = bgInlineTr,
                                    transliterations = aggregateInlineTransliterations(bgInlineRo)
                                )
                            }
                        }
                        child.hasRole("x-translation") -> {
                            val lang = child.attr("xml:lang").ifBlank { child.attr("lang") }.takeIf { it.isNotBlank() }
                            val parts = collectTrackParts(child, clock)
                            val plain = collectPlainElementText(child).trim()
                            if (parts.isNotEmpty() || plain.isNotEmpty()) {
                                inlineTranslations += CompanionTrack(
                                    kind = CompanionKind.TRANSLATION,
                                    language = lang,
                                    origin = CompanionOrigin.INLINE,
                                    order = inlineOrder++,
                                    parts = parts,
                                    rawText = if (parts.isEmpty()) plain else null
                                )
                            }
                        }
                        child.hasAnyRole("x-roman", "x-romanization") -> {
                            val lang = child.attr("xml:lang").ifBlank { child.attr("lang") }.takeIf { it.isNotBlank() }
                            val parts = collectTrackParts(child, clock)
                            val plain = collectPlainElementText(child).trim()
                            if (parts.isNotEmpty() || plain.isNotEmpty()) {
                                inlineTransliterations += CompanionTrack(
                                    kind = CompanionKind.TRANSLITERATION,
                                    language = lang,
                                    origin = CompanionOrigin.INLINE,
                                    order = inlineOrder++,
                                    parts = parts,
                                    rawText = if (parts.isEmpty()) plain else null
                                )
                            }
                        }
                        child.rubyMode() == "container" -> {
                            parseRubyContainer(child, lineId, lineIndex, clock, units, findings)
                        }
                        child.rubyMode() == "textContainer" || child.rubyMode() == "text" -> {
                            // Standalone ruby text outside a container cannot be paired reliably.
                            findings += ReadFinding(
                                code = ReadFindingCode.AMBIGUOUS_RUBY_PAIRING,
                                lineId = lineId,
                                lineIndex = lineIndex,
                                blocksInPlaceOverwrite = true
                            )
                        }
                        child.localTagName() == "span" -> {
                            val beforeCount = units.size
                            val begin = child.timeAttr("begin", clock)
                            val end = child.timeAttr("end", clock)
                            val hasSpecialChildren = child.childrenElements().any { grand ->
                                grand.rubyMode().isNotBlank() ||
                                    grand.hasRole("x-bg") ||
                                    grand.hasRole("x-translation") ||
                                    grand.hasAnyRole("x-roman", "x-romanization") ||
                                    grand.timeAttr("begin", clock) != null ||
                                    grand.timeAttr("end", clock) != null ||
                                    grand.localTagName() == "br"
                            }
                            if (hasSpecialChildren) {
                                collectVocalChildren(
                                    parent = child,
                                    lineId = lineId,
                                    lineIndex = lineIndex,
                                    clock = clock,
                                    preserveSpace = preserveSpace,
                                    allowBackgroundChildren = allowBackgroundChildren,
                                    units = units,
                                    inlineTranslations = inlineTranslations,
                                    inlineTransliterations = inlineTransliterations,
                                    backgrounds = backgrounds,
                                    defaultAgentIds = defaultAgentIds,
                                    findings = findings
                                )
                                // Preserve inner Ruby and unit boundaries when outer span carries timing.
                                if ((begin != null || end != null) && units.size > beforeCount) {
                                    val added = units.subList(beforeCount, units.size)
                                    if (added.size == 1 && !added[0].isLineBreak) {
                                        val single = added[0]
                                        added[0] = single.copy(
                                            startMs = single.startMs ?: begin,
                                            endMs = single.endMs ?: end,
                                            hasExplicitTiming = true
                                        )
                                    } else if (added.none { it.hasExplicitTiming || it.rubies.isNotEmpty() || it.isLineBreak }) {
                                        val combined = added.joinToString("") { it.text }
                                        added.clear()
                                        units += TextUnit(
                                            text = combined,
                                            startMs = begin,
                                            endMs = end,
                                            hasExplicitTiming = true
                                        )
                                    } else {
                                        // Multi-unit outer timing constraint cannot be represented losslessly
                                        // without flattening boundaries or dropping outer timing; record finding.
                                        findings += ReadFinding(
                                            code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                                            lineId = lineId,
                                            lineIndex = lineIndex,
                                            timeMs = begin,
                                            detail = "Outer timed span wrapping multiple units",
                                            blocksInPlaceOverwrite = true
                                        )
                                    }
                                }
                            } else {
                                val text = collectPlainElementText(child)
                                if (text.isNotEmpty()) {
                                    units += TextUnit(
                                        text = text,
                                        startMs = begin,
                                        endMs = end,
                                        hasExplicitTiming = begin != null || end != null
                                    )
                                }
                            }
                        }
                        else -> {
                            // Unknown element inside <p>: record diagnostic if it contains content
                            if (child.textContent.orEmpty().isNotBlank()) {
                                findings += ReadFinding(
                                    code = ReadFindingCode.UNREPRESENTED_STRUCTURE,
                                    lineId = lineId,
                                    lineIndex = lineIndex,
                                    detail = child.localTagName(),
                                    blocksInPlaceOverwrite = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun parseRubyContainer(
        container: Element,
        lineId: String,
        lineIndex: Int,
        clock: TtmlClock,
        units: MutableList<TextUnit>,
        findings: MutableList<ReadFinding>
    ) {
        val baseElements = container.childrenElements().filter { it.rubyMode() == "base" }
        if (baseElements.size > 1) {
            findings += ReadFinding(
                code = ReadFindingCode.AMBIGUOUS_RUBY_PAIRING,
                lineId = lineId,
                lineIndex = lineIndex,
                blocksInPlaceOverwrite = true
            )
        }

        val rubies = mutableListOf<RubyPart>()
        fun collectRubyTexts(el: Element) {
            if (el.rubyMode() == "text") {
                val text = collectPlainElementText(el)
                if (text.isNotEmpty()) {
                    rubies += RubyPart(
                        text = text,
                        startMs = el.timeAttr("begin", clock),
                        endMs = el.timeAttr("end", clock)
                    )
                }
                return
            }
            el.childrenElements().forEach(::collectRubyTexts)
        }
        container.childrenElements()
            .filter { it.rubyMode() == "text" || it.rubyMode() == "textContainer" }
            .forEach(::collectRubyTexts)

        val containerBegin = container.timeAttr("begin", clock)
        val containerEnd = container.timeAttr("end", clock)

        val baseEl = baseElements.firstOrNull()
        val baseInnerTimedSpan = baseEl?.allElements()?.drop(1)?.firstOrNull {
            it.localTagName() == "span" && (it.timeAttr("begin", clock) != null || it.timeAttr("end", clock) != null)
        }

        val baseText = if (baseElements.isNotEmpty()) {
            baseElements.joinToString("") { collectPlainElementText(it) }
        } else {
            container.childNodes.toNodeList().joinToString("") { node ->
                when (node.nodeType) {
                    Node.TEXT_NODE -> node.nodeValue.orEmpty().withoutXmlIndentWhitespace()
                    Node.ELEMENT_NODE -> {
                        val ch = node as? Element
                        if (ch != null && ch.rubyMode() !in setOf("text", "textContainer")) {
                            collectPlainElementText(ch)
                        } else ""
                    }
                    else -> ""
                }
            }
        }

        if (baseText.isEmpty()) return

        val resolvedBegin = containerBegin ?: baseEl?.timeAttr("begin", clock) ?: baseInnerTimedSpan?.timeAttr("begin", clock)
        val resolvedEnd = containerEnd ?: baseEl?.timeAttr("end", clock) ?: baseInnerTimedSpan?.timeAttr("end", clock)

        units += TextUnit(
            text = baseText,
            startMs = resolvedBegin,
            endMs = resolvedEnd,
            rubies = rubies,
            hasExplicitTiming = resolvedBegin != null || resolvedEnd != null
        )
    }

    private fun aggregateInlineTransliterations(tracks: List<CompanionTrack>): MutableList<CompanionTrack> {
        if (tracks.size <= 1) return tracks.toMutableList()
        val grouped = LinkedHashMap<String?, MutableList<CompanionTrack>>()
        tracks.forEach { track ->
            grouped.getOrPut(track.language) { mutableListOf() }.add(track)
        }
        return grouped.entries.mapIndexed { idx, (lang, group) ->
            if (group.size == 1) {
                group.single()
            } else {
                val combinedParts = group.flatMap { t ->
                    if (t.parts.isNotEmpty()) t.parts else listOf(TrackPart(text = t.fullText()))
                }
                val hasTimed = combinedParts.any { it.startMs != null || it.endMs != null }
                CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    language = lang,
                    origin = CompanionOrigin.INLINE,
                    order = group.first().order,
                    parts = if (hasTimed) combinedParts else emptyList(),
                    rawText = if (hasTimed) null else group.joinToString(" ") { it.fullText().trim() }.trim()
                )
            }
        }.toMutableList()
    }

    private fun checkSubMillisecond(
        element: Element,
        lineId: String,
        lineIndex: Int,
        findings: MutableList<ReadFinding>
    ) {
        val beginRaw = element.attr("begin")
        val endRaw = element.attr("end")
        if (subMillisecondFractionPattern.containsMatchIn(beginRaw) ||
            subMillisecondFractionPattern.containsMatchIn(endRaw)
        ) {
            if (findings.none { it.code == ReadFindingCode.SUB_MILLISECOND_PRECISION && it.lineId == lineId }) {
                findings += ReadFinding(
                    code = ReadFindingCode.SUB_MILLISECOND_PRECISION,
                    lineId = lineId,
                    lineIndex = lineIndex,
                    blocksInPlaceOverwrite = false
                )
            }
        }
    }

    private fun collectPlainElementText(element: Element): String {
        val sb = StringBuilder()
        element.childNodes.toNodeList().forEach { node ->
            when (node.nodeType) {
                Node.TEXT_NODE -> sb.append(node.nodeValue.orEmpty().withoutXmlIndentWhitespace())
                Node.ELEMENT_NODE -> {
                    val child = node as? Element ?: return@forEach
                    if (child.localTagName() == "br") {
                        sb.append('\n')
                    } else if (!child.hasRole("x-bg") && !child.hasRole("x-translation") && !child.hasAnyRole("x-roman", "x-romanization")) {
                        sb.append(collectPlainElementText(child))
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun deriveVocalEndMs(explicitEndMs: Long?, units: List<TextUnit>): Long? {
        if (explicitEndMs != null) return explicitEndMs
        val lastMeaningfulUnit = units.lastOrNull { !it.isLineBreak && it.text.isNotBlank() }
        if (lastMeaningfulUnit == null || lastMeaningfulUnit.endMs == null) return null
        return units.mapNotNull { it.endMs }.maxOrNull()
    }

    private fun trimOuterFormattingUnits(units: List<TextUnit>): List<TextUnit> =
        units.dropWhile { !it.hasExplicitTiming && !it.isLineBreak && it.rubies.isEmpty() && it.text.isBlank() }
            .dropLastWhile { !it.hasExplicitTiming && !it.isLineBreak && it.rubies.isEmpty() && it.text.isBlank() }

    private fun String.withoutXmlIndentWhitespace(): String =
        if (isBlank()) {
            if (any { it == '\n' || it == '\r' || it == '\t' }) "" else this
        } else {
            this
        }

    private fun String.withoutFormattingWhitespace(): String =
        if (isBlank()) {
            if (none { it == '\n' || it == '\r' || it == '\t' } && any { it == ' ' || it == '\u00A0' }) " " else ""
        } else {
            this
        }

    private fun CompanionTrack.shiftByBase(baseMs: Long): CompanionTrack {
        if (baseMs == 0L || parts.isEmpty()) return this
        return copy(
            parts = parts.map { part ->
                part.copy(
                    startMs = part.startMs?.plus(baseMs),
                    endMs = part.endMs?.plus(baseMs)
                )
            }
        )
    }

    private class MutableVocal(
        val id: String,
        val sourceXmlId: String?,
        val agentIds: List<String>,
        var startMs: Long?,
        var endMs: Long?,
        val units: List<TextUnit>,
        val translations: MutableList<CompanionTrack>,
        val transliterations: MutableList<CompanionTrack>
    ) {
        fun addCompanion(track: CompanionTrack) {
            when (track.kind) {
                CompanionKind.TRANSLATION -> translations += track
                CompanionKind.TRANSLITERATION -> transliterations += track
            }
        }

        fun toVocal(): Vocal = Vocal(
            id = id,
            sourceXmlId = sourceXmlId,
            agentIds = agentIds,
            startMs = startMs,
            endMs = endMs,
            units = units,
            translations = translations.toList(),
            transliterations = transliterations.toList()
        )
    }

    private class MutableLine(
        val id: String,
        val sourceKey: String?,
        val sourceXmlId: String?,
        val startMs: Long?,
        val endMs: Long?,
        val primary: MutableVocal?,
        val backgrounds: MutableList<MutableVocal>,
        val divIndex: Int,
        val songPart: String?,
        val xmlSpacePreserve: Boolean,
        val containerBaseMs: Long
    ) {
        fun toDocumentLine(): DocumentLine = DocumentLine(
            id = id,
            sourceKey = sourceKey,
            sourceXmlId = sourceXmlId,
            startMs = startMs,
            endMs = endMs,
            primary = primary?.toVocal(),
            backgrounds = backgrounds.map { it.toVocal() },
            divIndex = divIndex,
            songPart = songPart,
            xmlSpacePreserve = xmlSpacePreserve
        )
    }
}
