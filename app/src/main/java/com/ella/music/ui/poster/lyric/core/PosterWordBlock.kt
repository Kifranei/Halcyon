package com.ella.music.ui.poster.lyric.core

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.ella.music.data.lyrics.display.visibleSingableGraphemeCount
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.PreparedAnnotationRun
import com.ella.music.ui.player.PreparedBodySegment
import com.ella.music.ui.player.PreparedPronunciation
import com.ella.music.ui.player.PreparedVocalRenderModel
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.prepareVocalForRender
import java.text.Bidi
import java.text.BreakIterator
import java.util.Locale

internal val POSTER_DST_IN_XFERMODE = PorterDuffXfermode(PorterDuff.Mode.DST_IN)

internal data class PosterTimedTextRun(
    val text: String,
    val timing: SegmentTiming,
    val leftOffsetPx: Float,
    val widthPx: Float
)

internal data class PosterAnnotationTrack(
    val runs: List<PosterTimedTextRun>,
    val totalWidthPx: Float,
    val heightPx: Float,
    val textSizePx: Float,
    val ascentPx: Float,
    val descentPx: Float
)

internal data class PosterWordBlock(
    val text: String,
    val isWhitespace: Boolean,
    val isRtl: Boolean,
    val widthPx: Float,
    val bodyWidthPx: Float,
    val bodyOffsetX: Float,
    val bodyTextSizePx: Float,
    val bodyHeightPx: Float,
    val bodyAscentPx: Float,
    val bodyDescentPx: Float,
    val topAnnotationHeightPx: Float,
    val bottomAnnotationHeightPx: Float,
    val totalHeightPx: Float,
    val annotationGapPx: Float,
    val pronunciationBelow: Boolean,
    val bodyRuns: List<PosterTimedTextRun>,
    val rubyTrack: PosterAnnotationTrack?,
    val inlinePronTrack: PosterAnnotationTrack?
) {
    /** Body baseline relative to the block's geometric vertical center (for collage boxes). */
    val collageBaselineOffsetPx: Float
        get() = -totalHeightPx / 2f + topAnnotationHeightPx - bodyAscentPx

    /** Earliest start timestamp among timed body runs, or null if static. */
    val firstStartMs: Long?
        get() = bodyRuns.mapNotNull { (it.timing as? SegmentTiming.Timed)?.startMs }.minOrNull()

    /** Latest end timestamp among timed body runs, or null if static. */
    val lastEndMs: Long?
        get() = bodyRuns.mapNotNull { (it.timing as? SegmentTiming.Timed)?.endMs }.maxOrNull()
}

internal data class PosterSeparatePronunciation(
    val text: String,
    val runs: List<PosterTimedTextRun>,
    val totalWidthPx: Float,
    val textSizePx: Float,
    val heightPx: Float,
    val ascentPx: Float,
    val descentPx: Float,
    val followBodyProgress: Boolean,
    val isRtl: Boolean,
    val readingTimeline: PosterReadingTimeline? = null
)

internal data class PosterWordLine(
    val source: LyricLine,
    val prepared: PreparedVocalRenderModel,
    val grouping: PosterWordGrouping,
    val blocks: List<PosterWordBlock>,
    val blockOffsetsX: FloatArray,
    val totalWidthPx: Float,
    val bodyHeightPx: Float,
    val bodyAscentPx: Float,
    val bodyDescentPx: Float,
    val maxTopAnnotationHeightPx: Float,
    val maxBottomAnnotationHeightPx: Float,
    val separatePronunciation: PosterSeparatePronunciation?,
    val readingTimeline: PosterReadingTimeline
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PosterWordLine) return false
        return source == other.source &&
            prepared == other.prepared &&
            grouping == other.grouping &&
            blocks == other.blocks &&
            blockOffsetsX.contentEquals(other.blockOffsetsX) &&
            totalWidthPx == other.totalWidthPx &&
            separatePronunciation == other.separatePronunciation &&
            readingTimeline == other.readingTimeline
    }

    override fun hashCode(): Int {
        var result = source.hashCode()
        result = 31 * result + prepared.hashCode()
        result = 31 * result + grouping.hashCode()
        result = 31 * result + blocks.hashCode()
        result = 31 * result + blockOffsetsX.contentHashCode()
        result = 31 * result + totalWidthPx.hashCode()
        result = 31 * result + (separatePronunciation?.hashCode() ?: 0)
        result = 31 * result + readingTimeline.hashCode()
        return result
    }
}

internal data class PosterFittedText(
    val text: String,
    val scale: Float,
    val widthPx: Float
)

/**
 * Bounded LRU cache for measured [PosterWordLine] instances keyed by scene-provided layout keys.
 */
internal class PosterWordLineCache(private val maxEntries: Int = 32) {
    private val capacity = maxEntries.coerceAtLeast(1)
    private val entries = object : LinkedHashMap<Any, PosterWordLine>(capacity + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, PosterWordLine>?): Boolean =
            size > capacity
    }

    fun getOrBuild(key: Any, builder: () -> PosterWordLine): PosterWordLine {
        synchronized(entries) {
            entries[key]?.let { return it }
        }
        val built = builder()
        synchronized(entries) {
            entries[key] = built
        }
        return built
    }

    fun clear() {
        synchronized(entries) {
            entries.clear()
        }
    }
}

internal fun prepareVocalForRender(
    line: LyricLine,
    nextLine: LyricLine?,
    config: VocalRenderConfig
): PreparedVocalRenderModel {
    val resolvedEnd = line.primaryEndMs(nextLine)
    val effectiveLine = if (resolvedEnd == line.endMs) line else line.copy(endMs = resolvedEnd)
    return prepareVocalForRender(effectiveLine, config)
}

internal fun buildPosterWordLine(
    line: LyricLine,
    nextLine: LyricLine? = null,
    paint: Paint,
    config: VocalRenderConfig = VocalRenderConfig(),
    grouping: PosterWordGrouping = PosterWordGrouping.FLOW,
    pronunciationBelow: Boolean = false,
    annotationScale: Float = 0.27f,
    separatePronScale: Float = 0.36f
): PosterWordLine {
    val prepared = prepareVocalForRender(line, nextLine, config)
    return buildPosterWordLine(
        source = line,
        prepared = prepared,
        paint = paint,
        grouping = grouping,
        pronunciationBelow = pronunciationBelow,
        annotationScale = annotationScale,
        separatePronScale = separatePronScale
    )
}

internal fun buildPosterWordLine(
    source: LyricLine,
    prepared: PreparedVocalRenderModel,
    paint: Paint,
    grouping: PosterWordGrouping = PosterWordGrouping.FLOW,
    pronunciationBelow: Boolean = false,
    annotationScale: Float = 0.27f,
    separatePronScale: Float = 0.36f
): PosterWordLine {
    PosterCoreCounters.wordLineBuildCalls++
    val bodySize = paint.textSize.coerceAtLeast(1f)
    val measurePaint = Paint(paint)
    val bodyMetrics = measurePaint.fontMetrics
    val bodyAscent = bodyMetrics.ascent
    val bodyDescent = bodyMetrics.descent
    val bodyHeight = (bodyDescent - bodyAscent).coerceAtLeast(1f)
    val annGap = bodySize * 0.06f

    val annSize = (bodySize * annotationScale).coerceAtLeast(1f)
    measurePaint.textSize = annSize
    val annMetrics = measurePaint.fontMetrics
    val annAscent = annMetrics.ascent
    val annDescent = annMetrics.descent
    val annHeight = (annDescent - annAscent).coerceAtLeast(1f)

    val rawSlices = buildIntermediateSlices(prepared.segments)
    val mergedSlices = mergeLatinWordSlices(rawSlices)
    val filteredSlices = if (grouping == PosterWordGrouping.COLLAGE) {
        mergedSlices.filterNot { it.isWhitespace }
    } else {
        mergedSlices
    }

    val blocks = filteredSlices.map { slice ->
        measurePaint.textSize = bodySize
        val bodyWidth = measurePaint.measureText(slice.text)
        val bodyRuns = if (slice.isWhitespace) {
            listOf(
                PosterTimedTextRun(
                    text = slice.text,
                    timing = SegmentTiming.Static,
                    leftOffsetPx = 0f,
                    widthPx = bodyWidth
                )
            )
        } else {
            var charCursor = 0
            var prevEdge = 0f
            slice.runs.map { subRun ->
                charCursor += subRun.text.length
                val nextEdge = if (charCursor >= slice.text.length) {
                    bodyWidth
                } else {
                    measurePaint.measureText(slice.text, 0, charCursor)
                }
                val run = PosterTimedTextRun(
                    text = subRun.text,
                    timing = subRun.timing,
                    leftOffsetPx = prevEdge,
                    widthPx = (nextEdge - prevEdge).coerceAtLeast(0f)
                )
                prevEdge = nextEdge
                run
            }
        }

        measurePaint.textSize = annSize
        val rubyTrack = buildAnnotationTrack(
            runs = slice.rubyRuns,
            paint = measurePaint,
            textSizePx = annSize,
            ascentPx = annAscent,
            descentPx = annDescent,
            heightPx = annHeight
        )
        val inlinePronTrack = buildAnnotationTrack(
            runs = slice.inlinePronRuns,
            paint = measurePaint,
            textSizePx = annSize,
            ascentPx = annAscent,
            descentPx = annDescent,
            heightPx = annHeight
        )

        val blockWidth = if (slice.isWhitespace) {
            bodyWidth
        } else {
            maxOf(
                bodyWidth,
                rubyTrack?.totalWidthPx ?: 0f,
                inlinePronTrack?.totalWidthPx ?: 0f
            )
        }
        val bodyOffsetX = ((blockWidth - bodyWidth) / 2f).coerceAtLeast(0f)

        val rubySlot = if (rubyTrack != null) rubyTrack.heightPx + annGap else 0f
        val pronSlot = if (inlinePronTrack != null) inlinePronTrack.heightPx + annGap else 0f
        val topAnnHeight = rubySlot + if (!pronunciationBelow) pronSlot else 0f
        val bottomAnnHeight = if (pronunciationBelow) pronSlot else 0f
        val totalHeight = topAnnHeight + bodyHeight + bottomAnnHeight

        PosterWordBlock(
            text = slice.text,
            isWhitespace = slice.isWhitespace,
            isRtl = !slice.isWhitespace && hasRtlCharacters(slice.text),
            widthPx = blockWidth,
            bodyWidthPx = bodyWidth,
            bodyOffsetX = bodyOffsetX,
            bodyTextSizePx = bodySize,
            bodyHeightPx = bodyHeight,
            bodyAscentPx = bodyAscent,
            bodyDescentPx = bodyDescent,
            topAnnotationHeightPx = topAnnHeight,
            bottomAnnotationHeightPx = bottomAnnHeight,
            totalHeightPx = totalHeight,
            annotationGapPx = annGap,
            pronunciationBelow = pronunciationBelow,
            bodyRuns = bodyRuns,
            rubyTrack = rubyTrack,
            inlinePronTrack = inlinePronTrack
        )
    }

    val offsets = FloatArray(blocks.size)
    var xCursor = 0f
    blocks.forEachIndexed { index, block ->
        offsets[index] = xCursor
        xCursor += block.widthPx
    }

    val separatePron = buildSeparatePronunciation(
        pron = prepared.pronunciation,
        paint = measurePaint,
        textSizePx = (bodySize * separatePronScale).coerceAtLeast(1f),
        lineStartMs = prepared.timeMs,
        lineEndMs = prepared.endMs
    )

    val spanEntries = buildList {
        blocks.forEachIndexed { idx, block ->
            val blockOffset = offsets[idx] + block.bodyOffsetX
            for (run in block.bodyRuns) {
                val timed = run.timing as? SegmentTiming.Timed ?: continue
                add(
                    ReadingSpanEntry(
                        leftPx = blockOffset + run.leftOffsetPx,
                        widthPx = run.widthPx,
                        charWeight = run.text.visibleSingableGraphemeCount().coerceAtLeast(1),
                        startMs = timed.startMs,
                        endMs = timed.endMs
                    )
                )
            }
        }
    }
    val totalCharWeight = spanEntries.sumOf { it.charWeight }.coerceAtLeast(1)
    val readingTimeline = buildPosterReadingTimeline(
        entries = spanEntries,
        lineStartMs = prepared.timeMs,
        lineEndMs = prepared.endMs,
        totalWidthPx = xCursor,
        totalCharWeight = totalCharWeight
    )

    return PosterWordLine(
        source = source,
        prepared = prepared,
        grouping = grouping,
        blocks = blocks,
        blockOffsetsX = offsets,
        totalWidthPx = xCursor,
        bodyHeightPx = bodyHeight,
        bodyAscentPx = bodyAscent,
        bodyDescentPx = bodyDescent,
        maxTopAnnotationHeightPx = blocks.maxOfOrNull { it.topAnnotationHeightPx } ?: 0f,
        maxBottomAnnotationHeightPx = blocks.maxOfOrNull { it.bottomAnnotationHeightPx } ?: 0f,
        separatePronunciation = separatePron,
        readingTimeline = readingTimeline
    )
}

private data class SubSlice(
    val text: String,
    val timing: SegmentTiming
)

private data class IntermediateSlice(
    val text: String,
    val isWhitespace: Boolean,
    val isMergeableLatin: Boolean,
    val runs: List<SubSlice>,
    val rubyRuns: List<PreparedAnnotationRun>,
    val inlinePronRuns: List<PreparedAnnotationRun>
)

private fun buildIntermediateSlices(segments: List<PreparedBodySegment>): List<IntermediateSlice> {
    val result = mutableListOf<IntermediateSlice>()
    for (seg in segments) {
        val cleanText = seg.text.trimEnd('\r', '\n')
        if (cleanText.isEmpty()) continue
        val hasAnnotations = seg.rubyRuns.isNotEmpty() || seg.inlinePronRuns.isNotEmpty()
        if (hasAnnotations) {
            var lead = 0
            while (lead < cleanText.length && cleanText[lead].isWhitespace()) lead++
            var trail = cleanText.length
            while (trail > lead && cleanText[trail - 1].isWhitespace()) trail--
            if (lead > 0) {
                val ws = cleanText.substring(0, lead)
                result += IntermediateSlice(
                    text = ws,
                    isWhitespace = true,
                    isMergeableLatin = false,
                    runs = listOf(SubSlice(ws, SegmentTiming.Static)),
                    rubyRuns = emptyList(),
                    inlinePronRuns = emptyList()
                )
            }
            if (trail > lead) {
                val core = cleanText.substring(lead, trail)
                result += IntermediateSlice(
                    text = core,
                    isWhitespace = false,
                    isMergeableLatin = false,
                    runs = listOf(SubSlice(core, seg.timing)),
                    rubyRuns = seg.rubyRuns,
                    inlinePronRuns = seg.inlinePronRuns
                )
            }
            if (trail < cleanText.length) {
                val ws = cleanText.substring(trail)
                result += IntermediateSlice(
                    text = ws,
                    isWhitespace = true,
                    isMergeableLatin = false,
                    runs = listOf(SubSlice(ws, SegmentTiming.Static)),
                    rubyRuns = emptyList(),
                    inlinePronRuns = emptyList()
                )
            }
            continue
        }

        val ranges = splitBodyRangesPreservingWhitespace(cleanText)
        val nonBlankWeights = ranges.map { range ->
            val sub = cleanText.substring(range.first, range.last + 1)
            if (sub.isBlank()) 0 else sub.visibleSingableGraphemeCount().coerceAtLeast(1)
        }
        val totalWeight = nonBlankWeights.sum()
        val timed = seg.timing as? SegmentTiming.Timed
        var elapsedWeight = 0
        var timeCursor = timed?.startMs ?: 0L

        ranges.forEachIndexed { idx, range ->
            val sub = cleanText.substring(range.first, range.last + 1)
            val isWs = sub.isBlank()
            val subTiming = when {
                isWs -> SegmentTiming.Static
                timed == null -> SegmentTiming.Static
                totalWeight <= 0 -> timed
                else -> {
                    val w = nonBlankWeights[idx]
                    val span = (timed.endMs - timed.startMs).coerceAtLeast(0L)
                    val s = timeCursor
                    elapsedWeight += w
                    val e = if (elapsedWeight >= totalWeight) {
                        timed.endMs
                    } else {
                        (timed.startMs + span * elapsedWeight / totalWeight).coerceAtLeast(s)
                    }
                    timeCursor = e
                    SegmentTiming.Timed(s, e)
                }
            }
            result += IntermediateSlice(
                text = sub,
                isWhitespace = isWs,
                isMergeableLatin = !isWs && isMergeableLatinToken(sub),
                runs = listOf(SubSlice(sub, subTiming)),
                rubyRuns = emptyList(),
                inlinePronRuns = emptyList()
            )
        }
    }
    return result
}

private fun mergeLatinWordSlices(slices: List<IntermediateSlice>): List<IntermediateSlice> {
    if (slices.size < 2) return slices
    val out = ArrayList<IntermediateSlice>(slices.size)
    for (slice in slices) {
        val prev = out.lastOrNull()
        if (prev != null &&
            prev.isMergeableLatin &&
            slice.isMergeableLatin &&
            !prev.isWhitespace &&
            !slice.isWhitespace
        ) {
            out[out.lastIndex] = prev.copy(
                text = prev.text + slice.text,
                runs = prev.runs + slice.runs
            )
        } else {
            out += slice
        }
    }
    return out
}

private fun splitBodyRangesPreservingWhitespace(text: String): List<IntRange> {
    if (text.isEmpty()) return emptyList()
    val wordRanges = posterWordRanges(text)
    if (wordRanges.isEmpty()) return listOf(text.indices)
    val result = ArrayList<IntRange>(wordRanges.size * 2)
    var cursor = 0
    for (range in wordRanges) {
        if (range.first > cursor) {
            result += cursor until range.first
        }
        result += range
        cursor = range.last + 1
    }
    if (cursor < text.length) {
        result += cursor until text.length
    }
    return result
}

private fun isMergeableLatinToken(text: String): Boolean {
    var hasNonWhitespace = false
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (!Character.isWhitespace(cp)) {
            hasNonWhitespace = true
            val script = Character.UnicodeScript.of(cp)
            val isSeparate = script == Character.UnicodeScript.HAN ||
                script == Character.UnicodeScript.HIRAGANA ||
                script == Character.UnicodeScript.KATAKANA ||
                script == Character.UnicodeScript.HANGUL ||
                cp >= 0x1F000
            if (isSeparate) return false
        }
        i += Character.charCount(cp)
    }
    return hasNonWhitespace
}

private fun buildAnnotationTrack(
    runs: List<PreparedAnnotationRun>,
    paint: Paint,
    textSizePx: Float,
    ascentPx: Float,
    descentPx: Float,
    heightPx: Float
): PosterAnnotationTrack? {
    if (runs.isEmpty()) return null
    val fullText = runs.joinToString("") { it.text }
    if (fullText.isBlank()) return null
    val totalWidth = paint.measureText(fullText)
    var charCursor = 0
    var prevEdge = 0f
    val placed = runs.map { run ->
        charCursor += run.text.length
        val nextEdge = if (charCursor >= fullText.length) {
            totalWidth
        } else {
            paint.measureText(fullText, 0, charCursor)
        }
        val item = PosterTimedTextRun(
            text = run.text,
            timing = run.timing,
            leftOffsetPx = prevEdge,
            widthPx = (nextEdge - prevEdge).coerceAtLeast(0f)
        )
        prevEdge = nextEdge
        item
    }
    return PosterAnnotationTrack(
        runs = placed,
        totalWidthPx = totalWidth,
        heightPx = heightPx,
        textSizePx = textSizePx,
        ascentPx = ascentPx,
        descentPx = descentPx
    )
}

private fun buildSeparatePronunciation(
    pron: PreparedPronunciation,
    paint: Paint,
    textSizePx: Float,
    lineStartMs: Long,
    lineEndMs: Long
): PosterSeparatePronunciation? {
    val separate = pron as? PreparedPronunciation.SeparateRow ?: return null
    if (separate.text.isBlank()) return null
    paint.textSize = textSizePx
    val metrics = paint.fontMetrics
    val ascent = metrics.ascent
    val descent = metrics.descent
    val height = (descent - ascent).coerceAtLeast(1f)
    val fullText = separate.text
    val isRtl = hasRtlCharacters(fullText)

    val rawRuns: List<SubSlice> = if (separate.segments.isNotEmpty()) {
        buildList {
            var cursor = 0
            for (seg in separate.segments) {
                val safeFrom = seg.from.coerceIn(cursor, fullText.length)
                if (safeFrom > cursor) {
                    add(SubSlice(fullText.substring(cursor, safeFrom), SegmentTiming.Static))
                }
                val safeUntil = seg.until.coerceIn(safeFrom, fullText.length)
                val segText = if (safeUntil > safeFrom) {
                    fullText.substring(safeFrom, safeUntil)
                } else {
                    seg.text
                }
                if (segText.isNotEmpty()) {
                    add(SubSlice(segText, seg.timing))
                }
                cursor = maxOf(cursor, safeUntil)
            }
            if (cursor < fullText.length) {
                add(SubSlice(fullText.substring(cursor), SegmentTiming.Static))
            }
        }
    } else {
        listOf(SubSlice(fullText, SegmentTiming.Static))
    }

    val measuredText = rawRuns.joinToString("") { it.text }
    val totalWidth = paint.measureText(measuredText)
    var charCursor = 0
    var prevEdge = 0f
    val placedRuns = rawRuns.map { sub ->
        charCursor += sub.text.length
        val nextEdge = if (charCursor >= measuredText.length) {
            totalWidth
        } else {
            paint.measureText(measuredText, 0, charCursor)
        }
        val run = PosterTimedTextRun(
            text = sub.text,
            timing = sub.timing,
            leftOffsetPx = prevEdge,
            widthPx = (nextEdge - prevEdge).coerceAtLeast(0f)
        )
        prevEdge = nextEdge
        run
    }

    val hasTimedRuns = placedRuns.any { it.timing is SegmentTiming.Timed }
    val readingTimeline = if (hasTimedRuns) {
        val entries = ArrayList<ReadingSpanEntry>(placedRuns.size)
        for (run in placedRuns) {
            val timed = run.timing as? SegmentTiming.Timed ?: continue
            entries += ReadingSpanEntry(
                leftPx = run.leftOffsetPx,
                widthPx = run.widthPx,
                charWeight = run.text.length.coerceAtLeast(1),
                startMs = timed.startMs,
                endMs = timed.endMs
            )
        }
        val totalWeight = entries.sumOf { it.charWeight }.coerceAtLeast(1)
        buildPosterReadingTimeline(
            entries = entries,
            lineStartMs = lineStartMs,
            lineEndMs = lineEndMs,
            totalWidthPx = totalWidth,
            totalCharWeight = totalWeight
        )
    } else {
        null
    }

    return PosterSeparatePronunciation(
        text = measuredText,
        runs = placedRuns,
        totalWidthPx = totalWidth,
        textSizePx = textSizePx,
        heightPx = height,
        ascentPx = ascent,
        descentPx = descent,
        followBodyProgress = separate.followBodyProgress,
        isRtl = isRtl,
        readingTimeline = readingTimeline
    )
}

internal fun posterTimingProgress(timing: SegmentTiming, positionMs: Long): Float? = when (timing) {
    SegmentTiming.Static -> null
    is SegmentTiming.Timed -> when {
        positionMs < timing.startMs -> 0f
        timing.endMs <= timing.startMs -> 1f
        positionMs >= timing.endMs -> 1f
        else -> ((positionMs - timing.startMs).toFloat() / (timing.endMs - timing.startMs)).coerceIn(0f, 1f)
    }
}

private fun drawStrokeOutlinePass(
    canvas: Canvas,
    paint: Paint,
    text: String,
    x: Float,
    baselineY: Float,
    opacity: Float,
    strokeOutlineColor: Color?,
    strokeOutlineWidthPx: Float
) {
    if (strokeOutlineColor == null || strokeOutlineWidthPx <= 0f || text.isBlank()) return
    val savedJoin = paint.strokeJoin
    val savedCap = paint.strokeCap
    paint.clearShadowLayer()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = strokeOutlineWidthPx
    paint.strokeJoin = Paint.Join.ROUND
    paint.strokeCap = Paint.Cap.ROUND
    paint.color = strokeOutlineColor.copy(alpha = (strokeOutlineColor.alpha * opacity).coerceIn(0f, 1f)).toArgb()
    canvas.drawText(text, x, baselineY, paint)
    paint.strokeJoin = savedJoin
    paint.strokeCap = savedCap
}

internal fun drawLitTextRun(
    canvas: Canvas,
    paint: Paint,
    text: String,
    x: Float,
    baselineY: Float,
    widthPx: Float,
    progress: Float?,
    color: Color,
    unlit: Float,
    opacity: Float = 1f,
    litAlpha: Float = 1f,
    staticAlpha: Float = 1f,
    glow: Float = 0f,
    outline: Boolean = false,
    isRtl: Boolean = false,
    strokeOutlineColor: Color? = null,
    strokeOutlineWidthPx: Float = 0f,
    readabilityShadowColor: Color? = null,
    readabilityShadowRadiusPx: Float = 0f
) {
    if (opacity <= 0.001f || text.isEmpty()) return
    val shadowColor = if (readabilityShadowRadiusPx > 0f) readabilityShadowColor else null

    if (progress == null) {
        drawStrokeOutlinePass(
            canvas = canvas,
            paint = paint,
            text = text,
            x = x,
            baselineY = baselineY,
            opacity = opacity,
            strokeOutlineColor = strokeOutlineColor,
            strokeOutlineWidthPx = strokeOutlineWidthPx
        )
        paint.clearShadowLayer()
        paint.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = paint.textSize * 0.009f
        paint.color = color.copy(alpha = (staticAlpha * opacity).coerceIn(0f, 1f)).toArgb()
        if (shadowColor != null) {
            paint.setShadowLayer(
                readabilityShadowRadiusPx,
                0f,
                1f,
                shadowColor.copy(alpha = (shadowColor.alpha * opacity).coerceIn(0f, 1f)).toArgb()
            )
        }
        canvas.drawText(text, x, baselineY, paint)
        if (shadowColor != null) paint.clearShadowLayer()
        return
    }

    val clampedProgress = progress.coerceIn(0f, 1f)
    drawStrokeOutlinePass(
        canvas = canvas,
        paint = paint,
        text = text,
        x = x,
        baselineY = baselineY,
        opacity = opacity,
        strokeOutlineColor = strokeOutlineColor,
        strokeOutlineWidthPx = strokeOutlineWidthPx
    )

    val unlitAlpha = (unlit * opacity).coerceIn(0f, 1f)
    paint.clearShadowLayer()
    paint.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
    paint.strokeWidth = paint.textSize * 0.009f
    paint.color = color.copy(alpha = unlitAlpha).toArgb()
    if (shadowColor != null) {
        paint.setShadowLayer(
            readabilityShadowRadiusPx,
            0f,
            1f,
            shadowColor.copy(alpha = (shadowColor.alpha * opacity).coerceIn(0f, 1f)).toArgb()
        )
    }
    canvas.drawText(text, x, baselineY, paint)
    paint.clearShadowLayer()
    if (clampedProgress <= 0f || text.isBlank()) return

    val padding = paint.textSize * 0.15f + maxOf(glow, readabilityShadowRadiusPx)
    val left = x - padding
    val right = x + widthPx + padding
    val top = baselineY + paint.fontMetrics.top - padding
    val bottom = baselineY + paint.fontMetrics.bottom + padding
    if (clampedProgress < 1f) canvas.saveLayer(left, top, right, bottom, null) else canvas.save()
    paint.style = Paint.Style.FILL
    paint.color = color.copy(alpha = (litAlpha * opacity).coerceIn(0f, 1f)).toArgb()
    if (glow > 0f) {
        if (shadowColor != null) {
            paint.setShadowLayer(
                readabilityShadowRadiusPx,
                0f,
                1f,
                shadowColor.copy(alpha = (shadowColor.alpha * opacity).coerceIn(0f, 1f)).toArgb()
            )
            canvas.drawText(text, x, baselineY, paint)
        }
        paint.setShadowLayer(
            glow,
            0f,
            0f,
            color.copy(alpha = (litAlpha * opacity * 0.7f).coerceIn(0f, 1f)).toArgb()
        )
    } else if (shadowColor != null && unlitAlpha <= 0f) {
        paint.setShadowLayer(
            readabilityShadowRadiusPx,
            0f,
            1f,
            shadowColor.copy(alpha = (shadowColor.alpha * opacity).coerceIn(0f, 1f)).toArgb()
        )
    }
    canvas.drawText(text, x, baselineY, paint)
    paint.clearShadowLayer()
    if (clampedProgress < 1f) {
        val feather = minOf(widthPx * 0.32f, paint.textSize * 0.14f).coerceAtLeast(1f)
        val gradientColors = intArrayOf(AndroidColor.WHITE, AndroidColor.TRANSPARENT)
        paint.shader = if (isRtl) {
            val edge = x + widthPx + feather - (widthPx + feather * 2f) * clampedProgress
            LinearGradient(edge + feather, 0f, edge - feather, 0f, gradientColors, null, Shader.TileMode.CLAMP)
        } else {
            val edge = x - feather + (widthPx + feather * 2f) * clampedProgress
            LinearGradient(edge - feather, 0f, edge + feather, 0f, gradientColors, null, Shader.TileMode.CLAMP)
        }
        paint.xfermode = POSTER_DST_IN_XFERMODE
        paint.color = AndroidColor.WHITE
        canvas.drawRect(left, top, right, bottom, paint)
        paint.xfermode = null
        paint.shader = null
    }
    canvas.restore()
}

internal fun drawPosterWordBlock(
    canvas: Canvas,
    paint: Paint,
    block: PosterWordBlock,
    x: Float,
    baselineY: Float,
    positionMs: Long,
    color: Color,
    unlit: Float,
    opacity: Float = 1f,
    glow: Float = 0f,
    outline: Boolean = false,
    drawAnnotations: Boolean = true,
    annotationAlpha: Float = 0.78f,
    annotationUnlitFactor: Float = 0.55f,
    chromaticSplitPx: Float = 0f,
    strokeOutlineColor: Color? = null,
    strokeOutlineWidthPx: Float = 0f,
    readabilityShadowColor: Color? = null,
    readabilityShadowRadiusPx: Float = 0f
) {
    if (block.isWhitespace || opacity <= 0.001f) return
    val savedSize = paint.textSize
    paint.textSize = block.bodyTextSizePx

    val bodyStartX = x + block.bodyOffsetX
    for (run in block.bodyRuns) {
        val runX = bodyStartX + run.leftOffsetPx
        val progress = posterTimingProgress(run.timing, positionMs)
        if (chromaticSplitPx > 0f && progress != null && progress > 0f && progress < 1f && run.text.isNotBlank()) {
            val split = chromaticSplitPx * (1f - progress)
            paint.clearShadowLayer()
            paint.style = Paint.Style.FILL
            paint.color = Color(0xFFFF4A3D).copy(alpha = (0.38f * opacity).coerceIn(0f, 1f)).toArgb()
            canvas.drawText(run.text, runX - split, baselineY, paint)
            paint.color = Color(0xFF4AD8FF).copy(alpha = (0.38f * opacity).coerceIn(0f, 1f)).toArgb()
            canvas.drawText(run.text, runX + split, baselineY, paint)
        }
        drawLitTextRun(
            canvas = canvas,
            paint = paint,
            text = run.text,
            x = runX,
            baselineY = baselineY,
            widthPx = run.widthPx,
            progress = progress,
            color = color,
            unlit = unlit,
            opacity = opacity,
            litAlpha = 1f,
            staticAlpha = 1f,
            glow = glow,
            outline = outline,
            isRtl = block.isRtl,
            strokeOutlineColor = strokeOutlineColor,
            strokeOutlineWidthPx = strokeOutlineWidthPx,
            readabilityShadowColor = readabilityShadowColor,
            readabilityShadowRadiusPx = readabilityShadowRadiusPx
        )
    }

    if (drawAnnotations) {
        val bodyTopY = baselineY + block.bodyAscentPx
        val pronBaselineY: Float
        val rubyBaselineY: Float
        if (block.pronunciationBelow) {
            rubyBaselineY = bodyTopY - block.annotationGapPx - (block.rubyTrack?.descentPx ?: 0f)
            pronBaselineY = baselineY + block.bodyDescentPx + block.annotationGapPx - (block.inlinePronTrack?.ascentPx ?: 0f)
        } else {
            pronBaselineY = bodyTopY - block.annotationGapPx - (block.inlinePronTrack?.descentPx ?: 0f)
            rubyBaselineY = if (block.inlinePronTrack != null) {
                pronBaselineY + block.inlinePronTrack.ascentPx - block.annotationGapPx - (block.rubyTrack?.descentPx ?: 0f)
            } else {
                bodyTopY - block.annotationGapPx - (block.rubyTrack?.descentPx ?: 0f)
            }
        }

        val annOutlineWidth = strokeOutlineWidthPx * 0.45f
        val annShadowRadius = readabilityShadowRadiusPx * 0.6f
        block.rubyTrack?.let { ruby ->
            drawAnnotationTrack(
                canvas = canvas,
                paint = paint,
                track = ruby,
                blockLeftX = x,
                blockWidthPx = block.widthPx,
                baselineY = rubyBaselineY,
                positionMs = positionMs,
                color = color,
                unlit = unlit,
                opacity = opacity,
                annotationAlpha = annotationAlpha,
                annotationUnlitFactor = annotationUnlitFactor,
                glow = glow * 0.35f,
                isRtl = block.isRtl,
                strokeOutlineColor = strokeOutlineColor,
                strokeOutlineWidthPx = annOutlineWidth,
                readabilityShadowColor = readabilityShadowColor,
                readabilityShadowRadiusPx = annShadowRadius
            )
        }
        block.inlinePronTrack?.let { pron ->
            drawAnnotationTrack(
                canvas = canvas,
                paint = paint,
                track = pron,
                blockLeftX = x,
                blockWidthPx = block.widthPx,
                baselineY = pronBaselineY,
                positionMs = positionMs,
                color = color,
                unlit = unlit,
                opacity = opacity,
                annotationAlpha = annotationAlpha,
                annotationUnlitFactor = annotationUnlitFactor,
                glow = 0f,
                isRtl = block.isRtl,
                strokeOutlineColor = strokeOutlineColor,
                strokeOutlineWidthPx = annOutlineWidth,
                readabilityShadowColor = readabilityShadowColor,
                readabilityShadowRadiusPx = annShadowRadius
            )
        }
    }

    paint.textSize = savedSize
}

private fun drawAnnotationTrack(
    canvas: Canvas,
    paint: Paint,
    track: PosterAnnotationTrack,
    blockLeftX: Float,
    blockWidthPx: Float,
    baselineY: Float,
    positionMs: Long,
    color: Color,
    unlit: Float,
    opacity: Float,
    annotationAlpha: Float,
    annotationUnlitFactor: Float,
    glow: Float,
    isRtl: Boolean,
    strokeOutlineColor: Color?,
    strokeOutlineWidthPx: Float,
    readabilityShadowColor: Color?,
    readabilityShadowRadiusPx: Float
) {
    paint.textSize = track.textSizePx
    val trackStartX = blockLeftX + ((blockWidthPx - track.totalWidthPx) / 2f).coerceAtLeast(0f)
    val trackUnlit = unlit * annotationAlpha * annotationUnlitFactor
    for (run in track.runs) {
        val progress = posterTimingProgress(run.timing, positionMs)
        drawLitTextRun(
            canvas = canvas,
            paint = paint,
            text = run.text,
            x = trackStartX + run.leftOffsetPx,
            baselineY = baselineY,
            widthPx = run.widthPx,
            progress = progress,
            color = color,
            unlit = trackUnlit,
            opacity = opacity,
            litAlpha = annotationAlpha,
            staticAlpha = annotationAlpha,
            glow = glow,
            outline = false,
            isRtl = isRtl,
            strokeOutlineColor = strokeOutlineColor,
            strokeOutlineWidthPx = strokeOutlineWidthPx,
            readabilityShadowColor = readabilityShadowColor,
            readabilityShadowRadiusPx = readabilityShadowRadiusPx
        )
    }
}

internal fun drawPosterSeparatePronunciation(
    canvas: Canvas,
    paint: Paint,
    pronunciation: PosterSeparatePronunciation,
    prepared: PreparedVocalRenderModel,
    centerX: Float,
    baselineY: Float,
    maxWidthPx: Float,
    positionMs: Long,
    color: Color,
    unlit: Float = 0.42f,
    opacity: Float = 1f,
    litAlpha: Float = 0.78f,
    staticAlpha: Float = 0.52f,
    glow: Float = 0f,
    strokeOutlineColor: Color? = null,
    strokeOutlineWidthPx: Float = 0f,
    readabilityShadowColor: Color? = null,
    readabilityShadowRadiusPx: Float = 0f
) {
    if (opacity <= 0.001f || pronunciation.totalWidthPx <= 0f) return
    val savedSize = paint.textSize
    paint.textSize = pronunciation.textSizePx
    val fit = if (maxWidthPx > 0f && pronunciation.totalWidthPx > maxWidthPx) {
        (maxWidthPx / pronunciation.totalWidthPx).coerceIn(0.4f, 1f)
    } else {
        1f
    }
    canvas.save()
    canvas.translate(centerX, baselineY)
    if (fit < 1f) canvas.scale(fit, fit)
    val startX = -pronunciation.totalWidthPx / 2f

    val hasTimedRuns = pronunciation.runs.any { it.timing is SegmentTiming.Timed }
    if (hasTimedRuns) {
        for (run in pronunciation.runs) {
            val progress = posterTimingProgress(run.timing, positionMs)
            drawLitTextRun(
                canvas = canvas,
                paint = paint,
                text = run.text,
                x = startX + run.leftOffsetPx,
                baselineY = 0f,
                widthPx = run.widthPx,
                progress = progress,
                color = color,
                unlit = unlit * litAlpha,
                opacity = opacity,
                litAlpha = litAlpha,
                staticAlpha = staticAlpha,
                glow = glow,
                outline = false,
                isRtl = pronunciation.isRtl,
                strokeOutlineColor = strokeOutlineColor,
                strokeOutlineWidthPx = strokeOutlineWidthPx,
                readabilityShadowColor = readabilityShadowColor,
                readabilityShadowRadiusPx = readabilityShadowRadiusPx
            )
        }
    } else {
        val progress = if (pronunciation.followBodyProgress) {
            prepared.bodySungFractionAt(positionMs)
        } else {
            null
        }
        drawLitTextRun(
            canvas = canvas,
            paint = paint,
            text = pronunciation.text,
            x = startX,
            baselineY = 0f,
            widthPx = pronunciation.totalWidthPx,
            progress = progress,
            color = color,
            unlit = unlit * litAlpha,
            opacity = opacity,
            litAlpha = litAlpha,
            staticAlpha = staticAlpha,
            glow = glow,
            outline = false,
            isRtl = pronunciation.isRtl,
            strokeOutlineColor = strokeOutlineColor,
            strokeOutlineWidthPx = strokeOutlineWidthPx,
            readabilityShadowColor = readabilityShadowColor,
            readabilityShadowRadiusPx = readabilityShadowRadiusPx
        )
    }

    canvas.restore()
    paint.textSize = savedSize
}

internal fun fitPosterText(
    text: String,
    paint: Paint,
    maxWidthPx: Float,
    minFitScale: Float = 0.78f
): Pair<String, Float> {
    PosterCoreCounters.fitTextCalls++
    val trimmed = text.trim()
    if (trimmed.isEmpty() || !(maxWidthPx > 0f)) return trimmed to 1f
    val measured = paint.measureText(trimmed)
    if (measured <= maxWidthPx) return trimmed to 1f
    val fitScale = (maxWidthPx / measured.coerceAtLeast(1f)).coerceIn(minFitScale.coerceIn(0.1f, 1f), 1f)
    val availableAtScale = maxWidthPx / fitScale
    if (measured <= availableAtScale + 0.5f) return trimmed to fitScale
    val ellipsized = TextUtils.ellipsize(
        trimmed,
        TextPaint(paint),
        availableAtScale,
        TextUtils.TruncateAt.END
    ).toString()
    return ellipsized to fitScale
}

internal fun fitPosterTextMeasured(
    text: String,
    paint: Paint,
    maxWidthPx: Float,
    minFitScale: Float = 0.78f
): PosterFittedText {
    val (fitted, scale) = fitPosterText(
        text = text,
        paint = paint,
        maxWidthPx = maxWidthPx,
        minFitScale = minFitScale
    )
    val widthPx = if (fitted.isEmpty()) 0f else paint.measureText(fitted)
    return PosterFittedText(text = fitted, scale = scale, widthPx = widthPx)
}

internal fun posterWordRanges(text: String, atomicIntervals: List<IntRange> = emptyList()): List<IntRange> {
    val characters = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
    val ranges = mutableListOf<IntRange>()
    var start = characters.first()
    var groupStart = -1
    var groupEnd = -1
    fun flush() {
        if (groupStart >= 0) ranges += groupStart until groupEnd
        groupStart = -1
    }
    var end = characters.next()
    while (end != BreakIterator.DONE) {
        val atomic = atomicIntervals.firstOrNull { start in it }
        if (atomic != null && start == atomic.first) {
            flush()
            ranges += atomic
            var nextEnd = end
            while (nextEnd != BreakIterator.DONE && nextEnd <= atomic.last) {
                nextEnd = characters.next()
            }
            start = nextEnd
            end = if (start != BreakIterator.DONE) characters.next() else BreakIterator.DONE
            continue
        }
        val part = text.substring(start, end)
        val codePoint = text.codePointAt(start)
        val script = Character.UnicodeScript.of(codePoint)
        val separateCharacter = script == Character.UnicodeScript.HAN ||
            script == Character.UnicodeScript.HIRAGANA ||
            script == Character.UnicodeScript.KATAKANA ||
            script == Character.UnicodeScript.HANGUL ||
            codePoint >= 0x1F000
        when {
            part.isBlank() -> flush()
            separateCharacter -> {
                flush()
                ranges += start until end
            }
            part.all { !it.isLetterOrDigit() && it != '\'' && it != '’' } && groupStart < 0 && ranges.isNotEmpty() -> {
                ranges[ranges.lastIndex] = ranges.last().first until end
            }
            else -> {
                if (groupStart < 0) groupStart = start
                groupEnd = end
            }
        }
        start = end
        end = characters.next()
    }
    flush()
    return ranges
}

private fun hasRtlCharacters(text: String): Boolean {
    for (ch in text) {
        val dir = Character.getDirectionality(ch)
        if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE
        ) {
            return true
        }
    }
    return Bidi.requiresBidi(text.toCharArray(), 0, text.length)
}
