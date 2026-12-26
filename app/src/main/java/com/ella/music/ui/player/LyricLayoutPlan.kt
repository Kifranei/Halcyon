package com.ella.music.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.max

/** Platform-neutral text measurement descriptor shared by Compose and Canvas/Poster renderers. */
internal data class MeasuredTextStyle(
    val fontSizeSp: Float,
    val lineHeightSp: Float = fontSizeSp * 1.18f,
    val isBold: Boolean = false,
    val letterSpacingSp: Float = 0f
)

/** Platform measurement abstraction: Compose uses [ComposeLyricTextMeasurer], Canvas/Poster uses TextPaint. */
internal interface LyricTextMeasurer {
    fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun

    fun measureRun(text: String, style: MeasuredTextStyle, isRtl: Boolean): MeasuredRun =
        measureRun(text, style).copy(isRtl = isRtl)
}

internal data class MeasuredRun(
    val widthPx: Float,
    val heightPx: Float,
    val baselinePx: Float,
    val isRtl: Boolean,
    val visibleCenterX: Float = widthPx / 2f,
    val layoutResult: TextLayoutResult? = null
)

/** Drawable annotation box (explicit Ruby syllable or inline aligned pronunciation) inside a word block. */
internal data class PlacedAnnotationRun(
    val text: String,
    val bounds: Rect,
    val baselinePx: Float,
    val isRtl: Boolean,
    val startMs: Long?,
    val endMs: Long?,
    val layoutResult: TextLayoutResult? = null,
    val sustainEligible: Boolean = false
)

/**
 * Single visual word block (one primary word/grapheme segment + optional explicit Ruby + optional
 * inline pronunciation). Word lift and sustain glow are computed per block in the draw phase so
 * Ruby lifts together with its owning primary word block.
 */
internal data class PlacedWordBlock(
    val partIndex: Int,
    val rowIndex: Int,
    val text: String,
    val bounds: Rect,
    val baselinePx: Float,
    val isRtl: Boolean,
    val startMs: Long?,
    val endMs: Long?,
    val sustainEligible: Boolean,
    val rubyRuns: List<PlacedAnnotationRun> = emptyList(),
    val inlinePronunciationRuns: List<PlacedAnnotationRun> = emptyList(),
    val layoutResult: TextLayoutResult? = null,
    val seekStartMs: Long? = startMs,
    val sustainEndMs: Long? = if (sustainEligible) endMs else null,
    val sustainStartMs: Long? = if (sustainEligible) startMs else null
)

/** Single visual row geometry for scroll anchoring, tall-line tracking, static multi-line, and single-line scroll. */
internal data class VisualRow(
    val rowIndex: Int,
    val topPx: Float,
    val bottomPx: Float,
    val baselinePx: Float,
    val widthPx: Float,
    val textRange: IntRange,
    val blockIndices: IntRange
)

internal data class WordHitTarget(
    val partIndex: Int,
    val rowIndex: Int,
    val startMs: Long,
    val bounds: Rect
)

/** Cached layout result rebuilt only when width, font, size, or layout toggles change. */
internal data class VocalLayoutPlan(
    val lineId: String,
    val totalWidthPx: Float,
    val totalHeightPx: Float,
    val primaryTopPx: Float,
    val primaryBottomPx: Float,
    val rows: List<VisualRow>,
    val blocks: List<PlacedWordBlock>,
    val wordTargets: List<WordHitTarget>,
    val pronunciationInlineAligned: Boolean
) {
    /** Returns the (topPx, bottomPx) of the visual row containing the active word at [positionMs]. */
    fun activeRowVerticalBounds(positionMs: Long): Pair<Float, Float>? {
        if (rows.isEmpty()) return null
        val timedBlocks = blocks.filter { it.startMs != null }
        if (timedBlocks.isEmpty()) {
            val first = rows.first()
            return (primaryTopPx + first.topPx) to (primaryTopPx + first.bottomPx)
        }
        val activeBlock = timedBlocks.firstOrNull { block ->
            val start = block.startMs ?: return@firstOrNull false
            val end = block.endMs?.coerceAtLeast(start + 1L) ?: (start + 1L)
            positionMs in start until end
        } ?: timedBlocks.lastOrNull { (it.startMs ?: Long.MAX_VALUE) <= positionMs }
            ?: timedBlocks.first()
        val row = rows.getOrNull(activeBlock.rowIndex) ?: return null
        return (primaryTopPx + row.topPx) to (primaryTopPx + row.bottomPx)
    }
}

/** Compose-backed [LyricTextMeasurer] with run memoization so steady playback performs 0 re-measures. */
internal class ComposeLyricTextMeasurer(
    private val textMeasurer: TextMeasurer,
    private val baseStyle: TextStyle,
    private val rubyStyle: TextStyle? = null
) : LyricTextMeasurer {
    private val cache = HashMap<Triple<String, MeasuredTextStyle, Boolean>, MeasuredRun>()

    override fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun =
        measureRun(text, style, isRtl = resolveParagraphIsRtl(text))

    override fun measureRun(text: String, style: MeasuredTextStyle, isRtl: Boolean): MeasuredRun {
        val key = Triple(text, style, isRtl)
        cache[key]?.let { return it }
        com.ella.music.player.LyricRenderMetrics.measured()
        val targetStyle = if (rubyStyle != null && style.fontSizeSp <= rubyStyle.fontSize.value + 0.5f) {
            val tracking = when {
                text.length >= 5 -> (-0.55).sp
                text.length >= 4 -> (-0.30).sp
                else -> (-0.10).sp
            }
            if (text.length >= 5) {
                rubyStyle.copy(fontSize = rubyStyle.fontSize * 0.88f, letterSpacing = tracking)
            } else {
                rubyStyle.copy(letterSpacing = tracking)
            }
        } else {
            baseStyle
        }
        val result = textMeasurer.measure(
            text = text,
            style = targetStyle.copy(
                color = androidx.compose.ui.graphics.Color.Unspecified,
                shadow = null,
                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
            ),
            softWrap = false,
            maxLines = 1
        )
        val run = MeasuredRun(
            widthPx = result.size.width.toFloat(),
            heightPx = result.size.height.toFloat(),
            baselinePx = result.firstBaseline,
            isRtl = isRtl,
            visibleCenterX = result.visibleTextCenterX(),
            layoutResult = result
        )
        cache[key] = run
        return run
    }
}

private data class LayoutUnitEntry(
    val sourcePartIndex: Int,
    val from: Int,
    val until: Int,
    val text: String,
    val startMs: Long?,
    val endMs: Long?,
    val seekStartMs: Long?,
    val sustainEligible: Boolean,
    val sustainStartMs: Long?,
    val sustainEndMs: Long?,
    val primaryRun: MeasuredRun,
    val rubyRuns: List<Pair<PreparedAnnotationRun, MeasuredRun>>,
    val pronRuns: List<Pair<PreparedAnnotationRun, MeasuredRun>>,
    val widthPx: Int,
    val bidiLevel: Int = 0,
    val fromOverwideSplit: Boolean = false
)

private data class DirectionalSegment(
    val segment: PreparedBodySegment,
    val bidiLevel: Int
)

private val layoutGraphemeRegex = Regex("\\X")

private fun expandSegmentByBidiLevels(
    segment: PreparedBodySegment,
    preparedText: String,
    bidiInfo: ParagraphBidiInfo
): List<DirectionalSegment> {
    if (!bidiInfo.requiresBidiReordering) {
        return listOf(DirectionalSegment(segment, bidiInfo.baseLevel))
    }
    val segFrom = segment.from.coerceIn(0, preparedText.length)
    val segUntil = segment.until.coerceIn(segFrom, preparedText.length)
    var cleanEnd = segUntil
    while (cleanEnd > segFrom && (preparedText[cleanEnd - 1] == '\r' || preparedText[cleanEnd - 1] == '\n')) {
        cleanEnd--
    }
    if (cleanEnd <= segFrom) {
        val level = bidiInfo.levels.getOrNull(segFrom) ?: bidiInfo.baseLevel
        return listOf(DirectionalSegment(segment, level))
    }
    if (cleanEnd > bidiInfo.levels.size || preparedText.substring(segFrom, cleanEnd) != segment.text.trimEnd('\r', '\n')) {
        val fallbackLevel = bidiInfo.levels.getOrNull(segFrom) ?: bidiInfo.baseLevel
        return listOf(DirectionalSegment(segment, fallbackLevel))
    }

    val subRanges = mutableListOf<Triple<Int, Int, Int>>()
    var runStart = segFrom
    var runLevel = bidiInfo.levels[segFrom]
    for (idx in (segFrom + 1) until cleanEnd) {
        val lvl = bidiInfo.levels[idx]
        if (lvl != runLevel) {
            subRanges += Triple(runStart, idx, runLevel)
            runStart = idx
            runLevel = lvl
        }
    }
    subRanges += Triple(runStart, cleanEnd, runLevel)

    if (subRanges.size <= 1) {
        return listOf(DirectionalSegment(segment, subRanges.first().third))
    }

    val subTexts = subRanges.map { (from, until, _) -> preparedText.substring(from, until) }
    val nonBlankFlags = subTexts.map { it.isNotBlank() }
    val nonBlankCount = nonBlankFlags.count { it }

    if (nonBlankCount <= 1) {
        return subRanges.mapIndexed { idx, (subFrom, subUntil, lvl) ->
            val effectiveUntil = if (idx == subRanges.lastIndex) segUntil else subUntil
            if (nonBlankFlags[idx]) {
                DirectionalSegment(
                    segment = segment.copy(
                        from = subFrom,
                        until = effectiveUntil,
                        text = subTexts[idx]
                    ),
                    bidiLevel = lvl
                )
            } else {
                DirectionalSegment(
                    segment = segment.copy(
                        from = subFrom,
                        until = effectiveUntil,
                        text = subTexts[idx],
                        timing = SegmentTiming.Static,
                        seekStartMs = null,
                        rubyRuns = emptyList(),
                        inlinePronRuns = emptyList()
                    ),
                    bidiLevel = lvl
                )
            }
        }
    }

    val subCount = subRanges.size
    val cumVisible = IntArray(subCount + 1)
    val cumAll = IntArray(subCount + 1)
    for (i in 0 until subCount) {
        val clusters = layoutGraphemeRegex.findAll(subTexts[i]).map { it.value }.toList()
        cumAll[i + 1] = cumAll[i] + clusters.size
        cumVisible[i + 1] = cumVisible[i] + clusters.count { !it.all(Char::isWhitespace) }
    }
    val useVisible = cumVisible[subCount] > 0
    val weights = if (useVisible) cumVisible else cumAll
    val totalWeight = weights[subCount].coerceAtLeast(1)
    val lastNonBlankIdx = nonBlankFlags.indexOfLast { it }
    val segTimed = segment.timing as? SegmentTiming.Timed
    val rubyCount = segment.rubyRuns.size
    val pronCount = segment.inlinePronRuns.size

    fun sliceEnd(cumWeight: Int, count: Int, isLastNonBlank: Boolean): Int =
        if (isLastNonBlank) count
        else kotlin.math.round(cumWeight.toDouble() * count / totalWeight).toInt().coerceIn(0, count)

    var rCursor = 0
    var pCursor = 0
    return subRanges.mapIndexed { idx, (subFrom, subUntil, lvl) ->
        val effectiveUntil = if (idx == subRanges.lastIndex) segUntil else subUntil
        if (!nonBlankFlags[idx]) {
            DirectionalSegment(
                segment = segment.copy(
                    from = subFrom,
                    until = effectiveUntil,
                    text = subTexts[idx],
                    timing = SegmentTiming.Static,
                    seekStartMs = null,
                    rubyRuns = emptyList(),
                    inlinePronRuns = emptyList()
                ),
                bidiLevel = lvl
            )
        } else {
            val isLastNonBlank = idx == lastNonBlankIdx
            val rEnd = sliceEnd(weights[idx + 1], rubyCount, isLastNonBlank).coerceIn(rCursor, rubyCount)
            val pEnd = sliceEnd(weights[idx + 1], pronCount, isLastNonBlank).coerceIn(pCursor, pronCount)
            val subRuby = segment.rubyRuns.subList(rCursor, rEnd)
            val subPron = segment.inlinePronRuns.subList(pCursor, pEnd)
            rCursor = rEnd
            pCursor = pEnd

            val subTiming = if (segTimed != null) {
                val dur = (segTimed.endMs - segTimed.startMs).coerceAtLeast(0L)
                val subStartMs = segTimed.startMs + (dur * weights[idx]) / totalWeight
                val subEndMs = if (isLastNonBlank) segTimed.endMs else segTimed.startMs + (dur * weights[idx + 1]) / totalWeight
                SegmentTiming.Timed(subStartMs, subEndMs.coerceAtLeast(subStartMs))
            } else {
                SegmentTiming.Static
            }
            DirectionalSegment(
                segment = segment.copy(
                    from = subFrom,
                    until = effectiveUntil,
                    text = subTexts[idx],
                    timing = subTiming,
                    seekStartMs = segment.seekStartMs,
                    rubyRuns = subRuby,
                    inlinePronRuns = subPron
                ),
                bidiLevel = lvl
            )
        }
    }
}

internal fun resolveSegmentSustainWindow(segment: PreparedBodySegment, thresholdMs: Int): Pair<Long, Long>? {
    val timed = segment.timing as? SegmentTiming.Timed ?: return null
    val timedRuby = segment.rubyRuns.mapNotNull { it.timing as? SegmentTiming.Timed }
    if (timedRuby.isNotEmpty()) {
        val qualifying = timedRuby.filter { (it.endMs - it.startMs) >= thresholdMs }
        if (qualifying.isEmpty()) return null
        return qualifying.minOf { it.startMs } to qualifying.maxOf { it.endMs }
    }
    return if ((timed.endMs - timed.startMs) >= thresholdMs) timed.startMs to timed.endMs else null
}

/**
 * Splits a single overwide multi-line unit into row-sized chunks without breaking grapheme
 * clusters (and preferring whitespace/legal boundaries for Latin phrases). Whole-phrase Ruby
 * and inline pronunciation runs are partitioned cumulatively by `round(k * M / N)` so no
 * syllable is dropped or duplicated, preserving every syllable's authored timestamps.
 */
private fun splitOverwideLayoutUnit(
    segment: PreparedBodySegment,
    bidiLevel: Int,
    availableWidthPx: Float,
    trailingAttachedWidthPx: Float = 0f,
    primaryStyle: MeasuredTextStyle,
    rubyList: List<Pair<PreparedAnnotationRun, MeasuredRun>>,
    pronList: List<Pair<PreparedAnnotationRun, MeasuredRun>>,
    sustainThresholdMs: Int,
    measurer: LyricTextMeasurer
): List<LayoutUnitEntry> {
    val cleanText = segment.text.trimEnd('\r', '\n')
    val segTimed = segment.timing as? SegmentTiming.Timed
    val isRtl = (bidiLevel and 1) == 1
    val baseUnits = staticLyricLayoutUnits(cleanText)
    val subUnits = buildList {
        baseUnits.forEach { token ->
            val tokenW = measurer.measureRun(token.trimEnd('\r', '\n', ' '), primaryStyle, isRtl).widthPx
            if (tokenW <= availableWidthPx || token.length <= 1) {
                add(token)
            } else {
                val clusters = layoutGraphemeRegex.findAll(token).map { it.value }.toList()
                if (clusters.size > 1) addAll(clusters) else add(token)
            }
        }
    }
    if (subUnits.size <= 1) {
        val run = measurer.measureRun(cleanText, primaryStyle, isRtl)
        val rubyW = rubyList.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val pronW = pronList.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val sustainWindow = resolveSegmentSustainWindow(segment, sustainThresholdMs)
        return listOf(
            LayoutUnitEntry(
                sourcePartIndex = segment.sourcePartIndex,
                from = segment.from,
                until = segment.until,
                text = cleanText,
                startMs = segTimed?.startMs,
                endMs = segTimed?.endMs,
                seekStartMs = segment.seekStartMs,
                sustainEligible = sustainWindow != null,
                sustainStartMs = sustainWindow?.first,
                sustainEndMs = sustainWindow?.second,
                primaryRun = run,
                rubyRuns = rubyList,
                pronRuns = pronList,
                widthPx = ceil(maxOf(run.widthPx, rubyW, pronW)).toInt().coerceAtLeast(0),
                bidiLevel = bidiLevel,
                fromOverwideSplit = false
            )
        )
    }

    val subCount = subUnits.size
    val subBreakAllowed = lyricUnitBreakAllowedBefore(subUnits)
    val cumChars = IntArray(subCount + 1)
    val cumVisible = IntArray(subCount + 1)
    val cumAllGraphemes = IntArray(subCount + 1)
    for (i in 0 until subCount) {
        val u = subUnits[i]
        cumChars[i + 1] = cumChars[i] + u.length
        val clusters = layoutGraphemeRegex.findAll(u).map { it.value }.toList()
        cumAllGraphemes[i + 1] = cumAllGraphemes[i] + clusters.size
        cumVisible[i + 1] = cumVisible[i] + clusters.count { !it.all(Char::isWhitespace) }
    }
    val useVisible = cumVisible[subCount] > 0
    val weights = if (useVisible) cumVisible else cumAllGraphemes
    val totalWeight = weights[subCount].coerceAtLeast(1)

    val rubyCount = rubyList.size
    val pronCount = pronList.size
    fun sliceEnd(cumWeight: Int, count: Int, isLast: Boolean): Int =
        if (isLast) count else kotlin.math.round(cumWeight.toDouble() * count / totalWeight).toInt().coerceIn(0, count)

    val result = mutableListOf<LayoutUnitEntry>()
    var startSub = 0
    while (startSub < subCount) {
        val rStart = sliceEnd(weights[startSub], rubyCount, isLast = false)
        val pStart = sliceEnd(weights[startSub], pronCount, isLast = false)

        var bestFitEnd = startSub + 1
        var bestLegalEnd = -1
        for (endSub in (startSub + 1)..subCount) {
            val isLast = endSub == subCount
            val rEnd = sliceEnd(weights[endSub], rubyCount, isLast = isLast).coerceIn(rStart, rubyCount)
            val pEnd = sliceEnd(weights[endSub], pronCount, isLast = isLast).coerceIn(pStart, pronCount)
            val candidateText = subUnits.subList(startSub, endSub).joinToString("")
            val fitBodyW = measurer.measureRun(candidateText.trimEnd(' '), primaryStyle, isRtl).widthPx
            val fitRubyW = rubyList.subList(rStart, rEnd).sumOf { it.second.widthPx.toDouble() }.toFloat()
            val fitPronW = pronList.subList(pStart, pEnd).sumOf { it.second.widthPx.toDouble() }.toFloat()
            val rowLimit = if (isLast && trailingAttachedWidthPx > 0f && trailingAttachedWidthPx < availableWidthPx) {
                (availableWidthPx - trailingAttachedWidthPx).coerceAtLeast(1f)
            } else {
                availableWidthPx
            }
            val fits = maxOf(fitBodyW, fitRubyW, fitPronW) <= rowLimit
            if (fits) {
                bestFitEnd = endSub
                if (isLast || subBreakAllowed[endSub]) {
                    bestLegalEnd = endSub
                }
            } else if (endSub > startSub + 1) {
                break
            }
        }

        val chosenEnd = if (bestLegalEnd > startSub) bestLegalEnd else bestFitEnd
        val isLastChunk = chosenEnd == subCount
        val chunkText = subUnits.subList(startSub, chosenEnd).joinToString("")
        val chunkRun = measurer.measureRun(chunkText.trimEnd(' '), primaryStyle, isRtl)
        val rEnd = sliceEnd(weights[chosenEnd], rubyCount, isLast = isLastChunk).coerceIn(rStart, rubyCount)
        val pEnd = sliceEnd(weights[chosenEnd], pronCount, isLast = isLastChunk).coerceIn(pStart, pronCount)
        val chunkRuby = rubyList.subList(rStart, rEnd)
        val chunkPron = pronList.subList(pStart, pEnd)
        val rubyW = chunkRuby.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val pronW = chunkPron.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val chunkW = ceil(maxOf(chunkRun.widthPx, rubyW, pronW)).toInt().coerceAtLeast(0)

        val chunkStartMs: Long?
        val chunkEndMs: Long?
        if (segTimed != null) {
            val dur = (segTimed.endMs - segTimed.startMs).coerceAtLeast(0L)
            chunkStartMs = segTimed.startMs + (dur * weights[startSub]) / totalWeight
            chunkEndMs = if (isLastChunk) segTimed.endMs else segTimed.startMs + (dur * weights[chosenEnd]) / totalWeight
        } else {
            chunkStartMs = null
            chunkEndMs = null
        }

        result += LayoutUnitEntry(
            sourcePartIndex = segment.sourcePartIndex,
            from = segment.from + cumChars[startSub],
            until = segment.from + cumChars[chosenEnd],
            text = chunkText,
            startMs = chunkStartMs,
            endMs = chunkEndMs,
            seekStartMs = segment.seekStartMs,
            sustainEligible = false,
            sustainStartMs = null,
            sustainEndMs = null,
            primaryRun = chunkRun,
            rubyRuns = chunkRuby,
            pronRuns = chunkPron,
            widthPx = chunkW,
            bidiLevel = bidiLevel,
            fromOverwideSplit = true
        )
        startSub = chosenEnd
    }
    return result
}

internal object LyricLayoutEngine {
    /**
     * Computes balanced visual row strings for static multi-line lyrics so each row is rendered
     * as a single shaped text run (preserving ligatures, accessibility semantics, and RTL word order).
     */
    fun layoutStaticRows(
        text: String,
        maxWidthPx: Float,
        style: MeasuredTextStyle,
        measurer: LyricTextMeasurer
    ): List<String> {
        if (text.isEmpty()) return emptyList()
        val units = staticLyricLayoutUnits(text)
        if (units.isEmpty()) return listOf(text)
        val widths = IntArray(units.size) { index ->
            ceil(measurer.measureRun(units[index].trimEnd('\r', '\n'), style).widthPx).toInt().coerceAtLeast(0)
        }
        val breakBefore = lyricUnitBreakAllowedBefore(units)
        val availableWidth = maxWidthPx.toInt().coerceAtLeast(1)
        val rowRanges = balancedLyricRows(
            widths = widths,
            breakBefore = breakBefore,
            availableWidth = availableWidth,
            texts = units
        )
        return rowRanges.map { range ->
            units.subList(range.first, range.last + 1)
                .joinToString(separator = "")
                .trimEnd('\r', '\n')
        }
    }

    fun layoutVocal(
        prepared: PreparedVocalRenderModel,
        maxWidthPx: Float,
        style: LyricRenderStyle,
        measurer: LyricTextMeasurer,
        singleLine: Boolean = false,
        textAlign: TextAlign = TextAlign.Start,
        layoutDirection: LayoutDirection? = null
    ): VocalLayoutPlan {
        val effectivePrimarySp = if (prepared.isBackground) {
            style.backgroundSizeSp
        } else {
            style.primarySizeSp * style.fontScale
        }
        val primaryMeasuredStyle = MeasuredTextStyle(
            fontSizeSp = effectivePrimarySp,
            lineHeightSp = effectivePrimarySp * 1.18f,
            isBold = true
        )
        val rubySizeSp = (effectivePrimarySp * style.rubyScale).coerceIn(8.5f, 13.5f)
        val rubyMeasuredStyle = MeasuredTextStyle(
            fontSizeSp = rubySizeSp,
            lineHeightSp = rubySizeSp * 1.15f,
            isBold = false,
            letterSpacingSp = -0.25f
        )

        val rawSegments = prepared.segments
        if (rawSegments.isEmpty()) {
            return VocalLayoutPlan(
                lineId = prepared.lineId,
                totalWidthPx = 0f,
                totalHeightPx = 0f,
                primaryTopPx = 0f,
                primaryBottomPx = 0f,
                rows = emptyList(),
                blocks = emptyList(),
                wordTargets = emptyList(),
                pronunciationInlineAligned = false
            )
        }

        val bidiInfo = analyzeParagraphBidi(
            text = prepared.text,
            fallbackRtl = layoutDirection == LayoutDirection.Rtl
        )
        val resolvedLayoutDirection = layoutDirection
            ?: if (bidiInfo.paragraphIsRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        val inlineAligned = prepared.pronunciation is PreparedPronunciation.Inline

        val directionalSegments = if (bidiInfo.requiresBidiReordering) {
            rawSegments.flatMap { segment ->
                expandSegmentByBidiLevels(segment, prepared.text, bidiInfo)
            }
        } else {
            rawSegments.map { DirectionalSegment(it, bidiInfo.baseLevel) }
        }

        val primaryRuns = directionalSegments.map { (segment, bidiLevel) ->
            measurer.measureRun(
                text = segment.text.trimEnd('\r', '\n'),
                style = primaryMeasuredStyle,
                isRtl = (bidiLevel and 1) == 1
            )
        }
        val rubyMeasurements = directionalSegments.map { (segment, bidiLevel) ->
            if (style.showRuby && segment.rubyRuns.isNotEmpty()) {
                val isRtl = (bidiLevel and 1) == 1
                segment.rubyRuns.map { run ->
                    run to measurer.measureRun(run.text, rubyMeasuredStyle, isRtl = isRtl)
                }
            } else {
                emptyList()
            }
        }
        val inlinePronMeasurements = directionalSegments.map { (segment, bidiLevel) ->
            if (style.showPronunciation && style.pronunciationAligned && segment.inlinePronRuns.isNotEmpty()) {
                val isRtl = (bidiLevel and 1) == 1
                segment.inlinePronRuns.map { run ->
                    run to measurer.measureRun(run.text, rubyMeasuredStyle, isRtl = isRtl)
                }
            } else {
                emptyList()
            }
        }

        val unitEntries = if (singleLine || maxWidthPx <= 0f) {
            directionalSegments.mapIndexed { index, (segment, bidiLevel) ->
                val rubyW = rubyMeasurements[index].sumOf { it.second.widthPx.toDouble() }.toFloat()
                val pronW = inlinePronMeasurements[index].sumOf { it.second.widthPx.toDouble() }.toFloat()
                val cellW = ceil(maxOf(primaryRuns[index].widthPx, rubyW, pronW)).toInt().coerceAtLeast(0)
                val timed = segment.timing as? SegmentTiming.Timed
                val startMs = timed?.startMs
                val endMs = timed?.endMs
                val sustainWindow = resolveSegmentSustainWindow(segment, style.sustainThresholdMs)
                LayoutUnitEntry(
                    sourcePartIndex = segment.sourcePartIndex,
                    from = segment.from,
                    until = segment.until,
                    text = segment.text.trimEnd('\r', '\n'),
                    startMs = startMs,
                    endMs = endMs,
                    seekStartMs = segment.seekStartMs,
                    sustainEligible = sustainWindow != null,
                    sustainStartMs = sustainWindow?.first,
                    sustainEndMs = sustainWindow?.second,
                    primaryRun = primaryRuns[index],
                    rubyRuns = rubyMeasurements[index],
                    pronRuns = inlinePronMeasurements[index],
                    widthPx = cellW,
                    bidiLevel = bidiLevel
                )
            }
        } else {
            val availableWidthPx = maxWidthPx.coerceAtLeast(1f)
            buildList {
                directionalSegments.forEachIndexed { index, (segment, bidiLevel) ->
                    val rubyList = rubyMeasurements[index]
                    val pronList = inlinePronMeasurements[index]
                    val bodyW = primaryRuns[index].widthPx
                    val rubyW = rubyList.sumOf { it.second.widthPx.toDouble() }.toFloat()
                    val pronW = pronList.sumOf { it.second.widthPx.toDouble() }.toFloat()
                    val cellW = ceil(maxOf(bodyW, rubyW, pronW)).toInt().coerceAtLeast(0)
                    val timed = segment.timing as? SegmentTiming.Timed
                    val startMs = timed?.startMs
                    val endMs = timed?.endMs
                    val sustainWindow = resolveSegmentSustainWindow(segment, style.sustainThresholdMs)
                    if (cellW <= availableWidthPx) {
                        add(
                            LayoutUnitEntry(
                                sourcePartIndex = segment.sourcePartIndex,
                                from = segment.from,
                                until = segment.until,
                                text = segment.text.trimEnd('\r', '\n'),
                                startMs = startMs,
                                endMs = endMs,
                                seekStartMs = segment.seekStartMs,
                                sustainEligible = sustainWindow != null,
                                sustainStartMs = sustainWindow?.first,
                                sustainEndMs = sustainWindow?.second,
                                primaryRun = primaryRuns[index],
                                rubyRuns = rubyList,
                                pronRuns = pronList,
                                widthPx = cellW,
                                bidiLevel = bidiLevel
                            )
                        )
                    } else {
                        var trailingAttachedW = 0f
                        for (nextIdx in (index + 1) until directionalSegments.size) {
                            val prevT = directionalSegments[nextIdx - 1].segment.text
                            val nextT = directionalSegments[nextIdx].segment.text
                            if (nextT.isEmpty()) continue
                            val firstCh = nextT.first()
                            if (firstCh in "，。！？、；：,.!?;:)]}）】」』" && prevT.isNotEmpty()) {
                                val nBodyW = primaryRuns[nextIdx].widthPx
                                val nRubyW = rubyMeasurements[nextIdx].sumOf { it.second.widthPx.toDouble() }.toFloat()
                                val nPronW = inlinePronMeasurements[nextIdx].sumOf { it.second.widthPx.toDouble() }.toFloat()
                                trailingAttachedW += ceil(maxOf(nBodyW, nRubyW, nPronW))
                            } else {
                                break
                            }
                        }
                        addAll(
                            splitOverwideLayoutUnit(
                                segment = segment,
                                bidiLevel = bidiLevel,
                                availableWidthPx = availableWidthPx,
                                trailingAttachedWidthPx = trailingAttachedW,
                                primaryStyle = primaryMeasuredStyle,
                                rubyList = rubyList,
                                pronList = pronList,
                                sustainThresholdMs = style.sustainThresholdMs,
                                measurer = measurer
                            )
                        )
                    }
                }
            }
        }

        val unitWidths = IntArray(unitEntries.size) { index -> unitEntries[index].widthPx }
        val texts = unitEntries.map { it.text }
        val breakBefore = lyricUnitBreakAllowedBefore(texts).also { arr ->
            for (i in 1 until unitEntries.size) {
                // Allow wrapping between internal chunks produced from splitting the same overwide unit.
                if (unitEntries[i].fromOverwideSplit &&
                    unitEntries[i - 1].fromOverwideSplit &&
                    unitEntries[i].sourcePartIndex == unitEntries[i - 1].sourcePartIndex &&
                    unitEntries[i].text.isNotBlank()
                ) {
                    arr[i] = true
                }
                // Keep trailing blank separators attached to the preceding unit for line breaking.
                if (unitEntries[i].text.isBlank() &&
                    (unitEntries[i].sourcePartIndex == unitEntries[i - 1].sourcePartIndex ||
                        unitEntries[i - 1].text.isNotBlank())
                ) {
                    arr[i] = false
                }
            }
        }
        val rowRanges = if (singleLine || maxWidthPx <= 0f) {
            listOf(unitEntries.indices)
        } else {
            balancedLyricRows(
                widths = unitWidths,
                breakBefore = breakBefore,
                availableWidth = maxWidthPx.toInt().coerceAtLeast(1),
                texts = texts
            )
        }

        val rows = mutableListOf<VisualRow>()
        val blocks = mutableListOf<PlacedWordBlock>()
        val hitTargets = mutableListOf<WordHitTarget>()
        var yCursor = 0f
        var maxRowWidth = 0f
        val isLayoutRtl = resolvedLayoutDirection == LayoutDirection.Rtl

        rowRanges.forEachIndexed { rowIndex, range ->
            val rowUnits = range.toList()
            val isNonFinalWrappedRow = rowIndex < rowRanges.lastIndex
            val effectiveTexts = Array(rowUnits.size) { i -> unitEntries[rowUnits[i]].text }
            val effectiveRuns = Array(rowUnits.size) { i -> unitEntries[rowUnits[i]].primaryRun }
            val effectiveWidths = IntArray(rowUnits.size) { i -> unitEntries[rowUnits[i]].widthPx }
            val effectiveLevels = IntArray(rowUnits.size) { i -> unitEntries[rowUnits[i]].bidiLevel }

            if (bidiInfo.requiresBidiReordering && rowUnits.isNotEmpty()) {
                // UAX #9 L1: reset trailing whitespace at the end of the row to baseLevel.
                var trail = rowUnits.lastIndex
                while (trail >= 0 && effectiveTexts[trail].isBlank()) {
                    effectiveLevels[trail] = bidiInfo.baseLevel
                    if (isNonFinalWrappedRow) {
                        val blankRtl = (effectiveLevels[trail] and 1) == 1
                        effectiveTexts[trail] = ""
                        effectiveRuns[trail] = measurer.measureRun("", primaryMeasuredStyle, blankRtl)
                        effectiveWidths[trail] = 0
                    }
                    trail--
                }
                if (isNonFinalWrappedRow && trail >= 0) {
                    val lastText = effectiveTexts[trail]
                    if (lastText.isNotBlank() && lastText.endsWith(' ')) {
                        val trimmed = lastText.trimEnd(' ')
                        val entry = unitEntries[rowUnits[trail]]
                        val isUnitRtl = (effectiveLevels[trail] and 1) == 1
                        val trimmedRun = measurer.measureRun(trimmed, primaryMeasuredStyle, isUnitRtl)
                        val rubyW = entry.rubyRuns.sumOf { it.second.widthPx.toDouble() }.toFloat()
                        val pronW = entry.pronRuns.sumOf { it.second.widthPx.toDouble() }.toFloat()
                        effectiveTexts[trail] = trimmed
                        effectiveRuns[trail] = trimmedRun
                        effectiveWidths[trail] = ceil(maxOf(trimmedRun.widthPx, rubyW, pronW)).toInt().coerceAtLeast(0)
                    }
                }
            }

            val rowWidth = effectiveWidths.sum().toFloat()
            maxRowWidth = max(maxRowWidth, rowWidth)

            val maxRubyHeight = rowUnits.maxOfOrNull { idx ->
                unitEntries[idx].rubyRuns.maxOfOrNull { it.second.heightPx } ?: 0f
            } ?: 0f
            val maxInlinePronHeight = rowUnits.maxOfOrNull { idx ->
                unitEntries[idx].pronRuns.maxOfOrNull { it.second.heightPx } ?: 0f
            } ?: 0f
            val maxBodyHeight = effectiveRuns.maxOfOrNull { it.heightPx } ?: 0f
            val maxBodyBaseline = effectiveRuns.maxOfOrNull { it.baselinePx } ?: maxBodyHeight

            val aboveHeight = maxRubyHeight + if (!style.pronunciationBelow) maxInlinePronHeight else 0f
            val belowHeight = if (style.pronunciationBelow) maxInlinePronHeight else 0f
            val rowHeight = aboveHeight + maxBodyHeight + belowHeight

            val effectiveRowContainerWidth = if (singleLine || maxWidthPx <= 0f) rowWidth else maxWidthPx
            val rowStartX = when (textAlign) {
                TextAlign.Center -> ((effectiveRowContainerWidth - rowWidth) / 2f).coerceAtLeast(0f)
                TextAlign.Left -> 0f
                TextAlign.Right -> (effectiveRowContainerWidth - rowWidth).coerceAtLeast(0f)
                TextAlign.End -> if (isLayoutRtl) 0f else (effectiveRowContainerWidth - rowWidth).coerceAtLeast(0f)
                else -> if (isLayoutRtl) (effectiveRowContainerWidth - rowWidth).coerceAtLeast(0f) else 0f
            }

            // Place blocks in visual left-to-right order per UAX #9 L2.
            val visualOrder = if (bidiInfo.requiresBidiReordering && rowUnits.size > 1) {
                reorderVisualIndicesL2(effectiveLevels)
            } else {
                IntArray(rowUnits.size) { it }
            }
            var xCursor = rowStartX
            val firstBlockIndex = blocks.size
            val bodyTop = yCursor + aboveHeight

            visualOrder.forEach { localIdx ->
                val entry = unitEntries[rowUnits[localIdx]]
                val unitText = effectiveTexts[localIdx]
                val run = effectiveRuns[localIdx]
                val cellWidth = effectiveWidths[localIdx].toFloat()
                val unitIsRtl = (effectiveLevels[localIdx] and 1) == 1
                val bodyLeft = xCursor + (cellWidth - run.widthPx) / 2f
                val bodyBounds = Rect(
                    left = bodyLeft,
                    top = bodyTop,
                    right = bodyLeft + run.widthPx,
                    bottom = bodyTop + run.heightPx
                )

                // Center annotations over the visible (non-punctuation/whitespace) glyph center.
                val anchorCenterX = bodyLeft + run.visibleCenterX

                // Place explicit Ruby runs above the primary word block.
                val rubyList = entry.rubyRuns
                val placedRuby = if (rubyList.isNotEmpty()) {
                    val totalRubyW = rubyList.sumOf { it.second.widthPx.toDouble() }.toFloat()
                    var rx = (anchorCenterX - totalRubyW / 2f)
                        .coerceIn(xCursor, (xCursor + cellWidth - totalRubyW).coerceAtLeast(xCursor))
                    rubyList.map { (rubyRun, rRun) ->
                        val rTop = yCursor + (maxRubyHeight - rRun.heightPx)
                        val rBounds = Rect(rx, rTop, rx + rRun.widthPx, rTop + rRun.heightPx)
                        val rTimed = rubyRun.timing as? SegmentTiming.Timed
                        rx += rRun.widthPx
                        PlacedAnnotationRun(
                            text = rubyRun.text,
                            bounds = rBounds,
                            baselinePx = rTop + rRun.baselinePx,
                            isRtl = rRun.isRtl,
                            startMs = rTimed?.startMs,
                            endMs = rTimed?.endMs,
                            layoutResult = rRun.layoutResult,
                            sustainEligible = rTimed != null && (rTimed.endMs - rTimed.startMs) >= style.sustainThresholdMs
                        )
                    }
                } else {
                    emptyList()
                }

                // Place inline pronunciation runs above (under Ruby) or below body.
                val pronList = entry.pronRuns
                val placedPron = if (pronList.isNotEmpty()) {
                    val totalPronW = pronList.sumOf { it.second.widthPx.toDouble() }.toFloat()
                    var px = (anchorCenterX - totalPronW / 2f)
                        .coerceIn(xCursor, (xCursor + cellWidth - totalPronW).coerceAtLeast(xCursor))
                    val pronBaseTop = if (style.pronunciationBelow) {
                        bodyTop + maxBodyHeight
                    } else {
                        yCursor + maxRubyHeight
                    }
                    pronList.map { (pAnn, pRun) ->
                        val pBounds = Rect(px, pronBaseTop, px + pRun.widthPx, pronBaseTop + pRun.heightPx)
                        val pTimed = pAnn.timing as? SegmentTiming.Timed
                        px += pRun.widthPx
                        PlacedAnnotationRun(
                            text = pAnn.text,
                            bounds = pBounds,
                            baselinePx = pronBaseTop + pRun.baselinePx,
                            isRtl = pRun.isRtl,
                            startMs = pTimed?.startMs,
                            endMs = pTimed?.endMs,
                            layoutResult = pRun.layoutResult
                        )
                    }
                } else {
                    emptyList()
                }

                blocks += PlacedWordBlock(
                    partIndex = entry.sourcePartIndex,
                    rowIndex = rowIndex,
                    text = unitText,
                    bounds = bodyBounds,
                    baselinePx = bodyTop + run.baselinePx,
                    isRtl = unitIsRtl,
                    startMs = entry.startMs,
                    endMs = entry.endMs,
                    sustainEligible = entry.sustainEligible,
                    rubyRuns = placedRuby,
                    inlinePronunciationRuns = placedPron,
                    layoutResult = run.layoutResult,
                    seekStartMs = entry.seekStartMs,
                    sustainEndMs = entry.sustainEndMs,
                    sustainStartMs = entry.sustainStartMs
                )

                if (entry.seekStartMs != null) {
                    hitTargets += WordHitTarget(
                        partIndex = entry.sourcePartIndex,
                        rowIndex = rowIndex,
                        startMs = entry.seekStartMs,
                        bounds = Rect(
                            left = xCursor,
                            top = yCursor,
                            right = xCursor + cellWidth,
                            bottom = yCursor + rowHeight
                        )
                    )
                }

                xCursor += cellWidth
            }

            val lastBlockIndex = (blocks.size - 1).coerceAtLeast(firstBlockIndex)
            val charStart = rowUnits.minOf { unitEntries[it].from }
            val charEnd = (rowUnits.maxOf { unitEntries[it].until } - 1).coerceAtLeast(charStart)
            rows += VisualRow(
                rowIndex = rowIndex,
                topPx = yCursor,
                bottomPx = yCursor + rowHeight,
                baselinePx = bodyTop + maxBodyBaseline,
                widthPx = rowWidth,
                textRange = charStart..charEnd,
                blockIndices = firstBlockIndex..lastBlockIndex
            )
            yCursor += rowHeight
        }

        val totalWidth = if (singleLine || maxWidthPx <= 0f) maxRowWidth else maxWidthPx
        return VocalLayoutPlan(
            lineId = prepared.lineId,
            totalWidthPx = totalWidth,
            totalHeightPx = yCursor,
            primaryTopPx = 0f,
            primaryBottomPx = yCursor,
            rows = rows,
            blocks = blocks,
            wordTargets = hitTargets,
            pronunciationInlineAligned = inlineAligned
        )
    }

    fun buildSweepPlan(
        layout: VocalLayoutPlan
    ): VocalSweepPlan {
        com.ella.music.player.LyricRenderMetrics.trajectoryBuilt()

        val bodySegments = mutableListOf<SweepSegment>()
        val bodyStatic = mutableListOf<Rect>()
        val rubySegments = mutableListOf<SweepSegment>()
        val rubyStatic = mutableListOf<Rect>()
        val pronSegments = mutableListOf<SweepSegment>()
        val pronStatic = mutableListOf<Rect>()

        layout.blocks.forEachIndexed { blockIndex, block ->
            val bodyStart = block.startMs
            val bodyEnd = block.endMs
            if (bodyStart != null && bodyEnd != null && bodyEnd >= bodyStart) {
                bodySegments += SweepSegment(
                    bounds = block.bounds,
                    rtl = block.isRtl,
                    fromMs = bodyStart.toDouble(),
                    untilMs = bodyEnd.toDouble(),
                    blockIndex = blockIndex,
                    rowIndex = block.rowIndex
                )
            } else {
                bodyStatic += block.bounds
            }

            block.rubyRuns.forEachIndexed { runIdx, ruby ->
                val rStart = ruby.startMs
                val rEnd = ruby.endMs
                if (rStart != null && rEnd != null && rEnd >= rStart) {
                    rubySegments += SweepSegment(
                        bounds = ruby.bounds,
                        rtl = ruby.isRtl,
                        fromMs = rStart.toDouble(),
                        untilMs = rEnd.toDouble(),
                        blockIndex = blockIndex,
                        rowIndex = block.rowIndex,
                        runIndex = runIdx
                    )
                } else {
                    rubyStatic += ruby.bounds
                }
            }

            block.inlinePronunciationRuns.forEachIndexed { runIdx, pron ->
                val pStart = pron.startMs
                val pEnd = pron.endMs
                if (pStart != null && pEnd != null && pEnd >= pStart) {
                    pronSegments += SweepSegment(
                        bounds = pron.bounds,
                        rtl = pron.isRtl,
                        fromMs = pStart.toDouble(),
                        untilMs = pEnd.toDouble(),
                        blockIndex = blockIndex,
                        rowIndex = block.rowIndex,
                        runIndex = runIdx
                    )
                } else {
                    pronStatic += pron.bounds
                }
            }
        }

        val rubyTrack = if (rubySegments.isNotEmpty() || rubyStatic.isNotEmpty()) {
            SweepTrack(rubySegments, rubyStatic)
        } else null
        val pronTrack = if (pronSegments.isNotEmpty() || pronStatic.isNotEmpty()) {
            SweepTrack(pronSegments, pronStatic)
        } else null

        return VocalSweepPlan(
            body = SweepTrack(bodySegments, bodyStatic),
            ruby = rubyTrack,
            pronunciation = pronTrack
        )
    }
}

private const val BREAK_AFTER_PUNCTUATION = "，。！？；：、,.!?;:…—～~」』）】》〉)]}"
private const val BREAK_BEFORE_OPEN_PUNCTUATION = "「『（【《〈([{“"
private const val CJK_BREAK_AFTER_PUNCTUATION = "，。！？；：、…—～）」』】》〉"
private const val CJK_OPEN_PUNCTUATION = "「『（【《〈"
private const val BREAK_BONUS_PUNCTUATION = 0.30
private const val BREAK_BONUS_WHITESPACE = 0.22
private const val LAST_ROW_SLACK_WEIGHT = 0.55

/**
 * Scores natural phrase boundaries between adjacent layout units so line breaking strongly
 * prefers punctuation and whitespace pauses over arbitrary mid-phrase cuts.
 */
private fun lyricBreakBonus(texts: List<String>, breakIndex: Int): Double {
    if (breakIndex <= 0 || breakIndex >= texts.size) return 0.0
    val prev = texts[breakIndex - 1]
    val curr = texts[breakIndex]
    val hasWhitespace = prev.lastOrNull()?.isWhitespace() == true || curr.firstOrNull()?.isWhitespace() == true

    var nonBlankPrevIdx = breakIndex - 1
    while (nonBlankPrevIdx >= 0 && texts[nonBlankPrevIdx].isBlank()) {
        nonBlankPrevIdx--
    }
    val prevTailChar = if (nonBlankPrevIdx >= 0) texts[nonBlankPrevIdx].trimEnd().lastOrNull() else null
    val currHeadChar = curr.trimStart().firstOrNull()
    val isPunctuationBoundary = (prevTailChar != null && prevTailChar in BREAK_AFTER_PUNCTUATION) ||
        (currHeadChar != null && currHeadChar in BREAK_BEFORE_OPEN_PUNCTUATION)

    return when {
        isPunctuationBoundary -> BREAK_BONUS_PUNCTUATION
        hasWhitespace -> BREAK_BONUS_WHITESPACE
        else -> 0.0
    }
}

/** Keep shaped words together, expose CJK breaks, and never split a grapheme cluster. */
internal fun staticLyricLayoutUnits(text: String): List<String> {
    val units = mutableListOf<String>()
    val pending = StringBuilder()
    fun flush() {
        if (pending.isNotEmpty()) {
            units += pending.toString()
            pending.clear()
        }
    }
    Regex("\\X").findAll(text).forEach { match ->
        val cluster = match.value
        val firstChar = cluster[0]
        val script = Character.UnicodeScript.of(cluster.codePointAt(0))
        val cjk = script in setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL)
        when {
            cluster.all { it.isWhitespace() } -> {
                if (pending.isNotEmpty()) pending.append(cluster)
                else if (units.isNotEmpty()) units[units.lastIndex] += cluster
                else pending.append(cluster)
                if ('\n' in cluster) flush()
            }
            cjk -> { flush(); units += cluster }
            cluster.length == 1 && firstChar in CJK_BREAK_AFTER_PUNCTUATION -> {
                pending.append(cluster)
                flush()
            }
            cluster.length == 1 && firstChar in CJK_OPEN_PUNCTUATION -> {
                flush()
                pending.append(cluster)
            }
            else -> {
                if (pending.lastOrNull()?.isWhitespace() == true) flush()
                pending.append(cluster)
            }
        }
    }
    flush()
    return units
}

internal fun balancedLyricRows(
    widths: IntArray,
    breakBefore: BooleanArray,
    availableWidth: Int,
    texts: List<String> = emptyList()
): List<IntRange> {
    if (widths.isEmpty()) return emptyList()
    val n = widths.size
    val limit = availableWidth.coerceAtLeast(1)
    val prefix = LongArray(n + 1)
    widths.forEachIndexed { i, width -> prefix[i + 1] = prefix[i] + width.coerceAtLeast(0) }
    val forced = BooleanArray(n + 1) { i -> i in 1 until n &&
        (texts.getOrNull(i - 1)?.endsWith('\n') == true || texts.getOrNull(i)?.startsWith('\n') == true) }
    val allowed = BooleanArray(n + 1) { i -> i == 0 || i == n || forced[i] || breakBefore.getOrNull(i) != false }
    // An over-wide indivisible run may break at its measured subunits.
    var run = 0
    for (i in 1..n) if (allowed[i]) {
        if (prefix[i] - prefix[run] > limit) for (j in run + 1 until i) allowed[j] = true
        run = i
    }
    if (allowed.count { it } > 122) return greedyBalancedTail(widths, allowed, forced, limit, texts)
    val counts = IntArray(n + 1) { Int.MAX_VALUE / 2 }
    val lonely = IntArray(n + 1) { Int.MAX_VALUE / 2 }
    val costs = DoubleArray(n + 1) { Double.POSITIVE_INFINITY }
    val previous = IntArray(n + 1) { -1 }
    val limitDouble = limit.toDouble()
    counts[0] = 0; lonely[0] = 0; costs[0] = 0.0
    for (end in 1..n) {
        if (!allowed[end]) continue
        val isLastRow = end == n
        for (start in end - 1 downTo 0) {
            val width = prefix[end] - prefix[start]
            if (width > limit && start < end - 1) break
            if (start < end - 1 && forced[start + 1]) break
            if (!allowed[start] || previous[start] < 0 && start != 0) continue
            val breakBonus = lyricBreakBonus(texts, start)
            val singleCharacter = if (isLastRow && start > 0 && texts.size == n) {
                val trimmed = texts.subList(start, end).joinToString("").trim()
                trimmed.codePointCount(0, trimmed.length) == 1
            } else false
            val singleShortUnit = isLastRow && start == n - 1 && width * 4 < limit && breakBonus == 0.0
            val orphan = if (isLastRow && start > 0 && (singleCharacter || singleShortUnit)) 1 else 0
            val c = counts[start] + 1
            val l = lonely[start] + orphan
            val slack = ((limit - width).coerceAtLeast(0L)).toDouble() / limitDouble
            // Weight earlier rows slightly higher than the final row so non-punctuation wraps stay
            // gently top-heavy rather than splitting into strictly equal or bottom-heavy halves.
            val rowWeight = if (isLastRow) LAST_ROW_SLACK_WEIGHT else 1.0 + 0.08 / (counts[start] + 1)
            val score = costs[start] + rowWeight * slack * slack - breakBonus
            if (c < counts[end] || c == counts[end] && (l < lonely[end] || l == lonely[end] && score < costs[end] - 1e-12)) {
                counts[end] = c; lonely[end] = l; costs[end] = score; previous[end] = start
            }
        }
    }
    if (previous[n] < 0) return greedyBalancedTail(widths, allowed, forced, limit, texts)
    val rows = mutableListOf<IntRange>()
    var end = n
    while (end > 0) { val start = previous[end]; rows += start until end; end = start }
    return rows.asReversed()
}

private fun greedyBalancedTail(
    widths: IntArray,
    allowed: BooleanArray,
    forced: BooleanArray,
    limit: Int,
    texts: List<String> = emptyList()
): List<IntRange> {
    val rows = mutableListOf<IntRange>()
    var start = 0
    while (start < widths.size) {
        var end = start
        var width = 0L
        var candidate = start + 1
        while (end < widths.size && (end == start || width + widths[end] <= limit) && (end == start || !forced[end])) {
            width += widths[end++]
            if (allowed[end]) candidate = end
        }
        rows += start until candidate
        start = candidate
    }
    if (rows.size >= 2) {
        val a = rows[rows.lastIndex - 1].first
        val b = rows.last().last + 1
        if ((a + 1 until b).none { forced[it] }) {
            val total = (a until b).sumOf { widths[it].toLong() }
            val limitDouble = limit.toDouble()
            var left = 0L
            var best = Double.POSITIVE_INFINITY
            var cut = rows.last().first
            for (i in a + 1 until b) {
                left += widths[i - 1]
                val right = total - left
                if (allowed[i] && left <= limit && right <= limit) {
                    val leftSlack = ((limit - left).coerceAtLeast(0L)).toDouble() / limitDouble
                    val rightSlack = ((limit - right).coerceAtLeast(0L)).toDouble() / limitDouble
                    val score = 1.08 * leftSlack * leftSlack + LAST_ROW_SLACK_WEIGHT * rightSlack * rightSlack -
                        lyricBreakBonus(texts, i)
                    if (score < best - 1e-12) {
                        best = score
                        cut = i
                    }
                }
            }
            rows[rows.lastIndex - 1] = a until cut
            rows[rows.lastIndex] = cut until b
        }
    }
    return rows
}
