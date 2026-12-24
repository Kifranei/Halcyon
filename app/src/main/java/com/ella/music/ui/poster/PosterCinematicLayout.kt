package com.ella.music.ui.poster

import com.ella.music.data.lyrics.display.extractCompleteTimedPartsOrEmpty
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.primaryEndMs
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.*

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
    val seed: Int
)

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
    minFit: Float = 0.58f
): List<PosterCollagePage> {
    if (blocks.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    val singleBoxes = posterTypeLayout(blocks, width, height, seed, sonnet)
    if (blocks.size <= 3 || impliedPosterLayoutFit(blocks, singleBoxes, sonnet) >= minFit) {
        return listOf(PosterCollagePage(blocks, singleBoxes, seed))
    }

    val totalWeight = blocks.sumOf { it.text.trim().length.coerceAtLeast(1) }
    val maxPages = minOf(4, (blocks.size / 2).coerceAtLeast(2))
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
        bestPages = built
        if (built.all { it.blocks.size <= 3 || impliedPosterLayoutFit(it.blocks, it.boxes, sonnet) >= minFit }) {
            return built
        }
    }

    return bestPages ?: listOf(PosterCollagePage(blocks, singleBoxes, seed))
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
