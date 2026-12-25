package com.ella.music.ui.poster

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
import com.ella.music.data.lyrics.timeline.DEFAULT_LINE_END_HOLD_MS
import com.ella.music.data.lyrics.timeline.LyricTimeline
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.resolveLineHoldPolicy
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.LyricDisplayIndex
import com.ella.music.ui.player.LyricDisplayResolver
import com.ella.music.ui.player.LyricWordFocusScrollSpec
import com.ella.music.ui.player.PreparedAnnotationRun
import com.ella.music.ui.player.PreparedBodySegment
import com.ella.music.ui.player.PreparedPronunciation
import com.ella.music.ui.player.PreparedVocalRenderModel
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.WindowDisplayState
import com.ella.music.ui.player.interludes
import com.ella.music.ui.player.prepareVocalForRender
import java.text.Bidi

internal enum class PosterWordGrouping {
    /** Streaming single-line mode (Clock / Orbit): keeps original spacing and real spaces. */
    FLOW,
    /** Collage / cut mode (ColorField / Glow / Sonnet / Desktop overlay): visual word blocks. */
    COLLAGE
}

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
    val isRtl: Boolean
)

internal data class PosterTimedFocusEntry(
    val leftPx: Float,
    val widthPx: Float,
    val startMs: Long,
    val endMs: Long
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
    val timedFocusEntries: List<PosterTimedFocusEntry> = emptyList()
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
            timedFocusEntries == other.timedFocusEntries
    }

    override fun hashCode(): Int {
        var result = source.hashCode()
        result = 31 * result + prepared.hashCode()
        result = 31 * result + grouping.hashCode()
        result = 31 * result + blocks.hashCode()
        result = 31 * result + blockOffsetsX.contentHashCode()
        result = 31 * result + totalWidthPx.hashCode()
        result = 31 * result + (separatePronunciation?.hashCode() ?: 0)
        result = 31 * result + timedFocusEntries.hashCode()
        return result
    }
}

internal data class PosterQueueAndOverlap(
    val displayState: WindowDisplayState,
    val focusIndex: Int,
    val queueIndices: List<Int>,
    val focusQueuePosition: Int,
    val overlappingPrimaryIndices: Set<Int>,
    val previousOverlappingPrimaryIndex: Int?,
    val isFocusIlluminated: Boolean = false
)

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
    PosterRenderCounters.wordLineBuildCalls++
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
        textSizePx = (bodySize * separatePronScale).coerceAtLeast(1f)
    )

    val timedFocusEntries = buildList {
        blocks.forEachIndexed { idx, block ->
            val blockOffset = offsets[idx] + block.bodyOffsetX
            for (run in block.bodyRuns) {
                val timed = run.timing as? SegmentTiming.Timed ?: continue
                add(
                    PosterTimedFocusEntry(
                        leftPx = blockOffset + run.leftOffsetPx,
                        widthPx = run.widthPx,
                        startMs = timed.startMs,
                        endMs = timed.endMs
                    )
                )
            }
        }
    }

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
        timedFocusEntries = timedFocusEntries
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
    textSizePx: Float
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

    return PosterSeparatePronunciation(
        text = measuredText,
        runs = placedRuns,
        totalWidthPx = totalWidth,
        textSizePx = textSizePx,
        heightPx = height,
        ascentPx = ascent,
        descentPx = descent,
        followBodyProgress = separate.followBodyProgress,
        isRtl = isRtl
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
    isRtl: Boolean = false
) {
    if (opacity <= 0.001f || text.isEmpty()) return
    if (progress == null) {
        paint.clearShadowLayer()
        paint.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = paint.textSize * 0.009f
        paint.color = color.copy(alpha = (staticAlpha * opacity).coerceIn(0f, 1f)).toArgb()
        canvas.drawText(text, x, baselineY, paint)
        return
    }

    val clampedProgress = progress.coerceIn(0f, 1f)
    paint.clearShadowLayer()
    paint.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
    paint.strokeWidth = paint.textSize * 0.009f
    paint.color = color.copy(alpha = (unlit * opacity).coerceIn(0f, 1f)).toArgb()
    canvas.drawText(text, x, baselineY, paint)
    if (clampedProgress <= 0f || text.isBlank()) return

    val padding = paint.textSize * 0.15f + glow
    val left = x - padding
    val right = x + widthPx + padding
    val top = baselineY + paint.fontMetrics.top - padding
    val bottom = baselineY + paint.fontMetrics.bottom + padding
    if (clampedProgress < 1f) canvas.saveLayer(left, top, right, bottom, null) else canvas.save()
    paint.style = Paint.Style.FILL
    paint.color = color.copy(alpha = (litAlpha * opacity).coerceIn(0f, 1f)).toArgb()
    if (glow > 0f) {
        paint.setShadowLayer(
            glow,
            0f,
            0f,
            color.copy(alpha = (litAlpha * opacity * 0.7f).coerceIn(0f, 1f)).toArgb()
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
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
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
    chromaticSplitPx: Float = 0f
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
            isRtl = block.isRtl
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
                isRtl = block.isRtl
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
                isRtl = block.isRtl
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
    isRtl: Boolean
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
            isRtl = isRtl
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
    glow: Float = 0f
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
                isRtl = pronunciation.isRtl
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
            isRtl = pronunciation.isRtl
        )
    }

    canvas.restore()
    paint.textSize = savedSize
}

internal inline fun drawHorizontalViewportWithEdgeFade(
    canvas: Canvas,
    paint: Paint,
    viewportLeft: Float,
    viewportRight: Float,
    viewportTop: Float,
    viewportBottom: Float,
    fadeLeftPx: Float,
    fadeRightPx: Float,
    block: () -> Unit
) {
    val leftFade = fadeLeftPx.coerceAtLeast(0f)
    val rightFade = fadeRightPx.coerceAtLeast(0f)
    val span = (viewportRight - viewportLeft).coerceAtLeast(1f)
    if (leftFade <= 0.5f && rightFade <= 0.5f) {
        block()
        return
    }
    canvas.saveLayer(viewportLeft, viewportTop, viewportRight, viewportBottom, null)
    block()
    val positions = floatArrayOf(
        0f,
        (leftFade / span).coerceIn(0f, 0.48f),
        (1f - rightFade / span).coerceIn(0.52f, 1f),
        1f
    )
    val colors = intArrayOf(
        if (leftFade > 0.5f) AndroidColor.TRANSPARENT else AndroidColor.WHITE,
        AndroidColor.WHITE,
        AndroidColor.WHITE,
        if (rightFade > 0.5f) AndroidColor.TRANSPARENT else AndroidColor.WHITE
    )
    val savedShader = paint.shader
    val savedXfermode = paint.xfermode
    val savedStyle = paint.style
    val savedColor = paint.color
    paint.clearShadowLayer()
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.WHITE
    paint.shader = LinearGradient(
        viewportLeft,
        0f,
        viewportRight,
        0f,
        colors,
        positions,
        Shader.TileMode.CLAMP
    )
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    canvas.drawRect(viewportLeft, viewportTop, viewportRight, viewportBottom, paint)
    paint.xfermode = savedXfermode
    paint.shader = savedShader
    paint.style = savedStyle
    paint.color = savedColor
    canvas.restore()
}

internal const val POSTER_DIMMED_OPACITY_MULTIPLIER = 0.38f

internal fun posterEffectiveOpacity(baseOpacity: Float, illumination: Float): Float {
    val clamped = illumination.coerceIn(0f, 1f)
    return baseOpacity * (POSTER_DIMMED_OPACITY_MULTIPLIER + (1f - POSTER_DIMMED_OPACITY_MULTIPLIER) * clamped)
}

internal fun posterEffectiveGlow(baseGlow: Float, illumination: Float): Float =
    baseGlow * illumination.coerceIn(0f, 1f)

internal data class PosterFittedText(
    val text: String,
    val scale: Float,
    val widthPx: Float
)

internal fun fitPosterText(
    text: String,
    paint: Paint,
    maxWidthPx: Float,
    minFitScale: Float = 0.78f
): Pair<String, Float> {
    PosterRenderCounters.fitTextCalls++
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

/**
 * Computes the horizontal camera draw-start X offset within `[0, viewportWidth]` for a
 * single-line lyric of width [totalWidth].
 *
 * - When `totalWidth <= viewportWidth`: returns the static aligned offset
 *   `(viewportWidth - totalWidth) * anchorAlignment` (0.5f = centered, 0f = left-anchored).
 * - When `totalWidth > viewportWidth`: holds at 0f while `focusX <= viewportWidth * holdFraction`,
 *   smoothly tracks `focusX` pinned at `viewportWidth * holdFraction`, and clamps at
 *   `viewportWidth - totalWidth` once the line's trailing edge enters view.
 */
internal fun posterHorizontalCameraOffset(
    totalWidth: Float,
    viewportWidth: Float,
    focusX: Float,
    anchorAlignment: Float = 0.5f,
    holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
): Float {
    if (!(viewportWidth > 0f) || !(totalWidth > 0f)) return 0f
    val overflow = totalWidth - viewportWidth
    if (overflow <= 0f) {
        return (viewportWidth - totalWidth) * anchorAlignment.coerceIn(0f, 1f)
    }
    val holdPx = viewportWidth * holdFraction.coerceIn(0f, 0.9f)
    val scrollX = (focusX - holdPx).coerceIn(0f, overflow)
    return -scrollX
}

/**
 * Computes the current horizontal focus frontier `focusX` in `[0, line.totalWidthPx]` at [positionMs].
 *
 * - Timed karaoke lines track the active timed word/syllable sweep front smoothly.
 * - Untimed lines fall back to an initial hold followed by a smoothstep sweep across the line's
 *   duration (matching `LyricWordFocusScroll.untimedOffsetPx`).
 */
internal fun posterLineFocusX(
    line: PosterWordLine,
    positionMs: Long,
    viewportWidth: Float,
    holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
): Float {
    val totalWidth = line.totalWidthPx
    if (totalWidth <= 0f) return 0f

    val timedEntries = line.timedFocusEntries
    if (timedEntries.isEmpty()) {
        val startMs = line.prepared.timeMs
        val endMs = line.prepared.endMs.coerceAtLeast(startMs + 1L)
        val t = ((positionMs - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
        if (viewportWidth <= 0f || totalWidth <= viewportWidth) {
            return totalWidth * t
        }
        val overflow = totalWidth - viewportWidth
        val holdPx = viewportWidth * holdFraction.coerceIn(0f, 0.9f)
        val holdT = (holdPx / totalWidth).coerceIn(0f, 0.85f)
        if (t <= holdT) return 0f
        val after = ((t - holdT) / (1f - holdT).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        val eased = after * after * (3f - 2f * after)
        return holdPx + overflow * eased
    }

    var activeIndex = -1
    for (i in timedEntries.indices) {
        if (positionMs >= timedEntries[i].startMs) {
            activeIndex = i
        } else {
            break
        }
    }
    if (activeIndex < 0) {
        return timedEntries.first().leftPx
    }
    val activeStartMs = timedEntries[activeIndex].startMs
    var runStart = activeIndex
    while (runStart > 0 && timedEntries[runStart - 1].startMs == activeStartMs) {
        runStart--
    }
    var runEnd = activeIndex
    while (runEnd + 1 < timedEntries.size && timedEntries[runEnd + 1].startMs == activeStartMs) {
        runEnd++
    }
    if (runStart == runEnd) {
        val entry = timedEntries[activeIndex]
        val span = (entry.endMs - entry.startMs).coerceAtLeast(1L)
        val progress = ((positionMs - entry.startMs).toFloat() / span).coerceIn(0f, 1f)
        return entry.leftPx + entry.widthPx * progress
    }
    val runLeft = timedEntries[runStart].leftPx
    val runRight = timedEntries[runEnd].leftPx + timedEntries[runEnd].widthPx
    val runSpanW = (runRight - runLeft).coerceAtLeast(1f)
    val nextDistinctStart = timedEntries.getOrNull(runEnd + 1)?.startMs
    val maxRunEnd = (runStart..runEnd).maxOf { timedEntries[it].endMs }
    val effectiveEndMs = (
        if (nextDistinctStart != null && nextDistinctStart > activeStartMs) {
            minOf(maxRunEnd, nextDistinctStart)
        } else {
            maxRunEnd
        }
    ).coerceAtLeast(activeStartMs + 1L)
    val t = ((positionMs - activeStartMs).toFloat() / (effectiveEndMs - activeStartMs)).coerceIn(0f, 1f)
    return runLeft + runSpanW * t
}

internal fun posterHorizontalCameraOffset(
    line: PosterWordLine,
    positionMs: Long,
    viewportWidth: Float,
    anchorAlignment: Float = 0.5f,
    holdFraction: Float = LyricWordFocusScrollSpec.DEFAULT_ANCHOR_FRACTION
): Float {
    val focusX = posterLineFocusX(
        line = line,
        positionMs = positionMs,
        viewportWidth = viewportWidth,
        holdFraction = holdFraction
    )
    return posterHorizontalCameraOffset(
        totalWidth = line.totalWidthPx,
        viewportWidth = viewportWidth,
        focusX = focusX,
        anchorAlignment = anchorAlignment,
        holdFraction = holdFraction
    )
}

internal data class PosterTrackQueue(
    val queueIndices: List<Int>,
    val slotByLineIndex: IntArray
) {
    fun slotFor(lineIndex: Int): Int =
        if (lineIndex in slotByLineIndex.indices) slotByLineIndex[lineIndex] else -1

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PosterTrackQueue) return false
        return queueIndices == other.queueIndices &&
            slotByLineIndex.contentEquals(other.slotByLineIndex)
    }

    override fun hashCode(): Int {
        var result = queueIndices.hashCode()
        result = 31 * result + slotByLineIndex.contentHashCode()
        return result
    }

    companion object {
        fun from(lines: List<LyricLine>, displayIndex: LyricDisplayIndex): PosterTrackQueue {
            if (lines.isEmpty()) {
                return PosterTrackQueue(emptyList(), IntArray(0))
            }
            val attachedBackgrounds = HashSet<Int>()
            val primaryByBackground = HashMap<Int, Int>()
            displayIndex.groups.forEach { group ->
                val primary = group.primaryIndex
                if (primary != null) {
                    group.backgroundIndices.forEach { bgIdx ->
                        attachedBackgrounds += bgIdx
                        primaryByBackground[bgIdx] = primary
                    }
                }
            }
            val queueIndices = lines.indices.filter { idx ->
                val line = lines[idx]
                !line.isOpeningMetadata && (!line.isBackground || idx !in attachedBackgrounds)
            }
            val slotByLineIndex = IntArray(lines.size) { -1 }
            for ((slot, lineIdx) in queueIndices.withIndex()) {
                slotByLineIndex[lineIdx] = slot
            }
            for ((bgIdx, primaryIdx) in primaryByBackground) {
                if (bgIdx in slotByLineIndex.indices && primaryIdx in slotByLineIndex.indices) {
                    slotByLineIndex[bgIdx] = slotByLineIndex[primaryIdx]
                }
            }
            return PosterTrackQueue(
                queueIndices = queueIndices,
                slotByLineIndex = slotByLineIndex
            )
        }
    }
}

internal data class PosterTrackSlot(
    val slotIndex: Int,
    val displayLineIndex: Int,
    val isFocus: Boolean
)

internal fun buildPosterTrackWindow(
    trackQueue: PosterTrackQueue,
    focusSlotIndex: Int,
    focusLineIndex: Int,
    backCount: Int,
    aheadCount: Int
): List<PosterTrackSlot> {
    if (focusLineIndex < 0) return emptyList()
    val queue = trackQueue.queueIndices
    if (focusSlotIndex in queue.indices) {
        val start = (focusSlotIndex - backCount).coerceAtLeast(0)
        val end = (focusSlotIndex + aheadCount).coerceAtMost(queue.lastIndex)
        val result = ArrayList<PosterTrackSlot>(end - start + 1)
        for (qPos in start..end) {
            result += if (qPos == focusSlotIndex) {
                PosterTrackSlot(qPos, focusLineIndex, isFocus = true)
            } else {
                PosterTrackSlot(qPos, queue[qPos], isFocus = false)
            }
        }
        return result
    }
    val ahead = minOf(aheadCount.coerceAtLeast(0), queue.size)
    val result = ArrayList<PosterTrackSlot>(1 + ahead)
    result += PosterTrackSlot(-1, focusLineIndex, isFocus = true)
    for (qPos in 0 until ahead) {
        result += PosterTrackSlot(qPos, queue[qPos], isFocus = false)
    }
    return result
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    trackQueue: PosterTrackQueue,
    displayIndex: LyricDisplayIndex,
    timeline: LyricTimeline,
    positionMs: Long
): PosterQueueAndOverlap {
    val displayState = LyricDisplayResolver.resolve(
        index = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
    if (lines.isEmpty()) {
        return PosterQueueAndOverlap(
            displayState = displayState,
            focusIndex = -1,
            queueIndices = emptyList(),
            focusQueuePosition = -1,
            overlappingPrimaryIndices = emptySet(),
            previousOverlappingPrimaryIndex = null,
            isFocusIlluminated = false
        )
    }

    val focusIndex = displayState.displayFocusIndex
    val isFocusIlluminated = focusIndex >= 0 && focusIndex in displayState.illuminatedIndices
    val queueIndices = trackQueue.queueIndices
    var focusQueuePos = trackQueue.slotFor(focusIndex)
    if (focusQueuePos < 0 && focusIndex in lines.indices && !lines[focusIndex].isOpeningMetadata) {
        if (queueIndices.isEmpty()) {
            focusQueuePos = -1
        } else {
            var lo = 0
            var hi = queueIndices.lastIndex
            var lastLess = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (queueIndices[mid] < focusIndex) {
                    lastLess = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            focusQueuePos = if (lastLess >= 0) lastLess else 0
        }
    }

    val singing = displayState.timelineFrame.singing
    val overlappingPrimaryIndices: Set<Int>
    val previousOverlapping: Int?
    if (singing.isEmpty() || (singing.size == 1 && singing.first() == focusIndex)) {
        overlappingPrimaryIndices = emptySet()
        previousOverlapping = null
    } else {
        var set: MutableSet<Int>? = null
        var maxBefore = -1
        var maxAny = -1
        for (idx in singing) {
            if (idx != focusIndex &&
                idx in lines.indices &&
                !lines[idx].isBackground &&
                !lines[idx].isOpeningMetadata
            ) {
                if (set == null) set = HashSet(4)
                set.add(idx)
                if (idx < focusIndex && idx > maxBefore) maxBefore = idx
                if (idx > maxAny) maxAny = idx
            }
        }
        overlappingPrimaryIndices = set ?: emptySet()
        previousOverlapping = when {
            maxBefore >= 0 -> maxBefore
            maxAny >= 0 -> maxAny
            else -> null
        }
    }

    return PosterQueueAndOverlap(
        displayState = displayState,
        focusIndex = focusIndex,
        queueIndices = queueIndices,
        focusQueuePosition = focusQueuePos,
        overlappingPrimaryIndices = overlappingPrimaryIndices,
        previousOverlappingPrimaryIndex = previousOverlapping,
        isFocusIlluminated = isFocusIlluminated
    )
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    displayIndex: LyricDisplayIndex,
    timeline: LyricTimeline,
    positionMs: Long
): PosterQueueAndOverlap {
    val trackQueue = PosterTrackQueue.from(lines, displayIndex)
    return resolvePosterQueueAndOverlap(
        lines = lines,
        trackQueue = trackQueue,
        displayIndex = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
}

internal fun resolvePosterQueueAndOverlap(
    lines: List<LyricLine>,
    positionMs: Long,
    holdMs: Int = DEFAULT_LINE_END_HOLD_MS
): PosterQueueAndOverlap {
    val interludes = lines.interludes()
    val policy = resolveLineHoldPolicy(holdMs = holdMs, interludes = interludes)
    val timeline = LyricTimelines.get(lines, holdPolicy = policy)
    val displayIndex = LyricDisplayIndex.from(lines, interludes = interludes)
    val trackQueue = PosterTrackQueue.from(lines, displayIndex)
    return resolvePosterQueueAndOverlap(
        lines = lines,
        trackQueue = trackQueue,
        displayIndex = displayIndex,
        timeline = timeline,
        positionMs = positionMs
    )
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
