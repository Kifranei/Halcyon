package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.expandedTimingBounds

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.parser.cleanLyricText
import kotlin.math.abs

internal data class CompanionCandidate(
    val fileStartMs: Long,
    val fileOffsetMs: Long = 0L,
    val text: String,
    val timedParts: List<TrackPart> = emptyList(),
    val language: String? = null
) {
    val normalizedTimeMs: Long get() = fileStartMs - fileOffsetMs

    fun isNonBlank(): Boolean = text.isNotBlank() || timedParts.any { it.text.isNotBlank() }

    fun effectiveText(): String = text.ifBlank { timedParts.joinToString("") { it.text }.trim() }
}

/**
 * Unified document-level companion matcher for explicit split tracks (Netease, account-based online
 * sources, MusicFree, LX, and Lyrico structured plugins).
 *
 * Rules:
 * - Aligns primary and candidate lines on the shared offset-adjusted timeline (`fileStart - fileOffsetMs`)
 *   without clamping negative values early, without adding user playback offset, and without using
 *   background vocals or estimated timing as primary anchors.
 * - Filters blank candidates; text and word timing always come from the same candidate record.
 * - Translation and pronunciation tracks are matched independently.
 * - Two-phase 1-to-1 matching:
 *   1. Exact 0 ms matches are consumed first in document order so nearby lines cannot steal exact hits.
 *   2. Remaining unmatched primaries and candidates within [toleranceMs] are paired 1-to-1 in
 *      chronological order, maximizing match count, then minimizing total time delta, with
 *      equidistant symmetric ties awarded to the earlier unmatched primary line.
 * - Unmatched companion candidates are omitted (never promoted to primary lines).
 */
internal object OnlineCompanionMatcher {

    const val DEFAULT_ONLINE_TOLERANCE_MS: Long = 500L
    const val PLUGIN_STRUCTURED_TOLERANCE_MS: Long = 1500L

    private data class PrimarySlot(
        val lineIndex: Int,
        val docOrder: Int,
        val normalizedTimeMs: Long
    )

    private data class IndexedCandidate(
        val docOrder: Int,
        val candidate: CompanionCandidate
    )

    fun extractCandidates(document: LyricDocument): List<CompanionCandidate> {
        val result = mutableListOf<CompanionCandidate>()
        document.lines.forEach { line ->
            val primary = line.primary ?: return@forEach
            if (primary.isTimingEstimated) return@forEach
            val fileStart = primary.startMs
                ?: line.startMs
                ?: primary.units.mapNotNull { it.startMs }.minOrNull()
                ?: return@forEach
            val fullText = primary.fullText()
            val timedParts = if (primary.hasExplicitWordTiming()) {
                primary.units.map { unit ->
                    TrackPart(
                        text = unit.text,
                        startMs = unit.startMs,
                        endMs = unit.endMs
                    )
                }
            } else {
                emptyList()
            }
            val candidate = CompanionCandidate(
                fileStartMs = fileStart,
                fileOffsetMs = document.fileOffsetMs,
                text = fullText.trim(),
                timedParts = timedParts,
                language = document.language
            )
            if (candidate.isNonBlank()) {
                result += candidate
            }
        }
        return result
    }

    fun attachCompanions(
        document: LyricDocument,
        translationDocument: LyricDocument? = null,
        pronunciationDocument: LyricDocument? = null,
        toleranceMs: Long = DEFAULT_ONLINE_TOLERANCE_MS,
        origin: CompanionOrigin = CompanionOrigin.ONLINE
    ): LyricDocument = attachCandidates(
        document = document,
        translationCandidates = translationDocument?.let(::extractCandidates).orEmpty(),
        pronunciationCandidates = pronunciationDocument?.let(::extractCandidates).orEmpty(),
        toleranceMs = toleranceMs,
        origin = origin
    )

    fun attachCandidates(
        document: LyricDocument,
        translationCandidates: List<CompanionCandidate> = emptyList(),
        pronunciationCandidates: List<CompanionCandidate> = emptyList(),
        toleranceMs: Long = DEFAULT_ONLINE_TOLERANCE_MS,
        origin: CompanionOrigin = CompanionOrigin.ONLINE
    ): LyricDocument {
        val filteredTranslations = translationCandidates.filter { it.isNonBlank() }
        val filteredPronunciations = pronunciationCandidates.filter { it.isNonBlank() }
        if (filteredTranslations.isEmpty() && filteredPronunciations.isEmpty()) {
            return document
        }

        val skipTranslations = hasExplicitBoundTracks(document, CompanionKind.TRANSLATION)
        val skipPronunciations = hasExplicitBoundTracks(document, CompanionKind.TRANSLITERATION)

        val effectiveTranslations = if (skipTranslations) emptyList() else filteredTranslations
        val effectivePronunciations = if (skipPronunciations) emptyList() else filteredPronunciations
        if (effectiveTranslations.isEmpty() && effectivePronunciations.isEmpty()) {
            return document
        }

        val primarySlots = buildList {
            document.lines.forEachIndexed { lineIdx, line ->
                val primary = line.primary ?: return@forEachIndexed
                if (primary.isTimingEstimated) return@forEachIndexed
                if (primary.fullText().isBlank()) return@forEachIndexed
                val primaryStart = primary.startMs
                    ?: line.startMs
                    ?: primary.units.mapNotNull { it.startMs }.minOrNull()
                    ?: return@forEachIndexed
                add(
                    PrimarySlot(
                        lineIndex = lineIdx,
                        docOrder = size,
                        normalizedTimeMs = primaryStart - document.fileOffsetMs
                    )
                )
            }
        }
        if (primarySlots.isEmpty()) return document

        val matchedTranslations = if (effectiveTranslations.isNotEmpty()) {
            matchSlots(primarySlots, effectiveTranslations, toleranceMs)
        } else {
            emptyMap()
        }
        val matchedPronunciations = if (effectivePronunciations.isNotEmpty()) {
            matchSlots(primarySlots, effectivePronunciations, toleranceMs)
        } else {
            emptyMap()
        }

        if (matchedTranslations.isEmpty() && matchedPronunciations.isEmpty()) {
            return document
        }

        val mainOffset = document.fileOffsetMs
        var changed = false
        val updatedLines = document.lines.mapIndexed { lineIdx, line ->
            val primary = line.primary ?: return@mapIndexed line
            val trCandidate = matchedTranslations[lineIdx]
            val pronCandidate = matchedPronunciations[lineIdx]
            if (trCandidate == null && pronCandidate == null) return@mapIndexed line

            val newTranslations = if (trCandidate != null) {
                mergeTranslation(
                    existing = primary.translations,
                    candidate = trCandidate,
                    mainOffsetMs = mainOffset,
                    origin = origin
                )
            } else {
                primary.translations
            }

            val newTransliterations = if (pronCandidate != null) {
                mergeTransliteration(
                    existing = primary.transliterations,
                    candidate = pronCandidate,
                    mainOffsetMs = mainOffset,
                    origin = origin
                )
            } else {
                primary.transliterations
            }

            if (newTranslations === primary.translations && newTransliterations === primary.transliterations) {
                line
            } else {
                changed = true
                line.copy(
                    primary = primary.copy(
                        translations = newTranslations,
                        transliterations = newTransliterations
                    )
                )
            }
        }

        return if (changed) document.copy(lines = updatedLines).expandedTimingBounds() else document
    }

    private fun hasExplicitBoundTracks(document: LyricDocument, kind: CompanionKind): Boolean {
        return document.lines.any { line ->
            val tracks = when (kind) {
                CompanionKind.TRANSLATION -> line.primary?.translations.orEmpty()
                CompanionKind.TRANSLITERATION -> line.primary?.transliterations.orEmpty()
            }
            tracks.any { track ->
                track.origin == CompanionOrigin.HEADER ||
                    (document.sourceFormat == LyricFormat.KRC && track.origin == CompanionOrigin.INLINE)
            }
        }
    }

    private fun mapTimedPartsToMainTimeline(
        candidate: CompanionCandidate,
        mainOffsetMs: Long
    ): List<TrackPart> {
        if (candidate.timedParts.isEmpty()) return emptyList()
        val offsetDelta = mainOffsetMs - candidate.fileOffsetMs
        return candidate.timedParts.map { part ->
            TrackPart(
                text = part.text,
                startMs = part.startMs?.let { (it + offsetDelta).coerceAtLeast(0L) },
                endMs = part.endMs?.let { (it + offsetDelta).coerceAtLeast(0L) }
            )
        }
    }

    private fun mergeTranslation(
        existing: List<CompanionTrack>,
        candidate: CompanionCandidate,
        mainOffsetMs: Long,
        origin: CompanionOrigin
    ): List<CompanionTrack> {
        val text = candidate.effectiveText().takeIf { it.isNotBlank() } ?: return existing
        val normalizedIncoming = text.trim()
        if (existing.any { it.fullText().trim() == normalizedIncoming }) {
            return existing
        }
        val mappedParts = mapTimedPartsToMainTimeline(candidate, mainOffsetMs)
        return existing + CompanionTrack(
            kind = CompanionKind.TRANSLATION,
            origin = origin,
            language = candidate.language,
            order = existing.size,
            parts = mappedParts,
            rawText = text
        )
    }

    private fun mergeTransliteration(
        existing: List<CompanionTrack>,
        candidate: CompanionCandidate,
        mainOffsetMs: Long,
        origin: CompanionOrigin
    ): List<CompanionTrack> {
        val text = candidate.effectiveText().takeIf { it.isNotBlank() } ?: return existing
        val mappedParts = mapTimedPartsToMainTimeline(candidate, mainOffsetMs)
        val normalizedIncoming = text.cleanLyricText()
        val matchIdx = existing.indexOfFirst { it.fullText().cleanLyricText() == normalizedIncoming }
        if (matchIdx >= 0) {
            val current = existing[matchIdx]
            if (!current.hasTimedParts() && mappedParts.any { it.startMs != null }) {
                val updated = existing.toMutableList()
                updated[matchIdx] = current.copy(
                    parts = mappedParts,
                    rawText = current.rawText ?: text
                )
                return updated
            }
            return existing
        }
        return existing + CompanionTrack(
            kind = CompanionKind.TRANSLITERATION,
            origin = origin,
            language = candidate.language,
            order = existing.size,
            parts = mappedParts,
            rawText = text
        )
    }

    private fun matchSlots(
        primaries: List<PrimarySlot>,
        candidates: List<CompanionCandidate>,
        toleranceMs: Long
    ): Map<Int, CompanionCandidate> {
        val matches = LinkedHashMap<Int, CompanionCandidate>()
        val usedPrimaryDocOrders = BooleanArray(primaries.size)
        val usedCandidateDocOrders = BooleanArray(candidates.size)

        // Consume exact 0 ms matches in document order (1-to-1, no reuse).
        val primariesByTime = LinkedHashMap<Long, MutableList<PrimarySlot>>()
        primaries.forEach { slot ->
            primariesByTime.getOrPut(slot.normalizedTimeMs) { mutableListOf() }.add(slot)
        }
        val candidatesByTime = LinkedHashMap<Long, MutableList<IndexedCandidate>>()
        candidates.forEachIndexed { idx, candidate ->
            candidatesByTime.getOrPut(candidate.normalizedTimeMs) { mutableListOf() }
                .add(IndexedCandidate(idx, candidate))
        }

        primariesByTime.forEach { (timeMs, pList) ->
            val cList = candidatesByTime[timeMs] ?: return@forEach
            val pairCount = minOf(pList.size, cList.size)
            for (k in 0 until pairCount) {
                val p = pList[k]
                val c = cList[k]
                matches[p.lineIndex] = c.candidate
                usedPrimaryDocOrders[p.docOrder] = true
                usedCandidateDocOrders[c.docOrder] = true
            }
        }

        if (toleranceMs <= 0L) return matches

        // Match remaining slots chronologically within toleranceMs, still without reuse.
        val remP = primaries
            .filter { !usedPrimaryDocOrders[it.docOrder] }
            .sortedWith(compareBy<PrimarySlot> { it.normalizedTimeMs }.thenBy { it.docOrder })
        val remC = candidates.mapIndexedNotNull { idx, candidate ->
            if (!usedCandidateDocOrders[idx]) IndexedCandidate(idx, candidate) else null
        }.sortedWith(compareBy<IndexedCandidate> { it.candidate.normalizedTimeMs }.thenBy { it.docOrder })

        if (remP.isEmpty() || remC.isEmpty()) return matches

        // Partition into independent time components separated by > toleranceMs so exact DP is fast.
        var pStart = 0
        var cStart = 0
        while (pStart < remP.size && cStart < remC.size) {
            val pFirst = remP[pStart].normalizedTimeMs
            val cFirst = remC[cStart].candidate.normalizedTimeMs
            if (pFirst + toleranceMs < cFirst) {
                pStart++
                continue
            }
            if (cFirst + toleranceMs < pFirst) {
                cStart++
                continue
            }

            var pEnd = pStart
            var cEnd = cStart
            var maxTime = minOf(pFirst, cFirst)
            var progressed = true
            while (progressed) {
                progressed = false
                while (pEnd < remP.size && remP[pEnd].normalizedTimeMs <= maxTime + toleranceMs) {
                    if (remP[pEnd].normalizedTimeMs > maxTime) maxTime = remP[pEnd].normalizedTimeMs
                    pEnd++
                    progressed = true
                }
                while (cEnd < remC.size && remC[cEnd].candidate.normalizedTimeMs <= maxTime + toleranceMs) {
                    if (remC[cEnd].candidate.normalizedTimeMs > maxTime) maxTime = remC[cEnd].candidate.normalizedTimeMs
                    cEnd++
                    progressed = true
                }
            }

            solveComponentDp(
                primaries = remP.subList(pStart, pEnd),
                candidates = remC.subList(cStart, cEnd),
                toleranceMs = toleranceMs,
                outMatches = matches
            )

            pStart = pEnd
            cStart = cEnd
        }

        return matches
    }

    /**
     * Exact backward DP for monotone 1-to-1 matching within [toleranceMs]:
     * 1. Maximize match count.
     * 2. Minimize total absolute time delta.
     * 3. On ties (including equidistant symmetric ties), prefer matching earlier unmatched primary
     *    lines (and earlier candidates): Match(i, j) > SkipCandidate(j) > SkipPrimary(i).
     */
    private fun solveComponentDp(
        primaries: List<PrimarySlot>,
        candidates: List<IndexedCandidate>,
        toleranceMs: Long,
        outMatches: MutableMap<Int, CompanionCandidate>
    ) {
        val n = primaries.size
        val m = candidates.size
        if (n == 0 || m == 0) return

        val dpCount = Array(n + 1) { IntArray(m + 1) }
        val dpDelta = Array(n + 1) { LongArray(m + 1) }
        // 1 = match (i, j), 2 = skip candidate j, 3 = skip primary i
        val choice = Array(n + 1) { ByteArray(m + 1) }

        fun isBetterOrEqual(c1: Int, d1: Long, c2: Int, d2: Long): Boolean {
            return c1 > c2 || (c1 == c2 && d1 <= d2)
        }

        for (i in n - 1 downTo 0) {
            val pTime = primaries[i].normalizedTimeMs
            for (j in m - 1 downTo 0) {
                val cTime = candidates[j].candidate.normalizedTimeMs
                val diff = abs(pTime - cTime)

                // Start with Choice 3: skip primary i
                var bestCount = dpCount[i + 1][j]
                var bestDelta = dpDelta[i + 1][j]
                var bestChoice: Byte = 3

                // Choice 2: skip candidate j (wins ties over skipping primary i so i stays eligible)
                val skipCCount = dpCount[i][j + 1]
                val skipCDelta = dpDelta[i][j + 1]
                if (isBetterOrEqual(skipCCount, skipCDelta, bestCount, bestDelta)) {
                    bestCount = skipCCount
                    bestDelta = skipCDelta
                    bestChoice = 2
                }

                // Choice 1: match (i, j) (wins ties over both skip choices, guaranteeing earlier primary)
                if (diff <= toleranceMs) {
                    val matchCount = 1 + dpCount[i + 1][j + 1]
                    val matchDelta = diff + dpDelta[i + 1][j + 1]
                    if (isBetterOrEqual(matchCount, matchDelta, bestCount, bestDelta)) {
                        bestCount = matchCount
                        bestDelta = matchDelta
                        bestChoice = 1
                    }
                }

                dpCount[i][j] = bestCount
                dpDelta[i][j] = bestDelta
                choice[i][j] = bestChoice
            }
        }

        var i = 0
        var j = 0
        while (i < n && j < m) {
            when (choice[i][j].toInt()) {
                1 -> {
                    outMatches[primaries[i].lineIndex] = candidates[j].candidate
                    i++
                    j++
                }
                2 -> j++
                else -> i++
            }
        }
    }
}
