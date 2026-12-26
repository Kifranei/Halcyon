package com.ella.music.ui.poster.lyric.core

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class PosterTypeLayoutItem(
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

private fun posterTypeLayout(
    items: List<PosterTypeLayoutItem>,
    width: Float,
    height: Float,
    seed: Int,
    sonnet: Boolean
): List<PosterTypeBox> {
    if (items.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    val variant = Math.floorMod(seed, if (sonnet) 5 else 4)
    val hero = items.indices.maxBy { items[it].width }
    val fontHeight = items.maxOfOrNull { it.bodyHeight }?.coerceAtLeast(1f) ?: 1f

    fun place(fit: Float): List<PosterTypeBox> {
        val scales = items.indices.map { (if (it == hero) if (sonnet) 1.75f else 1.55f else 0.80f) * fit }
        val limit = width * 0.84f
        val gap = fontHeight * 0.14f * fit
        val rows = mutableListOf<MutableList<Int>>()
        var used = 0f
        items.indices.forEach { i ->
            val advance = items[i].width * scales[i]
            if (rows.isEmpty() || (used + advance + gap > limit && rows.last().isNotEmpty())) {
                rows += mutableListOf<Int>()
                used = 0f
            }
            rows.last() += i
            used += advance + gap
        }
        val rowHeights = rows.map { row ->
            row.maxOf { i -> items[i].totalHeight * scales[i] }
        }
        val totalHeight = rowHeights.sum() + gap * (rows.size - 1)
        var top = -totalHeight / 2f
        val placed = arrayOfNulls<PosterTypeBox>(items.size)
        rows.forEachIndexed { r, row ->
            val advances = row.map { i -> items[i].width * scales[i] }
            val rowWidth = advances.sum() + gap * (row.size - 1)
            var left = -rowWidth / 2f
            row.forEachIndexed { c, i ->
                val advance = advances[c]
                val rotation = when {
                    sonnet && variant == 2 -> -10f
                    sonnet && variant == 3 -> if (i == hero) -7f else 7f
                    !sonnet && variant == 2 -> -8f
                    else -> 0f
                }
                val item = items[i]
                val scale = scales[i]
                placed[i] = PosterTypeBox(
                    x = left + advance / 2f,
                    y = top + rowHeights[r] / 2f,
                    width = advance,
                    height = item.totalHeight * scale,
                    scale = scale,
                    rotation = rotation,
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
                val halfW = (abs(cos(angle)) * box.width + abs(sin(angle)) * box.height) / 2f
                val halfH = (abs(sin(angle)) * box.width + abs(cos(angle)) * box.height) / 2f
                abs(box.x) + halfW <= width * 0.48f && abs(box.y) + halfH <= height * 0.45f
            }
        ) {
            return boxes
        }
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

private enum class GroupKind {
    ANCHORED,
    TIED_MEMBER,
    UNTIMED_STATIC
}

private data class MutableScheduledGroup(
    val blocks: MutableList<PosterWordBlock>,
    var kind: GroupKind,
    var anchorStart: Long?,
    var authoredEnd: Long?
)

private fun maxNullable(a: Long?, b: Long?): Long? = when {
    a == null -> b
    b == null -> a
    else -> maxOf(a, b)
}

/**
 * Schedules block groups monotonically over `[lineStartMs, lineEndMs]`, assigning proportional
 * display windows to tied-start runs and untimed static gaps.
 */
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

    // Step 2: Explicitly classify each group as ANCHORED, TIED_MEMBER, or UNTIMED_STATIC.
    var lastAnchorIdx = -1
    var lastAnchorStart = Long.MIN_VALUE
    val groups = ArrayList<MutableScheduledGroup>(step1Groups.size)
    for (group in step1Groups) {
        val rawStart = group.mapNotNull { it.firstStartMs }.minOrNull()
        val rawEnd = group.mapNotNull { it.lastEndMs }.maxOrNull()
        when {
            rawStart == null -> {
                groups += MutableScheduledGroup(
                    blocks = group.toMutableList(),
                    kind = GroupKind.UNTIMED_STATIC,
                    anchorStart = null,
                    authoredEnd = null
                )
            }
            lastAnchorIdx < 0 || rawStart > lastAnchorStart -> {
                lastAnchorIdx = groups.size
                lastAnchorStart = rawStart
                groups += MutableScheduledGroup(
                    blocks = group.toMutableList(),
                    kind = GroupKind.ANCHORED,
                    anchorStart = rawStart,
                    authoredEnd = rawEnd?.coerceAtLeast(rawStart)
                )
            }
            else -> {
                for (back in (groups.size - 1) downTo (lastAnchorIdx + 1)) {
                    if (groups[back].kind == GroupKind.UNTIMED_STATIC) {
                        groups[back].kind = GroupKind.TIED_MEMBER
                        groups[back].anchorStart = lastAnchorStart
                        groups[back].authoredEnd = null
                    }
                }
                groups += MutableScheduledGroup(
                    blocks = group.toMutableList(),
                    kind = GroupKind.TIED_MEMBER,
                    anchorStart = rawStart,
                    authoredEnd = rawEnd?.coerceAtLeast(rawStart)
                )
            }
        }
    }

    fun visibleCharCount(group: MutableScheduledGroup): Int =
        group.blocks.sumOf { it.text.trim().length }

    fun mergeSmallestAdjacentPair(from: Int, to: Int) {
        var bestPairStart = from
        var bestCombinedChars = Int.MAX_VALUE
        for (k in from until to) {
            val combined = visibleCharCount(groups[k]) + visibleCharCount(groups[k + 1])
            if (combined < bestCombinedChars) {
                bestCombinedChars = combined
                bestPairStart = k
            }
        }
        val survivor = groups[bestPairStart]
        val absorbed = groups[bestPairStart + 1]
        survivor.blocks.addAll(absorbed.blocks)
        survivor.authoredEnd = maxNullable(survivor.authoredEnd, absorbed.authoredEnd)
        groups.removeAt(bestPairStart + 1)
    }

    fun findTiedLeader(memberIdx: Int): Int {
        var leader = memberIdx
        while (leader > 0 && groups[leader].kind == GroupKind.TIED_MEMBER) {
            leader--
        }
        return leader
    }

    fun tiedRunBounds(leaderIdx: Int): Triple<Int, Long, Long> {
        var tiedEnd = leaderIdx
        while (tiedEnd + 1 < groups.size && groups[tiedEnd + 1].kind == GroupKind.TIED_MEMBER) {
            tiedEnd++
        }
        val rawLeaderStart = groups[leaderIdx].anchorStart ?: lineStartMs
        val maxAuthoredEnd = (leaderIdx..tiedEnd).mapNotNull { groups[it].authoredEnd }.maxOrNull() ?: rawLeaderStart
        val nextAnchorStart = ((tiedEnd + 1) until groups.size)
            .firstOrNull { groups[it].kind == GroupKind.ANCHORED }
            ?.let { groups[it].anchorStart } ?: safeEndMs
        val tiedRunEnd = minOf(maxAuthoredEnd, nextAnchorStart).coerceAtLeast(rawLeaderStart)
        return Triple(tiedEnd, rawLeaderStart, tiedRunEnd)
    }

    // Merge overcrowded TIED_MEMBER runs and overcrowded / zero-budget UNTIMED_STATIC runs.
    while (groups.size > 1) {
        var merged = false
        var idx = 0
        while (idx < groups.size) {
            when (groups[idx].kind) {
                GroupKind.ANCHORED -> {
                    val (tiedEnd, rawLeaderStart, tiedRunEnd) = tiedRunBounds(idx)
                    val count = tiedEnd - idx + 1
                    if (count > 1 && (tiedRunEnd - rawLeaderStart) < count * 120L) {
                        if (tiedRunEnd <= rawLeaderStart) {
                            val survivor = groups[idx]
                            val absorbed = groups[idx + 1]
                            survivor.blocks.addAll(absorbed.blocks)
                            survivor.authoredEnd = maxNullable(survivor.authoredEnd, absorbed.authoredEnd)
                            groups.removeAt(idx + 1)
                        } else {
                            mergeSmallestAdjacentPair(idx, tiedEnd)
                        }
                        merged = true
                        break
                    }
                    idx = tiedEnd + 1
                }
                GroupKind.TIED_MEMBER -> {
                    // Should always be consumed via its ANCHORED leader, advance safely.
                    idx++
                }
                GroupKind.UNTIMED_STATIC -> {
                    val a = idx
                    var b = idx
                    while (b + 1 < groups.size && groups[b + 1].kind == GroupKind.UNTIMED_STATIC) {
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
                        if (prev.kind == GroupKind.TIED_MEMBER) {
                            val leaderIdx = findTiedLeader(a - 1)
                            val (_, rawLeaderStart, prevTiedEnd) = tiedRunBounds(leaderIdx)
                            if (prevTiedEnd > rawLeaderStart && prevTiedEnd < tRight) {
                                tLeft = prevTiedEnd
                                effectiveGroupCount = runCount
                            } else {
                                tLeft = rawLeaderStart
                                effectiveGroupCount = (a - leaderIdx) + runCount
                            }
                        } else {
                            val prevAnchor = prev.anchorStart ?: lineStartMs
                            val prevStart = if (a - 1 == 0) minOf(lineStartMs, prevAnchor) else prevAnchor
                            val prevEnd = prev.authoredEnd
                            if (prevEnd != null && prevEnd > prevStart && prevEnd < tRight) {
                                tLeft = prevEnd
                                effectiveGroupCount = runCount
                            } else {
                                tLeft = prevStart
                                effectiveGroupCount = runCount + 1
                            }
                        }
                    }

                    if ((tRight - tLeft) < effectiveGroupCount * 120L) {
                        if (tRight <= tLeft) {
                            if (a > 0) {
                                val survivor = groups[a - 1]
                                val absorbed = groups[a]
                                survivor.blocks.addAll(absorbed.blocks)
                                survivor.authoredEnd = maxNullable(survivor.authoredEnd, absorbed.authoredEnd)
                                groups.removeAt(a)
                            } else {
                                val survivor = groups[a]
                                val next = groups[a + 1]
                                survivor.blocks.addAll(next.blocks)
                                survivor.kind = next.kind
                                survivor.anchorStart = next.anchorStart
                                survivor.authoredEnd = next.authoredEnd
                                groups.removeAt(a + 1)
                            }
                            merged = true
                            break
                        } else if (a < b) {
                            mergeSmallestAdjacentPair(a, b)
                            merged = true
                            break
                        }
                    }
                    idx = b + 1
                }
            }
        }
        if (!merged) break
    }

    // Step 3: Compute monotonic displayStartMs and displayEndMs.
    val n = groups.size
    val starts = LongArray(n)
    val tiedEndByIndex = LongArray(n) { Long.MIN_VALUE }

    fun distributeRunProportionally(
        firstIndex: Int,
        lastIndex: Int,
        leftMs: Long,
        rightMs: Long
    ) {
        val safeRight = maxOf(leftMs, rightMs)
        val count = lastIndex - firstIndex + 1
        val weights = IntArray(count) { offset ->
            visibleCharCount(groups[firstIndex + offset]).coerceAtLeast(1)
        }
        val totalWeight = weights.sum()
        val span = safeRight - leftMs
        var cumWeight = 0L
        for (offset in 0 until count) {
            val k = firstIndex + offset
            if (offset == 0) {
                starts[k] = leftMs
            } else {
                var target = leftMs + (span * cumWeight) / totalWeight
                if (span >= count.toLong()) {
                    val minAllowed = starts[k - 1] + 1L
                    val maxAllowed = safeRight - (count - 1 - offset).toLong() - 1L
                    target = target.coerceIn(minAllowed, maxOf(minAllowed, maxAllowed))
                }
                starts[k] = target
            }
            cumWeight += weights[offset].toLong()
        }
    }

    // Pass A: Place ANCHORED and TIED_MEMBER runs.
    var i = 0
    while (i < n) {
        when (groups[i].kind) {
            GroupKind.ANCHORED -> {
                val (tiedEnd, rawLeaderStart, tiedRunEnd) = tiedRunBounds(i)
                if (tiedEnd == i) {
                    starts[i] = if (i == 0) minOf(lineStartMs, rawLeaderStart) else rawLeaderStart
                } else {
                    distributeRunProportionally(
                        firstIndex = i,
                        lastIndex = tiedEnd,
                        leftMs = rawLeaderStart,
                        rightMs = tiedRunEnd
                    )
                    if (i == 0 && lineStartMs < rawLeaderStart) {
                        starts[0] = lineStartMs
                    }
                    tiedEndByIndex[tiedEnd] = tiedRunEnd
                }
                i = tiedEnd + 1
            }
            GroupKind.TIED_MEMBER, GroupKind.UNTIMED_STATIC -> i++
        }
    }

    // Pass B: Place UNTIMED_STATIC runs.
    var idx = 0
    while (idx < n) {
        if (groups[idx].kind != GroupKind.UNTIMED_STATIC) {
            idx++
            continue
        }
        val a = idx
        var b = idx
        while (b + 1 < n && groups[b + 1].kind == GroupKind.UNTIMED_STATIC) {
            b++
        }
        if (a == 0) {
            val tLeft = lineStartMs
            val tRight = if (b + 1 < n) starts[b + 1] else safeEndMs
            distributeRunProportionally(
                firstIndex = a,
                lastIndex = b,
                leftMs = tLeft,
                rightMs = tRight
            )
        } else {
            val prev = groups[a - 1]
            val tRight = if (b + 1 < n) starts[b + 1] else safeEndMs
            if (prev.kind == GroupKind.TIED_MEMBER) {
                val prevTiedEnd = tiedEndByIndex[a - 1]
                val leftBound = if (prevTiedEnd > starts[a - 1] && prevTiedEnd < tRight) {
                    prevTiedEnd
                } else {
                    minOf(tRight, maxOf(starts[a - 1], prevTiedEnd))
                }
                distributeRunProportionally(
                    firstIndex = a,
                    lastIndex = b,
                    leftMs = leftBound,
                    rightMs = tRight
                )
            } else {
                val prevStart = starts[a - 1]
                val prevEnd = prev.authoredEnd
                if (prevEnd != null && prevEnd > prevStart && prevEnd < tRight) {
                    distributeRunProportionally(
                        firstIndex = a,
                        lastIndex = b,
                        leftMs = prevEnd,
                        rightMs = tRight
                    )
                } else {
                    distributeRunProportionally(
                        firstIndex = a - 1,
                        lastIndex = b,
                        leftMs = prevStart,
                        rightMs = tRight
                    )
                }
            }
        }
        idx = b + 1
    }

    // Pass C: Guarantee non-decreasing starts.
    for (k in 1 until n) {
        if (starts[k] < starts[k - 1]) {
            starts[k] = starts[k - 1]
        }
    }

    return List(n) { k ->
        val start = starts[k]
        val end = if (k + 1 < n) starts[k + 1] else maxOf(safeEndMs, start + 1L)
        ScheduledBlockSegment(
            blocks = groups[k].blocks,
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
    val precomputedPages: List<PosterCollagePage>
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
    return if (unmerged) {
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

internal fun posterCollageCameraBias(
    page: PosterCollagePage,
    positionMs: Long,
    maxBiasX: Float,
    maxBiasY: Float
): Offset {
    if (page.blocks.size <= 3 || page.boxes.isEmpty()) return Offset.Zero
    var activeIdx = page.blocks.indexOfFirst { block ->
        val s = block.firstStartMs ?: return@indexOfFirst false
        val e = block.lastEndMs ?: s
        positionMs in s..e
    }
    if (activeIdx < 0) {
        activeIdx = page.blocks.indexOfLast { block ->
            val s = block.firstStartMs ?: Long.MAX_VALUE
            s <= positionMs
        }.coerceAtLeast(0)
    }
    val box = page.boxes.getOrNull(activeIdx) ?: return Offset.Zero
    return Offset(
        x = (-box.x * 0.14f).coerceIn(-maxBiasX, maxBiasX),
        y = (-box.y * 0.10f).coerceIn(-maxBiasY, maxBiasY)
    )
}

internal data class PosterGlowEchoPose(
    val x: Float,
    val y: Float,
    val rotation: Float,
    val scale: Float,
    val alpha: Float,
    val spread: Float
)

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
    val seconds = positionMs / 1000f
    val swing = sin(seconds * 0.19f) * 0.28f
    val distance = 0.08f + age * (0.065f + fraction(71) * 0.030f)
    val across = (fraction(113) - 0.5f) * (0.28f + distance * 0.50f)
    val alpha = smoothStep(age / 0.9f) * (1f - smoothStep((age - 4.5f) / 2.5f))
    return PosterGlowEchoPose(
        x = 0.5f + sin(swing) * distance + cos(swing) * across,
        y = 0.06f + cos(swing) * distance - sin(swing) * across,
        rotation = (fraction(157) - 0.5f) * 24f + (fraction(191) - 0.5f) * age * 2f,
        scale = 1.10f + fraction(223) * 0.70f,
        alpha = alpha * 0.13f,
        spread = age * age * 0.008f
    )
}
