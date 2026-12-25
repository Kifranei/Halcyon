package com.ella.music.ui.poster

import com.ella.music.data.lyrics.display.extractCompleteTimedPartsOrEmpty
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.primaryEndMs
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.*
import kotlin.random.Random

internal object PosterRenderCounters {
    var wordLineBuildCalls: Int = 0
    var layoutCalls: Int = 0
    var colorFieldShotBuildCalls: Int = 0
    var fitTextCalls: Int = 0
    var backdropMeasureCalls: Int = 0

    fun reset() {
        wordLineBuildCalls = 0
        layoutCalls = 0
        colorFieldShotBuildCalls = 0
        fitTextCalls = 0
        backdropMeasureCalls = 0
    }
}

internal data class SonnetBackdropCache(
    val initial: String?,
    val initialWidthPx: Float,
    val slug: String
)

internal fun prepareSonnetBackdropCache(
    text: String,
    seed: Int,
    paint: android.graphics.Paint,
    initialTextSizePx: Float
): SonnetBackdropCache {
    PosterRenderCounters.backdropMeasureCalls++
    val initial = text.firstOrNull { !it.isWhitespace() }?.uppercase()
    val initialWidthPx = if (initial != null && initialTextSizePx > 0f) {
        val measurePaint = android.graphics.Paint(paint).apply { textSize = initialTextSizePx }
        measurePaint.measureText(initial)
    } else {
        0f
    }
    val slug = "NO.%02d".format(Math.floorMod(seed, 42) + 1)
    return SonnetBackdropCache(
        initial = initial,
        initialWidthPx = initialWidthPx,
        slug = slug
    )
}

internal data class CinematicWord(val line: LyricLine, val glyphs: List<PosterTimedGlyph>,
    val offsets: List<Float>, val width: Float, val ruby: String = "")
internal data class CinematicLine(val source: LyricLine, val words: List<CinematicWord>)

internal fun posterTokenRuby(token: LyricLine): String =
    token.parts.joinToString("") { part -> part.ruby.joinToString("") { it.text } }

/** Split a lyric line into word tokens whose glyphs are measured with [paint]. */
internal fun posterCinematicLine(line: LyricLine, next: LyricLine?, paint: android.graphics.Paint,
    showRuby: Boolean = false): CinematicLine {
    val words = posterLyricWords(line, next).map { token ->
        val glyphs = posterTimedGlyphs(token)
        var prefix = ""
        val offsets = mutableListOf(0f)
        glyphs.forEach { prefix += it.text; offsets += paint.measureText(prefix) }
        CinematicWord(token, glyphs, offsets, offsets.last(), if (showRuby) posterTokenRuby(token) else "")
    }
    return CinematicLine(line, words)
}

internal data class PosterTimedGlyph(val text: String, val startMs: Long, val endMs: Long, val word: Int)

/** Keep the source's sung intervals, whitespace, punctuation and grapheme clusters. */
internal fun posterTimedGlyphs(line: LyricLine, next: LyricLine? = null): List<PosterTimedGlyph> {
    val lineFallbackEndMs = line.primaryEndMs(next)
    val parts = if (line.hasAuthoredBodyTiming || line.hasTimedBodyParts || line.isOpeningMetadata) {
        extractCompleteTimedPartsOrEmpty(line.parts, line.text, lineFallbackEndMs)
    } else {
        emptyList()
    }.ifEmpty {
        listOf(
            TimedTextPart(
                from = 0,
                until = line.text.length,
                text = line.text,
                startMs = line.timeMs,
                endMs = lineFallbackEndMs
            )
        )
    }
    val glyphs = buildList {
        parts.forEachIndexed { index, part ->
            val partStart = part.startMs ?: line.timeMs
            val partEnd = (part.endMs ?: lineFallbackEndMs).coerceAtLeast(partStart)
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(part.text) }
            val boundaries = mutableListOf<Int>()
            var boundary = iterator.first()
            while (boundary != BreakIterator.DONE) { boundaries += boundary; boundary = iterator.next() }
            val count = (boundaries.size - 1).coerceAtLeast(1)
            val duration = (partEnd - partStart).coerceAtLeast(0)
            for (i in 0 until boundaries.size - 1) add(PosterTimedGlyph(
                part.text.substring(boundaries[i], boundaries[i + 1]),
                partStart + duration * i / count, partStart + duration * (i + 1) / count, index))
        }
    }
    // Some lyric formats store word timing without the spaces present in the full line.
    // Recover only whitespace, without guessing word boundaries or altering sung intervals.
    val text = line.text
    if (text.filterNot(Char::isWhitespace) != glyphs.joinToString("") { it.text }.filterNot(Char::isWhitespace)) return glyphs
    var cursor = 0
    return buildList {
        glyphs.filterNot { it.text.isBlank() }.forEach { glyph ->
            val start = cursor
            while (cursor < text.length && text[cursor].isWhitespace()) cursor++
            if (cursor > start) add(PosterTimedGlyph(text.substring(start, cursor), glyph.startMs, glyph.startMs, glyph.word))
            add(glyph)
            cursor += glyph.text.length
        }
        if (cursor < text.length) glyphs.lastOrNull()?.let { last ->
            add(PosterTimedGlyph(text.substring(cursor), last.endMs, last.endMs, last.word))
        }
    }
}

internal fun posterGlyphProgress(glyph: PosterTimedGlyph, position: Long): Float = when {
    position < glyph.startMs -> 0f
    position >= glyph.endMs -> 1f
    else -> ((position - glyph.startMs).toFloat() / (glyph.endMs - glyph.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
}

internal data class PosterTypeLayoutItem(
    val width: Float,
    val bodyHeight: Float,
    val topAnnotationHeight: Float = 0f,
    val bottomAnnotationHeight: Float = 0f
) {
    val totalHeight: Float
        get() = topAnnotationHeight + bodyHeight + bottomAnnotationHeight
}

internal data class PosterTypeBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val vertical: Boolean = false,
    val bodyHeight: Float = height,
    val topAnnotationHeight: Float = 0f,
    val bottomAnnotationHeight: Float = 0f
)

/**
 * Sized by visual words (including any top/bottom Ruby/pronunciation annotations), rather than
 * distributing individual letters over a uniform grid. All words shrink together when a long
 * line needs more room; ordering is never changed.
 */
@JvmName("posterTypeLayoutForBlocks")
internal fun posterTypeLayout(
    blocks: List<PosterWordBlock>,
    width: Float,
    height: Float,
    seed: Int,
    sonnet: Boolean
): List<PosterTypeBox> = posterTypeLayout(
    items = blocks.map {
        PosterTypeLayoutItem(
            width = it.widthPx,
            bodyHeight = it.bodyHeightPx,
            topAnnotationHeight = it.topAnnotationHeightPx,
            bottomAnnotationHeight = it.bottomAnnotationHeightPx
        )
    },
    width = width,
    height = height,
    seed = seed,
    sonnet = sonnet
)

internal fun posterTypeLayout(
    widths: List<Float>,
    fontHeight: Float,
    width: Float,
    height: Float,
    seed: Int,
    sonnet: Boolean
): List<PosterTypeBox> = posterTypeLayout(
    items = widths.map { PosterTypeLayoutItem(width = it, bodyHeight = fontHeight) },
    width = width,
    height = height,
    seed = seed,
    sonnet = sonnet
)

internal fun posterTypeLayout(
    items: List<PosterTypeLayoutItem>,
    width: Float,
    height: Float,
    seed: Int,
    sonnet: Boolean
): List<PosterTypeBox> {
    if (items.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    PosterRenderCounters.layoutCalls++
    val variant = Math.floorMod(seed, if (sonnet) 5 else 4)
    val hero = items.indices.maxBy { items[it].width }
    val fontHeight = items.maxOfOrNull { it.bodyHeight }?.coerceAtLeast(1f) ?: 1f
    val vertical = false // Keep sung lines readable; ornamentation can carry vertical motion.
    fun place(fit: Float): List<PosterTypeBox> {
        val scales = items.indices.map { (if (it == hero) if (sonnet) 1.75f else 1.55f else 0.80f) * fit }
        val limit = width * 0.84f
        val gap = fontHeight * 0.14f * fit
        val rows = mutableListOf<MutableList<Int>>()
        var used = 0f
        items.indices.forEach { i ->
            val advance = if (vertical) items[i].totalHeight * scales[i] else items[i].width * scales[i]
            if (rows.isEmpty() || (used + advance + gap > limit && rows.last().isNotEmpty())) {
                rows += mutableListOf<Int>()
                used = 0f
            }
            rows.last() += i
            used += advance + gap
        }
        val rowHeights = rows.map { row ->
            row.maxOf { i ->
                if (vertical) items[i].width * scales[i] else items[i].totalHeight * scales[i]
            }
        }
        val totalHeight = rowHeights.sum() + gap * (rows.size - 1)
        var top = -totalHeight / 2f
        val placed = arrayOfNulls<PosterTypeBox>(items.size)
        rows.forEachIndexed { r, row ->
            val advances = row.map { i ->
                if (vertical) items[i].totalHeight * scales[i] else items[i].width * scales[i]
            }
            val rowWidth = advances.sum() + gap * (row.size - 1)
            var left = -rowWidth / 2f
            row.forEachIndexed { c, i ->
                val advance = advances[c]
                val rotation = when {
                    vertical -> 90f
                    sonnet && variant == 2 -> -10f
                    sonnet && variant == 3 -> if (i == hero) -7f else 7f
                    !sonnet && variant == 2 -> -8f
                    else -> 0f
                }
                val item = items[i]
                val scale = scales[i]
                val boxHeight = if (vertical) item.width * scale else item.totalHeight * scale
                placed[i] = PosterTypeBox(
                    x = left + advance / 2f,
                    y = top + rowHeights[r] / 2f,
                    width = advance,
                    height = boxHeight,
                    scale = scale,
                    rotation = rotation,
                    vertical = vertical,
                    bodyHeight = item.bodyHeight * scale,
                    topAnnotationHeight = item.topAnnotationHeight * scale,
                    bottomAnnotationHeight = item.bottomAnnotationHeight * scale
                )
                left += advance + gap
            }
            top += rowHeights[r] + gap
        }
        return placed.map { checkNotNull(it) }
    }
    for (fit in listOf(1f, 0.9f, 0.8f, 0.7f, 0.6f, 0.5f, 0.4f, 0.3f, 0.2f)) {
        val boxes = place(fit)
        if (boxes.all { box ->
            val angle = box.rotation * PI.toFloat() / 180f
            val rawW = if (box.vertical) box.height else box.width
            val rawH = if (box.vertical) box.width else box.height
            val halfW = (abs(cos(angle)) * rawW + abs(sin(angle)) * rawH) / 2f
            val halfH = (abs(sin(angle)) * rawW + abs(cos(angle)) * rawH) / 2f
            abs(box.x) + halfW <= width * 0.48f && abs(box.y) + halfH <= height * 0.45f
        }) return boxes
    }
    return place(0.15f)
}

internal data class PosterCollagePage(
    val blocks: List<PosterWordBlock>,
    val boxes: List<PosterTypeBox>,
    val seed: Int,
    val displayStartMs: Long = 0L,
    val displayEndMs: Long = Long.MAX_VALUE
)

internal data class PreparedColorFieldShot(
    val blocks: List<PosterWordBlock>,
    val boxes: List<PosterTypeBox>,
    val seed: Int,
    val displayStartMs: Long,
    val displayEndMs: Long
)

internal data class ScheduledBlockSegment(
    val blocks: List<PosterWordBlock>,
    val displayStartMs: Long,
    val displayEndMs: Long
)

private data class MutableScheduledGroup(
    val blocks: MutableList<PosterWordBlock>,
    var anchorStart: Long?,
    var authoredEnd: Long?
)

internal fun schedulePosterBlockSegments(
    rawGroups: List<List<PosterWordBlock>>,
    lineStartMs: Long,
    lineEndMs: Long,
    minStaticSegmentMs: Long = 550L
): List<ScheduledBlockSegment> {
    val nonEmpty = rawGroups.filter { it.isNotEmpty() }
    if (nonEmpty.isEmpty()) return emptyList()

    val safeEndMs = maxOf(lineEndMs, lineStartMs)
    val durationMs = safeEndMs - lineStartMs
    val safeMinStaticMs = minStaticSegmentMs.coerceAtLeast(1L)

    // Step 1: Merge evenly when the whole line is untimed and too short for all segments.
    val anyTimed = nonEmpty.any { group -> group.any { it.firstStartMs != null } }
    val step1Groups: List<List<PosterWordBlock>> = if (!anyTimed && nonEmpty.size > 1) {
        val maxSegments = if (durationMs <= 0L) 1 else (durationMs / safeMinStaticMs).toInt().coerceAtLeast(1)
        if (nonEmpty.size > maxSegments) {
            List(maxSegments) { i ->
                val from = (i * nonEmpty.size) / maxSegments
                val to = ((i + 1) * nonEmpty.size) / maxSegments
                nonEmpty.subList(from, to).flatten()
            }
        } else {
            nonEmpty
        }
    } else {
        nonEmpty
    }

    // Step 2: Extract strictly advancing authored anchors and merge zero-budget / overcrowded runs.
    var lastAnchorStart = Long.MIN_VALUE
    val groups = step1Groups.mapTo(ArrayList(step1Groups.size)) { group ->
        val rawStart = group.mapNotNull { it.firstStartMs }.minOrNull()
        val rawEnd = group.mapNotNull { it.lastEndMs }.maxOrNull()
        if (rawStart != null && rawStart > lastAnchorStart) {
            lastAnchorStart = rawStart
            MutableScheduledGroup(
                blocks = group.toMutableList(),
                anchorStart = rawStart,
                authoredEnd = rawEnd?.coerceAtLeast(rawStart)
            )
        } else {
            MutableScheduledGroup(
                blocks = group.toMutableList(),
                anchorStart = null,
                authoredEnd = null
            )
        }
    }

    while (groups.size > 1) {
        var merged = false
        var idx = 0
        while (idx < groups.size) {
            if (groups[idx].anchorStart != null) {
                idx++
                continue
            }
            val a = idx
            var b = idx
            while (b + 1 < groups.size && groups[b + 1].anchorStart == null) {
                b++
            }
            val tRight = if (b + 1 < groups.size) {
                groups[b + 1].anchorStart ?: safeEndMs
            } else {
                safeEndMs
            }
            val runCount = b - a + 1
            val tLeft: Long
            val effectiveGroupCount: Int
            if (a == 0) {
                tLeft = lineStartMs
                effectiveGroupCount = runCount
            } else {
                val prev = groups[a - 1]
                val prevAnchor = prev.anchorStart ?: lineStartMs
                val prevStart = if (a - 1 == 0) minOf(lineStartMs, prevAnchor) else prevAnchor
                val prevEnd = prev.authoredEnd
                if (prevEnd != null && prevEnd > prevStart && prevEnd < tRight) {
                    tLeft = prevEnd
                    effectiveGroupCount = runCount
                } else {
                    // prev spans together with a..b across [prevStart, tRight], so (a - 1)..b share this budget.
                    tLeft = prevStart
                    effectiveGroupCount = runCount + 1
                }
            }
            if ((tRight - tLeft) < effectiveGroupCount * 120L) {
                if (tRight <= tLeft) {
                    if (a > 0) {
                        groups[a - 1].blocks.addAll(groups[a].blocks)
                        groups.removeAt(a)
                    } else {
                        groups[a].blocks.addAll(groups[a + 1].blocks)
                        groups[a].anchorStart = groups[a + 1].anchorStart
                        groups[a].authoredEnd = groups[a + 1].authoredEnd
                        groups.removeAt(a + 1)
                    }
                    merged = true
                    break
                } else if (a < b) {
                    var bestPairStart = a
                    var bestCombinedChars = Int.MAX_VALUE
                    for (k in a until b) {
                        val combined = groups[k].blocks.sumOf { it.text.trim().length } +
                            groups[k + 1].blocks.sumOf { it.text.trim().length }
                        if (combined < bestCombinedChars) {
                            bestCombinedChars = combined
                            bestPairStart = k
                        }
                    }
                    groups[bestPairStart].blocks.addAll(groups[bestPairStart + 1].blocks)
                    groups.removeAt(bestPairStart + 1)
                    merged = true
                    break
                }
            }
            idx = b + 1
        }
        if (!merged) break
    }

    // Step 3: Compute monotonic displayStartMs and displayEndMs without faking word timings.
    val n = groups.size
    val starts = LongArray(n)
    for (i in 0 until n) {
        val anchor = groups[i].anchorStart
        if (anchor != null) {
            starts[i] = if (i == 0) minOf(lineStartMs, anchor) else anchor
        }
    }

    fun distributeRunProportionally(
        firstIndex: Int,
        lastIndex: Int,
        fixedFirstStart: Boolean,
        leftMs: Long,
        rightMs: Long
    ) {
        val safeRight = maxOf(leftMs, rightMs)
        val count = lastIndex - firstIndex + 1
        if (count <= 0) return
        val weights = IntArray(count) { offset ->
            groups[firstIndex + offset].blocks.sumOf { it.text.trim().length }.coerceAtLeast(1)
        }
        val totalWeight = weights.sum().coerceAtLeast(1)
        val span = safeRight - leftMs
        var cumWeight = 0L
        for (offset in 0 until count) {
            val k = firstIndex + offset
            if (offset == 0 && fixedFirstStart) {
                starts[k] = leftMs
            } else {
                var target = leftMs + (span * cumWeight) / totalWeight
                if (offset > 0 && span >= count.toLong()) {
                    val minAllowed = starts[k - 1] + 1L
                    val maxAllowed = safeRight - (count - 1 - offset).toLong() - 1L
                    target = target.coerceIn(minAllowed, maxOf(minAllowed, maxAllowed))
                }
                starts[k] = target
            }
            cumWeight += weights[offset].toLong()
        }
    }

    var idx = 0
    while (idx < n) {
        if (groups[idx].anchorStart != null) {
            idx++
            continue
        }
        val a = idx
        var b = idx
        while (b + 1 < n && groups[b + 1].anchorStart == null) {
            b++
        }
        if (a == 0) {
            val tLeft = lineStartMs
            val tRight = if (b + 1 < n) maxOf(tLeft, starts[b + 1]) else maxOf(tLeft, safeEndMs)
            distributeRunProportionally(
                firstIndex = a,
                lastIndex = b,
                fixedFirstStart = true,
                leftMs = tLeft,
                rightMs = tRight
            )
        } else {
            val prevStart = starts[a - 1]
            val prevEnd = groups[a - 1].authoredEnd
            val tRight = if (b + 1 < n) starts[b + 1] else safeEndMs
            if (prevEnd != null && prevEnd > prevStart && prevEnd < tRight) {
                distributeRunProportionally(
                    firstIndex = a,
                    lastIndex = b,
                    fixedFirstStart = true,
                    leftMs = prevEnd,
                    rightMs = tRight
                )
            } else {
                distributeRunProportionally(
                    firstIndex = a - 1,
                    lastIndex = b,
                    fixedFirstStart = true,
                    leftMs = prevStart,
                    rightMs = maxOf(prevStart, tRight)
                )
            }
        }
        idx = b + 1
    }

    for (i in 1 until n) {
        if (starts[i] < starts[i - 1]) {
            starts[i] = starts[i - 1]
        }
    }

    return List(n) { i ->
        val start = starts[i]
        val end = if (i + 1 < n) starts[i + 1] else maxOf(safeEndMs, start + 1L)
        ScheduledBlockSegment(
            blocks = groups[i].blocks,
            displayStartMs = start,
            displayEndMs = end
        )
    }
}

private fun impliedPosterLayoutFit(
    blocks: List<PosterWordBlock>,
    boxes: List<PosterTypeBox>,
    sonnet: Boolean
): Float {
    if (blocks.isEmpty() || boxes.isEmpty()) return 1f
    if (blocks.size == 1) {
        return boxes[0].scale / (if (sonnet) 1.75f else 1.55f)
    }
    val hero = blocks.indices.maxBy { blocks[it].widthPx }
    val nonHero = boxes.indices.firstOrNull { it != hero } ?: 0
    return boxes[nonHero].scale / 0.80f
}

/**
 * Splits overly long collage lines into balanced phrase pages before [posterTypeLayout] shrinks
 * text below [minFit]. Preserves exact block order and keeps every [PosterWordBlock] intact.
 */
internal fun posterCollagePages(
    blocks: List<PosterWordBlock>,
    width: Float,
    height: Float,
    seed: Int,
    sonnet: Boolean,
    minFit: Float = 0.58f,
    lineStartMs: Long = 0L,
    lineEndMs: Long = 0L
): List<PosterCollagePage> {
    if (blocks.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    val singleBoxes = posterTypeLayout(blocks, width, height, seed, sonnet)
    val rawGroups: List<List<PosterWordBlock>>
    val precomputedPages: List<PosterCollagePage>?
    if (blocks.size <= 3 || impliedPosterLayoutFit(blocks, singleBoxes, sonnet) >= minFit) {
        rawGroups = listOf(blocks)
        precomputedPages = listOf(PosterCollagePage(blocks, singleBoxes, seed))
    } else {
        val totalWeight = blocks.sumOf { it.text.trim().length.coerceAtLeast(1) }
        val maxPages = minOf(4, (blocks.size / 2).coerceAtLeast(2))
        var bestGroups: List<List<PosterWordBlock>>? = null
        var bestPages: List<PosterCollagePage>? = null

        for (pageCount in 2..maxPages) {
            val groups = ArrayList<MutableList<PosterWordBlock>>(pageCount)
            var cursor = 0
            var consumedWeight = 0
            for (p in 0 until pageCount) {
                val remainingPages = pageCount - p
                val remainingBlocks = blocks.size - cursor
                if (remainingBlocks <= 0) break
                if (remainingPages == 1) {
                    groups += blocks.subList(cursor, blocks.size).toMutableList()
                    cursor = blocks.size
                    break
                }
                val targetWeight = ((totalWeight - consumedWeight).toFloat() / remainingPages).coerceAtLeast(2f)
                val chunk = mutableListOf<PosterWordBlock>()
                var chunkWeight = 0
                while (cursor < blocks.size - (remainingPages - 1)) {
                    val block = blocks[cursor]
                    val w = block.text.trim().length.coerceAtLeast(1)
                    if (chunk.isNotEmpty() && chunkWeight >= targetWeight) break
                    chunk += block
                    chunkWeight += w
                    consumedWeight += w
                    cursor++
                }
                if (chunk.isNotEmpty()) groups += chunk
            }
            if (groups.size > 1 && groups.last().sumOf { it.text.trim().length } < 3) {
                groups[groups.lastIndex - 1].addAll(groups.removeAt(groups.lastIndex))
            }
            val built = groups.mapIndexed { idx, chunk ->
                val chunkSeed = seed + idx * 31
                PosterCollagePage(
                    blocks = chunk,
                    boxes = posterTypeLayout(chunk, width, height, chunkSeed, sonnet),
                    seed = chunkSeed
                )
            }
            bestGroups = groups
            bestPages = built
            if (built.all { it.blocks.size <= 3 || impliedPosterLayoutFit(it.blocks, it.boxes, sonnet) >= minFit }) {
                break
            }
        }
        rawGroups = bestGroups ?: listOf(blocks)
        precomputedPages = bestPages ?: listOf(PosterCollagePage(blocks, singleBoxes, seed))
    }

    val hasExplicitBounds = lineStartMs != 0L || lineEndMs != 0L
    val effectiveStartMs: Long
    val effectiveEndMs: Long
    if (hasExplicitBounds) {
        effectiveStartMs = lineStartMs
        effectiveEndMs = lineEndMs
    } else {
        effectiveStartMs = blocks.firstNotNullOfOrNull { it.firstStartMs } ?: 0L
        effectiveEndMs = blocks.mapNotNull { it.lastEndMs }.maxOrNull()
            ?: (effectiveStartMs + rawGroups.size * 2000L)
    }

    val scheduled = schedulePosterBlockSegments(
        rawGroups = rawGroups,
        lineStartMs = effectiveStartMs,
        lineEndMs = effectiveEndMs
    )
    val unmerged = scheduled.size == rawGroups.size &&
        scheduled.indices.all { i -> scheduled[i].blocks.size == rawGroups[i].size }
    return if (unmerged && precomputedPages != null && precomputedPages.size == scheduled.size) {
        scheduled.mapIndexed { idx, seg ->
            precomputedPages[idx].copy(
                displayStartMs = seg.displayStartMs,
                displayEndMs = seg.displayEndMs
            )
        }
    } else {
        scheduled.mapIndexed { idx, seg ->
            val chunkSeed = seed + idx * 31
            PosterCollagePage(
                blocks = seg.blocks,
                boxes = posterTypeLayout(seg.blocks, width, height, chunkSeed, sonnet),
                seed = chunkSeed,
                displayStartMs = seg.displayStartMs,
                displayEndMs = seg.displayEndMs
            )
        }
    }
}

internal fun prepareColorFieldShots(
    blocks: List<PosterWordBlock>,
    width: Float,
    height: Float,
    seed: Int,
    lineStartMs: Long,
    lineEndMs: Long
): List<PreparedColorFieldShot> {
    PosterRenderCounters.colorFieldShotBuildCalls++
    if (blocks.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    val random = Random(seed)
    val minChars = 4
    val rawGroups = mutableListOf<MutableList<PosterWordBlock>>()
    var index = 0
    while (index < blocks.size) {
        var end = minOf(blocks.size, index + 2 + random.nextInt(3))
        while (end < blocks.size && end - index < 8 &&
            (index until end).sumOf { blocks[it].text.trim().length } < minChars
        ) {
            end++
        }
        rawGroups += blocks.subList(index, end).toMutableList()
        index = end
    }
    if (rawGroups.size > 1 && rawGroups.last().sumOf { it.text.trim().length } < minChars) {
        rawGroups[rawGroups.lastIndex - 1].addAll(rawGroups.removeAt(rawGroups.lastIndex))
    }
    val scheduled = schedulePosterBlockSegments(
        rawGroups = rawGroups,
        lineStartMs = lineStartMs,
        lineEndMs = lineEndMs
    )
    var blockStartIndex = 0
    return scheduled.map { seg ->
        val shotSeed = seed * 31 + blockStartIndex
        blockStartIndex += seg.blocks.size
        PreparedColorFieldShot(
            blocks = seg.blocks,
            boxes = posterTypeLayout(seg.blocks, width, height, shotSeed, sonnet = false),
            seed = shotSeed,
            displayStartMs = seg.displayStartMs,
            displayEndMs = seg.displayEndMs
        )
    }
}

internal fun selectCollagePage(pages: List<PosterCollagePage>, positionMs: Long): PosterCollagePage {
    if (pages.isEmpty()) return PosterCollagePage(emptyList(), emptyList(), 0)
    var activeIdx = 0
    for (i in 1 until pages.size) {
        if (pages[i].displayStartMs <= positionMs) activeIdx = i else break
    }
    return pages[activeIdx]
}

internal fun selectColorFieldShot(shots: List<PreparedColorFieldShot>, positionMs: Long): PreparedColorFieldShot? {
    if (shots.isEmpty()) return null
    var activeIdx = 0
    for (i in 1 until shots.size) {
        if (shots[i].displayStartMs <= positionMs) activeIdx = i else break
    }
    return shots[activeIdx]
}

internal data class PosterGlowEchoPose(val x: Float, val y: Float, val rotation: Float,
    val scale: Float, val alpha: Float, val spread: Float)

/** Decorative word echoes travel through the light field and disappear; the sung line stays readable. */
internal fun posterGlowEchoPose(birthMs: Long, positionMs: Long, seed: Int): PosterGlowEchoPose {
    val age = (positionMs - birthMs) / 1000f
    if (age < 0f || age >= 7f) return PosterGlowEchoPose(0.5f, 0f, 0f, 1f, 0f, 0f)
    fun fraction(salt: Int): Float {
        var mixed = seed xor salt
        mixed = (mixed xor (mixed ushr 16)) * 0x45d9f3b
        mixed = mixed xor (mixed ushr 16)
        return (mixed.toLong() and 0xffff).toFloat() / 65535f
    }
    fun ease(value: Float): Float { val v = value.coerceIn(0f, 1f); return v * v * (3f - 2f * v) }
    val seconds = positionMs / 1000f
    val swing = sin(seconds * 0.19f) * 0.28f
    val distance = 0.08f + age * (0.065f + fraction(71) * 0.030f)
    val across = (fraction(113) - 0.5f) * (0.28f + distance * 0.50f)
    val alpha = ease(age / 0.9f) * (1f - ease((age - 4.5f) / 2.5f))
    return PosterGlowEchoPose(0.5f + sin(swing) * distance + cos(swing) * across,
        0.06f + cos(swing) * distance - sin(swing) * across,
        (fraction(157) - 0.5f) * 24f + (fraction(191) - 0.5f) * age * 2f,
        1.10f + fraction(223) * 0.70f, alpha * 0.13f, age * age * 0.008f)
}
